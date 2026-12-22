package com.lingnan.timetable

import com.lingnan.timetable.core.TranscriptPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class PdfTranscriptTest {
    @Test
    fun rejectsPdfThatOnlySaysThereIsNoGradeData() {
        val pdf = transcriptPdf("没有成绩数据!")
        assertTrue(TranscriptPolicy.isPdf(pdf))
        assertFalse(TranscriptPolicy.hasTranscriptContent(pdf))
        assertFalse(TranscriptPolicy.hasTranscriptContent(pdf.copyOf(pdf.size - 20)))
        assertFalse(TranscriptPolicy.hasTranscriptContent(ByteArray(0)))
    }

    @Test
    fun acceptsAndDecodesPopulatedTranscriptPdf() {
        val pdf = transcriptPdf("岭南师范学院学业成绩表 学号 202400000001 姓名 测试学生 课程 成绩 平均学分绩点 85.50 打印成功")
        assertTrue(TranscriptPolicy.hasTranscriptContent(pdf))
        // 截断到只有签名不应当被当作用户可打印的完整成绩单。
        assertFalse(TranscriptPolicy.hasTranscriptContent("%PDF-1.4\n".toByteArray() + ByteArray(200)))
    }

    @Test
    fun noGradeFailureIsAlreadyAFriendlyMessage() {
        assertTrue(TranscriptPolicy.NO_GRADE_FAILURE.startsWith("成绩单"))
        assertTrue("没有成绩数据" in TranscriptPolicy.NO_GRADE_FAILURE)
    }

    /**
     * 构造与教务打印引擎同一种最小结构的 PDF：嵌入字体用 ToUnicode CMap 映射双字节字符码，
     * 内容流用 Flate 压缩、十六进制字符串展示正文。只用于验证解码与空成绩占位结果识别。
     */
    private fun transcriptPdf(text: String): ByteArray {
        val codes = linkedMapOf<Char, Int>()
        for (char in text) {
            if (char !in codes) codes[char] = codes.size + 1
        }
        val cmap = buildString {
            append("/CIDInit /ProcSet findresource begin\n")
            append("12 dict begin\nbegincmap\n")
            append("/CIDSystemInfo << /Registry (TTX+0) /Ordering (T42UV) /Supplement 0 >> def\n")
            append("/CMapType 2 def\n1 begincodespacerange\n<0000><FFFF>\nendcodespacerange\n")
            append(codes.size).append(" beginbfrange\n")
            for ((char, code) in codes) {
                append("<").append(hex4(code)).append("><").append(hex4(code)).append("><")
                append(hex4(char.code)).append(">\n")
            }
            append("endbfrange\nendcmap\nend\nend\n")
        }
        val content = buildString {
            append("BT /F1 12 Tf <")
            for (char in text) append(hex4(codes.getValue(char)))
            append("> Tj ET")
        }
        val cmapDeflated = deflate(cmap.toByteArray(Charsets.ISO_8859_1))
        val contentDeflated = deflate(content.toByteArray(Charsets.ISO_8859_1))
        val pdf = ByteArrayOutputStream()
        pdf.write("%PDF-1.4\n".toByteArray(Charsets.ISO_8859_1))
        pdf.write("1 0 obj << /Length ${cmapDeflated.size} /Filter /FlateDecode >>\nstream\n".toByteArray())
        pdf.write(cmapDeflated)
        pdf.write("\nendstream\nendobj\n".toByteArray())
        pdf.write("2 0 obj << /Length ${contentDeflated.size} /Filter /FlateDecode >>\nstream\n".toByteArray())
        pdf.write(contentDeflated)
        pdf.write("\nendstream\nendobj\n%%EOF\n".toByteArray())
        return pdf.toByteArray()
    }

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater()
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                out.write(buffer, 0, count)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun hex4(value: Int): String = value.toString(16).uppercase().padStart(4, '0')
}
