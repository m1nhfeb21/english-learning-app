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

data class TreeStageInfo(
    val stageIndex: Int,
    val stageNameVi: String,
    val stageMinPoints: Int,
    val nextStagePoints: Int,
    val progressPercent: Int
)

data class TreeState(
    val streakDays: Int,
    val totalXp: Int,
    val waterings: Int,
    val totalEarnedDrops: Int,
    val availableDrops: Int,
    val growthPoints: Int,
    val stageInfo: TreeStageInfo
)

object LearningStore {
    private const val PREFS_PREFIX = "learning_store_user_"
    private const val KEY_ATTEMPTS = "practice_attempts"
    private const val KEY_WRITING = "writing_reviews"
    private const val KEY_WORDS = "word_analytics"
    private const val KEY_SCANNED = "scanned_vocab_items"
    private const val KEY_TREE_WATERINGS = "tree_waterings"
    private const val KEY_LAST_STUDIED_DAY = "last_studied_day_key"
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
        prefs(context).edit()
            .putString(KEY_ATTEMPTS, gson.toJson(trimmed))
            .putString(KEY_LAST_STUDIED_DAY, currentDayKey())
            .apply()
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
        prefs(context).edit()
            .putString(KEY_WRITING, gson.toJson(trimmed))
            .putString(KEY_LAST_STUDIED_DAY, currentDayKey())
            .apply()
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
        prefs(context).edit()
            .putString(KEY_WORDS, gson.toJson(map))
            .putString(KEY_LAST_STUDIED_DAY, currentDayKey())
            .apply()
    }

    fun markStudiedToday(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        prefs(context).edit().putString(KEY_LAST_STUDIED_DAY, currentDayKey(nowMillis)).apply()
    }

    fun hasStudiedToday(context: Context, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val todayKey = currentDayKey(nowMillis)
        if (prefs(context).getString(KEY_LAST_STUDIED_DAY, null) == todayKey) {
            return true
        }
        val latestAttempt = getPracticeAttempts(context).firstOrNull()?.timestampMs
        if (latestAttempt != null && currentDayKey(latestAttempt) == todayKey) {
            return true
        }
        val latestWriting = getWritingReviews(context).firstOrNull()?.timestampMs
        return latestWriting != null && currentDayKey(latestWriting) == todayKey
    }

    private fun currentDayKey(timeMillis: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = timeMillis }
        return "${cal.get(java.util.Calendar.YEAR)}-${cal.get(java.util.Calendar.DAY_OF_YEAR)}"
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

    fun getWordReviewStats(context: Context): Triple<Int, Int, Long> {
        val words = getWordMap(context).values
        val reviews = words.sumOf { it.attempts }
        val correct = words.sumOf { (it.attempts - it.missed).coerceAtLeast(0) }
        val avgMs = if (reviews > 0) words.sumOf { it.totalResponseMs } / reviews else 0L
        return Triple(reviews, correct, avgMs)
    }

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

    fun computeTotalXp(context: Context, extraSessionXp: Int = 0): Int {
        val attemptsXp = getPracticeAttempts(context).sumOf { it.score * 10 }
        val writingXp = getWritingReviews(context).sumOf { (it.score / 2).coerceAtLeast(15) }
        val reviewXp = getSummary(context).totalReviews * 5
        return (attemptsXp + writingXp + reviewXp + extraSessionXp).coerceAtLeast(0)
    }

    fun getTreeWaterings(context: Context): Int =
        prefs(context).getInt(KEY_TREE_WATERINGS, 0).coerceAtLeast(0)

    fun waterTree(context: Context, maxDrops: Int): Boolean {
        val current = getTreeWaterings(context)
        if (current >= maxDrops) return false
        prefs(context).edit().putInt(KEY_TREE_WATERINGS, current + 1).apply()
        return true
    }

    fun getTreeState(context: Context, streakDays: Int, extraSessionXp: Int = 0): TreeState {
        val safeStreak = streakDays.coerceAtLeast(0)
        val totalXp = computeTotalXp(context, extraSessionXp)
        val attemptsCount = getPracticeAttempts(context).size
        val writingCount = getWritingReviews(context).size
        val totalReviews = getSummary(context).totalReviews
        val waterings = getTreeWaterings(context)

        val totalEarnedDrops = 2 + safeStreak + attemptsCount + writingCount + (totalReviews / 5)
        val availableDrops = (totalEarnedDrops - waterings).coerceAtLeast(0)
        val growthPoints = totalXp + safeStreak * 30 + waterings * 15
        val stageInfo = computeTreeStage(growthPoints)
        return TreeState(
            streakDays = safeStreak,
            totalXp = totalXp,
            waterings = waterings,
            totalEarnedDrops = totalEarnedDrops,
            availableDrops = availableDrops,
            growthPoints = growthPoints,
            stageInfo = stageInfo
        )
    }

    fun computeTreeStage(growthPoints: Int): TreeStageInfo {
        val pts = growthPoints.coerceAtLeast(0)
        return when {
            pts < 50 -> TreeStageInfo(0, "Hạt mầm", 0, 50, (pts * 100 / 50).coerceIn(0, 100))
            pts < 150 -> TreeStageInfo(1, "Mầm non", 50, 150, ((pts - 50) * 100 / 100).coerceIn(0, 100))
            pts < 350 -> TreeStageInfo(2, "Cây con", 150, 350, ((pts - 150) * 100 / 200).coerceIn(0, 100))
            pts < 700 -> TreeStageInfo(3, "Cây trưởng thành", 350, 700, ((pts - 350) * 100 / 350).coerceIn(0, 100))
            else -> TreeStageInfo(4, "Cây nở hoa", 700, 700, 100)
        }
    }
}
