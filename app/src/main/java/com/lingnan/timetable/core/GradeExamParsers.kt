package com.lingnan.timetable.core

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.lingnan.timetable.model.Exam
import com.lingnan.timetable.model.ExamReport
import com.lingnan.timetable.model.Grade
import com.lingnan.timetable.model.GradeReport
import com.lingnan.timetable.model.GradeSummary
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

object GradeParser {
    private fun firstRaw(obj: JsonObject, vararg keys: String): String {
        for (key in keys) {
            val element = obj.get(key)
            if (element != null && !element.isJsonNull && element.isJsonPrimitive) {
                val value = element.asString
                if (value.isNotBlank() && value != "null") return value
            }
        }
        return ""
    }

    private fun firstClean(obj: JsonObject, vararg keys: String): String =
        HtmlUtil.cleanHtml(firstRaw(obj, *keys))

    private fun numeric(raw: String): Double? =
        Regex("-?\\d+(?:\\.\\d+)?").find(raw)?.value?.toDoubleOrNull()

    private fun nowIso(): String =
        OffsetDateTime.now().withNano(0).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    private fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0

    internal fun parseGrade(obj: JsonObject): Grade {
        val score = firstClean(obj, "cj", "score", "zcj", "cjms")
            .ifBlank { firstRaw(obj, "bfzcj", "cjfs") }
        val numericScore = listOf("bfzcj", "cj", "score", "zcj")
            .firstNotNullOfOrNull { numeric(firstRaw(obj, it)) }
        val gradePoint = firstClean(obj, "jd", "gpa", "gradePoint")
        val credits = firstClean(obj, "xf", "credit", "credits")
        val teacher = firstClean(obj, "jsxm", "xm", "teacher", "jsxx").substringAfterLast("/")
        var name = firstClean(obj, "kcmc", "courseName", "course_name")
        val code = firstClean(obj, "kch", "courseCode", "kch_id")
        if (name.isBlank()) name = firstClean(obj, "jxbmc").ifBlank { code }
        return Grade(
            name = name,
            score = score.ifBlank { "—" },
            numericScore = numericScore,
            gradePoint = gradePoint.ifBlank { "—" },
            numericGradePoint = numeric(gradePoint),
            credits = credits.ifBlank { "—" },
            numericCredits = numeric(credits),
            courseType = firstClean(obj, "kcxzmc", "kcxz", "kclbmc", "kcbj"),
            teacher = teacher,
            courseCode = code,
            examType = firstClean(obj, "khfsmc", "ksfsmc", "khfs", "examType"),
        )
    }

    fun buildGradeReport(raw: JsonObject, year: Int, term: Int): GradeReport {
        val itemsElement = raw.get("items")
        if (itemsElement == null || itemsElement.isJsonNull) {
            throw ApiException("成绩数据缺少 items 字段，接口可能已经更新。")
        }
        if (!itemsElement.isJsonArray) throw ApiException("成绩数据中的 items 不是列表。")
        val grades = itemsElement.asJsonArray.mapNotNull { element: JsonElement ->
            if (!element.isJsonObject) return@mapNotNull null
            runCatching { parseGrade(element.asJsonObject) }.getOrNull()
        }
        val withCredits = grades.filter { (it.numericCredits ?: 0.0) > 0.0 }
        val totalCredits = grades.sumOf { it.numericCredits ?: 0.0 }
        val scored = withCredits.filter { it.numericScore != null }
        val scoredCredits = scored.sumOf { it.numericCredits ?: 0.0 }
        val weightedScore = if (scored.isNotEmpty() && scoredCredits > 0.0) {
            round2(scored.sumOf { (it.numericScore ?: 0.0) * (it.numericCredits ?: 0.0) } / scoredCredits)
        } else null
        val pointRows = withCredits.filter { it.numericGradePoint != null }
        val pointCredits = pointRows.sumOf { it.numericCredits ?: 0.0 }
        val weightedPoint = if (pointRows.isNotEmpty() && pointCredits > 0.0) {
            round2(pointRows.sumOf { (it.numericGradePoint ?: 0.0) * (it.numericCredits ?: 0.0) } / pointCredits)
        } else null
        return GradeReport(
            year = year,
            term = term,
            termLabel = TimetableParser.formatTermLabel(year, term),
            generatedAt = nowIso(),
            items = grades,
            summary = GradeSummary(
                courseCount = grades.size,
                totalCredits = round2(totalCredits),
                weightedScore = weightedScore,
                weightedGradePoint = weightedPoint,
            ),
        )
    }
}

object ExamParser {
    private fun firstRaw(obj: JsonObject, vararg keys: String): String {
        for (key in keys) {
            val element = obj.get(key)
            if (element != null && !element.isJsonNull && element.isJsonPrimitive) {
                val value = element.asString
                if (value.isNotBlank() && value != "null") return value
            }
        }
        return ""
    }

    private fun firstClean(obj: JsonObject, vararg keys: String): String =
        HtmlUtil.cleanHtml(firstRaw(obj, *keys))

    internal fun parseExam(obj: JsonObject): Exam {
        val name = firstClean(obj, "kcmc", "courseName", "course", "kch", "jxbmc")
        val campus = firstClean(obj, "cdxqmc", "xqmc", "campus")
        val room = firstClean(obj, "cdmc", "ksdd", "jasmc", "jsdmc", "kscsmc", "place", "room")
        val place = listOf(campus, room).filter { it.isNotBlank() }.distinct().joinToString(" ")
        val termName = firstClean(obj, "ksmc", "ksxzmc", "examName")
        val mode = firstClean(obj, "ksfsmc", "ksfs", "khfsmc", "examMode")
        val kind = listOf(termName, mode).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        var time = firstClean(obj, "kssjms", "kssjmc", "kksj", "kssj", "examTime", "time")
        val date = firstClean(obj, "ksrq", "date")
        if (date.isNotBlank() && time.isNotBlank() && !time.contains(date)) time = "$date $time"
        if (time.isBlank()) time = date
        val teacherRaw = firstClean(obj, "jsxm", "kkjs", "jsxx", "teacher").substringAfterLast("/")
        return Exam(
            name = name,
            time = time,
            place = place,
            kind = kind,
            teacher = teacherRaw,
            seat = firstClean(obj, "zwmc", "zwh", "zw", "zwhmc", "seat", "seatNo"),
        )
    }

    fun buildExamReport(raw: JsonObject, year: Int, term: Int): ExamReport {
        val itemsElement = raw.get("items")
        if (itemsElement == null || itemsElement.isJsonNull) {
            throw ApiException("考试数据缺少 items 字段，接口可能已经更新。")
        }
        if (!itemsElement.isJsonArray) throw ApiException("考试数据中的 items 不是列表。")
        val exams = itemsElement.asJsonArray.mapNotNull { element ->
            if (!element.isJsonObject) null
            else runCatching { parseExam(element.asJsonObject) }.getOrNull()
        }
        return ExamReport(
            year = year,
            term = term,
            termLabel = TimetableParser.formatTermLabel(year, term),
            generatedAt = OffsetDateTime.now().withNano(0)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            items = exams,
        )
    }
}
