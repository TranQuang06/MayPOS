package vn.pos.ui;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import javafx.util.StringConverter;
import vn.pos.Config;
import vn.pos.api.ApiException;
import vn.pos.api.SupabaseClient;
import vn.pos.core.Domain.Category;
import vn.pos.core.Domain.MenuItem;
import vn.pos.core.Domain.Order;
import vn.pos.core.Domain.OrderDetail;
import vn.pos.core.Domain.OrderLine;
import vn.pos.core.Domain.Progress;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Desktop POS: draft state is independent of menu, live orders and the isolated admin session. */
public final class PosWindow implements AutoCloseable {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(VIETNAM);
    private static final int PAGE_SIZE = 20;
    private final Stage stage;
    private final Config config;
    private final SupabaseClient client;
    private final Cart cart = new Cart();
    private final Map<String, Image> images = new HashMap<>();
    private final Set<String> completing = new HashSet<>();
    private final PauseTransition liveDebounce = new PauseTransition(Duration.millis(250));
    private List<Category> categories = List.of();
    private List<MenuItem> menu = List.of();
    private long session;
    private long menuRequest;
    private long orderRequest;
    private long historyRequest;
    private boolean closed;
    private boolean ordersLoading;
    private boolean ordersQueued;
    private Label status;
    private Label liveStatus;
    private Label menuStatus;
    private Label orderStatus;
    private Label historyStatus;
    private BorderPane shell;
    private StackPane workspace;
    private VBox salesView;
    private VBox ordersView;
    private VBox historyView;
    private FlowPane tiles;
    private VBox billLines;
    private VBox orderCards;
    private VBox historyRows;
    private TextField search;
    private ComboBox<Category> category;
    private TextArea note;
    private Label total;
    private Label billState;
    private Button pay;
    private Button newOrder;
    private Button cancelDraft;
    private DatePicker historyDate;
    private TextField historySearch;
    private Button previousPage;
    private Button nextPage;
    private Label pageLabel;
    private int page;
    private Stage adminStage;
    private SupabaseClient admin;
    private long adminEpoch;
    private VBox adminContent;
    private Label adminStatus;
    private List<MenuItem> adminMenu = List.of();
    private List<Category> adminCategories = List.of();

    public PosWindow(Stage stage, Config config) {
        this.stage = Objects.requireNonNull(stage);
        this.config = Objects.requireNonNull(config);
        client = new SupabaseClient(config);
        stage.setTitle("MayPos — Thu ngân");
        stage.setMinWidth(1160);
        stage.setMinHeight(720);
        stage.setOnCloseRequest(event -> {
            if (cart.state() == Cart.State.PENDING || cart.state() == Cart.State.UNKNOWN) {
                event.consume();
                alert(stage, "Chưa xác định thanh toán", "Giữ ứng dụng mở và thử lại cùng lần thanh toán để tránh tạo đơn trùng.");
            } else if (cart.isEditable() && (!cart.isEmpty() || !cart.note().isEmpty()) && !confirm(stage, "Thoát MayPos?", "Đơn nháp chỉ nằm trong bộ nhớ và sẽ bị bỏ.")) {
                event.consume();
            } else close();
        });
        liveDebounce.setOnFinished(event -> { if (!closed && client.isLoggedIn() && shell != null) refreshOrders(); });
    }

    public void show() {
        showLogin();
        stage.show();
    }

    private void install(Node root, double width, double height) {
        Scene scene = new Scene((javafx.scene.Parent) root, width, height);
        scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/vn/pos/pos.css")).toExternalForm());
        stage.setScene(scene);
    }

    private void showLogin() {
        shell = null;
        VBox brand = new VBox(16, label("MayPos", "brand-title"), label("Quầy thu ngân", "brand-subtitle"),
                label("Tạo đơn · Xác nhận thanh toán\nTheo dõi bếp · Giao món", "brand-copy"));
        brand.getStyleClass().add("login-brand");
        brand.setPrefWidth(360);
        brand.setAlignment(Pos.CENTER_LEFT);
        TextField email = new TextField(config.posEmail());
        email.setId("login-email");
        email.setPromptText("Email tài khoản POS");
        PasswordField password = new PasswordField();
        password.setId("login-password");
        password.setPromptText("Mật khẩu");
        Label error = label("Đăng nhập tài khoản POS để mở ca làm việc.", "muted");
        error.setId("status-message");
        error.setWrapText(true);
        Button login = button("Đăng nhập", "primary", () -> {});
        login.setId("login-button");
        login.setMaxWidth(Double.MAX_VALUE);
        VBox form = new VBox(12, label("Bắt đầu bán hàng", "page-title"), field("Email", email), field("Mật khẩu", password), login, error);
        form.getStyleClass().add("login-form");
        form.setMaxWidth(430);
        StackPane formArea = new StackPane(form);
        HBox.setHgrow(formArea, Priority.ALWAYS);
        HBox root = new HBox(brand, formArea);
        root.getStyleClass().add("login-root");
        login.setOnAction(event -> {
            String address = email.getText().strip();
            if (!allowedPrimary(address)) { error.setText("Chỉ dùng email POS hoặc quản trị đã cấu hình; không dùng tài khoản bếp."); return; }
            if (password.getText().isEmpty()) { error.setText("Nhập mật khẩu để đăng nhập."); return; }
            String secret = password.getText();
            password.clear();
            email.setDisable(true); password.setDisable(true); login.setDisable(true);
            error.setText("Đang đăng nhập…");
            long epoch = ++session;
            client.login(address, secret).whenComplete((ignored, failure) -> fx(() -> {
                if (!valid(epoch)) return;
                if (failure != null) {
                    email.setDisable(false); password.setDisable(false); login.setDisable(false);
                    error.setText(message(failure)); password.requestFocus();
                } else buildWorkspace();
            }));
        });
        password.setOnAction(event -> login.fire());
        login.setDefaultButton(true);
        install(root, 1200, 800);
    }

    private boolean allowedPrimary(String email) {
        return email.equalsIgnoreCase(config.posEmail()) || email.equalsIgnoreCase(config.adminEmail());
    }

