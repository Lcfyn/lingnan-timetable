package com.lingnan.timetable

import com.google.gson.JsonParser
import com.lingnan.timetable.core.UpdateApkDownloader
import com.lingnan.timetable.core.UpdateDownloadException
import com.lingnan.timetable.core.UpdateDownloadPolicy
import com.lingnan.timetable.core.UpdateInfo
import com.lingnan.timetable.core.UpdatePolicy
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class UpdateDownloadTest {
    private val payload = ByteArray(180_000) { (it % 251).toByte() }
    private val digest = UpdateDownloadPolicy.sha256Hex(payload)

    @Test
    fun parsesApkDigestAndSizeForIntegrityVerification() {
        val release = UpdatePolicy.parseRelease(
            JsonParser.parseString(
                """
                {
                  "tag_name": "v1.5.0",
                  "body": "应用内更新",
                  "html_url": "https://github.com/Lcfyn/lingnan-timetable/releases/tag/v1.5.0",
                  "assets": [{
                    "name": "LingshiAssistant-v1.5.0.apk",
                    "size": 5789001,
                    "digest": "sha256:$digest",
                    "browser_download_url": "https://github.com/Lcfyn/lingnan-timetable/releases/download/v1.5.0/LingshiAssistant-v1.5.0.apk"
                  }]
                }
                """.trimIndent(),
            ).asJsonObject,
        )
        assertNotNull(release)
        assertEquals(5789001L, release!!.apkSizeBytes)
        assertEquals(digest, release.apkSha256)
        val update = UpdatePolicy.availableUpdate("1.4.4", release)!!
        assertEquals(5789001L, update.apkSizeBytes)
        assertEquals(digest, update.apkSha256)

        // Malformed digest metadata must not be treated as a trusted checksum.
        val invalid = UpdatePolicy.parseRelease(
            JsonParser.parseString(
                """
                {"tag_name":"v1.5.0","html_url":"https://github.com/Lcfyn/lingnan-timetable/releases/tag/v1.5.0",
                 "assets":[{"name":"app.apk","digest":"sha256:not-a-digest","browser_download_url":"https://github.com/a/b/app.apk"}]}
                """.trimIndent(),
            ).asJsonObject,
        )
        assertNotNull(invalid)
        assertNull(invalid!!.apkSha256)
        assertNull(UpdatePolicy.parseRelease(
            JsonParser.parseString(
                """
                {"tag_name":"v1.5.0","html_url":"https://github.com/Lcfyn/lingnan-timetable/releases/tag/v1.5.0",
                 "assets":[{"name":"app.apk","digest":"sha256:$digest","browser_download_url":"http://example.com/app.apk"}]}
                """.trimIndent(),
            ).asJsonObject,
        )!!.apkSha256)
    }

    @Test
    fun policyFormatsProgressAndSanitizesVersionFilename() {
        assertEquals(0, UpdateDownloadPolicy.percent(-1, 100))
        assertEquals(0, UpdateDownloadPolicy.percent(10, 0))
        assertEquals(50, UpdateDownloadPolicy.percent(50, 100))
        assertEquals(100, UpdateDownloadPolicy.percent(500, 100))
        assertEquals("0 B", UpdateDownloadPolicy.formatBytes(0))
        assertEquals("1023 B", UpdateDownloadPolicy.formatBytes(1023))
        assertEquals("1.0 KB", UpdateDownloadPolicy.formatBytes(1024))
        assertEquals("1.5 KB", UpdateDownloadPolicy.formatBytes(1536))
        assertEquals("1.0 MB", UpdateDownloadPolicy.formatBytes(1024 * 1024))
        assertEquals("lingshi-assistant-1.5.0.apk", UpdateDownloadPolicy.filename("1.5.0"))
        assertEquals("lingshi-assistant-1_5_0-beta.apk", UpdateDownloadPolicy.filename(" 1/5/0-beta "))
        assertEquals("lingshi-assistant-update.apk", UpdateDownloadPolicy.filename("../"))
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            UpdateDownloadPolicy.sha256Hex("hello".toByteArray()),
        )
    }

    @Test
    fun downloadsThroughHttpToCacheWithProgressAndVerifiedHash() = runBlocking {
        val dir = Files.createTempDirectory("lingshi-update-test").toFile()
        try {
            ArtifactServer(payload).use { server ->
                val update = updateFor(server, size = payload.size.toLong(), hash = digest)
                var callSeen = false
                val progress = mutableListOf<Long>()
                var verifyingSeen = false
                val file = UpdateApkDownloader(dir, testClient()).download(
                    update = update,
                    onCall = { assertFalse(it.isCanceled()); callSeen = true },
                    onProgress = { progress += it.bytesDownloaded },
                    onVerifying = { verifyingSeen = true },
                )
                assertTrue(callSeen)
                assertTrue(verifyingSeen)
                assertEquals("lingshi-assistant-1.5.0.apk", file.name)
                assertArrayEquals(payload, file.readBytes())
                assertTrue(progress.isNotEmpty())
                assertEquals(payload.size.toLong(), progress.last())
                assertFalse(dir.listFiles().orEmpty().any { it.name.endsWith(".part") })
                val request = server.lastRequest.get()
                assertTrue(request, request.startsWith("GET /app.apk HTTP/1.1"))
                assertTrue(request, request.contains("User-Agent: LingnanTimetable-Android", ignoreCase = true))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsChecksumMismatchAndLeavesNoInstallableFile() = runBlocking {
        val dir = Files.createTempDirectory("lingshi-update-badhash").toFile()
        try {
            ArtifactServer(payload).use { server ->
                val update = updateFor(server, size = payload.size.toLong(), hash = "0".repeat(64))
                try {
                    UpdateApkDownloader(dir, testClient()).download(update)
                    fail("A mismatched APK must not be accepted")
                } catch (e: UpdateDownloadException) {
                    assertEquals("安装包校验失败，请重新下载", e.message)
                }
                assertTrue(dir.listFiles().isNullOrEmpty())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsHttpErrorAndWrongExpectedSize() = runBlocking {
        val dir = Files.createTempDirectory("lingshi-update-badresponse").toFile()
        try {
            ArtifactServer(payload, status = 404).use { server ->
                try {
                    UpdateApkDownloader(dir, testClient()).download(updateFor(server, size = null, hash = null))
                    fail("HTTP 404 must fail the download")
                } catch (e: UpdateDownloadException) {
                    assertEquals("下载失败（HTTP 404），请稍后重试", e.message)
                }
            }
            ArtifactServer(payload).use { server ->
                try {
                    UpdateApkDownloader(dir, testClient()).download(
                        updateFor(server, size = payload.size + 10L, hash = digest),
                    )
                    fail("A file that does not match the release size must fail")
                } catch (e: UpdateDownloadException) {
                    assertEquals("安装包下载不完整，请重试", e.message)
                }
            }
            assertTrue(dir.listFiles().isNullOrEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun usesPrimaryWithoutTouchingBackupWhenHealthy() = runBlocking {
        val dir = Files.createTempDirectory("lingshi-update-primary").toFile()
        try {
            ArtifactServer(payload).use { primary ->
                ArtifactServer(payload).use { backup ->
                    val update = updateFor(
                        primary,
                        size = payload.size.toLong(),
                        hash = digest,
                        fallbackServer = backup,
                    )
                    val file = UpdateApkDownloader(dir, testClient()).download(update)
                    assertArrayEquals(payload, file.readBytes())
                    assertEquals(1, primary.requestCount.get())
                    assertEquals(0, backup.requestCount.get())
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fallsBackToBackupWhenPrimaryReturnsHttpError() = runBlocking {
        val dir = Files.createTempDirectory("lingshi-update-http-fallback").toFile()
        try {
            ArtifactServer(payload, status = 503).use { primary ->
                ArtifactServer(payload).use { backup ->
                    val update = updateFor(
                        primary,
                        size = payload.size.toLong(),
                        hash = digest,
                        fallbackServer = backup,
                    )
                    val file = UpdateApkDownloader(dir, testClient()).download(update)
                    assertArrayEquals(payload, file.readBytes())
                    assertEquals(1, primary.requestCount.get())
                    assertEquals(1, backup.requestCount.get())
                    assertTrue(backup.lastRequest.get().startsWith("GET /app.apk HTTP/1.1"))
                    assertFalse(dir.listFiles().orEmpty().any { it.name.endsWith(".part") })
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fallsBackToBackupAfterPrimaryTimesOut() = runBlocking {
        val dir = Files.createTempDirectory("lingshi-update-timeout-fallback").toFile()
        try {
            ArtifactServer(payload).use { primary ->
                primary.responseDelayMs = 1_500
                ArtifactServer(payload).use { backup ->
                    val update = updateFor(
                        primary,
                        size = payload.size.toLong(),
                        hash = digest,
                        fallbackServer = backup,
                    )
                    val progress = mutableListOf<Long>()
                    val file = UpdateApkDownloader(dir, timeoutClient()).download(
                        update = update,
                        onProgress = { progress += it.bytesDownloaded },
                    )
                    assertArrayEquals(payload, file.readBytes())
                    assertEquals(1, primary.requestCount.get())
                    assertEquals(1, backup.requestCount.get())
                    assertTrue(progress.first() == 0L)
                    assertEquals(payload.size.toLong(), progress.last())
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun updateFor(
        server: ArtifactServer,
        size: Long?,
        hash: String?,
        fallbackServer: ArtifactServer? = null,
    ) = UpdateInfo(
        version = "1.5.0",
        notes = "test",
        releaseUrl = "https://github.com/Lcfyn/lingnan-timetable/releases/tag/v1.5.0",
        downloadUrl = "${server.baseUrl}/app.apk",
        isDirectApk = true,
        apkSizeBytes = size,
        apkSha256 = hash,
        fallbackDownloadUrl = fallbackServer?.let { "${it.baseUrl}/app.apk" },
    )

    private fun testClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun timeoutClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(1, TimeUnit.SECONDS)
        .readTimeout(250, TimeUnit.MILLISECONDS)
        .build()

    /** 与本机真实 HTTP 端口通信，验证 OkHttp 的流式读取和下载器写盘逻辑。 */
    private class ArtifactServer(private val payload: ByteArray, private val status: Int = 200) : AutoCloseable {
        private val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newSingleThreadExecutor()
        val lastRequest = AtomicReference("")
        val requestCount = AtomicInteger(0)
        @Volatile var responseDelayMs: Long = 0
        val baseUrl: String = "http://127.0.0.1:${socket.localPort}"
        @Volatile private var running = true

        init {
            executor.submit {
                while (running) {
                    val connection = try {
                        socket.accept()
                    } catch (e: Exception) {
                        if (!running) break else continue
                    }
                    try {
                        connection.use { client ->
                            val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                            val requestLine = reader.readLine() ?: return@use
                            val headers = StringBuilder(requestLine).append('\n')
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                                headers.append(line).append('\n')
                            }
                            lastRequest.set(headers.toString())
                            requestCount.incrementAndGet()
                            if (responseDelayMs > 0) Thread.sleep(responseDelayMs)
                            val out = client.getOutputStream()
                            val body = if (status == 200) payload else ByteArray(0)
                            val reason = when (status) {
                                200 -> "OK"
                                503 -> "Service Unavailable"
                                else -> "Not Found"
                            }
                            out.write(
                                ("HTTP/1.1 $status $reason\r\n" +
                                    "Content-Type: application/vnd.android.package-archive\r\n" +
                                    "Content-Length: ${body.size}\r\n" +
                                    "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII),
                            )
                            out.write(body)
                            out.flush()
                        }
                    } catch (_: Exception) {
                        // 超时测试中客户端会提前断开，服务器端写入失败属于预期。
                    }
                }
            }
        }

        override fun close() {
            running = false
            socket.close()
            executor.shutdownNow()
        }
    }
}
