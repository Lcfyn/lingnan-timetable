package com.lingnan.timetable.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

data class UpdateDownloadProgress(
    val bytesDownloaded: Long,
    /** 已知的安装包总字节数；小于 0 表示服务器未提供总大小。 */
    val totalBytes: Long,
)

class UpdateDownloadException(message: String) : Exception(message)

object UpdateDownloadPolicy {
    const val MAX_APK_BYTES = 200L * 1024 * 1024

    fun percent(downloaded: Long, total: Long): Int {
        if (total <= 0L) return 0
        return (downloaded.coerceIn(0L, total) * 100L / total).toInt()
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
        }
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun filename(version: String): String {
        // 版本号来自远端 JSON：只保留安全字符，并去掉首尾的点/横线，避免产生隐藏文件或 "."/".."。
        val safe = version.trim()
            .replace(Regex("[^0-9A-Za-z._-]"), "_")
            .trim('.', '_', '-')
            .ifBlank { "update" }
        return "lingshi-assistant-$safe.apk"
    }
}

/**
 * 把更新安装包流式下载到应用私有缓存目录。
 *
 * 下载过程不会经过外部浏览器；先尝试主源，超时或不可用时自动从备用源重新下载。
 * 先写入 .part 临时文件，确认文件大小与 GitHub 提供的 SHA-256 摘要一致后才替换为正式 APK。
 * 网络错误、校验失败和取消都不会留下可被安装的残缺文件。
 */
class UpdateApkDownloader(
    private val directory: File,
    private val client: OkHttpClient = defaultClient(),
) {
    suspend fun download(
        update: UpdateInfo,
        onCall: (Call) -> Unit = {},
        onProgress: (UpdateDownloadProgress) -> Unit = {},
        onVerifying: (UpdateDownloadProgress) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        if (!update.isDirectApk) throw UpdateDownloadException("当前版本暂不支持应用内更新")
        if (!directory.exists() && !directory.mkdirs()) {
            throw UpdateDownloadException("无法创建更新缓存目录，请检查存储空间后重试")
        }
        val expectedSize = update.apkSizeBytes?.takeIf { it > 0L }
        val expectedHash = update.apkSha256?.trim()?.lowercase()?.removePrefix("sha256:")
        if (expectedSize != null && expectedSize > UpdateDownloadPolicy.MAX_APK_BYTES) {
            throw UpdateDownloadException("安装包大小异常，请稍后重试")
        }
        val sources = listOfNotNull(update.downloadUrl, update.fallbackDownloadUrl)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (sources.isEmpty()) throw UpdateDownloadException("下载地址无效，请稍后重试")
        val target = File(directory, UpdateDownloadPolicy.filename(update.version))
        val part = File(directory, "${target.name}.part")
        target.delete()
        part.delete()

        var lastFailure: UpdateDownloadException? = null
        for ((index, sourceUrl) in sources.withIndex()) {
            if (index > 0) {
                ensureActive()
                part.delete()
                target.delete()
                // 切换备用源后从头下载，让进度条也从零开始。
                onProgress(UpdateDownloadProgress(0L, expectedSize ?: -1L))
            }
            try {
                return@withContext downloadFromSource(
                    url = sourceUrl,
                    target = target,
                    part = part,
                    expectedSize = expectedSize,
                    expectedHash = expectedHash,
                    onCall = onCall,
                    onProgress = onProgress,
                    onVerifying = onVerifying,
                )
            } catch (e: CancellationException) {
                part.delete()
                target.delete()
                throw e
            } catch (e: SourceUnavailableException) {
                part.delete()
                target.delete()
                val failure = UpdateDownloadException(e.message ?: "下载失败，请稍后重试")
                lastFailure = failure
                if (index == sources.lastIndex) throw failure
            } catch (e: UpdateDownloadException) {
                part.delete()
                target.delete()
                throw e
            } catch (e: IOException) {
                part.delete()
                target.delete()
                // 取消也常以 IOException 形式返回；先确认协程仍有效，避免取消后又切换备用源。
                ensureActive()
                val failure = UpdateDownloadException("下载中断，请检查网络或存储空间后重试")
                lastFailure = failure
                if (index == sources.lastIndex) throw failure
            } catch (e: Exception) {
                part.delete()
                target.delete()
                throw UpdateDownloadException("下载失败，请稍后重试")
            }
        }
        throw lastFailure ?: UpdateDownloadException("下载失败，请稍后重试")
    }

    private suspend fun downloadFromSource(
        url: String,
        target: File,
        part: File,
        expectedSize: Long?,
        expectedHash: String?,
        onCall: (Call) -> Unit,
        onProgress: (UpdateDownloadProgress) -> Unit,
        onVerifying: (UpdateDownloadProgress) -> Unit,
    ): File {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "LingnanTimetable-Android")
            .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            .build()
        val call = client.newCall(request)
        onCall(call)
        call.execute().use { response ->
            if (!response.isSuccessful) {
                throw SourceUnavailableException("下载失败（HTTP ${response.code}），请稍后重试")
            }
            val body = response.body ?: throw UpdateDownloadException("下载失败：服务器未返回安装包")
            val headerSize = body.contentLength().takeIf { it > 0L }
            val total = expectedSize ?: headerSize ?: -1L
            if (total > UpdateDownloadPolicy.MAX_APK_BYTES) {
                throw UpdateDownloadException("安装包大小异常，请稍后重试")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastReportAt = 0L

            part.outputStream().buffered().use { output ->
                val source = body.source()
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = source.read(buffer, 0, buffer.size)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    downloaded += read
                    if (downloaded > UpdateDownloadPolicy.MAX_APK_BYTES) {
                        throw UpdateDownloadException("安装包大小异常，请稍后重试")
                    }
                    val now = System.nanoTime()
                    if (now - lastReportAt >= 80_000_000L) {
                        onProgress(UpdateDownloadProgress(downloaded, total))
                        lastReportAt = now
                    }
                }
                onProgress(UpdateDownloadProgress(downloaded, total))
            }
            if (downloaded <= 0L) throw UpdateDownloadException("安装包为空，请稍后重试")
            if (expectedSize != null && downloaded != expectedSize) {
                throw UpdateDownloadException("安装包下载不完整，请重试")
            }
            if (headerSize != null && downloaded != headerSize) {
                throw UpdateDownloadException("安装包下载不完整，请重试")
            }
            onVerifying(UpdateDownloadProgress(downloaded, total))
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (!expectedHash.isNullOrBlank() && !actualHash.equals(expectedHash, ignoreCase = true)) {
                throw UpdateDownloadException("安装包校验失败，请重新下载")
            }
            if (target.exists() && !target.delete()) {
                throw UpdateDownloadException("无法写入更新安装包，请稍后重试")
            }
            if (!part.renameTo(target)) {
                if (runCatching { part.copyTo(target, overwrite = true) }.isFailure) {
                    target.delete()
                    throw UpdateDownloadException("无法保存更新安装包，请检查存储空间后重试")
                }
                part.delete()
            }
            directory.listFiles()
                ?.filter { it.name != target.name && it.name.startsWith("lingshi-assistant-") }
                ?.forEach { it.delete() }
            return target
        }
    }

    /** 主源返回非成功 HTTP 状态时视为该源不可用，继续尝试备用源。 */
    private class SourceUnavailableException(message: String) : Exception(message)

    companion object {
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
