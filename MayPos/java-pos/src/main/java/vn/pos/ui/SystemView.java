package vn.pos.ui;

import javafx.beans.binding.Bindings;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import vn.pos.api.ApiException;
import vn.pos.dock.DockCard;
import vn.pos.serial.SerialDisplay;
import vn.pos.serial.UartDiscovery;

import java.util.List;

/** Connection signals are independent; an unavailable signal is never promoted by another layer. */
final class SystemView extends ScrollPane {
    static final String TITLE = "Kết nối hệ thống";

    enum Icon {
        SALES("M3 10h18v11H3zM2 10l3-6h14l3 6M8 21v-6h8v6M8 10l1-6m6 0 1 6"),
        ORDERS("M5 3h14v18l-3-2-4 2-4-2-3 2zM8 8h8m-8 4h8m-8 4h4"),
        HISTORY("M3 10a9 9 0 1 1 2 8M3 4v6h6m3-3v5l4 2"),
        MENU("M4 3h12a2 2 0 0 1 2 2v9m-7 7H5a2 2 0 0 1-2-2V4m4 3h7m-7 4h6m1 9 1-4 5-5 3 3-5 5z"),
        ACCOUNT("M16 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0zM4 21v-2a5 5 0 0 1 5-5h6a5 5 0 0 1 5 5v2"),
        KEY("M15 2a6 6 0 0 0-6 7L2 16v5h5v-3h3v-3l3-3a6 6 0 1 0 2-10zm3 5h.01"),
        LOGOUT("M10 3H4v18h6m-1-9h13m-5-5 5 5-5 5"),
        EXIT("M12 2v9M6 5a9 9 0 1 0 12 0"),
        LINK("M10 13l4-4m-5 7-2 2a4 4 0 0 1-6-6l4-4a4 4 0 0 1 6 0m2 0 2-2a4 4 0 0 1 6 6l-4 4a4 4 0 0 1-6 0"),
        API("M8 6l-6 6 6 6m8-12 6 6-6 6m-2-16-4 20"),
        DATABASE("M3 5a9 3 0 1 0 18 0A9 3 0 1 0 3 5v14a9 3 0 0 0 18 0V5M3 12a9 3 0 0 0 18 0"),
        LIVE("M2 12h5l3-8 4 16 3-8h5"),
        MONITOR("M2 3h20v13H2zM12 16v5m-5 0h10"),
        SPEAKER("M3 9h4l6-5v16l-6-5H3zm13 0a4 4 0 0 1 0 6m3-9a8 8 0 0 1 0 12"),
        DOCK("M3 12l2-8h14l2 8v8H3zm0 1h18M7 16h3m4 0h3"),
        CARD("M2 5h20v14H2zm0 5h20M6 15h4m5 0h3");

        private final String path;
        Icon(String path) { this.path = path; }

        Node graphic() {
            SVGPath glyph = new SVGPath(); glyph.setContent(path); glyph.getStyleClass().add("system-glyph");
            var frame = new StackPane(glyph);
            frame.getStyleClass().add("system-icon");
            return frame;
        }
    }

    enum Tone {
        OK("ok"), NOTICE("notice"), DOWN("down"), UNKNOWN("unknown");
        private final PseudoClass css;
        Tone(String css) { this.css = PseudoClass.getPseudoClass(css); }
    }
    private static final Tone[] TONES = Tone.values();

    private final Signal api = new Signal("system-api", Icon.API, "API Supabase", "REST qua HTTPS");
    private final Signal database = new Signal("system-database", Icon.DATABASE, "Cơ sở dữ liệu", "PostgreSQL qua API Supabase");
    private final Signal realtime = new Signal("system-realtime", Icon.LIVE, "Cập nhật bếp", "Supabase Realtime / tien_trinh_bep");
    private final Signal monitor = new Signal("system-tft", Icon.MONITOR, "Màn hình hóa đơn", "STM32 TFT / USB–UART");
    private final Signal speaker = new Signal("system-speaker", Icon.SPEAKER, "Loa chuyển khoản", "ESP32 loa / USB–UART");
    private final Signal sepay = new Signal("system-sepay", Icon.API, "SePay User API v1", "Qua Wi-Fi của ESP32 loa");
    private final Signal dockLink = new Signal("system-dock-link", Icon.DOCK, "Đường truyền dock", "DOCK_01 / Không dùng USB");
    private SerialDisplay.State lastTftResult;

