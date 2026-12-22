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
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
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
import vn.pos.serial.BillProjection;
import vn.pos.serial.SerialDisplay;
import vn.pos.serial.SpeakerProtocol;
import vn.pos.serial.SpeakerService;
import vn.pos.serial.UartDiscovery;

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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/** Desktop POS: draft state is independent of menu, live orders and the isolated admin session. */
public final class PosWindow implements AutoCloseable {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(VIETNAM);
    private static final int PAGE_SIZE = 20;
    private final Stage stage;
    private final Config config;
    private final SupabaseClient client;
    private final vn.pos.dock.DockCoordinator dock;
    private List<OrderDetail> dockOrders = List.of();
    private Label dockStatus;
    private Button resetDockLinks;
    private Label resetDockStatus;
    private final List<DockSlotView> dockSlots = new ArrayList<>();
    private final Map<String, OrderCardView> orderCardViews = new HashMap<>();
    private final Cart cart = new Cart();
    private final SerialDisplay serial;
    private final UartDiscovery discovery;
    private final SpeakerService speaker;
    private final PaymentCoordinator payments;
    private final FxNotifications notifications;
    private final PauseTransition liveOutage = new PauseTransition(Duration.seconds(10));
    private boolean liveDisconnected = true;
    private Label speakerConfigStatus;
    private Dialog<Void> speakerDialog;
    private Label speakerConfigResult;
    private final Map<String, String> provisioning = new HashMap<>();
    private final ArrayBlockingQueue<SpeakerService.Event> speakerEvents = new ArrayBlockingQueue<>(256);
    private final AtomicBoolean speakerDrainScheduled = new AtomicBoolean();
    private final AtomicBoolean speakerOverflow = new AtomicBoolean();
    private ComboBox<PaymentCoordinator.Method> paymentMethod;
    private Button closeBankWait;
    private Button changeToCash;
    private Button reconcileBank;
    private UUID refreshedReceipt;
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
    private SystemView systemView;
    private Label menuStatus;
    private Label orderStatus;
    private Label historyStatus;
    private BorderPane shell;
    private StackPane workspace;
    private VBox salesView;
    private VBox ordersView;
    private VBox historyView;
    private TilePane tiles;
    private HBox categoryTabs;
    private Label billCount;
    private Label serviceSummary;
    private Button ordersNavigation;
    private Button managementNavigation;
    private final Map<Node, Button> navigationButtons = new HashMap<>();
    private VBox billLines;
    private FlowPane orderCards;
    private VBox historyRows;
    private TextField search;
    private Category selectedCategory;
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
    private SupabaseClient admin;
    private long adminEpoch;
    private VBox adminContent;
    private Label adminStatus;
    private List<MenuItem> adminMenu = List.of();
    private List<Category> adminCategories = List.of();

    public PosWindow(Stage stage, Config config) { this(stage, config, null); }

    /** Injects simulated physical ports into the same discovery and both production protocol consumers. */
    public PosWindow(Stage stage, Config config, UartDiscovery.Backend backend) {
        this.stage = Objects.requireNonNull(stage);
        this.config = Objects.requireNonNull(config);
        client = new SupabaseClient(config);
        notifications = new FxNotifications(stage, this::openNotification);
        liveOutage.setOnFinished(event -> {
            if (!closed && shell != null && liveDisconnected) notifications.state().condition("realtime", true,
                    "Cập nhật trực tiếp gián đoạn. Snapshot vẫn độc lập; dùng Làm mới để kiểm tra đơn.", null);
        });
        dock = new vn.pos.dock.DockCoordinator(client, PosWindow::fx, this::dockChanged);
        discovery = backend == null ? new UartDiscovery(update -> Platform.runLater(this::devicesChanged))
                : new UartDiscovery(backend, update -> Platform.runLater(this::devicesChanged));
        serial = new SerialDisplay(discovery, update -> Platform.runLater(() -> updateTft(update)));
        speaker = new SpeakerService(discovery, this::queueSpeaker);
        payments = new PaymentCoordinator(cart, new PaymentCoordinator.Speaker() {
            @Override public String command(String type, com.fasterxml.jackson.databind.node.ObjectNode fields) { return speaker.command(type, fields); }
            @Override public void acknowledge(com.fasterxml.jackson.databind.node.ObjectNode fields) { speaker.acknowledge(fields); }
            @Override public void retry(String id) { speaker.retry(id); }
            @Override public void forget(String id) { speaker.forget(id); }
            @Override public void setSessionActive(boolean active) { speaker.setSessionActive(active); }
        }, payment -> client.pay(payment.confirmation(), payment.lines(), payment.note()),
                client::isLoggedIn, PosWindow::fx, this::paymentChanged);
        stage.setTitle("MayPos — Thu ngân");
        stage.setResizable(true);
        stage.setOnCloseRequest(event -> {
            if (payments.blocksLeaving() || cart.state() == Cart.State.PENDING || cart.state() == Cart.State.UNKNOWN) {
                event.consume();
                alert(stage, "Phiên thanh toán đang khóa", "Không thoát làm mất phiên. Trước nhận tiền, dùng Đóng phiên rõ; sau nhận tiền giữ nguyên bill và đối chiếu/thử lại cùng giao dịch.");
            } else if (cart.isEditable() && (!cart.isEmpty() || !cart.note().isEmpty()) && !confirm(stage, "Thoát MayPos?", "Đơn nháp chỉ nằm trong bộ nhớ và sẽ bị bỏ.")) {
                event.consume();
            } else if (dock.unresolved() && !confirm(stage, "Thẻ/lệnh dock đang theo dõi", "Có thẻ gắn đơn hoặc lệnh chưa rõ. Thoát chỉ dừng theo dõi, không gửi lệnh hoặc giải phóng thẻ.")) {
                event.consume();
            } else close();
        });
        liveDebounce.setOnFinished(event -> { if (!closed && client.isLoggedIn() && shell != null) refreshOrders(); });
        // No discovery/scene callbacks can reach an uninitialized coordinator.
        discovery.start();
    }

    public void show() {
        showLogin();
        stage.show();
        stage.setMaximized(true);
    }

    private void install(Node root) {
        Scene scene = stage.getScene();
        if (scene == null) {
            var screen = Screen.getPrimary().getVisualBounds();
            scene = new Scene((javafx.scene.Parent) root, screen.getWidth() * 0.9, screen.getHeight() * 0.9);
            scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/vn/pos/pos.css")).toExternalForm());
            stage.setScene(scene);
        } else {
            scene.setRoot((javafx.scene.Parent) root);
        }
    }

