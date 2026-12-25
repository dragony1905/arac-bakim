package com.dragony.aracbakim.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.dragony.aracbakim.R
import kotlin.math.min

/**
 * A small countdown ring: thin track, gradient arc for how much of the wait has passed, the
 * number of days in the middle and a small unit under it. Size follows the layout (~100dp).
 */
class AracDaysRing @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val stroke = context.aracDpf(9f)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        color = context.aracColor(R.attr.arac_trackFill, 0x14000000)
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
    }
    private val numberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = context.aracFont(R.font.inter_bold)
        color = context.aracColor(R.attr.arac_textPrimary, Color.BLACK)
        fontFeatureSettings = "tnum"
    }
    private val unitPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = context.aracFont(R.font.inter_medium)
        color = context.aracColor(R.attr.arac_textMuted, Color.GRAY)
        textSize = context.aracSpf(12f)
    }
    private val rect = RectF()
    private var colorA = context.aracColor(R.attr.arac_accent, Color.BLUE)
    private var colorB = context.aracColor(R.attr.arac_accent2, colorA)
    private var target = 0f
    private var shown = 0f
    private var animator: ValueAnimator? = null

    var number: String = ""
        set(v) { field = v; invalidate() }
    var unit: String = ""
        set(v) { field = v; invalidate() }

    fun setColors(a: Int, b: Int) {
        colorA = a
        colorB = b
        buildShader()
        invalidate()
    }

    /** 0..1, animated from the current value. */
    fun setProgress(p: Float, animate: Boolean = true) {
        target = p.coerceIn(0f, 1f)
        animator?.cancel()
        if (!animate || !isAttachedToWindow) {
            shown = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(shown, target).apply {
            duration = 900L
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val s = min(w, h).toFloat()
        val half = stroke / 2f + context.aracDpf(1f)
        val l = (w - s) / 2f
        val t = (h - s) / 2f
        rect.set(l + half, t + half, l + s - half, t + s - half)
        numberPaint.textSize = s * 0.30f
        buildShader()
    }

    private fun buildShader() {
        if (rect.isEmpty) return
        val sg = SweepGradient(rect.centerX(), rect.centerY(), intArrayOf(colorA, colorB, colorA), floatArrayOf(0f, 0.6f, 1f))
        val m = Matrix()
        m.setRotate(-90f, rect.centerX(), rect.centerY())
        sg.setLocalMatrix(m)
        arc.shader = sg
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawArc(rect, 0f, 360f, false, track)
        val sweep = (shown * 360f).coerceAtLeast(if (shown > 0f) 4f else 0f)
        if (sweep > 0f) canvas.drawArc(rect, -90f, sweep, false, arc)
        val cx = rect.centerX()
        val cy = rect.centerY()
        val hasUnit = unit.isNotEmpty()
        val numY = if (hasUnit) cy + numberPaint.textSize * 0.22f else cy + numberPaint.textSize * 0.36f
        canvas.drawText(number, cx, numY, numberPaint)
        if (hasUnit) canvas.drawText(unit, cx, numY + unitPaint.textSize * 1.45f, unitPaint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
