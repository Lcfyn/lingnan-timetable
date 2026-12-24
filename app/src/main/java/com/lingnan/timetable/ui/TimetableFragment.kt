package com.lingnan.timetable.ui

import android.os.Bundle
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lingnan.timetable.AppRepository
import com.lingnan.timetable.R
import com.lingnan.timetable.TimetableApp
import com.lingnan.timetable.core.AcademicTerm
import com.lingnan.timetable.core.SessionExpiredException
import com.lingnan.timetable.core.Terms
import com.lingnan.timetable.core.TimetablePolicy
import com.lingnan.timetable.core.WeekCalculator
import com.lingnan.timetable.model.Course
import com.lingnan.timetable.model.Timetable
import kotlinx.coroutines.launch

class TimetableFragment : Fragment() {
    private lateinit var repo: AppRepository
    private lateinit var currentTerm: AcademicTerm
    private var displayWeek = 1
    private var timetable: Timetable? = null
    private var emptyMessage: String? = null
    private var loading = false

    private lateinit var tvSubtitle: TextView
    private lateinit var btnRefresh: View
    private lateinit var btnTerm: MaterialButton
    private lateinit var btnPrevWeek: View
    private lateinit var btnNextWeek: View
    private lateinit var btnCurrentWeek: MaterialButton
    private lateinit var tvWeekLabel: TextView
    private lateinit var progress: ProgressBar
    private lateinit var tvWeekWarning: TextView
    private lateinit var grid: TimetableGridView
    private lateinit var tvEmpty: TextView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_timetable, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repo = (requireActivity().application as TimetableApp).repository
        currentTerm = repo.getTerm("timetable")
        displayWeek = (savedInstanceState?.getInt(KEY_WEEK) ?: startWeekFor(currentTerm)).coerceIn(1, 30)

        tvSubtitle = view.findViewById(R.id.tv_timetable_subtitle)
        btnRefresh = view.findViewById(R.id.btn_refresh_timetable)
        btnTerm = view.findViewById(R.id.btn_term_timetable)
        btnPrevWeek = view.findViewById(R.id.btn_prev_week)
        btnNextWeek = view.findViewById(R.id.btn_next_week)
        btnCurrentWeek = view.findViewById(R.id.btn_current_week)
        tvWeekLabel = view.findViewById(R.id.tv_week_label)
        progress = view.findViewById(R.id.progress_timetable)
        tvWeekWarning = view.findViewById(R.id.tv_week_warning)
        grid = view.findViewById(R.id.timetable_grid)
        tvEmpty = view.findViewById(R.id.tv_timetable_empty)

        grid.onCourseClick = { course -> showCourseDetail(course) }
        btnRefresh.setOnClickListener { fetch() }
        btnTerm.setOnClickListener {
            chooseTerm(requireContext(), currentTerm) { newTerm ->
                if (newTerm != currentTerm) {
                    currentTerm = newTerm
                    repo.setTerm("timetable", newTerm)
                    displayWeek = startWeekFor(newTerm)
                    timetable = null
                    emptyMessage = null
                    renderCached()
                    if (timetable == null) fetch()
                }
            }
        }
        btnPrevWeek.setOnClickListener {
            if (displayWeek > 1) {
                displayWeek--
                render()
            }
        }
        btnNextWeek.setOnClickListener {
            if (displayWeek < 30) {
                displayWeek++
                render()
            }
        }
        btnCurrentWeek.setOnClickListener {
            displayWeek = startWeekFor(currentTerm)
            render()
        }

