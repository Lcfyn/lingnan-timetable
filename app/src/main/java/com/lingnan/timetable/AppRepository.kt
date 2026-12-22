package com.lingnan.timetable

import android.content.Context
import com.google.gson.Gson
import com.lingnan.timetable.core.AcademicTerm
import com.lingnan.timetable.core.ApiException
import com.lingnan.timetable.core.AppException
import com.lingnan.timetable.core.GradeParser
import com.lingnan.timetable.core.ExamParser
import com.lingnan.timetable.core.PeriodTimes
import com.lingnan.timetable.core.PersistentCookieJar
import com.lingnan.timetable.core.Terms
import com.lingnan.timetable.core.TimetablePolicy
import com.lingnan.timetable.core.TimetableParser
import com.lingnan.timetable.core.TranscriptDocument
import com.lingnan.timetable.core.WeekCalculator
import com.lingnan.timetable.core.WebVpnAuth
import com.lingnan.timetable.core.WebVpnClient
import com.lingnan.timetable.core.ZfClient
import com.lingnan.timetable.model.ExamReport
import com.lingnan.timetable.model.GradeReport
import com.lingnan.timetable.model.PeriodTime
import com.lingnan.timetable.model.Timetable
import com.lingnan.timetable.reminder.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class CaptchaChallenge(val id: Long, val image: ByteArray)

/**
 * App 的唯一数据仓库：管理登录态、Cookie、课表/成绩/考试缓存和用户偏好。
 * 所有网络请求在 Dispatchers.IO 执行；密码只在登录调用期间存在内存中，不写入磁盘。
 */
class AppRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val sessionPrefs =
        appContext.getSharedPreferences(PersistentCookieJar.PREFS_NAME, Context.MODE_PRIVATE)
    val webVpn = WebVpnClient(sessionPrefs)
    private val auth = WebVpnAuth(webVpn)
    private val zf = ZfClient(webVpn)
    private val gson = Gson()

    private val _captcha = MutableStateFlow<CaptchaChallenge?>(null)
    val captcha: StateFlow<CaptchaChallenge?> = _captcha.asStateFlow()
    private var captchaDeferred: CompletableDeferred<String>? = null
    private var nextCaptchaId = 1L

    fun isLoggedIn(): Boolean =
        prefs.getBoolean(KEY_LOGGED_IN, false) && username().isNotBlank() && webVpn.cookieJar.hasCookies()

    fun username(): String = prefs.getString(KEY_USERNAME, "").orEmpty()

    fun studentName(): String = cachedTimetable(Terms.current().year, Terms.current().term)?.student?.name.orEmpty()

    suspend fun login(username: String, password: String): Result<Unit> = ioResult {
        webVpn.cookieJar.clear()
        prefs.edit().remove(KEY_LOGGED_IN).apply()
        auth.login(username.trim(), password) { image -> awaitCaptcha(image) }
        zf.enterViaWebVpn()
        prefs.edit()
            .putBoolean(KEY_LOGGED_IN, true)
            .putString(KEY_USERNAME, username.trim())
            .apply()
    }

    private suspend fun awaitCaptcha(image: ByteArray): String {
        val deferred = CompletableDeferred<String>()
        captchaDeferred = deferred
        val id = nextCaptchaId++
        _captcha.value = CaptchaChallenge(id, image)
        try {
            return deferred.await()
        } finally {
            if (captchaDeferred === deferred) captchaDeferred = null
            _captcha.value = null
        }
    }

    fun submitCaptcha(code: String) {
        val value = code.trim()
        if (value.isEmpty()) return
        _captcha.value = null
        captchaDeferred?.complete(value)
    }

    fun cancelCaptcha() {
        _captcha.value = null
        captchaDeferred?.cancel()
    }

    private suspend fun <T> ioResult(block: suspend () -> T): Result<T> {
        return try {
            Result.success(withContext(Dispatchers.IO) { block() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = e.message?.takeIf { it.isNotBlank() } ?: "操作失败，请稍后重试。"
            Result.failure(if (e is AppException) e else AppException(message))
        }
    }

    private fun key(prefix: String, year: Int, term: Int) = "${prefix}_${year}_$term"

    suspend fun refreshTimetable(year: Int, term: Int): Result<Timetable> {
        val result = ioResult {
            val raw = zf.fetchScheduleRaw(username(), year, term)
            val timetable = TimetableParser.buildTimetable(raw, year, term)
            // 先确认数据可用，再写缓存和重排提醒；未来学期查不到课表时不保存空结果。
            TimetablePolicy.validate(timetable)
            prefs.edit().putString(key("timetable", year, term), gson.toJson(timetable)).apply()
            ReminderScheduler.reschedule(appContext, this)
            timetable
        }
        val error = result.exceptionOrNull() ?: return result
        return Result.failure(TimetablePolicy.failureFor(error, year, term))
    }

    fun cachedTimetable(year: Int, term: Int): Timetable? =
        prefs.getString(key("timetable", year, term), null)?.let {
            runCatching { gson.fromJson(it, Timetable::class.java) }.getOrNull()
        }

    suspend fun refreshGrades(year: Int, term: Int): Result<GradeReport> = ioResult {
        val raw = zf.fetchGradesRaw(year, term)
        val report = GradeParser.buildGradeReport(raw, year, term)
        prefs.edit().putString(key("grades", year, term), gson.toJson(report)).apply()
        report
    }

    fun cachedGrades(year: Int, term: Int): GradeReport? =
        prefs.getString(key("grades", year, term), null)?.let {
            runCatching { gson.fromJson(it, GradeReport::class.java) }.getOrNull()
        }

    /** 实时向教务系统申请官方成绩单；文件含个人成绩，不落盘到 App 缓存。 */
    suspend fun fetchTranscript(): Result<TranscriptDocument> = ioResult {
        zf.fetchTranscriptPdf(username())
    }

    suspend fun refreshExams(year: Int, term: Int): Result<ExamReport> = ioResult {
        val raw = zf.fetchExamsRaw(year, term)
        val report = ExamParser.buildExamReport(raw, year, term)
        prefs.edit().putString(key("exams", year, term), gson.toJson(report)).apply()
        report
    }

    fun cachedExams(year: Int, term: Int): ExamReport? =
        prefs.getString(key("exams", year, term), null)?.let {
            runCatching { gson.fromJson(it, ExamReport::class.java) }.getOrNull()
        }

    fun getTerm(feature: String): AcademicTerm {
        val year = prefs.getInt("term_${feature}_year", 0)
        val term = prefs.getInt("term_${feature}_term", 0)
        return if (year > 2000 && term in 1..3) AcademicTerm(year, term) else Terms.current()
    }

    fun setTerm(feature: String, term: AcademicTerm) {
        prefs.edit()
            .putInt("term_${feature}_year", term.year)
            .putInt("term_${feature}_term", term.term)
            .apply()
    }

    // ---- 提醒设置 ----
    fun reminderEnabled(): Boolean = prefs.getBoolean(KEY_REMINDER_ENABLED, false)

    fun reminderAdvanceMinutes(): Int = prefs.getInt(KEY_REMINDER_ADVANCE, 15)

    fun setReminderEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REMINDER_ENABLED, enabled).apply()
        ReminderScheduler.reschedule(appContext, this)
    }

    fun setReminderAdvanceMinutes(minutes: Int) {
        prefs.edit().putInt(KEY_REMINDER_ADVANCE, minutes).apply()
        ReminderScheduler.reschedule(appContext, this)
    }

    // ---- 教学周：以开学日期推算，开学日期所在周为第 1 周 ----
    fun semesterStartDate(): LocalDate? {
        prefs.getString(KEY_SEMESTER_START_DATE, null)?.let { saved ->
            return runCatching { LocalDate.parse(saved) }.getOrNull()
        }
        // 兼容旧版“当前为第 N 周”的校准结果，换算成同一周的周一作为开学日期。
        val legacyDate = prefs.getString(KEY_WEEK_ANCHOR_DATE, null)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: return null
        val legacyWeek = prefs.getInt(KEY_WEEK_ANCHOR_VALUE, 1).coerceIn(1, 30)
        val migrated = WeekCalculator.semesterStartFor(legacyDate, legacyWeek)
        prefs.edit()
            .putString(KEY_SEMESTER_START_DATE, migrated.toString())
            .remove(KEY_WEEK_ANCHOR_DATE)
            .remove(KEY_WEEK_ANCHOR_VALUE)
            .apply()
        return migrated
    }

    fun currentWeek(date: LocalDate = LocalDate.now()): Int {
        val start = semesterStartDate() ?: return 1
        return WeekCalculator.weekNumber(start, date)
    }

    fun weekAt(date: LocalDate): Int = currentWeek(date)

    fun setSemesterStartDate(startDate: LocalDate) {
        prefs.edit()
            .putString(KEY_SEMESTER_START_DATE, startDate.toString())
            .remove(KEY_WEEK_ANCHOR_DATE)
            .remove(KEY_WEEK_ANCHOR_VALUE)
            .apply()
        ReminderScheduler.reschedule(appContext, this)
    }

    // ---- 作息时间 ----
    fun periodTimes(): List<PeriodTime> = PeriodTimes.parse(prefs.getString(KEY_PERIOD_TIMES, null))

    fun savePeriodTimes(periods: List<PeriodTime>) {
        prefs.edit().putString(KEY_PERIOD_TIMES, PeriodTimes.serialize(periods)).apply()
        ReminderScheduler.reschedule(appContext, this)
    }

    /** 退出时清除 Cookie 与所有个人课表/成绩/考试缓存，但保留提醒偏好和作息设置。 */
    fun logout() {
        _captcha.value = null
        captchaDeferred?.cancel()
        captchaDeferred = null
        webVpn.cookieJar.clear()
        ReminderScheduler.cancelAll(appContext)
        val editor = prefs.edit().remove(KEY_LOGGED_IN)
        for (key in prefs.all.keys.toList()) {
            if (key.startsWith("timetable_") || key.startsWith("grades_") || key.startsWith("exams_") ||
                key.startsWith("term_")
            ) editor.remove(key)
        }
        editor.apply()
    }

    companion object {
        const val PREFS_NAME = "lingnan_app"
        private const val KEY_LOGGED_IN = "logged_in"
        private const val KEY_USERNAME = "username"
        private const val KEY_REMINDER_ENABLED = "reminder_enabled"
        private const val KEY_REMINDER_ADVANCE = "reminder_advance"
        private const val KEY_SEMESTER_START_DATE = "semester_start_date"
        private const val KEY_WEEK_ANCHOR_DATE = "week_anchor_date"
        private const val KEY_WEEK_ANCHOR_VALUE = "week_anchor_value"
        private const val KEY_PERIOD_TIMES = "period_times"
    }
}
