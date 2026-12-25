package com.dragony.aracbakim.ui

import android.content.Context
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracExpense
import com.dragony.aracbakim.data.AracFuel
import com.dragony.aracbakim.data.AracItem
import com.dragony.aracbakim.data.AracItemType
import com.dragony.aracbakim.data.AracLevel
import com.dragony.aracbakim.data.AracPrefs
import com.dragony.aracbakim.data.AracRecord
import com.dragony.aracbakim.data.AracRecordKind
import com.dragony.aracbakim.data.AracStatus
import com.dragony.aracbakim.data.AracVehicle
import com.dragony.aracbakim.data.AracVehicleType
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** Words and numbers in the app's language: "124.580 km", "1.250 ₺", "in 12 days", "12 Mar 2027". */
object AracText {

    fun locale(ctx: Context): Locale = ctx.resources.configuration.locales[0] ?: Locale.getDefault()

    /* ---------------- Names ---------------- */

    fun itemTypeName(ctx: Context, t: AracItemType): String = ctx.getString(
        when (t) {
            AracItemType.OIL -> R.string.arac_type_oil
            AracItemType.SERVICE -> R.string.arac_type_service
            AracItemType.INSPECTION -> R.string.arac_type_inspection
            AracItemType.TRAFFIC_INSURANCE -> R.string.arac_type_traffic
            AracItemType.KASKO -> R.string.arac_type_kasko
            AracItemType.MTV -> R.string.arac_type_mtv
            AracItemType.TIRES -> R.string.arac_type_tires
            AracItemType.BRAKES -> R.string.arac_type_brakes
            AracItemType.TIMING_BELT -> R.string.arac_type_belt
            AracItemType.FILTERS -> R.string.arac_type_filters
            AracItemType.BATTERY -> R.string.arac_type_battery
            AracItemType.CUSTOM -> R.string.arac_type_custom
        }
    )

    /** The reminder's own name, or its type's name. */
    fun itemTitle(ctx: Context, i: AracItem): String = i.title.trim().ifEmpty { itemTypeName(ctx, i.type) }

    fun fuelName(ctx: Context, f: AracFuel): String = ctx.getString(
        when (f) {
            AracFuel.GASOLINE -> R.string.arac_fuel_gasoline
            AracFuel.DIESEL -> R.string.arac_fuel_diesel
            AracFuel.LPG -> R.string.arac_fuel_lpg
            AracFuel.HYBRID -> R.string.arac_fuel_hybrid
            AracFuel.ELECTRIC -> R.string.arac_fuel_electric
        }
    )

    fun vehicleTypeName(ctx: Context, t: AracVehicleType): String = ctx.getString(
        when (t) {
            AracVehicleType.CAR -> R.string.arac_vtype_car
            AracVehicleType.SUV -> R.string.arac_vtype_suv
            AracVehicleType.MOTO -> R.string.arac_vtype_moto
            AracVehicleType.VAN -> R.string.arac_vtype_van
            AracVehicleType.TRUCK -> R.string.arac_vtype_truck
            AracVehicleType.OTHER -> R.string.arac_vtype_other
        }
    )

    fun expenseName(ctx: Context, e: AracExpense): String = ctx.getString(
        when (e) {
            AracExpense.REPAIR -> R.string.arac_exp_repair
            AracExpense.PARTS -> R.string.arac_exp_parts
            AracExpense.WASH -> R.string.arac_exp_wash
            AracExpense.PARKING -> R.string.arac_exp_parking
            AracExpense.TOLL -> R.string.arac_exp_toll
            AracExpense.FINE -> R.string.arac_exp_fine
            AracExpense.TAX -> R.string.arac_exp_tax
            AracExpense.INSURANCE -> R.string.arac_exp_insurance
            AracExpense.OTHER -> R.string.arac_exp_other
        }
    )

    fun recordKindName(ctx: Context, k: AracRecordKind): String = ctx.getString(
        when (k) {
            AracRecordKind.SERVICE -> R.string.arac_kind_service
            AracRecordKind.FUEL -> R.string.arac_kind_fuel
            AracRecordKind.EXPENSE -> R.string.arac_kind_expense
        }
    )

