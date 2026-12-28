package com.example.laptrinhungdungdidong.ui.auth

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.laptrinhungdungdidong.BuildConfig
import com.example.laptrinhungdungdidong.MainActivity
import com.example.laptrinhungdungdidong.data.api.DemoApiService
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.CognitoAuthApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivityLoginBinding
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class LoginActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var sessionManager: SessionManager
    private val cognitoApi by lazy { CognitoAuthApi() }
    private val cloudApi by lazy { CloudApi() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.root.updatePadding(top = systemBars.top, bottom = systemBars.bottom)
            insets
        }

        sessionManager = SessionManager(this)

        if (sessionManager.isLoggedIn()) {
            goToMainActivity()
            return
        }

        binding.btnLogin.setOnClickListener { performLogin() }
        binding.btnGoogleLogin.setOnClickListener { startGoogleLogin() }
        binding.tvForgotPassword.setOnClickListener { showForgotPasswordDialog() }

        binding.btnQuickLogin.visibility = View.VISIBLE
        binding.btnQuickLogin.setOnClickListener {
            SessionStore.clear(this)
            DemoApiService.reset()
            sessionManager.startDemoSession(DemoApiService.defaultDemoUser())
            Toast.makeText(this, "Đang vào chế độ Demo", Toast.LENGTH_SHORT).show()
            goToMainActivity()
        }

        binding.btnNavRegister.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
    }

    private fun performLogin() {
        val email = binding.etLoginEmail.text.toString().trim()
        val password = binding.etLoginPassword.text.toString()

        if (email.isEmpty()) {
            binding.etLoginEmail.error = "Vui lòng nhập email"
            return
        }
        if (password.isEmpty()) {
            binding.etLoginPassword.error = "Vui lòng nhập mật khẩu"
            return
        }

        binding.tvLoginError.visibility = View.GONE
        binding.btnLogin.isEnabled = false
        binding.btnLogin.text = "Đang đăng nhập..."

        cognitoApi.signIn(email, password, object : CognitoAuthApi.AuthCallback {
            override fun onSuccess(tokens: CognitoAuthApi.TokenResult) {
                SessionStore.saveTokens(
                    this@LoginActivity,
                    tokens.idToken,
                    tokens.accessToken,
                    tokens.refreshToken,
                    tokens.expiresInSeconds,
                    true
                )
                fetchProfileAndEnterApp(tokens.idToken, email)
            }

            override fun onError(errorType: String, message: String) {
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    binding.btnLogin.isEnabled = true
                    binding.btnLogin.text = "Đăng nhập"
                    if ("UserNotConfirmedException" == errorType) {
                        showConfirmCodeDialog(email, password)
                    } else {
                        showError(message)
                    }
                }
            }
        })
    }

    private fun fetchProfileAndEnterApp(idToken: String, fallbackEmail: String) {
        cloudApi.getMe(idToken, object : CloudApi.JsonCallback {
            override fun onSuccess(body: JSONObject) {
                val sub = SessionStore.getUserSub(this@LoginActivity)
                val email = body.optString("email", fallbackEmail).ifBlank { fallbackEmail }
                val name = body.optString("displayName", SessionStore.getDisplayName(this@LoginActivity))
                    .ifBlank { email.substringBefore("@") }
                val daily = body.optInt("dailyMinutes", 20)
                saveAndEnter(sub, name, email, daily, idToken)
            }

            override fun onError(code: Int, message: String) {
                val sub = SessionStore.getUserSub(this@LoginActivity)
                val email = SessionStore.getEmail(this@LoginActivity).ifBlank { fallbackEmail }
                val name = SessionStore.getDisplayName(this@LoginActivity).ifBlank { email.substringBefore("@") }
                saveAndEnter(sub, name, email, 20, idToken)
            }
        })
    }

    private fun saveAndEnter(sub: String, fullName: String, email: String, dailyLimit: Int, idToken: String) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val user = UserResponse(
            id = abs(sub.hashCode().toLong()) + 1L,
            fullName = fullName,
            email = email,
            avatarUrl = null,
            currentStreak = 0,
            lastStudyDate = today,
            defaultStudyDirection = null,
            dailyNewCardsLimit = dailyLimit,
            autoPlayAudio = true,
            reminderTime = null,
            createdAt = today,
            accessToken = idToken
        )
        sessionManager.saveUser(user)
        runOnUiThread {
            if (isDestroyed || isFinishing) return@runOnUiThread
            Toast.makeText(this@LoginActivity, "Đăng nhập thành công!", Toast.LENGTH_SHORT).show()
            goToMainActivity()
        }
    }

    private fun startGoogleLogin() {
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

    private fun showConfirmCodeDialog(email: String, password: String) {
        val etCode = EditText(this).apply {
            hint = "Mã xác thực 6 số"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        AlertDialog.Builder(this)
            .setTitle("Xác nhận tài khoản")
            .setMessage("Tài khoản $email chưa được xác thực. Nhập mã đã gửi tới email của bạn:")
            .setView(etCode)
            .setPositiveButton("Xác nhận") { _, _ ->
                val code = etCode.text.toString().trim()
                if (code.isEmpty()) return@setPositiveButton
                cognitoApi.confirmSignUp(email, code, object : CognitoAuthApi.SimpleCallback {
                    override fun onSuccess() {
                        runOnUiThread {
                            Toast.makeText(this@LoginActivity, "Xác thực thành công! Đang đăng nhập...", Toast.LENGTH_SHORT).show()
                            binding.etLoginEmail.setText(email)
                            binding.etLoginPassword.setText(password)
                            performLogin()
                        }
                    }

                    override fun onError(errorType: String, message: String) {
                        runOnUiThread { showError(message) }
                    }
                })
            }
            .setNeutralButton("Gửi lại mã") { _, _ ->
                cognitoApi.resendConfirmationCode(email, object : CognitoAuthApi.SimpleCallback {
                    override fun onSuccess() {
                        runOnUiThread { Toast.makeText(this@LoginActivity, "Đã gửi lại mã xác thực.", Toast.LENGTH_SHORT).show() }
                    }
                    override fun onError(errorType: String, message: String) {
                        runOnUiThread { showError(message) }
                    }
                })
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showForgotPasswordDialog() {
        val etEmail = EditText(this).apply {
            hint = "Nhập email đã đăng ký"
            inputType = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setText(binding.etLoginEmail.text.toString().trim())
        }
        AlertDialog.Builder(this)
            .setTitle("Quên mật khẩu")
            .setView(etEmail)
            .setPositiveButton("Gửi mã") { _, _ ->
                val email = etEmail.text.toString().trim()
                if (email.isEmpty()) return@setPositiveButton
                cognitoApi.forgotPassword(email, object : CognitoAuthApi.SimpleCallback {
                    override fun onSuccess() {
                        runOnUiThread { showResetPasswordConfirmDialog(email) }
                    }
                    override fun onError(errorType: String, message: String) {
                        runOnUiThread { showError(message) }
                    }
                })
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun showResetPasswordConfirmDialog(email: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, 0)
        }
        val etCode = EditText(this).apply {
            hint = "Mã xác thực 6 số từ email"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val etNewPw = EditText(this).apply {
            hint = "Mật khẩu mới (12+ ký tự, hoa/thường/số/đặc biệt)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(etCode)
        box.addView(etNewPw)

        AlertDialog.Builder(this)
            .setTitle("Đặt lại mật khẩu")
            .setView(box)
            .setPositiveButton("Cập nhật") { _, _ ->
                val code = etCode.text.toString().trim()
                val newPw = etNewPw.text.toString()
                if (!CognitoAuthApi.isValidCognitoPassword(newPw)) {
                    showError("Mật khẩu phải tối thiểu 12 ký tự, gồm chữ hoa, chữ thường, số và ký tự đặc biệt.")
                    return@setPositiveButton
                }
                cognitoApi.confirmForgotPassword(email, code, newPw, object : CognitoAuthApi.SimpleCallback {
                    override fun onSuccess() {
                        runOnUiThread {
                            Toast.makeText(this@LoginActivity, "Đổi mật khẩu thành công! Hãy đăng nhập lại.", Toast.LENGTH_LONG).show()
                        }
                    }
                    override fun onError(errorType: String, message: String) {
                        runOnUiThread { showError(message) }
                    }
                })
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun showError(msg: String) {
        binding.tvLoginError.text = msg
        binding.tvLoginError.visibility = View.VISIBLE
    }

    private fun goToMainActivity() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
