package com.example.laptrinhungdungdidong.utils

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.learning.ErrorDetail
import com.example.laptrinhungdungdidong.data.session.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class WritingEvaluationResult(
    val score: Int,
    val originalText: String,
    val correctedText: String,
    val grammarDetails: List<ErrorDetail>,
    val spellingDetails: List<ErrorDetail>,
    val overallFeedbackVi: String,
    val providerLabel: String,
    val notice: String? = null
)

object AiWritingEvaluator {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val SPELLING_FIXES = listOf(
        Triple("teh", "the", "Lỗi gõ nhầm thứ tự chữ cái."),
        Triple("recieve", "receive", "Quy tắc chính tả tiếng Anh: 'i' trước 'e' trừ sau 'c'."),
        Triple("becuase", "because", "Sai thứ tự chữ cái trong từ 'because'."),
        Triple("beacuse", "because", "Sai thứ tự chữ cái trong từ 'because'."),
        Triple("beautifull", "beautiful", "Từ 'beautiful' chỉ có một chữ 'l' ở cuối."),
        Triple("freind", "friend", "Sai thứ tự 'ei' → 'ie' trong từ 'friend'."),
        Triple("studing", "studying", "Giữ chữ 'y' khi thêm '-ing': 'study' → 'studying'."),
        Triple("definately", "definitely", "Viết đúng là 'definitely' (gốc từ 'definite')."),
        Triple("occured", "occurred", "Gấp đôi phụ âm 'r' trước '-ed'."),
        Triple("untill", "until", "Từ 'until' chỉ có một chữ 'l'."),
        Triple("tommorow", "tomorrow", "Chỉ có một chữ 'm' và hai chữ 'r'."),
        Triple("tomorow", "tomorrow", "Từ 'tomorrow' có hai chữ 'r'."),
        Triple("grammer", "grammar", "Đuôi đúng là '-ar', không phải '-er'."),
        Triple("vocaulary", "vocabulary", "Thiếu chữ 'b' trong 'vocabulary'."),
        Triple("vocabullary", "vocabulary", "Chỉ có một chữ 'l' trong 'vocabulary'."),
        Triple("pronounciation", "pronunciation", "Không có chữ 'o' ở giữa: 'pronunciation'."),
        Triple("langauge", "language", "Sai thứ tự 'au' → 'ua' trong 'language'."),
        Triple("importent", "important", "Đuôi đúng là '-ant', không phải '-ent'."),
        Triple("diffrent", "different", "Thiếu chữ 'e' sau 'ff'."),
        Triple("intresting", "interesting", "Thiếu chữ 'e' sau 't'."),
        Triple("alway", "always", "Trạng từ 'always' luôn có chữ 's' ở cuối."),
        Triple("everday", "everyday", "Viết đúng là 'every day' (mỗi ngày) hoặc 'everyday' (tính từ)."),
        Triple("english", "English", "Tên ngôn ngữ 'English' luôn viết hoa chữ cái đầu."),
        Triple("hotell", "hotel", "Từ 'hotel' chỉ có một chữ 'l' ở cuối."),
        Triple("travell", "travel", "Từ 'travel' chỉ có một chữ 'l' ở cuối."),
        Triple("freinds", "friends", "Sai thứ tự 'ei' → 'ie' trong từ 'friend'."),
        Triple("resturant", "restaurant", "Viết đúng là 'restaurant'."),
        Triple("thier", "their", "Viết đúng là 'their' (của họ)."),
        Triple("wierd", "weird", "Viết đúng là 'weird'."),
        Triple("seperate", "separate", "Viết đúng là 'separate' (có 'para' ở giữa)."),
        Triple("adress", "address", "Từ 'address' có hai chữ 'd' và hai chữ 's'."),
        Triple("begining", "beginning", "Gấp đôi phụ âm 'n' trước '-ing'."),
        Triple("enviroment", "environment", "Thiếu chữ 'n' trước 'm': 'environment'."),
        Triple("goverment", "government", "Thiếu chữ 'n' trước 'm': 'government'."),
        Triple("comunicate", "communicate", "Từ 'communicate' có hai chữ 'm'."),
        Triple("excersise", "exercise", "Viết đúng là 'exercise'."),
        Triple("accomodation", "accommodation", "Từ 'accommodation' có hai chữ 'c' và hai chữ 'm'."),
        Triple("necesary", "necessary", "Từ 'necessary' có một chữ 'c' và hai chữ 's'."),
        Triple("sucess", "success", "Từ 'success' có hai chữ 'c' và hai chữ 's'."),
        Triple("experiance", "experience", "Đuôi đúng là '-ence'."),
        Triple("knowlege", "knowledge", "Thiếu chữ 'd' trong 'knowledge'."),
        Triple("libary", "library", "Viết đúng là 'library'."),
        Triple("oppurtunity", "opportunity", "Viết đúng là 'opportunity'."),
        Triple("wich", "which", "Viết đúng là 'which'."),
        Triple("truely", "truly", "Viết đúng là 'truly' (bỏ chữ 'e').")
    )

