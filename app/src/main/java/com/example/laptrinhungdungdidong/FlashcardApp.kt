package com.example.laptrinhungdungdidong

import android.app.Application
import com.example.laptrinhungdungdidong.utils.DailyReminderScheduler
import com.example.laptrinhungdungdidong.utils.ReminderReceiver

class FlashcardApp : Application() {
    companion object {
        lateinit var instance: FlashcardApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        ReminderReceiver.ensureChannel(this)
        DailyReminderScheduler.ensureBackgroundWorkScheduled(this)
    }
}
