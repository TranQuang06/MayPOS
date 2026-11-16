package vn.pos.serial;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import vn.pos.core.Domain.OrderLine;
import vn.pos.ui.Cart;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Pure projection of the active bill, never a kitchen/history order. */
public final class BillProjection {
    private static final ObjectMapper JSON = new ObjectMapper();
    // Portrait TFT: (240 px - 2 * 8 px margins) / 8 px per glyph.
    private static final int DETAIL_COLUMNS = 28;
    private BillProjection() { }

    public record Screen(String title, String status, String total, int page, int pages, List<String> lines) {
        public Screen {
            title = header(title); status = header(status); total = header(total);
            lines = List.copyOf(lines);
            if (page < 1 || page > pages || pages > 65535 || lines.size() > 10)
                throw new IllegalArgumentException("Invalid TFT page");
            for (String line : lines) {
                if (!line.equals(clean(line)) || points(line) > DETAIL_COLUMNS)
                    throw new IllegalArgumentException("Invalid TFT line");
            }
        }
        public byte[] payload() {
            try {
                byte[] bytes = JSON.writeValueAsBytes(this);
                if (bytes.length > UartProtocol.MAX_PAYLOAD) throw new IllegalArgumentException("TFT payload exceeds limit");
                return bytes;
            } catch (JsonProcessingException failure) {
                throw new IllegalArgumentException("Cannot encode TFT screen", failure);
            }
        }
    }

    public record Snapshot(String title, String status, String total, List<String> lines) {
        public Snapshot {
            title = header(title); status = header(status); total = header(total);
            lines = List.copyOf(lines);
            if (lines.size() > 655350) throw new IllegalArgumentException("Too many TFT pages");
            for (String line : lines)
                if (!line.equals(clean(line)) || points(line) > DETAIL_COLUMNS) throw new IllegalArgumentException("Invalid TFT line");
        }
        public int pages() { return Math.max(1, (lines.size() + 9) / 10); }
        public Screen screen(int index) {
            if (index < 0 || index >= pages()) throw new IndexOutOfBoundsException(index);
            int start = Math.min(index * 10, lines.size());
            return new Screen(title, status, total, index + 1, pages(), lines.subList(start, Math.min(start + 10, lines.size())));
        }
    }

    public static Snapshot waiting() {
        return new Snapshot("MayPos", "Chờ đơn mới", "0 VND", List.of("Xin kính chào!"));
    }

    /** Capture only on the Cart owner thread (JavaFX); returned data is immutable. */
    public static Snapshot from(Cart cart) {
        Objects.requireNonNull(cart);
        if (cart.isEmpty()) return waiting();
        boolean paid = cart.state() == Cart.State.PAID;
        var receipt = cart.receipt();
        List<OrderLine> items = paid ? receipt.lines() : cart.lines();
        String note = paid ? receipt.note() : cart.note();
        List<String> display = new ArrayList<>();
        for (OrderLine item : items) {
            append(display, item.quantity() + " x " + item.name());
        }
        if (note != null && !note.isEmpty()) {
            display.add("Ghi chú:");
            // Preserve paragraph boundaries as well as every printable code point.
            for (String paragraph : note.split("\\r\\n|\\r|\\n", -1)) append(display, paragraph);
        }
        String status = switch (cart.state()) {
            case DRAFT -> "Đang chọn món";
            case PENDING -> "Đang xác nhận";
            case UNKNOWN -> "Chưa rõ thanh toán";
            case PAID -> "Đã thanh toán";
        };
        return new Snapshot(paid ? receipt.code() : "Hóa đơn tạm", status,
                money(paid ? receipt.total() : cart.total()), display);
    }

    public static String money(BigDecimal value) {
        String digits = value.toBigIntegerExact().toString();
        if (value.signum() < 0 || value.compareTo(Cart.MAX_MONEY) > 0)
            throw new IllegalArgumentException("Money outside VND range");
        StringBuilder result = new StringBuilder(digits.length() + 8);
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) result.append('.');
            result.append(digits.charAt(i));
        }
        return result.append(" VND").toString();
    }

    private static void append(List<String> lines, String text) {
        String normalized = clean(text);
        if (normalized.isEmpty()) { lines.add(""); return; }
        int remaining = points(normalized);
        for (int start = 0; start < normalized.length();) {
            int count = Math.min(DETAIL_COLUMNS, remaining);
            int end = normalized.offsetByCodePoints(start, count);
            lines.add(normalized.substring(start, end)); start = end; remaining -= count;
        }
    }
    private static String header(String value) {
        String text = clean(Objects.requireNonNull(value));
        return points(text) <= 40 ? text : text.substring(0, text.offsetByCodePoints(0, 40));
    }
    private static int points(String value) { return value.codePointCount(0, value.length()); }
    private static String clean(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFC);
        StringBuilder result = new StringBuilder(normalized.length());
        normalized.codePoints().forEach(cp -> result.appendCodePoint(
                Character.isISOControl(cp) ? ' ' : cp >= 0xd800 && cp <= 0xdfff ? '?' : cp));
        return result.toString();
    }
}