    private data class GrammarRule(
        val regex: Regex,
        val replacement: String,
        val explanationVi: String
    )

    private val GRAMMAR_RULES = listOf(
        GrammarRule(
            Regex("\\bI\\s+goes\\b"),
            "I go",
            "Chủ ngữ 'I' dùng động từ nguyên mẫu 'go', không thêm '-es'."
        ),
        GrammarRule(
            Regex("\\bI\\s+is\\b"),
            "I am",
            "Chủ ngữ 'I' luôn đi với động từ to be 'am'."
        ),
        GrammarRule(
            Regex("\\bI\\s+are\\b"),
            "I am",
            "Chủ ngữ 'I' đi với 'am', không dùng 'are'."
        ),
        GrammarRule(
            Regex("\\b(He|She|It|he|she|it)\\s+go\\b"),
            "$1 goes",
            "Ngôi thứ 3 số ít (he/she/it) ở thì hiện tại đơn phải chia 'goes'."
        ),
        GrammarRule(
            Regex("\\b(He|She|It|he|she|it)\\s+have\\b"),
            "$1 has",
            "Ngôi thứ 3 số ít (he/she/it) dùng 'has', không dùng 'have'."
        ),
        GrammarRule(
            Regex("\\b(He|She|It|he|she|it)\\s+do\\b"),
            "$1 does",
            "Ngôi thứ 3 số ít (he/she/it) dùng 'does', không dùng 'do'."
        ),
        GrammarRule(
            Regex("\\b(He|She|It|he|she|it)\\s+don't\\b"),
            "$1 doesn't",
            "Ngôi thứ 3 số ít phủ định dùng 'doesn't', không dùng 'don't'."
        ),
        GrammarRule(
            Regex("\\b(He|She|It|he|she|it)\\s+(play|like|want|need|study|work|live)\\b"),
            "$1 $2s",
            "Ngôi thứ 3 số ít ở hiện tại đơn cần thêm '-s/-es' vào động từ."
        ),
        GrammarRule(
            Regex("\\b(He|She|It|he|she|it)\\s+are\\b"),
            "$1 is",
            "Chủ ngữ số ít (he/she/it) đi với 'is', không dùng 'are'."
        ),
        GrammarRule(
            Regex("\\b(He|She|It|he|she|it)\\s+were\\b"),
            "$1 was",
            "Trong câu trần thuật quá khứ đơn, he/she/it đi với 'was'."
        ),
        GrammarRule(
            Regex("\\b(They|We|You|they|we|you)\\s+is\\b"),
            "$1 are",
            "Chủ ngữ số nhiều (they/we/you) đi với 'are', không dùng 'is'."
        ),
        GrammarRule(
            Regex("\\b(They|We|You|they|we|you)\\s+was\\b"),
            "$1 were",
            "Chủ ngữ số nhiều (they/we/you) ở quá khứ đi với 'were'."
        ),
        GrammarRule(
            Regex("\\b(They|We|You|they|we|you)\\s+has\\b"),
            "$1 have",
            "Chủ ngữ số nhiều (they/we/you) đi với 'have', không dùng 'has'."
        ),
        GrammarRule(
            Regex("\\b(doesn't|didn't|don't)\\s+goes\\b", RegexOption.IGNORE_CASE),
            "$1 go",
            "Sau trợ động từ do/does/didn't phải dùng động từ nguyên mẫu 'go'."
        ),
        GrammarRule(
            Regex("\\b(doesn't|didn't|don't)\\s+went\\b", RegexOption.IGNORE_CASE),
            "$1 go",
            "Sau trợ động từ didn't/don't phải đưa động từ về nguyên mẫu 'go'."
        ),
        GrammarRule(
            Regex("\\b(doesn't|didn't|don't)\\s+has\\b", RegexOption.IGNORE_CASE),
            "$1 have",
            "Sau trợ động từ phải dùng động từ nguyên mẫu 'have'."
        ),
        GrammarRule(
            Regex("\\b(a)\\s+(apple|orange|umbrella|egg|hour|idea|example|interesting|important|honest|english)\\b", RegexOption.IGNORE_CASE),
            "an $2",
            "Dùng mạo từ 'an' trước từ bắt đầu bằng âm nguyên âm."
        ),
        GrammarRule(
            Regex("\\b(an)\\s+(book|car|dog|cat|student|teacher|house|friend|trip|day|university|job)\\b", RegexOption.IGNORE_CASE),
            "a $2",
            "Dùng mạo từ 'a' trước từ bắt đầu bằng âm phụ âm."
        ),
        GrammarRule(
            Regex("\\b(yesterday|last night|last week|last year|last month)\\s+(I|we|they|he|she)\\s+go\\b", RegexOption.IGNORE_CASE),
            "$1 $2 went",
            "Có dấu hiệu quá khứ (yesterday/last...) nên dùng V2 'went'."
        ),
        GrammarRule(
            Regex("\\b(I|we|they|he|she)\\s+go\\s+to\\s+(.+?)\\s+yesterday\\b", RegexOption.IGNORE_CASE),
            "$1 went to $2 yesterday",
            "Có từ 'yesterday' nên động từ phải chia quá khứ đơn 'went'."
        ),
        GrammarRule(
            Regex("\\b(I|we|they|he|she)\\s+buy\\s+(.+?)\\s+yesterday\\b", RegexOption.IGNORE_CASE),
            "$1 bought $2 yesterday",
            "Có từ 'yesterday' nên động từ 'buy' chia quá khứ đơn 'bought'."
        ),
        GrammarRule(
            Regex("\\b(I|we|they|he|she)\\s+eat\\s+(.+?)\\s+yesterday\\b", RegexOption.IGNORE_CASE),
            "$1 ate $2 yesterday",
            "Có từ 'yesterday' nên động từ 'eat' chia quá khứ đơn 'ate'."
        ),
        GrammarRule(
            Regex("\\b(I|we|they|he|she)\\s+see\\s+(.+?)\\s+yesterday\\b", RegexOption.IGNORE_CASE),
            "$1 saw $2 yesterday",
            "Có từ 'yesterday' nên động từ 'see' chia quá khứ đơn 'saw'."
        ),
        GrammarRule(
            Regex("\\bi\\b"),
            "I",
            "Đại từ nhân xưng 'I' (tôi) luôn phải viết hoa trong tiếng Anh."
        )
    )