        renderCached()
        UiMotion.stagger(view, initialDelay = 30L, step = 55L)
        if (timetable == null) fetch()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_WEEK, displayWeek)
    }

    override fun onResume() {
        super.onResume()
        // 从“我的”修改开学日期后返回课表，立即按新日期刷新当前周的日期范围。
        if (::btnTerm.isInitialized) render()
    }

    /** 历史/当前学期沿用当前教学周；提前查看下一学期时从第 1 周开始。 */
    private fun startWeekFor(term: AcademicTerm): Int =
        if (Terms.isFuture(term)) 1 else repo.currentWeek().coerceIn(1, 30)

    private fun renderCached() {
        // 忽略旧版本可能保存下来的空课表；重新查询后由 fetch() 给出对应提示。
        timetable = repo.cachedTimetable(currentTerm.year, currentTerm.term)
            ?.takeUnless { it.courses.isEmpty() }
        render()
    }

    private fun fetch() {
        if (loading) return
        loading = true
        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = repo.refreshTimetable(currentTerm.year, currentTerm.term)
                result.onSuccess { fresh ->
                    timetable = fresh
                    emptyMessage = null
                    render()
                }.onFailure { error ->
                    if (error is SessionExpiredException) {
                        if (timetable == null) render()
                        showError(error)
                    } else if (TimetablePolicy.isFutureTerm(currentTerm.year, currentTerm.term)) {
                        // 仓库层已将未来学期错误归一；界面层再兜底一次，避免原始响应进入提示。
                        if (timetable == null) {
                            emptyMessage = TimetablePolicy.FUTURE_UNAVAILABLE_MESSAGE
                            render()
                        }
                        toast(TimetablePolicy.FUTURE_UNAVAILABLE_MESSAGE)
                    } else {
                        if (timetable == null) render()
                        showError(error)
                    }
                }
            } finally {
                loading = false
                if (view != null) setLoading(false)
            }
        }
    }

    private fun setLoading(value: Boolean) {
        progress.visibility = if (value) View.VISIBLE else View.GONE
        btnRefresh.isEnabled = !value
        btnTerm.isEnabled = !value
        btnRefresh.alpha = if (value) 0.5f else 1f
    }

    private fun render() {
        renderTermAndDate()
        btnCurrentWeek.text = if (Terms.isFuture(currentTerm)) "回第1周" else "本周"
        tvWeekLabel.text = "第 $displayWeek 周"
        val data = timetable
        if (data == null) {
            grid.setData(null, displayWeek, repo.periodTimes())
            grid.visibility = View.GONE
            tvWeekWarning.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
            val futureFailure = emptyMessage == TimetablePolicy.FUTURE_UNAVAILABLE_MESSAGE
            tvEmpty.text = emptyMessage ?: "还没有课表数据\n点击右上角刷新，或切换学期后重试。"
            tvSubtitle.text = if (futureFailure) "暂无可查课表" else "课表尚未加载"
            return
        }
        grid.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE
        grid.setData(data, displayWeek, repo.periodTimes())
        val studentName = data.student.name.trim()
        tvSubtitle.text = if (studentName.isNotBlank()) "$studentName · 已同步" else "课表已同步"
        if (data.warnings.isEmpty()) {
            tvWeekWarning.visibility = View.GONE
        } else {
            tvWeekWarning.visibility = View.VISIBLE
            tvWeekWarning.text = data.warnings.joinToString("\n") { "• $it" }
        }
    }

    /**
     * 学期名称下方显示当前正在查看的教学周日期范围；第 1 周从开学日期所在周的周一开始。
     * 日期随学期、周次和“我的 → 开学日期”设置实时变化。
     */
    private fun renderTermAndDate() {
        val startDate = repo.semesterStartDate()
        val dateLabel = if (startDate == null) {
            "未设置开学日期"
        } else {
            WeekCalculator.datesForWeek(startDate, displayWeek).label
        }
        val title = currentTerm.label
        val text = SpannableStringBuilder(title)
        val dateStart = text.length + 1
        text.append('\n').append(dateLabel)
        text.setSpan(RelativeSizeSpan(0.86f), dateStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(
            ForegroundColorSpan(requireContext().getColor(R.color.text_secondary)),
            dateStart,
            text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        text.setSpan(StyleSpan(Typeface.NORMAL), dateStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        btnTerm.text = text
        btnTerm.contentDescription = "选择学期：$title，$dateLabel"
    }

    private fun showCourseDetail(course: Course) {
        val detail = buildString {
            appendLine("时间：${course.weekdayText.ifBlank { weekdayLabel(course.weekday) }} " +
                course.sectionsText.ifBlank { "第${course.periodStart}-${course.periodEnd}节" })
            if (course.weeksText.isNotBlank()) appendLine("周次：${course.weeksText}")
            if (course.place.isNotBlank()) appendLine("地点：${course.place}")
            if (course.teacher.isNotBlank()) appendLine("教师：${course.teacher}")
            if (course.campus.isNotBlank()) appendLine("校区：${course.campus}")
            if (course.credits.isNotBlank()) appendLine("学分：${course.credits}")
            if (course.hours.isNotBlank()) appendLine("学时：${course.hours}")
            if (course.code.isNotBlank()) appendLine("课程号：${course.code}")
            if (course.teachingClass.isNotBlank()) appendLine("教学班：${course.teachingClass}")
        }.trim()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(course.name)
            .setMessage(detail)
            .setPositiveButton("知道了", null)
            .show()
    }

    companion object {
        private const val KEY_WEEK = "display_week"
    }
}