    SystemView(String host, Node checkCloud, Node scan, Node configure, Node dockPanel) {
        setId("system-view");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        getStyleClass().add("content-scroll");
        VBox body = new VBox(20,
                new VBox(5, text(TITLE, "page-title"), text("Theo dõi kết nối từ quầy đến bếp, thiết bị thanh toán và dock thẻ rung.", "muted")),
                section("Dịch vụ đám mây", host, row(checkCloud), cards(api, database, realtime)),
                section("Thiết bị tại quầy", "TFT và loa được nhận diện tự động; không cần chọn cổng COM.", row(scan, configure), cards(monitor, speaker, sepay)),
                section("Dock và thẻ rung", "Java → Supabase → ESP32 dock → UART → STM32 dock → RF → Thẻ 1 / Thẻ 2", dockLink, dockPanel));
        body.getStyleClass().add("system-page");
        setContent(body);
        cloudChecking();
        realtime(false, "Đang kết nối cập nhật bếp…");
    }

    void cloudChecking() {
        api.update(Tone.UNKNOWN, "Chờ kết quả", "Dùng lần đọc đơn phục vụ để kiểm tra REST.");
        database.update(Tone.UNKNOWN, "Chờ kiểm tra", "Chỉ kiểm tra quyền đọc dữ liệu của POS; không ghi đơn.");
    }

    void cloudResult(boolean signedIn, Throwable error, String time, String failureMessage) {
        if (!signedIn) {
            api.update(Tone.NOTICE, "Cần đăng nhập lại", "Phiên POS không còn hiệu lực.");
            database.update(Tone.UNKNOWN, "Chưa xác minh", "Đăng nhập lại để đọc dữ liệu.");
        } else if (error == null) {
            api.update(Tone.OK, "Lần đọc thành công", "REST trả dữ liệu lúc " + time + ".");
            database.update(Tone.OK, "Đọc được dữ liệu", "Đọc đơn phục vụ qua REST lúc " + time + ". Không kiểm tra quyền ghi.");
        } else {
            if (error instanceof ApiException response && response.status() >= 100 && !"SESSION_EXPIRED".equals(response.code())) {
                api.update(response.status() >= 500 ? Tone.DOWN : Tone.NOTICE,
                        "HTTP " + response.status(), "Yêu cầu đọc không thành công lúc " + time + ".");
            } else {
                api.update(Tone.DOWN, "Không xác minh được REST", "Lần kiểm tra lúc " + time + " không có kết quả đọc hợp lệ.");
            }
            database.update(Tone.UNKNOWN, "Chưa xác minh", failureMessage + " Không kết luận database ngừng hoạt động.");
        }
    }

    void realtime(boolean connected, String detail) {
        realtime.update(connected ? Tone.OK : Tone.NOTICE, connected ? "Đã kết nối" : "Chưa kết nối", detail);
    }

    void tft(UartDiscovery.Status device, SerialDisplay.Status frame) {
        if (!device.port().equals(frame.port()) || !device.deviceId().equals(frame.deviceId())) lastTftResult = null;
        else switch (frame.state()) {
            case CONNECTING, DISCONNECTED, CLOSED -> lastTftResult = null;
            case ACKNOWLEDGED, TIMEOUT, NACK -> lastTftResult = frame.state();
            case WAITING_ACK -> { /* Keep the last result during routine heartbeats. */ }
        }
        String connection = identity(device);
        if (device.port().isEmpty()) {
            monitor.update(Tone.NOTICE, "Chưa nhận diện", connection);
        } else if (lastTftResult == SerialDisplay.State.ACKNOWLEDGED) {
            monitor.update(Tone.OK, "Đã nhận ACK SPI", connection + "\nACK không xác nhận hình ảnh trên TFT.");
        } else if (lastTftResult == SerialDisplay.State.TIMEOUT || lastTftResult == SerialDisplay.State.NACK) {
            monitor.update(Tone.DOWN, lastTftResult == SerialDisplay.State.TIMEOUT ? "Quá hạn ACK" : "Firmware từ chối", connection);
        } else {
            monitor.update(Tone.NOTICE, "Đang chờ ACK", connection);
        }
    }