    private val PAST_MARKER = Regex(
        "\\b(yesterday|last\\s+(night|week|weekend|month|year|summer|monday|tuesday|wednesday|thursday|friday|saturday|sunday)|\\d+\\s+(days?|weeks?|months?|years?)\\s+ago|ago|in\\s+(19|20)\\d\\d)\\b",
        RegexOption.IGNORE_CASE
    )

    private val WRONG_PAST = mapOf(
        "buyed" to "bought", "drinked" to "drank", "goed" to "went", "eated" to "ate",
        "taked" to "took", "maked" to "made", "comed" to "came", "getted" to "got",
        "gived" to "gave", "writed" to "wrote", "meeted" to "met", "spended" to "spent",
        "haved" to "had", "runned" to "ran", "swimmed" to "swam", "thinked" to "thought",
        "teached" to "taught", "speaked" to "spoke", "forgetted" to "forgot", "seed" to "saw"
    )

    private val PAST_VERBS = mapOf(
        "travel" to "traveled", "stay" to "stayed", "buy" to "bought", "drink" to "drank",
        "go" to "went", "eat" to "ate", "see" to "saw", "have" to "had", "make" to "made",
        "take" to "took", "come" to "came", "get" to "got", "give" to "gave", "write" to "wrote",
        "meet" to "met", "visit" to "visited", "play" to "played", "watch" to "watched",
        "work" to "worked", "study" to "studied", "enjoy" to "enjoyed", "like" to "liked",
        "love" to "loved", "want" to "wanted", "decide" to "decided", "arrive" to "arrived",
        "spend" to "spent", "walk" to "walked", "cook" to "cooked", "swim" to "swam",
        "run" to "ran", "learn" to "learned", "help" to "helped", "talk" to "talked",
        "call" to "called", "start" to "started", "finish" to "finished", "feel" to "felt"
    )

