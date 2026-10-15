@file:OptIn(io.github.jan.supabase.annotations.SupabaseInternal::class)

package vn.maypos.kitchen.data

import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.logging.LogLevel
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeMessage
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.realtime.websocket.KtorRealtimeWebsocket
import io.github.jan.supabase.realtime.websocket.RealtimeWebsocket
import io.github.jan.supabase.realtime.websocket.RealtimeWebsocketFactory
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.KotlinxWebsocketSerializationConverter
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import vn.maypos.kitchen.config.KitchenConfig

private val kitchenJson = Json { ignoreUnknownKeys = true }
private const val CONNECT_TIMEOUT_MS = 15_000L
private const val RECONNECT_DELAY_MS = 5_000L

class KitchenRepository(val config: KitchenConfig) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessionMutex = Mutex()
    private val realtimeMutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val acceptingSession = AtomicBoolean(false)
    private val sessionEpoch = AtomicLong(0)
    private val mutableConnection = MutableStateFlow(LiveConnection.DISCONNECTED)
    private val mutableAuthenticated = MutableStateFlow(false)
    private val mutableChanges = MutableSharedFlow<Unit>(
        replay = 1,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val connection: StateFlow<LiveConnection> = mutableConnection.asStateFlow()
    val authenticated: StateFlow<Boolean> = mutableAuthenticated.asStateFlow()
    val changes: SharedFlow<Unit> = mutableChanges.asSharedFlow()
    private var realtimeJob: Job? = null

    // Applied at the actual OkHttp upgrade, not to REST: user JWTs must only travel
    // inside the SDK's phx_join/access_token messages on this endpoint.
    private val engine = OkHttp.create {
        addInterceptor { chain ->
            val request = chain.request()
            // Auth.currentSessionOrNull becomes null during RefreshFailure. Close
            // the race between our session gate and SDK header resolution: never
            // send an RPC anonymously or with the public key as a user JWT.
            if (request.url.encodedPath.startsWith("/rest/v1/rpc/")) {
                val authorization = request.header(HttpHeaders.Authorization)
                if (authorization == null || authorization == "Bearer ${config.publishableKey}") {
                    throw IOException("Kitchen authentication is temporarily unavailable")
                }
            }
            val outgoing = if (request.url.encodedPath == "/realtime/v1/websocket") {
                request.newBuilder()
                    .removeHeader(HttpHeaders.Authorization)
                    .header("apikey", config.publishableKey)
                    .build()
            } else {
                request
            }
            chain.proceed(outgoing)
        }
    }
    private val client = createSupabaseClient(config.supabaseUrl, config.publishableKey) {
        defaultLogLevel = LogLevel.NONE
        httpEngine = engine
        requestTimeout = 15.seconds
        defaultSerializer = KotlinXSerializer(kitchenJson)
        install(Auth) {
            autoLoadFromStorage = false
            autoSaveToStorage = false
            sessionManager = MemorySessionManager()
            codeVerifierCache = MemoryCodeVerifierCache()
            alwaysAutoRefresh = true
            // This repository, not an SDK process observer, owns foreground work.
            // Refresh continues in RAM so backgrounding cannot silently lose a session.
            enableLifecycleCallbacks = false
        }
        install(Postgrest)
    }
    private val authJob = scope.launch {
        client.auth.sessionStatus.collect { status ->
            if (!acceptingSession.get() || client.auth.sessionStatus.value != status) return@collect
            when (status) {
                is SessionStatus.Authenticated -> mutableAuthenticated.value = true
                is SessionStatus.NotAuthenticated -> {
                    mutableAuthenticated.value = false
                    sessionEpoch.incrementAndGet()
                    realtimeMutex.withLock {
                        if (!mutableAuthenticated.value) stopRealtimeLocked()
                    }
                }
                // 3.1.4 uses RefreshFailure for network/5xx failures, not logout.
                // Keep the identity; API calls wait for the SDK to recover.
                is SessionStatus.RefreshFailure, SessionStatus.Initializing -> Unit
            }
        }
    }

    suspend fun login(password: String) = sessionMutex.withLock {
        ensureOpen()
        if (password.isEmpty()) throw KitchenException("Vui lòng nhập mật khẩu bếp.")
        acceptingSession.set(false)
        mutableAuthenticated.value = false
        sessionEpoch.incrementAndGet()
        stopRealtime()
        client.auth.clearSession()
        try {
            client.auth.signInWith(Email) {
                email = config.kitchenEmail
                this.password = password
            }
            if (client.auth.sessionStatus.value !is SessionStatus.Authenticated) {
                throw KitchenException("Chưa xác nhận được phiên đăng nhập. Vui lòng thử lại.")
            }
            acceptingSession.set(true)
            mutableAuthenticated.value = true
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { client.auth.clearSession() }
            throw cancelled
        } catch (error: Exception) {
            client.auth.clearSession()
            throw if (error is KitchenException) error else loginError(error)
        }
    }

    suspend fun logout() = sessionMutex.withLock {
        if (closed.get()) return@withLock
        acceptingSession.set(false)
        mutableAuthenticated.value = false
        sessionEpoch.incrementAndGet()
        // Always erase local session/refresh token, including offline/cancelled logout.
        withContext(NonCancellable) {
            stopRealtime()
            try {
                withTimeout(CONNECT_TIMEOUT_MS) { client.auth.signOut() }
            } catch (_: Exception) {
                // A remote revocation cannot be promised while offline; local logout is final.
            } finally {
                client.auth.clearSession()
            }
        }
    }

    suspend fun snapshot(): List<KitchenOrder> = apiCall("đọc danh sách đơn") {
        client.postgrest.rpc("rpc_doc_don_bep", buildJsonObject {
            put("p_ma_don", JsonNull)
        }).decodeAs<List<KitchenOrder>>()
    }

    suspend fun receive(orderCode: String): KitchenProgress = progressRpc("rpc_bep_nhan_don", orderCode)

    suspend fun done(orderCode: String): KitchenProgress = progressRpc("rpc_bep_lam_xong", orderCode)

    suspend fun startRealtime() = realtimeMutex.withLock {
        ensureOpen()
        requireLogin()
        if (realtimeJob?.isActive == true) return@withLock
        mutableConnection.value = LiveConnection.CONNECTING
        // Returns promptly: a failed live connection never blocks the HTTP snapshot.
        realtimeJob = scope.launch {
            try {
                while (isActive && mutableAuthenticated.value) {
                    try {
                        // Auth.currentSessionOrNull() is null during RefreshFailure in 3.1.4.
                        client.auth.sessionStatus.first { it is SessionStatus.Authenticated }
                        mutableConnection.value = LiveConnection.CONNECTING
                        realtimeSession()
                    } catch (timeout: TimeoutCancellationException) {
                        // A bounded connect/join timeout is retryable; parent cancellation is not.
                        if (!isActive) throw timeout
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // SDK errors may contain secrets. Only health, never the body, is exposed.
                    }
                    mutableConnection.value = LiveConnection.DISCONNECTED
                    delay(RECONNECT_DELAY_MS)
                }
            } finally {
                mutableConnection.value = LiveConnection.DISCONNECTED
            }
        }
    }

    suspend fun stopRealtime() = realtimeMutex.withLock { stopRealtimeLocked() }

    suspend fun close() = sessionMutex.withLock {
        if (!closed.compareAndSet(false, true)) return@withLock
        acceptingSession.set(false)
        mutableAuthenticated.value = false
        sessionEpoch.incrementAndGet()
        withContext(NonCancellable) {
            authJob.cancelAndJoin()
            stopRealtime()
            client.auth.clearSession()
            client.httpClient.httpClient.coroutineContext.cancel()
            client.close()
            engine.close()
            scope.cancel()
        }
    }

    private suspend fun stopRealtimeLocked() {
        realtimeJob?.cancelAndJoin()
        realtimeJob = null
        mutableConnection.value = LiveConnection.DISCONNECTED
    }

    private suspend fun progressRpc(function: String, code: String): KitchenProgress {
        if (code.isBlank()) throw KitchenException("Mã đơn không hợp lệ. Vui lòng làm mới danh sách.")
        return apiCall(if (function == "rpc_bep_nhan_don") "xác nhận nhận đơn" else "xác nhận làm xong") {
            client.postgrest.rpc(function, buildJsonObject {
                put("p_ma_don", code)
            }).decodeAs<KitchenProgress>()
        }
    }

    private suspend fun <T> apiCall(operation: String, action: suspend () -> T): T {
        ensureOpen()
        requireLogin()
        val epoch = sessionEpoch.get()
        // Never issue anon/key-fallback requests while the SDK is recovering its JWT.
        val status = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
            client.auth.sessionStatus.first {
                it is SessionStatus.Authenticated || it is SessionStatus.NotAuthenticated
            }
        } ?: throw KitchenException("Chưa kết nối được dịch vụ xác thực. Vui lòng thử lại.")
        if (status !is SessionStatus.Authenticated) throw loginRequired()
        requireSameSession(epoch)
        return try {
            val result = action()
            requireSameSession(epoch)
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: KitchenException) {
            throw error
        } catch (error: Exception) {
            requireSameSession(epoch)
            throw apiError(error, operation)
        }
    }

    private fun requireSameSession(epoch: Long) {
        if (epoch != sessionEpoch.get() || !mutableAuthenticated.value || closed.get()) throw loginRequired()
    }

    private fun ensureOpen() {
        if (closed.get()) throw KitchenException("Kết nối bếp đã đóng.", needsLogin = true)
    }

    private fun requireLogin() {
        if (!mutableAuthenticated.value) throw loginRequired()
    }

    // The SDK owns Phoenix messages, Postgres callbacks, JWT updates and heartbeats.
    // A small transport guard is required for 3.1.4: RealtimeImpl.connect/send catch
    // cancellation and start detached reconnect jobs; close() only calls disconnect().
    // Pre-open the socket in OUR cancellable job and contain transport errors below,
    // so the SDK never starts its unowned reconnect path after stop/logout/close.
    private suspend fun realtimeSession() = coroutineScope {
        val factory = PreparedSocketFactory()
        val realtimeClient = createSupabaseClient(config.supabaseUrl, config.publishableKey) {
            defaultLogLevel = LogLevel.NONE
            httpEngine = engine
            defaultSerializer = KotlinXSerializer(kitchenJson)
            httpConfig {
                install(WebSockets) {
                    contentConverter = KotlinxWebsocketSerializationConverter(kitchenJson)
                }
            }
            install(Realtime) {
                websocketFactory = factory
                connectOnSubscribe = false
                accessToken = { client.auth.currentAccessTokenOrNull() }
            }
        }
        var socket: OwnedKitchenSocket? = null
        try {
            val channel = realtimeClient.channel("kitchen-progress")
            val inserts = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
                table = "tien_trinh_bep"
            }
            val updates = channel.postgresChangeFlow<PostgresAction.Update>(schema = "public") {
                table = "tien_trinh_bep"
            }
            launch(start = CoroutineStart.UNDISPATCHED) { inserts.collect { mutableChanges.tryEmit(Unit) } }
            launch(start = CoroutineStart.UNDISPATCHED) { updates.collect { mutableChanges.tryEmit(Unit) } }
            val url = "${config.supabaseUrl.trimEnd('/').replaceFirst("https://", "wss://")}/realtime/v1/websocket"
            val session = withTimeout(CONNECT_TIMEOUT_MS) {
                realtimeClient.httpClient.httpClient.webSocketSession(url) {
                    this.url.parameters.append("apikey", config.publishableKey)
                    this.url.parameters.append("vsn", "1.0.0")
                }
            }
            val guardedSocket = OwnedKitchenSocket(KtorRealtimeWebsocket(session), this)
            socket = guardedSocket
            factory.socket = guardedSocket
            // The prepared factory returns synchronously: no network inside SDK.connect.
            withContext(NonCancellable) { realtimeClient.realtime.connect() }
            launch(start = CoroutineStart.UNDISPATCHED) {
                client.auth.sessionStatus.collect { status ->
                    if (status is SessionStatus.Authenticated) {
                        realtimeClient.realtime.setAuth(status.session.accessToken)
                    }
                }
            }
            withTimeout(CONNECT_TIMEOUT_MS) {
                channel.subscribe(blockUntilSubscribed = true)
                guardedSocket.joinAccepted.await()
            }
            if (guardedSocket.failed.isCompleted) return@coroutineScope
            mutableConnection.value = LiveConnection.CONNECTED
            mutableChanges.tryEmit(Unit) // initial ready AND every genuine rejoin require a snapshot
            guardedSocket.failed.await()
        } finally {
            mutableConnection.value = LiveConnection.DISCONNECTED
            coroutineContext.cancelChildren()
            withContext(NonCancellable) {
                realtimeClient.realtime.disconnect()
                socket?.disconnect()
                realtimeClient.realtime.removeAllChannels()
                // Ktor's webSocketSession opens in the HttpClient scope. Cancel it
                // explicitly so a timed-out upgrade cannot finish after backgrounding.
                realtimeClient.httpClient.httpClient.coroutineContext.cancel()
                realtimeClient.close()
            }
        }
    }
}