    /** A record's title: its own, or the job's / category's name ("Fuel" for fill-ups). */
    fun recordTitle(ctx: Context, r: AracRecord): String {
        r.title.trim().takeIf { it.isNotEmpty() }?.let { return it }
        return when (r.kind) {
            AracRecordKind.SERVICE -> itemTypeName(ctx, AracItemType.of(r.category))
            AracRecordKind.FUEL -> ctx.getString(R.string.arac_kind_fuel)
            AracRecordKind.EXPENSE -> expenseName(ctx, AracExpense.of(r.category))
        }
    }

    fun recordEmoji(r: AracRecord): String = when (r.kind) {
        AracRecordKind.SERVICE -> AracItemType.of(r.category).emoji
        AracRecordKind.FUEL -> AracRecordKind.FUEL.emoji
        AracRecordKind.EXPENSE -> AracExpense.of(r.category).emoji
    }

    fun recordColor(r: AracRecord): Int = when (r.kind) {
        AracRecordKind.SERVICE -> AracItemType.of(r.category).color
        AracRecordKind.FUEL -> 0xFFF97316.toInt()
        AracRecordKind.EXPENSE -> AracExpense.of(r.category).color
    }

    /** "34 ABC 123 · Corolla · 2019 · Gasoline" line under a vehicle's name. */
    fun vehicleLine(ctx: Context, v: AracVehicle): String = listOfNotNull(
        v.plate.trim().takeIf { it.isNotEmpty() },
        v.model.trim().takeIf { it.isNotEmpty() },
        v.year.takeIf { it > 0 }?.toString(),
        fuelName(ctx, v.fuel),
    ).joinToString(" · ")

    /* ---------------- Numbers ---------------- */

    /** "124.580" (tr) / "124,580" (en). */
    fun number(ctx: Context, n: Int): String = NumberFormat.getIntegerInstance(locale(ctx)).format(n)

    /** "124.580 km". */
    fun km(ctx: Context, n: Int): String = ctx.getString(R.string.arac_km_value, number(ctx, n))

    /** "1.250 ₺", "1.250,50 ₺" (cents only when there are any). */
    fun money(ctx: Context, v: Double): String {
        val whole = abs(v - Math.round(v)) < 0.005
        val nf = NumberFormat.getNumberInstance(locale(ctx)).apply {
            minimumFractionDigits = if (whole) 0 else 2
            maximumFractionDigits = if (whole) 0 else 2
        }
        return nf.format(v) + " " + AracPrefs.currency(ctx)
    }

