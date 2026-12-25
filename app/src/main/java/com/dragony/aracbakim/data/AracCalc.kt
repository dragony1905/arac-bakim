package com.dragony.aracbakim.data

import android.content.Context
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** How urgent a reminder is. */
enum class AracLevel { OVERDUE, SOON, OK, DONE }

/**
 * Where a reminder stands today.
 * [daysLeft] null = not due by date; [kmLeft] null = not due by km (or the odometer is unknown).
 * [estDate] = the day the km limit is expected, from the vehicle's daily km (null when unknown).
 * [progress] 0..1 = how much of the interval has passed (1 = due), for the thin bar on cards.
 */
data class AracStatus(
    val item: AracItem,
    val dueDate: LocalDate?,
    val dueKm: Int,
    val daysLeft: Long?,
    val kmLeft: Int?,
    val estDate: LocalDate?,
    val level: AracLevel,
    val progress: Float,
) {
    /** Days until whichever comes first (date or the km estimate); null when neither is known. */
    val effectiveDays: Long?
        get() {
            val kmDays = estDate?.let { ChronoUnit.DAYS.between(LocalDate.now(), it) }
            return listOfNotNull(daysLeft, kmDays).minOrNull()
        }
}

data class AracFuelStats(
    /** Average litres per 100 km over full-to-full fill-ups (null = not enough fill-ups). */
    val avgPer100: Double?,
    /** The last full-to-full value. */
    val lastPer100: Double?,
    val totalLiters: Double,
    val totalCost: Double,
    /** Average price per litre over fill-ups that had both. */
    val avgPrice: Double?,
    val fillUps: Int,
)

data class AracCostStats(
    val total: Double,
    val service: Double,
    val fuel: Double,
    val expense: Double,
    val count: Int,
)

object AracCalc {

    /* ---------------- Odometer ---------------- */

    /** The vehicle with a new odometer value and a reading in its log (one per day, last 60). */
    fun withKm(v: AracVehicle, km: Int, day: LocalDate = LocalDate.now()): AracVehicle {
        val k = km.coerceAtLeast(0)
        val log = (v.kmLog.filter { it.day != day && !(it.day.isAfter(day) && it.km < k) } + AracKmPoint(day, k))
            .sortedBy { it.day }
            .let { l -> if (l.size > 60) l.takeLast(60) else l }
        val isNewest = log.lastOrNull()?.day == day
        return v.copy(
            km = if (isNewest || k > v.km) k else v.km,
            kmUpdatedAt = System.currentTimeMillis(),
            kmLog = log,
        )
    }

    /**
     * Average km per day from the readings of the last year (and the records' km), or null
     * when there are fewer than 10 days between the first and last reading.
     */
    fun kmPerDay(v: AracVehicle, records: List<AracRecord> = emptyList()): Double? {
        val today = LocalDate.now()
        val from = today.minusDays(365)
        val points = (v.kmLog + records.filter { it.vehicleId == v.id && it.km > 0 }.map { AracKmPoint(it.date, it.km) })
            .filter { !it.day.isBefore(from) && !it.day.isAfter(today) && it.km > 0 }
            .sortedBy { it.day }
        if (points.size < 2) return null
        val first = points.first()
        val last = points.maxByOrNull { it.km } ?: return null
        val days = ChronoUnit.DAYS.between(first.day, last.day)
        if (days < 10) return null
        val diff = last.km - first.km
        if (diff <= 0) return null
        return diff.toDouble() / days
    }

