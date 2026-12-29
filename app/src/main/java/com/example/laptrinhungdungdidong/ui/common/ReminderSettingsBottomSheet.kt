package com.example.laptrinhungdungdidong.ui.common

import android.Manifest
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.DialogReminderSettingsBinding
import com.example.laptrinhungdungdidong.utils.DailyReminderScheduler
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

class ReminderSettingsBottomSheet : BottomSheetDialogFragment() {

    private var _binding: DialogReminderSettingsBinding? = null
    private val binding get() = _binding!!

    private var selectedHour: Int = 20
    private var selectedMinute: Int = 0
    private val selectedDays: MutableSet<Int> = mutableSetOf()
    private var pendingAction: PendingAction = PendingAction.NONE

    private enum class PendingAction { NONE, SAVE, TEST }

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val ctx = context ?: return@registerForActivityResult
            val action = pendingAction
            pendingAction = PendingAction.NONE
            if (granted) {
                when (action) {
                    PendingAction.SAVE -> commitAndDismiss(ctx)
                    PendingAction.TEST -> fireTestNotification(ctx)
                    PendingAction.NONE -> Unit
                }
            } else {
                if (action == PendingAction.SAVE) {
                    binding.swSheetReminderEnabled.isChecked = false
                    updatePreviewStatus()
                }
                Toast.makeText(
                    ctx,
                    "Cần cấp quyền thông báo trong Cài đặt để nhận nhắc học hằng ngày.",
                    Toast.LENGTH_LONG
                ).show()
                openAppNotificationSettings(ctx)
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogReminderSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()

        selectedHour = DailyReminderScheduler.getHour(ctx)
        selectedMinute = DailyReminderScheduler.getMinute(ctx)
        selectedDays.clear()
        selectedDays.addAll(DailyReminderScheduler.getDaysOfWeek(ctx))

        binding.swSheetReminderEnabled.isChecked = DailyReminderScheduler.isEnabled(ctx)
        binding.swSheetSkipStudied.isChecked = DailyReminderScheduler.isSkipIfStudiedToday(ctx)
        binding.etSheetCustomMessage.setText(DailyReminderScheduler.getCustomMessage(ctx))

        setupTimePickerControls()
        setupDayChips()
        setupExactAlarmHint()

        binding.swSheetReminderEnabled.setOnCheckedChangeListener { _, _ ->
            updatePreviewStatus()
            updateExactAlarmHintVisibility()
        }

        binding.btnSheetSaveReminder.setOnClickListener {
            if (binding.swSheetReminderEnabled.isChecked && needsNotificationPermission(ctx)) {
                pendingAction = PendingAction.SAVE
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                commitAndDismiss(ctx)
            }
        }

        binding.btnSheetTestReminder.setOnClickListener {
            if (needsNotificationPermission(ctx)) {
                pendingAction = PendingAction.TEST
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                fireTestNotification(ctx)
            }
        }

        updateTimeDisplay()
        updateDayChipStyles()
        updatePreviewStatus()
        updateExactAlarmHintVisibility()
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            updateExactAlarmHintVisibility()
        }
    }

    private fun setupTimePickerControls() {
        val openPicker = View.OnClickListener {
            TimePickerDialog(
                requireContext(),
                { _, hourOfDay, minute ->
                    selectedHour = hourOfDay
                    selectedMinute = minute
                    if (!binding.swSheetReminderEnabled.isChecked) {
                        binding.swSheetReminderEnabled.isChecked = true
                    }
                    updateTimeDisplay()
                    updatePreviewStatus()
                },
                selectedHour,
                selectedMinute,
                true
            ).show()
        }
        binding.btnSheetPickTime.setOnClickListener(openPicker)
        binding.tvSheetReminderTime.setOnClickListener(openPicker)

        val presets = listOf(
            binding.chipTimeMorning to (7 to 30),
            binding.chipTimeNoon to (12 to 30),
            binding.chipTimeEvening to (20 to 0),
            binding.chipTimeNight to (21 to 30)
        )
        presets.forEach { (chip, hm) ->
            chip.setOnClickListener {
                selectedHour = hm.first
                selectedMinute = hm.second
                if (!binding.swSheetReminderEnabled.isChecked) {
                    binding.swSheetReminderEnabled.isChecked = true
                }
                updateTimeDisplay()
                updatePreviewStatus()
            }
        }
    }

    private fun dayChipPairs(): List<Pair<TextView, Int>> = listOf(
        binding.dayMon to Calendar.MONDAY,
        binding.dayTue to Calendar.TUESDAY,
        binding.dayWed to Calendar.WEDNESDAY,
        binding.dayThu to Calendar.THURSDAY,
        binding.dayFri to Calendar.FRIDAY,
        binding.daySat to Calendar.SATURDAY,
        binding.daySun to Calendar.SUNDAY
    )

    private fun setupDayChips() {
        dayChipPairs().forEach { (chip, dayConst) ->
            chip.setOnClickListener {
                if (dayConst in selectedDays) {
                    if (selectedDays.size <= 1) {
                        Toast.makeText(requireContext(), "Cần chọn ít nhất 1 ngày trong tuần", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    selectedDays.remove(dayConst)
                } else {
                    selectedDays.add(dayConst)
                }
                updateDayChipStyles()
                updatePreviewStatus()
            }
        }
    }

    private fun updateTimeDisplay() {
        binding.tvSheetReminderTime.text = DailyReminderScheduler.formatTime(selectedHour, selectedMinute)
        val presets = listOf(
            binding.chipTimeMorning to (7 to 30),
            binding.chipTimeNoon to (12 to 30),
            binding.chipTimeEvening to (20 to 0),
            binding.chipTimeNight to (21 to 30)
        )
        presets.forEach { (chip, hm) ->
            val active = selectedHour == hm.first && selectedMinute == hm.second
            chip.setBackgroundResource(if (active) R.drawable.bg_burgundy_button else R.drawable.bg_pill_blue)
            chip.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (active) R.color.white else R.color.text_secondary
                )
            )
        }
    }

    private fun updateDayChipStyles() {
        val ctx = requireContext()
        dayChipPairs().forEach { (chip, dayConst) ->
            val active = dayConst in selectedDays
            chip.setBackgroundResource(if (active) R.drawable.bg_burgundy_button else R.drawable.bg_pill_blue)
            chip.setTextColor(
                ContextCompat.getColor(ctx, if (active) R.color.white else R.color.text_secondary)
            )
        }
        binding.tvSheetDaysSummary.text = DailyReminderScheduler.formatDaysSummary(selectedDays)
    }

    private fun updatePreviewStatus() {
        if (!binding.swSheetReminderEnabled.isChecked) {
            binding.tvNextReminderStatus.text = "Đang tắt thông báo nhắc học"
            binding.tvNextReminderStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted))
        } else {
            val summary = DailyReminderScheduler.formatNextTriggerSummary(selectedHour, selectedMinute, selectedDays)
            binding.tvNextReminderStatus.text = "Nhắc tiếp theo: $summary"
            binding.tvNextReminderStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.primary))
        }
    }

    private fun setupExactAlarmHint() {
        binding.btnOpenExactAlarmSettings.setOnClickListener {
            val intent = DailyReminderScheduler.buildExactAlarmSettingsIntent(requireContext())
            try {
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(requireContext(), "Không thể mở cài đặt báo thức hệ thống", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnOpenBatterySettings.setOnClickListener {
            val intent = DailyReminderScheduler.buildBatteryOptimizationSettingsIntent(requireContext())
            try {
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(requireContext(), "Không thể mở cài đặt tối ưu pin", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateExactAlarmHintVisibility() {
        val ctx = requireContext()
        val enabled = binding.swSheetReminderEnabled.isChecked
        binding.layoutBackgroundStatus.visibility = if (enabled) View.VISIBLE else View.GONE

        val showExact = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            enabled &&
            !DailyReminderScheduler.canScheduleExactAlarms(ctx)
        binding.layoutExactAlarmHint.visibility = if (showExact) View.VISIBLE else View.GONE

        val showBattery = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            enabled &&
            !DailyReminderScheduler.isIgnoringBatteryOptimizations(ctx)
        binding.layoutBatteryHint.visibility = if (showBattery) View.VISIBLE else View.GONE
    }

    private fun commitAndDismiss(ctx: Context) {
        val enabled = binding.swSheetReminderEnabled.isChecked
        val skipStudied = binding.swSheetSkipStudied.isChecked
        val customMessage = binding.etSheetCustomMessage.text?.toString().orEmpty().trim()

        DailyReminderScheduler.save(
            context = ctx,
            enabled = enabled,
            hour = selectedHour,
            minute = selectedMinute,
            daysOfWeek = selectedDays.toSet(),
            skipIfStudiedToday = skipStudied,
            customMessage = customMessage
        )

        syncReminderToAws(ctx, enabled, selectedHour, selectedMinute)

        val msg = if (enabled) {
            val next = DailyReminderScheduler.formatNextTriggerSummary(selectedHour, selectedMinute, selectedDays)
            "Đã bật nhắc học: $next"
        } else {
            "Đã tắt nhắc nhở học hằng ngày"
        }
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

        parentFragmentManager.setFragmentResult(RESULT_KEY, bundleOf(RESULT_UPDATED to true))
        dismiss()
    }

    private fun fireTestNotification(ctx: Context) {
        val previousCustom = DailyReminderScheduler.getCustomMessage(ctx)
        val draftCustom = binding.etSheetCustomMessage.text?.toString().orEmpty().trim()
        val posted = if (draftCustom != previousCustom) {
            val (title, body) = com.example.laptrinhungdungdidong.utils.ReminderReceiver.buildReminderContent(
                firstName = SessionManager(ctx).getUser()?.fullName?.trim()?.split(" ")?.lastOrNull(),
                streak = SessionManager(ctx).getUser()?.currentStreak ?: 0,
                customMessage = draftCustom,
                isTest = true
            )
            com.example.laptrinhungdungdidong.utils.ReminderReceiver.showNotification(ctx.applicationContext, title, body)
        } else {
            DailyReminderScheduler.sendTestReminder(ctx)
        }
        if (posted) {
            Toast.makeText(ctx, "Đã gửi thông báo nhắc học thử!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(ctx, "Thông báo đang bị chặn trong Cài đặt thiết bị.", Toast.LENGTH_LONG).show()
            openAppNotificationSettings(ctx)
        }
    }

    private fun syncReminderToAws(ctx: Context, enabled: Boolean, hour: Int, minute: Int) {
        val sessionManager = SessionManager(ctx)
        if (sessionManager.isDemoMode() || !SessionStore.isSignedIn(ctx)) return
        val tz = TimeZone.getDefault().id.ifBlank { "Asia/Ho_Chi_Minh" }
        SessionStore.withFreshToken(ctx) { idToken ->
            CloudApi().updateReminder(
                idToken, enabled, hour, minute, tz,
                object : CloudApi.JsonCallback {
                    override fun onSuccess(body: JSONObject) {}
                    override fun onError(code: Int, message: String) {}
                }
            )
        }
    }

    private fun needsNotificationPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    private fun openAppNotificationSettings(ctx: Context) {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            }
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "ReminderSettingsBottomSheet"
        const val RESULT_KEY = "reminder_settings_result"
        const val RESULT_UPDATED = "reminder_updated"

        fun show(fragmentManager: FragmentManager) {
            if (fragmentManager.findFragmentByTag(TAG) != null) return
            ReminderSettingsBottomSheet().show(fragmentManager, TAG)
        }
    }
}
