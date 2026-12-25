package com.dragony.aracbakim.ui

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.ColorInt
import androidx.annotation.StringRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.NestedScrollView
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracCalc
import com.dragony.aracbakim.data.AracExpense
import com.dragony.aracbakim.data.AracFuel
import com.dragony.aracbakim.data.AracItem
import com.dragony.aracbakim.data.AracItemType
import com.dragony.aracbakim.data.AracPrefs
import com.dragony.aracbakim.data.AracRecord
import com.dragony.aracbakim.data.AracRecordKind
import com.dragony.aracbakim.data.AracStore
import com.dragony.aracbakim.data.AracVehicle
import com.dragony.aracbakim.remind.AracReminders
import java.text.NumberFormat
import java.time.LocalDate

/**
 * Adds or edits one record of a vehicle: a job done (Service), a fill-up (Fuel) or another
 * cost (Expense). The form below the kind switch changes with the kind. Typing two of
 * litres / unit price / total fills in the third. Save sits fixed at the bottom, above the
 * keyboard and the navigation bar.
 */
class RecordEditActivity : AracBaseActivity() {

    companion object {
        const val EXTRA_ID = "record_id"
        const val EXTRA_VEHICLE = "vehicle_id"
        const val EXTRA_KIND = "kind"

        fun intent(ctx: Context, vehicleId: Long, recordId: Long? = null, kind: AracRecordKind? = null): Intent =
            Intent(ctx, RecordEditActivity::class.java).apply {
                putExtra(EXTRA_VEHICLE, vehicleId)
                if (recordId != null) putExtra(EXTRA_ID, recordId)
                if (kind != null) putExtra(EXTRA_KIND, kind.id)
            }

        private const val KEY_KIND = "arac_rec_state_kind"
        private const val KEY_DATE = "arac_rec_state_date"
        private const val KEY_TYPE = "arac_rec_state_type"
        private const val KEY_EXPENSE = "arac_rec_state_expense"
        private const val KEY_FULL = "arac_rec_state_full"
        private const val KEY_UPDATE = "arac_rec_state_update"
        private const val KEY_UPDATE_TOUCHED = "arac_rec_state_update_touched"

        private const val CARD_RADIUS = 22f
        private const val RED = 0xFFFF3B30.toInt()
        private const val ORANGE = 0xFFFF9500.toInt()

        /** Order of the segments: Service / Fuel / Expense. */
        private val KINDS = listOf(AracRecordKind.SERVICE, AracRecordKind.FUEL, AracRecordKind.EXPENSE)
    }

    /** The three linked fuel boxes. */
    private enum class FuelBox { LITERS, PRICE, TOTAL }

    private var bound = false
    private lateinit var vehicle: AracVehicle
    private var existing: AracRecord? = null
    private var electric = false

    private var kind = AracRecordKind.FUEL
    private var date: LocalDate = LocalDate.now()
    private var serviceType = AracItemType.SERVICE
    private var expense: AracExpense? = null
    private var updateTouched = false

    /** False until the restored texts are back, so the watchers don't react to them. */
    private var ready = false
    /** True while a box is filled in by code. */
    private var filling = false
    /** The fuel boxes the user typed into, most recent last. */
    private val fuelOrder = ArrayList<FuelBox>()
    /** The box that was filled in by code, if any. */
    private var autoTarget: FuelBox? = null
    private var imeVisible = false
    private var dialog: Dialog? = null

    private lateinit var scroll: NestedScrollView
    private lateinit var content: LinearLayout
    private lateinit var save: TextView
    private lateinit var kindControl: AracSegmentedControl
    private lateinit var dateRow: View
    private lateinit var dateValue: TextView
    private lateinit var kmBox: EditText
    private lateinit var kmHelper: TextView
    private lateinit var kmWarn: TextView
    private lateinit var groupFuel: View
    private lateinit var litersBox: EditText
    private lateinit var priceBox: EditText
    private lateinit var totalBox: EditText
    private lateinit var fullSwitch: AracSwitch
    private lateinit var fuelError: TextView
    private lateinit var consumptionBox: View
    private lateinit var consumptionText: TextView
    private lateinit var groupService: View
    private lateinit var groupExpense: View
    private lateinit var serviceFlow: AracFlowLayout
    private lateinit var expenseFlow: AracFlowLayout
    private lateinit var groupDetails: View
    private lateinit var titleBox: EditText
    private lateinit var costBox: EditText
    private lateinit var detailError: TextView
    private lateinit var cardUpdate: View
    private lateinit var updateTitle: TextView
    private lateinit var updateSwitch: AracSwitch
    private lateinit var noteBox: EditText