    /** The odometer today: the last value plus the daily average since it was entered. */
    fun estimatedKm(v: AracVehicle, perDay: Double?): Int {
        if (perDay == null || v.kmUpdatedAt <= 0L) return v.km
        val since = java.time.Instant.ofEpochMilli(v.kmUpdatedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val days = ChronoUnit.DAYS.between(since, LocalDate.now()).coerceAtLeast(0)
        return v.km + (perDay * days).roundToInt()
    }

    /** Days since the odometer was entered (null = never). */
    fun daysSinceKm(v: AracVehicle): Long? {
        if (v.kmUpdatedAt <= 0L) return null
        val since = java.time.Instant.ofEpochMilli(v.kmUpdatedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return ChronoUnit.DAYS.between(since, LocalDate.now()).coerceAtLeast(0)
    }

    /* ---------------- Reminders ---------------- */

    fun nextDueDate(i: AracItem): LocalDate? =
        i.dueDate ?: if (i.lastDate != null && i.intervalMonths > 0) i.lastDate.plusMonths(i.intervalMonths.toLong()) else null

    fun nextDueKm(i: AracItem): Int = when {
        i.dueKm > 0 -> i.dueKm
        i.lastKm > 0 && i.intervalKm > 0 -> i.lastKm + i.intervalKm
        else -> 0
    }

    fun status(i: AracItem, v: AracVehicle?, perDay: Double?, today: LocalDate = LocalDate.now()): AracStatus {
        val due = nextDueDate(i)
        val dueKm = nextDueKm(i)
        val daysLeft = due?.let { ChronoUnit.DAYS.between(today, it) }
        val curKm = v?.let { estimatedKm(it, perDay) } ?: 0
        val kmLeft = if (dueKm > 0 && v != null && v.km > 0) dueKm - curKm else null
        val estDate = if (kmLeft != null && perDay != null && perDay > 0.1) {
            today.plusDays((kmLeft / perDay).roundToInt().toLong().coerceIn(-36500, 36500))
        } else null

        val remindDays = (i.remindDays.maxOrNull() ?: 7).coerceAtLeast(7)
        val level = when {
            due == null && dueKm == 0 -> AracLevel.DONE
            (daysLeft != null && daysLeft < 0) || (kmLeft != null && kmLeft < 0) -> AracLevel.OVERDUE
            (daysLeft != null && daysLeft <= remindDays) ||
                (kmLeft != null && kmLeft <= maxOf(i.remindKm, 300)) -> AracLevel.SOON
            else -> AracLevel.OK
        }

        // Progress through the interval: the larger of the date and km fractions.
        val pDate = if (due != null) {
            val start = i.lastDate ?: if (i.intervalMonths > 0) due.minusMonths(i.intervalMonths.toLong()) else null
            if (start != null) {
                val total = ChronoUnit.DAYS.between(start, due).coerceAtLeast(1)
                (ChronoUnit.DAYS.between(start, today).toFloat() / total).coerceIn(0f, 1f)
            } else if (daysLeft != null) (1f - daysLeft / 365f).coerceIn(0f, 1f) else 0f
        } else 0f
        val pKm = if (dueKm > 0 && curKm > 0) {
            val start = if (i.lastKm > 0) i.lastKm else if (i.intervalKm > 0) dueKm - i.intervalKm else 0
            val total = (dueKm - start).coerceAtLeast(1)
            ((curKm - start).toFloat() / total).coerceIn(0f, 1f)
        } else 0f
        val progress = if (level == AracLevel.OVERDUE) 1f else maxOf(pDate, pKm)

        return AracStatus(i, due, dueKm, daysLeft, kmLeft, estDate, level, progress)
    }

    /** All reminders of a vehicle, most urgent first (done ones last). */
    fun statuses(ctx: Context, v: AracVehicle, today: LocalDate = LocalDate.now()): List<AracStatus> {
        val perDay = kmPerDay(v, AracStore.records(ctx))
        return AracStore.itemsOf(ctx, v.id).map { status(it, v, perDay, today) }.sortedWith(urgency)
    }

    val urgency: Comparator<AracStatus> = compareBy<AracStatus> { it.level.ordinal }
        .thenBy { it.effectiveDays ?: Long.MAX_VALUE }
        .thenBy { it.kmLeft ?: Int.MAX_VALUE }
        .thenBy { it.item.createdAt }

    /**
     * The reminder after the job was done on [date] at [km]: last done moves there and the next
     * due date / km is worked out from the intervals. A one-time reminder (no interval) is left
     * with nothing due (level DONE).
     */
    fun afterDone(i: AracItem, date: LocalDate, km: Int): AracItem {
        val nextDate: LocalDate? = when {
            i.intervalMonths <= 0 -> null
            i.fixed && i.dueDate != null -> {
                var d: LocalDate = i.dueDate
                do { d = d.plusMonths(i.intervalMonths.toLong()) } while (!d.isAfter(date))
                d
            }
            else -> date.plusMonths(i.intervalMonths.toLong())
        }
        val nextKm = if (i.intervalKm > 0 && km > 0) km + i.intervalKm else 0
        return i.copy(lastDate = date, lastKm = if (km > 0) km else i.lastKm, dueDate = nextDate, dueKm = nextKm)
    }

    /**
     * Marks [item] done: saves a SERVICE record (with cost and note) and moves the reminder on.
     * Returns the record.
     */
    fun markDone(ctx: Context, item: AracItem, date: LocalDate, km: Int, cost: Double, note: String): AracRecord {
        val r = AracRecord(
            id = AracStore.newId(ctx), vehicleId = item.vehicleId, kind = AracRecordKind.SERVICE,
            date = date, km = km, cost = cost, category = item.type.id, itemId = item.id,
            title = item.title, note = note,
        )
        AracStore.saveRecord(ctx, r)
        AracStore.saveItem(ctx, afterDone(item, date, km))
        return r
    }

    /* ---------------- Ready-made reminders ---------------- */

    /** Next MTV installment day in Turkey (end of January / end of July). */
    fun nextMtvDate(today: LocalDate = LocalDate.now()): LocalDate {
        val jan = LocalDate.of(today.year, 1, 31)
        val jul = LocalDate.of(today.year, 7, 31)
        return when {
            !today.isAfter(jan) -> jan
            !today.isAfter(jul) -> jul
            else -> LocalDate.of(today.year + 1, 1, 31)
        }
    }

    /* ---------------- Money and fuel ---------------- */

    fun costs(records: List<AracRecord>, from: LocalDate? = null, to: LocalDate? = null): AracCostStats {
        val l = records.filter { (from == null || !it.date.isBefore(from)) && (to == null || !it.date.isAfter(to)) }
        return AracCostStats(
            total = l.sumOf { it.cost },
            service = l.filter { it.kind == AracRecordKind.SERVICE }.sumOf { it.cost },
            fuel = l.filter { it.kind == AracRecordKind.FUEL }.sumOf { it.cost },
            expense = l.filter { it.kind == AracRecordKind.EXPENSE }.sumOf { it.cost },
            count = l.size,
        )
    }

    /** Cost per month for the last [months] months, oldest first (YearMonth to total). */
    fun monthly(records: List<AracRecord>, months: Int = 12, today: LocalDate = LocalDate.now()): List<Pair<YearMonth, Double>> {
        val now = YearMonth.from(today)
        return (months - 1 downTo 0).map { back ->
            val ym = now.minusMonths(back.toLong())
            ym to records.filter { YearMonth.from(it.date) == ym }.sumOf { it.cost }
        }
    }

    /** Totals per category key ("fuel", an item type id or an expense id), largest first. */
    fun byCategory(records: List<AracRecord>): List<Pair<String, Double>> =
        records.filter { it.cost > 0 }
            .groupBy { if (it.kind == AracRecordKind.FUEL) "fuel" else it.kind.id + ":" + it.category }
            .map { (k, l) -> k to l.sumOf { it.cost } }
            .sortedByDescending { it.second }

    fun fuel(records: List<AracRecord>): AracFuelStats {
        val fills = records.filter { it.kind == AracRecordKind.FUEL }.sortedWith(compareBy<AracRecord> { it.date }.thenBy { it.km })
        val withKm = fills.filter { it.km > 0 && it.liters > 0 }.sortedBy { it.km }
        val values = ArrayList<Double>()
        var lastFull: AracRecord? = null
        var litersSince = 0.0
        for (f in withKm) {
            if (lastFull != null) litersSince += f.liters
            if (f.fullTank) {
                val prev = lastFull
                if (prev != null && f.km > prev.km) {
                    val v = litersSince / (f.km - prev.km) * 100.0
                    if (v in 0.5..60.0) values += v
                }
                lastFull = f
                litersSince = 0.0
            }
        }
        val priced = fills.filter { it.cost > 0 && it.liters > 0 }
        val totalKmLiters = values.size
        return AracFuelStats(
            avgPer100 = if (totalKmLiters > 0) values.average() else null,
            lastPer100 = values.lastOrNull(),
            totalLiters = fills.sumOf { it.liters },
            totalCost = fills.sumOf { it.cost },
            avgPrice = if (priced.isNotEmpty()) priced.sumOf { it.cost } / priced.sumOf { it.liters } else null,
            fillUps = fills.size,
        )
    }

    /** Cost per km over the records that span a km range (null when the range is under 100 km). */
    fun costPerKm(records: List<AracRecord>): Double? {
        val kms = records.filter { it.km > 0 }.map { it.km }
        if (kms.size < 2) return null
        val span = (kms.maxOrNull() ?: 0) - (kms.minOrNull() ?: 0)
        if (span < 100) return null
        return records.sumOf { it.cost } / span
    }
}
