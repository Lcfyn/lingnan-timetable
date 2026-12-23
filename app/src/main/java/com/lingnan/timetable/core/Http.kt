package com.lingnan.timetable.core

import android.content.SharedPreferences
import com.google.gson.Gson
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

data class HttpResult(
    val status: Int,
    val url: String,
    val headers: Headers,
    val body: ByteArray,
) {
    val text: String get() = String(body, Charsets.UTF_8)
    val contentType: String get() = headers["Content-Type"].orEmpty()
}

data class StoredCookie(
    var name: String = "",
    var value: String = "",
    var domain: String = "",
    var path: String = "/",
    var expiresAt: Long = Long.MAX_VALUE,
    var secure: Boolean = false,
    var httpOnly: Boolean = false,
    var hostOnly: Boolean = true,
)

/** 私有的持久 Cookie 仓库：WebVPN 会话、CAS 会话、正方会话都只保存在本机。 */
class PersistentCookieJar(private val prefs: SharedPreferences) : CookieJar {
    private val gson = Gson()
    private val cookies = mutableListOf<Cookie>()

    init {
        load()
    }

    private fun load() {
        val raw = prefs.getString(KEY, null) ?: return
        runCatching {
            val stored = gson.fromJson(raw, Array<StoredCookie>::class.java) ?: return
            for (item in stored) {
                if (item.name.isBlank() || item.domain.isBlank()) continue
                val builder = Cookie.Builder()
                    .name(item.name)
                    .value(item.value)
                    .path(item.path.ifBlank { "/" })
                    .expiresAt(item.expiresAt.takeIf { it > 0 } ?: Long.MAX_VALUE)
                if (item.hostOnly) builder.hostOnlyDomain(item.domain.removePrefix("."))
                else builder.domain(item.domain.removePrefix("."))
                if (item.secure) builder.secure()
                if (item.httpOnly) builder.httpOnly()
                cookies.add(builder.build())
            }
        }.onFailure { cookies.clear() }
    }

    private fun persist() {
        val stored = cookies.map {
            StoredCookie(
                name = it.name,
                value = it.value,
                domain = it.domain,
                path = it.path,
                expiresAt = it.expiresAt,
                secure = it.secure,
                httpOnly = it.httpOnly,
                hostOnly = it.hostOnly,
            )
        }
        prefs.edit().putString(KEY, gson.toJson(stored)).apply()
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookieList: List<Cookie>) {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        for (cookie in cookieList) {
            cookies.removeAll {
                it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path
            }
            if (cookie.expiresAt >= now) cookies.add(cookie)
        }
        persist()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        if (cookies.removeAll { it.expiresAt < now }) persist()
        return cookies.filter { it.matches(url) }
    }

    @Synchronized
    fun addCookie(name: String, value: String, domain: String, path: String = "/") {
        if (name.isBlank() || value.isBlank() || domain.isBlank()) return
        val cookie = Cookie.Builder()
            .name(name)
            .value(value)
            .hostOnlyDomain(domain.removePrefix("."))
            .path(path)
            .build()
        cookies.removeAll {
            it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path
        }
        cookies.add(cookie)
        persist()
    }

    @Synchronized
    fun hasCookies(): Boolean = cookies.isNotEmpty()

    @Synchronized
    fun clear() {
        cookies.clear()
        prefs.edit().remove(KEY).apply()
    }

    companion object {
        private const val KEY = "cookies_json"
        const val PREFS_NAME = "lingnan_session"
    }
}

/**
 * WebVPN 网关的 HTTP 客户端。所有学校资源都走
 * `https://csvpn.lingnan.edu.cn/<scheme>/<加密主机>/<原始路径>`。
 */
