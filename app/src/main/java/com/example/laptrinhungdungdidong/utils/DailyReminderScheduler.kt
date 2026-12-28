package com.example.laptrinhungdungdidong.utils

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.laptrinhungdungdidong.MainActivity
import java.util.Calendar
import java.util.Locale

object DailyReminderScheduler {
    private const val PREFS_NAME = "daily_reminder_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HOUR = "hour"
    private const val KEY_MINUTE = "minute"
    private const val KEY_DAYS_OF_WEEK = "days_of_week"
    private const val KEY_SKIP_IF_STUDIED = "skip_if_studied_today"
    private const val KEY_CUSTOM_MESSAGE = "custom_message"
    private const val KEY_LOCAL_UPDATED_AT = "local_updated_at_ms"

    private const val REQUEST_CODE = 1007
    private const val SHOW_INTENT_REQUEST_CODE = 1008
    private const val SNOOZE_REQUEST_CODE = 1009

    const val CLOUD_OVERWRITE_GUARD_MS = 60_000L

    val ALL_DAYS: Set<Int> = setOf(
        Calendar.MONDAY,
        Calendar.TUESDAY,
        Calendar.WEDNESDAY,
        Calendar.THURSDAY,
        Calendar.FRIDAY,
        Calendar.SATURDAY,
        Calendar.SUNDAY
    )

    val WEEKDAYS: Set<Int> = setOf(
        Calendar.MONDAY,
        Calendar.TUESDAY,
        Calendar.WEDNESDAY,
        Calendar.THURSDAY,
        Calendar.FRIDAY
    )

    val WEEKEND: Set<Int> = setOf(
        Calendar.SATURDAY,
        Calendar.SUNDAY
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)
    fun getHour(context: Context): Int = prefs(context).getInt(KEY_HOUR, 20).coerceIn(0, 23)
    fun getMinute(context: Context): Int = prefs(context).getInt(KEY_MINUTE, 0).coerceIn(0, 59)

