package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.utils.AiWritingEvaluator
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
        assertTrue(result.correctedText.contains("has"))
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
}
