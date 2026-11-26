package vn.maypos.kitchen.ui

internal data class KitchenDelivery(val notificationId: Int, val notice: KitchenNotice)

/** Retained by the ViewModel, not the Activity. Denied/background notices are never queued. */
internal class KitchenDeliveryTracker {
    private var sessionId: String? = null
    private val observed = mutableSetOf<Long>()
    private var nextId = 0

    fun resetSession(sessionId: String) {
        if (this.sessionId == sessionId) return
        this.sessionId = sessionId
        observed.clear()
        nextId = 0
    }

    fun claim(notices: List<KitchenNotice>, foreground: Boolean, permitted: Boolean): List<KitchenDelivery> =
        buildList {
            notices.forEach { notice ->
                if (observed.add(notice.id) && foreground && permitted) {
                    add(KitchenDelivery(++nextId, notice))
                }
            }
        }
}
