package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.utils.DailyReminderScheduler
import com.example.laptrinhungdungdidong.utils.ReminderReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun computeNextTriggerMillis_weekdaysOnly_fridayNightRollsToMonday() {
        // 2026-12-25 is a Friday
        val fridayNight = calAt(2026, Calendar.DECEMBER, 25, 21, 0, 0).timeInMillis
        val trigger = DailyReminderScheduler.computeNextTriggerMillis(
            hour = 20,
            minute = 0,
            daysOfWeek = DailyReminderScheduler.WEEKDAYS,
            nowMillis = fridayNight
        )
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }

        assertEquals(Calendar.MONDAY, cal.get(Calendar.DAY_OF_WEEK))
        assertEquals(28, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(20, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test
    fun computeNextTriggerMillis_emptyDays_fallsBackToAllDays() {
        val now = calAt(2026, Calendar.DECEMBER, 28, 10, 0, 0).timeInMillis
        val trigger = DailyReminderScheduler.computeNextTriggerMillis(20, 0, emptySet(), now)
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }

        assertEquals(28, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(20, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun formatDaysSummary_formatsPresetsAndCustomSets() {
        assertEquals("Hằng ngày", DailyReminderScheduler.formatDaysSummary(DailyReminderScheduler.ALL_DAYS))
        assertEquals("Thứ 2 – Thứ 6", DailyReminderScheduler.formatDaysSummary(DailyReminderScheduler.WEEKDAYS))
        assertEquals("Cuối tuần", DailyReminderScheduler.formatDaysSummary(DailyReminderScheduler.WEEKEND))
        assertEquals(
            "T2, T4, T6",
            DailyReminderScheduler.formatDaysSummary(
                setOf(Calendar.FRIDAY, Calendar.MONDAY, Calendar.WEDNESDAY)
            )
        )
    }

    @Test
    fun formatNextTriggerSummary_formatsTodayTomorrowAndFutureWeekday() {
        val morning = calAt(2026, Calendar.DECEMBER, 28, 17, 45, 0).timeInMillis
        val sameDay = DailyReminderScheduler.formatNextTriggerSummary(20, 0, DailyReminderScheduler.ALL_DAYS, morning)
        assertEquals("Hôm nay lúc 20:00 (còn 2 giờ 15 phút)", sameDay)

        val night = calAt(2026, Calendar.DECEMBER, 28, 22, 0, 0).timeInMillis
        val tomorrow = DailyReminderScheduler.formatNextTriggerSummary(20, 0, DailyReminderScheduler.ALL_DAYS, night)
        assertEquals("Ngày mai lúc 20:00 (còn 22 giờ)", tomorrow)

        // Friday night -> Monday
        val fridayNight = calAt(2026, Calendar.DECEMBER, 25, 21, 0, 0).timeInMillis
        val monday = DailyReminderScheduler.formatNextTriggerSummary(20, 0, DailyReminderScheduler.WEEKDAYS, fridayNight)
        assertEquals("Thứ 2 lúc 20:00", monday)
    }

    @Test
    fun buildReminderContent_personalizesTitleAndCustomMessage() {
        val (titleStreak, bodyStreak) = ReminderReceiver.buildReminderContent(
            firstName = "Minh",
            streak = 7,
            customMessage = "",
            isTest = false,
            daySeed = 0
        )
        assertTrue(titleStreak.contains("7 ngày"))
        assertTrue(titleStreak.contains("Minh"))
        assertTrue(bodyStreak.contains("7 ngày"))

        val (titleTest, bodyCustom) = ReminderReceiver.buildReminderContent(
            firstName = null,
            streak = 0,
            customMessage = "Ôn 10 từ IELTS trước khi ngủ",
            isTest = true,
            daySeed = 1
        )
        assertTrue(titleTest.startsWith("Thử nhắc học"))
        assertEquals("Ôn 10 từ IELTS trước khi ngủ", bodyCustom)
    }

    @Test
    fun isDueNowForCatchUp_handlesOnTimeEarlyToleranceCatchUpAndDeduplication() {
        val scheduledDay = calAt(2026, Calendar.DECEMBER, 28, 20, 0, 0).timeInMillis // Monday
        val todayKey = DailyReminderScheduler.dayKey(scheduledDay)

        // 5 minutes before -> not due
        val fiveMinEarly = calAt(2026, Calendar.DECEMBER, 28, 19, 55, 0).timeInMillis
        assertFalse(
            DailyReminderScheduler.isDueNowForCatchUp(20, 0, DailyReminderScheduler.ALL_DAYS, null, scheduledDay, fiveMinEarly)
        )

        // 15 seconds early (within 30s tolerance for WorkManager) -> due
        val fifteenSecEarly = calAt(2026, Calendar.DECEMBER, 28, 19, 59, 45).timeInMillis
        assertTrue(
            DailyReminderScheduler.isDueNowForCatchUp(20, 0, DailyReminderScheduler.ALL_DAYS, null, scheduledDay, fifteenSecEarly)
        )

        // 25 minutes late (watchdog catch-up after OEM drop/boot) -> due
        val late = calAt(2026, Calendar.DECEMBER, 28, 20, 25, 0).timeInMillis
        assertTrue(
            DailyReminderScheduler.isDueNowForCatchUp(20, 0, DailyReminderScheduler.ALL_DAYS, null, scheduledDay, late)
        )

        // Already notified today -> never duplicate
        assertFalse(
            DailyReminderScheduler.isDueNowForCatchUp(20, 0, DailyReminderScheduler.ALL_DAYS, todayKey, scheduledDay, late)
        )

        // User set 08:00 at 13:00 so nextExpectedTrigger is tomorrow 08:00 -> must NOT falsely fire today at 13:30
        val tomorrowEightAm = calAt(2026, Calendar.DECEMBER, 29, 8, 0, 0).timeInMillis
        val afternoon = calAt(2026, Calendar.DECEMBER, 28, 13, 30, 0).timeInMillis
        assertFalse(
            DailyReminderScheduler.isDueNowForCatchUp(8, 0, DailyReminderScheduler.ALL_DAYS, null, tomorrowEightAm, afternoon)
        )

        // Wrong day of week (Monday when only WEEKEND is enabled) -> not due
        assertFalse(
            DailyReminderScheduler.isDueNowForCatchUp(20, 0, DailyReminderScheduler.WEEKEND, null, 0L, late)
        )
    }
}
