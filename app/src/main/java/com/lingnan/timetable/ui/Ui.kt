package com.lingnan.timetable.ui

import android.app.Activity
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lingnan.timetable.MainActivity
import com.lingnan.timetable.core.AcademicTerm
import com.lingnan.timetable.core.SessionExpiredException
import com.lingnan.timetable.core.Terms
import java.util.Locale

const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

internal fun Context.dp(value: Float): Float = value * resources.displayMetrics.density

internal fun formatTwoDecimals(value: Double?): String =
    value?.let { String.format(Locale.US, "%.2f", it) } ?: "—"

internal fun formatPlainNumber(value: Double?): String {
    if (value == null) return "—"
    return if (value == value.toLong().toDouble()) value.toLong().toString()
    else String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
}

internal fun weekdayLabel(day: Int): String =
    listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日").getOrElse(day - 1) { "周$day" }

internal fun Fragment.toast(message: String) {
    val ctx = context ?: return
    Toast.makeText(ctx.applicationContext, message, Toast.LENGTH_LONG).show()
}

/** 统一处理业务错误；会话失效时交给 MainActivity 引导重新登录。 */
internal fun Fragment.showError(error: Throwable) {
    if (error is SessionExpiredException) {
        (activity as? MainActivity)?.handleSessionExpired()
    } else {
        toast(error.message?.takeIf { it.isNotBlank() } ?: "操作失败，请稍后重试。")
    }
}

internal fun chooseTerm(context: Context, current: AcademicTerm, onSelected: (AcademicTerm) -> Unit) {
    val options = Terms.options().toMutableList()
    if (options.none { it.year == current.year && it.term == current.term }) options.add(current)
    val labels = options.map { it.label }.toTypedArray()
    val checked = options.indexOfFirst { it.year == current.year && it.term == current.term }.coerceAtLeast(0)
    MaterialAlertDialogBuilder(context)
        .setTitle("选择学期")
        .setSingleChoiceItems(labels, checked) { dialog, which ->
            dialog.dismiss()
            onSelected(options[which])
        }
        .setNegativeButton("取消", null)
        .show()
}

/** 让内容避开状态栏、刘海和手势导航条；主题使用浅色背景，因此把系统图标切成深色。 */
internal fun applyEdgeToEdge(activity: Activity, window: Window, root: View) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    @Suppress("DEPRECATION")
    window.statusBarColor = Color.TRANSPARENT
    @Suppress("DEPRECATION")
    window.navigationBarColor = Color.TRANSPARENT
    WindowInsetsControllerCompat(window, window.decorView).apply {
        isAppearanceLightStatusBars = true
        isAppearanceLightNavigationBars = true
    }
    val initialLeft = root.paddingLeft
    val initialTop = root.paddingTop
    val initialRight = root.paddingRight
    val initialBottom = root.paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        view.setPadding(initialLeft, initialTop + bars.top, initialRight, initialBottom + bars.bottom)
        insets
    }
    ViewCompat.requestApplyInsets(root)
}

/** 轻量入场动效；系统关闭动画时自动退化为静态显示。 */
internal object UiMotion {
    fun rise(view: View, delay: Long = 0L, distanceDp: Float = 14f, duration: Long = 520L) {
        if (!ValueAnimator.areAnimatorsEnabled() || view.visibility != View.VISIBLE) return
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = view.context.dp(distanceDp)
        view.scaleX = 0.985f
        view.scaleY = 0.985f
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(delay)
            .setDuration(duration)
            .setInterpolator(DecelerateInterpolator(1.7f))
            .start()
    }

    fun pop(view: View, delay: Long = 0L) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        rise(view, delay, distanceDp = 18f, duration = 680L)
    }

    /** 按顺序让一个容器里的可见块升起；ScrollView 会使用它的内容容器。 */
    fun stagger(root: View, initialDelay: Long = 60L, step: Long = 55L) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val container = when (root) {
            is ScrollView -> root.getChildAt(0) as? ViewGroup
            is ViewGroup -> root
            else -> null
        } ?: return
        var index = 0
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child.visibility != View.VISIBLE || child is ProgressBar) continue
            if (index >= 24) break
            rise(child, initialDelay + index * step, distanceDp = 12f + (index % 3) * 2f)
            index++
        }
    }
}
