package vn.pos.ui;

import vn.pos.core.Domain.OrderDetail;
import vn.pos.dock.DockCard;

import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

/** Owner-thread, session-only business identities. No transport payload is itself an alert. */
final class NotificationState {
    record Notice(String id, String text, String orderId, boolean warning, boolean sound) { }
    private final Set<String> seen = new HashSet<>();
    private final Map<String, Notice> feed = new LinkedHashMap<>();
    private final Set<String> incidents = new HashSet<>();
    private final Consumer<Notice> delivered;
    private final Runnable changed;
    private final Map<Integer, DockCard> previousCards = new HashMap<>();
    private final Set<String> commandIncidents = new HashSet<>();
    private final Set<String> insufficientNotices = new HashSet<>();
    private String paymentIdentity;
    private boolean ordersLoaded, dockLoaded, summarizeOrders;
    private long summary;

    NotificationState(Consumer<Notice> delivered, Runnable changed) {
        this.delivered = delivered; this.changed = changed;
    }
    List<Notice> notices() { return new ArrayList<>(feed.values()).reversed(); }
    void event(String id, String text, String order, boolean warning, boolean sound) {
        if (!seen.add(id)) return;
        publish(new Notice(id, text, order, warning, sound));
    }
    private void publish(Notice notice) {
        feed.put(notice.id(), notice);
        // Important unresolved incidents are never evicted to make room for ordinary history.
        while (feed.values().stream().filter(n -> !n.warning()).count() > 60) {
            String oldest = feed.values().stream().filter(n -> !n.warning()).findFirst().orElseThrow().id();
            feed.remove(oldest);
        }
        changed.run(); delivered.accept(notice);
    }
    void condition(String key, boolean active, String text, String order) {
        String id = "incident:" + key;
        if (active) {
            if (incidents.add(key)) {
                boolean businessOnce = key.startsWith("dock-command:") || key.startsWith("payment:") || key.startsWith("speaker:");
                boolean sound = !businessOnce || seen.add("condition:" + key);
                publish(new Notice(id, text, order, true, sound));
            } else {
                Notice previous = feed.get(id);
                if (previous != null && (!previous.text().equals(text) || !Objects.equals(previous.orderId(), order))) {
                    feed.put(id, new Notice(id, text, order, true, false)); changed.run();
                }
            }
        } else if (incidents.remove(key)) {
            if (feed.remove(id) != null) changed.run();
        }
    }
    void dismiss(String id) { if (feed.remove(id) != null) changed.run(); }
    void reconnect() { summarizeOrders = true; }
    void payment(Cart cart, PaymentCoordinator payments) {
        var facts = payments.notificationStatus();
        String identity = cart.payment() == null ? "orphaned" : cart.payment().confirmation().toString();
        if (paymentIdentity != null && !paymentIdentity.equals(identity)) {
            condition("payment:" + paymentIdentity, false, "", null);
            condition("speaker:" + paymentIdentity, false, "", null);
        }
        paymentIdentity = identity;
        condition("payment:" + identity, facts.attention(),
                "Thanh toán/phiên chưa có kết quả an toàn. Giữ nguyên bill, đối chiếu cùng phiên; không thu tiền lại.", "@payment");
        condition("speaker:" + identity, payments.isActive() && (!facts.available() || !facts.wifi() || !facts.apiReady()),
                "Loa, Wi-Fi hoặc API gián đoạn trong phiên chờ. Giữ bill; đối chiếu cùng phiên khi kết nối lại.", "@payment");
        if (facts.received() && facts.transaction() != null && payments.lastAmount() != payments.frozenTotal()) {
            boolean insufficient = payments.lastAmount() < payments.frozenTotal();
            String key = "money:" + facts.transaction();
            if (insufficient) insufficientNotices.add(key);
            event(key, insufficient ? "Đã nhận khoản chưa đủ bill. Không cộng dồn, không hủy/đổi tiền mặt."
                    : "Khoản nhận vượt tổng bill. Không dùng tiền dư cho bill sau hoặc tự hoàn.", "@payment", true, true);
        }
        if (cart.state() == Cart.State.PAID && cart.receipt() != null) {
            for (String id : insufficientNotices) dismiss(id);
            insufficientNotices.clear();
            event("paid:" + cart.receipt().confirmation(), "Máy chủ đã xác nhận thanh toán " + cart.receipt().code() + ".",
                    cart.receipt().orderId(), false, false);
        }
    }
    void commands(List<vn.pos.dock.DockCoordinator.NotificationCommand> commands) {
        Set<String> active = new HashSet<>();
        for (var command : commands) {
            String key = "dock-command:" + command.id();
            boolean warning = !command.reconciled() && Set.of("FAILED", "UNKNOWN", "EXPIRED").contains(command.status());
            condition(key, warning, "Lệnh thẻ " + command.card() + " " + command.status()
                    + ". Kiểm tra trước thao tác; không tự gửi lệnh.", command.bill());
            active.add(key);
        }
        for (String previous : commandIncidents) if (!active.contains(previous)) condition(previous, false, "", null);
        commandIncidents.clear(); commandIncidents.addAll(active);
    }

