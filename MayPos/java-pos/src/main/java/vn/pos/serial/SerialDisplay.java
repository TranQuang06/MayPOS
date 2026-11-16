package vn.pos.serial;

import java.io.IOException;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** One background owner for COM I/O, one in-flight SCREEN, and one latest snapshot. */
public final class SerialDisplay implements AutoCloseable {
    public enum State { CONNECTING, WAITING_ACK, ACKNOWLEDGED, TIMEOUT, NACK, DISCONNECTED, CLOSED }
    public record Status(State state, String port, String deviceId, long sequence, String detail, BillProjection.Screen screen) {
        public String text() {
            String message = switch (state) {
                case CONNECTING -> "đang kết nối";
                case WAITING_ACK -> "cổng mở · chờ ACK";
                case ACKNOWLEDGED -> "đã ACK SPI (không xác nhận ảnh)";
                case TIMEOUT -> "quá hạn ACK · chưa xác nhận";
                case NACK -> "firmware từ chối";
                case DISCONNECTED -> "mất kết nối";
                case CLOSED -> "đã đóng";
            };
            return "TFT " + port + (deviceId.isEmpty() ? "" : " · UID " + deviceId) + ": " + message + (detail.isEmpty() ? "" : " · " + detail);
        }
    }
    private static final long ACK_MS = 1500, HEARTBEAT_MS = 2000, PAGE_MS = 4000;
    private final UartDiscovery discovery;
    private String portName = "", deviceId = "";
    private final Consumer<Status> listener;
    private final AtomicReference<BillProjection.Snapshot> latest = new AtomicReference<>(BillProjection.waiting());
    private final Thread worker;
    private final java.util.function.LongSupplier clock;
    private final byte[] input = new byte[512];
    private volatile boolean running = true;
    private volatile Status status;
    // Below this line all mutable transport state belongs to worker.
    private UartDiscovery.Lease lease;
    private SpeakerService.Transport port;
    private BillProjection.Snapshot current;
    private BillProjection.Screen inflightScreen;
    private final UartProtocol.Decoder decoder = new UartProtocol.Decoder(this::received);
    private long sequence, inflight = -1, sentAt, pageAt;
    private int page;
    private boolean dirty = true;

    public SerialDisplay(UartDiscovery discovery, Consumer<Status> listener) {
        this(discovery, listener, () -> System.nanoTime() / 1_000_000, true);
    }
    SerialDisplay(UartDiscovery discovery, Consumer<Status> listener, java.util.function.LongSupplier clock, boolean threaded) {
        this.discovery = Objects.requireNonNull(discovery);
        this.listener = Objects.requireNonNull(listener);
        this.clock = Objects.requireNonNull(clock);
        status = new Status(State.CONNECTING, "", "", 0, "đang tìm STM32_TFT", null);
        worker = threaded ? new Thread(this::run, "maypos-tft-uart") : null;
        if (worker != null) { worker.setDaemon(true); worker.start(); }
    }
    public Status status() { return status; }
    public void submit(BillProjection.Snapshot snapshot) { latest.set(Objects.requireNonNull(snapshot)); }
    private long now() { return clock.getAsLong(); }

    private void run() {
        try {
            while (running) {
                step();
                try { Thread.sleep(20); }
                catch (InterruptedException interrupted) { if (!running) break; }
            }
        } finally {
            if (lease != null) { lease.close(); lease = null; port = null; }
            publish(State.CLOSED, "");
        }
    }
    void step() {
        try { tick(input); }
        catch (IOException | RuntimeException | LinkageError failure) { disconnect(failure.getClass().getSimpleName()); }
    }

    private void tick(byte[] input) throws IOException {
        long time = now();
        BillProjection.Snapshot snapshot = latest.get();
        if (!snapshot.equals(current)) {
            current = snapshot; page = 0; pageAt = time; dirty = true;
        }
        if (port == null) {
            lease = discovery.take(UartDiscovery.Role.TFT);
            if (lease == null) return;
            portName = lease.port(); deviceId = lease.identity().deviceId(); port = lease.transport();
            publish(State.CONNECTING, "đã nhận diện STM32_TFT");
            decoder.reset(); inflight = -1; dirty = true;
        }
        if (!port.isOpen()) { disconnect("cổng đã ngắt"); return; }
        // Bounded per tick, so continuous noise cannot starve heartbeat or disposal.
        int count = port.read(input);
        if (count < 0) { disconnect("lỗi đọc cổng"); return; }
        if (count > 0) decoder.feed(input, count, time);
        decoder.expire(time);
        if (time - pageAt >= PAGE_MS) {
            page = (page + 1) % current.pages(); pageAt = time;
            if (current.pages() > 1) dirty = true;
        }
        if (inflight >= 0 && time - sentAt >= ACK_MS) {
            publish(State.TIMEOUT, "seq " + Long.toUnsignedString(inflight));
            inflight = -1; dirty = true;
        }
        if (inflight < 0 && (dirty || time - sentAt >= HEARTBEAT_MS)) {
            inflightScreen = current.screen(page);
            byte[] frame = UartProtocol.encode(UartProtocol.SCREEN, sequence = (sequence + 1) & 0xffff_ffffL,
                    inflightScreen.payload());
            port.write(frame);
            inflight = sequence; sentAt = now(); dirty = false;
            publish(State.WAITING_ACK, "seq " + Long.toUnsignedString(sequence));
        }
    }

    private void received(UartProtocol.Frame frame) {
        if (frame.version() != 1 || frame.sequence() != inflight) return;
        if (frame.type() == UartProtocol.ACK && frame.payload().length == 0) {
            publish(State.ACKNOWLEDGED, "seq " + Long.toUnsignedString(inflight));
            inflight = -1;
        } else if (frame.type() == UartProtocol.NACK && frame.payload().length == 1
                && (frame.payload()[0] == 1 || frame.payload()[0] == 2)) {
            publish(State.NACK, "mã " + frame.payload()[0] + ", seq " + Long.toUnsignedString(inflight));
            inflight = -1; // Next heartbeat retries latest state, without spinning on an invalid schema.
        }
    }
    private void disconnect(String detail) {
        if (lease != null) { lease.close(); lease = null; port = null; }
        decoder.reset(); inflight = -1; dirty = true;
        inflightScreen = null;
        publish(State.DISCONNECTED, detail);
    }
    private void publish(State state, String detail) {
        Status next = new Status(state, portName, deviceId, inflight >= 0 ? inflight : sequence, detail, inflightScreen);
        status = next;
        listener.accept(next);
    }
    /** Nonblocking for FX. Worker closes the native handle in finally (write timeout is bounded). */
    @Override public void close() {
        running = false;
        if (worker != null) worker.interrupt();
        else {
            if (lease != null) { lease.close(); lease = null; port = null; }
            publish(State.CLOSED, "");
        }
    }
    /** Optional CLI/harness disposal barrier; never call on the JavaFX thread. */
    public boolean awaitClosed(long milliseconds) throws InterruptedException {
        if (worker == null) return true;
        worker.join(milliseconds); return !worker.isAlive();
    }
}
