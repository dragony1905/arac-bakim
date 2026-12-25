package com.dragony.aracbakim.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Vehicles, reminders and records, each kept as one JSON array in SharedPreferences
 * ("arac_prefs", on the phone only). All functions are safe to call from the main thread.
 */
object AracStore {

    private const val K_VEHICLES = "vehicles"
    private const val K_ITEMS = "items"
    private const val K_RECORDS = "records"
    private const val K_NEXT_ID = "next_id"
    private const val K_SELECTED = "selected_vehicle"
    private const val BACKUP_FORMAT = "arac-bakim"

    @Volatile private var vCache: List<AracVehicle>? = null
    @Volatile private var iCache: List<AracItem>? = null
    @Volatile private var rCache: List<AracRecord>? = null

    private fun prefs(ctx: Context) = AracPrefs.prefs(ctx)

    /* ---------------- Change listeners ---------------- */

    fun interface Listener { fun onAracDataChanged() }

    private val listeners = mutableSetOf<Listener>()
    fun addListener(l: Listener) { synchronized(listeners) { listeners += l } }
    fun removeListener(l: Listener) { synchronized(listeners) { listeners -= l } }
    private fun changed() {
        val copy = synchronized(listeners) { listeners.toList() }
        copy.forEach { it.onAracDataChanged() }
    }

    /* ---------------- Reading ---------------- */

    @Synchronized
    fun vehicles(ctx: Context): List<AracVehicle> {
        vCache?.let { return it }
        val list = parse(prefs(ctx).getString(K_VEHICLES, null)) { vehicleFrom(it) }
            .sortedBy { it.createdAt }
        vCache = list
        return list
    }

    @Synchronized
    fun items(ctx: Context): List<AracItem> {
        iCache?.let { return it }
        val list = parse(prefs(ctx).getString(K_ITEMS, null)) { itemFrom(it) }
        iCache = list
        return list
    }

    @Synchronized
    fun records(ctx: Context): List<AracRecord> {
        rCache?.let { return it }
        val list = parse(prefs(ctx).getString(K_RECORDS, null)) { recordFrom(it) }
        rCache = list
        return list
    }

    fun vehicle(ctx: Context, id: Long): AracVehicle? = vehicles(ctx).firstOrNull { it.id == id }
    fun item(ctx: Context, id: Long): AracItem? = items(ctx).firstOrNull { it.id == id }
    fun record(ctx: Context, id: Long): AracRecord? = records(ctx).firstOrNull { it.id == id }

    fun itemsOf(ctx: Context, vehicleId: Long): List<AracItem> = items(ctx).filter { it.vehicleId == vehicleId }

    /** Newest first (date, then created). */
    fun recordsOf(ctx: Context, vehicleId: Long): List<AracRecord> =
        records(ctx).filter { it.vehicleId == vehicleId }
            .sortedWith(compareByDescending<AracRecord> { it.date }.thenByDescending { it.km }.thenByDescending { it.createdAt })

    /** The vehicle shown on the main screen (falls back to the first one). */
    fun selected(ctx: Context): AracVehicle? {
        val all = vehicles(ctx)
        val id = prefs(ctx).getLong(K_SELECTED, 0L)
        return all.firstOrNull { it.id == id } ?: all.firstOrNull()
    }

    fun setSelected(ctx: Context, id: Long) {
        prefs(ctx).edit().putLong(K_SELECTED, id).apply()
        changed()
    }

    @Synchronized
    fun newId(ctx: Context): Long {
        val p = prefs(ctx)
        val maxNow = maxOf(
            vehicles(ctx).maxOfOrNull { it.id } ?: 0L,
            items(ctx).maxOfOrNull { it.id } ?: 0L,
            records(ctx).maxOfOrNull { it.id } ?: 0L,
        )
        val id = maxOf(p.getLong(K_NEXT_ID, 1L), maxNow + 1)
        p.edit().putLong(K_NEXT_ID, id + 1).commit()
        return id
    }

