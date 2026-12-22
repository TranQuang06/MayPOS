package vn.pos.dock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.*;
import org.junit.jupiter.api.Test;
import vn.pos.api.ApiException;
import vn.pos.core.Domain.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;
import static org.junit.jupiter.api.Assertions.*;
import static vn.pos.dock.DockTransport.Op.*;

public class DockCoordinatorTest {
    public static final ObjectMapper JSON = new ObjectMapper();
    private static final Instant NOW = Instant.parse("2026-11-19T10:00:00Z");
    public record Request(UUID commandId, int cardId, DockTransport.Op op, UUID billId) { }
    public record ResetRequest(UUID first, UUID second, UUID commandId) { }

    /** In-memory cloud fixture: no credentials, HTTP, native COM, or physical effects. */
    public static final class Cloud implements DockTransport {
        public final ArrayNode rows = JSON.createArrayNode();
        public final List<Request> sent = new ArrayList<>();
        public final Map<UUID, ObjectNode> receipts = new HashMap<>();
        public final List<Map.Entry<Integer, UUID>> confirmations = new ArrayList<>();
        public boolean timeout, offline, loggedIn = true;
        public String email = "pos@example.test";
        public CompletableFuture<JsonNode> nextState, nextSubmit, nextReceipt;
        public final List<ResetRequest> resets = new ArrayList<>();
        public CompletableFuture<JsonNode> nextReset;
        public long sessionGeneration;

        public Cloud() {
            for (int id = 1; id <= 2; id++) rows.addObject().put("card_id", id).put("present", "UNKNOWN")
                    .putNull("rf_online").put("alarm", "UNKNOWN").put("servo_busy", false)
                    .put("servo_calibrated", false).put("needs_check", false).putNull("picked_up_cap_id");
        }
        public ObjectNode row(int id) { return (ObjectNode) rows.get(id - 1); }
        public void available(int id) {
            row(id).put("present", "PRESENT").put("rf_online", true).put("alarm", "OFF")
                    .put("servo_busy", false).put("servo_calibrated", true).put("age_us", 0L)
                    .put("last_seen_at", NOW.toString());
        }
        public void assign(int id, UUID bill, UUID cap, boolean check) {
            row(id).put("current_bill_id", bill.toString()).put("active_cap_command_id", cap.toString())
                    .put("needs_check", check).putNull("picked_up_cap_id");
        }
        public void result(UUID id, String status, String reason) {
            ObjectNode receipt = receipts.get(id);
            if (receipt == null) receipt = JSON.createObjectNode().put("command_id", id.toString());
            receipts.put(id, receipt.put("status", status).put("reason", reason));
            if ("HOME".equals(receipt.path("op").asText()) && "DONE".equals(status) && "HOME_DONE".equals(reason))
                for (int card = 1; card <= 2; card++)
                    row(card).putNull("current_bill_id").putNull("active_cap_command_id")
                            .putNull("picked_up_cap_id").put("needs_check", false);
        }
        public CompletableFuture<JsonNode> cards() {
            if (nextState != null) { var f = nextState; nextState = null; return f; }
            return offline ? CompletableFuture.failedFuture(new RuntimeException("private-server-body"))
                    : CompletableFuture.completedFuture(rows.deepCopy());
        }
        public CompletableFuture<JsonNode> receipt(UUID id) {
            if (nextReceipt != null) { var f = nextReceipt; nextReceipt = null; return f; }
            ArrayNode result = JSON.createArrayNode();
            if (receipts.containsKey(id)) result.add(receipts.get(id).deepCopy());
            return CompletableFuture.completedFuture(result);
        }
        public CompletableFuture<JsonNode> submit(UUID id, int card, Op op, UUID bill) {
            Request request = new Request(id, card, op, bill);
            sent.add(request);
            ObjectNode receipt = receipts.computeIfAbsent(id, ignored -> {
                ObjectNode r = JSON.createObjectNode().put("command_id", id.toString())
                        .put("command_order", "9223372036854775807").put("card_id", card)
                        .put("op", op.name()).put("status", "QUEUED").putNull("reason");
                if (bill == null) r.putNull("bill_id"); else r.put("bill_id", bill.toString());
                return r;
            });
            if (nextSubmit != null) { var f = nextSubmit; nextSubmit = null; return f; }
            if (timeout) return CompletableFuture.failedFuture(new ApiException(0, "NETWORK_ERROR", "timeout", true));
            ObjectNode response = JSON.createObjectNode().put("code", "OK").put("server_time", NOW.toString());
            response.set("command", receipt.deepCopy());
            return CompletableFuture.completedFuture(response);
        }
        public CompletableFuture<JsonNode> confirmCard(int id, UUID cap) {
            confirmations.add(new AbstractMap.SimpleImmutableEntry<>(id, cap));
            String current = row(id).path("active_cap_command_id").asText(null);
            if (!Objects.equals(current, cap == null ? null : cap.toString()))
                return CompletableFuture.failedFuture(new ApiException(409, "55000", "CAS conflict", false));
            row(id).putNull("current_bill_id").putNull("active_cap_command_id").putNull("picked_up_cap_id").put("needs_check", false);
            ObjectNode response = JSON.createObjectNode().put("code", "OK").put("server_time", NOW.toString());
            ObjectNode card = row(id).deepCopy();
            card.remove("age_us"); // Confirmation returns the base-table row, not the status view.
            response.set("card", card);
            return CompletableFuture.completedFuture(response);
        }
        public CompletableFuture<JsonNode> resetCards(UUID first, UUID second, UUID id) {
            resets.add(new ResetRequest(first, second, id));
            boolean existing = receipts.containsKey(id);
            if (!existing && (!Objects.equals(Objects.toString(first, null), row(1).path("active_cap_command_id").asText(null))
                    || !Objects.equals(Objects.toString(second, null), row(2).path("active_cap_command_id").asText(null))))
                return CompletableFuture.failedFuture(new ApiException(400, "DOCK_CAP_CAS_MISMATCH", "CAP đã đổi.", false));
            receipts.computeIfAbsent(id, ignored -> JSON.createObjectNode().put("command_id", id.toString())
                    .put("command_order", "9223372036854775807").put("card_id", 1)
                    .put("op", "HOME").put("status", "QUEUED").putNull("reason").putNull("bill_id"));
            if (nextReset != null) { var f = nextReset; nextReset = null; return f; }
            return CompletableFuture.completedFuture(homeResponse(id, existing ? "EXISTING" : "OK"));
        }
        ObjectNode homeResponse(UUID id, String code) {
            return JSON.createObjectNode().put("code", code).set("command", receipts.get(id).deepCopy());
        }
        public long sessionGeneration() { return sessionGeneration; }
        public boolean isLoggedIn() { return loggedIn; }
        public String currentEmail() { return email; }
    }

    private static final class Time implements LongSupplier {
        long nanos;
        public long getAsLong() { return nanos; }
    }
    private DockCoordinator coordinator(Cloud cloud) {
        return new DockCoordinator(cloud, Runnable::run, () -> {}, () -> 0L);
    }
    private OrderDetail order(UUID bill, boolean paid, boolean received, boolean done, boolean ended) {
        return new OrderDetail(new Order(bill.toString(), "LOCAL-001", UUID.randomUUID().toString(), "",
                BigDecimal.TEN, done ? "BEP_DA_XONG" : "DA_THANH_TOAN", NOW.minusSeconds(30),
                paid ? NOW.minusSeconds(20) : null, ended ? NOW : null, null), List.of(),
                new Progress("LOCAL-001", received ? NOW.minusSeconds(10) : null, done ? NOW : null,
                        ended ? NOW : null, 1));
    }
    private OrderDetail eligible() { return order(UUID.randomUUID(), true, true, false, false); }

