package vn.pos.core;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Persisted menu data and immutable bill snapshots; monetary values are whole VND. */
public final class Domain {
    private Domain() { }

    public record Category(String id, String name, int order) { }
    public record MenuItem(String code, String categoryId, String name, BigDecimal price,
                           String image, boolean visible) { }
    public record OrderLine(String code, String name, BigDecimal price, int quantity) { }
    public record Order(String id, String code, String confirmation, String note, BigDecimal total,
                        String status, Instant createdAt, Instant paidAt, Instant completedAt,
                        Integer card) { }
    public record Progress(String orderCode, Instant receivedAt, Instant doneAt, Instant endedAt,
                           long version) { }
    public record OrderDetail(Order order, List<OrderLine> lines, Progress progress) {
        public OrderDetail { lines = List.copyOf(lines); }
    }
    public record PaymentResult(String orderId, String code, UUID confirmation, BigDecimal total,
                                String note, List<OrderLine> lines) {
        public PaymentResult { lines = List.copyOf(lines); }
    }
}
