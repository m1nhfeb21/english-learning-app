package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.data.learning.SavedVocabItem
import com.example.laptrinhungdungdidong.utils.AiExerciseGenerator
import com.example.laptrinhungdungdidong.utils.AiWritingEvaluator
import com.example.laptrinhungdungdidong.utils.ExerciseDifficulty
import com.example.laptrinhungdungdidong.utils.ExerciseFormat
import com.example.laptrinhungdungdidong.utils.SpeakingScorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningFeaturesTest {

    @Test
    fun offlineWritingEvaluator_fixesGrammarAndSpellingAndPunctuation() {
        val result = AiWritingEvaluator.evaluateOffline("yesterday i go to school with my freind and he have a apple")
        assertTrue(result.grammarDetails.isNotEmpty())
        assertTrue(result.spellingDetails.isNotEmpty())
        assertTrue(result.correctedText.contains("friend"))
        assertTrue(result.correctedText.contains("he had"))
        assertTrue(result.correctedText.contains("an apple"))
        assertTrue(result.correctedText.endsWith("."))
        assertTrue(result.score in 25..90)
    }

    @Test
    fun offlineWritingEvaluator_cleanSentenceScoresHigh() {
        val result = AiWritingEvaluator.evaluateOffline("I practice speaking English every day.")
        assertTrue(result.grammarDetails.isEmpty())
        assertTrue(result.spellingDetails.isEmpty())
        assertEquals(100, result.score)
        assertEquals("I practice speaking English every day.", result.correctedText)
    }

    @Test
    fun offlineWritingEvaluator_handlesPastTenseParagraph() {
        val text = "Last weekend I travel to Da Lat with my freinds and we stay in a small hotell near the lake. " +
            "The weather were very cold, so we buyed warm jackets and drinked hot milk tea. It are the best trip I ever has."
        val r = AiWritingEvaluator.evaluateOffline(text)
        val c = r.correctedText
        assertTrue(c, c.contains("I traveled"))
        assertTrue(c, c.contains("friends"))
        assertTrue(c, c.contains("we stayed"))
        assertTrue(c, c.contains("hotel near"))
        assertTrue(c, c.contains("weather was"))
        assertTrue(c, c.contains("bought"))
        assertTrue(c, c.contains("drank"))
        assertTrue(c, c.contains("It was"))
        assertTrue(c, c.contains("I have ever had"))
    }

    @Test
    fun speakingScorer_exactAndPunctuationInsensitive() {
        val res = SpeakingScorer.score("Could you speak a little more slowly?", "could you speak a little more slowly")
        assertEquals(100, res.scorePercent)
        assertTrue(res.passed)
        assertTrue(res.missedWords.isEmpty())
    }

    @Test
    fun speakingScorer_partialAndEmptyInput() {
        val partial = SpeakingScorer.score("I practice speaking English every day.", "I practice English")
        assertEquals(50, partial.scorePercent)
        assertFalse(partial.passed)
        assertEquals(3, partial.matchedWords.size)
        assertEquals(3, partial.missedWords.size)

        val empty = SpeakingScorer.score("Hello world", "")
        assertEquals(0, empty.scorePercent)
        assertFalse(empty.passed)
    }

    @Test
    fun aiExerciseGenerator_offlineSupportsDifficultyAndFormats() {
        val words = listOf(
            SavedVocabItem("resilient", "kiên cường"),
            SavedVocabItem("concise", "ngắn gọn"),
            SavedVocabItem("collaborate", "hợp tác")
        )
        val mixed = AiExerciseGenerator.generateOffline(words, ExerciseDifficulty.HARD, ExerciseFormat.MIXED, 6)
        assertEquals(6, mixed.questions.size)
        assertEquals(ExerciseDifficulty.HARD, mixed.difficulty)
        assertTrue(mixed.questions.any { it.format == "QUIZ" })
        assertTrue(mixed.questions.any { it.format == "FILL_BLANK" })
        mixed.questions.forEach { q ->
            if (q.format == "DICTATION") {
                assertTrue(q.correctAnswer.isNotBlank())
            } else {
                assertEquals(4, q.options.size)
                assertTrue(q.options.contains(q.correctAnswer))
            }
            assertTrue(q.explanationVi.isNotBlank())
        }

        val fillOnly = AiExerciseGenerator.generateOffline(words, ExerciseDifficulty.EASY, ExerciseFormat.FILL_BLANK, 5)
        assertEquals(5, fillOnly.questions.size)
        assertTrue(fillOnly.questions.all { it.format == "FILL_BLANK" })

        val dictOnly = AiExerciseGenerator.generateOffline(words, ExerciseDifficulty.MEDIUM, ExerciseFormat.DICTATION, 3)
        assertEquals(3, dictOnly.questions.size)
        assertTrue(dictOnly.questions.all { it.format == "DICTATION" && it.correctAnswer.isNotBlank() })
    }

    @Test
    fun treeStageProgression_coversAllFiveStages() {
        val s0 = com.example.laptrinhungdungdidong.data.learning.LearningStore.computeTreeStage(0)
        val s1 = com.example.laptrinhungdungdidong.data.learning.LearningStore.computeTreeStage(60)
        val s2 = com.example.laptrinhungdungdidong.data.learning.LearningStore.computeTreeStage(200)
        val s3 = com.example.laptrinhungdungdidong.data.learning.LearningStore.computeTreeStage(450)
        val s4 = com.example.laptrinhungdungdidong.data.learning.LearningStore.computeTreeStage(800)

        assertEquals(0, s0.stageIndex)
        assertEquals("Hạt mầm", s0.stageNameVi)
        assertEquals(1, s1.stageIndex)
        assertEquals("Mầm non", s1.stageNameVi)
        assertEquals(2, s2.stageIndex)
        assertEquals("Cây con", s2.stageNameVi)
        assertEquals(3, s3.stageIndex)
        assertEquals("Cây trưởng thành", s3.stageNameVi)
        assertEquals(4, s4.stageIndex)
        assertEquals("Cây nở hoa", s4.stageNameVi)
        assertEquals(100, s4.progressPercent)
    }
}
