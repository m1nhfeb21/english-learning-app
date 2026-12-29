package com.example.laptrinhungdungdidong.data.learning

import android.content.Context
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class SupportFeedbackItem(
    val id: String,
    val category: String,
    val rating: Int,
    val message: String,
    val createdAtIso: String,
    val statusLabel: String = "Đã ghi nhận"
)

object SupportFeedbackStore {
    const val SUPPORT_EMAIL = "support@engbetter.app"
    const val APP_VERSION = "v2.4.1"
    const val MAX_SAVED_ITEMS = 20
    private const val PREFS_NAME = "engbetter_support_feedback"

    val CATEGORIES = listOf(
        "Góp ý tính năng",
        "Báo lỗi ứng dụng",
        "Nội dung từ vựng",
        "Khác"
    )

    fun validateMessage(raw: String): String? {
        val len = raw.trim().length
        return when {
            len < 5 -> "Vui lòng nhập nội dung ít nhất 5 ký tự."
            len > 1000 -> "Nội dung tối đa 1000 ký tự."
            else -> null
        }
    }

    fun ratingLabel(rating: Int): String = when (rating.coerceIn(1, 5)) {
        5 -> "Rất hài lòng (5/5)"
        4 -> "Hài lòng (4/5)"
        3 -> "Bình thường (3/5)"
        2 -> "Cần cải thiện (2/5)"
        else -> "Chưa hài lòng (1/5)"
    }

    fun buildSupportEmailSubject(category: String, appVersion: String = APP_VERSION): String {
        val cleanCategory = category.trim().ifBlank { "Góp ý" }
        return "[EngBetter $appVersion] $cleanCategory"
    }

    fun buildSupportEmailBody(
        category: String,
        rating: Int,
        message: String,
        userEmail: String,
        deviceInfo: String
    ): String {
        val safeEmail = userEmail.trim().ifBlank { "(Chưa đăng nhập)" }
        val safeMessage = message.trim()
        return buildString {
            appendLine("Phân loại: $category")
            appendLine("Đánh giá: ${ratingLabel(rating)}")
            appendLine("Tài khoản: $safeEmail")
            appendLine("Thiết bị: $deviceInfo")
            appendLine()
            appendLine("Nội dung:")
            append(safeMessage)
        }
    }

    private val gson = Gson()
    private val listType = object : TypeToken<List<SupportFeedbackItem>>() {}.type

    fun serialize(items: List<SupportFeedbackItem>): String {
        return gson.toJson(items.take(MAX_SAVED_ITEMS).map { it.copy(rating = it.rating.coerceIn(1, 5)) })
    }

    fun deserialize(raw: String?): List<SupportFeedbackItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val parsed: List<SupportFeedbackItem>? = gson.fromJson(raw, listType)
            parsed.orEmpty()
                .filter { it.message.isNotBlank() }
                .map {
                    it.copy(
                        id = it.id.ifBlank { UUID.randomUUID().toString() },
                        category = it.category.ifBlank { CATEGORIES.first() },
                        rating = it.rating.coerceIn(1, 5),
                        message = it.message.trim(),
                        statusLabel = it.statusLabel.ifBlank { "Đã ghi nhận" }
                    )
                }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun storageKey(context: Context): String {
        val userId = SessionManager(context).getUser()?.id?.toString() ?: "guest"
        return "feedback_items_$userId"
    }

    fun getSubmittedFeedback(context: Context): List<SupportFeedbackItem> {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return deserialize(sp.getString(storageKey(context), null))
    }

    fun saveFeedback(
        context: Context,
        category: String,
        rating: Int,
        message: String
    ): SupportFeedbackItem {
        val timestamp = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        val item = SupportFeedbackItem(
            id = UUID.randomUUID().toString().take(8),
            category = category.trim().ifBlank { CATEGORIES.first() },
            rating = rating.coerceIn(1, 5),
            message = message.trim(),
            createdAtIso = timestamp,
            statusLabel = "Đã ghi nhận"
        )
        val updated = (listOf(item) + getSubmittedFeedback(context)).take(MAX_SAVED_ITEMS)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(storageKey(context), serialize(updated))
            .apply()
        return item
    }
}
