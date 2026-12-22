package vn.pos.dock;

import com.fasterxml.jackson.databind.JsonNode;
import vn.pos.api.ApiException;
import vn.pos.api.SupabaseClient;
import vn.pos.core.Domain.OrderDetail;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import static vn.pos.dock.DockTransport.Op.*;

/** Mutable state is confined to the UI dispatcher. Poll/reconnect only read; every write is manual. */
public final class DockCoordinator implements AutoCloseable {
    private static final Set<String> FINAL_STATUSES = Set.of("DONE", "FAILED", "UNKNOWN", "EXPIRED");
    private static final Set<String> STATUSES = Set.of("QUEUED", "SENT", "DONE", "FAILED", "UNKNOWN", "EXPIRED");
    private final DockTransport api;
    private final Consumer<Runnable> dispatch;
    private final Runnable changed;
    private final LongSupplier nanoTime;
    private final Map<String, Pending> commands = new LinkedHashMap<>();
    private final Map<String, Pending> billActions = new HashMap<>();
    private final Set<Integer> confirming = new HashSet<>();
    private final Map<UUID, JsonNode> observedReceipts = new HashMap<>();
    private final Set<UUID> readingObserved = new HashSet<>();
    private List<DockCard> cards = List.of();
    private ScheduledExecutorService timer;
    private boolean polling, online, disposed;
    private HomeReset homeReset;
    private boolean awaitingResetSnapshot;
    private int writesInFlight; // Includes requests from a stopped session until their futures actually settle.
    private long sessionGeneration;
    private String resetFeedback = "";
    private long generation;
    private int next = 1;
    private String account;
    private String message = "Dock chưa có dữ liệu; bán hàng vẫn hoạt động.";

    private static UUID newHomeCommandId() {
        UUID random = UUID.randomUUID();
        // Legacy relay passes the UUID unchanged; only the dock interprets this marker.
        return new UUID(0x444f434b00008000L | (random.getMostSignificantBits() & 0x00000000ffff0fffL),
                random.getLeastSignificantBits());
    }

    private static final class HomeReset {
        final UUID id = newHomeCommandId();
        final UUID first, second;
        String status = "";
        final List<DockCard> before;
        boolean sending, reading;
        HomeReset(UUID first, UUID second, List<DockCard> before) {
            this.first = first;
            this.second = second;
            this.before = before;
        }
    }

