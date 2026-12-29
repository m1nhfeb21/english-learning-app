package com.example.laptrinhungdungdidong.ui.practice

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.databinding.ActivityPracticeSpeakingBinding
import com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity
import com.example.laptrinhungdungdidong.utils.CloudExerciseEnricher
import com.example.laptrinhungdungdidong.utils.SpeakingScorer
import com.example.laptrinhungdungdidong.utils.TtsHelper
import kotlinx.coroutines.launch
import java.util.Locale

class PracticeSpeakingActivity : BaseThemedActivity() {

    private data class Scenario(
        val chipLabel: String,
        val fullTitle: String,
        val contextHint: String,
        val partnerPhotoRes: Int,
        val partnerRole: String,
        val items: List<Pair<String, String>>
    )

    private val scenarios = listOf(
        Scenario(
            chipLabel = "Hằng ngày",
            fullTitle = "Giao tiếp hằng ngày",
            contextHint = "Ngữ cảnh: Trò chuyện cùng bạn bè & đồng nghiệp",
            partnerPhotoRes = R.drawable.img_speaking_daily,
            partnerRole = "Emma · Quán cà phê",
            items = listOf(
                "Could you speak a little more slowly, please?" to "Bạn có thể nói chậm hơn một chút được không?",
                "I usually review new vocabulary on the bus to campus." to "Tôi thường ôn từ vựng mới trên xe buýt đến trường.",
                "Would you like to grab coffee after the lecture?" to "Bạn có muốn đi uống cà phê sau buổi học không?",
                "Reading English articles every morning keeps me sharp." to "Đọc báo tiếng Anh mỗi sáng giúp tôi nhạy bén hơn.",
                "Thanks for reminding me about the deadline tomorrow." to "Cảm ơn bạn đã nhắc tôi về hạn chót ngày mai."
            )
        ),
        Scenario(
            chipLabel = "Phỏng vấn",
            fullTitle = "Phỏng vấn xin việc",
            contextHint = "Ngữ cảnh: Trả lời nhà tuyển dụng bằng tiếng Anh",
            partnerPhotoRes = R.drawable.img_speaking_interview,
            partnerRole = "David · Nhà tuyển dụng",
            items = listOf(
                "I enjoy solving practical problems with a collaborative team." to "Tôi thích giải quyết vấn đề thực tế cùng đội nhóm.",
                "During my internship, I improved API response times significantly." to "Trong kỳ thực tập, tôi đã cải thiện đáng kể tốc độ phản hồi API.",
                "I am eager to learn new tools and take ownership of my work." to "Tôi luôn sẵn sàng học công cụ mới và chịu trách nhiệm với công việc.",
                "One of my strengths is staying calm under tight deadlines." to "Một điểm mạnh của tôi là giữ bình tĩnh khi áp lực tiến độ cao.",
                "Could you tell me more about the engineering culture here?" to "Bạn có thể chia sẻ thêm về văn hóa kỹ thuật ở đây không?"
            )
        ),
        Scenario(
            chipLabel = "Công sở",
            fullTitle = "Họp & Làm việc nhóm",
            contextHint = "Ngữ cảnh: Thảo luận tiến độ dự án trong buổi họp",
            partnerPhotoRes = R.drawable.img_speaking_work,
            partnerRole = "Sarah & Mark · Đồng nghiệp",
            items = listOf(
                "Let's align on our main priorities for this sprint." to "Hãy thống nhất các ưu tiên chính cho sprint này nhé.",
                "I'll share the updated report before the end of the day." to "Tôi sẽ gửi báo cáo cập nhật trước cuối ngày hôm nay.",
                "Could we schedule a quick follow-up call tomorrow morning?" to "Chúng ta có thể hẹn một cuộc gọi trao đổi nhanh sáng mai không?",
                "That approach makes sense, though we should check the timeline." to "Hướng đó hợp lý, nhưng chúng ta nên xem lại tiến độ.",
                "Please let me know if anything blocks your progress." to "Hãy báo cho tôi nếu có vấn đề gì cản trở tiến độ của bạn."
            )
        ),
        Scenario(
            chipLabel = "Du lịch",
            fullTitle = "Du lịch & Đặt dịch vụ",
            contextHint = "Ngữ cảnh: Sân bay, khách sạn và nhà hàng quốc tế",
            partnerPhotoRes = R.drawable.img_speaking_travel,
            partnerRole = "Alex · Sân bay quốc tế",
            items = listOf(
                "I have a reservation under the name Minh for two nights." to "Tôi có đặt phòng tên Minh trong hai đêm.",
                "Excuse me, which gate does the flight to Singapore depart from?" to "Xin lỗi, chuyến bay đi Singapore khởi hành ở cổng nào ạ?",
                "Could I get a window seat if one is still available?" to "Tôi có thể chọn ghế cạnh cửa sổ nếu còn trống không?",
                "Is breakfast included in the room rate?" to "Giá phòng đã bao gồm bữa sáng chưa ạ?",
                "Could we have the bill when you have a moment, please?" to "Khi nào tiện, bạn có thể cho chúng tôi hóa đơn được không?"
            )
        ),
        Scenario(
            chipLabel = "Thuyết trình",
            fullTitle = "Thuyết trình học thuật",
            contextHint = "Ngữ cảnh: Trình bày đồ án và ý tưởng trên lớp",
            partnerPhotoRes = R.drawable.img_speaking_present,
            partnerRole = "Hannah · Hội thảo",
            items = listOf(
                "Today I'd like to walk you through our key research findings." to "Hôm nay tôi muốn trình bày các kết quả nghiên cứu chính.",
                "Let's take a closer look at the data shown on this chart." to "Hãy xem kỹ hơn số liệu hiển thị trên biểu đồ này.",
                "To summarize, early feedback helped us refine the user flow." to "Tóm lại, phản hồi sớm đã giúp chúng tôi tối ưu luồng người dùng.",
                "This solution reduces manual effort by nearly forty percent." to "Giải pháp này giúp giảm gần 40% thao tác thủ công.",
                "Thank you for listening. I'm happy to answer any questions." to "Cảm ơn các bạn đã lắng nghe. Tôi sẵn sàng giải đáp câu hỏi."
            )
        )
    )

