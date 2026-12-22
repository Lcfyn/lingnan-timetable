package com.lingnan.timetable.core

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * 教务打印引擎生成的成绩单使用嵌入子集字体（ToUnicode CMap + Flate 内容流）。
 * 为识别「有 PDF 外壳、正文却只有没有成绩数据」的错误结果，这里只做必要的文本解码：
 * 解压流 → 读取 ToUnicode 映射 → 解码内容流中的字符串。它不是通用 PDF 渲染器，
 * 也不访问网络或写文件；无法解析时返回空文本，由调用方选择保守处理。
 */
internal object PdfTextReader {
    private const val MAX_STREAM_BYTES = 2 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 8 * 1024 * 1024
    private const val MAX_MAPPINGS = 65536

    private val STREAM_KEYWORD = "stream".toByteArray(Charsets.US_ASCII)
    private val ENDSTREAM_KEYWORD = "endstream".toByteArray(Charsets.US_ASCII)
    private val RANGE_BLOCK = Regex("""(?s)beginbfrange(.*?)endbfrange""")
    private val CHAR_BLOCK = Regex("""(?s)beginbfchar(.*?)endbfchar""")
    private val RANGE_ENTRY = Regex(
        """<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>\s*(?:<([0-9A-Fa-f]+)>|\[([^\]]*)\])""",
    )
    private val PAIR_ENTRY = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>""")
    private val ARRAY_ITEM = Regex("""<([0-9A-Fa-f]+)>""")

    fun extractText(pdf: ByteArray): String {
        val streams = inflateStreams(pdf)
        if (streams.isEmpty()) return ""
        val cmap = streams.asSequence()
            .map { String(it, Charsets.ISO_8859_1) }
            .firstOrNull { "begincmap" in it }
            ?.let(::parseCodeMap)
            ?: return ""
        if (cmap.mappings.isEmpty() || cmap.width !in 1..4) return ""
        val text = StringBuilder()
        for (stream in streams) {
            val raw = String(stream, Charsets.ISO_8859_1)
            if ("begincmap" in raw || "BT" !in raw) continue
            if ("Tj" !in raw && "TJ" !in raw) continue
            decodeStrings(stream, cmap, text)
            if (text.length > MAX_TOTAL_BYTES) break
        }
        return text.toString()
    }

    /** 返回所有能够用 zlib 解压的流；单个或总大小异常的流直接忽略。 */
    private fun inflateStreams(pdf: ByteArray): List<ByteArray> {
        val result = ArrayList<ByteArray>()
        var total = 0
        var from = 0
        while (from < pdf.size) {
            val at = indexOf(pdf, STREAM_KEYWORD, from)
            if (at < 0) break
            from = at + STREAM_KEYWORD.size
            if (at >= 3 && pdf[at - 3] == 'e'.code.toByte() &&
                pdf[at - 2] == 'n'.code.toByte() && pdf[at - 1] == 'd'.code.toByte()
            ) {
                continue
            }
            val after = at + STREAM_KEYWORD.size
            if (after >= pdf.size) break
            val start: Int
            when (pdf[after].toInt() and 0xFF) {
                '\r'.code -> {
                    var contentStart = after + 1
                    if (contentStart < pdf.size && pdf[contentStart].toInt() == '\n'.code) contentStart++
                    start = contentStart
                }
                '\n'.code -> start = after + 1
                else -> continue
            }
            val end = indexOf(pdf, ENDSTREAM_KEYWORD, start)
            if (end < 0) break
            var dataEnd = end
            while (dataEnd > start && (pdf[dataEnd - 1] == '\r'.code.toByte() ||
                    pdf[dataEnd - 1] == '\n'.code.toByte())
            ) {
                dataEnd--
            }
            from = end + ENDSTREAM_KEYWORD.size
            val inflated = inflate(pdf, start, dataEnd - start) ?: continue
            if (inflated.size <= MAX_STREAM_BYTES && total + inflated.size <= MAX_TOTAL_BYTES) {
                result += inflated
                total += inflated.size
            }
        }
        return result
    }

    private fun inflate(source: ByteArray, offset: Int, length: Int): ByteArray? {
        if (length <= 0) return null
        val inflater = Inflater()
        try {
            inflater.setInput(source, offset, length)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val count = try {
                    inflater.inflate(buffer)
                } catch (e: Exception) {
                    return null
                }
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) return null
                    break
                }
                out.write(buffer, 0, count)
                if (out.size() > MAX_STREAM_BYTES) return null
            }
            return if (out.size() == 0) null else out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private data class CodeMap(val width: Int, val mappings: HashMap<Int, String>)

    private fun parseCodeMap(cmap: String): CodeMap? {
        val mappings = HashMap<Int, String>()
        var width = 0
        for (block in RANGE_BLOCK.findAll(cmap)) {
            for (entry in RANGE_ENTRY.findAll(block.groupValues[1])) {
                val lo = hexInt(entry.groupValues[1]) ?: continue
                val hi = hexInt(entry.groupValues[2]) ?: continue
                val bytes = entry.groupValues[1].length / 2
                if (bytes !in 1..4 || hi < lo) continue
                width = chooseWidth(width, bytes)
                val array = entry.groups[4]?.value
                if (array == null) {
                    val start = decodeUtf16(entry.groupValues[3]) ?: continue
                    val count = hi.toLong() - lo.toLong() + 1
                    if (count <= 0 || count > MAX_MAPPINGS || mappings.size + count > MAX_MAPPINGS) continue
                    for (offset in 0 until count.toInt()) {
                        mappings[lo + offset] = incrementLastUnit(start, offset)
                    }
                } else {
                    val items = ARRAY_ITEM.findAll(entry.groupValues[4]).mapNotNull {
                        decodeUtf16(it.groupValues[1])
                    }.toList()
                    for ((offset, value) in items.withIndex()) {
                        val code = lo + offset
                        if (code > hi || code < lo || mappings.size >= MAX_MAPPINGS) break
                        mappings[code] = value
                    }
                }
            }
        }
        for (block in CHAR_BLOCK.findAll(cmap)) {
            for (entry in PAIR_ENTRY.findAll(block.groupValues[1])) {
                val code = hexInt(entry.groupValues[1]) ?: continue
                val bytes = entry.groupValues[1].length / 2
                if (bytes !in 1..4 || mappings.size >= MAX_MAPPINGS) continue
                width = chooseWidth(width, bytes)
                decodeUtf16(entry.groupValues[2])?.let { mappings[code] = it }
            }
        }
        return CodeMap(width, mappings)
    }

    /** PDF 的 CMap 通常只有一种编码宽度；不使用 1 字节作为默认值，避免误读双字节字体。 */
    private fun chooseWidth(current: Int, candidate: Int): Int = when {
        current == 0 -> candidate
        current == 2 -> current
        candidate == 2 -> candidate
        else -> current
    }

    private fun hexInt(hex: String): Int? {
        if (hex.isEmpty() || hex.length > 8) return null
        return hex.toLongOrNull(16)?.toInt()
    }

    private fun decodeUtf16(hex: String): String? {
        if (hex.isEmpty() || hex.length % 4 != 0) return null
        val bytes = ByteArray(hex.length / 2)
        for (index in bytes.indices) {
            val high = hex[index * 2].digitToIntOrNull(16) ?: return null
            val low = hex[index * 2 + 1].digitToIntOrNull(16) ?: return null
            bytes[index] = ((high shl 4) or low).toByte()
        }
        return String(bytes, Charsets.UTF_16BE)
    }

    private fun incrementLastUnit(value: String, offset: Int): String {
        if (offset == 0 || value.isEmpty()) return value
        val chars = value.toCharArray()
        chars[chars.lastIndex] = (chars.last().code + offset).toChar()
        return String(chars)
    }

    /**
     * 扫描内容流里的 PDF 字面量字符串 (…) 和十六进制字符串 <…>，按 CMap 解码。
     * 只收集字符串数据，坐标/操作符等非文本内容不会混入结果。
     */
    private fun decodeStrings(stream: ByteArray, cmap: CodeMap, out: StringBuilder) {
        var index = 0
        while (index < stream.size) {
            val byte = stream[index].toInt() and 0xFF
            if (byte == '('.code) {
                val literal = ByteArrayOutputStream()
                index++
                var depth = 1
                while (index < stream.size && depth > 0) {
                    val current = stream[index].toInt() and 0xFF
                    if (current == '\\'.code) {
                        index++
                        if (index >= stream.size) break
                        val escaped = stream[index].toInt() and 0xFF
                        when (escaped) {
                            'n'.code -> { literal.write('\n'.code); index++ }
                            'r'.code -> { literal.write('\r'.code); index++ }
                            't'.code -> { literal.write('\t'.code); index++ }
                            'b'.code -> { literal.write(8); index++ }
                            'f'.code -> { literal.write(12); index++ }
                            '('.code, ')'.code, '\\'.code -> { literal.write(escaped); index++ }
                            '\r'.code -> {
                                index++
                                if (index < stream.size && stream[index].toInt() == '\n'.code) index++
                            }
                            '\n'.code -> index++
                            in '0'.code..'7'.code -> {
                                var value = 0
                                var digits = 0
                                while (index < stream.size && digits < 3) {
                                    val digit = stream[index].toInt() and 0xFF
                                    if (digit !in '0'.code..'7'.code) break
                                    value = value * 8 + (digit - '0'.code)
                                    index++
                                    digits++
                                }
                                literal.write(value and 0xFF)
                            }
                            else -> { literal.write(escaped); index++ }
                        }
                    } else if (current == '('.code) {
                        depth++
                        literal.write(current)
                        index++
                    } else if (current == ')'.code) {
                        depth--
                        if (depth > 0) literal.write(current)
                        index++
                    } else {
                        literal.write(current)
                        index++
                    }
                }
                appendMapped(literal.toByteArray(), cmap, out)
                out.append(' ')
            } else if (byte == '<'.code && index + 1 < stream.size &&
                (stream[index + 1].toInt() and 0xFF) != '<'.code
            ) {
                index++
                val digits = StringBuilder()
                val whitespace = intArrayOf(' '.code, '\t'.code, '\r'.code, '\n'.code)
                while (index < stream.size && (stream[index].toInt() and 0xFF) != '>'.code) {
                    val current = stream[index].toInt() and 0xFF
                    if (current !in '0'.code..'9'.code && current !in 'a'.code..'f'.code &&
                        current !in 'A'.code..'F'.code && current !in whitespace
                    ) {
                        break
                    }
                    if (current !in whitespace) digits.append(current.toChar())
                    index++
                }
                if (index < stream.size && (stream[index].toInt() and 0xFF) == '>'.code) {
                    if (digits.length % 2 == 1) digits.append('0')
                    val bytes = ByteArray(digits.length / 2)
                    for (i in bytes.indices) {
                        val high = digits[i * 2].digitToIntOrNull(16) ?: continue
                        val low = digits[i * 2 + 1].digitToIntOrNull(16) ?: continue
                        bytes[i] = ((high shl 4) or low).toByte()
                    }
                    appendMapped(bytes, cmap, out)
                    out.append(' ')
                }
                index++
            } else {
                index++
            }
        }
    }

    private fun appendMapped(bytes: ByteArray, cmap: CodeMap, out: StringBuilder) {
        val width = cmap.width
        var index = 0
        while (index + width <= bytes.size) {
            var code = 0
            for (offset in 0 until width) {
                code = (code shl 8) or (bytes[index + offset].toInt() and 0xFF)
            }
            cmap.mappings[code]?.let { out.append(it) }
            index += width
        }
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty()) return from.coerceAtMost(haystack.size)
        val last = haystack.size - needle.size
        var start = from.coerceAtLeast(0)
        while (start <= last) {
            var matched = true
            for (offset in needle.indices) {
                if (haystack[start + offset] != needle[offset]) {
                    matched = false
                    break
                }
            }
            if (matched) return start
            start++
        }
        return -1
    }
}
