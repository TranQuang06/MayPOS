package vn.pos.serial;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.Consumer;

/** Binary UART v1; all multibyte fields are little-endian. No delimiter escaping. */
public final class UartProtocol {
    public static final int SCREEN = 1, ACK = 0x80, NACK = 0x81, MAX_PAYLOAD = 4096;
    public static final long PARTIAL_TIMEOUT_MS = 500;
    private UartProtocol() { }

    public record Frame(int version, int type, long sequence, byte[] payload) { }

    public static int crc(byte[] data, int offset, int length) {
        Objects.checkFromIndexSize(offset, length, data.length);
        int crc = 0xffff;
        for (int i = offset; i < offset + length; i++) {
            crc ^= (data[i] & 0xff) << 8;
            for (int bit = 0; bit < 8; bit++)
                crc = ((crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1) & 0xffff;
        }
        return crc;
    }

    public static byte[] encode(int type, long sequence, byte[] payload) {
        if (payload.length > MAX_PAYLOAD) throw new IllegalArgumentException("UART payload exceeds 4096 bytes");
        byte[] result = new byte[payload.length + 12];
        result[0] = (byte) 0xa5; result[1] = 0x5a; result[2] = 1; result[3] = (byte) type;
        for (int i = 0; i < 4; i++) result[4 + i] = (byte) (sequence >>> (8 * i));
        result[8] = (byte) payload.length; result[9] = (byte) (payload.length >>> 8);
        System.arraycopy(payload, 0, result, 10, payload.length);
        int crc = crc(result, 2, payload.length + 8);
        result[result.length - 2] = (byte) crc; result[result.length - 1] = (byte) (crc >>> 8);
        return result;
    }

    /** Bounded streaming decoder. Call expire even when no bytes arrive. Single-thread owned. */
    public static final class Decoder {
        private final byte[] buffer = new byte[MAX_PAYLOAD + 12];
        private final Consumer<Frame> receiver;
        private int used;
        private long started = -1;

        public Decoder(Consumer<Frame> receiver) { this.receiver = Objects.requireNonNull(receiver); }
        public void reset() { used = 0; started = -1; }
        public void feed(byte[] bytes, int count, long nowMs) {
            Objects.checkFromIndexSize(0, count, bytes.length);
            expire(nowMs);
            for (int i = 0; i < count; i++) {
                buffer[used++] = bytes[i];
                parse(nowMs);
                if (used > 0) started = nowMs; // Timeout means inactivity, not total frame duration.
            }
        }
        public void expire(long nowMs) {
            if (used > 0 && started >= 0 && nowMs - started > PARTIAL_TIMEOUT_MS) {
                discard(1); // Re-scan any complete frame nested after a damaged header.
                parse(nowMs);
            }
        }
        private void parse(long nowMs) {
            while (used > 0) {
                if ((buffer[0] & 0xff) != 0xa5 || (used >= 2 && buffer[1] != 0x5a)) {
                    discard(1); continue;
                }
                if (started < 0) started = nowMs;
                if (used < 10) return;
                int length = (buffer[8] & 0xff) | ((buffer[9] & 0xff) << 8);
                if (length > MAX_PAYLOAD) { discard(1); continue; }
                int size = length + 12;
                if (used < size) return;
                int expected = (buffer[size - 2] & 0xff) | ((buffer[size - 1] & 0xff) << 8);
                if (crc(buffer, 2, length + 8) != expected) { discard(1); continue; }
                long sequence = 0;
                for (int i = 0; i < 4; i++) sequence |= (long) (buffer[4 + i] & 0xff) << (8 * i);
                Frame frame = new Frame(buffer[2] & 0xff, buffer[3] & 0xff, sequence,
                        Arrays.copyOfRange(buffer, 10, 10 + length));
                discard(size);
                receiver.accept(frame);
            }
        }
        private void discard(int count) {
            used -= count;
            if (used > 0) System.arraycopy(buffer, count, buffer, 0, used);
            started = -1;
        }
    }
}
