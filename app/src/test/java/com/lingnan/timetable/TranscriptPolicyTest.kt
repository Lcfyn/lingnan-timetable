package com.lingnan.timetable

import com.lingnan.timetable.core.TranscriptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptPolicyTest {
    @Test
    fun parsesAvailableTranscriptFormatsFromAcademicAffairsPage() {
        val html = """
            <html><body>
              <select id="gsdygx" class="form-control" name="gsdygx">
                <option value="">请选择</option>
                <option value="10530-zw-qcmrgs">中文主修成绩单（全程）</option>
                <option value="10530-zw-zgmrgs" selected>中文主修成绩单（最高考虑加分）</option>
                <option value="10530-disabled" disabled>已停用</option>
              </select>
            </body></html>
        """.trimIndent()
        val formats = TranscriptPolicy.parseFormats(html)
        assertEquals(listOf("10530-zw-qcmrgs", "10530-zw-zgmrgs"), formats.map { it.code })
        assertEquals("中文主修成绩单（全程）", formats.first().label)
    }

    @Test
    fun returnsNoFormatsForLoginPageOrEmptySelect() {
        assertTrue(TranscriptPolicy.parseFormats("<html><title>用户登录</title></html>").isEmpty())
        assertTrue(TranscriptPolicy.parseFormats("""<select id="gsdygx"><option value="">请选择</option></select>""").isEmpty())
    }

    @Test
    fun extractsPlainQuotedAndEscapedDownloadPath() {
        val expected = "/jwglxt/templete/scorePrint/score_202312345678_1769943281937.pdf"
        assertEquals(expected, TranscriptPolicy.extractDownloadPath("$expected#成功"))
        assertEquals(expected, TranscriptPolicy.extractDownloadPath("\"${expected.replace("/", "\\/")}#成功\""))
        assertEquals(expected, TranscriptPolicy.extractDownloadPath("""{"url":"${expected.replace("/", "\\/")}"}"""))
        assertEquals(
            "templete/scorePrint/a.pdf",
            TranscriptPolicy.extractDownloadPath("templete/scorePrint/a.pdf"),
        )
        assertNull(TranscriptPolicy.extractDownloadPath("<html><title>错误</title></html>"))
        assertNull(TranscriptPolicy.extractDownloadPath("""{"code":"500","msg":"错误"}"""))
        assertNull(TranscriptPolicy.extractDownloadPath("../../etc/passwd"))
        assertNull(TranscriptPolicy.extractDownloadPath("null"))
        assertNull(TranscriptPolicy.extractDownloadPath(""))
    }

    @Test
    fun resolvesOnlySameOriginDownloadPaths() {
        val expected = "/jwglxt/templete/scorePrint/a.pdf"
        assertEquals(expected, TranscriptPolicy.resolveDownloadPath(expected, "/jwglxt", "jw.lingnan.edu.cn"))
        assertEquals(
            "$expected?download=1",
            TranscriptPolicy.resolveDownloadPath("https://jw.lingnan.edu.cn$expected?download=1", "", "jw.lingnan.edu.cn"),
        )
        assertEquals(
            "/jwglxt/templete/scorePrint/a.pdf",
            TranscriptPolicy.resolveDownloadPath("templete/scorePrint/a.pdf", "/jwglxt", "jw.lingnan.edu.cn"),
        )
        assertNull(TranscriptPolicy.resolveDownloadPath("https://evil.example/a.pdf", "", "jw.lingnan.edu.cn"))
        assertNull(TranscriptPolicy.resolveDownloadPath("//evil.example/a.pdf", "", "jw.lingnan.edu.cn"))
        assertNull(TranscriptPolicy.resolveDownloadPath("../a.pdf", "", "jw.lingnan.edu.cn"))
        assertNull(TranscriptPolicy.resolveDownloadPath("", "", "jw.lingnan.edu.cn"))
    }

    @Test
    fun acceptsOnlyPdfSignaturesAndFormatsSafeFailureMessages() {
        val pdf = "%PDF-1.7\n".toByteArray() + ByteArray(2048)
        assertTrue(TranscriptPolicy.isPdf(pdf))
        assertTrue(TranscriptPolicy.isPdf(ByteArray(64) + "%PDF-1.4".toByteArray()))
        assertFalse(TranscriptPolicy.isPdf("<!DOCTYPE html><html>登录</html>".toByteArray()))
        assertFalse(TranscriptPolicy.isPdf(ByteArray(0)))
        assertFalse(TranscriptPolicy.isPdf(ByteArray(1100) + "%PDF-1.4".toByteArray()))

        assertEquals(TranscriptPolicy.GENERIC_FAILURE, TranscriptPolicy.failureMessage(null))
        assertEquals(TranscriptPolicy.GENERIC_FAILURE, TranscriptPolicy.failureMessage("错".repeat(201)))
        assertEquals("成绩单 PDF 尚未生成，请稍后重试。", TranscriptPolicy.failureMessage("成绩单 PDF 尚未生成，请稍后重试。"))
        assertEquals("成绩单生成失败：教务接口暂时不可用", TranscriptPolicy.failureMessage("教务接口暂时不可用"))
    }

    @Test
    fun buildsSafePdfFileName() {
        val now = 1_900_000_000_000L
        val name = TranscriptPolicy.suggestedFileName(now)
        assertTrue(name.startsWith("岭南课表-成绩单_"))
        assertTrue(name.endsWith(".pdf"))
    }
}