private fun loginRequired() = KitchenException("Phiên đăng nhập đã kết thúc. Vui lòng đăng nhập lại.", needsLogin = true)

private fun loginError(error: Exception): KitchenException = when {
    error is RestException && error.statusCode == 429 ->
        KitchenException("Đăng nhập quá nhiều lần. Vui lòng chờ một lúc rồi thử lại.")
    error is RestException &&
        (error.statusCode == 400 || error.statusCode == 401 || error.statusCode == 403 || error.statusCode == 422) ->
        KitchenException("Không đăng nhập được tài khoản bếp. Vui lòng kiểm tra mật khẩu.")
    else -> KitchenException("Chưa kết nối được dịch vụ đăng nhập. Vui lòng kiểm tra mạng và thử lại.")
}

private fun apiError(error: Exception, operation: String): KitchenException = when {
    error is PostgrestRestException && error.code == "42501" ->
        KitchenException("Tài khoản này không có quyền thao tác bếp. Vui lòng dùng tài khoản bếp đã được cấp quyền.")
    error is PostgrestRestException && error.code == "P0002" ->
        KitchenException("Không còn tìm thấy đơn này. Vui lòng làm mới danh sách.")
    error is PostgrestRestException && error.code == "55000" ->
        KitchenException("Đơn chưa đủ điều kiện thao tác hoặc đã kết thúc. Vui lòng làm mới danh sách.")
    error is PostgrestRestException && error.code == "22023" ->
        KitchenException("Dữ liệu gửi chưa hợp lệ. Vui lòng làm mới danh sách.")
    error is SerializationException ->
        KitchenException("Dữ liệu đơn bếp chưa hợp lệ. Vui lòng thử làm mới.")
    error is RestException && error.statusCode == 401 ->
        KitchenException("Phiên xác thực chưa dùng được. Vui lòng thử làm mới; nếu vẫn lỗi, đăng xuất và đăng nhập lại.")
    else -> KitchenException("Chưa xác nhận được kết quả $operation. Kiểm tra mạng rồi làm mới hoặc thử lại cùng đơn.")
}

