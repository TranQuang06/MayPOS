package vn.pos.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Phoenix/Supabase protocol v1.0.0. Carries progress notifications, never bill/menu data. */
final class RealtimeSubscription {
    private static final int[] RECONNECT_SECONDS = {1, 2, 5, 10, 30};
    private final HttpClient http;
    private final ObjectMapper json;
    private final URI endpoint;
    private final String publicKey;
    private final ScheduledExecutorService scheduler;
    private final Executor workers;
    private final Supplier<String> token;
    private final BooleanSupplier loggedIn;
    private final Object lock = new Object();
    private long generation;
    private long references;
    private boolean subscribed;
    private int reconnectAttempts;
    private Runnable onChange;
    private Consumer<String> onStatus;
    private CompletableFuture<Void> initialJoin;
    private ScheduledFuture<?> reconnectTimer;
    private Connection active;

    private static final class Connection {
        final long generation;
        final String topic = "realtime:pos-progress-" + UUID.randomUUID();
        final Set<Long> subscriptionIds = new HashSet<>();
        final StringBuilder fragments = new StringBuilder();
        WebSocket socket;
        CompletableFuture<WebSocket> sendTail = CompletableFuture.completedFuture(null);
        String joinRef;
        String heartbeatRef;
        boolean joined;
        ScheduledFuture<?> joinTimer;
        ScheduledFuture<?> heartbeatTimer;
        Connection(long generation) { this.generation = generation; }
    }

    RealtimeSubscription(HttpClient http, ObjectMapper json, URI base, String publicKey,
                         ScheduledExecutorService scheduler, Executor workers,
                         Supplier<String> token, BooleanSupplier loggedIn) {
        this.http = http;
        this.json = json;
        this.publicKey = publicKey;
        this.scheduler = scheduler;
        this.workers = workers;
        this.token = token;
        this.loggedIn = loggedIn;
        String host = base.toString();
        if (host.endsWith("/")) host = host.substring(0, host.length() - 1);
        String scheme = host.startsWith("https:") ? "wss:" : "ws:";
        endpoint = URI.create(scheme + host.substring(host.indexOf(':') + 1)
                + "/realtime/v1/websocket?apikey=" + SupabaseClient.encode(publicKey) + "&vsn=1.0.0");
    }

    CompletableFuture<Void> subscribe(Runnable change, Consumer<String> status) {
        unsubscribe();
        final long current;
        CompletableFuture<Void> joining = new CompletableFuture<>();
        synchronized (lock) {
            current = ++generation;
            subscribed = true;
            reconnectAttempts = 0;
            onChange = change;
            onStatus = status;
            initialJoin = joining;
        }
        emitStatus(current, "Đang kết nối cập nhật bếp…");
        workers.execute(() -> connect(current));
        return joining;
    }

    void unsubscribe() {
        Connection previous;
        CompletableFuture<Void> joining;
        synchronized (lock) {
            ++generation;
            subscribed = false;
            previous = active;
            active = null;
            joining = initialJoin;
            initialJoin = null;
            if (reconnectTimer != null) { reconnectTimer.cancel(false); reconnectTimer = null; }
            onChange = null;
            onStatus = null;
            stopTimers(previous);
        }
        if (joining != null && !joining.isDone()) joining.completeExceptionally(
                new ApiException(0, "REALTIME_CANCELLED", "Đã dừng cập nhật trực tiếp.", false));
        if (previous != null && previous.socket != null) {
            // Closing the socket also leaves its channel; abort avoids waiting for any stalled send.
            previous.socket.abort();
        }
    }

    void sessionExpired() {
        long current;
        synchronized (lock) { current = generation; }
        emitStatus(current, "Phiên đăng nhập hết hạn. Vui lòng đăng nhập lại.");
        Connection previous;
        CompletableFuture<Void> joining;
        synchronized (lock) {
            previous = active;
            active = null;
            subscribed = false;
            joining = initialJoin;
            stopTimers(previous);
            if (reconnectTimer != null) { reconnectTimer.cancel(false); reconnectTimer = null; }
        }
        if (previous != null && previous.socket != null) previous.socket.abort();
        if (joining != null) joining.completeExceptionally(new ApiException(401, "SESSION_EXPIRED", "Phiên đăng nhập đã hết hạn.", false));
    }

