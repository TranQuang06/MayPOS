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

/** In-app feed is authoritative; tray support is an optional, best-effort background hint. */
final class FxNotifications implements AutoCloseable {
    private final Stage stage;
    private final Consumer<String> open;
    private final VBox rows = new VBox(6);
    private final Label banner = new Label("Chưa có thông báo trong ca này.");
    private final Label fallback = new Label();
    private final TitledPane panel;
    private final Map<String, HBox> mounted = new HashMap<>();
    private final NotificationState state;
    private volatile TrayIcon tray;
    private volatile String trayOrder;
    private volatile boolean disposed;

    FxNotifications(Stage stage, Consumer<String> open) {
        this.stage = stage; this.open = open;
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
                stage.setIconified(false); stage.show(); stage.requestFocus(); open.accept(trayOrder);
            }));
            SystemTray.getSystemTray().add(icon);
            if (disposed) SystemTray.getSystemTray().remove(icon); else tray = icon;
        } catch (java.awt.AWTException | RuntimeException ignored) { /* In-app feed remains available. */ }
    }
    private void deliver(NotificationState.Notice notice) {
        if (disposed) return;
        if (!notice.sound()) return; // RPC success/backlog remain silent, including desktop chimes.
        boolean background = stage.isIconified() || !stage.isFocused();
        if (background && tray != null) {
            trayOrder = notice.orderId();
            java.awt.EventQueue.invokeLater(() -> {
                if (!disposed && tray != null) tray.displayMessage("MayPos", notice.text(), notice.warning() ? TrayIcon.MessageType.WARNING : TrayIcon.MessageType.INFO);
            });
            // Desktop platforms own their notification sound; do not layer a second local beep.
        } else {
            if (notice.sound()) {
                try { Toolkit.getDefaultToolkit().beep(); } catch (RuntimeException ignored) { }
            }
            if (background) {
                fallback.setText("Không có thông báo desktop: thông báo được giữ tại đây khi quay lại MayPos.");
                fallback.setManaged(true); fallback.setVisible(true);
                stage.setTitle("MayPos — Có thông báo mới");
            }
        }
    }
    @Override public void close() {
        disposed = true;
        java.awt.EventQueue.invokeLater(() -> { if (tray != null) { SystemTray.getSystemTray().remove(tray); tray = null; } });
    }
}
