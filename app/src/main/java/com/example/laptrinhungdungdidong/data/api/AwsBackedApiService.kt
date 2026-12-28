package com.example.laptrinhungdungdidong.data.api

import android.content.Context
import android.util.Base64
import com.example.laptrinhungdungdidong.FlashcardApp
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.models.CardCreateRequest
import com.example.laptrinhungdungdidong.data.models.CardProgressResponse
import com.example.laptrinhungdungdidong.data.models.CardResponse
import com.example.laptrinhungdungdidong.data.models.CardReviewRequest
import com.example.laptrinhungdungdidong.data.models.DeckCreateRequest
import com.example.laptrinhungdungdidong.data.models.DeckResponse
import com.example.laptrinhungdungdidong.data.models.DeckUpdateRequest
import com.example.laptrinhungdungdidong.data.models.DueCountResponse
import com.example.laptrinhungdungdidong.data.models.StudySessionCreateRequest
import com.example.laptrinhungdungdidong.data.models.StudySessionResponse
import com.example.laptrinhungdungdidong.data.models.StudySummaryResponse
import com.example.laptrinhungdungdidong.data.models.UserLoginRequest
import com.example.laptrinhungdungdidong.data.models.UserRegisterRequest
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.models.UserUpdateRequest
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.Response
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

/**
 * ApiService backed by persistent per-Cognito-user local storage AND asynchronous sync
 * to the deployed AWS Serverless backend (API Gateway + Lambda + DynamoDB + S3) via CloudApi.
 *
 * IMPORTANT: CloudApi always sends `Authorization: Bearer <id_token>`.
 */
object AwsBackedApiService : ApiService {

    private val gson = Gson()
    private val cloudApi by lazy { CloudApi() }

    private const val PREFS_PREFIX = "aws_backed_store_"
    private const val KEY_DECKS = "decks"
    private const val KEY_CARDS = "cards"
    private const val KEY_PROGRESS = "progress"
    private const val KEY_SESSIONS = "sessions"
    private const val KEY_AVATAR = "avatar_b64"
    private const val KEY_NEXT_DECK_ID = "next_deck_id"
    private const val KEY_NEXT_CARD_ID = "next_card_id"
    private const val KEY_NEXT_SESSION_ID = "next_session_id"

    private fun appContext(): Context = FlashcardApp.instance.applicationContext

    private fun userSub(): String = SessionStore.getUserSub(appContext()).ifBlank { "default" }

    private fun currentUserId(): Long {
        SessionManager(appContext()).getUser()?.id?.let { if (it > 0L) return it }
        return abs(userSub().hashCode().toLong()) + 1L
    }

    private fun prefs() = appContext().getSharedPreferences(PREFS_PREFIX + userSub(), Context.MODE_PRIVATE)

    private fun nowIso(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())

