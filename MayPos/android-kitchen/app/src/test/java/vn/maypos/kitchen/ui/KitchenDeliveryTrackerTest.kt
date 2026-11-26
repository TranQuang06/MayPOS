package vn.maypos.kitchen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KitchenDeliveryTrackerTest {
    @Test fun permittedNormalAndWarningEachHaveDistinctSystemIds() {
        val tracker = tracker()
        val notices = listOf(notice(1), notice(2, important = true), notice(3))
        val delivered = tracker.claim(notices, foreground = true, permitted = true)
        assertEquals(notices, delivered.map { it.notice })
        assertEquals(listOf(1, 2, 3), delivered.map { it.notificationId })
    }

    @Test fun deniedPermissionDoesNotQueueOldNoticesForGrant() {
        val tracker = tracker()
        assertTrue(tracker.claim(listOf(notice(1)), foreground = true, permitted = false).isEmpty())
        assertTrue(tracker.claim(listOf(notice(1)), foreground = true, permitted = true).isEmpty())
        assertEquals(listOf(2L), tracker.claim(listOf(notice(1), notice(2)), true, true).map { it.notice.id })
    }

    @Test fun repeatedStateAndChangedNoticeTextDoNotReplay() {
        val tracker = tracker()
        tracker.claim(listOf(notice(1)), true, true)
        repeat(5) {
            assertTrue(tracker.claim(listOf(notice(1).copy(message = "updated")), true, true).isEmpty())
        }
        assertEquals(2, tracker.claim(listOf(notice(1), notice(2)), true, true).single().notificationId)
    }

    @Test fun activityRotationRetainsClaimedIdsInViewModelTracker() {
        val retainedTracker = tracker()
        val state = listOf(notice(1), notice(2, important = true))
        assertEquals(2, retainedTracker.claim(state, true, true).size)
        // A recreated Activity has the same ViewModel/tracker and recollects the same state.
        retainedTracker.resetSession("session-A")
        assertTrue(retainedTracker.claim(state.toList(), true, true).isEmpty())
    }

    @Test fun backgroundAndStopDoNotPostOrReplayOnResume() {
        val tracker = tracker()
        tracker.claim(listOf(notice(1)), true, true)
        assertTrue(tracker.claim(listOf(notice(1), notice(2)), false, true).isEmpty())
        assertTrue(tracker.claim(listOf(notice(1), notice(2)), true, true).isEmpty())
        assertEquals(3L, tracker.claim(listOf(notice(1), notice(2), notice(3)), true, true).single().notice.id)
    }

    @Test fun differentSessionResetsNoticeIdentityEvenWhenSequenceRestarts() {
        val tracker = tracker()
        tracker.claim(listOf(notice(1)), true, true)
        tracker.resetSession("session-B")
        val delivered = tracker.claim(listOf(notice(1)), true, true).single()
        assertEquals(1L, delivered.notice.id)
        assertEquals(1, delivered.notificationId)
        assertTrue(tracker.claim(listOf(notice(1)), true, true).isEmpty())
    }

    @Test fun resolvedNoticeRemovalNeverResendsOtherDeliveredNotices() {
        val tracker = tracker()
        tracker.claim(listOf(notice(1), notice(2)), true, true)
        assertTrue(tracker.claim(listOf(notice(2)), true, true).isEmpty())
        assertTrue(tracker.claim(emptyList(), true, true).isEmpty())
        assertTrue(tracker.claim(listOf(notice(1)), true, true).isEmpty())
    }

    private fun tracker() = KitchenDeliveryTracker().apply { resetSession("session-A") }
    private fun notice(id: Long, important: Boolean = false) = KitchenNotice(id, "Notice $id", "ORDER-$id", important)
}
