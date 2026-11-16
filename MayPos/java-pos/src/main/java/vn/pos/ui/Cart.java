package vn.pos.ui;

import vn.pos.core.Domain.MenuItem;
import vn.pos.core.Domain.OrderLine;
import vn.pos.core.Domain.PaymentResult;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** RAM-only bill. A payment with an uncertain outcome cannot be edited or abandoned. */
public final class Cart {
    public enum State { DRAFT, PENDING, UNKNOWN, PAID }
    public record Payment(UUID confirmation, List<OrderLine> lines, String note) {
        public Payment { lines = List.copyOf(lines); }
    }
    public static final BigDecimal MAX_MONEY = new BigDecimal("999999999999");
    private final LinkedHashMap<String, OrderLine> lines = new LinkedHashMap<>();
    private String note = "";
    private State state = State.DRAFT;
    private Payment payment;
    private PaymentResult receipt;
    private boolean uncertain;

    public State state() { return state; }
    public List<OrderLine> lines() { return List.copyOf(lines.values()); }
    public String note() { return note; }
    public boolean isEmpty() { return lines.isEmpty(); }
    public boolean isEditable() { return state == State.DRAFT; }
    public Payment payment() { return payment; }
    public PaymentResult receipt() { return receipt; }
    public BigDecimal total() { return total(lines.values()); }

    public void add(MenuItem item) {
        editable();
        Objects.requireNonNull(item);
        if (!item.visible()) throw new IllegalArgumentException("Món này đang ẩn.");
        OrderLine previous = lines.get(item.code());
        if (previous != null) {
            setQuantity(item.code(), previous.quantity() + 1);
            return;
        }
        if (lines.size() >= 200) throw new IllegalArgumentException("Một đơn tối đa 200 món khác nhau.");
        text(item.code(), 64, "Mã món");
        text(item.name(), 200, "Tên món");
        money(item.price());
        OrderLine line = new OrderLine(item.code(), item.name(), item.price(), 1);
        withinTotal(total().add(item.price()));
        lines.put(item.code(), line);
    }

    public void setQuantity(String code, int quantity) {
        editable();
        if (quantity < 1 || quantity > 9999) throw new IllegalArgumentException("Số lượng từ 1 đến 9.999.");
        OrderLine line = Objects.requireNonNull(lines.get(code), "Không tìm thấy món trong đơn.");
        withinTotal(total().add(line.price().multiply(BigDecimal.valueOf((long) quantity - line.quantity()))));
        lines.put(code, new OrderLine(line.code(), line.name(), line.price(), quantity));
    }

    public void remove(String code) { editable(); lines.remove(code); }
    public void setNote(String value) {
        editable();
        Objects.requireNonNull(value);
        if (value.codePointCount(0, value.length()) > 2000) throw new IllegalArgumentException("Ghi chú tối đa 2.000 ký tự.");
        note = value;
    }
    public void clearDraft() {
        editable();
        lines.clear(); note = "";
    }

    /** First call freezes a UUID and payload; a retry returns the identical payload. */
    public Payment beginPayment() {
        if (state == State.UNKNOWN) { state = State.PENDING; return payment; }
        editable();
        if (isEmpty()) throw new IllegalStateException("Chọn món trước khi thanh toán.");
        payment = new Payment(UUID.randomUUID(), lines(), note);
        uncertain = false;
        state = State.PENDING;
        return payment;
    }

    public void paymentFailed(boolean outcomeUnknown) {
        if (state != State.PENDING) throw new IllegalStateException("Không có thanh toán đang chờ.");
        uncertain |= outcomeUnknown;
        state = uncertain ? State.UNKNOWN : State.DRAFT;
        if (!uncertain) payment = null;
    }

    /** Release only after the speaker has reconciled a closed session with no incoming money. */
    public void releaseUnpaidWait() {
        if (state != State.PENDING || payment == null || uncertain)
            throw new IllegalStateException("Không thể bỏ snapshot thanh toán chưa rõ.");
        payment = null;
        state = State.DRAFT;
    }

    public void paymentSucceeded(PaymentResult result) {
        Objects.requireNonNull(result);
        if (state != State.PENDING || payment == null || !payment.confirmation().equals(result.confirmation()))
            throw new IllegalStateException("Kết quả không thuộc lần thanh toán hiện tại.");
        receipt = result;
        uncertain = false;
        state = State.PAID;
    }

    public void newOrder() {
        if (state != State.PAID) throw new IllegalStateException("Chỉ mở đơn mới sau khi thanh toán đã xác nhận.");
        lines.clear(); note = ""; payment = null; receipt = null; uncertain = false; state = State.DRAFT;
    }

    private void editable() {
        if (!isEditable()) throw new IllegalStateException("Đơn đã khóa; cần xác định kết quả thanh toán trước.");
    }
    private static BigDecimal total(Iterable<OrderLine> values) {
        BigDecimal result = BigDecimal.ZERO;
        for (OrderLine line : values) result = result.add(line.price().multiply(BigDecimal.valueOf(line.quantity())));
        return result;
    }
    private static void withinTotal(BigDecimal value) {
        if (value.signum() < 0 || value.compareTo(MAX_MONEY) > 0)
            throw new IllegalArgumentException("Tổng đơn vượt giới hạn 999.999.999.999 đ.");
    }
    private static void money(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.compareTo(MAX_MONEY) > 0 || value.stripTrailingZeros().scale() > 0)
            throw new IllegalArgumentException("Giá phải là số đồng nguyên không âm, tối đa 999.999.999.999 đ.");
    }
    private static void text(String value, int max, String label) {
        if (value == null || value.isBlank() || value.codePointCount(0, value.length()) > max)
            throw new IllegalArgumentException(label + " không hợp lệ.");
    }
}
