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

    /** Snapshot identity ignores presentation order and numeric scale, never names/prices/quantities. */
    public static boolean sameSnapshot(List<OrderLine> left, List<OrderLine> right) {
        if (left.size() != right.size()) return false;
        boolean ordered = true;
        for (int i = 0; i < left.size(); i++) if (!sameLine(left.get(i), right.get(i))) { ordered = false; break; }
        if (ordered) return true;
        var a = new java.util.ArrayList<>(left);
        var b = new java.util.ArrayList<>(right);
        a.sort(java.util.Comparator.comparing(OrderLine::code));
        b.sort(java.util.Comparator.comparing(OrderLine::code));
        for (int i = 0; i < a.size(); i++) if (!sameLine(a.get(i), b.get(i))) return false;
        return true;
    }

    private static boolean sameLine(OrderLine a, OrderLine b) {
        return a.code().equals(b.code()) && a.name().equals(b.name()) && a.quantity() == b.quantity()
                && a.price().compareTo(b.price()) == 0;
    }
}
