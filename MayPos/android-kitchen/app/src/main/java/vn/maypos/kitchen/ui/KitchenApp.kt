package vn.maypos.kitchen.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import vn.maypos.kitchen.data.KitchenOrder
import vn.maypos.kitchen.data.LiveConnection

private val Petrol = Color(0xFF116A70)
private val Ink = Color(0xFF18343B)
private val Floor = Color(0xFFF1F5F5)
private val Amber = Color(0xFF9A5800)
private val AmberFloor = Color(0xFFFFF2D7)
private val DoneGreen = Color(0xFF236348)
private val Rule = Color(0xFFCEDBDC)
private val Muted = Color(0xFF4D6469)
private val ErrorInk = Color(0xFFA12C25)
private val Vietnam = ZoneId.of("Asia/Ho_Chi_Minh")
private val PaidTime = DateTimeFormatter.ofPattern("HH:mm · dd/MM", Locale.forLanguageTag("vi-VN")).withZone(Vietnam)
private val SyncTime = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.forLanguageTag("vi-VN")).withZone(Vietnam)

@Composable
fun KitchenApp(viewModel: KitchenViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Petrol,
            onPrimary = Color.White,
            background = Floor,
            onBackground = Ink,
            surface = Color.White,
            onSurface = Ink,
            surfaceVariant = Floor,
            onSurfaceVariant = Muted,
            outline = Rule,
            error = ErrorInk,
        ),
        typography = Typography(
            bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 18.sp, lineHeight = 26.sp),
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 18.sp, lineHeight = 26.sp),
            bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 23.sp),
            titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold),
            titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold),
            labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Floor) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                if (state.authenticated) {
                    KitchenBoard(state, viewModel)
                } else {
                    LoginScreen(state, viewModel::login)
                }
            }
        }
    }
}

@Composable
private fun LoginScreen(state: KitchenUiState, onLogin: (String) -> Unit) {
    // Never save a password to the saved-state registry or retain it across the login screen.
    var password by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val submit = {
        if (!state.loginPending && password.isNotBlank()) {
            focus.clearFocus()
            onLogin(password)
            password = ""
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MayPos Bếp", style = MaterialTheme.typography.titleLarge, color = Petrol, modifier = Modifier.semantics { heading() })
                Text("Đăng nhập bếp", style = MaterialTheme.typography.titleLarge)
                Text("Đơn đã thanh toán sẽ hiện ở đây. Bếp tự nhận đơn sau khi đọc đủ nội dung.", color = Muted)
            }
            OutlinedTextField(
                value = state.email,
                onValueChange = {},
                readOnly = true,
                enabled = !state.loginPending,
                label = { Text("Tài khoản bếp") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("loginEmail").semantics { contentDescription = "Tài khoản bếp" },
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                enabled = !state.loginPending,
                label = { Text("Mật khẩu") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().testTag("loginPassword").semantics { contentDescription = "Mật khẩu bếp" },
            )
            state.loginError?.let { ErrorMessage(it) }
            Button(
                onClick = { submit() },
                enabled = !state.loginPending && password.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("loginSubmit"),
                shape = RoundedCornerShape(8.dp),
            ) {
                if (state.loginPending) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(12.dp))
                }
                Text(if (state.loginPending) "Đang đăng nhập…" else "Đăng nhập")
            }
        }
    }
}

