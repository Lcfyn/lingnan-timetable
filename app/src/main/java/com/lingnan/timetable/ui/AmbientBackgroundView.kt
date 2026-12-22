package com.lingnan.timetable.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 全屏柔和渐变背景：颜色缓慢流动，轻微运动，不包含任何可交互内容。
 * 画在所有业务视图后面，使用单个脉冲动画器，不分配布局。
 */
class AmbientBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobPaints = Array(4) { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(42, 26, 146, 151)
    }
    private var phase = 0f
    private var radius = 0f

    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 18_000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        basePaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(
                Color.rgb(232, 250, 244),
                Color.rgb(244, 252, 250),
                Color.rgb(232, 242, 255)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        radius = max(w, h) * 0.56f
        blobPaints[0].shader = blob(Color.argb(144, 130, 233, 212))
        blobPaints[1].shader = blob(Color.argb(108, 165, 200, 255))
        blobPaints[2].shader = blob(Color.argb(98, 255, 220, 157))
        blobPaints[3].shader = blob(Color.argb(74, 255, 190, 218))
    }

    private fun blob(color: Int): RadialGradient = RadialGradient(
        0f, 0f, radius,
        intArrayOf(color, Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))),
        floatArrayOf(0f, 1f),
        Shader.TileMode.CLAMP
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawRect(0f, 0f, w, h, basePaint)

        drawBlob(
            canvas, 0,
            w * 1.04f + sin(phase) * w * 0.09f,
            h * 0.02f + cos(phase * 0.8f) * h * 0.035f,
            w * 0.66f
        )
        drawBlob(
            canvas, 1,
            -w * 0.05f + cos(phase * 0.9f) * w * 0.06f,
            h * 0.36f + sin(phase * 0.7f) * h * 0.055f,
            w * 0.62f
        )
        drawBlob(
            canvas, 2,
            w * 0.74f + cos(phase * 0.8f + 1.4f) * w * 0.09f,
            h * 0.96f + sin(phase * 0.9f) * h * 0.035f,
            w * 0.7f
        )
        drawBlob(
            canvas, 3,
            w * 0.08f + sin(phase * 0.6f + 2f) * w * 0.07f,
            h * 0.78f + cos(phase * 0.7f) * h * 0.045f,
            w * 0.5f
        )

        // 少量漂移的微粒，给静态页面一点呼吸感。
        for (i in 0 until 16) {
            val x = ((i * 37 + 11) % 101) / 100f * w +
                sin(phase + i * 0.7f) * context.dp(4f + (i % 3))
            val y = ((i * 53 + 7) % 97) / 97f * h +
                cos(phase * 0.8f + i) * context.dp(5f + (i % 2))
            canvas.drawCircle(x, y, context.dp(1.1f + (i % 4) * 0.45f), dotPaint)
        }
    }

    private fun drawBlob(canvas: Canvas, index: Int, x: Float, y: Float, scale: Float) {
        canvas.save()
        canvas.translate(x, y)
        val factor = scale / (radius.takeIf { it > 0f } ?: 1f)
        canvas.scale(factor, factor)
        canvas.drawCircle(0f, 0f, radius, blobPaints[index])
        canvas.restore()
    }

    private fun updateAnimation() {
        val shouldRun = isAttachedToWindow &&
            visibility == VISIBLE &&
            windowVisibility == VISIBLE &&
            ValueAnimator.areAnimatorsEnabled()
        if (shouldRun) {
            if (animator.isPaused) animator.resume()
            else if (!animator.isStarted) animator.start()
        } else if (animator.isStarted && !animator.isPaused) {
            animator.pause()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimation()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        phase = 0f
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) updateAnimation()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAttachedToWindow) updateAnimation()
    }
}
