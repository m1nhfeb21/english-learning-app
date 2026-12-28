package com.example.laptrinhungdungdidong.ui.auth

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.laptrinhungdungdidong.MainActivity
import com.example.laptrinhungdungdidong.data.aws.CloudApi
import com.example.laptrinhungdungdidong.data.aws.CognitoAuthApi
import com.example.laptrinhungdungdidong.data.aws.SessionStore
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivityRegisterBinding
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class RegisterActivity : com.example.laptrinhungdungdidong.ui.common.BaseThemedActivity() {

    private lateinit var binding: ActivityRegisterBinding
    private lateinit var sessionManager: SessionManager
    private val cognitoApi by lazy { CognitoAuthApi() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.root.updatePadding(top = systemBars.top, bottom = systemBars.bottom)
            insets
        }

        sessionManager = SessionManager(this)
        binding.btnRegister.setOnClickListener { performRegister() }
        binding.btnNavLogin.setOnClickListener { finish() }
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
                    binding.btnRegister.text = "Đăng ký tài khoản"
                    showConfirmOtpDialog(email, password, fullName)
                }
            }

            override fun onError(errorType: String, message: String) {
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    binding.btnRegister.isEnabled = true
                    binding.btnRegister.text = "Đăng ký tài khoản"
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
