package com.lingnan.timetable.core

import com.google.gson.JsonParser
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 教务系统官方成绩单（学生成绩总表打印）的 PDF 内容与展示信息。 */
data class TranscriptDocument(
    val bytes: ByteArray,
    val formatLabel: String,
    val fileName: String,
) {
    val sizeBytes: Int get() = bytes.size
}

/** 成绩单打印的可选格式，code 是教务系统中的 gsdygx 值，随学校/培养方案不同。 */
data class TranscriptFormat(val code: String, val label: String)

/** 官方成绩单下载协议的纯解析逻辑，便于在 JVM 单元测试中覆盖教务系统响应。 */
object TranscriptPolicy {
    const val GNMKDM = "N558020"
    const val GENERIC_FAILURE = "成绩单生成失败，请稍后重试。"

    private val SELECT_PATTERN = Regex(
        """(?is)<select\b[^>]*\bid\s*=\s*["']gsdygx["'][^>]*>(.*?)</select>""",
    )
    private val OPTION_PATTERN = Regex("""(?is)<option\b([^>]*)>(.*?)</option>""")
    private val VALUE_PATTERN = Regex(
        """(?i)\bvalue\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""",
    )
    private val DISABLED_PATTERN = Regex("""(?i)\bdisabled\b""")

    fun parseFormats(html: String): List<TranscriptFormat> {
        val formats = mutableListOf<TranscriptFormat>()
        val select = SELECT_PATTERN.find(html) ?: return emptyList()
        for (option in OPTION_PATTERN.findAll(select.groupValues[1])) {
            val attrs = option.groupValues[1]
            if (DISABLED_PATTERN.containsMatchIn(attrs)) continue
            val valueMatch = VALUE_PATTERN.find(attrs) ?: continue
            val code = sequenceOf(valueMatch.groups[1], valueMatch.groups[2], valueMatch.groups[3])
                .mapNotNull { it?.value }
                .firstOrNull()
                .orEmpty()
                .let(HtmlUtil::unescape)
                .trim()
            val label = HtmlUtil.cleanHtml(option.groupValues[2])
            if (code.isNotBlank() && label.isNotBlank()) {
                formats += TranscriptFormat(code, label)
            }
        }
        return formats.distinctBy { it.code }
    }

    /**
     * dyList 接口可能直接返回 PDF，也可能返回带引号、转义斜杠或 `#成功` 后缀的文件路径。
     * 这里只提取路径文本，绝不把教务系统的原始响应作为错误提示展示给用户。
     */
    fun extractDownloadPath(raw: String): String? {
        var text = raw.removePrefix("\uFEFF").trim()
        if (text.isEmpty() || text.equals("null", ignoreCase = true)) return null
        text = when {
            text.startsWith("\"") -> runCatching { JsonParser.parseString(text).asString }.getOrNull().orEmpty()
            text.startsWith("{") -> {
                val obj = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return null
                sequenceOf("url", "path", "filePath", "fileUrl", "data")
                    .mapNotNull { key ->
                        obj.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                    }
                    .firstOrNull()
                    .orEmpty()
            }
            else -> text
        }
        var path = text.trim()
        if (path.isEmpty()) return null

        // 正常响应形如 "/jwglxt/templete/scorePrint/score_xxx.pdf#成功"，也有部署返回纯路径。
        path = path.replace("\\/", "/").replace("#成功", "").trim().trim('"').trim('\'')
        path = path.substringBefore('#').trim()
        if (!path.startsWith("http://") && !path.startsWith("https://")) {
            path = path.replace('\\', '/')
        }
        path = HtmlUtil.unescape(path).trim()
        if (path.isEmpty() || path.startsWith("<")) return null
        if (path.any { it.isWhitespace() || it in "<>" }) return null
        if (path.startsWith("/") || path.startsWith("http://") || path.startsWith("https://")) return path
        // 接受 templete/scorePrint/xxx.pdf 这类相对路径，由调用方补齐教务系统前缀。
        return path.takeIf { it.contains(".pdf", ignoreCase = true) && ".." !in it }
    }

    /** 把接口返回的下载地址限制在教务系统同源范围内，并转换为可请求的绝对路径。 */
    fun resolveDownloadPath(rawPath: String, prefix: String, targetHost: String): String? {
        val raw = rawPath.trim()
        if (raw.isEmpty()) return null
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            val uri = runCatching { URI(raw) }.getOrNull() ?: return null
            if (!uri.host.equals(targetHost, ignoreCase = true)) return null
            val path = uri.rawPath?.takeIf { it.isNotBlank() } ?: return null
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            return path + query
        }
        if (raw.startsWith("//") || ".." in raw) return null
        if (raw.startsWith("/")) return raw
        return prefix.trimEnd('/') + "/" + raw.removePrefix("./")
    }

    /** PDF 文件头可能位于文件开头附近，不能只凭接口 MIME 类型或状态码判断下载成功。 */
    fun isPdf(bytes: ByteArray): Boolean {
        val header = "%PDF-".toByteArray(Charsets.US_ASCII)
        val limit = minOf(bytes.size - header.size, 1024)
        if (limit < 0) return false
        for (start in 0..limit) {
            var matches = true
            for (offset in header.indices) {
                if (bytes[start + offset] != header[offset]) {
                    matches = false
                    break
                }
            }
            if (matches) return true
        }
        return false
    }

    fun suggestedFileName(timestampMillis: Long = System.currentTimeMillis()): String {
        val formatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm").withZone(ZoneId.systemDefault())
        return "岭南课表-成绩单_${formatter.format(Instant.ofEpochMilli(timestampMillis))}.pdf"
    }

    fun failureMessage(detail: String?): String {
        val text = detail?.trim().orEmpty()
        if (text.isEmpty() || text.length > 200) return GENERIC_FAILURE
        return if (text.startsWith("成绩单")) text else "成绩单生成失败：$text"
    }
}