    private var activeScenarioIndex = 0
    private val prompts = mutableListOf<Pair<String, String>>()
    private val scored = mutableListOf<Boolean>()
    private val userAnswers = mutableListOf<String>()

    private lateinit var binding: ActivityPracticeSpeakingBinding
    private lateinit var ttsHelper: TtsHelper
    private var currentIndex = 0
    private var score = 0

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchSpeechRecognizer()
        else Toast.makeText(this, "Cần quyền micro để luyện nói.", Toast.LENGTH_SHORT).show()
    }

    private val speechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) handleSpoken(spoken)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPracticeSpeakingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.speakingRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        ttsHelper = TtsHelper(this)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSpeakSample.setOnClickListener {
            prompts.getOrNull(currentIndex)?.let { ttsHelper.speak(it.first) }
        }
        binding.btnSpeakSlow.setOnClickListener {
            prompts.getOrNull(currentIndex)?.let { ttsHelper.speak(it.first, slow = true) }
        }
        binding.btnStartMic.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                launchSpeechRecognizer()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        binding.btnTypeFallback.setOnClickListener { showManualInputDialog() }
        binding.btnGenerateMore.setOnClickListener { generateMoreSpeaking() }
        binding.btnNext.setOnClickListener { nextPrompt() }

        selectScenario(intent.getIntExtra(EXTRA_SCENARIO_INDEX, 0))
    }

    private fun renderScenarioChips() {
        binding.layoutScenarioChips.removeAllViews()
        val density = resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (8 * density).toInt()
        val marginEnd = (8 * density).toInt()

        scenarios.forEachIndexed { idx, scenario ->
            val active = idx == activeScenarioIndex
            val chip = TextView(this).apply {
                text = scenario.chipLabel
                textSize = 12.5f
                setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setTextColor(getColor(if (active) R.color.primary else R.color.text_secondary))
                setBackgroundResource(if (active) R.drawable.bg_streak_pill else R.drawable.bg_outline_button)
                setPadding(padH, padV, padH, padV)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    this.marginEnd = marginEnd
                }
                setOnClickListener {
                    if (activeScenarioIndex != idx) {
                        selectScenario(idx)
                    }
                }
            }
            binding.layoutScenarioChips.addView(chip)
        }
    }

    private fun selectScenario(index: Int) {
        activeScenarioIndex = index.coerceIn(0, scenarios.lastIndex)
        val scenario = scenarios[activeScenarioIndex]
        prompts.clear()
        prompts.addAll(scenario.items)
        scored.clear()
        scored.addAll(List(prompts.size) { false })
        userAnswers.clear()
        userAnswers.addAll(List(prompts.size) { "" })
        currentIndex = 0
        score = 0

        binding.tvScenarioBadge.text = scenario.fullTitle
        binding.tvContextHint.text = scenario.contextHint
        binding.ivScenarioPartnerPhoto.setImageResource(scenario.partnerPhotoRes)
        binding.tvPartnerRole.text = scenario.partnerRole
        renderScenarioChips()
        showPrompt()
    }

    private fun generateMoreSpeaking() {
        binding.btnGenerateMore.isEnabled = false
        binding.btnNext.isEnabled = false
        binding.layoutGeneratingMore.visibility = View.VISIBLE

        lifecycleScope.launch {
            val pool = CloudExerciseEnricher.collectUserWords(this@PracticeSpeakingActivity)
            val existing = prompts.map { it.first.lowercase() }.toSet()
            val pick = pool.filter { item -> existing.none { it.contains(item.term.lowercase()) } }
                .ifEmpty { pool.shuffled() }
                .take(5)
            val enriched = CloudExerciseEnricher.enrichWordsVia9Router(this@PracticeSpeakingActivity, pick, 5)
            if (isDestroyed || isFinishing) return@launch

            val firstNewIdx = prompts.size
            enriched.forEach { item ->
                prompts.add(item.example to "Từ trọng tâm: ${item.word} (${item.meaning})")
                scored.add(false)
                userAnswers.add("")
            }
            binding.layoutGeneratingMore.visibility = View.GONE
            binding.btnGenerateMore.isEnabled = true
            binding.btnNext.isEnabled = true

            if (enriched.isNotEmpty()) {
                val msg = if (enriched.any { it.fromCloud }) {
                    "Đã thêm ${enriched.size} câu luyện nói mới (tổng ${prompts.size} câu)"
                } else {
                    "Đã thêm ${enriched.size} câu luyện nói mới (chế độ ngoại tuyến, tổng ${prompts.size} câu)"
                }
                Toast.makeText(this@PracticeSpeakingActivity, msg, Toast.LENGTH_SHORT).show()
                val currentAnswered = scored.getOrNull(currentIndex) == true ||
                    userAnswers.getOrNull(currentIndex)?.isNotBlank() == true
                val nextIdx = com.example.laptrinhungdungdidong.utils.PracticeQueueHelper.resolveIndexAfterAppend(
                    currentIndex = currentIndex,
                    previousSize = firstNewIdx,
                    currentQuestionAnswered = currentAnswered,
                    addedCount = enriched.size
                )
                if (nextIdx != currentIndex) {
                    currentIndex = nextIdx
                    showPrompt()
                } else {
                    val pct = ((currentIndex + 1) * 100) / prompts.size
                    binding.tvCounter.text = "${currentIndex + 1} / ${prompts.size}"
                    binding.progressBar.progress = pct
                    binding.tvProgressLabel.text = "$pct%"
                    binding.btnNext.text = if (currentIndex >= prompts.lastIndex) "Xem kết quả" else "Câu tiếp theo"
                }
            }
        }
    }

    private fun showPrompt() {
        val (en, vi) = prompts[currentIndex]
        val pct = ((currentIndex + 1) * 100) / prompts.size
        binding.tvCounter.text = "${currentIndex + 1} / ${prompts.size}"
        binding.progressBar.progress = pct
        binding.tvProgressLabel.text = "$pct%"
        binding.tvSentence.text = en
        binding.tvMeaning.text = vi
        binding.tvStatus.text = "Nhấn nút bên dưới và đọc rõ câu tiếng Anh phía trên."
        binding.tvResult.visibility = View.GONE
        binding.btnNext.text = if (currentIndex >= prompts.lastIndex) "Xem kết quả" else "Câu tiếp theo"
    }

    private fun launchSpeechRecognizer() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.ENGLISH.toString())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Đọc câu: ${prompts[currentIndex].first}")
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Thiết bị không hỗ trợ nhận diện giọng nói — bạn có thể nhập thủ công.", Toast.LENGTH_LONG).show()
            showManualInputDialog()
        }
    }

    private fun showManualInputDialog() {
        val et = EditText(this).apply { hint = "Nhập lại câu bạn vừa đọc..." }
        AlertDialog.Builder(this)
            .setTitle("Kiểm tra câu thủ công")
            .setView(et)
            .setPositiveButton("Kiểm tra") { _, _ ->
                val text = et.text.toString().trim()
                if (text.isNotEmpty()) handleSpoken(text)
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun handleSpoken(spoken: String) {
        val target = prompts[currentIndex].first
        val res = SpeakingScorer.score(target, spoken)
        userAnswers[currentIndex] = spoken
        if (res.passed && !scored[currentIndex]) {
            score++
            scored[currentIndex] = true
        }
        LearningStore.recordWordReview(this, target, prompts[currentIndex].second, res.passed, 3000L)

        val ssb = SpannableStringBuilder()
        ssb.append("Bạn nói: \"$spoken\"\n")
        ssb.append("Độ khớp: ${res.scorePercent}% (${if (res.passed) "Đạt" else "Cần luyện thêm"})\n\n")
        SpeakingScorer.normalizeWords(target).forEach { w ->
            val s = ssb.length
            ssb.append("$w ")
            val color = if (res.matchedWords.contains(w)) Color.parseColor("#167956") else Color.parseColor("#B91C1C")
            ssb.setSpan(ForegroundColorSpan(color), s, ssb.length - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        binding.tvResult.text = ssb
        binding.tvResult.visibility = View.VISIBLE
        binding.tvStatus.text = if (res.passed) "Phát âm rõ ràng!" else "Hãy nghe mẫu và thử đọc lại nhé."
    }

    private fun nextPrompt() {
        if (currentIndex < prompts.lastIndex) {
            currentIndex++
            showPrompt()
        } else {
            startActivity(Intent(this, PracticeResultActivity::class.java).apply {
                putExtra(PracticeResultActivity.EXTRA_TYPE, "Luyện nói")
                putExtra(PracticeResultActivity.EXTRA_SCORE, score)
                putExtra(PracticeResultActivity.EXTRA_TOTAL, prompts.size)
                putExtra(PracticeResultActivity.EXTRA_QUESTIONS, prompts.map { it.first }.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_USER_ANS, userAnswers.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_CORRECT, prompts.map { it.first }.toTypedArray())
            })
            finish()
        }
    }

    override fun onDestroy() {
        ttsHelper.shutdown()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SCENARIO_INDEX = "extra_scenario_index"
    }
}