    void orders(List<OrderDetail> orders) {
        boolean summaryOnly = !ordersLoaded || summarizeOrders;
        int unseen = 0;
        Set<String> outstanding = new HashSet<>();
        for (OrderDetail detail : orders) {
            var order = detail.order(); var progress = detail.progress();
            if (order.completedAt() != null || progress != null && progress.endedAt() != null) continue;
            outstanding.add(order.id());
            boolean done = "BEP_DA_XONG".equals(order.status()) || progress != null && progress.doneAt() != null;
            boolean received = done || progress != null && progress.receivedAt() != null;
            String receivedId = "received:" + order.id(), doneId = "done:" + order.id();
            boolean newOutstanding = seen.add("outstanding:" + order.id());
            if (summaryOnly) {
                boolean fresh = newOutstanding || received && !seen.contains(receivedId) || done && !seen.contains(doneId);
                if (received) seen.add(receivedId);
                if (done) seen.add(doneId);
                if (fresh) unseen++;
            } else {
                if (received && !done) event(receivedId, "Bếp đã nhận đơn " + order.code() + ".", order.id(), false, true);
                if (done) {
                    // A coalesced snapshot of done subsumes received, not two sounds for one observation.
                    seen.add(receivedId);
                    event(doneId, "Bếp đã xong đơn " + order.code() + " · chờ giao món.", order.id(), false, true);
                }
            }
        }
        boolean removed = feed.values().removeIf(n -> n.orderId() != null && !outstanding.contains(n.orderId())
                && (n.id().startsWith("received:") || n.id().startsWith("done:")));
        if (removed) changed.run();
        if (summaryOnly && unseen > 0) event("backlog:" + ++summary,
                "Có " + unseen + " đơn đang phục vụ cần theo dõi" + (ordersLoaded ? " sau kết nối lại." : " khi mở ca."), null, false, false);
        ordersLoaded = true; summarizeOrders = false;
    }
    void dock(List<DockCard> cards, boolean online, Instant now) {
        Set<Integer> observed = new HashSet<>();
        for (DockCard card : cards) {
            observed.add(card.cardId());
            DockCard previous = previousCards.get(card.cardId());
            if (online) {
                UUID returned = card.lastReturnCapId();
                if (returned != null) {
                    String key = "return:" + returned;
                    if (!dockLoaded || previous == null) seen.add(key);
                    else if (!seen.contains(key) && card.activeCapId() == null && card.billId() == null) {
                        event(key, "Đã xác nhận trả thẻ " + card.cardId() + ".",
                                previous != null && returned.equals(previous.activeCapId()) ? previous.billId() : null, false, true);
                    }
                }
            }
            boolean serving = card.billId() != null || card.activeCapId() != null;
            condition("dock-health:" + card.cardId(), serving && (!online || !card.fresh(now)
                    || !Boolean.TRUE.equals(card.rfOnline()) || card.fault() != null),
                    "Thẻ " + card.cardId() + " đang phục vụ: dữ liệu cũ hoặc mất RF/thiết bị. Kiểm tra trước thao tác.", card.billId());
            condition("dock-check:" + card.cardId(), card.needsCheck(),
                    "Khe " + card.cardId() + " cần kiểm tra; không coi lệnh là đã thành công.", card.billId());
            if (online) previousCards.put(card.cardId(), card);
        }
        for (DockCard previous : previousCards.values()) {
            if (!observed.contains(previous.cardId()) && (previous.billId() != null || previous.activeCapId() != null))
                condition("dock-health:" + previous.cardId(), true, "Mất dữ liệu thẻ đang phục vụ. Kiểm tra dock trước thao tác.", previous.billId());
        }
        if (online) dockLoaded = true;
    }
    void resetOrders() { ordersLoaded = false; summarizeOrders = false; }
}