    private val PRONOUN_VERB = Regex(
        "\\b(I|we|they|he|she|you)\\s+(" + PAST_VERBS.keys.joinToString("|") + ")\\b",
        RegexOption.IGNORE_CASE
    )

    private val SINGULAR_WERE = Regex(
        "\\b(it|weather|trip|hotel|food|day|weekend|movie|test|lesson|place|party|meal|journey)\\s+were\\b",
        RegexOption.IGNORE_CASE
    )
    private val IT_ARE = Regex("\\bit\\s+are\\b", RegexOption.IGNORE_CASE)
    private val EVER_HAS = Regex("\\b(I|we|you|they)\\s+ever\\s+has\\b", RegexOption.IGNORE_CASE)

    private fun applyContextRules(text: String, errors: MutableList<ErrorDetail>): String {
        val textHasPast = PAST_MARKER.containsMatchIn(text)
        val sentences = text.split(Regex("(?<=[.!?])\\s+"))
        val fixed = sentences.map { sentence ->
            var s = sentence
            for ((wrong, right) in WRONG_PAST) {
                val re = Regex("\\b$wrong\\b", RegexOption.IGNORE_CASE)
                if (re.containsMatchIn(s)) {
                    errors.add(ErrorDetail(wrong, right, "Đây là động từ bất quy tắc; dạng quá khứ của nó là \"$right\" (không thêm -ed)."))
                    s = re.replace(s, right)
                }
            }
            if (PAST_MARKER.containsMatchIn(s)) {
                s = PRONOUN_VERB.replace(s) { m ->
                    val verb = m.groupValues[2].lowercase()
                    val past = PAST_VERBS[verb]
                    if (past == null) {
                        m.value
                    } else {
                        errors.add(ErrorDetail(m.groupValues[2], past, "Câu có dấu hiệu quá khứ (yesterday / last ... / ago) nên động từ \"$verb\" phải chia quá khứ đơn: \"$past\"."))
                        m.groupValues[1] + " " + past
                    }
                }
            }
            s
        }
        var result = fixed.joinToString(" ")

        result = SINGULAR_WERE.replace(result) { m ->
            errors.add(ErrorDetail("were", "was", "Chủ ngữ \"${m.groupValues[1]}\" là danh từ số ít (không đếm được) nên phải dùng \"was\"."))
            m.groupValues[1] + " was"
        }
        result = IT_ARE.replace(result) { m ->
            val be = if (textHasPast) "was" else "is"
            errors.add(ErrorDetail("are", be, "Chủ ngữ \"it\" là số ít nên dùng \"$be\", không dùng \"are\"."))
            m.value.substring(0, 2) + " " + be
        }
        result = EVER_HAS.replace(result) { m ->
            errors.add(ErrorDetail(m.value, m.groupValues[1] + " have ever had", "Thì hiện tại hoàn thành: have + V3 (had). Với I/we/you/they dùng \"have\", không dùng \"has\"."))
            m.groupValues[1] + " have ever had"
        }
        return result
    }