private class PreparedSocketFactory : RealtimeWebsocketFactory {
    lateinit var socket: OwnedKitchenSocket
    override suspend fun create(url: String): RealtimeWebsocket = socket
}

// Socket-only lifecycle guard, not another Phoenix client or event cache.
// No errors/payloads are logged, persisted, attached to exceptions, or exposed to UI.
private class OwnedKitchenSocket(
    private val delegate: RealtimeWebsocket,
    private val owner: CoroutineScope,
) : RealtimeWebsocket {
    val failed = CompletableDeferred<Unit>()
    val joinAccepted = CompletableDeferred<Unit>()
    private val stopped = AtomicBoolean(false)
    private var heartbeatWatchdog: Job? = null
    @Volatile private var heartbeatRef: String? = null

    override val hasIncomingMessages: Boolean get() = !stopped.get()

    override suspend fun receive(): RealtimeMessage {
        try {
            val message = delegate.receive()
            if (message.topic == "phoenix" && message.ref == heartbeatRef) {
                heartbeatWatchdog?.cancel()
                heartbeatRef = null
            }
            inspectHealth(message)
            return message
        } catch (cancelled: CancellationException) {
            throw cancelled // SDK message loop checks !isActive before reconnecting.
        } catch (_: Exception) {
            failed.complete(Unit)
            // The repository immediately disconnects/cancels the SDK's receive job.
            // Throwing here would trigger 3.1.4's detached reconnect scope instead.
            awaitCancellation()
        }
    }

    override suspend fun send(message: RealtimeMessage) {
        if (stopped.get()) return
        try {
            if (message.topic == "phoenix" && message.event == "heartbeat") {
                heartbeatRef = message.ref
                heartbeatWatchdog?.cancel()
                heartbeatWatchdog = owner.launch {
                    // Detect missing reply before SDK's next 15s heartbeat can launch
                    // an unowned reconnect. The SDK still generates/handles heartbeats.
                    delay(10_000)
                    failed.complete(Unit)
                }
            }
            delegate.send(message)
        } catch (_: Exception) {
            // Never infer delivery from send. Only an accepted join makes us healthy;
            // all transport failures wake the owner for disconnect/rejoin+snapshot.
            failed.complete(Unit)
        }
    }

    override suspend fun blockUntilDisconnect() = failed.await()

    override fun disconnect() {
        if (stopped.compareAndSet(false, true)) {
            heartbeatWatchdog?.cancel()
            delegate.disconnect()
            failed.complete(Unit)
        }
    }

    private fun inspectHealth(message: RealtimeMessage) {
        val payloadStatus = (message.payload["status"] as? JsonPrimitive)?.content
        if (message.event == "phx_error" || message.event == "phx_close" || payloadStatus == "error") {
            failed.complete(Unit)
        }
        if (message.event != "phx_reply" || payloadStatus != "ok") return
        val response = message.payload["response"] as? JsonObject ?: return
        val changes = response["postgres_changes"] as? JsonArray ?: return
        var insertAccepted = false
        var updateAccepted = false
        for (change in changes) {
            val entry = change as? JsonObject ?: continue
            if ((entry["schema"] as? JsonPrimitive)?.content != "public" ||
                (entry["table"] as? JsonPrimitive)?.content != "tien_trinh_bep") continue
            when ((entry["event"] as? JsonPrimitive)?.content) {
                "INSERT" -> insertAccepted = true
                "UPDATE" -> updateAccepted = true
            }
        }
        if (insertAccepted && updateAccepted) joinAccepted.complete(Unit) else failed.complete(Unit)
    }
}