    /* ---------------- Writing ---------------- */

    /** Adds or replaces (same id). */
    fun saveVehicle(ctx: Context, v: AracVehicle) {
        synchronized(this) { writeVehicles(ctx, vehicles(ctx).filter { it.id != v.id } + v) }
        changed()
    }

    /** Removes the vehicle with its reminders and records. */
    fun deleteVehicle(ctx: Context, id: Long) {
        synchronized(this) {
            writeVehicles(ctx, vehicles(ctx).filter { it.id != id })
            writeItems(ctx, items(ctx).filter { it.vehicleId != id })
            writeRecords(ctx, records(ctx).filter { it.vehicleId != id })
        }
        changed()
    }

    fun saveItem(ctx: Context, i: AracItem) {
        synchronized(this) { writeItems(ctx, items(ctx).filter { it.id != i.id } + i) }
        changed()
    }

    fun deleteItem(ctx: Context, id: Long) {
        synchronized(this) { writeItems(ctx, items(ctx).filter { it.id != id }) }
        changed()
    }

    /** Saves the record and, when it carries a higher odometer value, the vehicle's km. */
    fun saveRecord(ctx: Context, r: AracRecord) {
        synchronized(this) {
            writeRecords(ctx, records(ctx).filter { it.id != r.id } + r)
            if (r.km > 0) vehicle(ctx, r.vehicleId)?.let { v ->
                if (r.km > v.km) writeVehicles(ctx, vehicles(ctx).filter { it.id != v.id } + AracCalc.withKm(v, r.km, r.date))
            }
        }
        changed()
    }

    fun deleteRecord(ctx: Context, id: Long) {
        synchronized(this) { writeRecords(ctx, records(ctx).filter { it.id != id }) }
        changed()
    }

    /** Sets the odometer value (also when it is lower: a typo can be corrected). */
    fun updateKm(ctx: Context, vehicleId: Long, km: Int, day: LocalDate = LocalDate.now()) {
        val v = vehicle(ctx, vehicleId) ?: return
        saveVehicle(ctx, AracCalc.withKm(v, km, day))
    }

    fun clearAll(ctx: Context) {
        synchronized(this) {
            writeVehicles(ctx, emptyList())
            writeItems(ctx, emptyList())
            writeRecords(ctx, emptyList())
        }
        changed()
    }

    @Synchronized private fun writeVehicles(ctx: Context, l: List<AracVehicle>) {
        vCache = l.sortedBy { it.createdAt }
        prefs(ctx).edit().putString(K_VEHICLES, JSONArray().apply { l.forEach { put(vehicleTo(it)) } }.toString()).apply()
    }

    @Synchronized private fun writeItems(ctx: Context, l: List<AracItem>) {
        iCache = l
        prefs(ctx).edit().putString(K_ITEMS, JSONArray().apply { l.forEach { put(itemTo(it)) } }.toString()).apply()
    }

    @Synchronized private fun writeRecords(ctx: Context, l: List<AracRecord>) {
        rCache = l
        prefs(ctx).edit().putString(K_RECORDS, JSONArray().apply { l.forEach { put(recordTo(it)) } }.toString()).apply()
    }

    /* ---------------- Backup ---------------- */

    fun exportJson(ctx: Context): String = JSONObject().apply {
        put("format", BACKUP_FORMAT)
        put("version", 1)
        put("exportedAt", System.currentTimeMillis())
        put("vehicles", JSONArray().apply { vehicles(ctx).forEach { put(vehicleTo(it)) } })
        put("items", JSONArray().apply { items(ctx).forEach { put(itemTo(it)) } })
        put("records", JSONArray().apply { records(ctx).forEach { put(recordTo(it)) } })
    }.toString(2)