    private void buildWorkspace() {
        shell = new BorderPane();
        shell.getStyleClass().add("app-shell");
        Label brand = label("MayPos", "nav-brand");
        Button sales = button("Bán hàng", "nav-button", () -> navigate(salesView));
        Button orders = button("Đơn đang phục vụ", "nav-button", () -> { navigate(ordersView); refreshOrders(); });
        Button history = button("Lịch sử", "nav-button", () -> { navigate(historyView); loadHistory(); });
        Button management = button("Quản trị menu", "nav-button", this::openAdmin);
        Button reauth = button("Đăng nhập lại POS", "nav-secondary", this::reauthenticate);
        Button logout = button("Đăng xuất", "nav-secondary", this::logout);
        Region gap = new Region(); VBox.setVgrow(gap, Priority.ALWAYS);
        liveStatus = label("Trực tiếp: đang kết nối…", "live-status");
        liveStatus.setWrapText(true);
        Label account = label(client.currentEmail(), "nav-account"); account.setWrapText(true);
        VBox navigation = new VBox(8, brand, sales, orders, history, management, gap, liveStatus, account, reauth, logout);
        navigation.getStyleClass().add("navigation");
        navigation.setPrefWidth(206);
        for (Node node : navigation.getChildren()) if (node instanceof Button b) b.setMaxWidth(Double.MAX_VALUE);
        shell.setLeft(navigation);
        status = label("", "status-message"); status.setId("status-message"); status.setWrapText(true);
        BorderPane.setMargin(status, new Insets(8, 24, 12, 24)); shell.setBottom(status);
        workspace = new StackPane(); workspace.setPadding(new Insets(24)); shell.setCenter(workspace);
        createSales(); createOrders(); createHistory(); navigate(salesView);
        install(shell, 1360, 860);
        renderCart(); refreshMenu(); refreshOrders();
        long epoch = session;
        client.subscribe(() -> fx(() -> { if (valid(epoch)) liveDebounce.playFromStart(); }),
                text -> fx(() -> { if (valid(epoch) && liveStatus != null) liveStatus.setText("Trực tiếp: " + text); }))
                .whenComplete((ignored, failure) -> fx(() -> {
                    if (valid(epoch) && failure != null) liveStatus.setText("Trực tiếp gián đoạn — dùng Làm mới. " + message(failure));
                }));
    }

    private void navigate(Node view) {
        workspace.getChildren().setAll(view);
        status.setText("");
    }

    private void createSales() {
        search = new TextField(); search.setPromptText("Tìm tên món hoặc mã món"); search.setId("menu-search");
        HBox.setHgrow(search, Priority.ALWAYS);
        category = new ComboBox<>(); category.setPrefWidth(210); category.setConverter(categoryConverter());
        category.setPromptText("Tất cả danh mục");
        search.textProperty().addListener((obs, old, value) -> renderMenu());
        category.valueProperty().addListener((obs, old, value) -> renderMenu());
        Button refresh = button("Làm mới menu", "secondary", this::refreshMenu);
        HBox filters = new HBox(8, search, category, refresh);
        menuStatus = label("Đang tải menu…", "muted");
        tiles = new FlowPane(16, 16); tiles.setPadding(new Insets(0, 0, 16, 0));
        ScrollPane menuScroll = scroll(tiles); VBox.setVgrow(menuScroll, Priority.ALWAYS);
        VBox catalog = new VBox(16, label("Bán hàng", "page-title"), filters, menuStatus, menuScroll);
        HBox.setHgrow(catalog, Priority.ALWAYS);
        billLines = new VBox(8);
        ScrollPane billScroll = scroll(billLines); VBox.setVgrow(billScroll, Priority.ALWAYS);
        note = new TextArea(); note.setPromptText("Ghi chú chung cho bếp"); note.setPrefRowCount(3); note.setWrapText(true); note.setId("cart-note");
        note.setTextFormatter(new TextFormatter<String>(change -> change.getControlNewText().codePointCount(0, change.getControlNewText().length()) <= 2000 ? change : null));
        note.textProperty().addListener((obs, old, value) -> {
            if (cart.isEditable()) {
                cart.setNote(value);
                if (cancelDraft != null) cancelDraft.setDisable(cart.isEmpty() && value.isEmpty());
            }
        });
        total = label("", "bill-total"); total.setId("cart-total");
        billState = label("Đơn nháp", "bill-state"); billState.setWrapText(true);
        pay = button("Xác nhận đã nhận tiền", "primary pay-button", this::submitPayment); pay.setId("pay-button");
        newOrder = button("Đơn mới", "primary", () -> { cart.newOrder(); renderCart(); status.setText("Đã mở đơn nháp mới."); });
        cancelDraft = button("Bỏ đơn nháp", "danger-link", () -> {
            if (confirm(stage, "Bỏ đơn nháp?", "Các món và ghi chú chưa thanh toán sẽ bị bỏ.")) { cart.clearDraft(); renderCart(); }
        });
        pay.setMaxWidth(Double.MAX_VALUE); newOrder.setMaxWidth(Double.MAX_VALUE);
        VBox bill = new VBox(12, label("Phiếu tính tiền", "section-title"), billState, billScroll, field("Ghi chú", note), new Separator(),
                label("Tổng thanh toán", "muted"), total, pay, newOrder, cancelDraft);
        bill.getStyleClass().add("bill"); bill.setMinWidth(342); bill.setPrefWidth(366); bill.setMaxWidth(366);
        HBox columns = new HBox(24, catalog, bill); VBox.setVgrow(columns, Priority.ALWAYS);
        salesView = new VBox(columns);
    }

    private record Catalog(List<Category> categories, List<MenuItem> items) {}

    private void refreshMenu() {
        long epoch = session, request = ++menuRequest;
        menuStatus.setText("Đang tải menu…");
        client.categories().thenCombine(client.menu(), Catalog::new).whenComplete((snapshot, failure) -> fx(() -> {
            if (!valid(epoch) || request != menuRequest) return;
            if (failure != null) { menuStatus.setText("Không tải được menu. " + message(failure)); return; }
            categories = snapshot.categories().stream().sorted(Comparator.comparingInt(Category::order).thenComparing(Category::name)).toList();
            menu = List.copyOf(snapshot.items());
            String chosen = category.getValue() == null ? null : category.getValue().id();
            List<Category> choices = new ArrayList<>(); choices.add(new Category(null, "Tất cả danh mục", 0)); choices.addAll(categories);
            category.getItems().setAll(choices);
            category.setValue(choices.stream().filter(value -> Objects.equals(chosen, value.id())).findFirst().orElse(choices.get(0)));
            renderMenu();
        }));
    }

    private void renderMenu() {
        if (tiles == null) return;
        String query = normalized(search.getText());
        String selected = category.getValue() == null ? null : category.getValue().id();
        List<MenuItem> shown = menu.stream().filter(MenuItem::visible)
                .filter(item -> selected == null || selected.equals(item.categoryId()))
                .filter(item -> normalized(item.name() + " " + item.code()).contains(query))
                .sorted(Comparator.comparing(MenuItem::name).thenComparing(MenuItem::code)).toList();
        tiles.getChildren().clear();
        for (MenuItem item : shown) {
            Image image = localImage(item.image());
            StackPane picture = new StackPane(); picture.getStyleClass().add("dish-image"); picture.setPrefSize(174, 108);
            if (image != null) {
                ImageView view = new ImageView(image); view.setFitWidth(174); view.setFitHeight(108); view.setPreserveRatio(true);
                picture.getChildren().add(view);
            } else {
                Label dish = label(item.name(), "dish-fallback"); dish.setWrapText(true); dish.setMaxWidth(152); picture.getChildren().add(dish);
            }
            Label name = label(item.name(), "dish-name"); name.setWrapText(true); name.setMinHeight(42);
            VBox body = new VBox(8, picture, name, label(item.code(), "dish-code"), label(money(item.price()), "dish-price"));
            Button tile = new Button(); tile.setGraphic(body); tile.getStyleClass().add("menu-tile"); tile.setPrefWidth(194);
            tile.setAccessibleText("Thêm " + item.name() + ", " + money(item.price()));
            tile.setDisable(!cart.isEditable());
            tile.setOnAction(event -> attempt(() -> { cart.add(item); renderCart(); }));
            tiles.getChildren().add(tile);
        }
        menuStatus.setText(shown.isEmpty() ? "Không có món phù hợp. Đổi từ khóa hoặc danh mục; dùng Làm mới menu để tải lại." : shown.size() + " món đang bán");
    }

