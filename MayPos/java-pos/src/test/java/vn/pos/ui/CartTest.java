package vn.pos.ui;

import org.junit.jupiter.api.Test;
import vn.pos.core.Domain.MenuItem;
import vn.pos.core.Domain.PaymentResult;
import java.math.BigDecimal;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CartTest {
    private static MenuItem item(String code, String name, String price) {
        return new MenuItem(code, "category", name, new BigDecimal(price), null, true);
    }

    @Test void repeatedCodeKeepsTheCapturedPriceAndNameAcrossMenuChanges() {
        Cart cart = new Cart();
        cart.add(item("PHO", "Phở bò", "45000"));
        cart.add(item("PHO", "Phở bò mới", "50000"));
        assertEquals(2, cart.lines().getFirst().quantity());
        assertEquals("Phở bò", cart.lines().getFirst().name());
        assertEquals(new BigDecimal("90000"), cart.total());
    }

    @Test void unknownPaymentFreezesTheBillAndRetryCannotBecomeANewConfirmation() {
        Cart cart = new Cart();
        cart.add(item("COM", "Cơm gà", "35000"));
        cart.setNote("Không hành");
        Cart.Payment first = cart.beginPayment();
        assertThrows(IllegalStateException.class, () -> cart.add(item("TRA", "Trà", "10000")));
        assertThrows(IllegalStateException.class, cart::beginPayment);
        cart.paymentFailed(true);
        assertEquals(Cart.State.UNKNOWN, cart.state());
        assertThrows(IllegalStateException.class, () -> cart.setNote("Đổi ghi chú"));
        assertThrows(IllegalStateException.class, () -> cart.remove("COM"));
        assertThrows(IllegalStateException.class, cart::clearDraft);
        assertThrows(IllegalStateException.class, cart::newOrder);
        Cart.Payment retry = cart.beginPayment();
        assertSame(first, retry);
        // A later rejected request does not prove that the original timed-out request did not commit.
        cart.paymentFailed(false);
        assertEquals(Cart.State.UNKNOWN, cart.state());
        assertSame(first, cart.beginPayment());
    }

    @Test void definitiveInitialRejectionAllowsCorrectionWithoutDroppingTheDraft() {
        Cart cart = new Cart();
        cart.add(item("COM", "Cơm", "35000"));
        Cart.Payment first = cart.beginPayment();
        cart.paymentFailed(false);
        assertEquals(Cart.State.DRAFT, cart.state());
        cart.setQuantity("COM", 2);
        Cart.Payment corrected = cart.beginPayment();
        assertNotEquals(first.confirmation(), corrected.confirmation());
        assertEquals(2, corrected.lines().getFirst().quantity());
        assertEquals(1, first.lines().getFirst().quantity());
    }

    @Test void onlyTheMatchingReceiptCanUnlockNewOrderAndPaidBillStaysImmutable() {
        Cart cart = new Cart();
        cart.add(item("COM", "Cơm", "35000"));
        Cart.Payment payment = cart.beginPayment();
        assertThrows(IllegalStateException.class, () -> cart.paymentSucceeded(new PaymentResult(
                "id", "DH-WRONG", UUID.randomUUID(), cart.total(), "", payment.lines())));
        assertEquals(Cart.State.PENDING, cart.state());
        cart.paymentSucceeded(new PaymentResult("id", "DH-OK", payment.confirmation(), cart.total(), "", payment.lines()));
        assertEquals(Cart.State.PAID, cart.state());
        assertThrows(IllegalStateException.class, () -> cart.setQuantity("COM", 3));
        cart.newOrder();
        assertEquals(Cart.State.DRAFT, cart.state());
        assertEquals(BigDecimal.ZERO, cart.total());
        assertNull(cart.payment());
        assertNull(cart.receipt());
        assertThrows(IllegalStateException.class, cart::beginPayment);
    }

    @Test void quantityAndTotalBoundariesRejectBeforeMutatingTheBill() {
        Cart cart = new Cart();
        cart.add(item("A", "Món", "100000000"));
        cart.setQuantity("A", 9999);
        BigDecimal accepted = cart.total();
        assertThrows(IllegalArgumentException.class, () -> cart.setQuantity("A", 10000));
        assertThrows(IllegalArgumentException.class, () -> cart.setQuantity("A", 0));
        assertThrows(IllegalArgumentException.class, () -> cart.add(item("B", "Món khác", "100000000")));
        assertEquals(accepted, cart.total());
        assertEquals(9999, cart.lines().getFirst().quantity());
        assertFalse(cart.lines().stream().anyMatch(line -> line.code().equals("B")));
    }

    @Test void moneyMustBeWholeNonnegativeDongAndTheMaximumTotalIsAccepted() {
        Cart cart = new Cart();
        assertThrows(IllegalArgumentException.class, () -> cart.add(item("A", "Món", "0.5")));
        assertThrows(IllegalArgumentException.class, () -> cart.add(item("A", "Món", "-1")));
        cart.add(item("A", "Món", Cart.MAX_MONEY.toPlainString()));
        assertEquals(Cart.MAX_MONEY, cart.total());
        assertThrows(IllegalArgumentException.class, () -> cart.setQuantity("A", 2));
        assertEquals(1, cart.lines().getFirst().quantity());
    }

    @Test void distinctItemLimitRejectsTheNextCodeButStillAllowsMergingAnExistingOne() {
        Cart cart = new Cart();
        for (int i = 0; i < 200; i++) cart.add(item("M" + i, "Món " + i, "1"));
        assertThrows(IllegalArgumentException.class, () -> cart.add(item("M200", "Món thứ 201", "1")));
        cart.add(item("M0", "Tên đổi", "2"));
        assertEquals(new BigDecimal("201"), cart.total());
        assertEquals(2, cart.lines().getFirst().quantity());
        assertFalse(cart.lines().stream().anyMatch(line -> line.code().equals("M200")));
    }

    @Test void noteLimitCountsUnicodeCharactersRatherThanUtf16CodeUnits() {
        Cart cart = new Cart();
        String accepted = "🍜".repeat(2000);
        cart.setNote(accepted);
        assertThrows(IllegalArgumentException.class, () -> cart.setNote(accepted + "x"));
        assertEquals(accepted, cart.note());
    }
}
