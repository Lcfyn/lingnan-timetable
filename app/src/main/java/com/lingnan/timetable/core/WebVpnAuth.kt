package com.lingnan.timetable.core

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl

data class CasLoginForm(
    val action: String,
    val inputs: Map<String, String>,
    val salt: String,
)

/**
 * 岭南师范学院 WebVPN + 统一身份认证（CAS）。
 *
 * 登录只需要学号和统一身份认证密码；成功后教务系统用 /sso/jziotlogin 单点进入。
 * 图形验证码由用户手动输入（通过 suspend 回调取得），错误时最多刷新重试 5 次。
 */
class WebVpnAuth(private val client: WebVpnClient) {
    suspend fun login(
        username: String,
        password: String,
        solveCaptcha: suspend (ByteArray) -> String,
    ) {
        val account = username.trim()
        if (account.isBlank() || password.isBlank()) throw ApiException("学号和密码不能为空。")
        var response = client.execute(
            "GET",
            client.url("/login"),
            params = mapOf("cas_login" to "true"),
        )
        var casUrl = response.url
        val casBase = CAS_BASE_PATTERN.find(casUrl)?.groupValues?.get(1)
            ?: throw ApiException("WebVPN 未跳转到预期的统一身份认证页面。")
        if (extractCasLoginForm(response.text) == null) {
            throw ApiException("未找到学校统一身份认证的账号密码登录表单，页面结构可能已更新。")
        }
        client.syncAppCookies(
            host = CAS_BACKEND_HOST,
            scheme = "https",
            path = "/authserver/login",
            referer = casUrl,
            required = true,
            context = "统一身份认证",
        )
        var forceCaptcha = false
        var lastError = ""
        for (attempt in 1..MAX_CAPTCHA_ATTEMPTS) {
            val form = extractCasLoginForm(response.text)
                ?: throw ApiException("统一身份认证登录页中没有找到账号密码表单。")
            val needCaptcha = forceCaptcha || checkNeedCaptcha(casBase, casUrl, account)
            val code = if (needCaptcha) {
                val image = fetchCaptchaImage(casBase, casUrl)
                solveCaptcha(image).replace(Regex("\\s+"), "").trim()
            } else ""
            if (form.salt.isBlank()) {
                throw ApiException("统一身份认证登录页没有返回密码加密盐值，页面结构可能已更新。")
            }
            val payload = form.inputs.toMutableMap()
            payload["username"] = account
            payload["password"] = Crypto.encryptCasPassword(password, form.salt)
            if (needCaptcha) payload["captcha"] = code
            if (!payload.containsKey("_eventId")) payload["_eventId"] = "submit"
            if (!payload.containsKey("cllt")) payload["cllt"] = "userNameLogin"
            if (!payload.containsKey("dllt")) payload["dllt"] = "generalLogin"
            if (!payload.containsKey("lt")) payload["lt"] = ""

            val postUrl = casPostUrl(form.action, casUrl)
            val origin = casOrigin(casUrl)
            response = client.execute(
                "POST",
                postUrl,
                form = payload,
                headers = mapOf(
                    "Referer" to casUrl,
                    "Origin" to origin,
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Upgrade-Insecure-Requests" to "1",
                ),
                // CAS 在用户名或密码错误时返回 HTTP 401，但响应体仍是带有
                // #showErrorTip 的登录页。先读取并解析它，才能告诉用户真正原因，
                // 而不是误报“学校服务器暂时不可用”。
                allowErrorStatus = true,
            )
            if (extractCasLoginForm(response.text) != null) {
                lastError = extractCasError(response.text)
                if (looksLikeCaptchaError(lastError)) {
                    if (attempt >= MAX_CAPTCHA_ATTEMPTS) {
                        throw ApiException("统一身份认证验证码连续 $MAX_CAPTCHA_ATTEMPTS 次未通过，请稍后重试。")
                    }
                    casUrl = response.url
                    client.syncAppCookies(
                        host = CAS_BACKEND_HOST,
                        scheme = "https",
                        path = "/authserver/login",
                        referer = casUrl,
                        required = false,
                        context = "统一身份认证",
                    )
                    forceCaptcha = true
                    continue
                }
                if (lastError.isNotBlank()) throw ApiException(casLoginErrorMessage(lastError))
                if (response.status >= 400) {
                    throw ApiException("统一身份认证登录请求返回 HTTP ${response.status}，请稍后重试。")
                }
                throw ApiException("统一身份认证登录未成功，服务器仍返回登录页。请核对学号和密码；若多次失败请稍后再试。")
            }
            finishCasLogin()
            return
        }
        throw ApiException("统一身份认证验证码连续 $MAX_CAPTCHA_ATTEMPTS 次未通过，请稍后重试。")
    }

    private fun checkNeedCaptcha(casBase: String, casUrl: String, username: String): Boolean {
        val response = client.execute(
            "GET",
            casBase + "checkNeedCaptcha.htl",
            params = mapOf("username" to username),
            headers = mapOf(
                WebVpnClient.XHR_HEADERS to "XMLHttpRequest",
                "Referer" to casUrl,
            ),
        )
        val data = runCatching {
            JsonParser.parseString(response.text).asJsonObject
        }.getOrNull() ?: return true
        return parseNeedCaptcha(data)
    }

    private fun parseNeedCaptcha(data: JsonObject): Boolean {
        val need = data.get("isNeed") ?: return true
        if (need.isJsonNull) return true
        if (need.isJsonPrimitive) {
            val primitive = need.asJsonPrimitive
            if (primitive.isBoolean) return primitive.asBoolean
            if (primitive.isNumber) return primitive.asInt != 0
            return primitive.asString.trim().lowercase() in setOf("true", "1", "yes")
        }
        return true
    }

