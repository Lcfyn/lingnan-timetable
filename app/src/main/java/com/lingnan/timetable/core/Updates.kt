package com.lingnan.timetable.core

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/** 数字版本号，例如 1.10.0；按段比较，缺失的段按 0 处理。 */
data class AppVersion(val parts: List<Int>) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int {
        val length = maxOf(parts.size, other.parts.size)
        for (index in 0 until length) {
            val result = parts.getOrElse(index) { 0 }.compareTo(other.parts.getOrElse(index) { 0 })
            if (result != 0) return result
        }
        return 0
    }

    override fun toString(): String = parts.joinToString(".")

    companion object {
        private val PATTERN = Regex("^[vV]?(\\d+(?:\\.\\d+){0,3})(?:[-+].*)?$")

        fun parse(raw: String): AppVersion? {
            val match = PATTERN.matchEntire(raw.trim()) ?: return null
            val numbers = match.groupValues[1].split('.').map { part ->
                if (part.length > 6) return null
                part.toIntOrNull() ?: return null
            }
            return AppVersion(numbers)
        }
    }
}

data class ReleaseInfo(
    val tagName: String,
    val notes: String,
    val releaseUrl: String,
    val apkUrl: String?,
    val draft: Boolean,
    val prerelease: Boolean,
    val apkSizeBytes: Long? = null,
    val apkSha256: String? = null,
)

data class UpdateInfo(
    val version: String,
    val notes: String,
    val releaseUrl: String,
    val downloadUrl: String,
    val isDirectApk: Boolean,
    val apkSizeBytes: Long? = null,
    val apkSha256: String? = null,
)

/** 国内网络访问 GitHub 时统一走 gh-proxy.org 加速；仅改写 GitHub 的 HTTPS 地址。 */
object GitHubAcceleration {
    const val PROXY_PREFIX = "https://gh-proxy.org/"
    private val GITHUB_HOSTS = setOf("github.com", "api.github.com")

    fun wrap(url: String): String {
        val raw = url.trim()
        if (raw.startsWith(PROXY_PREFIX)) return raw
        val uri = runCatching { URI(raw) }.getOrNull() ?: return raw
        val github = uri.scheme.equals("https", ignoreCase = true) &&
            GITHUB_HOSTS.any { uri.host.equals(it, ignoreCase = true) }
        return if (github) PROXY_PREFIX + raw else raw
    }

    fun wrapUpdate(info: UpdateInfo): UpdateInfo = info.copy(
        releaseUrl = wrap(info.releaseUrl),
        downloadUrl = wrap(info.downloadUrl),
    )
}

/** 从 GitHub Releases API 的 JSON 中提取更新信息，并决定当前安装版本是否需要提示更新。 */
object UpdatePolicy {
    const val MAX_NOTES_LENGTH = 1600
    private const val NO_NOTES = "暂无更新说明。"

    fun parseRelease(json: JsonObject): ReleaseInfo? {
        val tag = json.stringValue("tag_name")?.trim().orEmpty()
        if (tag.isBlank()) return null
        val htmlUrl = json.stringValue("html_url")?.trim().orEmpty()
        if (!isHttpsUrl(htmlUrl)) return null
        val assets = (json.get("assets") as? com.google.gson.JsonArray)
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()
        val apk = assets.firstNotNullOfOrNull { asset ->
            val name = asset.stringValue("name").orEmpty()
            val url = asset.stringValue("browser_download_url").orEmpty()
            asset.takeIf { name.endsWith(".apk", ignoreCase = true) && isHttpsUrl(url) }
        }
        val apkUrl = apk?.stringValue("browser_download_url")
        val apkSize = apk?.let { asset ->
            (asset.get("size") as? com.google.gson.JsonPrimitive)
                ?.takeIf { it.isNumber }
                ?.asLong
                ?.takeIf { it > 0 }
        }
        val apkSha256 = apk?.stringValue("digest")
            ?.trim()
            ?.lowercase()
            ?.removePrefix("sha256:")
            ?.takeIf { SHA256_PATTERN.matches(it) }
        return ReleaseInfo(
            tagName = tag,
            notes = json.stringValue("body").orEmpty(),
            releaseUrl = htmlUrl,
            apkUrl = apkUrl,
            draft = json.booleanValue("draft") ?: false,
            prerelease = json.booleanValue("prerelease") ?: false,
            apkSizeBytes = apkSize,
            apkSha256 = apkSha256,
        )
    }

    fun availableUpdate(currentVersion: String, release: ReleaseInfo?): UpdateInfo? {
        if (release == null || release.draft || release.prerelease) return null
        val current = AppVersion.parse(currentVersion) ?: return null
        val latest = AppVersion.parse(release.tagName) ?: return null
        if (latest <= current) return null
        val notes = release.notes.trim().ifBlank { NO_NOTES }.let { text ->
            if (text.length > MAX_NOTES_LENGTH) text.take(MAX_NOTES_LENGTH).trimEnd() + "…" else text
        }
        val apk = release.apkUrl?.takeIf { isHttpsUrl(it) }
        return UpdateInfo(
            version = latest.toString(),
            notes = notes,
            releaseUrl = release.releaseUrl,
            downloadUrl = apk ?: release.releaseUrl,
            isDirectApk = apk != null,
            apkSizeBytes = release.apkSizeBytes.takeIf { apk != null },
            apkSha256 = release.apkSha256.takeIf { apk != null },
        )
    }

    private fun isHttpsUrl(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    private fun JsonObject.stringValue(name: String): String? {
        val element: JsonElement = get(name) ?: return null
        if (element.isJsonNull || !element.isJsonPrimitive) return null
        val primitive = element.asJsonPrimitive
        return if (primitive.isString) primitive.asString else null
    }

    private fun JsonObject.booleanValue(name: String): Boolean? {
        val element: JsonElement = get(name) ?: return null
        if (element.isJsonNull || !element.isJsonPrimitive) return null
        val primitive = element.asJsonPrimitive
        return if (primitive.isBoolean) primitive.asBoolean else null
    }

    private val SHA256_PATTERN = Regex("^[0-9a-f]{64}$")
}

/**
 * 读取本仓库最新正式 Release。只读公开的 GitHub API，不发送任何账号、Cookie 或设备信息。
 * API、下载链接和发布页统一经 gh-proxy.org 加速，返回给界面的地址均已可直接访问。
 * 网络失败、限流、无 Release 或响应异常都静默返回 null，不影响 App 正常使用。
 */
class UpdateChecker(
    private val client: OkHttpClient = defaultClient(),
    private val apiBase: String = DEFAULT_API_BASE,
) {
    fun checkForUpdate(
        currentVersion: String,
        owner: String = GITHUB_OWNER,
        repo: String = GITHUB_REPO,
    ): UpdateInfo? {
        val url = latestReleaseUrl(apiBase, owner, repo)
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "LingnanTimetable-Android")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val element = JsonParser.parseString(body)
                val release = (element as? JsonObject)?.let(UpdatePolicy::parseRelease) ?: return null
                UpdatePolicy.availableUpdate(currentVersion, release)?.let(GitHubAcceleration::wrapUpdate)
            }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val GITHUB_OWNER = "Lcfyn"
        const val GITHUB_REPO = "lingnan-timetable"
        const val DEFAULT_API_BASE = "https://gh-proxy.org/https://api.github.com"

        fun latestReleaseUrl(
            apiBase: String = DEFAULT_API_BASE,
            owner: String = GITHUB_OWNER,
            repo: String = GITHUB_REPO,
        ): String = apiBase.trimEnd('/') + "/repos/$owner/$repo/releases/latest"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
