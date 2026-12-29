package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.utils.ImageScannerHelper
import com.example.laptrinhungdungdidong.utils.OcrLineBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageScannerHelperTest {

    @Test
    fun parseOcrLines_handlesTwoColumnTable() {
        val lines = listOf(
            OcrLineBox("1. apple", 20, 100, 150, 130),
            OcrLineBox("quả táo", 250, 104, 420, 132),
            OcrLineBox("2. resilient", 20, 160, 170, 190),
            OcrLineBox("kiên cường", 250, 162, 430, 192)
        )

        val result = ImageScannerHelper.parseOcrLines(lines)
        assertEquals(2, result.size)
        assertEquals("apple", result[0].term)
        assertEquals("quả táo", result[0].definition)
        assertEquals("resilient", result[1].term)
        assertEquals("kiên cường", result[1].definition)
    }

    @Test
    fun parseOcrLines_handlesSeparatorsAndSingleEnglishWords() {
        val lines = listOf(
            OcrLineBox("1. home: ngôi nhà", 10, 50, 200, 80),
            OcrLineBox("2) pencil - bút chì", 10, 100, 200, 130),
            OcrLineBox("ubiquitous", 10, 150, 160, 180),
            OcrLineBox("12345", 10, 200, 90, 230)
        )

        val result = ImageScannerHelper.parseOcrLines(lines)
        assertEquals(3, result.size)
        assertEquals("home", result[0].term)
        assertEquals("ngôi nhà", result[0].definition)
        assertEquals("pencil", result[1].term)
        assertEquals("bút chì", result[1].definition)
        assertEquals("ubiquitous", result[2].term)
        assertEquals("", result[2].definition)
    }

    @Test
    fun normalizeObjectLabel_handlesImageNetCommaAndUnderscore() {
        assertEquals("ballpen", ImageScannerHelper.normalizeObjectLabel("ballpoint, ballpoint_pen, ballpen"))
        assertEquals("coffee mug", ImageScannerHelper.normalizeObjectLabel("coffee_mug"))
        assertEquals("", ImageScannerHelper.normalizeObjectLabel("Home good"))
    }

    @Test
    fun filterObjectLabels_filtersGenericDeduplicatesAndSorts() {
        val raw = listOf(
            "Product" to 0.95f,
            "Home good" to 0.92f,
            "Fashion good" to 0.90f,
            "Photography" to 0.90f,
            "Laptop" to 0.72f,
            "laptop" to 0.88f,
            "Keyboard" to 0.81f,
            "coffee_mug" to 0.32f,
            "LowConf" to 0.15f
        )

        val filtered = ImageScannerHelper.filterObjectLabels(raw, minConfidence = 0.25f)
        assertEquals(3, filtered.size)
        assertEquals("laptop", filtered[0].first)
        assertEquals(0.88f, filtered[0].second)
        assertEquals("keyboard", filtered[1].first)
        assertEquals("coffee mug", filtered[2].first)
        assertTrue(filtered.none { it.first in setOf("product", "home good", "fashion good") })
    }

    @Test
    fun parseOcrLines_extractsVocabularyFromSentencesAndParagraphs() {
        val lines = listOf(
            OcrLineBox("The resilient student prepares carefully for every presentation!", 10, 40, 700, 70),
            OcrLineBox("Because they collaborate effectively, they achieve great success.", 10, 80, 700, 110),
            OcrLineBox("Will you improve your vocabulary and confidence?", 10, 120, 620, 150)
        )

        val result = ImageScannerHelper.parseOcrLines(lines)
        val terms = result.map { it.term }.toSet()
        assertTrue("Expected resilient in $terms", "resilient" in terms)
        assertTrue("Expected presentation in $terms", "presentation" in terms)
        assertTrue("Expected collaborate in $terms", "collaborate" in terms)
        assertTrue("Expected vocabulary in $terms", "vocabulary" in terms)
        assertTrue("Expected confidence in $terms", "confidence" in terms)
        assertTrue("Stop words should be filtered: $terms", terms.none {
            it in setOf("the", "for", "every", "because", "they", "will", "you", "your", "and")
        })
        assertTrue(result.size <= 15)
    }

    @Test
    fun parseOcrLines_proseFallbackDeduplicatesCaseInsensitively() {
        val lines = listOf(
            OcrLineBox("Innovation drives modern technology, and innovation builds opportunity.", 10, 40, 750, 70)
        )

        val result = ImageScannerHelper.parseOcrLines(lines)
        val innovationMatches = result.count { it.term.equals("innovation", ignoreCase = true) }
        assertEquals(1, innovationMatches)
        assertTrue(result.any { it.term == "technology" })
        assertTrue(result.any { it.term == "opportunity" })
    }
}
