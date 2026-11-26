package vn.pos.ui;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/** EDT-owned delivery queue. Business identity/dedup remains in NotificationState. */
final class DesktopNotificationDispatcher implements AutoCloseable {
    private final ArrayDeque<NotificationState.Notice> pending = new ArrayDeque<>();
    private final Consumer<NotificationState.Notice> display;
    private final Runnable schedule;
    private final Runnable cancel;
    private boolean ready, waiting, closed;

    DesktopNotificationDispatcher(Consumer<NotificationState.Notice> display, Runnable schedule, Runnable cancel) {
        this.display = display; this.schedule = schedule; this.cancel = cancel;
    }

    void submit(NotificationState.Notice notice) {
        if (closed) return;
        pending.addLast(notice);
        drainOne();
    }

    void ready() {
        if (closed) return;
        ready = true;
        drainOne();
    }

    void advance() {
        if (closed) return;
        waiting = false;
        drainOne();
    }

    private void drainOne() {
        if (!ready || waiting || pending.isEmpty()) return;
        display.accept(pending.removeFirst());
        // Keep the cooldown even when empty: a newly submitted toast must not replace this one immediately.
        waiting = true;
        schedule.run();
    }

    @Override public void close() {
        closed = true;
        pending.clear();
        waiting = false;
        cancel.run();
    }
}