    /**
     * Adds a backup's vehicles (with their reminders and records) under new ids. A vehicle that
     * is already here (same name and plate) is skipped with everything under it.
     * Returns how many vehicles were added, or -1 when the text is not a backup of this app.
     */
    fun importJson(ctx: Context, text: String): Int {
        val root = try { JSONObject(text.trim()) } catch (e: Exception) { return -1 }
        if (root.optString("format") != BACKUP_FORMAT) return -1
        val vs = root.optJSONArray("vehicles")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::vehicleFrom) } } ?: return -1
        val its = root.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::itemFrom) } } ?: emptyList()
        val rs = root.optJSONArray("records")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::recordFrom) } } ?: emptyList()
        var added = 0
        synchronized(this) {
            val curV = vehicles(ctx).toMutableList()
            val curI = items(ctx).toMutableList()
            val curR = records(ctx).toMutableList()
            for (v in vs) {
                if (curV.any { it.name.equals(v.name, true) && it.plate.equals(v.plate, true) }) continue
                val nv = newId(ctx)
                curV += v.copy(id = nv)
                val itemMap = HashMap<Long, Long>()
                for (i in its.filter { it.vehicleId == v.id }) {
                    val ni = newId(ctx)
                    itemMap[i.id] = ni
                    curI += i.copy(id = ni, vehicleId = nv)
                }
                for (r in rs.filter { it.vehicleId == v.id }) {
                    curR += r.copy(id = newId(ctx), vehicleId = nv, itemId = itemMap[r.itemId] ?: 0L)
                }
                added++
            }
            writeVehicles(ctx, curV)
            writeItems(ctx, curI)
            writeRecords(ctx, curR)
        }
        changed()
        return added
    }

    /** Fill-ups and costs as CSV (for spreadsheets), all vehicles. */
    fun exportCsv(ctx: Context): String {
        val sb = StringBuilder("vehicle,plate,date,kind,category,title,km,cost,liters,full_tank,note\n")
        fun esc(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        val byId = vehicles(ctx).associateBy { it.id }
        for (r in records(ctx).sortedWith(compareBy<AracRecord> { it.vehicleId }.thenBy { it.date })) {
            val v = byId[r.vehicleId]
            sb.append(esc(v?.name ?: "")).append(',').append(esc(v?.plate ?: "")).append(',')
                .append(r.date).append(',').append(r.kind.id).append(',').append(r.category).append(',')
                .append(esc(r.title)).append(',').append(if (r.km > 0) r.km.toString() else "").append(',')
                .append(if (r.cost > 0) String.format(java.util.Locale.ROOT, "%.2f", r.cost) else "").append(',')
                .append(if (r.liters > 0) String.format(java.util.Locale.ROOT, "%.2f", r.liters) else "").append(',')
                .append(if (r.kind == AracRecordKind.FUEL) r.fullTank.toString() else "").append(',')
                .append(esc(r.note)).append('\n')
        }
        return sb.toString()
    }

    /* ---------------- JSON ---------------- */

    private inline fun <T> parse(raw: String?, f: (JSONObject) -> T?): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { f(it) } }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun day(o: JSONObject, key: String): LocalDate? {
        if (!o.has(key) || o.isNull(key)) return null
        return try { LocalDate.ofEpochDay(o.getLong(key)) } catch (e: Exception) { null }
    }

    private fun vehicleTo(v: AracVehicle) = JSONObject().apply {
        put("id", v.id); put("name", v.name); put("plate", v.plate); put("model", v.model)
        put("year", v.year); put("type", v.type.id); put("fuel", v.fuel.id); put("km", v.km)
        put("kmUpdatedAt", v.kmUpdatedAt); put("color", v.color); put("createdAt", v.createdAt)
        put("kmLog", JSONArray().apply {
            v.kmLog.forEach { put(JSONObject().put("d", it.day.toEpochDay()).put("km", it.km)) }
        })
    }

    private fun vehicleFrom(o: JSONObject): AracVehicle? {
        val name = o.optString("name").trim()
        if (name.isEmpty()) return null
        val log = o.optJSONArray("kmLog")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val p = a.optJSONObject(i) ?: return@mapNotNull null
                try { AracKmPoint(LocalDate.ofEpochDay(p.getLong("d")), p.optInt("km", 0)) } catch (e: Exception) { null }
            }
        } ?: emptyList()
        return AracVehicle(
            id = o.optLong("id", 0L), name = name, plate = o.optString("plate", ""),
            model = o.optString("model", ""), year = o.optInt("year", 0),
            type = AracVehicleType.of(o.optString("type")), fuel = AracFuel.of(o.optString("fuel")),
            km = o.optInt("km", 0).coerceAtLeast(0), kmUpdatedAt = o.optLong("kmUpdatedAt", 0L),
            kmLog = log.sortedBy { it.day }, color = o.optInt("color", 0),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        )
    }

    private fun itemTo(i: AracItem) = JSONObject().apply {
        put("id", i.id); put("vehicleId", i.vehicleId); put("type", i.type.id); put("title", i.title)
        put("intervalMonths", i.intervalMonths); put("intervalKm", i.intervalKm)
        i.dueDate?.let { put("dueDate", it.toEpochDay()) }
        put("dueKm", i.dueKm)
        i.lastDate?.let { put("lastDate", it.toEpochDay()) }
        put("lastKm", i.lastKm); put("remindDays", JSONArray(i.remindDays)); put("remindKm", i.remindKm)
        put("fixed", i.fixed); put("note", i.note); put("createdAt", i.createdAt)
    }

    private fun itemFrom(o: JSONObject): AracItem? {
        val type = AracItemType.of(o.optString("type"))
        val rd = o.optJSONArray("remindDays")
        return AracItem(
            id = o.optLong("id", 0L), vehicleId = o.optLong("vehicleId", 0L), type = type,
            title = o.optString("title", ""),
            intervalMonths = o.optInt("intervalMonths", type.months).coerceIn(0, 240),
            intervalKm = o.optInt("intervalKm", type.km).coerceIn(0, 1_000_000),
            dueDate = day(o, "dueDate"), dueKm = o.optInt("dueKm", 0).coerceAtLeast(0),
            lastDate = day(o, "lastDate"), lastKm = o.optInt("lastKm", 0).coerceAtLeast(0),
            remindDays = if (rd == null) AracItem.DEFAULT_REMIND_DAYS
            else (0 until rd.length()).map { rd.optInt(it, -1) }.filter { it in 0..365 }.distinct().sorted(),
            remindKm = o.optInt("remindKm", AracItem.DEFAULT_REMIND_KM).coerceIn(0, 100_000),
            fixed = o.optBoolean("fixed", type.fixed), note = o.optString("note", ""),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        )
    }

    private fun recordTo(r: AracRecord) = JSONObject().apply {
        put("id", r.id); put("vehicleId", r.vehicleId); put("kind", r.kind.id); put("date", r.date.toEpochDay())
        put("km", r.km); put("cost", r.cost); put("liters", r.liters); put("fullTank", r.fullTank)
        put("category", r.category); put("itemId", r.itemId); put("title", r.title); put("note", r.note)
        put("createdAt", r.createdAt)
    }

    private fun recordFrom(o: JSONObject): AracRecord? {
        val date = day(o, "date") ?: return null
        return AracRecord(
            id = o.optLong("id", 0L), vehicleId = o.optLong("vehicleId", 0L),
            kind = AracRecordKind.of(o.optString("kind")), date = date,
            km = o.optInt("km", 0).coerceAtLeast(0), cost = o.optDouble("cost", 0.0).takeIf { !it.isNaN() } ?: 0.0,
            liters = o.optDouble("liters", 0.0).takeIf { !it.isNaN() } ?: 0.0,
            fullTank = o.optBoolean("fullTank", true), category = o.optString("category", ""),
            itemId = o.optLong("itemId", 0L), title = o.optString("title", ""), note = o.optString("note", ""),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        )
    }
}
