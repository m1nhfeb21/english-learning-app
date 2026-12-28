package com.example.laptrinhungdungdidong

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.CognitoAuthApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivityMainBinding
import com.example.laptrinhungdungdidong.ui.auth.LoginActivity
import com.example.laptrinhungdungdidong.ui.decks.DecksFragment
import com.example.laptrinhungdungdidong.ui.history.HistoryFragment
import com.example.laptrinhungdungdidong.ui.home.HomeFragment
import com.example.laptrinhungdungdidong.ui.profile.ProfileFragment
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class MainActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sessionManager: SessionManager
    private var selectedTabId: Int = R.id.nav_home

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sessionManager = SessionManager(this)

        val oauthData = extractOAuthCallback(intent)
        if (oauthData != null) {
            handleOAuthCallback(oauthData)
            return
        }

        if (!sessionManager.isLoggedIn()) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        if (SessionStore.isSignedIn(this) && SessionStore.isTokenExpiringSoon(this)) {
            SessionStore.withFreshToken(this) { }
        }

        initUi(savedInstanceState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val oauthData = extractOAuthCallback(intent)
        if (oauthData != null) {
            handleOAuthCallback(oauthData)
        }
    }

    private fun extractOAuthCallback(intent: Intent?): Uri? {
        val data = intent?.data ?: return null
        return if ("englishlearning" == data.scheme && "auth" == data.host && data.path?.startsWith("/callback") == true) {
            data
        } else null
    }

    private fun handleOAuthCallback(uri: Uri) {
        val code = uri.getQueryParameter("code").orEmpty()
        val state = uri.getQueryParameter("state").orEmpty()
        val expectedState = SessionStore.getPkceState(this)
        val verifier = SessionStore.getPkceVerifier(this)
        SessionStore.clearPkce(this)

        if (code.isEmpty() || verifier.isEmpty() || state != expectedState) {
            Toast.makeText(this, "Phiên đăng nhập Google không hợp lệ. Vui lòng thử lại.", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        CognitoAuthApi().exchangeCodeForTokens(code, verifier, object : CognitoAuthApi.AuthCallback {
            override fun onSuccess(tokens: CognitoAuthApi.TokenResult) {
                SessionStore.saveTokens(
                    this@MainActivity,
                    tokens.idToken,
                    tokens.accessToken,
                    tokens.refreshToken,
                    tokens.expiresInSeconds,
                    true
                )
                val sub = SessionStore.getUserSub(this@MainActivity)
                val email = SessionStore.getEmail(this@MainActivity)
                val name = SessionStore.getDisplayName(this@MainActivity).ifBlank { email.substringBefore("@") }
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                sessionManager.saveUser(
                    UserResponse(
                        id = abs(sub.hashCode().toLong()) + 1L,
                        fullName = name,
                        email = email,
                        avatarUrl = null,
                        currentStreak = 0,
                        lastStudyDate = today,
                        defaultStudyDirection = null,
                        dailyNewCardsLimit = 20,
                        autoPlayAudio = true,
                        reminderTime = null,
                        createdAt = today,
                        accessToken = tokens.idToken
                    )
                )
                CloudApi().getMe(tokens.idToken, object : CloudApi.JsonCallback {
                    override fun onSuccess(body: JSONObject) {}
                    override fun onError(code: Int, message: String) {}
                })
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    Toast.makeText(this@MainActivity, "Đăng nhập Google thành công!", Toast.LENGTH_SHORT).show()
                    initUi(null)
                }
            }

            override fun onError(errorType: String, message: String) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                    startActivity(Intent(this@MainActivity, LoginActivity::class.java))
                    finish()
                }
            }
        })
    }

    private fun initUi(savedInstanceState: Bundle?) {
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.fragmentContainer.updatePadding(
                top = systemBars.top,
                left = systemBars.left,
                right = systemBars.right
            )
            insets
        }

        if (savedInstanceState == null) {
            selectedTabId = R.id.nav_home
            loadFragment(HomeFragment())
        } else {
            selectedTabId = savedInstanceState.getInt(KEY_SELECTED_TAB, R.id.nav_home)
        }

        binding.bottomNavigation.isItemActiveIndicatorEnabled = false
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            if (item.itemId == R.id.nav_scan_placeholder) return@setOnItemSelectedListener false
            selectedTabId = item.itemId
            when (item.itemId) {
                R.id.nav_home -> { loadFragment(HomeFragment()); true }
                R.id.nav_decks -> { loadFragment(DecksFragment()); true }
                R.id.nav_history -> { loadFragment(HistoryFragment()); true }
                R.id.nav_profile -> { loadFragment(ProfileFragment()); true }
                else -> false
            }
        }
        binding.btnCenterCameraScan.setOnClickListener {
            showQuickCameraScanSheet()
        }
        binding.roamingCatView.onCatVanished = {
            Toast.makeText(
                this,
                "Bé mèo đã biến mất. Bật lại ở Hồ sơ → Mèo đồng hành nhé.",
                Toast.LENGTH_SHORT
            ).show()
        }
        refreshRoamingCat()
        if (savedInstanceState != null && binding.bottomNavigation.selectedItemId != selectedTabId) {
            binding.bottomNavigation.selectedItemId = selectedTabId
        }
    }

    private fun showQuickCameraScanSheet() {
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val sheetView = layoutInflater.inflate(R.layout.dialog_quick_camera_scan, null)
        dialog.setContentView(sheetView)

        sheetView.findViewById<android.view.View>(R.id.btnQuickScanCamera).setOnClickListener {
            dialog.dismiss()
            startActivity(
                Intent(this, com.example.laptrinhungdungdidong.ui.deck.CreateDeckActivity::class.java).apply {
                    putExtra(com.example.laptrinhungdungdidong.ui.deck.CreateDeckActivity.EXTRA_AUTO_LAUNCH_CAMERA, true)
                }
            )
        }
        sheetView.findViewById<android.view.View>(R.id.btnQuickScanGallery).setOnClickListener {
            dialog.dismiss()
            startActivity(
                Intent(this, com.example.laptrinhungdungdidong.ui.deck.CreateDeckActivity::class.java).apply {
                    putExtra(com.example.laptrinhungdungdidong.ui.deck.CreateDeckActivity.EXTRA_AUTO_PICK_IMAGE, true)
                }
            )
        }
        sheetView.findViewById<android.view.View>(R.id.btnQuickScanExercise).setOnClickListener {
            dialog.dismiss()
            startActivity(
                Intent(this, com.example.laptrinhungdungdidong.ui.practice.AiExerciseGeneratorActivity::class.java).apply {
                    putExtra(com.example.laptrinhungdungdidong.ui.practice.AiExerciseGeneratorActivity.EXTRA_AUTO_LAUNCH_CAMERA, true)
                }
            )
        }
        dialog.show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_SELECTED_TAB, selectedTabId)
        super.onSaveInstanceState(outState)
    }

    companion object {
        private const val KEY_SELECTED_TAB = "selected_tab_id"
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) {
            updateDeckBadge()
            refreshRoamingCat()
        }
    }

    fun refreshRoamingCat() {
        if (!::binding.isInitialized) return
        val enabled = com.example.laptrinhungdungdidong.utils.UiPreferences.isCatEnabled(this)
        binding.roamingCatView.visibility = if (enabled) android.view.View.VISIBLE else android.view.View.GONE
    }

    fun updateDeckBadge() {
        val user = sessionManager.getUser() ?: return
        lifecycleScope.launch {
            try {
                val res = ApiClient.service.getDecksByUserId(user.id)
                val badge = binding.bottomNavigation.getOrCreateBadge(R.id.nav_decks)
                badge.backgroundColor = getColor(R.color.primary)
                badge.badgeTextColor = getColor(R.color.white)
                badge.maxCharacterCount = 3

                if (res.isSuccessful && !res.body().isNullOrEmpty()) {
                    badge.number = res.body()!!.size
                    badge.isVisible = true
                } else {
                    badge.isVisible = false
                }
            } catch (_: Exception) {
                val badge = binding.bottomNavigation.getOrCreateBadge(R.id.nav_decks)
                badge.isVisible = false
            }
        }
    }

    private fun loadFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
    }
}
