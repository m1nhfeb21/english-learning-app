package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.utils.PracticeQueueHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeQueueHelperTest {

    @Test
    fun resolveIndexAfterAppend_unansweredFirstQuestion_staysOnCurrent() {
        val next = PracticeQueueHelper.resolveIndexAfterAppend(
            currentIndex = 0,
            previousSize = 5,
            currentQuestionAnswered = false,
            addedCount = 5
        )
        assertEquals(0, next)
    }

    @Test
    fun resolveIndexAfterAppend_unansweredMiddleQuestion_staysOnCurrent() {
        val next = PracticeQueueHelper.resolveIndexAfterAppend(
            currentIndex = 2,
            previousSize = 5,
            currentQuestionAnswered = false,
            addedCount = 5
        )
        assertEquals(2, next)
    }

    @Test
    fun resolveIndexAfterAppend_answeredMiddleQuestion_staysOnCurrent() {
        val next = PracticeQueueHelper.resolveIndexAfterAppend(
            currentIndex = 2,
            previousSize = 5,
            currentQuestionAnswered = true,
            addedCount = 5
        )
        assertEquals(2, next)
    }

    @Test
    fun resolveIndexAfterAppend_unansweredLastQuestion_staysOnCurrent() {
        val next = PracticeQueueHelper.resolveIndexAfterAppend(
            currentIndex = 4,
            previousSize = 5,
            currentQuestionAnswered = false,
            addedCount = 5
        )
        assertEquals(4, next)
    }

    @Test
    fun resolveIndexAfterAppend_answeredLastQuestion_advancesToFirstNew() {
        val next = PracticeQueueHelper.resolveIndexAfterAppend(
            currentIndex = 4,
            previousSize = 5,
            currentQuestionAnswered = true,
            addedCount = 5
        )
        assertEquals(5, next)
    }

    @Test
    fun resolveIndexAfterAppend_noAddedItems_staysOnCurrent() {
        val next = PracticeQueueHelper.resolveIndexAfterAppend(
            currentIndex = 4,
            previousSize = 5,
            currentQuestionAnswered = true,
            addedCount = 0
        )
        assertEquals(4, next)
    }

    @Test
    fun buildUniqueOptions_alwaysReturnsRequestedUniqueCountIncludingCorrect() {
        val options = PracticeQueueHelper.buildUniqueOptions(
            correct = "bút bi",
            candidatePool = listOf("bút bi", "Bút bi"),
            fallbackPool = listOf("sự kiên nhẫn", "lịch trình", "chiến lược", "chất lượng"),
            totalCount = 4
        )
        assertEquals(4, options.size)
        assertEquals(4, options.map { it.lowercase() }.toSet().size)
        assertTrue(options.any { it.equals("bút bi", ignoreCase = true) })
    }

    @Test
    fun buildUniqueOptions_padsEvenWhenPoolsAreEmpty() {
        val options = PracticeQueueHelper.buildUniqueOptions(
            correct = "ballpoint",
            candidatePool = emptyList(),
            fallbackPool = emptyList(),
            totalCount = 6
        )
        assertEquals(6, options.size)
        assertEquals(6, options.map { it.lowercase() }.toSet().size)
        assertTrue(options.contains("ballpoint"))
    }
}