@Composable
private fun KitchenBoard(state: KitchenUiState, viewModel: KitchenViewModel) {
    val preparing = state.orders.filter { it.doneAt == null }
    val ready = state.orders.filter { it.doneAt != null }
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var confirmingCode by remember(state.sessionGeneration) { mutableStateOf<String?>(null) }
    val confirmingOrder = state.orders.firstOrNull { it.code == confirmingCode && it.doneAt == null && it.receivedAt != null }

    LaunchedEffect(state.sessionGeneration, state.boardRevision, state.foreground) {
        if (state.foreground && state.boardRevision > 0) {
            withFrameNanos { }
            viewModel.onBoardReady(state.orders.map { it.code }, state.boardRevision)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        Column(Modifier.fillMaxSize()) {
            BoardHeader(state, wide, viewModel::refresh, viewModel::logout)
            if (state.refreshing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp), color = Petrol, trackColor = Rule)
            } else {
                HorizontalDivider(color = Rule)
            }
            state.apiError?.let { message ->
                ErrorMessage(message, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp))
            }
            state.realtimeError?.takeIf { state.connection != LiveConnection.CONNECTED }?.let { message ->
                Text(message, color = Amber, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            if (wide) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    OrderLane(
                        "Đang làm", preparing, state, Modifier.weight(1f).fillMaxSize(),
                        onDone = { confirmingCode = it }, ready = false,
                    )
                    OrderLane(
                        "Chờ giao", ready, state, Modifier.weight(1f).fillMaxSize(),
                        onDone = { confirmingCode = it }, ready = true,
                    )
                }
            } else {
                TabRow(selectedTabIndex = selectedTab, containerColor = Color.White, contentColor = Petrol) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, modifier = Modifier.heightIn(min = 56.dp)) {
                        Text("Đang làm (${preparing.size})", Modifier.padding(vertical = 14.dp), fontWeight = FontWeight.SemiBold)
                    }
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, modifier = Modifier.heightIn(min = 56.dp)) {
                        Text("Chờ giao (${ready.size})", Modifier.padding(vertical = 14.dp), fontWeight = FontWeight.SemiBold)
                    }
                }
                OrderLane(
                    if (selectedTab == 0) "Đang làm" else "Chờ giao",
                    if (selectedTab == 0) preparing else ready,
                    state,
                    Modifier.fillMaxWidth().weight(1f),
                    onDone = { confirmingCode = it },
                    ready = selectedTab == 1,
                    showHeading = false,
                )
            }
        }
    }

    if (confirmingOrder != null) {
        val pending = confirmingOrder.code in state.pending
        AlertDialog(
            onDismissRequest = { confirmingCode = null },
            title = { Text("Làm xong ${confirmingOrder.code}?") },
            text = { Text("Đã làm xong toàn bộ đơn ${confirmingOrder.code}? Chỉ xác nhận khi tất cả món đã sẵn sàng giao cho thu ngân.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.markDone(confirmingOrder.code)
                        confirmingCode = null
                    },
                    enabled = !pending && state.foreground,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirmDone"),
                ) { Text("Xác nhận làm xong") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingCode = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tiếp tục làm") }
            },
        )
    }
}

@Composable
private fun BoardHeader(state: KitchenUiState, wide: Boolean, onRefresh: () -> Unit, onLogout: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("MayPos Bếp", style = MaterialTheme.typography.titleLarge, color = Petrol, modifier = Modifier.weight(1f).semantics { heading() })
            if (wide) ConnectionBadge(state.connection)
            TextButton(onClick = onLogout, modifier = Modifier.heightIn(min = 48.dp).testTag("logout").semantics { contentDescription = "Đăng xuất" }) {
                Text("Đăng xuất", color = Muted)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!wide) ConnectionBadge(state.connection)
                Text(
                    state.lastSyncedAt?.let { "Cập nhật ${SyncTime.format(it)}" }
                        ?: if (state.refreshing) "Đang đọc đơn từ bếp…" else "Chưa đọc được danh sách đơn",
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    modifier = Modifier.testTag("lastSynced"),
                )
            }
            OutlinedButton(
                onClick = onRefresh,
                enabled = state.foreground,
                modifier = Modifier.heightIn(min = 48.dp).testTag("refresh").semantics { contentDescription = "Làm mới danh sách đơn" },
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, Petrol),
            ) { Text(if (state.refreshing) "Đang đọc…" else "Làm mới") }
        }
    }
}

