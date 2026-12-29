package com.example.laptrinhungdungdidong.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        ) {
            val appCtx = context.applicationContext
            ReminderReceiver.ensureChannel(appCtx)
            DailyReminderScheduler.deliverScheduledReminderIfNeeded(appCtx)
            DailyReminderScheduler.rescheduleIfEnabled(appCtx)
        }
    }
}
