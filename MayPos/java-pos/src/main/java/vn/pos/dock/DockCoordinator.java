package vn.pos.dock;

import com.fasterxml.jackson.databind.JsonNode;
import vn.pos.api.ApiException;
import vn.pos.api.SupabaseClient;
import vn.pos.core.Domain.OrderDetail;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static vn.pos.dock.DockTransport.Op.*;

/** Mutable state is confined to the UI dispatcher. Poll/reconnect only read; every write is manual. */
public final class DockCoordinator implements AutoCloseable {
    private static final Set<String> FINAL_STATUSES = Set.of("DONE", "FAILED", "UNKNOWN", "EXPIRED");
    private static final Set<String> STATUSES = Set.of("QUEUED", "SENT", "DONE", "FAILED", "UNKNOWN", "EXPIRED");
    private final DockTransport api;
    private final Consumer<Runnable> dispatch;
    private final Runnable changed;
    private final Clock clock;
    private final Map<String, Pending> commands = new LinkedHashMap<>();
    private final Map<String, Pending> billActions = new HashMap<>();
    private final Set<Integer> confirming = new HashSet<>();
    private final Map<UUID, JsonNode> observedReceipts = new HashMap<>();
    private final Set<UUID> readingObserved = new HashSet<>();
    private List<DockCard> cards = List.of();
    private ScheduledExecutorService timer;
    private boolean polling, online, disposed;
    private long generation;
    private int next = 1;
    private String account;
    private String message = "Dock chưa có dữ liệu; bán hàng vẫn hoạt động.";

    private static final class Pending {
        final UUID id = UUID.randomUUID();
        final int card;
        final DockTransport.Op op;
        final UUID bill;
        final String feedbackBill;
        String failure = "";
        JsonNode receipt;
        boolean sending, reading, reconciled;
        Pending(int card, DockTransport.Op op, UUID bill, String feedbackBill) {
            this.card = card; this.op = op; this.bill = bill; this.feedbackBill = feedbackBill;
        }
        String status() { return receipt == null ? "" : receipt.path("status").asText(); }
        boolean terminal() { return FINAL_STATUSES.contains(status()); }
    }

