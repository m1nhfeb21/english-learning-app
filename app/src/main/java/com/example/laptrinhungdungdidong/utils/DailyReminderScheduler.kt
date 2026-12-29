package com.example.laptrinhungdungdidong.utils

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.laptrinhungdungdidong.MainActivity
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

object DailyReminderScheduler {
    private const val PREFS_NAME = "daily_reminder_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HOUR = "hour"
    private const val KEY_MINUTE = "minute"
    private const val KEY_DAYS_OF_WEEK = "days_of_week"
    private const val KEY_SKIP_IF_STUDIED = "skip_if_studied_today"
    private const val KEY_CUSTOM_MESSAGE = "custom_message"
    private const val KEY_LOCAL_UPDATED_AT = "local_updated_at_ms"
    private const val KEY_LAST_NOTIFIED_DAY = "last_notified_day_key"
    private const val KEY_NEXT_EXPECTED_TRIGGER_MS = "next_expected_trigger_ms"
    private const val KEY_PENDING_SNOOZE_TOKEN = "pending_snooze_token"

    private const val REQUEST_CODE = 1007
    private const val SHOW_INTENT_REQUEST_CODE = 1008
    private const val SNOOZE_REQUEST_CODE = 1009

    private const val UNIQUE_ONETIME_WORK = "engbetter_daily_reminder_onetime"
    private const val UNIQUE_WATCHDOG_WORK = "engbetter_daily_reminder_watchdog"
    private const val UNIQUE_SNOOZE_WORK = "engbetter_daily_reminder_snooze"
    private const val WATCHDOG_INTERVAL_MINUTES = 30L
    const val EARLY_TOLERANCE_MS = 30_000L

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

    /**
     * Defaults to `false` so newly configured reminders always fire as expected
     * even if the user already reviewed a card earlier today; users can opt in
     * via the reminder settings sheet.
     */
    fun isSkipIfStudiedToday(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SKIP_IF_STUDIED, false)

    fun getCustomMessage(context: Context): String =
        prefs(context).getString(KEY_CUSTOM_MESSAGE, "").orEmpty().trim()

    fun dayKey(timeMillis: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply { timeInMillis = timeMillis }
        return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
    }

    fun hasNotifiedToday(context: Context, nowMillis: Long = System.currentTimeMillis()): Boolean =
        prefs(context).getString(KEY_LAST_NOTIFIED_DAY, null) == dayKey(nowMillis)

    fun markNotifiedToday(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        prefs(context).edit().putString(KEY_LAST_NOTIFIED_DAY, dayKey(nowMillis)).apply()
    }

    fun clearNotifiedToday(context: Context) {
        prefs(context).edit().remove(KEY_LAST_NOTIFIED_DAY).apply()
    }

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

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun buildBatteryOptimizationSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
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

