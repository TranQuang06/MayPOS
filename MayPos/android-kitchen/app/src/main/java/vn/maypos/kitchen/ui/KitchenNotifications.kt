package vn.maypos.kitchen.ui

import vn.maypos.kitchen.data.KitchenOrder

data class KitchenNotice(
    val id: Long,
    val message: String,
    val orderCode: String? = null,
    val important: Boolean = false,
    val incident: String? = null,
    val workCodes: Set<String> = emptySet(),
)

/** Business identities only. Intentionally RAM-only, scoped to the signed-in session. */
internal class KitchenNotificationTracker {
    private val seenOrders = mutableSetOf<String>()
    private val incidents = mutableSetOf<String>()
    private var summarize = true
    private var firstSnapshot = true
    private var sequence = 0L
    var notices: List<KitchenNotice> = emptyList()
        private set
    var cue: Long = 0L
        private set

    fun resumeOrReconnect() { summarize = true }

    fun snapshot(orders: List<KitchenOrder>) {
        val outstanding = orders.filter {
            it.endedAt == null && it.doneAt == null && it.status == "DA_THANH_TOAN" &&
                it.code.isNotBlank() && it.items.isNotEmpty() && it.items.all { item -> item.name.isNotBlank() && item.quantity > 0 }
        }
        val activeCodes = outstanding.mapTo(mutableSetOf()) { it.code }
        notices = notices.mapNotNull { notice ->
            if (notice.workCodes.isEmpty()) notice else {
                val remaining = notice.workCodes.intersect(activeCodes)
                if (remaining.isEmpty()) null else notice.copy(orderCode = remaining.first(), workCodes = remaining)
            }
        }
        val unseen = outstanding.filter { seenOrders.add(it.code) }
        if (unseen.isNotEmpty()) {
            if (summarize) {
                add(
                    if (firstSnapshot) "Có ${unseen.size} đơn đang chờ bếp làm."
                    else "Có ${unseen.size} đơn chưa báo trong lúc gián đoạn.",
                    orderCode = unseen.first().code,
                    workCodes = unseen.mapTo(mutableSetOf()) { it.code },
                )
            } else {
                unseen.forEach { add("Đơn mới ${it.code}", orderCode = it.code, workCodes = setOf(it.code)) }
            }
        }
        // Completed work also counts as observed: a stale/self update must not introduce it again.
        orders.forEach { seenOrders.add(it.code) }
        firstSnapshot = false
        summarize = false
    }

    fun incident(key: String, message: String, orderCode: String? = null) {
        if (incidents.add(key)) add(message, orderCode, important = true, incident = key)
    }

    fun resolve(key: String) {
        incidents.remove(key)
        notices = notices.filterNot { it.incident == key }
    }

    fun dismiss(id: Long) {
        // Keep the incident identity until recovery, even after manual dismissal.
        notices = notices.filterNot { it.id == id }
    }

    private fun add(
        message: String,
        orderCode: String? = null,
        important: Boolean = false,
        incident: String? = null,
        workCodes: Set<String> = emptySet(),
    ) {
        val id = ++sequence
        notices = notices + KitchenNotice(id, message, orderCode, important, incident, workCodes)
        cue++
    }
}
