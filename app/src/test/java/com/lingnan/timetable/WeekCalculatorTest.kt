package com.lingnan.timetable

import com.lingnan.timetable.core.WeekCalculator
import com.lingnan.timetable.core.WeekDateRange
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class WeekCalculatorTest {
    @Test
    fun countsWeeksFromSemesterStartWithMondayAsFirstDay() {
        val start = LocalDate.of(2026, 9, 7) // Monday
        assertEquals(1, WeekCalculator.weekNumber(start, LocalDate.of(2026, 9, 7)))
        assertEquals(1, WeekCalculator.weekNumber(start, LocalDate.of(2026, 9, 13)))
        assertEquals(2, WeekCalculator.weekNumber(start, LocalDate.of(2026, 9, 14)))
        assertEquals(16, WeekCalculator.weekNumber(start, LocalDate.of(2026, 12, 22)))
        assertEquals(0, WeekCalculator.weekNumber(start, LocalDate.of(2026, 9, 6)))
        assertEquals(-2, WeekCalculator.weekNumber(start, LocalDate.of(2026, 8, 17)))
    }

    @Test
    fun aMidweekSemesterStartStillBeginsWeekOneOnItsMonday() {
        val start = LocalDate.of(2026, 9, 9) // Wednesday
        assertEquals(LocalDate.of(2026, 9, 7), WeekCalculator.mondayOf(start))
        assertEquals(1, WeekCalculator.weekNumber(start, LocalDate.of(2026, 9, 7)))
        assertEquals(2, WeekCalculator.weekNumber(start, LocalDate.of(2026, 9, 14)))
        assertEquals(0, WeekCalculator.weekNumber(start, LocalDate.of(2026, 9, 6)))
    }

    @Test
    fun migratesLegacyWeekAnchorToTheMondayOfItsWeek() {
        val anchor = LocalDate.of(2026, 12, 22) // Tuesday in week 17
        val start = WeekCalculator.semesterStartFor(anchor, 17)
        assertEquals(LocalDate.of(2026, 8, 31), start)
        assertEquals(17, WeekCalculator.weekAt(anchor, 17, anchor))
        assertEquals(18, WeekCalculator.weekAt(anchor, 17, LocalDate.of(2026, 12, 28)))

        // A legacy anchor on the first week becomes the Monday of that week.
        assertEquals(LocalDate.of(2026, 12, 21), WeekCalculator.semesterStartFor(anchor, 1))
        // Invalid legacy values are clamped rather than producing a future "start".
        assertEquals(LocalDate.of(2026, 12, 21), WeekCalculator.semesterStartFor(anchor, 0))
    }

    @Test
    fun weekDateRangeFollowsSemesterStartAndDisplayedWeek() {
        val start = LocalDate.of(2026, 9, 9) // Wednesday, week 1 begins that Monday
        assertEquals(
            WeekDateRange(LocalDate.of(2026, 9, 7), LocalDate.of(2026, 9, 13)),
            WeekCalculator.datesForWeek(start, 1),
        )
        assertEquals(
            WeekDateRange(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3)),
            WeekCalculator.datesForWeek(start, 17),
        )
        assertEquals("12月28日 - 1月3日", WeekCalculator.datesForWeek(start, 17).label)
        // Week numbers below 1 are clamped to the first teaching week.
        assertEquals(WeekCalculator.datesForWeek(start, 1), WeekCalculator.datesForWeek(start, 0))
        assertEquals(WeekCalculator.datesForWeek(start, 1), WeekCalculator.datesForWeek(start, -8))
        // Moving the semester start moves both the label and the date range.
        assertEquals(
            WeekDateRange(LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 20)),
            WeekCalculator.datesForWeek(LocalDate.of(2026, 9, 16), 1),
        )
    }
}