    private void renderCart() {
        billLines.getChildren().clear();
        boolean editable = cart.isEditable();
        for (OrderLine line : cart.lines()) {
            Label name = label(line.name(), "line-name"); name.setWrapText(true); name.setMaxWidth(Double.MAX_VALUE); HBox.setHgrow(name, Priority.ALWAYS);
            Button remove = button("Xóa", "danger-link", () -> { cart.remove(line.code()); renderCart(); }); remove.setDisable(!editable);
            HBox heading = new HBox(8, name, remove);
            Button minus = button("−", "quantity", () -> attempt(() -> { cart.setQuantity(line.code(), line.quantity() - 1); renderCart(); }));
            Button plus = button("+", "quantity", () -> attempt(() -> { cart.setQuantity(line.code(), line.quantity() + 1); renderCart(); }));
            minus.setDisable(!editable || line.quantity() <= 1); plus.setDisable(!editable || line.quantity() >= 9999);
            TextField quantity = new TextField(Integer.toString(line.quantity())); quantity.setPrefWidth(64); quantity.setMaxWidth(64); quantity.setDisable(!editable);
            quantity.setAccessibleText("Số lượng " + line.name());
            quantity.setTextFormatter(new TextFormatter<String>(change -> change.getControlNewText().matches("[0-9]{0,4}") ? change : null));
            Runnable commit = () -> {
                if (!cart.isEditable()) return;
                try { cart.setQuantity(line.code(), Integer.parseInt(quantity.getText())); renderCart(); }
                catch (RuntimeException failure) { quantity.setText(Integer.toString(line.quantity())); status.setText(message(failure)); }
            };
            quantity.setOnAction(event -> commit.run());
            quantity.focusedProperty().addListener((obs, old, focused) -> { if (!focused && !quantity.getText().equals(Integer.toString(line.quantity()))) commit.run(); });
            Region space = new Region(); HBox.setHgrow(space, Priority.ALWAYS);
            HBox amounts = new HBox(6, minus, quantity, plus, space, label(money(line.price().multiply(BigDecimal.valueOf(line.quantity()))), "line-total"));
            amounts.setAlignment(Pos.CENTER_LEFT);
            VBox row = new VBox(6, heading, label(money(line.price()) + " / món", "muted"), amounts); row.getStyleClass().add("bill-line");
            billLines.getChildren().add(row);
        }
        if (cart.isEmpty()) billLines.getChildren().add(label("Chọn món bên trái để bắt đầu đơn.", "empty-state"));
        note.setDisable(!editable); note.setText(cart.note());
        total.setText(money(cart.state() == Cart.State.PAID ? cart.receipt().total() : cart.total()));
        billState.getStyleClass().removeAll("paid-state", "warning-state");
        switch (cart.state()) {
            case DRAFT -> { billState.setText("Đơn nháp · chưa gửi bếp"); pay.setText("Xác nhận đã nhận tiền"); }
            case PENDING -> { billState.setText("Đang xác nhận thanh toán…\nGiữ nguyên đơn, không đóng ứng dụng."); pay.setText("Đang xác nhận…"); billState.getStyleClass().add("warning-state"); }
            case UNKNOWN -> { billState.setText("Chưa rõ kết quả thanh toán. Đơn vẫn khóa. Thử lại cùng mã xác nhận để lấy kết quả, không thu tiền lần nữa.\n" + cart.payment().confirmation()); pay.setText("Thử lại cùng thanh toán"); billState.getStyleClass().add("warning-state"); }
            case PAID -> { billState.setText("Đã thanh toán · " + cart.receipt().code() + "\nĐơn đã gửi bếp. Có thể mở Đơn mới ngay."); pay.setText("Đã thanh toán"); billState.getStyleClass().add("paid-state"); }
        }
        pay.setDisable(cart.isEmpty() || cart.state() == Cart.State.PENDING || cart.state() == Cart.State.PAID);
        showNode(newOrder, cart.state() == Cart.State.PAID);
        cancelDraft.setDisable(!editable || (cart.isEmpty() && cart.note().isEmpty()));
        if (tiles != null) for (Node tile : tiles.getChildren()) tile.setDisable(!editable);
    }

    private void submitPayment() {
        if (cart.state() == Cart.State.DRAFT && !confirm(stage, "Xác nhận đã nhận tiền?", "Chỉ xác nhận khi đã kiểm tra nhận đủ " + money(cart.total()) + ". Đơn sẽ được khóa và gửi bếp.")) return;
        Cart.Payment payment;
        try { payment = cart.beginPayment(); } catch (RuntimeException failure) { status.setText(message(failure)); return; }
        renderCart(); status.setText("Đang gửi xác nhận thanh toán…");
        long epoch = session;
        client.pay(payment.confirmation(), payment.lines(), payment.note()).whenComplete((result, failure) -> fx(() -> {
            if (!valid(epoch)) return;
            if (failure != null) {
                Throwable cause = unwrap(failure);
                cart.paymentFailed(!(cause instanceof ApiException api) || api.outcomeUnknown());
                status.setText(message(failure));
            } else {
                try {
                    cart.paymentSucceeded(result);
                    status.setText("Đã thanh toán " + result.code() + " · " + money(result.total()));
                    refreshOrders();
                } catch (RuntimeException invalid) {
                    cart.paymentFailed(true);
                    status.setText("Kết quả chưa khớp lần xác nhận. Giữ nguyên đơn và thử lại cùng thanh toán.");
                }
            }
            renderCart();
        }));
    }

    private void createOrders() {
        orderStatus = label("", "muted");
        Button refresh = button("Làm mới", "secondary", this::refreshOrders);
        orderCards = new VBox(16); ScrollPane list = scroll(orderCards); VBox.setVgrow(list, Priority.ALWAYS);
        ordersView = new VBox(16, heading("Đơn đang phục vụ", refresh), label("Giao món và hoàn tất thủ công khi bếp đã làm xong.", "muted"), orderStatus, list);
    }

