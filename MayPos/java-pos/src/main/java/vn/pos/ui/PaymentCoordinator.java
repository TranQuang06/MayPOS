package vn.pos.ui;

import com.fasterxml.jackson.databind.node.ObjectNode;
import vn.pos.api.ApiException;
import vn.pos.core.Domain.PaymentResult;
import vn.pos.core.Domain;
import vn.pos.serial.SpeakerProtocol;
import vn.pos.serial.SpeakerService;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/** Owner-thread state machine; JavaFX is only one possible owner. All bank decisions precede the RPC. */
public final class PaymentCoordinator {
    public enum Method { TIEN_MAT, CHUYEN_KHOAN }
    public enum State { DRAFT, OPENING, WAITING, INSUFFICIENT, CLOSING, RESERVED, UNKNOWN, PAID, LOST }
    public interface Speaker {
        /** Throw only before queue acceptance; uncertain transport failures arrive via onSpeaker with this returned ID retained. */
        String command(String type, ObjectNode fields);
        void acknowledge(ObjectNode fields);
        void forget(String messageId);
        void setSessionActive(boolean active);
    }
    @FunctionalInterface public interface PaymentPort { CompletionStage<PaymentResult> pay(Cart.Payment payment); }
    private record Transaction(String account, String id, String session, Instant date, long amount, String type) { }
    private static final class Seen {
        final Transaction transaction;
        String result;
        Seen(Transaction transaction, String result) { this.transaction = transaction; this.result = result; }
    }
    private final Cart cart;
    private final Speaker speaker;
    private final PaymentPort payments;
    private final BooleanSupplier loggedIn;
    private final Executor owner;
    private final Runnable changed;
    // Never evict a reservation to make space. Overflow stops auto rather than forgetting an identity.
    private final Map<String, Seen> seen = new HashMap<>();
    private final Map<String, Transaction> eventIdentities = new HashMap<>();
    private final ArrayDeque<ObjectNode> recoveryFrames = new ArrayDeque<>();
    private Method method = Method.TIEN_MAT;
    private State state = State.DRAFT;
    private String deviceBoot, sessionBoot, sessionId, accountNumber, openCommand, closeCommand, syncCommand, committedSession, committedBoot;
    private Instant openedAt;
    private long frozenTotal, lastAmount;
    private boolean notificationAttention, notificationRpcUnknown;
    private String lastTransactionIdentity;
    private boolean available, wifi, apiReady, audioReady, receivedMoney, synchronizedSession, rpcPending, orphaned, needsSync, remoteBusy, remoteIdle;
    private String closeReason, detail = "Đơn nháp";
    private boolean invalidAccountNumber;
    private Seen reserved;
    private ObjectNode reservedFrame, committedFrame;

