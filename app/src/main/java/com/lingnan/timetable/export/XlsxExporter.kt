package com.lingnan.timetable.export

import com.lingnan.timetable.model.GradeReport
import com.lingnan.timetable.model.Timetable
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 不依赖第三方 Office 库的最小 XLSX 写出器。
 * 使用 inlineStr + 数字单元格，兼容 Excel / WPS / LibreOffice。
 */
object XlsxExporter {
    fun writeGrades(out: OutputStream, report: GradeReport) {
        val headers = listOf(
            "学年学期", "课程名称", "课程代码", "成绩", "绩点", "学分", "课程性质", "任课教师", "考核方式",
        )
        val rows = report.items.map { g ->
            listOf(
                report.termLabel,
                g.name,
                g.courseCode,
                g.score,
                g.gradePoint,
                g.numericCredits ?: g.credits.toDoubleOrNull(),
                g.courseType,
                g.teacher,
                g.examType,
            )
        }
        writeWorkbook(
            out = out,
            sheetName = "成绩表",
            headers = headers,
            rows = rows,
            columnWidths = listOf(14, 26, 18, 10, 9, 9, 14, 18, 12),
        )
    }

    fun writeTimetable(out: OutputStream, timetable: Timetable) {
        val headers = listOf(
            "课程名称", "课程代码", "任课教师", "上课地点", "校区", "星期", "开始节次", "结束节次",
            "节次", "周次", "学分", "教学班",
        )
        val rows = timetable.courses.map { c ->
            listOf(
                c.name,
                c.code,
                c.teacher,
                c.place,
                c.campus,
                c.weekdayText.ifBlank { "周${c.weekday}" },
                c.periodStart.toLong(),
                c.periodEnd.toLong(),
                c.sectionsText,
                c.weeksText,
                c.numericCreditsOrNull(),
                c.teachingClass,
            )
        }
        writeWorkbook(
            out = out,
            sheetName = "课程表",
            headers = headers,
            rows = rows,
            columnWidths = listOf(24, 18, 16, 24, 12, 10, 10, 10, 10, 20, 8, 24),
        )
    }

    private fun com.lingnan.timetable.model.Course.numericCreditsOrNull(): Double? =
        credits.toDoubleOrNull()

    private fun writeWorkbook(
        out: OutputStream,
        sheetName: String,
        headers: List<String>,
        rows: List<List<Any?>>,
        columnWidths: List<Int>,
    ) {
        val zip = ZipOutputStream(out)
        fun entry(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        entry("[Content_Types].xml", CONTENT_TYPES)
        entry("_rels/.rels", ROOT_RELS)
        entry("xl/workbook.xml", workbookXml(sheetName))
        entry("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
        entry("xl/styles.xml", STYLES)
        entry("xl/worksheets/sheet1.xml", sheetXml(headers, rows, columnWidths))
        zip.finish()
        zip.flush()
    }

    private fun workbookXml(sheetName: String): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
            """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
            """<sheets><sheet name="${xmlEscape(sheetName)}" sheetId="1" r:id="rId1"/></sheets></workbook>"""

    private fun sheetXml(headers: List<String>, rows: List<List<Any?>>, widths: List<Int>): String {
        val columnCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
        val lastCol = columnName(columnCount)
        val lastRow = rows.size + 1
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<dimension ref="A1:$lastCol$lastRow"/>""")
        sb.append("""<sheetViews><sheetView workbookViewId="0">""")
        sb.append("""<pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/>""")
        sb.append("""</sheetView></sheetViews><sheetFormatPr defaultRowHeight="18"/>""")
        sb.append("<cols>")
        widths.forEachIndexed { index, width ->
            val col = index + 1
            sb.append("""<col min="$col" max="$col" width="$width" customWidth="1"/>""")
        }
        sb.append("</cols><sheetData>")
        sb.append("""<row r="1" ht="22" customHeight="1">""")
        headers.forEachIndexed { index, value ->
            sb.append("""<c r="${columnName(index + 1)}1" s="1" t="inlineStr"><is><t>""")
            sb.append(xmlEscape(value))
            sb.append("""</t></is></c>""")
        }
        sb.append("</row>")
        rows.forEachIndexed { rowIndex, row ->
            val r = rowIndex + 2
            sb.append("""<row r="$r">""")
            row.forEachIndexed { colIndex, value ->
                val ref = "${columnName(colIndex + 1)}$r"
                if (value != null && value.toString().isNotBlank()) {
                    if (value is Number) {
                        sb.append("""<c r="$ref"><v>$value</v></c>""")
                    } else {
                        sb.append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">""")
                        sb.append(xmlEscape(value.toString()))
                        sb.append("""</t></is></c>""")
                    }
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData>")
        sb.append("""<pageMargins left="0.7" right="0.7" top="0.75" bottom="0.75" header="0.3" footer="0.3"/>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun columnName(index: Int): String {
        var value = index
        val sb = StringBuilder()
        while (value > 0) {
            value -= 1
            sb.insert(0, ('A' + value % 26))
            value /= 26
        }
        return sb.toString()
    }

    private fun xmlEscape(raw: String): String {
        val filtered = buildString {
            for (ch in raw) {
                if (ch == '\t' || ch == '\n' || ch == '\r' || ch.code >= 0x20) append(ch)
            }
        }
        return filtered.take(32000)
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private const val CONTENT_TYPES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
            """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
            """<Default Extension="xml" ContentType="application/xml"/>""" +
            """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
            """<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" +
            """<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
            """</Types>"""

    private const val ROOT_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
            """</Relationships>"""

    private const val WORKBOOK_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>""" +
            """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""" +
            """</Relationships>"""

    private const val STYLES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
            """<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font>""" +
            """<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font></fonts>""" +
            """<fills count="3"><fill><patternFill patternType="none"/></fill>""" +
            """<fill><patternFill patternType="gray125"/></fill>""" +
            """<fill><patternFill patternType="solid"><fgColor rgb="FF0E6E77"/><bgColor indexed="64"/></patternFill></fill></fills>""" +
            """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
            """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
            """<cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1">""" +
            """<alignment vertical="center"/></xf>""" +
            """<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1">""" +
            """<alignment horizontal="center" vertical="center"/></xf></cellXfs>""" +
            """<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>""" +
            """</styleSheet>"""
}
