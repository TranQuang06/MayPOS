package vn.maypos.kitchen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.maypos.kitchen.data.KitchenItem
import vn.maypos.kitchen.data.KitchenOrder

class KitchenNotificationTrackerTest {
    @Test fun firstSnapshotSummarizesOnlyOutstandingWork() {
        val tracker = KitchenNotificationTracker()
        tracker.snapshot(listOf(order("A"), order("B"), order("C").copy(doneAt = "done", status = "BEP_DA_XONG")))
        assertEquals(1, tracker.notices.size)
        assertEquals(setOf("A", "B"), tracker.notices.single().workCodes)
        assertTrue(tracker.notices.single().message.contains("2"))
        assertEquals(1L, tracker.cue)
    }

    @Test fun newOrderAlertsBeforeAutoReceiveAndSelfUpdateDoesNotReplay() {
        val tracker = KitchenNotificationTracker()
        tracker.snapshot(emptyList())
        tracker.snapshot(listOf(order("A")))
        assertEquals("Đơn mới A", tracker.notices.single().message)
        val cue = tracker.cue
        repeat(3) { tracker.snapshot(listOf(order("A").copy(receivedAt = "received", version = 2))) }
        assertEquals(1, tracker.notices.size)
        assertEquals(cue, tracker.cue)
    }

    @Test fun reconnectSummarizesOnlyNewIdentitiesAndRepeatedResumeIsSilent() {
        val tracker = KitchenNotificationTracker()
        tracker.snapshot(listOf(order("A")))
        tracker.dismiss(tracker.notices.single().id)
        tracker.resumeOrReconnect()
        tracker.snapshot(listOf(order("A"), order("B"), order("C")))
        assertEquals(setOf("B", "C"), tracker.notices.single().workCodes)
        assertEquals(2L, tracker.cue)
        tracker.resumeOrReconnect()
        tracker.snapshot(listOf(order("A"), order("B"), order("C")))
        assertEquals(2L, tracker.cue)
        assertEquals(1, tracker.notices.size)
    }

    @Test fun dismissedWorkIsNotReplayedByPollOrReconnect() {
        val tracker = KitchenNotificationTracker()
        tracker.snapshot(listOf(order("A")))
        tracker.dismiss(tracker.notices.single().id)
        tracker.snapshot(listOf(order("A")))
        tracker.resumeOrReconnect()
        tracker.snapshot(listOf(order("A")))
        assertTrue(tracker.notices.isEmpty())
        assertEquals(1L, tracker.cue)
    }

    @Test fun resolvedSummaryRetargetsRemainingWorkAndDisappearsWhenDone() {
        val tracker = KitchenNotificationTracker()
        tracker.snapshot(listOf(order("A"), order("B")))
        tracker.snapshot(listOf(order("A").copy(doneAt = "done"), order("B")))
        assertEquals("B", tracker.notices.single().orderCode)
        assertEquals(setOf("B"), tracker.notices.single().workCodes)
        tracker.snapshot(listOf(order("A").copy(doneAt = "done"), order("B").copy(doneAt = "done")))
        assertTrue(tracker.notices.isEmpty())
        assertEquals(1L, tracker.cue)
    }

    @Test fun completedWorkAndStaleStatusNeverBecomeNewWorkAgain() {
        val tracker = KitchenNotificationTracker()
        tracker.snapshot(listOf(order("A").copy(doneAt = "done", status = "BEP_DA_XONG")))
        tracker.snapshot(listOf(order("A")))
        assertTrue(tracker.notices.isEmpty())
        assertEquals(0L, tracker.cue)
    }

    @Test fun errorsArePerOrderAndIncidentNotPerRetryOrMessage() {
        val tracker = KitchenNotificationTracker()
        tracker.incident("receive:A", "Chưa xác nhận nhận A", "A")
        tracker.incident("receive:A", "Một thông điệp mạng khác", "A")
        tracker.incident("done:A", "Chưa xác nhận xong A", "A")
        tracker.incident("receive:B", "Chưa xác nhận nhận B", "B")
        assertEquals(3, tracker.notices.size)
        assertEquals(3L, tracker.cue)
        assertTrue(tracker.notices.all { it.important })
    }

    @Test fun dismissingAnErrorSuppressesSameIncidentUntilRecovery() {
        val tracker = KitchenNotificationTracker()
        tracker.incident("api", "Không đọc được đơn")
        tracker.dismiss(tracker.notices.single().id)
        tracker.incident("api", "Không đọc được đơn")
        assertTrue(tracker.notices.isEmpty())
        assertEquals(1L, tracker.cue)
        tracker.resolve("api")
        tracker.incident("api", "Không đọc được đơn")
        assertEquals(1, tracker.notices.size)
        assertEquals(2L, tracker.cue)
        tracker.resolve("api")
        assertTrue(tracker.notices.isEmpty())
    }

    @Test fun apiAndLiveIncidentsRecoverIndependently() {
        val tracker = KitchenNotificationTracker()
        tracker.incident("api", "HTTP lỗi")
        tracker.incident("live", "Trực tiếp gián đoạn")
        tracker.resolve("api")
        assertEquals("live", tracker.notices.single().incident)
        tracker.snapshot(emptyList())
        assertEquals("live", tracker.notices.single().incident)
    }

    @Test fun anotherRamSessionHasNoDurableDedup() {
        val first = KitchenNotificationTracker()
        first.snapshot(listOf(order("A")))
        first.dismiss(first.notices.single().id)
        val next = KitchenNotificationTracker()
        next.snapshot(listOf(order("A")))
        assertFalse(next.notices.isEmpty())
        assertEquals(1L, next.cue)
    }

    private fun order(code: String) = KitchenOrder(
        code = code,
        note = "",
        status = "DA_THANH_TOAN",
        paidAt = "2026-11-26T08:00:00Z",
        version = 1,
        items = listOf(KitchenItem("M1", "Món", 1)),
    )
}
