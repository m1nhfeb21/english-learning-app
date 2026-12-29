package com.example.laptrinhungdungdidong.utils

import android.content.Context
import android.util.Log
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.learning.SavedVocabItem
import com.example.laptrinhungdungdidong.data.session.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

data class EnrichedVocab(
    val word: String,
    val wordType: String,
    val meaning: String,
    val example: String,
    val fromCloud: Boolean
)

/**
 * Generates fresh contextual sentences, meanings, and word types for user-scanned,
 * user-added, or deck vocabulary using the live 9router LLM via AWS Lambda (`POST /flashcards/enrich`).
 */
object CloudExerciseEnricher {

    private val FALLBACK_POOL = listOf(
        SavedVocabItem("resilient", "kiên cường, thích nghi nhanh", "Gợi ý"),
        SavedVocabItem("collaborate", "hợp tác, phối hợp", "Gợi ý"),
        SavedVocabItem("articulate", "diễn đạt rõ ràng, mạch lạc", "Gợi ý"),
        SavedVocabItem("concise", "ngắn gọn, súc tích", "Gợi ý"),
        SavedVocabItem("pragmatic", "thực tế, thiết thực", "Gợi ý"),
        SavedVocabItem("deadline", "hạn chót hoàn thành", "Gợi ý"),
        SavedVocabItem("feedback", "phản hồi, nhận xét", "Gợi ý"),
        SavedVocabItem("milestone", "cột mốc quan trọng", "Gợi ý"),
        SavedVocabItem("strategy", "chiến lược", "Gợi ý"),
        SavedVocabItem("proficiency", "trình độ thành thạo", "Gợi ý"),
        SavedVocabItem("negotiate", "đàm phán, thương lượng", "Gợi ý"),
        SavedVocabItem("innovative", "sáng tạo, đổi mới", "Gợi ý"),
        SavedVocabItem("schedule", "lịch trình, kế hoạch", "Gợi ý"),
        SavedVocabItem("presentation", "bài thuyết trình", "Gợi ý"),
        SavedVocabItem("perspective", "góc nhìn, quan điểm", "Gợi ý"),
        SavedVocabItem("adaptable", "dễ thích nghi", "Gợi ý"),
        SavedVocabItem("comprehension", "khả năng hiểu", "Gợi ý"),
        SavedVocabItem("fluent", "trôi chảy, lưu loát", "Gợi ý"),
        SavedVocabItem("confidence", "sự tự tin", "Gợi ý"),
        SavedVocabItem("opportunity", "cơ hội", "Gợi ý")
    )

    suspend fun collectUserWords(context: Context): List<SavedVocabItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<SavedVocabItem>()
        val seen = mutableSetOf<String>()

        fun addUnique(item: SavedVocabItem) {
            val key = item.term.trim().lowercase()
            if (key.isEmpty() || key in seen) return
            seen.add(key)
            result.add(item.copy(term = item.term.trim(), definition = item.definition.trim()))
        }

        // 1. Scanned / manually added words (highest priority).
        LearningStore.getScannedWords(context).forEach { addUnique(it) }

        // 2. Cards from user's decks.
        try {
            val cards = ApiClient.service.getAllCards().body().orEmpty()
            cards.forEach { card ->
                addUnique(SavedVocabItem(card.term, card.definition, "Bộ thẻ"))
            }
        } catch (_: Exception) {
        }

        // 3. Curated fallback vocabulary so fresh exercises are always available.
        FALLBACK_POOL.shuffled().forEach { addUnique(it) }
        result
    }

    suspend fun enrichWordsVia9Router(
        context: Context,
        words: List<SavedVocabItem>,
        limit: Int = 5
    ): List<EnrichedVocab> = withContext(Dispatchers.IO) {
        val batch = words
            .filter { it.term.isNotBlank() }
            .distinctBy { it.term.lowercase() }
            .take(limit.coerceIn(1, 10))
        if (batch.isEmpty()) return@withContext emptyList()

        val canUseAws = !SessionManager(context).isDemoMode() && SessionStore.isSignedIn(context)
        val idToken = if (canUseAws) getFreshIdToken(context) else null

        if (!idToken.isNullOrBlank()) {
            val cloudApi = CloudApi()
            val semaphore = Semaphore(2)
            coroutineScope {
                batch.map { item ->
                    async {
                        val cloud = semaphore.withPermit {
                            callEnrichWithTimeout(cloudApi, idToken, item)
                        }
                        cloud ?: fallbackEnriched(item)
                    }
                }.awaitAll()
            }
        } else {
            batch.map { fallbackEnriched(it) }
        }
    }

    internal suspend fun getFreshIdToken(context: Context): String? =
        withTimeoutOrNull(12_000L) {
            if (!SessionStore.isSignedIn(context)) return@withTimeoutOrNull null
            suspendCancellableCoroutine { cont ->
                SessionStore.withFreshToken(context) { token ->
                    if (cont.isActive) cont.resume(token)
                }
            }
        }

    private suspend fun callEnrichWithTimeout(
        cloudApi: CloudApi,
        idToken: String,
        item: SavedVocabItem
    ): EnrichedVocab? = withTimeoutOrNull(25_000L) {
        callEnrich(cloudApi, idToken, item)
    }

    private suspend fun callEnrich(
        cloudApi: CloudApi,
        idToken: String,
        item: SavedVocabItem
    ): EnrichedVocab? =
        suspendCancellableCoroutine { cont ->
            val word = item.term
            val call = cloudApi.enrichFlashcard(idToken, word, object : CloudApi.JsonCallback {
                override fun onSuccess(body: JSONObject) {
                    if (!cont.isActive) return
                    val meaning = body.optString("meaning", "").trim()
                    val example = body.optString("example", "").trim()
                    val type = body.optString("type", "Word").trim()
                    if (example.isBlank() && meaning.isBlank()) {
                        Log.w("CloudExerciseEnricher", "enrich empty payload word=$word")
                        cont.resume(null)
                    } else {
                        cont.resume(
                            EnrichedVocab(
                                word = word,
                                wordType = type.ifBlank { "Word" },
                                meaning = meaning.ifBlank { item.definition.ifBlank { word } },
                                example = example.ifBlank { "I try to use $word in daily conversation." },
                                fromCloud = true
                            )
                        )
                    }
                }

                override fun onError(code: Int, message: String) {
                    Log.w("CloudExerciseEnricher", "enrich failed word=$word code=$code msg=$message")
                    if (cont.isActive) cont.resume(null)
                }
            })
            cont.invokeOnCancellation { call?.cancel() }
        }

    private fun fallbackEnriched(item: SavedVocabItem): EnrichedVocab {
        val meaning = item.definition.ifBlank { item.term }
        val templates = listOf(
            "I am practicing the word ${item.term} to speak English more clearly.",
            "Understanding ${item.term} helps me improve my daily communication.",
            "We often talk about ${item.term} during our university classes.",
            "Using ${item.term} correctly makes my writing sound more natural."
        )
        return EnrichedVocab(
            word = item.term,
            wordType = "Word",
            meaning = meaning,
            example = templates[Math.abs(item.term.hashCode()) % templates.size],
            fromCloud = false
        )
    }
}
