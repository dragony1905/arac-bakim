package com.dragony.aracbakim.ui

import android.app.Activity
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracRecord
import com.dragony.aracbakim.data.AracRecordKind
import com.dragony.aracbakim.data.AracStore
import com.dragony.aracbakim.data.AracVehicle
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** The "History" tab: filter chips and the vehicle's records grouped by month. */
internal object AracMainHistory {

    /** 0 = all, 1 = service, 2 = fuel, 3 = expense. */
    private fun kindFor(filter: Int): AracRecordKind? = when (filter) {
        1 -> AracRecordKind.SERVICE
        2 -> AracRecordKind.FUEL
        3 -> AracRecordKind.EXPENSE
        else -> null
    }

    fun render(a: Activity, parent: LinearLayout, v: AracVehicle, filter: Int, onFilter: (Int) -> Unit) {
        val all = AracStore.recordsOf(a, v.id)
        if (all.isEmpty()) {
            parent.addView(
                AracMainParts.emptyCard(
                    a, parent, "🧾",
                    a.getString(R.string.arac_main_hist_empty_title),
                    a.getString(R.string.arac_main_hist_empty_text),
                    a.getString(R.string.arac_main_add_record), R.id.arac_main_add_record,
                ) { pickKind(a, v) }
            )
            return
        }
        parent.addView(filterChips(a, filter, onFilter))

        val kind = kindFor(filter)
        val shown = if (kind == null) all else all.filter { it.kind == kind }
        if (shown.isEmpty()) {
            parent.addView(TextView(a).apply {
                setTextAppearance(R.style.Arac_Text_Muted)
                setTextColor(a.aracColor(R.attr.arac_textMuted, Color.GRAY))
                textSize = 15f
                gravity = android.view.Gravity.CENTER
                text = a.getString(R.string.arac_main_hist_filter_empty)
                layoutParams = AracMainParts.matchWrap(a, 36)
            })
            return
        }

        val dayFmt = DateTimeFormatter.ofPattern("d MMM", AracText.locale(a))
        var first = true
        for ((ym, list) in shown.groupBy { YearMonth.from(it.date) }) {
            val total = list.sumOf { it.cost }
            val head = AracText.monthName(a, ym.monthValue, false) + " " + ym.year +
                if (total > 0) " · " + AracText.money(a, total) else ""
            parent.addView(AracMainParts.sectionHeader(a, head, if (first) 18 else 24))
            first = false
            for (r in list) parent.addView(row(a, parent, v, r, dayFmt))
        }
    }

    private fun filterChips(a: Activity, filter: Int, onFilter: (Int) -> Unit): View {
        val scroll = HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            layoutParams = AracMainParts.matchWrap(a, 18)
        }
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = listOf(
            a.getString(R.string.arac_main_filter_all),
            AracRecordKind.SERVICE.emoji + "  " + a.getString(R.string.arac_main_filter_service),
            AracRecordKind.FUEL.emoji + "  " + a.getString(R.string.arac_main_filter_fuel),
            AracRecordKind.EXPENSE.emoji + "  " + a.getString(R.string.arac_main_filter_expense),
        )
        labels.forEachIndexed { i, label ->
            val chip = AracChips.make(a, label, 36)
            chip.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.aracDp(36)).apply {
                if (i > 0) marginStart = a.aracDp(8)
            }
            AracChips.style(chip, i == filter)
            chip.setOnClickListener { if (i != filter) onFilter(i) }
            row.addView(chip)
        }
        scroll.addView(row)
        return scroll
    }

    private fun row(a: Activity, parent: LinearLayout, v: AracVehicle, r: AracRecord, dayFmt: DateTimeFormatter): View {
        val view = LayoutInflater.from(a).inflate(R.layout.arac_main_item_record, parent, false)
        view.background = AracGlass.card(a, 20f)
        view.findViewById<View>(R.id.arac_main_rec_tile).background = AracGlass.iconTile(a, AracText.recordColor(r), 13f)
        view.findViewById<TextView>(R.id.arac_main_rec_emoji).text = AracText.recordEmoji(r)
        val title = AracText.recordTitle(a, r)
        view.findViewById<TextView>(R.id.arac_main_rec_title).text = title
        val sub = listOfNotNull(
            r.date.format(dayFmt),
            if (r.km > 0) AracText.km(a, r.km) else null,
        ).joinToString(" · ")
        view.findViewById<TextView>(R.id.arac_main_rec_sub).text = sub
        val cost = if (r.cost > 0) AracText.money(a, r.cost) else "–"
        view.findViewById<TextView>(R.id.arac_main_rec_cost).apply {
            text = cost
            if (r.cost <= 0) setTextColor(a.aracColor(R.attr.arac_textMuted, Color.GRAY))
        }
        val extra = if (r.kind == AracRecordKind.FUEL && r.liters > 0) AracText.liters(a, r.liters) else null
        view.findViewById<TextView>(R.id.arac_main_rec_extra).apply {
            if (extra != null) {
                text = extra
                visibility = View.VISIBLE
            }
        }
        view.contentDescription = listOfNotNull(title, sub, if (r.cost > 0) cost else null, extra).joinToString(", ")
        view.aracPressSpring(0.97f)
        view.setOnClickListener { a.startActivity(RecordEditActivity.intent(a, v.id, r.id)) }
        return view
    }

    /** Fuel / service / expense picker, then the record editor. */
    fun pickKind(a: Activity, v: AracVehicle) {
        val kinds = listOf(AracRecordKind.FUEL, AracRecordKind.SERVICE, AracRecordKind.EXPENSE)
        val options = listOf(
            AracOption(AracRecordKind.FUEL.emoji, a.getString(R.string.arac_main_menu_fuel), a.getString(R.string.arac_main_menu_fuel_sub)),
            AracOption(AracRecordKind.SERVICE.emoji, a.getString(R.string.arac_main_menu_service), a.getString(R.string.arac_main_menu_service_sub)),
            AracOption(AracRecordKind.EXPENSE.emoji, a.getString(R.string.arac_main_menu_expense), a.getString(R.string.arac_main_menu_expense_sub)),
        )
        AracDialogs.choice(a, a.getString(R.string.arac_main_add_record), options) { i ->
            val k = kinds.getOrNull(i) ?: return@choice
            a.startActivity(RecordEditActivity.intent(a, v.id, null, k))
        }
    }
}
