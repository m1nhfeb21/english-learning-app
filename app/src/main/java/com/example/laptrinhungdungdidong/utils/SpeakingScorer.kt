package com.example.laptrinhungdungdidong.utils

import java.util.Locale

data class SpeakingScoreResult(
    val scorePercent: Int,
    val matchedWords: List<String>,
    val missedWords: List<String>,
    val passed: Boolean
)

object SpeakingScorer {
    fun normalizeWords(text: String): List<String> =
        text.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s']"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

    fun score(targetSentence: String, spokenSentence: String): SpeakingScoreResult {
        val targetWords = normalizeWords(targetSentence)
        if (targetWords.isEmpty()) {
            return SpeakingScoreResult(0, emptyList(), emptyList(), false)
        }
        val spokenSet = normalizeWords(spokenSentence).toSet()
        val matched = mutableListOf<String>()
        val missed = mutableListOf<String>()
        for (word in targetWords) {
            if (spokenSet.contains(word)) matched.add(word) else missed.add(word)
        }
        val percent = Math.round(matched.size * 100f / targetWords.size)
        return SpeakingScoreResult(percent, matched, missed, percent >= 70)
    }
}
