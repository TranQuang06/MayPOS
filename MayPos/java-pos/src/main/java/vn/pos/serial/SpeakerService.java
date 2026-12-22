package vn.pos.serial;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.Consumer;

/** Single UART owner. Test transports exercise the same decoder, retry and heartbeat code as a real port. */
public final class SpeakerService implements AutoCloseable {
    public interface Transport extends AutoCloseable {
        void open() throws IOException;
        boolean isOpen();
        /** Nonblocking read; return 0 when no bytes are available. */
        int read(byte[] buffer) throws IOException;
        /** Must write the complete frame or throw. */
        void write(byte[] frame) throws IOException;
        @Override void close();
    }
    public sealed interface Event permits Frame, Link, Fault, Timeout { }
    public record Frame(ObjectNode value) implements Event { }
    public record Link(boolean available, String detail) implements Event { }
    public record Fault(String detail) implements Event { }
    public record Timeout(String messageId, String type) implements Event { }
    private static final long RETRY_MS = 3000, RECOVERY_RETRY_MS = 15_000, UNAVAILABLE_MS = 10_000;
    private static final int MAX_PENDING = 32;
    private static final java.util.Set<String> SESSION_STATES = java.util.Set.of("IDLE", "OPENING", "WAITING", "INSUFFICIENT", "RESERVED", "CLOSING", "LOST");
    private final String bootId = UUID.randomUUID().toString();
    private final UartDiscovery discovery;
    private final Consumer<Event> listener;
    private final ArrayBlockingQueue<Runnable> requests = new ArrayBlockingQueue<>(128);
    private final Map<String, Pending> pending = new LinkedHashMap<>();
    private final Thread worker;
    private final SpeakerProtocol.Decoder decoder;
    private final java.util.function.LongSupplier clock;
    private final byte[] input = new byte[512];
    private volatile boolean running = true, sessionActive;
    private volatile String selectedPort = "", deviceId = "";
    private volatile boolean ready;
    private UartDiscovery.Lease lease;
    private Transport transport;
    private long heartbeatAt, lastStatus;
    private boolean announced, changedBoot;
    private String peerBoot;
    private static final class Pending {
        final String id, type;
        final byte[] bytes;
        int sends;
        long sentAt;
        boolean timedOut;
        Pending(String id, String type, byte[] bytes) { this.id = id; this.type = type; this.bytes = bytes; }
        boolean durable() { return type.equals("OPEN_WAIT") || type.equals("CLOSE_WAIT"); }
        void erase() { Arrays.fill(bytes, (byte) 0); }
    }
    public SpeakerService(UartDiscovery discovery, Consumer<Event> listener) {
        this(discovery, listener, () -> System.nanoTime() / 1_000_000, true);
    }
    SpeakerService(UartDiscovery discovery, Consumer<Event> listener, java.util.function.LongSupplier clock, boolean threaded) {
        this.discovery = Objects.requireNonNull(discovery); this.listener = Objects.requireNonNull(listener);
        this.clock = Objects.requireNonNull(clock);
        decoder = new SpeakerProtocol.Decoder(this::received, () -> emit(new Fault("Frame UART loa không hợp lệ; cần đối chiếu phiên.")));
        worker = threaded ? new Thread(this::run, "maypos-speaker-uart") : null;
        if (worker != null) { worker.setDaemon(true); worker.start(); }
    }
    public String port() { return selectedPort; }
    public String deviceId() { return deviceId; }
    public boolean ready() { return ready; }
    public void setSessionActive(boolean active) {
        if (active && deviceId.isEmpty()) throw new IllegalStateException("Chưa nhận diện ESP32.");
        discovery.pin(UartDiscovery.Role.SPEAKER, active ? deviceId : null);
        sessionActive = active;
    }
    public String command(String type, ObjectNode fields) {
        String target = deviceId;
        if (target.isEmpty()) throw new IllegalStateException("Chưa nhận diện ESP32 loa.");
        if ((type.equals("CONFIG_WIFI") || type.equals("CONFIG_SEPAY")) && !ready)
            throw new IllegalStateException("Chờ ESP32 đúng UID phản hồi STATUS trước khi gửi cấu hình.");
        if (sessionActive && (type.equals("CONFIG_WIFI") || type.equals("CONFIG_SEPAY")))
            throw new IllegalStateException("Không đổi cấu hình khi phiên chuyển khoản đang hoạt động.");
        ObjectNode frame = SpeakerProtocol.frame(type, bootId);
        frame.setAll(fields);
        String id = SpeakerProtocol.text(frame, "message_id");
        byte[] bytes = SpeakerProtocol.encode(frame);
        try { enqueue(() -> {
            if (!target.equals(deviceId)) { Arrays.fill(bytes, (byte) 0); emit(new Timeout(id, type)); return; }
            Pending command = new Pending(id, type, bytes);
            // Keep space for the one active payment's OPEN/CLOSE even when diagnostics fill the queue.
            if (!command.durable() && pending.size() >= MAX_PENDING) { command.erase(); emit(new Timeout(id, type)); return; }
            pending.put(id, command);
        }); } catch (RuntimeException failure) { Arrays.fill(bytes, (byte) 0); throw failure; }
        return id;
    }
    public void acknowledge(ObjectNode fields) {
        String target = deviceId;
        ObjectNode frame = SpeakerProtocol.frame("EVENT_ACK", bootId); frame.setAll(fields);
        byte[] bytes = SpeakerProtocol.encode(frame);
        try { enqueue(() -> { try { if (transport != null && announced && !changedBoot && target.equals(deviceId)) transport.write(bytes); } catch (IOException failure) { disconnect("Lỗi ghi UART loa."); }
            finally { Arrays.fill(bytes, (byte) 0); } }); }
        catch (IllegalStateException unavailable) { Arrays.fill(bytes, (byte) 0); throw unavailable; }
    }
    public void forget(String messageId) {
        if (messageId == null) return;
        // Failure to prune a retry cannot invalidate a reservation or cloud success.
        try { enqueue(() -> { Pending command = pending.remove(messageId); if (command != null) command.erase(); }); }
        catch (IllegalStateException unavailable) { /* Bounded queue fault already requests session readback. */ }
    }
    private void enqueue(Runnable action) {
        if (!running) throw new IllegalStateException("UART loa đã đóng.");
        if (!requests.offer(action)) { emit(new Fault("Hàng đợi UART loa đầy; cần đối chiếu phiên.")); throw new IllegalStateException("Hàng đợi UART loa đầy."); }
    }
    private long now() { return clock.getAsLong(); }
    private void run() {
        try {
            while (running) {
                step();
                try { Thread.sleep(15); } catch (InterruptedException ignored) { if (!running) break; }
            }
        } finally {
            if (lease != null) lease.close();
            pending.values().forEach(Pending::erase); pending.clear(); requests.clear();
        }
    }
    void step() {
        try {
            for (int i = 0; i < 128; i++) { Runnable request = requests.poll(); if (request == null) break; request.run(); }
            tick(input);
        } catch (IOException | RuntimeException | LinkageError failure) { disconnect("Không kết nối được UART loa."); }
    }
    private void tick(byte[] input) throws IOException {
        long time = now();
        if (transport == null) {
            lease = discovery.take(UartDiscovery.Role.SPEAKER);
            if (lease == null) return;
            String nextId = lease.identity().deviceId();
            if (!deviceId.isEmpty() && !deviceId.equals(nextId)) {
                for (Pending command : pending.values()) { command.erase(); emit(new Timeout(command.id, command.type)); }
                pending.clear(); peerBoot = null; changedBoot = false;
            }
            deviceId = nextId; selectedPort = lease.port(); transport = lease.transport();
            decoder.reset(); lastStatus = time; heartbeatAt = time;
            transport.write(SpeakerProtocol.encode(SpeakerProtocol.frame("HELLO", bootId)));
        }
        if (!transport.isOpen()) throw new IOException();
        // Bounded read work prevents a noisy UART starving retry/disposal.
        for (int i = 0; i < 8; i++) { int count = transport.read(input); if (count < 0) throw new IOException(); if (count == 0) break; decoder.feed(input, count); }
        if (time - lastStatus >= UNAVAILABLE_MS) { disconnect("Không có STATUS hợp lệ trong 10 giây."); return; }
        if (time >= heartbeatAt) {
            transport.write(SpeakerProtocol.encode(SpeakerProtocol.frame("STATUS", bootId))); heartbeatAt = time + RETRY_MS;
        }
        if (!announced || (sessionActive && changedBoot)) return;
        var iterator = pending.values().iterator();
        while (iterator.hasNext()) {
            Pending command = iterator.next();
            long elapsed = time - command.sentAt;
            if (command.sends > 0 && elapsed < RETRY_MS) continue;
            if (command.sends == 4) {
                if (!command.timedOut) { command.timedOut = true; emit(new Timeout(command.id, command.type)); }
                if (!command.durable()) { command.erase(); iterator.remove(); continue; }
                // Firmware replays the receipt for the same ID and bytes, including a close that already reached IDLE.
                if (elapsed < RECOVERY_RETRY_MS) continue;
            }
            transport.write(command.bytes); command.sentAt = time;
            if (command.sends < 4) command.sends++;
        }
    }
    private void received(ObjectNode frame) {
        String type = SpeakerProtocol.text(frame, "type");
        if (type.equals("STATUS")) {
            if (!frame.path("wifi").isBoolean() || !frame.path("api_ready").isBoolean() || !frame.path("audio_ready").isBoolean()
                    || !SESSION_STATES.contains(frame.path("session_state").asText())) { emit(new Fault("STATUS loa không hợp lệ.")); return; }
            String nextBoot = SpeakerProtocol.text(frame, "boot_id");
            if (peerBoot != null && !peerBoot.equals(nextBoot) && sessionActive) changedBoot = true;
            if (!sessionActive) changedBoot = false;
            peerBoot = nextBoot; lastStatus = now();
            if (!announced) { announced = true; ready = !changedBoot; emit(new Link(true, "UART loa " + selectedPort + " · UID " + deviceId + " đã phản hồi.")); }
        }
        String reply = SpeakerProtocol.nullableText(frame, "reply_to");
        Pending command = reply == null ? null : pending.get(reply);
        if (command != null) {
            boolean pendingResult = type.equals("RESULT") && frame.path("ok").asBoolean(false) && frame.path("code").asText().equals("PENDING");
            boolean rejected = type.equals("ERROR") || (type.equals("RESULT") && !frame.path("ok").asBoolean(false));
            boolean finalWait = (type.equals("WAIT_READY") && command.type.equals("OPEN_WAIT"))
                    || (type.equals("WAIT_CLOSED") && command.type.equals("CLOSE_WAIT"));
            if (command.durable() && (rejected || finalWait)) {
                // Keep replay available until the coordinator consumes the result (the UI queue can overflow).
                command.sends = 4; command.timedOut = true; command.sentAt = now();
            }
            if (!command.durable() && (rejected || (type.equals("RESULT") && !pendingResult))) {
                pending.remove(reply); command.erase();
            }
        }
        emit(new Frame(frame));
    }
    private void disconnect(String detail) {
        if (lease != null) { lease.close(); lease = null; }
        transport = null; ready = false;
        decoder.reset(); announced = false;
        emit(new Link(false, detail));
    }
    private void emit(Event event) { listener.accept(event); }
    @Override public void close() {
        running = false;
        if (worker != null) worker.interrupt();
        else {
            if (lease != null) lease.close();
            pending.values().forEach(Pending::erase); pending.clear(); requests.clear();
        }
    }
    public boolean awaitClosed(long milliseconds) throws InterruptedException {
        if (worker == null) return true;
        worker.join(milliseconds); return !worker.isAlive();
    }

}
