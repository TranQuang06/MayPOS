package vn.pos.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;

import java.awt.SystemTray;
import java.awt.Toolkit;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** In-app feed is authoritative; tray support is an optional, best-effort OS notification. */
final class FxNotifications implements AutoCloseable {
    private final Stage stage;
    private final Consumer<String> open;
    private final VBox rows = new VBox(6);
    private final Label banner = new Label("Chưa có thông báo trong ca này.");
    private final Label fallback = new Label();
    private final TitledPane panel;
    private final Map<String, HBox> mounted = new HashMap<>();
    private final NotificationState state;
    private final DesktopNotificationDispatcher desktop;
    private final javax.swing.Timer deliveryTimer;
    private TrayIcon tray; // EDT only
    private volatile boolean disposed;

    FxNotifications(Stage stage, Consumer<String> open) {
        this.stage = stage; this.open = open;
        deliveryTimer = new javax.swing.Timer(5_000, e -> advanceDesktop());
        deliveryTimer.setRepeats(false);
        desktop = new DesktopNotificationDispatcher(this::showDesktop, deliveryTimer::restart, deliveryTimer::stop);
        state = new NotificationState(this::deliver, this::render);
        banner.setWrapText(true); banner.setMaxWidth(Double.MAX_VALUE);
        fallback.setWrapText(true); fallback.getStyleClass().add("error-text");
        fallback.setManaged(false); fallback.setVisible(false);
        ScrollPane scroll = new ScrollPane(rows); scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(150); scroll.setMaxHeight(180);
        panel = new TitledPane("Thông báo", scroll);
        panel.setExpanded(false); panel.setAnimated(false); panel.setId("notification-feed");
        java.awt.EventQueue.invokeLater(this::installTray);
    }
    NotificationState state() { return state; }
    VBox view() {
        VBox root = new VBox(4, banner, fallback, panel);
        root.setPadding(new Insets(8, 20, 8, 20)); root.getStyleClass().add("notification-panel");
        root.setId("notification-panel");
        return root;
    }
    private void render() {
        var notices = state.notices();
        banner.setText(notices.isEmpty() ? "Chưa có thông báo trong ca này."
                : notices.stream().filter(NotificationState.Notice::warning).findFirst().orElse(notices.getFirst()).text());
        long warnings = notices.stream().filter(NotificationState.Notice::warning).count();
        panel.setText("Thông báo (" + notices.size() + ")" + (warnings > 0 ? " · " + warnings + " cần chú ý" : ""));
        var ids = notices.stream().map(NotificationState.Notice::id).collect(java.util.stream.Collectors.toSet());
        mounted.entrySet().removeIf(e -> { if (ids.contains(e.getKey())) return false; rows.getChildren().remove(e.getValue()); return true; });
        for (int i = 0; i < notices.size(); i++) {
            var notice = notices.get(i);
            HBox row = mounted.get(notice.id());
            if (row != null) {
                ((Label) row.getChildren().getFirst()).setText(notice.text());
                Button action = (Button) row.getChildren().get(1);
                action.setText("@payment".equals(notice.orderId()) ? "Mở bill" : notice.orderId() == null ? "Mở phục vụ" : "Xem đơn");
                action.setOnAction(e -> open.accept(notice.orderId()));
                row.setAccessibleText(notice.text());
            }
            if (row == null) {
                Label text = new Label(notice.text()); text.setWrapText(true); text.setMinWidth(0);
                text.setMaxWidth(Double.MAX_VALUE); HBox.setHgrow(text, Priority.ALWAYS);
                Button action = new Button("@payment".equals(notice.orderId()) ? "Mở bill"
                        : notice.orderId() == null ? "Mở phục vụ" : "Xem đơn");
                action.setOnAction(e -> open.accept(notice.orderId()));
                Button dismiss = new Button("Bỏ qua"); dismiss.setOnAction(e -> state.dismiss(notice.id()));
                dismiss.setAccessibleText("Bỏ qua thông báo: " + notice.text());
                row = new HBox(8, text, action, dismiss); row.setPadding(new Insets(8));
                row.getStyleClass().add(notice.warning() ? "notification-warning" : "notification-row");
                row.setAccessibleText(notice.text()); mounted.put(notice.id(), row);
            }
            if (i >= rows.getChildren().size() || rows.getChildren().get(i) != row) {
                rows.getChildren().remove(row); rows.getChildren().add(i, row);
            }
        }
    }
    private void installTray() {
        try {
            if (disposed || !SystemTray.isSupported()) return;
            BufferedImage image = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
            var graphics = image.createGraphics();
            graphics.setColor(new java.awt.Color(8, 127, 114)); graphics.fillOval(1, 1, 22, 22);
            graphics.setColor(java.awt.Color.WHITE); graphics.drawString("M", 7, 17); graphics.dispose();
            TrayIcon icon = new TrayIcon(image, "MayPos · thông báo"); icon.setImageAutoSize(true);
            icon.addActionListener(e -> Platform.runLater(() -> {
                if (disposed) return;
                // AWT exposes one icon-wide action, not the identity of the clicked toast.
                stage.setIconified(false); stage.show(); stage.requestFocus(); panel.setExpanded(true);
            }));
            SystemTray.getSystemTray().add(icon);
            if (disposed) SystemTray.getSystemTray().remove(icon); else tray = icon;
        } catch (java.awt.AWTException | RuntimeException ignored) { /* In-app feed remains available. */ }
        finally { if (!disposed) desktop.ready(); }
    }
    private void deliver(NotificationState.Notice notice) {
        if (disposed) return;
        java.awt.EventQueue.invokeLater(() -> { if (!disposed) desktop.submit(notice); });
    }
    private void advanceDesktop() {
        if (!disposed) desktop.advance();
    }
    private void showDesktop(NotificationState.Notice notice) {
        if (disposed) return;
        if (tray != null) {
            try {
                tray.displayMessage("MayPos", notice.text(), notice.warning() ? TrayIcon.MessageType.WARNING : TrayIcon.MessageType.INFO);
                // AWT has no per-message mute control; OS policy owns sound, including silent notices.
                // Never layer a local beep over a desktop notification.
                return;
            } catch (RuntimeException ignored) { /* Keep the feed and use the fallback below. */ }
        }
        if (notice.sound()) {
            try { Toolkit.getDefaultToolkit().beep(); } catch (RuntimeException ignored) { }
        }
        Platform.runLater(() -> {
            if (disposed) return;
            fallback.setText("Không có thông báo desktop: thông báo được giữ tại đây khi quay lại MayPos.");
            fallback.setManaged(true); fallback.setVisible(true);
            stage.setTitle("MayPos — Có thông báo mới");
        });
    }
    @Override public void close() {
        disposed = true;
        java.awt.EventQueue.invokeLater(() -> {
            desktop.close();
            if (tray != null) { SystemTray.getSystemTray().remove(tray); tray = null; }
        });
    }
}
