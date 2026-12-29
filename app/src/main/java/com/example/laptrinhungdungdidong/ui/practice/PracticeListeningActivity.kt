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
import com.example.laptrinhungdungdidong.databinding.ActivityPracticeListeningBinding
import com.example.laptrinhungdungdidong.utils.CloudExerciseEnricher
import com.example.laptrinhungdungdidong.utils.TtsHelper
import kotlinx.coroutines.launch

class PracticeListeningActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private data class ListenQuestion(
        val word: String,
        val options: List<String>,
        val correctIndex: Int,
        val sentence: String
    )

    private val questions = mutableListOf(
        ListenQuestion("vocabulary", listOf("vocabulary", "documentary", "dictionary", "laboratory"), 0, "She has a large vocabulary."),
        ListenQuestion("pronunciation", listOf("preparation", "pronunciation", "publication", "presentation"), 1, "Good pronunciation is key."),
        ListenQuestion("fluent", listOf("frequent", "relevant", "fluent", "pleasant"), 2, "He speaks fluent English."),
        ListenQuestion("comprehension", listOf("competition", "composition", "comprehension", "compensation"), 2, "Reading comprehension is important."),
        ListenQuestion("bilingual", listOf("binocular", "bilateral", "biological", "bilingual"), 3, "She is bilingual in English and French.")
    )

    private lateinit var binding: ActivityPracticeListeningBinding
    private lateinit var ttsHelper: TtsHelper
    private lateinit var optButtons: List<Button>
    private var currentIndex = 0
    private var selectedIndex = -1
    private var answered = false
    private var score = 0
    private val userAnswers = MutableList(questions.size) { "" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPracticeListeningBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.listeningRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        ttsHelper = TtsHelper(this)
        optButtons = listOf(binding.btnOpt0, binding.btnOpt1, binding.btnOpt2, binding.btnOpt3)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnPlayAudio.setOnClickListener { ttsHelper.speak(questions[currentIndex].word) }
        optButtons.forEachIndexed { idx, btn -> btn.setOnClickListener { selectOption(idx) } }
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
            val pool = CloudExerciseEnricher.collectUserWords(this@PracticeListeningActivity)
            val existing = questions.map { it.word.lowercase() }.toSet()
            val pick = pool.filter { it.term.lowercase() !in existing }.ifEmpty { pool.shuffled() }.take(5)
            val enriched = CloudExerciseEnricher.enrichWordsVia9Router(this@PracticeListeningActivity, pick, 5)
            if (isDestroyed || isFinishing) return@launch

            val extraFallbackWords = listOf("strategy", "feedback", "deadline", "milestone", "confident", "schedule", "fluency", "grammar")
            val allWords = (questions.map { it.word } + enriched.map { it.word }).distinct()
            val firstNewIdx = questions.size
            enriched.forEach { item ->
                val opts = com.example.laptrinhungdungdidong.utils.PracticeQueueHelper.buildUniqueOptions(
                    correct = item.word,
                    candidatePool = allWords,
                    fallbackPool = extraFallbackWords,
                    totalCount = 4
                )
                val correctIdx = opts.indexOfFirst { it.equals(item.word, ignoreCase = true) }.coerceAtLeast(0)
                questions.add(ListenQuestion(item.word, opts, correctIdx, item.example))
                userAnswers.add("")
            }
            binding.layoutGeneratingMore.visibility = View.GONE
            binding.btnGenerateMore.isEnabled = true
            binding.btnCheck.isEnabled = true
            binding.btnNext.isEnabled = true
            if (enriched.isNotEmpty()) {
                val msg = if (enriched.any { it.fromCloud }) {
                    "Đã thêm ${enriched.size} bài nghe mới (tổng ${questions.size} câu)"
                } else {
                    "Đã thêm ${enriched.size} bài nghe mới (chế độ ngoại tuyến, tổng ${questions.size} câu)"
                }
                Toast.makeText(this@PracticeListeningActivity, msg, Toast.LENGTH_SHORT).show()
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
        selectedIndex = -1
        answered = false

        binding.tvCounter.text = "Câu ${currentIndex + 1} / ${questions.size}"
        binding.tvScore.text = "Điểm: $score"
        binding.progressBar.progress = ((currentIndex + 1) * 100) / questions.size
        binding.tvRevealSentence.visibility = View.GONE
        binding.tvFeedback.visibility = View.GONE
        binding.btnCheck.visibility = View.VISIBLE
        binding.btnNext.visibility = View.GONE
        binding.btnNext.text = if (currentIndex >= questions.lastIndex) "Xem kết quả" else "Câu tiếp theo"

        val letters = listOf("A", "B", "C", "D")
        optButtons.forEachIndexed { idx, btn ->
            btn.text = "${letters[idx]}. ${q.options[idx]}"
            btn.setBackgroundResource(R.drawable.bg_outline_button)
            btn.setTextColor(getColor(R.color.text_primary))
            btn.isEnabled = true
        }
    }

    private fun selectOption(idx: Int) {
        if (answered) return
        selectedIndex = idx
        optButtons.forEachIndexed { j, btn ->
            if (j == idx) {
                btn.setBackgroundResource(R.drawable.bg_burgundy_button)
                btn.setTextColor(Color.WHITE)
            } else {
                btn.setBackgroundResource(R.drawable.bg_outline_button)
                btn.setTextColor(getColor(R.color.text_primary))
            }
        }
    }

    private fun checkAnswer() {
        if (answered) return
        if (selectedIndex < 0) {
            Toast.makeText(this, "Hãy chọn từ bạn nghe được!", Toast.LENGTH_SHORT).show()
            return
        }
        answered = true
        val q = questions[currentIndex]
        userAnswers[currentIndex] = q.options[selectedIndex]
        val ok = selectedIndex == q.correctIndex
        if (ok) {
            score++
            binding.tvFeedback.text = "Chính xác!"
            binding.tvFeedback.setTextColor(getColor(R.color.badge_green_text))
        } else {
            binding.tvFeedback.text = "Đáp án đúng là: ${q.word}"
            binding.tvFeedback.setTextColor(getColor(R.color.badge_red_text))
        }
        LearningStore.recordWordReview(this, q.word, q.sentence, ok, 2000L)
        binding.tvRevealSentence.text = "Ví dụ: ${q.sentence}"
        binding.tvRevealSentence.visibility = View.VISIBLE
        optButtons.forEachIndexed { idx, btn ->
            btn.isEnabled = false
            when {
                idx == q.correctIndex -> {
                    btn.setBackgroundColor(Color.parseColor("#DCFCE7"))
                    btn.setTextColor(Color.parseColor("#166534"))
                }
                idx == selectedIndex -> {
                    btn.setBackgroundColor(Color.parseColor("#FEE2E2"))
                    btn.setTextColor(Color.parseColor("#DC2626"))
                }
            }
        }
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
                putExtra(PracticeResultActivity.EXTRA_TYPE, "Luyện nghe")
                putExtra(PracticeResultActivity.EXTRA_SCORE, score)
                putExtra(PracticeResultActivity.EXTRA_TOTAL, questions.size)
                putExtra(PracticeResultActivity.EXTRA_QUESTIONS, questions.map { it.sentence }.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_USER_ANS, userAnswers.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_CORRECT, questions.map { it.word }.toTypedArray())
            })
            finish()
        }
    }

    override fun onDestroy() {
        ttsHelper.shutdown()
        super.onDestroy()
    }
}
