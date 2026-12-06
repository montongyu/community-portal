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
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

internal const val MEDICATION_CHANNEL_ID = "health_med_reminders_v2"
private const val REMINDER_PREFS = "health_med_reminder_prefs"
private const val KEY_REMINDER_IDS = "scheduled_ids"
private const val EXTRA_PLAN_ID = "plan_id"
private const val EXTRA_MEDICINE = "medicine_name"
private const val EXTRA_DOSAGE = "dosage"
private const val EXTRA_TIMING = "meal_timing_label"
private const val EXTRA_TIME = "remind_time"

internal class MedicationReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val planId = intent.getLongExtra(EXTRA_PLAN_ID, 0L)
        if (planId <= 0L) return
        val medicine = intent.getStringExtra(EXTRA_MEDICINE).orEmpty().ifBlank { "每日药品" }
        val dosage = intent.getStringExtra(EXTRA_DOSAGE).orEmpty()
        val timing = intent.getStringExtra(EXTRA_TIMING).orEmpty()
        val remindTime = intent.getStringExtra(EXTRA_TIME).orEmpty()

        showMedicationNotificationNow(context, planId, medicine, dosage, timing, remindTime)

        // Reschedule for the same time tomorrow so daily reminders continue automatically.
        val time = parseReminderTime(remindTime) ?: return
        val nextTrigger = LocalDate.now().plusDays(1).atTime(time)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        scheduleSingleAlarm(context, planId, medicine, dosage, timing, remindTime, nextTrigger)
    }
}

internal fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

