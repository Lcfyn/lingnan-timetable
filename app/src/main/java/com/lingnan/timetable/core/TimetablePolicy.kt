package com.lingnan.timetable.core

import com.lingnan.timetable.model.Timetable
import java.time.LocalDate

/**
 * 查看未来学期时，学校可能尚未开放课表：接口会返回空列表、错误对象或拦截页面。
 * 这些情况下统一给出明确、友好的提示，不把学校接口的原始响应带到界面上。
 */
object TimetablePolicy {
    const val FUTURE_UNAVAILABLE_MESSAGE = "查询失败或课表未开放查询"

    fun isFutureTerm(year: Int, term: Int, today: LocalDate = LocalDate.now()): Boolean =
        Terms.isFuture(AcademicTerm(year, term), today)

    /** 旧版本可能已经把空的未来学期课表写入缓存；这种缓存同样不能当作有效课表展示。 */
    fun isUnavailableFuture(timetable: Timetable, today: LocalDate = LocalDate.now()): Boolean =
        timetable.courses.isEmpty() &&
            Terms.isFuture(AcademicTerm(timetable.year, timetable.term), today)

    /** 检查本次查询结果，未来学期没有任何课程安排时按查询失败处理。 */
    fun validate(timetable: Timetable, today: LocalDate = LocalDate.now()) {
        if (isUnavailableFuture(timetable, today)) throw ApiException(FUTURE_UNAVAILABLE_MESSAGE)
    }

    /** 保留登录失效提示；其余未来学期查询错误统一为同一条友好文案。 */
    fun failureFor(
        error: Throwable,
        year: Int,
        term: Int,
        today: LocalDate = LocalDate.now(),
    ): Throwable {
        if (error is SessionExpiredException) return error
        if (!isFutureTerm(year, term, today)) return error
        return ApiException(FUTURE_UNAVAILABLE_MESSAGE)
    }
}
