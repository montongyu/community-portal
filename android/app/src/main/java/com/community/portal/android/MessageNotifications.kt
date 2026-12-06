package com.community.portal.android

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

internal const val MESSAGE_CHANNEL_ID = "portal_inbox_messages_v1"
internal const val EXTRA_OPEN_MESSAGES = "open_messages"
internal const val EXTRA_MESSAGE_ID = "open_message_id"

private const val MESSAGE_PREFS = "portal_message_notif_prefs"
private const val KEY_ACTIVE_ENDPOINT = "active_endpoint"
private const val KEY_ACTIVE_ACCOUNT_ID = "active_account_id"
private const val KEY_WATERMARK_PREFIX = "last_notified_id_"
private const val POLL_INTERVAL_MS = 60_000L
private const val POLL_REQUEST_CODE = 9901

internal fun ensureMessageNotificationChannel(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    if (manager.getNotificationChannel(MESSAGE_CHANNEL_ID) != null) return
    val channel = NotificationChannel(
        MESSAGE_CHANNEL_ID,
        "站内消息通知",
        NotificationManager.IMPORTANCE_HIGH,
    ).apply {
        description = "收到社区新消息、进度通知或提醒时立即发出系统通知"
        enableVibration(true)
        setShowBadge(true)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }
    manager.createNotificationChannel(channel)
}

internal fun showInboxMessageNotification(
    context: Context,
    messageId: Long,
    title: String,
    summary: String,
    totalNewCount: Int = 1,
): Boolean {
    ensureMessageNotificationChannel(context)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        return false
    }
    val openApp = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(EXTRA_OPEN_MESSAGES, true)
        putExtra(EXTRA_MESSAGE_ID, messageId)
    }
    val requestCode = if (messageId > 0L) (messageId % 100_000L).toInt() + 9000 else 9000
    val contentIntent = PendingIntent.getActivity(
        context,
        requestCode,
        openApp,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val cleanTitle = title.ifBlank { if (totalNewCount > 1) "您有 $totalNewCount 条新消息" else "收到新的站内消息" }
    val cleanSummary = summary.ifBlank { "点击查看消息详情" }
    val notification = Notification.Builder(context, MESSAGE_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_dialog_email)
        .setContentTitle(cleanTitle)
        .setContentText(cleanSummary)
        .setStyle(Notification.BigTextStyle().bigText(cleanSummary))
        .setCategory(Notification.CATEGORY_MESSAGE)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setContentIntent(contentIntent)
        .setAutoCancel(true)
        .build()
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    val notifId = if (messageId > 0L) (messageId % 100_000L).toInt() + 9000 else 8999
    manager.notify(notifId, notification)
    return true
}

internal suspend fun checkAndNotifyNewMessages(
    context: Context,
    api: AccountApi,
    accountId: Long,
): Long {
    val data = api.get("/messages?filter=UNREAD&page=1")
    val unreadCount = data.optLong("unreadCount", 0L)
    val entries = data.optJSONArray("entries")?.entries().orEmpty()
    val prefs = context.getSharedPreferences(MESSAGE_PREFS, Context.MODE_PRIVATE)
    val watermarkKey = "$KEY_WATERMARK_PREFIX${api.endpoint}_$accountId"
    val maxId = entries.maxOfOrNull { it.optLong("id", 0L) } ?: 0L

    if (!prefs.contains(watermarkKey)) {
        prefs.edit().putLong(watermarkKey, maxId).apply()
        return unreadCount
    }

    val lastNotifiedId = prefs.getLong(watermarkKey, 0L)
    val newItems = entries
        .filter { it.optLong("id", 0L) > lastNotifiedId }
        .sortedBy { it.optLong("id", 0L) }
    if (newItems.isEmpty()) {
        return unreadCount
    }

    prefs.edit().putLong(watermarkKey, maxOf(lastNotifiedId, newItems.last().optLong("id", 0L))).apply()

    if (newItems.size <= 3) {
        newItems.forEach { item ->
            showInboxMessageNotification(
                context = context,
                messageId = item.optLong("id", 0L),
                title = item.field("title"),
                summary = item.field("summary"),
                totalNewCount = 1,
            )
        }
    } else {
        val newestTwo = newItems.takeLast(2)
        newestTwo.forEach { item ->
            showInboxMessageNotification(
                context = context,
                messageId = item.optLong("id", 0L),
                title = item.field("title"),
                summary = item.field("summary"),
                totalNewCount = 1,
            )
        }
        val combinedSummary = newItems.takeLast(3).reversed()
            .joinToString("；") { it.field("title").ifBlank { "站内新消息" } }
        showInboxMessageNotification(
            context = context,
            messageId = 0L,
            title = "您有 ${newItems.size} 条新消息",
            summary = combinedSummary,
            totalNewCount = newItems.size,
        )
    }
    return unreadCount
}

