package com.dragony.aracbakim.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.core.view.ViewCompat
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracExpense
import com.dragony.aracbakim.data.AracItemType
import com.dragony.aracbakim.data.AracRecordKind

/** Small building blocks shared by the main screen's tabs. */
internal object AracMainParts {

    fun matchWrap(ctx: Context, topDp: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ctx.aracDp(topDp)
        }

    /** Small all-caps muted header above a group of cards. */
    fun sectionHeader(ctx: Context, text: String, topDp: Int = 22): TextView = TextView(ctx).apply {
        setTextAppearance(R.style.Arac_Text_Section)
        this.text = text
        isAllCaps = true
        includeFontPadding = false
        setTextColor(ctx.aracColor(R.attr.arac_textMuted, Color.GRAY))
        typeface = ctx.aracFont(R.font.inter_semibold)
        ViewCompat.setAccessibilityHeading(this, true)
        layoutParams = matchWrap(ctx, topDp).apply {
            marginStart = ctx.aracDp(6)
            bottomMargin = ctx.aracDp(2)
        }
    }

    /** A glass card with a thin colored ring on top (overdue cards). */
    fun ringedCard(ctx: Context, @ColorInt color: Int, radiusDp: Float): Drawable {
        val ring = GradientDrawable().apply {
            cornerRadius = ctx.aracDpf(radiusDp)
            setColor(Color.TRANSPARENT)
            setStroke(ctx.aracDp(2), aracAlpha(color, 0.75f))
        }
        return LayerDrawable(arrayOf<Drawable>(AracGlass.card(ctx, radiusDp), ring))
    }

    /** A wide glass pill with a label ("+ Add reminder"). */
    fun glassPill(ctx: Context, label: String, viewId: Int, onClick: () -> Unit): TextView = TextView(ctx).apply {
        id = viewId
        text = label
        gravity = android.view.Gravity.CENTER
        includeFontPadding = false
        textSize = 15f
        maxLines = 1
        typeface = ctx.aracFont(R.font.inter_semibold)
        setTextColor(ctx.aracColor(R.attr.arac_accent, ctx.aracColor(R.attr.arac_textPrimary, Color.BLACK)))
        background = AracGlass.pill(ctx)
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.aracDp(50)).apply {
            topMargin = ctx.aracDp(16)
        }
        aracPressSpring(0.96f)
        setOnClickListener { onClick() }
    }

    /** The empty-state card used inside the tabs. */
    fun emptyCard(
        ctx: Context, parent: ViewGroup, emoji: String, title: String, text: String,
        action: String?, actionId: Int, onAction: (() -> Unit)?,
    ): View {
        val v = LayoutInflater.from(ctx).inflate(R.layout.arac_main_empty, parent, false)
        v.background = AracGlass.card(ctx, 26f)
        v.findViewById<TextView>(R.id.arac_main_empty_emoji).text = emoji
        v.findViewById<TextView>(R.id.arac_main_empty_title).text = title
        v.findViewById<TextView>(R.id.arac_main_empty_text).text = text
        val btn = v.findViewById<TextView>(R.id.arac_main_empty_action)
        if (action == null || onAction == null) {
            btn.visibility = View.GONE
        } else {
            btn.id = actionId
            btn.text = action
            btn.background = AracGlass.accentPill(ctx)
            btn.aracPressSpring()
            btn.setOnClickListener { onAction() }
        }
        return v
    }

    /** First letter upper case in the app's language. */
    fun cap(ctx: Context, s: String): String = s.replaceFirstChar { it.titlecase(AracText.locale(ctx)) }

    /** "Every 10,000 km · every year", or null when neither interval is set. */
    fun intervalText(ctx: Context, months: Int, km: Int): String? {
        val parts = mutableListOf<String>()
        if (km > 0) parts += AracText.everyKm(ctx, km)
        if (months > 0) parts += AracText.everyMonths(ctx, months)
        if (parts.isEmpty()) return null
        return cap(ctx, parts.joinToString(" · "))
    }

    /** Emoji, name and color of a cost category key from AracCalc.byCategory. */
    data class Category(val emoji: String, val name: String, @ColorInt val color: Int)

    fun category(ctx: Context, key: String): Category {
        if (key == "fuel") return Category(AracRecordKind.FUEL.emoji, AracText.recordKindName(ctx, AracRecordKind.FUEL), 0xFFF97316.toInt())
        val kind = key.substringBefore(':')
        val cat = key.substringAfter(':', "")
        return if (kind == AracRecordKind.SERVICE.id) {
            val t = AracItemType.of(cat)
            Category(t.emoji, AracText.itemTypeName(ctx, t), t.color)
        } else {
            val e = AracExpense.of(cat)
            Category(e.emoji, AracText.expenseName(ctx, e), e.color)
        }
    }
}