    @Test void resetRequiresBothRecentPhysicalObservationsButNotAllocationEligibility() {
        Cloud c = new Cloud();
        Time time = new Time();
        c.available(1); c.available(2);
        UUID cap = UUID.randomUUID(); c.assign(1, UUID.randomUUID(), cap, true);
        c.row(1).putNull("rf_online").put("age_us", 5_000_000);
        try (DockCoordinator d = new DockCoordinator(c, Runnable::run, () -> {}, time)) {
            d.refresh(); assertTrue(d.resetBlockReason().isEmpty());
            ++time.nanos; assertTrue(d.resetBlockReason().contains("Khe 1")); d.resetCards(cap, null);
            c.available(1);
            for (String unsafe : List.of("negative", "missing", "stale", "absent", "alarm", "busy", "unknown-servo", "uncalibrated")) {
                c.available(2);
                switch (unsafe) {
                    case "negative" -> c.row(2).put("age_us", -1);
                    case "missing" -> c.row(2).remove("age_us");
                    case "stale" -> c.row(2).put("age_us", 5_000_001);
                    case "absent" -> c.row(2).put("present", "ABSENT");
                    case "alarm" -> c.row(2).put("alarm", "UNKNOWN");
                    case "busy" -> c.row(2).put("servo_busy", true);
                    case "unknown-servo" -> c.row(2).remove("servo_busy");
                    case "uncalibrated" -> c.row(2).put("servo_calibrated", false);
                }
                d.refresh(); assertFalse(d.resetBlockReason().isBlank(), unsafe); d.resetCards(cap, null);
            }
            c.rows.remove(1); d.refresh(); assertTrue(d.resetBlockReason().contains("Khe 2")); d.resetCards(cap, null);
            assertTrue(c.resets.isEmpty()); assertTrue(c.sent.isEmpty());
        }
    }

