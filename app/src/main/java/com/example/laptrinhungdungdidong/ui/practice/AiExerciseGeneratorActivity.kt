package com.example.laptrinhungdungdidong.ui.practice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.learning.SavedVocabItem
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivityAiExerciseGeneratorBinding
import com.example.laptrinhungdungdidong.utils.AiExerciseGenerator
import com.example.laptrinhungdungdidong.utils.EnglishDictionaryHelper
import com.example.laptrinhungdungdidong.utils.ExerciseDifficulty
import com.example.laptrinhungdungdidong.utils.ExerciseFormat
import com.example.laptrinhungdungdidong.utils.GeminiVisionScanner
import com.example.laptrinhungdungdidong.utils.GeneratedQuestion
import com.example.laptrinhungdungdidong.utils.ImageScannerHelper
import com.example.laptrinhungdungdidong.utils.ScanMode
import com.example.laptrinhungdungdidong.utils.TtsHelper
import com.google.android.material.chip.Chip
import kotlinx.coroutines.launch
import java.io.File

class AiExerciseGeneratorActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private lateinit var binding: ActivityAiExerciseGeneratorBinding
    private lateinit var ttsHelper: TtsHelper

    private val vocabPool = mutableListOf<SavedVocabItem>()
    private val selectedTerms = linkedSetOf<String>()

    private var selectedDifficulty = ExerciseDifficulty.MEDIUM
    private var selectedFormat = ExerciseFormat.MIXED
    private var selectedCount = 5

    private var cameraImageUri: Uri? = null
    private var generatedQuestions: List<GeneratedQuestion> = emptyList()
    private var runIndex = 0
    private var runScore = 0
    private var runSelectedOpt = -1
    private var runAnswered = false
    private var runShownAtMs = 0L
    private var runUserAnswers: Array<String> = emptyArray()
    private lateinit var runOptionButtons: List<Button>

    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraImageUri
        if (ok && uri != null) scanWordsFromUri(uri)
    }

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scanWordsFromUri(uri)
    }

    private val requestCameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera()
        else Toast.makeText(this, "Cần cấp quyền camera để quét từ vựng", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAiExerciseGeneratorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.generatorRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        if (savedInstanceState != null) {
            savedInstanceState.getString(STATE_CAMERA_IMAGE_URI)?.let { cameraImageUri = Uri.parse(it) }
        }

        ttsHelper = TtsHelper(this)
        runOptionButtons = listOf(binding.btnRunOpt0, binding.btnRunOpt1, binding.btnRunOpt2, binding.btnRunOpt3)

        binding.btnBack.setOnClickListener {
            if (binding.layoutRunner.visibility == View.VISIBLE) {
                binding.layoutRunner.visibility = View.GONE
                binding.layoutSetup.visibility = View.VISIBLE
            } else finish()
        }
        binding.btnAiKey.setOnClickListener { showAiKeyDialog() }

        binding.btnScanCamera.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                launchCamera()
            } else {
                requestCameraPermission.launch(Manifest.permission.CAMERA)
            }
        }
        binding.btnPickGallery.setOnClickListener { pickImageLauncher.launch("image/*") }
        binding.btnAddWord.setOnClickListener { addManualWord() }
        binding.btnToggleAll.setOnClickListener { toggleSelectAll() }

        binding.btnDiffEasy.setOnClickListener { setDifficulty(ExerciseDifficulty.EASY) }
        binding.btnDiffMedium.setOnClickListener { setDifficulty(ExerciseDifficulty.MEDIUM) }
        binding.btnDiffHard.setOnClickListener { setDifficulty(ExerciseDifficulty.HARD) }

        binding.btnFmtMixed.setOnClickListener { setFormat(ExerciseFormat.MIXED) }
        binding.btnFmtQuiz.setOnClickListener { setFormat(ExerciseFormat.QUIZ) }
        binding.btnFmtFill.setOnClickListener { setFormat(ExerciseFormat.FILL_BLANK) }
        binding.btnFmtDictation.setOnClickListener { setFormat(ExerciseFormat.DICTATION) }
        binding.btnRunPlayDict.setOnClickListener {
            generatedQuestions.getOrNull(runIndex)?.let { ttsHelper.speak(it.correctAnswer) }
        }
        binding.btnRunPlaySlowDict.setOnClickListener {
            generatedQuestions.getOrNull(runIndex)?.let { ttsHelper.speak(it.correctAnswer, slow = true) }
        }

        binding.btnCount5.setOnClickListener { setCount(5) }
        binding.btnCount8.setOnClickListener { setCount(8) }
        binding.btnCount10.setOnClickListener { setCount(10) }

        binding.btnGenerate.setOnClickListener { generateExercises() }

        binding.btnRunSpeak.setOnClickListener {
            generatedQuestions.getOrNull(runIndex)?.targetWord?.let { ttsHelper.speak(it) }
        }
        runOptionButtons.forEachIndexed { idx, btn -> btn.setOnClickListener { selectRunOption(idx) } }
        binding.btnRunCheck.setOnClickListener { checkRunAnswer() }
        binding.btnRunNext.setOnClickListener { nextRunQuestion() }

        loadInitialWords()

        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_AUTO_LAUNCH_CAMERA, false)) {
            binding.root.post { binding.btnScanCamera.performClick() }
        }
    }

    private fun loadInitialWords() {
        vocabPool.clear()
        selectedTerms.clear()

        // 1. Load words previously scanned via Camera / OCR.
        LearningStore.getScannedWords(this).forEach { item ->
            if (vocabPool.none { it.term.equals(item.term, ignoreCase = true) }) {
                vocabPool.add(item)
                selectedTerms.add(item.term.lowercase())
            }
        }
        renderWordChips()

        // 2. Also load words from the user's decks.
        lifecycleScope.launch {
            try {
                val user = SessionManager(this@AiExerciseGeneratorActivity).getUser() ?: return@launch
                val decks = ApiClient.service.getDecksByUserId(user.id).body().orEmpty()
                decks.take(3).forEach { deck ->
                    val cards = ApiClient.service.getCardsByDeckId(deck.id).body().orEmpty()
                    cards.take(10).forEach { card ->
                        if (vocabPool.none { it.term.equals(card.term, ignoreCase = true) }) {
                            vocabPool.add(SavedVocabItem(card.term, card.definition, deck.title))
                            if (selectedTerms.size < 8) selectedTerms.add(card.term.lowercase())
                        }
                    }
                }
            } catch (_: Exception) {
            }
            if (!isDestroyed && !isFinishing) renderWordChips()
        }
    }

    private fun renderWordChips() {
        binding.cgWords.removeAllViews()
        binding.tvNoWords.visibility = if (vocabPool.isEmpty()) View.VISIBLE else View.GONE
        vocabPool.forEach { item ->
            val key = item.term.lowercase()
            val chip = Chip(this).apply {
                text = if (item.definition.isNotBlank()) "${item.term} · ${item.definition.take(18)}" else item.term
                isCheckable = true
                isChecked = key in selectedTerms
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedTerms.add(key) else selectedTerms.remove(key)
                    updateSelectedCount()
                }
            }
            binding.cgWords.addView(chip)
        }
        updateSelectedCount()
    }

    private fun updateSelectedCount() {
        binding.tvSelectedCount.text = "Đã chọn ${selectedTerms.size} từ"
        binding.btnToggleAll.text = if (selectedTerms.size >= vocabPool.size && vocabPool.isNotEmpty()) "Bỏ chọn hết" else "Chọn tất cả"
    }

    private fun toggleSelectAll() {
        if (selectedTerms.size >= vocabPool.size) {
            selectedTerms.clear()
        } else {
            vocabPool.forEach { selectedTerms.add(it.term.lowercase()) }
        }
        renderWordChips()
    }

    private fun addManualWord() {
        val raw = binding.etAddWord.text.toString().trim()
        if (raw.isEmpty()) return
        val parts = raw.split(Regex("[:\\-=]"), limit = 2)
        val term = parts[0].trim()
        val manualDef = parts.getOrNull(1)?.trim().orEmpty()
        if (term.isEmpty()) return

        binding.etAddWord.setText("")
        if (manualDef.isNotEmpty()) {
            insertWord(SavedVocabItem(term, manualDef, "Tự thêm"))
        } else {
            binding.tvScanStatus.text = "Đang tra nghĩa cho \"$term\"..."
            binding.tvScanStatus.visibility = View.VISIBLE
            EnglishDictionaryHelper.lookup(term) { suggestion ->
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    binding.tvScanStatus.visibility = View.GONE
                    val def = suggestion?.definitions?.firstOrNull().orEmpty()
                    insertWord(SavedVocabItem(term, def, "Tự thêm"))
                }
            }
        }
    }

    private fun insertWord(item: SavedVocabItem) {
        vocabPool.removeAll { it.term.equals(item.term, ignoreCase = true) }
        vocabPool.add(0, item)
        selectedTerms.add(item.term.lowercase())
        LearningStore.saveScannedWords(this, listOf(item))
        renderWordChips()
    }

    private fun launchCamera() {
        val dir = File(cacheDir, "images").apply { mkdirs() }
        val file = File(dir, "gen_scan_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        cameraImageUri = uri
        takePictureLauncher.launch(uri)
    }

    private fun scanWordsFromUri(uri: Uri) {
        binding.tvScanStatus.text = "Đang phân tích ảnh với AI..."
        binding.tvScanStatus.visibility = View.VISIBLE
        binding.pbGenerating.visibility = View.VISIBLE
        binding.btnScanCamera.isEnabled = false
        binding.btnPickGallery.isEnabled = false

        lifecycleScope.launch {
            try {
                val outcome = ImageScannerHelper.scanImageDetailed(this@AiExerciseGeneratorActivity, uri, ScanMode.AUTO)
                if (outcome.candidates.isEmpty()) {
                    Toast.makeText(this@AiExerciseGeneratorActivity, "Không tìm thấy từ vựng rõ nét trong ảnh.", Toast.LENGTH_SHORT).show()
                } else {
                    val saved = outcome.candidates.map {
                        SavedVocabItem(it.term, it.definition, "Scanned")
                    }
                    LearningStore.saveScannedWords(this@AiExerciseGeneratorActivity, saved)
                    saved.reversed().forEach {
                        vocabPool.removeAll { e -> e.term.equals(it.term, ignoreCase = true) }
                        vocabPool.add(0, it)
                        selectedTerms.add(it.term.lowercase())
                    }
                    renderWordChips()
                    Toast.makeText(this@AiExerciseGeneratorActivity, "Đã thêm ${saved.size} từ quét từ ảnh (${outcome.providerLabel})", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this@AiExerciseGeneratorActivity, "Lỗi quét ảnh: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                binding.tvScanStatus.visibility = View.GONE
                binding.pbGenerating.visibility = View.GONE
                binding.btnScanCamera.isEnabled = true
                binding.btnPickGallery.isEnabled = true
            }
        }
    }

    private fun setDifficulty(diff: ExerciseDifficulty) {
        selectedDifficulty = diff
        styleSegment(binding.btnDiffEasy, diff == ExerciseDifficulty.EASY)
        styleSegment(binding.btnDiffMedium, diff == ExerciseDifficulty.MEDIUM)
        styleSegment(binding.btnDiffHard, diff == ExerciseDifficulty.HARD)
    }

    private fun setFormat(fmt: ExerciseFormat) {
        selectedFormat = fmt
        styleSegment(binding.btnFmtMixed, fmt == ExerciseFormat.MIXED)
        styleSegment(binding.btnFmtQuiz, fmt == ExerciseFormat.QUIZ)
        styleSegment(binding.btnFmtFill, fmt == ExerciseFormat.FILL_BLANK)
        styleSegment(binding.btnFmtDictation, fmt == ExerciseFormat.DICTATION)
    }

    private fun setCount(count: Int) {
        selectedCount = count
        styleSegment(binding.btnCount5, count == 5)
        styleSegment(binding.btnCount8, count == 8)
        styleSegment(binding.btnCount10, count == 10)
    }

    private fun styleSegment(btn: Button, active: Boolean) {
        if (active) {
            btn.setBackgroundResource(R.drawable.bg_burgundy_button)
            btn.setTextColor(Color.WHITE)
            btn.setTypeface(null, android.graphics.Typeface.BOLD)
        } else {
            btn.setBackgroundResource(R.drawable.bg_outline_button)
            btn.setTextColor(getColor(R.color.text_primary))
            btn.setTypeface(null, android.graphics.Typeface.NORMAL)
        }
    }

    private fun generateExercises() {
        val chosen = vocabPool.filter { it.term.lowercase() in selectedTerms }
        if (chosen.isEmpty()) {
            Toast.makeText(this, "Vui lòng chọn hoặc quét ít nhất 1 từ vựng.", Toast.LENGTH_SHORT).show()
            return
        }
        binding.btnGenerate.isEnabled = false
        binding.pbGenerating.visibility = View.VISIBLE
        binding.tvScanStatus.text = "Đang tạo $selectedCount câu (${selectedDifficulty.cefr})..."
        binding.tvScanStatus.visibility = View.VISIBLE

        lifecycleScope.launch {
            val set = AiExerciseGenerator.generate(
                this@AiExerciseGeneratorActivity,
                chosen,
                selectedDifficulty,
                selectedFormat,
                selectedCount
            )
            binding.btnGenerate.isEnabled = true
            binding.pbGenerating.visibility = View.GONE
            binding.tvScanStatus.visibility = View.GONE
            set.notice?.let { Toast.makeText(this@AiExerciseGeneratorActivity, it, Toast.LENGTH_SHORT).show() }

            if (set.questions.isEmpty()) {
                Toast.makeText(this@AiExerciseGeneratorActivity, "Không tạo được câu hỏi. Thử lại nhé.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            generatedQuestions = set.questions
            runIndex = 0
            runScore = 0
            runUserAnswers = Array(generatedQuestions.size) { "" }
            binding.tvRunDifficulty.text = set.difficulty.cefr
            binding.tvRunProvider.text = set.providerLabel
            binding.layoutSetup.visibility = View.GONE
            binding.layoutRunner.visibility = View.VISIBLE
            showRunQuestion()
        }
    }

    private fun showRunQuestion() {
        val q = generatedQuestions[runIndex]
        runSelectedOpt = -1
        runAnswered = false
        runShownAtMs = System.currentTimeMillis()

        binding.tvRunCounter.text = "Câu ${runIndex + 1} / ${generatedQuestions.size}"
        binding.pbRunProgress.progress = ((runIndex + 1) * 100) / generatedQuestions.size
        binding.tvRunFormat.text = when (q.format) {
            "FILL_BLANK" -> "ĐIỀN TỪ VÀO NGỮ CẢNH"
            "DICTATION" -> "NGHE CHÉP CHÍNH TẢ"
            else -> "TRẮC NGHIỆM"
        }
        binding.tvRunFeedback.visibility = View.GONE
        binding.btnRunCheck.visibility = View.VISIBLE
        binding.btnRunNext.visibility = View.GONE
        binding.btnRunNext.text = if (runIndex >= generatedQuestions.lastIndex) "Xem kết quả" else "Câu tiếp theo"

        if (q.format == "DICTATION") {
            binding.tvRunQuestion.text = "Nhấn Nghe và chép lại chính xác nội dung tiếng Anh."
            binding.btnRunSpeak.visibility = View.GONE
            runOptionButtons.forEach { it.visibility = View.GONE }
            binding.layoutRunDictation.visibility = View.VISIBLE
            binding.etRunDictation.setText("")
            binding.etRunDictation.isEnabled = true
            ttsHelper.speak(q.correctAnswer)
        } else {
            binding.tvRunQuestion.text = q.prompt
            binding.btnRunSpeak.visibility = View.VISIBLE
            binding.layoutRunDictation.visibility = View.GONE
            val letters = listOf("A", "B", "C", "D")
            runOptionButtons.forEachIndexed { idx, btn ->
                val opt = q.options.getOrNull(idx)
                if (opt == null) {
                    btn.visibility = View.GONE
                } else {
                    btn.visibility = View.VISIBLE
                    btn.text = "${letters[idx]}. $opt"
                    btn.setBackgroundResource(R.drawable.bg_outline_button)
                    btn.setTextColor(getColor(R.color.text_primary))
                    btn.isEnabled = true
                }
            }
        }
    }

    private fun selectRunOption(idx: Int) {
        if (runAnswered) return
        runSelectedOpt = idx
        runOptionButtons.forEachIndexed { j, btn ->
            if (j == idx) {
                btn.setBackgroundResource(R.drawable.bg_burgundy_button)
                btn.setTextColor(Color.WHITE)
            } else {
                btn.setBackgroundResource(R.drawable.bg_outline_button)
                btn.setTextColor(getColor(R.color.text_primary))
            }
        }
    }

    private fun checkRunAnswer() {
        if (runAnswered) return
        val q = generatedQuestions[runIndex]
        val elapsed = (System.currentTimeMillis() - runShownAtMs).coerceAtLeast(300L)

        if (q.format == "DICTATION") {
            val typed = binding.etRunDictation.text.toString().trim()
            if (typed.isEmpty()) {
                Toast.makeText(this, "Hãy nhập nội dung bạn nghe được.", Toast.LENGTH_SHORT).show()
                return
            }
            val res = com.example.laptrinhungdungdidong.utils.SpeakingScorer.score(q.correctAnswer, typed)
            runAnswered = true
            runUserAnswers[runIndex] = typed
            binding.etRunDictation.isEnabled = false
            if (res.passed) runScore++
            LearningStore.recordWordReview(this, q.targetWord, q.explanationVi, res.passed, elapsed)
            binding.tvRunFeedback.text = if (res.passed) {
                "Chính xác (${res.scorePercent}%).\nĐáp án: ${q.correctAnswer}\n${q.explanationVi}"
            } else {
                "Khớp ${res.scorePercent}%.\nĐáp án: ${q.correctAnswer}\n${q.explanationVi}"
            }
            binding.tvRunFeedback.setTextColor(Color.parseColor(if (res.passed) "#167956" else "#B91C1C"))
            binding.tvRunFeedback.visibility = View.VISIBLE
            binding.btnRunCheck.visibility = View.GONE
            binding.btnRunNext.visibility = View.VISIBLE
            return
        }

        if (runSelectedOpt < 0) {
            Toast.makeText(this, "Hãy chọn một đáp án.", Toast.LENGTH_SHORT).show()
            return
        }
        val chosen = q.options.getOrNull(runSelectedOpt).orEmpty()
        val ok = chosen.equals(q.correctAnswer, ignoreCase = true)
        runAnswered = true
        runUserAnswers[runIndex] = chosen
        if (ok) runScore++

        LearningStore.recordWordReview(this, q.targetWord, q.explanationVi, ok, elapsed)

        runOptionButtons.forEachIndexed { idx, btn ->
            btn.isEnabled = false
            val opt = q.options.getOrNull(idx).orEmpty()
            when {
                opt.equals(q.correctAnswer, ignoreCase = true) -> {
                    btn.setBackgroundColor(Color.parseColor("#E8F4EE"))
                    btn.setTextColor(Color.parseColor("#167956"))
                }
                idx == runSelectedOpt -> {
                    btn.setBackgroundColor(Color.parseColor("#FEF2F2"))
                    btn.setTextColor(Color.parseColor("#B91C1C"))
                }
            }
        }
        binding.tvRunFeedback.text = if (ok) {
            "Chính xác. ${q.explanationVi}"
        } else {
            "Chưa đúng. Đáp án: ${q.correctAnswer}\n${q.explanationVi}"
        }
        binding.tvRunFeedback.setTextColor(Color.parseColor(if (ok) "#167956" else "#B91C1C"))
        binding.tvRunFeedback.visibility = View.VISIBLE
        binding.btnRunCheck.visibility = View.GONE
        binding.btnRunNext.visibility = View.VISIBLE
    }

    private fun nextRunQuestion() {
        if (runIndex < generatedQuestions.lastIndex) {
            runIndex++
            showRunQuestion()
        } else {
            startActivity(Intent(this, PracticeResultActivity::class.java).apply {
                putExtra(PracticeResultActivity.EXTRA_TYPE, "Bài tập (${selectedDifficulty.cefr})")
                putExtra(PracticeResultActivity.EXTRA_SCORE, runScore)
                putExtra(PracticeResultActivity.EXTRA_TOTAL, generatedQuestions.size)
                putExtra(PracticeResultActivity.EXTRA_QUESTIONS, generatedQuestions.map { it.prompt }.toTypedArray())
                putExtra(PracticeResultActivity.EXTRA_USER_ANS, runUserAnswers)
                putExtra(PracticeResultActivity.EXTRA_CORRECT, generatedQuestions.map { it.correctAnswer }.toTypedArray())
            })
            finish()
        }
    }

    private fun showAiKeyDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, 0)
        }
        val etKey = EditText(this).apply {
            hint = "API Key (OpenRouter / Gemini / 9router)"
            setText(GeminiVisionScanner.getApiKey(this@AiExerciseGeneratorActivity))
        }
        val etUrl = EditText(this).apply {
            hint = "Base URL (vd: https://9router.onprem.site/v1)"
            setText(GeminiVisionScanner.getCustomBaseUrl(this@AiExerciseGeneratorActivity).ifBlank { "https://9router.onprem.site/v1" })
        }
        val etModel = EditText(this).apply {
            hint = "Model (vd: cx/gpt-5.6-sol)"
            setText(GeminiVisionScanner.getCustomModel(this@AiExerciseGeneratorActivity).ifBlank { "cx/gpt-5.6-sol" })
        }
        box.addView(etKey)
        box.addView(etUrl)
        box.addView(etModel)

        AlertDialog.Builder(this)
            .setTitle("Cấu hình AI tạo bài tập")
            .setMessage("Để trống cả 3 ô để dùng bộ tạo bài tập offline theo độ khó.")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                GeminiVisionScanner.saveConfig(this, etKey.text.toString(), etUrl.text.toString(), etModel.text.toString())
                Toast.makeText(this, "Đã lưu cấu hình AI", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        cameraImageUri?.let { outState.putString(STATE_CAMERA_IMAGE_URI, it.toString()) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        ttsHelper.shutdown()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_AUTO_LAUNCH_CAMERA = "extra_auto_launch_camera"
        private const val STATE_CAMERA_IMAGE_URI = "state_camera_image_uri"
    }
}
