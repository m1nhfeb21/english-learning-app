package com.example.laptrinhungdungdidong.data.learning

import android.content.Context
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class PracticeAttemptRecord(
    val type: String,
    val score: Int,
    val total: Int,
    val timestampMs: Long
)

data class ErrorDetail(
    val original: String,
    val correction: String,
    val explanationVi: String
)

data class WritingReviewRecord(
    val prompt: String,
    val originalText: String,
    val correctedText: String,
    val score: Int,
    val grammarDetails: List<ErrorDetail>,
    val spellingDetails: List<ErrorDetail>,
    val overallFeedbackVi: String,
    val providerLabel: String = "AI Offline",
    val timestampMs: Long = System.currentTimeMillis()
)

data class WordAnalyticsRecord(
    val word: String,
    val meaning: String,
    val attempts: Int,
    val missed: Int,
    val totalResponseMs: Long
) {
    val avgResponseMs: Long get() = if (attempts > 0) totalResponseMs / attempts else 0L
    val errorRate: Double get() = if (attempts > 0) missed * 100.0 / attempts else 0.0
}

data class LearningSummary(
    val totalSessions: Int,
    val totalReviews: Int,
    val overallAccuracy: Double,
    val avgDecisionMs: Long
)

data class SavedVocabItem(
    val term: String,
    val definition: String,
    val source: String = "Scanned",
    val timestampMs: Long = System.currentTimeMillis()
)

object LearningStore {
    private const val PREFS_PREFIX = "learning_store_user_"
    private const val KEY_ATTEMPTS = "practice_attempts"
    private const val KEY_WRITING = "writing_reviews"
    private const val KEY_WORDS = "word_analytics"
    private const val KEY_SCANNED = "scanned_vocab_items"
    private const val MAX_HISTORY = 30
    private const val MAX_SCANNED = 60

    private val gson = Gson()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(
        PREFS_PREFIX + (SessionManager(context).getUser()?.id ?: 0L),
        Context.MODE_PRIVATE
    )

    fun savePracticeAttempt(context: Context, type: String, score: Int, total: Int) {
        if (total <= 0) return
        val list = getPracticeAttempts(context).toMutableList()
        list.add(0, PracticeAttemptRecord(type, score.coerceIn(0, total), total, System.currentTimeMillis()))
        val trimmed = list.take(MAX_HISTORY)
        prefs(context).edit().putString(KEY_ATTEMPTS, gson.toJson(trimmed)).apply()
    }

    fun getPracticeAttempts(context: Context): List<PracticeAttemptRecord> {
        val json = prefs(context).getString(KEY_ATTEMPTS, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<PracticeAttemptRecord>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveWritingReview(context: Context, record: WritingReviewRecord) {
        val list = getWritingReviews(context).toMutableList()
        list.add(0, record)
        val trimmed = list.take(MAX_HISTORY)
        prefs(context).edit().putString(KEY_WRITING, gson.toJson(trimmed)).apply()
    }

    fun getWritingReviews(context: Context): List<WritingReviewRecord> {
        val json = prefs(context).getString(KEY_WRITING, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<WritingReviewRecord>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordWordReview(
        context: Context,
        word: String,
        meaning: String,
        remembered: Boolean,
        responseMs: Long
    ) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val key = clean.lowercase()
        val clampedMs = responseMs.coerceIn(200L, 60_000L)
        val map = getWordMap(context).toMutableMap()
        val existing = map[key]
        map[key] = WordAnalyticsRecord(
            word = existing?.word ?: clean,
            meaning = meaning.ifBlank { existing?.meaning.orEmpty() },
            attempts = (existing?.attempts ?: 0) + 1,
            missed = (existing?.missed ?: 0) + if (remembered) 0 else 1,
            totalResponseMs = (existing?.totalResponseMs ?: 0L) + clampedMs
        )
        prefs(context).edit().putString(KEY_WORDS, gson.toJson(map)).apply()
    }

    private fun getWordMap(context: Context): Map<String, WordAnalyticsRecord> {
        val json = prefs(context).getString(KEY_WORDS, null) ?: return emptyMap()
        return try {
            val type = object : TypeToken<Map<String, WordAnalyticsRecord>>() {}.type
            gson.fromJson(json, type) ?: emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun getMostMissedWords(context: Context, limit: Int = 8): List<WordAnalyticsRecord> =
        getWordMap(context).values
            .filter { it.missed > 0 }
            .sortedWith(compareByDescending<WordAnalyticsRecord> { it.missed }.thenByDescending { it.errorRate })
            .take(limit)

    fun getSlowestWords(context: Context, limit: Int = 8): List<WordAnalyticsRecord> =
        getWordMap(context).values
            .filter { it.attempts > 0 }
            .sortedByDescending { it.avgResponseMs }
            .take(limit)

    fun getSummary(context: Context): LearningSummary {
        val attempts = getPracticeAttempts(context)
        val writings = getWritingReviews(context)
        val words = getWordMap(context).values

        val wordReviews = words.sumOf { it.attempts }
        val wordCorrect = words.sumOf { (it.attempts - it.missed).coerceAtLeast(0) }
        val wordTimeMs = words.sumOf { it.totalResponseMs }

        val attemptTotal = attempts.sumOf { it.total }
        val attemptCorrect = attempts.sumOf { it.score }

        val totalItems = wordReviews + attemptTotal
        val totalCorrect = wordCorrect + attemptCorrect
        val accuracy = if (totalItems > 0) totalCorrect * 100.0 / totalItems else 0.0
        val avgMs = if (wordReviews > 0) wordTimeMs / wordReviews else 0L
        val totalSessions = attempts.size + writings.size + (if (wordReviews > 0) 1 else 0)

        return LearningSummary(totalSessions, totalItems, accuracy, avgMs)
    }

    fun saveScannedWords(context: Context, items: List<SavedVocabItem>) {
        if (items.isEmpty()) return
        val existing = getScannedWords(context).toMutableList()
        for (item in items) {
            val cleanTerm = item.term.trim()
            if (cleanTerm.isEmpty()) continue
            existing.removeAll { it.term.equals(cleanTerm, ignoreCase = true) }
            existing.add(0, item.copy(term = cleanTerm, definition = item.definition.trim()))
        }
        prefs(context).edit().putString(KEY_SCANNED, gson.toJson(existing.take(MAX_SCANNED))).apply()
    }

    fun getScannedWords(context: Context): List<SavedVocabItem> {
        val json = prefs(context).getString(KEY_SCANNED, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<SavedVocabItem>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }
}