    @Test void resetNeverSubstitutesNewerCapOnEitherSideOfTheNetwork() {
        Cloud c = new Cloud(); c.available(1); c.available(2);
        UUID old = UUID.randomUUID(), newer = UUID.randomUUID(), last = UUID.randomUUID();
        c.assign(2, UUID.randomUUID(), old, true);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); c.assign(2, UUID.randomUUID(), newer, true); d.refresh();
            d.resetCards(null, old);
            assertTrue(c.resets.isEmpty()); assertTrue(d.resetFeedback().contains("CAP"));
            c.assign(1, UUID.randomUUID(), last, true); // Server changed after last GET.
            d.resetCards(null, newer);
            assertEquals(1, c.resets.size());
            assertNull(c.resets.getFirst().first());
            assertEquals(newer, c.resets.getFirst().second());
            assertTrue(d.resetFeedback().contains("CAP")); assertEquals(last, d.card(1).activeCapId());
            assertEquals(newer, d.card(2).activeCapId());
            d.resetCards(last, newer);
            var reset = c.resets.getLast();
            assertEquals(last, reset.first()); assertEquals(newer, reset.second());
            assertEquals(last, d.card(1).activeCapId()); assertEquals(newer, d.card(2).activeCapId());
            c.result(reset.commandId(), "DONE", "HOME_DONE"); d.refresh();
            assertNull(d.card(1).activeCapId()); assertNull(d.card(2).activeCapId());
            assertTrue(c.confirmations.isEmpty()); assertTrue(c.sent.isEmpty());
        }
    }

    @Test void resetFencesOldPollAndRetiresOrphanedCommandsOnlyAfterDoneAndReadback() {
        Cloud c = new Cloud(); c.available(1); c.available(2); c.timeout = true;
        OrderDetail bill = eligible();
        UUID secondCap = UUID.randomUUID();
        c.assign(2, UUID.randomUUID(), secondCap, true);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); d.allocate(bill); d.stopCard(2); c.receipts.clear();
            assertTrue(d.canRetryBill(bill.order().id())); assertTrue(d.canRetryCard(2));
            var stale = new CompletableFuture<JsonNode>(); c.nextState = stale;
            var oldRows = c.rows.deepCopy(); d.refresh();
            var ack = new CompletableFuture<JsonNode>(); c.nextReset = ack;
            d.resetCards(null, secondCap);
            assertFalse(d.canStop(1)); assertFalse(d.canTestCall(1)); assertFalse(d.canConfirm(2));
            d.allocate(bill); d.retryCard(2); d.confirmCard(2, secondCap); d.resetCards(null, secondCap);
            assertEquals(2, c.sent.size()); assertTrue(c.confirmations.isEmpty()); assertEquals(1, c.resets.size());
            assertEquals(secondCap, d.card(2).activeCapId());
            UUID home = c.resets.getFirst().commandId();
            ack.complete(c.homeResponse(home, "OK"));
            assertFalse(d.resetBlockReason().isEmpty()); assertEquals(secondCap, d.card(2).activeCapId());
            c.result(home, "SENT", null); d.refresh();
            assertEquals(secondCap, d.card(2).activeCapId()); assertFalse(d.canAllocate(bill));
            var after = new CompletableFuture<JsonNode>(); c.nextState = after;
            c.result(home, "DONE", "HOME_DONE"); d.refresh();
            assertFalse(d.snapshotOnline()); assertEquals(secondCap, d.card(2).activeCapId());
            assertFalse(d.resetFeedback().contains("đã được gỡ"));
            after.complete(oldRows); stale.complete(oldRows); // Even a post-DONE GET must prove both links cleared.
            assertFalse(d.resetFeedback().contains("đã được gỡ")); assertFalse(d.canAllocate(bill));
            d.refresh(); assertTrue(d.resetFeedback().contains("đã được gỡ"));
            assertNull(d.card(2).activeCapId()); assertTrue(d.canAllocate(bill));
            assertFalse(d.unresolved()); assertFalse(d.canRetryBill(bill.order().id())); assertFalse(d.canRetryCard(2));
            d.retryBill(bill.order().id()); d.retryCard(2); d.refresh(); assertEquals(2, c.sent.size());
            assertFalse(d.billActionMessage(bill.order().id()).contains("đã trả thẻ"));
            d.allocate(bill); assertEquals(3, c.sent.size()); assertNotEquals(c.sent.getFirst().commandId(), c.sent.getLast().commandId());
        }
    }

    @Test void resetTimeoutPreservesLinksAndManualRetryKeepsCommandIdentity() {
        Cloud c = new Cloud(); c.available(1); c.available(2); c.timeout = true;
        OrderDetail bill = eligible();
        try (DockCoordinator d = coordinator(c)) {
            UUID cap = UUID.randomUUID();
            c.assign(2, UUID.randomUUID(), cap, true);
            d.refresh(); d.allocate(bill); c.receipts.clear();
            var failure = new CompletableFuture<JsonNode>(); c.nextReset = failure;
            d.resetCards(null, cap);
            assertTrue(c.resets.getFirst().commandId().toString()
                    .matches("444f434b-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"));
            failure.completeExceptionally(new RuntimeException("private-server-details"));
            assertTrue(d.resetFeedback().contains("Chưa xác nhận")); assertFalse(d.resetFeedback().contains("private"));
            assertFalse(d.canAllocate(bill)); assertFalse(d.canRetryBill(bill.order().id()));
            d.allocate(bill); d.retryCard(1); assertEquals(1, c.sent.size());
            assertEquals(cap, d.card(2).activeCapId());
            assertTrue(d.resetBlockReason().isEmpty()); d.resetCards(null, cap);
            assertEquals(List.of(c.resets.getFirst(), c.resets.getFirst()), c.resets);
            assertEquals(cap, d.card(2).activeCapId()); assertFalse(d.canAllocate(bill));
            c.result(c.resets.getFirst().commandId(), "DONE", "HOME_DONE"); d.refresh();
            assertTrue(d.canAllocate(bill)); assertFalse(d.unresolved());
        }
    }

    @Test void observingHomeFailureDoesNotReleaseLinksOrClaimResetSucceeded() {
        for (String terminal : List.of("FAILED", "UNKNOWN", "EXPIRED")) {
            Cloud c = new Cloud(); c.available(1); c.available(2);
            UUID first = UUID.randomUUID(), second = UUID.randomUUID();
            c.assign(1, UUID.randomUUID(), first, true);
            c.assign(2, UUID.randomUUID(), second, true);
            try (DockCoordinator d = coordinator(c)) {
                d.refresh(); d.resetCards(first, second);
                c.result(c.resets.getFirst().commandId(), terminal,
                        "UNKNOWN".equals(terminal) ? "DOCK_HOME_UNCONFIRMED" : null);
                d.refresh();
                assertEquals(first, d.card(1).activeCapId());
                assertEquals(second, d.card(2).activeCapId());
                assertTrue(d.card(1).needsCheck());
                assertTrue(d.card(2).needsCheck());
                assertTrue(d.resetFeedback().contains(terminal));
                if ("UNKNOWN".equals(terminal)) {
                    assertTrue(d.resetFeedback().contains("chưa xác nhận servo về vị trí xuất phát"));
                    assertTrue(d.resetFeedback().contains("Kiểm tra firmware STM32"));
                    assertTrue(d.resetFeedback().contains("không cần nạp ESP32"));
                }
                assertTrue(d.resetBlockReason().isEmpty());
            }
        }
    }

    @Test void homeReadbackDoesNotHideNewCapAssignedAfterDone() {
        Cloud c = new Cloud(); c.available(1); c.available(2);
        UUID oldCap = UUID.randomUUID(), newCap = UUID.randomUUID();
        c.assign(1, UUID.randomUUID(), oldCap, false);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); d.resetCards(oldCap, null);
            c.result(c.resets.getFirst().commandId(), "DONE", "HOME_DONE");
            c.assign(1, UUID.randomUUID(), newCap, false);
            d.refresh();
            assertEquals(newCap, d.card(1).activeCapId());
            assertTrue(d.resetFeedback().contains("CAP mới"));
            assertTrue(d.canTestCall(2));
        }
    }

    @Test void inFlightSubmitExcludesResetAndLateResetAckCannotEnterAnotherSameEmailLogin() {
        Cloud c = new Cloud(); c.available(1); c.available(2);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); var submit = new CompletableFuture<JsonNode>(); c.nextSubmit = submit;
            d.testCall(1); d.resetCards(null, null); assertTrue(c.resets.isEmpty());
            submit.completeExceptionally(new RuntimeException());
            var ack = new CompletableFuture<JsonNode>(); c.nextReset = ack;
            d.resetCards(null, null);
            c.sessionGeneration++;
            ack.complete(c.homeResponse(c.resets.getFirst().commandId(), "OK"));
            assertFalse(d.resetFeedback().contains("đã được gỡ")); assertFalse(d.resetBlockReason().isEmpty());
            d.resetCards(null, null); assertEquals(1, c.resets.size());
        }
    }

    @Test void manualCallAndStopReachEachIdWithoutSnapshotOrSecondCard() {
        Cloud c = new Cloud();
        try (DockCoordinator d = coordinator(c)) {
            assertTrue(d.canTestCall(1)); assertTrue(d.canTestCall(2));
            d.testCall(1); d.testCall(2); d.stopCard(1); d.stopCard(2);
            assertEquals(List.of(CALL, CALL, STOP, STOP), c.sent.stream().map(Request::op).toList());
            assertEquals(List.of(1, 2, 1, 2), c.sent.stream().map(Request::cardId).toList());
            assertTrue(c.sent.stream().allMatch(r -> r.billId() == null));
            assertTrue(c.sent.stream().allMatch(r -> r.commandId().version() == 4));
        }
    }
    @Test void oneAvailableCardCanCapWhileOtherCardIsMissingOrFaulted() {
        Cloud c = new Cloud(); c.available(1);
        c.row(2).put("fault", "RF_TIMEOUT").put("needs_check", true);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh();
            assertNull(d.card(2).rfOnline());
            OrderDetail bill = eligible();
            assertTrue(d.canAllocate(bill)); d.allocate(bill);
            assertEquals(1, c.sent.size()); assertEquals(1, c.sent.getFirst().cardId());
            assertEquals(CAP, c.sent.getFirst().op());
            assertEquals(4, c.sent.getFirst().commandId().version());
            assertEquals(UUID.fromString(bill.order().id()), c.sent.getFirst().billId());
        }
    }
    @Test void callStopAreNotGatedByRfPresenceCalibrationFreshnessOrReadFailure() {
        Cloud c = new Cloud();
        c.row(1).put("present", "ABSENT").put("rf_online", false).put("age_us", 60_000_000L);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); d.testCall(1); d.stopCard(1);
            c.offline = true; d.refresh(); d.testCall(2); d.stopCard(2);
            assertEquals(4, c.sent.size());
            assertFalse(d.message().contains("private-server-body"));
        }
    }
    @Test void capRequiresPaidReceivedNotEndedAndTargetPhysicalGuards() {
        Cloud c = new Cloud(); c.available(1);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh();
            assertFalse(d.canAllocate(order(UUID.randomUUID(), false, true, false, false)));
            assertFalse(d.canAllocate(order(UUID.randomUUID(), true, false, false, false)));
            assertFalse(d.canAllocate(order(UUID.randomUUID(), true, true, true, true)));
            for (String field : List.of("present", "rf_online", "alarm", "servo_busy", "servo_calibrated",
                    "age_us", "needs_check", "current_bill_id", "active_cap_command_id")) {
                c.available(1);
                c.row(1).put("needs_check", false).putNull("current_bill_id").putNull("active_cap_command_id");
                switch (field) {
                    case "present" -> c.row(1).put(field, "ABSENT");
                    case "rf_online", "servo_calibrated" -> c.row(1).put(field, false);
                    case "alarm" -> c.row(1).put(field, "UNKNOWN");
                    case "servo_busy", "needs_check" -> c.row(1).put(field, true);
                    case "age_us" -> c.row(1).put(field, 5_000_001L);
                    default -> c.row(1).put(field, UUID.randomUUID().toString());
                }
                d.refresh(); OrderDetail bill = eligible();
                assertFalse(d.cardAllocationIssues(1).isEmpty(), field);
                assertEquals(0, d.allocationPreview(bill).cardId(), field);
                assertFalse(d.allocationPreview(bill).message().isBlank(), field);
                assertFalse(d.canAllocate(bill), field); d.allocate(bill);
            }
            assertTrue(c.sent.isEmpty());
        }
    }
    @Test void exactFiveSecondsIsFreshButOneMoreNanosecondExpiresAndRepeatedStaleReadsCannotReviveIt() {
        Cloud c = new Cloud(); c.available(1);
        c.row(1).put("age_us", 4_999_999L);
        Time time = new Time();
        try (DockCoordinator d = new DockCoordinator(c, Runnable::run, () -> {}, time)) {
            d.refresh(); assertTrue(d.canAllocate(eligible()));
            time.nanos += 1_000;
            assertTrue(d.canAllocate(eligible())); assertEquals("5s · MỚI", d.snapshotAgeForCard(1));
            time.nanos++;
            assertFalse(d.canAllocate(eligible())); assertEquals("5s · CŨ", d.snapshotAgeForCard(1));
            for (long ageUs : List.of(5_000_001L, 6_000_000L, Long.MAX_VALUE)) {
                c.row(1).put("age_us", ageUs);
                d.refresh(); assertFalse(d.canAllocate(eligible()));
                assertTrue(d.snapshotAgeForCard(1).contains("CŨ"));
            }
        }
    }
    @Test void manualBusinessCallNeedsKitchenDoneAndExactBillMapping() {
        Cloud c = new Cloud(); UUID bill = UUID.randomUUID();
        c.assign(1, bill, UUID.randomUUID(), false);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh();
            OrderDetail cooking = order(bill, true, true, false, false);
            d.call(cooking); assertTrue(c.sent.isEmpty());
            OrderDetail done = order(bill, true, true, true, false);
            assertTrue(d.canCall(done)); d.refresh(); assertTrue(c.sent.isEmpty());
            d.call(done); assertEquals(CALL, c.sent.getFirst().op()); assertEquals(bill, c.sent.getFirst().billId());
            assertFalse(d.canCall(order(UUID.randomUUID(), true, true, true, false)));
            assertFalse(d.canTestCall(1)); d.testCall(1); assertEquals(1, c.sent.size());
            d.stopCard(1); assertEquals(STOP, c.sent.getLast().op()); assertNull(c.sent.getLast().billId());
        }
    }
    @Test void timeoutRetryKeepsUuidPayloadAndUnknownNeverAutoFallsBack() {
        Cloud c = new Cloud(); c.available(1); c.available(2); c.timeout = true;
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail bill = eligible();
            d.allocate(bill); d.allocate(bill); d.retryBill(bill.order().id());
            assertEquals(3, c.sent.size()); assertEquals(c.sent.get(0), c.sent.get(1)); assertEquals(c.sent.get(0), c.sent.get(2));
            UUID id = c.sent.getFirst().commandId();
            c.result(id, "UNKNOWN", "RESULT_TIMEOUT");
            d.refresh(); d.allocate(bill); d.retryBill(bill.order().id()); d.refresh();
            assertEquals(3, c.sent.size()); assertFalse(d.canAllocate(bill));
            assertTrue(d.receiptForBill(bill.order().id()).contains("UNKNOWN RESULT_TIMEOUT"));
            OrderDetail another = eligible(); assertTrue(d.canAllocate(another)); d.allocate(another);
            assertEquals(2, c.sent.getLast().cardId());
        }
    }
    @Test void pollsReconnectAndStopOnlyReadNeverCreateOrResubmit() {
        Cloud c = new Cloud();
        try (DockCoordinator d = coordinator(c)) {
            d.testCall(1); UUID id = c.sent.getFirst().commandId();
            c.result(id, "SENT", null);
            for (int i = 0; i < 4; i++) d.refresh();
            c.offline = true; d.refresh(); c.offline = false; d.refresh();
            c.result(id, "UNKNOWN", "ESP_RESTART"); d.refresh(); d.refresh();
            d.stop(); d.refresh(); assertEquals(1, c.sent.size()); assertTrue(c.confirmations.isEmpty());
        }
    }
    @Test void finalUnknownReceiptCannotTurnIntoDoneFromLaterPoll() {
        Cloud c = new Cloud();
        try (DockCoordinator d = coordinator(c)) {
            d.testCall(1); UUID id = c.sent.getFirst().commandId();
            c.result(id, "UNKNOWN", "MCU_RESET"); d.refresh();
            c.result(id, "DONE", null); d.refresh(); d.retryCard(1);
            assertTrue(d.receiptForCard(1).contains("UNKNOWN MCU_RESET")); assertEquals(1, c.sent.size());
            d.testCall(1); assertEquals(2, c.sent.size()); // Explicit new non-servo action, not a retry.
            assertNotEquals(id, c.sent.getLast().commandId());
        }
    }
    @Test void perCardExceptionUsesCapturedCapAndDoesNotRequireSecondCard() {
        Cloud c = new Cloud(); c.available(1);
        UUID cap = UUID.randomUUID(); c.assign(1, UUID.randomUUID(), cap, true);
        c.assign(2, UUID.randomUUID(), UUID.randomUUID(), true);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); assertTrue(d.canConfirm(1)); assertFalse(d.canConfirm(2));
            d.confirmCard(1, cap);
            assertEquals(cap, c.confirmations.getFirst().getValue());
            assertNull(d.card(1).activeCapId()); assertFalse(d.card(1).needsCheck());
            assertNotNull(d.card(2).activeCapId()); assertTrue(d.card(2).needsCheck());
            assertTrue(c.sent.isEmpty());
        }
    }
    @Test void changedCapBeforeDialogCompletionIsNotSilentlySubstituted() {
        Cloud c = new Cloud(); c.available(1);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        c.assign(1, UUID.randomUUID(), first, true);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); c.row(1).put("active_cap_command_id", second.toString()); d.refresh();
            d.confirmCard(1, first); assertTrue(c.confirmations.isEmpty());
            assertEquals(second, d.card(1).activeCapId());
            c.row(1).put("active_cap_command_id", UUID.randomUUID().toString());
            d.confirmCard(1, second); // Server sees a race after the UI snapshot.
            assertEquals(second, c.confirmations.getFirst().getValue());
            assertEquals(second, d.card(1).activeCapId()); assertTrue(d.card(1).needsCheck());
        }
    }
    @Test void confirmationUnblocksOnlyMatchingCapAndPreservesFinalReceipt() {
        Cloud c = new Cloud(); c.available(1);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail bill = eligible(); d.allocate(bill);
            UUID cap = c.sent.getFirst().commandId();
            c.result(cap, "DONE", null); c.assign(1, UUID.fromString(bill.order().id()), cap, false);
            d.refresh(); assertFalse(d.canAllocate(bill)); d.confirmCard(1, cap);
            assertEquals("DONE", c.receipts.get(cap).path("status").asText());
            assertTrue(d.receiptForBill(bill.order().id()).contains("DONE"));
            assertFalse(d.canAllocate(bill)); // A confirmation without a measured age cannot renew the sample.
            d.refresh();
            assertTrue(d.canAllocate(bill)); assertEquals(1, c.sent.size()); // Confirmation never CAPs.
        }
    }
    @Test void staleReturnCannotUnlockUnknownButMatchingReturnAllowsManualNextCap() {
        Cloud c = new Cloud(); c.available(1);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail bill = eligible(); d.allocate(bill);
            UUID cap = c.sent.getFirst().commandId(); c.result(cap, "UNKNOWN", "MCU_RESET");
            c.row(1).put("last_return_cap_id", UUID.randomUUID().toString()); d.refresh();
            assertFalse(d.canAllocate(bill));
            c.row(1).put("last_return_cap_id", cap.toString()); d.refresh();
            assertTrue(d.canAllocate(bill)); assertEquals(1, c.sent.size());
            d.allocate(bill); assertEquals(2, c.sent.size()); assertNotEquals(cap, c.sent.getLast().commandId());
        }
    }
    @Test void definitiveFailureAllowsOnlyAnotherManualCapNotPollingFallback() {
        Cloud c = new Cloud(); c.available(1); c.available(2);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail bill = eligible(); d.allocate(bill);
            c.result(c.sent.getFirst().commandId(), "FAILED", "NO_CARD"); d.refresh(); d.refresh();
            assertEquals(1, c.sent.size()); assertTrue(d.canAllocate(bill));
            d.allocate(bill); assertEquals(2, c.sent.size()); assertEquals(2, c.sent.getLast().cardId());
        }
    }
    @Test void callbacksUseDispatcherAndLateResponsesAfterStopAreIgnored() {
        Cloud c = new Cloud(); c.available(1);
        Deque<Runnable> ui = new ArrayDeque<>();
        try (DockCoordinator d = new DockCoordinator(c, ui::add, () -> {}, () -> 0L)) {
            d.refresh(); assertTrue(d.cards().isEmpty()); ui.remove().run(); assertEquals(2, d.cards().size());
            CompletableFuture<JsonNode> late = new CompletableFuture<>(); c.nextState = late;
            d.refresh(); d.stop(); late.complete(c.rows.deepCopy()); ui.remove().run();
            assertTrue(d.cards().isEmpty()); assertTrue(c.sent.isEmpty());
        }
    }
    @Test void wrongReceiptIdentityIsNotAcceptedAndLargeOrderStaysOpaque() {
        Cloud c = new Cloud();
        try (DockCoordinator d = coordinator(c)) {
            CompletableFuture<JsonNode> response = new CompletableFuture<>(); c.nextSubmit = response;
            d.testCall(1); Request request = c.sent.getFirst();
            ObjectNode wrong = JSON.createObjectNode().put("code", "OK");
            wrong.putObject("command").put("command_id", UUID.randomUUID().toString()).put("status", "DONE");
            response.complete(wrong);
            assertTrue(d.receiptForCard(1).contains("chưa rõ"));
            d.retryCard(1); assertEquals(request, c.sent.getLast());
            assertEquals("9223372036854775807", c.receipts.get(request.commandId()).path("command_order").textValue());
            assertTrue(d.receiptForCard(1).contains("QUEUED"));
        }
    }
    @Test void authChangeCannotSubmitOrConsumeOldAccountCallback() {
        Cloud c = new Cloud();
        try (DockCoordinator d = coordinator(c)) {
            CompletableFuture<JsonNode> late = new CompletableFuture<>(); c.nextState = late; d.refresh();
            c.email = "admin@example.test"; late.complete(c.rows.deepCopy()); d.testCall(1); d.stopCard(1);
            assertTrue(d.cards().isEmpty()); assertTrue(c.sent.isEmpty());
        }
    }
    @Test void missingSecondSnapshotRowDoesNotDisableFirstCard() {
        Cloud c = new Cloud(); c.available(1); c.rows.remove(1);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); assertEquals(1, d.cards().size());
            assertTrue(d.canAllocate(eligible())); d.testCall(1); d.stopCard(1);
            assertEquals(2, c.sent.size());
        }
    }
    @Test void startupReadsExistingCapReceiptWithoutCreatingCommandOrRequiringOtherCard() {
        Cloud c = new Cloud(); UUID cap = UUID.randomUUID();
        c.assign(1, UUID.randomUUID(), cap, true); c.result(cap, "UNKNOWN", "ESP_RESTART");
        try (DockCoordinator d = coordinator(c)) {
            d.refresh();
            assertTrue(d.receiptForCard(1).contains(cap.toString()));
            assertTrue(d.receiptForCard(1).contains("UNKNOWN ESP_RESTART"));
            assertTrue(c.sent.isEmpty());
        }
    }
    @Test void manualConfirmAvailabilityRequiresFreshPresentAlarmOffAndIdleOnlyOnTarget() {
        Cloud c = new Cloud(); c.available(1); c.assign(1, UUID.randomUUID(), UUID.randomUUID(), true);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); assertTrue(d.canConfirm(1));
            c.row(1).put("present", "ABSENT"); d.refresh(); assertFalse(d.canConfirm(1));
            c.row(1).put("present", "PRESENT").put("alarm", "UNKNOWN"); d.refresh(); assertFalse(d.canConfirm(1));
            c.row(1).put("alarm", "OFF").put("servo_busy", true); d.refresh(); assertFalse(d.canConfirm(1));
            c.row(1).put("servo_busy", false).put("age_us", 6_000_000L);
            d.refresh(); assertFalse(d.canConfirm(1));
            d.confirmCard(1, UUID.fromString(c.row(1).path("active_cap_command_id").asText()));
            assertTrue(c.confirmations.isEmpty());
        }
    }
    @Test void reconnectRetainsInFlightIdentityWithoutAutomaticResend() {
        Cloud c = new Cloud(); c.nextSubmit = new CompletableFuture<>();
        Deque<Runnable> ui = new java.util.concurrent.ConcurrentLinkedDeque<>();
        try (DockCoordinator d = new DockCoordinator(c, ui::add, () -> {}, () -> 0L)) {
            d.testCall(1); Request original = c.sent.getFirst();
            d.stop(); d.start(); assertEquals(1, c.sent.size());
            d.retryCard(1); assertEquals(2, c.sent.size()); assertEquals(original, c.sent.getLast());
        }
    }
    @Test void matchingReturnCanResolveCapEvenWhenItsReceiptIsStillMissing() {
        Cloud c = new Cloud(); c.available(1); c.timeout = true;
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail bill = eligible(); d.allocate(bill);
            UUID cap = c.sent.getFirst().commandId();
            c.receipts.clear(); c.row(1).put("last_return_cap_id", cap.toString()); d.refresh();
            assertTrue(d.canAllocate(bill));
            d.allocate(bill); assertEquals(2, c.sent.size());
            assertNotEquals(cap, c.sent.getLast().commandId());
        }
    }
    @Test void doneWithoutPickupWaitsNormallyWithoutHumanDeadlineOrBusinessCallGate() {
        Cloud c = new Cloud(); Time time = new Time(); c.available(1);
        OrderDetail bill = order(UUID.randomUUID(), true, true, true, false);
        try (DockCoordinator d = new DockCoordinator(c, Runnable::run, () -> {}, time)) {
            d.refresh(); d.allocate(bill); UUID cap = c.sent.getFirst().commandId();
            c.assign(1, UUID.fromString(bill.order().id()), cap, false);
            c.result(cap, "DONE", null); d.refresh();
            assertEquals("Chờ lấy thẻ", d.pickupStateForCard(1));
            assertFalse(d.card(1).pickedUp()); assertFalse(d.card(1).needsCheck());
            assertTrue(d.receiptForCard(1).contains("DONE (chỉ hoàn tất chu kỳ servo)"));
            assertTrue(d.receiptForBill(bill.order().id()).contains("DONE (chỉ hoàn tất chu kỳ servo)"));
            time.nanos += 3_600_000_000_000L; c.available(1); d.refresh();
            assertEquals("Chờ lấy thẻ", d.pickupStateForCard(1));
            assertTrue(d.canCall(bill)); d.call(bill);
            assertEquals(CALL, c.sent.getLast().op());
            assertTrue(c.confirmations.isEmpty());
            assertEquals(2, c.sent.size()); // Waiting does not retry CAP, confirm, or auto-call.
        }
    }
    @Test void pickupRequiresMatchingProofNotDonePresenceOrAnotherCard() {
        Cloud c = new Cloud(); UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        c.assign(1, UUID.randomUUID(), first, false); c.result(first, "DONE", null);
        c.assign(2, UUID.randomUUID(), second, false); c.result(second, "DONE", null);
        c.row(1).put("present", "ABSENT").put("picked_up_cap_id", second.toString());
        c.row(2).put("picked_up_cap_id", second.toString());
        try (DockCoordinator d = coordinator(c)) {
            d.refresh();
            assertEquals("Chờ lấy thẻ", d.pickupStateForCard(1)); assertFalse(d.card(1).pickedUp());
            assertEquals("Đã lấy thẻ", d.pickupStateForCard(2)); assertTrue(d.card(2).pickedUp());
            c.row(1).put("picked_up_cap_id", first.toString()).put("present", "PRESENT"); d.refresh();
            assertEquals("Đã đặt vào khe · chờ xác nhận trả", d.pickupStateForCard(1));
            assertEquals(first, d.card(1).pickedUpCapId());
            assertTrue(c.sent.isEmpty()); assertTrue(c.confirmations.isEmpty());
        }
    }
    @Test void queuedAndSentRemainAllocatingAndUnknownRemainsExceptionalEvenWithProof() {
        Cloud c = new Cloud(); UUID cap = UUID.randomUUID();
        c.assign(1, UUID.randomUUID(), cap, false); c.result(cap, "QUEUED", null);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); assertEquals("Đang cấp", d.pickupStateForCard(1));
            c.row(1).put("picked_up_cap_id", cap.toString()); c.result(cap, "SENT", null);
            d.refresh(); assertEquals("Đang cấp", d.pickupStateForCard(1));
            c.result(cap, "UNKNOWN", "MCU_RESET"); d.refresh();
            assertTrue(d.pickupStateForCard(1).startsWith("Cần kiểm tra"));
            assertFalse(d.pickupStateForCard(1).contains("Đã lấy thẻ"));
        }
    }
    @Test void replacingMappingDoesNotCarryPickupAndExceptionalConfirmationClearsProof() {
        Cloud c = new Cloud(); c.available(1); UUID old = UUID.randomUUID(), next = UUID.randomUUID();
        c.assign(1, UUID.randomUUID(), old, false); c.result(old, "DONE", null);
        c.row(1).put("picked_up_cap_id", old.toString());
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); assertEquals("Đã đặt vào khe · chờ xác nhận trả", d.pickupStateForCard(1));
            c.assign(1, UUID.randomUUID(), next, false); c.result(next, "DONE", null);
            d.refresh(); assertEquals("Chờ lấy thẻ", d.pickupStateForCard(1));
            c.row(1).put("picked_up_cap_id", next.toString()); d.refresh();
            d.confirmCard(1, old); assertTrue(c.confirmations.isEmpty());
            d.confirmCard(1, next);
            assertNull(d.card(1).pickedUpCapId()); assertFalse(d.card(1).pickedUp());
            assertEquals("Chưa gắn thẻ", d.pickupStateForCard(1));
            assertEquals("DONE", c.receipts.get(next).path("status").asText());
        }
    }

    @Test void presentWithMatchingPickupWaitsForCloudReturnAndServoCompletionWithoutFreeingMapping() {
        for (String status : List.of("SENT", "DONE", "UNKNOWN")) {
            Cloud c = new Cloud(); c.available(1);
            UUID cap = UUID.randomUUID(), bill = UUID.randomUUID();
            c.assign(1, bill, cap, "UNKNOWN".equals(status));
            c.result(cap, status, null);
            c.row(1).put("picked_up_cap_id", cap.toString());
            try (DockCoordinator d = coordinator(c)) {
                d.refresh();
                assertTrue(d.card(1).pickedUp(), status);
                assertFalse(d.card(1).available(0L), status);
                assertTrue(d.pickupStateForCard(1).startsWith("Đã đặt vào khe · chờ xác nhận trả"), status);
                assertFalse(d.pickupStateForCard(1).contains("Đã lấy"), status);
                assertEquals(bill.toString(), d.card(1).billId());
                assertEquals(cap, d.card(1).activeCapId());
                assertFalse(d.canAllocate(eligible()), status);
                assertTrue(d.unresolved(), status);
                if ("UNKNOWN".equals(status)) assertTrue(d.pickupStateForCard(1).contains("cần kiểm tra"));
                c.row(1).put("servo_busy", true); d.refresh();
                assertTrue(d.pickupStateForCard(1).startsWith("Đã đặt vào khe · chờ chu kỳ servo kết thúc"), status);
                d.allocate(eligible()); d.refresh();
                assertEquals(cap, d.card(1).activeCapId());
                assertTrue(c.sent.isEmpty()); assertTrue(c.confirmations.isEmpty());
            }
        }
    }

    @Test void authoritativeReturnReleasesCardForNewBillAndLateOldReceiptsCannotReblockIt() {
        Cloud c = new Cloud(); c.available(1);
        OrderDetail oldBill = eligible(), newBill = eligible();
        CompletableFuture<JsonNode> lateSubmit = new CompletableFuture<>();
        c.nextSubmit = lateSubmit;
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); d.allocate(oldBill);
            UUID oldCap = c.sent.getFirst().commandId();
            c.assign(1, UUID.fromString(oldBill.order().id()), oldCap, false);
            c.result(oldCap, "SENT", null);
            c.row(1).put("picked_up_cap_id", oldCap.toString()); d.refresh();
            assertFalse(d.canAllocate(newBill));
            CompletableFuture<JsonNode> lateReceipt = new CompletableFuture<>(); c.nextReceipt = lateReceipt;
            c.row(1).putNull("current_bill_id").putNull("active_cap_command_id").putNull("picked_up_cap_id")
                    .put("needs_check", false).put("last_return_cap_id", oldCap.toString());
            d.refresh();
            // Only the new detail is supplied after return: the old bill need not be in any serving list.
            assertNull(oldBill.order().completedAt()); assertNull(oldBill.progress().endedAt());
            assertNull(d.cardFor(oldBill.order().id()));
            assertEquals(oldCap, d.card(1).lastReturnCapId());
            assertTrue(d.card(1).available(0L)); assertFalse(d.unresolved());
            assertFalse(d.canRetryCard(1)); assertFalse(d.canRetryBill(oldBill.order().id()));
            assertTrue(d.billActionMessage(oldBill.order().id()).contains("đã trả thẻ"));
            assertEquals(1, d.allocationPreview(newBill).cardId());
            assertEquals(1, c.sent.size()); assertTrue(c.confirmations.isEmpty());
            d.allocate(newBill); UUID newCap = c.sent.getLast().commandId();
            assertNotEquals(oldCap, newCap); assertEquals(1, c.sent.getLast().cardId());
            c.assign(1, UUID.fromString(newBill.order().id()), newCap, false);
            c.result(newCap, "DONE", null); d.refresh();
            c.result(oldCap, "UNKNOWN", "MCU_RESET");
            lateReceipt.complete(JSON.createArrayNode().add(c.receipts.get(oldCap).deepCopy()));
            lateSubmit.completeExceptionally(new RuntimeException("late-private-failure"));
            d.retryBill(oldBill.order().id()); d.refresh();
            assertEquals(newCap, d.card(1).activeCapId());
            assertEquals(newBill.order().id(), d.card(1).billId());
            assertEquals("Chờ lấy thẻ", d.pickupStateForCard(1));
            assertFalse(d.card(1).pickedUp()); assertFalse(d.canAllocate(eligible()));
            assertTrue(d.billActionMessage(oldBill.order().id()).contains("đã trả thẻ"));
            assertTrue(d.receiptForBill(oldBill.order().id()).contains(oldCap + ": UNKNOWN MCU_RESET"));
            assertTrue(d.receiptForCard(1).contains(oldCap.toString()));
            assertTrue(d.receiptForCard(1).contains(newCap.toString()));
            c.row(1).putNull("current_bill_id").putNull("active_cap_command_id").putNull("picked_up_cap_id")
                    .put("last_return_cap_id", newCap.toString()); d.refresh();
            assertFalse(d.unresolved()); assertTrue(d.canAllocate(eligible()));
            assertNull(oldBill.order().completedAt()); assertNull(oldBill.progress().endedAt());
            assertEquals(2, c.sent.size()); assertTrue(c.confirmations.isEmpty());
        }
    }
    @Test void previewIsReadOnlyAndDispatchUsesTheExactRoundRobinSuggestion() {
        Cloud c = new Cloud(); c.available(1); c.available(2);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail first = eligible(), second = eligible();
            for (int i = 0; i < 5; i++) {
                assertEquals(1, d.allocationPreview(first).cardId());
                assertTrue(d.canAllocate(first));
                assertTrue(d.cardAllocationIssues(1).isEmpty());
                assertFalse(d.allocationPreview(first).message().isBlank());
            }
            d.allocate(order(UUID.randomUUID(), false, true, false, false));
            assertTrue(c.sent.isEmpty()); assertTrue(c.confirmations.isEmpty());
            assertEquals(1, d.allocationPreview(first).cardId());
            d.allocate(first); assertEquals(1, c.sent.getFirst().cardId());
            for (int i = 0; i < 5; i++) {
                assertEquals(2, d.allocationPreview(second).cardId());
                assertTrue(d.canAllocate(second));
            }
            assertEquals(1, c.sent.size());
            c.result(c.sent.getFirst().commandId(), "FAILED", "NO_CARD"); d.refresh();
            assertEquals(2, d.allocationPreview(second).cardId());
            d.allocate(second); assertEquals(2, c.sent.getLast().cardId());
            c.result(c.sent.getLast().commandId(), "FAILED", "NO_CARD"); d.refresh();
            assertEquals(1, d.allocationPreview(eligible()).cardId());
            assertEquals(2, c.sent.size()); assertTrue(c.confirmations.isEmpty());
        }
    }

    @Test void blockedPreviewExplainsBusinessAndEveryTargetFaultButMissingCardTwoDoesNotBlockOne() {
        Cloud c = new Cloud(); c.available(1); c.row(1).put("age_us", 6_000_000L); c.rows.remove(1);
        c.row(1).put("present", "ABSENT").put("servo_busy", true).put("servo_calibrated", false)
                .put("rf_online", false).put("alarm", "ON");
        c.assign(1, UUID.randomUUID(), UUID.randomUUID(), true);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail bill = eligible();
            List<String> issues = d.cardAllocationIssues(1);
            for (String fragment : List.of("cũ", "Không có thẻ", "hiệu chuẩn", "bận", "RF",
                    "Báo động", "gắn đơn", "cần kiểm tra"))
                assertTrue(issues.stream().anyMatch(s -> s.contains(fragment)), fragment);
            assertTrue(d.cardAllocationIssues(2).stream().anyMatch(s -> s.contains("Chưa có dữ liệu")));
            var blocked = d.allocationPreview(bill);
            assertEquals(0, blocked.cardId()); assertFalse(d.canAllocate(bill));
            assertTrue(blocked.message().contains("Thẻ 1:")); assertTrue(blocked.message().contains("Thẻ 2:"));
            assertTrue(d.allocationPreview(order(UUID.randomUUID(), false, false, false, false))
                    .message().contains("chưa thanh toán"));
            assertTrue(d.allocationPreview(order(UUID.randomUUID(), true, false, false, false))
                    .message().contains("bếp nhận"));
            assertTrue(d.allocationPreview(order(UUID.randomUUID(), true, true, true, true))
                    .message().contains("kết thúc"));
            assertEquals(0, d.allocationPreview(null).cardId());
            d.allocate(bill); assertTrue(c.sent.isEmpty());
            c.available(1);
            c.row(1).putNull("current_bill_id").putNull("active_cap_command_id").put("needs_check", false);
            d.refresh();
            assertTrue(d.cardAllocationIssues(1).isEmpty());
            assertEquals(1, d.allocationPreview(bill).cardId()); assertTrue(d.canAllocate(bill));
            d.allocate(bill); assertEquals(1, c.sent.getFirst().cardId());
        }
    }

    @Test void slowResponseCountsRequestTimeAndBothPreviewAndClickUseTheAgedSample() {
        Cloud c = new Cloud(); c.available(1); c.rows.remove(1);
        c.row(1).put("age_us", 4_000_000L);
        Time time = new Time(); CompletableFuture<JsonNode> delayed = new CompletableFuture<>();
        c.nextState = delayed;
        try (DockCoordinator d = new DockCoordinator(c, Runnable::run, () -> {}, time)) {
            OrderDetail bill = eligible(); d.refresh();
            time.nanos += 1_000_000_001L; delayed.complete(c.rows.deepCopy());
            assertFalse(d.canAllocate(bill)); assertEquals(0, d.allocationPreview(bill).cardId());
            assertTrue(d.snapshotAgeForCard(1).contains("CŨ"));
            assertTrue(d.cardAllocationIssues(1).stream().anyMatch(s -> s.contains("cũ")));
            c.row(1).put("age_us", 0L); d.refresh(); assertEquals(1, d.allocationPreview(bill).cardId());
            time.nanos += 5_000_000_001L;
            d.allocate(bill); assertTrue(c.sent.isEmpty()); // Re-evaluate at click, not at preview.
        }
    }

    @Test void missingOrFutureServerAgeBlocksAllocationAndConfirmationUntilValidPoll() {
        Cloud c = new Cloud(); c.available(1); c.available(2);
        c.row(2).put("needs_check", true);
        Time time = new Time();
        try (DockCoordinator d = new DockCoordinator(c, Runnable::run, () -> {}, time)) {
            OrderDetail bill = eligible();
            for (int id : List.of(1, 2)) c.row(id).putNull("age_us");
            d.refresh(); assertFalse(d.canAllocate(bill)); assertFalse(d.canConfirm(2));
            assertTrue(d.snapshotAgeForCard(1).contains("Chưa có"));
            for (int id : List.of(1, 2)) c.row(id).put("age_us", -1L);
            d.refresh(); time.nanos += 1_000_000L;
            assertTrue(d.snapshotAgeForCard(1).contains("tương lai"));
            d.allocate(bill); d.confirmCard(2, null);
            assertTrue(c.sent.isEmpty()); assertTrue(c.confirmations.isEmpty());
            for (int id : List.of(1, 2)) {
                c.row(id).put("age_us", 910_482L).put("last_seen_at", "2099-01-01T00:00:00Z");
            }
            d.refresh(); assertTrue(d.canAllocate(bill)); assertTrue(d.canConfirm(2));
        }
    }

    @Test void asynchronousFailureStaysOnItsBillAcrossPollingAndRetryKeepsIdentity() {
        Cloud c = new Cloud(); c.available(1); c.available(2);
        CompletableFuture<JsonNode> response = new CompletableFuture<>(); c.nextSubmit = response;
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail bill = eligible(), other = eligible();
            assertEquals("", d.billActionMessage(bill.order().id()));
            d.allocate(bill); Request original = c.sent.getFirst();
            assertFalse(d.canRetryBill(bill.order().id())); assertFalse(d.canRetryCard(1));
            d.retryBill(bill.order().id()); d.retryCard(1); assertEquals(1, c.sent.size());
            response.completeExceptionally(new ApiException(403, "APP_ROLE_FORBIDDEN",
                    "Tài khoản không có quyền thực hiện thao tác này.", false));
            String failure = d.billActionMessage(bill.order().id());
            assertTrue(failure.contains("HTTP 403")); assertTrue(failure.contains("không có quyền"));
            assertFalse(failure.contains(original.commandId().toString()));
            assertEquals("", d.billActionMessage(other.order().id()));
            assertTrue(d.canRetryBill(bill.order().id())); assertTrue(d.canRetryCard(1));
            assertTrue(d.cardAllocationIssues(1).stream().anyMatch(s -> s.contains("cục bộ")));
            for (int i = 0; i < 3; i++) d.refresh();
            assertEquals(failure, d.billActionMessage(bill.order().id()));
            assertEquals(0, d.allocationPreview(bill).cardId());
            assertEquals(2, d.allocationPreview(other).cardId());
            assertEquals(1, c.sent.size());
            d.retryBill(bill.order().id()); assertEquals(original, c.sent.getLast());
            assertFalse(d.billActionMessage(bill.order().id()).contains("HTTP 403"));
            c.result(original.commandId(), "UNKNOWN", "private-receipt-body"); d.refresh();
            assertFalse(d.canRetryBill(bill.order().id())); assertFalse(d.canRetryCard(1));
            assertTrue(d.billActionMessage(bill.order().id()).contains("chưa rõ"));
            assertFalse(d.billActionMessage(bill.order().id()).contains("private-receipt-body"));
            d.retryBill(bill.order().id()); d.allocate(bill);
            assertEquals(2, c.sent.size()); assertEquals(0, d.allocationPreview(bill).cardId());
            c.assign(1, UUID.fromString(bill.order().id()), original.commandId(), true); d.refresh();
            assertTrue(d.allocationPreview(bill).message().contains("đã gắn thẻ 1"));
            assertTrue(d.cardAllocationIssues(1).stream().anyMatch(s -> s.contains("cần kiểm tra")));
        }
    }

    @Test void terminalAndReconciledCommandsNeverOfferAnInertRetry() {
        for (String status : List.of("DONE", "UNKNOWN", "FAILED", "EXPIRED")) {
            Cloud c = new Cloud(); c.available(1);
            try (DockCoordinator d = coordinator(c)) {
                d.refresh(); OrderDetail bill = eligible(); d.allocate(bill);
                c.result(c.sent.getFirst().commandId(), status, null); d.refresh();
                assertFalse(d.canRetryBill(bill.order().id()), status);
                assertFalse(d.canRetryCard(1), status);
                d.retryBill(bill.order().id()); d.retryCard(1); assertEquals(1, c.sent.size());
                String feedback = d.billActionMessage(bill.order().id());
                if ("DONE".equals(status)) assertTrue(feedback.contains("chu kỳ servo"));
                if ("UNKNOWN".equals(status)) assertTrue(feedback.contains("không xem là thành công"));
            }
        }
        Cloud c = new Cloud(); c.available(1); c.timeout = true;
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail bill = eligible(); d.allocate(bill);
            c.receipts.clear();
            c.row(1).put("last_return_cap_id", c.sent.getFirst().commandId().toString()); d.refresh();
            assertFalse(d.canRetryBill(bill.order().id())); assertFalse(d.canRetryCard(1));
            d.retryBill(bill.order().id()); d.retryCard(1); assertEquals(1, c.sent.size());
            assertTrue(d.canAllocate(bill));
        }
    }

    @Test void mappedStopFeedbackAndBillRetryKeepTheOriginalNullBillPayload() {
        Cloud c = new Cloud(); UUID bill = UUID.randomUUID(), cap = UUID.randomUUID();
        c.assign(1, bill, cap, false); c.result(cap, "DONE", null);
        CompletableFuture<JsonNode> response = new CompletableFuture<>(); c.nextSubmit = response;
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); d.stopCard(1); Request stop = c.sent.getFirst();
            assertNull(stop.billId()); assertFalse(d.canRetryBill(bill.toString()));
            response.completeExceptionally(new RuntimeException("private-server-body"));
            String failure = d.billActionMessage(bill.toString());
            assertTrue(failure.startsWith("Dừng thẻ 1:"));
            assertFalse(failure.contains("private-server-body"));
            d.refresh(); assertEquals(failure, d.billActionMessage(bill.toString()));
            assertTrue(d.canRetryBill(bill.toString())); d.retryBill(bill.toString());
            assertEquals(stop, c.sent.getLast()); assertEquals(2, c.sent.size());
            c.result(stop.commandId(), "DONE", null); d.refresh();
            assertFalse(d.canRetryBill(bill.toString())); assertFalse(d.canRetryCard(1));
            c.loggedIn = false; assertFalse(d.canRetryCard(1));
        }
    }

    @Test void businessCallReasonMatchesEligibilityAndLatestFailureSurvivesCapReceiptPolling() {
        Cloud c = new Cloud(); c.available(1);
        UUID id = UUID.randomUUID(); OrderDetail cooking = order(id, true, true, false, false);
        OrderDetail done = order(id, true, true, true, false);
        try (DockCoordinator d = coordinator(c)) {
            d.refresh();
            assertFalse(d.canCall(cooking)); assertTrue(d.callBlockReason(cooking).contains("bếp làm xong"));
            assertFalse(d.canCall(done)); assertTrue(d.callBlockReason(done).contains("chưa gắn thẻ"));
            d.allocate(cooking); UUID cap = c.sent.getFirst().commandId();
            c.assign(1, id, cap, false); c.result(cap, "DONE", null); d.refresh();
            assertTrue(d.canCall(done)); assertEquals("", d.callBlockReason(done));
            CompletableFuture<JsonNode> response = new CompletableFuture<>(); c.nextSubmit = response;
            d.call(done); response.completeExceptionally(new ApiException(503, "HTTP_503", "Máy chủ tạm ngừng.", true));
            String failure = d.billActionMessage(id.toString());
            assertTrue(failure.startsWith("Gọi thẻ 1:")); assertTrue(failure.contains("Máy chủ tạm ngừng."));
            d.refresh(); d.refresh(); assertEquals(failure, d.billActionMessage(id.toString()));
            assertTrue(d.canRetryBill(id.toString())); c.loggedIn = false;
            assertFalse(d.canRetryBill(id.toString())); assertFalse(d.canRetryCard(1));
            assertFalse(d.canCall(done)); assertFalse(d.callBlockReason(done).isBlank());
        }
    }

    @Test void finalReceiptWinsOverALateSubmitFailure() {
        Cloud c = new Cloud(); c.available(1);
        CompletableFuture<JsonNode> response = new CompletableFuture<>(); c.nextSubmit = response;
        try (DockCoordinator d = coordinator(c)) {
            d.refresh(); OrderDetail bill = eligible(); d.allocate(bill);
            c.result(c.sent.getFirst().commandId(), "UNKNOWN", "RESULT_TIMEOUT"); d.refresh();
            response.completeExceptionally(new RuntimeException("late-private-failure"));
            assertTrue(d.billActionMessage(bill.order().id()).contains("không xem là thành công"));
            assertFalse(d.billActionMessage(bill.order().id()).contains("mạng/API"));
            assertFalse(d.canRetryBill(bill.order().id())); assertEquals(1, c.sent.size());
        }
    }
}
