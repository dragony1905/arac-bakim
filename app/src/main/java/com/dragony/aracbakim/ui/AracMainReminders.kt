package com.dragony.aracbakim.ui

import android.app.Activity
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracItemType
import com.dragony.aracbakim.data.AracLevel
import com.dragony.aracbakim.data.AracStatus
import com.dragony.aracbakim.data.AracVehicle

/** The "Reminders" tab: cards grouped by urgency, and an "Add reminder" pill. */
internal object AracMainReminders {

    fun render(a: Activity, parent: LinearLayout, v: AracVehicle, statuses: List<AracStatus>) {
        if (statuses.isEmpty()) {
            parent.addView(
                AracMainParts.emptyCard(
                    a, parent, "🛠️",
                    a.getString(R.string.arac_main_rem_empty_title),
                    a.getString(R.string.arac_main_rem_empty_text),
                    a.getString(R.string.arac_main_add_item), R.id.arac_main_add_item,
                ) { pickType(a, v) }
            )
            return
        }
        var last: AracLevel? = null
        for (s in statuses) {
            if (s.level != last) {
                parent.addView(AracMainParts.sectionHeader(a, a.getString(sectionTitle(s.level)), if (last == null) 18 else 24))
                last = s.level
            }
            parent.addView(card(a, parent, v, s))
        }
        parent.addView(
            AracMainParts.glassPill(a, "+  " + a.getString(R.string.arac_main_add_item), R.id.arac_main_add_item) {
                pickType(a, v)
            }
        )
    }

    private fun sectionTitle(level: AracLevel): Int = when (level) {
        AracLevel.OVERDUE -> R.string.arac_main_sec_overdue
        AracLevel.SOON -> R.string.arac_main_sec_soon
        AracLevel.OK -> R.string.arac_main_sec_planned
        AracLevel.DONE -> R.string.arac_main_sec_done
    }

    /** Lets the user pick a reminder type, then opens the reminder editor for it. */
    fun pickType(a: Activity, v: AracVehicle) {
        val types = AracItemType.entries.toList()
        val options = types.map { t ->
            AracOption(t.emoji, AracText.itemTypeName(a, t), AracMainParts.intervalText(a, t.months, t.km))
        }
        AracDialogs.choice(a, a.getString(R.string.arac_main_add_item_title), options) { i ->
            val t = types.getOrNull(i) ?: return@choice
            a.startActivity(ItemEditActivity.intent(a, v.id, null, t))
        }
    }

    private fun card(a: Activity, parent: LinearLayout, v: AracVehicle, s: AracStatus): View {
        val view = LayoutInflater.from(a).inflate(R.layout.arac_main_item_reminder, parent, false)
        val accent = a.aracColor(R.attr.arac_accent, Color.BLUE)
        val lc = AracText.levelColor(s.level, accent)
        val item = s.item
        view.background = if (s.level == AracLevel.OVERDUE) AracMainParts.ringedCard(a, lc, 22f) else AracGlass.card(a, 22f)
        view.findViewById<View>(R.id.arac_main_item_tile).background = AracGlass.iconTile(a, item.type.color, 14f)
        view.findViewById<TextView>(R.id.arac_main_item_emoji).text = item.type.emoji

        val title = AracText.itemTitle(a, item)
        view.findViewById<TextView>(R.id.arac_main_item_title).text = title

        var due = AracText.dueLine(a, s)
        val est = s.estDate
        if (s.level != AracLevel.DONE && s.dueDate == null && est != null) {
            due += " · " + a.getString(R.string.arac_main_est, AracText.date(a, est))
        }
        view.findViewById<TextView>(R.id.arac_main_item_due).text = due
        val interval = AracMainParts.intervalText(a, item.intervalMonths, item.intervalKm)
            ?: a.getString(R.string.arac_main_once)
        view.findViewById<TextView>(R.id.arac_main_item_interval).text = interval

        val (num, unit) = AracText.countdown(a, s)
        view.findViewById<TextView>(R.id.arac_main_item_count).apply {
            text = num
            setTextColor(lc)
            textSize = if (num.length > 6) 17f else 21f
        }
        view.findViewById<TextView>(R.id.arac_main_item_unit).text = unit

        val bar = view.findViewById<AracLineBar>(R.id.arac_main_item_bar)
        if (s.level == AracLevel.DONE) {
            bar.visibility = View.GONE
            view.alpha = 0.72f
        } else {
            bar.color = lc
            bar.setProgress(s.progress, true)
        }

        view.contentDescription = listOf(title, "$num $unit".trim(), due, interval).filter { it.isNotBlank() }.joinToString(", ")
        view.aracPressSpring(0.97f)
        view.setOnClickListener { a.startActivity(ItemEditActivity.intent(a, v.id, item.id)) }
        return view
    }
}
