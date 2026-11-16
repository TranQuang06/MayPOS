package vn.pos.serial;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import vn.pos.core.Domain.MenuItem;
import vn.pos.core.Domain.OrderLine;
import vn.pos.core.Domain.PaymentResult;
import vn.pos.ui.Cart;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BillProjectionTest {
    private static MenuItem item(String code, String name, String price) {
        return new MenuItem(code, "RAM", name, new BigDecimal(price), null, true);
    }

    @Test void all200ItemsAnd2000NoteCharactersSurviveEveryPage() throws Exception {
        Cart cart = new Cart();
        StringBuilder expected = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            String name = "Món " + i + " " + "ắ".repeat(180);
            cart.add(item("M" + i, name, "100"));
            cart.setQuantity("M" + i, 3);
            expected.append("3 x ").append(name);
        }
        cart.setNote("đ".repeat(2000));
        expected.append("Ghi chú:").append(cart.note());
        var snapshot = BillProjection.from(cart);
        List<String> reconstructed = new ArrayList<>();
        ObjectMapper json = new ObjectMapper();
        for (int page = 0; page < snapshot.pages(); page++) {
            var screen = snapshot.screen(page);
            assertEquals(page + 1, screen.page());
            assertEquals(snapshot.pages(), screen.pages());
            assertTrue(screen.lines().size() <= 10);
            assertTrue(screen.payload().length <= 4096);
            var tree = json.readTree(screen.payload());
            assertEquals(6, tree.size());
            assertEquals("60.000 VND", tree.get("total").asText());
            for (String line : screen.lines()) {
                assertTrue(line.codePointCount(0, line.length()) <= 28);
                reconstructed.add(line);
            }
        }
        assertEquals(snapshot.lines(), reconstructed);
        assertEquals(expected.toString(), String.join("", reconstructed));
    }

    @Test void portraitDetailUsesAll28CellsBeforeWrappingWithoutDroppingThe29th() {
        Cart cart = new Cart();
        cart.add(item("A", "ắ".repeat(25), "1000"));
        var snapshot = BillProjection.from(cart);
        assertEquals(List.of("1 x " + "ắ".repeat(24), "ắ"), snapshot.lines());
        assertEquals(snapshot.lines(), snapshot.screen(0).lines());
        assertThrows(IllegalArgumentException.class, () ->
                new BillProjection.Screen("Bill", "Chờ", "0 VND", 1, 1, List.of("ắ".repeat(29))));
    }

    @Test void normalizesVietnameseAndNeverSplitsSupplementaryCodePoints() throws Exception {
        Cart cart = new Cart();
        String decomposed = Normalizer.normalize("Cà phê sữa ĐẶC BIỆT", Normalizer.Form.NFD);
        cart.add(item("CF", decomposed, "30000"));
        cart.setNote("🍜".repeat(23) + "\nKhông\tđường\u0000.");
        var snapshot = BillProjection.from(cart);
        assertTrue(String.join("", snapshot.lines()).contains("Cà phê sữa ĐẶC BIỆT"));
        assertTrue(String.join("", snapshot.lines()).contains("🍜".repeat(23)));
        assertTrue(snapshot.lines().contains("Không đường ."));
        for (String line : snapshot.lines()) {
            assertTrue(Normalizer.isNormalized(line, Normalizer.Form.NFC));
            assertTrue(line.codePoints().noneMatch(cp -> cp >= 0xd800 && cp <= 0xdfff));
        }
        var transmittedLines = new ObjectMapper().readTree(snapshot.screen(0).payload()).get("lines");
        StringBuilder received = new StringBuilder();
        transmittedLines.forEach(line -> received.append(line.asText()));
        assertTrue(received.toString().contains("🍜".repeat(23)));
        assertTrue(received.toString().contains("Cà phê sữa ĐẶC BIỆT"));
    }

    @Test void pendingUnknownAndPaidUseOnlyCorrectPaymentTruth() {
        Cart cart = new Cart();
        assertEquals(BillProjection.waiting(), BillProjection.from(cart));
        cart.add(item("A", "Nháp", "10000"));
        assertEquals("Đang chọn món", BillProjection.from(cart).status());
        var payment = cart.beginPayment();
        assertEquals("Đang xác nhận", BillProjection.from(cart).status());
        cart.paymentFailed(true);
        assertEquals("Chưa rõ thanh toán", BillProjection.from(cart).status());
        assertFalse(BillProjection.from(cart).status().contains("Đã"));
        cart.beginPayment();
        var serverLines = List.of(new OrderLine("A", "Tên lưu máy chủ", new BigDecimal("12000"), 2));
        cart.paymentSucceeded(new PaymentResult("id", "DH-SERVER", payment.confirmation(), new BigDecimal("24000"),
                "Ghi chú máy chủ", serverLines));
        var paid = BillProjection.from(cart);
        assertEquals("DH-SERVER", paid.title());
        assertEquals("Đã thanh toán", paid.status());
        assertEquals("24.000 VND", paid.total());
        assertTrue(String.join("", paid.lines()).contains("Tên lưu máy chủ"));
        assertTrue(String.join("", paid.lines()).contains("Ghi chú máy chủ"));
        assertEquals(paid, BillProjection.from(cart));
        cart.newOrder();
        assertEquals(BillProjection.waiting(), BillProjection.from(cart));
        cart.add(item("B", "Bỏ nháp", "1")); cart.clearDraft();
        assertEquals(BillProjection.waiting(), BillProjection.from(cart));
    }

    @Test void wholeVndMaximumAndLongHeadersAreBoundedWithoutTruncatingBillContent() {
        Cart cart = new Cart();
        cart.add(item("A", "Món", "999999999999"));
        var payment = cart.beginPayment();
        cart.paymentSucceeded(new PaymentResult("id", "🍜".repeat(60), payment.confirmation(), cart.total(), "", payment.lines()));
        var snapshot = BillProjection.from(cart);
        assertEquals("999.999.999.999 VND", snapshot.total());
        assertEquals(40, snapshot.title().codePointCount(0, snapshot.title().length()));
        assertEquals(List.of("1 x Món"), snapshot.lines());
        assertThrows(ArithmeticException.class, () -> BillProjection.money(new BigDecimal("1.5")));
        assertThrows(IndexOutOfBoundsException.class, () -> snapshot.screen(-1));
    }
}
