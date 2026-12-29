package com.example.laptrinhungdungdidong.ui.practice

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.learning.WritingReviewRecord
import com.example.laptrinhungdungdidong.databinding.ActivityAiWritingBinding
import com.example.laptrinhungdungdidong.utils.AiWritingEvaluator
import com.example.laptrinhungdungdidong.utils.GeminiVisionScanner
import com.example.laptrinhungdungdidong.utils.TtsHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AiWritingActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private lateinit var binding: ActivityAiWritingBinding
    private lateinit var ttsHelper: TtsHelper

    private val aiPrompts = listOf(
        "Describe your favorite daily habit and why it helps you.",
        "Write about a memorable trip you took with friends or family.",
        "What are the benefits of learning English every day?",
        "Describe your ideal study environment and how you stay focused.",
        "Write a short paragraph introducing yourself for a job interview."
    )
    private var promptIndex = 0
    private var lastCorrectedText = ""

    private data class WordQuestion(
        val meaning: String,
        val answer: String,
        val pos: String,
        val example: String
    )

    private val wordQuestions = listOf(
        WordQuestion("Từ vựng", "vocabulary", "danh từ", "She has a large ___ of English words."),
        WordQuestion("Thành thạo", "fluent", "tính từ", "He speaks ___ English after 2 years."),
        WordQuestion("Phát âm", "pronunciation", "danh từ", "Good ___ helps communication greatly."),
        WordQuestion("Ngữ pháp", "grammar", "danh từ", "English ___ can be tricky for beginners."),
        WordQuestion("Sự lĩnh hội", "comprehension", "danh từ", "Reading ___ is a key IELTS skill.")
    )
    private var wordIndex = 0
    private var wordScore = 0
    private var wordAnswered = false
    private val wordUserAnswers = Array(wordQuestions.size) { "" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAiWritingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.aiWritingRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        ttsHelper = TtsHelper(this)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnAiConfig.setOnClickListener { showAiConfigDialog() }

        binding.tvAiPrompt.text = aiPrompts[promptIndex]
        binding.btnChangePrompt.setOnClickListener {
            promptIndex = (promptIndex + 1) % aiPrompts.size
            binding.tvAiPrompt.text = aiPrompts[promptIndex]
            binding.layoutAiResult.visibility = View.GONE
        }

        binding.btnModeAi.setOnClickListener { setAiMode(true) }
        binding.btnModeWord.setOnClickListener { setAiMode(false) }

        binding.btnAiEvaluate.setOnClickListener { evaluateParagraph() }
        binding.btnSpeakCorrected.setOnClickListener {
            if (lastCorrectedText.isNotBlank()) ttsHelper.speak(lastCorrectedText)
        }

        binding.btnWordHint.setOnClickListener {
            val q = wordQuestions[wordIndex]
            binding.tvWordHint.text = "Gợi ý: Bắt đầu bằng '${q.answer.first().uppercaseChar()}' (${q.answer.length} chữ cái)"
            binding.tvWordHint.visibility = View.VISIBLE
        }
        binding.btnWordCheck.setOnClickListener { checkWordAnswer() }
        binding.btnWordNext.setOnClickListener { nextWordQuestion() }

        val startAiMode = intent.getBooleanExtra(EXTRA_AI_MODE, true)
        setAiMode(startAiMode)
        loadWordQuestion()
        renderWritingHistory()
    }

    private fun setAiMode(aiMode: Boolean) {
        binding.layoutAiWriting.visibility = if (aiMode) View.VISIBLE else View.GONE
        binding.layoutWordWriting.visibility = if (aiMode) View.GONE else View.VISIBLE

        if (aiMode) {
            binding.btnModeAi.setBackgroundResource(R.drawable.bg_burgundy_button)
            binding.btnModeAi.setTextColor(Color.WHITE)
            binding.btnModeWord.setBackgroundColor(Color.TRANSPARENT)
            binding.btnModeWord.setTextColor(getColor(R.color.text_secondary))
        } else {
            binding.btnModeWord.setBackgroundResource(R.drawable.bg_burgundy_button)
            binding.btnModeWord.setTextColor(Color.WHITE)
            binding.btnModeAi.setBackgroundColor(Color.TRANSPARENT)
            binding.btnModeAi.setTextColor(getColor(R.color.text_secondary))
        }
    }

    private fun evaluateParagraph() {
        val text = binding.etAiParagraph.text.toString().trim()
        if (text.length < 4) {
            Toast.makeText(this, "Vui lòng nhập ít nhất một câu tiếng Anh.", Toast.LENGTH_SHORT).show()
            return
        }
        binding.btnAiEvaluate.isEnabled = false
        binding.btnAiEvaluate.text = "Đang chấm bài..."
        binding.layoutAiLoading.visibility = View.VISIBLE
        binding.tvAiLoadingTitle.text = "Đang chấm bài viết..."
        binding.tvAiLoadingSub.text = "Đang kiểm tra mức độ bám sát chủ đề..."
        binding.layoutAiResult.visibility = View.GONE

        lifecycleScope.launch {
            val statusMessages = listOf(
                "Đang kiểm tra mức độ bám sát chủ đề...",
                "Đang phân tích ngữ pháp và lỗi chính tả...",
                "Đang đánh giá từ vựng và gợi ý cách diễn đạt..."
            )
            val statusJob = launch {
                var idx = 0
                while (true) {
                    binding.tvAiLoadingSub.text = statusMessages[idx % statusMessages.size]
                    idx++
                    delay(1800L)
                }
            }

            val result = try {
                AiWritingEvaluator.evaluate(this@AiWritingActivity, aiPrompts[promptIndex], text)
            } finally {
                statusJob.cancel()
                binding.btnAiEvaluate.isEnabled = true
                binding.btnAiEvaluate.text = "Kiểm tra & Sửa lỗi"
                binding.layoutAiLoading.visibility = View.GONE
            }

            result.notice?.let { Toast.makeText(this@AiWritingActivity, it, Toast.LENGTH_SHORT).show() }

            val record = WritingReviewRecord(
                prompt = aiPrompts[promptIndex],
                originalText = result.originalText,
                correctedText = result.correctedText,
                score = result.score,
                grammarDetails = result.grammarDetails,
                spellingDetails = result.spellingDetails,
                overallFeedbackVi = result.overallFeedbackVi,
                providerLabel = result.providerLabel
            )
            LearningStore.saveWritingReview(this@AiWritingActivity, record)
            displayWritingRecord(record)
            renderWritingHistory()
        }
    }

    private fun displayWritingRecord(record: WritingReviewRecord) {
        binding.layoutAiResult.visibility = View.VISIBLE
        lastCorrectedText = record.correctedText

        binding.tvAiScore.text = "Điểm: ${record.score}/100"
        binding.tvAiScore.setTextColor(
            Color.parseColor(
                when {
                    record.score >= 80 -> "#059669"
                    record.score >= 60 -> "#D97706"
                    else -> "#DC2626"
                }
            )
        )
        binding.tvAiProvider.text = record.providerLabel

        val originals = (record.grammarDetails + record.spellingDetails).map { it.original }
        val corrections = (record.grammarDetails + record.spellingDetails).map { it.correction }

        binding.tvAiOriginalMarked.text = AiWritingEvaluator.highlightTerms(
            record.originalText,
            originals,
            Color.parseColor("#DC2626"),
            Color.parseColor("#FEE2E2"),
            strike = true,
            bold = false
        )
        binding.tvAiCorrected.text = AiWritingEvaluator.highlightTerms(
            record.correctedText,
            corrections,
            Color.parseColor("#166534"),
            Color.parseColor("#DCFCE7"),
            strike = false,
            bold = true
        )

        val red = Color.parseColor("#DC2626")
        val green = Color.parseColor("#166534")
        val gray = Color.parseColor("#4B5563")
        binding.tvAiGrammarErrors.text = AiWritingEvaluator.formatDetailedErrors(record.grammarDetails, red, green, gray)
        binding.tvAiSpellingErrors.text = AiWritingEvaluator.formatDetailedErrors(record.spellingDetails, red, green, gray)
        binding.tvAiFeedbackVi.text = record.overallFeedbackVi
    }

    private fun renderWritingHistory() {
        syncWritingHistoryFromAws()
        binding.layoutWritingHistory.removeAllViews()
        val list = LearningStore.getWritingReviews(this)
        if (list.isEmpty()) {
            val tv = TextView(this).apply {
                text = "Chưa có bài viết nào được chấm."
                setTextColor(getColor(R.color.text_muted))
                textSize = 13f
                setPadding(8, 12, 8, 12)
            }
            binding.layoutWritingHistory.addView(tv)
            return
        }
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        list.take(8).forEachIndexed { idx, rec ->
            if (idx > 0) {
                val divider = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    setBackgroundColor(getColor(R.color.surface_stroke))
                }
                binding.layoutWritingHistory.addView(divider)
            }
            val preview = if (rec.originalText.length > 52) rec.originalText.take(52) + "…" else rec.originalText
            val tv = TextView(this).apply {
                text = "${rec.score}/100  ·  ${fmt.format(Date(rec.timestampMs))}\n$preview"
                setTextColor(getColor(R.color.text_primary))
                textSize = 13f
                setPadding(8, 14, 8, 14)
                setOnClickListener { displayWritingRecord(rec) }
            }
            binding.layoutWritingHistory.addView(tv)
        }
    }

    private fun loadWordQuestion() {
        val q = wordQuestions[wordIndex]
        wordAnswered = false
        binding.tvWordCounter.text = "Câu ${wordIndex + 1} / ${wordQuestions.size}"
        binding.tvWordScore.text = "Điểm: $wordScore"
        binding.pbWordProgress.progress = ((wordIndex + 1) * 100) / wordQuestions.size
        binding.tvWordPos.text = q.pos
        binding.tvWordMeaning.text = q.meaning
        binding.tvWordExample.text = q.example
        binding.tvWordHint.visibility = View.GONE
        binding.etWordAnswer.setText("")
        binding.etWordAnswer.isEnabled = true
        binding.tvWordFeedback.visibility = View.GONE
        binding.btnWordCheck.visibility = View.VISIBLE
        binding.btnWordNext.visibility = View.GONE
        binding.btnWordNext.text = if (wordIndex >= wordQuestions.lastIndex) "Xem kết quả" else "Câu tiếp theo ›"
    }

    private fun checkWordAnswer() {
        if (wordAnswered) return
        val input = binding.etWordAnswer.text.toString().trim()
        if (input.isEmpty()) {
            Toast.makeText(this, "Hãy nhập từ tiếng Anh!", Toast.LENGTH_SHORT).show()
            return
        }
        val q = wordQuestions[wordIndex]
        wordAnswered = true
        wordUserAnswers[wordIndex] = input
        binding.etWordAnswer.isEnabled = false
        val ok = input.equals(q.answer, ignoreCase = true)
        if (ok) {
            wordScore++
            binding.tvWordFeedback.text = "✅ Chính xác! \"${q.answer}\""
            binding.tvWordFeedback.setTextColor(getColor(R.color.badge_green_text))
        } else {
            binding.tvWordFeedback.text = "❌ Chưa đúng. Đáp án đúng là: ${q.answer}"
            binding.tvWordFeedback.setTextColor(getColor(R.color.badge_red_text))
        }
        LearningStore.recordWordReview(this, q.answer, q.meaning, ok, 2500L)
        binding.tvWordScore.text = "Điểm: $wordScore"
        binding.tvWordFeedback.visibility = View.VISIBLE
        binding.btnWordCheck.visibility = View.GONE
        binding.btnWordNext.visibility = View.VISIBLE
    }

    private fun nextWordQuestion() {
        if (wordIndex < wordQuestions.lastIndex) {
            wordIndex++
            loadWordQuestion()
        } else {
            val intent = Intent(this, PracticeResultActivity::class.java).apply {
                putExtra(PracticeResultActivity.EXTRA_TYPE, "Viết từ vựng")
                putExtra(PracticeResultActivity.EXTRA_SCORE, wordScore)
                putExtra(PracticeResultActivity.EXTRA_TOTAL, wordQuestions.size)
                putExtra(PracticeResultActivity.EXTRA_QUESTIONS, wordQuestions.map { "${it.meaning} (${it.pos})" }.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_USER_ANS, wordUserAnswers)
                putExtra(PracticeResultActivity.EXTRA_CORRECT, wordQuestions.map { it.answer }.toTypedArray())
            }
            startActivity(intent)
            finish()
        }
    }

    private fun showAiConfigDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, 0)
        }
        val etKey = EditText(this).apply {
            hint = "API Key (Gemini AIza... / OpenRouter sk-or-...)"
            setText(GeminiVisionScanner.getApiKey(this@AiWritingActivity))
        }
        val etUrl = EditText(this).apply {
            hint = "Custom Base URL (tuỳ chọn, vd: 9router)"
            setText(GeminiVisionScanner.getCustomBaseUrl(this@AiWritingActivity).ifBlank { "https://9router.onprem.site/v1" })
        }
        val etModel = EditText(this).apply {
            hint = "Model (tuỳ chọn, vd: gpt-4o-mini)"
            setText(GeminiVisionScanner.getCustomModel(this@AiWritingActivity).ifBlank { "cx/gpt-5.6-sol" })
        }
        box.addView(etKey)
        box.addView(etUrl)
        box.addView(etModel)

        AlertDialog.Builder(this)
            .setTitle("Cấu hình AI Cloud")
            .setMessage("Dán API key vào ô đầu tiên (key 9router/OpenRouter/Gemini). Base URL và Model đã điền sẵn theo 9router; để trống cả 3 ô nếu muốn dùng bộ kiểm tra offline.")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                GeminiVisionScanner.saveConfig(
                    this,
                    etKey.text.toString(),
                    etUrl.text.toString(),
                    etModel.text.toString()
                )
                Toast.makeText(this, "Đã lưu cấu hình AI", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun syncWritingHistoryFromAws() {
        if (com.example.laptrinhungdungdidong.data.session.SessionManager(this).isDemoMode() ||
            !com.example.laptrinhungdungdidong.data.aws.SessionStore.isSignedIn(this)
        ) return
        com.example.laptrinhungdungdidong.data.aws.SessionStore.withFreshToken(this) { idToken ->
            com.example.laptrinhungdungdidong.data.aws.CloudApi().getWritingHistory(
                idToken,
                object : com.example.laptrinhungdungdidong.data.aws.CloudApi.JsonCallback {
                    override fun onSuccess(body: org.json.JSONObject) {
                        val arr = body.optJSONArray("items") ?: return
                        runOnUiThread {
                            if (isDestroyed || isFinishing) return@runOnUiThread
                            if (arr.length() > 0 && LearningStore.getWritingReviews(this@AiWritingActivity).isEmpty()) {
                                val first = arr.optJSONObject(0) ?: return@runOnUiThread
                                val rec = WritingReviewRecord(
                                    prompt = first.optString("prompt", ""),
                                    originalText = first.optString("userText", ""),
                                    correctedText = first.optString("correctedText", ""),
                                    score = first.optInt("score", 0),
                                    grammarDetails = emptyList(),
                                    spellingDetails = emptyList(),
                                    overallFeedbackVi = first.optString("overallFeedbackVi", ""),
                                    providerLabel = "Trợ lý ngữ pháp"
                                )
                                LearningStore.saveWritingReview(this@AiWritingActivity, rec)
                            }
                        }
                    }
                    override fun onError(code: Int, message: String) {}
                }
            )
        }
    }

    override fun onDestroy() {
        ttsHelper.shutdown()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_AI_MODE = "ai_mode"
    }
}
