package com.lingnan.timetable.core

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.lingnan.timetable.model.Course
import com.lingnan.timetable.model.StudentInfo
import com.lingnan.timetable.model.Timetable
import com.lingnan.timetable.model.TimetableSummary
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** 把正方教务返回的原始课表 JSON 转为稳定、易读的本地模型。 */
object TimetableParser {
    val WEEKDAY_NAMES = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")
    private val CHINESE_WEEKDAYS = mapOf(
        '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '日' to 7, '天' to 7,
    )
    private val FULLWIDTH = mapOf(
        '０' to '0', '１' to '1', '２' to '2', '３' to '3', '４' to '4',
        '５' to '5', '６' to '6', '７' to '7', '８' to '8', '９' to '9',
        '（' to '(', '）' to ')', '，' to ',', '；' to ';',
        '－' to '-', '～' to '-', '—' to '-', '–' to '-',
    )

    /** 去 HTML、`<br>` 转顿号、反转义、折叠空白。 */
    fun cleanText(value: JsonElement?): String {
        if (value == null || value.isJsonNull) return ""
        if (!value.isJsonPrimitive) return ""
        return HtmlUtil.cleanHtml(value.asString)
    }

    private fun normalizeText(value: String): String =
        value.map { FULLWIDTH[it] ?: it }.joinToString("")

    private fun firstString(obj: JsonObject, vararg keys: String): String {
        val lowered = obj.entrySet().associate { it.key.lowercase() to it.value }
        for (key in keys) {
            val exact = obj.get(key)
            if (exact != null && !exact.isJsonNull && exact.isJsonPrimitive && exact.asString.isNotBlank()) {
                return exact.asString
            }
            val value = lowered[key.lowercase()]
            if (value != null && !value.isJsonNull && value.isJsonPrimitive && value.asString.isNotBlank()) {
                return value.asString
            }
        }
        return ""
    }

    private fun firstClean(obj: JsonObject, vararg keys: String): String =
        HtmlUtil.cleanHtml(firstString(obj, *keys))

    /** 把 xqj（1-7）或“星期一”等文本转成 1-7。 */
    fun parseWeekday(value: String, label: String? = null): Int? {
        val raw = value.trim()
        if (raw.isNotEmpty()) {
            val number = raw.toDoubleOrNull()?.toInt()
            if (number != null && number in 1..7) return number
        }
        val text = HtmlUtil.cleanHtml(label ?: value)
        if (text.isBlank()) return null
        if (Regex("[1-7]").matches(text)) return text.toInt()
        val match = Regex("(?:星期|周|礼拜)\\s*([一二三四五六日天])").find(text)
        if (match != null) return CHINESE_WEEKDAYS[match.groupValues[1][0]]
        if (text.length == 1) return CHINESE_WEEKDAYS[text[0]]
        return null
    }

    /** 从 jcs/jc 字段解析起止节次，全角数字和括号会先归一化。 */
    fun parseSections(vararg values: String): Pair<Int, Int>? {
        for (value in values) {
            if (value.isBlank()) continue
            val text = normalizeText(HtmlUtil.cleanHtml(value))
            val numbers = Regex("\\d+").findAll(text).map { it.value.toInt() }
                .filter { it > 0 }.toList()
            if (numbers.isEmpty()) continue
            val start = numbers.min()
            val end = numbers.max()
            if (start > 60 || end > 60) continue
            return start to end
        }
        return null
    }

    /** 支持 `1-8周,10-16周(双)`、`1,3,5周(单)` 等周次写法。 */
    fun parseWeeks(value: String): List<Int> {
        var text = normalizeText(HtmlUtil.cleanHtml(value))
        if (text.isBlank()) return emptyList()
        text = text.replace("单周", "单").replace("双周", "双")
        var chunks = text.split(Regex("[,;、]+")).map { it.trim() }.filter { it.isNotBlank() }
        if (chunks.isEmpty()) return emptyList()

        var globalParity: String? = null
        if (chunks.size > 1) {
            val parityMarks = Regex("[单双]").findAll(text).count()
            val tail = Regex("\\(\\s*([单双])\\s*\\)\\s*$").find(text)
            if (tail != null && parityMarks == 1 &&
                chunks.dropLast(1).all { !Regex("[单双]").containsMatchIn(it) }
            ) {
                globalParity = tail.groupValues[1]
                chunks = chunks.map {
                    Regex("\\(\\s*[单双]\\s*\\)").replace(it, "").trim()
                }
            }
        }

        val weeks = sortedSetOf<Int>()
        for (chunk in chunks) {
            var parity = globalParity
            if (parity == null) {
                if (chunk.contains("单")) parity = "单"
                else if (chunk.contains("双")) parity = "双"
            }
            for (match in Regex("(\\d+)\\s*(?:[-~至]\\s*(\\d+))?").findAll(chunk)) {
                var start = match.groupValues[1].toInt()
                var end = match.groupValues[2].toIntOrNull() ?: start
                if (end < start) {
                    val t = start
                    start = end
                    end = t
                }
                if (start < 1 || end > 60) continue
                for (week in start..end) {
                    if (parity == "单" && week % 2 == 0) continue
                    if (parity == "双" && week % 2 == 1) continue
                    weeks.add(week)
                }
            }
        }
        return weeks.toList()
    }

