package com.dragony.aracbakim.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.dragony.aracbakim.R
import kotlin.math.min

/**
 * Rounded vertical bars with labels under them and a small value bubble above the highlighted
 * bar. The highlighted bar uses the accent gradient, the rest the accent at 35%; empty values
 * show a faint 4dp stub. Tapping a bar moves the highlight. Height defaults to 180dp.
 */
class AracBarChart @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** Text for the value bubble (and the spoken summary). Default: a plain number. */
    var formatter: (Double) -> String = { v -> AracText.decimal(context, v, 1) }
        set(value) {
            field = value
            updateDescription()
            invalidate()
        }

    private var labels: List<String> = emptyList()
    private var values: List<Double> = emptyList()
    private var highlight = -1
    private var progress = 1f
    private var animator: ValueAnimator? = null

    private val accent = context.aracColor(R.attr.arac_accent, 0xFF2563EB.toInt())
    private val accent2 = context.aracColor(R.attr.arac_accent2, accent)
    private val trackColor = context.aracColor(R.attr.arac_trackFill, 0x22000000)
    private val textPrimary = context.aracColor(R.attr.arac_textPrimary, Color.BLACK)
    private val textMuted = context.aracColor(R.attr.arac_textMuted, Color.GRAY)
    private val bubbleTextColor = context.aracColor(android.R.attr.colorBackground, Color.WHITE)

    private val fontMedium = context.aracFont(R.font.inter_medium)
    private val fontSemibold = context.aracFont(R.font.inter_semibold)

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.aracSpf(12f)
        typeface = fontMedium
        textAlign = Paint.Align.CENTER
    }
    private val bubbleTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.aracSpf(12f)
        typeface = fontSemibold
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    private val maxBarW = context.aracDpf(22f)
    private val minBarW = context.aracDpf(3f)
    private val stubH = context.aracDpf(4f)
    private val bubbleH = context.aracDpf(24f)
    private val bubbleGap = context.aracDpf(6f)
    private val bubblePad = context.aracDpf(9f)
    private val labelGap = context.aracDpf(8f)
    private val defaultHeight = context.aracDp(180)

    init {
        isClickable = true
        isFocusable = true
    }

    /** Shows [values] with [labels] under them; [highlight] gets the gradient and the bubble. */
    fun setData(labels: List<String>, values: List<Double>, highlight: Int = values.size - 1, animate: Boolean = true) {
        this.labels = labels.toList()
        this.values = values.map { if (it.isNaN() || it.isInfinite()) 0.0 else it }
        this.highlight = if (highlight in this.values.indices) highlight else -1
        updateDescription()
        animator?.cancel()
        animator = null
        if (animate && this.values.isNotEmpty()) {
            progress = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 600L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            progress = 1f
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val h = resolveSize(maxOf(defaultHeight, suggestedMinimumHeight), heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        progress = 1f
        super.onDetachedFromWindow()
    }

    private fun barCenter(i: Int, left: Float, slot: Float, right: Float): Float =
        if (layoutDirection == LAYOUT_DIRECTION_RTL) right - slot * (i + 0.5f) else left + slot * (i + 0.5f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val n = values.size
        val left = paddingLeft.toFloat()
        val right = (width - paddingRight).toFloat()
        if (n == 0 || right <= left) {
            labelPaint.color = textMuted
            labelPaint.typeface = fontMedium
            val fm = labelPaint.fontMetrics
            canvas.drawText(
                context.getString(R.string.arac_dlg_chart_empty),
                (left + right) / 2f,
                height / 2f - (fm.ascent + fm.descent) / 2f,
                labelPaint,
            )
            return
        }

        val fm = labelPaint.fontMetrics
        val labelH = fm.descent - fm.ascent
        val top = paddingTop + bubbleH + bubbleGap
        val chartBottom = height - paddingBottom - labelH - labelGap
        val chartH = (chartBottom - top).coerceAtLeast(1f)
        val slot = (right - left) / n
        val barW = min(maxBarW, slot * 0.56f).coerceAtLeast(minBarW)
        val maxV = values.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
        val restColor = aracAlpha(accent, 0.35f)

        var highlightTop = chartBottom - stubH
        // Labels that do not fit their slot: show every k-th one, counted back from the last bar.
        var widest = 0f
        for (l in labels) widest = maxOf(widest, labelPaint.measureText(l))
        val labelStep = if (slot <= 0f) 1 else Math.ceil(((widest + context.aracDpf(6f)) / slot).toDouble()).toInt().coerceIn(1, n.coerceAtLeast(1))
        for (i in 0 until n) {
            val cx = barCenter(i, left, slot, right)
            val v = values[i]
            if (v <= 0.0) {
                rect.set(cx - barW / 2f, chartBottom - stubH, cx + barW / 2f, chartBottom)
                barPaint.shader = null
                barPaint.color = trackColor
                canvas.drawRoundRect(rect, stubH / 2f, stubH / 2f, barPaint)
                if (i == highlight) highlightTop = chartBottom - stubH
            } else {
                val full = (v / maxV * chartH).toFloat().coerceAtLeast(stubH)
                val h = full * progress
                if (i == highlight) highlightTop = chartBottom - h
                if (h >= 0.5f) {
                    rect.set(cx - barW / 2f, chartBottom - h, cx + barW / 2f, chartBottom)
                    val r = min(barW / 2f, h / 2f)
                    if (i == highlight) {
                        barPaint.color = Color.WHITE
                        barPaint.shader = LinearGradient(
                            0f, rect.top, 0f, rect.bottom, accent2, accent, Shader.TileMode.CLAMP,
                        )
                    } else {
                        barPaint.shader = null
                        barPaint.color = restColor
                    }
                    canvas.drawRoundRect(rect, r, r, barPaint)
                }
            }

            val raw = labels.getOrNull(i).orEmpty()
            if (raw.isNotEmpty() && ((n - 1 - i) % labelStep == 0)) {
                val on = i == highlight
                labelPaint.color = if (on) textPrimary else textMuted
                labelPaint.typeface = if (on) fontSemibold else fontMedium
                val avail = (slot - context.aracDpf(2f)).coerceAtLeast(1f)
                val text = TextUtils.ellipsize(raw, labelPaint, avail, TextUtils.TruncateAt.END).toString()
                canvas.drawText(text, cx, chartBottom + labelGap - fm.ascent, labelPaint)
            }
        }
        barPaint.shader = null

        // Value bubble above the highlighted bar
        if (highlight in 0 until n) {
            val text = formatter(values[highlight])
            if (text.isNotEmpty()) {
                val cx = barCenter(highlight, left, slot, right)
                val bw = bubbleTextPaint.measureText(text) + bubblePad * 2f
                val half = bw / 2f
                val bx = if (right - left > bw) cx.coerceIn(left + half, right - half) else (left + right) / 2f
                val bottom = highlightTop - bubbleGap
                val alpha = (progress * 255f).toInt().coerceIn(0, 255)
                rect.set(bx - half, bottom - bubbleH, bx + half, bottom)
                bubblePaint.color = textPrimary
                bubblePaint.alpha = alpha
                canvas.drawRoundRect(rect, bubbleH / 2f, bubbleH / 2f, bubblePaint)
                bubbleTextPaint.color = bubbleTextColor
                bubbleTextPaint.alpha = alpha
                val bfm = bubbleTextPaint.fontMetrics
                canvas.drawText(text, bx, rect.centerY() - (bfm.ascent + bfm.descent) / 2f, bubbleTextPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (values.isEmpty() || !isEnabled) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                val left = paddingLeft.toFloat()
                val right = (width - paddingRight).toFloat()
                val slot = (right - left) / values.size
                if (slot > 0f) {
                    val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
                    val offset = if (rtl) right - event.x else event.x - left
                    val i = (offset / slot).toInt().coerceIn(0, values.size - 1)
                    if (i != highlight) {
                        highlight = i
                        updateDescription()
                        invalidate()
                    }
                }
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateDescription() {
        contentDescription = if (values.isEmpty()) {
            context.getString(R.string.arac_dlg_chart_empty)
        } else {
            values.indices.joinToString(", ") { i ->
                val label = labels.getOrNull(i).orEmpty()
                val value = formatter(values[i])
                if (label.isEmpty()) value else "$label: $value"
            }
        }
    }
}
