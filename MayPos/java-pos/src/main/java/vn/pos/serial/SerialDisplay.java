package vn.pos.serial;

import com.fazecast.jSerialComm.SerialPort;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** One background owner for COM I/O, one in-flight SCREEN, and one latest snapshot. */
public final class SerialDisplay implements AutoCloseable {
    public enum State { CONNECTING, WAITING_ACK, ACKNOWLEDGED, TIMEOUT, NACK, DISCONNECTED, CLOSED }
    public record Status(State state, String port, long sequence, String detail, BillProjection.Screen screen) {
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
            return "TFT " + port + ": " + message + (detail.isEmpty() ? "" : " · " + detail);
        }
    }
    private static final long ACK_MS = 1500, HEARTBEAT_MS = 2000, PAGE_MS = 4000, RECONNECT_MS = 1000;
    private final String portName;
    private final Consumer<Status> listener;
    private final AtomicReference<BillProjection.Snapshot> latest = new AtomicReference<>(BillProjection.waiting());
    private final Thread worker;
    private volatile boolean running = true;
    private volatile Status status;
    // Below this line all mutable transport state belongs to worker.
    private SerialPort port;
    private BillProjection.Snapshot current;
    private BillProjection.Screen inflightScreen;
    private final UartProtocol.Decoder decoder = new UartProtocol.Decoder(this::received);
    private long sequence, inflight = -1, sentAt, nextOpen, pageAt;
    private int page;
    private boolean dirty = true;

    public SerialDisplay(Consumer<Status> listener) { this(configuredPort(), listener); }
    public SerialDisplay(String portName, Consumer<Status> listener) {
        this.portName = Objects.requireNonNull(portName).strip();
        this.listener = Objects.requireNonNull(listener);
        status = new Status(State.CONNECTING, this.portName, 0, "", null);
        worker = new Thread(this::run, "maypos-tft-uart");
        worker.setDaemon(true);
        worker.start();
    }
    public static String configuredPort() { return System.getProperty("pos.serial.port", "COM7"); }
    public Status status() { return status; }
    public void submit(BillProjection.Snapshot snapshot) { latest.set(Objects.requireNonNull(snapshot)); }
    private static long now() { return System.nanoTime() / 1_000_000; }

    private void run() {
        byte[] input = new byte[512];
        try {
            while (running) {
                try {
                    tick(input);
                } catch (RuntimeException | LinkageError failure) {
                    disconnect(failure.getClass().getSimpleName());
                }
                try { Thread.sleep(20); }
                catch (InterruptedException interrupted) { if (!running) break; }
            }
        } finally {
            if (port != null) { port.closePort(); port = null; }
            publish(State.CLOSED, "");
        }
    }

    private void tick(byte[] input) {
        long time = now();
        BillProjection.Snapshot snapshot = latest.get();
        if (!snapshot.equals(current)) {
            current = snapshot; page = 0; pageAt = time; dirty = true;
        }
        if (port == null) {
            if (time < nextOpen) return;
            publish(State.CONNECTING, "");
            port = SerialPort.getCommPort(portName);
            port.setComPortParameters(115200, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
            port.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);
            port.setComPortTimeouts(SerialPort.TIMEOUT_WRITE_BLOCKING, 0, 500);
            if (!port.openPort()) { disconnect("không mở được cổng"); return; }
            if (!port.setComPortParameters(115200, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY)
                    || !port.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED)
                    || !port.setComPortTimeouts(SerialPort.TIMEOUT_WRITE_BLOCKING, 0, 500)) {
                disconnect("không cấu hình được 115200/8N1"); return;
            }
            decoder.reset(); inflight = -1; dirty = true;
        }
        if (!port.isOpen()) { disconnect("cổng đã ngắt"); return; }
        int available = port.bytesAvailable();
        if (available < 0) { disconnect("lỗi đọc cổng"); return; }
        // Bounded per tick, so continuous noise cannot starve heartbeat or disposal.
        if (available > 0) {
            int count = port.readBytes(input, Math.min(input.length, available));
            if (count < 0) { disconnect("lỗi đọc cổng"); return; }
            decoder.feed(input, count, time);
        }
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
            int written = port.writeBytes(frame, frame.length);
            if (written != frame.length) { disconnect("ghi frame không đủ"); return; }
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
        if (port != null) { port.closePort(); port = null; }
        decoder.reset(); inflight = -1; dirty = true; nextOpen = now() + RECONNECT_MS;
        inflightScreen = null;
        publish(State.DISCONNECTED, detail);
    }
    private void publish(State state, String detail) {
        Status next = new Status(state, portName, inflight >= 0 ? inflight : sequence, detail, inflightScreen);
        status = next;
        listener.accept(next);
    }
    /** Nonblocking for FX. Worker closes the native handle in finally (write timeout is bounded). */
    @Override public void close() { running = false; worker.interrupt(); }
    /** Optional CLI/harness disposal barrier; never call on the JavaFX thread. */
    public boolean awaitClosed(long milliseconds) throws InterruptedException {
        worker.join(milliseconds); return !worker.isAlive();
    }
}
