package com.example.laptrinhungdungdidong.ui.tree

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivityStudyTreeBinding
import org.json.JSONObject

class StudyTreeActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private lateinit var binding: ActivityStudyTreeBinding
    private var currentStreakDays: Int = 0
    private var extraSessionXp: Int = 0

    private val milestones = listOf(
        Triple(0, "Hạt mầm", "0 điểm — Bắt đầu hành trình"),
        Triple(1, "Mầm non", "50 điểm — Hình thành thói quen"),
        Triple(2, "Cây con", "150 điểm — Kiên trì mỗi ngày"),
        Triple(3, "Cây trưởng thành", "350 điểm — Vững vàng vốn từ"),
        Triple(4, "Cây nở hoa", "700 điểm — Thành thạo & bền bỉ")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityStudyTreeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.treeRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }

        currentStreakDays = SessionManager(this).getUser()?.currentStreak ?: 0
        extraSessionXp = intent.getIntExtra(EXTRA_SESSION_XP, 0)

        binding.btnWaterTree.setOnClickListener {
            val state = LearningStore.getTreeState(this, currentStreakDays, extraSessionXp)
            if (state.availableDrops <= 0) {
                Toast.makeText(this, "Bạn đã dùng hết giọt nước — học thêm bài để nhận thêm nhé.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (LearningStore.waterTree(this, state.totalEarnedDrops)) {
                binding.studyTreeView.playWaterAnimation()
                Toast.makeText(this, "Đã tưới cây! +15 điểm tăng trưởng", Toast.LENGTH_SHORT).show()
                renderTreeState()
            }
        }

        renderTreeState()
        syncStreakFromCloud()
    }

    private fun syncStreakFromCloud() {
        if (SessionManager(this).isDemoMode() || !SessionStore.isSignedIn(this)) return
        SessionStore.withFreshToken(this) { idToken ->
            CloudApi().getStreaks(idToken, object : CloudApi.JsonCallback {
                override fun onSuccess(body: JSONObject) {
                    val streak = body.optInt("currentStreak", currentStreakDays)
                    runOnUiThread {
                        if (isDestroyed || isFinishing) return@runOnUiThread
                        currentStreakDays = streak
                        val session = SessionManager(this@StudyTreeActivity)
                        session.getUser()?.let { session.saveUser(it.copy(currentStreak = streak)) }
                        renderTreeState()
                    }
                }

                override fun onError(code: Int, message: String) {}
            })
        }
    }

    private fun renderTreeState() {
        val state = LearningStore.getTreeState(this, currentStreakDays, extraSessionXp)
        val info = state.stageInfo

        binding.studyTreeView.setGrowth(info.stageIndex)
        binding.tvTreeStage.text = "Giai đoạn ${info.stageIndex + 1} · ${info.stageNameVi}"
        binding.tvTreeStreak.text = "${state.streakDays}"
        binding.tvTreeXp.text = "${state.totalXp}"
        binding.tvTreePoints.text = "${state.growthPoints}"
        binding.pbTreeGrowth.progress = info.progressPercent

        if (info.stageIndex >= 4) {
            binding.tvTreeNextMilestone.text = "Chúc mừng! Cây của bạn đã nở hoa rực rỡ."
            binding.tvTreeSubtitle.text = "Duy trì chuỗi học để giữ vườn cây luôn xanh tươi."
        } else {
            val remaining = (info.nextStagePoints - state.growthPoints).coerceAtLeast(1)
            val nextName = milestones.getOrNull(info.stageIndex + 1)?.second ?: ""
            binding.tvTreeNextMilestone.text = "Còn $remaining điểm để lên $nextName"
            binding.tvTreeSubtitle.text = "Mỗi ngày học, bài tập hoặc lần tưới cây đều giúp cây lớn lên."
        }

        binding.btnWaterTree.text = if (state.availableDrops > 0) {
            "Tưới cây (+15 điểm · Còn ${state.availableDrops} giọt)"
        } else {
            "Hết giọt nước · Học thêm để nhận nước"
        }
        binding.btnWaterTree.alpha = if (state.availableDrops > 0) 1f else 0.7f

        binding.layoutMilestones.removeAllViews()
        milestones.forEach { (idx, name, desc) ->
            val unlocked = info.stageIndex >= idx
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(6, 12, 6, 12)
            }
            val dot = TextView(this).apply {
                text = if (unlocked) "Đạt" else "Chưa"
                textSize = 10.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.parseColor(if (unlocked) "#167956" else "#94A3B8"))
                setBackgroundResource(if (unlocked) R.drawable.bg_streak_pill else R.drawable.bg_outline_button)
                setPadding(20, 8, 20, 8)
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = 24
                }
            }
            textCol.addView(TextView(this).apply {
                text = name
                textSize = 13.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(getColor(if (unlocked) R.color.text_primary else R.color.text_muted))
            })
            textCol.addView(TextView(this).apply {
                text = desc
                textSize = 11.5f
                setTextColor(getColor(R.color.text_secondary))
            })
            row.addView(dot)
            row.addView(textCol)
            binding.layoutMilestones.addView(row)
        }
    }

    companion object {
        const val EXTRA_SESSION_XP = "extra_session_xp"
    }
}