    private void requestExit() {
        WindowEvent event = new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST);
        stage.fireEvent(event);
        if (!event.isConsumed()) stage.close();
    }

    private void showLogin() {
        serial.submit(BillProjection.waiting());
        shell = null;
        systemView = null;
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
        VBox form = new VBox(12, label("Bắt đầu bán hàng", "page-title"), field("Email", email), field("Mật khẩu", password), login, error,
                button("Cấu hình loa chuyển khoản", "secondary", this::configureSpeaker),
                button("Thoát ứng dụng", "secondary", this::requestExit));
        form.getStyleClass().add("login-form");
        form.setMaxWidth(430);
        form.setMaxHeight(Region.USE_PREF_SIZE);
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
        install(root);
    }

    private boolean allowedPrimary(String email) {
        return email.equalsIgnoreCase(config.posEmail()) || email.equalsIgnoreCase(config.adminEmail());
    }

    private void buildWorkspace() {
        shell = new BorderPane();
        notifications.state().condition("auth", false, "", null);
        liveDisconnected = true; liveOutage.playFromStart();
        shell.getStyleClass().add("app-shell");
        Label brand = label("MayPos", "nav-brand");
        Button sales = navButton("Bán hàng", "nav-button", SystemView.Icon.SALES, () -> navigate(salesView));
        ordersNavigation = navButton("Đơn phục vụ", "nav-button", SystemView.Icon.ORDERS, () -> { navigate(ordersView); refreshOrders(); });
        Button history = navButton("Lịch sử đơn", "nav-button", SystemView.Icon.HISTORY, () -> { navigate(historyView); loadHistory(); });
        Button system = navButton(SystemView.TITLE, "nav-button", SystemView.Icon.LINK, () -> navigate(systemView));
        system.setId("system-navigation");
        managementNavigation = navButton("Quản trị menu", "nav-button", SystemView.Icon.MENU, this::openAdmin);
        Button reauth = navButton("Đăng nhập lại POS", "nav-secondary", SystemView.Icon.KEY, this::reauthenticate);
        Button logout = navButton("Đăng xuất", "nav-secondary", SystemView.Icon.LOGOUT, this::logout);
        Button exit = navButton("Thoát ứng dụng", "nav-secondary", SystemView.Icon.EXIT, this::requestExit);
        Region gap = new Region(); VBox.setVgrow(gap, Priority.ALWAYS);
        Button checkCloud = button("Kiểm tra API và dữ liệu", "secondary", this::refreshOrders);
        checkCloud.setId("system-check-cloud");
        Button rescan = button("Tìm lại thiết bị USB–UART", "secondary", discovery::rescan);
        rescan.setId("system-rescan");
        Label account = label(client.currentEmail(), "nav-account"); account.setWrapText(true);
        account.setGraphic(SystemView.Icon.ACCOUNT.graphic());
        VBox navigation = new VBox(8, brand, label("Quầy thu ngân", "nav-caption"), sales, ordersNavigation, history, system,
                managementNavigation, gap, account, reauth, logout, exit);
        navigation.getStyleClass().add("navigation");
        navigation.setPrefWidth(192); navigation.setMinWidth(192); navigation.setMaxWidth(192);
        for (Node node : navigation.getChildren()) if (node instanceof Button b) b.setMaxWidth(Double.MAX_VALUE);
        ScrollPane navigationScroll = scroll(navigation); navigationScroll.setFitToHeight(true);
        navigationScroll.setMinWidth(210); navigationScroll.setPrefWidth(210); navigationScroll.setMaxWidth(210);
        shell.setLeft(navigationScroll);
        status = label("", "status-message"); status.setId("status-message"); status.setWrapText(true);
        BorderPane.setMargin(status, new Insets(0, 20, 12, 20));
        showNode(status, false);
        status.textProperty().addListener((obs, old, value) -> showNode(status, value != null && !value.isBlank()));
        workspace = new StackPane(); workspace.setPadding(new Insets(20));
        BorderPane content = new BorderPane(workspace); content.setBottom(status); shell.setCenter(content);
        content.setTop(notifications.view());
        createSales(); createOrders(); createHistory();
        systemView = new SystemView(config.url().getHost(), checkCloud, rescan,
                button("Cấu hình loa chuyển khoản", "secondary", this::configureSpeaker), createDockPanel());
        dockChanged();
        devicesChanged();
        dock.start();
        navigationButtons.clear();
        navigationButtons.put(salesView, sales);
        navigationButtons.put(ordersView, ordersNavigation);
        navigationButtons.put(historyView, history);
        navigationButtons.put(systemView, system);
        navigate(salesView);
        install(shell);
        renderCart(); refreshMenu(); refreshOrders();
        long epoch = session;
        client.subscribe(() -> fx(() -> { if (valid(epoch)) liveDebounce.playFromStart(); }),
                text -> fx(() -> { if (valid(epoch)) liveChanged(text); }))
                .whenComplete((ignored, failure) -> fx(() -> {
                    if (valid(epoch) && failure != null) liveChanged("Trực tiếp gián đoạn — dùng Làm mới.");
                }));
    }

    private void navigate(Node view) {
        if (payments.blocksLeaving() && view != salesView) {
            status.setText("Giữ màn hình bill đang khóa. Đóng phiên rõ trước nhận tiền hoặc xử lý cùng giao dịch sau nhận tiền."); return;
        }
        if (admin != null && view != adminContent) closeAdmin();
        workspace.getChildren().setAll(view);
        navigationButtons.forEach((page, button) -> {
            button.getStyleClass().remove("nav-active");
            if (page == view) button.getStyleClass().add("nav-active");
        });
        managementNavigation.getStyleClass().remove("nav-active");
        if (view == adminContent) managementNavigation.getStyleClass().add("nav-active");
        status.setText("");
    }

    private void createSales() {
        search = new TextField(); search.setPromptText("Tìm tên món hoặc mã món…"); search.setId("menu-search");
        search.setAccessibleText("Tìm món theo tên hoặc mã");
        HBox.setHgrow(search, Priority.ALWAYS);
        selectedCategory = null;
        search.textProperty().addListener((obs, old, value) -> renderMenu());
        Button refresh = button("Làm mới", "secondary", this::refreshMenu);
        HBox filters = new HBox(10, search, refresh);
        filters.getStyleClass().add("catalog-toolbar");
        categoryTabs = new HBox(8); categoryTabs.getStyleClass().add("category-tabs");
        ScrollPane categoryScroll = new ScrollPane(categoryTabs);
        categoryScroll.getStyleClass().addAll("content-scroll", "category-scroll");
        categoryScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        categoryScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        categoryScroll.setMinHeight(64); categoryScroll.setPrefHeight(64); categoryScroll.setMaxHeight(64);
        menuStatus = label("Đang tải menu…", "catalog-caption");
        tiles = new TilePane(16, 16);
        tiles.setPrefTileWidth(220); tiles.setPrefTileHeight(284);
        tiles.setTileAlignment(Pos.TOP_LEFT); tiles.setPadding(new Insets(2, 4, 16, 2));
        ScrollPane menuScroll = scroll(tiles); VBox.setVgrow(menuScroll, Priority.ALWAYS);
        menuScroll.viewportBoundsProperty().addListener((obs, old, bounds) -> {
            // Leave room for JavaFX's fractional-DPI snapping of padding and tiles.
            double available = Math.max(0, bounds.getWidth() - 10);
            int columns = Math.max(1, (int) ((available + 16) / 224));
            tiles.setPrefTileWidth(Math.max(0, Math.floor((available - 16 * (columns - 1)) / columns) - 1));
        });
        VBox catalog = new VBox(12, heading("Thực đơn", label("Chạm món để thêm vào đơn", "muted")), filters, categoryScroll, menuStatus, menuScroll);
        catalog.setMinWidth(220);
        HBox.setHgrow(catalog, Priority.ALWAYS);
        billLines = new VBox(8);
        ScrollPane billScroll = scroll(billLines); billScroll.setMinHeight(40); VBox.setVgrow(billScroll, Priority.ALWAYS);
        note = new TextArea(); note.setPromptText("Ví dụ: ít cay, không hành…"); note.setPrefRowCount(2); note.setWrapText(true); note.setId("cart-note");
        note.setMinHeight(68);
        note.setTextFormatter(new TextFormatter<String>(change -> change.getControlNewText().codePointCount(0, change.getControlNewText().length()) <= 2000 ? change : null));
        note.textProperty().addListener((obs, old, value) -> {
            if (cart.isEditable()) {
                cart.setNote(value);
                serial.submit(BillProjection.from(cart));
                if (cancelDraft != null) cancelDraft.setDisable(cart.isEmpty() && value.isEmpty());
            }
        });
        total = label("", "bill-total"); total.setId("cart-total");
        billState = label("Đơn nháp", "bill-state"); billState.setWrapText(true);
        billState.setMinHeight(Region.USE_PREF_SIZE);
        pay = button("Xác nhận đã nhận tiền", "primary pay-button", this::submitPayment); pay.setId("pay-button");
        newOrder = button("Đơn mới", "primary", () -> attempt(payments::newOrder));
        newOrder.setId("new-order-button");
        cancelDraft = button("Bỏ đơn nháp", "danger-link", () -> {
            if (confirm(stage, "Bỏ đơn nháp?", "Các món và ghi chú chưa thanh toán sẽ bị bỏ.")) { cart.clearDraft(); renderCart(); }
        });
        paymentMethod = new ComboBox<>();
        paymentMethod.setId("payment-method");
        paymentMethod.getItems().setAll(PaymentCoordinator.Method.values());
        paymentMethod.setConverter(new StringConverter<>() {
            @Override public String toString(PaymentCoordinator.Method value) { return value == PaymentCoordinator.Method.CHUYEN_KHOAN ? "Chuyển khoản tự động" : "Tiền mặt"; }
            @Override public PaymentCoordinator.Method fromString(String value) { return null; }
        });
        paymentMethod.setValue(payments.method()); paymentMethod.setMaxWidth(Double.MAX_VALUE);
        paymentMethod.setOnAction(event -> {
            if (paymentMethod.getValue() == payments.method()) return;
            attempt(() -> payments.selectMethod(paymentMethod.getValue()));
            paymentMethod.setValue(payments.method());
        });
        closeBankWait = button("Đóng phiên và bỏ nháp", "danger-link", () -> attempt(() -> payments.closeWait("CANCEL")));
        closeBankWait.setId("bank-cancel");
        changeToCash = button("Đóng phiên để đổi tiền mặt", "secondary", () -> attempt(() -> payments.closeWait("CHANGE_METHOD")));
        changeToCash.setId("bank-change-cash");
        reconcileBank = button("Đối chiếu cùng phiên", "secondary", () -> attempt(payments::reconcile));
        reconcileBank.setId("bank-reconcile");
        pay.setMaxWidth(Double.MAX_VALUE); newOrder.setMaxWidth(Double.MAX_VALUE);
        billCount = label("0 món", "bill-count");
        HBox billHeading = new HBox(8, label("Đơn hiện tại", "section-title"), billCount);
        billHeading.setAlignment(Pos.CENTER_LEFT); billHeading.getStyleClass().add("bill-header");
        VBox footer = new VBox(8, field("Ghi chú cho bếp", note), new Separator(),
                label("Tổng thanh toán", "muted"), total, field("Phương thức", paymentMethod), pay,
                reconcileBank, changeToCash, closeBankWait, newOrder, cancelDraft);
        footer.getStyleClass().add("bill-footer");
        VBox bill = new VBox(10, billHeading, billState, billScroll, footer);
        bill.getStyleClass().add("bill"); bill.setMinWidth(400); bill.setPrefWidth(400); bill.setMaxWidth(400);
        ScrollPane billPane = scroll(bill); billPane.setFitToHeight(true);
        billPane.setMinWidth(420); billPane.setPrefWidth(420); billPane.setMaxWidth(420);
        HBox columns = new HBox(18, catalog, billPane); VBox.setVgrow(columns, Priority.ALWAYS);
        salesView = new VBox(columns);
        salesView.setId("sales-view");
    }

    private record Catalog(List<Category> categories, List<MenuItem> items) {}
    private record TileContents(String code, Label quantity) {}

    private void refreshMenu() {
        long epoch = session, request = ++menuRequest;
        menuStatus.setText("Đang tải menu…");
        client.categories().thenCombine(client.menu(), Catalog::new).whenComplete((snapshot, failure) -> fx(() -> {
            if (!valid(epoch) || request != menuRequest) return;
            if (failure != null) { menuStatus.setText("Không tải được menu. " + message(failure)); return; }
            categories = snapshot.categories().stream().sorted(Comparator.comparingInt(Category::order).thenComparing(Category::name)).toList();
            menu = List.copyOf(snapshot.items());
            String chosen = selectedCategory == null ? null : selectedCategory.id();
            selectedCategory = categories.stream().filter(value -> Objects.equals(chosen, value.id())).findFirst().orElse(null);
            renderCategoryTabs(); renderMenu();
        }));
    }

    private void renderCategoryTabs() {
        categoryTabs.getChildren().clear();
        addCategoryTab(null);
        for (Category group : categories) addCategoryTab(group);
    }

    private void addCategoryTab(Category group) {
        Button chip = button(group == null ? "Tất cả" : group.name(), "category-chip", () -> {
            selectedCategory = group; renderCategoryTabs(); renderMenu();
        });
        chip.setWrapText(false); chip.setMinWidth(0); chip.setMaxWidth(220);
        chip.setTooltip(new Tooltip(group == null ? "Tất cả danh mục" : group.name()));
        chip.setAccessibleText(group == null ? "Tất cả danh mục" : group.name());
        if (Objects.equals(selectedCategory == null ? null : selectedCategory.id(), group == null ? null : group.id()))
            chip.getStyleClass().add("category-chip-active");
        categoryTabs.getChildren().add(chip);
    }

    private void renderMenu() {
        if (tiles == null) return;
        String query = normalized(search.getText());
        String selected = selectedCategory == null ? null : selectedCategory.id();
        List<MenuItem> shown = menu.stream().filter(MenuItem::visible)
                .filter(item -> selected == null || selected.equals(item.categoryId()))
                .filter(item -> normalized(item.name() + " " + item.code()).contains(query))
                .sorted(Comparator.comparing(MenuItem::name).thenComparing(MenuItem::code)).toList();
        tiles.getChildren().clear();
        for (MenuItem item : shown) {
            Image image = localImage(item.image());
            StackPane picture = new StackPane(); picture.getStyleClass().add("dish-image"); picture.setPrefHeight(132); picture.setMinHeight(132);
            if (image != null) {
                ImageView view = new ImageView(image); view.fitWidthProperty().bind(picture.widthProperty().subtract(8)); view.setFitHeight(132); view.setPreserveRatio(true);
                picture.getChildren().add(view);
            } else {
                int first = item.name().codePoints().filter(Character::isLetterOrDigit).findFirst().orElse('?');
                String initial = new String(Character.toChars(first)).toUpperCase(Locale.forLanguageTag("vi"));
                picture.getChildren().add(label(initial, "dish-initial"));
                picture.getStyleClass().add("dish-placeholder");
            }
            Label name = label(item.name(), "dish-name"); name.setWrapText(true); name.setMinHeight(52); name.setPrefHeight(52); name.setMaxHeight(52);
            String group = categories.stream().filter(c -> c.id().equals(item.categoryId())).map(Category::name).findFirst().orElse(item.code());
            Label groupName = label(group, "dish-category"); groupName.setWrapText(false);
            Label price = label(money(item.price()), "dish-price"); price.setMaxWidth(Double.MAX_VALUE); HBox.setHgrow(price, Priority.ALWAYS);
            Label add = label("+", "dish-add");
            HBox bottom = new HBox(6, price, add); bottom.setAlignment(Pos.CENTER_LEFT); bottom.getStyleClass().add("dish-footer");
            VBox body = new VBox(5, picture, groupName, name, bottom);
            Button tile = new Button(); tile.setGraphic(body); tile.getStyleClass().add("menu-tile");
            tile.prefWidthProperty().bind(tiles.prefTileWidthProperty()); tile.setMinWidth(0); tile.setMaxWidth(Double.MAX_VALUE);
            tile.setPrefHeight(284); tile.setMinHeight(284); tile.setMaxHeight(284);
            body.prefWidthProperty().bind(tile.widthProperty().subtract(22));
            name.maxWidthProperty().bind(body.prefWidthProperty()); groupName.maxWidthProperty().bind(body.prefWidthProperty());
            tile.setUserData(new TileContents(item.code(), add));
            tile.setTooltip(new Tooltip(item.name() + "\n" + item.code() + " • " + money(item.price())));
            tile.setAccessibleText("Thêm " + item.name() + ", " + money(item.price()));
            tile.setDisable(!cart.isEditable());
            tile.setOnAction(event -> attempt(() -> { cart.add(item); renderCart(); }));
            tiles.getChildren().add(tile);
        }
        updateMenuSelection(cart.lines());
        menuStatus.setText(shown.isEmpty() ? "Không có món phù hợp. Đổi từ khóa hoặc danh mục; dùng Làm mới menu để tải lại." : shown.size() + " món đang bán");
    }

    private void updateMenuSelection(List<OrderLine> lines) {
        for (Node tile : tiles.getChildren()) {
            TileContents contents = (TileContents) tile.getUserData();
            int quantity = 0;
            for (OrderLine line : lines) if (line.code().equals(contents.code())) { quantity = line.quantity(); break; }
            contents.quantity().setText(quantity == 0 ? "+" : "×" + quantity);
            contents.quantity().getStyleClass().setAll(quantity == 0 ? "dish-add" : "tile-quantity");
            tile.getStyleClass().remove("tile-selected");
            if (quantity > 0) tile.getStyleClass().add("tile-selected");
            tile.setDisable(!cart.isEditable());
        }
    }

    private void renderCart() {
        billLines.getChildren().clear();
        boolean editable = cart.isEditable();
        List<OrderLine> lines = cart.lines();
        for (OrderLine line : lines) {
            Label name = label(line.name(), "line-name"); name.setWrapText(true); name.setMaxWidth(Double.MAX_VALUE); HBox.setHgrow(name, Priority.ALWAYS);
            name.setMinWidth(0);
            Button remove = button("Xóa", "danger-link", () -> { cart.remove(line.code()); renderCart(); }); remove.setDisable(!editable);
            remove.setMinWidth(Region.USE_PREF_SIZE);
            HBox heading = new HBox(8, name, remove);
            Button minus = button("−", "quantity", () -> attempt(() -> { cart.setQuantity(line.code(), line.quantity() - 1); renderCart(); }));
            Button plus = button("+", "quantity", () -> attempt(() -> { cart.setQuantity(line.code(), line.quantity() + 1); renderCart(); }));
            minus.setDisable(!editable || line.quantity() <= 1); plus.setDisable(!editable || line.quantity() >= 9999);
            minus.setAccessibleText("Giảm số lượng " + line.name()); plus.setAccessibleText("Tăng số lượng " + line.name());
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
        if (cart.isEmpty()) billLines.getChildren().add(new VBox(8, label("Chưa có món nào", "empty-title"),
                label("Chạm vào món trong thực đơn.\nKiểm tra đơn trước khi nhận tiền.", "empty-copy")));
        billCount.setText(lines.stream().mapToInt(OrderLine::quantity).sum() + " món");
        note.setDisable(!editable); note.setText(cart.note());
        total.setText(money(cart.state() == Cart.State.PAID ? cart.receipt().total() : cart.total()));
        billState.getStyleClass().removeAll("paid-state", "warning-state");
        switch (cart.state()) {
            case DRAFT -> {
                billState.setText(payments.method() == PaymentCoordinator.Method.TIEN_MAT ? "Đơn nháp · chưa gửi bếp" : payments.detail());
                pay.setText(payments.method() == PaymentCoordinator.Method.TIEN_MAT ? "Xác nhận đã nhận tiền" : "Mở phiên chờ chuyển khoản");
            }
            case PENDING -> {
                billState.setText(payments.detail() + "\nGiữ nguyên đơn, không đóng ứng dụng.");
                pay.setText("Đang lưu thanh toán…"); billState.getStyleClass().add("warning-state");
            }
            case UNKNOWN -> {
                billState.setText(payments.detail() + "\nMã xác nhận: " + cart.payment().confirmation());
                pay.setText(payments.method() == PaymentCoordinator.Method.TIEN_MAT ? "Thử lại cùng thanh toán" : "Thử lại lưu cùng giao dịch");
                billState.getStyleClass().add("warning-state");
            }
            case PAID -> {
                billState.setText("Đã thanh toán · " + cart.receipt().code() + "\nĐơn đã gửi bếp. Có thể mở Đơn mới ngay.");
                pay.setText("Đã thanh toán"); billState.getStyleClass().add("paid-state");
            }
        }
        if (payments.state() == PaymentCoordinator.State.LOST) billState.setText(payments.detail());
        paymentMethod.setDisable(!editable || payments.isActive()); paymentMethod.setValue(payments.method());
        boolean bank = payments.method() == PaymentCoordinator.Method.CHUYEN_KHOAN;
        pay.setDisable(cart.isEmpty() || cart.state() == Cart.State.PENDING || cart.state() == Cart.State.PAID
                || (bank && cart.isEditable() && !payments.canOpenWait()) || (cart.state() == Cart.State.UNKNOWN && !payments.canRetryPayment()));
        showNode(newOrder, cart.state() == Cart.State.PAID);
        showNode(pay, cart.state() != Cart.State.PAID && (!bank || editable || payments.canRetryPayment()));
        showNode(reconcileBank, payments.isActive() && payments.state() != PaymentCoordinator.State.LOST);
        showNode(closeBankWait, payments.canCloseWait());
        showNode(changeToCash, payments.canCloseWait());
        showNode(cancelDraft, editable);
        cancelDraft.setDisable(!editable || (cart.isEmpty() && cart.note().isEmpty()));
        updateMenuSelection(lines);
        serial.submit(BillProjection.from(cart));
    }

    private void submitPayment() {
        attempt(() -> {
            if (payments.canRetryPayment()) { payments.retryPayment(); return; }
            if (payments.method() == PaymentCoordinator.Method.CHUYEN_KHOAN) { payments.startBankWait(); return; }
            if (!confirm(stage, "Xác nhận đã nhận tiền?", "Chỉ xác nhận khi đã kiểm tra nhận đủ " + money(cart.total()) + ". Đơn sẽ được khóa và gửi bếp.")) return;
            payments.payCash();
        });
    }

    private void queueSpeaker(SpeakerService.Event event) {
        if (!speakerEvents.offer(event)) speakerOverflow.set(true);
        if (speakerDrainScheduled.compareAndSet(false, true)) Platform.runLater(this::drainSpeaker);
    }

    private void drainSpeaker() {
        try {
            if (closed) { speakerEvents.clear(); return; }
            if (speakerOverflow.getAndSet(false)) payments.onSpeaker(new SpeakerService.Fault("Hàng đợi UI loa đầy; cần đọc bù."));
            for (int i = 0; i < 64; i++) {
                SpeakerService.Event event = speakerEvents.poll();
                if (event == null) break;
                receiveSpeaker(event);
            }
        } finally {
            speakerDrainScheduled.set(false);
            if ((!speakerEvents.isEmpty() || speakerOverflow.get()) && speakerDrainScheduled.compareAndSet(false, true)) Platform.runLater(this::drainSpeaker);
        }
    }

    private void receiveSpeaker(SpeakerService.Event event) {
        if (closed) return;
        if (event instanceof SpeakerService.Frame frame) {
            String reply = SpeakerProtocol.nullableText(frame.value(), "reply_to");
            String operation = reply == null ? null : provisioning.get(reply);
            String type = frame.value().path("type").asText();
            if (operation != null && (type.equals("RESULT") || type.equals("ERROR"))) {
                boolean pending = type.equals("RESULT") && frame.value().path("ok").asBoolean(false) && frame.value().path("code").asText().equals("PENDING");
                if (!pending) {
                    provisioning.remove(reply);
                    if (speakerConfigResult != null) speakerConfigResult.setText(type.equals("RESULT") && frame.value().path("ok").asBoolean(false)
                            ? operation + " đã được ESP32 xác nhận lưu. Kiểm tra Wi-Fi/API thực bên trên; chưa đồng nghĩa sẵn sàng nhận tiền."
                            : operation + " bị ESP32 từ chối. Kiểm tra cấu hình, trạng thái và phiên đang hoạt động.");
                }
            }
        } else if (event instanceof SpeakerService.Timeout timeout && provisioning.remove(timeout.messageId()) != null && speakerConfigResult != null) {
            speakerConfigResult.setText("Lưu cấu hình chưa có kết quả rõ. Không coi là sẵn sàng; kiểm tra STATUS rồi gửi lại khi không có phiên.");
        }
        payments.onSpeaker(event);
    }

    private void openNotification(String orderId) {
        if (closed || shell == null) return;
        if ("@payment".equals(orderId)) { navigate(salesView); return; }
        if (payments.blocksLeaving() || cart.state() == Cart.State.PENDING || cart.state() == Cart.State.UNKNOWN) {
            status.setText("Thông báo được giữ. Xử lý bill đang khóa trước khi mở đơn phục vụ."); return;
        }
        navigate(ordersView);
        OrderDetail detail = dockOrders.stream().filter(o -> o.order().id().equals(orderId)).findFirst().orElse(null);
        if (detail == null) { refreshOrders(); return; }
        Dialog<Void> dialog = new Dialog<>(); dialog.initOwner(stage); dialog.setTitle("Đơn " + detail.order().code()); style(dialog);
        dialog.getDialogPane().setContent(new VBox(12, label("Đơn " + detail.order().code(), "section-title"),
                linesView(detail.lines()), progressView(detail.progress())));
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE); dialog.show();
    }

    private void liveChanged(String text) {
        boolean connected = text.equals("Cập nhật bếp trực tiếp đã kết nối.");
        if (systemView != null) systemView.realtime(connected, text);
        if (connected) {
            if (liveDisconnected) notifications.state().reconnect();
            liveDisconnected = false; liveOutage.stop();
            notifications.state().condition("realtime", false, "", null);
        } else if (!liveDisconnected) {
            liveDisconnected = true; liveOutage.playFromStart();
            notifications.state().reconnect();
        }
        checkNotificationAuth();
    }

    private void checkNotificationAuth() {
        if (shell != null) notifications.state().condition("auth", !client.isLoggedIn(),
                "Phiên đăng nhập đã hết hạn. Đăng nhập lại POS; giữ nguyên bill và mã xác nhận.", "@payment");
    }

    private void paymentNotifications() {
        notifications.state().payment(cart, payments);
        checkNotificationAuth();
    }

    private void paymentChanged() {
        if (closed) return;
        updateSpeakerConnection();
        paymentNotifications();
        if (shell == null || billLines == null) return;
        renderCart();
        if (status != null) status.setText(payments.detail());
        if (cart.state() == Cart.State.PAID && !cart.receipt().confirmation().equals(refreshedReceipt)) {
            refreshedReceipt = cart.receipt().confirmation(); refreshOrders();
        }
    }

    private void dockChanged() {
        if (closed) return;
        if (shell != null) {
            notifications.state().dock(dock.cards(), dock.snapshotOnline(), System.nanoTime());
            notifications.state().commands(dock.notificationCommands());
            checkNotificationAuth();
        }
        if (systemView == null) return;
        boolean signedIn = client.isLoggedIn();
        boolean readable = dock.snapshotOnline();
        long now = System.nanoTime();
        systemView.dock(signedIn, readable, dock.cards(), now);
        dockStatus.setText(dock.message());
        String blocked = dock.resetBlockReason(), feedback = dock.resetFeedback();
        resetDockLinks.setDisable(!blocked.isEmpty());
        resetDockStatus.setText(feedback.isEmpty() ? blocked : blocked.isEmpty() ? feedback : feedback + "\n" + blocked);
        showNode(resetDockStatus, !resetDockStatus.getText().isEmpty());
        for (DockSlotView slot : dockSlots) slot.update(signedIn && readable, now);
        for (OrderCardView card : orderCardViews.values()) card.actions.update();
    }

    private String billCode(String bill) {
        if (bill == null) return "Chưa gắn đơn";
        return dockOrders.stream().map(OrderDetail::order).filter(order -> bill.equals(order.id()))
                .map(Order::code).findFirst().orElse("Đơn ngoài danh sách phục vụ");
    }

    /** Nodes stay mounted while snapshots change, including focused controls and open receipts. */
    private final class DockSlotView {
        private final int id;
        private final VBox overview = new VBox(4);
        private final Label rf = label("", "system-badge");
        private final Label availability = label("", "dock-slot-status");
        private final Label pickup = label("", "muted");
        private final Label mapping = label("", "muted");
        private final Label age = label("", "muted");
        private final Label physical = label("", "muted");
        private final Label identity = label("", "muted");
        private final Label receipt = label("", "muted");
        private final Button call;
        private final Button stop;
        private final Button check;
        private final Button retry;
        private final VBox technical;

        private DockSlotView(int id) {
            this.id = id;
            overview.setId("dock-slot-" + id);
            overview.getStyleClass().addAll("system-card", "dock-slot");
            overview.getChildren().addAll(SystemView.iconTitle(SystemView.Icon.CARD, label("Thẻ rung " + id, "system-card-title")),
                    rf, availability, pickup, mapping, age);
            rf.setId("dock-rf-" + id);
            pickup.setId("dock-pickup-" + id);
            availability.setId("dock-availability-" + id);
            age.setId("dock-age-" + id);
            call = button("Thử gọi thẻ " + id, "secondary", () -> dock.testCall(id));
            call.setId("dock-test-call-" + id);
            stop = button("Dừng thẻ " + id, "secondary", () -> dock.stopCard(id));
            stop.setId("dock-stop-" + id);
            check = button("Xác nhận đã kiểm tra khe " + id, "secondary", () -> confirmDockCard(dock.card(id)));
            check.setId("dock-confirm-" + id);
            retry = button("Thử lại lệnh thẻ " + id + " · cùng ID", "secondary", () -> dock.retryCard(id));
            retry.setId("dock-card-retry-" + id);
            FlowPane controls = new FlowPane(8, 6, call, stop, check, retry);
            TitledPane receipts = new TitledPane("Lệnh / receipt thẻ " + id, new VBox(6, identity, receipt));
            receipts.setId("dock-receipts-" + id);
            receipts.setExpanded(false);
            receipts.setAnimated(false);
            receipts.getStyleClass().add("dock-details");
            technical = new VBox(8, label("Khe " + id, "field-label"), physical, controls, receipts);
            technical.setMinWidth(0);
            technical.getStyleClass().add("dock-technical-slot");
            for (Button control : List.of(call, stop, check, retry)) {
                control.setWrapText(true);
                control.setMinWidth(0);
                control.maxWidthProperty().bind(controls.widthProperty());
            }
        }

        private void update(boolean readable, long now) {
            vn.pos.dock.DockCard c = dock.card(id);
            boolean fresh = readable && c != null && c.fresh(now);
            if (!fresh || c.rfOnline() == null) SystemView.showStatus(overview, rf, SystemView.Tone.UNKNOWN, "RF chưa xác minh");
            else if (c.rfOnline()) SystemView.showStatus(overview, rf, SystemView.Tone.OK, "RF đã kết nối");
            else SystemView.showStatus(overview, rf, SystemView.Tone.DOWN, "Không có phản hồi RF");
            List<String> issues = dock.cardAllocationIssues(id);
            availability.setText(issues.isEmpty() ? "Sẵn sàng cấp" : "Chưa sẵn sàng · " + issues.getFirst());
            String stateClass = issues.isEmpty() ? "dock-ready" : "dock-blocked";
            if (!availability.getStyleClass().contains(stateClass)) {
                availability.getStyleClass().removeAll("dock-ready", "dock-blocked");
                availability.getStyleClass().add(stateClass);
            }
            pickup.setText(!readable ? "" : c != null && c.activeCapId() == null && c.billId() == null && c.lastReturnCapId() != null
                    ? "Lần gần nhất: đã trả thẻ" : dock.pickupStateForCard(id));
            mapping.setText(!readable ? "Chưa xác minh liên kết đơn"
                    : c == null ? "Chưa có dữ liệu liên kết" : billCode(c.billId()));
            age.setText(dock.snapshotAgeForCard(id));
            physical.setText(!fresh ? "Chưa có báo cáo mới để xác minh cảm biến, tải và servo."
                    : "Cảm biến: " + switch (c.present()) {
                        case "PRESENT" -> "Có thẻ tại khe";
                        case "ABSENT" -> "Không có thẻ tại khe";
                        default -> "Chưa xác định";
                    }
                    + "  |  Tải rung/còi: " + switch (c.alarm()) {
                        case "ON" -> "Đang bật";
                        case "OFF" -> "Đã tắt";
                        default -> "Chưa xác định";
                    }
                    + "  |  Servo: " + (c.servoBusy() ? "Đang chạy" : "Đứng yên")
                    + (c.fault() == null ? "" : "\nLỗi: " + c.fault()));
            identity.setText("Bill UUID: " + (c == null || c.billId() == null ? "—" : c.billId())
                    + "\nCAP UUID: " + (c == null || c.activeCapId() == null ? "—" : c.activeCapId()));
            receipt.setText(dock.receiptForCard(id));
            call.setDisable(!dock.canTestCall(id));
            stop.setDisable(!dock.canStop(id));
            check.setDisable(!dock.canConfirm(id));
            boolean retryable = dock.canRetryCard(id);
            retry.setDisable(!retryable);
            showNode(retry, retryable);
        }
    }

    private void confirmDockCard(vn.pos.dock.DockCard expected) {
        if (expected == null) return;
        if (confirm(stage, "Xác nhận ngoại lệ · khe " + expected.cardId(),
                "Đơn cũ: " + expected.billId() + "\nCAP cũ: " + expected.activeCapId()
                + "\nChỉ xác nhận sau khi thực sự đặt đúng thẻ về khe PRESENT, tắt tải và kiểm tra servo không chạy."
                + "\nKhông xác nhận thay hiệu chuẩn hoặc để thử đẩy lại. Server sẽ đối chiếu đúng CAP này."))
            dock.confirmCard(expected.cardId(), expected.activeCapId());
    }

    private void confirmResetDockLinks() {
        var first = dock.card(1);
        var second = dock.card(2);
        if (!dock.resetBlockReason().isEmpty() || first == null || second == null) return;
        long confirmedSession = session;
        String title = "Đặt lại dock và hai thẻ";
        Alert dialog = new Alert(Alert.AlertType.CONFIRMATION);
        dialog.initOwner(stage);
        dialog.setTitle(title);
        dialog.setHeaderText("Đưa hai servo về vị trí xuất phát và gỡ liên kết thẻ?");
        dialog.setContentText("Thẻ 1: " + resetBillLabel(first.billId()) + "\nThẻ 2: " + resetBillLabel(second.billId())
                + "\n\nChỉ tiếp tục khi dock có Wi-Fi ổn định, cả hai thẻ ở đúng khe và đã ngừng rung."
                + "\nServo sẽ di chuyển: để tay và vật cản ra khỏi cơ cấu. Không hủy đơn.");
        ButtonType cancel = new ButtonType("Quay lại", ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType reset = new ButtonType(title, ButtonBar.ButtonData.OTHER);
        dialog.getButtonTypes().setAll(cancel, reset);
        ((Button) dialog.getDialogPane().lookupButton(cancel)).setDefaultButton(true);
        style(dialog);
        if (dialog.showAndWait().orElse(cancel) == reset && !closed && session == confirmedSession)
            dock.resetCards(first.activeCapId(), second.activeCapId());
    }

    private String resetBillLabel(String bill) {
        return bill == null ? "Chưa gắn đơn" : billCode(bill) + " · " + bill;
    }

    private final class BillDockActions extends VBox {
        private OrderDetail detail;
        private int lastCard;
        private UUID lastCap;
        private final Label assignment = label("", "dock-assignment");
        private final Label pickup = label("", "dock-pickup-state");
        private final Label capReason = label("", "dock-reason");
        private final Label callReason = label("", "muted");
        private final Label actionMessage = label("", "status-message");
        private final Label receipt = label("", "muted");
        private final Button cap;
        private final Button call;
        private final Button stop;
        private final Button retry;

        private BillDockActions(OrderDetail detail) {
            super(8);
            this.detail = detail;
            String bill = detail.order().id();
            setId("dock-bill-" + bill);
            getStyleClass().add("dock-bill-actions");
            setMinWidth(0);
            assignment.setId("dock-assignment-" + bill);
            pickup.setId("dock-bill-pickup-" + bill);
            capReason.setId("dock-cap-reason-" + bill);
            callReason.setId("dock-call-reason-" + bill);
            actionMessage.setId("dock-bill-action-message-" + bill);
            cap = button("Cấp thẻ", "primary", () -> dock.allocate(this.detail));
            cap.setId("dock-cap-" + bill);
            call = button("Gọi khách", "secondary", () -> dock.call(this.detail));
            call.setId("dock-call-" + bill);
            stop = button("Dừng thẻ", "secondary", () -> {
                vn.pos.dock.DockCard c = dock.cardFor(bill);
                if (c != null) dock.stopCard(c.cardId());
            });
            stop.setId("dock-bill-stop-" + bill);
            retry = button("Thử lại lệnh · cùng ID", "secondary", () -> dock.retryBill(bill));
            retry.setId("dock-bill-retry-" + bill);
            FlowPane controls = new FlowPane(8, 8, cap, call, stop, retry);
            for (Button control : List.of(cap, call, stop, retry)) {
                control.setWrapText(true);
                control.setMinWidth(0);
                control.maxWidthProperty().bind(controls.widthProperty());
            }
            TitledPane receipts = new TitledPane("Chi tiết lệnh của đơn", receipt);
            receipts.setId("dock-bill-receipts-" + bill);
            receipts.setExpanded(false);
            receipts.setAnimated(false);
            receipts.getStyleClass().add("dock-details");
            getChildren().addAll(assignment, pickup, controls, capReason, callReason, actionMessage, receipts);
            update();
        }

        private void update() {
            String bill = detail.order().id();
            vn.pos.dock.DockCard c = dock.cardFor(bill);
            if (c != null) {
                lastCard = c.cardId();
                lastCap = c.activeCapId();
            }
            vn.pos.dock.DockCard previous = lastCard == 0 ? null : dock.card(lastCard);
            boolean returned = c == null && lastCap != null && previous != null
                    && lastCap.equals(previous.lastReturnCapId());
            var preview = dock.allocationPreview(detail);
            boolean canCap = preview.cardId() > 0;
            assignment.setText(c != null ? "Đã gắn thẻ " + c.cardId()
                    : canCap ? "Thẻ dự kiến: " + preview.cardId() : "Chưa gắn thẻ");
            pickup.setText(c != null ? dock.pickupStateForCard(c.cardId())
                    : returned ? "Đã trả thẻ " + lastCard + " · đã giải phóng liên kết"
                    : "Cấp thẻ sau khi bếp nhận đơn. Hệ thống tự chọn khe an toàn.");
            cap.setText(canCap ? "Cấp thẻ " + preview.cardId() : "Cấp thẻ");
            cap.setDisable(!canCap);
            call.setDisable(!dock.canCall(detail));
            stop.setDisable(c == null || !dock.canStop(c.cardId()));
            boolean retryable = dock.canRetryBill(bill);
            retry.setDisable(!retryable);
            showNode(retry, retryable);
            String reason = preview.message();
            capReason.setText(reason);
            showNode(capReason, !canCap && !reason.isBlank());
            callReason.setText(dock.callBlockReason(detail));
            showNode(callReason, !callReason.getText().isBlank());
            actionMessage.setText(dock.billActionMessage(bill));
            showNode(actionMessage, !actionMessage.getText().isBlank());
            receipt.setText(dock.receiptForBill(bill));
            setAccessibleText("Điều khiển thẻ cho đơn " + detail.order().code());
            for (Button control : List.of(cap, call, stop, retry))
                control.setAccessibleText(control.getText() + " cho đơn " + detail.order().code());
        }
    }

    private void createOrders() {
        orderStatus = label("", "muted");
        Button refresh = button("Làm mới", "secondary", this::refreshOrders);
        serviceSummary = label("Đang đọc trạng thái bếp…", "order-summary");
        dockOrders = List.of();
        orderCardViews.clear();
        orderCards = new FlowPane(12, 12); orderCards.setPadding(new Insets(2, 4, 12, 2));
        VBox content = new VBox(12, serviceSummary, orderStatus, orderCards);
        ScrollPane list = scroll(content); VBox.setVgrow(list, Priority.ALWAYS);
        ordersView = new VBox(16, heading("Đơn đang phục vụ", refresh),
                label("Đơn chờ giao ở đầu. Cấp / gọi thẻ theo từng đơn; hoàn tất giao món là thao tác riêng.", "muted"), list);
        ordersView.setId("orders-view");
    }

    private VBox createDockPanel() {
        dockSlots.clear();
        dockStatus = label(dock.message(), "muted");
        dockStatus.setId("dock-status");
        VBox[] slotCards = new VBox[2];
        VBox technical = new VBox(12);
        for (int id = 1; id <= 2; id++) {
            DockSlotView slot = new DockSlotView(id);
            dockSlots.add(slot);
            slotCards[id - 1] = slot.overview;
            technical.getChildren().add(slot.technical);
        }
        resetDockLinks = button("Đặt lại dock và hai thẻ", "danger-link", this::confirmResetDockLinks);
        resetDockLinks.setId("dock-reset-links");
        resetDockStatus = label("", "muted");
        resetDockStatus.setWrapText(true);
        resetDockStatus.setId("dock-reset-status");
        technical.getChildren().addAll(dockStatus, new Separator(), resetDockLinks, resetDockStatus);
        TitledPane technician = new TitledPane("Kỹ thuật dock", technical);
        technician.setId("dock-technician");
        technician.setAccessibleHelp("Mở kiểm tra khe, thử gọi, dừng, xác nhận ngoại lệ và xem chi tiết lệnh.");
        technician.setExpanded(false);
        technician.setAnimated(false);
        technician.getStyleClass().add("dock-details");
        VBox panel = new VBox(10, SystemView.cards(slotCards), technician);
        panel.setId("dock-panel");
        return panel;
    }

    private void refreshOrders() {
        if (ordersLoading) { ordersQueued = true; return; }
        ordersLoading = true;
        long epoch = session, request = ++orderRequest;
        orderStatus.setText("Đang tải đơn đang phục vụ…");
        client.activeOrders().whenComplete((orders, failure) -> fx(() -> {
            if (!valid(epoch) || request != orderRequest) return;
            ordersLoading = false;
            if (systemView != null) systemView.cloudResult(client.isLoggedIn(),
                    failure == null ? null : unwrap(failure), TIME.format(Instant.now()),
                    failure == null ? "" : message(failure));
            notifications.state().condition("snapshot", failure != null,
                    "Không tải được snapshot đơn. Dữ liệu hiển thị có thể đã cũ; kiểm tra mạng/API rồi Làm mới.", null);
            if (failure != null) notifications.state().reconnect();
            checkNotificationAuth();
            if (failure != null) orderStatus.setText("Không tải được đơn. Dữ liệu đang hiển thị có thể đã cũ. " + message(failure));
            else {
                notifications.state().orders(orders);
                List<OrderDetail> sorted = orders.stream().sorted(Comparator
                        .comparing((OrderDetail detail) -> !"BEP_DA_XONG".equals(detail.order().status()))
                        .thenComparing(detail -> detail.order().createdAt(), Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(detail -> detail.order().code())).toList();
                renderOrderCards(sorted);
                dockChanged();
                orderStatus.setText(sorted.size() + " đơn · cập nhật " + TIME.format(Instant.now()));
                long ready = sorted.stream().filter(detail -> "BEP_DA_XONG".equals(detail.order().status())).count();
                long received = sorted.stream().filter(detail -> !"BEP_DA_XONG".equals(detail.order().status()) && detail.progress() != null && detail.progress().receivedAt() != null).count();
                serviceSummary.setText(ready + " chờ giao    •    " + received + " bếp đã nhận    •    " + (sorted.size() - ready - received) + " chờ bếp nhận");
                ordersNavigation.setText(ready > 0 ? "Đơn phục vụ (" + ready + ")" : "Đơn phục vụ");
            }
            if (ordersQueued) { ordersQueued = false; refreshOrders(); }
        }));
    }

    private void renderOrderCards(List<OrderDetail> orders) {
        dockOrders = orders;
        Set<String> active = new HashSet<>();
        List<Node> desired = new ArrayList<>();
        for (OrderDetail detail : orders) {
            String bill = detail.order().id();
            active.add(bill);
            OrderCardView card = orderCardViews.get(bill);
            if (card == null) {
                card = new OrderCardView(detail);
                orderCardViews.put(bill, card);
            } else card.update(detail);
            desired.add(card);
        }
        orderCardViews.entrySet().removeIf(entry -> {
            if (active.contains(entry.getKey())) return false;
            entry.getValue().prefWidthProperty().unbind();
            return true;
        });
        if (desired.isEmpty()) {
            if (orderCards.getChildren().size() == 1 && orderCards.getChildren().getFirst() instanceof Label) return;
            desired.add(label("Không có đơn đang phục vụ. Đơn mới sẽ xuất hiện sau thanh toán.", "empty-state"));
        }
        orderCards.getChildren().removeIf(node -> !desired.contains(node));
        for (int i = 0; i < desired.size(); i++) {
            Node node = desired.get(i);
            if (i < orderCards.getChildren().size() && orderCards.getChildren().get(i) == node) continue;
            orderCards.getChildren().remove(node);
            orderCards.getChildren().add(i, node);
        }
    }

    private final class OrderCardView extends VBox {
        private OrderDetail detail;
        private final Label code = label("", "page-title");
        private final Label badge = label("", "badge");
        private final Label summary = label("", "muted");
        private final ScrollPane itemScroll = scroll(new VBox());
        private final VBox progress = new VBox();
        private final Button complete;
        private final BillDockActions actions;

        private OrderCardView(OrderDetail detail) {
            super(10);
            this.detail = detail;
            String bill = detail.order().id();
            setId("order-card-" + bill);
            getStyleClass().add("order-card");
            setMinWidth(0);
            setMinHeight(Region.USE_PREF_SIZE);
            setMaxHeight(Region.USE_PREF_SIZE);
            FlowPane header = new FlowPane(10, 6, code, badge);
            header.setMinWidth(0);
            code.maxWidthProperty().bind(header.widthProperty());
            badge.maxWidthProperty().bind(header.widthProperty());
            VBox title = new VBox(6, header, summary);
            itemScroll.getStyleClass().add("order-items");
            itemScroll.setPrefViewportHeight(72);
            itemScroll.setMinHeight(Region.USE_PREF_SIZE);
            itemScroll.setMaxHeight(Region.USE_PREF_SIZE);
            complete = button("Đã giao món · Hoàn tất", "secondary", () -> {});
            complete.setOnAction(event -> completeOrder(this.detail.order(), complete));
            complete.setId("order-complete-" + bill);
            complete.setWrapText(true);
            complete.setMaxWidth(Double.MAX_VALUE);
            actions = new BillDockActions(detail);
            VBox completion = new VBox(6, label("Giao món", "field-label"), complete,
                    label("Hoàn tất xác nhận giao đủ món, không gọi khách hoặc điều khiển thẻ.", "muted"));
            completion.getStyleClass().add("order-completion");
            getChildren().addAll(title, itemScroll, progress, actions, completion);
            prefWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(() -> {
                double available = Math.max(0, orderCards.getWidth() - 10);
                int columns = Math.max(1, (int) ((available + 12) / 432));
                return Math.max(0, Math.floor((available - 12 * (columns - 1)) / columns) - 1);
            }, orderCards.widthProperty()));
            setMaxWidth(Region.USE_PREF_SIZE);
            update(detail);
        }

        private void update(OrderDetail value) {
            OrderDetail previous = detail;
            detail = value;
            Order order = value.order();
            boolean ready = "BEP_DA_XONG".equals(order.status());
            boolean received = value.progress() != null && value.progress().receivedAt() != null;
            code.setText(order.code());
            summary.setText("Tạo lúc " + time(order.createdAt()) + " · " + money(order.total()));
            badge.setText(ready ? "Chờ giao · Bếp đã xong" : received ? "Bếp đã nhận" : "Chờ bếp nhận");
            badge.getStyleClass().removeAll("badge-ready", "badge-working", "badge-waiting");
            badge.getStyleClass().add(ready ? "badge-ready" : received ? "badge-working" : "badge-waiting");
            if (ready && !getStyleClass().contains("ready-card")) getStyleClass().add("ready-card");
            if (!ready) getStyleClass().remove("ready-card");
            if (itemScroll.getContent() instanceof VBox items && (items.getChildren().isEmpty()
                    || !previous.lines().equals(value.lines()) || !previous.order().note().equals(order.note()))) {
                VBox updated = (VBox) linesView(value.lines());
                updated.getChildren().add(label(order.note().isBlank() ? "Không có ghi chú" : "Ghi chú: " + order.note(), "order-note"));
                updated.setMinHeight(Region.USE_PREF_SIZE);
                updated.setPadding(new Insets(0, 6, 0, 0));
                itemScroll.setContent(updated);
            }
            itemScroll.setAccessibleText("Món và ghi chú của đơn " + order.code());
            if (progress.getChildren().isEmpty() || !Objects.equals(previous.progress(), value.progress()))
                progress.getChildren().setAll(progressView(value.progress()));
            complete.setText(completing.contains(order.code()) ? "Đang hoàn tất…" : "Đã giao món · Hoàn tất");
            complete.setDisable(!ready || completing.contains(order.code()));
            actions.detail = value;
            actions.update();
            setAccessibleText("Đơn " + order.code() + ". " + badge.getText());
        }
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
                historyFilters(find), historyStatus, list, paging);
        historyView.setId("history-view");
    }

    private HBox historyFilters(Button find) {
        VBox code = field("Mã đơn", historySearch); HBox.setHgrow(code, Priority.ALWAYS);
        HBox filters = new HBox(10, field("Ngày tạo đơn", historyDate), code, find);
        filters.setAlignment(Pos.BOTTOM_LEFT);
        return filters;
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
            pageLabel.setText("Trang " + (requestedPage + 1)); renderHistoryRows(orders);
            historyStatus.setText(orders.size() + " đơn trong trang · ngày " + historyDate.getConverter().toString(historyDate.getValue()));
        }));
    }

    private void renderHistoryRows(List<Order> orders) {
        historyRows.getChildren().clear();
        for (Order order : orders) {
            Button detail = button("Chi tiết", "secondary", () -> openDetail(order));
            VBox identity = new VBox(4, label(order.code(), "section-title"), label(time(order.createdAt()) + " · " + statusName(order.status()), "muted"));
            identity.setMinWidth(0); HBox.setHgrow(identity, Priority.ALWAYS);
            Label amount = label(money(order.total()), "line-total"); amount.setMinWidth(Region.USE_PREF_SIZE);
            detail.setMinWidth(Region.USE_PREF_SIZE);
            HBox row = new HBox(16, identity, amount, detail); row.setAlignment(Pos.CENTER_LEFT); row.getStyleClass().add("history-row");
            historyRows.getChildren().add(row);
        }
        if (orders.isEmpty()) historyRows.getChildren().add(label("Không có đơn trong trang này. Đổi ngày, mã tìm kiếm hoặc về trang trước.", "empty-state"));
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
            Label name = label(line.quantity() + " × " + line.name(), "line-name"); name.setWrapText(true);
            name.setMinWidth(0); name.setMaxWidth(Double.MAX_VALUE); HBox.setHgrow(name, Priority.ALWAYS);
            Label amount = label(money(line.price().multiply(BigDecimal.valueOf(line.quantity()))), "line-total"); amount.setMinWidth(Region.USE_PREF_SIZE);
            HBox row = new HBox(12, name, amount);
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
        if (payments.blocksLeaving()) { status.setText("Không đăng xuất làm mất phiên. Đóng phiên rõ trước nhận tiền hoặc xử lý cùng giao dịch đã nhận."); return; }
        if (cart.state() == Cart.State.PENDING || cart.state() == Cart.State.UNKNOWN) {
            status.setText("Không đăng xuất khi thanh toán chưa rõ kết quả. Thử lại cùng thanh toán; có thể dùng Đăng nhập lại POS nếu phiên đã hết hạn."); return;
        }
        if ((!cart.isEmpty() || !cart.note().isEmpty()) && cart.isEditable() && !confirm(stage, "Đăng xuất và bỏ nháp?", "Đơn nháp chưa thanh toán sẽ bị bỏ.")) return;
        if (dock.unresolved() && !confirm(stage, "Thẻ/lệnh dock đang theo dõi", "Đăng xuất chỉ dừng theo dõi; không gửi lệnh hoặc giải phóng thẻ đang gắn đơn.")) return;
        closeAdmin(); liveDebounce.stop(); client.unsubscribe();
        liveOutage.stop();
        notifications.state().resetOrders();
        serial.submit(BillProjection.waiting());
        long epoch = ++session; ++orderRequest; ordersLoading = false; ordersQueued = false;
        shell.setDisable(true);
        dock.stop().thenCompose(ignoredDock -> client.logout()).whenComplete((ignored, failure) -> fx(() -> {
            if (!valid(epoch)) return;
            if (cart.state() == Cart.State.PAID) payments.newOrder(); else cart.clearDraft();
            menu = List.of(); categories = List.of(); dockOrders = List.of(); images.clear(); completing.clear();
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
            dock.stop();
            ++orderRequest; ordersLoading = false; ordersQueued = false;
            client.login(email.getText().strip(), secret).whenComplete((ignored, failure) -> fx(() -> {
                if (!valid(epoch) || !dialog.isShowing()) return;
                submit.setDisable(false); closeButton.setDisable(false); email.setDisable(false); password.setDisable(false);
                if (failure != null) {
                    result.setText(message(failure));
                    liveChanged("Đăng nhập lại POS để kết nối cập nhật bếp.");
                    systemView.cloudResult(false, null, "", "");
                    dockChanged();
                } else {
                    dialog.close(); status.setText("Đã đăng nhập lại. Đơn và mã xác nhận không thay đổi.");
                    notifications.state().condition("auth", false, "", null);
                    systemView.cloudChecking();
                    liveChanged("Đang kết nối cập nhật bếp…");
                    dock.start();
                    dockChanged();
                    serial.submit(BillProjection.from(cart));
                    client.subscribe(() -> fx(() -> { if (valid(epoch)) liveDebounce.playFromStart(); }),
                            text -> fx(() -> { if (valid(epoch)) liveChanged(text); }));
                    refreshOrders(); refreshMenu();
                }
            }));
        });
        password.setOnAction(event -> submit.fire()); dialog.show();
    }

    private void openAdmin() {
        if (payments.blocksLeaving()) { status.setText("Không rời bill đang khóa sang quản trị menu."); return; }
        if (admin != null) { navigate(adminContent); return; }
        admin = new SupabaseClient(config);
        long epoch = ++adminEpoch;
        PasswordField password = new PasswordField(); password.setPromptText("Mật khẩu quản trị");
        TextField email = new TextField(config.adminEmail()); email.setEditable(false);
        adminStatus = label("Phiên quản trị riêng, không thay đổi phiên POS hoặc đơn nháp.", "muted");
        Button login = button("Đăng nhập quản trị", "primary", () -> {});
        Button cancel = button("Quay lại POS", "secondary", this::closeAdmin);
        adminContent = new VBox(16, label("Quản trị menu", "page-title"), field("Tài khoản quản trị", email), field("Mật khẩu", password), login, cancel, adminStatus);
        adminContent.getStyleClass().addAll("admin-root", "admin-login");
        adminContent.setPadding(new Insets(32));
        adminContent.setId("admin-view");
        adminContent.setMaxWidth(520); adminContent.setMaxHeight(Region.USE_PREF_SIZE);
        navigate(adminContent);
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

    private void buildAdmin() {
        adminStatus = label("Đang tải menu quản trị…", "muted");
        Button add = button("Thêm món", "primary", () -> editItem(null));
        Button groups = button("Danh mục", "secondary", this::manageCategories);
        Button refresh = button("Làm mới", "secondary", this::reloadAdmin);
        Button logout = button("Thoát quản trị", "secondary", this::closeAdmin);
        HBox controls = new HBox(8, add, groups, refresh, logout);
        Label account = label("Phiên quản trị: " + config.adminEmail() + "\nMọi thay đổi phải được máy chủ chấp nhận; đơn đã chọn giữ nguyên giá.", "muted");
        adminContent = new VBox(16, label("Quản trị menu", "page-title"), account, controls, adminStatus);
        adminContent.getStyleClass().add("admin-root");
        adminContent.setPadding(new Insets(24));
        adminContent.setId("admin-view");
        navigate(adminContent); reloadAdmin();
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
            renderAdminMenu();
        }));
    }

    private void renderAdminMenu() {
        while (adminContent.getChildren().size() > 4) adminContent.getChildren().remove(4);
        TextField filter = new TextField(); filter.setPromptText("Tìm món theo tên hoặc mã (gồm món đang ẩn)");
        filter.setAccessibleText("Tìm món quản trị theo tên hoặc mã");
        VBox rows = new VBox(8); ScrollPane list = scroll(rows); VBox.setVgrow(list, Priority.ALWAYS);
        Runnable render = () -> {
            rows.getChildren().clear(); String query = normalized(filter.getText());
            for (MenuItem item : adminMenu) {
                if (!normalized(item.code() + " " + item.name()).contains(query)) continue;
                Label name = label(item.name() + "  ·  " + item.code(), "line-name"); name.setWrapText(true);
                String group = adminCategories.stream().filter(c -> c.id().equals(item.categoryId())).map(Category::name).findFirst().orElse(item.categoryId());
                VBox identity = new VBox(4, name, label(group + " · " + money(item.price()) + (item.visible() ? " · Đang bán" : " · Đang ẩn"), "muted"));
                identity.setMinWidth(0); HBox.setHgrow(identity, Priority.ALWAYS);
                Button edit = button("Sửa", "secondary", () -> editItem(item)); edit.setMinWidth(Region.USE_PREF_SIZE);
                Button visible = button(item.visible() ? "Ẩn món" : "Hiện món", "secondary", () -> toggleItem(item)); visible.setMinWidth(Region.USE_PREF_SIZE);
                HBox row = new HBox(12, identity, edit, visible); row.setAlignment(Pos.CENTER_LEFT); row.getStyleClass().add("history-row"); rows.getChildren().add(row);
            }
            if (rows.getChildren().isEmpty()) rows.getChildren().add(label("Chưa có món phù hợp. Dùng Thêm món hoặc đổi từ khóa.", "empty-state"));
        };
        filter.textProperty().addListener((obs, old, value) -> render.run()); render.run();
        adminContent.getChildren().addAll(filter, list);
        adminStatus.setText(adminMenu.size() + " món · " + adminCategories.size() + " danh mục. Quyền ghi do máy chủ kiểm tra.");
    }

    private void toggleItem(MenuItem item) {
        if (!confirm(stage, item.visible() ? "Ẩn " + item.name() + "?" : "Hiện " + item.name() + "?", "Không thay đổi các snapshot đã có trong đơn.")) return;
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
        Dialog<Void> dialog = new Dialog<>(); dialog.initOwner(stage); dialog.setTitle("Danh mục món"); style(dialog);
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
        Dialog<Void> dialog = new Dialog<>(); dialog.initOwner(stage); dialog.setTitle(existing == null ? "Thêm danh mục" : "Sửa danh mục"); style(dialog);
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
        Dialog<Void> dialog = new Dialog<>(); dialog.initOwner(stage); dialog.setTitle(existing == null ? "Thêm món" : "Sửa món " + existing.code()); style(dialog);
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
            java.io.File file = chooser.showOpenDialog(stage);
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
        return !closed && epoch == adminEpoch && admin == connection && adminContent != null && stage.isShowing();
    }

    private void closeAdmin() {
        ++adminEpoch;
        SupabaseClient connection = admin; admin = null;
        boolean visible = workspace != null && adminContent != null && workspace.getChildren().contains(adminContent);
        adminContent = null;
        if (visible && !closed) navigate(salesView);
        if (connection != null) connection.logout().whenComplete((ignored, failure) -> connection.close());
        adminMenu = List.of(); adminCategories = List.of();
    }

    @Override public void close() {
        if (closed || payments.blocksLeaving()) return;
        closed = true; ++session; liveDebounce.stop(); dock.stop().whenComplete((ignored, failure) -> client.close());
        closeAdmin(); discovery.close(); serial.close(); speaker.close(); images.clear();
        liveOutage.stop(); notifications.close();
    }

    private void devicesChanged() {
        if (closed) return;
        updateTft(serial.status());
        updateSpeakerConnection();
    }

    private void updateTft(SerialDisplay.Status update) {
        if (!closed && systemView != null) systemView.tft(discovery.status(UartDiscovery.Role.TFT), update);
    }

    private void updateSpeakerConnection() {
        if (systemView != null) systemView.speaker(discovery.status(UartDiscovery.Role.SPEAKER),
                payments.notificationStatus(), payments.audioReady());
        if (speakerConfigStatus != null) speakerConfigStatus.setText(speakerDeviceText() + "\n" + payments.detail());
    }

    private String speakerDeviceText() {
        return discovery.status(UartDiscovery.Role.SPEAKER).text() + "\n" + payments.deviceStatus();
    }

    public SpeakerService speakerService() { return speaker; }
    public PaymentCoordinator paymentCoordinator() { return payments; }

    private void configureSpeaker() {
        if (speakerDialog != null && speakerDialog.isShowing()) { speakerDialog.getDialogPane().getScene().getWindow().requestFocus(); return; }
        Dialog<Void> dialog = new Dialog<>(); speakerDialog = dialog;
        dialog.initOwner(stage); dialog.setTitle("Loa chuyển khoản — UART riêng, SePay v1"); style(dialog);
        TextField ssid = new TextField(); ssid.setId("speaker-ssid");
        PasswordField wifiPassword = new PasswordField(); wifiPassword.setId("speaker-wifi-password");
        PasswordField token = new PasswordField(); token.setId("speaker-sepay-token");
        TextField account = new TextField(); account.setId("speaker-bank-account");
        account.setPromptText("Số tài khoản nhận, chỉ gồm chữ số; giữ số 0 ở đầu");
        Label result = label("Secret chỉ gửi tới ESP32 qua UART, không lưu trên máy tính. Lưu cấu hình không có nghĩa API đã sẵn sàng.", "muted");
        result.setId("speaker-config-result");
        speakerConfigResult = result;
        speakerConfigStatus = label(speakerDeviceText(), "muted"); speakerConfigStatus.setId("speaker-config-status");
        Button rescan = button("Tìm lại thiết bị tự động", "secondary", () -> {
            discovery.rescan();
            result.setText("Chỉ tìm cổng chưa được sở hữu; không ngắt thiết bị đang nối hoặc đổi UID trong phiên.");
        });
        rescan.setId("uart-rescan");
        Button saveWifi = button("Gửi và lưu Wi-Fi trên ESP32", "primary", () -> {
            try {
                if (!payments.canConfigure()) throw new IllegalStateException("Không đổi cấu hình khi đang có phiên hoặc phiên cũ chưa xử lý.");
                if (!speaker.ready()) throw new IllegalStateException("Chờ nhận diện ESP32 và STATUS thật trước.");
                if (!provisioning.isEmpty()) throw new IllegalStateException("Chờ lệnh cấu hình trước có kết quả rõ.");
                required(ssid.getText(), 32, "SSID");
                if (wifiPassword.getText().length() > 64) throw new IllegalArgumentException("Mật khẩu Wi-Fi tối đa 64 ký tự.");
                String id = speaker.command("CONFIG_WIFI", SpeakerProtocol.fields().put("ssid", ssid.getText()).put("password", wifiPassword.getText()).put("save", true));
                provisioning.put(id, "Wi-Fi");
                result.setText("Đã gửi Wi-Fi; chờ kết quả lệnh và trạng thái Wi-Fi thực.");
            } catch (RuntimeException failure) { result.setText(message(failure)); }
            finally { wifiPassword.clear(); }
        });
        saveWifi.setId("speaker-save-wifi");
        Button saveSepay = button("Gửi và lưu SePay v1 trên ESP32", "primary", () -> {
            try {
                if (!payments.canConfigure()) throw new IllegalStateException("Không đổi cấu hình khi đang có phiên hoặc phiên cũ chưa xử lý.");
                if (!speaker.ready()) throw new IllegalStateException("Chờ nhận diện ESP32 và STATUS thật trước.");
                if (!provisioning.isEmpty()) throw new IllegalStateException("Chờ lệnh cấu hình trước có kết quả rõ.");
                required(token.getText(), 512, "Token SePay v1"); required(account.getText(), 128, "Số tài khoản nhận");
                String id = speaker.command("CONFIG_SEPAY", SpeakerProtocol.fields().put("token", token.getText().strip()).put("account_number", account.getText()).put("save", true));
                provisioning.put(id, "SePay v1");
                result.setText("Đã gửi SePay v1; chờ kết quả lệnh. Không yêu cầu khách chuyển khi API chưa sẵn sàng.");
            } catch (RuntimeException failure) { result.setText(message(failure)); }
            finally { token.clear(); }
        });
        saveSepay.setId("speaker-save-sepay");
        VBox body = new VBox(10, label("TFT và loa luôn tự nhận diện trên USB–UART; không chọn COM bằng tay.", "muted"), rescan,
                speakerConfigStatus, field("SSID", ssid), field("Mật khẩu Wi-Fi", wifiPassword), saveWifi, new Separator(),
                field("SePay User API v1 Bearer token", token), field("Số tài khoản", account), saveSepay, result);
        body.setPadding(new Insets(16)); body.setPrefWidth(570);
        ScrollPane content = scroll(body); content.setPrefViewportHeight(620);
        dialog.getDialogPane().setContent(content); dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.setOnHidden(event -> { wifiPassword.clear(); token.clear(); speakerConfigStatus = null; speakerConfigResult = null; speakerDialog = null; });
        dialog.show();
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
    private static Button navButton(String text, String style, SystemView.Icon icon, Runnable action) {
        Button button = button(text, style, action);
        button.setGraphic(icon.graphic());
        button.setWrapText(true);
        return button;
    }
    private static VBox field(String text, Node control) {
        Label caption = label(text, "field-label"); caption.setLabelFor(control);
        if (control.getAccessibleText() == null) control.setAccessibleText(text);
        return new VBox(6, caption, control);
    }
    private static HBox heading(String text, Node right) {
        Label title = label(text, "page-title"); HBox.setHgrow(title, Priority.ALWAYS);
        title.setMinWidth(0); title.setMaxWidth(Double.MAX_VALUE);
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
