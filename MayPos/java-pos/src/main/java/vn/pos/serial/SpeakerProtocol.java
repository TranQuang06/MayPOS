package vn.pos.serial;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Independent from the binary TFT protocol. No payload or exception text is logged. */
public final class SpeakerProtocol {
    public static final int MAX_FRAME = 4096;
    private static final Set<String> TYPES = Set.of("HELLO", "STATUS", "CONFIG_WIFI", "CONFIG_SEPAY", "RESULT",
            "OPEN_WAIT", "WAIT_READY", "ERROR", "TRANSACTION", "EVENT_ACK", "SYNC_WAIT", "CLOSE_WAIT", "WAIT_CLOSED", "TEST_AUDIO");
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(2).maxStringLength(MAX_FRAME).build()).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private SpeakerProtocol() { }

    public static ObjectNode frame(String type, String bootId) {
        if (!TYPES.contains(type)) throw new IllegalArgumentException("Loại frame loa không hợp lệ.");
        return JSON.createObjectNode().put("v", 2).put("type", type).put("message_id", UUID.randomUUID().toString()).put("boot_id", bootId);
    }
    public static ObjectNode fields() { return JSON.createObjectNode(); }
    public static String text(JsonNode frame, String key) {
        JsonNode value = frame.get(key);
        if (value == null || !value.isTextual() || value.textValue().isBlank() || value.textValue().length() > 256)
            throw new IllegalArgumentException("Frame loa thiếu trường hợp lệ.");
        return value.textValue();
    }
    public static String nullableText(JsonNode frame, String key) {
        return frame.path(key).isNull() || frame.path(key).isMissingNode() ? null : text(frame, key);
    }
    public static String accountNumber(JsonNode frame) {
        String account = text(frame, "account_number");
        if (account.length() >= 65)
            throw new IllegalArgumentException("Số tài khoản SePay v1 tối đa 64 chữ số.");
        for (int i = 0; i < account.length(); i++) {
            if (account.charAt(i) < '0' || account.charAt(i) > '9')
                throw new IllegalArgumentException("Số tài khoản SePay v1 chỉ được chứa chữ số 0–9; giữ nguyên số 0 ở đầu.");
        }
        return account;
    }
    public static long money(JsonNode frame, String key) {
        JsonNode value = frame.get(key);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0 || value.longValue() > 999_999_999_999L)
            throw new IllegalArgumentException("Số tiền loa không hợp lệ.");
        return value.longValue();
    }
    public static byte[] encode(ObjectNode frame) {
        if (!frame.path("v").isIntegralNumber() || !frame.path("v").canConvertToInt() || frame.path("v").intValue() != 2)
            throw new IllegalArgumentException("Phiên bản UART loa không hợp lệ.");
        if ("CONFIG_SEPAY".equals(frame.path("type").asText())) accountNumber(frame);
        try {
            byte[] json = JSON.writeValueAsBytes(frame);
            if (json.length + 1 > MAX_FRAME) throw new IllegalArgumentException("Frame loa vượt 4096 byte.");
            byte[] result = java.util.Arrays.copyOf(json, json.length + 1);
            result[json.length] = '\n';
            return result;
        } catch (java.io.IOException failure) { throw new IllegalArgumentException("Không mã hóa được lệnh loa."); }
    }
    private static ObjectNode decode(byte[] input, int size) throws java.io.IOException {
        String utf8;
        try { utf8 = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(input, 0, size)).toString(); }
        catch (CharacterCodingException failure) { throw new java.io.IOException(); }
        JsonNode parsed = JSON.readTree(utf8);
        if (!(parsed instanceof ObjectNode frame) || !frame.path("v").isIntegralNumber() || !frame.path("v").canConvertToInt()
                || frame.path("v").intValue() != 2 || !TYPES.contains(text(frame, "type"))) throw new java.io.IOException();
        UUID.fromString(text(frame, "message_id")); UUID.fromString(text(frame, "boot_id"));
        if (frame.has("reply_to")) UUID.fromString(text(frame, "reply_to"));
        var values = frame.elements();
        while (values.hasNext()) if (values.next().isContainerNode()) throw new java.io.IOException();
        return frame;
    }

    /** Oversize input drains through LF, including boot chatter; bounded even without a newline. */
    public static final class Decoder {
        private final byte[] buffer = new byte[MAX_FRAME - 1];
        private final Consumer<ObjectNode> listener;
        private final Runnable invalid;
        private int length;
        private boolean dropping;
        public Decoder(Consumer<ObjectNode> listener, Runnable invalid) { this.listener = listener; this.invalid = invalid; }
        public void reset() { length = 0; dropping = false; }
        public void feed(byte[] bytes, int count) {
            if (count < 0 || count > bytes.length) throw new IllegalArgumentException("Invalid UART byte count");
            for (int i = 0; i < count; i++) {
                int b = bytes[i] & 255;
                if (b == '\n') {
                    if (!dropping && length != 0) {
                        ObjectNode frame = null;
                        try { frame = decode(buffer, length); }
                        catch (java.io.IOException | RuntimeException failure) { invalid.run(); }
                        if (frame != null) listener.accept(frame);
                    }
                    length = 0; dropping = false;
                } else if (!dropping) {
                    if (length == buffer.length) { dropping = true; length = 0; invalid.run(); }
                    else buffer[length++] = (byte) b;
                }
            }
        }
    }
}
