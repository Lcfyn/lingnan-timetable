package com.lingnan.timetable

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lingnan.timetable.core.UpdateChecker
import com.lingnan.timetable.core.UpdateInfo
import com.lingnan.timetable.ui.ExamsFragment
import com.lingnan.timetable.ui.GradesFragment
import com.lingnan.timetable.ui.LoginActivity
import com.lingnan.timetable.ui.MeFragment
import com.lingnan.timetable.ui.TimetableFragment
import com.lingnan.timetable.ui.UiMotion
import com.lingnan.timetable.ui.applyEdgeToEdge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
    private lateinit var repo: AppRepository
    private lateinit var bottomNav: BottomNavigationView
    private var sessionDialogShowing = false
    private var updateDialogShowing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = (application as TimetableApp).repository
        if (!repo.isLoggedIn()) {
            openLogin()
            return
        }
        setContentView(R.layout.activity_main)
        applyEdgeToEdge(this, window, findViewById(R.id.main_content))
        bottomNav = findViewById(R.id.bottom_nav)
        // main_content 已避开系统导航栏，底部栏自身不能再叠加一次底部 inset，
        // 否则固定高度里的图标和文字会被压在一起。
        ViewCompat.setOnApplyWindowInsetsListener(bottomNav) { view, insets ->
            view.setPadding(0, 0, 0, 0)
            insets
        }
        ViewCompat.requestApplyInsets(bottomNav)
        UiMotion.rise(findViewById(R.id.bottom_nav_card), delay = 180L, distanceDp = 22f, duration = 560L)
        bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }
        if (savedInstanceState == null) showTab(R.id.nav_timetable)
    }

    override fun onStart() {
        super.onStart()
        if (!repo.isLoggedIn()) return
        val now = SystemClock.elapsedRealtime()
        if (lastUpdateCheckAt != 0L && now - lastUpdateCheckAt < UPDATE_CHECK_INTERVAL_MS) return
        lastUpdateCheckAt = now
        checkForUpdates()
    }

    /** 异步检查公开的 GitHub Releases；失败保持安静，离线时照常使用 App。 */
    private fun checkForUpdates() {
        lifecycleScope.launch {
            val update = withContext(Dispatchers.IO) {
                UpdateChecker(apiBase = BuildConfig.UPDATE_API_BASE).checkForUpdate(BuildConfig.VERSION_NAME)
            } ?: return@launch
            if (isFinishing || isDestroyed || sessionDialogShowing) return@launch
            showUpdateDialog(update)
        }
    }

    private fun showUpdateDialog(update: UpdateInfo) {
        if (isFinishing || isDestroyed || updateDialogShowing) return
        updateDialogShowing = true
        val message = buildString {
            appendLine("当前版本：${BuildConfig.VERSION_NAME}")
            appendLine("最新版本：${update.version}")
            appendLine()
            appendLine("更新内容：")
            append(update.notes)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("发现新版本 v${update.version}")
            .setMessage(message)
            .setPositiveButton(if (update.isDirectApk) "立即更新" else "前往发布页") { _, _ ->
                openUpdate(update)
            }
            .setNegativeButton("稍后再说", null)
            .setOnDismissListener { updateDialogShowing = false }
            .show()
    }

    private fun openUpdate(update: UpdateInfo) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "没有找到可用的浏览器，请前往 GitHub Releases 下载。", Toast.LENGTH_LONG).show()
        }
    }

    private fun showTab(itemId: Int) {
        val tag: String
        val factory: () -> Fragment
        when (itemId) {
            R.id.nav_grades -> {
                tag = TAG_GRADES
                factory = { GradesFragment() }
            }
            R.id.nav_exams -> {
                tag = TAG_EXAMS
                factory = { ExamsFragment() }
            }
            R.id.nav_me -> {
                tag = TAG_ME
                factory = { MeFragment() }
            }
            else -> {
                tag = TAG_TIMETABLE
                factory = { TimetableFragment() }
            }
        }
        if (supportFragmentManager.findFragmentById(R.id.fragment_container)?.tag == tag) return
        supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .replace(R.id.fragment_container, factory(), tag)
            .commit()
    }

    fun handleSessionExpired() {
        if (isFinishing || isDestroyed || sessionDialogShowing) return
        sessionDialogShowing = true
        MaterialAlertDialogBuilder(this)
            .setTitle("登录已失效")
            .setMessage("统一身份认证的登录状态已过期，需要重新登录。你的缓存课表不会丢失。")
            .setCancelable(false)
            .setPositiveButton("重新登录") { _, _ ->
                sessionDialogShowing = false
                repo.logout()
                openLogin()
            }
            .setOnDismissListener { sessionDialogShowing = false }
            .show()
    }

    private fun openLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    companion object {
        private const val UPDATE_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
        private var lastUpdateCheckAt = 0L
        private const val TAG_TIMETABLE = "tab_timetable"
        private const val TAG_GRADES = "tab_grades"
        private const val TAG_EXAMS = "tab_exams"
        private const val TAG_ME = "tab_me"
    }
}
