package com.dragony.aracbakim.data

import java.time.LocalDate

/** Kind of vehicle, only for the icon on cards. */
enum class AracVehicleType(val id: String, val emoji: String) {
    CAR("car", "🚗"),
    SUV("suv", "🚙"),
    MOTO("moto", "🏍️"),
    VAN("van", "🚐"),
    TRUCK("truck", "🚚"),
    OTHER("other", "🚘");

    companion object {
        fun of(id: String?): AracVehicleType = entries.firstOrNull { it.id == id } ?: CAR
    }
}

enum class AracFuel(val id: String) {
    GASOLINE("gasoline"),
    DIESEL("diesel"),
    LPG("lpg"),
    HYBRID("hybrid"),
    ELECTRIC("electric");

    companion object {
        fun of(id: String?): AracFuel = entries.firstOrNull { it.id == id } ?: GASOLINE
    }
}

/** One odometer reading (kept for the daily-km estimate). */
data class AracKmPoint(val day: LocalDate, val km: Int)

data class AracVehicle(
    val id: Long,
    val name: String,
    val plate: String = "",
    val model: String = "",
    val year: Int = 0,
    val type: AracVehicleType = AracVehicleType.CAR,
    val fuel: AracFuel = AracFuel.GASOLINE,
    /** Last known odometer value. */
    val km: Int = 0,
    /** When [km] was last entered (epoch millis, 0 = never). */
    val kmUpdatedAt: Long = 0L,
    /** Recent readings, oldest first, at most one per day, at most 60. */
    val kmLog: List<AracKmPoint> = emptyList(),
    /** Index into [AracPalette.colors]. */
    val color: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * What a reminder is about. [months] / [km] are the usual intervals offered when one is added,
 * [fixed] means the next date counts from the previous due date (an insurance policy that ends on
 * a set day) instead of from the day the job was done (an oil change).
 */
enum class AracItemType(
    val id: String,
    val emoji: String,
    val color: Int,
    val months: Int,
    val km: Int,
    val fixed: Boolean,
) {
    OIL("oil", "🛢️", 0xFFF59E0B.toInt(), 12, 10000, false),
    SERVICE("service", "🔧", 0xFF3B82F6.toInt(), 12, 15000, false),
    INSPECTION("inspection", "📋", 0xFF8B5CF6.toInt(), 24, 0, true),
    TRAFFIC_INSURANCE("traffic", "🛡️", 0xFF10B981.toInt(), 12, 0, true),
    KASKO("kasko", "☂️", 0xFF06B6D4.toInt(), 12, 0, true),
    MTV("mtv", "🏛️", 0xFFEF4444.toInt(), 6, 0, true),
    TIRES("tires", "❄️", 0xFF64748B.toInt(), 6, 0, false),
    BRAKES("brakes", "🛑", 0xFFDC2626.toInt(), 0, 40000, false),
    TIMING_BELT("belt", "⛓️", 0xFF78716C.toInt(), 60, 90000, false),
    FILTERS("filters", "💨", 0xFF14B8A6.toInt(), 12, 15000, false),
    BATTERY("battery", "🔋", 0xFF22C55E.toInt(), 48, 0, false),
    CUSTOM("custom", "📌", 0xFF6366F1.toInt(), 12, 0, false);

    companion object {
        fun of(id: String?): AracItemType = entries.firstOrNull { it.id == id } ?: CUSTOM
    }
}

/**
 * A reminder for one vehicle. It is due by date ([dueDate]) and/or by odometer ([dueKm]).
 * When the job is marked done, the next due date / km is worked out from the intervals.
 */
data class AracItem(
    val id: Long,
    val vehicleId: Long,
    val type: AracItemType,
    /** Own name; empty = the type's name. */
    val title: String = "",
    /** Repeat every N months (0 = no date repeat). */
    val intervalMonths: Int = type.months,
    /** Repeat every N km (0 = no km repeat). */
    val intervalKm: Int = type.km,
    /** Next due day (null = not due by date). */
    val dueDate: LocalDate? = null,
    /** Next due odometer value (0 = not due by km). */
    val dueKm: Int = 0,
    /** Last time it was done (null = never entered). */
    val lastDate: LocalDate? = null,
    /** Odometer when it was last done (0 = unknown). */
    val lastKm: Int = 0,
    /** Days before [dueDate] to remind (0 = on the day). */
    val remindDays: List<Int> = DEFAULT_REMIND_DAYS,
    /** Remind when this many km (or fewer) are left. */
    val remindKm: Int = DEFAULT_REMIND_KM,
    /** True: the next date counts from the previous due date. */
    val fixed: Boolean = type.fixed,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    companion object {
        val DEFAULT_REMIND_DAYS = listOf(0, 7, 30)
        const val DEFAULT_REMIND_KM = 1000
        /** Day choices the editor offers. */
        val REMIND_DAY_CHOICES = listOf(0, 1, 3, 7, 14, 30)
    }
}

enum class AracRecordKind(val id: String, val emoji: String) {
    SERVICE("service", "🔧"),
    FUEL("fuel", "⛽"),
    EXPENSE("expense", "💳");

    companion object {
        fun of(id: String?): AracRecordKind = entries.firstOrNull { it.id == id } ?: EXPENSE
    }
}

/** Categories of other costs (kind EXPENSE). */
enum class AracExpense(val id: String, val emoji: String, val color: Int) {
    REPAIR("repair", "🛠️", 0xFFF97316.toInt()),
    PARTS("parts", "⚙️", 0xFF64748B.toInt()),
    WASH("wash", "🧽", 0xFF0EA5E9.toInt()),
    PARKING("parking", "🅿️", 0xFF6366F1.toInt()),
    TOLL("toll", "🛣️", 0xFF84CC16.toInt()),
    FINE("fine", "🚨", 0xFFEF4444.toInt()),
    TAX("tax", "🏛️", 0xFFA855F7.toInt()),
    INSURANCE("insurance", "🛡️", 0xFF10B981.toInt()),
    OTHER("other", "💳", 0xFF94A3B8.toInt());

    companion object {
        fun of(id: String?): AracExpense = entries.firstOrNull { it.id == id } ?: OTHER
    }
}

/**
 * Something that happened to a vehicle: a job done (SERVICE, [category] = an [AracItemType] id),
 * a fill-up (FUEL) or another cost (EXPENSE, [category] = an [AracExpense] id).
 */
data class AracRecord(
    val id: Long,
    val vehicleId: Long,
    val kind: AracRecordKind,
    val date: LocalDate,
    /** Odometer at the time (0 = not entered). */
    val km: Int = 0,
    /** Total cost (0 = not entered). */
    val cost: Double = 0.0,
    /** FUEL only: litres (or kWh for electric). */
    val liters: Double = 0.0,
    /** FUEL only: the tank was filled to the top. */
    val fullTank: Boolean = true,
    val category: String = "",
    /** The reminder this job completed (0 = none). */
    val itemId: Long = 0L,
    /** Own name; empty = the category's name. */
    val title: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** Vehicle colors (accent for the vehicle's card and chip). */
object AracPalette {
    val colors = intArrayOf(
        0xFF3B82F6.toInt(), // blue
        0xFFEF4444.toInt(), // red
        0xFF10B981.toInt(), // green
        0xFFF59E0B.toInt(), // amber
        0xFF8B5CF6.toInt(), // violet
        0xFF64748B.toInt(), // slate
        0xFFEC4899.toInt(), // pink
        0xFF14B8A6.toInt(), // teal
    )

    fun color(i: Int): Int = colors[((i % colors.size) + colors.size) % colors.size]
}
