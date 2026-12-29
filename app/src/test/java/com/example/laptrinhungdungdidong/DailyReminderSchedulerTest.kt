package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.utils.DailyReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class DailyReminderSchedulerTest {

    private fun calAt(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Calendar {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }
    }

    @Test
    fun computeNextTriggerMillis_futureSameDay_staysSameDay() {
        val now = calAt(2026, Calendar.DECEMBER, 28, 10, 30, 0).timeInMillis
        val trigger = DailyReminderScheduler.computeNextTriggerMillis(20, 0, now)
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }

        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(28, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(20, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        assertEquals(0, cal.get(Calendar.SECOND))
    }

    @Test
    fun computeNextTriggerMillis_pastTime_schedulesNextDay() {
        val now = calAt(2026, Calendar.DECEMBER, 28, 21, 15, 0).timeInMillis
        val trigger = DailyReminderScheduler.computeNextTriggerMillis(20, 0, now)
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }

        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(29, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(20, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test
    fun computeNextTriggerMillis_exactSameMinute_rollsOverToNextDay() {
        val now = calAt(2026, Calendar.DECEMBER, 28, 20, 0, 0).timeInMillis
        val trigger = DailyReminderScheduler.computeNextTriggerMillis(20, 0, now)
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }

        assertEquals(29, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(20, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test
    fun computeNextTriggerMillis_clampsOutOfRangeHourAndMinute() {
        val now = calAt(2026, Calendar.DECEMBER, 28, 12, 0, 0).timeInMillis

        val lowTrigger = DailyReminderScheduler.computeNextTriggerMillis(-5, -10, now)
        val lowCal = Calendar.getInstance().apply { timeInMillis = lowTrigger }
        assertEquals(29, lowCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, lowCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, lowCal.get(Calendar.MINUTE))

        val highTrigger = DailyReminderScheduler.computeNextTriggerMillis(99, 99, now)
        val highCal = Calendar.getInstance().apply { timeInMillis = highTrigger }
        assertEquals(28, highCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(23, highCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(59, highCal.get(Calendar.MINUTE))
    }

    @Test
    fun shouldApplyCloudSettings_respectsLocalOverwriteGuard() {
        val now = 1_000_000L
        assertEquals(true, DailyReminderScheduler.shouldApplyCloudSettings(0L, now))
        assertEquals(false, DailyReminderScheduler.shouldApplyCloudSettings(now - 5_000L, now))
        assertEquals(false, DailyReminderScheduler.shouldApplyCloudSettings(now - (DailyReminderScheduler.CLOUD_OVERWRITE_GUARD_MS - 1L), now))
        assertEquals(true, DailyReminderScheduler.shouldApplyCloudSettings(now - DailyReminderScheduler.CLOUD_OVERWRITE_GUARD_MS, now))
        assertEquals(true, DailyReminderScheduler.shouldApplyCloudSettings(now - 120_000L, now))
    }
}