@Composable
private fun ConnectionBadge(connection: LiveConnection) {
    val connected = connection == LiveConnection.CONNECTED
    val text = when (connection) {
        LiveConnection.CONNECTED -> "Trực tiếp"
        LiveConnection.CONNECTING -> "Đang nối"
        LiveConnection.DISCONNECTED -> "Mất trực tiếp"
    }
    StatusBadge(text, if (connected) DoneGreen else Amber, if (connected) Color(0xFFF0F8F3) else AmberFloor, Modifier.testTag("realtimeStatus"))
}

@Composable
private fun OrderLane(
    title: String,
    orders: List<KitchenOrder>,
    state: KitchenUiState,
    modifier: Modifier,
    onDone: (String) -> Unit,
    ready: Boolean,
    showHeading: Boolean = true,
) {
    Column(modifier) {
        if (showHeading) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                StatusBadge(orders.size.toString(), if (ready) DoneGreen else Petrol, Color.White)
            }
        }
        if (orders.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            state.boardRevision == 0L -> "Dùng Làm mới để đọc danh sách từ hệ thống. Chỉ đơn đã đọc đủ mới được bếp tự nhận."
                            state.connection != LiveConnection.CONNECTED -> "Cập nhật trực tiếp chưa sẵn sàng. Dùng Làm mới để kiểm tra đơn mới."
                            ready -> "Đơn làm xong sẽ ở đây cho đến khi thu ngân giao món và hoàn tất."
                            else -> "Đơn đã thanh toán sẽ tự xuất hiện khi hệ thống nhận được cập nhật."
                        },
                        color = Muted,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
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
    val accent = if (done) DoneGreen else Petrol
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("order_${order.code}"),
        shape = RoundedCornerShape(8.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Rule),
    ) {
        Column {
            Box(Modifier.fillMaxWidth().height(5.dp).background(accent))
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(order.code, fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                    Text("Thanh toán ${formatPaidAt(order.paidAt)}", style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                HorizontalDivider(color = Rule)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    order.items.forEach { item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                            Text(
                                "${item.quantity}×",
                                fontSize = 22.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                modifier = Modifier.widthIn(min = 48.dp).semantics { contentDescription = "Số lượng ${item.quantity}" },
                            )
                            Text(item.name, modifier = Modifier.weight(1f), fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                if (order.note.isNotBlank()) {
                    Surface(color = AmberFloor, shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, Color(0xFFE5C58E))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Ghi chú", color = Amber, fontWeight = FontWeight.Bold)
                            Text(order.note, color = Ink)
                        }
                    }
                }
                val status = when {
                    operation == OrderOperation.RECEIVE -> "Đang xác nhận nhận đơn…"
                    operation == OrderOperation.DONE -> "Đang xác nhận làm xong…"
                    done -> "Đã xong · Chờ thu ngân"
                    order.receivedAt != null -> "Đã nhận · Đang làm"
                    error != null -> "Chưa xác nhận nhận đơn"
                    else -> "Đang chờ tự nhận"
                }
                StatusBadge(status, if (done) DoneGreen else if (order.receivedAt != null) Petrol else Amber, if (done) Color(0xFFF0F8F3) else if (order.receivedAt != null) Floor else AmberFloor)
                error?.let { ErrorMessage(it) }
                if (!done) {
                    Button(
                        onClick = { onDone(order.code) },
                        enabled = foreground && order.receivedAt != null && operation == null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("done_${order.code}")
                            .semantics { contentDescription = "Làm xong đơn ${order.code}" },
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Petrol),
                    ) {
                        if (operation != null) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Muted)
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(if (operation == OrderOperation.DONE) "Đang xác nhận…" else "Làm xong")
                    }
                } else {
                    Text("Thu ngân giao món và hoàn tất đơn tại POS.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String, color: Color, background: Color, modifier: Modifier = Modifier) {
    Surface(modifier, color = background, shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, color.copy(alpha = 0.5f))) {
        Text(text, color = color, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

@Composable
private fun ErrorMessage(message: String, modifier: Modifier = Modifier) {
    Text(message, color = ErrorInk, modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
}

private fun formatPaidAt(value: String): String = try {
    PaidTime.format(Instant.parse(value))
} catch (_: Exception) {
    "Giờ chưa rõ"
}