    suspend fun evaluate(context: Context, prompt: String, text: String): WritingEvaluationResult =
        withContext(Dispatchers.IO) {
            var notice: String? = null

            // Priority 1: Live AWS Lambda backend powered by 9router (cx/gpt-5.6-sol) using Cognito id_token.
            if (!SessionManager(context).isDemoMode() && SessionStore.isSignedIn(context)) {
                try {
                    val awsResult = evaluateWithAwsLambda(context, prompt, text)
                    if (awsResult != null) return@withContext awsResult
                } catch (e: Exception) {
                    notice = "Đang tạm chuyển sang chế độ kiểm tra tiêu chuẩn."
                }
            }

            // Priority 2: User-configured custom API key / OpenRouter / Gemini.
            val apiKey = GeminiVisionScanner.getApiKey(context)
            val customUrl = GeminiVisionScanner.getCustomBaseUrl(context)
            val customModel = GeminiVisionScanner.getCustomModel(context)

            if (apiKey.isNotBlank() || customUrl.isNotBlank()) {
                try {
                    val cloudResult = evaluateWithCloudAi(prompt, text, apiKey, customUrl, customModel)
                    if (cloudResult != null) return@withContext cloudResult
                } catch (e: Exception) {
                    notice = "Đang tạm chuyển sang chế độ kiểm tra tiêu chuẩn."
                }
            }

            evaluateOffline(text).copy(notice = notice)
        }

    private suspend fun evaluateWithAwsLambda(
        context: Context,
        prompt: String,
        text: String
    ): WritingEvaluationResult? = withTimeoutOrNull(35_000L) {
        if (!SessionStore.isSignedIn(context)) return@withTimeoutOrNull null
        suspendCancellableCoroutine { cont ->
            var activeCall: okhttp3.Call? = null
            cont.invokeOnCancellation { activeCall?.cancel() }
            SessionStore.withFreshToken(context) { idToken ->
                if (!cont.isActive) return@withFreshToken
                if (idToken.isNullOrBlank()) {
                    cont.resume(null)
                    return@withFreshToken
                }
                activeCall = CloudApi().evaluateWriting(idToken, prompt, text, object : CloudApi.JsonCallback {
                    override fun onSuccess(body: JSONObject) {
                        if (!cont.isActive) return
                        val result = WritingEvaluationResult(
                            score = body.optInt("score", 75).coerceIn(0, 100),
                            originalText = text.trim(),
                            correctedText = body.optString("correctedText", text.trim()),
                            grammarDetails = parseDetails(body.optJSONArray("grammarDetails")),
                            spellingDetails = parseDetails(body.optJSONArray("spellingDetails")),
                            overallFeedbackVi = body.optString("overallFeedbackVi", ""),
                            providerLabel = "Trợ lý ngữ pháp"
                        )
                        cont.resume(result)
                    }

                    override fun onError(code: Int, message: String) {
                        if (cont.isActive) cont.resume(null)
                    }
                })
            }
        }
    }

