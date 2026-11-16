package vn.pos.serial;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Test-only physical-port simulation: real discovery and business decoders consume these bytes. */
final class SimulatedPorts implements UartDiscovery.Backend {
    static final String SPEAKER_ID = "AABBCCDDEE01", TFT_ID = "00112233445566778899AABB";
    final Map<String, Device> devices = new LinkedHashMap<>();
    List<String> enumeration;
    Device add(String port, UartDiscovery.Role role, String id) {
        Device device = new Device(role, id); devices.put(port, device); return device;
    }
    @Override public synchronized List<String> ports() { return enumeration == null ? List.copyOf(devices.keySet()) : List.copyOf(enumeration); }
    @Override public synchronized SpeakerService.Transport create(String port) {
        Device device = devices.get(port);
        if (device == null) throw new IllegalArgumentException("Missing simulated port");
        return device.handle();
    }
    static final class Device {
        final UartDiscovery.Role role;
        final String id;
        String boot = UUID.randomUUID().toString(), session, openedAt;
        String sessionState = "IDLE";
        final List<ObjectNode> commands = new ArrayList<>();
        final List<byte[]> business = new ArrayList<>();
        final List<String> queries = new ArrayList<>();
        final List<Handle> handles = new ArrayList<>();
        Function<String, String> identityReply;
        boolean busy, noisy, autoConfiguration = true;
        int opens, owners, maxOwners, closes;
        Device(UartDiscovery.Role role, String id) { this.role = role; this.id = id; }
        synchronized Handle handle() { Handle handle = new Handle(); handles.add(handle); return handle; }
        synchronized void unplug() { for (Handle handle : handles) handle.close(); }
        synchronized void emit(ObjectNode frame) { for (Handle handle : handles) if (handle.open) handle.offer(SpeakerProtocol.encode(frame)); }
        ObjectNode frame(String type) { return SpeakerProtocol.frame(type, boot); }
        synchronized ObjectNode status() {
            ObjectNode frame = frame("STATUS").put("wifi", true).put("api_ready", true).put("audio_ready", true)
                    .put("session_state", sessionState).put("account_number", "000012345678");
            if (session == null) frame.putNull("session_id").putNull("opened_at");
            else frame.put("session_id", session).put("opened_at", openedAt);
            return frame;
        }
        synchronized ObjectNode last(String type) {
            return commands.stream().filter(c -> c.path("type").asText().equals(type)).reduce((a, b) -> b).orElseThrow();
        }
        synchronized long count(String type) { return commands.stream().filter(c -> c.path("type").asText().equals(type)).count(); }
        final class Handle implements SpeakerService.Transport {
            private boolean open;
            private final ArrayDeque<Byte> incoming = new ArrayDeque<>();
            private final SpeakerProtocol.Decoder speakerDecoder = new SpeakerProtocol.Decoder(this::command,
                    () -> { throw new AssertionError("Wrong business protocol on simulated speaker"); });
            private final UartProtocol.Decoder tftDecoder = new UartProtocol.Decoder(frame -> {
                if (frame.type() != UartProtocol.SCREEN) throw new AssertionError("Not SCREEN");
                offer(UartProtocol.encode(UartProtocol.ACK, frame.sequence(), new byte[0]));
            });
            @Override public void open() throws IOException {
                synchronized (Device.this) {
                    if (busy) throw new IOException("Fixture busy");
                    if (open) throw new AssertionError("Handle reopened");
                    open = true; opens++; owners++; maxOwners = Math.max(maxOwners, owners);
                }
            }
            @Override public boolean isOpen() { synchronized (Device.this) { return open; } }
            @Override public int read(byte[] bytes) throws IOException {
                synchronized (Device.this) {
                    if (!open) throw new IOException();
                    if (noisy && incoming.isEmpty()) { java.util.Arrays.fill(bytes, (byte) 'X'); return bytes.length; }
                    int count = 0;
                    while (count < bytes.length && !incoming.isEmpty()) bytes[count++] = incoming.removeFirst();
                    return count;
                }
            }
            @Override public void write(byte[] bytes) throws IOException {
                synchronized (Device.this) {
                    if (!open) throw new IOException();
                    String text = new String(bytes, StandardCharsets.US_ASCII);
                    if (text.startsWith("\nPOS_IDENTIFY ")) {
                        String nonce = text.substring("\nPOS_IDENTIFY ".length(), text.length() - 1);
                        queries.add(nonce);
                        String reply = identityReply == null ? "POS_DEVICE 1 " + nonce + " " + role.type + " " + id + " " + role.wire + "\n"
                                : identityReply.apply(nonce);
                        if (reply != null) offer(reply.getBytes(StandardCharsets.US_ASCII));
                        return;
                    }
                    business.add(bytes.clone());
                    if (role == UartDiscovery.Role.SPEAKER) speakerDecoder.feed(bytes, bytes.length);
                    else tftDecoder.feed(bytes, bytes.length, 0);
                }
            }
            private void command(ObjectNode frame) {
                commands.add(frame.deepCopy());
                String type = frame.path("type").asText();
                if (type.equals("HELLO") || type.equals("STATUS")) offer(SpeakerProtocol.encode(status()));
                else if (autoConfiguration && (type.equals("CONFIG_WIFI") || type.equals("CONFIG_SEPAY")))
                    offer(SpeakerProtocol.encode(frame("RESULT").put("reply_to", frame.path("message_id").asText()).put("ok", true).put("code", "SAVED")));
            }
            private void offer(byte[] bytes) { for (byte value : bytes) incoming.addLast(value); }
            @Override public void close() {
                synchronized (Device.this) { if (open) { open = false; owners--; closes++; } }
            }
        }
    }
}