    /** "42,5" with at most [digits] decimals. */
    fun decimal(ctx: Context, v: Double, digits: Int = 1): String =
        NumberFormat.getNumberInstance(locale(ctx)).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = digits
        }.format(v)

    /** "42,5 L". */
    fun liters(ctx: Context, v: Double): String = ctx.getString(R.string.arac_liters_value, decimal(ctx, v, 2))

    /** "6,8 L/100 km". */
    fun per100(ctx: Context, v: Double): String = ctx.getString(R.string.arac_per100_value, decimal(ctx, v, 1))

    /**
     * Reads a number the user typed: "1.250", "1250,5", "1 250", "42.5" in either language.
     * Returns null for an empty or unreadable text.
     */
    fun parseNumber(text: String?): Double? {
        var s = text?.trim()?.replace(" ", "")?.replace("\u00A0", "") ?: return null
        s = s.filter { it.isDigit() || it == ',' || it == '.' || it == '-' }
        if (s.isEmpty()) return null
        val lastComma = s.lastIndexOf(',')
        val lastDot = s.lastIndexOf('.')
        s = when {
            lastComma >= 0 && lastDot >= 0 ->
                if (lastComma > lastDot) s.replace(".", "").replace(',', '.') else s.replace(",", "")
            lastComma >= 0 ->
                if (s.count { it == ',' } == 1 && s.length - lastComma - 1 != 3) s.replace(',', '.') else s.replace(",", "")
            lastDot >= 0 ->
                if (s.count { it == '.' } == 1 && s.length - lastDot - 1 != 3) s else s.replace(".", "")
            else -> s
        }
        return s.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
    }

    /** Whole number the user typed ("124.580" -> 124580), or null. */
    fun parseInt(text: String?): Int? {
        val digits = text?.filter { it.isDigit() } ?: return null
        if (digits.isEmpty() || digits.length > 9) return null
        return digits.toIntOrNull()
    }

    /* ---------------- Dates ---------------- */

    /** "12 Mar 2027". */
    fun date(ctx: Context, d: LocalDate): String =
        d.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale(ctx)))

    /** "12 March" for this year, "12 March 2027" otherwise. */
    fun dateLong(ctx: Context, d: LocalDate): String {
        val p = if (d.year == LocalDate.now().year) "d MMMM" else "d MMMM yyyy"
        return d.format(DateTimeFormatter.ofPattern(p, locale(ctx)))
    }

    fun monthName(ctx: Context, month: Int, short: Boolean = true): String =
        java.time.Month.of(month).getDisplayName(
            if (short) TextStyle.SHORT_STANDALONE else TextStyle.FULL_STANDALONE, locale(ctx),
        ).replaceFirstChar { it.titlecase(locale(ctx)) }

    /** "Today", "Tomorrow", "In 3 days", "1 day late", "3 days late". */
    fun relative(ctx: Context, days: Long): String = when {
        days == 0L -> ctx.getString(R.string.arac_today)
        days == 1L -> ctx.getString(R.string.arac_tomorrow)
        days > 1 -> ctx.resources.getQuantityString(R.plurals.arac_in_days, days.toInt().coerceAtMost(99999), days.toInt())
        else -> ctx.resources.getQuantityString(R.plurals.arac_days_late, (-days).toInt().coerceAtMost(99999), (-days).toInt())
    }

    /** "every 6 months" / "every 2 years". */
    fun everyMonths(ctx: Context, months: Int): String =
        if (months % 12 == 0) ctx.resources.getQuantityString(R.plurals.arac_every_years, months / 12, months / 12)
        else ctx.resources.getQuantityString(R.plurals.arac_every_months, months, months)

    /** "every 10.000 km". */
    fun everyKm(ctx: Context, km: Int): String = ctx.getString(R.string.arac_every_km, number(ctx, km))

    /* ---------------- Reminder status ---------------- */

    /**
     * Big value + small unit for a reminder's countdown: ("48", "days"), ("1.200", "km left"),
     * ("3", "days late"), ("✓", "done"). Whichever of date and km comes first wins.
     */
    fun countdown(ctx: Context, s: AracStatus): Pair<String, String> {
        if (s.level == AracLevel.DONE) return "✓" to ctx.getString(R.string.arac_status_done)
        val d = s.daysLeft
        val k = s.kmLeft
        val est = s.estDate
        val kmFirst = k != null && (d == null || k < 0 || (est != null && est.isBefore(LocalDate.now().plusDays(d))))
        return if (kmFirst && k != null) {
            if (k < 0) number(ctx, -k) to ctx.getString(R.string.arac_km_over)
            else number(ctx, k) to ctx.getString(R.string.arac_km_left)
        } else if (d != null) {
            when {
                d < 0 -> (-d).toString() to ctx.resources.getQuantityString(R.plurals.arac_days_late_unit, (-d).toInt().coerceAtMost(99999))
                d == 0L -> "!" to ctx.getString(R.string.arac_today)
                else -> d.toString() to ctx.resources.getQuantityString(R.plurals.arac_days_unit, d.toInt().coerceAtMost(99999))
            }
        } else "–" to ""
    }

    /** One line about when a reminder is due: "12 Mar 2027 · at 130.000 km". */
    fun dueLine(ctx: Context, s: AracStatus): String {
        if (s.level == AracLevel.DONE) {
            val last = s.item.lastDate
            return if (last != null) ctx.getString(R.string.arac_done_on, date(ctx, last)) else ctx.getString(R.string.arac_no_due)
        }
        val parts = mutableListOf<String>()
        s.dueDate?.let { parts += date(ctx, it) }
        if (s.dueKm > 0) parts += ctx.getString(R.string.arac_at_km, number(ctx, s.dueKm))
        return parts.joinToString(" · ").ifEmpty { ctx.getString(R.string.arac_no_due) }
    }

    /** Color for a level: red overdue, amber soon, green done, the accent otherwise. */
    fun levelColor(level: AracLevel, accent: Int): Int = when (level) {
        AracLevel.OVERDUE -> 0xFFEF4444.toInt()
        AracLevel.SOON -> 0xFFF59E0B.toInt()
        AracLevel.DONE -> 0xFF10B981.toInt()
        AracLevel.OK -> accent
    }
}