    public DockCoordinator(SupabaseClient api, Consumer<Runnable> dispatch, Runnable changed) {
        this(DockTransport.authenticated(api), dispatch, changed);
    }
    public DockCoordinator(DockTransport api, Consumer<Runnable> dispatch, Runnable changed) {
        this(api, dispatch, changed, Clock.systemUTC());
    }
    public DockCoordinator(DockTransport api, Consumer<Runnable> dispatch, Runnable changed, Clock clock) {
        this.api = Objects.requireNonNull(api);
        this.dispatch = Objects.requireNonNull(dispatch);
        this.changed = Objects.requireNonNull(changed);
        this.clock = Objects.requireNonNull(clock);
        account = api.currentEmail();
    }
    public void start() {
        if (timer != null) return;
        disposed = false;
        account = api.currentEmail();
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "pos-dock"); t.setDaemon(true); return t;
        });
        timer.scheduleAtFixedRate(() -> dispatch.accept(this::refresh), 0, 1, TimeUnit.SECONDS);
    }
    public List<DockCard> cards() { return cards; }
    public DockCard card(int id) { return cards.stream().filter(c -> c.cardId() == id).findFirst().orElse(null); }
    public DockCard cardFor(String bill) { return cards.stream().filter(c -> bill.equals(c.billId())).findFirst().orElse(null); }
    public String message() { return message; }
    /** Structured read-only facts for UI alerts; receipt reason text is deliberately excluded. */
    public record NotificationCommand(String id, int card, String bill, String status, boolean reconciled) { }
    public boolean snapshotOnline() { return online; }
    public List<NotificationCommand> notificationCommands() {
        List<NotificationCommand> result = new ArrayList<>();
        Set<String> local = new HashSet<>();
        for (Pending p : commands.values()) {
            local.add(p.id.toString());
            result.add(new NotificationCommand(p.id.toString(), p.card, p.feedbackBill,
                    p.failure.isEmpty() ? p.status() : "UNKNOWN", p.reconciled));
        }
        for (DockCard c : cards) {
            if (c.activeCapId() == null || local.contains(c.activeCapId().toString())) continue;
            JsonNode receipt = observedReceipts.get(c.activeCapId());
            if (receipt != null) result.add(new NotificationCommand(c.activeCapId().toString(),
                    c.cardId(), c.billId(), receipt.path("status").asText(), false));
        }
        return List.copyOf(result);
    }
    public boolean unresolved() {
        return cards.stream().anyMatch(c -> c.billId() != null || c.activeCapId() != null || c.needsCheck())
                || commands.values().stream().anyMatch(p -> !p.reconciled && (!p.terminal()
                || p.op == CAP && !Set.of("FAILED", "EXPIRED").contains(p.status())));
    }
    private boolean authenticated() {
        return !disposed && api.isLoggedIn() && Objects.equals(account, api.currentEmail());
    }
    private boolean capBlocked(Pending p) {
        return p != null && !p.reconciled && !Set.of("FAILED", "EXPIRED").contains(p.status());
    }
    public record AllocationPreview(int cardId, String message) {}

    public AllocationPreview allocationPreview(OrderDetail detail) {
        List<String> issues = new ArrayList<>();
        if (!authenticated()) issues.add("Đăng nhập lại đúng tài khoản để cấp thẻ.");
        if (!online) issues.add("Chưa đọc được dock; kiểm tra mạng và chờ dữ liệu mới.");
        issues.addAll(billIssues(detail));
        if (detail != null) {
            if (detail.progress() != null && detail.progress().receivedAt() == null)
                issues.add("Chờ bếp nhận đơn trước khi cấp thẻ.");
            DockCard assigned = cardFor(detail.order().id());
            if (assigned != null) issues.add("Đơn đã gắn thẻ " + assigned.cardId() + "; không cấp thêm.");
            Pending pending = commands.get(detail.order().id() + ":CAP");
            if (capBlocked(pending)) issues.add("UNKNOWN".equals(pending.status())
                    ? "Chưa rõ kết quả cấp; kiểm tra thẻ hiện tại, không cấp thẻ khác."
                    : "Lệnh cấp trước chưa được giải quyết; xem phản hồi hoặc thử lại cùng lệnh.");
        }
        Instant now = clock.instant();
        List<String> first = cardAllocationIssues(1, now), second = cardAllocationIssues(2, now);
        if (issues.isEmpty()) {
            int target = next == 1 ? (first.isEmpty() ? 1 : second.isEmpty() ? 2 : 0)
                    : (second.isEmpty() ? 2 : first.isEmpty() ? 1 : 0);
            if (target != 0) return new AllocationPreview(target, "Sẵn sàng cấp thẻ " + target + ".");
        }
        if (!first.isEmpty()) issues.add("Thẻ 1: " + String.join(" · ", first));
        if (!second.isEmpty()) issues.add("Thẻ 2: " + String.join(" · ", second));
        return new AllocationPreview(0, String.join("\n", issues));
    }

    private static List<String> billIssues(OrderDetail detail) {
        List<String> issues = new ArrayList<>();
        if (detail == null) {
            issues.add("Chọn đơn để thao tác thẻ.");
            return issues;
        }
        if (detail.order().paidAt() == null) issues.add("Đơn chưa thanh toán.");
        if (detail.order().completedAt() != null || detail.progress() != null && detail.progress().endedAt() != null)
            issues.add("Đơn đã kết thúc; không thao tác thẻ cho đơn này.");
        if (!Set.of("DA_THANH_TOAN", "BEP_DA_XONG").contains(detail.order().status()))
            issues.add("Trạng thái đơn không cho phép thao tác thẻ; tải lại đơn.");
        if (detail.progress() == null) issues.add("Chưa có tiến trình bếp; tải lại đơn.");
        return issues;
    }

    public List<String> cardAllocationIssues(int id) {
        requireCard(id);
        return cardAllocationIssues(id, clock.instant());
    }
    private List<String> cardAllocationIssues(int id, Instant now) {
        List<String> issues = new ArrayList<>();
        if (!authenticated()) issues.add("Cần đăng nhập lại đúng tài khoản.");
        if (!online) issues.add("Không có kết nối đọc dock; kiểm tra mạng và chờ tải lại.");
        DockCard c = card(id);
        if (c == null) issues.add("Chưa có dữ liệu khe; kiểm tra kết nối dock.");
        else {
            if (c.seen() == null) issues.add("Chưa có thời điểm cập nhật; chờ dock gửi dữ liệu mới.");
            else if (c.seen().isAfter(now)) issues.add("Thời gian dock ở tương lai; đồng bộ giờ Windows rồi tải lại.");
            else if (!c.fresh(now)) issues.add("Dữ liệu cũ quá 5 giây; kiểm tra kết nối và chờ cập nhật.");
            if (!"PRESENT".equals(c.present())) issues.add("ABSENT".equals(c.present())
                    ? "Không có thẻ tại khe; đặt thẻ đúng vị trí."
                    : "Chưa xác định có thẻ; kiểm tra cảm biến khe.");
            if (!c.servoCalibrated()) issues.add("Servo chưa hiệu chuẩn; nhờ kỹ thuật hiệu chuẩn.");
            if (c.servoBusy()) issues.add("Servo đang bận; chờ chu kỳ kết thúc.");
            if (!Boolean.TRUE.equals(c.rfOnline())) issues.add("RF chưa kết nối; kiểm tra thẻ và kết nối RF.");
            if (!"OFF".equals(c.alarm())) issues.add("Báo động chưa tắt hoặc chưa rõ; kiểm tra và Dừng trước khi cấp.");
            if (c.billId() != null || c.activeCapId() != null)
                issues.add("Đang gắn đơn/lệnh cấp; chờ trả thẻ hoặc kiểm tra liên kết.");
            if (c.needsCheck()) issues.add("Khe cần kiểm tra; nhờ kỹ thuật xác nhận an toàn.");
        }
        if (localCapPending(id)) issues.add("Có lệnh cấp cục bộ chưa giải quyết; xem phản hồi, không cấp lặp.");
        return List.copyOf(issues);
    }

    public String snapshotAgeForCard(int id) {
        requireCard(id);
        DockCard c = card(id);
        if (c == null || c.seen() == null) return "Chưa có thời gian cập nhật";
        Instant now = clock.instant();
        if (c.seen().isAfter(now)) return "Giờ dock ở tương lai · đồng bộ giờ Windows";
        return Duration.between(c.seen(), now).toSeconds() + "s · " + (c.fresh(now) ? "MỚI" : "CŨ");
    }

    public boolean canAllocate(OrderDetail detail) { return allocationPreview(detail).cardId() != 0; }
    private boolean localCapPending(int card) {
        return commands.values().stream().anyMatch(p -> p.card == card && p.op == CAP && capBlocked(p));
    }
    public String callBlockReason(OrderDetail detail) {
        if (!authenticated()) return "Đăng nhập lại đúng tài khoản để Gọi.";
        List<String> issues = billIssues(detail);
        if (!issues.isEmpty()) return String.join(" ", issues);
        if (detail.progress().doneAt() == null || !"BEP_DA_XONG".equals(detail.order().status()))
            return "Chờ bếp làm xong trước khi Gọi.";
        if (cardFor(detail.order().id()) == null) return "Đơn chưa gắn thẻ; cấp thẻ trước khi Gọi.";
        return "";
    }
    public boolean canCall(OrderDetail detail) { return callBlockReason(detail).isEmpty(); }
    public boolean canTestCall(int id) {
        requireCard(id);
        DockCard c = card(id);
        return authenticated() && (c == null || c.billId() == null && c.activeCapId() == null)
                && !localCapPending(id);
    }
    public boolean canStop(int id) { requireCard(id); return authenticated(); }
    public boolean canConfirm(int id) {
        DockCard c = card(id);
        return authenticated() && online && c != null && c.canConfirm(clock.instant()) && !confirming.contains(id)
                && (c.activeCapId() != null || c.needsCheck());
    }

    /** One read cycle; also usable by isolated UI fixtures without starting the timer. */
    public void refresh() {
        if (disposed || polling || !api.isLoggedIn()) return;
        if (!Objects.equals(account, api.currentEmail())) {
            online = false; message = "Tài khoản đã đổi; đọc lại dock sau đăng nhập."; changed.run(); return;
        }
        polling = true;
        long g = generation;
        // Receipt failures are independent of the physical snapshot request.
        for (Pending p : commands.values()) readReceipt(p, g);
        api.cards().whenComplete((rows, error) -> dispatch.accept(() -> {
            if (!current(g)) return;
            polling = false;
            try {
                if (error != null) throw new CompletionException(error);
                if (!rows.isArray()) throw new IllegalArgumentException("Sai dữ liệu dock");
                List<DockCard> observed = new ArrayList<>();
                Set<Integer> ids = new HashSet<>();
                for (JsonNode row : rows) {
                    DockCard c = DockCard.read(row);
                    if (!ids.add(c.cardId())) throw new IllegalArgumentException("Trùng khe dock");
                    observed.add(c);
                }
                observed.sort(Comparator.comparingInt(DockCard::cardId));
                cards = List.copyOf(observed);
                online = true;
                for (DockCard c : cards)
                    if (c.activeCapId() != null && commands.values().stream().noneMatch(p -> p.id.equals(c.activeCapId())))
                        readObservedReceipt(c.activeCapId(), g);
                for (Pending p : commands.values()) {
                    DockCard c = card(p.card);
                    if (p.op == CAP && c != null && p.id.equals(c.lastReturnCapId())
                            && c.activeCapId() == null && c.billId() == null) p.reconciled = true;
                }
                message = "Dock · DONE chỉ kết thúc chu kỳ servo; trạng thái lấy thẻ theo từng khe.";
            } catch (RuntimeException failure) {
                online = false;
                message = "Không đọc được dock: " + safe(failure) + " · snapshot cũ; bán hàng không đổi.";
            }
            changed.run();
        }));
    }
    private boolean current(long g) { return g == generation && authenticated(); }
    private void readReceipt(Pending p, long g) {
        if (p.reading || p.terminal()) return;
        p.reading = true;
        api.receipt(p.id).whenComplete((rows, error) -> dispatch.accept(() -> {
            if (!current(g)) return;
            p.reading = false;
            if (error == null && rows.isArray() && rows.size() == 1) acceptReceipt(p, rows.get(0));
            changed.run();
        }));
    }
    private void readObservedReceipt(UUID id, long g) {
        JsonNode receipt = observedReceipts.get(id);
        if (receipt != null && FINAL_STATUSES.contains(receipt.path("status").asText())
                || !readingObserved.add(id)) return;
        api.receipt(id).whenComplete((rows, error) -> dispatch.accept(() -> {
            if (!current(g)) return;
            readingObserved.remove(id);
            if (error == null && rows.isArray() && rows.size() == 1
                    && id.toString().equals(rows.get(0).path("command_id").asText())
                    && STATUSES.contains(rows.get(0).path("status").asText()))
                observedReceipts.put(id, rows.get(0).deepCopy());
            changed.run();
        }));
    }
    private boolean acceptReceipt(Pending p, JsonNode row) {
        if (!p.id.toString().equals(row.path("command_id").asText())
                || !STATUSES.contains(row.path("status").asText()))
            return false;
        // A final receipt is immutable, including UNKNOWN.
        if (!p.terminal()) {
            p.receipt = row.deepCopy();
            if (p.terminal()) p.failure = "";
        }
        return true;
    }

    public void allocate(OrderDetail detail) {
        if (detail == null) return;
        String key = detail.order().id() + ":CAP";
        Pending previous = commands.get(key);
        if (capBlocked(previous)) { retry(previous); return; }
        AllocationPreview preview = allocationPreview(detail);
        if (preview.cardId() == 0) return;
        next = preview.cardId() == 1 ? 2 : 1;
        submit(key, preview.cardId(), CAP, UUID.fromString(detail.order().id()));
    }
    public void call(OrderDetail detail) {
        if (canCall(detail)) submit(detail.order().id() + ":CALL", cardFor(detail.order().id()).cardId(),
                CALL, UUID.fromString(detail.order().id()));
    }
    public void testCall(int id) { if (canTestCall(id)) submit("card:" + id + ":CALL", id, CALL, null); }
    public void stopCard(int id) { if (canStop(id)) submit("card:" + id + ":STOP", id, STOP, null); }
    private static void requireCard(int id) {
        if (id != 1 && id != 2) throw new IllegalArgumentException("Invalid dock card");
    }
    private void submit(String key, int card, DockTransport.Op op, UUID bill) {
        Pending p = commands.get(key);
        if (p != null && !p.terminal() && !p.reconciled) { retry(p); return; }
        DockCard assigned = card(card);
        String feedbackBill = bill != null ? bill.toString() : assigned == null ? null : assigned.billId();
        p = new Pending(card, op, bill, feedbackBill);
        commands.put(key, p);
        send(p);
    }
    private boolean retryable(Pending p) {
        return authenticated() && !p.sending && !p.terminal() && !p.reconciled;
    }
    public boolean canRetryBill(String bill) {
        return commands.values().stream().anyMatch(p -> bill.equals(p.feedbackBill) && retryable(p));
    }
    public boolean canRetryCard(int id) {
        requireCard(id);
        return commands.values().stream().anyMatch(p -> p.card == id && retryable(p));
    }
    public String billActionMessage(String bill) {
        Pending p = billActions.get(bill);
        if (p == null) return "";
        String action = switch (p.op) { case CAP -> "Cấp"; case CALL -> "Gọi"; case STOP -> "Dừng"; };
        String prefix = action + " thẻ " + p.card + ": ";
        if (p.op == CAP && p.reconciled) return prefix + "đã trả thẻ · đã giải phóng liên kết.";
        if (p.sending) return prefix + "đang gửi; chờ xác nhận.";
        if (!p.failure.isEmpty()) return prefix + p.failure;
        return prefix + switch (p.status()) {
            case "QUEUED" -> "đã nhận lệnh, đang chờ thực hiện.";
            case "SENT" -> "đã gửi đến dock; chờ kết quả.";
            case "DONE" -> p.op == CAP
                    ? "đã hoàn tất chu kỳ servo; xem trạng thái lấy thẻ, chưa xác nhận khách đã lấy."
                    : "dock báo hoàn tất lệnh.";
            case "UNKNOWN" -> "chưa rõ kết quả; kiểm tra thẻ, không xem là thành công.";
            case "FAILED" -> "lệnh thất bại; kiểm tra trạng thái trước thao tác mới.";
            case "EXPIRED" -> "lệnh hết hạn; kiểm tra trạng thái trước thao tác mới.";
            default -> "chưa có xác nhận; thử lại giữ nguyên lệnh.";
        };
    }
    public void retryBill(String bill) {
        commands.values().stream().filter(p -> bill.equals(p.feedbackBill)).forEach(this::retry);
    }
    public void retryCard(int id) {
        requireCard(id);
        commands.values().stream().filter(p -> p.card == id).forEach(this::retry);
    }
    private void retry(Pending p) { if (retryable(p)) send(p); }
    private void send(Pending p) {
        if (!retryable(p)) return;
        p.sending = true;
        p.failure = "";
        if (p.feedbackBill != null) billActions.put(p.feedbackBill, p);
        long g = generation;
        api.submit(p.id, p.card, p.op, p.bill).whenComplete((result, error) -> dispatch.accept(() -> {
            if (!current(g)) return;
            p.sending = false;
            if (p.terminal()) {
                message = describe(p);
                changed.run();
                return;
            }
            if (error != null) {
                p.failure = "chưa xác nhận (" + safe(error) + "). Thử lại giữ nguyên lệnh; không tự cấp thẻ khác.";
                message = "Thẻ " + p.card + " · " + p.op + ": " + p.failure;
            } else if (Set.of("OK", "EXISTING").contains(result.path("code").asText())
                    && acceptReceipt(p, result.path("command"))) {
                message = describe(p);
            } else {
                p.failure = "phản hồi không đúng hợp đồng; thử lại giữ nguyên lệnh.";
                message = "Thẻ " + p.card + ": " + p.failure;
            }
            changed.run();
        }));
        changed.run();
    }

    /** expectedCapId is captured before the operator dialog: never substitute a newer CAP. */
    public void confirmCard(int id, UUID expectedCapId) {
        requireCard(id);
        if (!authenticated() || confirming.contains(id)) return;
        DockCard observed = card(id);
        if (observed == null || !Objects.equals(observed.activeCapId(), expectedCapId)) {
            message = "Khe " + id + " đã đổi CAP; kiểm tra lại trước xác nhận."; changed.run(); return;
        }
        if (!canConfirm(id)) return;
        confirming.add(id);
        long g = generation;
        api.confirmCard(id, expectedCapId).whenComplete((result, error) -> dispatch.accept(() -> {
            if (!current(g)) return;
            confirming.remove(id);
            if (error != null) message = "Chưa xác nhận khe " + id + ": " + safe(error) + ". Giữ nguyên liên kết.";
            else if ("OK".equals(result.path("code").asText()) && result.path("card").path("card_id").asInt() == id) {
                DockCard confirmed = DockCard.read(result.get("card"));
                List<DockCard> updated = new ArrayList<>(cards);
                updated.removeIf(c -> c.cardId() == id); updated.add(confirmed);
                updated.sort(Comparator.comparingInt(DockCard::cardId)); cards = List.copyOf(updated);
                for (Pending p : commands.values())
                    if (p.op == CAP && p.card == id && Objects.equals(p.id, expectedCapId)) p.reconciled = true;
                message = "Đã xác nhận kiểm tra khe " + id + "; không giả lập kết quả servo.";
            } else message = "Khe " + id + ": xác nhận chưa được chấp nhận; giữ nguyên liên kết.";
            changed.run();
        }));
        changed.run();
    }
    /** Normal pickup waiting is unbounded; neither DONE nor raw presence proves removal. */
    public String pickupStateForCard(int id) {
        requireCard(id);
        DockCard c = card(id);
        if (c == null || c.activeCapId() == null) return "Chưa gắn thẻ";
        JsonNode receipt = commands.values().stream().filter(p -> p.id.equals(c.activeCapId()))
                .map(p -> p.receipt).filter(Objects::nonNull).findFirst()
                .orElse(observedReceipts.get(c.activeCapId()));
        String status = receipt == null ? "" : receipt.path("status").asText();
        if (c.pickedUp() && "PRESENT".equals(c.present()))
            return (c.servoBusy() ? "Đã đặt vào khe · chờ chu kỳ servo kết thúc"
                    : "Đã đặt vào khe · chờ xác nhận trả")
                    + (c.needsCheck() || "UNKNOWN".equals(status) ? " · cần kiểm tra" : "");
        if (c.needsCheck() || "UNKNOWN".equals(status)) return "Cần kiểm tra · chưa rõ kết quả cấp";
        if ("QUEUED".equals(status) || "SENT".equals(status)) return "Đang cấp";
        if (c.pickedUp()) return "Đã lấy thẻ";
        if ("DONE".equals(status)) return "Chờ lấy thẻ";
        return "Chưa rõ kết quả cấp";
    }
    public String receiptForBill(String bill) {
        return commands.values().stream().filter(p -> p.bill != null && p.bill.toString().equals(bill))
                .map(DockCoordinator::describe).reduce((a, b) -> a + "\n" + b).orElse("");
    }
    public String receiptForCard(int id) {
        String local = commands.values().stream().filter(p -> p.card == id).map(DockCoordinator::describe)
                .reduce((a, b) -> a + "\n" + b).orElse("");
        DockCard c = card(id);
        JsonNode observed = c == null ? null : observedReceipts.get(c.activeCapId());
        if (observed == null || commands.values().stream().anyMatch(p -> p.id.equals(c.activeCapId()))) return local;
        return "CAP " + c.activeCapId() + ": " + receiptStatus(CAP, observed.path("status").asText())
                + " " + observed.path("reason").asText("") + (local.isEmpty() ? "" : "\n" + local);
    }
    private static String describe(Pending p) {
        return "Thẻ " + p.card + " · " + p.op + " " + p.id + ": "
                + (p.receipt == null ? "chưa rõ / chờ receipt" : receiptStatus(p.op, p.status()) + " " + p.receipt.path("reason").asText(""));
    }
    private static String receiptStatus(DockTransport.Op op, String status) {
        return op == CAP && "DONE".equals(status) ? "DONE (chỉ hoàn tất chu kỳ servo)" : status;
    }
    public CompletableFuture<Void> stop() {
        disposed = true; ++generation;
        if (timer != null) { timer.shutdownNow(); timer = null; }
        online = false; polling = false; cards = List.of(); confirming.clear();
        readingObserved.clear();
        for (Pending p : commands.values()) { p.sending = false; p.reading = false; }
        // Retain uncertain command identity across logout/reconnect; never resend here.
        return CompletableFuture.completedFuture(null);
    }
    @Override public void close() { stop(); }
    private static String safe(Throwable error) {
        while (error.getCause() != null) error = error.getCause();
        if (error instanceof ApiException api) return "HTTP " + api.status() + " / " + api.code() + " · " + api.getMessage();
        return error instanceof IllegalArgumentException ? "dữ liệu không hợp lệ" : "mạng/API gián đoạn";
    }
}
