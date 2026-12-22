package vn.pos.serial;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import vn.pos.core.Domain.MenuItem;
import vn.pos.ui.Cart;
import vn.pos.ui.PaymentCoordinator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class SerialPortOwnershipTest {
    private static final String OPENED = "2026-11-11T01:00:00Z";
    private static final class Rig implements AutoCloseable, PaymentCoordinator.Speaker {
        long time = 1000;
        final SimulatedPorts ports = new SimulatedPorts();
        final List<SpeakerService.Event> events = new ArrayList<>();
        final List<SerialDisplay.Status> screens = new ArrayList<>();
        final List<Cart.Payment> payments = new ArrayList<>();
        final AtomicInteger nonces = new AtomicInteger();
        final UartDiscovery discovery = new UartDiscovery(ports, status -> {}, () -> String.format("%032x", nonces.incrementAndGet()));
        final SpeakerService speaker = new SpeakerService(discovery, this::receive, () -> time, false);
        final SerialDisplay display = new SerialDisplay(discovery, screens::add, () -> time, false);
        final Cart cart = new Cart();
        final PaymentCoordinator coordinator = new PaymentCoordinator(cart, this, payment -> {
            payments.add(payment); return new CompletableFuture<>();
        }, () -> true, Runnable::run, () -> {});
        Rig() { cart.add(new MenuItem("COM", "C", "Cơm", new BigDecimal("35000"), null, true)); }
        void receive(SpeakerService.Event event) { events.add(event); coordinator.onSpeaker(event); }
        void ticks(int count) {
            for (int i = 0; i < count; i++) { time += 15; discovery.step(time); speaker.step(); display.step(); }
        }
        SimulatedPorts.Device speaker(String port) { return ports.add(port, UartDiscovery.Role.SPEAKER, SimulatedPorts.SPEAKER_ID); }
        void bank(SimulatedPorts.Device device) {
            ticks(8);
            assertTrue(speaker.ready());
            coordinator.selectMethod(PaymentCoordinator.Method.CHUYEN_KHOAN); coordinator.startBankWait(); ticks(1);
            device.session = coordinator.sessionId(); device.openedAt = OPENED; device.sessionState = "WAITING";
            device.emit(device.frame("WAIT_READY").put("reply_to", device.last("OPEN_WAIT").path("message_id").asText())
                    .put("session_id", device.session).put("opened_at", OPENED).put("account_number", "000012345678"));
            ticks(2); assertEquals(PaymentCoordinator.State.WAITING, coordinator.state());
        }
        ObjectNode transfer(SimulatedPorts.Device device) {
            return device.frame("TRANSACTION").put("session_id", coordinator.sessionId()).put("transaction_id", "101")
                    .put("transaction_date", OPENED).put("account_number", "000012345678").put("amount_in", 35000).put("transfer_type", "in");
        }
        @Override public String command(String type, ObjectNode fields) { return speaker.command(type, fields); }
        @Override public void acknowledge(ObjectNode fields) { speaker.acknowledge(fields); }
        @Override public void forget(String id) { speaker.forget(id); }
        @Override public void setSessionActive(boolean active) { speaker.setSessionActive(active); }
        @Override public void close() { discovery.close(); speaker.close(); display.close(); }
    }

    @Test void rejectsUnsafeIdentityBeforeEitherBusinessProtocolOrSecretsCanReachThePort() {
        List<Function<String, String>> replies = List.of(
                n -> "POS_DEVICE 1 " + "f".repeat(32) + " ESP32_SPEAKER AABBCCDDEE01 2\n",
                n -> "POS_DEVICE 2 " + n + " ESP32_SPEAKER AABBCCDDEE01 2\n",
                n -> "POS_DEVICE 1 " + n + " ESP32_SPEAKER AABBCCDDEE01 1\n",
                n -> "POS_DEVICE 1 " + n + " STM32_TFT AABBCCDDEE01 1\n",
                n -> "POS_DEVICE 1 " + n + " ESP32_SPEAKER aabbccddee01 2\n",
                n -> "POS_DEVICE 1 " + n + " ESP32_SPEAKER AABBCCDDEE01 2 extra\n",
                n -> "POS_DEVICE  1 " + n + " ESP32_SPEAKER AABBCCDDEE01 2\n",
                n -> "X".repeat(128) + "POS_DEVICE 1 " + n + " ESP32_SPEAKER AABBCCDDEE01 2\n",
                n -> "POS_DEVICE 1 " + n + " ESP32_SPEAKER AABBCCDDEE01 2\r\n");
        for (Function<String, String> reply : replies) {
            try (Rig rig = new Rig()) {
                var device = rig.speaker("PORT-X"); device.identityReply = reply;
                rig.ticks(190);
                assertFalse(rig.speaker.ready());
                assertThrows(IllegalStateException.class, () -> rig.speaker.command("CONFIG_WIFI",
                        SpeakerProtocol.fields().put("ssid", "fixture").put("password", "NEVER-LEAK").put("save", true)));
                assertTrue(device.business.isEmpty()); assertEquals(0, device.owners);
                assertEquals(device.queries.size(), device.queries.stream().distinct().count(), "Each retry uses a new nonce");
                assertNull(rig.discovery.take(UartDiscovery.Role.SPEAKER));
                assertNull(rig.discovery.take(UartDiscovery.Role.TFT));
            }
        }
    }

    @Test void fragmentedNoisyBootThenValidIdentityPreservesFollowingStatusBytes() {
        try (Rig rig = new Rig()) {
            var device = rig.speaker("USB-B");
            device.identityReply = nonce -> "boot chatter\n" + "x".repeat(140) + "\nPOS_DEVICE 1 " + nonce
                    + " ESP32_SPEAKER " + device.id + " 2\n" + new String(SpeakerProtocol.encode(device.status()), java.nio.charset.StandardCharsets.UTF_8);
            rig.ticks(20);
            assertTrue(rig.speaker.ready()); assertEquals(device.id, rig.speaker.deviceId());
            assertTrue(device.count("HELLO") > 0); assertEquals(1, device.opens);
            assertTrue(rig.events.stream().anyMatch(e -> e instanceof SpeakerService.Frame));
        }
    }

    @Test void bothConsumersRouteOnlyTheirVerifiedProtocolAndNeverDoubleOwnAHandle() {
        try (Rig rig = new Rig()) {
            var tft = rig.ports.add("USB-C", UartDiscovery.Role.TFT, SimulatedPorts.TFT_ID);
            var speaker = rig.speaker("USB-A");
            rig.ports.enumeration = List.of("USB-C", "usb-c", "USB-A", "USB-A");
            rig.display.submit(BillProjection.from(rig.cart)); rig.ticks(30);
            assertTrue(rig.speaker.ready()); assertEquals("USB-A", rig.speaker.port());
            assertTrue(rig.screens.stream().anyMatch(s -> s.state() == SerialDisplay.State.ACKNOWLEDGED
                    && s.deviceId().equals(tft.id) && s.port().equals("USB-C")));
            assertEquals(1, tft.opens); assertEquals(1, speaker.opens);
            assertEquals(1, tft.maxOwners); assertEquals(1, speaker.maxOwners);
            assertNull(rig.discovery.take(UartDiscovery.Role.TFT)); assertNull(rig.discovery.take(UartDiscovery.Role.SPEAKER));
            rig.speaker.command("CONFIG_WIFI", SpeakerProtocol.fields().put("ssid", "fixture").put("password", "speaker-only-secret").put("save", true));
            rig.ticks(3);
            assertEquals(1, speaker.count("CONFIG_WIFI"));
            for (byte[] bytes : tft.business)
                assertFalse(new String(bytes, java.nio.charset.StandardCharsets.UTF_8).contains("speaker-only-secret"));
            int speakerProbes = speaker.queries.size(), tftProbes = tft.queries.size();
            rig.discovery.rescan(); rig.ticks(300);
            assertEquals(speakerProbes, speaker.queries.size()); assertEquals(tftProbes, tft.queries.size());
            assertEquals(1, tft.opens); assertEquals(1, speaker.opens);
        }
    }

    @Test void ambiguousSpeakersNeverGetHelloOrConfigurationWhileTftStillWorks() {
        try (Rig rig = new Rig()) {
            var a = rig.speaker("A");
            var b = rig.ports.add("B", UartDiscovery.Role.SPEAKER, "AABBCCDDEE02");
            rig.ports.add("C", UartDiscovery.Role.TFT, SimulatedPorts.TFT_ID);
            rig.ticks(30);
            assertFalse(rig.speaker.ready()); assertTrue(a.business.isEmpty()); assertTrue(b.business.isEmpty());
            assertTrue(rig.screens.stream().anyMatch(s -> s.state() == SerialDisplay.State.ACKNOWLEDGED));
            rig.ports.devices.remove("B"); rig.discovery.rescan(); rig.ticks(30);
            assertTrue(rig.speaker.ready()); assertEquals(a.id, rig.speaker.deviceId()); assertTrue(b.business.isEmpty());
        }
    }

    @Test void activePaymentFollowsSameUidToNewPortAndStillRequiresSameSessionSyncBeforePaying() {
        try (Rig rig = new Rig()) {
            var device = rig.speaker("OLD"); rig.bank(device);
            String session = rig.coordinator.sessionId();
            device.unplug(); rig.ports.devices.remove("OLD"); rig.ticks(2);
            var wrong = rig.ports.add("OLD", UartDiscovery.Role.SPEAKER, "AABBCCDDEE99");
            rig.discovery.rescan(); rig.ticks(30);
            assertFalse(rig.speaker.ready()); assertTrue(wrong.business.isEmpty());
            assertEquals(session, rig.coordinator.sessionId()); assertTrue(rig.coordinator.blocksLeaving());
            assertTrue(rig.payments.isEmpty());
            rig.ports.devices.put("NEW", device); rig.discovery.rescan(); rig.ticks(40);
            assertEquals("NEW", rig.speaker.port()); assertEquals(session, rig.coordinator.sessionId());
            assertTrue(rig.coordinator.blocksLeaving()); assertTrue(wrong.business.isEmpty());
            assertEquals(1, device.count("OPEN_WAIT"), "A new COM must not create a new payment session");
            assertEquals(1, device.count("SYNC_WAIT"));
            device.emit(rig.transfer(device)); rig.ticks(2);
            assertTrue(rig.payments.isEmpty(), "Identity and same boot alone do not complete SYNC");
            device.emit(device.frame("RESULT").put("reply_to", device.last("SYNC_WAIT").path("message_id").asText())
                    .put("ok", true).put("code", "SYNCED")); rig.ticks(2);
            assertEquals(1, rig.payments.size());
            assertEquals(PaymentCoordinator.State.RESERVED, rig.coordinator.state());
            assertEquals("RESERVED", device.last("EVENT_ACK").path("result").asText());
            assertTrue(wrong.business.isEmpty()); assertEquals(1, device.maxOwners);
        }
    }

    @Test void openingAndClosingAutomaticallyReplayTheFrozenCommandAfterTimeout() {
        try (Rig rig = new Rig()) {
            var device = rig.speaker("USB");
            rig.ticks(8);
            rig.coordinator.selectMethod(PaymentCoordinator.Method.CHUYEN_KHOAN);
            rig.coordinator.startBankWait();
            rig.ticks(1);
            ObjectNode opened = device.last("OPEN_WAIT");
            rig.ticks(1680);
            assertTrue(rig.events.stream().anyMatch(e -> e instanceof SpeakerService.Timeout timeout && timeout.type().equals("OPEN_WAIT")));
            assertTrue(device.count("OPEN_WAIT") > 4);
            assertEquals(opened, device.last("OPEN_WAIT"));
            device.session = rig.coordinator.sessionId(); device.openedAt = OPENED; device.sessionState = "WAITING";
            device.emit(device.frame("WAIT_READY").put("reply_to", opened.path("message_id").asText())
                    .put("session_id", device.session).put("opened_at", OPENED).put("account_number", "000012345678"));
            rig.ticks(2);

            rig.coordinator.closeWait("CHANGE_METHOD"); rig.ticks(1);
            ObjectNode close = device.last("CLOSE_WAIT");
            ObjectNode receipt = device.frame("WAIT_CLOSED").put("reply_to", close.path("message_id").asText())
                    .put("session_id", device.session).put("closed_at", Instant.parse(OPENED).plusSeconds(1).toString())
                    .put("received_state", "NONE");
            device.unplug(); rig.ports.devices.remove("USB"); rig.ticks(2);
            device.session = null; device.openedAt = null; device.sessionState = "IDLE";
            rig.ports.devices.put("USB-NEW", device); rig.discovery.rescan(); rig.ticks(1680);
            assertTrue(rig.events.stream().anyMatch(e -> e instanceof SpeakerService.Timeout timeout && timeout.type().equals("CLOSE_WAIT")));
            assertTrue(device.count("CLOSE_WAIT") > 4);
            assertEquals(close, device.last("CLOSE_WAIT"));
            assertFalse(rig.cart.isEditable(), "IDLE alone is not a close receipt");
            assertEquals(0, device.count("SYNC_WAIT"), "A closed remote session cannot provide readback");
            device.emit(receipt); rig.ticks(2);
            assertEquals(PaymentCoordinator.Method.TIEN_MAT, rig.coordinator.method());
            assertTrue(rig.cart.isEditable());
            assertFalse(rig.cart.isEmpty());
            assertTrue(rig.payments.isEmpty());
            long count = device.count("CLOSE_WAIT");
            rig.ticks(1200);
            assertEquals(count, device.count("CLOSE_WAIT"), "Stop replay once the close is confirmed");
        }
    }

    @Test void samePhysicalUidWithNewBootRemainsFailClosedAndReceivesNoQueuedPaymentOrAck() {
        try (Rig rig = new Rig()) {
            var device = rig.speaker("OLD"); rig.bank(device);
            rig.coordinator.closeWait("CANCEL"); rig.ticks(1);
            long closeCount = device.count("CLOSE_WAIT"), ackCount = device.count("EVENT_ACK");
            device.unplug(); rig.ports.devices.remove("OLD"); rig.ticks(2);
            device.boot = UUID.randomUUID().toString(); rig.ports.devices.put("NEW", device);
            rig.discovery.rescan(); rig.ticks(300);
            assertEquals("NEW", rig.speaker.port()); assertEquals(PaymentCoordinator.State.LOST, rig.coordinator.state());
            device.emit(rig.transfer(device)); rig.ticks(2);
            assertTrue(rig.payments.isEmpty()); assertTrue(rig.coordinator.blocksLeaving());
            assertEquals(closeCount, device.count("CLOSE_WAIT")); assertEquals(ackCount, device.count("EVENT_ACK"));
        }
    }

    @Test void queuedProvisioningCannotLeakToReplacementUidEvenOutsidePayment() {
        try (Rig rig = new Rig()) {
            var first = rig.speaker("USB"); first.autoConfiguration = false; rig.ticks(8);
            rig.speaker.command("CONFIG_SEPAY", SpeakerProtocol.fields().put("token", "PRIVATE-FIXTURE")
                    .put("account_number", "000012345678").put("save", true)); rig.ticks(1);
            assertEquals(1, first.count("CONFIG_SEPAY"));
            first.unplug(); rig.ports.devices.remove("USB"); rig.ticks(2);
            var replacement = rig.ports.add("USB", UartDiscovery.Role.SPEAKER, "AABBCCDDEE09");
            rig.discovery.rescan(); rig.ticks(300);
            assertEquals(replacement.id, rig.speaker.deviceId()); assertTrue(rig.speaker.ready());
            assertEquals(0, replacement.count("CONFIG_SEPAY"));
            for (byte[] bytes : replacement.business)
                assertFalse(new String(bytes, java.nio.charset.StandardCharsets.UTF_8).contains("PRIVATE-FIXTURE"));
            assertTrue(rig.events.stream().anyMatch(e -> e instanceof SpeakerService.Timeout timeout && timeout.type().equals("CONFIG_SEPAY")));
        }
    }

    @Test void cancelClosesProbeImmediatelyAndBusyOrNoisyPortsDoNotStarveOtherRoles() {
        try (Rig rig = new Rig()) {
            var silent = rig.speaker("SILENT"); silent.identityReply = nonce -> null;
            rig.ticks(1); assertEquals(1, silent.owners);
            rig.discovery.close(); assertEquals(0, silent.owners);
            rig.ticks(10); assertTrue(silent.business.isEmpty());
        }
        try (Rig rig = new Rig()) {
            var busy = rig.speaker("BUSY"); busy.busy = true;
            var noisy = rig.speaker("NOISY"); noisy.identityReply = nonce -> null; noisy.noisy = true;
            var valid = rig.ports.add("TFT", UartDiscovery.Role.TFT, SimulatedPorts.TFT_ID);
            rig.ticks(220);
            assertTrue(busy.business.isEmpty()); assertTrue(noisy.business.isEmpty()); assertEquals(0, noisy.owners);
            assertTrue(rig.screens.stream().anyMatch(s -> s.state() == SerialDisplay.State.ACKNOWLEDGED && s.deviceId().equals(valid.id)));
        }
    }

    @Test void uiStatusPinRescanAndCloseDoNotWaitForABlockedNativeOpen() throws Exception {
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var open = new java.util.concurrent.atomic.AtomicBoolean();
        var writes = new AtomicInteger();
        UartDiscovery.Backend backend = new UartDiscovery.Backend() {
            @Override public List<String> ports() { return List.of("SIM-BLOCKED"); }
            @Override public SpeakerService.Transport create(String port) {
                return new SpeakerService.Transport() {
                    @Override public void open() {
                        entered.countDown();
                        boolean released = false;
                        while (!released) {
                            try { release.await(); released = true; } catch (InterruptedException ignored) { }
                        }
                        open.set(true);
                    }
                    @Override public boolean isOpen() { return open.get(); }
                    @Override public int read(byte[] bytes) { return 0; }
                    @Override public void write(byte[] bytes) { writes.incrementAndGet(); }
                    @Override public void close() { open.set(false); }
                };
            }
        };
        UartDiscovery discovery = new UartDiscovery(backend, status -> {});
        try {
            discovery.start();
            assertTrue(entered.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(1), () -> {
                assertNotNull(discovery.status(UartDiscovery.Role.SPEAKER));
                discovery.pin(UartDiscovery.Role.SPEAKER, SimulatedPorts.SPEAKER_ID);
                discovery.rescan();
                discovery.close();
            });
        } finally {
            discovery.close(); release.countDown();
            assertTrue(discovery.awaitClosed(2000));
        }
        assertFalse(open.get()); assertEquals(0, writes.get());
    }
}
