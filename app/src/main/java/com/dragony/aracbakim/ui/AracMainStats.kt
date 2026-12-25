package com.dragony.aracbakim.ui

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracCalc
import com.dragony.aracbakim.data.AracFuelStats
import com.dragony.aracbakim.data.AracRecord
import com.dragony.aracbakim.data.AracStore
import com.dragony.aracbakim.data.AracVehicle
import java.time.LocalDate

/** The "Statistics" tab: four small tiles, the last 12 months, where the money went, fuel. */
internal object AracMainStats {

    fun render(a: Activity, parent: LinearLayout, v: AracVehicle, onAdd: () -> Unit) {
        val recs = AracStore.recordsOf(a, v.id)
        if (recs.isEmpty()) {
            parent.addView(
                AracMainParts.emptyCard(
                    a, parent, "📊",
                    a.getString(R.string.arac_main_stat_empty_title),
                    a.getString(R.string.arac_main_stat_empty_text),
                    a.getString(R.string.arac_main_add_record), R.id.arac_main_add_record,
                ) { onAdd() }
            )
            return
        }
        val today = LocalDate.now()
        val month = AracCalc.costs(recs, today.withDayOfMonth(1), null)
        val year = AracCalc.costs(recs, today.withDayOfYear(1), null)
        val fuel = AracCalc.fuel(recs)
        val perKm = AracCalc.costPerKm(recs)

        val row1 = tileRow(a, 18)
        tile(a, row1, a.getString(R.string.arac_main_stat_month), AracText.money(a, month.total), countText(a, month.count), true, 0)
        tile(a, row1, a.getString(R.string.arac_main_stat_year), AracText.money(a, year.total), countText(a, year.count), true, 10)
        parent.addView(row1)

        val row2 = tileRow(a, 10)
        tile(
            a, row2, a.getString(R.string.arac_main_stat_consumption),
            fuel.avgPer100?.let { AracText.per100(a, it) } ?: "–",
            fuel.lastPer100?.let { a.getString(R.string.arac_main_stat_last, AracText.per100(a, it)) }
                ?: a.getString(R.string.arac_main_stat_need_fills),
            true, 0,
        )
        tile(
            a, row2, a.getString(R.string.arac_main_stat_per_km),
            perKm?.let { AracText.money(a, it) } ?: "–",
            a.getString(if (perKm != null) R.string.arac_main_stat_per_km_sub else R.string.arac_main_stat_need_km),
            true, 10,
        )
        parent.addView(row2)

        parent.addView(monthlyCard(a, recs, today))
        breakdownCard(a, recs)?.let { parent.addView(it) }
        if (fuel.fillUps > 0) parent.addView(fuelCard(a, fuel))
    }

    private fun countText(a: Activity, n: Int): String =
        a.resources.getQuantityString(R.plurals.arac_main_records, n, n)

