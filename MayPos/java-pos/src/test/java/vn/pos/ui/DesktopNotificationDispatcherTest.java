package vn.pos.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DesktopNotificationDispatcherTest {
    @Test void deliversEverySeverityAndSoundCombinationInOrderAfterInitialization() {
        Rig rig = new Rig();
        var normal = notice("normal", false, true);
        var silent = notice("silent", false, false);
        var warning = notice("warning", true, true);
        var silentWarning = notice("silent-warning", true, false);
        rig.dispatcher.submit(normal);
        rig.dispatcher.submit(silent);
        rig.dispatcher.submit(warning);
        rig.dispatcher.submit(silentWarning);
        assertTrue(rig.delivered.isEmpty());

        rig.dispatcher.ready();
        assertEquals(List.of(normal), rig.delivered);
        rig.tick();
        assertEquals(List.of(normal, silent), rig.delivered);
        rig.tick();
        assertEquals(List.of(normal, silent, warning), rig.delivered);
        rig.tick();
        assertEquals(List.of(normal, silent, warning, silentWarning), rig.delivered);
        rig.tick();
        assertFalse(rig.scheduled);
    }

    @Test void arrivalDuringCooldownDoesNotImmediatelyReplaceThePreviousToast() {
        Rig rig = new Rig();
        rig.dispatcher.ready();
        var first = notice("first", false, true);
        var next = notice("next", false, false);
        rig.dispatcher.submit(first);
        rig.dispatcher.submit(next);
        rig.dispatcher.ready();
        assertEquals(List.of(first), rig.delivered);
        rig.tick();
        assertEquals(List.of(first, next), rig.delivered);
    }

    @Test void preservesBusinessDedupButAllowsAResolvedIncidentToRecurWithTheSameId() {
        Rig rig = new Rig();
        rig.dispatcher.ready();
        NotificationState state = new NotificationState(rig.dispatcher::submit, () -> { });
        state.event("bill", "Bếp nhận", "bill-id", false, true);
        state.event("bill", "Bếp nhận", "bill-id", false, true);
        state.condition("snapshot", true, "Mất kết nối", null);
        state.condition("snapshot", true, "Mất kết nối", null);
        state.condition("snapshot", false, "", null);
        state.condition("snapshot", true, "Mất kết nối lần nữa", null);
        assertEquals(1, rig.delivered.size());
        rig.tick();
        rig.tick();
        assertEquals(List.of("bill", "incident:snapshot", "incident:snapshot"),
                rig.delivered.stream().map(NotificationState.Notice::id).toList());
        assertEquals("Mất kết nối lần nữa", rig.delivered.getLast().text());
        rig.tick();
        assertFalse(rig.scheduled);
    }

    @Test void closeCancelsCooldownAndDiscardsQueuedAndFutureNotices() {
        Rig rig = new Rig();
        rig.dispatcher.ready();
        rig.dispatcher.submit(notice("shown", false, true));
        rig.dispatcher.submit(notice("queued", true, false));
        rig.dispatcher.close();
        assertFalse(rig.scheduled);
        rig.dispatcher.advance(); // A timer event already posted before cancellation is harmless.
        rig.dispatcher.submit(notice("late", true, true));
        rig.dispatcher.ready();
        assertEquals(List.of("shown"), rig.delivered.stream().map(NotificationState.Notice::id).toList());

        Rig early = new Rig();
        early.dispatcher.submit(notice("before-tray", false, false));
        early.dispatcher.close();
        early.dispatcher.ready();
        assertTrue(early.delivered.isEmpty());
        assertFalse(early.scheduled);
    }

    private static NotificationState.Notice notice(String id, boolean warning, boolean sound) {
        return new NotificationState.Notice(id, id, "bill-" + id, warning, sound);
    }

    private static final class Rig {
        final List<NotificationState.Notice> delivered = new ArrayList<>();
        boolean scheduled;
        final DesktopNotificationDispatcher dispatcher = new DesktopNotificationDispatcher(delivered::add,
                () -> { assertFalse(scheduled); scheduled = true; }, () -> scheduled = false);

        void tick() {
            assertTrue(scheduled);
            scheduled = false;
            dispatcher.advance();
        }
    }
}
