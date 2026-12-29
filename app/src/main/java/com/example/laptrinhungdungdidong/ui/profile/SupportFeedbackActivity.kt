package com.example.laptrinhungdungdidong.ui.profile

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.SupportFeedbackStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivitySupportFeedbackBinding
import com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity

class SupportFeedbackActivity : BaseThemedActivity() {

    private lateinit var binding: ActivitySupportFeedbackBinding
    private var selectedCategory: String = SupportFeedbackStore.CATEGORIES.first()
    private var selectedRating: Int = 5

    private val faqs = listOf(
        "Tại sao thông báo nhắc học không nổ đúng giờ?" to
            "Trên Android 12–15, bạn cần bật quyền \"Báo thức & lời nhắc\" cho EngBetter trong cài đặt ứng dụng. Với máy Xiaomi, Oppo hoặc Realme, hãy thêm EngBetter vào danh sách không hạn chế chạy nền.",
        "Làm sao dùng từ đã quét camera để tạo bài tập?" to
            "Nhấn nút Camera ở giữa thanh điều hướng dưới cùng để quét từ vựng từ sách hoặc tài liệu. Sau đó vào \"Tạo bài tập theo độ khó\" hoặc bấm \"Tạo thêm bài tập\" trong Trắc nghiệm, Điền từ, Luyện nghe.",
        "Câu mẫu khi luyện nói có bị che khi ghi âm không?" to
            "Không. App đã hỗ trợ ghi âm trực tiếp ngay trên màn hình và hiển thị câu mẫu ngay trong hộp thoại nhập thủ công để bạn dễ dàng nhìn và đọc theo.",
        "Làm sao ẩn hoặc bật lại bé mèo đồng hành?" to
            "Bạn có thể chạm 2 lần liên tục lên bé mèo để mèo biến mất ngay lập tức, hoặc vào Hồ sơ → bật/tắt mục \"Mèo đồng hành\".",
        "Dữ liệu học tập có đồng bộ giữa các thiết bị không?" to
            "Khi đăng nhập tài khoản, bộ thẻ từ vựng, kết quả luyện tập, chuỗi ngày học và giờ nhắc học được lưu đồng bộ lên tài khoản đám mây của bạn."
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySupportFeedbackBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.supportRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.tvDeviceInfoPreview.text = "${SupportFeedbackStore.APP_VERSION} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

        renderFaqs()
        renderCategoryChips()
        renderRatingStars()
        renderSubmittedHistory()

        binding.btnSubmitFeedback.setOnClickListener { submitFeedback() }
        binding.btnSendEmail.setOnClickListener { openEmailSupport(includeDraft = true) }
        binding.btnEmailSupport.setOnClickListener { openEmailSupport(includeDraft = false) }
        binding.btnCopyDeviceInfo.setOnClickListener { copyDeviceInfo() }
    }

    private fun buildDeviceInfo(): String =
        "EngBetter ${SupportFeedbackStore.APP_VERSION} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | ${Build.MANUFACTURER} ${Build.MODEL}"

    private fun renderFaqs() {
        val density = resources.displayMetrics.density
        binding.layoutFaqContainer.removeAllViews()

        faqs.forEachIndexed { idx, (question, answer) ->
            val itemLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }

            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
                isClickable = true
                isFocusable = true
            }

            val tvQ = TextView(this).apply {
                text = question
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(getColor(R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvToggle = TextView(this).apply {
                text = if (idx == 0) "−" else "+"
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(getColor(R.color.primary))
                setPadding((10 * density).toInt(), 0, (4 * density).toInt(), 0)
            }

            val tvA = TextView(this).apply {
                text = answer
                textSize = 12.5f
                setLineSpacing(4f, 1f)
                setTextColor(getColor(R.color.text_secondary))
                setPadding(0, 0, 0, (12 * density).toInt())
                visibility = if (idx == 0) View.VISIBLE else View.GONE
            }

            header.setOnClickListener {
                val expanded = tvA.visibility == View.VISIBLE
                tvA.visibility = if (expanded) View.GONE else View.VISIBLE
                tvToggle.text = if (expanded) "+" else "−"
            }

            header.addView(tvQ)
            header.addView(tvToggle)
            itemLayout.addView(header)
            itemLayout.addView(tvA)

            if (idx < faqs.lastIndex) {
                itemLayout.addView(
                    View(this).apply {
                        setBackgroundColor(getColor(R.color.surface_stroke))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            (1 * density).toInt().coerceAtLeast(1)
                        )
                    }
                )
            }

            binding.layoutFaqContainer.addView(itemLayout)
        }
    }