    private void refreshOrders() {
        if (ordersLoading) { ordersQueued = true; return; }
        ordersLoading = true;
        long epoch = session, request = ++orderRequest;
        orderStatus.setText("Đang tải đơn đang phục vụ…");
        client.activeOrders().whenComplete((orders, failure) -> fx(() -> {
            if (!valid(epoch) || request != orderRequest) return;
            ordersLoading = false;
            if (failure != null) orderStatus.setText("Không tải được đơn. Dữ liệu đang hiển thị có thể đã cũ. " + message(failure));
            else {
                List<OrderDetail> sorted = orders.stream().sorted(Comparator
                        .comparing((OrderDetail detail) -> !"BEP_DA_XONG".equals(detail.order().status()))
                        .thenComparing(detail -> detail.order().createdAt(), Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(detail -> detail.order().code())).toList();
                orderCards.getChildren().clear();
                for (OrderDetail detail : sorted) orderCards.getChildren().add(orderCard(detail));
                if (sorted.isEmpty()) orderCards.getChildren().add(label("Không có đơn đang phục vụ. Đơn mới sẽ xuất hiện sau thanh toán.", "empty-state"));
                orderStatus.setText(sorted.size() + " đơn · cập nhật " + TIME.format(Instant.now()));
            }
            if (ordersQueued) { ordersQueued = false; refreshOrders(); }
        }));
    }

    private Node orderCard(OrderDetail detail) {
        Order order = detail.order();
        boolean ready = "BEP_DA_XONG".equals(order.status());
        Label badge = label(ready ? "Bếp đã xong" : detail.progress() != null && detail.progress().receivedAt() != null ? "Bếp đã nhận" : "Chờ bếp nhận", ready ? "badge badge-ready" : "badge");
        HBox header = heading(order.code(), badge);
        VBox card = new VBox(10, header, label("Tạo lúc " + time(order.createdAt()) + " · " + money(order.total()), "muted"), linesView(detail.lines()),
                label(order.note().isBlank() ? "Không có ghi chú" : "Ghi chú: " + order.note(), "order-note"), progressView(detail.progress()));
        Button complete = button(completing.contains(order.code()) ? "Đang hoàn tất…" : "Đã giao món · Hoàn tất", "primary", () -> {});
        complete.setOnAction(event -> completeOrder(order, complete));
        complete.setDisable(!ready || completing.contains(order.code()));
        card.getChildren().add(complete);
        card.getStyleClass().add("order-card");
        if (ready) card.getStyleClass().add("ready-card");
        return card;
    }

    private void completeOrder(Order order, Button button) {
        if (completing.contains(order.code()) || !"BEP_DA_XONG".equals(order.status())) return;
        if (!confirm(stage, "Hoàn tất " + order.code() + "?", "Xác nhận đã giao đủ món cho khách. Không thực hiện gọi khách hoặc điều khiển thiết bị.")) return;
        completing.add(order.code());
        button.setDisable(true);
        button.setText("Đang hoàn tất…");
        long epoch = session;
        client.complete(order.code()).whenComplete((ignored, failure) -> fx(() -> {
            if (!valid(epoch)) return;
            completing.remove(order.code());
            button.setDisable(false);
            button.setText("Đã giao món · Hoàn tất");
            status.setText(failure == null ? "Đã hoàn tất " + order.code() : "Chưa xác nhận hoàn tất " + order.code() + ". " + message(failure));
            refreshOrders();
        }));
    }

    private void createHistory() {
        historyDate = new DatePicker(LocalDate.now(VIETNAM)); historyDate.setPrefWidth(165);
        historyDate.setEditable(false);
        historyDate.setConverter(new StringConverter<>() {
            final DateTimeFormatter format = DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT);
            @Override public String toString(LocalDate value) { return value == null ? "" : format.format(value); }
            @Override public LocalDate fromString(String text) { return text == null || text.isBlank() ? null : LocalDate.parse(text, format); }
        });
        historySearch = new TextField(); historySearch.setPromptText("Tìm mã đơn"); HBox.setHgrow(historySearch, Priority.ALWAYS);
        Button find = button("Tìm đơn", "primary", () -> { page = 0; loadHistory(); });
        historySearch.setOnAction(event -> find.fire());
        historyDate.valueProperty().addListener((obs, old, value) -> { page = 0; if (historyView != null) loadHistory(); });
        historyStatus = label("", "muted");
        historyRows = new VBox(8); ScrollPane list = scroll(historyRows); VBox.setVgrow(list, Priority.ALWAYS);
        previousPage = button("Trang trước", "secondary", () -> { if (page > 0) { page--; loadHistory(); } });
        nextPage = button("Trang sau", "secondary", () -> { page++; loadHistory(); });
        pageLabel = label("Trang 1", "muted");
        HBox paging = new HBox(12, previousPage, pageLabel, nextPage); paging.setAlignment(Pos.CENTER_RIGHT);
        historyView = new VBox(16, label("Lịch sử đơn", "page-title"), label("Theo ngày tạo đơn tại Việt Nam. Mở đơn để xem snapshot đã lưu.", "muted"),
                new HBox(8, historyDate, historySearch, find), historyStatus, list, paging);
    }

    private void loadHistory() {
        long epoch = session, request = ++historyRequest;
        if (historyDate.getValue() == null) { historyRows.getChildren().clear(); historyStatus.setText("Chọn ngày cần xem."); return; }
        int requestedPage = page;
        previousPage.setDisable(true); nextPage.setDisable(true); historyStatus.setText("Đang tải lịch sử…");
        historyRows.getChildren().clear();
        client.history(historyDate.getValue(), historySearch.getText().strip(), requestedPage, PAGE_SIZE).whenComplete((orders, failure) -> fx(() -> {
            if (!valid(epoch) || request != historyRequest) return;
            previousPage.setDisable(page <= 0);
            if (failure != null) { historyStatus.setText("Không tải được lịch sử. " + message(failure)); return; }
            nextPage.setDisable(orders.size() < PAGE_SIZE);
            pageLabel.setText("Trang " + (requestedPage + 1)); historyRows.getChildren().clear();
            for (Order order : orders) {
                Button detail = button("Chi tiết", "secondary", () -> openDetail(order));
                VBox identity = new VBox(4, label(order.code(), "section-title"), label(time(order.createdAt()) + " · " + statusName(order.status()), "muted"));
                HBox.setHgrow(identity, Priority.ALWAYS);
                HBox row = new HBox(16, identity, label(money(order.total()), "line-total"), detail); row.setAlignment(Pos.CENTER_LEFT); row.getStyleClass().add("history-row");
                historyRows.getChildren().add(row);
            }
            if (orders.isEmpty()) historyRows.getChildren().add(label("Không có đơn trong trang này. Đổi ngày, mã tìm kiếm hoặc về trang trước.", "empty-state"));
            historyStatus.setText(orders.size() + " đơn trong trang · ngày " + historyDate.getConverter().toString(historyDate.getValue()));
        }));
    }

    private void openDetail(Order order) {
        Dialog<Void> dialog = new Dialog<>(); dialog.initOwner(stage); dialog.setTitle("Chi tiết " + order.code());
        style(dialog); dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        VBox body = new VBox(12, label("Đang tải chi tiết…", "muted")); body.setPrefWidth(550); body.setPadding(new Insets(16));
        ScrollPane detailScroll = scroll(body); detailScroll.setPrefViewportHeight(560);
        dialog.getDialogPane().setContent(detailScroll);
        long epoch = session;
        client.detail(order.id()).whenComplete((detail, failure) -> fx(() -> {
            if (!valid(epoch) || !dialog.isShowing()) return;
            body.getChildren().clear();
            if (failure != null) { body.getChildren().add(label(message(failure), "error-text")); return; }
            Order saved = detail.order();
            body.getChildren().addAll(label(saved.code(), "page-title"), label(statusName(saved.status()), "badge"),
                    label("Tạo: " + time(saved.createdAt()) + "\nThanh toán: " + time(saved.paidAt()) + "\nHoàn tất: " + time(saved.completedAt()), "muted"),
                    linesView(detail.lines()), new Separator(), label("Tổng đã lưu: " + money(saved.total()), "bill-total"),
                    label("Ghi chú: " + (saved.note().isBlank() ? "Không có" : saved.note()), "order-note"), progressView(detail.progress()));
        }));
        dialog.show();
    }

