package com.lingnan.timetable

import com.lingnan.timetable.core.TranscriptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun readsActualTranscriptFormatCodesFromOfficialView() {
        val html = """<select id="gsdygx" name="gsdygx">
            <option value="10579-zw-mrgs">中文成绩单</option>
            <option value="10579-yw-mrgs">英文成绩单</option>
            </select>"""
        val formats = TranscriptPolicy.parseFormats(html)
        assertEquals(listOf("10579-zw-mrgs", "10579-yw-mrgs"), formats.map { it.code })
        assertEquals("中文成绩单", formats.first().label)
        assertEquals("10579-zw-mrgs", formats.firstOrNull { "中文" in it.label }?.code)
    }

    @Test
    fun picksOnlyCurrentStudentAndBuildsTheOfficialTotalTranscriptForm() {
        val raw = """
            {"items":[
              {"xh":"202400000002","xh_id":"900002","jg_id":"27","njdm_id":"2024","zyh_id":"major-other","bh_id":"class-other","sfby_dm":"0","sfzx":"1"},
              {"xh":"202400000001","xm":"测试学生","xh_id":"900001","jg_id":"27","njdm_id":"2024","zyh_id":"major-a","bh_id":"class-a","sfby_dm":"0","sfzx":"是","sfzh":"000000000000000000","sjhm":"10000000000"}
            ]}
        """.trimIndent()
        val student = TranscriptPolicy.parseStudent(raw, "202400000001")
        assertNotNull(student)
        assertEquals("900001", student!!.rowKey)
        assertEquals("202400000001", student.studentId)

        val form = TranscriptPolicy.transcriptForm(student, "10579-zw-mrgs")
        // 官方弹窗不存在这些页面级筛选控件，jQuery 提交的是空字符串，而不是列表行里的显示值。
        // 回归：此前把 sfzx=「是」作为筛选码发送，教务会返回合法但内容为「没有成绩数据!」的 PDF。
        assertEquals("", form["jg_id"])
        assertEquals("", form["njdm_id"])
        assertEquals("", form["zyh_id"])
        assertEquals("", form["bh_id"])
        assertEquals("", form["xh"])
        assertEquals("900001", form["ids"])
        assertEquals("10579-zw-mrgs", form["gsdygx"])
        assertEquals("", form["sfby_dm"])
        assertEquals("", form["sfzx"])
        assertEquals("", form["bmlbdm"])
        assertEquals("", form["cjdySzxs"])
        assertEquals(setOf("ids", "gsdygx"), form.filterValues { it.isNotEmpty() }.keys)
        assertFalse(form.containsKey("wjlx"))
        assertFalse(form.containsKey("sfzh"))
        assertFalse(form.containsKey("sjhm"))
        assertFalse(form.containsKey("xm"))

        assertNull(TranscriptPolicy.parseStudent(raw, "202400000099"))
        assertNull(TranscriptPolicy.parseStudent(raw, ""))
        assertNull(TranscriptPolicy.parseStudent("<html>登录</html>", "202400000001"))
        assertNull(
            TranscriptPolicy.parseStudent(
                """{"items":[{"xh":"202400000001","xh_id":"900001"}]}""",
                "202400000001",
            ),
        )
    }

    @Test
    fun buildsGridQueryFormAndNormalizesQuotedFileType() {
        val query = TranscriptPolicy.studentQueryForm(123456789L)
        assertEquals("false", query["_search"])
        assertEquals("123456789", query["nd"])
        assertEquals("20", query["rows"])
        assertEquals("1", query["page"])
        assertEquals("asc", query["sord"])
        assertEquals("", query["xh"])

        assertEquals("pdf", TranscriptPolicy.parseFileType("\"pdf\""))
        assertEquals("pdf", TranscriptPolicy.parseFileType(" pdf\n"))
        assertEquals("xls", TranscriptPolicy.parseFileType(" XLS "))
        assertEquals("", TranscriptPolicy.parseFileType(""))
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
        assertNull(TranscriptPolicy.extractDownloadPath("scorePrint/a.pdf#失败"))
        assertNull(TranscriptPolicy.extractDownloadPath("\"scorePrint/a.pdf#打印失败\""))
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
