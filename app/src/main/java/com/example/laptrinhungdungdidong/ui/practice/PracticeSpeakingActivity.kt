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
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.databinding.ActivityPracticeSpeakingBinding
import com.example.laptrinhungdungdidong.utils.CloudExerciseEnricher
import com.example.laptrinhungdungdidong.utils.SpeakingScorer
import com.example.laptrinhungdungdidong.utils.TtsHelper
import kotlinx.coroutines.launch
import java.util.Locale

class PracticeSpeakingActivity : AppCompatActivity() {

    private val prompts = mutableListOf(
        "I practice speaking English every day." to "Tôi luyện nói tiếng Anh mỗi ngày.",
        "Could you speak a little more slowly?" to "Bạn có thể nói chậm hơn một chút không?",
        "Reading books helps me expand my vocabulary." to "Đọc sách giúp tôi mở rộng vốn từ vựng.",
        "I have a reservation for two tonight." to "Tôi có đặt bàn cho hai người tối nay.",
        "Consistent effort leads to great success." to "Nỗ lực bền bỉ dẫn đến thành công lớn."
    )

    private lateinit var binding: ActivityPracticeSpeakingBinding
    private lateinit var ttsHelper: TtsHelper
    private var currentIndex = 0
    private var score = 0
    private val scored = MutableList(prompts.size) { false }
    private val userAnswers = MutableList(prompts.size) { "" }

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
        binding.btnSpeakSample.setOnClickListener { ttsHelper.speak(prompts[currentIndex].first) }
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
                Toast.makeText(this@PracticeSpeakingActivity, "Đã tạo thêm ${enriched.size} câu luyện nói mới!", Toast.LENGTH_SHORT).show()
                currentIndex = firstNewIdx
                showPrompt()
            }
        }
    }

    private fun showPrompt() {
        val (en, vi) = prompts[currentIndex]
        binding.tvCounter.text = "${currentIndex + 1} / ${prompts.size}"
        binding.progressBar.progress = ((currentIndex + 1) * 100) / prompts.size
        binding.tvSentence.text = en
        binding.tvMeaning.text = vi
        binding.tvStatus.text = "Nhấn nút micro và đọc rõ câu phía trên."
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
        binding.tvStatus.text = if (res.passed) "Phát âm tốt!" else "Hãy nghe mẫu và thử đọc lại."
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
}