    private Node linesView(List<OrderLine> lines) {
        VBox result = new VBox(6);
        for (OrderLine line : lines) {
            Label name = label(line.quantity() + " × " + line.name(), "line-name"); name.setWrapText(true); HBox.setHgrow(name, Priority.ALWAYS);
            HBox row = new HBox(12, name, label(money(line.price().multiply(BigDecimal.valueOf(line.quantity()))), "line-total"));
            result.getChildren().add(row);
        }
        return result;
    }

    private Node progressView(Progress progress) {
        String text = progress == null ? "Bếp: chưa có tiến trình" : "Bếp nhận: " + time(progress.receivedAt()) + "\nBếp xong: " + time(progress.doneAt())
                + (progress.endedAt() == null ? "" : "\nKết thúc: " + time(progress.endedAt()));
        return label(text, "progress-text");
    }

    private void logout() {
        if (cart.state() == Cart.State.PENDING || cart.state() == Cart.State.UNKNOWN) {
            status.setText("Không đăng xuất khi thanh toán chưa rõ kết quả. Thử lại cùng thanh toán; có thể dùng Đăng nhập lại POS nếu phiên đã hết hạn."); return;
        }
        if ((!cart.isEmpty() || !cart.note().isEmpty()) && cart.isEditable() && !confirm(stage, "Đăng xuất và bỏ nháp?", "Đơn nháp chưa thanh toán sẽ bị bỏ.")) return;
        closeAdmin(); liveDebounce.stop(); client.unsubscribe();
        long epoch = ++session; ++orderRequest; ordersLoading = false; ordersQueued = false;
        shell.setDisable(true);
        client.logout().whenComplete((ignored, failure) -> fx(() -> {
            if (!valid(epoch)) return;
            if (cart.state() == Cart.State.PAID) cart.newOrder(); else cart.clearDraft();
            menu = List.of(); categories = List.of(); images.clear(); completing.clear();
            showLogin();
        }));
    }

