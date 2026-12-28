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

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sessionManager: SessionManager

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
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.fragmentContainer.updatePadding(
                top = systemBars.top,
                left = systemBars.left,
                right = systemBars.right
            )
            insets
        }

        if (savedInstanceState == null) {
            loadFragment(HomeFragment())
        }

        binding.bottomNavigation.isItemActiveIndicatorEnabled = false
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> { loadFragment(HomeFragment()); true }
                R.id.nav_decks -> { loadFragment(DecksFragment()); true }
                R.id.nav_history -> { loadFragment(HistoryFragment()); true }
                R.id.nav_profile -> { loadFragment(ProfileFragment()); true }
                else -> false
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) updateDeckBadge()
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
