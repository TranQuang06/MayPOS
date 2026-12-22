package vn.pos.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import vn.pos.Config;
import vn.pos.core.Domain.Category;
import vn.pos.core.Domain.MenuItem;
import vn.pos.core.Domain.Order;
import vn.pos.core.Domain.OrderDetail;
import vn.pos.core.Domain.OrderLine;
import vn.pos.core.Domain.PaymentResult;
import vn.pos.core.Domain.Progress;
import static vn.pos.core.Domain.sameSnapshot;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Supabase Auth and RLS-protected REST/RPC client. All tokens remain in memory. */
public final class SupabaseClient implements AutoCloseable {
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final BigDecimal MAX_MONEY = new BigDecimal("999999999999");
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int READ_BATCH = 200;
    private static final String BILL_FIELDS = "id,ma_don,ma_xac_nhan,ghi_chu,tong_tien,trang_thai,tao_luc,thanh_toan_luc,hoan_tat_luc,ma_the";
    private static final String DETAIL_FIELDS = BILL_FIELDS
            + ",chi_tiet_bill(ma_mon,ten_mon,don_gia,so_luong),tien_trinh_bep(ma_don,bep_nhan_luc,bep_xong_luc,ket_thuc_luc,phien_ban)";
    private final Config config;
    private final ObjectMapper json = new ObjectMapper();
    private final ExecutorService workers = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "pos-api");
        thread.setDaemon(true);
        return thread;
    });
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "pos-session-live");
        thread.setDaemon(true);
        return thread;
    });
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final Object authLock = new Object();
    private volatile Session session;
    private volatile boolean closed;
    private volatile long authGeneration;
    private CompletableFuture<Session> refreshFlight;
    private ScheduledFuture<?> refreshTimer;
    private final RealtimeSubscription realtime;

    private record Session(String accessToken, String refreshToken, Instant expiresAt, String email) { }

    public SupabaseClient(Config config) {
        this.config = Objects.requireNonNull(config);
        realtime = new RealtimeSubscription(http, json, config.url(), config.publishableKey(),
                scheduler, workers, this::accessToken, this::isLoggedIn);
    }

    public CompletableFuture<Void> login(String email, String password) {
        final long generation;
        final Session previous;
        synchronized (authLock) {
            if (closed) return CompletableFuture.failedFuture(closedError());
            generation = ++authGeneration;
            previous = session;
            session = null;
            refreshFlight = null;
            cancelRefresh();
        }
        realtime.unsubscribe();
        return async(() -> {
            revokeQuietly(previous);
            String normalized = email == null ? "" : email.strip();
            if (!normalized.equalsIgnoreCase(config.posEmail()) && !normalized.equalsIgnoreCase(config.adminEmail())) {
                throw invalid("Chỉ đăng nhập tài khoản POS hoặc quản trị được cấu hình.");
            }
            if (password == null || password.isEmpty()) throw invalid("Vui lòng nhập mật khẩu.");
            ObjectNode input = json.createObjectNode().put("email", normalized).put("password", password);
            Session authenticated = parseSession(authRequest("/auth/v1/token?grant_type=password", input), normalized);
            boolean accepted;
            synchronized (authLock) {
                accepted = !closed && generation == authGeneration;
                if (accepted) {
                    session = authenticated;
                    scheduleRefresh(authenticated, generation);
                }
            }
            if (!accepted) {
                revokeQuietly(authenticated);
                throw expired();
            }
            return null;
        });
    }

    public boolean isLoggedIn() { return !closed && session != null; }
    public String currentEmail() { Session current = session; return current == null ? "" : current.email(); }
    public long sessionGeneration() { return authGeneration; }

    /** Clears local state immediately; revokes only this client's Supabase Auth session. */
    public CompletableFuture<Void> logout() {
        Session previous;
        synchronized (authLock) {
            previous = session;
            ++authGeneration;
            session = null;
            refreshFlight = null;
            cancelRefresh();
        }
        realtime.unsubscribe();
        if (previous == null) return CompletableFuture.completedFuture(null);
        return CompletableFuture.supplyAsync(() -> {
            try {
                exchange("POST", "/auth/v1/logout?scope=local", json.createObjectNode(), previous.accessToken(), false);
            } catch (ApiException error) {
                if (error.status() != 401 && error.status() != 403) throw error;
            }
            return null;
        }, workers);
    }

    /** Dock reuses POS Auth; reads never claim or dispatch a command. */
    public CompletableFuture<JsonNode> dockCards() {
        return dockRequest("GET", "dock_card_status?select=card_id,current_bill_id,active_cap_command_id,picked_up_cap_id,needs_check,present,rf_online,alarm,servo_busy,servo_calibrated,age_us,fault,last_return_cap_id&dock_id=eq.DOCK_01&order=card_id", null);
    }

    public CompletableFuture<JsonNode> dockCommand(UUID commandId) {
        Objects.requireNonNull(commandId);
        return dockRequest("GET", "dock_commands_simple?command_id=eq." + commandId, null);
    }

    public CompletableFuture<JsonNode> submitDockCommand(UUID commandId, int cardId, vn.pos.dock.DockTransport.Op op, UUID billId) {
        Objects.requireNonNull(commandId);
        Objects.requireNonNull(op);
        ObjectNode body = json.createObjectNode().put("p_command_id", commandId.toString())
                .put("p_card_id", cardId).put("p_op", op.name());
        if (billId == null) body.putNull("p_bill_id"); else body.put("p_bill_id", billId.toString());
        return dockRequest("POST", "rpc/rpc_dock_simple_submit", body);
    }

    public CompletableFuture<JsonNode> confirmDockCard(int cardId, UUID expectedCapId) {
        ObjectNode body = json.createObjectNode().put("p_card_id", cardId);
        if (expectedCapId == null) body.putNull("p_expected_cap_id"); else body.put("p_expected_cap_id", expectedCapId.toString());
        return dockRequest("POST", "rpc/rpc_dock_simple_confirm_card", body);
    }

    public CompletableFuture<JsonNode> resetDockCards(UUID expected1, UUID expected2, UUID commandId) {
        ObjectNode body = json.createObjectNode().put("p_expected_cap_1", Objects.toString(expected1, null))
                .put("p_expected_cap_2", Objects.toString(expected2, null))
                .put("p_command_id", commandId.toString());
        return dockRequest("POST", "rpc/rpc_dock_simple_reset_cards", body);
    }

    private CompletableFuture<JsonNode> dockRequest(String method, String path, JsonNode body) {
        long generation = authGeneration; // An old queued request must never borrow a subsequent login.
        return async(() -> rest(method, path, body, false, generation));
    }

    public CompletableFuture<List<Category>> categories() {
        return async(() -> {
            List<Category> result = new ArrayList<>();
            for (JsonNode row : readAll("danh_muc_mon?select=id,ten,thu_tu&order=thu_tu.asc,id.asc")) result.add(category(row));
            return List.copyOf(result);
        });
    }

    /** Returns hidden rows too; visibility is a sales-view decision, not an authorization boundary. */
    public CompletableFuture<List<MenuItem>> menu() {
        return async(() -> {
            List<MenuItem> result = new ArrayList<>();
            for (JsonNode row : readAll("mon?select=ma_mon,id_danh_muc,ten,gia,anh,hien&order=ma_mon.asc")) result.add(item(row));
            return List.copyOf(result);
        });
    }

    public CompletableFuture<List<OrderDetail>> activeOrders() {
        return async(() -> {
            List<OrderDetail> result = new ArrayList<>();
            for (JsonNode row : readAll("bill?select=" + encode(DETAIL_FIELDS)
                    + "&trang_thai=in.(DA_THANH_TOAN,BEP_DA_XONG)&order=thanh_toan_luc.asc,id.asc")) {
                result.add(orderDetail(row));
            }
            result.sort(Comparator.comparing((OrderDetail value) -> !"BEP_DA_XONG".equals(value.order().status()))
                    .thenComparing(value -> value.order().createdAt()).thenComparing(value -> value.order().id()));
            return List.copyOf(result);
        });
    }

    public CompletableFuture<List<Order>> history(LocalDate date, String search, int page, int pageSize) {
        return async(() -> {
            if (date == null || page < 0 || pageSize < 1 || pageSize > 200) throw invalid("Ngày hoặc phân trang không hợp lệ.");
            long offset = (long) page * pageSize;
            String query = "bill?select=" + encode(BILL_FIELDS)
                    + "&tao_luc=gte." + encode(date.atStartOfDay(VIETNAM).toInstant().toString())
                    + "&tao_luc=lt." + encode(date.plusDays(1).atStartOfDay(VIETNAM).toInstant().toString())
                    + "&order=tao_luc.desc,id.desc&limit=" + pageSize + "&offset=" + offset;
            String term = search == null ? "" : search.strip();
            if (!term.isEmpty()) {
                if (term.length() > 200) throw invalid("Mã tìm kiếm quá dài.");
                if (term.matches("(?i)DH[0-9]{8}-[0-9]+")) {
                    query += "&ma_don=eq." + encode(term.toUpperCase(java.util.Locale.ROOT));
                } else {
                    String pattern = term.replace("\\", "\\\\").replace("%", "\\%")
                            .replace("_", "\\_").replace("*", "\\%").replace("\"", "\\\"");
                    query += "&ma_don=ilike." + encode("\"%" + pattern + "%\"");
                }
            }
            List<Order> result = new ArrayList<>();
            for (JsonNode row : array(rest("GET", query, null, false))) result.add(order(row));
            return List.copyOf(result);
        });
    }

    public CompletableFuture<OrderDetail> detail(String orderId) {
        return async(() -> {
            requireUuid(orderId, "Mã định danh đơn không hợp lệ.");
            JsonNode rows = array(rest("GET", "bill?select=" + encode(DETAIL_FIELDS) + "&id=eq." + encode(orderId) + "&limit=1", null, false));
            if (rows.isEmpty()) throw new ApiException(404, "ORDER_NOT_FOUND", "Không tìm thấy đơn hoặc không có quyền đọc.", false);
            return orderDetail(rows.get(0));
        });
    }

    public CompletableFuture<PaymentResult> pay(UUID confirmation, List<OrderLine> lines, String note) {
        // Copy before dispatch, so changing a UI collection cannot mutate an in-flight confirmation.
        final List<OrderLine> snapshot;
        try { snapshot = List.copyOf(lines); }
        catch (RuntimeException error) { return CompletableFuture.failedFuture(invalid("Danh sách món không hợp lệ.")); }
        return async(() -> {
            if (confirmation == null) throw invalid("Thiếu mã xác nhận thanh toán.");
            validateSnapshot(snapshot, note);
            ObjectNode body = json.createObjectNode().put("p_ma_xac_nhan", confirmation.toString())
                    .put("p_ghi_chu", note).putNull("p_ma_the");
            ArrayNode items = body.putArray("p_mon");
            for (OrderLine line : snapshot) items.addObject().put("ma_mon", line.code()).put("ten_mon", line.name())
                    .put("don_gia", line.price()).put("so_luong", line.quantity());
            JsonNode response = rest("POST", "rpc/rpc_xac_nhan_thanh_toan", body, true);
            try {
                PaymentResult result = new PaymentResult(text(response, "id_bill"), text(response, "ma_don"),
                        UUID.fromString(text(response, "ma_xac_nhan")), money(response, "tong_tien"),
                        text(response, "ghi_chu"), lines(response.get("mon")));
                if (!confirmation.equals(result.confirmation()) || !result.note().equals(note)
                        || !sameSnapshot(snapshot, result.lines())) throw invalidResponse(true);
                BigDecimal expected = snapshot.stream().map(line -> line.price().multiply(BigDecimal.valueOf(line.quantity())))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                if (expected.compareTo(result.total()) != 0) throw invalidResponse(true);
                return result;
            } catch (RuntimeException error) {
                throw invalidResponse(true);
            }
        });
    }

    public CompletableFuture<Void> complete(String orderCode) {
        return async(() -> {
            requireText(orderCode, 100, "Mã đơn không hợp lệ.");
            rest("POST", "rpc/rpc_hoan_tat_don", json.createObjectNode().put("p_ma_don", orderCode), false);
            return null;
        });
    }

    public CompletableFuture<Category> saveCategory(String id, String name, int order) {
        return async(() -> {
            requireText(name, 200, "Tên danh mục phải có 1–200 ký tự.");
            if (order < 0) throw invalid("Thứ tự danh mục không được âm.");
            if (id != null) requireUuid(id, "Mã danh mục không hợp lệ.");
            ObjectNode body = json.createObjectNode().put("p_ten", name).put("p_thu_tu", order);
            if (id == null) body.putNull("p_id"); else body.put("p_id", id);
            try {
                return category(rest("POST", "rpc/rpc_luu_danh_muc", body, false));
            } catch (ApiException failure) {
                if (id == null && "INVALID_RESPONSE".equals(failure.code())) throw categoryUnknown();
                throw failure;
            }
        });
    }

    public CompletableFuture<MenuItem> saveItem(MenuItem value) {
        return async(() -> {
            if (value == null) throw invalid("Món không hợp lệ.");
            requireText(value.code(), 64, "Mã món phải có 1–64 ký tự.");
            requireText(value.name(), 200, "Tên món phải có 1–200 ký tự.");
            requireUuid(value.categoryId(), "Vui lòng chọn danh mục hợp lệ.");
            requireMoney(value.price());
            if (value.image() != null && value.image().codePointCount(0, value.image().length()) > 2048) throw invalid("Đường dẫn ảnh quá dài.");
            ObjectNode body = json.createObjectNode().put("p_ma_mon", value.code()).put("p_id_danh_muc", value.categoryId())
                    .put("p_ten", value.name()).put("p_gia", value.price()).put("p_hien", value.visible());
            if (value.image() == null) body.putNull("p_anh"); else body.put("p_anh", value.image());
            return item(rest("POST", "rpc/rpc_luu_mon", body, false));
        });
    }

    public CompletableFuture<Void> subscribe(Runnable onChange, Consumer<String> onStatus) {
        if (closed) return CompletableFuture.failedFuture(closedError());
        return realtime.subscribe(Objects.requireNonNull(onChange), Objects.requireNonNull(onStatus));
    }
    public void unsubscribe() { realtime.unsubscribe(); }

    @Override public void close() {
        synchronized (authLock) {
            if (closed) return;
            closed = true;
        }
        CompletableFuture<Void> ending = logout();
        scheduler.shutdownNow();
        ending.whenComplete((ignored, error) -> {
            workers.shutdown();
            http.shutdown();
        });
    }

    private <T> CompletableFuture<T> async(Supplier<T> operation) {
        if (closed) return CompletableFuture.failedFuture(closedError());
        return CompletableFuture.supplyAsync(operation, workers);
    }

    private List<JsonNode> readAll(String query) {
        List<JsonNode> rows = new ArrayList<>();
        for (long offset = 0; ; offset += READ_BATCH) {
            JsonNode batch = array(rest("GET", query + "&limit=" + READ_BATCH + "&offset=" + offset, null, false));
            batch.forEach(rows::add);
            if (batch.size() < READ_BATCH) return rows;
        }
    }

    private JsonNode rest(String method, String path, JsonNode body, boolean payment) {
        return rest(method, path, body, payment, authGeneration);
    }

    private JsonNode rest(String method, String path, JsonNode body, boolean payment, long generation) {
        Session current = usableSession(false, null).join();
        if (generation != authGeneration) throw expired();
        try {
            return exchange(method, "/rest/v1/" + path, body, current.accessToken(), payment);
        } catch (ApiException error) {
            if (error.status() != 401) throw error;
            Session refreshed = usableSession(true, current).join();
            if (generation != authGeneration) throw expired();
            return exchange(method, "/rest/v1/" + path, body, refreshed.accessToken(), payment);
        }
    }

    private String accessToken() { return usableSession(false, null).join().accessToken(); }

    private void revokeQuietly(Session previous) {
        if (previous == null) return;
        try { exchange("POST", "/auth/v1/logout?scope=local", json.createObjectNode(), previous.accessToken(), false); }
        catch (RuntimeException ignored) { /* Token remains discarded locally even if offline. */ }
    }

    /** Single-flight refresh, including rotation. No HTTP operation is performed under authLock. */
    private CompletableFuture<Session> usableSession(boolean force, Session observed) {
        synchronized (authLock) {
            Session current = session;
            if (closed || current == null) return CompletableFuture.failedFuture(expired());
            if ((!force || (observed != null && observed != current))
                    && current.expiresAt().isAfter(Instant.now().plusSeconds(60))) return CompletableFuture.completedFuture(current);
            if (refreshFlight != null) return refreshFlight;
            long generation = authGeneration;
            CompletableFuture<Session> flight = new CompletableFuture<>();
            refreshFlight = flight;
            workers.execute(() -> {
                try {
                    Session renewed = parseSession(authRequest("/auth/v1/token?grant_type=refresh_token",
                            json.createObjectNode().put("refresh_token", current.refreshToken())), current.email());
                    synchronized (authLock) {
                        if (closed || generation != authGeneration || session != current) throw expired();
                        session = renewed;
                        scheduleRefresh(renewed, generation);
                        if (refreshFlight == flight) refreshFlight = null;
                        realtime.accessToken(renewed.accessToken());
                    }
                    flight.complete(renewed);
                } catch (RuntimeException failure) {
                    ApiException safe = unwrap(failure);
                    synchronized (authLock) {
                        if (refreshFlight == flight) refreshFlight = null;
                        if (generation == authGeneration && session == current) {
                            if (safe.status() == 400 || safe.status() == 401 || safe.status() == 403) {
                                session = null;
                                ++authGeneration;
                                cancelRefresh();
                                realtime.sessionExpired();
                            } else if (!closed) {
                                cancelRefresh();
                                refreshTimer = scheduler.schedule(() -> usableSession(true, current), 10, TimeUnit.SECONDS);
                            }
                        }
                    }
                    flight.completeExceptionally(safe);
                }
            });
            return flight;
        }
    }

    private void scheduleRefresh(Session current, long generation) {
        cancelRefresh();
        long delay = Math.max(1, Duration.between(Instant.now(), current.expiresAt().minusSeconds(60)).getSeconds());
        refreshTimer = scheduler.schedule(() -> {
            synchronized (authLock) { if (generation != authGeneration || session != current || closed) return; }
            usableSession(true, current);
        }, delay, TimeUnit.SECONDS);
    }

    private void cancelRefresh() { if (refreshTimer != null) { refreshTimer.cancel(false); refreshTimer = null; } }

    private Session parseSession(JsonNode data, String expectedEmail) {
        try {
            String actualEmail = text(data.path("user"), "email");
            if (!actualEmail.equalsIgnoreCase(expectedEmail)) throw expired();
            long expiresIn = data.path("expires_in").asLong(0);
            Instant expiration = data.hasNonNull("expires_at") ? Instant.ofEpochSecond(data.get("expires_at").longValue())
                    : Instant.now().plusSeconds(expiresIn);
            if (!expiration.isAfter(Instant.now())) throw expired();
            return new Session(text(data, "access_token"), text(data, "refresh_token"), expiration, actualEmail);
        } catch (RuntimeException error) { throw invalidResponse(false); }
    }

    private JsonNode authRequest(String path, JsonNode body) { return exchange("POST", path, body, null, false); }

    private JsonNode exchange(String method, String path, JsonNode body, String token, boolean payment) {
        boolean categoryCreate = "/rest/v1/rpc/rpc_luu_danh_muc".equals(path)
                && body != null && body.path("p_id").isNull();
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(endpoint(path)).timeout(TIMEOUT)
                    .header("apikey", config.publishableKey()).header("Accept", "application/json");
            if (token != null) request.header("Authorization", "Bearer " + token);
            if (body != null) request.header("Content-Type", "application/json");
            request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8));
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status < 200 || status >= 300) throw responseError(status, response.body(), payment);
            if (response.body().isBlank()) return json.nullNode();
            JsonNode parsed = json.readTree(response.body());
            if (parsed == null) throw invalidResponse(payment);
            return parsed;
        } catch (ApiException error) {
            if (categoryCreate && (error.status() >= 500 || error.status() == 408
                    || "INVALID_RESPONSE".equals(error.code()))) throw categoryUnknown();
            throw error;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw categoryCreate ? categoryUnknown() : networkError(payment);
        } catch (IOException error) { throw categoryCreate ? categoryUnknown() : networkError(payment); }
        catch (RuntimeException error) { throw categoryCreate ? categoryUnknown() : invalidResponse(payment); }
    }

    private URI endpoint(String path) {
        String base = config.url().toString();
        return URI.create((base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + path);
    }

    private ApiException responseError(int status, String body, boolean payment) {
        String serverCode = "";
        String serverMessage = "";
        try {
            JsonNode response = json.readTree(body);
            serverCode = response.path("code").asText("");
            serverMessage = response.path("message").asText("");
            if (serverCode.isEmpty()) serverCode = response.path("error_code").asText("");
        } catch (IOException | RuntimeException ignored) { /* Raw responses never reach UI or logs. */ }
        boolean unknown = payment && (status >= 500 || status == 408);
        if (unknown) return new ApiException(status, "PAYMENT_OUTCOME_UNKNOWN", "Chưa xác định kết quả thanh toán. Giữ nguyên đơn và thử lại cùng mã xác nhận.", true);
        String message = switch (serverMessage) {
            case "CONFIRMATION_PAYLOAD_CONFLICT" -> "Mã xác nhận đã dùng cho nội dung khác. Không thay đổi hoặc tạo lại thanh toán này.";
            case "APP_ROLE_FORBIDDEN" -> "Tài khoản không có quyền thực hiện thao tác này.";
            case "ORDER_NOT_FOUND" -> "Không tìm thấy đơn.";
            case "CATEGORY_NOT_FOUND" -> "Không tìm thấy danh mục.";
            case "ORDER_NOT_READY_FOR_COMPLETION" -> "Chỉ hoàn tất sau khi bếp đã làm xong. Vui lòng tải lại đơn.";
            case "INVALID_PAYMENT_INPUT", "INVALID_ITEM_FIELDS", "INVALID_ITEM_TEXT", "INVALID_ITEM_AMOUNT", "DUPLICATE_ITEM_CODE", "TOTAL_OUT_OF_RANGE" -> "Nội dung thanh toán không hợp lệ. Kiểm tra món, số lượng và tổng tiền.";
            case "INVALID_CATEGORY" -> "Danh mục không hợp lệ.";
            case "INVALID_MENU_ITEM" -> "Thông tin món không hợp lệ.";
            case "DOCK_INVALID_COMMAND", "DOCK_INVALID_CARD" -> "Lệnh hoặc ID thẻ dock không hợp lệ.";
            case "DOCK_COMMAND_PAYLOAD_CONFLICT" -> "UUID dock đã dùng cho nội dung khác; không tạo lại lệnh.";
            case "DOCK_BILL_NOT_FOUND" -> "Không tìm thấy đơn để gắn thẻ.";
            case "DOCK_BILL_NOT_ELIGIBLE" -> "Cấp thẻ cần đơn đã thanh toán, bếp đã nhận và chưa kết thúc.";
            case "DOCK_KITCHEN_NOT_DONE" -> "Chỉ Gọi sau khi bếp đã xong.";
            case "DOCK_NOT_PROVISIONED" -> "Dock chưa có hai hàng cấu hình simple; không ảnh hưởng bán hàng.";
            case "DOCK_CARD_NOT_READY" -> "Khe đích chưa đủ presence/RF/alarm/servo/hiệu chuẩn hoặc snapshot quá cũ.";
            case "DOCK_BILL_MAPPING_MISMATCH" -> "Thẻ đã đổi liên kết đơn; đọc lại trước thao tác.";
            case "DOCK_CAP_CAS_MISMATCH" -> "CAP đã đổi sau khi mở xác nhận; kiểm tra lại đúng thẻ/CAP.";
            case "DOCK_MANUAL_CHECK_NOT_SAFE" -> "Khe cần có thẻ, thẻ ngừng rung và servo đứng yên theo dữ liệu trong 5 giây gần nhất.";
            case "DOCK_CAP_STILL_IN_FLIGHT" -> "CAP còn trong ngân sách thực thi 30s; chưa được xác nhận ngoại lệ.";
            case "DOCK_COMMAND_STILL_IN_FLIGHT" -> "Dock còn lệnh chờ hoặc vừa gửi (Cấp/Gọi/Dừng). Chờ lệnh kết thúc rồi đặt lại.";
            default -> status == 401 ? "Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại."
                    : status == 403 ? "Tài khoản không có quyền thực hiện thao tác này."
                    : status == 429 ? "Quá nhiều yêu cầu. Vui lòng chờ rồi thử lại."
                    : status >= 500 ? "Máy chủ tạm thời không xử lý được. Vui lòng thử lại."
                    : status == 400 && ("invalid_credentials".equals(serverCode) || "Invalid login credentials".equals(serverMessage))
                        ? "Email hoặc mật khẩu không đúng."
                    : "Yêu cầu bị từ chối. Kiểm tra dữ liệu hoặc quyền tài khoản.";
        };
        // Only known symbolic identifiers can escape the transport layer.
        String code = switch (serverMessage) {
            case "CONFIRMATION_PAYLOAD_CONFLICT", "APP_ROLE_FORBIDDEN", "ORDER_NOT_FOUND", "CATEGORY_NOT_FOUND",
                 "ORDER_NOT_READY_FOR_COMPLETION", "INVALID_PAYMENT_INPUT", "INVALID_ITEM_FIELDS", "INVALID_ITEM_TEXT",
                 "INVALID_ITEM_AMOUNT", "DUPLICATE_ITEM_CODE", "TOTAL_OUT_OF_RANGE", "INVALID_CATEGORY", "INVALID_MENU_ITEM" -> serverMessage;
            case "DOCK_INVALID_COMMAND", "DOCK_INVALID_CARD", "DOCK_COMMAND_PAYLOAD_CONFLICT",
                 "DOCK_BILL_NOT_FOUND", "DOCK_BILL_NOT_ELIGIBLE", "DOCK_KITCHEN_NOT_DONE", "DOCK_NOT_PROVISIONED",
                 "DOCK_CARD_NOT_READY", "DOCK_BILL_MAPPING_MISMATCH", "DOCK_CAP_CAS_MISMATCH",
                 "DOCK_MANUAL_CHECK_NOT_SAFE", "DOCK_CAP_STILL_IN_FLIGHT", "DOCK_COMMAND_STILL_IN_FLIGHT" -> serverMessage;
            default -> switch (serverCode) {
                case "42501", "22023", "55000", "P0002", "23503", "23505", "invalid_credentials", "email_not_confirmed",
                     "refresh_token_not_found", "refresh_token_already_used", "over_request_rate_limit", "PGRST301", "PGRST303" -> serverCode;
                default -> "HTTP_" + status;
            };
        };
        return new ApiException(status, code, message, false);
    }

    private static Category category(JsonNode row) { return new Category(text(row, "id"), text(row, "ten"), integer(row, "thu_tu")); }
    private static MenuItem item(JsonNode row) {
        if (!row.path("hien").isBoolean()) throw invalidResponse(false);
        return new MenuItem(text(row, "ma_mon"), text(row, "id_danh_muc"), text(row, "ten"), money(row, "gia"), nullableText(row, "anh"), row.get("hien").booleanValue());
    }
    private static Order order(JsonNode row) {
        return new Order(text(row, "id"), text(row, "ma_don"), text(row, "ma_xac_nhan"), text(row, "ghi_chu"),
                money(row, "tong_tien"), text(row, "trang_thai"), requiredInstant(row, "tao_luc"), instant(row, "thanh_toan_luc"),
                instant(row, "hoan_tat_luc"), row.hasNonNull("ma_the") ? integer(row, "ma_the") : null);
    }
    private static OrderDetail orderDetail(JsonNode row) {
        JsonNode progress = row.get("tien_trinh_bep");
        if (progress != null && progress.isArray()) {
            if (progress.size() > 1) throw invalidResponse(false);
            progress = progress.isEmpty() ? null : progress.get(0);
        }
        Progress mapped = progress == null || progress.isNull() ? null : new Progress(text(progress, "ma_don"),
                instant(progress, "bep_nhan_luc"), instant(progress, "bep_xong_luc"), instant(progress, "ket_thuc_luc"),
                longInteger(progress, "phien_ban"));
        return new OrderDetail(order(row), lines(row.get("chi_tiet_bill")), mapped);
    }
    private static List<OrderLine> lines(JsonNode node) {
        List<OrderLine> result = new ArrayList<>();
        for (JsonNode row : array(node)) result.add(new OrderLine(text(row, "ma_mon"), text(row, "ten_mon"), money(row, "don_gia"), integer(row, "so_luong")));
        result.sort(Comparator.comparing(OrderLine::code));
        return List.copyOf(result);
    }
    private static JsonNode array(JsonNode node) { if (node == null || !node.isArray()) throw invalidResponse(false); return node; }
    private static String text(JsonNode row, String key) {
        JsonNode value = row.get(key);
        if (value == null || !value.isTextual()) throw invalidResponse(false);
        return value.textValue();
    }
    private static String nullableText(JsonNode row, String key) { return row.hasNonNull(key) ? text(row, key) : null; }
    private static BigDecimal money(JsonNode row, String key) {
        JsonNode value = row.get(key);
        if (value == null || !value.isNumber()) throw invalidResponse(false);
        return value.decimalValue();
    }
    private static int integer(JsonNode row, String key) {
        JsonNode value = row.get(key);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) throw invalidResponse(false);
        return value.intValue();
    }
    private static long longInteger(JsonNode row, String key) {
        JsonNode value = row.get(key);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) throw invalidResponse(false);
        return value.longValue();
    }
    private static Instant instant(JsonNode row, String key) {
        if (!row.hasNonNull(key)) return null;
        try { return java.time.OffsetDateTime.parse(text(row, key)).toInstant(); }
        catch (RuntimeException error) { throw invalidResponse(false); }
    }
    private static Instant requiredInstant(JsonNode row, String key) { Instant result = instant(row, key); if (result == null) throw invalidResponse(false); return result; }
    private static void requireText(String text, int maximum, String message) {
        if (text == null || text.isBlank() || text.codePointCount(0, text.length()) > maximum) throw invalid(message);
    }
    private static void requireUuid(String value, String message) {
        try { if (value == null || !UUID.fromString(value).toString().equalsIgnoreCase(value)) throw invalid(message); }
        catch (IllegalArgumentException error) { throw invalid(message); }
    }
    private static void requireMoney(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.compareTo(MAX_MONEY) > 0 || value.stripTrailingZeros().scale() > 0)
            throw invalid("Giá phải là số nguyên đồng từ 0 đến 999.999.999.999.");
    }
    private static void validateSnapshot(List<OrderLine> lines, String note) {
        if (lines.isEmpty() || lines.size() > 200) throw invalid("Đơn cần từ 1 đến 200 món khác nhau.");
        if (note == null || note.codePointCount(0, note.length()) > 2000) throw invalid("Ghi chú tối đa 2.000 ký tự.");
        HashSet<String> codes = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (OrderLine line : lines) {
            requireText(line.code(), 64, "Mã món không hợp lệ.");
            requireText(line.name(), 200, "Tên món không hợp lệ.");
            requireMoney(line.price());
            if (line.quantity() < 1 || line.quantity() > 9999) throw invalid("Số lượng phải từ 1 đến 9.999.");
            if (!codes.add(line.code())) throw invalid("Món trùng mã phải được gộp số lượng trước khi thanh toán.");
            total = total.add(line.price().multiply(BigDecimal.valueOf(line.quantity())));
        }
        if (total.compareTo(MAX_MONEY) > 0) throw invalid("Tổng tiền vượt giới hạn cho phép.");
    }
    static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"); }
    private static ApiException invalid(String message) { return new ApiException(0, "INVALID_INPUT", message, false); }
    private static ApiException expired() { return new ApiException(401, "SESSION_EXPIRED", "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.", false); }
    private static ApiException closedError() { return new ApiException(0, "CLIENT_CLOSED", "Kết nối đã đóng.", false); }
    private static ApiException invalidResponse(boolean payment) { return new ApiException(0, "INVALID_RESPONSE", payment
            ? "Chưa xác định kết quả thanh toán do phản hồi không hợp lệ. Giữ nguyên đơn và thử lại cùng mã xác nhận."
            : "Phản hồi máy chủ không hợp lệ. Vui lòng tải lại dữ liệu.", payment); }
    private static ApiException networkError(boolean payment) { return new ApiException(0, payment ? "PAYMENT_OUTCOME_UNKNOWN" : "NETWORK_ERROR", payment
            ? "Chưa xác định kết quả thanh toán do mất kết nối. Giữ nguyên đơn và thử lại cùng mã xác nhận."
            : "Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.", payment); }
    private static ApiException categoryUnknown() {
        return new ApiException(0, "CATEGORY_OUTCOME_UNKNOWN",
                "Chưa xác định danh mục đã được tạo. Đọc lại danh sách trước khi tạo lần nữa.", true);
    }
    private static ApiException unwrap(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        return failure instanceof ApiException error ? error : networkError(false);
    }
}
