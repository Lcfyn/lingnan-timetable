package com.lingnan.timetable

import com.google.gson.JsonParser
import com.lingnan.timetable.core.ApiException
import com.lingnan.timetable.core.SessionExpiredException
import com.lingnan.timetable.core.TimetableParser
import com.lingnan.timetable.core.TimetablePolicy
import com.lingnan.timetable.model.Timetable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TimetablePolicyTest {
    private val examPeriod = LocalDate.of(2026, 12, 22)

    @Test
    fun futureEmptyTimetableIsTreatedAsUnavailable() {
        val raw = JsonParser.parseString("""{"kbList":[]}""").asJsonObject
        val empty = TimetableParser.buildTimetable(raw, 2026, 2)

        assertTrue(TimetablePolicy.isFutureTerm(2026, 2, examPeriod))
        assertTrue(TimetablePolicy.isUnavailableFuture(empty, examPeriod))
        val error = assertThrows(ApiException::class.java) {
            TimetablePolicy.validate(empty, examPeriod)
        }
        assertEquals("查询失败或课表未开放查询", error.message)
    }

    @Test
    fun currentAndPastEmptyTimetablesAreNotReportedAsFutureUnavailable() {
        val empty = Timetable(2026, 1)
        assertFalse(TimetablePolicy.isFutureTerm(2026, 1, examPeriod))
        assertFalse(TimetablePolicy.isUnavailableFuture(empty, examPeriod))
        // 当前/历史学期保持原来的空态流程，不误报成「未开放」。
        TimetablePolicy.validate(empty, examPeriod)
        val past = Timetable(2025, 2)
        TimetablePolicy.validate(past, examPeriod)
    }

    @Test
    fun populatedFutureTimetablePassesAndIsNotTreatedAsUnavailable() {
        val raw = JsonParser.parseString(
            """{"kbList":[{"kcmc":"高等数学","xm":"数学组","cdmc":"博学楼A203","xqj":"1","jcs":"1-2","zcd":"1-16周(单)"}]}""",
        ).asJsonObject
        val timetable = TimetableParser.buildTimetable(raw, 2026, 2)
        assertTrue(timetable.courses.isNotEmpty())
        assertFalse(TimetablePolicy.isUnavailableFuture(timetable, examPeriod))
        TimetablePolicy.validate(timetable, examPeriod)
    }

    @Test
    fun futureQueryErrorsAreReplacedWithFriendlyMessage() {
        val raw = ApiException("接口返回的不是有效 JSON。返回片段：<html>登录页</html>")
        val mapped = TimetablePolicy.failureFor(raw, 2026, 2, examPeriod)
        assertTrue(mapped is ApiException)
        assertEquals("查询失败或课表未开放查询", mapped.message)
    }

    @Test
    fun currentTermErrorsAndExpiredSessionsKeepTheirOriginalMeaning() {
        val raw = ApiException("学校服务器暂时不可用（HTTP 502），请稍后重试。")
        assertSame(raw, TimetablePolicy.failureFor(raw, 2026, 1, examPeriod))

        val expired = SessionExpiredException()
        assertSame(expired, TimetablePolicy.failureFor(expired, 2026, 2, examPeriod))
        assertEquals("登录状态已失效，请重新登录。", expired.message)
    }
}
