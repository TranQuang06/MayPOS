package vn.pos.ui;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import vn.pos.api.ApiException;
import vn.pos.core.Domain.*;
import vn.pos.dock.DockCard;
import vn.pos.dock.DockCoordinator.NotificationCommand;
import vn.pos.serial.SpeakerProtocol;
import vn.pos.serial.SpeakerService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class NotificationStateTest {
    private static final Instant NOW = Instant.parse("2026-11-26T01:00:00Z");
    private final List<NotificationState.Notice> delivered = new ArrayList<>();
    private final NotificationState state = new NotificationState(delivered::add, () -> { });
    private long sounds() { return delivered.stream().filter(NotificationState.Notice::sound).count(); }
    static OrderDetail order(String id, boolean received, boolean done) {
        return new OrderDetail(new Order(id, "DH-" + id, "confirmation", "", BigDecimal.TEN,
                done ? "BEP_DA_XONG" : "DA_THANH_TOAN", NOW, NOW, null, null), List.of(),
                new Progress(id, received ? NOW : null, done ? NOW.plusSeconds(1) : null, null, done ? 2 : received ? 1 : 0));
    }
    static DockCard card(String bill, UUID cap, UUID returned, boolean check, boolean rf, long ageUs) {
        return new DockCard(1, bill, cap, check, "PRESENT", rf, "OFF", false, true, ageUs, 0L, null, returned, null);
    }
    @Test void firstSnapshotSummarizesAndPollsOrRegressedPayloadsNeverReplayKitchen() {
        state.orders(List.of(order("old", true, true)));
        assertEquals(1, delivered.size()); assertEquals(0, sounds());
        state.orders(List.of(order("old", true, true), order("new", false, false)));
        state.orders(List.of(order("old", true, true), order("new", true, false)));
        assertEquals(1, sounds()); assertEquals("received:new", delivered.getLast().id());
        state.orders(List.of(order("new", true, true)));
        state.orders(List.of(order("new", true, false)));
        state.orders(List.of(order("new", true, true)));
        assertEquals(2, sounds()); assertEquals("done:new", delivered.getLast().id());
    }
    @Test void coalescedDoneEmitsOnlyMostActionableEvent() {
        state.orders(List.of()); state.orders(List.of(order("new", true, true)));
        assertEquals(1, delivered.size()); assertEquals("done:new", delivered.getFirst().id());
        state.orders(List.of(order("new", true, false))); assertEquals(1, delivered.size());
    }
    @Test void reconnectSummarizesOnlyUnseenOutstandingWorkAndDoesNotRepeatIt() {
        state.orders(List.of(order("old", true, false)));
        state.reconnect(); state.orders(List.of(order("old", true, false), order("new", false, false)));
        assertEquals(2, delivered.size()); assertEquals(0, sounds());
        state.reconnect(); state.orders(List.of(order("old", true, false), order("new", false, false)));
        assertEquals(2, delivered.size());
        state.orders(List.of(order("new", true, true))); assertEquals(1, sounds());
    }
    @Test void onlyNewBackendConfirmedReturnSoundsNotPresenceOrHistoricalReturn() {
        UUID historical = UUID.randomUUID(), cap = UUID.randomUUID();
        state.dock(List.of(card(null, null, historical, false, true, 0)), true, 0);
        state.dock(List.of(card("bill", cap, historical, false, true, 0)), true, 0);
        state.dock(List.of(card("bill", cap, historical, false, true, 0)), true, 0);
        assertTrue(delivered.isEmpty());
        state.dock(List.of(card(null, null, cap, false, true, 0)), true, 0);
        state.dock(List.of(card(null, null, cap, false, true, 0)), true, 0);
        assertEquals(1, sounds()); assertEquals("bill", delivered.getLast().orderId());
    }
    @Test void absentUnusedCardDoesNotAlertAndServiceHealthIncidentResolves() {
        UUID cap = UUID.randomUUID();
        state.dock(List.of(card(null, null, null, false, false, 30_000_000)), true, 0);
        assertTrue(delivered.isEmpty());
        state.dock(List.of(card("bill", cap, null, false, false, 0)), true, 0);
        state.dock(List.of(card("bill", cap, null, false, false, 0)), true, 0);
        assertEquals(1, sounds()); assertEquals(1, state.notices().size());
        state.dock(List.of(card("bill", cap, null, false, true, 0)), true, 0);
        assertTrue(state.notices().isEmpty());
    }
    @Test void servingCardAlertUsesServerAgePlusElapsedTime() {
        var cards = List.of(card("bill", UUID.randomUUID(), null, false, true, 4_000_000));
        state.dock(cards, true, 1_000_000_000L);
        assertTrue(state.notices().isEmpty());
        state.dock(cards, true, 1_000_000_001L);
        assertEquals("bill", state.notices().getFirst().orderId());
        assertTrue(state.notices().getFirst().warning());
    }
    @Test void repeatedReceiptAndUnknownToFailedStatusShareOneAlertAndDismissStaysDismissed() {
        state.commands(List.of(new NotificationCommand("id", 1, "bill", "UNKNOWN", false)));
        state.commands(List.of(new NotificationCommand("id", 1, "bill", "FAILED", false)));
        assertEquals(1, sounds()); assertTrue(state.notices().getFirst().text().contains("FAILED"));
        state.dismiss(state.notices().getFirst().id());
        state.commands(List.of(new NotificationCommand("id", 1, "bill", "FAILED", false)));
        assertTrue(state.notices().isEmpty());
        state.commands(List.of(new NotificationCommand("id", 1, "bill", "QUEUED", false)));
        state.commands(List.of(new NotificationCommand("id", 1, "bill", "FAILED", false)));
        assertEquals(1, sounds()); // Same command, even after a readback transition.
        state.commands(List.of(new NotificationCommand("id", 1, "bill", "FAILED", true)));
        assertTrue(state.notices().isEmpty());
    }
    @Test void ongoingOperationalIncidentIsGroupedAndResolutionRemovesVisualWarning() {
        state.condition("snapshot", true, "Snapshot unavailable", null);
        state.condition("snapshot", true, "Snapshot unavailable", null);
        assertEquals(1, sounds());
        state.condition("snapshot", false, "", null); assertTrue(state.notices().isEmpty());
    }
    @Test void unknownRpcStaysVisuallyUnresolvedDuringRetryAndSuccessIsSilent() {
        Rig rig = new Rig(); rig.coordinator.payCash();
        rig.results.getFirst().completeExceptionally(new ApiException(0, "NETWORK", "unavailable", true));
        state.payment(rig.cart, rig.coordinator); assertEquals(1, sounds());
        rig.coordinator.retryPayment(); state.payment(rig.cart, rig.coordinator);
        assertEquals(1, state.notices().size());
        rig.results.getLast().completeExceptionally(new ApiException(0, "NETWORK", "unavailable", true));
        state.payment(rig.cart, rig.coordinator); assertEquals(1, sounds());
        rig.coordinator.retryPayment(); rig.success(); state.payment(rig.cart, rig.coordinator);
        assertEquals(1, sounds()); assertFalse(state.notices().getFirst().warning());
        assertEquals(1, state.notices().size());
    }
    @Test void insufficientAndExcessDeduplicateByTransactionNotAmountOrMessageId() {
        Rig rig = new Rig(); rig.bank();
        ObjectNode first = rig.transfer("1", 5); rig.receive(first); state.payment(rig.cart, rig.coordinator);
        rig.receive(first.deepCopy().put("message_id", UUID.randomUUID().toString())); state.payment(rig.cart, rig.coordinator);
        assertEquals(1, sounds());
        rig.receive(rig.transfer("2", 5)); state.payment(rig.cart, rig.coordinator); assertEquals(2, sounds());
        rig.receive(rig.transfer("3", 12)); state.payment(rig.cart, rig.coordinator); assertEquals(3, sounds());
        rig.success(); state.payment(rig.cart, rig.coordinator); state.payment(rig.cart, rig.coordinator);
        assertEquals(3, sounds());
        assertEquals(1, state.notices().stream().filter(NotificationState.Notice::warning).count()); // Excess remains to reconcile.
    }
    @Test void closeTimeoutRemainsUnresolvedUntilActualClosedResultAndLostNeverUnlocks() {
        Rig rig = new Rig(); rig.bank(); rig.coordinator.closeWait("CANCEL");
        ObjectNode close = rig.commands.getLast();
        rig.coordinator.onSpeaker(new SpeakerService.Timeout(close.path("message_id").asText(), "CLOSE_WAIT"));
        state.payment(rig.cart, rig.coordinator); assertEquals(1, sounds());
        rig.coordinator.onSpeaker(new SpeakerService.Timeout(close.path("message_id").asText(), "CLOSE_WAIT"));
        state.payment(rig.cart, rig.coordinator); assertEquals(1, sounds());
        rig.receive(rig.frame("WAIT_CLOSED").put("reply_to", close.path("message_id").asText())
                .put("session_id", rig.coordinator.sessionId()).put("closed_at", NOW.plusSeconds(10).toString()).put("received_state", "NONE"));
        state.payment(rig.cart, rig.coordinator); assertTrue(state.notices().isEmpty());
        rig.cart.add(new MenuItem("item", "category", "Món", BigDecimal.TEN, null, true));
        rig.bank(); rig.receive(rig.frame("STATUS").put("boot_id", UUID.randomUUID().toString()));
        state.payment(rig.cart, rig.coordinator); assertTrue(rig.coordinator.blocksLeaving());
        assertTrue(state.notices().stream().anyMatch(NotificationState.Notice::warning));
    }
    private static final class Rig implements PaymentCoordinator.Speaker {
        final Cart cart = new Cart();
        final List<ObjectNode> commands = new ArrayList<>();
        final List<CompletableFuture<PaymentResult>> results = new ArrayList<>();
        final String boot = UUID.randomUUID().toString();
        final PaymentCoordinator coordinator = new PaymentCoordinator(cart, this, p -> {
            var result = new CompletableFuture<PaymentResult>(); results.add(result); return result;
        }, () -> true, Runnable::run, () -> { });
        Rig() { cart.add(new MenuItem("item", "category", "Món", BigDecimal.TEN, null, true)); status(); }
        @Override public String command(String type, ObjectNode fields) {
            ObjectNode frame = frame(type); frame.setAll(fields); commands.add(frame); return frame.path("message_id").asText();
        }
        @Override public void acknowledge(ObjectNode fields) { }
        @Override public void forget(String id) { }
        @Override public void setSessionActive(boolean active) { }
        ObjectNode frame(String type) { return SpeakerProtocol.frame(type, boot); }
        void receive(ObjectNode frame) { coordinator.onSpeaker(new SpeakerService.Frame(frame)); }
        void status() { receive(frame("STATUS").put("wifi", true).put("api_ready", true).put("audio_ready", true)
                .put("session_state", "IDLE").put("account_number", "0001").putNull("session_id")); }
        void bank() {
            coordinator.selectMethod(PaymentCoordinator.Method.CHUYEN_KHOAN); coordinator.startBankWait();
            receive(frame("WAIT_READY").put("reply_to", commands.getLast().path("message_id").asText())
                    .put("session_id", coordinator.sessionId()).put("opened_at", NOW.toString()).put("account_number", "0001"));
        }
        ObjectNode transfer(String id, long amount) { return frame("TRANSACTION").put("session_id", coordinator.sessionId())
                .put("transaction_id", id).put("account_number", "0001").put("transaction_date", NOW.toString()).put("amount_in", amount).put("transfer_type", "in"); }
        void success() { var p = cart.payment(); results.getLast().complete(new PaymentResult("bill", "DH-FIXTURE", p.confirmation(), BigDecimal.TEN, p.note(), p.lines())); }
    }
}
