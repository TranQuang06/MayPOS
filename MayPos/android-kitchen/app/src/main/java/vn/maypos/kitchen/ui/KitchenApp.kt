package vn.maypos.kitchen.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import vn.maypos.kitchen.R
import vn.maypos.kitchen.data.KitchenOrder
import vn.maypos.kitchen.data.LiveConnection

private val Vietnam = ZoneId.of("Asia/Ho_Chi_Minh")
private val PaidTime = DateTimeFormatter.ofPattern("HH:mm · dd/MM", Locale.forLanguageTag("vi-VN")).withZone(Vietnam)
private val SyncTime = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.forLanguageTag("vi-VN")).withZone(Vietnam)

@Composable
fun KitchenApp(viewModel: KitchenViewModel, notificationsEnabled: Boolean, onNotificationSettings: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    KitchenTheme {
        KitchenScreen(
            state = state,
            onLogin = viewModel::login,
            onRefresh = viewModel::refresh,
            onLogout = viewModel::logout,
            onDone = viewModel::markDone,
            onBoardReady = viewModel::onBoardReady,
            notificationsEnabled = notificationsEnabled,
            onNotificationSettings = onNotificationSettings,
        )
    }
}

/** Rendering is separate from session/network ownership; callbacks retain the existing guards. */
@Composable
internal fun KitchenScreen(
    state: KitchenUiState,
    onLogin: (String) -> Unit,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    onDone: (String) -> Unit,
    onBoardReady: (List<String>, Long) -> Unit,
    notificationsEnabled: Boolean,
    onNotificationSettings: () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = KitchenColors.Background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (notificationsEnabled) "Thông báo hệ thống đã bật"
                    else "Thông báo hệ thống đang tắt. Bật để nhận đơn và cảnh báo khi mở bếp.",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = KitchenColors.Muted,
                )
                TextButton(onClick = onNotificationSettings, modifier = Modifier.heightIn(min = 48.dp).testTag("notificationSettings")) {
                    Text(if (notificationsEnabled) "Cài đặt" else "Bật thông báo")
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (state.authenticated) {
                    KitchenBoard(state, onRefresh, onLogout, onDone, onBoardReady, state.notificationTargetCode, state.notificationTargetRevision)
                } else {
                    LoginScreen(state, onLogin)
                }
            }
        }
    }
}

@Composable
private fun KitchenMark(modifier: Modifier = Modifier, color: Color = KitchenColors.Primary) {
    Canvas(modifier) {
        val stroke = size.minDimension * .055f
        drawRoundRect(color, Offset(size.width * .2f, size.height * .12f), Size(size.width * .6f, size.height * .76f), CornerRadius(stroke), style = Stroke(stroke))
        for (line in 0..2) {
            val y = size.height * (.32f + .18f * line)
            drawLine(color, Offset(size.width * .32f, y), Offset(size.width * .68f, y), stroke)
        }
    }
}

