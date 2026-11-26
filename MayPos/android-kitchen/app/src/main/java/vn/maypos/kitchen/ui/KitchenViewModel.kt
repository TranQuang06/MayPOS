package vn.maypos.kitchen.ui

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import vn.maypos.kitchen.data.KitchenException
import vn.maypos.kitchen.data.KitchenOrder
import vn.maypos.kitchen.data.KitchenProgress
import vn.maypos.kitchen.data.KitchenRepository
import vn.maypos.kitchen.data.LiveConnection

enum class OrderOperation { RECEIVE, DONE }

data class KitchenUiState(
    val email: String,
    val authenticated: Boolean = false,
    val loginPending: Boolean = false,
    val loginError: String? = null,
    val orders: List<KitchenOrder> = emptyList(),
    val pending: Map<String, OrderOperation> = emptyMap(),
    val orderErrors: Map<String, String> = emptyMap(),
    val refreshing: Boolean = false,
    val apiError: String? = null,
    val realtimeError: String? = null,
    val connection: LiveConnection = LiveConnection.DISCONNECTED,
    val lastSyncedAt: Instant? = null,
    val boardRevision: Long = 0,
    val sessionGeneration: Long = 0,
    val foreground: Boolean = false,
    val notificationTargetCode: String? = null,
    val notificationTargetRevision: Long = 0,
)

/** All board coordination runs on the main dispatcher; network work suspends in the repository. */
class KitchenViewModel(private val repository: KitchenRepository, context: Context) : ViewModel() {
    private val mutableState = MutableStateFlow(KitchenUiState(email = repository.config.kitchenEmail))
    val state: StateFlow<KitchenUiState> = mutableState.asStateFlow()

    private var visible = false
    private var generation = 0L
    private var foregroundGeneration = 0L
    private var loggingOut = false
    private var loginAttempt = 0L
    private var loginJob: Job? = null
    private var foregroundScope: CoroutineScope? = null
    private var refreshJob: Job? = null
    private var refreshQueued = false
    private var retryReceivesQueued = false
    private var foregroundHasSnapshot = false
    private var realtimeJob: Job? = null
    private val realtimeMutex = Mutex()
    private val operationSlots = Semaphore(4)
    private val attemptedReceive = mutableSetOf<String>()
    private val failedOperations = mutableMapOf<String, OrderOperation>()
    private val knownOrders = mutableMapOf<String, KitchenOrder>()
    private val endedCodes = mutableSetOf<String>()
    private val localMutation = mutableMapOf<String, Long>()
    private var mutationClock = 0L
    private var notifications = KitchenNotificationTracker()
    private val systemNotifications = KitchenSystemNotifications(context)
    private var pendingNotificationOpen: KitchenNotice? = null
    private var outageJob: Job? = null

    init {
        systemNotifications.resetSession(UUID.randomUUID().toString())
        viewModelScope.launch {
            repository.authenticated.collect { authenticated ->
                if (loggingOut) return@collect
                if (authenticated) {
                    activateSession()
                } else if (mutableState.value.authenticated) {
                    clearSession("Phiên đăng nhập đã hết. Hãy đăng nhập lại để tiếp tục.")
                    reconcileRealtime()
                }
            }
        }
        viewModelScope.launch {
            repository.connection.collect { connection ->
                val previous = mutableState.value.connection
                if (mutableState.value.authenticated) {
                    mutableState.value = mutableState.value.copy(
                        connection = connection,
                        realtimeError = if (connection == LiveConnection.CONNECTED) null else mutableState.value.realtimeError,
                    )
                    if (visible) {
                        if (connection == LiveConnection.CONNECTED) {
                            outageJob?.cancel()
                            outageJob = null
                            notifications.resolve("live")
                            publishNotifications()
                        } else {
                            if (previous == LiveConnection.CONNECTED) notifications.resumeOrReconnect()
                            watchLiveOutage()
                        }
                    }
                    if (connection == LiveConnection.CONNECTED && previous != connection && visible) {
                        notifications.resumeOrReconnect()
                        requestRefresh(retryReceives = true)
                    }
                }
            }
        }
        viewModelScope.launch {
            repository.changes.collect {
                if (visible && mutableState.value.authenticated) requestRefresh()
            }
        }
    }

