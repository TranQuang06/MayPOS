package vn.pos.serial;

import vn.pos.core.Domain.MenuItem;
import vn.pos.core.Domain.PaymentResult;
import vn.pos.ui.Cart;

import java.math.BigDecimal;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Real UART only. No Config, JavaFX, Supabase client, credentials, or hosted writes. */
public final class SerialSmoke {
    private SerialSmoke() { }
    public static void main(String[] args) throws Exception {
        int holdSeconds = args.length == 0 ? 2 : Integer.parseInt(args[0]);
        if (holdSeconds < 0 || holdSeconds > 60) throw new IllegalArgumentException("Hold seconds: 0..60");
        LinkedBlockingQueue<SerialDisplay.Status> events = new LinkedBlockingQueue<>(64);
        UartDiscovery discovery = new UartDiscovery(status -> System.out.println(status.text()));
        SerialDisplay display = new SerialDisplay(discovery, status -> {
            System.out.println(status.text() + (status.screen() == null ? "" : " · trang " + status.screen().page()));
            if (!events.offer(status)) { events.poll(); events.offer(status); }
        });
        discovery.start();
        try {
            show(display, events, BillProjection.waiting(), 1, holdSeconds);
            Cart cart = new Cart();
            cart.add(new MenuItem("CF", "RAM", "Cà phê sữa đá", new BigDecimal("30000"), null, true));
            cart.setQuantity("CF", 2);
            cart.add(new MenuItem("PHO", "RAM", "Phở bò tái", new BigDecimal("45000"), null, true));
            cart.setNote("Ít đường, không hành. Tiếng Việt NFC: Đ đ Ắ ẵ Ộ ỡ Ự ỳ.\nGhi chú cuối: đủ món, đủ tiền.");
            BillProjection.Snapshot draft = BillProjection.from(cart);
            show(display, events, draft, draft.pages(), holdSeconds);
            Cart.Payment payment = cart.beginPayment();
            show(display, events, BillProjection.from(cart), 1, holdSeconds);
            cart.paymentFailed(true);
            show(display, events, BillProjection.from(cart), 1, holdSeconds);
            cart.beginPayment();
            cart.paymentSucceeded(new PaymentResult("ram-only", "UART-SMOKE-PAID", payment.confirmation(),
                    cart.total(), payment.note(), payment.lines()));
            show(display, events, BillProjection.from(cart), 1, holdSeconds);
            cart.newOrder();
            show(display, events, BillProjection.from(cart), 1, holdSeconds);
            System.out.println("PASS: actual matching UART ACK for waiting/draft pages/pending/unknown/paid/new order. Not a visual TFT PASS.");
        } finally {
            discovery.close();
            display.close();
            if (!display.awaitClosed(3000)) throw new IllegalStateException("Serial worker did not release port");
            if (!discovery.awaitClosed(3000)) throw new IllegalStateException("Discovery worker did not release port");
        }
    }

    private static void show(SerialDisplay display, LinkedBlockingQueue<SerialDisplay.Status> events,
                             BillProjection.Snapshot snapshot, int expectedPage, int holdSeconds) throws Exception {
        events.clear();
        display.submit(snapshot);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10L + snapshot.pages() * 4L);
        boolean[] acknowledged = new boolean[expectedPage];
        int remaining = expectedPage;
        while (remaining > 0) {
            long left = deadline - System.nanoTime();
            if (left <= 0) throw new IllegalStateException("No actual ACK for " + snapshot.status() + " pages 1.." + expectedPage);
            SerialDisplay.Status status = events.poll(left, TimeUnit.NANOSECONDS);
            if (status == null) continue;
            BillProjection.Screen screen = status.screen();
            if (status.state() == SerialDisplay.State.NACK) throw new IllegalStateException(status.text());
            if (status.state() == SerialDisplay.State.ACKNOWLEDGED && screen != null
                    && screen.page() <= expectedPage && screen.equals(snapshot.screen(screen.page() - 1))
                    && !acknowledged[screen.page() - 1]) {
                acknowledged[screen.page() - 1] = true; remaining--;
            }
        }
        Thread.sleep(holdSeconds * 1000L);
    }
}