    fun evaluateOffline(rawText: String): WritingEvaluationResult {
        val original = rawText.trim()
        var corrected = original
        val grammarErrors = mutableListOf<ErrorDetail>()
        val spellingErrors = mutableListOf<ErrorDetail>()

        // 1. Check spelling mistakes
        for ((wrong, right, reason) in SPELLING_FIXES) {
            val regex = Regex("\\b" + Regex.escape(wrong) + "(s?)\\b")
            val match = regex.find(corrected)
            if (match != null) {
                val found = match.value
                val finalRight = (if (wrong == "english") "English" else right) + match.groupValues[1]
                spellingErrors.add(ErrorDetail(found, finalRight, reason))
                corrected = regex.replace(corrected) { m -> right + m.groupValues[1] }
            }
        }

        // 1b. Context-aware verb tense / agreement fixes
        corrected = applyContextRules(corrected, grammarErrors)

        // 2. Check grammar patterns
        for (rule in GRAMMAR_RULES) {
            val match = rule.regex.find(corrected)
            if (match != null) {
                val before = match.value
                val after = rule.regex.replaceFirst(before, rule.replacement)
                if (after != before) {
                    grammarErrors.add(ErrorDetail(before, after, rule.explanationVi))
                    corrected = rule.regex.replace(corrected, rule.replacement)
                }
            }
        }

        // 3. Capitalize first character of the paragraph if needed
        if (corrected.isNotEmpty() && corrected[0].isLowerCase()) {
            val origFirst = original.takeWhile { !it.isWhitespace() }
            val fixedFirst = corrected.takeWhile { !it.isWhitespace() }.replaceFirstChar { it.uppercaseChar() }
            if (origFirst != fixedFirst && grammarErrors.none { it.original == origFirst }) {
                corrected = corrected.replaceFirstChar { it.uppercaseChar() }
                grammarErrors.add(ErrorDetail(origFirst, fixedFirst, "Chữ cái đầu câu cần viết hoa."))
            }
        }

        // 4. Handle missing ending punctuation
        if (corrected.isNotEmpty() && corrected.last() !in listOf('.', '!', '?')) {
            corrected += "."
            grammarErrors.add(ErrorDetail("(cuối câu)", ".", "Câu tiếng Anh cần kết thúc bằng dấu chấm (.), chấm than (!) hoặc dấu hỏi (?)."))
        }

        val penalty = grammarErrors.size * 12 + spellingErrors.size * 8
        val score = (100 - penalty).coerceIn(25, 100)

        val feedback = when {
            grammarErrors.isEmpty() && spellingErrors.isEmpty() ->
                "Câu viết rõ ràng, đúng ngữ pháp và chính tả cơ bản!"
            score >= 80 ->
                "Bài viết khá tốt! Chỉ có ${grammarErrors.size + spellingErrors.size} lỗi nhỏ, xem phần tô màu đỏ/xanh bên trên để sửa lại nhé."
            score >= 60 ->
                "Ý tưởng rõ ràng nhưng cần chú ý chia động từ, mạo từ hoặc chính tả (${grammarErrors.size} lỗi ngữ pháp, ${spellingErrors.size} lỗi chính tả)."
            else ->
                "Hãy đọc kỹ câu mẫu màu xanh và giải thích tiếng Việt để nắm vững cấu trúc câu. Viết lại một lần nữa để nhớ lâu hơn nhé!"
        }

        return WritingEvaluationResult(
            score = score,
            originalText = original,
            correctedText = corrected,
            grammarDetails = grammarErrors,
            spellingDetails = spellingErrors,
            overallFeedbackVi = feedback,
            providerLabel = "Kiểm tra tiêu chuẩn"
        )
    }