@Composable
private fun LoginScreen(state: KitchenUiState, onLogin: (String) -> Unit) {
    // Password stays outside saved-state storage and is cleared after every submitted attempt.
    var password by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val submit = {
        if (!state.loginPending && password.isNotBlank()) {
            focus.clearFocus()
            onLogin(password)
            password = ""
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= 840.dp && maxHeight >= 480.dp && LocalDensity.current.fontScale <= 1.3f
        Row(Modifier.fillMaxSize()) {
            if (split) {
                Column(
                    Modifier.weight(1f).fillMaxSize().background(KitchenColors.Deep).padding(40.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    KitchenMark(Modifier.size(64.dp), Color.White)
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge, color = Color.White)
                    Spacer(Modifier.height(16.dp))
                    Text("Nhận đơn tự động\nLàm xong khi đủ món\nThu ngân hoàn tất tại POS", color = Color(0xFFD1E9E2), lineHeight = 32.sp)
                }
            }
            Box(Modifier.weight(if (split) 1.2f else 1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    if (!split) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Surface(color = KitchenColors.PrimarySurface, shape = RoundedCornerShape(12.dp)) {
                                KitchenMark(Modifier.padding(8.dp).size(36.dp))
                            }
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, color = KitchenColors.Deep, modifier = Modifier.semantics { heading() })
                        }
                    }
                    Surface(color = KitchenColors.Surface, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, KitchenColors.Border)) {
                        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Đăng nhập bếp", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                                Text("Theo dõi đơn, chế biến và chuyển món cho thu ngân.", color = KitchenColors.Muted, style = MaterialTheme.typography.bodyMedium)
                            }
                            OutlinedTextField(
                                value = state.email, onValueChange = {}, readOnly = true, enabled = !state.loginPending,
                                label = { Text("Tài khoản bếp") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("loginEmail"),
                            )
                            OutlinedTextField(
                                value = password, onValueChange = { password = it }, enabled = !state.loginPending,
                                label = { Text("Mật khẩu") }, visualTransformation = PasswordVisualTransformation(), singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submit() }),
                                modifier = Modifier.fillMaxWidth().testTag("loginPassword"),
                            )
                            state.loginError?.let { ErrorMessage(it) }
                            Button(
                                onClick = { submit() }, enabled = !state.loginPending && password.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("loginSubmit"), shape = RoundedCornerShape(8.dp),
                            ) {
                                if (state.loginPending) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                                    Spacer(Modifier.width(12.dp))
                                }
                                Text(if (state.loginPending) "Đang đăng nhập…" else "Đăng nhập")
                            }
                            Text("Đơn đã thanh toán được nhận tự động sau khi tải đủ nội dung.", color = KitchenColors.Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KitchenBoard(
    state: KitchenUiState,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    onDone: (String) -> Unit,
    onBoardReady: (List<String>, Long) -> Unit,
    targetCode: String?,
    targetRevision: Long,
) {
    val (preparing, ready) = remember(state.orders) { state.orders.partition { it.doneAt == null } }
    val preparingScroll = rememberLazyGridState()
    val readyScroll = rememberLazyGridState()
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var confirmingCode by remember(state.sessionGeneration) { mutableStateOf<String?>(null) }
    var confirmingLogout by remember(state.sessionGeneration) { mutableStateOf(false) }
    var openedTargetRevision by rememberSaveable(state.sessionGeneration) { mutableStateOf(0L) }
    val confirmingOrder = state.orders.firstOrNull { it.code == confirmingCode && it.doneAt == null && it.receivedAt != null }

    // Acknowledge the full authoritative projection after a frame, not only visible lazy tickets.
    LaunchedEffect(state.sessionGeneration, state.boardRevision, state.foreground) {
        if (state.foreground && state.boardRevision > 0) {
            withFrameNanos { }
            onBoardReady(state.orders.map { it.code }, state.boardRevision)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp && LocalDensity.current.fontScale <= 1.3f
        LaunchedEffect(targetRevision, state.foreground, state.boardRevision, confirmingCode, confirmingLogout) {
            if (targetRevision == 0L || targetRevision == openedTargetRevision || !state.foreground ||
                confirmingOrder != null || confirmingLogout) return@LaunchedEffect
            val preparingIndex = preparing.indexOfFirst { it.code == targetCode }
            val readyIndex = ready.indexOfFirst { it.code == targetCode }
            if (preparingIndex >= 0) {
                selectedTab = 0
                withFrameNanos { }
                preparingScroll.scrollToItem(preparingIndex)
            } else if (readyIndex >= 0) {
                selectedTab = 1
                withFrameNanos { }
                readyScroll.scrollToItem(readyIndex)
            }
            openedTargetRevision = targetRevision
        }
        Column(Modifier.fillMaxSize()) {
            BoardHeader(state, wide, onRefresh) { confirmingLogout = true }
            if (state.refreshing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp), color = KitchenColors.Primary, trackColor = KitchenColors.Border)
            } else {
                HorizontalDivider(color = KitchenColors.Border)
            }
            state.apiError?.let { ErrorMessage(it, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) }
            state.realtimeError?.takeIf { state.connection != LiveConnection.CONNECTED }?.let {
                Surface(color = KitchenColors.ReadySurface) {
                    Text(it, color = KitchenColors.Ready, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }
            if (wide) {
                Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrderLane("Đang làm", preparing, state, Modifier.weight(1f).fillMaxSize(), preparingScroll, { confirmingCode = it }, ready = false)
                    OrderLane("Chờ giao", ready, state, Modifier.weight(1f).fillMaxSize(), readyScroll, { confirmingCode = it }, ready = true)
                }
            } else {
                TabRow(selectedTabIndex = selectedTab, containerColor = KitchenColors.Surface, contentColor = KitchenColors.Primary) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, modifier = Modifier.heightIn(min = 48.dp).testTag("preparingTab")) {
                        Text("Đang làm (${preparing.size})", Modifier.padding(horizontal = 8.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
                    }
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, modifier = Modifier.heightIn(min = 48.dp).testTag("readyTab")) {
                        Text("Chờ giao (${ready.size})", Modifier.padding(horizontal = 8.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge, color = if (selectedTab == 1) KitchenColors.Ready else KitchenColors.Muted)
                    }
                }
                OrderLane(
                    if (selectedTab == 0) "Đang làm" else "Chờ giao", if (selectedTab == 0) preparing else ready, state,
                    Modifier.fillMaxWidth().weight(1f), if (selectedTab == 0) preparingScroll else readyScroll,
                    { confirmingCode = it }, ready = selectedTab == 1, showHeading = false,
                )
            }
        }
    }

    if (confirmingOrder != null) {
        AlertDialog(
            onDismissRequest = { confirmingCode = null },
            title = { Text("Làm xong đơn này?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(confirmingOrder.code, fontWeight = FontWeight.Bold, color = KitchenColors.Deep)
                    Text("Chỉ xác nhận khi đã làm đủ tất cả món và sẵn sàng chuyển cho thu ngân.")
                }
            },
            confirmButton = {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { confirmingCode = null },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).fillMaxHeight(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(8.dp),
                    ) { Text("Tiếp tục làm", textAlign = TextAlign.Center) }
                    Button(
                        onClick = { onDone(confirmingOrder.code); confirmingCode = null },
                        enabled = confirmingOrder.code !in state.pending && state.foreground,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).fillMaxHeight().testTag("confirmDone")
                            .semantics { contentDescription = "Xác nhận làm xong đơn ${confirmingOrder.code}" },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(8.dp),
                    ) { Text("Xác nhận", textAlign = TextAlign.Center) }
                }
            },
        )
    }
    if (confirmingLogout) {
        AlertDialog(
            onDismissRequest = { confirmingLogout = false }, title = { Text("Đăng xuất bếp?") },
            text = { Text("Cần đăng nhập lại để tiếp tục nhận đơn. Các đơn đã lưu trên hệ thống không bị xóa.") },
            confirmButton = { TextButton(onClick = { confirmingLogout = false; onLogout() }, modifier = Modifier.heightIn(min = 48.dp).testTag("confirmLogout")) { Text("Đăng xuất") } },
            dismissButton = { TextButton(onClick = { confirmingLogout = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ở lại bếp") } },
        )
    }
}

@Composable
private fun BoardHeader(state: KitchenUiState, wide: Boolean, onRefresh: () -> Unit, onLogout: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(KitchenColors.Surface).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KitchenMark(Modifier.size(24.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = KitchenColors.Deep, modifier = Modifier.semantics { heading() })
            }
            if (wide) {
                ConnectionBadge(state.connection)
                LastSynced(state)
            }
            OutlinedButton(
                onClick = onRefresh, enabled = state.foreground && !state.refreshing,
                modifier = Modifier.heightIn(min = 48.dp).testTag("refresh").semantics { contentDescription = "Làm mới danh sách đơn" },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, KitchenColors.Border),
            ) { Text(if (state.refreshing) "Đang đọc…" else "Làm mới") }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp).testTag("accountMenu").semantics { contentDescription = "Tài khoản và đăng xuất" }) {
                    Canvas(Modifier.size(24.dp)) {
                        for (dot in 0..2) drawCircle(KitchenColors.Deep, radius = 2.dp.toPx(), center = Offset(size.width / 2, size.height * (.25f + dot * .25f)))
                    }
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    Text(state.email, color = KitchenColors.Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.widthIn(max = 280.dp).padding(16.dp))
                    DropdownMenuItem(text = { Text("Đăng xuất") }, onClick = { menuOpen = false; onLogout() }, modifier = Modifier.heightIn(min = 48.dp).testTag("logout"))
                }
            }
        }
        if (!wide) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ConnectionBadge(state.connection)
                Spacer(Modifier.weight(1f))
                LastSynced(state)
            }
        }
    }
}

