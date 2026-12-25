package com.lingnan.timetable.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import com.lingnan.timetable.R
import com.lingnan.timetable.core.PeriodTimes
import com.lingnan.timetable.core.WeekDateRange
import com.lingnan.timetable.model.Course
import com.lingnan.timetable.model.PeriodTime
import com.lingnan.timetable.model.Timetable
import kotlin.math.max
import kotlin.math.min

/**
 * 单屏周课表：周一至周日七列等宽，自动按可用高度分配每个节次的行高。
 *
 * 不绘制外框或网格线，课程只使用无描边的浅色圆角块；同一天时间冲突的课程会并排显示。
 * 控件由课表页以 match_parent 铺满剩余空间，不再放入任何横向滚动容器。
 */
class TimetableGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    private val density = resources.displayMetrics.density
    private val headerHeight = dp(44f)
    private val leftWidth = dp(31f)
    private val minDayWidth = dp(46f)
    private val cornerRadius = dp(11f)
    private var rowHeight = dp(40f)

    private val rowAlternateColor = Color.parseColor("#F2FAF8")
    private val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
    private val textSecondary = ContextCompat.getColor(context, R.color.text_secondary)
    private val brandTealDark = ContextCompat.getColor(context, R.color.brand_teal_dark)
    private val timeTextColor = ContextCompat.getColor(context, R.color.text_hint)

    private val palette = intArrayOf(
        Color.parseColor("#CDEFE8"),
        Color.parseColor("#FFE6B8"),
        Color.parseColor("#D8E8FF"),
        Color.parseColor("#F6D9EC"),
        Color.parseColor("#E2F0C4"),
        Color.parseColor("#FFE0D6"),
        Color.parseColor("#E0DBFF"),
        Color.parseColor("#D9F2F7"),
    )

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brandTealDark
        textAlign = Paint.Align.CENTER
        textSize = sp(11f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val headerDatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondary
        textAlign = Paint.Align.CENTER
        textSize = sp(8.2f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val periodNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brandTealDark
        textAlign = Paint.Align.CENTER
        textSize = sp(11f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = timeTextColor
        textAlign = Paint.Align.CENTER
        textSize = sp(7f)
    }
    private val courseNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textPrimary
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val courseInfoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondary
        textAlign = Paint.Align.LEFT
    }

    private var timetable: Timetable? = null
    private var currentWeek: Int = 1
    private var weekRange: WeekDateRange? = null
    private var periods: List<PeriodTime> = emptyList()
    private val drawnCourses = mutableListOf<DrawnCourse>()
    private var downX = 0f
    private var downY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    var onCourseClick: ((Course) -> Unit)? = null

    private data class DrawnCourse(val course: Course, val rect: RectF)

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun dp(value: Float): Float = value * density

    private fun sp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics
    )

    fun setData(
        timetable: Timetable?,
        week: Int,
        periods: List<PeriodTime>,
        weekRange: WeekDateRange? = null,
    ) {
        this.timetable = timetable
        this.currentWeek = week
        this.periods = periods
        this.weekRange = weekRange
        val count = timetable?.courses?.count {
            it.weekday in 1..7 && (it.weeks.isEmpty() || week in it.weeks)
        } ?: 0
        contentDescription = if (timetable == null) {
            "课表尚未加载"
        } else {
            val dates = weekRange?.let { range ->
                val days = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
                (0..6).joinToString("，") { index ->
                    val date = range.start.plusDays(index.toLong())
                    "${days[index]} ${date.monthValue}/${date.dayOfMonth}"
                }
            }
            "第${week}周课表" + (dates?.let { "，$it" } ?: "") + "，共${count}个上课安排"
        }
        invalidate()
        requestLayout()
    }

    private fun effectivePeriods(): List<PeriodTime> =
        if (periods.isEmpty()) PeriodTimes.defaults() else periods

    private fun maxPeriod(): Int {
        val list = effectivePeriods()
        val lastCoursePeriod = timetable?.courses?.maxOfOrNull { it.periodEnd } ?: 0
        return max(max(list.size, lastCoursePeriod), 12)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = paddingLeft + paddingRight + leftWidth + minDayWidth * 7f
        val periodCount = maxPeriod()
        val desiredHeight = paddingTop + paddingBottom + headerHeight + dp(36f) * periodCount
        val width = when (MeasureSpec.getMode(widthMeasureSpec)) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(widthMeasureSpec)
            MeasureSpec.AT_MOST -> min(desiredWidth.toInt(), MeasureSpec.getSize(widthMeasureSpec))
            else -> desiredWidth.toInt()
        }
        val height = when (MeasureSpec.getMode(heightMeasureSpec)) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
            MeasureSpec.AT_MOST -> min(desiredHeight.toInt(), MeasureSpec.getSize(heightMeasureSpec))
            else -> desiredHeight.toInt()
        }
        // 行高跟随控件实际高度伸缩，让 12 个节次和 7 天始终完整地落在一屏内。
        val rowsHeight = height - paddingTop - paddingBottom - headerHeight
        rowHeight = max(rowsHeight.toFloat() / periodCount, dp(28f))
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawnCourses.clear()
        val list = effectivePeriods()
        val periodCount = maxPeriod()
        val contentLeft = paddingLeft.toFloat()
        val contentTop = paddingTop.toFloat()
        val gridLeft = contentLeft + leftWidth
        val gridRight = width.toFloat() - paddingRight.toFloat()
        val dayWidth = (gridRight - gridLeft) / 7f
        if (dayWidth <= 0f) return
        val gridTop = contentTop + headerHeight

        // 极淡的隔行底色帮助对齐节次，不使用任何线条或边框。
        fillPaint.color = rowAlternateColor
        for (row in 0 until periodCount) {
            if (row % 2 == 1) {
                val top = gridTop + row * rowHeight
                canvas.drawRect(contentLeft, top, gridRight, top + rowHeight, fillPaint)
            }
        }

        // 星期表头保留文字，不加色块或分割线；具体月/日显示在对应星期下方。
        val days = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        val weekdayBaseline = contentTop + headerHeight * 0.34f -
            (headerTextPaint.ascent() + headerTextPaint.descent()) / 2f
        val dateBaseline = contentTop + headerHeight * 0.72f -
            (headerDatePaint.ascent() + headerDatePaint.descent()) / 2f
        for (day in 0..6) {
            val cx = gridLeft + (day + 0.5f) * dayWidth
            canvas.drawText(days[day], cx, weekdayBaseline, headerTextPaint)
            weekRange?.start?.plusDays(day.toLong())?.let { date ->
                canvas.drawText(
                    "${date.monthValue}/${date.dayOfMonth}",
                    cx,
                    dateBaseline,
                    headerDatePaint,
                )
            }
        }
        canvas.drawText("节次", contentLeft + leftWidth / 2f, weekdayBaseline, headerTextPaint)

        // 左侧节次与起止时间
        for (row in 0 until periodCount) {
            val top = gridTop + row * rowHeight
            val cx = contentLeft + leftWidth / 2f
            canvas.drawText("${row + 1}", cx, top + rowHeight * 0.35f, periodNumberPaint)
            val period = list.getOrNull(row)
            if (period != null) {
                val firstTimeBaseline = top + rowHeight * 0.64f
                canvas.drawText(period.start, cx, firstTimeBaseline, timePaint)
                canvas.drawText(period.end, cx, firstTimeBaseline + timePaint.textSize * 1.05f, timePaint)
            }
        }

        val data = timetable ?: return
        for (day in 1..7) {
            drawDay(canvas, data, day, gridLeft, gridTop, dayWidth)
        }
    }

    private fun drawDay(
        canvas: Canvas,
        timetable: Timetable,
        day: Int,
        gridLeft: Float,
        gridTop: Float,
        dayWidth: Float,
    ) {
        val active = timetable.courses.filter {
            it.weekday == day && it.periodStart >= 1 && it.periodEnd >= it.periodStart &&
                (it.weeks.isEmpty() || currentWeek in it.weeks)
        }
        if (active.isEmpty()) return
        val sorted = active.sortedWith(
            compareBy<Course> { it.periodStart }.thenBy { it.periodEnd }.thenBy { it.name }
        )
        val laneEnds = mutableListOf<Int>()
        val assigned = mutableListOf<Pair<Course, Int>>()
        for (course in sorted) {
            var lane = laneEnds.indexOfFirst { it < course.periodStart }
            if (lane == -1) {
                lane = laneEnds.size
                laneEnds.add(course.periodEnd)
            } else {
                laneEnds[lane] = course.periodEnd
            }
            assigned.add(course to lane)
        }
        val lanes = laneEnds.size.coerceAtLeast(1)
        val outerPad = dp(1.6f)
        val laneWidth = (dayWidth - outerPad * 2) / lanes
        val dayLeft = gridLeft + (day - 1) * dayWidth + outerPad
        for ((course, lane) in assigned) {
            val left = dayLeft + lane * laneWidth + dp(0.6f)
            val right = dayLeft + (lane + 1) * laneWidth - dp(0.6f)
            val top = gridTop + (course.periodStart - 1) * rowHeight + dp(1.3f)
            val bottom = gridTop + course.periodEnd * rowHeight - dp(1.3f)
            if (right <= left || bottom <= top) continue
            val rect = RectF(left, top, right, bottom)
            val index = ((course.colorIndex % palette.size) + palette.size) % palette.size
            fillPaint.color = palette[index]
            // 仅用柔和色块区分课程，不画描边、外框或阴影。
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, fillPaint)
            drawCourseText(canvas, rect, course)
            drawnCourses.add(DrawnCourse(course, rect))
        }
    }

    private fun drawCourseText(canvas: Canvas, rect: RectF, course: Course) {
        val compact = rect.width() < dp(40f)
        courseNamePaint.textSize = if (compact) sp(9.2f) else sp(9.8f)
        courseInfoPaint.textSize = if (compact) sp(7.4f) else sp(7.8f)
        val pad = dp(if (compact) 2.2f else 2.5f)
        val x = rect.left + pad
        val maxWidth = rect.width() - pad * 2
        if (maxWidth <= dp(4f)) return
        val bottomLimit = rect.bottom - pad
        var top = rect.top + pad

        // 课程名按列宽逐字换行，尽量保留完整名称。
        val nameMetrics = courseNamePaint.fontMetrics
        val nameLineHeight = nameMetrics.descent - nameMetrics.ascent + dp(1.2f)
        var remaining = course.name.trim()
        while (remaining.isNotEmpty() && top + nameLineHeight <= bottomLimit + dp(0.5f)) {
            val count = courseNamePaint.breakText(remaining, true, maxWidth, null)
            if (count <= 0) break
            val piece = remaining.substring(0, count)
            val baseline = top - nameMetrics.ascent
            canvas.drawText(piece, x, baseline, courseNamePaint)
            remaining = remaining.substring(count).trimStart()
            top += nameLineHeight
        }

        // 剩余空间依次放地点、教师。窄列里换行显示而不是只留一截省略号。
        val infoMetrics = courseInfoPaint.fontMetrics
        val infoLineHeight = infoMetrics.descent - infoMetrics.ascent + dp(1.1f)
        val infoTexts = listOf(course.place.trim(), course.teacher.trim()).filter { it.isNotBlank() }
        for (text in infoTexts) {
            var infoRemaining = text.replace('\n', ' ').trim()
            // 地点最多两行，教师最多一行；空间不够时最后一行才省略。
            var allowedLines = if (text == infoTexts.first()) 2 else 1
            while (infoRemaining.isNotEmpty() && allowedLines > 0 &&
                top + infoLineHeight <= bottomLimit + dp(0.5f)
            ) {
                var count = infoBreakCount(infoRemaining, maxWidth)
                if (count <= 0) break
                var piece = infoRemaining.substring(0, count)
                infoRemaining = infoRemaining.substring(count).trimStart()
                // 这是最后一行（或已没有下一行空间）但仍有剩余时，带省略号收尾。
                if (infoRemaining.isNotEmpty() &&
                    (allowedLines == 1 || top + infoLineHeight * 2 > bottomLimit + dp(0.5f))
                ) {
                    piece = ellipsize(courseInfoPaint, piece + infoRemaining, maxWidth)
                    infoRemaining = ""
                }
                if (piece.isNotEmpty()) {
                    canvas.drawText(piece, x, top - infoMetrics.ascent, courseInfoPaint)
                }
                top += infoLineHeight
                allowedLines--
            }
            // 当前地点都放不下时不再往后面的教师挤。
            if (infoRemaining.isNotEmpty()) break
        }
    }

    /**
     * 窄列里地点通常由「中文楼名 + 字母数字教室号」组成。
     * 优先在楼名和教室号之间换行，避免把 A203 拆成 "A20" / "3"。
     */
    private fun infoBreakCount(text: String, maxWidth: Float): Int {
        val count = courseInfoPaint.breakText(text, true, maxWidth, null)
        if (count <= 0 || count >= text.length) return count
        if (!text[count - 1].isAsciiAlphanumeric() || !text[count].isAsciiAlphanumeric()) {
            return count
        }
        var runStart = count
        while (runStart > 0 && text[runStart - 1].isAsciiAlphanumeric()) runStart--
        return if (runStart > 0) runStart else count
    }

    private fun Char.isAsciiAlphanumeric(): Boolean =
        this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9'

    private fun ellipsize(paint: Paint, text: String, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 0 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) {
            end--
        }
        return if (end <= 0) "" else text.substring(0, end).trimEnd() + ellipsis
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                return true
            }

            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (dx * dx + dy * dy <= touchSlop * touchSlop) {
                    val hit = drawnCourses.lastOrNull { it.rect.contains(event.x, event.y) }
                    if (hit != null) {
                        performClick()
                        onCourseClick?.invoke(hit.course)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