    fun login(password: String) {
        if (password.isBlank() || mutableState.value.loginPending || mutableState.value.authenticated) return
        val attempt = ++loginAttempt
        mutableState.value = mutableState.value.copy(loginPending = true, loginError = null)
        loginJob = viewModelScope.launch {
            try {
                repository.login(password)
                if (attempt == loginAttempt && !loggingOut && repository.authenticated.value) activateSession()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (attempt == loginAttempt && !mutableState.value.authenticated && !loggingOut) {
                    mutableState.value = mutableState.value.copy(loginError = friendly(error, "Không thể đăng nhập. Kiểm tra kết nối và mật khẩu rồi thử lại."))
                }
            } finally {
                if (attempt == loginAttempt && !loggingOut) mutableState.value = mutableState.value.copy(loginPending = false)
            }
        }
    }

    fun logout() {
        if (loggingOut || !mutableState.value.authenticated) return
        loggingOut = true
        loginJob?.cancel()
        clearSession()
        mutableState.value = mutableState.value.copy(loginPending = true)
        reconcileRealtime()
        viewModelScope.launch {
            try {
                repository.logout()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Local private state is already gone; never restore a board after sign-out fails.
            } finally {
                loggingOut = false
                mutableState.value = mutableState.value.copy(loginPending = false)
            }
        }
    }

    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        if (visible && mutableState.value.authenticated) {
            beginForeground()
        } else {
            endForeground()
            mutableState.value = mutableState.value.copy(foreground = false)
        }
        reconcileRealtime()
    }

    fun refresh() {
        if (visible && mutableState.value.authenticated) requestRefresh(retryReceives = true)
    }

    internal fun notificationsEnabled(): Boolean = systemNotifications.enabled()

    internal fun notificationSettingsIntent(): Intent = systemNotifications.settingsIntent()

    fun openNotification(intent: Intent) {
        pendingNotificationOpen = systemNotifications.consumeOpenIntent(intent) ?: return
        openPendingNotification()
    }

    private fun openPendingNotification() {
        if (!visible || !foregroundHasSnapshot || !mutableState.value.authenticated) return
        val notice = pendingNotificationOpen ?: return
        pendingNotificationOpen = null
        val current = mutableState.value
        val code = current.orders.firstOrNull {
            it.code == notice.orderCode || it.code in notice.workCodes
        }?.code ?: return
        mutableState.value = current.copy(
            notificationTargetCode = code,
            notificationTargetRevision = current.notificationTargetRevision + 1,
        )
    }

    private fun publishNotifications() {
        systemNotifications.publish(notifications.notices, visible)
    }

    private fun watchLiveOutage() {
        val scope = foregroundScope ?: return
        if (outageJob != null) return
        outageJob = scope.launch {
            delay(10_000)
            if (visible && mutableState.value.authenticated && mutableState.value.connection != LiveConnection.CONNECTED) {
                notifications.incident("live", "Cập nhật trực tiếp gián đoạn hơn 10 giây. HTTP có thể vẫn hoạt động; dùng Làm mới để kiểm tra đơn.")
                publishNotifications()
            }
        }
    }

    /** Called only after Compose has committed the complete snapshot and yielded a frame. */
    fun onBoardReady(orderCodes: List<String>, revision: Long) {
        val current = mutableState.value
        if (!visible || !foregroundHasSnapshot || !current.authenticated || revision == 0L || revision != current.boardRevision) return
        if (orderCodes.size != current.orders.size || orderCodes.toSet() != current.orders.map { it.code }.toSet()) return
        current.orders.forEach { order ->
            if (order.receivedAt == null && order.doneAt == null && order.endedAt == null &&
                order.code !in current.pending && attemptedReceive.add(order.code)
            ) {
                performOperation(order.code, OrderOperation.RECEIVE)
            }
        }
    }

    fun markDone(orderCode: String) {
        val current = mutableState.value
        val order = current.orders.firstOrNull { it.code == orderCode } ?: return
        if (!visible || !current.authenticated || order.receivedAt == null || order.doneAt != null ||
            order.endedAt != null || orderCode in current.pending
        ) return
        performOperation(orderCode, OrderOperation.DONE)
    }

    private fun activateSession() {
        if (mutableState.value.authenticated || loggingOut) return
        notifications = KitchenNotificationTracker()
        pendingNotificationOpen = null
        systemNotifications.resetSession(UUID.randomUUID().toString())
        generation++
        mutableState.value = KitchenUiState(
            email = repository.config.kitchenEmail,
            authenticated = true,
            sessionGeneration = generation,
            connection = repository.connection.value,
            foreground = visible,
        )
        if (visible) beginForeground()
        reconcileRealtime()
    }

    private fun clearSession(loginError: String? = null) {
        generation++
        loginAttempt++
        endForeground()
        knownOrders.clear()
        endedCodes.clear()
        localMutation.clear()
        failedOperations.clear()
        mutationClock = 0L
        notifications = KitchenNotificationTracker()
        pendingNotificationOpen = null
        systemNotifications.resetSession(UUID.randomUUID().toString())
        mutableState.value = KitchenUiState(
            email = repository.config.kitchenEmail,
            sessionGeneration = generation,
            loginError = loginError,
        )
        if (loginError != null && visible) {
            notifications.incident("auth", loginError)
            publishNotifications()
        }
    }

    private fun beginForeground() {
        if (foregroundScope != null) return
        foregroundGeneration++
        foregroundHasSnapshot = false
        foregroundScope = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
        attemptedReceive.clear()
        retryReceivesQueued = true
        mutableState.value = mutableState.value.copy(foreground = true)
        notifications.resumeOrReconnect()
        if (mutableState.value.connection != LiveConnection.CONNECTED) watchLiveOutage()
    }

    private fun endForeground() {
        foregroundGeneration++
        foregroundHasSnapshot = false
        outageJob?.cancel()
        outageJob = null
        foregroundScope?.cancel()
        foregroundScope = null
        refreshJob = null
        refreshQueued = false
        retryReceivesQueued = false
        attemptedReceive.clear()
        mutableState.value = mutableState.value.copy(pending = emptyMap(), refreshing = false)
    }

    private fun reconcileRealtime() {
        realtimeJob?.cancel()
        val session = generation
        val foreground = foregroundGeneration
        realtimeJob = viewModelScope.launch {
            realtimeMutex.withLock {
                if (visible && mutableState.value.authenticated && !loggingOut) {
                    try {
                        repository.startRealtime()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (isCurrent(session, foreground)) {
                            if (handleExpiredSession(error)) return@withLock
                            mutableState.value = mutableState.value.copy(
                                realtimeError = friendly(error, "Chưa nối được cập nhật trực tiếp. Dùng Làm mới để kiểm tra đơn."),
                            )
                        }
                    }
                    if (isCurrent(session, foreground)) requestRefresh(retryReceives = true)
                } else {
                    try {
                        repository.stopRealtime()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // The foreground is already detached; repository.close also releases its channel.
                    }
                }
            }
        }
    }

    private fun requestRefresh(retryReceives: Boolean = false) {
        val scope = foregroundScope ?: return
        if (!visible || !mutableState.value.authenticated) return
        retryReceivesQueued = retryReceivesQueued || retryReceives
        if (refreshJob?.isActive == true) {
            refreshQueued = true
            return
        }
        val session = generation
        val foreground = foregroundGeneration
        refreshJob = scope.launch {
            try {
                do {
                    refreshQueued = false
                    val retry = retryReceivesQueued
                    retryReceivesQueued = false
                    val startedAtMutation = mutationClock
                    mutableState.value = mutableState.value.copy(refreshing = true)
                    try {
                        val snapshot = repository.snapshot()
                        if (!isCurrent(session, foreground)) return@launch
                        mergeSnapshot(snapshot, startedAtMutation)
                        foregroundHasSnapshot = true
                        if (retry) attemptedReceive.removeAll { it !in mutableState.value.pending }
                        mutableState.value = mutableState.value.copy(
                            refreshing = false,
                            apiError = null,
                            lastSyncedAt = Instant.now(),
                            boardRevision = mutableState.value.boardRevision + 1,
                        )
                        notifications.snapshot(mutableState.value.orders)
                        notifications.resolve("api")
                        publishNotifications()
                        openPendingNotification()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (!isCurrent(session, foreground)) return@launch
                        if (handleExpiredSession(error)) return@launch
                        mutableState.value = mutableState.value.copy(
                            refreshing = false,
                            apiError = friendly(error, "Không đọc được đơn. Dữ liệu đang hiển thị có thể chưa mới; hãy Làm mới."),
                        )
                        notifications.incident("api", mutableState.value.apiError!!)
                        publishNotifications()
                    }
                } while (refreshQueued && isCurrent(session, foreground))
            } finally {
                if (isCurrent(session, foreground)) {
                    refreshJob = null
                    mutableState.value = mutableState.value.copy(refreshing = false)
                }
            }
        }
    }

    private fun mergeSnapshot(snapshot: List<KitchenOrder>, startedAtMutation: Long) {
        if (snapshot.any { it.code.isBlank() || it.items.isEmpty() || it.items.any { item -> item.name.isBlank() || item.quantity <= 0 } } ||
            snapshot.map { it.code }.toSet().size != snapshot.size
        ) throw KitchenException("Dữ liệu đơn chưa đầy đủ. Chưa tự nhận đơn; hãy Làm mới.")

        val incomingCodes = snapshot.mapTo(mutableSetOf()) { it.code }
        val active = mutableMapOf<String, KitchenOrder>()
        snapshot.forEach { incoming ->
            if (incoming.code in endedCodes) return@forEach
            val known = knownOrders[incoming.code]
            val merged = if (known == null) incoming else mergeOrder(known, incoming)
            knownOrders[incoming.code] = merged
            if (merged.endedAt == null) active[merged.code] = merged else endedCodes.add(merged.code)
        }
        mutableState.value.orders.forEach { old ->
            if (old.code !in incomingCodes && old.code !in endedCodes) {
                if ((localMutation[old.code] ?: 0L) > startedAtMutation) {
                    active[old.code] = knownOrders[old.code] ?: old
                    refreshQueued = true
                } else {
                    endedCodes.add(old.code)
                }
            }
        }
        publishOrders(active.values.toList())
    }

    private fun mergeOrder(known: KitchenOrder, incoming: KitchenOrder): KitchenOrder {
        if (incoming.version < known.version) return known
        return incoming.copy(
            receivedAt = incoming.receivedAt ?: known.receivedAt,
            doneAt = incoming.doneAt ?: known.doneAt,
            endedAt = incoming.endedAt ?: known.endedAt,
        )
    }

    private fun performOperation(orderCode: String, operation: OrderOperation) {
        val scope = foregroundScope ?: return
        if (!visible || orderCode in mutableState.value.pending) return
        val session = generation
        val foreground = foregroundGeneration
        failedOperations.remove(orderCode)
        mutableState.value = mutableState.value.copy(
            pending = mutableState.value.pending + (orderCode to operation),
            orderErrors = mutableState.value.orderErrors - orderCode,
        )
        scope.launch {
            try {
                val progress = operationSlots.withPermit {
                    if (!isCurrent(session, foreground)) return@launch
                    if (operation == OrderOperation.RECEIVE) repository.receive(orderCode) else repository.done(orderCode)
                }
                if (!isCurrent(session, foreground)) return@launch
                if (progress.code != orderCode) throw KitchenException("Phản hồi không đúng mã đơn. Hãy Làm mới để kiểm tra.")
                applyProgress(progress)
                requestRefresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!isCurrent(session, foreground)) return@launch
                if (handleExpiredSession(error)) return@launch
                failedOperations[orderCode] = operation
                mutableState.value = mutableState.value.copy(
                    orderErrors = mutableState.value.orderErrors + (orderCode to friendly(
                        error,
                        if (operation == OrderOperation.RECEIVE) "Chưa xác nhận nhận đơn. Bấm Làm mới để kiểm tra và thử lại."
                        else "Chưa xác nhận làm xong. Làm mới để kiểm tra trước khi thử lại.",
                    )),
                )
                val action = if (operation == OrderOperation.RECEIVE) "nhận đơn" else "làm xong"
                notifications.incident(
                    "operation:$operation:$orderCode",
                    "$orderCode: Chưa xác nhận được kết quả $action. Không kết luận thao tác thất bại; Làm mới để kiểm tra. ${mutableState.value.orderErrors[orderCode].orEmpty()}",
                    orderCode,
                )
                publishNotifications()
                // A lost HTTP response is not proof of failure; read the committed progress back.
                requestRefresh()
            } finally {
                if (isCurrent(session, foreground)) {
                    mutableState.value = mutableState.value.copy(pending = mutableState.value.pending - orderCode)
                }
            }
        }
    }

    private fun applyProgress(progress: KitchenProgress) {
        val known = knownOrders[progress.code] ?: return
        if (progress.code in endedCodes || progress.version < known.version) return
        val updated = known.copy(
            version = progress.version,
            receivedAt = progress.receivedAt ?: known.receivedAt,
            doneAt = progress.doneAt ?: known.doneAt,
            endedAt = progress.endedAt ?: known.endedAt,
        )
        knownOrders[progress.code] = updated
        localMutation[progress.code] = ++mutationClock
        if (updated.endedAt != null) endedCodes.add(updated.code)
        publishOrders(mutableState.value.orders.map { if (it.code == updated.code) updated else it })
    }

    private fun publishOrders(orders: List<KitchenOrder>) {
        val active = orders.filter { it.endedAt == null && it.code !in endedCodes }
            .sortedWith(compareBy<KitchenOrder> { it.paidAt }.thenBy { it.code })
        val byCode = active.associateBy { it.code }
        val unresolvedErrors = mutableState.value.orderErrors.filter { (code, _) ->
            val order = byCode[code]
            order != null && when (failedOperations[code]) {
                OrderOperation.RECEIVE -> order.receivedAt == null
                OrderOperation.DONE -> order.doneAt == null
                null -> false
            }
        }
        knownOrders.keys.forEach { code ->
            val order = byCode[code]
            if (order == null || order.receivedAt != null) notifications.resolve("operation:${OrderOperation.RECEIVE}:$code")
            if (order == null || order.doneAt != null) notifications.resolve("operation:${OrderOperation.DONE}:$code")
        }
        failedOperations.keys.retainAll(unresolvedErrors.keys)
        mutableState.value = mutableState.value.copy(orders = active, orderErrors = unresolvedErrors)
        publishNotifications()
    }

    private fun isCurrent(session: Long, foreground: Long): Boolean =
        session == generation && foreground == foregroundGeneration && visible && mutableState.value.authenticated && !loggingOut

    private fun handleExpiredSession(error: Exception): Boolean {
        if (error !is KitchenException || !error.needsLogin) return false
        clearSession("Phiên đăng nhập đã hết. Hãy đăng nhập lại để tiếp tục.")
        reconcileRealtime()
        return true
    }

    private fun friendly(error: Exception, fallback: String): String =
        if (error is KitchenException) error.message?.takeIf { it.isNotBlank() } ?: fallback else fallback

    override fun onCleared() {
        foregroundScope?.cancel()
        realtimeJob?.cancel()
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        cleanupScope.launch {
            try {
                repository.close()
            } finally {
                cleanupScope.cancel()
            }
        }
        super.onCleared()
    }
}