    void accessToken(String accessToken) {
        Connection current;
        synchronized (lock) {
            current = active;
            if (current == null || !current.joined || current.socket == null) return;
        }
        if (current.socket != null) {
            send(current, current.topic, "access_token", json.createObjectNode().put("access_token", accessToken), nextRef(), current.joinRef);
        }
    }

    private void connect(long expectedGeneration) {
        Connection connection;
        synchronized (lock) {
            if (!subscribed || generation != expectedGeneration || active != null) return;
            reconnectTimer = null;
            connection = new Connection(expectedGeneration);
            active = connection;
        }
        if (!loggedIn.getAsBoolean()) {
            failed(connection, "Chưa đăng nhập. Cập nhật bếp chưa kết nối.");
            return;
        }
        final String jwt;
        try { jwt = token.get(); }
        catch (RuntimeException error) { failed(connection, "Không làm mới được phiên. Dữ liệu trực tiếp đang gián đoạn."); return; }
        synchronized (lock) { if (!current(connection)) return; }
        http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(20))
                .header("apikey", publicKey)
                .buildAsync(endpoint, new WebSocket.Listener() {
                    @Override public void onOpen(WebSocket socket) {
                        synchronized (lock) {
                            if (!current(connection)) { socket.abort(); return; }
                            connection.socket = socket;
                            connection.joinRef = nextRef();
                            connection.joinTimer = scheduler.schedule(() -> failed(connection,
                                    "Kết nối trực tiếp chưa phản hồi. Đang kết nối lại…"), 20, TimeUnit.SECONDS);
                            connection.heartbeatTimer = scheduler.scheduleAtFixedRate(() -> heartbeat(connection), 25, 25, TimeUnit.SECONDS);
                        }
                        ObjectNode payload = json.createObjectNode().put("access_token", jwt);
                        ObjectNode options = payload.putObject("config");
                        options.putObject("broadcast").put("ack", false).put("self", false);
                        options.putObject("presence").put("enabled", false).put("key", "");
                        options.put("private", false);
                        ArrayNode changes = options.putArray("postgres_changes");
                        for (String event : new String[]{"INSERT", "UPDATE"}) {
                            changes.addObject().put("event", event).put("schema", "public").put("table", "tien_trinh_bep");
                        }
                        send(connection, connection.topic, "phx_join", payload, connection.joinRef, connection.joinRef);
                        socket.request(1);
                    }

                    @Override public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
                        if (connection.fragments.length() + data.length() > 1_048_576) {
                            failed(connection, "Phản hồi cập nhật bếp không hợp lệ. Đang kết nối lại…");
                            return CompletableFuture.completedFuture(null);
                        }
                        connection.fragments.append(data);
                        if (last) {
                            String message = connection.fragments.toString();
                            connection.fragments.setLength(0);
                            received(connection, message);
                        }
                        socket.request(1);
                        return CompletableFuture.completedFuture(null);
                    }

                    @Override public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
                        failed(connection, "Mất cập nhật trực tiếp. Đang kết nối lại; vẫn có thể tải lại đơn.");
                        return CompletableFuture.completedFuture(null);
                    }

