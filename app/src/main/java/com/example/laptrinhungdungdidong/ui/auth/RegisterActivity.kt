package com.example.laptrinhungdungdidong.ui.auth

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import com.example.laptrinhungdungdidong.BuildConfig
import com.example.laptrinhungdungdidong.MainActivity
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.CognitoAuthApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivityRegisterBinding
import com.example.laptrinhungdungdidong.utils.UiPreferences
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class RegisterActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private lateinit var binding: ActivityRegisterBinding
    private lateinit var sessionManager: SessionManager
    private val cognitoApi by lazy { CognitoAuthApi() }
    private var isPasswordVisible = false
    private var isConfirmVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.WHITE
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = true
        }

        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val baseBottomPad = (24 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            binding.authSheet.updatePadding(bottom = baseBottomPad + bars.bottom)
            insets
        }

        sessionManager = SessionManager(this)
        binding.btnRegister.setOnClickListener { performRegister() }
        binding.btnGoogleRegister.setOnClickListener { startGoogleSignIn() }
        binding.btnNavLogin.setOnClickListener { finish() }
        binding.btnToggleRegPassword.setOnClickListener {
            isPasswordVisible = !isPasswordVisible
            applyPasswordToggle(binding.etRegisterPassword, binding.btnToggleRegPassword, isPasswordVisible)
        }
        binding.btnToggleRegConfirm.setOnClickListener {
            isConfirmVisible = !isConfirmVisible
            applyPasswordToggle(binding.etRegisterConfirmPassword, binding.btnToggleRegConfirm, isConfirmVisible)
        }

        binding.roamingCatView.setPerimeterTarget(binding.authSheet)
        binding.roamingCatView.visibility = if (UiPreferences.isCatEnabled(this)) View.VISIBLE else View.GONE
        binding.roamingCatView.onCatVanished = {
            Toast.makeText(this, "Đã ẩn mèo đồng hành — bạn có thể bật lại trong Hồ sơ.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) {
            binding.roamingCatView.visibility = if (UiPreferences.isCatEnabled(this)) View.VISIBLE else View.GONE
        }
    }

    private fun applyPasswordToggle(editText: EditText, toggle: ImageButton, visible: Boolean) {
        val sel = editText.selectionEnd.coerceAtLeast(0)
        editText.transformationMethod = if (visible) {
            HideReturnsTransformationMethod.getInstance()
        } else {
            PasswordTransformationMethod.getInstance()
        }
        toggle.setImageResource(if (visible) R.drawable.ic_eye_off_outline else R.drawable.ic_eye_outline)
        editText.setSelection(sel.coerceAtMost(editText.text?.length ?: 0))
    }

    private fun startGoogleSignIn() {
        val verifier = CognitoAuthApi.generateCodeVerifier()
        val state = CognitoAuthApi.generateState()
        val challenge = CognitoAuthApi.generateCodeChallenge(verifier)
        SessionStore.savePkce(this, verifier, state)

        val url = CognitoAuthApi.buildGoogleAuthorizeUrl(
            BuildConfig.COGNITO_DOMAIN,
            BuildConfig.COGNITO_CLIENT_ID,
            BuildConfig.COGNITO_REDIRECT_URI,
            challenge,
            state
        )
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            showError("Không mở được trình duyệt để đăng nhập Google.")
        }
    }

    private fun performRegister() {
        val fullName = binding.etRegisterFullName.text.toString().trim()
        val email = binding.etRegisterEmail.text.toString().trim()
        val password = binding.etRegisterPassword.text.toString()
        val confirmPassword = binding.etRegisterConfirmPassword.text.toString()

        if (fullName.isEmpty()) {
            binding.etRegisterFullName.error = "Vui lòng nhập họ và tên"
            return
        }
        if (email.isEmpty()) {
            binding.etRegisterEmail.error = "Vui lòng nhập email"
            return
        }
        if (!CognitoAuthApi.isValidCognitoPassword(password)) {
            binding.etRegisterPassword.error = "Tối thiểu 12 ký tự: chữ hoa, thường, số và ký tự đặc biệt"
            showError("Mật khẩu phải tối thiểu 12 ký tự, gồm chữ hoa, chữ thường, số và ký tự đặc biệt (vd: EngBetter@2026).")
            return
        }
        if (password != confirmPassword) {
            binding.etRegisterConfirmPassword.error = "Mật khẩu xác nhận không khớp"
            return
        }

        val nameParts = fullName.split(Regex("\\s+"), limit = 2)
        val firstName = nameParts.firstOrNull().orEmpty()
        val lastName = nameParts.getOrNull(1).orEmpty()
        val cleanName = listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ")

        binding.tvRegisterError.visibility = View.GONE
        binding.btnRegister.isEnabled = false
        binding.btnRegister.text = "Đang đăng ký..."

        cognitoApi.signUp(email, password, cleanName, object : CognitoAuthApi.SimpleCallback {
            override fun onSuccess() {
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    binding.btnRegister.isEnabled = true
                    binding.btnRegister.text = "Đăng ký"
                    showConfirmOtpDialog(email, password, fullName)
                }
            }

            override fun onError(errorType: String, message: String) {
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    binding.btnRegister.isEnabled = true
                    binding.btnRegister.text = "Đăng ký"
                    showError(message)
                }
            }
        })
    }

    private fun showConfirmOtpDialog(email: String, password: String, fullName: String) {
        val etCode = EditText(this).apply {
            hint = "Nhập mã xác thực 6 số"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        AlertDialog.Builder(this)
            .setTitle("Xác thực email")
            .setMessage("Chúng tôi đã gửi mã xác thực 6 số tới $email. Vui lòng nhập mã bên dưới để kích hoạt tài khoản:")
            .setCancelable(false)
            .setView(etCode)
            .setPositiveButton("Xác nhận") { _, _ ->
                val code = etCode.text.toString().trim()
                if (code.isEmpty()) return@setPositiveButton
                cognitoApi.confirmSignUp(email, code, object : CognitoAuthApi.SimpleCallback {
                    override fun onSuccess() {
                        autoSignInAfterConfirm(email, password, fullName)
                    }
                    override fun onError(errorType: String, message: String) {
                        runOnUiThread {
                            showError(message)
                            showConfirmOtpDialog(email, password, fullName)
                        }
                    }
                })
            }
            .setNeutralButton("Gửi lại mã") { _, _ ->
                cognitoApi.resendConfirmationCode(email, object : CognitoAuthApi.SimpleCallback {
                    override fun onSuccess() {
                        runOnUiThread {
                            Toast.makeText(this@RegisterActivity, "Đã gửi lại mã xác nhận.", Toast.LENGTH_SHORT).show()
                            showConfirmOtpDialog(email, password, fullName)
                        }
                    }
                    override fun onError(errorType: String, message: String) {
                        runOnUiThread { showError(message) }
                    }
                })
            }
            .setNegativeButton("Để sau") { _, _ -> finish() }
            .show()
    }

    private fun autoSignInAfterConfirm(email: String, password: String, fullName: String) {
        cognitoApi.signIn(email, password, object : CognitoAuthApi.AuthCallback {
            override fun onSuccess(tokens: CognitoAuthApi.TokenResult) {
                SessionStore.saveTokens(
                    this@RegisterActivity,
                    tokens.idToken,
                    tokens.accessToken,
                    tokens.refreshToken,
                    tokens.expiresInSeconds,
                    true
                )
                CloudApi().updateMe(tokens.idToken, fullName, "Improve English daily", 20, "", object : CloudApi.JsonCallback {
                    override fun onSuccess(body: JSONObject) {}
                    override fun onError(code: Int, message: String) {}
                })
                val sub = SessionStore.getUserSub(this@RegisterActivity)
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                sessionManager.saveUser(
                    UserResponse(
                        id = abs(sub.hashCode().toLong()) + 1L,
                        fullName = fullName,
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
                runOnUiThread {
                    Toast.makeText(this@RegisterActivity, "Đăng ký & đăng nhập thành công!", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(this@RegisterActivity, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    })
                    finish()
                }
            }

            override fun onError(errorType: String, message: String) {
                runOnUiThread {
                    Toast.makeText(this@RegisterActivity, "Xác thực xong! Vui lòng đăng nhập.", Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        })
    }

    private fun showError(msg: String) {
        binding.tvRegisterError.text = msg
        binding.tvRegisterError.visibility = View.VISIBLE
    }
}