    private fun offsetIso(daysOffset: Int): String = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, daysOffset)
    }.let { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(it.time) }

    private fun ensureSeeded() {
        val p = prefs()
        if (p.contains(KEY_DECKS)) return
        val uid = currentUserId()
        val now = nowIso()
        val starterDecks = listOf(
            DeckResponse(
                id = 1L,
                userId = uid,
                title = "Core Vocabulary",
                categoryTag = "General",
                visibility = "PRIVATE",
                totalCards = 4,
                lastStudiedAt = null,
                createdAt = now,
                updatedAt = now
            )
        )
        val starterCards = listOf(
            CardResponse(1L, 1L, "resilient", "kiên cường, thích nghi nhanh", "adj", "/rɪˈzɪl.jənt/", null, 0, now),
            CardResponse(2L, 1L, "articulate", "diễn đạt rõ ràng, mạch lạc", "adj", "/ɑːrˈtɪk.jə.lət/", null, 1, now),
            CardResponse(3L, 1L, "collaborate", "hợp tác, phối hợp", "verb", "/kəˈlæb.ə.reɪt/", null, 2, now),
            CardResponse(4L, 1L, "concise", "ngắn gọn, súc tích", "adj", "/kənˈsaɪs/", null, 3, now)
        )
        p.edit()
            .putString(KEY_DECKS, gson.toJson(starterDecks))
            .putString(KEY_CARDS, gson.toJson(starterCards))
            .putString(KEY_PROGRESS, gson.toJson(emptyMap<Long, CardProgressResponse>()))
            .putString(KEY_SESSIONS, gson.toJson(emptyList<StudySessionResponse>()))
            .putLong(KEY_NEXT_DECK_ID, 10L)
            .putLong(KEY_NEXT_CARD_ID, 100L)
            .putLong(KEY_NEXT_SESSION_ID, 1000L)
            .apply()
    }

    private fun loadDecks(): MutableList<DeckResponse> {
        ensureSeeded()
        val json = prefs().getString(KEY_DECKS, null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<DeckResponse>>() {}.type
        return try {
            gson.fromJson(json, type) ?: mutableListOf()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun saveDecks(list: List<DeckResponse>) {
        prefs().edit().putString(KEY_DECKS, gson.toJson(list)).apply()
    }

    private fun loadCards(): MutableList<CardResponse> {
        ensureSeeded()
        val json = prefs().getString(KEY_CARDS, null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<CardResponse>>() {}.type
        return try {
            gson.fromJson(json, type) ?: mutableListOf()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun saveCards(list: List<CardResponse>) {
        prefs().edit().putString(KEY_CARDS, gson.toJson(list)).apply()
    }

    private fun loadProgress(): MutableMap<Long, CardProgressResponse> {
        ensureSeeded()
        val json = prefs().getString(KEY_PROGRESS, null) ?: return mutableMapOf()
        val type = object : TypeToken<MutableMap<Long, CardProgressResponse>>() {}.type
        return try {
            gson.fromJson(json, type) ?: mutableMapOf()
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    private fun saveProgress(map: Map<Long, CardProgressResponse>) {
        prefs().edit().putString(KEY_PROGRESS, gson.toJson(map)).apply()
    }

    private fun loadSessions(): MutableList<StudySessionResponse> {
        ensureSeeded()
        val json = prefs().getString(KEY_SESSIONS, null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<StudySessionResponse>>() {}.type
        return try {
            gson.fromJson(json, type) ?: mutableListOf()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun saveSessions(list: List<StudySessionResponse>) {
        prefs().edit().putString(KEY_SESSIONS, gson.toJson(list)).apply()
    }

    private fun nextId(key: String, defaultVal: Long): Long {
        val next = prefs().getLong(key, defaultVal)
        prefs().edit().putLong(key, next + 1L).apply()
        return next
    }

    private fun withCounts(deck: DeckResponse, cards: List<CardResponse>): DeckResponse =
        deck.copy(totalCards = cards.count { it.deckId == deck.id })

    override suspend fun getCardProgress(userId: Long, deckId: Long): Response<List<CardProgressResponse>> {
        val cardIds = loadCards().filter { it.deckId == deckId }.map { it.id }.toSet()
        val list = loadProgress().filterKeys { it in cardIds }.values.toList()
        return Response.success(list)
    }

    override suspend fun getStudySummary(userId: Long): Response<StudySummaryResponse> {
        val cards = loadCards()
        val progress = loadProgress()
        val now = nowIso()
        var mastered = 0L
        var learning = 0L
        var newCards = 0L
        var due = 0L
        for (card in cards) {
            val p = progress[card.id]
            if (p == null) {
                newCards++
                due++
            } else {
                when (p.status) {
                    "MASTERED" -> mastered++
                    "LEARNING", "REVIEW" -> learning++
                    else -> newCards++
                }
                if (p.nextReviewAt == null || p.nextReviewAt <= now) due++
            }
        }
        return Response.success(StudySummaryResponse(mastered, learning, newCards, due, cards.size.toLong()))
    }

    override suspend fun getDueCount(userId: Long): Response<DueCountResponse> {
        val count = getStudySummary(userId).body()?.due ?: 0L
        return Response.success(DueCountResponse(count))
    }

    override suspend fun reviewCard(request: CardReviewRequest): Response<CardProgressResponse> {
        val map = loadProgress()
        val prev = map[request.cardId]
        val prevReps = prev?.repetitionCount ?: 0
        val (status, intervalDays, reps) = when (request.rating.uppercase(Locale.US)) {
            "AGAIN" -> Triple("LEARNING", 0, 0)
            "HARD" -> Triple("LEARNING", 1, prevReps + 1)
            "EASY" -> Triple("MASTERED", if (prevReps >= 1) (prevReps + 2) * 3 else 4, prevReps + 1)
            else -> {
                val nextDays = if (prevReps == 0) 1 else ceil(prevReps * 2.2).toInt().coerceAtLeast(2)
                Triple(if (nextDays >= 4) "MASTERED" else "LEARNING", nextDays, prevReps + 1)
            }
        }
        val nextReview = if (intervalDays == 0) nowIso() else offsetIso(intervalDays)
        val updated = CardProgressResponse(
            cardId = request.cardId,
            status = status,
            repetitionCount = reps,
            intervalDays = intervalDays,
            nextReviewAt = nextReview
        )
        map[request.cardId] = updated
        saveProgress(map)

        val card = loadCards().firstOrNull { it.id == request.cardId }
        if (card != null) {
            SessionStore.withFreshToken(appContext()) { idToken ->
                val items = JSONArray().put(
                    JSONObject()
                        .put("word", card.term)
                        .put("meaning", card.definition)
                        .put("isCorrect", request.rating.uppercase(Locale.US) != "AGAIN")
                        .put("responseTimeMs", if (request.responseTimeMs >= 50L) request.responseTimeMs else 1500L)
                )
                cloudApi.submitFlashcardSession(idToken, items, object : CloudApi.JsonCallback {
                    override fun onSuccess(body: JSONObject) {}
                    override fun onError(code: Int, message: String) {}
                })
            }
        }
        return Response.success(updated)
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    override suspend fun uploadAvatar(id: Long, image: MultipartBody.Part): Response<Unit> {
        val bytes = try {
            val buf = Buffer()
            image.body.writeTo(buf)
            buf.readByteArray()
        } catch (_: Exception) {
            return Response.error(400, "Invalid image".toResponseBody("text/plain".toMediaType()))
        }
        prefs().edit().putString(KEY_AVATAR, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()

        SessionStore.withFreshToken(appContext()) { idToken ->
            cloudApi.requestAvatarUploadUrl(idToken, "image/jpeg", object : CloudApi.JsonCallback {
                override fun onSuccess(body: JSONObject) {
                    val uploadUrl = body.optString("uploadUrl", "")
                    if (uploadUrl.isNotBlank()) {
                        cloudApi.uploadToPresignedUrl(uploadUrl, "image/jpeg", bytes, object : CloudApi.SimpleCallback {
                            override fun onSuccess() {}
                            override fun onError(code: Int, message: String) {}
                        })
                    }
                }
                override fun onError(code: Int, message: String) {}
            })
        }
        return Response.success(Unit)
    }

    override suspend fun getAvatar(id: Long): Response<ResponseBody> {
        val b64 = prefs().getString(KEY_AVATAR, null)
            ?: return Response.error(404, "No avatar".toResponseBody("text/plain".toMediaType()))
        return try {
            val bytes = Base64.decode(b64, Base64.NO_WRAP)
            Response.success(bytes.toResponseBody("image/jpeg".toMediaType()))
        } catch (_: Exception) {
            Response.error(404, "Bad avatar".toResponseBody("text/plain".toMediaType()))
        }
    }

    override suspend fun login(request: UserLoginRequest): Response<UserResponse> =
        Response.error(501, "Use CognitoAuthApi".toResponseBody("text/plain".toMediaType()))

    override suspend fun register(request: UserRegisterRequest): Response<UserResponse> =
        Response.error(501, "Use CognitoAuthApi".toResponseBody("text/plain".toMediaType()))

    override suspend fun getUserById(id: Long): Response<UserResponse> {
        val session = SessionManager(appContext())
        val user = session.getUser()
            ?: return Response.error(404, "Not signed in".toResponseBody("text/plain".toMediaType()))
        // Async refresh streak from AWS Lambda.
        SessionStore.withFreshToken(appContext()) { idToken ->
            cloudApi.getStreaks(idToken, object : CloudApi.JsonCallback {
                override fun onSuccess(body: JSONObject) {
                    val streak = body.optInt("currentStreak", user.currentStreak ?: 0)
                    session.saveUser(user.copy(currentStreak = streak))
                }
                override fun onError(code: Int, message: String) {}
            })
        }
        return Response.success(user)
    }

    override suspend fun updateUser(id: Long, request: UserUpdateRequest): Response<UserResponse> {
        val session = SessionManager(appContext())
        val current = session.getUser()
            ?: return Response.error(404, "Not signed in".toResponseBody("text/plain".toMediaType()))
        val updated = current.copy(
            fullName = request.fullName ?: current.fullName,
            dailyNewCardsLimit = request.dailyNewCardsLimit ?: current.dailyNewCardsLimit,
            autoPlayAudio = request.autoPlayAudio ?: current.autoPlayAudio,
            defaultStudyDirection = request.defaultStudyDirection ?: current.defaultStudyDirection,
            reminderTime = request.reminderTime ?: current.reminderTime
        )
        session.saveUser(updated)
        SessionStore.withFreshToken(appContext()) { idToken ->
            cloudApi.updateMe(
                idToken,
                updated.fullName ?: "EngBetter Learner",
                "Improve English daily",
                updated.dailyNewCardsLimit ?: 20,
                "",
                object : CloudApi.JsonCallback {
                    override fun onSuccess(body: JSONObject) {}
                    override fun onError(code: Int, message: String) {}
                }
            )
        }
        return Response.success(updated)
    }

    override suspend fun getAllDecks(): Response<List<DeckResponse>> {
        val cards = loadCards()
        return Response.success(loadDecks().map { withCounts(it, cards) })
    }

    override suspend fun searchDecks(keyword: String?): Response<List<DeckResponse>> {
        val q = keyword.orEmpty().trim().lowercase(Locale.ROOT)
        val cards = loadCards()
        val list = loadDecks()
            .filter { q.isEmpty() || it.title.lowercase(Locale.ROOT).contains(q) || (it.categoryTag?.lowercase(Locale.ROOT)?.contains(q) == true) }
            .map { withCounts(it, cards) }
        return Response.success(list)
    }

    override suspend fun getDeckById(id: Long): Response<DeckResponse> {
        val deck = loadDecks().firstOrNull { it.id == id }
            ?: return Response.error(404, "Deck not found".toResponseBody("text/plain".toMediaType()))
        return Response.success(withCounts(deck, loadCards()))
    }

    override suspend fun getDecksByUserId(userId: Long): Response<List<DeckResponse>> = getAllDecks()

    override suspend fun createDeck(request: DeckCreateRequest): Response<DeckResponse> {
        val decks = loadDecks()
        val now = nowIso()
        val created = DeckResponse(
            id = nextId(KEY_NEXT_DECK_ID, 10L),
            userId = currentUserId(),
            title = request.title.ifBlank { "Untitled Deck" },
            categoryTag = request.categoryTag ?: "General",
            visibility = request.visibility ?: "PRIVATE",
            totalCards = 0,
            lastStudiedAt = null,
            createdAt = now,
            updatedAt = now
        )
        decks.add(0, created)
        saveDecks(decks)
        return Response.success(created)
    }

    override suspend fun updateDeck(id: Long, request: DeckUpdateRequest): Response<DeckResponse> {
        val decks = loadDecks()
        val idx = decks.indexOfFirst { it.id == id }
        if (idx < 0) return Response.error(404, "Not found".toResponseBody("text/plain".toMediaType()))
        val old = decks[idx]
        val updated = old.copy(
            title = request.title ?: old.title,
            categoryTag = request.categoryTag ?: old.categoryTag,
            visibility = request.visibility ?: old.visibility,
            updatedAt = nowIso()
        )
        decks[idx] = updated
        saveDecks(decks)
        return Response.success(withCounts(updated, loadCards()))
    }

    override suspend fun deleteDeck(id: Long): Response<Unit> {
        saveDecks(loadDecks().filterNot { it.id == id })
        saveCards(loadCards().filterNot { it.deckId == id })
        return Response.success(Unit)
    }

    override suspend fun getAllCards(): Response<List<CardResponse>> = Response.success(loadCards())

    override suspend fun getCardsByDeckId(deckId: Long): Response<List<CardResponse>> =
        Response.success(loadCards().filter { it.deckId == deckId })

    override suspend fun createCard(request: CardCreateRequest): Response<CardResponse> {
        val cards = loadCards()
        val now = nowIso()
        val card = CardResponse(
            id = nextId(KEY_NEXT_CARD_ID, 100L),
            deckId = request.deckId,
            term = request.term,
            definition = request.definition,
            wordType = request.wordType,
            ipaPronunciation = request.ipaPronunciation,
            audioUrl = request.audioUrl,
            orderIndex = request.orderIndex ?: cards.size,
            createdAt = now
        )
        cards.add(card)
        saveCards(cards)

        SessionStore.withFreshToken(appContext()) { idToken ->
            cloudApi.createFlashcard(
                idToken,
                card.term,
                card.wordType ?: "word",
                card.definition,
                "",
                object : CloudApi.JsonCallback {
                    override fun onSuccess(body: JSONObject) {}
                    override fun onError(code: Int, message: String) {}
                }
            )
        }
        return Response.success(card)
    }

    override suspend fun deleteCard(id: Long): Response<Unit> {
        saveCards(loadCards().filterNot { it.id == id })
        return Response.success(Unit)
    }

    override suspend fun getAllSessions(): Response<List<StudySessionResponse>> = Response.success(loadSessions())

    override suspend fun getSessionsByUserId(userId: Long): Response<List<StudySessionResponse>> = getAllSessions()

    override suspend fun createSession(request: StudySessionCreateRequest): Response<StudySessionResponse> {
        val sessions = loadSessions()
        val decks = loadDecks()
        val deckTitle = decks.firstOrNull { it.id == request.deckId }?.title ?: "Vocabulary"
        val created = StudySessionResponse(
            id = nextId(KEY_NEXT_SESSION_ID, 1000L),
            userId = currentUserId(),
            deckId = request.deckId,
            deckTitle = deckTitle,
            studyMode = request.studyMode ?: "REVIEW",
            totalCards = request.totalCards,
            correctCards = request.correctCards,
            durationSeconds = request.durationSeconds,
            studiedAt = nowIso()
        )
        sessions.add(0, created)
        saveSessions(sessions.take(50))

        val cloudExerciseType = when ((request.studyMode ?: "").uppercase(Locale.US)) {
            "DICTATION" -> "Listening"
            "WRITING" -> "Writing"
            else -> null
        }
        if (cloudExerciseType != null && request.totalCards > 0) {
            SessionStore.withFreshToken(appContext()) { idToken ->
                cloudApi.recordAttempt(
                    idToken,
                    cloudExerciseType,
                    request.correctCards.coerceIn(0, request.totalCards),
                    request.totalCards,
                    object : CloudApi.JsonCallback {
                        override fun onSuccess(body: JSONObject) {}
                        override fun onError(code: Int, message: String) {}
                    }
                )
            }
        }
        return Response.success(created)
    }
}
