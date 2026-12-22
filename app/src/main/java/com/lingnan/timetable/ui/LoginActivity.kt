package com.lingnan.timetable.ui

import android.content.DialogInterface
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.lingnan.timetable.AppRepository
import com.lingnan.timetable.CaptchaChallenge
import com.lingnan.timetable.MainActivity
import com.lingnan.timetable.R
import com.lingnan.timetable.TimetableApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {
    private lateinit var repo: AppRepository
    private lateinit var etUsername: TextInputEditText
    private lateinit var etPassword: TextInputEditText
    private lateinit var tvError: TextView
    private lateinit var btnLogin: MaterialButton
    private lateinit var progress: ProgressBar

    private var loggingIn = false
    private var captchaDialog: AlertDialog? = null
    private var showingCaptchaId: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = (application as TimetableApp).repository
        if (repo.isLoggedIn()) {
            openMain()
            return
        }
        setContentView(R.layout.activity_login)
        applyEdgeToEdge(this, window, findViewById(R.id.login_scroll))
        UiMotion.stagger(findViewById(R.id.login_scroll), initialDelay = 30L, step = 65L)
        etUsername = findViewById(R.id.et_username)
        etPassword = findViewById(R.id.et_password)
        tvError = findViewById(R.id.tv_login_error)
        btnLogin = findViewById(R.id.btn_login)
        progress = findViewById(R.id.progress_login)

        etUsername.setText(repo.username())
        btnLogin.setOnClickListener { attemptLogin() }
        etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptLogin()
                true
            } else {
                false
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repo.captcha.collect { challenge ->
                    if (challenge == null) dismissCaptcha() else showCaptcha(challenge)
                }
            }
        }
    }

    private fun attemptLogin() {
        if (loggingIn) return
        tvError.visibility = View.GONE
        val username = etUsername.text?.toString()?.trim().orEmpty()
        val password = etPassword.text?.toString().orEmpty()
        if (username.isEmpty()) {
            showError("请输入学号。")
            etUsername.requestFocus()
            return
        }
        if (password.isEmpty()) {
            showError("请输入统一身份认证密码。")
            etPassword.requestFocus()
            return
        }
        hideKeyboard()
        setLoading(true)
        lifecycleScope.launch {
            try {
                val result = repo.login(username, password)
                if (isFinishing || isDestroyed) return@launch
                setLoading(false)
                result.onSuccess { openMain() }.onFailure { showError(it.message ?: "登录失败，请稍后重试。") }
            } catch (_: CancellationException) {
                if (!isFinishing && !isDestroyed) {
                    setLoading(false)
                    showError("已取消验证，可以重新登录。")
                }
            } catch (e: Exception) {
                if (!isFinishing && !isDestroyed) {
                    setLoading(false)
                    showError(e.message ?: "登录失败，请稍后重试。")
                }
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        loggingIn = loading
        btnLogin.isEnabled = !loading
        btnLogin.text = if (loading) "正在登录…" else "登录"
        progress.visibility = if (loading) View.VISIBLE else View.GONE
        etUsername.isEnabled = !loading
        etPassword.isEnabled = !loading
        if (loading) tvError.visibility = View.GONE
    }

    private fun showError(message: String) {
        tvError.text = message
        tvError.visibility = View.VISIBLE
    }

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java) ?: return
        imm.hideSoftInputFromWindow(etPassword.windowToken, 0)
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun showCaptcha(challenge: CaptchaChallenge) {
        if (showingCaptchaId == challenge.id && captchaDialog?.isShowing == true) return
        dismissCaptcha()
        val bitmap = BitmapFactory.decodeByteArray(challenge.image, 0, challenge.image.size)
        if (bitmap == null) {
            repo.cancelCaptcha()
            showError("验证码图片无法解析，请重新登录。")
            return
        }
        val content = layoutInflater.inflate(R.layout.dialog_captcha, null)
        content.findViewById<ImageView>(R.id.iv_captcha).setImageBitmap(bitmap)
        val input = content.findViewById<TextInputEditText>(R.id.et_captcha)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("安全验证")
            .setView(content)
            .setPositiveButton("确定", null)
            .setNegativeButton("取消", null)
            .create()
        dialog.setOnShowListener {
            val positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            positive.setOnClickListener {
                val code = input.text?.toString()?.trim().orEmpty()
                if (code.isEmpty()) {
                    input.error = "请输入验证码"
                    return@setOnClickListener
                }
                // 先提交答案，再关闭对话框；Dismiss 回调会在状态已清空时跳过取消。
                repo.submitCaptcha(code)
                dialog.dismiss()
            }
            input.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    positive.performClick()
                    true
                } else {
                    false
                }
            }
            input.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        }
        dialog.setOnDismissListener {
            if (captchaDialog === dialog) {
                captchaDialog = null
                showingCaptchaId = null
            }
            // 只有当前仍是同一张验证码时才取消（用户返回/点取消）；成功提交后状态已为空。
            if (repo.captcha.value?.id == challenge.id) repo.cancelCaptcha()
        }
        captchaDialog = dialog
        showingCaptchaId = challenge.id
        dialog.show()
    }

    private fun dismissCaptcha() {
        val dialog = captchaDialog
        captchaDialog = null
        showingCaptchaId = null
        if (dialog?.isShowing == true) dialog.dismiss()
    }

    override fun onDestroy() {
        captchaDialog?.dismiss()
        captchaDialog = null
        super.onDestroy()
    }
}
