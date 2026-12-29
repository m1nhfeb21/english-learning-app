package com.example.laptrinhungdungdidong.ui.profile

import android.Manifest
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.laptrinhungdungdidong.utils.AvatarHelper
import com.example.laptrinhungdungdidong.utils.AvatarUploader
import com.example.laptrinhungdungdidong.utils.DailyReminderScheduler
import java.util.Locale
import java.util.TimeZone
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.models.UserUpdateRequest
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.FragmentProfileBinding
import com.example.laptrinhungdungdidong.ui.auth.LoginActivity
import kotlinx.coroutines.launch

class ProfileFragment : Fragment() {

    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!

    private lateinit var sessionManager: SessionManager

    private val selectAvatar = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) uploadSelectedAvatar(uri)
    }

    private var pendingTestReminder = false
    private var pendingReminderTime: Pair<Int, Int>? = null
    private var updatingReminderUi = false
    private val requestNotifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (pendingTestReminder) {
                pendingTestReminder = false
                val posted = DailyReminderScheduler.sendTestReminder(requireContext())
                Toast.makeText(
                    requireContext(),
                    if (posted) "Đã gửi thông báo nhắc học thử!" else "Thông báo đang bị tắt trong cài đặt thiết bị.",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                val ctx = requireContext()
                val (h, m) = pendingReminderTime ?: (DailyReminderScheduler.getHour(ctx) to DailyReminderScheduler.getMinute(ctx))
                pendingReminderTime = null
                applyAndScheduleReminder(h, m)
            }
        } else {
            pendingTestReminder = false
            pendingReminderTime = null
            updatingReminderUi = true
            try {
                binding.swDailyReminder.isChecked = false
            } finally {
                updatingReminderUi = false
            }
            Toast.makeText(requireContext(), "Cần cấp quyền thông báo để nhắc học", Toast.LENGTH_SHORT).show()
        }
    }


    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        sessionManager = SessionManager(requireContext())
        loadUserData()
        setupListeners()
        binding.btnEditProfile.setOnClickListener { selectAvatar.launch("image/*") }
        binding.ivUserAvatar.setOnClickListener { selectAvatar.launch("image/*") }
        val openTree = View.OnClickListener {
            startActivity(Intent(requireContext(), com.example.laptrinhungdungdidong.ui.tree.StudyTreeActivity::class.java).apply {
                putExtra(com.example.laptrinhungdungdidong.ui.tree.StudyTreeActivity.EXTRA_SESSION_XP, lastSessionXp)
            })
        }
        binding.btnStatStreak.setOnClickListener(openTree)
        binding.btnStatXp.setOnClickListener(openTree)
        binding.tvProfileStreak.setOnClickListener(openTree)
    }

    private var lastSessionXp = 0

    override fun onResume() {
        super.onResume()
        context?.let { DailyReminderScheduler.rescheduleIfEnabled(it) }
        loadUserData()
        if (_binding != null) {
            val enabled = com.example.laptrinhungdungdidong.utils.UiPreferences.isCatEnabled(requireContext())
            binding.swRoamingCat.isChecked = enabled
            refreshReminderUi()
        }
    }

    private fun refreshReminderUi() {
        val b = _binding ?: return
        val ctx = context ?: return
        val enabled = DailyReminderScheduler.isEnabled(ctx)
        val hour = DailyReminderScheduler.getHour(ctx)
        val minute = DailyReminderScheduler.getMinute(ctx)
        val days = DailyReminderScheduler.getDaysOfWeek(ctx)
        updatingReminderUi = true
        try {
            b.tvReminderTime.text = DailyReminderScheduler.formatTime(hour, minute)
            b.swDailyReminder.isChecked = enabled
            b.tvReminderSummary.text = if (enabled) {
                "${DailyReminderScheduler.formatDaysSummary(days)} · Chạm để tùy chỉnh"
            } else {
                "Đang tắt · Chạm để tùy chỉnh"
            }
        } finally {
            updatingReminderUi = false
        }
    }

    private fun loadUserData() {
        val user = sessionManager.getUser()
        if (user != null) {
            binding.tvFullName.text = user.fullName ?: "Người học"
            binding.tvEmail.text = user.email ?: ""
            AvatarHelper.load(user.id, binding.ivUserAvatar, viewLifecycleOwner.lifecycleScope)
            val streak = user.currentStreak ?: 0
            binding.tvProfileStreak.text = "$streak ngày"
            binding.tvStreakCount.text = "$streak"

            if (!sessionManager.isDemoMode() && com.example.laptrinhungdungdidong.data.aws.SessionStore.isSignedIn(requireContext())) {
                val appCtx = context?.applicationContext
                com.example.laptrinhungdungdidong.data.aws.SessionStore.withFreshToken(requireContext()) { idToken ->
                    com.example.laptrinhungdungdidong.data.aws.CloudApi().getStreaks(
                        idToken,
                        object : com.example.laptrinhungdungdidong.data.aws.CloudApi.JsonCallback {
                            override fun onSuccess(body: org.json.JSONObject) {
                                val cloudStreak = body.optInt("currentStreak", streak)
                                sessionManager.saveUser(user.copy(currentStreak = cloudStreak))
                                val rem = body.optJSONObject("reminder")
                                val syncedReminder = if (rem != null && appCtx != null) {
                                    val enabled = rem.optBoolean("enabled", DailyReminderScheduler.isEnabled(appCtx))
                                    val hour = rem.optInt("hour", DailyReminderScheduler.getHour(appCtx)).coerceIn(0, 23)
                                    val minute = rem.optInt("minute", DailyReminderScheduler.getMinute(appCtx)).coerceIn(0, 59)
                                    if (DailyReminderScheduler.applyCloudSettings(appCtx, enabled, hour, minute)) {
                                        Triple(enabled, hour, minute)
                                    } else {
                                        null
                                    }
                                } else {
                                    null
                                }
                                activity?.runOnUiThread {
                                    val b = _binding ?: return@runOnUiThread
                                    b.tvProfileStreak.text = "$cloudStreak ngày"
                                    b.tvStreakCount.text = "$cloudStreak"
                                    if (syncedReminder != null) {
                                        refreshReminderUi()
                                    }
                                }
                            }
                            override fun onError(code: Int, message: String) {}
                        }
                    )
                }
            }

            val limit = user.dailyNewCardsLimit ?: 20
            binding.sbDailyLimit.progress = limit
            binding.tvDailyCardLimit.text = "$limit thẻ/ngày"
            binding.swAutoAudio.isChecked = user.autoPlayAudio ?: true

            // Fetch user cards/sessions to calculate real stats
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val sessionsRes = ApiClient.service.getSessionsByUserId(user.id)
                    if (sessionsRes.isSuccessful && sessionsRes.body() != null && sessionsRes.body()!!.isNotEmpty()) {
                        val sessions = sessionsRes.body()!!
                        val totalMastered = sessions.sumOf { it.correctCards }
                        lastSessionXp = totalMastered * 10
                        val totalXp = com.example.laptrinhungdungdidong.data.learning.LearningStore.computeTotalXp(requireContext(), lastSessionXp)
                        binding.tvMasteredStat.text = "$totalMastered"
                        binding.tvXpStat.text = "$totalXp XP"
                    } else {
                        lastSessionXp = 0
                        val totalXp = com.example.laptrinhungdungdidong.data.learning.LearningStore.computeTotalXp(requireContext(), 0)
                        binding.tvMasteredStat.text = "0"
                        binding.tvXpStat.text = "$totalXp XP"
                    }
                } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                    lastSessionXp = 0
                    val totalXp = com.example.laptrinhungdungdidong.data.learning.LearningStore.computeTotalXp(requireContext(), 0)
                    binding.tvMasteredStat.text = "0"
                    binding.tvXpStat.text = "$totalXp XP"
                }
            }

            // Refresh real saved card count and offline cache label
            viewLifecycleOwner.lifecycleScope.launch {
                val ctx = context ?: return@launch
                val scannedCount = com.example.laptrinhungdungdidong.data.learning.LearningStore.getScannedWords(ctx).size
                val cardCount = try {
                    ApiClient.service.getAllCards().body()?.size ?: 0
                } catch (_: Exception) {
                    0
                }
                val totalSaved = cardCount + scannedCount
                val b = _binding ?: return@launch
                b.tvSavedDecksBadge.text = "$totalSaved thẻ ›"
                val offlineEnabled = com.example.laptrinhungdungdidong.utils.UiPreferences.isOfflineCacheEnabled(ctx)
                b.tvOfflineCacheSub.text = if (offlineEnabled) {
                    "Đã lưu cục bộ $totalSaved từ vựng để ôn ngoại tuyến"
                } else {
                    "Đang tắt lưu đệm ngoại tuyến"
                }
            }
        }
    }

    private fun setupListeners() {
        // Daily Limit SeekBar & Stepper
        binding.sbDailyLimit.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = progress.coerceAtLeast(5)
                binding.tvDailyCardLimit.text = "$value thẻ/ngày"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                saveSettings()
            }
        })

        binding.btnDecreaseLimit.setOnClickListener {
            val curr = binding.sbDailyLimit.progress
            if (curr > 5) {
                binding.sbDailyLimit.progress = curr - 5
                saveSettings()
            }
        }

        binding.btnIncreaseLimit.setOnClickListener {
            val curr = binding.sbDailyLimit.progress
            if (curr < 50) {
                binding.sbDailyLimit.progress = curr + 5
                saveSettings()
            }
        }

        binding.swAutoAudio.setOnCheckedChangeListener { _, _ ->
            saveSettings()
        }

        val ctx = requireContext()
        refreshReminderUi()

        parentFragmentManager.setFragmentResultListener(
            com.example.laptrinhungdungdidong.ui.common.ReminderSettingsBottomSheet.RESULT_KEY,
            viewLifecycleOwner
        ) { _, _ ->
            refreshReminderUi()
        }

        binding.rowDailyReminder.setOnClickListener {
            com.example.laptrinhungdungdidong.ui.common.ReminderSettingsBottomSheet.show(parentFragmentManager)
        }

        binding.swDailyReminder.setOnCheckedChangeListener { _, checked ->
            if (updatingReminderUi) return@setOnCheckedChangeListener
            val h = DailyReminderScheduler.getHour(ctx)
            val m = DailyReminderScheduler.getMinute(ctx)
            if (checked) {
                applyAndScheduleReminder(h, m)
            } else {
                DailyReminderScheduler.save(ctx, false, h, m)
                syncReminderToAws(ctx, false, h, m)
                refreshReminderUi()
                Toast.makeText(ctx, "Đã tắt nhắc học", Toast.LENGTH_SHORT).show()
            }
        }

        binding.tvReminderTime.setOnClickListener {
            TimePickerDialog(
                ctx,
                { _, selectedHour, selectedMinute ->
                    applyAndScheduleReminder(selectedHour, selectedMinute)
                },
                DailyReminderScheduler.getHour(ctx),
                DailyReminderScheduler.getMinute(ctx),
                true
            ).show()
        }

        binding.btnTestReminder.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingTestReminder = true
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                val posted = DailyReminderScheduler.sendTestReminder(ctx)
                Toast.makeText(
                    ctx,
                    if (posted) "Đã gửi thông báo nhắc học thử!" else "Thông báo đang bị tắt trong cài đặt thiết bị.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        // Segmented direction controls (persisted in UiPreferences)
        val applyDirectionStyle = { direction: String ->
            val enVi = direction != com.example.laptrinhungdungdidong.utils.UiPreferences.DIRECTION_VI_EN
            binding.btnDirectionEnVi.setBackgroundResource(if (enVi) R.drawable.bg_rounded_card else 0)
            binding.btnDirectionEnVi.setTextColor(resources.getColor(if (enVi) R.color.primary else R.color.text_secondary, null))
            binding.btnDirectionEnVi.setTypeface(null, if (enVi) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)

            binding.btnDirectionViEn.setBackgroundResource(if (!enVi) R.drawable.bg_rounded_card else 0)
            binding.btnDirectionViEn.setTextColor(resources.getColor(if (!enVi) R.color.primary else R.color.text_secondary, null))
            binding.btnDirectionViEn.setTypeface(null, if (!enVi) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
        applyDirectionStyle(com.example.laptrinhungdungdidong.utils.UiPreferences.getStudyDirection(ctx))

        binding.btnDirectionEnVi.setOnClickListener {
            com.example.laptrinhungdungdidong.utils.UiPreferences.setStudyDirection(
                ctx,
                com.example.laptrinhungdungdidong.utils.UiPreferences.DIRECTION_EN_VI
            )
            applyDirectionStyle(com.example.laptrinhungdungdidong.utils.UiPreferences.DIRECTION_EN_VI)
        }

        binding.btnDirectionViEn.setOnClickListener {
            com.example.laptrinhungdungdidong.utils.UiPreferences.setStudyDirection(
                ctx,
                com.example.laptrinhungdungdidong.utils.UiPreferences.DIRECTION_VI_EN
            )
            applyDirectionStyle(com.example.laptrinhungdungdidong.utils.UiPreferences.DIRECTION_VI_EN)
        }

        // Font family: Inter / Manrope / System (live switch)
        val familyButtons = listOf(
            binding.btnFontFamilyInter to com.example.laptrinhungdungdidong.utils.UiPreferences.FONT_INTER,
            binding.btnFontFamilyManrope to com.example.laptrinhungdungdidong.utils.UiPreferences.FONT_MANROPE,
            binding.btnFontFamilySystem to com.example.laptrinhungdungdidong.utils.UiPreferences.FONT_SYSTEM
        )
        val applyFamilyStyle = { activeKey: String ->
            familyButtons.forEach { (btn, key) ->
                val active = key == activeKey
                btn.setBackgroundResource(if (active) R.drawable.bg_rounded_card else 0)
                btn.setTextColor(resources.getColor(if (active) R.color.primary else R.color.text_secondary, null))
                btn.setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
        }
        applyFamilyStyle(com.example.laptrinhungdungdidong.utils.UiPreferences.getFontFamily(ctx))
        familyButtons.forEach { (btn, key) ->
            btn.setOnClickListener {
                val current = com.example.laptrinhungdungdidong.utils.UiPreferences.getFontFamily(ctx)
                if (current == key) return@setOnClickListener
                com.example.laptrinhungdungdidong.utils.UiPreferences.setFontFamily(ctx, key)
                applyFamilyStyle(key)
                val label = when (key) {
                    com.example.laptrinhungdungdidong.utils.UiPreferences.FONT_MANROPE -> "Manrope"
                    com.example.laptrinhungdungdidong.utils.UiPreferences.FONT_SYSTEM -> "Hệ thống"
                    else -> "Inter"
                }
                Toast.makeText(ctx, "Đã đổi kiểu chữ sang $label", Toast.LENGTH_SHORT).show()
                requireActivity().recreate()
            }
        }

        // Font size S M L (app-wide live scaling)
        val fontButtons = listOf(
            binding.btnFontS to com.example.laptrinhungdungdidong.utils.UiPreferences.SIZE_SMALL,
            binding.btnFontM to com.example.laptrinhungdungdidong.utils.UiPreferences.SIZE_MEDIUM,
            binding.btnFontL to com.example.laptrinhungdungdidong.utils.UiPreferences.SIZE_LARGE
        )
        val applySizeStyle = { activeKey: String ->
            fontButtons.forEach { (btn, key) ->
                val active = key == activeKey
                btn.setBackgroundResource(if (active) R.drawable.bg_rounded_card else 0)
                btn.setTextColor(resources.getColor(if (active) R.color.primary else R.color.text_secondary, null))
                btn.setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
        }
        applySizeStyle(com.example.laptrinhungdungdidong.utils.UiPreferences.getFontSize(ctx))
        fontButtons.forEach { (btn, key) ->
            btn.setOnClickListener {
                val current = com.example.laptrinhungdungdidong.utils.UiPreferences.getFontSize(ctx)
                if (current == key) return@setOnClickListener
                com.example.laptrinhungdungdidong.utils.UiPreferences.setFontSize(ctx, key)
                applySizeStyle(key)
                val label = when (key) {
                    com.example.laptrinhungdungdidong.utils.UiPreferences.SIZE_SMALL -> "Nhỏ"
                    com.example.laptrinhungdungdidong.utils.UiPreferences.SIZE_LARGE -> "Lớn"
                    else -> "Vừa"
                }
                Toast.makeText(ctx, "Đã đổi cỡ chữ: $label", Toast.LENGTH_SHORT).show()
                requireActivity().recreate()
            }
        }

        // Roaming black cat companion toggle
        binding.swRoamingCat.isChecked = com.example.laptrinhungdungdidong.utils.UiPreferences.isCatEnabled(ctx)
        binding.swRoamingCat.setOnCheckedChangeListener { _, checked ->
            if (com.example.laptrinhungdungdidong.utils.UiPreferences.isCatEnabled(ctx) != checked) {
                com.example.laptrinhungdungdidong.utils.UiPreferences.setCatEnabled(ctx, checked)
                (activity as? com.example.laptrinhungdungdidong.MainActivity)?.refreshRoamingCat()
            }
        }

        // Saved decks shortcut -> switch to Từ vựng tab
        binding.btnSavedDecksRow.setOnClickListener {
            (activity as? com.example.laptrinhungdungdidong.MainActivity)
                ?.findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottom_navigation)
                ?.selectedItemId = R.id.nav_decks
        }

        // Offline cache toggle
        binding.swOfflineCache.isChecked = com.example.laptrinhungdungdidong.utils.UiPreferences.isOfflineCacheEnabled(ctx)
        binding.swOfflineCache.setOnCheckedChangeListener { _, checked ->
            com.example.laptrinhungdungdidong.utils.UiPreferences.setOfflineCacheEnabled(ctx, checked)
            val scannedCount = com.example.laptrinhungdungdidong.data.learning.LearningStore.getScannedWords(ctx).size
            binding.tvOfflineCacheSub.text = if (checked) {
                "Lưu từ vựng để ôn không cần mạng ($scannedCount từ quét)"
            } else {
                "Đang tắt lưu đệm ngoại tuyến"
            }
        }

        // Support & Feedback screen
        binding.btnSupport.setOnClickListener {
            startActivity(Intent(requireContext(), SupportFeedbackActivity::class.java))
        }

        // App version & About dialog
        binding.btnAppVersion.setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Về EngBetter ${com.example.laptrinhungdungdidong.data.learning.SupportFeedbackStore.APP_VERSION}")
                .setMessage("Ứng dụng học tiếng Anh tích hợp ôn tập lặp lại ngắt quãng (SRS), quét từ vựng qua Camera, luyện nghe - nói - điền từ - viết và theo dõi chuỗi ngày học.")
                .setPositiveButton("Trợ giúp & Góp ý") { _, _ ->
                    startActivity(Intent(requireContext(), SupportFeedbackActivity::class.java))
                }
                .setNegativeButton("Đóng", null)
                .show()
        }

        // Logout
        binding.btnLogout.setOnClickListener {
            DailyReminderScheduler.cancel(requireContext())
            sessionManager.logout()
            Toast.makeText(requireContext(), "Đã đăng xuất tài khoản", Toast.LENGTH_SHORT).show()
            val intent = Intent(requireContext(), LoginActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            startActivity(intent)
        }
    }

    private fun uploadSelectedAvatar(uri: Uri) {
        val user = sessionManager.getUser() ?: return
        val context = requireContext().applicationContext
        binding.btnEditProfile.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val saved = AvatarUploader.upload(context, user.id, uri)
                if (saved) {
                    Toast.makeText(requireContext(), "Đã đổi ảnh đại diện!", Toast.LENGTH_SHORT).show()
                    AvatarHelper.load(user.id, binding.ivUserAvatar, viewLifecycleOwner.lifecycleScope)
                } else {
                    Toast.makeText(requireContext(), "Lưu ảnh không thành công", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Toast.makeText(requireContext(), "Lỗi ảnh: " + (e.message ?: "Không thể tải ảnh"), Toast.LENGTH_LONG).show()
            } finally {
                if (_binding != null) binding.btnEditProfile.isEnabled = true
            }
        }
    }

    private fun applyAndScheduleReminder(hour: Int, minute: Int) {
        val ctx = context ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingTestReminder = false
            pendingReminderTime = hour to minute
            requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        val exact = DailyReminderScheduler.save(ctx, true, hour, minute)
        syncReminderToAws(ctx, true, hour, minute)
        val formatted = DailyReminderScheduler.formatTime(hour, minute)
        refreshReminderUi()
        Toast.makeText(ctx, "Đã bật nhắc học lúc $formatted", Toast.LENGTH_SHORT).show()

        if (!exact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AlertDialog.Builder(ctx)
                .setTitle("Cho phép báo thức đúng giờ")
                .setMessage("Để thông báo nhắc học nổ đúng phút đã hẹn (kể cả khi tắt màn hình), hãy bật quyền \"Báo thức & lời nhắc\" cho EngBetter.")
                .setPositiveButton("Mở cài đặt") { _, _ ->
                    try {
                        startActivity(DailyReminderScheduler.buildExactAlarmSettingsIntent(ctx))
                    } catch (_: Exception) {
                        Toast.makeText(ctx, "Không mở được cài đặt báo thức trên thiết bị này.", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Để sau", null)
                .show()
        }
    }

    private fun syncReminderToAws(ctx: android.content.Context, enabled: Boolean, hour: Int, minute: Int) {
        if (sessionManager.isDemoMode() || !com.example.laptrinhungdungdidong.data.aws.SessionStore.isSignedIn(ctx)) return
        val tz = TimeZone.getDefault().id.ifBlank { "Asia/Ho_Chi_Minh" }
        com.example.laptrinhungdungdidong.data.aws.SessionStore.withFreshToken(ctx) { idToken ->
            com.example.laptrinhungdungdidong.data.aws.CloudApi().updateReminder(
                idToken, enabled, hour, minute, tz,
                object : com.example.laptrinhungdungdidong.data.aws.CloudApi.JsonCallback {
                    override fun onSuccess(body: org.json.JSONObject) {}
                    override fun onError(code: Int, message: String) {}
                }
            )
        }
    }

    private fun saveSettings() {
        val user = sessionManager.getUser() ?: return
        val newLimit = binding.sbDailyLimit.progress.coerceAtLeast(5)
        val autoAudio = binding.swAutoAudio.isChecked

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val req = UserUpdateRequest(
                    dailyNewCardsLimit = newLimit,
                    autoPlayAudio = autoAudio
                )
                val res = ApiClient.service.updateUser(user.id, req)
                if (res.isSuccessful && res.body() != null) {
                    sessionManager.saveUser(res.body()!!)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e}
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
