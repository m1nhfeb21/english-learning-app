package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.data.models.CardReviewRequest
import com.example.laptrinhungdungdidong.ui.practice.LearningAnalyticsActivity
import com.example.laptrinhungdungdidong.ui.practice.PracticeResultActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningAnalyticsHelperTest {

    private val allowedLambdaTypes = setOf(
        "Quiz",
        "FillBlank",
        "Listening",
        "Writing",
        "Speaking"
    )

    @Test
    fun toCloudExerciseType_mapsAllUiLabelsToCanonicalLambdaTypes() {
        val mapping = mapOf(
            "Trắc nghiệm" to "Quiz",
            "Điền từ" to "FillBlank",
            "Luyện nghe" to "Listening",
            "Nghe chép" to "Listening",
            "Luyện nói" to "Speaking",
            "Viết từ vựng" to "Writing",
            "Bài tập (B1–B2)" to "Quiz"
        )
        mapping.forEach { (input, expected) ->
            val actual = PracticeResultActivity.toCloudExerciseType(input)
            assertEquals("Failed mapping for '$input'", expected, actual)
            assertTrue("Result '$actual' not in Lambda ALLOWED_EXERCISE_TYPES", actual in allowedLambdaTypes)
        }
    }

    @Test
    fun parseIsoTimestampMs_parsesUtcIsoStringsAndRejectsInvalid() {
        val ts1 = LearningAnalyticsActivity.parseIsoTimestampMs("2026-12-28T06:06:44Z")
        val ts2 = LearningAnalyticsActivity.parseIsoTimestampMs("2026-12-28T06:06:44.123Z")
        assertTrue("Expected positive timestamp for standard ISO", ts1 > 0L)
        assertEquals(ts1 + 123L, ts2)
        assertEquals(0L, LearningAnalyticsActivity.parseIsoTimestampMs(""))
        assertEquals(0L, LearningAnalyticsActivity.parseIsoTimestampMs(null))
        assertEquals(0L, LearningAnalyticsActivity.parseIsoTimestampMs("not-a-date"))
    }

    @Test
    fun mapCloudExerciseLabel_mapsAllFiveCanonicalTypes() {
        assertEquals("Trắc nghiệm", LearningAnalyticsActivity.mapCloudExerciseLabel("Quiz"))
        assertEquals("Điền từ", LearningAnalyticsActivity.mapCloudExerciseLabel("FillBlank"))
        assertEquals("Luyện nghe", LearningAnalyticsActivity.mapCloudExerciseLabel("Listening"))
        assertEquals("Luyện nói", LearningAnalyticsActivity.mapCloudExerciseLabel("Speaking"))
        assertEquals("Viết từ vựng", LearningAnalyticsActivity.mapCloudExerciseLabel("Writing"))
        assertEquals("Bài tập", LearningAnalyticsActivity.mapCloudExerciseLabel(""))
    }

    @Test
    fun cardReviewRequest_carriesResponseTimeMsAndDefaultsToZero() {
        val defaultReq = CardReviewRequest(userId = 1L, cardId = 2L, rating = "GOOD")
        assertEquals(0L, defaultReq.responseTimeMs)

        val timedReq = CardReviewRequest(userId = 1L, cardId = 2L, rating = "HARD", responseTimeMs = 2450L)
        assertEquals(2450L, timedReq.responseTimeMs)
    }
}
