package com.lingnan.timetable

import android.content.Context
import com.lingnan.timetable.core.UpdateApkDownloader
import com.lingnan.timetable.core.UpdateDownloadException
import com.lingnan.timetable.core.UpdateDownloadProgress
import com.lingnan.timetable.core.UpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Call
import java.io.File

enum class UpdateDownloadPhase {
    IDLE,
    CONNECTING,
    DOWNLOADING,
    VERIFYING,
    READY,
    FAILED,
}

data class UpdateDownloadState(
    val phase: UpdateDownloadPhase = UpdateDownloadPhase.IDLE,
    val version: String = "",
    val bytesDownloaded: Long = 0L,
    /** 小于 0 表示总大小未知。 */
    val totalBytes: Long = -1L,
    val file: File? = null,
    val error: String? = null,
) {
    val isBusy: Boolean
        get() = phase == UpdateDownloadPhase.CONNECTING ||
            phase == UpdateDownloadPhase.DOWNLOADING ||
            phase == UpdateDownloadPhase.VERIFYING
}

/**
 * 应用级更新下载器：下载协程跟随 Application 而不是 Activity，所以切到设置页或旋转屏幕不会中断。
 * 同一时间只保留一个下载任务，重复点击不会启动多个连接。
 */
class UpdateDownloadManager(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloader = UpdateApkDownloader(File(context.applicationContext.cacheDir, "updates"))
    private val _state = MutableStateFlow(UpdateDownloadState())
    val state: StateFlow<UpdateDownloadState> = _state.asStateFlow()

    /** 弹窗正在展示的更新；Activity 重建后用于恢复弹窗，不写入磁盘。 */
    var pendingUpdate: UpdateInfo? = null
        private set

    private var job: Job? = null
    private var activeCall: Call? = null
    /** 每次开始或取消下载都会递增；旧任务迟到的回调不能污染新任务的状态。 */
    private var generation = 0L
    private var autoInstallRequestedVersion: String? = null

    fun offerUpdate(update: UpdateInfo) {
        if (!update.isDirectApk) return
        if (pendingUpdate?.version != update.version) pendingUpdate = update
    }

    fun dismissPending() {
        if (!_state.value.isBusy) pendingUpdate = null
    }

    fun start(update: UpdateInfo) {
        if (!update.isDirectApk) return
        pendingUpdate = update
        val current = _state.value
        if (current.version == update.version) {
            if (current.isBusy) return
            if (current.phase == UpdateDownloadPhase.READY && current.file?.isFile == true) return
        }
        val runId = ++generation
        val previousJob = job
        val previousCall = activeCall
        previousCall?.cancel()
        previousJob?.cancel()
        activeCall = null
        autoInstallRequestedVersion = null
        _state.value = UpdateDownloadState(
            phase = UpdateDownloadPhase.CONNECTING,
            version = update.version,
            totalBytes = update.apkSizeBytes?.takeIf { it > 0L } ?: -1L,
        )
        job = scope.launch {
            try {
                // 取消是异步的：等旧任务清理完 .part 后再开始同版本的新下载，避免旧任务误删新文件。
                previousJob?.cancelAndJoin()
                if (!isActive || runId != generation) return@launch
                val file = downloader.download(
                    update = update,
                    onCall = { call ->
                        if (runId == generation) activeCall = call else call.cancel()
                    },
                    onProgress = { progress ->
                        if (runId == generation) publishProgress(update.version, progress)
                    },
                    onVerifying = { progress ->
                        if (runId == generation) {
                            _state.value = UpdateDownloadState(
                                phase = UpdateDownloadPhase.VERIFYING,
                                version = update.version,
                                bytesDownloaded = progress.bytesDownloaded,
                                totalBytes = progress.totalBytes,
                            )
                        }
                    },
                )
                if (!isActive || runId != generation) return@launch
                _state.value = UpdateDownloadState(
                    phase = UpdateDownloadPhase.READY,
                    version = update.version,
                    bytesDownloaded = file.length(),
                    totalBytes = file.length(),
                    file = file,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateDownloadException) {
                if (!isActive || runId != generation) return@launch
                _state.value = UpdateDownloadState(
                    phase = UpdateDownloadPhase.FAILED,
                    version = update.version,
                    error = e.message ?: "下载失败，请稍后重试",
                )
            } catch (e: Exception) {
                if (!isActive || runId != generation) return@launch
                _state.value = UpdateDownloadState(
                    phase = UpdateDownloadPhase.FAILED,
                    version = update.version,
                    error = "下载失败，请稍后重试",
                )
            }
        }
    }

    private fun publishProgress(version: String, progress: UpdateDownloadProgress) {
        val current = _state.value
        if (current.version != version || !current.isBusy) return
        _state.value = UpdateDownloadState(
            phase = UpdateDownloadPhase.DOWNLOADING,
            version = version,
            bytesDownloaded = progress.bytesDownloaded,
            totalBytes = progress.totalBytes,
        )
    }

    fun cancel() {
        generation++
        activeCall?.cancel()
        activeCall = null
        job?.cancel()
        // 保留 job 引用，下一次 start() 会先 join 它，等取消清理完成后再下载。
        _state.value = UpdateDownloadState()
    }

    /** 每次下载只自动拉起一次系统安装器，避免用户返回 App 后弹窗又被反复拉起。 */
    @Synchronized
    fun consumeAutoInstallPrompt(version: String): Boolean {
        if (autoInstallRequestedVersion == version) return false
        autoInstallRequestedVersion = version
        return true
    }
}
