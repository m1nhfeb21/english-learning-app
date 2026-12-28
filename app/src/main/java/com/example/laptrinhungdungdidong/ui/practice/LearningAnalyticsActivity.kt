package com.example.laptrinhungdungdidong.ui.practice

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivityLearningAnalyticsBinding
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

class LearningAnalyticsActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private lateinit var binding: ActivityLearningAnalyticsBinding

    private var cloudFlashcardJson: JSONObject? = null
    private var cloudWritingJson: JSONObject? = null
    private var cloudAttemptsJson: JSONObject? = null

    private data class MissedWordEntry(
        val word: String,
        val meaning: String,
        val missed: Int,
        val attempts: Int,
        val errorRate: Double
    )

    private data class SlowWordEntry(
        val word: String,
        val meaning: String,
        val avgResponseMs: Long
    )

    private data class WritingEntry(
        val timestampMs: Long,
        val previewText: String,
        val score: Int
    )

    private data class AttemptEntry(
        val timestampMs: Long,
        val displayType: String,
        val score: Int,
        val total: Int
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLearningAnalyticsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.analyticsRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnPracticeWeakWords.setOnClickListener {
            startActivity(Intent(this, PracticeQuizActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        renderAnalytics()
        syncFromAwsAnalytics()
    }

    private fun syncFromAwsAnalytics() {
        if (SessionManager(this).isDemoMode() || !SessionStore.isSignedIn(this)) return
        SessionStore.withFreshToken(this) { idToken ->
            val api = CloudApi()
            api.getFlashcardAnalytics(idToken, object : CloudApi.JsonCallback {
                override fun onSuccess(body: JSONObject) {
                    runOnUiThread {
                        if (isDestroyed || isFinishing) return@runOnUiThread
                        cloudFlashcardJson = body
                        renderAnalytics()
                    }
                }
                override fun onError(code: Int, message: String) {}
            })
            api.getWritingHistory(idToken, object : CloudApi.JsonCallback {
                override fun onSuccess(body: JSONObject) {
                    runOnUiThread {
                        if (isDestroyed || isFinishing) return@runOnUiThread
                        cloudWritingJson = body
                        renderAnalytics()
                    }
                }
                override fun onError(code: Int, message: String) {}
            })
            api.getAttemptsSummary(idToken, object : CloudApi.JsonCallback {
                override fun onSuccess(body: JSONObject) {
                    runOnUiThread {
                        if (isDestroyed || isFinishing) return@runOnUiThread
                        cloudAttemptsJson = body
                        renderAnalytics()
                    }
                }
                override fun onError(code: Int, message: String) {}
            })
        }
    }

    private fun renderAnalytics() {
        // 1. Flashcard / SRS word metrics (local vs AWS without double-counting)
        val (localWordReviews, localWordCorrect, localWordAvgMs) = LearningStore.getWordReviewStats(this)
        val localMissed = LearningStore.getMostMissedWords(this).map {
            MissedWordEntry(it.word, it.meaning, it.missed, it.attempts, it.errorRate)
        }
        val localSlowest = LearningStore.getSlowestWords(this).map {
            SlowWordEntry(it.word, it.meaning, it.avgResponseMs)
        }

        val fcJson = cloudFlashcardJson
        val cloudReviews = fcJson?.optInt("totalReviews", 0) ?: 0
        val cloudSessions = fcJson?.optInt("totalSessions", 0) ?: 0
        val cloudAcc = fcJson?.optDouble("overallAccuracy", 0.0) ?: 0.0
        val cloudAvgMs = fcJson?.optInt("avgDecisionMs", 0)?.toLong() ?: 0L

        val useCloudFlashcard = cloudReviews > 0 && cloudReviews >= localWordReviews
        val effWordReviews = if (useCloudFlashcard) cloudReviews else localWordReviews
        val effWordCorrect = if (useCloudFlashcard) ((cloudAcc / 100.0) * cloudReviews).roundToInt().coerceIn(0, cloudReviews) else localWordCorrect
        val effWordAvgMs = if (useCloudFlashcard) cloudAvgMs else localWordAvgMs
        val effFlashcardSessions = if (useCloudFlashcard) cloudSessions else if (localWordReviews > 0) 1 else 0

        val effMissed = if (useCloudFlashcard && fcJson != null) {
            parseMissedWords(fcJson)
        } else {
            localMissed
        }
        val effSlowest = if (useCloudFlashcard && fcJson != null) {
            parseSlowestWords(fcJson)
        } else {
            localSlowest
        }

        // Strict Vocab & SRS accuracy (flashcard/SRS only, not mixed with quizzes)
        val vocabPct = if (effWordReviews > 0) {
            if (useCloudFlashcard) cloudAcc.roundToInt().coerceIn(0, 100)
            else ((effWordCorrect * 100.0) / effWordReviews).roundToInt().coerceIn(0, 100)
        } else 0

        // 2. Writing reviews (local vs AWS)
        val localWritings = LearningStore.getWritingReviews(this).map {
            WritingEntry(it.timestampMs, it.originalText, it.score)
        }
        val cloudWritings = parseWritingHistory(cloudWritingJson)
        val effectiveWritings = if (cloudWritings.isNotEmpty() && cloudWritings.size >= localWritings.size) {
            cloudWritings
        } else {
            localWritings
        }
        val writingPct = if (effectiveWritings.isNotEmpty()) {
            effectiveWritings.map { it.score }.average().roundToInt().coerceIn(0, 100)
        } else 0

        // 3. Practice attempts (local vs AWS)
        val localAttempts = LearningStore.getPracticeAttempts(this).map {
            AttemptEntry(it.timestampMs, it.type, it.score, it.total)
        }
        val cloudAttempts = parseAttempts(cloudAttemptsJson)
        val effectiveAttempts = if (cloudAttempts.isNotEmpty() && cloudAttempts.size >= localAttempts.size) {
            cloudAttempts
        } else {
            localAttempts
        }

        val speakAttempts = effectiveAttempts.filter {
            it.displayType.contains("nói", ignoreCase = true) || it.displayType.contains("speak", ignoreCase = true)
        }
        val speakPct = if (speakAttempts.isNotEmpty()) {
            val s = speakAttempts.sumOf { it.score }
            val t = speakAttempts.sumOf { it.total }.coerceAtLeast(1)
            ((s * 100.0) / t).roundToInt().coerceIn(0, 100)
        } else 0

        val listenAttempts = effectiveAttempts.filterNot {
            it.displayType.contains("nói", ignoreCase = true) || it.displayType.contains("speak", ignoreCase = true)
        }
        val listenPct = if (listenAttempts.isNotEmpty()) {
            val s = listenAttempts.sumOf { it.score }
            val t = listenAttempts.sumOf { it.total }.coerceAtLeast(1)
            ((s * 100.0) / t).roundToInt().coerceIn(0, 100)
        } else 0

        // Top 3 Summary Cards
        val totalSessions = effFlashcardSessions + effectiveAttempts.size + effectiveWritings.size
        val attemptTotal = effectiveAttempts.sumOf { it.total }
        val attemptCorrect = effectiveAttempts.sumOf { it.score }
        val totalItems = effWordReviews + attemptTotal + effectiveWritings.size
        val gradedTotal = effWordReviews + attemptTotal
        val gradedCorrect = effWordCorrect + attemptCorrect
        val overallAccuracy = when {
            gradedTotal > 0 -> gradedCorrect * 100.0 / gradedTotal
            effectiveWritings.isNotEmpty() -> writingPct.toDouble()
            else -> 0.0
        }

        binding.tvTotalSessions.text = totalSessions.toString()
        binding.tvAccuracy.text = String.format(Locale.US, "%.0f%%", overallAccuracy)
        binding.tvAvgTime.text = String.format(Locale.US, "%.1fs", effWordAvgMs / 1000.0)
        binding.tvSummaryStatus.text =
            "Tổng hợp từ $totalSessions phiên học ($totalItems lượt ôn tập & bài luyện)."

        // 4 Skill Bars
        binding.pbSkillVocab.progress = vocabPct
        binding.tvSkillVocabPct.text = "$vocabPct%"
        binding.pbSkillWriting.progress = writingPct
        binding.tvSkillWritingPct.text = "$writingPct%"
        binding.pbSkillSpeaking.progress = speakPct
        binding.tvSkillSpeakingPct.text = "$speakPct%"
        binding.pbSkillListening.progress = listenPct
        binding.tvSkillListeningPct.text = "$listenPct%"

        // Missed words
        binding.layoutMostMissed.removeAllViews()
        if (effMissed.isEmpty()) {
            addEmpty(binding.layoutMostMissed, "Chưa có từ nào trả lời sai. Hãy tiếp tục luyện tập!")
        } else {
            effMissed.forEachIndexed { idx, w ->
                val badge = "${w.missed}/${w.attempts} sai (${String.format(Locale.US, "%.0f%%", w.errorRate)})"
                addRow(binding.layoutMostMissed, "${idx + 1}. ${w.word}", w.meaning, badge, Color.parseColor("#DC2626"))
            }
        }

        // Slowest words
        binding.layoutSlowestWords.removeAllViews()
        if (effSlowest.isEmpty()) {
            addEmpty(binding.layoutSlowestWords, "Chưa có dữ liệu phản xạ từ vựng.")
        } else {
            effSlowest.forEachIndexed { idx, w ->
                val badge = String.format(Locale.US, "TB %.1fs", w.avgResponseMs / 1000.0)
                addRow(binding.layoutSlowestWords, "${idx + 1}. ${w.word}", w.meaning, badge, Color.parseColor("#D97706"))
            }
        }

        binding.btnPracticeWeakWords.visibility = if (effMissed.isEmpty() && effSlowest.isEmpty()) View.GONE else View.VISIBLE

        // Recent activity
        binding.layoutRecentActivity.removeAllViews()
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        val combined = mutableListOf<Triple<Long, String, Pair<String, String>>>()
        effectiveAttempts.forEach {
            val pct = if (it.total > 0) it.score * 100 / it.total else 0
            val dateLabel = if (it.timestampMs > 0L) fmt.format(Date(it.timestampMs)) else "Gần đây"
            combined.add(Triple(it.timestampMs, it.displayType, dateLabel to "${it.score}/${it.total} ($pct%)"))
        }
        effectiveWritings.forEach {
            val preview = if (it.previewText.length > 36) it.previewText.take(36) + "…" else it.previewText
            val dateLabel = if (it.timestampMs > 0L) fmt.format(Date(it.timestampMs)) else "Gần đây"
            combined.add(Triple(it.timestampMs, "Luyện viết · $preview", dateLabel to "${it.score}/100"))
        }
        combined.sortByDescending { it.first }
        if (combined.isEmpty()) {
            addEmpty(binding.layoutRecentActivity, "Chưa có phiên luyện tập hoặc bài viết nào.")
        } else {
            combined.take(12).forEach { (_, title, subAndBadge) ->
                addRow(binding.layoutRecentActivity, title, subAndBadge.first, subAndBadge.second, getColor(R.color.primary))
            }
        }
    }

    private fun parseMissedWords(json: JSONObject): List<MissedWordEntry> {
        val arr = json.optJSONArray("mostMissedWords") ?: return emptyList()
        val out = mutableListOf<MissedWordEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val word = obj.optString("word", "").trim()
            if (word.isEmpty()) continue
            val meaning = obj.optString("meaning", "").trim()
            val attempts = obj.optInt("attempts", 0)
            val wrong = obj.optInt("wrongCount", 0)
            val rate = obj.optDouble("errorRate", if (attempts > 0) wrong * 100.0 / attempts else 0.0)
            out.add(MissedWordEntry(word, meaning, wrong, attempts, rate))
        }
        return out
    }

    private fun parseSlowestWords(json: JSONObject): List<SlowWordEntry> {
        val arr = json.optJSONArray("slowestWords") ?: return emptyList()
        val out = mutableListOf<SlowWordEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val word = obj.optString("word", "").trim()
            if (word.isEmpty()) continue
            val meaning = obj.optString("meaning", "").trim()
            val avgMs = obj.optLong("avgResponseMs", 0L)
            out.add(SlowWordEntry(word, meaning, avgMs))
        }
        return out
    }

    private fun parseWritingHistory(json: JSONObject?): List<WritingEntry> {
        val arr = json?.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<WritingEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val text = obj.optString("userText", "").ifBlank { obj.optString("prompt", "Bài viết") }.trim()
            val score = obj.optInt("score", 0).coerceIn(0, 100)
            val ts = parseIsoTimestampMs(obj.optString("createdAt", ""))
            out.add(WritingEntry(ts, text, score))
        }
        return out
    }

    private fun parseAttempts(json: JSONObject?): List<AttemptEntry> {
        val arr = json?.optJSONArray("recent") ?: return emptyList()
        val out = mutableListOf<AttemptEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val label = mapCloudExerciseLabel(obj.optString("exerciseType", ""))
            val score = obj.optInt("score", 0)
            val total = obj.optInt("total", 0)
            if (total <= 0) continue
            val ts = parseIsoTimestampMs(obj.optString("createdAt", ""))
            out.add(AttemptEntry(ts, label, score, total))
        }
        return out
    }

    private fun addEmpty(container: LinearLayout, text: String) {
        container.addView(TextView(this).apply {
            this.text = text
            setTextColor(getColor(R.color.text_muted))
            textSize = 13f
            setPadding(8, 12, 8, 12)
        })
    }

    private fun addRow(container: LinearLayout, title: String, subtitle: String, badge: String, badgeColor: Int) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 14, 8, 14)
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        left.addView(TextView(this).apply {
            text = title
            setTextColor(getColor(R.color.text_primary))
            textSize = 13.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        if (subtitle.isNotBlank()) {
            left.addView(TextView(this).apply {
                text = subtitle
                setTextColor(getColor(R.color.text_secondary))
                textSize = 11.5f
            })
        }
        val tvBadge = TextView(this).apply {
            text = badge
            setTextColor(badgeColor)
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        row.addView(left)
        row.addView(tvBadge)
        container.addView(row)
    }

    companion object {
        fun parseIsoTimestampMs(raw: String?): Long {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return 0L
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss"
            )
            for (pattern in patterns) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                        isLenient = false
                    }
                    val parsed = sdf.parse(s)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {
                }
            }
            return 0L
        }

        fun mapCloudExerciseLabel(rawType: String): String {
            return when (rawType.trim().lowercase(Locale.US)) {
                "quiz" -> "Trắc nghiệm"
                "fillblank" -> "Điền từ"
                "listening" -> "Luyện nghe"
                "speaking" -> "Luyện nói"
                "writing" -> "Viết từ vựng"
                else -> rawType.trim().ifBlank { "Bài tập" }
            }
        }
    }
}
