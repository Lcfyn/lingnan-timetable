package com.lingnan.timetable

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.lingnan.timetable.core.AcademicTerm
import com.lingnan.timetable.core.ApiException
import com.lingnan.timetable.core.ExamParser
import com.lingnan.timetable.core.GradeParser
import com.lingnan.timetable.core.PeriodTimes
import com.lingnan.timetable.core.Terms
import com.lingnan.timetable.core.TimetableParser
import com.lingnan.timetable.core.WeekCalculator
import com.lingnan.timetable.core.WebVpnAuth
import com.lingnan.timetable.core.ZfClient
import com.lingnan.timetable.model.PeriodTime
import com.lingnan.timetable.model.StudentInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ParserAndTermsTest {
    @Test
    fun parsesFixtureTimetable() {
        val timetable = TimetableParser.buildTimetable(fixture(), 2025, 1)

        assertEquals(2025, timetable.year)
        assertEquals(1, timetable.term)
        assertEquals("2025-2026学年 第一学期", timetable.termLabel)
        assertEquals(
            StudentInfo(
                name = "陈思远",
                studentId = "2023123456",
                className = "软件工程2301",
                major = "软件工程",
                college = "信息科学与技术学院",
                grade = "2023级",
            ),
            timetable.student,
        )
        assertEquals(11, timetable.summary.entryCount)
        assertEquals(11, timetable.summary.courseCount)
        assertEquals(25.5, timetable.summary.totalCredits, 0.0001)
        assertTrue(timetable.warnings.isEmpty())
        assertEquals(11, timetable.courses.size)
        assertEquals(1, timetable.courses.count { it.name == "数据结构" })

        val dataStructures = timetable.courses.first { it.name == "数据结构" }
        assertEquals("张明", dataStructures.teacher)
        assertEquals("博学楼A203", dataStructures.place)
        assertEquals(1, dataStructures.weekday)
        assertEquals("星期一", dataStructures.weekdayText)
        assertEquals(1, dataStructures.periodStart)
        assertEquals(2, dataStructures.periodEnd)
        assertEquals("1-2", dataStructures.sectionsText)
        assertEquals((1..16).toList(), dataStructures.weeks)
        assertEquals("CS204", dataStructures.code)
        assertEquals("4.0", dataStructures.credits)
        assertEquals("校本部", dataStructures.campus)
        assertEquals("数据结构-软件工程2301", dataStructures.teachingClass)

        val lab = timetable.courses.first { it.name == "数据结构实验" }
        assertEquals(listOf(3, 4, 5, 7, 8, 9), lab.weeks)
        assertEquals(6, lab.periodStart)
        assertEquals(7, lab.periodEnd)

        val art = timetable.courses.first { it.name == "艺术鉴赏" }
        assertEquals(6, art.weekday)
        assertEquals(1, art.periodStart)
        assertEquals(4, art.periodEnd)
        assertEquals(listOf(2, 4, 6, 8, 10, 12), art.weeks)

        val culture = timetable.courses.first { it.name == "岭南文化概论" }
        assertEquals(listOf(1, 3, 5, 7, 9, 11, 13, 15), culture.weeks)
    }

    @Test
    fun normalizesWeekdaysSectionsAndWeeks() {
        assertEquals(1, TimetableParser.parseWeekday("星期一"))
        assertEquals(3, TimetableParser.parseWeekday("", "周三"))
        assertEquals(7, TimetableParser.parseWeekday("7"))
        assertEquals(5, TimetableParser.parseWeekday("星期五"))
        assertNull(TimetableParser.parseWeekday("9"))
        assertNull(TimetableParser.parseWeekday(""))

        assertEquals(3 to 5, TimetableParser.parseSections("第３－５节"))
        assertEquals(6 to 8, TimetableParser.parseSections("", "6-8"))
        assertNull(TimetableParser.parseSections(""))

        assertEquals(listOf(1, 3, 5), TimetableParser.parseWeeks("1,3,5周(单)"))
        assertEquals(listOf(2, 4, 6, 8, 10, 12, 14, 16), TimetableParser.parseWeeks("1-8周,10-16周(双)"))
        assertEquals(listOf(4, 8, 12), TimetableParser.parseWeeks("4,8,12周"))
        assertEquals(listOf(2, 4, 6, 8, 10, 12, 14, 16), TimetableParser.parseWeeks("1-16周(双周)"))
        assertTrue(TimetableParser.parseWeeks("").isEmpty())
        assertEquals("2025-2026学年 第二学期", TimetableParser.formatTermLabel(2025, 2))
    }

    @Test
    fun rejectsMalformedTimetableResponse() {
        assertThrows(ApiException::class.java) {
            TimetableParser.buildTimetable(JsonObject(), 2025, 1)
        }
    }

    @Test
    fun parsesGradeReportAndComputesSummary() {
        val raw = JsonParser.parseString(
            """
            {"items":[
              {"kcmc":"<b>高等数学</b>","cj":"92","jd":"4.0","xf":"5","kcxzmc":"必修","jsxm":"数学组/李华","kch":"MA101","khfsmc":"考试"},
              {"kcmc":"体育","cj":"优秀","jd":"3.5","xf":"1","kcxzmc":"必修","jsxm":"周强","kch":"PE101","khfsmc":"考查"},
              {"kcmc":"实践","cj":"良好","jd":"—","xf":"2","kcxzmc":"实践","jsxm":"王芳","kch":"PR101","khfsmc":"考查"},
              {"kcmc":"无学分课","cj":"90","jd":"4.0","xf":"0","kcxzmc":"选修","jsxm":"刘洋"},
              {"kcmc":"空成绩","cj":"","jd":"","xf":"1","kcxzmc":"选修","jsxm":"赵敏"}
            ]}
            """.trimIndent(),
        ).asJsonObject

        val report = GradeParser.buildGradeReport(raw, 2025, 1)
        assertEquals(5, report.items.size)
        assertEquals(5, report.summary.courseCount)
        assertEquals(9.0, report.summary.totalCredits, 0.0001)
        assertEquals(92.0, report.summary.weightedScore!!, 0.0001)
        assertEquals(3.92, report.summary.weightedGradePoint!!, 0.0001)
        assertEquals("2025-2026学年 第一学期", report.termLabel)

        val math = report.items[0]
        assertEquals("高等数学", math.name)
        assertEquals("92", math.score)
        assertEquals(92.0, math.numericScore!!, 0.0001)
        assertEquals("4.0", math.gradePoint)
        assertEquals("李华", math.teacher)
        assertEquals("必修", math.courseType)
        assertEquals("考试", math.examType)
        assertEquals("MA101", math.courseCode)

        val pe = report.items[1]
        assertNull(pe.numericScore)
        assertEquals("优秀", pe.score)
        assertEquals(3.5, pe.numericGradePoint!!, 0.0001)

        val practice = report.items[2]
        assertNull(practice.numericScore)
        assertNull(practice.numericGradePoint)
        assertEquals("良好", practice.score)
        assertEquals("—", practice.gradePoint)

        val noCredit = report.items[3]
        assertEquals(90.0, noCredit.numericScore!!, 0.0001)
        assertEquals(0.0, noCredit.numericCredits!!, 0.0001)

        val empty = report.items[4]
        assertEquals("—", empty.score)
        assertEquals("—", empty.gradePoint)
        assertThrows(ApiException::class.java) {
            GradeParser.buildGradeReport(JsonObject(), 2025, 1)
        }
    }

    @Test
    fun parsesExamReport() {
        val raw = JsonParser.parseString(
            """
            {"items":[
              {"kcmc":"数据结构","cdxqmc":"寸金校区","cdmc":"博学楼A203","ksmc":"期末考试","ksfsmc":"闭卷","kssjms":"2026-01-10 09:00-11:00","jsxm":"张明","zwmc":"A203-12"},
              {"kcmc":"大学英语","ksrq":"2026-01-12","kssj":"14:30-16:30","kkjs":"王芳/李华","zwh":"E101-08","xqmc":"寸金校区","jasmc":"致远楼C302","ksxzmc":"期末","examMode":"开卷"}
            ]}
            """.trimIndent(),
        ).asJsonObject

        val report = ExamParser.buildExamReport(raw, 2025, 1)
        assertEquals(2, report.items.size)
        val first = report.items[0]
        assertEquals("数据结构", first.name)
        assertEquals("寸金校区 博学楼A203", first.place)
        assertEquals("期末考试 · 闭卷", first.kind)
        assertEquals("2026-01-10 09:00-11:00", first.time)
        assertEquals("张明", first.teacher)
        assertEquals("A203-12", first.seat)

        val second = report.items[1]
        assertEquals("大学英语", second.name)
        assertEquals("2026-01-12 14:30-16:30", second.time)
        assertEquals("寸金校区 致远楼C302", second.place)
        assertEquals("期末 · 开卷", second.kind)
        assertEquals("李华", second.teacher)
        assertEquals("E101-08", second.seat)
        assertThrows(ApiException::class.java) {
            ExamParser.buildExamReport(JsonObject(), 2025, 1)
        }
    }

    @Test
    fun calculatesTermsWeeksAndPeriodTimes() {
        assertEquals(AcademicTerm(2025, 1), Terms.current(LocalDate.of(2026, 1, 15)))
        assertEquals(AcademicTerm(2025, 2), Terms.current(LocalDate.of(2026, 6, 1)))
        assertEquals(AcademicTerm(2026, 1), Terms.current(LocalDate.of(2026, 9, 1)))
        assertEquals(AcademicTerm(2025, 2), Terms.previous(AcademicTerm(2026, 1)))
        assertEquals(AcademicTerm(2025, 1), Terms.previous(AcademicTerm(2025, 2)))
        assertEquals(
            listOf(
                AcademicTerm(2026, 2),
                AcademicTerm(2026, 1),
                AcademicTerm(2025, 2),
                AcademicTerm(2025, 1),
            ),
            Terms.options(LocalDate.of(2026, 10, 1), 3),
        )

        val anchor = LocalDate.of(2026, 3, 2) // Monday
        assertEquals(LocalDate.of(2026, 3, 2), WeekCalculator.mondayOf(LocalDate.of(2026, 3, 8)))
        assertEquals(3, WeekCalculator.weekAt(anchor, 3, LocalDate.of(2026, 3, 6)))
        assertEquals(4, WeekCalculator.weekAt(anchor, 3, LocalDate.of(2026, 3, 9)))
        assertEquals(2, WeekCalculator.weekAt(anchor, 3, LocalDate.of(2026, 3, 1)))

        val periods = PeriodTimes.defaults()
        assertEquals(12, periods.size)
        assertEquals(periods, PeriodTimes.parse(PeriodTimes.serialize(periods)))
        assertEquals(periods, PeriodTimes.parse("garbage"))
        assertEquals(510, PeriodTimes.minutes("08:30"))
        assertNull(PeriodTimes.minutes("25:00"))
        assertTrue(PeriodTimes.validRange(PeriodTime("08:00", "08:45")))
        assertFalse(PeriodTimes.validRange(PeriodTime("09:00", "08:45")))
        assertNotNull(PeriodTimes.parse("08:00-08:45\n09:00-09:45"))
    }

    @Test
    fun offersNextTermWhileKeepingCurrentAsDefault() {
        val firstTermDate = LocalDate.of(2026, 12, 22)
        assertEquals(AcademicTerm(2026, 1), Terms.current(firstTermDate))
        assertEquals(AcademicTerm(2026, 2), Terms.next(AcademicTerm(2026, 1)))
        assertEquals(AcademicTerm(2027, 1), Terms.next(AcademicTerm(2026, 2)))
        assertTrue(Terms.isFuture(AcademicTerm(2026, 2), firstTermDate))
        assertFalse(Terms.isFuture(AcademicTerm(2026, 1), firstTermDate))
        assertFalse(Terms.isFuture(AcademicTerm(2025, 2), firstTermDate))

        val firstTermOptions = Terms.options(firstTermDate)
        assertEquals(9, firstTermOptions.size)
        assertEquals(AcademicTerm(2026, 2), firstTermOptions.first())
        assertEquals(AcademicTerm(2026, 1), firstTermOptions[1])
        assertEquals(AcademicTerm(2022, 2), firstTermOptions.last())

        // 第二学期：默认仍是当前第二学期，下一学期跨到下一学年第一学期。
        val secondTermDate = LocalDate.of(2027, 3, 1)
        assertEquals(AcademicTerm(2026, 2), Terms.current(secondTermDate))
        val secondTermOptions = Terms.options(secondTermDate, 2)
        assertEquals(
            listOf(AcademicTerm(2027, 1), AcademicTerm(2026, 2), AcademicTerm(2026, 1)),
            secondTermOptions,
        )
    }

    @Test
    fun mapsNextTermToZfQueryAndLabel() {
        val nextTermForm = ZfClient.listQueryForm(2026, 2, 123L)
        assertEquals("2026", nextTermForm["xnm"])
        assertEquals("12", nextTermForm["xqm"])
        assertEquals("2026-2027学年 第二学期", TimetableParser.formatTermLabel(2026, 2))

        val nextYearForm = ZfClient.listQueryForm(2027, 1, 123L)
        assertEquals("2027", nextYearForm["xnm"])
        assertEquals("3", nextYearForm["xqm"])
        assertEquals("2027-2028学年 第一学期", TimetableParser.formatTermLabel(2027, 1))
    }

    @Test
    fun extractsCasErrorFromUnauthorizedLoginPage() {
        val html = """
            <div class="lang_text_ellipsis" style="color: red;">
              <span id="showErrorTip"><span>该账号非常用账号或用户名密码有误</span></span>
            </div>
            <form id="pwdFromId" action="/authserver/login"><input name="lt" value="LT-test"></form>
        """.trimIndent()
        val error = WebVpnAuth.extractCasError(html)
        assertEquals("该账号非常用账号或用户名密码有误", error)
        val message = WebVpnAuth.casLoginErrorMessage(error)
        assertTrue(message.startsWith("统一身份认证登录失败：该账号非常用账号或用户名密码有误。"))
        assertTrue(message.contains("请勿反复尝试"))
        assertTrue(WebVpnAuth.looksLikeCaptchaError("验证码错误"))
        assertTrue(WebVpnAuth.looksLikeCaptchaError("图形动态码错误"))
        assertFalse(WebVpnAuth.looksLikeCaptchaError("用户名或密码错误"))
    }

    @Test
    fun buildsStandardZhengfangListQueryForm() {
        val form = ZfClient.listQueryForm(2025, 1, nowMillis = 1766376000000)
        assertEquals("2025", form["xnm"])
        assertEquals("3", form["xqm"])
        assertEquals("false", form["_search"])
        assertEquals("1766376000000", form["nd"])
        assertEquals("1000", form["queryModel.showCount"])
        assertEquals("1", form["queryModel.currentPage"])
        assertEquals("", form["queryModel.sortName"])
        assertEquals("asc", form["queryModel.sortOrder"])
        assertEquals("0", form["time"])
        assertEquals("12", ZfClient.termToXqm(2))
        assertFalse(form.containsKey("page"))
        assertFalse(form.containsKey("rows"))
        assertFalse(form.containsKey("kzlx"))
    }

    private fun fixture(): JsonObject {
        val stream = checkNotNull(javaClass.getResourceAsStream("/raw_schedule.json")) {
            "raw_schedule.json test resource is missing"
        }
        val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return JsonParser.parseString(text).asJsonObject
    }
}