    private val serviceChips = ArrayList<Pair<AracItemType, TextView>>()
    private val expenseChips = ArrayList<Pair<AracExpense, TextView>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val recordId = intent.getLongExtra(EXTRA_ID, 0L)
        val rec = if (recordId > 0L) AracStore.record(this, recordId) else null
        if (recordId > 0L && rec == null) {
            finish()
            return
        }
        val vehicleId = rec?.vehicleId ?: intent.getLongExtra(EXTRA_VEHICLE, 0L)
        val v = AracStore.vehicle(this, vehicleId)
        if (v == null) {
            finish()
            return
        }
        vehicle = v
        existing = rec
        electric = v.fuel == AracFuel.ELECTRIC

        setContentView(R.layout.arac_rec_activity)
        bindViews()
        bound = true
        setupInsets()
        setupChrome()

        // Starting values
        if (rec != null) {
            kind = rec.kind
            date = rec.date
            when (rec.kind) {
                AracRecordKind.SERVICE -> serviceType = AracItemType.of(rec.category)
                AracRecordKind.EXPENSE -> expense = AracExpense.of(rec.category)
                AracRecordKind.FUEL -> Unit
            }
        } else {
            kind = intent.getStringExtra(EXTRA_KIND)?.let { AracRecordKind.of(it) } ?: AracRecordKind.FUEL
        }
        var restoredFull: Boolean? = null
        var restoredUpdate: Boolean? = null
        if (savedInstanceState != null) {
            savedInstanceState.getString(KEY_KIND)?.let { kind = AracRecordKind.of(it) }
            if (savedInstanceState.containsKey(KEY_DATE)) {
                date = LocalDate.ofEpochDay(savedInstanceState.getLong(KEY_DATE))
            }
            savedInstanceState.getString(KEY_TYPE)?.let { serviceType = AracItemType.of(it) }
            expense = savedInstanceState.getString(KEY_EXPENSE)?.let { AracExpense.of(it) }
            if (savedInstanceState.containsKey(KEY_FULL)) restoredFull = savedInstanceState.getBoolean(KEY_FULL)
            updateTouched = savedInstanceState.getBoolean(KEY_UPDATE_TOUCHED, false)
            if (updateTouched) restoredUpdate = savedInstanceState.getBoolean(KEY_UPDATE)
        }

        setupKinds()
        buildChips()
        setupUnits()
        prefill(rec)
        fullSwitch.setChecked(restoredFull ?: (rec?.fullTank ?: true), false)
        restoredUpdate?.let { updateSwitch.setChecked(it, false) }
        setupFields()

