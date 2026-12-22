package vn.pos.ui;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import vn.pos.api.ApiException;
import vn.pos.core.Domain.MenuItem;
import vn.pos.core.Domain.PaymentResult;
import vn.pos.serial.SpeakerProtocol;
import vn.pos.serial.SpeakerService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class PaymentCoordinatorTest {
    private static final Instant OPEN = Instant.parse("2026-11-04T01:00:01Z");
    private static final String ACCOUNT = "000012345678";
    private static final class Rig implements PaymentCoordinator.Speaker {
        final String boot = UUID.randomUUID().toString();
        final Cart cart = new Cart();
        final List<ObjectNode> commands = new ArrayList<>(), acks = new ArrayList<>();
        final List<Cart.Payment> calls = new ArrayList<>();
        final List<CompletableFuture<PaymentResult>> results = new ArrayList<>();
        final PaymentCoordinator coordinator = new PaymentCoordinator(cart, this, payment -> {
            // Reservation is externally visible before even entering the RPC boundary.
            if (coordinatorMethodIsBank()) assertEquals("RESERVED", acks.getLast().path("result").asText());
            calls.add(payment); var result = new CompletableFuture<PaymentResult>(); results.add(result); return result;
        }, () -> true, Runnable::run, () -> { });
        Rig() { cart.add(new MenuItem("COM", "C", "Cơm", new BigDecimal("35000"), null, true)); status(null, "IDLE"); }
        boolean coordinatorMethodIsBank() { return coordinator.method() == PaymentCoordinator.Method.CHUYEN_KHOAN; }
        @Override public String command(String type, ObjectNode fields) {
            ObjectNode frame = SpeakerProtocol.frame(type, UUID.randomUUID().toString()); frame.setAll(fields); commands.add(frame);
            return frame.path("message_id").asText();
        }
        @Override public void acknowledge(ObjectNode fields) { acks.add(fields.deepCopy()); }
        @Override public void forget(String id) { }
        @Override public void setSessionActive(boolean active) { }
        ObjectNode frame(String type) { return SpeakerProtocol.frame(type, boot); }
        void receive(ObjectNode frame) { coordinator.onSpeaker(new SpeakerService.Frame(frame)); }
        void status(String session, String state) {
            ObjectNode frame = frame("STATUS").put("wifi", true).put("api_ready", true).put("audio_ready", true)
                    .put("session_state", state).put("account_number", ACCOUNT);
            if (session == null) frame.putNull("session_id").putNull("opened_at");
            else frame.put("session_id", session).put("opened_at", OPEN.toString());
            receive(frame);
        }
        void bank() {
            coordinator.selectMethod(PaymentCoordinator.Method.CHUYEN_KHOAN); coordinator.startBankWait();
            receive(frame("WAIT_READY").put("reply_to", commands.getLast().path("message_id").asText())
                    .put("session_id", coordinator.sessionId()).put("opened_at", OPEN.toString()).put("account_number", ACCOUNT));
        }
        ObjectNode transfer(String id, long amount) {
            return frame("TRANSACTION").put("session_id", coordinator.sessionId()).put("transaction_id", id)
                    .put("account_number", ACCOUNT).put("transaction_date", OPEN.toString()).put("amount_in", amount).put("transfer_type", "in");
        }
        void success(int index) {
            Cart.Payment payment = calls.get(index);
            results.get(index).complete(new PaymentResult("bill", "DH-TEST", payment.confirmation(), new BigDecimal("35000"), payment.note(), payment.lines()));
        }
        void syncDone() {
            ObjectNode sync = commands.stream().filter(c -> c.path("type").asText().equals("SYNC_WAIT")).reduce((a, b) -> b).orElseThrow();
            receive(frame("RESULT").put("reply_to", sync.path("message_id").asText()).put("ok", true).put("code", "SYNCED"));
        }
        ObjectNode closeResult(String received) {
            return frame("WAIT_CLOSED").put("reply_to", commands.stream().filter(c -> c.path("type").asText().equals("CLOSE_WAIT"))
                    .reduce((a, b) -> b).orElseThrow().path("message_id").asText()).put("session_id", coordinator.sessionId())
                    .put("closed_at", OPEN.plusSeconds(10).toString()).put("received_state", received);
        }
    }

    @Test void invalidConfiguredAccountNumberBlocksOpeningEvenIfTransportClaimsApiReady() {
        Rig r = new Rig();
        r.coordinator.selectMethod(PaymentCoordinator.Method.CHUYEN_KHOAN);
        r.receive(r.frame("STATUS").put("wifi", true).put("api_ready", true).put("audio_ready", true)
                .put("session_state", "IDLE").putNull("session_id").putNull("opened_at")
                .put("account_number", ACCOUNT).put("error", "INVALID_ACCOUNT_NUMBER"));
        assertFalse(r.coordinator.canOpenWait());
        assertThrows(IllegalStateException.class, r.coordinator::startBankWait);
        assertEquals(Cart.State.DRAFT, r.cart.state());
        assertTrue(r.commands.isEmpty());
        assertTrue(r.calls.isEmpty());
        r.status(null, "IDLE");
        assertTrue(r.coordinator.canOpenWait());
    }

    @Test void invalidAccountCommandResultAlsoGatesWaitUntilAValidStatusArrives() {
        for (String type : List.of("ERROR", "RESULT")) {
            Rig r = new Rig();
            r.coordinator.selectMethod(PaymentCoordinator.Method.CHUYEN_KHOAN);
            r.receive(r.frame(type).put("ok", false).put("code", "INVALID_ACCOUNT_NUMBER"));
            assertFalse(r.coordinator.canOpenWait());
            assertThrows(IllegalStateException.class, r.coordinator::startBankWait);
            assertTrue(r.commands.isEmpty()); assertTrue(r.calls.isEmpty());
            r.status(null, "IDLE"); assertTrue(r.coordinator.canOpenWait());
        }
    }

    @Test void malformedStatusAccountCannotAuthorizeOpeningWithoutAnExplicitFirmwareError() {
        for (String account : List.of(UUID.randomUUID().toString(), " 000012345678", "000012345678 ", "not-digits", "")) {
            Rig r = new Rig();
            r.coordinator.selectMethod(PaymentCoordinator.Method.CHUYEN_KHOAN);
            r.receive(r.frame("STATUS").put("wifi", true).put("api_ready", true).put("audio_ready", true)
                    .put("account_number", account).put("session_state", "IDLE").putNull("session_id").putNull("opened_at"));
            assertFalse(r.coordinator.canOpenWait());
            assertThrows(IllegalStateException.class, r.coordinator::startBankWait);
            assertEquals(Cart.State.DRAFT, r.cart.state()); assertTrue(r.commands.isEmpty()); assertTrue(r.calls.isEmpty());
        }
    }

    @Test void invalidReadyAccountFreezesSnapshotInsteadOfAcceptingATransaction() {
        Rig r = new Rig();
        r.coordinator.selectMethod(PaymentCoordinator.Method.CHUYEN_KHOAN); r.coordinator.startBankWait();
        Cart.Payment frozen = r.cart.payment();
        r.receive(r.frame("WAIT_READY").put("reply_to", r.commands.getLast().path("message_id").asText())
                .put("session_id", r.coordinator.sessionId()).put("opened_at", OPEN.toString())
                .put("account_number", UUID.randomUUID().toString()));
        r.receive(r.transfer("101", 35000));
        assertEquals(PaymentCoordinator.State.LOST, r.coordinator.state());
        assertSame(frozen, r.cart.payment()); assertTrue(r.coordinator.blocksLeaving()); assertTrue(r.calls.isEmpty());
    }

    @Test void accountIdentityPreservesLeadingZerosAndDecimalTransactionIdIsOpaque() {
        Rig r = new Rig(); r.bank();
        r.receive(r.transfer("18446744073709551614", 35000).put("account_number", "12345678"));
        assertTrue(r.calls.isEmpty()); assertTrue(r.coordinator.canCloseWait());
        assertEquals("IGNORED", r.acks.getLast().path("result").asText());
        ObjectNode transfer = r.transfer("18446744073709551615", 35000);
        r.receive(transfer); r.receive(transfer.deepCopy());
        assertEquals(1, r.calls.size());
        assertEquals("18446744073709551615", r.acks.getLast().path("transaction_id").textValue());
        r.success(0);
        assertEquals("COMMITTED", r.acks.getLast().path("result").asText());
    }

    @Test void invalidTransactionAccountCannotPayOrReleaseTheFrozenBill() {
        for (String account : List.of(UUID.randomUUID().toString(), " 000012345678", "000012345678 ")) {
            Rig r = new Rig(); r.bank(); Cart.Payment frozen = r.cart.payment();
            r.receive(r.transfer("118", 35000).put("account_number", account));
            assertEquals(PaymentCoordinator.State.LOST, r.coordinator.state());
            assertSame(frozen, r.cart.payment()); assertTrue(r.coordinator.blocksLeaving());
            assertFalse(r.coordinator.canCloseWait()); assertTrue(r.calls.isEmpty());
        }
    }

    @Test void smallTransfersNeverAccumulateAndOldWrongAccountOrOutgoingCannotPay() {
        Rig r = new Rig(); r.bank();
        r.receive(r.transfer("101", 35000).putNull("session_id").put("transaction_date", OPEN.minusSeconds(1).toString()));
        r.receive(r.transfer("102", 35000).put("account_number", "99999999"));
        r.receive(r.transfer("103", 35000).put("transfer_type", "out"));
        assertTrue(r.coordinator.canCloseWait());
        r.receive(r.transfer("104", 20000)); r.receive(r.transfer("105", 20000));
        assertTrue(r.calls.isEmpty()); assertEquals(20000, r.coordinator.lastAmount());
        assertEquals(PaymentCoordinator.State.INSUFFICIENT, r.coordinator.state());
        assertThrows(IllegalStateException.class, () -> r.coordinator.closeWait("CHANGE_METHOD"));
        assertThrows(IllegalStateException.class, () -> r.coordinator.selectMethod(PaymentCoordinator.Method.TIEN_MAT));
        assertThrows(IllegalStateException.class, r.coordinator::newOrder);
    }

    @Test void aNewIdAssignedToTheCurrentSessionCanPayWithRoundedEarlierBankTime() {
        Rig r = new Rig(); r.bank();
        ObjectNode transfer = r.transfer("120", 35000).put("transaction_date", OPEN.minusSeconds(15).toString());
        r.receive(transfer);
        assertEquals(PaymentCoordinator.State.RESERVED, r.coordinator.state());
        assertEquals(1, r.calls.size());
        assertFalse(r.coordinator.canCloseWait());
        r.success(0);
        r.receive(transfer.deepCopy());
        assertEquals(PaymentCoordinator.State.PAID, r.coordinator.state());
        assertEquals(1, r.calls.size());
        assertEquals("COMMITTED", r.acks.getLast().path("result").asText());
    }

    @Test void rejectionAndUnknownKeepExactSnapshotAndDuplicatesNeverStartAnotherRpc() {
        Rig r = new Rig(); r.bank(); ObjectNode transfer = r.transfer("18446744073709551615", 40000);
        Cart.Payment frozen = r.cart.payment(); r.receive(transfer); r.receive(transfer.deepCopy());
        assertEquals(1, r.calls.size()); assertEquals("RESERVED", r.acks.getLast().path("result").asText());
        r.results.getFirst().completeExceptionally(new ApiException(400, "DENIED", "Từ chối", false));
        assertEquals(Cart.State.UNKNOWN, r.cart.state()); assertSame(frozen, r.cart.payment());
        assertFalse(r.cart.isEditable()); assertTrue(r.coordinator.blocksLeaving());
        r.coordinator.retryPayment(); assertSame(frozen, r.calls.getLast());
        r.results.getLast().completeExceptionally(new ApiException(503, "NETWORK", "Chưa rõ", true));
        r.coordinator.retryPayment(); assertSame(frozen, r.calls.getLast()); r.success(2);
        assertEquals(Cart.State.PAID, r.cart.state()); assertEquals("COMMITTED", r.acks.getLast().path("result").asText());
        r.receive(transfer); assertEquals(3, r.calls.size()); assertEquals("COMMITTED", r.acks.getLast().path("result").asText());
        r.coordinator.newOrder(); r.receive(transfer); assertEquals(3, r.calls.size());
        assertEquals(Cart.State.DRAFT, r.cart.state());
    }

    @Test void lostCommittedAckIsRepeatedForTheSameBootSessionEvenAfterStartingTheNextDraft() {
        Rig r = new Rig(); r.bank(); String committedSession = r.coordinator.sessionId();
        ObjectNode transfer = r.transfer("106", 35000);
        r.receive(transfer); r.success(0);
        ObjectNode committedAck = r.acks.getLast().deepCopy();
        r.coordinator.newOrder();
        r.cart.add(new MenuItem("NEXT", "C", "Trà", new BigDecimal("10000"), null, true));
        assertFalse(r.coordinator.canOpenWait());

        int ackCount = r.acks.size();
        r.coordinator.onSpeaker(new SpeakerService.Link(false, "reconnect after lost COMMITTED"));
        r.status(committedSession, "RESERVED");
        assertEquals(ackCount + 1, r.acks.size());
        assertEquals(committedAck, r.acks.getLast());
        assertEquals(1, r.calls.size());
        assertEquals(Cart.State.DRAFT, r.cart.state());
        assertFalse(r.coordinator.canOpenWait());
        r.status(null, "IDLE");
        assertTrue(r.coordinator.canOpenWait());
    }

    @Test void unknownRpcAndChangedBootNeverReplayACommittedAck() {
        Rig unknown = new Rig(); unknown.bank(); unknown.receive(unknown.transfer("107", 35000));
        unknown.results.getFirst().completeExceptionally(new ApiException(503, "NETWORK", "Chưa rõ", true));
        int ackCount = unknown.acks.size();
        unknown.status(unknown.coordinator.sessionId(), "RESERVED");
        assertEquals(ackCount, unknown.acks.size());
        assertEquals("RESERVED", unknown.acks.getLast().path("result").asText());
        assertEquals(Cart.State.UNKNOWN, unknown.cart.state());

        Rig restarted = new Rig(); restarted.bank(); restarted.receive(restarted.transfer("108", 35000));
        restarted.success(0); ackCount = restarted.acks.size();
        restarted.receive(restarted.frame("STATUS").put("boot_id", UUID.randomUUID().toString())
                .put("wifi", true).put("api_ready", true).put("audio_ready", true).put("session_state", "RESERVED")
                .put("session_id", restarted.coordinator.sessionId()).put("opened_at", OPEN.toString()).put("account_number", ACCOUNT));
        assertEquals(ackCount, restarted.acks.size());
        restarted.coordinator.newOrder();
        restarted.cart.add(new MenuItem("NEXT", "C", "Trà", new BigDecimal("10000"), null, true));
        restarted.status(null, "IDLE");
        assertFalse(restarted.coordinator.canOpenWait());

        Rig otherSession = new Rig(); otherSession.bank(); otherSession.receive(otherSession.transfer("109", 35000));
        otherSession.success(0); ackCount = otherSession.acks.size();
        otherSession.status(UUID.randomUUID().toString(), "RESERVED");
        assertEquals(ackCount, otherSession.acks.size());
        assertEquals(1, otherSession.calls.size());
    }

    @Test void aTransferBeforeCloseResultWinsTheCancelRace() {
        Rig r = new Rig(); r.bank(); r.coordinator.closeWait("CANCEL"); ObjectNode closed = r.closeResult("SUFFICIENT");
        r.receive(r.transfer("110", 35000)); r.receive(closed);
        assertEquals(1, r.calls.size()); assertTrue(r.coordinator.blocksLeaving()); assertFalse(r.cart.isEditable());
        r.success(0); assertEquals(Cart.State.PAID, r.cart.state());
    }

    @Test void reconnectReadbackIsOrderedBeforeBufferedCancellationAndStatusDoesNotRepeatSync() {
        Rig r = new Rig(); r.bank(); r.coordinator.closeWait("CHANGE_METHOD");
        r.coordinator.onSpeaker(new SpeakerService.Link(false, "disconnected"));
        r.receive(r.closeResult("NONE"));
        r.status(r.coordinator.sessionId(), "CLOSING");
        r.receive(r.transfer("111", 10000));
        assertEquals(PaymentCoordinator.State.CLOSING, r.coordinator.state());
        r.syncDone();
        // The contradictory NONE cannot erase money recovered in the same reconciliation.
        assertEquals(PaymentCoordinator.State.LOST, r.coordinator.state());
        assertFalse(r.cart.isEditable()); assertTrue(r.coordinator.blocksLeaving());

        Rig steady = new Rig(); steady.bank(); steady.coordinator.onSpeaker(new SpeakerService.Link(false, "gap"));
        steady.status(steady.coordinator.sessionId(), "WAITING"); steady.syncDone();
        long syncs = steady.commands.stream().filter(c -> c.path("type").asText().equals("SYNC_WAIT")).count();
        steady.status(steady.coordinator.sessionId(), "WAITING"); steady.status(steady.coordinator.sessionId(), "WAITING");
        assertEquals(syncs, steady.commands.stream().filter(c -> c.path("type").asText().equals("SYNC_WAIT")).count());
    }

    @Test void sameBootRecoveryBuffersAndSortsTransfersUntilTheSyncFinalResult() {
        Rig r = new Rig(); r.bank(); r.coordinator.onSpeaker(new SpeakerService.Link(false, "gap"));
        r.status(r.coordinator.sessionId(), "WAITING");
        r.receive(r.transfer("10", 40000).put("transaction_date", OPEN.minusSeconds(20).toString()));
        r.receive(r.transfer("9", 35000).put("transaction_date", OPEN.plusSeconds(2).toString())); assertTrue(r.calls.isEmpty());
        r.syncDone(); assertEquals(1, r.calls.size());
        assertEquals("9", r.acks.stream().filter(a -> a.path("result").asText().equals("RESERVED")).findFirst().orElseThrow().path("transaction_id").asText());
    }

    @Test void closeNoneAloneUnlocksChangeToCashButBootChangeNeverDoes() {
        Rig r = new Rig(); r.bank(); r.coordinator.closeWait("CHANGE_METHOD"); r.receive(r.closeResult("NONE"));
        assertEquals(PaymentCoordinator.Method.TIEN_MAT, r.coordinator.method()); assertTrue(r.cart.isEditable());
        assertNull(r.cart.payment()); assertFalse(r.coordinator.blocksLeaving());
        r.coordinator.payCash(); assertEquals(1, r.calls.size()); r.success(0); assertEquals(Cart.State.PAID, r.cart.state());

        Rig lost = new Rig(); lost.bank();
        lost.receive(lost.transfer("114", 35000).put("boot_id", UUID.randomUUID().toString()));
        assertEquals(PaymentCoordinator.State.LOST, lost.coordinator.state()); assertTrue(lost.calls.isEmpty());
        int commands = lost.commands.size();
        lost.status(lost.coordinator.sessionId(), "WAITING");
        assertEquals(commands, lost.commands.size()); assertTrue(lost.coordinator.blocksLeaving());
    }

    @Test void openingTimeoutKeepsTheDraftLockedUntilReadyOrAProvenRejection() {
        Rig r = new Rig(); r.coordinator.selectMethod(PaymentCoordinator.Method.CHUYEN_KHOAN);
        r.coordinator.startBankWait();
        String id = r.commands.getLast().path("message_id").asText();
        r.coordinator.onSpeaker(new SpeakerService.Timeout(id, "OPEN_WAIT"));
        r.status(null, "IDLE");
        assertFalse(r.cart.isEditable());
        assertFalse(r.coordinator.canCloseWait());
        r.receive(r.frame("RESULT").put("reply_to", id).put("ok", false).put("code", "NOT_READY"));
        assertTrue(r.cart.isEditable());
        assertEquals(new BigDecimal("35000"), r.cart.total());
        assertFalse(r.coordinator.blocksLeaving());
    }

    @Test void wifiRecoveryRetriesReadbackBeforeAllowingMoneyOrClosing() {
        Rig r = new Rig(); r.bank(); String session = r.coordinator.sessionId();
        r.receive(r.frame("STATUS").put("wifi", false).put("api_ready", false).put("session_state", "WAITING")
                .put("session_id", session).put("opened_at", OPEN.toString()).put("account_number", ACCOUNT));
        assertFalse(r.coordinator.canCloseWait());
        r.status(session, "WAITING");
        ObjectNode first = r.commands.getLast();
        assertEquals("SYNC_WAIT", first.path("type").asText());
        r.coordinator.onSpeaker(new SpeakerService.Timeout(first.path("message_id").asText(), "SYNC_WAIT"));
        r.status(session, "WAITING");
        ObjectNode next = r.commands.getLast();
        assertNotEquals(first.path("message_id"), next.path("message_id"));
        assertEquals(first.path("session_id"), next.path("session_id"));
        assertEquals(first.path("opened_at"), next.path("opened_at"));
        r.receive(r.transfer("119", 35000));
        r.receive(r.frame("RESULT").put("reply_to", first.path("message_id").asText()).put("ok", true).put("code", "SYNCED"));
        assertTrue(r.calls.isEmpty());
        assertFalse(r.coordinator.canCloseWait());
        r.syncDone();
        assertEquals(1, r.calls.size());
        assertEquals(PaymentCoordinator.State.RESERVED, r.coordinator.state());
    }

    @Test void recoveredIdleCloseCannotDiscardBufferedMoney() {
        Rig r = new Rig(); r.bank(); r.coordinator.closeWait("CANCEL");
        Cart.Payment frozen = r.cart.payment();
        r.coordinator.onSpeaker(new SpeakerService.Link(false, "gap"));
        r.receive(r.transfer("120", 10000));
        r.receive(r.closeResult("NONE"));
        r.status(null, "IDLE");
        assertEquals(PaymentCoordinator.State.LOST, r.coordinator.state());
        assertSame(frozen, r.cart.payment());
        assertTrue(r.coordinator.blocksLeaving());
    }

    @Test void aReusedMessageIdWithDifferentTransactionStopsAutomaticMatching() {
        Rig r = new Rig(); r.bank(); ObjectNode original = r.transfer("115", 10000); r.receive(original);
        r.receive(r.transfer("116", 35000).put("message_id", original.path("message_id").asText()));
        assertTrue(r.calls.isEmpty()); assertEquals(PaymentCoordinator.State.LOST, r.coordinator.state());
    }

    @Test void canonicalReceiptOrderAndMoneyScaleCannotTurnACommittedMultiItemBillIntoUnknown() {
        Rig r = new Rig();
        r.cart.add(new MenuItem("AAA", "C", "Trà", new BigDecimal("10000"), null, true));
        r.bank(); Cart.Payment frozen = r.cart.payment();
        assertEquals(List.of("COM", "AAA"), frozen.lines().stream().map(vn.pos.core.Domain.OrderLine::code).toList());
        r.receive(r.transfer("117", 45000));
        List<vn.pos.core.Domain.OrderLine> canonical = frozen.lines().stream()
                .sorted(java.util.Comparator.comparing(vn.pos.core.Domain.OrderLine::code))
                .map(line -> new vn.pos.core.Domain.OrderLine(line.code(), line.name(), line.price().setScale(2), line.quantity())).toList();
        r.results.getFirst().complete(new PaymentResult("bill", "DH-MULTI", frozen.confirmation(), new BigDecimal("45000.00"), frozen.note(), canonical));
        assertEquals(Cart.State.PAID, r.cart.state());
        assertEquals("COMMITTED", r.acks.getLast().path("result").asText());
        assertSame(frozen, r.calls.getFirst());
        assertEquals(List.of("COM", "AAA"), frozen.lines().stream().map(vn.pos.core.Domain.OrderLine::code).toList());
    }
}
