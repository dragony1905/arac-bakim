package com.dragony.aracbakim.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.dragony.aracbakim.R
import kotlin.math.min

/** Thin rounded progress bar: a ?attr/arac_trackFill track with a [color] fill. Height defaults to 6dp. */
class AracLineBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** Fill color (the theme accent by default). */
    var color: Int = context.aracColor(R.attr.arac_accent, 0xFF2563EB.toInt())
        set(value) {
            field = value
            invalidate()
        }

    /** The progress last set (0..1). */
    val progress: Float get() = target

    private val trackColor = context.aracColor(R.attr.arac_trackFill, 0x22000000)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var shown = 0f
    private var target = 0f
    private var animator: ValueAnimator? = null
    private val defaultHeight = context.aracDp(6)

    /** Sets the fill to [p] (0..1), sliding there when [animate]. */
    fun setProgress(p: Float, animate: Boolean = true) {
        val t = if (p.isNaN()) 0f else p.coerceIn(0f, 1f)
        target = t
        animator?.cancel()
        animator = null
        if (animate && shown != t) {
            animator = ValueAnimator.ofFloat(shown, t).apply {
                duration = 600L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    shown = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            shown = t
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val h = resolveSize(maxOf(defaultHeight, suggestedMinimumHeight), heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        shown = target
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = paddingLeft.toFloat()
        val right = (width - paddingRight).toFloat()
        val top = paddingTop.toFloat()
        val bottom = (height - paddingBottom).toFloat()
        val w = right - left
        val h = bottom - top
        if (w <= 0f || h <= 0f) return
        val r = h / 2f

        paint.color = trackColor
        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, r, r, paint)

        val fillW = w * shown.coerceIn(0f, 1f)
        if (fillW <= 0.5f) return
        if (layoutDirection == LAYOUT_DIRECTION_RTL) rect.set(right - fillW, top, right, bottom)
        else rect.set(left, top, left + fillW, bottom)
        val fr = min(r, fillW / 2f)
        paint.color = color
        canvas.drawRoundRect(rect, fr, fr, paint)
    }
}