        refreshDate()
        applyKind(false)
        refreshKmWarn(false)
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        if (!bound) return
        // The boxes have their restored texts now.
        ready = true
        refreshKmWarn(false)
        refreshConsumption(false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!bound) return
        outState.putString(KEY_KIND, kind.id)
        outState.putLong(KEY_DATE, date.toEpochDay())
        outState.putString(KEY_TYPE, serviceType.id)
        expense?.let { outState.putString(KEY_EXPENSE, it.id) }
        outState.putBoolean(KEY_FULL, fullSwitch.isChecked)
        outState.putBoolean(KEY_UPDATE, updateSwitch.isChecked)
        outState.putBoolean(KEY_UPDATE_TOUCHED, updateTouched)
    }

    override fun onDestroy() {
        dialog?.dismiss()
        dialog = null
        super.onDestroy()
    }

    /* ---------------- Views ---------------- */

    private fun bindViews() {
        scroll = findViewById(R.id.arac_rec_scroll)
        content = findViewById(R.id.arac_rec_content)
        save = findViewById(R.id.arac_rec_save)
        kindControl = findViewById(R.id.arac_rec_kind)
        dateRow = findViewById(R.id.arac_rec_date)
        dateValue = findViewById(R.id.arac_rec_date_value)
        kmBox = findViewById(R.id.arac_rec_km)
        kmHelper = findViewById(R.id.arac_rec_km_helper)
        kmWarn = findViewById(R.id.arac_rec_km_warn)
        groupFuel = findViewById(R.id.arac_rec_group_fuel)
        litersBox = findViewById(R.id.arac_rec_liters)
        priceBox = findViewById(R.id.arac_rec_price)
        totalBox = findViewById(R.id.arac_rec_total)
        fullSwitch = findViewById(R.id.arac_rec_full)
        fuelError = findViewById(R.id.arac_rec_fuel_error)
        consumptionBox = findViewById(R.id.arac_rec_consumption_box)
        consumptionText = findViewById(R.id.arac_rec_consumption)
        groupService = findViewById(R.id.arac_rec_group_service)
        groupExpense = findViewById(R.id.arac_rec_group_expense)
        serviceFlow = findViewById(R.id.arac_rec_service_types)
        expenseFlow = findViewById(R.id.arac_rec_expense_types)
        groupDetails = findViewById(R.id.arac_rec_group_details)
        titleBox = findViewById(R.id.arac_rec_title)
        costBox = findViewById(R.id.arac_rec_cost)
        detailError = findViewById(R.id.arac_rec_detail_error)
        cardUpdate = findViewById(R.id.arac_rec_card_update)
        updateTitle = findViewById(R.id.arac_rec_update_title)
        updateSwitch = findViewById(R.id.arac_rec_update_item)
        noteBox = findViewById(R.id.arac_rec_note)
    }

    /** Status / navigation bars and the keyboard: the form scrolls above the keyboard, Save sits on top of it. */
    private fun setupInsets() {
        val side = aracDp(20)
        val saveArea = aracDp(54) + aracDp(12) + aracDp(28)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.arac_rec_root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeOn = ime.bottom > bars.bottom
            content.setPadding(
                bars.left + side, bars.top, bars.right + side,
                saveArea + (if (imeOn) 0 else bars.bottom),
            )
            val scrollLp = scroll.layoutParams as FrameLayout.LayoutParams
            val scrollBottom = if (imeOn) ime.bottom else 0
            if (scrollLp.bottomMargin != scrollBottom) {
                scrollLp.bottomMargin = scrollBottom
                scroll.layoutParams = scrollLp
            }
            val saveLp = save.layoutParams as FrameLayout.LayoutParams
            saveLp.marginStart = bars.left + side
            saveLp.marginEnd = bars.right + side
            saveLp.bottomMargin = maxOf(bars.bottom, ime.bottom) + aracDp(12)
            save.layoutParams = saveLp

            val wasOn = imeVisible
            imeVisible = imeOn
            if (imeOn && !wasOn) {
                val focused = currentFocus
                if (focused != null) scroll.postDelayed({ ensureVisible(rowOf(focused)) }, 160L)
            }
            insets
        }
    }

    private fun setupChrome() {
        val back = findViewById<ImageView>(R.id.arac_rec_back)
        back.background = AracGlass.circle(this)
        back.aracPressSpring()
        back.setOnClickListener { finish() }

        findViewById<TextView>(R.id.arac_rec_heading).setText(
            if (existing != null) R.string.arac_rec_title_edit else R.string.arac_rec_title_new
        )
        val name = vehicle.name.trim()
        findViewById<TextView>(R.id.arac_rec_vehicle).text =
            if (name.isEmpty()) vehicle.type.emoji else vehicle.type.emoji + "  " + name

        listOf(
            R.id.arac_rec_card_general,
            R.id.arac_rec_card_fuel,
            R.id.arac_rec_card_details,
            R.id.arac_rec_card_update,
            R.id.arac_rec_card_note,
        ).forEach { id ->
            findViewById<View>(id).apply {
                background = AracGlass.card(this@RecordEditActivity, CARD_RADIUS)
                clipToOutline = true
            }
        }
        consumptionBox.background = AracGlass.card(this, 18f)
        val accent = aracColor(R.attr.arac_accent, Color.BLUE)
        findViewById<ImageView>(R.id.arac_rec_consumption_icon).imageTintList = ColorStateList.valueOf(accent)

        val hairline = aracAlpha(aracColor(R.attr.arac_textPrimary, Color.BLACK), 0.10f)
        listOf(
            R.id.arac_rec_div_general,
            R.id.arac_rec_div_fuel1,
            R.id.arac_rec_div_fuel2,
            R.id.arac_rec_div_fuel3,
            R.id.arac_rec_div_details,
        ).forEach { findViewById<View>(it).setBackgroundColor(hairline) }

        // iOS Settings look: solid tiles with white glyphs
        tile(R.id.arac_rec_date_tile, R.id.arac_rec_date_icon, accent)
        tile(R.id.arac_rec_km_tile, R.id.arac_rec_km_icon, ORANGE)
        tile(R.id.arac_rec_delete_tile, R.id.arac_rec_delete_icon, RED)

        // Date row
        dateRow.background = pressedBackground()
        dateRow.isClickable = true
        dateRow.isFocusable = true
        announceAsButton(dateRow)
        dateRow.aracPressSpring(0.98f)
        dateRow.setOnClickListener { openDate() }

        // Delete (existing records only)
        val delete = findViewById<View>(R.id.arac_rec_delete)
        if (existing != null) {
            delete.visibility = View.VISIBLE
            delete.background = AracGlass.card(this, CARD_RADIUS)
            announceAsButton(delete)
            delete.aracPressSpring(0.97f)
            delete.setOnClickListener { confirmDelete() }
        } else {
            delete.visibility = View.GONE
        }

        save.background = AracGlass.accentPill(this)
        announceAsButton(save)
        save.aracPressSpring(0.96f)
        save.setOnClickListener { saveRecord() }
    }

    private fun tile(tileId: Int, iconId: Int, @ColorInt color: Int) {
        findViewById<View>(tileId).background = GradientDrawable().apply {
            cornerRadius = aracDpf(9f)
            setColor(color)
        }
        findViewById<ImageView>(iconId).imageTintList = ColorStateList.valueOf(Color.WHITE)
    }

    private fun setupKinds() {
        kindControl.setSegments(KINDS.map { AracText.recordKindName(this, it) })
        kindControl.setSelectedIndex(KINDS.indexOf(kind).coerceAtLeast(0), false)
        kindControl.setOnSegmentSelectedListener { i ->
            val k = KINDS.getOrElse(i) { AracRecordKind.FUEL }
            if (k != kind) {
                kind = k
                hideError(fuelError)
                hideError(detailError)
                applyKind(true)
            }
        }
    }

    /** Units follow the vehicle: litres, or kWh for an electric one; money in the chosen currency. */
    private fun setupUnits() {
        val currency = AracPrefs.currency(this)
        val unit = getString(if (electric) R.string.arac_rec_unit_kwh else R.string.arac_rec_unit_l)
        findViewById<TextView>(R.id.arac_rec_liters_label).setText(
            if (electric) R.string.arac_rec_energy else R.string.arac_rec_liters
        )
        findViewById<TextView>(R.id.arac_rec_liters_suffix).text = unit
        findViewById<TextView>(R.id.arac_rec_price_suffix).text = getString(R.string.arac_rec_price_suffix, currency, unit)
        findViewById<TextView>(R.id.arac_rec_total_suffix).text = currency
        findViewById<TextView>(R.id.arac_rec_cost_suffix).text = currency
        findViewById<TextView>(R.id.arac_rec_full_title).setText(
            if (electric) R.string.arac_rec_full_charge else R.string.arac_rec_full
        )
        findViewById<TextView>(R.id.arac_rec_full_sub).setText(
            if (electric) R.string.arac_rec_full_charge_sub else R.string.arac_rec_full_sub
        )

        if (vehicle.km > 0) {
            kmBox.hint = AracText.number(this, vehicle.km)
            kmHelper.text = getString(R.string.arac_rec_km_last, AracText.km(this, vehicle.km))
        } else {
            kmHelper.setText(R.string.arac_rec_km_none)
        }
    }

    private fun prefill(r: AracRecord?) {
        if (r == null) return
        if (r.km > 0) kmBox.setText(r.km.toString())
        if (r.kind == AracRecordKind.FUEL) {
            if (r.liters > 0) litersBox.setText(plain(r.liters))
            if (r.cost > 0) totalBox.setText(plain(r.cost))
            if (r.liters > 0 && r.cost > 0) priceBox.setText(plain(r.cost / r.liters))
            // The price is the derived one: editing litres or the total recomputes it.
            listOf(FuelBox.PRICE, FuelBox.LITERS, FuelBox.TOTAL)
                .filter { (number(boxOf(it)) ?: 0.0) > 0.0 }
                .forEach { fuelOrder += it }
        } else {
            titleBox.setText(r.title)
            if (r.cost > 0) costBox.setText(plain(r.cost))
        }
        noteBox.setText(r.note)
    }

    private fun setupFields() {
        // Labels for TalkBack, and a tap anywhere on a row focuses its box.
        label(R.id.arac_rec_km_label, kmBox, R.id.arac_rec_row_km)
        label(R.id.arac_rec_liters_label, litersBox, R.id.arac_rec_row_liters)
        label(R.id.arac_rec_price_label, priceBox, R.id.arac_rec_row_price)
        label(R.id.arac_rec_total_label, totalBox, R.id.arac_rec_row_total)
        label(R.id.arac_rec_title_label, titleBox, R.id.arac_rec_row_title)
        label(R.id.arac_rec_cost_label, costBox, R.id.arac_rec_row_cost)

        // Keyboard "next" chain
        litersBox.nextFocusForwardId = R.id.arac_rec_price
        priceBox.nextFocusForwardId = R.id.arac_rec_total
        totalBox.nextFocusForwardId = R.id.arac_rec_note
        titleBox.nextFocusForwardId = R.id.arac_rec_cost
        costBox.nextFocusForwardId = R.id.arac_rec_note

        listOf(kmBox, litersBox, priceBox, totalBox, titleBox, costBox, noteBox).forEach { box ->
            box.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) scroll.postDelayed({ ensureVisible(rowOf(v)) }, 280L)
            }
        }

        watch(kmBox) {
            refreshKmWarn(true)
            refreshConsumption(true)
        }
        watch(litersBox) { userEdited(FuelBox.LITERS) }
        watch(priceBox) { userEdited(FuelBox.PRICE) }
        watch(totalBox) { userEdited(FuelBox.TOTAL) }
        watch(titleBox) { hideError(detailError) }
        watch(costBox) { hideError(detailError) }

        // Switch rows: tapping anywhere on the row flips the switch.
        fullSwitch.contentDescription = findViewById<TextView>(R.id.arac_rec_full_title).text
        fullSwitch.onCheckedChange = { refreshConsumption(true) }
        switchRow(R.id.arac_rec_row_full, fullSwitch)
        updateSwitch.onCheckedChange = { updateTouched = true }
        switchRow(R.id.arac_rec_row_update, updateSwitch)
    }

    private fun label(labelId: Int, box: EditText, rowId: Int) {
        findViewById<TextView>(labelId).labelFor = box.id
        findViewById<View>(rowId).setOnClickListener { focusBox(box) }
    }

    private fun switchRow(rowId: Int, sw: AracSwitch) {
        val row = findViewById<View>(rowId)
        row.background = pressedBackground()
        row.aracPressSpring(0.98f)
        row.setOnClickListener { sw.performClick() }
        // TalkBack goes to the texts and the switch itself, not the row.
        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun watch(box: EditText, onChange: () -> Unit) {
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (ready && !filling) onChange()
            }
        })
    }

    /* ---------------- Kind ---------------- */

    private fun applyKind(animate: Boolean) {
        val fuel = kind == AracRecordKind.FUEL
        show(groupFuel, fuel, animate)
        show(groupService, kind == AracRecordKind.SERVICE, animate)
        show(groupExpense, kind == AracRecordKind.EXPENSE, animate)
        show(groupDetails, !fuel, animate)
        kmBox.nextFocusForwardId = if (fuel) R.id.arac_rec_liters else R.id.arac_rec_title
        refreshUpdateRow(animate)
        refreshConsumption(animate)
    }

    /** Shows or hides a part of the form; a shown part fades in. */
    private fun show(v: View, visible: Boolean, animate: Boolean) {
        if (visible) {
            if (v.visibility != View.VISIBLE) {
                v.animate().cancel()
                v.visibility = View.VISIBLE
                if (animate) {
                    v.alpha = 0f
                    v.animate().alpha(1f).setDuration(200L).start()
                } else {
                    v.alpha = 1f
                }
            }
        } else if (v.visibility != View.GONE) {
            v.animate().cancel()
            v.alpha = 1f
            v.visibility = View.GONE
        }
    }

    private fun buildChips() {
        serviceFlow.removeAllViews()
        serviceChips.clear()
        AracItemType.entries.forEach { t ->
            val chip = AracChips.make(this, t.emoji + "  " + AracText.itemTypeName(this, t))
            chip.setOnClickListener {
                if (serviceType != t) {
                    serviceType = t
                    updateTouched = false
                    styleChips()
                    refreshUpdateRow(true)
                }
            }
            serviceChips += t to chip
            serviceFlow.addView(chip)
        }
        expenseFlow.removeAllViews()
        expenseChips.clear()
        AracExpense.entries.forEach { e ->
            val chip = AracChips.make(this, e.emoji + "  " + AracText.expenseName(this, e))
            chip.setOnClickListener {
                // Tapping the chosen one again clears the choice.
                expense = if (expense == e) null else e
                hideError(detailError)
                styleChips()
            }
            expenseChips += e to chip
            expenseFlow.addView(chip)
        }
        styleChips()
    }

    private fun styleChips() {
        serviceChips.forEach { (t, chip) -> AracChips.style(chip, t == serviceType) }
        expenseChips.forEach { (e, chip) -> AracChips.style(chip, e == expense) }
    }

    /* ---------------- Date and km ---------------- */

    private fun refreshDate() {
        val s = AracText.date(this, date)
        dateValue.text = if (date == LocalDate.now()) getString(R.string.arac_rec_today_value, s) else s
        dateRow.contentDescription = getString(R.string.arac_rec_date) + ", " + dateValue.text
    }

    private fun openDate() {
        if (dialog?.isShowing == true) return
        hideKeyboard()
        val today = LocalDate.now()
        val presets: List<Pair<String, LocalDate>> = listOf(
            getString(R.string.arac_today) to today,
            getString(R.string.arac_rec_yesterday) to today.minusDays(1),
            getString(R.string.arac_rec_two_days) to today.minusDays(2),
            getString(R.string.arac_rec_week_ago) to today.minusWeeks(1),
            getString(R.string.arac_rec_month_ago) to today.minusMonths(1),
        )
        val d = AracDialogs.dateInput(this, getString(R.string.arac_rec_date_dialog), date, presets, false) { picked ->
            if (picked != null && !isFinishing) {
                date = picked
                refreshDate()
                refreshKmWarn(true)
                refreshUpdateRow(true)
                refreshConsumption(true)
            }
        }
        if (!d.isShowing) d.show()
        dialog = d
    }

    /** A gentle note (not an error) when today's km is lower than the vehicle's. */
    private fun refreshKmWarn(animate: Boolean) {
        val km = AracText.parseInt(kmBox.text?.toString()) ?: 0
        val warn = km > 0 && km < vehicle.km && date == LocalDate.now()
        if (warn) kmWarn.text = getString(R.string.arac_rec_km_lower, AracText.km(this, vehicle.km))
        show(kmWarn, warn, animate)
    }

    /* ---------------- Fuel ---------------- */

    private fun boxOf(b: FuelBox): EditText = when (b) {
        FuelBox.LITERS -> litersBox
        FuelBox.PRICE -> priceBox
        FuelBox.TOTAL -> totalBox
    }

    private fun userEdited(b: FuelBox) {
        fuelOrder.remove(b)
        fuelOrder.add(b)
        if (autoTarget == b) autoTarget = null
        hideError(fuelError)
        autoFill()
        refreshConsumption(true)
    }

    /** Fills the box the user didn't type into last from the two they did. */
    private fun autoFill() {
        if (fuelOrder.size < 2) return
        val a = fuelOrder[fuelOrder.size - 1]
        val b = fuelOrder[fuelOrder.size - 2]
        val target = FuelBox.entries.firstOrNull { it != a && it != b } ?: return
        val l = number(litersBox)
        val p = number(priceBox)
        val t = number(totalBox)
        val value: Double? = when (target) {
            FuelBox.TOTAL -> if (l != null && p != null && l > 0 && p > 0) l * p else null
            FuelBox.LITERS -> if (t != null && p != null && t > 0 && p > 0) t / p else null
            FuelBox.PRICE -> if (t != null && l != null && t > 0 && l > 0) t / l else null
        }
        val box = boxOf(target)
        filling = true
        try {
            if (value != null && !value.isNaN() && !value.isInfinite()) {
                box.setText(plain(value))
                autoTarget = target
            } else if (autoTarget == target) {
                box.setText("")
                autoTarget = null
            }
        } finally {
            filling = false
        }
    }

    private fun refreshConsumption(animate: Boolean) {
        val res = if (kind == AracRecordKind.FUEL && fullSwitch.isChecked) consumption() else null
        if (res == null) {
            show(consumptionBox, false, false)
            return
        }
        val value = if (electric) {
            getString(R.string.arac_rec_per100_kwh, AracText.decimal(this, res.first, 1))
        } else {
            AracText.per100(this, res.first)
        }
        consumptionText.text = getString(R.string.arac_rec_consumption, value, AracText.km(this, res.second))
        show(consumptionBox, true, animate)
    }

    /**
     * Consumption of this full fill-up since the previous full one (per 100 km, km driven),
     * worked out like [AracCalc.fuel] over the vehicle's fill-ups plus this one.
     */
    private fun consumption(): Pair<Double, Int>? {
        val km = AracText.parseInt(kmBox.text?.toString()) ?: return null
        val liters = number(litersBox) ?: return null
        if (km <= 0 || liters <= 0.0) return null
        val selfId = existing?.id ?: -1L
        val current = AracRecord(
            id = selfId, vehicleId = vehicle.id, kind = AracRecordKind.FUEL, date = date,
            km = km, liters = liters, fullTank = true,
        )
        val fills = AracStore.recordsOf(this, vehicle.id)
            .filter { it.kind == AracRecordKind.FUEL && it.id != selfId && it.km > 0 && it.liters > 0 } + current
        var lastFull: AracRecord? = null
        var since = 0.0
        for (f in fills.sortedBy { it.km }) {
            if (lastFull != null) since += f.liters
            if (f === current) {
                val prev = lastFull ?: return null
                val dist = f.km - prev.km
                if (dist <= 0) return null
                val v = since / dist * 100.0
                return if (v in 0.5..60.0) v to dist else null
            }
            if (f.fullTank) {
                lastFull = f
                since = 0.0
            }
        }
        return null
    }

    /* ---------------- Reminder link (service) ---------------- */

    /** The vehicle's reminder of the chosen job type (the one this record is linked to first). */
    private fun matchingItem(): AracItem? {
        if (kind != AracRecordKind.SERVICE) return null
        val list = AracStore.itemsOf(this, vehicle.id).filter { it.type == serviceType }
        val linked = existing?.itemId ?: 0L
        return list.firstOrNull { linked > 0L && it.id == linked } ?: list.firstOrNull()
    }

    private fun refreshUpdateRow(animate: Boolean) {
        val item = matchingItem()
        if (item == null) {
            show(cardUpdate, false, false)
            return
        }
        updateTitle.text = getString(R.string.arac_rec_update_item, AracText.itemTitle(this, item))
        updateSwitch.contentDescription = updateTitle.text
        if (!updateTouched) {
            updateSwitch.setChecked(defaultUpdate(item), animate && cardUpdate.visibility == View.VISIBLE)
        }
        show(cardUpdate, true, animate)
    }

    /**
     * On for a new job; off when this record already moved that reminder on (saving it again would
     * move it a second time) or when the record is older than the reminder's last done day.
     */
    private fun defaultUpdate(item: AracItem): Boolean {
        val ex = existing
        if (ex != null && ex.itemId == item.id) return false
        val last = item.lastDate
        return last == null || !date.isBefore(last)
    }

    /* ---------------- Save / delete ---------------- */

    private fun saveRecord() {
        hideError(fuelError)
        hideError(detailError)
        val km = AracText.parseInt(kmBox.text?.toString()) ?: 0
        val note = noteBox.text?.toString().orEmpty().trim()
        val base = existing
        val createdAt = base?.createdAt ?: System.currentTimeMillis()
        var itemToUpdate: AracItem? = null

        val record: AracRecord = when (kind) {
            AracRecordKind.FUEL -> {
                val l = field(litersBox)
                val p = field(priceBox)
                val t = field(totalBox)
                if (l == null || p == null || t == null) {
                    val bad = when {
                        l == null -> litersBox
                        p == null -> priceBox
                        else -> totalBox
                    }
                    showError(fuelError, R.string.arac_rec_err_number, bad)
                    return
                }
                if (l <= 0.0 && t <= 0.0) {
                    showError(fuelError, R.string.arac_rec_err_fuel, litersBox)
                    return
                }
                val cost = when {
                    t > 0.0 -> t
                    l > 0.0 && p > 0.0 -> round2(l * p)
                    else -> 0.0
                }
                AracRecord(
                    id = base?.id ?: 0L, vehicleId = vehicle.id, kind = AracRecordKind.FUEL, date = date,
                    km = km, cost = cost, liters = l, fullTank = fullSwitch.isChecked,
                    note = note, createdAt = createdAt,
                )
            }
            AracRecordKind.SERVICE -> {
                val c = field(costBox)
                if (c == null) {
                    showError(detailError, R.string.arac_rec_err_number, costBox)
                    return
                }
                val item = matchingItem()
                val update = item != null && cardUpdate.visibility == View.VISIBLE && updateSwitch.isChecked
                if (update) itemToUpdate = item
                val itemId = when {
                    update && item != null -> item.id
                    base != null && base.kind == AracRecordKind.SERVICE && base.category == serviceType.id -> base.itemId
                    else -> 0L
                }
                AracRecord(
                    id = base?.id ?: 0L, vehicleId = vehicle.id, kind = AracRecordKind.SERVICE, date = date,
                    km = km, cost = c, category = serviceType.id, itemId = itemId,
                    title = titleBox.text?.toString().orEmpty().trim(), note = note, createdAt = createdAt,
                )
            }
            AracRecordKind.EXPENSE -> {
                val c = field(costBox)
                if (c == null) {
                    showError(detailError, R.string.arac_rec_err_number, costBox)
                    return
                }
                val title = titleBox.text?.toString().orEmpty().trim()
                if (c <= 0.0 && title.isEmpty() && expense == null) {
                    showError(detailError, R.string.arac_rec_err_expense, costBox)
                    return
                }
                AracRecord(
                    id = base?.id ?: 0L, vehicleId = vehicle.id, kind = AracRecordKind.EXPENSE, date = date,
                    km = km, cost = c, category = (expense ?: AracExpense.OTHER).id,
                    title = title, note = note, createdAt = createdAt,
                )
            }
        }

        val toSave = if (record.id > 0L) record else record.copy(id = AracStore.newId(this))
        AracStore.saveRecord(this, toSave)
        itemToUpdate?.let { AracStore.saveItem(this, AracCalc.afterDone(it, date, km)) }
        // The odometer may have gone up, which moves km-based reminders too.
        AracReminders.schedule(this)
        hideKeyboard()
        finish()
    }

    private fun confirmDelete() {
        val r = existing ?: return
        if (dialog?.isShowing == true) return
        hideKeyboard()
        val d = AracDialogs.confirm(
            this,
            getString(R.string.arac_rec_delete_title),
            getString(R.string.arac_rec_delete_message),
            getString(R.string.arac_delete),
            true,
        ) {
            AracStore.deleteRecord(this, r.id)
            AracReminders.schedule(this)
            Toast.makeText(this, R.string.arac_deleted, Toast.LENGTH_SHORT).show()
            finish()
        }
        if (!d.isShowing) d.show()
        dialog = d
    }

    /* ---------------- Errors ---------------- */

    private fun showError(tv: TextView, @StringRes text: Int, focus: EditText?) {
        tv.setText(text)
        show(tv, true, true)
        if (focus != null) focusBox(focus)
        scroll.postDelayed({ ensureVisible(tv) }, 300L)
    }

    private fun hideError(tv: TextView) {
        if (tv.visibility != View.GONE) show(tv, false, false)
    }

    /* ---------------- Numbers ---------------- */

    /** The typed number, or null for an empty / unreadable box. */
    private fun number(box: EditText): Double? =
        AracText.parseNumber(box.text?.toString())?.takeIf { it >= 0.0 }

    /** 0 for an empty box, null for one that can't be read. */
    private fun field(box: EditText): Double? {
        val s = box.text?.toString()?.trim().orEmpty()
        if (s.isEmpty()) return 0.0
        return AracText.parseNumber(s)?.takeIf { it >= 0.0 }
    }

    /** "42,5" (tr) / "42.5" (en): at most [digits] decimals, no grouping, so it reads back the same. */
    private fun plain(v: Double, digits: Int = 2): String =
        NumberFormat.getNumberInstance(AracText.locale(this)).apply {
            isGroupingUsed = false
            minimumFractionDigits = 0
            maximumFractionDigits = digits
        }.format(v)

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    /* ---------------- Focus, keyboard, scrolling ---------------- */

    /** A box's row (so the label and margins stay in view too), or the view itself. */
    private fun rowOf(v: View): View {
        val parent = v.parent
        return if (v is EditText && parent is View && parent !== content) parent else v
    }

    private fun focusBox(box: EditText) {
        box.requestFocus()
        box.setSelection(box.length())
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.showSoftInput(box, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        currentFocus?.clearFocus()
    }

    /** Scrolls so [target] is between the top bar area and the Save pill. */
    private fun ensureVisible(target: View) {
        if (isFinishing || !target.isAttachedToWindow || target.visibility != View.VISIBLE) return
        val r = Rect()
        target.getDrawingRect(r)
        try {
            scroll.offsetDescendantRectToMyCoords(target, r)
        } catch (e: IllegalArgumentException) {
            return
        }
        val scrollLoc = IntArray(2)
        val saveLoc = IntArray(2)
        scroll.getLocationInWindow(scrollLoc)
        save.getLocationInWindow(saveLoc)
        val covered = (scrollLoc[1] + scroll.height - saveLoc[1] + aracDp(14)).coerceAtLeast(0)
        val top = scroll.scrollY + aracDp(12)
        val bottom = scroll.scrollY + scroll.height - covered
        when {
            r.bottom > bottom -> scroll.smoothScrollBy(0, r.bottom - bottom)
            r.top < top -> scroll.smoothScrollBy(0, r.top - top)
        }
    }

    /* ---------------- Small helpers ---------------- */

    private fun pressedBackground(): Drawable = StateListDrawable().apply {
        setEnterFadeDuration(60)
        setExitFadeDuration(240)
        addState(
            intArrayOf(android.R.attr.state_pressed),
            ColorDrawable(aracColor(R.attr.arac_glassPressed, 0x14000000)),
        )
        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    }

    private fun announceAsButton(v: View) {
        ViewCompat.setAccessibilityDelegate(v, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        })
    }
}
