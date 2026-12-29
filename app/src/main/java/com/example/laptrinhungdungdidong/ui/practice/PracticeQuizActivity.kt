package com.example.laptrinhungdungdidong.ui.practice

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivityPracticeQuizBinding
import kotlinx.coroutines.launch

class PracticeQuizActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private data class QuizItem(
        val question: String,
        val word: String,
        val options: List<String>,
        val correctIndex: Int
    )

    private lateinit var binding: ActivityPracticeQuizBinding
    private lateinit var optButtons: List<Button>
    private val items = mutableListOf<QuizItem>()
    private var currentIndex = 0
    private var selectedIndex = -1
    private var answered = false
    private var score = 0
    private var timer: CountDownTimer? = null
    private var remainingTimerMs = 30_000L
    private var shownAtMs = 0L
    private val userAnswers = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPracticeQuizBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.quizRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        optButtons = listOf(binding.btnOpt0, binding.btnOpt1, binding.btnOpt2, binding.btnOpt3)
        binding.btnBack.setOnClickListener { finish() }
        optButtons.forEachIndexed { idx, btn ->
            btn.setOnClickListener { selectOption(idx) }
        }
        binding.btnCheck.setOnClickListener { checkAnswer() }
        binding.btnGenerateMore.setOnClickListener { generateMoreQuestions() }
        binding.btnNext.setOnClickListener { nextQuestion() }

        loadQuestions()
    }

    private fun loadQuestions() {
        val defaultItems = listOf(
            QuizItem("What is the meaning of the word 'vocabulary'?", "vocabulary",
                listOf("Từ vựng", "Quyển sách", "Bảng đen", "Cái bàn"), 0),
            QuizItem("Choose the correct meaning of 'fluent':", "fluent",
                listOf("Lỏng lẻo", "Thành thạo, trôi chảy", "Khó hiểu", "Im lặng"), 1),
            QuizItem("What does 'pronunciation' mean?", "pronunciation",
                listOf("Ngữ pháp", "Giao tiếp", "Phát âm", "Chính tả"), 2),
            QuizItem("The word 'comprehension' means:", "comprehension",
                listOf("Nghe", "Nói", "Viết", "Hiểu biết, sự lĩnh hội"), 3),
            QuizItem("What is the meaning of 'bilingual'?", "bilingual",
                listOf("Nói được hai ngôn ngữ", "Học rất chăm", "Người mới học", "Dịch thuật"), 0)
        )

        lifecycleScope.launch {
            try {
                val user = SessionManager(this@PracticeQuizActivity).getUser()
                if (user != null) {
                    val decksRes = ApiClient.service.getDecksByUserId(user.id)
                    val firstDeckId = decksRes.body()?.firstOrNull()?.id
                    if (firstDeckId != null) {
                        val cardsRes = ApiClient.service.getCardsByDeckId(firstDeckId)
                        val cards = cardsRes.body().orEmpty().filter { it.term.isNotBlank() && it.definition.isNotBlank() }
                        if (cards.size >= 4) {
                            val pool = cards.shuffled().take(5)
                            val allDefs = cards.map { it.definition }.distinct()
                            pool.forEach { card ->
                                val distractors = allDefs.filter { it != card.definition }.shuffled().take(3)
                                if (distractors.size == 3) {
                                    val opts = (distractors + card.definition).shuffled()
                                    items.add(QuizItem("Nghĩa của từ \"${card.term}\" là gì?", card.term, opts, opts.indexOf(card.definition)))
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }

            if (items.isEmpty()) items.addAll(defaultItems)
            userAnswers.clear()
            repeat(items.size) { userAnswers.add("") }
            showQuestion()
        }
    }

    private fun generateMoreQuestions() {
        timer?.cancel()
        binding.btnGenerateMore.isEnabled = false
        binding.btnCheck.isEnabled = false
        binding.btnNext.isEnabled = false
        binding.layoutGeneratingMore.visibility = View.VISIBLE

        lifecycleScope.launch {
            val pool = com.example.laptrinhungdungdidong.utils.CloudExerciseEnricher.collectUserWords(this@PracticeQuizActivity)
            val existing = items.map { it.word.lowercase() }.toSet()
            val pick = pool.filter { it.term.lowercase() !in existing }.ifEmpty { pool.shuffled() }.take(5)
            val enriched = com.example.laptrinhungdungdidong.utils.CloudExerciseEnricher.enrichWordsVia9Router(this@PracticeQuizActivity, pick, 5)
            if (isDestroyed || isFinishing) return@launch

            val fallbackMeanings = listOf(
                "sự kiên nhẫn", "lịch trình", "chiến lược", "chất lượng", "mục tiêu",
                "kinh nghiệm", "phản hồi", "kết quả", "sự tự tin", "cơ hội"
            )
            val allDefs = (items.map { it.options[it.correctIndex] } + enriched.map { it.meaning }).distinct()
            val firstNewIdx = items.size
            enriched.forEach { item ->
                val opts = com.example.laptrinhungdungdidong.utils.PracticeQueueHelper.buildUniqueOptions(
                    correct = item.meaning,
                    candidatePool = allDefs,
                    fallbackPool = fallbackMeanings,
                    totalCount = 4
                )
                val correctIdx = opts.indexOfFirst { it.equals(item.meaning, ignoreCase = true) }.coerceAtLeast(0)
                items.add(QuizItem("Nghĩa của từ \"${item.word}\" là gì?", item.word, opts, correctIdx))
                userAnswers.add("")
            }
            binding.layoutGeneratingMore.visibility = View.GONE
            binding.btnGenerateMore.isEnabled = true
            binding.btnCheck.isEnabled = true
            binding.btnNext.isEnabled = true
            if (enriched.isNotEmpty()) {
                val msg = if (enriched.any { it.fromCloud }) {
                    "Đã thêm ${enriched.size} câu trắc nghiệm mới (tổng ${items.size} câu)"
                } else {
                    "Đã thêm ${enriched.size} câu mới (chế độ ngoại tuyến, tổng ${items.size} câu)"
                }
                Toast.makeText(this@PracticeQuizActivity, msg, Toast.LENGTH_SHORT).show()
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
                    binding.tvCounter.text = "Câu ${currentIndex + 1} / ${items.size}"
                    binding.progressBar.progress = ((currentIndex + 1) * 100) / items.size
                    binding.btnNext.text = if (currentIndex >= items.lastIndex) "Xem kết quả" else "Câu tiếp theo"
                    if (!answered) {
                        startTimer(remainingTimerMs.coerceAtLeast(5_000L))
                    }
                }
            } else if (!answered) {
                startTimer(remainingTimerMs.coerceAtLeast(5_000L))
            }
        }
    }

    private fun startTimer(durationMs: Long) {
        timer?.cancel()
        remainingTimerMs = durationMs
        timer = object : CountDownTimer(durationMs, 1000L) {
            override fun onTick(ms: Long) {
                remainingTimerMs = ms
                binding.tvTimer.text = "${ms / 1000}s"
            }

            override fun onFinish() {
                remainingTimerMs = 0L
                binding.tvTimer.text = "0s"
                if (!answered) checkAnswer(timeout = true)
            }
        }.start()
    }

    private fun showQuestion() {
        timer?.cancel()
        val item = items[currentIndex]
        selectedIndex = -1
        answered = false
        shownAtMs = System.currentTimeMillis()
        remainingTimerMs = 30_000L

        binding.tvCounter.text = "Câu ${currentIndex + 1} / ${items.size}"
        binding.tvScore.text = "Điểm: $score"
        binding.progressBar.progress = ((currentIndex + 1) * 100) / items.size
        binding.tvQuestion.text = item.question
        binding.tvFeedback.visibility = View.GONE
        binding.btnCheck.visibility = View.VISIBLE
        binding.btnNext.visibility = View.GONE
        binding.btnNext.text = if (currentIndex >= items.lastIndex) "Xem kết quả" else "Câu tiếp theo"

        val letters = listOf("A", "B", "C", "D")
        optButtons.forEachIndexed { idx, btn ->
            btn.text = "${letters[idx]}. ${item.options[idx]}"
            btn.setBackgroundResource(R.drawable.bg_outline_button)
            btn.setTextColor(getColor(R.color.text_primary))
            btn.isEnabled = true
        }

        binding.tvTimer.text = "30s"
        startTimer(30_000L)
    }

    private fun selectOption(index: Int) {
        if (answered) return
        selectedIndex = index
        optButtons.forEachIndexed { idx, btn ->
            if (idx == index) {
                btn.setBackgroundResource(R.drawable.bg_burgundy_button)
                btn.setTextColor(Color.WHITE)
            } else {
                btn.setBackgroundResource(R.drawable.bg_outline_button)
                btn.setTextColor(getColor(R.color.text_primary))
            }
        }
    }

    private fun checkAnswer(timeout: Boolean = false) {
        if (answered) return
        if (!timeout && selectedIndex < 0) {
            Toast.makeText(this, "Hãy chọn một đáp án!", Toast.LENGTH_SHORT).show()
            return
        }
        timer?.cancel()
        answered = true
        val item = items[currentIndex]
        val elapsed = (System.currentTimeMillis() - shownAtMs).coerceAtLeast(300L)
        val ok = !timeout && selectedIndex == item.correctIndex
        userAnswers[currentIndex] = if (timeout) "(Hết giờ)" else item.options[selectedIndex]

        if (ok) {
            score++
            binding.tvFeedback.text = "Chính xác!"
            binding.tvFeedback.setTextColor(getColor(R.color.badge_green_text))
        } else {
            binding.tvFeedback.text = "Đáp án đúng: ${item.options[item.correctIndex]}"
            binding.tvFeedback.setTextColor(getColor(R.color.badge_red_text))
        }
        LearningStore.recordWordReview(this, item.word, item.options[item.correctIndex], ok, elapsed)

        optButtons.forEachIndexed { idx, btn ->
            btn.isEnabled = false
            when {
                idx == item.correctIndex -> {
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
        if (currentIndex < items.lastIndex) {
            currentIndex++
            showQuestion()
        } else {
            startActivity(Intent(this, PracticeResultActivity::class.java).apply {
                putExtra(PracticeResultActivity.EXTRA_TYPE, "Trắc nghiệm")
                putExtra(PracticeResultActivity.EXTRA_SCORE, score)
                putExtra(PracticeResultActivity.EXTRA_TOTAL, items.size)
                putExtra(PracticeResultActivity.EXTRA_QUESTIONS, items.map { it.question }.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_USER_ANS, userAnswers.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_CORRECT, items.map { it.options[it.correctIndex] }.toTypedArray())
            })
            finish()
        }
    }

    override fun onDestroy() {
        timer?.cancel()
        super.onDestroy()
    }
}
