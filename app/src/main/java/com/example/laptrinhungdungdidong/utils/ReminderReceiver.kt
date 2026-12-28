package com.example.laptrinhungdungdidong.utils

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.laptrinhungdungdidong.MainActivity
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import java.util.Calendar

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        when (intent?.action) {
            ACTION_SNOOZE_ACTION -> {
                val manager = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                manager?.cancel(NOTIFICATION_ID)
                DailyReminderScheduler.scheduleSnooze(appCtx, SNOOZE_MINUTES)
                return
            }

            ACTION_SNOOZE_FIRE -> {
                if (DailyReminderScheduler.isEnabled(appCtx)) {
                    val (title, body) = buildReminderContent(appCtx, isTest = false)
                    showNotification(appCtx, title, body)
                }
                return
            }

            else -> {
                if (!DailyReminderScheduler.isEnabled(appCtx)) return

                val shouldSkip = DailyReminderScheduler.isSkipIfStudiedToday(appCtx) &&
                    LearningStore.hasStudiedToday(appCtx)
                if (!shouldSkip) {
                    val (title, body) = buildReminderContent(appCtx, isTest = false)
                    showNotification(appCtx, title, body)
                }
                DailyReminderScheduler.rescheduleIfEnabled(appCtx)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "daily_study_reminder_v2"
        const val NOTIFICATION_ID = 2026
        const val ACTION_DAILY_REMINDER = "com.example.laptrinhungdungdidong.ACTION_DAILY_REMINDER"
        const val ACTION_SNOOZE_ACTION = "com.example.laptrinhungdungdidong.ACTION_SNOOZE_REMINDER"
        const val ACTION_SNOOZE_FIRE = "com.example.laptrinhungdungdidong.ACTION_SNOOZE_FIRE"
        const val EXTRA_FROM_REMINDER = "extra_from_reminder"
        const val SNOOZE_MINUTES = 15

        private const val OPEN_APP_REQUEST_CODE = 2001
        private const val SNOOZE_BTN_REQUEST_CODE = 2002

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Nhắc học hằng ngày",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Thông báo nhắc ôn tập từ vựng và duy trì chuỗi học tập mỗi ngày"
                enableVibration(true)
                enableLights(true)
            }
            manager.createNotificationChannel(channel)
        }

        fun buildReminderContent(context: Context, isTest: Boolean = false): Pair<String, String> {
            val user = SessionManager(context).getUser()
            val firstName = user?.fullName?.trim()?.split(" ")?.lastOrNull()?.takeIf { it.isNotBlank() }
            val streak = user?.currentStreak ?: 0
            val customMessage = DailyReminderScheduler.getCustomMessage(context)
            val daySeed = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
            return buildReminderContent(firstName, streak, customMessage, isTest, daySeed)
        }

        fun buildReminderContent(
            firstName: String?,
            streak: Int,
            customMessage: String,
            isTest: Boolean,
            daySeed: Int = 0
        ): Pair<String, String> {
            val cleanName = firstName?.trim()?.takeIf { it.isNotEmpty() }
            val cleanCustom = customMessage.trim()
            val prefix = if (isTest) "Thử nhắc học · " else ""

            val title = when {
                streak > 0 && cleanName != null -> "${prefix}Giữ chuỗi $streak ngày, $cleanName ơi!"
                streak > 0 -> "${prefix}Giữ vững chuỗi $streak ngày học nhé!"
                cleanName != null -> "${prefix}Đến giờ học tiếng Anh rồi, $cleanName!"
                else -> "${prefix}Đến giờ học tiếng Anh rồi!"
            }

            val body = if (cleanCustom.isNotEmpty()) {
                cleanCustom
            } else {
                val templates = if (streak > 0) {
                    listOf(
                        "Đừng để chuỗi $streak ngày bị đứt! Chỉ 5–10 phút ôn thẻ từ vựng hôm nay là đủ.",
                        "Bạn đang có chuỗi $streak ngày ấn tượng. Mở EngBetter ôn nhanh vài từ mới nhé!",
                        "Hoàn thành một lượt ôn thẻ hoặc luyện nói ngắn để nối dài chuỗi $streak ngày."
                    )
                } else {
                    listOf(
                        "Dành 10 phút ôn từ vựng và luyện viết để bắt đầu chuỗi ngày học hôm nay nhé.",
                        "Một vài thẻ Flashcard mỗi ngày giúp bạn nhớ từ lâu hơn gấp nhiều lần.",
                        "Mở EngBetter luyện nghe, nói hoặc ôn thẻ từ vựng ngay lúc này nhé!"
                    )
                }
                templates[kotlin.math.abs(daySeed) % templates.size]
            }

            return title to body
        }

        fun showNotification(context: Context, title: String, message: String): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                return false
            }

            ensureChannel(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return false

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_FROM_REMINDER, true)
            }
            val openPi = PendingIntent.getActivity(
                context,
                OPEN_APP_REQUEST_CODE,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
                action = ACTION_SNOOZE_ACTION
            }
            val snoozePi = PendingIntent.getBroadcast(
                context,
                SNOOZE_BTN_REQUEST_CODE,
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_book)
                .setColor(ContextCompat.getColor(context, R.color.primary))
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(openPi)
                .addAction(0, "Học ngay", openPi)
                .addAction(0, "Nhắc lại ${SNOOZE_MINUTES}p", snoozePi)
                .build()

            manager.notify(NOTIFICATION_ID, notification)
            return true
        }
    }
}