internal fun canScheduleExactMedicationAlarms(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        (context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true)

internal fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(
        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

internal fun ensureMedicationChannel(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    if (manager.getNotificationChannel(MEDICATION_CHANNEL_ID) != null) return
    val channel = NotificationChannel(
        MEDICATION_CHANNEL_ID,
        "每日服药提醒",
        NotificationManager.IMPORTANCE_HIGH,
    ).apply {
        description = "按家庭用药计划在每日设定时间发出横幅与震动提醒按时服药"
        enableVibration(true)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }
    manager.createNotificationChannel(channel)
}

internal fun showMedicationNotificationNow(
    context: Context,
    planId: Long,
    medicine: String,
    dosage: String,
    timing: String,
    remindTime: String,
): Boolean {
    ensureMedicationChannel(context)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        return false
    }
    val openApp = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val contentIntent = PendingIntent.getActivity(
        context,
        planId.toInt(),
        openApp,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val detail = buildString {
        if (remindTime.isNotBlank()) append(remindTime).append(" · ")
        if (timing.isNotBlank()) append(timing).append(" · ")
        append("请按时服用 ")
        append(medicine.ifBlank { "每日药品" })
        if (dosage.isNotBlank()) append("（").append(dosage).append("）")
    }
    val notification = Notification.Builder(context, MEDICATION_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setContentTitle("该吃药了：${medicine.ifBlank { "每日药品" }}")
        .setContentText(detail)
        .setStyle(Notification.BigTextStyle().bigText(detail))
        .setCategory(Notification.CATEGORY_ALARM)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setContentIntent(contentIntent)
        .setAutoCancel(true)
        .build()
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    manager.notify((planId % 100_000L).toInt() + 6000, notification)
    return true
}

internal fun scheduleMedicationReminders(context: Context, plans: List<JSONObject>): Int {
    ensureMedicationChannel(context)
    val prefs = context.getSharedPreferences(REMINDER_PREFS, Context.MODE_PRIVATE)
    val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return 0

    val previousIds = prefs.getStringSet(KEY_REMINDER_IDS, emptySet()).orEmpty()
    for (rawId in previousIds) {
        val oldId = rawId.toLongOrNull() ?: continue
        val intent = Intent(context, MedicationReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            reminderRequestCode(oldId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
    }

    val now = LocalDateTime.now()
    val today = now.toLocalDate()
    val scheduledIds = mutableSetOf<String>()
    var scheduledCount = 0

    for (plan in plans) {
        if (!plan.optBoolean("active", true)) continue
        val planId = plan.optLong("id", 0L)
        if (planId <= 0L) continue
        val endDateRaw = plan.field("endDate")
        val endDate = if (endDateRaw.isBlank()) null else runCatching { LocalDate.parse(endDateRaw) }.getOrNull()
        if (endDate != null && today.isAfter(endDate)) continue

        val remindTimeRaw = plan.field("remindTime")
        val time = parseReminderTime(remindTimeRaw) ?: continue
        var triggerAt = today.atTime(time)
        if (!triggerAt.isAfter(now.plusSeconds(1))) {
            triggerAt = today.plusDays(1).atTime(time)
        }
        if (endDate != null && triggerAt.toLocalDate().isAfter(endDate)) continue

        val triggerMillis = triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val medicine = plan.field("medicineName")
        val dosage = plan.field("dosage")
        val timing = plan.field("mealTimingLabel")
        scheduleSingleAlarm(context, planId, medicine, dosage, timing, remindTimeRaw, triggerMillis)
        scheduledIds += planId.toString()
        scheduledCount++
    }

    prefs.edit().putStringSet(KEY_REMINDER_IDS, scheduledIds).apply()
    return scheduledCount
}

internal fun findFirstDueUntakenDose(context: Context, todayDoses: List<JSONObject>): JSONObject? {
    val today = LocalDate.now().toString()
    val nowTime = LocalTime.now()
    val prefs = context.getSharedPreferences(REMINDER_PREFS, Context.MODE_PRIVATE)
    val nowMs = System.currentTimeMillis()
    return todayDoses
        .filter { !it.optBoolean("taken", false) }
        .filter { dose ->
            val planId = dose.optLong("planId", 0L)
            val time = parseReminderTime(dose.field("remindTime")) ?: return@filter false
            if (nowTime.isBefore(time)) return@filter false
            val snoozeUntil = prefs.getLong("snooze_${today}_$planId", 0L)
            if (snoozeUntil > 0L) return@filter nowMs >= snoozeUntil
            !prefs.getBoolean("alerted_${today}_$planId", false)
        }
        .minByOrNull { it.field("remindTime") }
}

internal fun markDoseAlerted(context: Context, planId: Long) {
    val today = LocalDate.now().toString()
    context.getSharedPreferences(REMINDER_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putBoolean("alerted_${today}_$planId", true)
        .remove("snooze_${today}_$planId")
        .apply()
}

internal fun snoozeDoseAlert(context: Context, planId: Long, minutes: Long = 10L) {
    val today = LocalDate.now().toString()
    val until = System.currentTimeMillis() + minutes * 60_000L
    context.getSharedPreferences(REMINDER_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putBoolean("alerted_${today}_$planId", true)
        .putLong("snooze_${today}_$planId", until)
        .apply()
}

private fun scheduleSingleAlarm(
    context: Context,
    planId: Long,
    medicine: String,
    dosage: String,
    timing: String,
    remindTime: String,
    triggerAtMillis: Long,
) {
    val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
    val intent = Intent(context, MedicationReminderReceiver::class.java).apply {
        putExtra(EXTRA_PLAN_ID, planId)
        putExtra(EXTRA_MEDICINE, medicine)
        putExtra(EXTRA_DOSAGE, dosage)
        putExtra(EXTRA_TIMING, timing)
        putExtra(EXTRA_TIME, remindTime)
    }
    val pending = PendingIntent.getBroadcast(
        context,
        reminderRequestCode(planId),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    if (canScheduleExactMedicationAlarms(context)) {
        val showIntent = PendingIntent.getActivity(
            context,
            reminderRequestCode(planId) + 50_000,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exactScheduled = runCatching {
            alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent), pending)
        }.isSuccess
        if (exactScheduled) return
    }
    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
}

private fun reminderRequestCode(planId: Long): Int = ((planId % 100_000L) + 20_000L).toInt()

private fun parseReminderTime(raw: String): LocalTime? =
    runCatching { LocalTime.parse(raw.trim().take(5)) }.getOrNull()