    fun getDaysOfWeek(context: Context): Set<Int> {
        val raw = prefs(context).getString(KEY_DAYS_OF_WEEK, null) ?: return ALL_DAYS
        val parsed = raw.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in Calendar.SUNDAY..Calendar.SATURDAY }
            .toSet()
        return parsed.ifEmpty { ALL_DAYS }
    }

    fun isSkipIfStudiedToday(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SKIP_IF_STUDIED, true)

    fun getCustomMessage(context: Context): String =
        prefs(context).getString(KEY_CUSTOM_MESSAGE, "").orEmpty().trim()

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    fun buildExactAlarmSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        }
    }

    fun shouldApplyCloudSettings(
        localUpdatedAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        return localUpdatedAtMs <= 0L || (nowMs - localUpdatedAtMs) >= CLOUD_OVERWRITE_GUARD_MS
    }

    fun computeNextTriggerMillis(
        hour: Int,
        minute: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Long = computeNextTriggerMillis(hour, minute, ALL_DAYS, nowMillis)

    fun computeNextTriggerMillis(
        hour: Int,
        minute: Int,
        daysOfWeek: Set<Int>,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val validDays = daysOfWeek.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
            .ifEmpty { ALL_DAYS }

        val candidate = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, safeHour)
            set(Calendar.MINUTE, safeMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        for (offset in 0..7) {
            val dayOfWeek = candidate.get(Calendar.DAY_OF_WEEK)
            if (dayOfWeek in validDays) {
                return candidate.timeInMillis
            }
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }
        return candidate.timeInMillis
    }

    /**
     * Saves reminder settings locally and updates the scheduled alarm.
     * Returns `true` when an exact alarm is active (or when disabled), `false`
     * when enabled but Android fell back to an inexact alarm because exact-alarm
     * permission is missing.
     */
    fun save(
        context: Context,
        enabled: Boolean,
        hour: Int,
        minute: Int,
        daysOfWeek: Set<Int> = getDaysOfWeek(context),
        skipIfStudiedToday: Boolean = isSkipIfStudiedToday(context),
        customMessage: String = getCustomMessage(context)
    ): Boolean {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val safeDays = daysOfWeek.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
            .ifEmpty { ALL_DAYS }
        val cleanMsg = customMessage.trim().take(120)

        prefs(context).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putInt(KEY_HOUR, safeHour)
            .putInt(KEY_MINUTE, safeMinute)
            .putString(KEY_DAYS_OF_WEEK, safeDays.sorted().joinToString(","))
            .putBoolean(KEY_SKIP_IF_STUDIED, skipIfStudiedToday)
            .putString(KEY_CUSTOM_MESSAGE, cleanMsg)
            .putLong(KEY_LOCAL_UPDATED_AT, System.currentTimeMillis())
            .apply()

        return if (enabled) {
            scheduleDaily(context, safeHour, safeMinute, safeDays)
        } else {
            cancel(context)
            true
        }
    }

    /**
     * Applies cloud reminder settings only if the user has not made a local
     * change within [CLOUD_OVERWRITE_GUARD_MS]. Returns `true` if applied.
     */
    fun applyCloudSettings(context: Context, enabled: Boolean, hour: Int, minute: Int): Boolean {
        val sp = prefs(context)
        val lastLocal = sp.getLong(KEY_LOCAL_UPDATED_AT, 0L)
        if (!shouldApplyCloudSettings(lastLocal)) {
            return false
        }
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        sp.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putInt(KEY_HOUR, safeHour)
            .putInt(KEY_MINUTE, safeMinute)
            .apply()
        if (enabled) {
            scheduleDaily(context, safeHour, safeMinute, getDaysOfWeek(context))
        } else {
            cancel(context)
        }
        return true
    }

    fun rescheduleIfEnabled(context: Context) {
        if (isEnabled(context)) {
            scheduleDaily(context, getHour(context), getMinute(context), getDaysOfWeek(context))
        }
    }

    /**
     * Schedules the next daily reminder alarm. Uses [AlarmManager.setAlarmClock]
     * when exact alarms are permitted so reminders fire on the exact minute
     * even under Doze or aggressive OEM battery optimization.
     */
    fun scheduleDaily(
        context: Context,
        hour: Int,
        minute: Int,
        daysOfWeek: Set<Int> = getDaysOfWeek(context)
    ): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pi = dailyPendingIntent(context)
        alarmManager.cancel(pi)

        val triggerAt = computeNextTriggerMillis(hour, minute, daysOfWeek)
        return scheduleAlarmAt(context, alarmManager, triggerAt, pi, useAlarmClock = true)
    }

    fun scheduleSnooze(context: Context, minutes: Int = 15): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val safeMinutes = minutes.coerceIn(1, 180)
        val pi = snoozePendingIntent(context)
        alarmManager.cancel(pi)

        val triggerAt = System.currentTimeMillis() + safeMinutes * 60_000L
        return scheduleAlarmAt(context, alarmManager, triggerAt, pi, useAlarmClock = false)
    }

    private fun scheduleAlarmAt(
        context: Context,
        alarmManager: AlarmManager,
        triggerAt: Long,
        pi: PendingIntent,
        useAlarmClock: Boolean
    ): Boolean {
        val appCtx = context.applicationContext
        if (canScheduleExactAlarms(appCtx)) {
            if (useAlarmClock) {
                val showIntent = PendingIntent.getActivity(
                    appCtx,
                    SHOW_INTENT_REQUEST_CODE,
                    Intent(appCtx, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                try {
                    alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showIntent), pi)
                    return true
                } catch (_: SecurityException) {
                    // Fall through to setExactAndAllowWhileIdle below.
                }
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                } else {
                    alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                }
                return true
            } catch (_: SecurityException) {
                // Fall through to inexact alarm below.
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            return false
        }
        alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        return true
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(dailyPendingIntent(context))
        alarmManager.cancel(snoozePendingIntent(context))
    }

    fun sendTestReminder(context: Context): Boolean {
        val (title, body) = ReminderReceiver.buildReminderContent(context.applicationContext, isTest = true)
        return ReminderReceiver.showNotification(context.applicationContext, title, body)
    }

    fun formatTime(hour: Int, minute: Int): String =
        String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    fun formatDaysSummary(daysOfWeek: Set<Int>): String {
        val valid = daysOfWeek.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
            .ifEmpty { ALL_DAYS }
        if (valid == ALL_DAYS) return "Hằng ngày"
        if (valid == WEEKDAYS) return "Thứ 2 – Thứ 6"
        if (valid == WEEKEND) return "Cuối tuần"
        val ordered = listOf(
            Calendar.MONDAY to "T2",
            Calendar.TUESDAY to "T3",
            Calendar.WEDNESDAY to "T4",
            Calendar.THURSDAY to "T5",
            Calendar.FRIDAY to "T6",
            Calendar.SATURDAY to "T7",
            Calendar.SUNDAY to "CN"
        )
        return ordered.filter { it.first in valid }.joinToString(", ") { it.second }
    }

    fun formatNextTriggerSummary(
        hour: Int,
        minute: Int,
        daysOfWeek: Set<Int> = ALL_DAYS,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val triggerAt = computeNextTriggerMillis(hour, minute, daysOfWeek, nowMillis)
        val diffMinutes = ((triggerAt - nowMillis) / 60_000L).coerceAtLeast(1L)
        val hoursLeft = diffMinutes / 60
        val minsLeft = diffMinutes % 60

        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val targetCal = Calendar.getInstance().apply { timeInMillis = triggerAt }

        val timeStr = formatTime(hour, minute)
        val sameDay = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
            nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
        val tomorrowCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        val isTomorrow = tomorrowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
            tomorrowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)

        val dayLabel = when {
            sameDay -> "Hôm nay"
            isTomorrow -> "Ngày mai"
            else -> dayNameVi(targetCal.get(Calendar.DAY_OF_WEEK))
        }

        return if (sameDay || (isTomorrow && hoursLeft < 24)) {
            val countdown = when {
                hoursLeft > 0 && minsLeft > 0 -> "còn $hoursLeft giờ $minsLeft phút"
                hoursLeft > 0 -> "còn $hoursLeft giờ"
                else -> "còn $minsLeft phút"
            }
            "$dayLabel lúc $timeStr ($countdown)"
        } else {
            "$dayLabel lúc $timeStr"
        }
    }

    private fun dayNameVi(dayOfWeek: Int): String = when (dayOfWeek) {
        Calendar.MONDAY -> "Thứ 2"
        Calendar.TUESDAY -> "Thứ 3"
        Calendar.WEDNESDAY -> "Thứ 4"
        Calendar.THURSDAY -> "Thứ 5"
        Calendar.FRIDAY -> "Thứ 6"
        Calendar.SATURDAY -> "Thứ 7"
        Calendar.SUNDAY -> "Chủ nhật"
        else -> "Hôm nay"
    }

    private fun dailyPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context.applicationContext, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_DAILY_REMINDER
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun snoozePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context.applicationContext, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_SNOOZE_FIRE
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            SNOOZE_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