    private fun renderCategoryChips() {
        val density = resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (8 * density).toInt()
        binding.layoutCategoryChips.removeAllViews()

        SupportFeedbackStore.CATEGORIES.forEach { category ->
            val active = category == selectedCategory
            val chip = TextView(this).apply {
                text = category
                textSize = 12.5f
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(getColor(if (active) R.color.primary else R.color.text_secondary))
                setBackgroundResource(if (active) R.drawable.bg_streak_pill else R.drawable.bg_outline_button)
                setPadding(padH, padV, padH, padV)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (8 * density).toInt()
                }
                setOnClickListener {
                    selectedCategory = category
                    renderCategoryChips()
                }
            }
            binding.layoutCategoryChips.addView(chip)
        }
    }

    private fun renderRatingStars() {
        val density = resources.displayMetrics.density
        binding.layoutRatingStars.removeAllViews()
        binding.tvRatingLabel.text = SupportFeedbackStore.ratingLabel(selectedRating)

        for (star in 1..5) {
            val active = star <= selectedRating
            val tvStar = TextView(this).apply {
                text = if (active) "★" else "☆"
                textSize = 28f
                setTextColor(Color.parseColor(if (active) "#D97706" else "#CBD5E1"))
                setPadding(0, 0, (8 * density).toInt(), 0)
                isClickable = true
                isFocusable = true
                contentDescription = "$star sao"
                setOnClickListener {
                    selectedRating = star
                    renderRatingStars()
                }
            }
            binding.layoutRatingStars.addView(tvStar)
        }
    }

    private fun submitFeedback() {
        val message = binding.etFeedbackMessage.text?.toString().orEmpty()
        val error = SupportFeedbackStore.validateMessage(message)
        if (error != null) {
            binding.etFeedbackMessage.error = error
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            return
        }

        SupportFeedbackStore.saveFeedback(
            context = this,
            category = selectedCategory,
            rating = selectedRating,
            message = message
        )
        binding.etFeedbackMessage.setText("")
        renderSubmittedHistory()
        Toast.makeText(this, "Cảm ơn bạn! Góp ý đã được ghi nhận.", Toast.LENGTH_SHORT).show()
    }

    private fun openEmailSupport(includeDraft: Boolean) {
        val userEmail = SessionManager(this).getUser()?.email.orEmpty()
        val draft = binding.etFeedbackMessage.text?.toString().orEmpty()
        val subject = SupportFeedbackStore.buildSupportEmailSubject(selectedCategory)
        val body = SupportFeedbackStore.buildSupportEmailBody(
            category = selectedCategory,
            rating = selectedRating,
            message = if (includeDraft && draft.isNotBlank()) draft else "(Nhập nội dung hỗ trợ tại đây)",
            userEmail = userEmail,
            deviceInfo = buildDeviceInfo()
        )

        val mailIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${SupportFeedbackStore.SUPPORT_EMAIL}")
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }

        try {
            startActivity(mailIntent)
        } catch (_: ActivityNotFoundException) {
            copyToClipboard(
                label = "EngBetter Support",
                text = if (includeDraft && draft.isNotBlank()) {
                    "To: ${SupportFeedbackStore.SUPPORT_EMAIL}\nSubject: $subject\n\n$body"
                } else {
                    SupportFeedbackStore.SUPPORT_EMAIL
                }
            )
            Toast.makeText(
                this,
                "Không tìm thấy ứng dụng Email — đã sao chép ${SupportFeedbackStore.SUPPORT_EMAIL}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun copyDeviceInfo() {
        copyToClipboard("EngBetter Device Info", buildDeviceInfo())
        Toast.makeText(this, "Đã sao chép thông tin thiết bị.", Toast.LENGTH_SHORT).show()
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun renderSubmittedHistory() {
        val items = SupportFeedbackStore.getSubmittedFeedback(this)
        if (items.isEmpty()) {
            binding.cardSubmittedHistory.visibility = View.GONE
            return
        }

        binding.cardSubmittedHistory.visibility = View.VISIBLE
        binding.layoutSubmittedHistory.removeAllViews()
        val density = resources.displayMetrics.density

        items.forEachIndexed { idx, item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(
                    (12 * density).toInt(),
                    (10 * density).toInt(),
                    (12 * density).toInt(),
                    (10 * density).toInt()
                )
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F8FAFC"))
                    cornerRadius = 10f * density
                    setStroke((1 * density).toInt().coerceAtLeast(1), getColor(R.color.surface_stroke))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx < items.lastIndex) bottomMargin = (8 * density).toInt()
                }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val tvCat = TextView(this).apply {
                text = item.category
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(getColor(R.color.primary))
                setBackgroundResource(R.drawable.bg_streak_pill)
                setPadding((8 * density).toInt(), (3 * density).toInt(), (8 * density).toInt(), (3 * density).toInt())
            }

            val tvMeta = TextView(this).apply {
                text = "${item.rating}/5 · ${item.createdAtIso}"
                textSize = 11f
                setTextColor(getColor(R.color.text_muted))
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvMsg = TextView(this).apply {
                text = item.message
                textSize = 13f
                setTextColor(getColor(R.color.text_primary))
                setPadding(0, (6 * density).toInt(), 0, (4 * density).toInt())
            }

            val tvStatus = TextView(this).apply {
                text = item.statusLabel
                textSize = 11f
                setTextColor(getColor(R.color.badge_green_text))
                setTypeface(null, Typeface.BOLD)
            }

            topRow.addView(tvCat)
            topRow.addView(tvMeta)
            card.addView(topRow)
            card.addView(tvMsg)
            card.addView(tvStatus)
            binding.layoutSubmittedHistory.addView(card)
        }
    }
}