    /**
     * Pure check determining whether a scheduled daily reminder should fire right now
     * (either on-time via AlarmManager/OneTimeWorkRequest or as a catch-up via the
     * periodic WorkManager watchdog).
     */
    fun isDueNowForCatchUp(
        hour: Int,
        minute: Int,
        daysOfWeek: Set<Int>,
        lastNotifiedDayKey: String?,
        nextExpectedTriggerAtMs: Long = 0L,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val validDays = daysOfWeek.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
            .ifEmpty { ALL_DAYS }

        val todayKey = dayKey(nowMillis)
        if (lastNotifiedDayKey == todayKey) return false

        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        if (nowCal.get(Calendar.DAY_OF_WEEK) !in validDays) return false

        if (nextExpectedTriggerAtMs > 0L && nowMillis + EARLY_TOLERANCE_MS < nextExpectedTriggerAtMs) {
            return false
        }

        val todayScheduled = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, safeHour)
            set(Calendar.MINUTE, safeMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        return nowMillis + EARLY_TOLERANCE_MS >= todayScheduled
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
     * Saves reminder settings locally and updates both AlarmManager and WorkManager schedules.
     * Returns `true` when an exact alarm is active (or when disabled), `false`
     * when enabled but Android fell back to an inexact alarm + WorkManager backup.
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
        val now = System.currentTimeMillis()

        val editor = prefs(context).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putInt(KEY_HOUR, safeHour)
            .putInt(KEY_MINUTE, safeMinute)
            .putString(KEY_DAYS_OF_WEEK, safeDays.sorted().joinToString(","))
            .putBoolean(KEY_SKIP_IF_STUDIED, skipIfStudiedToday)
            .putString(KEY_CUSTOM_MESSAGE, cleanMsg)
            .putLong(KEY_LOCAL_UPDATED_AT, now)

        if (enabled) {
            val nextTrigger = computeNextTriggerMillis(safeHour, safeMinute, safeDays, now)
            editor.putLong(KEY_NEXT_EXPECTED_TRIGGER_MS, nextTrigger)
            // If user picked a future time still today, allow today's notification even if an earlier one already fired.
            if (dayKey(nextTrigger) == dayKey(now)) {
                editor.remove(KEY_LAST_NOTIFIED_DAY)
            }
            editor.apply()
            return scheduleDaily(context, safeHour, safeMinute, safeDays, now)
        } else {
            editor.remove(KEY_NEXT_EXPECTED_TRIGGER_MS).apply()
            cancel(context)
            return true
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
        val days = getDaysOfWeek(context)
        val now = System.currentTimeMillis()

        val editor = sp.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putInt(KEY_HOUR, safeHour)
            .putInt(KEY_MINUTE, safeMinute)
        if (enabled) {
            editor.putLong(KEY_NEXT_EXPECTED_TRIGGER_MS, computeNextTriggerMillis(safeHour, safeMinute, days, now))
            editor.apply()
            scheduleDaily(context, safeHour, safeMinute, days, now)
        } else {
            editor.remove(KEY_NEXT_EXPECTED_TRIGGER_MS).apply()
            cancel(context)
        }
        return true
    }

    fun rescheduleIfEnabled(context: Context) {
        if (isEnabled(context)) {
            scheduleDaily(context, getHour(context), getMinute(context), getDaysOfWeek(context))
        } else {
            cancelBackgroundWork(context)
        }
    }

    /**
     * Safe startup hook for Application.onCreate(): ensures the WorkManager watchdog
     * exists without cancelling an imminent AlarmManager wake-up.
     */
    fun ensureBackgroundWorkScheduled(context: Context) {
        if (!isEnabled(context)) return
        enqueueWatchdogWork(context)
    }

    /**
     * Delivers the scheduled daily reminder if it is due right now and hasn't
     * already been delivered today. Returns `true` if the daily reminder for today
     * was handled (either posted or intentionally skipped because already studied),
     * indicating callers should reschedule for the next occurrence.
     */
    fun deliverScheduledReminderIfNeeded(
        context: Context,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return false

        val sp = prefs(appCtx)
        val hour = getHour(appCtx)
        val minute = getMinute(appCtx)
        val days = getDaysOfWeek(appCtx)
        val lastNotified = sp.getString(KEY_LAST_NOTIFIED_DAY, null)
        val nextExpected = sp.getLong(KEY_NEXT_EXPECTED_TRIGGER_MS, 0L)

        if (!isDueNowForCatchUp(hour, minute, days, lastNotified, nextExpected, nowMillis)) {
            return false
        }

        val shouldSkip = isSkipIfStudiedToday(appCtx) && LearningStore.hasStudiedToday(appCtx, nowMillis)
        if (shouldSkip) {
            markNotifiedToday(appCtx, nowMillis)
            return true
        }

        val (title, body) = ReminderReceiver.buildReminderContent(appCtx, isTest = false)
        val posted = ReminderReceiver.showNotification(appCtx, title, body)
        if (posted) {
            markNotifiedToday(appCtx, nowMillis)
        }
        return posted
    }

    fun deliverSnoozeReminderIfNeeded(context: Context, token: Long): Boolean {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return false
        val sp = prefs(appCtx)
        val pendingToken = sp.getLong(KEY_PENDING_SNOOZE_TOKEN, 0L)
        if (pendingToken == 0L || (token != 0L && token != pendingToken)) {
            return false
        }
        sp.edit().remove(KEY_PENDING_SNOOZE_TOKEN).apply()
        val (title, body) = ReminderReceiver.buildReminderContent(appCtx, isTest = false)
        return ReminderReceiver.showNotification(appCtx, title, body)
    }

    /**
     * Schedules the next daily reminder across two independent layers:
     * 1) AlarmManager (`setAlarmClock` when exact alarms are allowed) for on-the-minute firing.
     * 2) WorkManager (`OneTimeWorkRequest` + 30-min periodic watchdog) so reminders still fire
     *    after the app is exited, swiped away, or restricted by OEM battery savers.
     */
    fun scheduleDaily(
        context: Context,
        hour: Int,
        minute: Int,
        daysOfWeek: Set<Int> = getDaysOfWeek(context),
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val appCtx = context.applicationContext
        val triggerAt = computeNextTriggerMillis(hour, minute, daysOfWeek, nowMillis)
        prefs(appCtx).edit().putLong(KEY_NEXT_EXPECTED_TRIGGER_MS, triggerAt).apply()

        enqueueOneTimeWork(appCtx, (triggerAt - nowMillis).coerceAtLeast(0L))
        enqueueWatchdogWork(appCtx)

        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pi = dailyPendingIntent(appCtx)
        alarmManager.cancel(pi)

        return scheduleAlarmAt(appCtx, alarmManager, triggerAt, pi, useAlarmClock = true)
    }

    fun scheduleSnooze(context: Context, minutes: Int = 15): Boolean {
        val appCtx = context.applicationContext
        val safeMinutes = minutes.coerceIn(1, 180)
        val delayMs = safeMinutes * 60_000L
        val triggerAt = System.currentTimeMillis() + delayMs
        val token = triggerAt

        prefs(appCtx).edit().putLong(KEY_PENDING_SNOOZE_TOKEN, token).apply()
        enqueueSnoozeWork(appCtx, delayMs, token)

        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pi = snoozePendingIntent(appCtx, token)
        alarmManager.cancel(pi)

        return scheduleAlarmAt(appCtx, alarmManager, triggerAt, pi, useAlarmClock = false)
    }

    private fun enqueueOneTimeWork(context: Context, delayMs: Long) {
        try {
            val data = Data.Builder()
                .putString(DailyReminderWorker.KEY_WORK_MODE, DailyReminderWorker.MODE_DAILY_CHECK)
                .build()
            val request = OneTimeWorkRequestBuilder<DailyReminderWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_ONETIME_WORK,
                ExistingWorkPolicy.REPLACE,
                request
            )
        } catch (_: IllegalStateException) {
            // WorkManager may not be initialized in pure JVM tests.
        }
    }

