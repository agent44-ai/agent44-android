package ai.agent44.ui.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import ai.agent44.R
import ai.agent44.core.sdkLog

/** Shows agent44's notifications while the app is open, and turns their taps into `handlePushTap`. */
internal object PushNotifications {
    const val CHANNEL_ID = "agent44"

    fun show(context: Context, data: Map<String, String>, title: String?, body: String?) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= 24 && !manager.areNotificationsEnabled()) return
        if (title.isNullOrBlank() && body.isNullOrBlank()) return
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, context.getString(R.string.a44_notification_channel), NotificationManager.IMPORTANCE_HIGH))
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()
        launch.setPackage(context.packageName)
        launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        for ((k, v) in data) if (k.startsWith("a44_")) launch.putExtra(k, v)
        val tag = data["a44_conversation_id"] ?: data["a44_message_id"] ?: "agent44"
        val pending = PendingIntent.getActivity(context, tag.hashCode(), launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(context, CHANNEL_ID) else android.app.Notification.Builder(context)
        val icon = context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.stat_notify_chat
        val notification = builder
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(android.app.Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        try {
            manager.notify(tag, 4404, notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted (Android 13+).
            sdkLog("agent44: showing a notification failed: $e")
        }
    }
}
