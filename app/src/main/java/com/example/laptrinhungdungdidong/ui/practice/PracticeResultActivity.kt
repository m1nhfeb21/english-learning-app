package com.example.laptrinhungdungdidong.ui.practice

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.laptrinhungdungdidong.MainActivity
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.databinding.ActivityPracticeResultBinding

class PracticeResultActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private lateinit var binding: ActivityPracticeResultBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPracticeResultBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.resultRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        val type = intent.getStringExtra(EXTRA_TYPE) ?: "Bài tập"
        val score = intent.getIntExtra(EXTRA_SCORE, 0)
        val total = intent.getIntExtra(EXTRA_TOTAL, 1).coerceAtLeast(1)
        val questions = intent.getStringArrayExtra(EXTRA_QUESTIONS).orEmpty()
        val userAns = intent.getStringArrayExtra(EXTRA_USER_ANS).orEmpty()
        val correct = intent.getStringArrayExtra(EXTRA_CORRECT).orEmpty()

        LearningStore.savePracticeAttempt(this, type, score, total)

        if (!com.example.laptrinhungdungdidong.data.session.SessionManager(this).isDemoMode() &&
            com.example.laptrinhungdungdidong.data.aws.SessionStore.isSignedIn(this)
        ) {
            com.example.laptrinhungdungdidong.data.aws.SessionStore.withFreshToken(this) { idToken ->
                com.example.laptrinhungdungdidong.data.aws.CloudApi().recordAttempt(
                    idToken, toCloudExerciseType(type), score, total,
                    object : com.example.laptrinhungdungdidong.data.aws.CloudApi.JsonCallback {
                        override fun onSuccess(body: org.json.JSONObject) {}
                        override fun onError(code: Int, message: String) {}
                    }
                )
            }
        }

        binding.tvResultType.text = "KẾT QUẢ · ${type.uppercase()}"
        binding.tvResultScore.text = "$score / $total"
        val pct = score * 100 / total
        binding.tvResultMessage.text = when {
            pct >= 80 -> "Xuất sắc! Phong độ rất ổn định."
            pct >= 60 -> "Khá tốt! Ôn lại các câu sai để nhớ chắc hơn."
            else -> "Cố gắng lên! Luyện thêm một lượt nhé."
        }

        questions.forEachIndexed { idx, q ->
            val u = userAns.getOrNull(idx).orEmpty().ifBlank { "(Chưa trả lời)" }
            val c = correct.getOrNull(idx).orEmpty()
            val ok = u.equals(c, ignoreCase = true)

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_rounded_card)
                setPadding(36, 28, 36, 28)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 20 }
            }
            card.addView(TextView(this).apply {
                text = "${idx + 1}. $q"
                setTextColor(getColor(R.color.text_primary))
                textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            card.addView(TextView(this).apply {
                text = "Bạn chọn: $u"
                setTextColor(Color.parseColor(if (ok) "#059669" else "#DC2626"))
                textSize = 13f
                setPadding(0, 8, 0, 0)
            })
            if (!ok && c.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = "Đáp án đúng: $c"
                    setTextColor(Color.parseColor("#059669"))
                    textSize = 13f
                })
            }
            binding.layoutReviewList.addView(card)
        }

        binding.btnRetry.setOnClickListener {
            val target = when (type) {
                "Trắc nghiệm" -> PracticeQuizActivity::class.java
                "Điền từ" -> PracticeFillBlankActivity::class.java
                "Luyện nghe" -> PracticeListeningActivity::class.java
                "Luyện nói" -> PracticeSpeakingActivity::class.java
                else -> AiWritingActivity::class.java
            }
            startActivity(Intent(this, target).apply {
                if (target == AiWritingActivity::class.java) putExtra(AiWritingActivity.EXTRA_AI_MODE, false)
            })
            finish()
        }

        binding.btnHome.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            })
            finish()
        }
    }

    companion object {
        const val EXTRA_TYPE = "result_type"

        fun toCloudExerciseType(displayType: String): String {
            val lower = displayType.lowercase()
            return when {
                lower.contains("nói") || lower.contains("speak") -> "Speaking"
                lower.contains("nghe") || lower.contains("listen") || lower.contains("chép") -> "Listening"
                lower.contains("điền") || lower.contains("fill") -> "FillBlank"
                lower.contains("viết") || lower.contains("writ") -> "Writing"
                else -> "Quiz"
            }
        }
        const val EXTRA_SCORE = "result_score"
        const val EXTRA_TOTAL = "result_total"
        const val EXTRA_QUESTIONS = "result_questions"
        const val EXTRA_USER_ANS = "result_user_answers"
        const val EXTRA_CORRECT = "result_correct_answers"
    }
}