    fun formatTermLabel(year: Int, term: Int): String {
        val termName = when (term) {
            1 -> "第一学期"
            2 -> "第二学期"
            3 -> "第三学期"
            else -> "第${term}学期"
        }
        return "$year-${year + 1}学年 $termName"
    }

    private fun numberValue(value: String): Double =
        Regex("\\d+(?:\\.\\d+)?").find(value)?.value?.toDoubleOrNull() ?: 0.0

    private fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0

    private data class DedupeKey(
        val name: String,
        val teacher: String,
        val place: String,
        val campus: String,
        val weekday: Int,
        val periodStart: Int,
        val periodEnd: Int,
        val weeks: List<Int>,
        val weeksText: String,
        val code: String,
        val teachingClass: String,
        val credits: String,
        val hours: String,
    )

    fun buildTimetable(raw: JsonObject, year: Int, term: Int): Timetable {
        if (!raw.has("kbList")) throw ApiException("课表数据缺少 kbList 字段，接口可能已经更新。")
        val itemsElement = raw.get("kbList")
        val items = when {
            itemsElement == null || itemsElement.isJsonNull -> emptyList()
            itemsElement.isJsonArray -> itemsElement.asJsonArray.toList()
            else -> throw ApiException("课表数据中的 kbList 不是列表，无法解析。")
        }
        val rawStudent = raw.get("xsxx")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        val student = StudentInfo(
            name = cleanText(rawStudent.get("XM")) .ifBlank { cleanText(rawStudent.get("xm")) },
            studentId = cleanText(rawStudent.get("XH")).ifBlank { cleanText(rawStudent.get("xh")) },
            className = cleanText(rawStudent.get("BJMC")).ifBlank { cleanText(rawStudent.get("bjmc")) },
            major = cleanText(rawStudent.get("ZYMC")).ifBlank { cleanText(rawStudent.get("zymc")) },
            college = cleanText(rawStudent.get("YXMC")).ifBlank { cleanText(rawStudent.get("yxmc")) },
            grade = cleanText(rawStudent.get("NJMC")).ifBlank { cleanText(rawStudent.get("njmc")) },
        )
        val courses = mutableListOf<Course>()
        val warnings = mutableListOf<String>()
        val seen = mutableSetOf<DedupeKey>()
        val colorMap = mutableMapOf<String, Int>()
        for ((index, element) in items.withIndex()) {
            val number = index + 1
            if (!element.isJsonObject) {
                warnings.add("第 $number 条课程安排不是对象，已忽略。")
                continue
            }
            val item = element.asJsonObject
            val name = firstClean(item, "kcmc", "courseName")
            if (name.isBlank()) {
                warnings.add("第 $number 条课程安排缺少课程名称，已忽略。")
                continue
            }
            val weekday = parseWeekday(
                firstString(item, "xqj", "weekday"),
                firstString(item, "xqjmc", "weekdayText"),
            )
            if (weekday == null) {
                warnings.add("第 $number 条课程“$name”的星期信息无法识别，已忽略。")
                continue
            }
            val sections = parseSections(
                firstString(item, "jcs", "jc", "sections"),
                firstString(item, "jc", "jcs"),
            )
            if (sections == null) {
                warnings.add("第 $number 条课程“$name”的节次无法识别，已忽略。")
                continue
            }
            val rawWeeks = firstString(item, "zcd", "weeksText")
            val weeks = parseWeeks(rawWeeks)
            val weeksText = HtmlUtil.cleanHtml(rawWeeks)
            val code = firstClean(item, "kch", "courseCode")
            val teachingClass = firstClean(item, "jxbmc", "teachingClass")
            val teacher = firstClean(item, "xm", "teacher")
            val place = firstClean(item, "cdmc", "place")
            val campus = firstClean(item, "xqmc", "campus")
            val credits = firstClean(item, "xf", "credits")
            val hours = firstClean(item, "zxs", "hours")
            val courseKey = code.ifBlank { name }
            val colorIndex = colorMap.getOrPut(courseKey) { colorMap.size }
            val key = DedupeKey(
                name, teacher, place, campus, weekday, sections.first, sections.second,
                weeks, weeksText, code, teachingClass, credits, hours,
            )
            if (!seen.add(key)) continue
            courses.add(
                Course(
                    name = name,
                    teacher = teacher,
                    place = place,
                    campus = campus,
                    weekday = weekday,
                    weekdayText = WEEKDAY_NAMES[weekday - 1],
                    periodStart = sections.first,
                    periodEnd = sections.second,
                    sectionsText = if (sections.first != sections.second) {
                        "${sections.first}-${sections.second}"
                    } else sections.first.toString(),
                    weeks = weeks,
                    weeksText = weeksText,
                    code = code,
                    teachingClass = teachingClass,
                    credits = credits,
                    hours = hours,
                    courseKey = courseKey,
                    colorIndex = colorIndex,
                ),
            )
        }
        val unique = linkedMapOf<String, Course>()
        for (course in courses) {
            if (!unique.containsKey(course.courseKey)) unique[course.courseKey] = course
        }
        val totalCredits = unique.values.sumOf { numberValue(it.credits) }
        val summary = TimetableSummary(
            entryCount = courses.size,
            courseCount = unique.size,
            totalCredits = round2(totalCredits),
        )
        return Timetable(
            year = year,
            term = term,
            termLabel = formatTermLabel(year, term),
            generatedAt = OffsetDateTime.now().withNano(0).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            student = student,
            courses = courses,
            warnings = warnings,
            summary = summary,
        )
    }
}