private fun backgroundPollPendingIntent(context: Context): PendingIntent {
    val intent = Intent(context, MessagePollReceiver::class.java)
    return PendingIntent.getBroadcast(
        context,
        POLL_REQUEST_CODE,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

internal fun scheduleBackgroundMessagePolling(
    context: Context,
    endpoint: String,
    accountId: Long,
    delayMillis: Long = POLL_INTERVAL_MS,
) {
    if (endpoint.isBlank() || accountId <= 0L) return
    val appContext = context.applicationContext
    ensureMessageNotificationChannel(appContext)
    appContext.getSharedPreferences(MESSAGE_PREFS, Context.MODE_PRIVATE).edit()
        .putString(KEY_ACTIVE_ENDPOINT, endpoint)
        .putLong(KEY_ACTIVE_ACCOUNT_ID, accountId)
        .apply()
    val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
    val triggerAt = System.currentTimeMillis() + delayMillis
    alarmManager.setAndAllowWhileIdle(
        AlarmManager.RTC_WAKEUP,
        triggerAt,
        backgroundPollPendingIntent(appContext),
    )
}

internal fun cancelBackgroundMessagePolling(context: Context) {
    val appContext = context.applicationContext
    appContext.getSharedPreferences(MESSAGE_PREFS, Context.MODE_PRIVATE).edit()
        .remove(KEY_ACTIVE_ENDPOINT)
        .remove(KEY_ACTIVE_ACCOUNT_ID)
        .apply()
    val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
    alarmManager.cancel(backgroundPollPendingIntent(appContext))
}

internal class MessagePollReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(MESSAGE_PREFS, Context.MODE_PRIVATE)
        val endpoint = prefs.getString(KEY_ACTIVE_ENDPOINT, null).orEmpty()
        val accountId = prefs.getLong(KEY_ACTIVE_ACCOUNT_ID, 0L)
        if (endpoint.isBlank() || accountId <= 0L) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            var shouldReschedule = true
            try {
                val api = AccountApi(appContext, endpoint)
                if (!api.hasRestoredSession) {
                    shouldReschedule = false
                    cancelBackgroundMessagePolling(appContext)
                } else {
                    checkAndNotifyNewMessages(appContext, api, accountId)
                }
            } catch (failure: ApiError) {
                if (failure.code == "SESSION_EXPIRED") {
                    shouldReschedule = false
                    cancelBackgroundMessagePolling(appContext)
                }
            } catch (_: Exception) {
                // Keep background polling alive across transient offline periods.
            } finally {
                if (shouldReschedule) {
                    val currentEndpoint = prefs.getString(KEY_ACTIVE_ENDPOINT, null).orEmpty()
                    val currentAccountId = prefs.getLong(KEY_ACTIVE_ACCOUNT_ID, 0L)
                    if (currentEndpoint.isNotBlank() && currentAccountId > 0L) {
                        scheduleBackgroundMessagePolling(appContext, currentEndpoint, currentAccountId)
                    }
                }
                pending.finish()
            }
        }
    }
}
