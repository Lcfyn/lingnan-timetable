package com.lingnan.timetable

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.lingnan.timetable.core.AppVersion
import com.lingnan.timetable.core.GitHubAcceleration
import com.lingnan.timetable.core.UpdateChecker
import com.lingnan.timetable.core.UpdatePolicy
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class UpdateCheckTest {
    private val apkUrl =
        "https://github.com/Lcfyn/lingnan-timetable/releases/download/v1.1.0/LingnanTimetable-v1.1.0.apk"
    private val releaseUrl = "https://github.com/Lcfyn/lingnan-timetable/releases/tag/v1.1.0"

    @Test
    fun comparesNumericVersionComponents() {
        assertTrue(AppVersion.parse("v1.10.0")!! > AppVersion.parse("1.9.9")!!)
        assertTrue(AppVersion.parse("2.0")!! > AppVersion.parse("1.99.99")!!)
        assertEquals(0, AppVersion.parse("v1.1")!!.compareTo(AppVersion.parse("1.1.0")!!))
        assertEquals(0, AppVersion.parse("V1.1.0")!!.compareTo(AppVersion.parse("1.1.0")!!))
        assertNull(AppVersion.parse("nightly"))
        assertNull(AppVersion.parse("1..2"))
        assertNull(AppVersion.parse("v1.2.3.4.5"))
        assertNull(AppVersion.parse("1." + "9".repeat(30)))
    }

    @Test
    fun parsesReleaseAndSelectsNewerStableUpdate() {
        val json = JsonParser.parseString(
            """
            {
              "tag_name": "v1.1.0",
              "name": "岭南课表 v1.1.0",
              "body": "## 更新内容\n- 优化课表查询提示\n- 支持版本更新弹窗",
              "html_url": "$releaseUrl",
              "draft": false,
              "prerelease": false,
              "assets": [
                {"name": "SHA256SUMS.txt", "browser_download_url": "https://github.com/Lcfyn/lingnan-timetable/releases/download/v1.1.0/SHA256SUMS.txt"},
                {"name": "LingnanTimetable-v1.1.0.APK", "browser_download_url": "$apkUrl"}
              ]
            }
            """.trimIndent(),
        ).asJsonObject
        val release = UpdatePolicy.parseRelease(json)
        assertNotNull(release)
        assertTrue(release!!.notes.contains("版本更新弹窗"))
        assertEquals(apkUrl, release.apkUrl)

        val update = UpdatePolicy.availableUpdate("1.0.2", release)
        assertNotNull(update)
        assertEquals("1.1.0", update!!.version)
        assertEquals(apkUrl, update.downloadUrl)
        assertEquals(releaseUrl, update.releaseUrl)
        assertTrue(update.isDirectApk)
        assertNull(UpdatePolicy.availableUpdate("1.1.0", release))
        assertNull(UpdatePolicy.availableUpdate("1.2.0", release))
        assertNull(UpdatePolicy.availableUpdate("unknown", release))
    }

    @Test
    fun ignoresDraftPrereleaseInvalidAndOlderTags() {
        val base = releaseJson()
        val draft = base.deepCopy().apply { addProperty("draft", true) }
        assertNull(UpdatePolicy.availableUpdate("1.0.2", UpdatePolicy.parseRelease(draft)))
        val prerelease = base.deepCopy().apply { addProperty("prerelease", true) }
        assertNull(UpdatePolicy.availableUpdate("1.0.2", UpdatePolicy.parseRelease(prerelease)))
        val invalid = base.deepCopy().apply { addProperty("tag_name", "nightly-build") }
        assertNull(UpdatePolicy.availableUpdate("1.0.2", UpdatePolicy.parseRelease(invalid)))
        val older = base.deepCopy().apply { addProperty("tag_name", "v1.0.1") }
        assertNull(UpdatePolicy.availableUpdate("1.0.2", UpdatePolicy.parseRelease(older)))
        val missingHtml = base.deepCopy().apply { remove("html_url") }
        assertNull(UpdatePolicy.parseRelease(missingHtml))
    }

    @Test
    fun fallsBackToReleasePageAndHandlesMissingOrLongNotes() {
        val noApk = releaseJson().apply {
            add("assets", JsonParser.parseString("""[{"name":"README.txt","browser_download_url":"https://github.com/Lcfyn/lingnan-timetable/releases/download/v1.1.0/README.txt"}]""").asJsonArray)
            addProperty("body", "")
        }
        val fallback = UpdatePolicy.availableUpdate("1.0.2", UpdatePolicy.parseRelease(noApk))!!
        assertFalse(fallback.isDirectApk)
        assertEquals(releaseUrl, fallback.downloadUrl)
        assertEquals("暂无更新说明。", fallback.notes)

        val longNotes = releaseJson().apply {
            addProperty("body", "更新".repeat(2000))
            add("assets", JsonParser.parseString("""[{"name":"app.apk","browser_download_url":"http://insecure.example/app.apk"}]""").asJsonArray)
        }
        val trimmed = UpdatePolicy.availableUpdate("1.0.2", UpdatePolicy.parseRelease(longNotes))!!
        assertFalse(trimmed.isDirectApk)
        assertEquals(UpdatePolicy.MAX_NOTES_LENGTH + 1, trimmed.notes.length)
        assertTrue(trimmed.notes.endsWith("…"))
        assertEquals(releaseUrl, trimmed.downloadUrl)
    }

    @Test
    fun checkerCallsLatestReleaseEndpointAndParsesHttpResponse() {
        LocalReleaseServer(releaseJson().toString()).use { server ->
            val checker = UpdateChecker(apiBase = server.baseUrl, fallbackApiBase = null)
            val update = checker.checkForUpdate("1.0.2")
            assertNotNull(update)
            assertEquals("1.1.0", update!!.version)
            assertEquals(GitHubAcceleration.wrap(apkUrl), update.downloadUrl)
            assertEquals(GitHubAcceleration.wrap(releaseUrl), update.releaseUrl)
            val request = server.requests.toString()
            assertTrue(request, request.contains("/repos/${UpdateChecker.GITHUB_OWNER}/${UpdateChecker.GITHUB_REPO}/releases/latest"))
            assertTrue(request, request.contains("application/vnd.github+json", ignoreCase = true))
            assertTrue(request, request.contains("LingnanTimetable-Android"))
            assertNull(checker.checkForUpdate("1.1.0"))
        }
    }

    @Test
    fun defaultLinksPreferNewMirrorAndKeepGhProxyAsBackup() {
        assertEquals("https://xsadwsd.kdns.fr/https://api.github.com", UpdateChecker.DEFAULT_API_BASE)
        assertEquals("https://gh-proxy.org/https://api.github.com", UpdateChecker.DEFAULT_FALLBACK_API_BASE)
        assertEquals(
            "https://xsadwsd.kdns.fr/https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest",
            UpdateChecker.latestReleaseUrl(),
        )
        assertEquals(
            "https://gh-proxy.org/https://api.github.com/repos/Lcfyn/lingnan-timetable/releases/latest",
            UpdateChecker.latestReleaseUrl(UpdateChecker.DEFAULT_FALLBACK_API_BASE),
        )
        assertEquals("https://xsadwsd.kdns.fr/$apkUrl", GitHubAcceleration.wrap(apkUrl))
        assertEquals("https://xsadwsd.kdns.fr/$releaseUrl", GitHubAcceleration.wrap(releaseUrl))
        assertEquals("https://gh-proxy.org/$apkUrl", GitHubAcceleration.wrapBackup(apkUrl))
        assertEquals("https://gh-proxy.org/$releaseUrl", GitHubAcceleration.wrapBackup(releaseUrl))
        assertEquals(
            "https://gh-proxy.org/https://objects.githubusercontent.com/releases/app.apk",
            GitHubAcceleration.wrap("https://gh-proxy.org/https://objects.githubusercontent.com/releases/app.apk"),
        )
        assertEquals(
            "https://objects.githubusercontent.com/releases/app.apk",
            GitHubAcceleration.wrap("https://objects.githubusercontent.com/releases/app.apk"),
        )
        assertEquals("http://127.0.0.1:8080/latest", GitHubAcceleration.wrap("http://127.0.0.1:8080/latest"))
        assertEquals("https://example.com/app.apk", GitHubAcceleration.wrap("https://example.com/app.apk"))
        assertEquals("not a url", GitHubAcceleration.wrap("not a url"))

        val update = UpdatePolicy.availableUpdate("1.0.2", UpdatePolicy.parseRelease(releaseJson()))!!
        assertEquals(apkUrl, update.fallbackDownloadUrl)
        val accelerated = GitHubAcceleration.wrapUpdate(update)
        assertEquals("https://xsadwsd.kdns.fr/$apkUrl", accelerated.downloadUrl)
        assertEquals("https://gh-proxy.org/$apkUrl", accelerated.fallbackDownloadUrl)
        assertEquals("https://xsadwsd.kdns.fr/$releaseUrl", accelerated.releaseUrl)
    }

    @Test
    fun checkerUsesPrimaryWithoutTouchingBackupWhenHealthy() {
        LocalReleaseServer(releaseJson().toString()).use { primary ->
            LocalReleaseServer("""{"message":"must not be used"}""").use { backup ->
                val checker = UpdateChecker(
                    client = localClient(),
                    apiBase = primary.baseUrl,
                    fallbackApiBase = backup.baseUrl,
                )
                assertNotNull(checker.checkForUpdate("1.0.2"))
                assertNull(checker.checkForUpdate("1.1.0"))
                assertEquals(2, primary.requestCount.get())
                assertEquals(0, backup.requestCount.get())
            }
        }
    }

    @Test
    fun checkerFallsBackWhenPrimaryIsRateLimited() {
        LocalReleaseServer("""{"message":"API rate limit exceeded"}""").use { primary ->
            primary.status.set(403)
            LocalReleaseServer(releaseJson().toString()).use { backup ->
                val checker = UpdateChecker(
                    client = localClient(),
                    apiBase = primary.baseUrl,
                    fallbackApiBase = backup.baseUrl,
                )
                val update = checker.checkForUpdate("1.0.2")
                assertNotNull(update)
                assertEquals("1.1.0", update!!.version)
                assertEquals("https://xsadwsd.kdns.fr/$apkUrl", update.downloadUrl)
                assertEquals("https://gh-proxy.org/$apkUrl", update.fallbackDownloadUrl)
                assertEquals(1, primary.requestCount.get())
                assertEquals(1, backup.requestCount.get())
            }
        }
    }

    @Test
    fun checkerFallsBackAfterPrimaryTimesOut() {
        LocalReleaseServer(releaseJson().toString()).use { primary ->
            primary.responseDelayMs = 1_500
            LocalReleaseServer(releaseJson().toString()).use { backup ->
                val checker = UpdateChecker(
                    client = localClient(),
                    apiBase = primary.baseUrl,
                    fallbackApiBase = backup.baseUrl,
                    primaryTimeoutMs = 250,
                )
                val update = checker.checkForUpdate("1.0.2")
                assertNotNull(update)
                assertEquals("1.1.0", update!!.version)
                assertEquals(1, primary.requestCount.get())
                assertEquals(1, backup.requestCount.get())
            }
        }
    }

    @Test
    fun checkerFailsSilentlyForHttpErrorsOrInvalidJson() {
        LocalReleaseServer("""{"message":"Not Found"}""").use { server ->
            server.status.set(404)
            val checker = UpdateChecker(apiBase = server.baseUrl, fallbackApiBase = null)
            assertNull(checker.checkForUpdate("1.0.2"))
            server.status.set(200)
            server.body.set("not json at all")
            assertNull(checker.checkForUpdate("1.0.2"))
            server.body.set("""{"tag_name":123,"html_url":false}""")
            assertNull(checker.checkForUpdate("1.0.2"))
            server.status.set(500)
            server.body.set(releaseJson().toString())
            assertNull(checker.checkForUpdate("1.0.2"))
        }
    }

    private fun localClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(1, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(2, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private fun releaseJson(): JsonObject = JsonParser.parseString(
        """
        {
          "tag_name": "v1.1.0",
          "name": "岭南课表 v1.1.0",
          "body": "修复下一学期课表空数据提示；新增版本更新弹窗。",
          "html_url": "$releaseUrl",
          "draft": false,
          "prerelease": false,
          "assets": [
            {"name": "LingnanTimetable-v1.1.0.apk", "browser_download_url": "$apkUrl"}
          ]
        }
        """.trimIndent(),
    ).asJsonObject

    /** 真实走一层本机 HTTP，验证 OkHttp 请求路径/请求头和响应解析，无需额外测试依赖。 */
    private class LocalReleaseServer(initialBody: String) : AutoCloseable {
        val status = AtomicInteger(200)
        val body = AtomicReference(initialBody)
        val requests = AtomicReference("")
        val requestCount = AtomicInteger(0)
        @Volatile var responseDelayMs: Long = 0
        private val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newSingleThreadExecutor()
        @Volatile private var running = true
        val baseUrl: String = "http://127.0.0.1:${socket.localPort}"

        init {
            executor.submit {
                while (running) {
                    val client = try {
                        socket.accept()
                    } catch (e: Exception) {
                        if (!running) break else continue
                    }
                    try {
                        client.use { connection ->
                            val reader = connection.getInputStream().bufferedReader(Charsets.UTF_8)
                            val requestLine = reader.readLine() ?: return@use
                            val headers = StringBuilder()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                                headers.append(line).append('\n')
                            }
                            requests.set("$requestLine\n$headers")
                            requestCount.incrementAndGet()
                            if (responseDelayMs > 0) Thread.sleep(responseDelayMs)
                            val bytes = body.get().toByteArray(Charsets.UTF_8)
                            val code = status.get()
                            val reason = when (code) {
                                200 -> "OK"
                                403 -> "Forbidden"
                                404 -> "Not Found"
                                else -> "Internal Server Error"
                            }
                            val out = connection.getOutputStream()
                            out.write(
                                ("HTTP/1.1 $code $reason\r\n" +
                                    "Content-Type: application/json; charset=utf-8\r\n" +
                                    "Content-Length: ${bytes.size}\r\n" +
                                    "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII),
                            )
                            out.write(bytes)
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
