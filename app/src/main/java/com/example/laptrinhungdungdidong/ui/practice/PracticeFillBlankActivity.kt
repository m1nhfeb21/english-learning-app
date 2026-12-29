package com.example.laptrinhungdungdidong.ui.practice

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.databinding.ActivityPracticeFillBlankBinding
import com.example.laptrinhungdungdidong.utils.CloudExerciseEnricher
import kotlinx.coroutines.launch

class PracticeFillBlankActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private data class FillQuestion(
        val before: String,
        val after: String,
        val hint: String,
        val answer: String,
        val bank: List<String>
    )

    private val questions = mutableListOf(
        FillQuestion("She has a large ", " of English words.", "Gợi ý: vốn từ vựng (danh từ)", "vocabulary",
            listOf("vocabulary", "grammar", "fluency", "reading", "listening", "speaking")),
        FillQuestion("He speaks English ", " after studying for 2 years.", "Gợi ý: trôi chảy (trạng từ)", "fluently",
            listOf("slowly", "fluently", "loudly", "quickly", "quietly", "carefully")),
        FillQuestion("Correct ", " is important when learning a language.", "Gợi ý: phát âm (danh từ)", "pronunciation",
            listOf("writing", "grammar", "pronunciation", "reading", "listening", "spelling")),
        FillQuestion("The IELTS test measures your ", " in English.", "Gợi ý: năng lực, thành thạo", "proficiency",
            listOf("fluency", "accent", "proficiency", "vocabulary", "grammar", "tone")),
        FillQuestion("You need to ", " new words every day to improve.", "Gợi ý: ghi nhớ (động từ)", "memorize",
            listOf("forget", "skip", "memorize", "ignore", "avoid", "delete"))
    )

    private lateinit var binding: ActivityPracticeFillBlankBinding
    private lateinit var chips: List<Button>
    private var currentIndex = 0
    private var selectedWord: String? = null
    private var answered = false
    private var score = 0
    private val userAnswers = MutableList(questions.size) { "" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPracticeFillBlankBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.fillRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        chips = listOf(binding.chip0, binding.chip1, binding.chip2, binding.chip3, binding.chip4, binding.chip5)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnCheck.setOnClickListener { checkAnswer() }
        binding.btnGenerateMore.setOnClickListener { generateMoreQuestions() }
        binding.btnNext.setOnClickListener { nextQuestion() }

        showQuestion()
    }

    private fun generateMoreQuestions() {
        binding.btnGenerateMore.isEnabled = false
        binding.btnCheck.isEnabled = false
        binding.btnNext.isEnabled = false
        binding.layoutGeneratingMore.visibility = View.VISIBLE

        lifecycleScope.launch {
            val pool = CloudExerciseEnricher.collectUserWords(this@PracticeFillBlankActivity)
            val existing = questions.map { it.answer.lowercase() }.toSet()
            val pick = pool.filter { it.term.lowercase() !in existing }.ifEmpty { pool.shuffled() }.take(5)
            val enriched = CloudExerciseEnricher.enrichWordsVia9Router(this@PracticeFillBlankActivity, pick, 5)
            if (isDestroyed || isFinishing) return@launch

            val distractorsPool = listOf("resilient", "collaborate", "articulate", "strategy", "deadline", "feedback", "confident", "schedule")
            val extraFallbackWords = listOf("milestone", "fluent", "practice", "summary", "grammar", "improve", "clarity", "journal")
            val firstNewIdx = questions.size
            enriched.forEach { item ->
                val regex = Regex("\\b" + Regex.escape(item.word) + "\\b", RegexOption.IGNORE_CASE)
                val match = regex.find(item.example)
                val (before, after) = if (match != null) {
                    item.example.substring(0, match.range.first) to item.example.substring(match.range.last + 1)
                } else {
                    "We often practice the word " to " in daily English."
                }
                val bank = com.example.laptrinhungdungdidong.utils.PracticeQueueHelper.buildUniqueOptions(
                    correct = item.word,
                    candidatePool = distractorsPool,
                    fallbackPool = extraFallbackWords,
                    totalCount = 6
                )
                questions.add(FillQuestion(before, after, "Gợi ý: ${item.meaning}", item.word, bank))
                userAnswers.add("")
            }
            binding.layoutGeneratingMore.visibility = View.GONE
            binding.btnGenerateMore.isEnabled = true
            binding.btnCheck.isEnabled = true
            binding.btnNext.isEnabled = true
            if (enriched.isNotEmpty()) {
                val msg = if (enriched.any { it.fromCloud }) {
                    "Đã thêm ${enriched.size} câu điền từ mới (tổng ${questions.size} câu)"
                } else {
                    "Đã thêm ${enriched.size} câu điền từ mới (chế độ ngoại tuyến, tổng ${questions.size} câu)"
                }
                Toast.makeText(this@PracticeFillBlankActivity, msg, Toast.LENGTH_SHORT).show()
                val nextIdx = com.example.laptrinhungdungdidong.utils.PracticeQueueHelper.resolveIndexAfterAppend(
                    currentIndex = currentIndex,
                    previousSize = firstNewIdx,
                    currentQuestionAnswered = answered,
                    addedCount = enriched.size
                )
                if (nextIdx != currentIndex) {
                    currentIndex = nextIdx
                    showQuestion()
                } else {
                    binding.tvCounter.text = "Câu ${currentIndex + 1} / ${questions.size}"
                    binding.progressBar.progress = ((currentIndex + 1) * 100) / questions.size
                    binding.btnNext.text = if (currentIndex >= questions.lastIndex) "Xem kết quả" else "Câu tiếp theo"
                }
            }
        }
    }

    private fun showQuestion() {
        val q = questions[currentIndex]
        selectedWord = null
        answered = false

        binding.tvCounter.text = "Câu ${currentIndex + 1} / ${questions.size}"
        binding.tvScore.text = "Điểm: $score"
        binding.progressBar.progress = ((currentIndex + 1) * 100) / questions.size
        binding.tvSentence.text = "${q.before}[ ____ ]${q.after}"
        binding.tvHint.text = q.hint
        binding.tvFeedback.visibility = View.GONE
        binding.btnCheck.visibility = View.VISIBLE
        binding.btnNext.visibility = View.GONE
        binding.btnNext.text = if (currentIndex >= questions.lastIndex) "Xem kết quả" else "Câu tiếp theo"

        chips.forEachIndexed { idx, btn ->
            btn.text = q.bank[idx]
            btn.setBackgroundResource(R.drawable.bg_outline_button)
            btn.setTextColor(getColor(R.color.text_primary))
            btn.isEnabled = true
            btn.setOnClickListener {
                if (answered) return@setOnClickListener
                selectedWord = q.bank[idx]
                binding.tvSentence.text = "${q.before}[ ${q.bank[idx]} ]${q.after}"
                chips.forEachIndexed { j, other ->
                    if (j == idx) {
                        other.setBackgroundResource(R.drawable.bg_burgundy_button)
                        other.setTextColor(Color.WHITE)
                    } else {
                        other.setBackgroundResource(R.drawable.bg_outline_button)
                        other.setTextColor(getColor(R.color.text_primary))
                    }
                }
            }
        }
    }

    private fun checkAnswer() {
        if (answered) return
        val chosen = selectedWord
        if (chosen == null) {
            Toast.makeText(this, "Hãy chọn một từ!", Toast.LENGTH_SHORT).show()
            return
        }
        answered = true
        val q = questions[currentIndex]
        userAnswers[currentIndex] = chosen
        val ok = chosen.equals(q.answer, ignoreCase = true)
        if (ok) {
            score++
            binding.tvFeedback.text = "Chính xác! \"${q.answer}\""
            binding.tvFeedback.setTextColor(getColor(R.color.badge_green_text))
        } else {
            binding.tvFeedback.text = "Chưa đúng. Đáp án đúng là: ${q.answer}"
            binding.tvFeedback.setTextColor(getColor(R.color.badge_red_text))
        }
        LearningStore.recordWordReview(this, q.answer, q.hint, ok, 2200L)
        chips.forEach { it.isEnabled = false }
        binding.tvScore.text = "Điểm: $score"
        binding.tvFeedback.visibility = View.VISIBLE
        binding.btnCheck.visibility = View.GONE
        binding.btnNext.visibility = View.VISIBLE
    }

    private fun nextQuestion() {
        if (currentIndex < questions.lastIndex) {
            currentIndex++
            showQuestion()
        } else {
            startActivity(Intent(this, PracticeResultActivity::class.java).apply {
                putExtra(PracticeResultActivity.EXTRA_TYPE, "Điền từ")
                putExtra(PracticeResultActivity.EXTRA_SCORE, score)
                putExtra(PracticeResultActivity.EXTRA_TOTAL, questions.size)
                putExtra(PracticeResultActivity.EXTRA_QUESTIONS, questions.map { "${it.before}___${it.after}" }.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_USER_ANS, userAnswers.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_CORRECT, questions.map { it.answer }.toTypedArray())
            })
            finish()
        }
    }
}
