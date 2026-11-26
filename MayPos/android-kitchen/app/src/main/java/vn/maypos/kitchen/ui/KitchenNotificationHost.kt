package vn.maypos.kitchen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One nonmodal host shared by login and both kitchen lanes. No focus requests or timers. */
@Composable
internal fun KitchenNotificationHost(
    notices: List<KitchenNotice>,
    orderCodes: Set<String>,
    onOpen: (String) -> Unit,
    onDismiss: (Long) -> Unit,
) {
    if (notices.isEmpty()) return
    Column(Modifier.fillMaxWidth().testTag("kitchenNotifications")) {
        Text("Thông báo (${notices.size})", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 192.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(notices.asReversed(), key = { it.id }) { notice ->
                Surface(color = if (notice.important) KitchenColors.ErrorSurface else KitchenColors.PrimarySurface) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            notice.message,
                            Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (notice.important) KitchenColors.Error else KitchenColors.Deep,
                        )
                        Column {
                            val target = notice.orderCode?.takeIf(orderCodes::contains)
                            if (target != null) {
                                TextButton(onClick = { onOpen(target) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Xem đơn") }
                            }
                            TextButton(onClick = { onDismiss(notice.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ẩn") }
                        }
                    }
                }
            }
        }
    }
}