@Composable
private fun LastSynced(state: KitchenUiState) {
    Text(
        state.lastSyncedAt?.let { "Đã đọc ${SyncTime.format(it)}" } ?: if (state.refreshing) "Đang đọc đơn…" else "Chưa đọc dữ liệu",
        style = MaterialTheme.typography.bodySmall, color = KitchenColors.Muted, modifier = Modifier.testTag("lastSynced"),
    )
}

@Composable
private fun ConnectionBadge(connection: LiveConnection) {
    val connected = connection == LiveConnection.CONNECTED
    val text = when (connection) {
        LiveConnection.CONNECTED -> "Trực tiếp"
        LiveConnection.CONNECTING -> "Đang kết nối"
        LiveConnection.DISCONNECTED -> "Mất trực tiếp"
    }
    StatusBadge(text, if (connected) KitchenColors.Deep else KitchenColors.Ready, if (connected) KitchenColors.PrimarySurface else KitchenColors.ReadySurface, Modifier.testTag("realtimeStatus"))
}

@Composable
private fun OrderLane(
    title: String,
    orders: List<KitchenOrder>,
    state: KitchenUiState,
    modifier: Modifier,
    scrollState: LazyGridState,
    onDone: (String) -> Unit,
    ready: Boolean,
    showHeading: Boolean = true,
) {
    val color = if (ready) KitchenColors.Ready else KitchenColors.Primary
    Column(modifier.testTag(if (ready) "readyLane" else "preparingLane")) {
        if (showHeading) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(color, RoundedCornerShape(3.dp)))
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                StatusBadge(orders.size.toString(), if (ready) KitchenColors.Ready else KitchenColors.Deep, if (ready) KitchenColors.ReadySurface else KitchenColors.PrimarySurface)
            }
        }
        if (orders.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    KitchenMark(Modifier.size(48.dp), KitchenColors.Muted)
                    Text(
                        when {
                            state.boardRevision == 0L && state.refreshing -> "Đang đọc đơn…"
                            state.boardRevision == 0L -> "Chưa có dữ liệu đơn"
                            ready -> "Chưa có đơn chờ giao"
                            else -> "Không có đơn đang làm"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        when {
                            state.boardRevision == 0L -> "Dùng Làm mới để đọc danh sách từ hệ thống. Bếp chỉ tự nhận sau khi đọc đủ nội dung."
                            state.connection != LiveConnection.CONNECTED -> "Cập nhật trực tiếp chưa sẵn sàng. Dùng Làm mới để kiểm tra đơn mới."
                            ready -> "Đơn làm xong sẽ ở đây đến khi thu ngân giao món và hoàn tất tại POS."
                            else -> "Đơn đã thanh toán sẽ xuất hiện khi hệ thống nhận được cập nhật."
                        },
                        color = KitchenColors.Muted, style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (LocalDensity.current.fontScale > 1.3f) 400.dp else 320.dp),
                state = scrollState, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = if (showHeading) 0.dp else 10.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(orders, key = { it.code }) { order ->
                    OrderTicket(order, state.pending[order.code], state.orderErrors[order.code], state.foreground, onDone)
                }
            }
        }
    }
}

