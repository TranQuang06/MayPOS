package vn.pos.serial;

import com.fazecast.jSerialComm.SerialPort;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The only native port enumerator/opener. A verified open handle is handed to exactly one consumer. */
public final class UartDiscovery implements AutoCloseable {
    public enum Role {
        SPEAKER("ESP32_SPEAKER", 12, 2), TFT("STM32_TFT", 24, 1);
        final String type; final int idLength, wire;
        Role(String type, int idLength, int wire) { this.type = type; this.idLength = idLength; this.wire = wire; }
    }
    public interface Backend {
        List<String> ports();
        SpeakerService.Transport create(String port);
    }
    public record Identity(Role role, String deviceId) { }
    public record Status(Role role, String state, String port, String deviceId, String detail) {
        public String text() {
            return (role == Role.SPEAKER ? "ESP32 loa" : "STM32 TFT") + " · " + state
                    + (port.isEmpty() ? "" : " · " + port) + (deviceId.isEmpty() ? "" : " · UID " + deviceId)
                    + (detail.isEmpty() ? "" : " · " + detail);
        }
    }
    public final class Lease implements AutoCloseable {
        private final String port;
        private final Identity identity;
        private final SpeakerService.Transport transport;
        private boolean taken, closed;
        private Lease(String port, Identity identity, SpeakerService.Transport transport) {
            this.port = port; this.identity = identity; this.transport = transport;
        }
        public String port() { return port; }
        public Identity identity() { return identity; }
        public SpeakerService.Transport transport() { return transport; }
        @Override public void close() {
            synchronized (UartDiscovery.this) {
                if (closed) return;
                closed = true; transport.close(); leases.remove(identity.role(), this);
                publish(identity.role(), "mất kết nối; đang tìm lại", port, identity.deviceId(), "");
                nextRound = 0;
            }
        }
    }
    private final Backend backend;
    private final Consumer<Status> listener;
    private final Supplier<String> nonces;
    private final EnumMap<Role, Lease> leases = new EnumMap<>(Role.class);
    // UI reads and pin/rescan requests must never wait for native I/O under the worker monitor.
    private final java.util.concurrent.ConcurrentMap<Role, Status> statuses = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<Role, String> pins = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicBoolean rescanRequested = new java.util.concurrent.atomic.AtomicBoolean();
    private final ArrayList<Lease> candidates = new ArrayList<>();
    private final byte[] input = new byte[1], line = new byte[127];
    private List<String> round;
    private int index, used, readBudget;
    private boolean dropping;
    private String probingPort, nonce;
    private volatile SpeakerService.Transport probing;
    private long deadline, queryAt, nextRound;
    private volatile boolean running;
    private volatile boolean closed;
    private volatile Thread worker;

