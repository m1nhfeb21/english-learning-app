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
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.databinding.ActivityLearningAnalyticsBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LearningAnalyticsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLearningAnalyticsBinding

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
        if (com.example.laptrinhungdungdidong.data.session.SessionManager(this).isDemoMode() ||
            !com.example.laptrinhungdungdidong.data.aws.SessionStore.isSignedIn(this)
        ) return
        com.example.laptrinhungdungdidong.data.aws.SessionStore.withFreshToken(this) { idToken ->
            com.example.laptrinhungdungdidong.data.aws.CloudApi().getFlashcardAnalytics(
                idToken,
                object : com.example.laptrinhungdungdidong.data.aws.CloudApi.JsonCallback {
                    override fun onSuccess(body: org.json.JSONObject) {
                        runOnUiThread {
                            if (isDestroyed || isFinishing) return@runOnUiThread
                            val sessions = body.optInt("totalSessions", 0)
                            val reviews = body.optInt("totalReviews", 0)
                            if (sessions > 0 || reviews > 0) {
                                val acc = body.optDouble("overallAccuracy", 0.0)
                                val avgMs = body.optInt("avgDecisionMs", 0)
                                binding.tvTotalSessions.text = sessions.toString()
                                binding.tvAccuracy.text = String.format(Locale.US, "%.0f%%", acc)
                                binding.tvAvgTime.text = String.format(Locale.US, "%.1fs", avgMs / 1000.0)
                                binding.tvSummaryStatus.text = "Đồng bộ AWS · $sessions phiên học ($reviews lượt ôn thẻ)."
                            }
                        }
                    }
                    override fun onError(code: Int, message: String) {}
                }
            )
        }
    }

    private fun renderAnalytics() {
        val summary = LearningStore.getSummary(this)
        binding.tvTotalSessions.text = summary.totalSessions.toString()
        binding.tvAccuracy.text = String.format(Locale.US, "%.0f%%", summary.overallAccuracy)
        binding.tvAvgTime.text = String.format(Locale.US, "%.1fs", summary.avgDecisionMs / 1000.0)
        binding.tvSummaryStatus.text =
            "Tổng hợp từ ${summary.totalSessions} phiên học (${summary.totalReviews} lượt ôn tập & bài luyện)."

        val vocabPct = summary.overallAccuracy.toInt().coerceIn(0, 100)
        val writings = LearningStore.getWritingReviews(this)
        val writingPct = if (writings.isNotEmpty()) writings.map { it.score }.average().toInt().coerceIn(0, 100) else 0
        val attempts = LearningStore.getPracticeAttempts(this)
        val speakAttempts = attempts.filter { it.type.contains("nói", ignoreCase = true) }
        val speakPct = if (speakAttempts.isNotEmpty()) {
            val s = speakAttempts.sumOf { it.score }
            val t = speakAttempts.sumOf { it.total }.coerceAtLeast(1)
            (s * 100 / t).coerceIn(0, 100)
        } else 0
        val listenAttempts = attempts.filterNot { it.type.contains("nói", ignoreCase = true) }
        val listenPct = if (listenAttempts.isNotEmpty()) {
            val s = listenAttempts.sumOf { it.score }
            val t = listenAttempts.sumOf { it.total }.coerceAtLeast(1)
            (s * 100 / t).coerceIn(0, 100)
        } else 0

        binding.pbSkillVocab.progress = vocabPct
        binding.tvSkillVocabPct.text = "$vocabPct%"
        binding.pbSkillWriting.progress = writingPct
        binding.tvSkillWritingPct.text = "$writingPct%"
        binding.pbSkillSpeaking.progress = speakPct
        binding.tvSkillSpeakingPct.text = "$speakPct%"
        binding.pbSkillListening.progress = listenPct
        binding.tvSkillListeningPct.text = "$listenPct%"

        val missed = LearningStore.getMostMissedWords(this)
        binding.layoutMostMissed.removeAllViews()
        if (missed.isEmpty()) {
            addEmpty(binding.layoutMostMissed, "Chưa có từ nào trả lời sai. Hãy tiếp tục luyện tập!")
        } else {
            missed.forEachIndexed { idx, w ->
                val badge = "${w.missed}/${w.attempts} sai (${String.format(Locale.US, "%.0f%%", w.errorRate)})"
                addRow(binding.layoutMostMissed, "${idx + 1}. ${w.word}", w.meaning, badge, Color.parseColor("#DC2626"))
            }
        }

        val slowest = LearningStore.getSlowestWords(this)
        binding.layoutSlowestWords.removeAllViews()
        if (slowest.isEmpty()) {
            addEmpty(binding.layoutSlowestWords, "Chưa có dữ liệu phản xạ từ vựng.")
        } else {
            slowest.forEachIndexed { idx, w ->
                val badge = String.format(Locale.US, "TB %.1fs", w.avgResponseMs / 1000.0)
                addRow(binding.layoutSlowestWords, "${idx + 1}. ${w.word}", w.meaning, badge, Color.parseColor("#D97706"))
            }
        }

        binding.btnPracticeWeakWords.visibility = if (missed.isEmpty() && slowest.isEmpty()) View.GONE else View.VISIBLE

        binding.layoutRecentActivity.removeAllViews()
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        val combined = mutableListOf<Triple<Long, String, Pair<String, String>>>()
        LearningStore.getPracticeAttempts(this).forEach {
            val pct = if (it.total > 0) it.score * 100 / it.total else 0
            combined.add(Triple(it.timestampMs, it.type, fmt.format(Date(it.timestampMs)) to "${it.score}/${it.total} ($pct%)"))
        }
        LearningStore.getWritingReviews(this).forEach {
            val preview = if (it.originalText.length > 36) it.originalText.take(36) + "…" else it.originalText
            combined.add(Triple(it.timestampMs, "Viết AI · $preview", fmt.format(Date(it.timestampMs)) to "${it.score}/100"))
        }
        combined.sortByDescending { it.first }
        if (combined.isEmpty()) {
            addEmpty(binding.layoutRecentActivity, "Chưa có phiên luyện tập hoặc viết AI nào.")
        } else {
            combined.take(12).forEach { (_, title, subAndBadge) ->
                addRow(binding.layoutRecentActivity, title, subAndBadge.first, subAndBadge.second, getColor(R.color.primary))
            }
        }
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
}
