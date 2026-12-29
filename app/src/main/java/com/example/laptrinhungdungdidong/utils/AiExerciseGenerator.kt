package com.example.laptrinhungdungdidong.utils

import android.content.Context
import com.example.laptrinhungdungdidong.data.learning.SavedVocabItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class ExerciseDifficulty(val labelVi: String, val cefr: String) {
    EASY("Dễ", "A1–A2"),
    MEDIUM("Trung bình", "B1–B2"),
    HARD("Khó", "C1–C2")
}

enum class ExerciseFormat(val labelVi: String) {
    MIXED("Hỗn hợp"),
    QUIZ("Trắc nghiệm"),
    FILL_BLANK("Điền từ"),
    DICTATION("Nghe chép")
}

data class GeneratedQuestion(
    val format: String,
    val prompt: String,
    val options: List<String>,
    val correctAnswer: String,
    val targetWord: String,
    val explanationVi: String
)

data class GeneratedExerciseSet(
    val difficulty: ExerciseDifficulty,
    val questions: List<GeneratedQuestion>,
    val providerLabel: String,
    val notice: String? = null
)

object AiExerciseGenerator {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .build()
    }

    private val DISTRACTOR_MEANINGS = listOf(
        "sự kiên nhẫn", "lịch trình", "hội nghị", "tài liệu", "chính sách",
        "thách thức", "giải pháp", "kết quả", "sáng kiến", "chất lượng",
        "hiệu quả", "kinh nghiệm", "mục tiêu", "chiến lược", "thói quen"
    )

    private val DISTRACTOR_WORDS_EASY = listOf("happy", "simple", "friend", "travel", "listen", "study", "office", "market")
    private val DISTRACTOR_WORDS_MEDIUM = listOf("collaborate", "deadline", "feedback", "improve", "schedule", "summary", "confident", "flexible")
    private val DISTRACTOR_WORDS_HARD = listOf("articulate", "resilient", "mitigate", "paradigm", "concise", "pragmatic", "ambiguous", "coherent")

    suspend fun generate(
        context: Context,
        words: List<SavedVocabItem>,
        difficulty: ExerciseDifficulty,
        format: ExerciseFormat,
        count: Int
    ): GeneratedExerciseSet = withContext(Dispatchers.IO) {
        val cleanWords = words.filter { it.term.isNotBlank() }.distinctBy { it.term.lowercase() }
        val targetCount = count.coerceIn(3, 12)
        if (cleanWords.isEmpty()) {
            return@withContext GeneratedExerciseSet(
                difficulty, emptyList(), "EngBetter", "Vui lòng chọn hoặc thêm ít nhất 1 từ vựng."
            )
        }

        // Priority 1: Use live 9router via AWS Lambda (`POST /flashcards/enrich`) for authentic contextual sentences.
        val canUseAws = !com.example.laptrinhungdungdidong.data.session.SessionManager(context).isDemoMode() &&
            com.example.laptrinhungdungdidong.data.aws.SessionStore.isSignedIn(context)
        if (canUseAws) {
            try {
                val enriched = CloudExerciseEnricher.enrichWordsVia9Router(context, cleanWords, targetCount)
                if (enriched.any { it.fromCloud }) {
                    val cloudQuestions = buildQuestionsFromEnriched(enriched, difficulty, format, targetCount)
                    if (cloudQuestions.isNotEmpty()) {
                        return@withContext GeneratedExerciseSet(difficulty, cloudQuestions, "EngBetter")
                    }
                }
            } catch (_: Exception) {
            }
        }

        val apiKey = GeminiVisionScanner.getApiKey(context)
        val customUrl = GeminiVisionScanner.getCustomBaseUrl(context)
        val customModel = GeminiVisionScanner.getCustomModel(context)
        var notice: String? = null

        if (apiKey.isNotBlank() || customUrl.isNotBlank()) {
            try {
                val aiSet = callCloudGenerator(cleanWords, difficulty, format, targetCount, apiKey, customUrl, customModel)
                if (aiSet != null && aiSet.questions.isNotEmpty()) return@withContext aiSet
            } catch (e: Exception) {
                notice = "AI Cloud không phản hồi (${e.message}), đang tạo bài tập bằng bộ sinh thông minh offline."
            }
        }

        generateOffline(cleanWords, difficulty, format, targetCount).copy(notice = notice)
    }

    fun generateOffline(
        words: List<SavedVocabItem>,
        difficulty: ExerciseDifficulty,
        format: ExerciseFormat,
        count: Int
    ): GeneratedExerciseSet {
        val cleanWords = words.filter { it.term.isNotBlank() }.distinctBy { it.term.lowercase() }
        val targetCount = count.coerceIn(1, 12)
        if (cleanWords.isEmpty()) {
            return GeneratedExerciseSet(difficulty, emptyList(), "Chế độ trên thiết bị")
        }

        val allDefs = cleanWords.map { it.definition }.filter { it.isNotBlank() }.distinct()
        val allTerms = cleanWords.map { it.term }.distinct()
        val levelWords = when (difficulty) {
            ExerciseDifficulty.EASY -> DISTRACTOR_WORDS_EASY
            ExerciseDifficulty.MEDIUM -> DISTRACTOR_WORDS_MEDIUM
            ExerciseDifficulty.HARD -> DISTRACTOR_WORDS_HARD
        }

        val generated = mutableListOf<GeneratedQuestion>()
        for (i in 0 until targetCount) {
            val item = cleanWords[i % cleanWords.size]
            val meaning = item.definition.ifBlank { "từ vựng mục tiêu (${item.term})" }
            val useFillBlank = when (format) {
                ExerciseFormat.FILL_BLANK -> true
                ExerciseFormat.QUIZ, ExerciseFormat.DICTATION -> false
                ExerciseFormat.MIXED -> i % 3 == 1
            }
            val useDictation = when (format) {
                ExerciseFormat.DICTATION -> true
                ExerciseFormat.MIXED -> i % 3 == 2
                else -> false
            }

            if (useDictation) {
                val sentence = buildDictationSentence(item.term, difficulty)
                generated.add(
                    GeneratedQuestion(
                        format = "DICTATION",
                        prompt = sentence,
                        options = emptyList(),
                        correctAnswer = sentence,
                        targetWord = item.term,
                        explanationVi = "\"${item.term}\" có nghĩa là: $meaning."
                    )
                )
            } else if (useFillBlank) {
                val prompt = buildContextSentence(item.term, meaning, difficulty)
                val distractors = (allTerms.filterNot { it.equals(item.term, ignoreCase = true) } + levelWords)
                    .filterNot { it.equals(item.term, ignoreCase = true) }
                    .distinct()
                    .take(3)
                val options = (distractors + item.term).distinct().take(4).shuffled()
                generated.add(
                    GeneratedQuestion(
                        format = "FILL_BLANK",
                        prompt = prompt,
                        options = options,
                        correctAnswer = item.term,
                        targetWord = item.term,
                        explanationVi = "Từ đúng là \"${item.term}\" ($meaning), phù hợp ngữ cảnh trình độ ${difficulty.cefr}."
                    )
                )
            } else {
                val prompt = when (difficulty) {
                    ExerciseDifficulty.EASY -> "Nghĩa tiếng Việt của từ \"${item.term}\" là gì?"
                    ExerciseDifficulty.MEDIUM -> "Trong giao tiếp công việc/học tập, từ \"${item.term}\" có nghĩa gần nhất là:"
                    ExerciseDifficulty.HARD -> "Chọn cách hiểu chính xác nhất của thuật ngữ \"${item.term}\" (mức ${difficulty.cefr}):"
                }
                val distractors = (allDefs.filterNot { it.equals(meaning, ignoreCase = true) } + DISTRACTOR_MEANINGS)
                    .filterNot { it.equals(meaning, ignoreCase = true) }
                    .distinct()
                    .take(3)
                val options = (distractors + meaning).distinct().take(4).shuffled()
                generated.add(
                    GeneratedQuestion(
                        format = "QUIZ",
                        prompt = prompt,
                        options = options,
                        correctAnswer = meaning,
                        targetWord = item.term,
                        explanationVi = "\"${item.term}\" có nghĩa là: $meaning."
                    )
                )
            }
        }
        return GeneratedExerciseSet(difficulty, generated, "Chế độ trên thiết bị")
    }

    private fun buildDictationSentence(term: String, difficulty: ExerciseDifficulty): String =
        when (difficulty) {
            ExerciseDifficulty.EASY -> term
            ExerciseDifficulty.MEDIUM -> "We often practice $term in class every day."
            ExerciseDifficulty.HARD -> "Applying $term effectively improves academic communication."
        }

    private fun buildQuestionsFromEnriched(
        enriched: List<EnrichedVocab>,
        difficulty: ExerciseDifficulty,
        format: ExerciseFormat,
        count: Int
    ): List<GeneratedQuestion> {
        val allDefs = (enriched.map { it.meaning } + DISTRACTOR_MEANINGS).distinct()
        val allWords = (enriched.map { it.word } + DISTRACTOR_WORDS_MEDIUM).distinct()
        val out = mutableListOf<GeneratedQuestion>()
        for (i in 0 until count) {
            val item = enriched[i % enriched.size]
            val qFmt = when (format) {
                ExerciseFormat.QUIZ -> "QUIZ"
                ExerciseFormat.FILL_BLANK -> "FILL_BLANK"
                ExerciseFormat.DICTATION -> "DICTATION"
                ExerciseFormat.MIXED -> listOf("QUIZ", "FILL_BLANK", "DICTATION")[i % 3]
            }
            when (qFmt) {
                "DICTATION" -> {
                    val sentence = if (difficulty == ExerciseDifficulty.EASY) item.word else item.example
                    out.add(
                        GeneratedQuestion(
                            format = "DICTATION",
                            prompt = sentence,
                            options = emptyList(),
                            correctAnswer = sentence,
                            targetWord = item.word,
                            explanationVi = "${item.word} (${item.wordType}): ${item.meaning}"
                        )
                    )
                }
                "FILL_BLANK" -> {
                    val re = Regex("\\b" + Regex.escape(item.word) + "\\b", RegexOption.IGNORE_CASE)
                    val blanked = if (re.containsMatchIn(item.example)) re.replace(item.example, "_____")
                    else buildContextSentence(item.word, item.meaning, difficulty)
                    val distractors = allWords.filterNot { it.equals(item.word, ignoreCase = true) }.shuffled().take(3)
                    out.add(
                        GeneratedQuestion(
                            format = "FILL_BLANK",
                            prompt = blanked,
                            options = (distractors + item.word).shuffled(),
                            correctAnswer = item.word,
                            targetWord = item.word,
                            explanationVi = "Đáp án đúng: \"${item.word}\" — ${item.meaning}."
                        )
                    )
                }
                else -> {
                    val distractors = allDefs.filterNot { it.equals(item.meaning, ignoreCase = true) }.shuffled().take(3)
                    out.add(
                        GeneratedQuestion(
                            format = "QUIZ",
                            prompt = "Trong câu \"${item.example}\", từ \"${item.word}\" có nghĩa là gì?",
                            options = (distractors + item.meaning).shuffled(),
                            correctAnswer = item.meaning,
                            targetWord = item.word,
                            explanationVi = "${item.word} (${item.wordType}): ${item.meaning}."
                        )
                    )
                }
            }
        }
        return out
    }

    private fun buildContextSentence(term: String, meaning: String, difficulty: ExerciseDifficulty): String =
        when (difficulty) {
            ExerciseDifficulty.EASY -> "Choose the word meaning \"$meaning\": I often practice _____ every day."
            ExerciseDifficulty.MEDIUM -> "During our team project, we need to focus on _____ ($meaning) to finish on time."
            ExerciseDifficulty.HARD -> "To communicate persuasively in an academic report, applying the concept of _____ ($meaning) is essential."
        }

    private fun callCloudGenerator(
        words: List<SavedVocabItem>,
        difficulty: ExerciseDifficulty,
        format: ExerciseFormat,
        count: Int,
        apiKey: String,
        customUrl: String,
        customModel: String
    ): GeneratedExerciseSet? {
        val vocabList = words.take(20).joinToString("\n") { "- ${it.term}: ${it.definition}" }
        val instruction = """
            You are an expert English curriculum designer for Vietnamese university students.
            Create exactly $count English exercises at CEFR level ${difficulty.cefr} (${difficulty.labelVi}).
            Format preference: ${format.name} (QUIZ = meaning/usage multiple choice, FILL_BLANK = contextual sentence with ____, MIXED = alternate both).
            MUST prioritize these user vocabulary words:
            $vocabList

            Return ONLY a valid JSON array. Each item must have:
            {
              "format": "QUIZ" or "FILL_BLANK",
              "prompt": "question text",
              "options": ["opt1", "opt2", "opt3", "opt4"],
              "correctAnswer": "exact string matching one option",
              "targetWord": "English word from list",
              "explanationVi": "concise Vietnamese explanation"
            }
        """.trimIndent()

        val raw = when {
            customUrl.isNotBlank() -> {
                val endpoint = if (customUrl.endsWith("/chat/completions")) customUrl
                else customUrl.trimEnd('/') + "/chat/completions"
                callOpenAiCompatible(endpoint, apiKey, customModel.ifBlank { "gpt-4o-mini" }, instruction)
            }
            apiKey.startsWith("sk-or-", ignoreCase = true) ->
                callOpenAiCompatible("https://openrouter.ai/api/v1/chat/completions", apiKey, customModel.ifBlank { "openrouter/free" }, instruction)
            apiKey.startsWith("AIza") ->
                callGemini(apiKey, customModel.ifBlank { "gemini-2.5-flash" }, instruction)
            else ->
                callOpenAiCompatible("https://api.openai.com/v1/chat/completions", apiKey, customModel.ifBlank { "gpt-4o-mini" }, instruction)
        }

        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return null
        val arr = JSONArray(raw.substring(start, end + 1))
        val parsed = mutableListOf<GeneratedQuestion>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val prompt = o.optString("prompt", "").trim()
            val correct = o.optString("correctAnswer", "").trim()
            val optsArr = o.optJSONArray("options") ?: continue
            val opts = (0 until optsArr.length()).map { optsArr.optString(it, "").trim() }.filter { it.isNotEmpty() }.distinct()
            if (prompt.isEmpty() || correct.isEmpty() || opts.size < 2 || !opts.contains(correct)) continue
            parsed.add(
                GeneratedQuestion(
                    format = o.optString("format", "QUIZ"),
                    prompt = prompt,
                    options = opts.take(4),
                    correctAnswer = correct,
                    targetWord = o.optString("targetWord", correct),
                    explanationVi = o.optString("explanationVi", "")
                )
            )
        }
        if (parsed.isEmpty()) return null
        return GeneratedExerciseSet(difficulty, parsed, "AI Cloud")
    }

    private fun callOpenAiCompatible(endpoint: String, apiKey: String, model: String, prompt: String): String {
        val payload = JSONObject()
            .put("model", model)
            .put("temperature", 0.4)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val req = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .apply { if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey") }
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        }
    }

    private fun callGemini(apiKey: String, model: String, prompt: String): String {
        val payload = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
        )
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return JSONObject(body).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        }
    }
}
