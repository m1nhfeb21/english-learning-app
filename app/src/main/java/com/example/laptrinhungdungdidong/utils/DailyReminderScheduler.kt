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

object DailyReminderScheduler {
    private const val PREFS_NAME = "daily_reminder_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HOUR = "hour"
    private const val KEY_MINUTE = "minute"
    private const val KEY_LOCAL_UPDATED_AT = "local_updated_at_ms"
    private const val REQUEST_CODE = 1007
    const val CLOUD_OVERWRITE_GUARD_MS = 60_000L

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)
    fun getHour(context: Context): Int = prefs(context).getInt(KEY_HOUR, 20).coerceIn(0, 23)
    fun getMinute(context: Context): Int = prefs(context).getInt(KEY_MINUTE, 0).coerceIn(0, 59)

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
    ): Long {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val calendar = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, safeHour)
            set(Calendar.MINUTE, safeMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return calendar.timeInMillis
    }

    /**
     * Saves reminder settings locally and updates the scheduled alarm.
     * Returns `true` when an exact alarm is active (or when disabled), `false`
     * when enabled but Android fell back to an inexact alarm because exact-alarm
     * permission is missing.
     */
    fun save(context: Context, enabled: Boolean, hour: Int, minute: Int): Boolean {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putInt(KEY_HOUR, safeHour)
            .putInt(KEY_MINUTE, safeMinute)
            .putLong(KEY_LOCAL_UPDATED_AT, System.currentTimeMillis())
            .apply()
        return if (enabled) {
            scheduleDaily(context, safeHour, safeMinute)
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
        if (enabled) scheduleDaily(context, safeHour, safeMinute) else cancel(context)
        return true
    }

    fun rescheduleIfEnabled(context: Context) {
        if (isEnabled(context)) {
            scheduleDaily(context, getHour(context), getMinute(context))
        }
    }

    /**
     * Schedules the next daily reminder alarm. Uses [AlarmManager.setAlarmClock]
     * when exact alarms are permitted so reminders fire on the exact minute
     * even under Doze or aggressive OEM battery optimization.
     */
    fun scheduleDaily(context: Context, hour: Int, minute: Int): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pi = pendingIntent(context)
        alarmManager.cancel(pi)

        val triggerAt = computeNextTriggerMillis(hour, minute)
        val appCtx = context.applicationContext
        val showIntent = PendingIntent.getActivity(
            appCtx,
            REQUEST_CODE + 1,
            Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (canScheduleExactAlarms(appCtx)) {
            try {
                alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showIntent), pi)
                return true
            } catch (_: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    return try {
                        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        true
                    } catch (_: SecurityException) {
                        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        false
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            return true
        }
        return false
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(pendingIntent(context))
    }

    fun sendTestReminder(context: Context) {
        ReminderReceiver.showNotification(
            context.applicationContext,
            "Nhắc học thử — EngBetter",
            "Đến giờ ôn thẻ từ vựng và luyện viết hôm nay rồi. Giữ vững chuỗi học tập nhé."
        )
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context.applicationContext, ReminderReceiver::class.java)
        return PendingIntent.getBroadcast(
            context.applicationContext,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