                    @Override public void onError(WebSocket socket, Throwable error) {
                        // Throwable/reason can include the handshake URI or JWT. Never expose them.
                        failed(connection, "Mất cập nhật trực tiếp (" + transportFailure(error) + "). Đang kết nối lại; vẫn có thể tải lại đơn.");
                    }
                }).whenComplete((socket, failure) -> {
                    if (failure != null) failed(connection, "Không kết nối được cập nhật trực tiếp (" + transportFailure(failure) + "). Đang thử lại…");
                    else { synchronized (lock) { if (!current(connection)) socket.abort(); } }
                });
    }

    private void heartbeat(Connection connection) {
        String reference;
        synchronized (lock) {
            if (!current(connection) || connection.socket == null) return;
            if (connection.heartbeatRef != null) {
                failed(connection, "Kết nối trực tiếp không phản hồi. Đang kết nối lại…");
                return;
            }
            reference = nextRef();
            connection.heartbeatRef = reference;
        }
        send(connection, "phoenix", "heartbeat", json.createObjectNode(), reference, null);
    }

    private void received(Connection connection, String message) {
        synchronized (lock) { if (!current(connection)) return; }
        final JsonNode envelope;
        try { envelope = json.readTree(message); }
        catch (JsonProcessingException error) { failed(connection, "Dữ liệu trực tiếp không hợp lệ. Đang kết nối lại…"); return; }
        if (envelope == null || !envelope.isObject()) { failed(connection, "Dữ liệu trực tiếp không hợp lệ. Đang kết nối lại…"); return; }
        String event = envelope.path("event").asText();
        String topic = envelope.path("topic").asText();
        JsonNode payload = envelope.path("payload");
        String reference = envelope.path("ref").asText();
        if ("phx_reply".equals(event) && "phoenix".equals(topic)) {
            synchronized (lock) {
                if (current(connection) && reference.equals(connection.heartbeatRef) && "ok".equals(payload.path("status").asText()))
                    connection.heartbeatRef = null;
            }
            return;
        }
        if (!connection.topic.equals(topic)) return;
        String joinReference = envelope.path("join_ref").asText("");
        if (!joinReference.isEmpty() && !joinReference.equals(connection.joinRef)) return;
        if ("phx_reply".equals(event) && reference.equals(connection.joinRef)) {
            if (!"ok".equals(payload.path("status").asText())) {
                failed(connection, "Máy chủ từ chối cập nhật bếp. Kiểm tra phiên và quyền tài khoản.");
                return;
            }
            JsonNode bindings = payload.path("response").path("postgres_changes");
            Set<Long> ids = new HashSet<>();
            boolean insert = false, update = false;
            if (bindings.isArray()) {
                for (JsonNode binding : bindings) {
                    if (!"public".equals(binding.path("schema").asText())
                            || !"tien_trinh_bep".equals(binding.path("table").asText())
                            || !binding.path("id").isIntegralNumber()) continue;
                    if ("INSERT".equals(binding.path("event").asText())) insert = true;
                    else if ("UPDATE".equals(binding.path("event").asText())) update = true;
                    else continue;
                    ids.add(binding.get("id").longValue());
                }
            }
            if (!insert || !update) {
                failed(connection, "Đăng ký cập nhật bếp chưa được máy chủ xác nhận. Đang thử lại…");
                return;
            }
            CompletableFuture<Void> joining;
            synchronized (lock) {
                if (!current(connection)) return;
                connection.subscriptionIds.addAll(ids);
                connection.joined = true;
                reconnectAttempts = 0;
                if (connection.joinTimer != null) { connection.joinTimer.cancel(false); connection.joinTimer = null; }
                joining = initialJoin;
            }
            // A refresh can finish while the WebSocket handshake/join is in flight.
            // Resend the latest JWT after joining, when the server can apply it.
            workers.execute(() -> {
                synchronized (lock) { if (!current(connection)) return; }
                try { accessToken(token.get()); }
                catch (RuntimeException error) { failed(connection, "Không làm mới được phiên cập nhật bếp."); }
            });
            emitStatus(connection.generation, "Cập nhật bếp trực tiếp đã kết nối.");
            emitChange(connection.generation);
            if (joining != null) joining.complete(null);
        } else if ("system".equals(event)) {
            String status = payload.path("status").asText();
            if ("ok".equals(status)) {
                emitStatus(connection.generation, "Cập nhật bếp trực tiếp đã kết nối.");
                emitChange(connection.generation);
            } else if ("error".equals(status) || "timeout".equals(status)) {
                failed(connection, "Luồng cập nhật bếp gián đoạn. Đang kết nối lại; có thể tải lại đơn.");
            }
        } else if ("postgres_changes".equals(event)) {
            JsonNode data = payload.path("data");
            if (!"public".equals(data.path("schema").asText()) || !"tien_trinh_bep".equals(data.path("table").asText())) return;
            String type = data.path("type").asText();
            if (!"INSERT".equals(type) && !"UPDATE".equals(type)) return;
            boolean matching = false;
            synchronized (lock) {
                if (!current(connection) || !connection.joined) return;
                for (JsonNode id : payload.path("ids")) if (id.isIntegralNumber() && connection.subscriptionIds.contains(id.longValue())) { matching = true; break; }
            }
            if (matching) emitChange(connection.generation);
        } else if ("phx_error".equals(event) || "phx_close".equals(event)) {
            failed(connection, "Kênh cập nhật bếp đã đóng. Đang kết nối lại…");
        }
    }

    /** Only status codes/types escape; Throwable messages can contain URLs or credentials. */
    static String transportFailure(Throwable failure) {
        Throwable root = failure;
        for (int depth = 0; root != null && depth < 16; depth++) {
            if (root instanceof WebSocketHandshakeException handshake)
                return "HTTP " + handshake.getResponse().statusCode();
            if (root.getCause() == null || root.getCause() == root) break;
            root = root.getCause();
        }
        return root == null ? "không rõ loại lỗi" : root.getClass().getSimpleName();
    }

    private void send(Connection connection, String topic, String event, ObjectNode payload, String reference, String joinReference) {
        ObjectNode envelope = json.createObjectNode().put("topic", topic).put("event", event).set("payload", payload);
        envelope.put("ref", reference);
        if (joinReference == null) envelope.putNull("join_ref"); else envelope.put("join_ref", joinReference);
        final String serialized;
        try { serialized = json.writeValueAsString(envelope); }
        catch (JsonProcessingException error) { failed(connection, "Không gửi được thông điệp cập nhật bếp."); return; }
        CompletableFuture<WebSocket> sent;
        synchronized (lock) {
            if (!current(connection) || connection.socket == null) return;
            connection.sendTail = connection.sendTail.thenCompose(ignored -> {
                synchronized (lock) {
                    if (!current(connection)) return CompletableFuture.completedFuture(connection.socket);
                    return connection.socket.sendText(serialized, true);
                }
            });
            sent = connection.sendTail;
        }
        sent.whenComplete((socket, failure) -> { if (failure != null) failed(connection, "Không gửi được cập nhật bếp. Đang kết nối lại…"); });
    }

    private void failed(Connection connection, String message) {
        CompletableFuture<Void> joining;
        synchronized (lock) {
            if (!current(connection)) return;
            active = null;
            stopTimers(connection);
            joining = initialJoin;
            if (subscribed && loggedIn.getAsBoolean() && !scheduler.isShutdown()) {
                int delay = RECONNECT_SECONDS[Math.min(reconnectAttempts++, RECONNECT_SECONDS.length - 1)];
                reconnectTimer = scheduler.schedule(() -> workers.execute(() -> connect(connection.generation)), delay, TimeUnit.SECONDS);
            }
        }
        if (connection.socket != null) connection.socket.abort();
        emitStatus(connection.generation, message);
        if (joining != null) joining.completeExceptionally(new ApiException(0, "REALTIME_UNAVAILABLE", message, false));
    }

    private boolean current(Connection connection) { return subscribed && generation == connection.generation && active == connection; }
    private String nextRef() { synchronized (lock) { return Long.toString(++references); } }
    private static void stopTimers(Connection connection) {
        if (connection == null) return;
        if (connection.joinTimer != null) connection.joinTimer.cancel(false);
        if (connection.heartbeatTimer != null) connection.heartbeatTimer.cancel(false);
    }
    private void emitStatus(long expectedGeneration, String message) {
        workers.execute(() -> {
            Consumer<String> callback;
            synchronized (lock) { if (generation != expectedGeneration) return; callback = onStatus; }
            if (callback != null) try { callback.accept(message); } catch (RuntimeException ignored) { /* UI callback is isolated. */ }
        });
    }
    private void emitChange(long expectedGeneration) {
        workers.execute(() -> {
            Runnable callback;
            synchronized (lock) { if (!subscribed || generation != expectedGeneration) return; callback = onChange; }
            if (callback != null) try { callback.run(); } catch (RuntimeException ignored) { /* UI callback is isolated. */ }
        });
    }
}
