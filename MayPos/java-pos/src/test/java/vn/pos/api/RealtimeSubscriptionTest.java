package vn.pos.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class RealtimeSubscriptionTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test void registeredChangesIncludingEndedRefreshButUnrelatedBindingsDoNot() throws Exception {
        CountDownLatch send = new CountDownLatch(1);
        try (Peer peer = new Peer(socket -> {
            JsonNode join = join(socket);
            reply(socket, join, true);
            assertTrue(send.await(5, TimeUnit.SECONDS));
            change(socket, join, 999, false);
            change(socket, join, 17, false);
            change(socket, join, 18, true);
            ObjectNode system = envelope(join, "system");
            system.putObject("payload").put("status", "ok");
            frame(socket, system);
            socket.getInputStream().read(); // The subscription is explicitly closed by the test.
        }); Fixture fixture = new Fixture(peer)) {
            AtomicInteger refreshes = new AtomicInteger();
            AtomicInteger connected = new AtomicInteger();
            CompletableFuture<Integer> barrier = new CompletableFuture<>();
            fixture.live.subscribe(refreshes::incrementAndGet, status -> {
                if (status.equals("Cập nhật bếp trực tiếp đã kết nối.") && connected.incrementAndGet() == 2)
                    barrier.complete(refreshes.get());
            }).get(5, TimeUnit.SECONDS);
            send.countDown();
            assertEquals(3, barrier.get(5, TimeUnit.SECONDS)); // initial snapshot + INSERT/UPDATE signals, not unknown binding
            fixture.live.unsubscribe();
            peer.done.get(5, TimeUnit.SECONDS);
        }
    }

    @Test void rejectedJoinNeverReportsReadyOrRequestsASnapshot() throws Exception {
        try (Peer peer = new Peer(socket -> {
            JsonNode join = join(socket);
            reply(socket, join, false);
            socket.getInputStream().read();
        }); Fixture fixture = new Fixture(peer)) {
            AtomicInteger refreshes = new AtomicInteger();
            List<String> statuses = new CopyOnWriteArrayList<>();
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> fixture.live.subscribe(refreshes::incrementAndGet, statuses::add).get(5, TimeUnit.SECONDS));
            assertInstanceOf(ApiException.class, failure.getCause());
            assertEquals("REALTIME_UNAVAILABLE", ((ApiException) failure.getCause()).code());
            assertEquals(0, refreshes.get());
            assertFalse(statuses.contains("Cập nhật bếp trực tiếp đã kết nối."));
        }
    }

    @Test void rejectedHttpUpgradeReportsStatusWithoutLeakingServerOrTokenText() throws Exception {
        try (Peer peer = new Peer(socket -> {
            headers(socket);
            byte[] body = "private-server-body".getBytes(StandardCharsets.UTF_8);
            socket.getOutputStream().write(("HTTP/1.1 401 Unauthorized\r\nConnection: close\r\nContent-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(body);
            socket.getOutputStream().flush();
        }); Fixture fixture = new Fixture(peer)) {
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> fixture.live.subscribe(() -> fail("Rejected transport cannot refresh"), ignored -> {}).get(5, TimeUnit.SECONDS));
            ApiException error = assertInstanceOf(ApiException.class, failure.getCause());
            assertTrue(error.getMessage().contains("HTTP 401"));
            assertFalse(error.getMessage().contains("private-server-body"));
            assertFalse(error.getMessage().contains("private-test-token"));
        }
    }

    private static class Fixture implements AutoCloseable {
        final ExecutorService workers = Executors.newSingleThreadExecutor();
        final ScheduledExecutorService timers = Executors.newSingleThreadScheduledExecutor();
        final HttpClient http = HttpClient.newHttpClient();
        final RealtimeSubscription live;
        Fixture(Peer peer) {
            live = new RealtimeSubscription(http, JSON, URI.create("http://127.0.0.1:" + peer.server.getLocalPort()),
                    "public-test-key", timers, workers, () -> "private-test-token", () -> true);
        }
        public void close() { live.unsubscribe(); timers.shutdownNow(); workers.shutdownNow(); http.shutdownNow(); }
    }

    @FunctionalInterface private interface Conversation { void run(Socket socket) throws Exception; }
    private static class Peer implements AutoCloseable {
        final ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        final ExecutorService thread = Executors.newSingleThreadExecutor();
        final CompletableFuture<Void> done;
        volatile Socket socket;
        Peer(Conversation conversation) throws IOException {
            done = CompletableFuture.runAsync(() -> {
                try (Socket accepted = server.accept()) {
                    socket = accepted; accepted.setSoTimeout(5000); conversation.run(accepted);
                } catch (Exception failure) { throw new CompletionException(failure); }
            }, thread);
        }
        public void close() throws Exception {
            if (socket != null) socket.close();
            server.close(); thread.shutdownNow();
            try { done.get(5, TimeUnit.SECONDS); }
            catch (ExecutionException failure) { if (!(failure.getCause() instanceof SocketException)) throw failure; }
        }
    }

    private static Map<String, String> headers(Socket socket) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        assertTrue(reader.readLine().startsWith("GET /realtime/v1/websocket?"));
        Map<String, String> result = new HashMap<>();
        for (String line; (line = reader.readLine()) != null && !line.isEmpty();) {
            int colon = line.indexOf(':');
            result.put(line.substring(0, colon).toLowerCase(Locale.ROOT), line.substring(colon + 1).strip());
        }
        return result;
    }
    private static JsonNode join(Socket socket) throws Exception {
        Map<String, String> request = headers(socket);
        // Model the hosted gateway: the user's JWT authenticates phx_join, not HTTP upgrade.
        if (request.containsKey("authorization")) {
            socket.getOutputStream().write("HTTP/1.1 401 Unauthorized\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            throw new IOException("Gateway rejected Bearer authorization on WebSocket upgrade");
        }
        String key = request.get("sec-websocket-key");
        String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
        socket.getOutputStream().write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
        DataInputStream in = new DataInputStream(socket.getInputStream());
        assertEquals(1, in.readUnsignedByte() & 15);
        int lengthByte = in.readUnsignedByte();
        assertTrue((lengthByte & 128) != 0);
        int length = lengthByte & 127;
        if (length == 126) length = in.readUnsignedShort();
        assertTrue(length <= 8192);
        byte[] mask = in.readNBytes(4), payload = in.readNBytes(length);
        assertEquals(length, payload.length);
        for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];
        JsonNode join = JSON.readTree(payload);
        assertEquals("phx_join", join.path("event").asText());
        return join;
    }
    private static ObjectNode envelope(JsonNode join, String event) {
        return JSON.createObjectNode().put("topic", join.path("topic").asText()).put("event", event)
                .put("ref", join.path("ref").asText()).put("join_ref", join.path("join_ref").asText());
    }
    private static void reply(Socket socket, JsonNode join, boolean accepted) throws IOException {
        ObjectNode reply = envelope(join, "phx_reply");
        ObjectNode payload = reply.putObject("payload").put("status", accepted ? "ok" : "error");
        if (accepted) {
            var bindings = payload.putObject("response").putArray("postgres_changes");
            bindings.addObject().put("schema", "public").put("table", "tien_trinh_bep").put("event", "INSERT").put("id", 17);
            bindings.addObject().put("schema", "public").put("table", "tien_trinh_bep").put("event", "UPDATE").put("id", 18);
        } else payload.putObject("response").put("reason", "private-test-token");
        frame(socket, reply);
    }
    private static void change(Socket socket, JsonNode join, int binding, boolean ended) throws IOException {
        ObjectNode event = envelope(join, "postgres_changes"), payload = event.putObject("payload");
        payload.putArray("ids").add(binding);
        ObjectNode data = payload.putObject("data").put("schema", "public").put("table", "tien_trinh_bep").put("type", ended ? "UPDATE" : "INSERT");
        if (ended) data.putObject("record").put("ket_thuc_luc", "2026-10-15T00:00:00Z");
        frame(socket, event);
    }
    private static void frame(Socket socket, JsonNode message) throws IOException {
        byte[] payload = JSON.writeValueAsBytes(message);
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        out.writeByte(0x81);
        if (payload.length < 126) out.writeByte(payload.length);
        else { out.writeByte(126); out.writeShort(payload.length); }
        out.write(payload); out.flush();
    }
}
