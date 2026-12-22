package vn.maypos.kitchen.ui

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.util.UUID
import vn.maypos.kitchen.MainActivity
import vn.maypos.kitchen.R

/** Only publishes while the caller is foreground; Android owns sound, vibration and the drawer. */
internal class KitchenSystemNotifications(
    context: Context,
    private val activityClass: Class<*> = MainActivity::class.java,
) {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(NotificationManager::class.java)
    private val tracker = KitchenDeliveryTracker()
    private val targets = mutableMapOf<String, KitchenNotice>()
    private var sessionId = ""

    init {
        val channel = NotificationChannel(CHANNEL_ID, "Thông báo bếp", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Đơn mới, việc đang chờ và cảnh báo kết nối/thao tác bếp"
            enableVibration(true)
            setSound(Settings.System.DEFAULT_NOTIFICATION_URI, AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        }
        manager.createNotificationChannel(channel)
    }

    fun resetSession(id: String) {
        if (sessionId == id) return
        // Also removes stale notifications after process death; never touches other app channels/tags.
        manager.activeNotifications.filter { it.tag?.startsWith(TAG_PREFIX) == true }
            .forEach { manager.cancel(it.tag, it.id) }
        targets.clear()
        sessionId = id
        tracker.resetSession(id)
    }

    fun enabled(): Boolean =
        (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE

    fun publish(notices: List<KitchenNotice>, foreground: Boolean) {
        tracker.claim(notices, foreground, enabled()).forEach { delivery ->
            val token = UUID.randomUUID().toString()
            val uri = Uri.Builder().scheme("maypos-kitchen").authority(context.packageName)
                .appendPath(sessionId).appendPath(token).build()
            val intent = Intent(context, activityClass).setAction(OPEN_ACTION).setData(uri)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pending = PendingIntent.getActivity(context, delivery.notificationId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notice = delivery.notice
            val notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_kitchen_notification)
                .setContentTitle(if (notice.important) context.getString(R.string.notification_warning_title, context.getString(R.string.app_name))
                    else context.getString(R.string.app_name))
                .setContentText(notice.message)
                .setStyle(Notification.BigTextStyle().bigText(notice.message))
                .setCategory(if (notice.important) Notification.CATEGORY_ERROR else Notification.CATEGORY_EVENT)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()
            try {
                manager.notify(TAG_PREFIX + sessionId, delivery.notificationId, notification)
                targets[token] = notice
            } catch (_: SecurityException) {
                // Permission may be revoked between checking and posting. No local sound/fallback popup.
                pending.cancel()
            }
        }
    }

    /** External extras never select/fetch an order. Only opaque capabilities issued in this RAM session work. */
    fun consumeOpenIntent(intent: Intent): KitchenNotice? {
        if (intent.action != OPEN_ACTION || intent.component != ComponentName(context, activityClass)) return null
        val uri = intent.data ?: return null
        if (uri.scheme != "maypos-kitchen" || uri.authority != context.packageName ||
            uri.query != null || uri.fragment != null || uri.pathSegments.size != 2 ||
            uri.pathSegments[0] != sessionId) return null
        return targets.remove(uri.pathSegments[1])
    }

    fun settingsIntent(): Intent = if (!manager.areNotificationsEnabled()) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
    }
    companion object {
        const val CHANNEL_ID = "kitchen_notices_v1"
        private const val TAG_PREFIX = "maypos.kitchen.notice."
        private const val OPEN_ACTION = "vn.maypos.kitchen.OPEN_NOTICE"
    }
}