    void speaker(UartDiscovery.Status device, PaymentCoordinator.NotificationStatus status, boolean audioReady) {
        String connection = identity(device);
        if (device.port().isEmpty() || !status.available()) {
            speaker.update(Tone.NOTICE, device.port().isEmpty() ? "Chưa nhận diện" : "Chờ phản hồi UART", connection);
            sepay.update(Tone.UNKNOWN, "Chưa xác minh", "Chờ ESP32 loa phản hồi UART.");
        } else {
            speaker.update(status.wifi() && audioReady ? Tone.OK : Tone.NOTICE, "UART đã phản hồi", connection
                    + "\nWi-Fi: " + (status.wifi() ? "Đã kết nối" : "Chưa kết nối")
                    + "  |  Âm thanh: " + (audioReady ? "Sẵn sàng" : "Chưa sẵn sàng"));
            if (!status.wifi()) sepay.update(Tone.UNKNOWN, "Chưa xác minh", "Loa chưa kết nối Wi-Fi.");
            else sepay.update(status.apiReady() ? Tone.OK : Tone.NOTICE, status.apiReady() ? "Loa báo API sẵn sàng" : "API chưa sẵn sàng",
                    status.apiReady() ? "Không phải xác nhận giao dịch hoặc thanh toán." : "Kiểm tra cấu hình SePay v1 trên loa.");
        }
    }

    void dock(boolean signedIn, boolean readable, List<DockCard> cards, long now) {
        if (!signedIn || !readable) {
            dockLink.update(Tone.UNKNOWN, "Chưa xác minh", signedIn ? "Chưa đọc được snapshot dock qua Supabase." : "Cần phiên POS để đọc snapshot dock.");
        } else if (cards.stream().anyMatch(card -> card.fresh(now))) {
            dockLink.update(Tone.OK, "Có báo cáo mới", "Đã nhận dữ liệu STM32 qua ESP32 và Supabase. Xem RF riêng từng thẻ bên dưới.");
        } else if (cards.isEmpty()) {
            dockLink.update(Tone.NOTICE, "Không thấy khe dock", "API không trả hàng cho DOCK_01. Kiểm tra thiết lập dock và quyền đọc.");
        } else {
            dockLink.update(Tone.NOTICE, "Không có báo cáo mới", "Kiểm tra nguồn, Wi-Fi/HTTPS của ESP32 và UART tới STM32. Snapshot không cho biết chính xác đoạn nào lỗi.");
        }
    }

    private static String identity(UartDiscovery.Status device) {
        if (!device.port().isEmpty()) return "Cổng " + device.port() + "  |  UID " + device.deviceId();
        return device.detail().isEmpty() ? device.state() : device.state() + ": " + device.detail();
    }

    static void showStatus(Region card, Label label, Tone tone, String value) {
        for (Tone state : TONES) card.pseudoClassStateChanged(state.css, state == tone);
        label.setText(value);
    }

    static HBox iconTitle(Icon icon, Node title) {
        HBox line = new HBox(9, icon.graphic(), title);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    private static Label text(String value, String css) {
        Label label = new Label(value);
        label.setWrapText(true);
        label.getStyleClass().add(css);
        return label;
    }

    private static FlowPane row(Node... actions) {
        return new FlowPane(8, 6, actions);
    }

    static FlowPane cards(Region... cards) {
        FlowPane grid = new FlowPane(12, 12, cards);
        var width = Bindings.createDoubleBinding(() -> {
            double available = grid.getWidth();
            int columns = Math.min(cards.length, available >= 900 ? 3 : available >= 570 ? 2 : 1);
            return Math.max(0, (available - (columns - 1) * grid.getHgap()) / columns - 0.5);
        }, grid.widthProperty());
        for (Region card : cards) {
            card.setMinWidth(0);
            card.prefWidthProperty().bind(width);
        }
        return grid;
    }

    private static VBox section(String title, String caption, Node... items) {
        VBox group = new VBox(10, text(title, "section-title"), text(caption, "system-caption"));
        group.getChildren().addAll(items);
        return group;
    }

    private static final class Signal extends VBox {
        private final Label state = text("", "system-badge");
        private final Label detail = text("", "muted");

        Signal(String id, Icon icon, String title, String source) {
            super(8);
            setId(id);
            getStyleClass().add("system-card");
            getChildren().addAll(iconTitle(icon, text(title, "system-card-title")), text(source, "system-caption"), state, detail);
        }

        void update(Tone tone, String value, String description) {
            showStatus(this, state, tone, value);
            detail.setText(description);
        }
    }
}