    private fun fetchCaptchaImage(casBase: String, casUrl: String): ByteArray {
        val response = client.execute(
            "GET",
            casBase + "getCaptcha.htl?" + System.currentTimeMillis(),
            headers = mapOf(
                "Referer" to casUrl,
                "Accept" to "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
            ),
        )
        val image = response.body
        val valid = image.size >= 4 && (
            (image[0] == 0xFF.toByte() && image[1] == 0xD8.toByte()) ||
                (image[0] == 0x89.toByte() && image[1] == 0x50.toByte()) ||
                (image[0] == 0x47.toByte() && image[1] == 0x49.toByte())
            )
        if (!valid) throw ApiException("统一身份认证验证码接口返回的不是有效图片。")
        return image
    }

    private fun finishCasLogin() {
        val probe = client.execute("GET", client.url("/"))
        val path = probe.url.toHttpUrlOrNull()?.encodedPath?.trimEnd('/').orEmpty()
        val stillLogin = path.endsWith("/login") || probe.text.contains("id=\"cas-login\"")
        if (stillLogin) {
            throw ApiException("统一身份认证未建立 WebVPN 会话，WebVPN 仍要求登录。请稍后重试。")
        }
    }

    companion object {
        const val CAS_BACKEND_HOST = "authserver.lingnan.edu.cn"
        const val MAX_CAPTCHA_ATTEMPTS = 5
        private val CAS_BASE_PATTERN = Regex("""^(.*?/authserver/)""")
        private val FORM_PATTERN = Regex("""(?is)<form\b[^>]*>.*?</form>""")
        private val INPUT_PATTERN = Regex("""(?is)<input\b[^>]*>""")
        private val DISABLED_PATTERN = Regex("""(?i)\bdisabled(?:\s*=|\s|/?>)""")
        private val ERROR_IDS = listOf(
            "showErrorTip", "formErrorTip", "pwdErrorTip",
            "nameErrorTip", "captchaErrorTip", "error-message",
        )
        private const val FORM_ID = "pwdFromId"

        private fun attr(tag: String, name: String): String? {
            val pattern = Regex(
                """(?i)\b${Regex.escape(name)}\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""",
            )
            val match = pattern.find(tag) ?: return null
            return match.groups[1]?.value
                ?: match.groups[2]?.value
                ?: match.groups[3]?.value
                ?: ""
        }

        fun extractCasLoginForm(html: String): CasLoginForm? {
            for (formMatch in FORM_PATTERN.findAll(html)) {
                val formHtml = formMatch.value
                val openTag = Regex("""(?is)^<form\b[^>]*>""").find(formHtml)?.value ?: continue
                if (attr(openTag, "id") != FORM_ID) continue
                val action = HtmlUtil.unescape(attr(openTag, "action").orEmpty()).trim()
                if (action.isBlank()) continue
                val inputs = linkedMapOf<String, String>()
                var salt = ""
                for (inputMatch in INPUT_PATTERN.findAll(formHtml)) {
                    val tag = inputMatch.value
                    val id = attr(tag, "id").orEmpty()
                    if (id == "pwdEncryptSalt") {
                        salt = HtmlUtil.unescape(attr(tag, "value").orEmpty())
                    }
                    val name = attr(tag, "name").orEmpty()
                    val type = attr(tag, "type")?.lowercase() ?: "text"
                    if (name.isNotBlank() && type == "hidden" && !DISABLED_PATTERN.containsMatchIn(tag)) {
                        inputs[name] = HtmlUtil.unescape(attr(tag, "value").orEmpty())
                    }
                }
                return CasLoginForm(action, inputs, salt)
            }
            return null
        }

        fun extractCasError(html: String): String {
            for (elementId in ERROR_IDS) {
                val pattern = Regex(
                    """<([a-zA-Z][\w:-]*)\b[^>]*\s+id\s*=\s*["']${Regex.escape(elementId)}["']""" +
                        """[^>]*>(.*?)</\1\s*>""",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
                )
                val match = pattern.find(html) ?: continue
                val text = HtmlUtil.cleanHtml(match.groupValues[2])
                if (text.isNotBlank()) return text
            }
            return ""
        }

        fun looksLikeCaptchaError(message: String): Boolean {
            val lower = message.lowercase()
            // 学校 CAS 把图形验证码称为“图形动态码”，例如“图形动态码错误”。
            return listOf("验证码", "校验码", "动态码", "captcha").any { lower.contains(it) }
        }

        fun casLoginErrorMessage(error: String): String {
            val text = error.ifBlank { "服务器未说明原因" }
            val accountWords = listOf("密码", "账号", "帐户", "用户名", "学号", "锁定")
            return if (accountWords.any { text.contains(it) }) {
                "统一身份认证登录失败：$text。请核对学号和密码；连续失败次数过多可能导致账号被暂时限制登录，请勿反复尝试。"
            } else {
                "统一身份认证登录失败：$text。"
            }
        }

        fun casPostUrl(action: String, casUrl: String): String {
            val base = casUrl.toHttpUrl()
            val post = base.resolve(action) ?: throw ApiException("统一身份认证表单的提交地址无效。")
            val service = base.queryParameter("service")
            return if (!service.isNullOrBlank()) {
                post.newBuilder().addQueryParameter("service", service).build().toString()
            } else post.toString()
        }

        fun casOrigin(casUrl: String): String {
            val url = casUrl.toHttpUrl()
            val defaultPort = (url.scheme == "https" && url.port == 443) ||
                (url.scheme == "http" && url.port == 80)
            return if (defaultPort) "${url.scheme}://${url.host}"
            else "${url.scheme}://${url.host}:${url.port}"
        }
    }
}
