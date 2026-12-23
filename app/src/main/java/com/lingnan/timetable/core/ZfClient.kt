package com.lingnan.timetable.core

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 已登录 WebVPN 会话下的正方教务客户端。
 *
 * 课表复用 Python 版已经验证过的 `/kbcx/xskbcx_cxXsKb.html` 接口；
 * 成绩、考试接口在不同版本正方中可能带 `/jwglxt` 前缀，因此做了无前缀优先、
 * 兼容 `/jwglxt` 的可控回退。
 */
class ZfClient(
    private val webVpn: WebVpnClient,
    private val targetScheme: String = "http",
    private val targetHost: String = "jw.lingnan.edu.cn",
    private val targetPort: Int? = null,
) {
    private val recoveryLock = Any()

    @Volatile
    private var sessionGeneration = 0L

    /**
     * 执行一次教务访问；若学校后端会话过期，则通过 WebVPN 的 SSO 入口静默换新会话并重试一次。
     *
     * 不保存账号密码。这里只复用仍然有效的 WebVPN 登录态；如果 WebVPN 本身也过期，
     * [enterViaWebVpn] 会抛出 SessionExpiredException，由界面引导用户重新登录。
     * 多个页面同时发现会话过期时，只让其中一个线程执行刷新，其余线程共用新会话。
     */
    private fun <T> withSessionRecovery(block: () -> T): T {
        val generationAtStart = sessionGeneration
        return try {
            block()
        } catch (first: SessionExpiredException) {
            synchronized(recoveryLock) {
                if (sessionGeneration == generationAtStart) {
                    enterViaWebVpn()
                    sessionGeneration++
                }
            }
            try {
                block()
            } catch (again: SessionExpiredException) {
                throw SessionExpiredException("教务系统登录状态仍然失效，请重新登录。")
            }
        }
    }

    fun targetUrl(path: String, params: Map<String, String> = emptyMap()): String {
        val netloc = if (targetPort != null) "$targetHost:$targetPort" else targetHost
        val builder = "$targetScheme://$netloc$path".toHttpUrlOrNull()?.newBuilder()
            ?: throw ApiException("教务系统地址配置无效。")
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build().toString()
    }

    private fun syncTargetCookies(path: String, referer: String? = null): Int =
        webVpn.syncAppCookies(
            host = targetHost,
            scheme = targetScheme,
            path = path.ifBlank { "/" },
            referer = referer ?: webVpn.url("/"),
            required = false,
            context = "教务系统",
        )

    private fun request(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        form: Map<String, String>? = null,
        headers: Map<String, String> = emptyMap(),
        useDefaultHeaders: Boolean = true,
    ): HttpResult {
        val target = targetUrl(path, params)
        val url = webVpn.targetUrl(target)
        syncTargetCookies(path, webVpn.url("/"))
        val merged = linkedMapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language" to "zh-CN,zh;q=0.9",
        )
        if (!useDefaultHeaders) merged.clear()
        merged.putAll(headers)
        val response = webVpn.execute(method, url, form = form, headers = merged)
        syncTargetCookies(path, response.url)
        return response
    }

    private fun finalPath(response: HttpResult): String =
        response.url.toHttpUrlOrNull()?.encodedPath?.lowercase().orEmpty()

    private fun isWebVpnLogin(response: HttpResult): Boolean {
        if (WebVpnAuth.extractCasLoginForm(response.text) != null) return true
        val final = response.url.toHttpUrlOrNull() ?: return false
        return final.host == webVpn.base.host && final.encodedPath.trimEnd('/') == "/login"
    }

    private fun raiseIfWebVpnExpired(response: HttpResult) {
        if (isWebVpnLogin(response)) throw SessionExpiredException("WebVPN 登录状态已失效，请重新登录。")
    }

    private fun raiseIfSessionExpired(response: HttpResult) {
        raiseIfWebVpnExpired(response)
        val path = finalPath(response)
        if (
            "login_slogin" in path ||
            looksLikeZfLoginForm(response.text) ||
            ZfSessionPolicy.isExpiredBody(response.text)
        ) {
            throw SessionExpiredException("教务系统登录状态已失效，请重新登录。")
        }
    }

    /** 用统一身份认证单点进入教务系统，不需要单独输入教务密码。 */
    fun enterViaWebVpn() {
        val response = request(
            "GET",
            SSO_ENTRY_PATH,
            headers = mapOf("Upgrade-Insecure-Requests" to "1"),
        )
        raiseIfWebVpnExpired(response)
        val path = finalPath(response)
        if (
            "login_slogin" in path ||
            looksLikeZfLoginForm(response.text) ||
            ZfSessionPolicy.isExpiredBody(response.text)
        ) {
            throw SessionExpiredException("教务系统登录状态已失效，请重新登录。")
        }
    }

    fun fetchScheduleRaw(username: String, year: Int, term: Int): JsonObject =
        withSessionRecovery { fetchScheduleRawOnce(username, year, term) }

    private fun fetchScheduleRawOnce(username: String, year: Int, term: Int): JsonObject {
        val xqm = termToXqm(term)
        val referer = webVpn.targetUrl(targetUrl(LOGIN_PATH))
        val response = request(
            "POST",
            SCHEDULE_PATH,
            params = mapOf("gnmkdm" to "N2151", "su" to username),
            form = mapOf(
                "xnm" to year.toString(),
                "xqm" to xqm,
                "kzlx" to "ck",
            ),
            headers = mapOf(
                "X-Requested-With" to "XMLHttpRequest",
                "Referer" to referer,
            ),
        )
        raiseIfSessionExpired(response)
        val raw = parseJsonObject(response.text)
        if (!raw.has("kbList") || !raw.get("kbList").isJsonArray) {
            val keys = raw.keySet().take(10).joinToString("、").ifBlank { "（空）" }
            throw ApiException("课表接口返回的数据中没有 kbList 字段，可能接口已更新。实际字段：$keys")
        }
        return raw
    }

    /**
     * 成绩查询。不同学校部署的正方版本路径不一致，按顺序尝试；
     * 返回 JSON 对象且包含 items 数组才视为成功。
     */
    fun fetchGradesRaw(year: Int, term: Int): JsonObject =
        withSessionRecovery { fetchGradesRawOnce(year, term) }

    private fun fetchGradesRawOnce(year: Int, term: Int): JsonObject {
        // 与正方教务网页的列表查询请求保持一致。额外的筛选字段在部分部署上会被
        // 当作未知条件处理，因此这里只发送学年学期和通用的分页排序参数。
        val queryForm = listQueryForm(year, term)
        val queryParams = mapOf("doType" to "query", "gnmkdm" to "N305005")
        val candidates = listOf(
            GradeCandidate(
                "/cjcx/cjcx_cxXsgrcj.html",
                queryParams,
                queryForm,
            ),
            GradeCandidate(
                "/cjcx/cjcx_cxDgXscj.html",
                queryParams,
                queryForm,
            ),
            GradeCandidate(
                "/jwglxt/cjcx/cjcx_cxXsgrcj.html",
                queryParams,
                queryForm,
            ),
            GradeCandidate(
                "/jwglxt/cjcx/cjcx_cxDgXscj.html",
                queryParams,
                queryForm,
            ),
        )
        var lastError = ""
        for (candidate in candidates) {
            try {
                val refererUrl = webVpn.targetUrl(targetUrl(candidate.path))
                val response = request(
                    "POST",
                    candidate.path,
                    params = candidate.params,
                    form = candidate.form,
                    headers = mapOf(
                        "X-Requested-With" to "XMLHttpRequest",
                        "Referer" to refererUrl,
                    ),
                )
                raiseIfSessionExpired(response)
                val json = parseJsonObject(response.text)
                val items = json.get("items")
                if (items != null && items.isJsonArray) return json
                lastError = "${candidate.path} 返回的数据中没有 items 字段"
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: AppException) {
                lastError = "${candidate.path}：${e.message}"
            } catch (e: Exception) {
                lastError = "${candidate.path} 返回内容无法解析"
            }
        }
        throw ApiException("成绩查询失败：${lastError.ifBlank { "教务系统接口暂时不可用" }}。请稍后重试。")
    }

    /** 考试地点查询；兼容 `/kwgl/...Index.html`、`/kwgl/...` 以及带 jwglxt 前缀的部署。 */
    fun fetchExamsRaw(year: Int, term: Int): JsonObject =
        withSessionRecovery { fetchExamsRawOnce(year, term) }

    private fun fetchExamsRawOnce(year: Int, term: Int): JsonObject {
        val form = listQueryForm(year, term)
        val paths = listOf(
            "/kwgl/kscx_cxXsksxxIndex.html",
            "/jwglxt/kwgl/kscx_cxXsksxxIndex.html",
            "/kwgl/kscx_cxXsksxx.html",
        )
        var lastError = ""
        for (path in paths) {
            try {
                val refererUrl = webVpn.targetUrl(targetUrl(path))
                val response = request(
                    "POST",
                    path,
                    params = mapOf("doType" to "query", "gnmkdm" to "N358105"),
                    form = form,
                    headers = mapOf(
                        "X-Requested-With" to "XMLHttpRequest",
                        "Referer" to refererUrl,
                    ),
                )
                raiseIfSessionExpired(response)
                val json = parseJsonObject(response.text)
                val items = json.get("items")
                if (items != null && items.isJsonArray) return json
                lastError = "$path 返回的数据中没有 items 字段"
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: AppException) {
                lastError = "$path：${e.message}"
            } catch (e: Exception) {
                lastError = "$path 返回内容无法解析"
            }
        }
        throw ApiException("考试查询失败：${lastError.ifBlank { "教务系统接口暂时不可用" }}。请稍后重试。")
    }

    /**
     * 从教务系统「信息查询 → 学生成绩总表打印」生成并下载官方 PDF 成绩单。
     * 按岭南教务当前页面实际使用的根路径接口执行：加载页面 → 查询本人 → 读取可选格式
     * → 检查可打印 → 确认文件类型 → 生成 → 下载 PDF。
     */
    fun fetchTranscriptPdf(username: String): TranscriptDocument {
        try {
            return withSessionRecovery { fetchTranscriptPdfInternal(username) }
        } catch (e: SessionExpiredException) {
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ApiException("成绩单生成已取消。")
        } catch (e: ApiException) {
            // 不把网关/接口的原始响应透传到界面，只保留明确且可控的友好提示。
            val message = e.message.orEmpty().trim()
            val safe = when {
                message.startsWith("成绩单") -> message
                message.startsWith("访问学校服务器超时") ->
                    "成绩单生成失败：访问学校服务器超时，请检查网络后重试。"
                message.startsWith("无法连接学校服务器") || message.startsWith("网络连接失败") ->
                    "成绩单生成失败：无法连接学校服务器，请检查网络后重试。"
                message.startsWith("学校服务器暂时不可用") ->
                    "成绩单服务暂时不可用，请稍后重试。"
                else -> TranscriptPolicy.GENERIC_FAILURE
            }
            throw ApiException(safe)
        } catch (e: Exception) {
            throw ApiException(TranscriptPolicy.GENERIC_FAILURE)
        }
    }

    private fun fetchTranscriptPdfInternal(username: String): TranscriptDocument {
        val indexParams = linkedMapOf("gnmkdm" to TranscriptPolicy.GNMKDM, "layout" to "default")
        val page = request(
            "GET",
            TRANSCRIPT_INDEX_PATH,
            params = indexParams,
            headers = transcriptHeaders(ajax = false),
        )
        raiseIfSessionExpired(page)

        val queryParams = LinkedHashMap(indexParams).apply { put("doType", "query") }
        val query = request(
            "POST",
            TRANSCRIPT_INDEX_PATH,
            params = queryParams,
            form = TranscriptPolicy.studentQueryForm(),
            headers = transcriptHeaders(),
        )
        raiseIfSessionExpired(query)
        val student = TranscriptPolicy.parseStudent(query.text, username)
            ?: throw ApiException("成绩单生成失败：未找到当前账号的成绩单信息，请稍后重试。")

        val view = request(
            "GET",
            TRANSCRIPT_VIEW_PATH,
            params = linkedMapOf(
                "dyly" to "dy",
                "gnmkdm" to TranscriptPolicy.GNMKDM,
                "layout" to "default",
            ),
            headers = transcriptHeaders(),
        )
        raiseIfSessionExpired(view)
        val formats = TranscriptPolicy.parseFormats(view.text)
        val format = formats.firstOrNull { "中文" in it.label } ?: formats.firstOrNull()
            ?: throw ApiException("成绩单生成失败：当前暂未开放成绩单打印，请稍后重试。")
        val form = TranscriptPolicy.transcriptForm(student, format.code)

        val count = request("POST", TRANSCRIPT_COUNT_PATH, form = form, headers = transcriptHeaders())
        raiseIfSessionExpired(count)
        if (!count.text.contains("可打印")) {
            throw ApiException("成绩单生成失败：当前暂不能打印成绩单，请稍后重试。")
        }

        val fileTypeResponse = request(
            "POST",
            TRANSCRIPT_FILETYPE_PATH,
            form = form,
            headers = transcriptHeaders(),
        )
        raiseIfSessionExpired(fileTypeResponse)
        val fileType = TranscriptPolicy.parseFileType(fileTypeResponse.text)
        if (fileType != "pdf") {
            throw ApiException("成绩单生成失败：教务系统未返回 PDF 成绩单，请稍后重试。")
        }

        val createForm = LinkedHashMap(form).apply { put("wjlx", fileType) }
        val list = request(
            "POST",
            TRANSCRIPT_LIST_PATH,
            form = createForm,
            headers = transcriptHeaders(),
        )
        raiseIfSessionExpired(list)
        val rawTarget = TranscriptPolicy.extractDownloadPath(list.text)
            ?: throw ApiException("成绩单生成失败：教务系统未返回成绩单文件，请稍后重试。")
        val target = TranscriptPolicy.resolveDownloadPath(rawTarget, "", targetHost)
            ?: throw ApiException("成绩单生成失败：教务系统返回的成绩单下载地址无效，请稍后重试。")
        return downloadTranscript(target, format.label, transcriptHeaders())
    }

    private fun transcriptHeaders(ajax: Boolean = true): Map<String, String> {
        val index = targetUrl(
            TRANSCRIPT_INDEX_PATH,
            mapOf("gnmkdm" to TranscriptPolicy.GNMKDM, "layout" to "default"),
        )
        val headers = linkedMapOf(
            "Accept" to "text/html, application/xhtml+xml, application/json;q=0.9, */*;q=0.8",
            "Referer" to webVpn.targetUrl(index),
        )
        if (ajax) headers["X-Requested-With"] = "XMLHttpRequest"
        return headers
    }

    private fun downloadTranscript(
        targetPath: String,
        formatLabel: String,
        headers: Map<String, String>,
    ): TranscriptDocument {
        var lastMessage = ""
        for (attempt in 0 until TRANSCRIPT_DOWNLOAD_ATTEMPTS) {
            try {
                val response = request("GET", targetPath, headers = headers)
                raiseIfSessionExpired(response)
                if (TranscriptPolicy.isPdf(response.body)) {
                    if (TranscriptPolicy.hasTranscriptContent(response.body)) {
                        return TranscriptDocument(
                            bytes = response.body,
                            formatLabel = formatLabel,
                            fileName = TranscriptPolicy.suggestedFileName(),
                        )
                    }
                    lastMessage = TranscriptPolicy.NO_GRADE_FAILURE
                } else {
                    lastMessage = "成绩单 PDF 尚未生成，请稍后重试。"
                }
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw ApiException("成绩单生成已取消。")
            } catch (e: Exception) {
                lastMessage = e.message.orEmpty()
            }
            if (attempt < TRANSCRIPT_DOWNLOAD_ATTEMPTS - 1) {
                try {
                    Thread.sleep(700L * (attempt + 1))
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw ApiException("成绩单生成已取消。")
                }
            }
        }
        throw ApiException(lastMessage.ifBlank { "成绩单 PDF 尚未生成，请稍后重试。" })
    }

    private fun parseJsonObject(text: String): JsonObject {
        return try {
            val element = JsonParser.parseString(text)
            if (!element.isJsonObject) {
                throw ApiException("接口返回的 JSON 不是对象格式，可能登录被拦截或接口已更新。")
            }
            element.asJsonObject
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            val snippet = text.replace(Regex("\\s+"), " ").take(160)
            throw ApiException("接口返回的不是有效 JSON，可能接口已更新或登录被拦截。返回片段：$snippet")
        }
    }

    private data class GradeCandidate(
        val path: String,
        val params: Map<String, String>,
        val form: Map<String, String>,
    )

    companion object {
        const val LOGIN_PATH = "/xtgl/login_slogin.html"
        const val SSO_ENTRY_PATH = "/sso/jziotlogin"
        const val PUBLIC_KEY_PATH = "/xtgl/login_getPublicKey.html"
        const val SCHEDULE_PATH = "/kbcx/xskbcx_cxXsKb.html"
        private const val TRANSCRIPT_INDEX_PATH = "/bysxxcx/xscjzbdy_cxXscjzbdyIndex.html"
        private const val TRANSCRIPT_VIEW_PATH = "/bysxxcx/xscjzbdy_dyXscjzbView.html"
        private const val TRANSCRIPT_COUNT_PATH = "/bysxxcx/xscjzbdy_cxXsCount.html"
        private const val TRANSCRIPT_FILETYPE_PATH = "/bysxxcx/xscjzbdy_cxGswjlx.html"
        private const val TRANSCRIPT_LIST_PATH = "/bysxxcx/xscjzbdy_dyList.html"
        private const val TRANSCRIPT_DOWNLOAD_ATTEMPTS = 3

        fun termToXqm(term: Int): String = when (term) {
            1 -> "3"
            2 -> "12"
            3 -> "16"
            else -> throw ApiException("不支持的学期：$term")
        }

        /**
         * 新版正方成绩、考试列表接口共用的分页排序表单。
         * 只传网页实际提交的字段，避免各校部署把多余筛选字段当成未知条件。
         */
        fun listQueryForm(
            year: Int,
            term: Int,
            nowMillis: Long = System.currentTimeMillis(),
        ): LinkedHashMap<String, String> = linkedMapOf(
            "xnm" to year.toString(),
            "xqm" to termToXqm(term),
            "_search" to "false",
            "nd" to nowMillis.toString(),
            "queryModel.showCount" to "1000",
            "queryModel.currentPage" to "1",
            "queryModel.sortName" to "",
            "queryModel.sortOrder" to "asc",
            "time" to "0",
        )

        fun extractHiddenInput(html: String, name: String): String? {
            val tagPattern = Regex("""(?is)<input\b[^>]*>""")
            val namePattern = Regex("""(?i)\bname\s*=\s*["']${Regex.escape(name)}["']""")
            val valuePattern = Regex("""(?i)\bvalue\s*=\s*["']([^"']*)["']""")
            for (tag in tagPattern.findAll(html).map { it.value }) {
                if (!namePattern.containsMatchIn(tag)) continue
                val value = valuePattern.find(tag)?.groupValues?.get(1) ?: return null
                return HtmlUtil.unescape(value)
            }
            return null
        }

        fun extractZfCsrf(html: String): String? {
            val byName = extractHiddenInput(html, "csrftoken")
            if (!byName.isNullOrBlank()) return byName
            val tagPattern = Regex("""(?is)<input\b[^>]*>""")
            val idPattern = Regex("""(?i)\bid\s*=\s*["']csrftoken["']""")
            val valuePattern = Regex("""(?i)\bvalue\s*=\s*["']([^"']*)["']""")
            for (tag in tagPattern.findAll(html).map { it.value }) {
                if (!idPattern.containsMatchIn(tag)) continue
                val value = valuePattern.find(tag)?.groupValues?.get(1) ?: continue
                return HtmlUtil.unescape(value)
            }
            return null
        }

        fun looksLikeZfLoginForm(html: String): Boolean {
            val hasCsrf = !extractZfCsrf(html).isNullOrBlank()
            val hasAccount = Regex("""(?i)\bname\s*=\s*["']yhm["']""").containsMatchIn(html)
            val hasPassword = Regex("""(?i)\bname\s*=\s*["']mm["']""").containsMatchIn(html)
            return hasCsrf && hasAccount && hasPassword
        }
    }
}