    private fun evaluateWithCloudAi(
        prompt: String,
        text: String,
        apiKey: String,
        customUrl: String,
        customModel: String
    ): WritingEvaluationResult? {
        val instruction = """
            You are an English teacher for Vietnamese learners.
            Topic: "$prompt"
            Student writing: "$text"
            Return ONLY valid JSON with these exact keys:
            {
              "score": integer 0-100,
              "correctedText": "fully corrected English text",
              "grammarDetails": [{"original": "...", "correction": "...", "explanationVi": "giải thích ngắn gọn bằng tiếng Việt"}],
              "spellingDetails": [{"original": "...", "correction": "...", "explanationVi": "giải thích bằng tiếng Việt"}],
              "overallFeedbackVi": "nhận xét tổng quan bằng tiếng Việt"
            }
        """.trimIndent()

        val rawResponse = when {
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

        val start = rawResponse.indexOf('{')
        val end = rawResponse.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = JSONObject(rawResponse.substring(start, end + 1))

        return WritingEvaluationResult(
            score = obj.optInt("score", 75).coerceIn(0, 100),
            originalText = text.trim(),
            correctedText = obj.optString("correctedText", text.trim()),
            grammarDetails = parseDetails(obj.optJSONArray("grammarDetails")),
            spellingDetails = parseDetails(obj.optJSONArray("spellingDetails")),
            overallFeedbackVi = obj.optString("overallFeedbackVi", ""),
            providerLabel = "Trợ lý ngữ pháp"
        )
    }

    private fun parseDetails(arr: JSONArray?): List<ErrorDetail> {
        if (arr == null) return emptyList()
        val list = mutableListOf<ErrorDetail>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val orig = o.optString("original", "").trim()
            val corr = o.optString("correction", "").trim()
            val expl = o.optString("explanationVi", "").trim()
            if (orig.isNotEmpty() || corr.isNotEmpty()) {
                list.add(ErrorDetail(orig, corr, expl))
            }
        }
        return list
    }

    private fun callOpenAiCompatible(endpoint: String, apiKey: String, model: String, prompt: String): String {
        val payload = JSONObject()
            .put("model", model)
            .put("temperature", 0.2)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))

        val builder = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
        if (apiKey.isNotBlank()) builder.header("Authorization", "Bearer $apiKey")

        client.newCall(builder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return JSONObject(body)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        }
    }

    private fun callGemini(apiKey: String, model: String, prompt: String): String {
        val payload = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            )
        )
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val req = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return JSONObject(body)
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
        }
    }

    fun highlightTerms(
        fullText: String,
        terms: List<String>,
        textColor: Int,
        bgColor: Int,
        strike: Boolean,
        bold: Boolean
    ): CharSequence {
        val ssb = SpannableStringBuilder(fullText)
        val valid = terms.filter { it.isNotBlank() && it != "(cuối câu)" }.sortedByDescending { it.length }
        if (valid.isEmpty()) return ssb
        val used = BooleanArray(fullText.length)

        for (term in valid) {
            val pattern = Pattern.compile("(?i)(?<![A-Za-z0-9])" + Pattern.quote(term) + "(?![A-Za-z0-9])")
            val matcher = pattern.matcher(fullText)
            while (matcher.find()) {
                val start = matcher.start()
                val end = matcher.end()
                if ((start until end).any { used[it] }) continue
                for (i in start until end) used[i] = true
                ssb.setSpan(ForegroundColorSpan(textColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(BackgroundColorSpan(bgColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (strike) ssb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (bold) ssb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return ssb
    }

    fun formatDetailedErrors(details: List<ErrorDetail>, redColor: Int, greenColor: Int, grayColor: Int): CharSequence {
        if (details.isEmpty()) return "Không phát hiện lỗi."
        val ssb = SpannableStringBuilder()
        details.forEachIndexed { idx, item ->
            if (idx > 0) ssb.append("\n\n")
            ssb.append("• ")
            if (item.original.isNotBlank()) {
                val s = ssb.length
                ssb.append(item.original)
                ssb.setSpan(ForegroundColorSpan(redColor), s, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (item.original != "(cuối câu)") {
                    ssb.setSpan(StrikethroughSpan(), s, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            if (item.correction.isNotBlank()) {
                ssb.append("  →  ")
                val s = ssb.length
                ssb.append(item.correction)
                ssb.setSpan(ForegroundColorSpan(greenColor), s, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(StyleSpan(Typeface.BOLD), s, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (item.explanationVi.isNotBlank()) {
                ssb.append("\n   ")
                val s = ssb.length
                ssb.append(item.explanationVi)
                ssb.setSpan(ForegroundColorSpan(grayColor), s, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return ssb
    }
}
