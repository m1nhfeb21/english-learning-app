package com.example.laptrinhungdungdidong.utils

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Background worker powered by WorkManager (JobScheduler) that guarantees daily
 * study reminders and snoozed reminders still fire even when the user exits or
 * swipes away the app, or when exact AlarmManager alarms are delayed/dropped by
 * Doze or OEM battery restrictions.
 */
class DailyReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val appCtx = applicationContext
        ReminderReceiver.ensureChannel(appCtx)

        val mode = inputData.getString(KEY_WORK_MODE) ?: MODE_DAILY_CHECK
        if (mode == MODE_SNOOZE) {
            val token = inputData.getLong(KEY_SNOOZE_TOKEN, 0L)
            DailyReminderScheduler.deliverSnoozeReminderIfNeeded(appCtx, token)
            return Result.success()
        }

        if (!DailyReminderScheduler.isEnabled(appCtx)) {
            DailyReminderScheduler.cancelBackgroundWork(appCtx)
            return Result.success()
        }

        val triggeredOrSkipped = DailyReminderScheduler.deliverScheduledReminderIfNeeded(appCtx)
        if (triggeredOrSkipped) {
            DailyReminderScheduler.rescheduleIfEnabled(appCtx)
        }
        return Result.success()
    }

    companion object {
        const val KEY_WORK_MODE = "work_mode"
        const val KEY_SNOOZE_TOKEN = "snooze_token"
        const val MODE_DAILY_CHECK = "daily_check"
        const val MODE_SNOOZE = "snooze"
    }
}