    public UartDiscovery(Consumer<Status> listener) { this(nativeBackend(), listener); }
    public UartDiscovery(Backend backend, Consumer<Status> listener) {
        this(backend, listener, () -> UUID.randomUUID().toString().replace("-", ""));
    }
    UartDiscovery(Backend backend, Consumer<Status> listener, Supplier<String> nonces) {
        this.backend = Objects.requireNonNull(backend); this.listener = Objects.requireNonNull(listener);
        this.nonces = Objects.requireNonNull(nonces);
        for (Role role : Role.values()) statuses.put(role, new Status(role, "đang tìm thiết bị", "", "", ""));
    }
    public Status status(Role role) { return statuses.get(role); }
    public synchronized Lease take(Role role) {
        if (closed) return null;
        Lease lease = leases.get(role);
        if (lease == null || lease.taken || lease.closed) return null;
        String pinned = pins.get(role);
        if (pinned != null && !pinned.equals(lease.identity.deviceId())) { lease.close(); return null; }
        lease.taken = true; return lease;
    }
    /** Pinning never resets or probes a connected device, including during an unresolved payment. */
    public void pin(Role role, String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) pins.remove(role); else pins.put(role, deviceId);
    }
    public void rescan() { rescanRequested.set(true); }
    public synchronized void start() {
        if (closed) throw new IllegalStateException("Discovery closed");
        if (worker != null) return;
        running = true;
        worker = new Thread(() -> {
            try {
                while (running) {
                    step(System.nanoTime() / 1_000_000);
                    try { Thread.sleep(15); } catch (InterruptedException ignored) { if (!running) break; }
                }
            } finally { cleanupUnowned(); }
        }, "maypos-uart-discovery");
        worker.setDaemon(true); worker.start();
    }
    /** Bounded background I/O tick; tests drive it without threads or native ports. */
    synchronized void step(long time) {
        if (closed) return;
        if (rescanRequested.getAndSet(false)) nextRound = 0;
        try {
            if (round == null) {
                if (time < nextRound || leases.size() == Role.values().length) return;
                Set<String> seen = new HashSet<>();
                round = backend.ports().stream().filter(Objects::nonNull)
                        .filter(p -> seen.add(p.toUpperCase(java.util.Locale.ROOT)))
                        .filter(p -> leases.values().stream().noneMatch(l -> l.port.equalsIgnoreCase(p)))
                        .limit(32).toList();
                index = 0;
            }
            if (probing == null && index < round.size()) {
                probingPort = round.get(index++); used = 0; dropping = false; readBudget = 0;
                probing = backend.create(probingPort); probing.open(); deadline = time + 2400; queryAt = time;
            }
            if (closed) { discardProbe(); return; }
            if (probing != null) {
                if (!probing.isOpen()) throw new IOException();
                if (time >= deadline || readBudget >= 16_384) { discardProbe(); }
                else {
                    if (time >= queryAt) {
                        nonce = nonces.get();
                        if (!nonce.matches("[0-9a-f]{32}")) throw new IllegalArgumentException("Invalid discovery nonce");
                        probing.write(("\nPOS_IDENTIFY " + nonce + "\n").getBytes(StandardCharsets.US_ASCII));
                        queryAt = time + 600;
                    }
                    // Leave bytes after the identity LF unread for the business decoder.
                    for (int reads = 0; reads < 128 && probing != null; reads++) {
                        int count = probing.read(input);
                        if (count < 0) throw new IOException();
                        if (count == 0) break;
                        readBudget += count;
                        for (int i = 0; i < count && probing != null; i++) accept(input[i]);
                    }
                }
            }
            if (probing == null && index >= round.size()) finishRound(time);
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            discardProbe();
            if (round == null) nextRound = time + 2000;
            else if (index >= round.size()) finishRound(time);
        }
    }
    private void accept(byte value) {
        if (value == '\n') {
            Identity identity = dropping ? null : parse(new String(line, 0, used, StandardCharsets.US_ASCII), nonce);
            used = 0; dropping = false;
            if (identity != null) {
                candidates.add(new Lease(probingPort, identity, probing)); probing = null;
            }
        } else if (value < 0x20 || value > 0x7e || used == line.length) dropping = true;
        else if (!dropping) line[used++] = value;
    }
    static Identity parse(String line, String nonce) {
        String[] fields = line.split(" ", -1);
        if (fields.length != 6 || !fields[0].equals("POS_DEVICE") || !fields[1].equals("1") || !fields[2].equals(nonce)) return null;
        for (Role role : Role.values())
            if (fields[3].equals(role.type) && fields[4].matches("[0-9A-F]{" + role.idLength + "}")
                    && fields[5].equals(Integer.toString(role.wire))) return new Identity(role, fields[4]);
        return null;
    }
    private void finishRound(long time) {
        for (Role role : Role.values()) {
            String pinned = pins.get(role);
            List<Lease> matches = candidates.stream().filter(l -> l.identity.role() == role)
                    .filter(l -> pinned == null || pinned.equals(l.identity.deviceId())).toList();
            if (leases.containsKey(role)) continue;
            if (matches.size() == 1) {
                Lease lease = matches.getFirst(); leases.put(role, lease);
                publish(role, "đã nhận diện", lease.port, lease.identity.deviceId(), "");
            } else publish(role, matches.size() > 1 ? "nhiều thiết bị; chưa chọn" : "chưa nhận diện / mất kết nối", "", "",
                    pinned != null ? "chỉ nối lại đúng UID " + pinned : "kiểm tra firmware, USB–UART hoặc cổng đang bận");
        }
        for (Lease lease : candidates) if (leases.get(lease.identity.role()) != lease) lease.transport.close();
        candidates.clear(); round = null; nextRound = time + 2000;
    }
    private void publish(Role role, String state, String port, String id, String detail) {
        Status next = new Status(role, state, port, id, detail);
        if (!next.equals(statuses.put(role, next))) listener.accept(next);
    }
    private void discardProbe() { if (probing != null) { probing.close(); probing = null; } }
    private void discardCandidates() { for (Lease lease : candidates) lease.transport.close(); candidates.clear(); }
    private synchronized void cleanupUnowned() {
        discardProbe(); discardCandidates();
        // Consumers own taken leases and close them in their finally blocks.
        for (Lease lease : List.copyOf(leases.values())) if (!lease.taken) lease.close();
    }
    @Override public void close() {
        closed = true; running = false;
        Thread thread = worker;
        if (thread != null) thread.interrupt();
        else cleanupUnowned();
    }
    public boolean awaitClosed(long milliseconds) throws InterruptedException {
        Thread thread = worker; if (thread == null) return true;
        thread.join(milliseconds); return !thread.isAlive();
    }
    private static Backend nativeBackend() {
        return new Backend() {
            @Override public List<String> ports() { return Arrays.stream(SerialPort.getCommPorts()).map(SerialPort::getSystemPortName).toList(); }
            @Override public SpeakerService.Transport create(String name) {
                return new SpeakerService.Transport() {
                    private final SerialPort port = SerialPort.getCommPort(name);
                    @Override public void open() throws IOException {
                        port.clearDTR(); port.clearRTS();
                        port.setComPortParameters(115200, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
                        port.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);
                        port.setComPortTimeouts(SerialPort.TIMEOUT_WRITE_BLOCKING, 0, 500);
                        if (!port.openPort() || !port.setComPortParameters(115200, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY)
                                || !port.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED)
                                || !port.setComPortTimeouts(SerialPort.TIMEOUT_WRITE_BLOCKING, 0, 500)) {
                            port.closePort(); throw new IOException();
                        }
                    }
                    @Override public boolean isOpen() { return port.isOpen(); }
                    @Override public int read(byte[] buffer) throws IOException {
                        int available = port.bytesAvailable(); if (available < 0) throw new IOException();
                        return available == 0 ? 0 : port.readBytes(buffer, Math.min(buffer.length, available));
                    }
                    @Override public void write(byte[] bytes) throws IOException {
                        if (port.writeBytes(bytes, bytes.length) != bytes.length) throw new IOException();
                    }
                    @Override public void close() { port.closePort(); }
                };
            }
        };
    }
}