    private void reauthenticate() {
        if (cart.state() == Cart.State.PENDING) { status.setText("Chờ yêu cầu thanh toán hiện tại kết thúc trước khi đăng nhập lại."); return; }
        Dialog<Void> dialog = new Dialog<>(); dialog.initOwner(stage); dialog.setTitle("Đăng nhập lại POS — giữ nguyên đơn"); style(dialog);
        TextField email = new TextField(client.currentEmail() == null ? config.posEmail() : client.currentEmail());
        PasswordField password = new PasswordField(); Label result = label("Đơn hiện tại và mã xác nhận được giữ nguyên.", "muted");
        Button submit = button("Đăng nhập lại", "primary", () -> {});
        VBox body = new VBox(12, field("Email POS / quản trị", email), field("Mật khẩu", password), submit, result); body.setPrefWidth(420); body.setPadding(new Insets(16));
        dialog.getDialogPane().setContent(body); dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        Button closeButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.CLOSE);
        long epoch = session;
        submit.setOnAction(event -> {
            if (!allowedPrimary(email.getText().strip())) { result.setText("Email không nằm trong cấu hình POS/quản trị."); return; }
            if (password.getText().isEmpty()) { result.setText("Nhập mật khẩu."); return; }
            String secret = password.getText(); password.clear(); submit.setDisable(true); closeButton.setDisable(true); email.setDisable(true); password.setDisable(true);
            dialog.setOnCloseRequest(e -> { if (submit.isDisabled()) e.consume(); });
            client.login(email.getText().strip(), secret).whenComplete((ignored, failure) -> fx(() -> {
                if (!valid(epoch) || !dialog.isShowing()) return;
                submit.setDisable(false); closeButton.setDisable(false); email.setDisable(false); password.setDisable(false);
                if (failure != null) result.setText(message(failure));
                else {
                    dialog.close(); status.setText("Đã đăng nhập lại. Đơn và mã xác nhận không thay đổi.");
                    client.subscribe(() -> fx(() -> { if (valid(epoch)) liveDebounce.playFromStart(); }),
                            text -> fx(() -> { if (valid(epoch)) liveStatus.setText("Trực tiếp: " + text); }));
                    refreshOrders(); refreshMenu();
                }
            }));
        });
        password.setOnAction(event -> submit.fire()); dialog.show();
    }

    private void openAdmin() {
        if (adminStage != null) { adminStage.toFront(); return; }
        admin = new SupabaseClient(config);
        long epoch = ++adminEpoch;
        adminStage = new Stage(); adminStage.initOwner(stage); adminStage.initModality(Modality.WINDOW_MODAL);
        adminStage.setTitle("MayPos — Quản trị menu"); adminStage.setMinWidth(760); adminStage.setMinHeight(570);
        adminStage.setOnCloseRequest(event -> closeAdmin());
        PasswordField password = new PasswordField(); password.setPromptText("Mật khẩu quản trị");
        TextField email = new TextField(config.adminEmail()); email.setEditable(false);
        adminStatus = label("Phiên quản trị riêng, không thay đổi phiên POS hoặc đơn nháp.", "muted");
        Button login = button("Đăng nhập quản trị", "primary", () -> {});
        Button cancel = button("Quay lại POS", "secondary", this::closeAdmin);
        adminContent = new VBox(16, label("Quản trị menu", "page-title"), field("Tài khoản quản trị", email), field("Mật khẩu", password), login, cancel, adminStatus);
        adminContent.setPadding(new Insets(32));
        adminStage.setScene(adminScene(adminContent)); adminStage.show();
        login.setOnAction(event -> {
            if (password.getText().isEmpty()) { adminStatus.setText("Nhập mật khẩu quản trị."); return; }
            String secret = password.getText(); password.clear(); login.setDisable(true); password.setDisable(true);
            SupabaseClient connection = admin;
            connection.login(config.adminEmail(), secret).whenComplete((ignored, failure) -> fx(() -> {
                if (!validAdmin(epoch, connection)) return;
                login.setDisable(false); password.setDisable(false);
                if (failure != null) { adminStatus.setText(message(failure)); return; }
                if (!config.adminEmail().equalsIgnoreCase(connection.currentEmail())) {
                    adminStatus.setText("Phiên không thuộc tài khoản quản trị đã cấu hình."); closeAdmin(); return;
                }
                buildAdmin();
            }));
        });
        password.setOnAction(event -> login.fire());
    }

    private Scene adminScene(Node root) {
        Scene scene = new Scene((javafx.scene.Parent) root, 980, 720);
        scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/vn/pos/pos.css")).toExternalForm());
        return scene;
    }

    private void buildAdmin() {
        adminStatus = label("Đang tải menu quản trị…", "muted");
        Button add = button("Thêm món", "primary", () -> editItem(null));
        Button groups = button("Danh mục", "secondary", this::manageCategories);
        Button refresh = button("Làm mới", "secondary", this::reloadAdmin);
        Button logout = button("Thoát quản trị", "secondary", this::closeAdmin);
        HBox controls = new HBox(8, add, groups, refresh, logout);
        Label account = label("Phiên quản trị: " + config.adminEmail() + "\nMọi thay đổi phải được máy chủ chấp nhận; đơn đã chọn giữ nguyên giá.", "muted");
        adminContent = new VBox(16, label("Quản trị menu", "page-title"), account, controls, adminStatus);
        adminContent.setPadding(new Insets(24));
        adminStage.setScene(adminScene(adminContent)); reloadAdmin();
    }

    private void reloadAdmin() {
        if (admin == null) return;
        SupabaseClient connection = admin; long epoch = adminEpoch;
        adminStatus.setText("Đang tải menu quản trị…"); adminContent.setDisable(true);
        connection.categories().thenCombine(connection.menu(), Catalog::new).whenComplete((snapshot, failure) -> fx(() -> {
            if (!validAdmin(epoch, connection)) return;
            adminContent.setDisable(false);
            if (failure != null) { adminStatus.setText(message(failure)); return; }
            adminCategories = snapshot.categories().stream().sorted(Comparator.comparingInt(Category::order).thenComparing(Category::name)).toList();
            adminMenu = snapshot.items().stream().sorted(Comparator.comparing(MenuItem::name).thenComparing(MenuItem::code)).toList();
            while (adminContent.getChildren().size() > 4) adminContent.getChildren().remove(4);
            TextField filter = new TextField(); filter.setPromptText("Tìm món theo tên hoặc mã (gồm món đang ẩn)");
            VBox rows = new VBox(8); ScrollPane list = scroll(rows); VBox.setVgrow(list, Priority.ALWAYS);
            Runnable render = () -> {
                rows.getChildren().clear(); String query = normalized(filter.getText());
                for (MenuItem item : adminMenu) {
                    if (!normalized(item.code() + " " + item.name()).contains(query)) continue;
                    Label name = label(item.name() + "  ·  " + item.code(), "line-name"); name.setWrapText(true);
                    String group = adminCategories.stream().filter(c -> c.id().equals(item.categoryId())).map(Category::name).findFirst().orElse(item.categoryId());
                    VBox identity = new VBox(4, name, label(group + " · " + money(item.price()) + (item.visible() ? " · Đang bán" : " · Đang ẩn"), "muted")); HBox.setHgrow(identity, Priority.ALWAYS);
                    Button edit = button("Sửa", "secondary", () -> editItem(item));
                    Button visible = button(item.visible() ? "Ẩn món" : "Hiện món", "secondary", () -> toggleItem(item));
                    HBox row = new HBox(12, identity, edit, visible); row.setAlignment(Pos.CENTER_LEFT); row.getStyleClass().add("history-row"); rows.getChildren().add(row);
                }
                if (rows.getChildren().isEmpty()) rows.getChildren().add(label("Chưa có món phù hợp. Dùng Thêm món hoặc đổi từ khóa.", "empty-state"));
            };
            filter.textProperty().addListener((obs, old, value) -> render.run()); render.run();
            adminContent.getChildren().addAll(filter, list);
            adminStatus.setText(adminMenu.size() + " món · " + adminCategories.size() + " danh mục. Quyền ghi do máy chủ kiểm tra.");
        }));
    }

    private void toggleItem(MenuItem item) {
        if (!confirm(adminStage, item.visible() ? "Ẩn " + item.name() + "?" : "Hiện " + item.name() + "?", "Không thay đổi các snapshot đã có trong đơn.")) return;
        SupabaseClient connection = admin; long epoch = adminEpoch; adminContent.setDisable(true);
        connection.saveItem(new MenuItem(item.code(), item.categoryId(), item.name(), item.price(), item.image(), !item.visible()))
                .whenComplete((saved, failure) -> fx(() -> {
                    if (!validAdmin(epoch, connection)) return;
                    adminContent.setDisable(false);
                    if (failure != null) adminStatus.setText(message(failure));
                    else { refreshMenu(); reloadAdmin(); }
                }));
    }

    private void manageCategories() {
        Dialog<Void> dialog = new Dialog<>(); dialog.initOwner(adminStage); dialog.setTitle("Danh mục món"); style(dialog);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        VBox rows = new VBox(8);
        for (Category value : adminCategories) {
            Label name = label(value.order() + " · " + value.name(), "line-name"); HBox.setHgrow(name, Priority.ALWAYS);
            rows.getChildren().add(new HBox(16, name, button("Sửa", "secondary", () -> { dialog.close(); editCategory(value); })));
        }
        if (rows.getChildren().isEmpty()) rows.getChildren().add(label("Chưa có danh mục. Tạo danh mục trước khi thêm món.", "muted"));
        ScrollPane list = scroll(rows); list.setPrefViewportHeight(320);
        VBox content = new VBox(16, button("Thêm danh mục", "primary", () -> { dialog.close(); editCategory(null); }), list); content.setPadding(new Insets(16)); content.setPrefWidth(510);
        dialog.getDialogPane().setContent(content); dialog.show();
    }

    private void editCategory(Category existing) {
        Dialog<Void> dialog = new Dialog<>(); dialog.initOwner(adminStage); dialog.setTitle(existing == null ? "Thêm danh mục" : "Sửa danh mục"); style(dialog);
        TextField name = new TextField(existing == null ? "" : existing.name());
        TextField order = new TextField(existing == null ? "0" : Integer.toString(existing.order()));
        order.setTextFormatter(new TextFormatter<String>(change -> change.getControlNewText().matches("[0-9]{0,10}") ? change : null));
        Label error = label("", "error-text"); error.setWrapText(true);
        Button save = button("Lưu danh mục", "primary", () -> {});
        VBox body = new VBox(12, field("Tên danh mục", name), field("Thứ tự hiển thị (từ 0)", order), error, save); body.setPadding(new Insets(16)); body.setPrefWidth(450);
        dialog.getDialogPane().setContent(body); dialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        Button cancel = (Button) dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
        boolean[] pending = {false};
        dialog.setOnCloseRequest(event -> { if (pending[0]) event.consume(); });
        SupabaseClient connection = admin; long epoch = adminEpoch;
        save.setOnAction(event -> {
            int position;
            try { required(name.getText(), 200, "Tên danh mục"); position = Integer.parseInt(order.getText()); if (position < 0) throw new NumberFormatException(); }
            catch (RuntimeException invalid) { error.setText("Tên danh mục 1–200 ký tự; thứ tự là số nguyên từ 0 đến 2.147.483.647."); return; }
            pending[0] = true;
            save.setDisable(true); cancel.setDisable(true); body.setDisable(true);
            connection.saveCategory(existing == null ? null : existing.id(), name.getText().strip(), position).whenComplete((saved, failure) -> fx(() -> {
                if (!validAdmin(epoch, connection) || !dialog.isShowing()) return;
                pending[0] = false;
                save.setDisable(false); cancel.setDisable(false); body.setDisable(false);
                if (failure != null) {
                    Throwable cause = unwrap(failure);
                    if (existing == null && (!(cause instanceof ApiException api) || api.outcomeUnknown())) {
                        save.setDisable(true); name.setDisable(true); order.setDisable(true);
                        error.setText("Chưa rõ danh mục đã được tạo hay chưa. Không gửi lại lần tạo này. Tải lại danh sách và kiểm tra trước khi thêm một danh mục khác.");
                        Label review = label("Đang đọc lại danh mục để kiểm tra…", "muted");
                        body.getChildren().add(review);
                        connection.categories().whenComplete((current, readFailure) -> fx(() -> {
                            if (!validAdmin(epoch, connection) || !dialog.isShowing()) return;
                            if (readFailure != null) review.setText("Chưa đọc lại được danh sách. Đóng hộp này, dùng Làm mới và kiểm tra trước khi tạo tiếp. " + message(readFailure));
                            else {
                                adminCategories = List.copyOf(current);
                                List<Category> matches = current.stream().filter(c -> normalized(c.name()).equals(normalized(name.getText()))).toList();
                                review.setText(matches.isEmpty()
                                        ? "Lần đọc lại chưa thấy danh mục cùng tên. Hãy xem danh sách sau khi đóng và tự kiểm tra trước khi tạo tiếp; không tự gửi lại yêu cầu."
                                        : "Đã thấy " + matches.size() + " danh mục cùng tên: " + matches.stream().map(c -> c.name() + " (thứ tự " + c.order() + ")").collect(java.util.stream.Collectors.joining(", ")) + ". Kiểm tra danh sách; không tạo lại.");
                            }
                        }));
                        body.getChildren().add(button("Đóng và xem lại danh mục", "secondary", () -> { dialog.close(); reloadAdmin(); }));
                    } else error.setText(message(failure));
                } else { dialog.close(); refreshMenu(); reloadAdmin(); }
            }));
        });
        dialog.show();
    }

    private void editItem(MenuItem existing) {
        if (adminCategories.isEmpty()) { adminStatus.setText("Tạo một danh mục trước khi thêm món."); manageCategories(); return; }
        Dialog<Void> dialog = new Dialog<>(); dialog.initOwner(adminStage); dialog.setTitle(existing == null ? "Thêm món" : "Sửa món " + existing.code()); style(dialog);
        TextField code = new TextField(existing == null ? "" : existing.code()); code.setEditable(existing == null);
        TextField name = new TextField(existing == null ? "" : existing.name());
        TextField price = new TextField(existing == null ? "" : existing.price().toPlainString());
        price.setTextFormatter(new TextFormatter<String>(change -> change.getControlNewText().matches("[0-9]{0,12}") ? change : null));
        ComboBox<Category> group = new ComboBox<>(); group.getItems().setAll(adminCategories); group.setConverter(categoryConverter()); group.setMaxWidth(Double.MAX_VALUE);
        group.setValue(existing == null ? adminCategories.get(0) : adminCategories.stream().filter(c -> c.id().equals(existing.categoryId())).findFirst().orElse(null));
        CheckBox visible = new CheckBox("Hiển thị trên màn hình bán hàng"); visible.setSelected(existing == null || existing.visible());
        Label imageLabel = label(existing == null || existing.image() == null || existing.image().isBlank() ? "Chưa chọn ảnh — dùng tên món" : existing.image(), "muted"); imageLabel.setWrapText(true);
        Path[] chosen = {null}; boolean[] removeImage = {false};
        Button choose = button("Chọn ảnh…", "secondary", () -> {
            FileChooser chooser = new FileChooser(); chooser.setTitle("Chọn ảnh món — bản gốc được giữ nguyên");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Ảnh PNG, JPEG, GIF", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.PNG", "*.JPG", "*.JPEG", "*.GIF"));
            java.io.File file = chooser.showOpenDialog(adminStage);
            if (file != null) { chosen[0] = file.toPath(); removeImage[0] = false; imageLabel.setText(file.getName() + " · sẽ copy khi lưu"); }
        });
        Button clearImage = button("Bỏ ảnh", "secondary", () -> { chosen[0] = null; removeImage[0] = true; imageLabel.setText("Không dùng ảnh — hiển thị tên món"); });
        Label error = label("", "error-text"); error.setWrapText(true);
        Button save = button("Lưu món", "primary", () -> {});
        VBox body = new VBox(12, field("Mã món (không đổi sau khi tạo)", code), field("Tên món", name), field("Giá (đồng)", price), field("Danh mục", group),
                visible, new HBox(8, choose, clearImage), imageLabel, error, save); body.setPadding(new Insets(16)); body.setPrefWidth(510);
        ScrollPane form = scroll(body); form.setPrefViewportHeight(570);
        dialog.getDialogPane().setContent(form); dialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        Button cancel = (Button) dialog.getDialogPane().lookupButton(ButtonType.CANCEL);
        dialog.setOnCloseRequest(event -> { if (save.isDisabled()) event.consume(); });
        SupabaseClient connection = admin; long epoch = adminEpoch;
        save.setOnAction(event -> {
            BigDecimal amount;
            try {
                required(code.getText(), 64, "Mã món"); required(name.getText(), 200, "Tên món");
                if (existing == null && adminMenu.stream().anyMatch(i -> i.code().equals(code.getText().strip()))) throw new IllegalArgumentException("Mã món đã tồn tại. Dùng Sửa để tránh ghi đè món khác.");
                amount = new BigDecimal(price.getText());
                if (amount.signum() < 0 || amount.compareTo(Cart.MAX_MONEY) > 0 || amount.stripTrailingZeros().scale() > 0) throw new IllegalArgumentException("Giá phải là số đồng nguyên từ 0 đến 999.999.999.999.");
                if (group.getValue() == null) throw new IllegalArgumentException("Chọn danh mục.");
            } catch (RuntimeException invalid) { error.setText(invalid instanceof NumberFormatException ? "Nhập giá bằng số đồng nguyên." : message(invalid)); return; }
            save.setDisable(true); cancel.setDisable(true); body.setDisable(true); error.setText("Đang lưu món…");
            Path source = chosen[0];
            String previousImage = existing == null ? null : existing.image();
            String retainedImage = removeImage[0] ? null : previousImage;
            String itemCode = code.getText().strip(), itemName = name.getText().strip(), groupId = group.getValue().id(); boolean shown = visible.isSelected();
            CompletableFuture<String> copied = source == null ? CompletableFuture.completedFuture(retainedImage) : CompletableFuture.supplyAsync(() -> copyImage(source));
            copied.thenCompose(reference -> connection.saveItem(new MenuItem(itemCode, groupId, itemName, amount, reference, shown)))
                    .whenComplete((saved, failure) -> fx(() -> {
                        if (!validAdmin(epoch, connection) || !dialog.isShowing()) return;
                        save.setDisable(false); cancel.setDisable(false); body.setDisable(false);
                        if (failure != null) error.setText(message(failure));
                        else { dialog.close(); refreshMenu(); reloadAdmin(); }
                    }));
        });
        dialog.show();
    }

    private String copyImage(Path source) {
        try {
            String filename = source.getFileName().toString(); int dot = filename.lastIndexOf('.');
            String extension = dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (!Set.of("png", "jpg", "jpeg", "gif").contains(extension)) throw new IllegalArgumentException("Chọn ảnh PNG, JPEG hoặc GIF.");
            if (!Files.isRegularFile(source) || Files.size(source) > 12L * 1024 * 1024)
                throw new IllegalArgumentException("Ảnh phải là tệp tối đa 12 MB.");
            try (javax.imageio.stream.ImageInputStream input = javax.imageio.ImageIO.createImageInputStream(source.toFile())) {
                if (input == null) throw new IllegalArgumentException("Không đọc được tệp ảnh.");
                Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(input);
                if (!readers.hasNext()) throw new IllegalArgumentException("Tệp không phải ảnh đọc được. Chọn ảnh khác.");
                javax.imageio.ImageReader reader = readers.next();
                try {
                    reader.setInput(input, true, true);
                    int width = reader.getWidth(0), height = reader.getHeight(0);
                    if (width <= 0 || height <= 0 || width > 8000 || height > 8000 || (long) width * height > 16_000_000)
                        throw new IllegalArgumentException("Ảnh tối đa 8.000 px mỗi chiều và 16 triệu điểm ảnh.");
                    if (reader.read(0) == null) throw new IllegalArgumentException("Nội dung ảnh không hợp lệ.");
                } finally { reader.dispose(); }
            }
            Path directory = config.dataDirectory().resolve("images"); Files.createDirectories(directory);
            String stored = UUID.randomUUID() + "." + extension;
            Files.copy(source, directory.resolve(stored));
            return "images/" + stored;
        } catch (java.io.IOException failure) { throw new CompletionException(new IllegalArgumentException("Không copy được ảnh vào thư mục ứng dụng. Kiểm tra quyền ghi hoặc chọn lại tệp.", failure)); }
    }

    private Image localImage(String reference) {
        if (reference == null || reference.isBlank()) return null;
        if (images.containsKey(reference)) return images.get(reference);
        Image image = null;
        try {
            // Only managed local images are rendered. Never fetch URLs or allow path traversal.
            if (!reference.startsWith("images/") || reference.contains("\\") || reference.contains(":")) return null;
            Path base = config.dataDirectory().resolve("images").toAbsolutePath().normalize();
            Path file = config.dataDirectory().resolve(reference).toAbsolutePath().normalize();
            if (!file.startsWith(base) || !Files.isRegularFile(file) || !file.toRealPath().startsWith(base.toRealPath())) return null;
            try (InputStream input = Files.newInputStream(file)) {
                Image decoded = new Image(input, 348, 216, true, true);
                if (!decoded.isError()) image = decoded;
            }
        } catch (Exception ignored) { /* A missing local image falls back to the actual dish name. */ }
        images.put(reference, image); return image;
    }

    private boolean validAdmin(long epoch, SupabaseClient connection) {
        return !closed && epoch == adminEpoch && admin == connection && adminStage != null && adminStage.isShowing();
    }

    private void closeAdmin() {
        ++adminEpoch;
        SupabaseClient connection = admin; admin = null;
        Stage window = adminStage; adminStage = null;
        if (window != null) window.close();
        if (connection != null) connection.logout().whenComplete((ignored, failure) -> connection.close());
        adminMenu = List.of(); adminCategories = List.of();
    }

    @Override public void close() {
        if (closed) return;
        closed = true; ++session; liveDebounce.stop(); closeAdmin(); client.close(); images.clear();
    }

    private boolean valid(long epoch) { return !closed && epoch == session; }
    private void attempt(Runnable action) { try { action.run(); } catch (RuntimeException failure) { status.setText(message(failure)); } }
    private static void fx(Runnable action) { if (Platform.isFxApplicationThread()) action.run(); else Platform.runLater(action); }
    private static Label label(String text, String classes) {
        Label label = new Label(text); label.getStyleClass().addAll(classes.split(" ")); label.setWrapText(true); return label;
    }
    private static Button button(String text, String classes, Runnable action) {
        Button button = new Button(text); button.getStyleClass().addAll(classes.split(" ")); button.setOnAction(event -> action.run()); return button;
    }
    private static VBox field(String text, Node control) { return new VBox(6, label(text, "field-label"), control); }
    private static HBox heading(String text, Node right) {
        Label title = label(text, "page-title"); HBox.setHgrow(title, Priority.ALWAYS);
        HBox row = new HBox(16, title, right); row.setAlignment(Pos.CENTER_LEFT); return row;
    }
    private static ScrollPane scroll(Node content) {
        ScrollPane scroll = new ScrollPane(content); scroll.setFitToWidth(true); scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER); scroll.getStyleClass().add("content-scroll"); return scroll;
    }
    private static void showNode(Node node, boolean shown) { node.setVisible(shown); node.setManaged(shown); }
    private static String money(BigDecimal value) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(value) + " đ"; }
    private static String time(Instant value) { return value == null ? "Chưa có" : TIME.format(value); }
    private static String normalized(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).replace('đ', 'd').strip();
    }
    private static String statusName(String value) {
        return switch (value) { case "DA_THANH_TOAN" -> "Đã thanh toán"; case "BEP_DA_XONG" -> "Bếp đã xong"; case "HOAN_TAT" -> "Hoàn tất"; case "DA_HUY" -> "Đã hủy"; case "CHO_THANH_TOAN" -> "Chờ thanh toán"; default -> value; };
    }
    private static StringConverter<Category> categoryConverter() {
        return new StringConverter<>() {
            @Override public String toString(Category value) { return value == null ? "" : value.name(); }
            @Override public Category fromString(String text) { return null; }
        };
    }
    private static Throwable unwrap(Throwable failure) {
        while ((failure instanceof CompletionException || failure instanceof java.util.concurrent.ExecutionException) && failure.getCause() != null) failure = failure.getCause();
        return failure;
    }
    private static String message(Throwable failure) {
        Throwable cause = unwrap(failure);
        if (cause instanceof ApiException || cause instanceof IllegalArgumentException || cause instanceof IllegalStateException)
            return cause.getMessage() == null ? "Không thực hiện được thao tác. Thử lại hoặc đăng nhập lại." : cause.getMessage();
        return "Không kết nối được máy chủ. Kiểm tra mạng, làm mới hoặc đăng nhập lại rồi thử lại.";
    }
    private static void required(String value, int max, String name) {
        if (value == null || value.isBlank() || value.strip().codePointCount(0, value.strip().length()) > max) throw new IllegalArgumentException(name + " phải có từ 1 đến " + max + " ký tự.");
    }
    private static boolean confirm(Window owner, String title, String text) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION); alert.initOwner(owner); alert.setTitle(title); alert.setHeaderText(title); alert.setContentText(text); style(alert);
        ButtonType yes = new ButtonType("Xác nhận", ButtonBar.ButtonData.OK_DONE); ButtonType no = new ButtonType("Quay lại", ButtonBar.ButtonData.CANCEL_CLOSE);
        alert.getButtonTypes().setAll(yes, no); return alert.showAndWait().orElse(no) == yes;
    }
    private static void alert(Window owner, String title, String text) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION); alert.initOwner(owner); alert.setTitle(title); alert.setHeaderText(title); alert.setContentText(text); style(alert); alert.showAndWait();
    }
    private static void style(Dialog<?> dialog) {
        dialog.getDialogPane().getStylesheets().add(Objects.requireNonNull(PosWindow.class.getResource("/vn/pos/pos.css")).toExternalForm());
    }
}
