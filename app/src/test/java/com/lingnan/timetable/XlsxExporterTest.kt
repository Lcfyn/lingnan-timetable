package com.lingnan.timetable

import com.lingnan.timetable.export.XlsxExporter
import com.lingnan.timetable.model.Course
import com.lingnan.timetable.model.Grade
import com.lingnan.timetable.model.GradeReport
import com.lingnan.timetable.model.Timetable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class XlsxExporterTest {
    @Test
    fun writesGradesWorkbookWithEscapedTextAndNumbers() {
        val report = GradeReport(
            termLabel = "2025-2026学年 第一学期",
            items = listOf(
                Grade(
                    name = "高数 & <A>",
                    score = "92",
                    numericScore = 92.0,
                    gradePoint = "4.0",
                    numericGradePoint = 4.0,
                    credits = "5.0",
                    numericCredits = 5.0,
                    courseType = "必修",
                    teacher = "李华",
                    courseCode = "MA101",
                    examType = "考试",
                ),
            ),
        )
        val output = ByteArrayOutputStream()
        XlsxExporter.writeGrades(output, report)
        val entries = zipEntries(output.toByteArray())

        assertEquals(
            setOf(
                "[Content_Types].xml",
                "_rels/.rels",
                "xl/workbook.xml",
                "xl/_rels/workbook.xml.rels",
                "xl/styles.xml",
                "xl/worksheets/sheet1.xml",
            ),
            entries.keys,
        )
        assertWellFormed(entries)
        assertTrue(entries.getValue("xl/workbook.xml").contains("成绩表"))
        val sheet = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("高数 &amp; &lt;A&gt;"))
        assertTrue(sheet.contains("2025-2026学年 第一学期"))
        assertTrue(sheet.contains("<v>5.0</v>"))
        assertTrue(sheet.contains("<dimension ref=\"A1:I2\"/>"))
    }

    @Test
    fun writesTimetableWorkbook() {
        val timetable = Timetable(
            termLabel = "2025-2026学年 第二学期",
            courses = listOf(
                Course(
                    name = "数据结构",
                    teacher = "张明",
                    place = "博学楼A203",
                    campus = "寸金校区",
                    weekday = 1,
                    weekdayText = "星期一",
                    periodStart = 1,
                    periodEnd = 2,
                    sectionsText = "1-2",
                    weeks = (1..16).toList(),
                    weeksText = "1-16周",
                    code = "CS204",
                    teachingClass = "软工2301",
                    credits = "4.0",
                ),
            ),
        )
        val output = ByteArrayOutputStream()
        XlsxExporter.writeTimetable(output, timetable)
        val entries = zipEntries(output.toByteArray())

        assertWellFormed(entries)
        assertTrue(entries.getValue("xl/workbook.xml").contains("课程表"))
        val sheet = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains(">数据结构<"))
        assertTrue(sheet.contains(">星期一<"))
        assertTrue(sheet.contains(">1-2<"))
        assertTrue(sheet.contains("<v>4.0</v>"))
        assertTrue(sheet.contains("<dimension ref=\"A1:L2\"/>"))
    }

    private fun zipEntries(bytes: ByteArray): Map<String, String> {
        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        return entries
    }

    private fun assertWellFormed(entries: Map<String, String>) {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        for ((name, content) in entries) {
            val parsed = factory.newDocumentBuilder().parse(InputSource(StringReader(content)))
            assertNotNull("XML root missing in $name", parsed.documentElement)
        }
    }
}