    private static final class Pending {
        final UUID id = UUID.randomUUID();
        final int card;
        final DockTransport.Op op;
        final UUID bill;
        final String feedbackBill;
        String failure = "";
        JsonNode receipt;
        boolean sending, reading, reconciled, resetReleased;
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
        this(api, dispatch, changed, System::nanoTime);
    }
    public DockCoordinator(DockTransport api, Consumer<Runnable> dispatch, Runnable changed, LongSupplier nanoTime) {
        this.api = Objects.requireNonNull(api);
        this.dispatch = Objects.requireNonNull(dispatch);
        this.changed = Objects.requireNonNull(changed);
        this.nanoTime = Objects.requireNonNull(nanoTime);
        account = api.currentEmail();
        sessionGeneration = api.sessionGeneration();
    }
    public void start() {
        if (timer != null) return;
        disposed = false;
        if (!Objects.equals(account, api.currentEmail())) {
            homeReset = null;
            cards = List.of();
            resetFeedback = "";
        } else if (homeReset != null) cards = homeReset.before;
        account = api.currentEmail();
        sessionGeneration = api.sessionGeneration();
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
        return homeReset != null || awaitingResetSnapshot
                || cards.stream().anyMatch(c -> c.billId() != null || c.activeCapId() != null || c.needsCheck())
                || commands.values().stream().anyMatch(p -> !p.reconciled && (!p.terminal()
                || p.op == CAP && !Set.of("FAILED", "EXPIRED").contains(p.status())));
    }
    private boolean authenticated() {
        return !disposed && api.isLoggedIn() && sessionGeneration == api.sessionGeneration()
                && Objects.equals(account, api.currentEmail());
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
        long now = nanoTime.getAsLong();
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
        return cardAllocationIssues(id, nanoTime.getAsLong());
    }
    private List<String> cardAllocationIssues(int id, long now) {
        List<String> issues = new ArrayList<>();
        if (homeReset != null || awaitingResetSnapshot) issues.add("Đang đặt lại cả hai thẻ.");
        if (!authenticated()) issues.add("Cần đăng nhập lại đúng tài khoản.");
        if (!online) issues.add("Không có kết nối đọc dock; kiểm tra mạng và chờ tải lại.");
        DockCard c = card(id);
        if (c == null) issues.add("Chưa có dữ liệu khe; kiểm tra kết nối dock.");
        else {
            if (c.ageUs() == null) issues.add("Chưa có tuổi dữ liệu từ máy chủ; chờ dock cập nhật.");
            else if (c.ageUs() < 0) issues.add("Thời điểm cập nhật ở tương lai so với máy chủ; chờ dữ liệu mới.");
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
        if (c == null || c.ageUs() == null) return "Chưa có tuổi dữ liệu từ máy chủ";
        if (c.ageUs() < 0) return "Thời điểm cập nhật ở tương lai so với máy chủ";
        long now = nanoTime.getAsLong();
        return c.ageSeconds(now) + "s · " + (c.fresh(now) ? "MỚI" : "CŨ");
    }

    public boolean canAllocate(OrderDetail detail) { return allocationPreview(detail).cardId() != 0; }
    private boolean localCapPending(int card) {
        return commands.values().stream().anyMatch(p -> p.card == card && p.op == CAP && capBlocked(p));
    }
    public String callBlockReason(OrderDetail detail) {
        if (homeReset != null || awaitingResetSnapshot) return "Chờ xác nhận kết quả đặt lại hai thẻ.";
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
        return authenticated() && homeReset == null && !awaitingResetSnapshot
                && (c == null || c.billId() == null && c.activeCapId() == null)
                && !localCapPending(id);
    }
    public boolean canStop(int id) { requireCard(id); return authenticated() && homeReset == null; }
    public boolean canConfirm(int id) {
        DockCard c = card(id);
        return authenticated() && homeReset == null && !awaitingResetSnapshot
                && online && c != null && c.canConfirm(nanoTime.getAsLong()) && !confirming.contains(id)
                && (c.activeCapId() != null || c.needsCheck());
    }

    /** One read cycle; also usable by isolated UI fixtures without starting the timer. */
    public void refresh() {
        if (!authenticated()) return;
        long g = generation;
        if (homeReset != null && !"DONE".equals(homeReset.status)) {
            readHomeReceipt(homeReset, g);
            return;
        }
        if (polling) {
            if (!cards.isEmpty()) changed.run(); // Age the displayed sample while the next read is outstanding.
            return;
        }
        polling = true;
        // Receipt failures are independent of the physical snapshot request.
        for (Pending p : commands.values()) readReceipt(p, g);
        // The server samples during the request. Counting from send, not delivery, never extends freshness.
        long requestStartNanos = nanoTime.getAsLong();
        api.cards().whenComplete((rows, error) -> dispatch.accept(() -> {
            if (!current(g)) return;
            polling = false;
            try {
                if (error != null) throw new CompletionException(error);
                if (!rows.isArray()) throw new IllegalArgumentException("Sai dữ liệu dock");
                List<DockCard> observed = new ArrayList<>();
                Set<Integer> ids = new HashSet<>();
                for (JsonNode row : rows) {
                    DockCard c = DockCard.read(row, requestStartNanos);
                    if (!ids.add(c.cardId())) throw new IllegalArgumentException("Trùng khe dock");
                    observed.add(c);
                }
                observed.sort(Comparator.comparingInt(DockCard::cardId));
                cards = List.copyOf(observed);
                online = true;
                if (homeReset != null && "DONE".equals(homeReset.status)) verifyHomeReadback();
                if (card(1) != null && card(2) != null) awaitingResetSnapshot = false;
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
        return authenticated() && homeReset == null && (!awaitingResetSnapshot || p.op == STOP)
                && !p.sending && !p.terminal() && !p.reconciled;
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
        if (p.resetReleased) return prefix + "liên kết đã giải phóng; không gửi lại lệnh cũ.";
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
        ++writesInFlight;
        api.submit(p.id, p.card, p.op, p.bill).whenComplete((result, error) -> dispatch.accept(() -> {
            --writesInFlight;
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
        long requestStartNanos = nanoTime.getAsLong();
        ++writesInFlight;
        api.confirmCard(id, expectedCapId).whenComplete((result, error) -> dispatch.accept(() -> {
            --writesInFlight;
            if (!current(g)) return;
            confirming.remove(id);
            if (error != null) message = "Chưa xác nhận khe " + id + ": " + safe(error) + ". Giữ nguyên liên kết.";
            else if ("OK".equals(result.path("code").asText()) && result.path("card").path("card_id").asInt() == id) {
                // The base-table RPC row has no age_us: keep freshness unknown until the next status read.
                DockCard confirmed = DockCard.read(result.get("card"), requestStartNanos);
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
    public String resetFeedback() { return resetFeedback; }

    /** Only the RPC knows about other terminals' commands and the server's exact SENT age. */
    public String resetBlockReason() {
        if (!authenticated()) return "Cần đăng nhập lại để đặt lại hai thẻ.";
        if (homeReset != null) {
            if (homeReset.sending) return "Đang gửi lệnh HOME cho cả hai thẻ.";
            if ("DONE".equals(homeReset.status)) return "HOME đã hoàn tất; đang đọc lại liên kết.";
            if (!homeReset.status.isEmpty()) return "Đang chờ dock hoàn tất HOME cho cả hai thẻ.";
            return ""; // A manual retry must use the original command, even if the snapshot aged.
        }
        if (awaitingResetSnapshot) return "Chờ đọc lại liên kết sau khi đặt lại hai thẻ.";
        if (writesInFlight != 0) return "Chờ thao tác đang gửi đến dock kết thúc.";
        if (!online) return "Chưa đọc được dock. Kiểm tra Wi-Fi và chờ dữ liệu mới.";
        long now = nanoTime.getAsLong();
        for (int id = 1; id <= 2; id++) {
            DockCard c = card(id);
            String slot = "Khe " + id + ": ";
            if (c == null) return slot + "chưa có dữ liệu.";
            if (!c.fresh(now)) return slot + "cần dữ liệu mới trong vòng 5 giây.";
            if (!"PRESENT".equals(c.present())) return slot + "chưa xác nhận có thẻ; đặt đúng thẻ vào khe.";
            if (c.servoBusy()) return slot + "chờ servo đứng yên.";
            if (!c.servoCalibrated()) return slot + "servo chưa hiệu chuẩn.";
            if (!"OFF".equals(c.alarm())) return slot + "chưa xác nhận thẻ đã ngừng rung.";
        }
        return "";
    }

    public void resetCards(UUID expected1, UUID expected2) {
        String blocked = resetBlockReason();
        if (!blocked.isEmpty()) { resetFeedback = blocked; changed.run(); return; }
        if (homeReset != null) {
            if (!Objects.equals(expected1, homeReset.first) || !Objects.equals(expected2, homeReset.second)) {
                resetFeedback = "CAP đã đổi; không thay CAP của lệnh HOME đang chờ xác nhận.";
                changed.run(); return;
            }
            sendHome(homeReset);
            return;
        }
        if (!Objects.equals(expected1, card(1).activeCapId()) || !Objects.equals(expected2, card(2).activeCapId())) {
            resetFeedback = "Liên kết CAP đã đổi; kiểm tra lại cả hai khe trước khi đặt lại.";
            changed.run(); return;
        }
        homeReset = new HomeReset(expected1, expected2, cards);
        // A poll started before this write must not resurrect old links or age after it.
        ++generation;
        polling = false;
        readingObserved.clear();
        for (Pending p : commands.values()) p.reading = false;
        sendHome(homeReset);
    }

    private void sendHome(HomeReset reset) {
        reset.sending = true;
        resetFeedback = "Đang gửi lệnh HOME cho cả hai thẻ.";
        long g = generation;
        ++writesInFlight;
        api.resetCards(reset.first, reset.second, reset.id).whenComplete((result, error) -> dispatch.accept(() -> {
            --writesInFlight;
            if (!current(g)) return;
            reset.sending = false;
            if (homeReset != reset) return;
            if (error == null && result != null && Set.of("OK", "EXISTING").contains(result.path("code").asText())
                    && acceptHomeReceipt(reset, result.path("command"))) return;
            if (!reset.status.isEmpty()) return;
            Throwable cause = error;
            while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
            if (cause instanceof ApiException e && e.status() >= 400 && e.status() < 500 && e.status() != 408) {
                homeReset = null;
                resetFeedback = "Không thể đặt lại hai thẻ: " + safe(e);
                reloadAfterHome();
                return;
            }
            resetFeedback = "Chưa xác nhận được lệnh HOME. Có thể thử lại cùng lệnh; chưa gỡ liên kết.";
            changed.run();
        }));
        changed.run();
    }

    private void readHomeReceipt(HomeReset reset, long g) {
        if (reset.reading) return;
        reset.reading = true;
        api.receipt(reset.id).whenComplete((rows, error) -> dispatch.accept(() -> {
            if (!current(g) || homeReset != reset) return;
            reset.reading = false;
            if (error == null && rows != null && rows.isArray() && rows.size() == 1)
                acceptHomeReceipt(reset, rows.get(0));
        }));
    }

    private boolean acceptHomeReceipt(HomeReset reset, JsonNode row) {
        String status = row.path("status").asText();
        if (!reset.id.toString().equals(row.path("command_id").asText())
                || row.path("card_id").asInt() != 1 || !"HOME".equals(row.path("op").asText())
                || !row.path("bill_id").isNull() || !STATUSES.contains(status)) return false;
        if (FINAL_STATUSES.contains(reset.status) || "SENT".equals(reset.status) && "QUEUED".equals(status))
            return true;
        if (status.equals(reset.status)) return true;
        reset.status = status;
        switch (status) {
            case "QUEUED" -> resetFeedback = "Đã xếp hàng lệnh HOME; đang chờ dock.";
            case "SENT" -> resetFeedback = "Dock đã nhận lệnh HOME; đang chờ cả hai servo về vị trí nghỉ.";
            case "DONE" -> {
                resetFeedback = "Dock báo HOME hoàn tất; đang đọc lại liên kết của cả hai thẻ.";
                reloadAfterHome();
                return true;
            }
            default -> {
                homeReset = null;
                resetFeedback = "UNKNOWN".equals(status) && "DOCK_HOME_UNCONFIRMED".equals(row.path("reason").asText())
                        ? "HOME UNKNOWN: chưa xác nhận servo về vị trí xuất phát. Kiểm tra firmware STM32; không cần nạp ESP32."
                        : "HOME " + status + ": không xác nhận đặt lại thành công. Kiểm tra cả hai khe.";
                reloadAfterHome();
                return true;
            }
        }
        changed.run();
        return true;
    }

    private void reloadAfterHome() {
        online = false;
        awaitingResetSnapshot = true;
        changed.run();
        refresh();
    }

    private void verifyHomeReadback() {
        DockCard first = card(1), second = card(2);
        if (first == null || second == null || !readbackMatches(first, homeReset.first)
                || !readbackMatches(second, homeReset.second)) return;
        retireOldCommands();
        homeReset = null;
        resetFeedback = cleared(first) && cleared(second)
                ? "Đã đưa cả hai servo về vị trí nghỉ và đọc lại: liên kết hai thẻ đã được gỡ."
                : "HOME đã hoàn tất; dữ liệu đọc lại cho thấy đã có liên kết CAP mới.";
    }

    private static boolean readbackMatches(DockCard c, UUID expected) {
        return cleared(c) || c.activeCapId() != null && !Objects.equals(c.activeCapId(), expected);
    }

    private static boolean cleared(DockCard c) {
        return c.billId() == null && c.activeCapId() == null && c.pickedUpCapId() == null && !c.needsCheck();
    }

    private void retireOldCommands() {
        for (Pending p : commands.values()) {
            if (p.reconciled || p.terminal() && !(p.op == CAP && capBlocked(p))) continue;
            p.resetReleased = true;
            p.reconciled = true;
        }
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
        if (homeReset != null) {
            homeReset.sending = false;
            homeReset.reading = false;
        } else resetFeedback = "";
        awaitingResetSnapshot = false;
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