class WebVpnClient(
    prefs: SharedPreferences,
    val baseUrl: String = DEFAULT_BASE_URL,
) {
    val base: HttpUrl = baseUrl.toHttpUrlOrNull() ?: throw IllegalArgumentException("invalid base url")
    val cookieJar = PersistentCookieJar(prefs)
    val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun url(path: String): String = baseUrl.trimEnd('/') + "/" + path.trimStart('/')

    fun targetUrl(targetUrl: String): String {
        val parsed = targetUrl.toHttpUrlOrNull() ?: throw ApiException("无效的教务系统地址。")
        val protocol = if ((parsed.scheme == "http" && parsed.port == 80) ||
            (parsed.scheme == "https" && parsed.port == 443)
        ) parsed.scheme else "${parsed.scheme}-${parsed.port}"
        val encryptedHost = Crypto.encryptWrdvpnHost(parsed.host)
        val query = parsed.encodedQuery?.let { "?$it" }.orEmpty()
        return baseUrl.trimEnd('/') + "/" + protocol + "/" + encryptedHost +
            parsed.encodedPath + query
    }

    fun execute(
        method: String,
        url: String,
        params: Map<String, String> = emptyMap(),
        form: Map<String, String>? = null,
        headers: Map<String, String> = emptyMap(),
        allowErrorStatus: Boolean = false,
    ): HttpResult {
        val parsed = url.toHttpUrlOrNull() ?: throw ApiException("无效的请求地址。")
        val urlBuilder = parsed.newBuilder()
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val upper = method.uppercase()
        val body = when (upper) {
            "POST" -> {
                val builder = FormBody.Builder()
                form.orEmpty().forEach { (k, v) -> builder.add(k, v) }
                builder.build()
            }
            "GET" -> null
            else -> throw IllegalArgumentException("unsupported method $method")
        }
        val requestBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
        headers.forEach { (k, v) -> requestBuilder.header(k, v) }
        val request = requestBuilder.method(upper, body).build()
        try {
            client.newCall(request).execute().use { response ->
                val result = HttpResult(
                    status = response.code,
                    url = response.request.url.toString(),
                    headers = response.headers,
                    body = response.body?.bytes() ?: ByteArray(0),
                )
                // 正方会话过期时网关会返回特有的 HTTP 901（响应体可能为空）。
                // 在抛出普通 HTTP 错误前转换为登录失效，让教务客户端可以自动
                // 通过统一身份认证重新进入，而不是把 901 当服务器故障展示。
                if (result.status == 901) {
                    throw SessionExpiredException("登录状态已失效，请重新登录。")
                }
                if (result.status >= 400 && !allowErrorStatus) {
                    throw ApiException("学校服务器暂时不可用（HTTP ${result.status}），请稍后重试。")
                }
                return result
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ApiException("访问学校服务器超时，请检查网络后重试。")
        } catch (e: UnknownHostException) {
            throw ApiException("无法连接学校服务器，请检查网络后重试。")
        } catch (e: IOException) {
            throw ApiException("网络连接失败：${e.message ?: "请检查网络后重试"}")
        }
    }

    /**
     * WebVPN 的浏览器脚本通过此桥接接口把后端 Cookie 写回页面；
     * 原生 HTTP 客户端不执行 JS，因此要主动获取并写入 CookieJar。
     */
    fun syncAppCookies(
        host: String,
        scheme: String,
        path: String = "/",
        referer: String? = null,
        required: Boolean = false,
        context: String = "后端应用",
    ): Int {
        val bridge = base.newBuilder()
            .encodedPath("/wengine-vpn/cookie")
            .query(null)
            .fragment(null)
            .build().toString()
        val response = execute(
            "GET", bridge,
            params = mapOf(
                "method" to "get",
                "host" to host,
                "scheme" to scheme,
                "path" to path.ifBlank { "/" },
                "vpn_timestamp" to System.currentTimeMillis().toString(),
            ),
            headers = mapOf("Referer" to (referer ?: url("/"))),
            // 桥接失败（网关会话过期、401 等）由下面按 required 决定是否忽略；
            // 不能在这里直接抛普通的 HTTP 错误，否则外层无法识别会话失效。
            allowErrorStatus = true,
        )
        if (response.status >= 400) {
            if (required) throw ApiException("获取${context}会话失败（HTTP ${response.status}）。")
            return 0
        }
        var applied = 0
        for (match in COOKIE_LINE.findAll(response.text)) {
            val name = match.groupValues[1]
            val value = match.groupValues[2].trim().trim('"')
            if (name.isBlank() || value.isBlank()) continue
            cookieJar.addCookie(name, value, base.host, "/")
            applied++
        }
        if (required && applied == 0) {
            throw ApiException("未能从 WebVPN 网关取得${context}会话 Cookie，请稍后重试。")
        }
        return applied
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://csvpn.lingnan.edu.cn"
        const val XHR_HEADERS = "X-Requested-With"
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
        private val COOKIE_LINE = Regex("""(?:^|[\r\n;])\s*([A-Za-z0-9_.-]+)=([^;\r\n]+)""")
    }
}

object HtmlUtil {
    fun unescape(value: String): String {
        var text = value
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
        text = Regex("&#(\\d+);").replace(text) { m ->
            runCatching { m.groupValues[1].toInt().toChar().toString() }.getOrDefault(m.value)
        }
        text = Regex("&#x([0-9a-fA-F]+);").replace(text) { m ->
            runCatching { m.groupValues[1].toInt(16).toChar().toString() }.getOrDefault(m.value)
        }
        return text
    }

    /** 去标签、`<br>` 视为顿号，随后折叠空白。用于教务表格单元格。 */
    fun cleanHtml(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val withBreaks = value.replace(Regex("(?i)<br\\s*/?>"), "、")
        val stripped = withBreaks.replace(Regex("(?s)<[^>]+>"), " ")
        return unescape(stripped).replace(Regex("\\s+"), " ").trim()
    }
}