    public PaymentCoordinator(Cart cart, Speaker speaker, PaymentPort payments, BooleanSupplier loggedIn, Executor owner, Runnable changed) {
        this.cart = Objects.requireNonNull(cart); this.speaker = Objects.requireNonNull(speaker);
        this.payments = Objects.requireNonNull(payments); this.loggedIn = Objects.requireNonNull(loggedIn);
        this.owner = Objects.requireNonNull(owner); this.changed = Objects.requireNonNull(changed);
    }
    public Method method() { return method; }
    public State state() { return state; }
    public String sessionId() { return sessionId; }
    public Instant openedAt() { return openedAt; }
    public long lastAmount() { return lastAmount; }
    public long frozenTotal() { return frozenTotal; }
    public String detail() { return detail; }
    public boolean isActive() { return sessionId != null && state != State.PAID; }
    public boolean blocksLeaving() { return isActive() || rpcPending || cart.state() == Cart.State.UNKNOWN; }
    public boolean canCloseWait() {
        return state == State.WAITING && !receivedMoney && synchronizedSession && available && wifi && apiReady;
    }
    public boolean canRetryPayment() { return state == State.UNKNOWN && !rpcPending && (method == Method.TIEN_MAT || reserved != null); }
    public boolean canOpenWait() { return cart.isEditable() && !cart.isEmpty() && available && wifi && apiReady && !orphaned && !remoteBusy && deviceBoot != null; }
    public boolean canConfigure() { return !isActive() && !orphaned && !remoteBusy; }
    /** Read-only notification facts; identifiers never appear in alert text. */
    public record NotificationStatus(String transaction, boolean received, boolean available, boolean wifi,
                                     boolean apiReady, boolean attention) { }
    public NotificationStatus notificationStatus() {
        return new NotificationStatus(lastTransactionIdentity, receivedMoney, available, wifi, apiReady,
                orphaned || notificationAttention || notificationRpcUnknown || state == State.UNKNOWN || state == State.LOST);
    }
    boolean audioReady() { return available && audioReady; }
    String summary() {
        return switch (state) {
            case DRAFT -> method == Method.TIEN_MAT ? detail
                    : orphaned ? "Còn phiên cũ. Kiểm tra ngân hàng."
                    : invalidAccountNumber ? "Sai số tài khoản. Kiểm tra loa."
                    : !cart.isEmpty() && !canOpenWait() ? "Loa chưa sẵn sàng." : detail;
            case OPENING -> !available || !wifi || !apiReady ? "Mất kết nối. Chưa chuyển tiền."
                    : notificationAttention ? "Đang thử mở lại. Chưa chuyển tiền." : "Đang mở phiên…";
            case WAITING -> !available || !wifi || !apiReady ? "Mất kết nối. Giữ nguyên đơn."
                    : !synchronizedSession ? "Đang tự đối chiếu…" : "Chờ chuyển khoản";
            case INSUFFICIENT -> lastAmount > 0 && lastAmount < frozenTotal
                    ? "Chưa đủ tiền. Không chuyển bù." : "Đã nhận tiền. Đang đối chiếu…";
            case CLOSING -> !available || !wifi || !apiReady ? "Mất kết nối. Chưa đóng phiên."
                    : "Đang kiểm tra để đóng phiên…";
            case RESERVED -> "Đang lưu thanh toán…";
            case UNKNOWN -> "Chưa rõ thanh toán. Không thu lại.";
            case PAID -> "Đã thanh toán · " + cart.receipt().code();
            case LOST -> "Mất phiên. Kiểm tra ngân hàng.";
        };
    }
    public String deviceStatus() {
        return "Loa: " + (available ? "UART đã phản hồi" : "UART chưa sẵn sàng")
                + " · Wi-Fi " + (wifi ? "có" : "không") + " · API " + (apiReady ? "sẵn sàng" : "chưa sẵn sàng")
                + " · audio " + (audioReady ? "sẵn sàng" : "lỗi/chưa sẵn sàng")
                + (invalidAccountNumber ? " · Số tài khoản SePay v1 không hợp lệ: chỉ dùng chữ số 0–9, giữ số 0 ở đầu." : "")
                + (orphaned ? " · Có phiên cũ/mất phiên: kiểm tra thủ công, không tự ghép lại."
                : remoteBusy && !isActive() ? " · Đợi ESP32 kết thúc phiên đã commit." : "");
    }
    public void selectMethod(Method value) {
        if (!cart.isEditable() || isActive()) throw new IllegalStateException("Phương thức đang khóa. Chỉ đổi sau khi đóng phiên rõ chưa nhận tiền.");
        method = Objects.requireNonNull(value); detail = "Đơn nháp";
        changed.run();
    }
    public void startBankWait() {
        if (method != Method.CHUYEN_KHOAN || !canOpenWait()) throw new IllegalStateException("Chưa sẵn sàng nhận chuyển khoản. Kiểm tra UART, Wi-Fi, API và phiên cũ.");
        if (!loggedIn.getAsBoolean()) throw new IllegalStateException("Đăng nhập lại POS trước khi mở phiên.");
        frozenTotal = cart.total().longValueExact();
        if (frozenTotal <= 0) throw new IllegalStateException("Bill chuyển khoản phải có tổng dương.");
        cart.beginPayment(); sessionId = UUID.randomUUID().toString(); sessionBoot = deviceBoot;
        openedAt = null; accountNumber = null; receivedMoney = false; lastAmount = 0; reserved = null; reservedFrame = null;
        notificationAttention = false; lastTransactionIdentity = null;
        synchronizedSession = false; needsSync = false; remoteIdle = false;
        openCommand = null; closeCommand = null; syncCommand = null; recoveryFrames.clear();
        state = State.OPENING; speaker.setSessionActive(true);
        detail = "Đang mở phiên. Chưa chuyển tiền.";
        try { openCommand = speaker.command("OPEN_WAIT", SpeakerProtocol.fields().put("session_id", sessionId).put("total", frozenTotal)); }
        catch (RuntimeException notEnqueued) {
            cart.releaseUnpaidWait(); state = State.DRAFT; sessionId = null; sessionBoot = null;
            speaker.setSessionActive(false); detail = "Chưa gửi được lệnh. Kiểm tra loa.";
        }
        changed.run();
    }
    public void payCash() {
        if (method != Method.TIEN_MAT || isActive() || rpcPending || !(state == State.DRAFT || state == State.UNKNOWN))
            throw new IllegalStateException("Không thể xác nhận tiền mặt ở trạng thái này.");
        cart.beginPayment(); submitRpc();
    }
    public void retryPayment() {
        if (!canRetryPayment()) throw new IllegalStateException("Không có thanh toán cần gửi lại.");
        cart.beginPayment(); submitRpc();
    }
    public void closeWait(String reason) {
        if (!canCloseWait() || !(reason.equals("CANCEL") || reason.equals("CHANGE_METHOD")))
            throw new IllegalStateException("Đã nhận tiền hoặc phiên chưa rõ; không được hủy/đổi tiền mặt.");
        State previous = state;
        closeReason = reason; state = State.CLOSING; detail = "Đang kiểm tra để đóng phiên…";
        try { closeCommand = speaker.command("CLOSE_WAIT", SpeakerProtocol.fields().put("session_id", sessionId).put("reason", reason)); }
        catch (IllegalStateException notEnqueued) {
            state = previous;
            throw new IllegalStateException("Chưa gửi được lệnh đóng phiên. Thử lại.", notEnqueued);
        }
        changed.run();
    }
    public void newOrder() {
        if (blocksLeaving()) throw new IllegalStateException("Phiên/tiền đã nhận đang khóa.");
        cart.newOrder(); state = State.DRAFT; sessionId = null; sessionBoot = null; openedAt = null;
        reserved = null; reservedFrame = null; receivedMoney = false; lastAmount = 0; frozenTotal = 0;
        notificationAttention = false; notificationRpcUnknown = false; lastTransactionIdentity = null;
        detail = "Đơn nháp"; changed.run();
    }
    public void onSpeaker(SpeakerService.Event event) {
        if (event instanceof SpeakerService.Link link) {
            available = link.available();
            if (!available) {
                audioReady = false;
                wifi = false; apiReady = false;
                remoteIdle = false;
                if (isActive() && state != State.LOST) requireReadback();
            }
        } else if (event instanceof SpeakerService.Fault) {
            if (isActive() && state != State.LOST) {
                remoteIdle = false;
                notificationAttention = true;
                requireReadback();
            }
        } else if (event instanceof SpeakerService.Timeout timeout) {
            if (isActive() && state != State.LOST) {
                String id = timeout.messageId();
                if (id.equals(syncCommand)) requireReadback();
                if (needsSync || id.equals(openCommand) || id.equals(closeCommand)) notificationAttention = true;
            }
        } else if (event instanceof SpeakerService.Frame frame) {
            try { onFrame(frame.value()); }
            catch (IllegalArgumentException | DateTimeParseException failure) {
                if (isActive()) lose("Dữ liệu phiên không hợp lệ; kiểm tra thủ công, không tự xác nhận.");
                else detail = "Frame loa không hợp lệ; không thanh toán.";
            }
        }
        changed.run();
    }
    private void requireReadback() {
        synchronizedSession = false; needsSync = true;
        speaker.forget(syncCommand); syncCommand = null; recoveryFrames.clear();
    }
    private void onFrame(ObjectNode frame) {
        String boot = SpeakerProtocol.text(frame, "boot_id");
        if (isActive() && !Objects.equals(boot, sessionBoot)) { lose("ESP32 đã restart/đổi boot. Giữ bill và kiểm tra thủ công; không tự gán tiền lại."); return; }
        String type = SpeakerProtocol.text(frame, "type");
        if ((type.equals("ERROR") || (type.equals("RESULT") && !frame.path("ok").asBoolean(false)))
                && "INVALID_ACCOUNT_NUMBER".equals(frame.path("code").asText())) {
            invalidAccountNumber = true; apiReady = false;
            detail = "Số tài khoản SePay v1 không hợp lệ. Chỉ dùng chữ số 0–9 và giữ số 0 ở đầu; chưa yêu cầu khách chuyển tiền.";
        }
        if (type.equals("STATUS")) { status(frame, boot); return; }
        if (type.equals("TRANSACTION")) {
            if (isActive() && !synchronizedSession && state != State.LOST) {
                if (recoveryFrames.size() >= 256) { lose("Tràn hàng đợi đọc bù. Kiểm tra thủ công."); return; }
                recoveryFrames.addLast(frame.deepCopy()); return;
            }
            transaction(frame); return;
        }
        String reply = SpeakerProtocol.nullableText(frame, "reply_to");
        if (type.equals("WAIT_READY") && openCommand != null && openCommand.equals(reply)) {
            ready(frame); return;
        }
        if (type.equals("WAIT_CLOSED") && closeCommand != null && closeCommand.equals(reply)) {
            if (!synchronizedSession && state != State.LOST && !idleCloseProof(frame)) {
                if (state == State.LOST) return;
                if (recoveryFrames.size() >= 256) { lose("Tràn hàng đợi đọc bù. Kiểm tra thủ công."); return; }
                recoveryFrames.addLast(frame.deepCopy()); return;
            }
            closed(frame); return;
        }
        if (Objects.equals(reply, syncCommand) && syncCommand != null && (type.equals("RESULT") || type.equals("ERROR"))) {
            if (type.equals("RESULT") && frame.path("ok").asBoolean(false) && !frame.path("code").asText().equals("PENDING")) {
                if (state != State.CLOSING) notificationAttention = false;
                syncCommand = null; synchronizedSession = true; needsSync = false; drainRecovery();
            } else if (type.equals("ERROR") || !frame.path("ok").asBoolean(false)) {
                notificationAttention = true;
                requireReadback();
            }
            return;
        }
        if (reply != null && isActive() && state != State.LOST
                && (type.equals("ERROR") || (type.equals("RESULT") && !frame.path("ok").asBoolean(false)))) {
            if (reply.equals(openCommand)) {
                // These responses reject OPEN before the firmware creates a payment window.
                switch (frame.path("code").asText()) {
                    case "NOT_READY", "INVALID_ACCOUNT_NUMBER", "INVALID_TOTAL", "OPEN_REJECTED" -> {
                        releaseWait();
                        detail = "Chưa mở phiên. Kiểm tra loa.";
                    }
                    default -> lose("Loa không xác nhận mở phiên.");
                }
            } else if (reply.equals(closeCommand)) lose("Loa không xác nhận đóng phiên.");
        }
    }
    private void status(ObjectNode frame, String boot) {
        boolean wasOnline = wifi && apiReady;
        deviceBoot = boot; available = true;
        wifi = frame.path("wifi").asBoolean(false); apiReady = frame.path("api_ready").asBoolean(false); audioReady = frame.path("audio_ready").asBoolean(false);
        invalidAccountNumber = "INVALID_ACCOUNT_NUMBER".equals(frame.path("error").asText());
        if (apiReady) {
            try { SpeakerProtocol.accountNumber(frame); }
            catch (IllegalArgumentException invalid) { invalidAccountNumber = true; }
        }
        if (invalidAccountNumber) apiReady = false;
        String remoteSession = SpeakerProtocol.nullableText(frame, "session_id");
        String remoteState = SpeakerProtocol.text(frame, "session_state");
        remoteIdle = remoteSession == null && remoteState.equals("IDLE");
        remoteBusy = !remoteIdle;
        if (!isActive()) {
            // A fresh Java process must not adopt an ESP32 session whose snapshot it does not possess.
            boolean committedPeer = remoteSession != null && remoteSession.equals(committedSession) && boot.equals(committedBoot);
            orphaned |= remoteState.equals("LOST") || (remoteSession != null && !committedPeer);
            // RESERVED stops ESP32 event retries; a lost one-shot COMMITTED must not strand the next bill.
            if (committedPeer && remoteState.equals("RESERVED") && committedFrame != null) ack(committedFrame, "COMMITTED");
            speaker.setSessionActive(orphaned || remoteBusy);
            return;
        }
        if (state == State.LOST) return;
        if (remoteState.equals("LOST")) { lose("ESP32 báo mất phiên/không đủ dữ liệu. Kiểm tra thủ công."); return; }
        if (!Objects.equals(remoteSession, sessionId)) {
            // OPEN can be in flight; no session is expected until its first acceptance.
            if (state == State.OPENING && remoteIdle) return;
            // IDLE alone cannot close the local bill. A replayed WAIT_CLOSED still has to prove NONE.
            if (state == State.CLOSING && remoteIdle) {
                ObjectNode receipt = recoveryFrames.stream()
                        .filter(candidate -> "WAIT_CLOSED".equals(candidate.path("type").asText()))
                        .findFirst().orElse(null);
                if (receipt != null && idleCloseProof(receipt)) closed(receipt);
                return;
            }
            lose("Loa không còn giữ đúng phiên. Giữ bill và kiểm tra thủ công."); return;
        }
        if (wasOnline && (!wifi || !apiReady)) requireReadback();
        if (openedAt == null && !remoteState.equals("OPENING")) {
            String timestamp = SpeakerProtocol.nullableText(frame, "opened_at");
            if (timestamp != null) {
                openedAt = Instant.parse(timestamp); accountNumber = SpeakerProtocol.accountNumber(frame);
                speaker.forget(openCommand); openCommand = null;
                state = State.WAITING;
            }
        }
        if (openedAt != null) {
            if (!Objects.equals(openedAt, Instant.parse(SpeakerProtocol.text(frame, "opened_at")))
                    || !Objects.equals(accountNumber, SpeakerProtocol.accountNumber(frame))) {
                lose("Tài khoản/mốc mở phiên bị thay đổi. Kiểm tra thủ công."); return;
            }
            if (!synchronizedSession && syncCommand == null && wifi && apiReady) beginSync();
        }
    }
    private void ready(ObjectNode frame) {
        if (!isActive() || state == State.LOST || !Objects.equals(SpeakerProtocol.text(frame, "session_id"), sessionId)) return;
        Instant opening = Instant.parse(SpeakerProtocol.text(frame, "opened_at"));
        String account = SpeakerProtocol.accountNumber(frame);
        if (openedAt != null && (!openedAt.equals(opening) || !Objects.equals(account, accountNumber))) { lose("Mốc mở/tài khoản không khớp. Kiểm tra thủ công."); return; }
        openedAt = opening; accountNumber = account;
        speaker.forget(openCommand); openCommand = null;
        state = State.WAITING;
        if (needsSync) {
            if (available && wifi && apiReady && syncCommand == null) beginSync();
        } else synchronizedSession = true;
        if (synchronizedSession) notificationAttention = false;
        drainRecovery();
    }
    private void beginSync() {
        synchronizedSession = false; needsSync = true;
        try { syncCommand = speaker.command("SYNC_WAIT", SpeakerProtocol.fields().put("session_id", sessionId).put("opened_at", openedAt.toString())); }
        catch (IllegalStateException unavailable) { notificationAttention = true; }
    }
    private void drainRecovery() {
        if (!synchronizedSession || state == State.LOST || recoveryFrames.isEmpty()) return;
        record Candidate(ObjectNode frame, String id) { }
        var transactions = new java.util.ArrayList<Candidate>();
        var closing = new java.util.ArrayList<ObjectNode>();
        while (!recoveryFrames.isEmpty()) {
            ObjectNode frame = recoveryFrames.removeFirst();
            if (frame.path("type").asText().equals("TRANSACTION")) transactions.add(new Candidate(frame,
                    SpeakerProtocol.text(frame, "transaction_id")));
            else closing.add(frame);
        }
        transactions.sort(java.util.Comparator.comparingInt((Candidate c) -> c.id().length()).thenComparing(Candidate::id));
        for (Candidate candidate : transactions) {
            if (!synchronizedSession || state == State.LOST) return;
            transaction(candidate.frame());
        }
        // Readback transactions precede cancellation even if an earlier close response was buffered.
        for (ObjectNode frame : closing) {
            if (!synchronizedSession || state == State.LOST) return;
            onFrame(frame);
        }
    }
    private void transaction(ObjectNode frame) {
        Transaction transaction = new Transaction(SpeakerProtocol.accountNumber(frame), SpeakerProtocol.text(frame, "transaction_id"),
                SpeakerProtocol.nullableText(frame, "session_id"), Instant.parse(SpeakerProtocol.text(frame, "transaction_date")),
                SpeakerProtocol.money(frame, "amount_in"), SpeakerProtocol.text(frame, "transfer_type"));
        String messageId = SpeakerProtocol.text(frame, "message_id");
        Transaction identity = eventIdentities.get(messageId);
        if (identity != null && !identity.equals(transaction)) { if (isActive()) lose("Cùng message ID nhưng giao dịch thay đổi. Kiểm tra thủ công."); return; }
        if (identity == null) {
            if (eventIdentities.size() >= 8192) { if (isActive()) lose("Bộ nhớ định danh sự kiện đầy. Kiểm tra thủ công."); return; }
            eventIdentities.put(messageId, transaction);
        }
        String key = transaction.account + "\u0000" + transaction.id;
        Seen previous = seen.get(key);
        if (previous != null) {
            if (!previous.transaction.equals(transaction)) { if (isActive()) lose("Cùng ID giao dịch nhưng dữ liệu thay đổi. Kiểm tra thủ công."); return; }
            ack(frame, previous.result); return;
        }
        if (seen.size() >= 8192) { if (isActive()) lose("Bộ nhớ chống lặp đầy. Kiểm tra thủ công; không tự thanh toán."); return; }
        Seen item = new Seen(transaction, "IGNORED"); seen.put(key, item);
        if (!isActive() || state == State.LOST || !synchronizedSession || openedAt == null || !transaction.type.equals("in")
                || !Objects.equals(transaction.session, sessionId) || !Objects.equals(transaction.account, accountNumber)
                || reserved != null) { ack(frame, item.result); return; }
        receivedMoney = true; lastAmount = transaction.amount;
        lastTransactionIdentity = key;
        if (transaction.amount < frozenTotal) {
            item.result = "INSUFFICIENT"; state = State.INSUFFICIENT;
            detail = "Chưa đủ tiền. Không chuyển bù.";
            ack(frame, item.result); return;
        }
        // Reserve BEFORE dispatch, including before a synchronously completed payment port.
        item.result = "RESERVED"; reserved = item; reservedFrame = frame.deepCopy(); state = State.RESERVED;
        speaker.forget(closeCommand); closeCommand = null;
        ack(frame, item.result); submitRpc();
    }
    private void ack(ObjectNode frame, String result) {
        ObjectNode fields = SpeakerProtocol.fields().put("reply_to", SpeakerProtocol.text(frame, "message_id"))
                .put("transaction_id", SpeakerProtocol.text(frame, "transaction_id")).put("result", result);
        String eventSession = SpeakerProtocol.nullableText(frame, "session_id");
        if (eventSession == null) fields.putNull("session_id"); else fields.put("session_id", eventSession);
        try { speaker.acknowledge(fields); }
        catch (IllegalStateException unavailable) { detail = "ACK UART chưa gửi được; giữ định danh, duplicate sẽ nhận lại cùng kết quả."; }
    }
    private boolean idleCloseProof(ObjectNode frame) {
        if (!remoteIdle || state != State.CLOSING || !"NONE".equals(frame.path("received_state").asText())) return false;
        if (recoveryFrames.stream().anyMatch(candidate -> "TRANSACTION".equals(candidate.path("type").asText())
                && sessionId.equals(candidate.path("session_id").asText()))) {
            lose("Loa báo chưa nhận tiền nhưng còn giao dịch chưa đối chiếu.");
            return false;
        }
        return true;
    }
    private void closed(ObjectNode frame) {
        if (!isActive() || state == State.LOST || !Objects.equals(SpeakerProtocol.text(frame, "session_id"), sessionId)) return;
        Instant closing = Instant.parse(SpeakerProtocol.text(frame, "closed_at"));
        if (openedAt != null && closing.isBefore(openedAt)) { lose("Mốc đóng phiên không hợp lệ."); return; }
        String received = SpeakerProtocol.text(frame, "received_state");
        if (!received.equals("NONE")) {
            if (!(received.equals("INSUFFICIENT") || received.equals("SUFFICIENT"))) throw new IllegalArgumentException();
            receivedMoney = true;
            if (reserved == null) {
                state = State.INSUFFICIENT;
                detail = "Đã nhận tiền. Đang đối chiếu…";
                if (syncCommand == null) beginSync();
            }
            speaker.forget(closeCommand); closeCommand = null; return;
        }
        if (receivedMoney || reserved != null) { lose("Kết quả đóng mâu thuẫn với tiền đã nhận. Giữ snapshot, kiểm tra thủ công."); return; }
        releaseWait();
        if ("CHANGE_METHOD".equals(closeReason)) method = Method.TIEN_MAT;
        else cart.clearDraft();
        detail = "Đã đóng phiên. Chưa nhận tiền.";
    }
    private void releaseWait() {
        cart.releaseUnpaidWait(); state = State.DRAFT;
        notificationAttention = false; needsSync = false; remoteIdle = false;
        sessionId = null; sessionBoot = null; openedAt = null; accountNumber = null; synchronizedSession = false;
        speaker.forget(openCommand); speaker.forget(closeCommand); speaker.forget(syncCommand);
        openCommand = null; closeCommand = null; syncCommand = null;
        recoveryFrames.clear(); remoteBusy = false; speaker.setSessionActive(false);
    }
    private void submitRpc() {
        rpcPending = true; state = State.RESERVED; detail = "Đang lưu thanh toán…"; changed.run();
        Cart.Payment frozen = cart.payment();
        CompletionStage<PaymentResult> request;
        try { request = payments.pay(frozen); }
        catch (RuntimeException failure) { completeRpc(frozen, null, failure); return; }
        request.whenComplete((result, failure) -> owner.execute(() -> completeRpc(frozen, result, failure)));
    }
    private void completeRpc(Cart.Payment frozen, PaymentResult result, Throwable failure) {
        if (cart.payment() != frozen || !rpcPending) return;
        rpcPending = false;
        if (failure == null) {
            try {
                if (result == null || !frozen.confirmation().equals(result.confirmation()) || !Domain.sameSnapshot(frozen.lines(), result.lines())
                        || !frozen.note().equals(result.note()) || cart.total().compareTo(result.total()) != 0)
                    throw new IllegalArgumentException();
                cart.paymentSucceeded(result); state = State.PAID;
                notificationAttention = false; notificationRpcUnknown = false;
                if (reserved != null) {
                    committedSession = sessionId; committedBoot = sessionBoot; committedFrame = reservedFrame;
                    remoteBusy = true; reserved.result = "COMMITTED"; ack(committedFrame, "COMMITTED");
                }
                speaker.forget(openCommand); speaker.forget(closeCommand); speaker.forget(syncCommand); syncCommand = null;
                recoveryFrames.clear(); speaker.setSessionActive(orphaned || remoteBusy);
                detail = "Đã thanh toán · " + result.code();
            } catch (RuntimeException invalid) { failRpc(true); }
        } else {
            Throwable cause = failure;
            while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
            boolean unknown = !(cause instanceof ApiException api) || api.outcomeUnknown();
            failRpc(unknown);
        }
        changed.run();
    }
    private void failRpc(boolean outcomeUnknown) {
        // Even an explicit RPC rejection cannot release money already received from the bank.
        boolean bank = method == Method.CHUYEN_KHOAN;
        notificationRpcUnknown |= bank || outcomeUnknown;
        cart.paymentFailed(bank || outcomeUnknown);
        state = cart.state() == Cart.State.UNKNOWN ? State.UNKNOWN : State.DRAFT;
        detail = state == State.UNKNOWN
                ? "Chưa rõ thanh toán. Không thu lại."
                : "Không lưu được. Đơn nháp vẫn còn.";
    }
    private void lose(String reason) {
        state = State.LOST; synchronizedSession = false; recoveryFrames.clear();
        speaker.forget(openCommand); speaker.forget(closeCommand); speaker.forget(syncCommand);
        syncCommand = null; detail = reason;
    }
}