    private fun tileRow(a: Activity, topDp: Int): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = AracMainParts.matchWrap(a, topDp)
    }

    private fun tile(
        a: Activity, row: LinearLayout, label: String, value: String, sub: String,
        glass: Boolean, startDp: Int,
    ): View {
        val t = LayoutInflater.from(a).inflate(R.layout.arac_main_item_stat, row, false)
        if (glass) {
            t.background = AracGlass.card(a, 22f)
        } else {
            t.setPadding(0, a.aracDp(4), a.aracDp(6), 0)
            t.minimumHeight = 0
        }
        t.findViewById<TextView>(R.id.arac_main_stat_label).apply {
            text = label
            if (!glass) {
                maxLines = 2
                ellipsize = null
            }
        }
        t.findViewById<TextView>(R.id.arac_main_stat_value).apply {
            text = value
            if (!glass) {
                maxLines = 2
                ellipsize = null
            }
            textSize = when {
                !glass -> if (value.length > 7) 14f else 17f
                value.length > 11 -> 16f
                value.length > 8 -> 18f
                else -> 20f
            }
        }
        t.findViewById<TextView>(R.id.arac_main_stat_sub).text = sub
        t.contentDescription = "$label: $value, $sub"
        (t.layoutParams as? LinearLayout.LayoutParams)?.marginStart = a.aracDp(startDp)
        row.addView(t)
        return t
    }

    private fun cardShell(a: Activity, title: String, trailing: String?): LinearLayout {
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = AracGlass.card(a, 24f)
            setPadding(a.aracDp(18), a.aracDp(16), a.aracDp(18), a.aracDp(18))
            layoutParams = AracMainParts.matchWrap(a, 14)
        }
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(a).apply {
            setTextAppearance(R.style.Arac_Text_Title)
            setTextColor(a.aracColor(R.attr.arac_textPrimary, Color.BLACK))
            typeface = a.aracFont(R.font.inter_semibold)
            textSize = 16f
            text = title
            maxLines = 1
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (trailing != null) {
            head.addView(TextView(a).apply {
                setTextAppearance(R.style.Arac_Text_Muted)
                setTextColor(a.aracColor(R.attr.arac_textMuted, Color.GRAY))
                textSize = 13f
                text = trailing
                maxLines = 1
            })
        }
        card.addView(head)
        return card
    }

    private fun monthlyCard(a: Activity, recs: List<AracRecord>, today: LocalDate): View {
        val months = AracCalc.monthly(recs, 12, today)
        val total = months.sumOf { it.second }
        val card = cardShell(a, a.getString(R.string.arac_main_stat_12m), AracText.money(a, total))
        val chart = AracBarChart(a)
        chart.formatter = { AracText.money(a, it) }
        chart.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.aracDp(170)).apply {
            topMargin = a.aracDp(14)
        }
        chart.contentDescription = a.getString(R.string.arac_main_stat_12m) + ": " + AracText.money(a, total)
        chart.setData(months.map { AracText.monthName(a, it.first.monthValue, true) }, months.map { it.second }, months.size - 1, true)
        card.addView(chart)
        return card
    }

    private fun breakdownCard(a: Activity, recs: List<AracRecord>): View? {
        val cats = AracCalc.byCategory(recs)
        if (cats.isEmpty()) return null
        val total = cats.sumOf { it.second }
        val card = cardShell(a, a.getString(R.string.arac_main_stat_breakdown), null)
        for ((key, amount) in cats.take(6)) {
            val c = AracMainParts.category(a, key)
            val row = LayoutInflater.from(a).inflate(R.layout.arac_main_item_share, card, false)
            row.findViewById<TextView>(R.id.arac_main_share_emoji).text = c.emoji
            row.findViewById<TextView>(R.id.arac_main_share_name).text = c.name
            val money = AracText.money(a, amount)
            row.findViewById<TextView>(R.id.arac_main_share_amount).text = money
            val share = if (total > 0) (amount / total).toFloat() else 0f
            row.findViewById<AracLineBar>(R.id.arac_main_share_bar).apply {
                color = c.color
                setProgress(share, true)
            }
            row.contentDescription = c.name + ": " + money + ", " + a.getString(R.string.arac_main_percent, Math.round(share * 100f))
            card.addView(row)
        }
        return card
    }

    private fun fuelCard(a: Activity, f: AracFuelStats): View {
        val card = cardShell(a, AracText.recordKindName(a, com.dragony.aracbakim.data.AracRecordKind.FUEL), null)
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = AracMainParts.matchWrap(a, 8)
        }
        tile(a, row, a.getString(R.string.arac_main_stat_liters), AracText.liters(a, f.totalLiters),
            AracText.money(a, f.totalCost), false, 0)
        tile(a, row, a.getString(R.string.arac_main_stat_fills), f.fillUps.toString(),
            a.resources.getQuantityString(R.plurals.arac_main_fills, f.fillUps), false, 0)
        tile(a, row, a.getString(R.string.arac_main_stat_price),
            f.avgPrice?.let { a.getString(R.string.arac_main_per_liter, AracText.money(a, it)) } ?: "–",
            a.getString(R.string.arac_main_stat_price_sub), false, 0)
        card.addView(row)
        return card
    }
}
