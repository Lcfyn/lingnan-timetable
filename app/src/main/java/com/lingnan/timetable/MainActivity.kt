package com.lingnan.timetable

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.lingnan.timetable.core.UpdateChecker
import com.lingnan.timetable.core.UpdateDownloadPolicy
import com.lingnan.timetable.core.UpdateInfo
import com.lingnan.timetable.ui.ExamsFragment
import com.lingnan.timetable.ui.GradesFragment
import com.lingnan.timetable.ui.LoginActivity
import com.lingnan.timetable.ui.MeFragment
import com.lingnan.timetable.ui.TimetableFragment
import com.lingnan.timetable.ui.UiMotion
import com.lingnan.timetable.ui.applyEdgeToEdge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var repo: AppRepository
    private lateinit var updateManager: UpdateDownloadManager
    private lateinit var bottomNav: BottomNavigationView
    private var sessionDialogShowing = false
    private var updateDialog: AlertDialog? = null
    private var installPermissionPending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as TimetableApp
        repo = app.repository
        updateManager = app.updateManager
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
        observeUpdateDownload()
    }

    override fun onStart() {
        super.onStart()
        if (!repo.isLoggedIn()) return
        // 从下载中返回或 Activity 重建时，按应用级下载状态恢复更新窗口。
        updateManager.pendingUpdate?.let { update ->
            if (updateDialog?.isShowing != true && !sessionDialogShowing) showUpdateDialog(update)
        }
        val now = SystemClock.elapsedRealtime()
        if (lastUpdateCheckAt != 0L && now - lastUpdateCheckAt < UPDATE_CHECK_INTERVAL_MS) return
        lastUpdateCheckAt = now
        checkForUpdates()
    }

    override fun onResume() {
        super.onResume()
        if (!installPermissionPending) return
        val state = updateManager.state.value
        val file = state.file
        if (state.phase == UpdateDownloadPhase.READY && file != null && canInstallPackages()) {
            installPermissionPending = false
            launchInstaller(file)
        }
    }

    override fun onDestroy() {
        updateDialog?.dismiss()
        updateDialog = null
        super.onDestroy()
    }

    /** 异步检查公开的 GitHub Releases；失败保持安静，离线时照常使用 App。 */
    private fun checkForUpdates() {
        lifecycleScope.launch {
            val update = withContext(Dispatchers.IO) {
                UpdateChecker(
                    apiBase = BuildConfig.UPDATE_API_BASE,
                    fallbackApiBase = BuildConfig.UPDATE_API_BASE_FALLBACK,
                ).checkForUpdate(BuildConfig.VERSION_NAME)
            } ?: return@launch
            if (isFinishing || isDestroyed || sessionDialogShowing) return@launch
            updateManager.offerUpdate(update)
            showUpdateDialog(update)
        }
    }

    private fun observeUpdateDownload() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                updateManager.state.collect { state ->
                    val dialog = updateDialog ?: return@collect
                    val update = updateManager.pendingUpdate ?: return@collect
                    if (!dialog.isShowing || !update.isDirectApk) return@collect
                    renderDownloadState(dialog.window?.decorView ?: return@collect, update, state)
                    val file = state.file
                    if (state.phase == UpdateDownloadPhase.READY && file != null && file.isFile &&
                        updateManager.consumeAutoInstallPrompt(state.version)
                    ) {
                        installPermissionPending = !canInstallPackages()
                        launchInstaller(file)
                    }
                }
            }
        }
    }

    private fun showUpdateDialog(update: UpdateInfo) {
        if (isFinishing || isDestroyed || sessionDialogShowing || updateDialog?.isShowing == true) return
        val dialogView = layoutInflater.inflate(R.layout.dialog_update_download, null)
        dialogView.findViewById<TextView>(R.id.tv_update_version).text = "v${update.version}"
        val meta = buildString {
            append("当前版本 v").append(BuildConfig.VERSION_NAME)
            val size = update.apkSizeBytes?.takeIf { it > 0L }
            if (update.isDirectApk && size != null) {
                append(" · 安装包 ").append(UpdateDownloadPolicy.formatBytes(size))
            }
        }
        dialogView.findViewById<TextView>(R.id.tv_update_meta).text = meta
        dialogView.findViewById<TextView>(R.id.tv_update_notes).text = update.notes
        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()
        dialog.setCanceledOnTouchOutside(false)
        updateDialog = dialog

        val primary = dialogView.findViewById<MaterialButton>(R.id.btn_update_primary)
        val secondary = dialogView.findViewById<MaterialButton>(R.id.btn_update_secondary)
        if (!update.isDirectApk) {
            // 仅在 Release 没有 APK 附件时兜底打开发布页；正常更新全程留在 App 内。
            dialogView.findViewById<View>(R.id.update_progress_panel).visibility = View.GONE
            primary.text = "前往发布页"
            primary.setOnClickListener {
                updateManager.dismissPending()
                dialog.dismiss()
                openReleasePage(update)
            }
            secondary.text = "稍后再说"
            secondary.setOnClickListener {
                updateManager.dismissPending()
                dialog.dismiss()
            }
        } else {
            renderDownloadState(dialogView, update, updateManager.state.value)
            primary.setOnClickListener { onUpdatePrimaryClicked(dialog, update) }
            secondary.setOnClickListener { onUpdateSecondaryClicked(dialog, update) }
        }
        dialog.setOnDismissListener {
            if (updateDialog === dialog) updateDialog = null
        }
        dialog.show()
    }

    private fun onUpdatePrimaryClicked(dialog: AlertDialog, update: UpdateInfo) {
        val state = updateManager.state.value.currentFor(update.version)
        when (state.phase) {
            UpdateDownloadPhase.READY -> {
                val file = state.file
                if (file != null && file.isFile) {
                    installPermissionPending = !canInstallPackages()
                    launchInstaller(file)
                } else {
                    updateManager.start(update)
                }
            }
            UpdateDownloadPhase.FAILED, UpdateDownloadPhase.IDLE -> {
                if (dialog.isShowing) updateManager.start(update)
            }
            UpdateDownloadPhase.CONNECTING,
            UpdateDownloadPhase.DOWNLOADING,
            UpdateDownloadPhase.VERIFYING,
            -> Unit
        }
    }

    private fun onUpdateSecondaryClicked(dialog: AlertDialog, update: UpdateInfo) {
        val state = updateManager.state.value.currentFor(update.version)
        if (state.isBusy) {
            updateManager.cancel()
            updateManager.dismissPending()
            dialog.dismiss()
            toast("已取消更新下载")
        } else {
            updateManager.dismissPending()
            dialog.dismiss()
        }
    }

    private fun renderDownloadState(root: View, update: UpdateInfo, rawState: UpdateDownloadState) {
        val state = rawState.currentFor(update.version)
        val indicator = root.findViewById<LinearProgressIndicator>(R.id.progress_update_download)
        val status = root.findViewById<TextView>(R.id.tv_update_status)
        val percent = root.findViewById<TextView>(R.id.tv_update_percent)
        val detail = root.findViewById<TextView>(R.id.tv_update_detail)
        val primary = root.findViewById<MaterialButton>(R.id.btn_update_primary)
        val secondary = root.findViewById<MaterialButton>(R.id.btn_update_secondary)
        val teal = getColor(R.color.brand_teal)
        val danger = getColor(R.color.danger)
        val busy = state.isBusy

        indicator.isIndeterminate = false
        indicator.setIndicatorColor(if (state.phase == UpdateDownloadPhase.FAILED) danger else teal)
        status.setTextColor(if (state.phase == UpdateDownloadPhase.FAILED) danger else getColor(R.color.text_primary))
        percent.setTextColor(if (state.phase == UpdateDownloadPhase.FAILED) danger else teal)

        when (state.phase) {
            UpdateDownloadPhase.IDLE -> {
                status.text = "准备下载更新"
                percent.text = "0%"
                detail.text = "点击「立即更新」开始下载，安装包校验通过后即可安装。"
                indicator.setProgressCompat(0, false)
                primary.text = "立即更新"
                secondary.text = "稍后再说"
            }
            UpdateDownloadPhase.CONNECTING -> {
                status.text = "正在准备更新"
                percent.text = "…"
                detail.text = "正在连接更新服务器，请稍候…"
                indicator.isIndeterminate = true
                primary.text = "请稍候"
                secondary.text = "取消下载"
            }
            UpdateDownloadPhase.DOWNLOADING -> {
                status.text = "正在下载新版本"
                if (state.totalBytes > 0L) {
                    val value = UpdateDownloadPolicy.percent(state.bytesDownloaded, state.totalBytes)
                    percent.text = "$value%"
                    detail.text = "${UpdateDownloadPolicy.formatBytes(state.bytesDownloaded)} / " +
                        UpdateDownloadPolicy.formatBytes(state.totalBytes)
                    indicator.setProgressCompat(value, true)
                } else {
                    percent.text = UpdateDownloadPolicy.formatBytes(state.bytesDownloaded)
                    detail.text = "服务器未提供安装包大小，下载完成后会自动校验。"
                    indicator.isIndeterminate = true
                }
                primary.text = "下载中…"
                secondary.text = "取消下载"
            }
            UpdateDownloadPhase.VERIFYING -> {
                status.text = "正在校验安装包"
                percent.text = "100%"
                detail.text = "已下载 ${UpdateDownloadPolicy.formatBytes(state.bytesDownloaded)} · 正在校验文件完整性…"
                indicator.setProgressCompat(100, true)
                primary.text = "校验中…"
                secondary.text = "取消下载"
            }
            UpdateDownloadPhase.READY -> {
                val size = state.file?.length() ?: state.bytesDownloaded
                status.text = "下载完成，可以安装"
                percent.text = "100%"
                detail.text = "已下载 ${UpdateDownloadPolicy.formatBytes(size)} · 安装包完整性校验通过"
                indicator.setProgressCompat(100, false)
                primary.text = "立即安装"
                secondary.text = "稍后安装"
            }
            UpdateDownloadPhase.FAILED -> {
                status.text = "更新下载失败"
                percent.text = "—"
                detail.text = state.error ?: "下载失败，请稍后重试"
                indicator.setProgressCompat(0, false)
                primary.text = "重试下载"
                secondary.text = "稍后再说"
            }
        }
        primary.isEnabled = !busy
        primary.alpha = if (busy) 0.6f else 1f
        secondary.isEnabled = true
    }

    private fun UpdateDownloadState.currentFor(version: String): UpdateDownloadState =
        if (this.version == version) this else UpdateDownloadState()

    private fun canInstallPackages(): Boolean = packageManager.canRequestPackageInstalls()

    /** 调起系统安装器安装已校验的 APK；不会打开浏览器。 */
    private fun launchInstaller(file: File) {
        if (isFinishing || isDestroyed) return
        if (!canInstallPackages()) {
            installPermissionPending = true
            toast("请允许「岭师助手」安装应用，授权后返回即可继续安装。")
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName"),
                    ),
                )
            } catch (e: ActivityNotFoundException) {
                toast("无法打开安装权限设置，请手动允许本应用安装未知应用。")
            }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = ClipData.newRawUri("更新安装包", uri)
            startActivity(intent)
        } catch (e: Exception) {
            toast("无法打开系统安装程序，请稍后重试。")
        }
    }

    private fun openReleasePage(update: UpdateInfo) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)))
        } catch (e: ActivityNotFoundException) {
            toast("没有找到可用的浏览器，请前往 GitHub Releases 查看更新。")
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
            .setMessage("统一身份认证的登录状态已过期，请重新登录后继续查询。")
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

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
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
