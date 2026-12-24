package com.lingnan.timetable.core

import com.lingnan.timetable.model.PeriodTime
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class AcademicTerm(val year: Int, val term: Int) {
    val label: String get() = TimetableParser.formatTermLabel(year, term)
}

object Terms {
    /**
     * 按常见校历估算当前学期：9 月到次年 1 月为第一学期，2 月到 8 月为第二学期。
     * 用户可以在页面上切换或查看其他学期。
     */
    fun current(date: LocalDate = LocalDate.now()): AcademicTerm {
        val year = date.year
        return when (date.monthValue) {
            1 -> AcademicTerm(year - 1, 1)
            in 2..7 -> AcademicTerm(year - 1, 2)
            else -> AcademicTerm(year, 1)
        }
    }

    fun previous(term: AcademicTerm): AcademicTerm = when (term.term) {
        1 -> AcademicTerm(term.year - 1, 2)
        2 -> AcademicTerm(term.year, 1)
        else -> AcademicTerm(term.year, 2)
    }

    /**
     * 下一个学期：第一学期之后是同学年第二学期，第二学期之后是下一学年第一学期。
     * 学校常在本学期末就开放下一学期课表，因此选择列表也要能提前切到下一学期。
     */
    fun next(term: AcademicTerm): AcademicTerm = when (term.term) {
        1 -> AcademicTerm(term.year, 2)
        else -> AcademicTerm(term.year + 1, 1)
    }

    /** 判断某个学期是否晚于当前校历学期（例如本学期末查看下一学期课表）。 */
    fun isFuture(term: AcademicTerm, date: LocalDate = LocalDate.now()): Boolean {
        val now = current(date)
        return term.year > now.year || (term.year == now.year && term.term > now.term)
    }

    /**
     * 返回选择列表：下一学期、当前学期，再按时间倒序返回 [count] - 1 个历史学期。
     * 默认共 9 个选项（下一学期 + 当前学期 + 最近 7 个历史学期）。默认学期仍是 [current]。
     */
    fun options(date: LocalDate = LocalDate.now(), count: Int = 8): List<AcademicTerm> {
        val result = mutableListOf(next(current(date)))
        var term = current(date)
        repeat(count.coerceAtLeast(1)) {
            result.add(term)
            term = previous(term)
        }
        return result
    }
}

/** 默认作息为常用参考时间，可在“我的 → 调整上课时间”中校准为学校实际作息。 */
object PeriodTimes {
    fun defaults(): List<PeriodTime> = listOf(
        PeriodTime("08:00", "08:45"),
        PeriodTime("08:55", "09:40"),
        PeriodTime("10:00", "10:45"),
        PeriodTime("10:55", "11:40"),
        PeriodTime("14:30", "15:15"),
        PeriodTime("15:25", "16:10"),
        PeriodTime("16:30", "17:15"),
        PeriodTime("17:25", "18:10"),
        PeriodTime("19:30", "20:15"),
        PeriodTime("20:25", "21:10"),
        PeriodTime("21:20", "22:05"),
        PeriodTime("22:15", "23:00"),
    )

    fun serialize(periods: List<PeriodTime>): String =
        periods.joinToString("\n") { "${it.start}-${it.end}" }

    fun parse(text: String?): List<PeriodTime> {
        if (text.isNullOrBlank()) return defaults()
        val parsed = text.lines().mapNotNull { line ->
            val match = Regex("^\\s*(\\d{1,2}:\\d{2})\\s*-\\s*(\\d{1,2}:\\d{2})\\s*$").find(line)
                ?: return@mapNotNull null
            PeriodTime(match.groupValues[1], match.groupValues[2])
        }
        return if (parsed.isEmpty()) defaults() else parsed
    }

    fun minutes(time: String): Int? {
        val match = Regex("^(\\d{1,2}):(\\d{2})$").find(time.trim()) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    fun validRange(period: PeriodTime): Boolean {
        val start = minutes(period.start) ?: return false
        val end = minutes(period.end) ?: return false
        return end > start
    }
}

data class WeekDateRange(val start: LocalDate, val end: LocalDate) {
    /** 课表顶部显示的简短日期范围，例如“9月7日 - 9月13日”。 */
    val label: String
        get() = "${start.monthValue}月${start.dayOfMonth}日 - ${end.monthValue}月${end.dayOfMonth}日"
}

/** 教学周计算：以周一为一周的开始，开学日期所在周为第 1 教学周。 */
object WeekCalculator {
    fun mondayOf(date: LocalDate): LocalDate =
        date.minusDays((date.dayOfWeek.value - 1).toLong())

    /** 兼容旧版“某天为第 N 周”的锚点换算，之后按周一为界自然推进。 */
    fun weekAt(anchorDate: LocalDate, anchorWeek: Int, date: LocalDate): Int {
        val weeks = ChronoUnit.DAYS.between(mondayOf(anchorDate), mondayOf(date)) / 7
        return anchorWeek + weeks.toInt()
    }

    /** 根据开学日期推算教学周；开学前返回 0 或负数。 */
    fun weekNumber(startDate: LocalDate, date: LocalDate): Int =
        1 + (ChronoUnit.DAYS.between(mondayOf(startDate), mondayOf(date)) / 7).toInt()

    /** 把旧版的“锚点日期为第 N 周”换算为对应的开学日期（周一）。 */
    fun semesterStartFor(anchorDate: LocalDate, anchorWeek: Int): LocalDate =
        mondayOf(anchorDate).minusWeeks((anchorWeek - 1).coerceAtLeast(0).toLong())

    /**
     * 按“开学日期所在周为第 1 周”的规则，推算指定教学周的周一至周日日期。
     * 与 [weekNumber] 使用同一套口径，切换周次或修改开学日期后课表顶部日期同步变化。
     */
    fun datesForWeek(semesterStart: LocalDate, week: Int): WeekDateRange {
        val monday = mondayOf(semesterStart).plusWeeks((week.coerceAtLeast(1) - 1).toLong())
        return WeekDateRange(monday, monday.plusDays(6))
    }
}
