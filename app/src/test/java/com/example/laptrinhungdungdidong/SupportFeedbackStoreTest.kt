package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.data.learning.SupportFeedbackItem
import com.example.laptrinhungdungdidong.data.learning.SupportFeedbackStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportFeedbackStoreTest {

    @Test
    fun validateMessage_checksMinAndMaxLength() {
        assertNotNull(SupportFeedbackStore.validateMessage(""))
        assertNotNull(SupportFeedbackStore.validateMessage("   hi  "))
        assertNull(SupportFeedbackStore.validateMessage("Rất hữu ích"))
        assertNotNull(SupportFeedbackStore.validateMessage("a".repeat(1001)))
    }

    @Test
    fun ratingLabel_clampsAndFormatsVietnamese() {
        assertEquals("Chưa hài lòng (1/5)", SupportFeedbackStore.ratingLabel(0))
        assertEquals("Bình thường (3/5)", SupportFeedbackStore.ratingLabel(3))
        assertEquals("Rất hài lòng (5/5)", SupportFeedbackStore.ratingLabel(9))
    }

    @Test
    fun buildSupportEmail_formatsSubjectAndBody() {
        val subject = SupportFeedbackStore.buildSupportEmailSubject("Báo lỗi ứng dụng", "v2.4.1")
        assertEquals("[EngBetter v2.4.1] Báo lỗi ứng dụng", subject)

        val body = SupportFeedbackStore.buildSupportEmailBody(
            category = "Góp ý tính năng",
            rating = 4,
            message = "Thêm chế độ tối nhé",
            userEmail = "user@example.com",
            deviceInfo = "Android 15"
        )
        assertTrue(body.contains("Góp ý tính năng"))
        assertTrue(body.contains("Hài lòng (4/5)"))
        assertTrue(body.contains("Thêm chế độ tối nhé"))
        assertTrue(body.contains("user@example.com"))
    }

    @Test
    fun serializeDeserialize_roundTripPreservesItems() {
        val items = listOf(
            SupportFeedbackItem("abc123", "Báo lỗi ứng dụng", 4, "Lỗi nhỏ khi tải từ", "29/12/2026 10:00", "Đã ghi nhận"),
            SupportFeedbackItem("def456", "Góp ý tính năng", 5, "App rất đẹp", "28/12/2026 21:30", "Đã ghi nhận")
        )
        val json = SupportFeedbackStore.serialize(items)
        val restored = SupportFeedbackStore.deserialize(json)

        assertEquals(2, restored.size)
        assertEquals("abc123", restored[0].id)
        assertEquals("Báo lỗi ứng dụng", restored[0].category)
        assertEquals(4, restored[0].rating)
        assertEquals("Lỗi nhỏ khi tải từ", restored[0].message)
    }

    @Test
    fun deserialize_handlesEmptyOrInvalidJson() {
        assertTrue(SupportFeedbackStore.deserialize(null).isEmpty())
        assertTrue(SupportFeedbackStore.deserialize("").isEmpty())
        assertTrue(SupportFeedbackStore.deserialize("not-json").isEmpty())
    }
}