@Composable
private fun OrderTicket(order: KitchenOrder, operation: OrderOperation?, error: String?, foreground: Boolean, onDone: (String) -> Unit) {
    val done = order.doneAt != null
    val accent = if (done) KitchenColors.Ready else if (order.receivedAt != null) KitchenColors.Primary else KitchenColors.Muted
    val status = when {
        operation == OrderOperation.RECEIVE -> "Đang nhận…"
        operation == OrderOperation.DONE -> "Đang xác nhận…"
        done -> "Chờ giao"
        order.receivedAt != null -> "Đã nhận"
        else -> "Chưa xác nhận"
    }
    val stateSurface = if (done) KitchenColors.ReadySurface else if (order.receivedAt != null) KitchenColors.PrimarySurface else KitchenColors.Background
    val summary = remember(order.items) { "${order.items.sumOf { it.quantity }} món · ${order.items.size} dòng" }
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("order_${order.code}"), shape = RoundedCornerShape(12.dp),
        color = KitchenColors.Surface, border = BorderStroke(1.dp, if (done) KitchenColors.Ready else KitchenColors.Border),
    ) {
        Column {
            Column(Modifier.fillMaxWidth().background(stateSurface).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    Text(order.code, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = KitchenColors.Deep, modifier = Modifier.weight(1f).semantics { heading() })
                    StatusBadge(status, accent, KitchenColors.Surface)
                }
                Text("Thanh toán ${formatPaidAt(order.paidAt)}", style = MaterialTheme.typography.bodySmall, color = KitchenColors.Muted)
                if (order.receivedAt != null) {
                    Text(
                        "Nhận ${formatClock(order.receivedAt)}" + (order.doneAt?.let { " · Xong ${formatClock(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = KitchenColors.Muted,
                    )
                }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    order.items.forEach { item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Surface(color = stateSurface, shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    item.quantity.toString(), fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = accent,
                                    modifier = Modifier.widthIn(min = 32.dp).padding(horizontal = 6.dp, vertical = 2.dp).semantics { contentDescription = "Số lượng ${item.quantity}" },
                                )
                            }
                            Text(item.name, modifier = Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                if (order.note.isNotBlank()) {
                    Surface(color = KitchenColors.Background, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, KitchenColors.Border)) {
                        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Ghi chú cho bếp", color = KitchenColors.Deep, style = MaterialTheme.typography.labelMedium)
                            Text(order.note, color = KitchenColors.Ink, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                error?.let { ErrorMessage(it) }
                HorizontalDivider(color = KitchenColors.Border)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(summary, color = KitchenColors.Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    if (!done) {
                        Button(
                            onClick = { onDone(order.code) }, enabled = foreground && order.receivedAt != null && operation == null,
                            modifier = Modifier.widthIn(max = 200.dp).heightIn(min = 48.dp).testTag("done_${order.code}").semantics { contentDescription = "Làm xong đơn ${order.code}" },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(8.dp), colors = ButtonDefaults.buttonColors(containerColor = KitchenColors.Primary),
                        ) {
                            if (operation != null) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = KitchenColors.Muted)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(when (operation) {
                                OrderOperation.DONE -> "Đang xác nhận…"
                                OrderOperation.RECEIVE -> "Đang nhận đơn…"
                                null -> if (order.receivedAt == null) "Chờ nhận đơn" else "Làm xong"
                            })
                        }
                    } else {
                        Text("Thu ngân hoàn tất tại POS", color = KitchenColors.Ready, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String, color: Color, background: Color, modifier: Modifier = Modifier) {
    Surface(modifier, color = background, shape = RoundedCornerShape(6.dp)) {
        Text(text, color = color, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

@Composable
private fun ErrorMessage(message: String, modifier: Modifier = Modifier) {
    Surface(modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = KitchenColors.ErrorSurface, shape = RoundedCornerShape(8.dp)) {
        Text(message, color = KitchenColors.Error, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatPaidAt(value: String): String = try {
    PaidTime.format(Instant.parse(value))
} catch (_: Exception) {
    "Giờ chưa rõ"
}

private val ClockTime = DateTimeFormatter.ofPattern("HH:mm", Locale.forLanguageTag("vi-VN")).withZone(Vietnam)

private fun formatClock(value: String): String = try {
    ClockTime.format(Instant.parse(value))
} catch (_: Exception) {
    "Chưa rõ"
}
