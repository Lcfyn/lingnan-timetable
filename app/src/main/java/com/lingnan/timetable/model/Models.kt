package com.lingnan.timetable.model

/**
 * 课表与教务数据的本机模型。
 * 字段全部带默认值，方便 Gson 在离线缓存与提醒之间序列化。
 */

data class StudentInfo(
    var name: String = "",
    var studentId: String = "",
    var className: String = "",
    var major: String = "",
    var college: String = "",
    var grade: String = "",
)

data class TimetableSummary(
    var entryCount: Int = 0,
    var courseCount: Int = 0,
    var totalCredits: Double = 0.0,
)

data class Course(
    var name: String = "",
    var teacher: String = "",
    var place: String = "",
    var campus: String = "",
    var weekday: Int = 1,
    var weekdayText: String = "",
    var periodStart: Int = 1,
    var periodEnd: Int = 1,
    var sectionsText: String = "",
    var weeks: List<Int> = emptyList(),
    var weeksText: String = "",
    var code: String = "",
    var teachingClass: String = "",
    var credits: String = "",
    var hours: String = "",
    var courseKey: String = "",
    var colorIndex: Int = 0,
)

data class Timetable(
    var year: Int = 0,
    var term: Int = 0,
    var termLabel: String = "",
    var generatedAt: String = "",
    var student: StudentInfo = StudentInfo(),
    var courses: List<Course> = emptyList(),
    var warnings: List<String> = emptyList(),
    var summary: TimetableSummary = TimetableSummary(),
)

data class Grade(
    var name: String = "",
    var score: String = "",
    var numericScore: Double? = null,
    var gradePoint: String = "",
    var numericGradePoint: Double? = null,
    var credits: String = "",
    var numericCredits: Double? = null,
    var courseType: String = "",
    var teacher: String = "",
    var courseCode: String = "",
    var examType: String = "",
)

data class GradeSummary(
    var courseCount: Int = 0,
    var totalCredits: Double = 0.0,
    var weightedScore: Double? = null,
    var weightedGradePoint: Double? = null,
)

data class GradeReport(
    var year: Int = 0,
    var term: Int = 0,
    var termLabel: String = "",
    var generatedAt: String = "",
    var items: List<Grade> = emptyList(),
    var summary: GradeSummary = GradeSummary(),
)

data class Exam(
    var name: String = "",
    var time: String = "",
    var place: String = "",
    var kind: String = "",
    var teacher: String = "",
    var seat: String = "",
)

data class ExamReport(
    var year: Int = 0,
    var term: Int = 0,
    var termLabel: String = "",
    var generatedAt: String = "",
    var items: List<Exam> = emptyList(),
)

data class PeriodTime(
    var start: String = "",
    var end: String = "",
)

data class TermOption(
    val year: Int,
    val term: Int,
    val label: String,
)
