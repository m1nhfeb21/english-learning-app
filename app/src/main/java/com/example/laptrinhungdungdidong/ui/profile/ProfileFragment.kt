package com.example.laptrinhungdungdidong.ui.profile

import android.Manifest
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
    private var updatingReminderUi = false
    private val requestNotifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (pendingTestReminder) {
                pendingTestReminder = false
                DailyReminderScheduler.sendTestReminder(requireContext())
                Toast.makeText(requireContext(), "Đã gửi thông báo nhắc học thử!", Toast.LENGTH_SHORT).show()
            } else {
                val ctx = requireContext()
                val h = DailyReminderScheduler.getHour(ctx)
                val m = DailyReminderScheduler.getMinute(ctx)
                DailyReminderScheduler.save(ctx, true, h, m)
                syncReminderToAws(ctx, true, h, m)
                Toast.makeText(ctx, "Đã bật nhắc học lúc ${String.format(Locale.US, "%02d:%02d", h, m)}", Toast.LENGTH_SHORT).show()
            }
        } else {
            pendingTestReminder = false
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
        loadUserData()
    }

    private fun loadUserData() {
        val user = sessionManager.getUser()
        if (user != null) {
            binding.tvFullName.text = user.fullName ?: "Hoàng Minh"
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
                                    DailyReminderScheduler.applyCloudSettings(appCtx, enabled, hour, minute)
                                    Triple(enabled, hour, minute)
                                } else {
                                    null
                                }
                                activity?.runOnUiThread {
                                    val b = _binding ?: return@runOnUiThread
                                    b.tvProfileStreak.text = "$cloudStreak ngày"
                                    b.tvStreakCount.text = "$cloudStreak"
                                    if (syncedReminder != null) {
                                        val (enabled, hour, minute) = syncedReminder
                                        updatingReminderUi = true
                                        try {
                                            b.tvReminderTime.text = String.format(Locale.US, "%02d:%02d", hour, minute)
                                            b.swDailyReminder.isChecked = enabled
                                        } finally {
                                            updatingReminderUi = false
                                        }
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
        val hour = DailyReminderScheduler.getHour(ctx)
        val minute = DailyReminderScheduler.getMinute(ctx)
        binding.tvReminderTime.text = String.format(Locale.US, "%02d:%02d", hour, minute)
        binding.swDailyReminder.isChecked = DailyReminderScheduler.isEnabled(ctx)

        binding.swDailyReminder.setOnCheckedChangeListener { _, checked ->
            if (updatingReminderUi) return@setOnCheckedChangeListener
            val h = DailyReminderScheduler.getHour(ctx)
            val m = DailyReminderScheduler.getMinute(ctx)
            if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingTestReminder = false
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                DailyReminderScheduler.save(ctx, checked, h, m)
                syncReminderToAws(ctx, checked, h, m)
                Toast.makeText(ctx, if (checked) "Đã bật nhắc học lúc ${String.format(Locale.US, "%02d:%02d", h, m)}" else "Đã tắt nhắc học", Toast.LENGTH_SHORT).show()
            }
        }

        binding.tvReminderTime.setOnClickListener {
            TimePickerDialog(
                ctx,
                { _, selectedHour, selectedMinute ->
                    binding.tvReminderTime.text = String.format(Locale.US, "%02d:%02d", selectedHour, selectedMinute)
                    DailyReminderScheduler.save(ctx, binding.swDailyReminder.isChecked, selectedHour, selectedMinute)
                    syncReminderToAws(ctx, binding.swDailyReminder.isChecked, selectedHour, selectedMinute)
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
                DailyReminderScheduler.sendTestReminder(ctx)
                Toast.makeText(ctx, "Đã gửi thông báo nhắc học thử!", Toast.LENGTH_SHORT).show()
            }
        }

        // Segmented direction controls
        binding.btnDirectionEnVi.setOnClickListener {
            binding.btnDirectionEnVi.setBackgroundResource(R.drawable.bg_rounded_card)
            binding.btnDirectionEnVi.setTextColor(resources.getColor(R.color.primary, null))
            binding.btnDirectionViEn.setBackgroundResource(0)
            binding.btnDirectionViEn.setTextColor(resources.getColor(R.color.text_secondary, null))
        }

        binding.btnDirectionViEn.setOnClickListener {
            binding.btnDirectionViEn.setBackgroundResource(R.drawable.bg_rounded_card)
            binding.btnDirectionViEn.setTextColor(resources.getColor(R.color.primary, null))
            binding.btnDirectionEnVi.setBackgroundResource(0)
            binding.btnDirectionEnVi.setTextColor(resources.getColor(R.color.text_secondary, null))
        }

        // Font size S M L
        val fontButtons = listOf(binding.btnFontS, binding.btnFontM, binding.btnFontL)
        fontButtons.forEach { btn ->
            btn.setOnClickListener { selected ->
                fontButtons.forEach { b ->
                    if (b == selected) {
                        b.setBackgroundResource(R.drawable.bg_rounded_card)
                        b.setTextColor(resources.getColor(R.color.primary, null))
                    } else {
                        b.setBackgroundResource(0)
                        b.setTextColor(resources.getColor(R.color.text_secondary, null))
                    }
                }
            }
        }

        // Logout
        binding.btnLogout.setOnClickListener {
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

    private fun syncReminderToAws(ctx: android.content.Context, enabled: Boolean, hour: Int, minute: Int) {
        if (sessionManager.isDemoMode() || !com.example.laptrinhungdungdidong.data.aws.SessionStore.isSignedIn(ctx)) return
        com.example.laptrinhungdungdidong.data.aws.SessionStore.withFreshToken(ctx) { idToken ->
            com.example.laptrinhungdungdidong.data.aws.CloudApi().updateReminder(
                idToken, enabled, hour, minute, "Asia/Ho_Chi_Minh",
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
