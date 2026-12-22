package com.lingnan.timetable.core

import com.google.gson.JsonObject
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

/**
 * 从成绩总表打印页的学生列表里只保留生成成绩单所需的字段。
 * 同学号匹配，绝不把身份证号、手机号等无关信息带入打印流程或显示在界面上。
 */
data class TranscriptStudent(
    val rowKey: String,
    val studentId: String,
    val instituteId: String,
    val gradeId: String,
    val majorId: String,
    val classId: String,
    val graduationStatus: String,
    val enrollmentStatus: String,
)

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
     * 解析「学生成绩总表打印」页面的 jqGrid 响应。
     * 只返回学号与当前登录账号完全一致的一行，未找到或必要字段不完整时返回 null。
     */
    fun parseStudent(raw: String, expectedStudentId: String): TranscriptStudent? {
        val expected = expectedStudentId.trim()
        if (expected.isEmpty()) return null
        val element = runCatching { JsonParser.parseString(raw.removePrefix("\uFEFF")) }.getOrNull()
        if (element == null || !element.isJsonObject) return null
        val items = element.asJsonObject.get("items")
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray ?: return null
        val row = items.asSequence()
            .filter { it.isJsonObject }
            .map { it.asJsonObject }
            .firstOrNull { it.string("xh").trim() == expected } ?: return null
        val values = listOf(
            "xh_id", "xh", "jg_id", "njdm_id", "zyh_id", "bh_id", "sfby_dm", "sfzx",
        ).map { row.string(it).trim() }
        if (values.any { it.isEmpty() }) return null
        return TranscriptStudent(
            rowKey = values[0],
            studentId = values[1],
            instituteId = values[2],
            gradeId = values[3],
            majorId = values[4],
            classId = values[5],
            graduationStatus = values[6],
            enrollmentStatus = values[7],
        )
    }

    /** 成绩总表打印页最初加载 jqGrid 时的查询表单；不携带任何额外筛选条件。 */
    fun studentQueryForm(nowMillis: Long = System.currentTimeMillis()): LinkedHashMap<String, String> =
        linkedMapOf(
            "_search" to "false",
            "nd" to nowMillis.toString(),
            "rows" to "20",
            "page" to "1",
            "sidx" to "",
            "sord" to "asc",
            "jg_id" to "",
            "njdm_id" to "",
            "zyh_id" to "",
            "bh_id" to "",
            "xh" to "",
            "sfby_dm" to "",
            "sfzx" to "",
            "shzt" to "",
            "xwshzt" to "",
            "fxshzt" to "",
            "fxxwshzt" to "",
            "byfzrq" to "",
            "bmlbdm" to "",
            "byrq" to "",
        )

    /**
     * 按官方打印页 dyParamMap 生成成绩总表表单。
     *
     * 打印弹窗里的页面级筛选控件实际并不存在，教务网页的 jQuery 对它们取值得到空字符串。
     * 尤其不能把学生列表里的 sfzx 当作筛选码：它是供人阅读的「是/否」，提交后会让教务
     * 筛选不到任何学生，最终仍返回一个合法但只有「没有成绩数据!」的 PDF。是否在籍等情况
     * 已经由本页选择的那一行 ids 确定；这里只提交官方真正有值的 ids、培养方案格式和空的
     * 打印设置项。若教务页面以后给筛选控件加上默认值，也应以其提交代码为准，不能猜显示文案。
     */
    fun transcriptForm(student: TranscriptStudent, formatCode: String): LinkedHashMap<String, String> =
        linkedMapOf(
            "jg_id" to "",
            "njdm_id" to "",
            "zyh_id" to "",
            "bh_id" to "",
            "xh" to "",
            "gsdygx" to formatCode,
            "bmlbdm" to "",
            "ids" to student.rowKey,
            "sfby_dm" to "",
            "sfzx" to "",
            "shzt" to "",
            "xwshzt" to "",
            "bdykcxzDms" to "",
            "cytjkcxzDms" to "",
            "cytjkclbDms" to "",
            "cytjkcgsDms" to "",
            "bjgbdykcxzDms" to "",
            "bjgbdyxxkcxzDms" to "",
            "djksxmDms" to "",
            "cjbzmcDms" to "",
            "zdyfsxmDms" to "",
            "bdymaxcjbzmcDms" to "",
            "cjdySzxs" to "",
        )

    /** cxGswjlx 返回 JSON 字符串 `"pdf"`；兼容直接返回纯文本的部署。 */
    fun parseFileType(raw: String): String {
        val text = raw.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return ""
        val value = if (text.startsWith("\"")) {
            runCatching { JsonParser.parseString(text).asString }.getOrNull() ?: text
        } else {
            text
        }
        return value.trim().trim('"', '\'').lowercase()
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

        // 正常响应形如 "/templete/scorePrint/score_xxx.pdf#成功"，也有部署返回纯路径。
        // 带 # 的响应必须是成功结果，不把教务系统的失败说明误当作下载地址。
        path = path.replace("\\/", "/").trim().trim('"').trim('\'')
        val marker = path.indexOf('#')
        if (marker >= 0) {
            if ("成功" !in path.substring(marker + 1)) return null
            path = path.substring(0, marker).trim()
        }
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

    /**
     * 服务端可能用 HTTP 200 返回一个合法 PDF，但正文只有「没有成绩数据!」。
     * 这种文件不能当作打印成功交给用户；确认能解码出成绩单正文且不是该占位结果。
     */
    fun hasTranscriptContent(bytes: ByteArray): Boolean {
        if (!isPdf(bytes)) return false
        val text = PdfTextReader.extractText(bytes)
        val compact = text.filterNot { it.isWhitespace() }
        if (compact.length < MIN_TRANSCRIPT_TEXT_LENGTH) return false
        return !compact.contains(NO_GRADE_DATA_MARKER)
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

    private fun JsonObject.string(key: String): String {
        val element = get(key) ?: return ""
        if (!element.isJsonPrimitive) return ""
        val primitive = element.asJsonPrimitive
        return if (primitive.isString || primitive.isNumber || primitive.isBoolean) primitive.asString else ""
    }

    private const val NO_GRADE_DATA_MARKER = "没有成绩数据"
    private const val MIN_TRANSCRIPT_TEXT_LENGTH = 30
    const val NO_GRADE_FAILURE = "成绩单生成失败：教务系统返回的成绩单没有成绩数据，请稍后重试。"
}