    private fun enqueueWatchdogWork(context: Context) {
        try {
            val data = Data.Builder()
                .putString(DailyReminderWorker.KEY_WORK_MODE, DailyReminderWorker.MODE_DAILY_CHECK)
                .build()
            val request = PeriodicWorkRequestBuilder<DailyReminderWorker>(
                WATCHDOG_INTERVAL_MINUTES,
                TimeUnit.MINUTES
            )
                .setInputData(data)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WATCHDOG_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        } catch (_: IllegalStateException) {
            // WorkManager may not be initialized in pure JVM tests.
        }
    }

    private fun enqueueSnoozeWork(context: Context, delayMs: Long, token: Long) {
        try {
            val data = Data.Builder()
                .putString(DailyReminderWorker.KEY_WORK_MODE, DailyReminderWorker.MODE_SNOOZE)
                .putLong(DailyReminderWorker.KEY_SNOOZE_TOKEN, token)
                .build()
            val request = OneTimeWorkRequestBuilder<DailyReminderWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_SNOOZE_WORK,
                ExistingWorkPolicy.REPLACE,
                request
            )
        } catch (_: IllegalStateException) {
            // WorkManager may not be initialized in pure JVM tests.
        }
    }

    fun cancelBackgroundWork(context: Context) {
        try {
            val wm = WorkManager.getInstance(context.applicationContext)
            wm.cancelUniqueWork(UNIQUE_ONETIME_WORK)
            wm.cancelUniqueWork(UNIQUE_WATCHDOG_WORK)
            wm.cancelUniqueWork(UNIQUE_SNOOZE_WORK)
        } catch (_: IllegalStateException) {
        }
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
        val appCtx = context.applicationContext
        prefs(appCtx).edit().remove(KEY_PENDING_SNOOZE_TOKEN).apply()
        cancelBackgroundWork(appCtx)
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(dailyPendingIntent(appCtx))
        alarmManager.cancel(snoozePendingIntent(appCtx, 0L))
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

    private fun snoozePendingIntent(context: Context, token: Long): PendingIntent {
        val intent = Intent(context.applicationContext, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_SNOOZE_FIRE
            putExtra(DailyReminderWorker.KEY_SNOOZE_TOKEN, token)
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            SNOOZE_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
