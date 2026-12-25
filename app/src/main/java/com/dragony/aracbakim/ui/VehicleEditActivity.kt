package com.dragony.aracbakim.ui

import android.animation.ObjectAnimator
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.NestedScrollView
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracCalc
import com.dragony.aracbakim.data.AracFuel
import com.dragony.aracbakim.data.AracItem
import com.dragony.aracbakim.data.AracItemType
import com.dragony.aracbakim.data.AracPalette
import com.dragony.aracbakim.data.AracStore
import com.dragony.aracbakim.data.AracVehicle
import com.dragony.aracbakim.data.AracVehicleType
import com.dragony.aracbakim.remind.AracReminders
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Add or edit a vehicle: name, plate, make / model, year, type, fuel, color and the odometer.
 * A new vehicle also gets ready-made reminders (inspection, insurances, MTV, oil change);
 * an existing one can be deleted from the "danger zone" card.
 */
class VehicleEditActivity : AracBaseActivity() {

    companion object {
        const val EXTRA_ID = "vehicle_id"

        /** New vehicle when [id] is null. */
        fun intent(ctx: Context, id: Long? = null): Intent =
            Intent(ctx, VehicleEditActivity::class.java).apply {
                if (id != null) putExtra(EXTRA_ID, id)
            }

        private const val RED = 0xFFFF3B30.toInt()
        private const val CARD_RADIUS = 22f
        private const val BOX_RADIUS = 16f
        private const val MIN_YEAR = 1950
        private const val MAX_KM = 9_999_999
        private val OIL_INTERVALS = listOf(5000, 7500, 10000, 15000)
        private const val DEFAULT_OIL_INTERVAL = 10000

        private const val S_TYPE = "veh_type"
        private const val S_FUEL = "veh_fuel"
        private const val S_COLOR = "veh_color"
        private const val S_DATES = "veh_dates"
        private const val S_SWITCHES = "veh_switches"
        private const val S_OIL_LAST = "veh_oil_last"
        private const val S_OIL_INTERVAL = "veh_oil_interval"
        private const val S_OIL_TOUCHED = "veh_oil_touched"
    }

    /** One ready-made reminder row of the new-vehicle card. */
    private class RemRow(val type: AracItemType, val view: View) {
        val head: View = view.findViewById(R.id.arac_veh_rem_head)
        val sw: AracSwitch = view.findViewById(R.id.arac_veh_rem_switch)
        val sub: TextView = view.findViewById(R.id.arac_veh_rem_sub)
        val detail: View = view.findViewById(R.id.arac_veh_rem_detail)
        val valueRow: View = view.findViewById(R.id.arac_veh_rem_value_row)
        val valueLabel: TextView = view.findViewById(R.id.arac_veh_rem_value_label)
        val value: TextView = view.findViewById(R.id.arac_veh_rem_value)
        val chevron: ImageView = view.findViewById(R.id.arac_veh_rem_chevron)
        val pills: AracFlowLayout = view.findViewById(R.id.arac_veh_rem_pills)
        val note: TextView = view.findViewById(R.id.arac_veh_rem_note)
        var date: LocalDate? = null
    }

    private var original: AracVehicle? = null
    private val isNew: Boolean get() = original == null

    private var type = AracVehicleType.CAR
    private var fuel = AracFuel.GASOLINE
    private var colorIndex = 0

    private lateinit var root: FrameLayout
    private lateinit var scroll: NestedScrollView
    private lateinit var content: LinearLayout
    private lateinit var bottomBar: FrameLayout
    private lateinit var nameBox: EditText
    private lateinit var plateBox: EditText
    private lateinit var modelBox: EditText
    private lateinit var yearBox: EditText
    private lateinit var kmBox: EditText
    private lateinit var kmFrame: View
    private lateinit var nameError: TextView
    private lateinit var yearError: TextView
    private lateinit var kmError: TextView
    private lateinit var kmHint: TextView

    private val typeChips = ArrayList<Pair<AracVehicleType, TextView>>()
    private val fuelChips = ArrayList<Pair<AracFuel, TextView>>()

    // Ready-made reminders (new vehicle only)
    private var inspectionRow: RemRow? = null
    private var trafficRow: RemRow? = null
    private var kaskoRow: RemRow? = null
    private var mtvRow: RemRow? = null
    private var oilRow: RemRow? = null
    private val oilPills = ArrayList<Pair<Int, TextView>>()
    private var oilLastKm: Int? = null
    private var oilInterval = DEFAULT_OIL_INTERVAL
    /** True once the user set the oil switch or its km: the km box no longer turns it on / off. */
    private var oilTouched = false

    private var dialog: Dialog? = null
    private var imeShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra(EXTRA_ID)) {
            val v = AracStore.vehicle(this, intent.getLongExtra(EXTRA_ID, -1L))
            if (v == null) {
                finish()
                return
            }
            original = v
            type = v.type
            fuel = v.fuel
            colorIndex = v.color
        } else {
            // A new vehicle gets the next color in the palette.
            colorIndex = AracStore.vehicles(this).size % AracPalette.colors.size
        }
        restoreState(savedInstanceState)

        setContentView(R.layout.arac_veh_activity)
        root = findViewById(R.id.arac_veh_root)
        scroll = findViewById(R.id.arac_veh_scroll)
        content = findViewById(R.id.arac_veh_content)
        bottomBar = findViewById(R.id.arac_veh_bottom)
        nameBox = findViewById(R.id.arac_veh_name)
        plateBox = findViewById(R.id.arac_veh_plate)
        modelBox = findViewById(R.id.arac_veh_model)
        yearBox = findViewById(R.id.arac_veh_year)
        kmBox = findViewById(R.id.arac_veh_km)
        kmFrame = findViewById(R.id.arac_veh_km_box)
        nameError = findViewById(R.id.arac_veh_name_error)
        yearError = findViewById(R.id.arac_veh_year_error)
        kmError = findViewById(R.id.arac_veh_km_error)
        kmHint = findViewById(R.id.arac_veh_km_hint_line)

        setupInsets()
        setupTopBar()
        listOf(R.id.arac_veh_card_basics, R.id.arac_veh_card_km, R.id.arac_veh_card_reminders, R.id.arac_veh_card_danger)
            .forEach { id ->
                findViewById<View>(id).apply {
                    background = AracGlass.card(this@VehicleEditActivity, CARD_RADIUS)
                    clipToOutline = true
                }
            }

        setupFields()
        buildTypeChips()
        buildFuelChips()
        buildSwatches()

        if (isNew) {
            findViewById<View>(R.id.arac_veh_reminders_block).visibility = View.VISIBLE
            buildReminders(savedInstanceState)
        } else {
            findViewById<View>(R.id.arac_veh_danger_block).visibility = View.VISIBLE
            setupDanger()
        }

        val save = findViewById<TextView>(R.id.arac_veh_save)
        save.background = AracGlass.accentPill(this)
        announceAsButton(save)
        save.aracPressSpring(0.96f)
        save.setOnClickListener { save() }
    }

    override fun onDestroy() {
        dialog?.dismiss()
        dialog = null
        super.onDestroy()
    }

    /* ---------------- State across recreate (rotation, theme change) ---------------- */

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(S_TYPE, type.id)
        outState.putString(S_FUEL, fuel.id)
        outState.putInt(S_COLOR, colorIndex)
        if (isNew) {
            val rows = listOf(inspectionRow, trafficRow, kaskoRow, mtvRow, oilRow)
            outState.putLongArray(S_DATES, rows.map { it?.date?.toEpochDay() ?: Long.MIN_VALUE }.toLongArray())
            outState.putBooleanArray(S_SWITCHES, rows.map { it?.sw?.isChecked == true }.toBooleanArray())
            outState.putInt(S_OIL_LAST, oilLastKm ?: -1)
            outState.putInt(S_OIL_INTERVAL, oilInterval)
            outState.putBoolean(S_OIL_TOUCHED, oilTouched)
        }
    }

    private fun restoreState(s: Bundle?) {
        if (s == null) return
        s.getString(S_TYPE)?.let { type = AracVehicleType.of(it) }
        s.getString(S_FUEL)?.let { fuel = AracFuel.of(it) }
        colorIndex = s.getInt(S_COLOR, colorIndex)
        oilLastKm = s.getInt(S_OIL_LAST, -1).takeIf { it > 0 }
        oilInterval = s.getInt(S_OIL_INTERVAL, DEFAULT_OIL_INTERVAL)
        oilTouched = s.getBoolean(S_OIL_TOUCHED, false)
    }

    /* ---------------- Insets and keyboard ---------------- */

    private fun setupInsets() {
        val side = aracDp(20)
        val saveArea = aracDp(54 + 10 + 12 + 20)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeVisible = ime.bottom > bars.bottom
            val bottomInset = maxOf(ime.bottom, bars.bottom)

            // The Save pill rides on top of the keyboard / navigation bar.
            bottomBar.setPadding(bars.left + side, aracDp(10), bars.right + side, bottomInset + aracDp(12))

            // The scroll area ends at the keyboard, so the focused field can be scrolled into view.
            val lp = scroll.layoutParams as FrameLayout.LayoutParams
            val margin = if (imeVisible) ime.bottom else 0
            if (lp.bottomMargin != margin) {
                lp.bottomMargin = margin
                scroll.layoutParams = lp
            }
            content.setPadding(
                bars.left + side, bars.top, bars.right + side,
                saveArea + if (imeVisible) 0 else bars.bottom,
            )

            if (imeVisible != imeShown) {
                imeShown = imeVisible
                if (imeVisible) scroll.postDelayed({ currentFocus?.let { revealFor(it) } }, 80L)
            }
            insets
        }
    }

    /** Scrolls so [v] sits fully above the Save pill (and below the top edge). */
    private fun reveal(v: View) {
        if (isFinishing || isDestroyed) return
        val r = Rect(0, 0, v.width, v.height)
        try {
            content.offsetDescendantRectToMyCoords(v, r)
        } catch (e: IllegalArgumentException) {
            return
        }
        val covered = (scroll.bottom - bottomBar.top).coerceAtLeast(0)
        val viewport = scroll.height - covered
        if (viewport <= 0) return
        val top = scroll.scrollY
        val gap = aracDp(16)
        val target = when {
            r.bottom + gap > top + viewport -> r.bottom + gap - viewport
            r.top - gap < top -> r.top - gap
            else -> return
        }
        scroll.smoothScrollTo(0, target.coerceAtLeast(0))
    }

    /** The block to keep visible while [focused] has focus (the box with its error line). */
    private fun revealFor(focused: View) {
        val target: View = when (focused.id) {
            R.id.arac_veh_km -> findViewById(R.id.arac_veh_card_km)
            R.id.arac_veh_name -> if (nameError.visibility == View.VISIBLE) nameError else nameBox
            R.id.arac_veh_year -> if (yearError.visibility == View.VISIBLE) yearError else yearBox
            else -> focused
        }
        reveal(target)
    }

    private fun showKeyboard(box: EditText) {
        box.requestFocus()
        box.post {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.showSoftInput(box, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard() {
        val f = currentFocus ?: return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(f.windowToken, 0)
        f.clearFocus()
    }

    /* ---------------- Top bar ---------------- */

    private fun setupTopBar() {
        val back = findViewById<ImageView>(R.id.arac_veh_back)
        back.background = AracGlass.circle(this)
        back.aracPressSpring()
        back.setOnClickListener { finish() }
        val titleRes = if (isNew) R.string.arac_veh_title_new else R.string.arac_veh_title_edit
        findViewById<TextView>(R.id.arac_veh_title).setText(titleRes)
        setTitle(titleRes)
    }

    /* ---------------- Text fields ---------------- */

    /** Upper-cases plate letters without the Turkish dotted İ (plates use plain I). */
    private val upperFilter = InputFilter { source, start, end, _, _, _ ->
        val sub = source.subSequence(start, end).toString()
        val up = sub.uppercase(Locale.ROOT).replace('İ', 'I')
        if (up == sub || up.length != sub.length) {
            null
        } else if (source is Spanned) {
            val sp = SpannableString(up)
            TextUtils.copySpansFrom(source, start, end, null, sp, 0)
            sp
        } else {
            up
        }
    }

    private fun boxBackground(focused: Boolean): Drawable {
        val glass = AracGlass.card(this, BOX_RADIUS)
        if (!focused) return glass
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = aracDpf(BOX_RADIUS)
            setColor(Color.TRANSPARENT)
            setStroke(aracDp(2), aracAlpha(aracColor(R.attr.arac_accent, Color.BLUE), 0.85f))
        }
        return LayerDrawable(arrayOf(glass, ring))
    }

    private fun setupFields() {
        val boxes = listOf(nameBox, plateBox, modelBox, yearBox)
        boxes.forEach { box -> box.background = boxBackground(false) }
        kmFrame.background = boxBackground(false)

        plateBox.filters = plateBox.filters + upperFilter

        original?.let { v ->
            nameBox.setText(v.name)
            plateBox.setText(v.plate)
            modelBox.setText(v.model)
            if (v.year > 0) yearBox.setText(v.year.toString())
            if (v.km > 0) kmBox.setText(v.km.toString())
        }

        (boxes + kmBox).forEach { box ->
            box.setOnFocusChangeListener { v, has ->
                if (v === kmBox) kmFrame.background = boxBackground(has)
                else v.background = boxBackground(has)
                if (has) scroll.postDelayed({ if (v.hasFocus()) revealFor(v) }, 260L)
            }
        }

        nameBox.addTextChangedListener(afterChange { hideError(nameError) })
        yearBox.addTextChangedListener(afterChange { hideError(yearError) })
        kmBox.addTextChangedListener(afterChange {
            hideError(kmError)
            refreshKmHint()
            if (isNew) {
                val row = oilRow
                if (row != null && !oilTouched) row.sw.setChecked(typedKm() != null, true)
                refreshOil(true)
            }
        })
        refreshKmHint()

        kmFrame.setOnClickListener { showKeyboard(kmBox) }
        kmBox.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard()
                true
            } else {
                false
            }
        }
    }

    private fun afterChange(block: () -> Unit): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) = block()
    }

    /** The odometer value typed so far (null when empty, not a whole number or 0). */
    private fun typedKm(): Int? {
        val t = kmBox.text?.toString()?.trim().orEmpty()
        if (t.isEmpty() || !t.all { it.isDigit() }) return null
        return t.toIntOrNull()?.takeIf { it in 1..MAX_KM }
    }

    /** "124.580 km" under the box while typing, a short help line while empty. */
    private fun refreshKmHint() {
        val km = typedKm()
        if (km != null) {
            kmHint.text = AracText.km(this, km)
            kmHint.setTextColor(aracColor(R.attr.arac_accent, Color.BLUE))
            kmHint.typeface = aracFont(R.font.inter_semibold)
        } else {
            kmHint.setText(R.string.arac_veh_km_help)
            kmHint.setTextColor(aracColor(R.attr.arac_textMuted, Color.GRAY))
            kmHint.typeface = aracFont(R.font.inter_regular)
        }
    }

    private fun hideError(tv: TextView) {
        if (tv.visibility != View.GONE) tv.visibility = View.GONE
    }

    private fun showError(tv: TextView, box: EditText, message: String) {
        tv.text = message
        tv.visibility = View.VISIBLE
        showKeyboard(box)
        val shaken: View = if (box === kmBox) kmFrame else box
        ObjectAnimator.ofFloat(shaken, View.TRANSLATION_X, 0f, 14f, -12f, 9f, -6f, 3f, 0f)
            .setDuration(380L)
            .start()
        scroll.postDelayed({ reveal(tv) }, 120L)
    }

    /* ---------------- Type, fuel, color ---------------- */

    private fun buildTypeChips() {
        val flow = findViewById<AracFlowLayout>(R.id.arac_veh_types)
        flow.removeAllViews()
        typeChips.clear()
        AracVehicleType.entries.forEach { t ->
            val chip = AracChips.make(this, t.emoji + "  " + AracText.vehicleTypeName(this, t), 40)
            chip.contentDescription = AracText.vehicleTypeName(this, t)
            chip.setOnClickListener {
                type = t
                styleTypeChips()
            }
            typeChips += t to chip
            flow.addView(chip)
        }
        styleTypeChips()
    }

    private fun styleTypeChips() {
        typeChips.forEach { (t, chip) -> AracChips.style(chip, t == type) }
    }

    private fun buildFuelChips() {
        val flow = findViewById<AracFlowLayout>(R.id.arac_veh_fuels)
        flow.removeAllViews()
        fuelChips.clear()
        AracFuel.entries.forEach { f ->
            val chip = AracChips.make(this, AracText.fuelName(this, f), 40)
            chip.setOnClickListener {
                fuel = f
                styleFuelChips()
            }
            fuelChips += f to chip
            flow.addView(chip)
        }
        styleFuelChips()
    }

    private fun styleFuelChips() {
        fuelChips.forEach { (f, chip) -> AracChips.style(chip, f == fuel) }
    }

    private fun buildSwatches() {
        val row = findViewById<LinearLayout>(R.id.arac_veh_colors)
        row.removeAllViews()
        val size = aracDp(34)
        val count = AracPalette.colors.size
        val current = ((colorIndex % count) + count) % count
        for (i in 0 until count) {
            val c = AracPalette.color(i)
            val selected = i == current
            val cell = FrameLayout(this)
            cell.layoutParams = LinearLayout.LayoutParams(0, aracDp(46), 1f)

            val dot = FrameLayout(this)
            dot.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            val fill = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
                setStroke(aracDp(1), 0x33FFFFFF)
            }
            dot.background = if (selected) {
                val ring = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(aracDp(2), c)
                }
                LayerDrawable(arrayOf<Drawable>(ring, fill)).apply {
                    val inset = aracDp(4)
                    setLayerInset(1, inset, inset, inset, inset)
                }
            } else {
                LayerDrawable(arrayOf<Drawable>(fill)).apply {
                    val inset = aracDp(3)
                    setLayerInset(0, inset, inset, inset, inset)
                }
            }
            if (selected) {
                val tick = ImageView(this)
                tick.layoutParams = FrameLayout.LayoutParams(aracDp(15), aracDp(15), Gravity.CENTER)
                tick.setImageResource(R.drawable.arac_ic_tick)
                tick.imageTintList = ColorStateList.valueOf(Color.WHITE)
                tick.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                dot.addView(tick)
            }
            val name = getString(R.string.arac_veh_color_n, i + 1)
            dot.contentDescription = if (selected) getString(R.string.arac_selected, name) else name
            dot.isSelected = selected
            dot.isClickable = true
            dot.isFocusable = true
            announceAsButton(dot)
            dot.aracPressSpring(0.86f)
            dot.setOnClickListener {
                if (colorIndex == i) return@setOnClickListener
                colorIndex = i
                buildSwatches()
            }
            cell.addView(dot)
            row.addView(cell)
        }
    }

    /* ---------------- Ready-made reminders (new vehicle) ---------------- */

    private fun buildReminders(saved: Bundle?) {
        val card = findViewById<LinearLayout>(R.id.arac_veh_card_reminders)
        card.removeAllViews()
        val inspection = addRemRow(card, AracItemType.INSPECTION, R.id.arac_veh_sw_inspection)
        val traffic = addRemRow(card, AracItemType.TRAFFIC_INSURANCE, R.id.arac_veh_sw_traffic)
        val kasko = addRemRow(card, AracItemType.KASKO, R.id.arac_veh_sw_kasko)
        val mtv = addRemRow(card, AracItemType.MTV, R.id.arac_veh_sw_mtv)
        val oil = addRemRow(card, AracItemType.OIL, R.id.arac_veh_sw_oil)
        inspectionRow = inspection
        trafficRow = traffic
        kaskoRow = kasko
        mtvRow = mtv
        oilRow = oil

        // Defaults: dates off until one is picked, MTV on, oil on once a km is known.
        val rows = listOf(inspection, traffic, kasko, mtv, oil)
        val dates = saved?.getLongArray(S_DATES)
        val switches = saved?.getBooleanArray(S_SWITCHES)
        rows.forEachIndexed { i, row ->
            val day = dates?.getOrNull(i) ?: Long.MIN_VALUE
            row.date = if (day == Long.MIN_VALUE) null else LocalDate.ofEpochDay(day)
            val on = switches?.getOrNull(i) ?: when (row.type) {
                AracItemType.MTV -> true
                AracItemType.OIL -> oilLastKm != null || typedKm() != null
                else -> false
            }
            val needsDate = row.type == AracItemType.INSPECTION ||
                row.type == AracItemType.TRAFFIC_INSURANCE || row.type == AracItemType.KASKO
            row.sw.setChecked(on && (!needsDate || row.date != null), false)
        }

        setupDateRow(inspection, R.string.arac_veh_inspection_title)
        setupDateRow(traffic, R.string.arac_veh_traffic_title)
        setupDateRow(kasko, R.string.arac_veh_kasko_title)
        setupMtvRow(mtv)
        setupOilRow(oil)
    }

    private fun addRemRow(card: LinearLayout, t: AracItemType, switchId: Int): RemRow {
        if (card.childCount > 0) card.addView(hairline(66))
        val v = layoutInflater.inflate(R.layout.arac_veh_item_reminder, card, false)
        val row = RemRow(t, v)
        val name = AracText.itemTypeName(this, t)
        v.findViewById<View>(R.id.arac_veh_rem_tile).background = AracGlass.iconTile(this, t.color, 11f)
        v.findViewById<TextView>(R.id.arac_veh_rem_emoji).text = t.emoji
        v.findViewById<TextView>(R.id.arac_veh_rem_title).text = name
        row.sw.id = switchId
        row.sw.contentDescription = name
        row.valueRow.background = AracGlass.pill(this)
        row.chevron.imageTintList = ColorStateList.valueOf(aracColor(R.attr.arac_textMuted, Color.GRAY))
        row.head.background = pressedBackground()
        row.head.aracPressSpring(0.98f)
        row.head.setOnClickListener { row.sw.performClick() }
        // TalkBack goes to the texts and the switch itself, not the row.
        row.head.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        card.addView(v)
        return row
    }

    /** Shows / hides the value row under a reminder, with a short layout animation. */
    private fun setDetail(row: RemRow, show: Boolean, animate: Boolean) {
        val now = row.detail.visibility == View.VISIBLE
        if (now == show) return
        if (animate) TransitionManager.beginDelayedTransition(content, AutoTransition().setDuration(220L))
        row.detail.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun capitalized(s: String): String =
        s.replaceFirstChar { if (it.isLowerCase()) it.titlecase(AracText.locale(this)) else it.toString() }

    private fun setupDateRow(row: RemRow, @StringRes dialogTitle: Int) {
        row.valueLabel.setText(R.string.arac_veh_end_date)
        makeTappable(row.valueRow) { pickDate(row, dialogTitle) }
        row.sw.onCheckedChange = { on ->
            if (on && row.date == null) {
                // Nothing to remind about without a date: ask for it, the switch turns on once picked.
                row.sw.setChecked(false, true)
                pickDate(row, dialogTitle)
            } else {
                refreshDateRow(row, true)
            }
        }
        refreshDateRow(row, false)
    }

    private fun refreshDateRow(row: RemRow, animate: Boolean) {
        val d = row.date
        val on = row.sw.isChecked && d != null
        val every = capitalized(AracText.everyMonths(this, row.type.months))
        row.sub.text = if (on && d != null) {
            every + " · " + AracText.relative(this, ChronoUnit.DAYS.between(LocalDate.now(), d))
        } else {
            getString(R.string.arac_veh_rem_pick_date)
        }
        row.value.text = if (d != null) AracText.date(this, d) else ""
        row.valueRow.contentDescription =
            getString(R.string.arac_veh_end_date) + (if (d != null) ", " + AracText.date(this, d) else "")
        setDetail(row, on, animate)
    }

    private fun pickDate(row: RemRow, @StringRes title: Int) {
        if (dialog?.isShowing == true) return
        hideKeyboard()
        val d = AracDialogs.dateInput(this, getString(title), row.date, allowClear = true) { picked ->
            row.date = picked
            row.sw.setChecked(picked != null, true)
            refreshDateRow(row, true)
        }
        if (!d.isShowing) d.show()
        dialog = d
    }

    private fun setupMtvRow(row: RemRow) {
        row.sub.setText(R.string.arac_veh_mtv_sub)
        row.valueLabel.setText(R.string.arac_veh_mtv_next)
        row.value.text = AracText.date(this, AracCalc.nextMtvDate())
        row.chevron.visibility = View.GONE
        row.valueRow.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        row.valueRow.contentDescription =
            getString(R.string.arac_veh_mtv_next) + ", " + AracText.date(this, AracCalc.nextMtvDate())
        row.sw.onCheckedChange = { on -> setDetail(row, on, true) }
        setDetail(row, row.sw.isChecked, false)
    }

    private fun setupOilRow(row: RemRow) {
        row.valueLabel.setText(R.string.arac_veh_oil_last)
        makeTappable(row.valueRow) { pickOilKm() }

        row.pills.visibility = View.VISIBLE
        row.pills.removeAllViews()
        oilPills.clear()
        OIL_INTERVALS.forEach { km ->
            val chip = AracChips.make(this, AracText.km(this, km), 36)
            chip.setOnClickListener {
                oilInterval = km
                oilTouched = true
                refreshOil(true)
            }
            oilPills += km to chip
            row.pills.addView(chip)
        }
        row.note.visibility = View.VISIBLE

        row.sw.onCheckedChange = { on ->
            oilTouched = true
            if (on && oilLastKm == null && typedKm() == null) {
                // The reminder needs a km to count from: ask for the last oil change.
                row.sw.setChecked(false, true)
                pickOilKm()
            } else {
                refreshOil(true)
            }
        }
        refreshOil(false)
    }

    private fun refreshOil(animate: Boolean) {
        val row = oilRow ?: return
        row.sub.text = capitalized(AracText.everyKm(this, oilInterval))
        val last = oilLastKm
        row.value.text = if (last != null) AracText.km(this, last) else getString(R.string.arac_veh_oil_not_set)
        row.valueRow.contentDescription = getString(R.string.arac_veh_oil_last) + ", " + row.value.text
        oilPills.forEach { (km, chip) ->
            val on = km == oilInterval
            AracChips.style(chip, on)
            val label = AracText.km(this, km)
            chip.contentDescription = if (on) getString(R.string.arac_selected, label) else label
        }
        val base = last ?: typedKm()
        row.note.text = if (base != null) {
            getString(R.string.arac_veh_oil_next, AracText.km(this, base + oilInterval))
        } else {
            getString(R.string.arac_veh_oil_next_unknown)
        }
        setDetail(row, row.sw.isChecked, animate)
    }

    private fun pickOilKm() {
        if (dialog?.isShowing == true) return
        hideKeyboard()
        val cur = typedKm()
        val presets: List<Double> = if (cur != null) {
            (listOf(cur) + listOf(2500, 5000, 7500).map { ((cur - it) / 100) * 100 })
                .filter { it > 0 }
                .distinct()
                .map { it.toDouble() }
        } else {
            listOf(20000.0, 50000.0, 100000.0, 150000.0)
        }
        val d = AracDialogs.numberInput(
            this,
            getString(R.string.arac_veh_oil_last_title),
            getString(R.string.arac_veh_oil_last_msg),
            initial = oilLastKm?.toDouble(),
            decimals = 0,
            suffix = getString(R.string.arac_km_unit),
            presets = presets,
            presetLabel = { AracText.km(this, it.roundToInt()) },
            min = 0.0,
            max = MAX_KM.toDouble(),
            allowEmpty = true,
        ) { value ->
            oilLastKm = value?.roundToInt()?.takeIf { it > 0 }
            oilTouched = true
            oilRow?.sw?.setChecked(oilLastKm != null || typedKm() != null, true)
            refreshOil(true)
        }
        if (!d.isShowing) d.show()
        dialog = d
    }

    /** The reminders the user switched on, for the new vehicle [v]. */
    private fun createReminders(v: AracVehicle) {
        listOfNotNull(inspectionRow, trafficRow, kaskoRow).forEach { row ->
            val d = row.date
            if (row.sw.isChecked && d != null) {
                AracStore.saveItem(
                    this,
                    AracItem(
                        id = AracStore.newId(this),
                        vehicleId = v.id,
                        type = row.type,
                        intervalMonths = if (row.type == AracItemType.INSPECTION) 24 else 12,
                        intervalKm = 0,
                        dueDate = d,
                        fixed = true,
                    ),
                )
            }
        }
        if (mtvRow?.sw?.isChecked == true) {
            AracStore.saveItem(
                this,
                AracItem(
                    id = AracStore.newId(this),
                    vehicleId = v.id,
                    type = AracItemType.MTV,
                    intervalMonths = 6,
                    intervalKm = 0,
                    dueDate = AracCalc.nextMtvDate(),
                    fixed = true,
                ),
            )
        }
        if (oilRow?.sw?.isChecked == true) {
            val last = oilLastKm
            val base = last ?: v.km.takeIf { it > 0 }
            if (base != null) {
                AracStore.saveItem(
                    this,
                    AracItem(
                        id = AracStore.newId(this),
                        vehicleId = v.id,
                        type = AracItemType.OIL,
                        intervalMonths = AracItemType.OIL.months,
                        intervalKm = oilInterval,
                        dueKm = base + oilInterval,
                        lastKm = last ?: 0,
                        fixed = false,
                    ),
                )
            }
        }
    }

    /* ---------------- Danger zone (existing vehicle) ---------------- */

    private fun setupDanger() {
        findViewById<View>(R.id.arac_veh_delete_tile).background = GradientDrawable().apply {
            cornerRadius = aracDpf(9f)
            setColor(RED)
        }
        makeTappable(findViewById(R.id.arac_veh_delete)) { confirmDelete() }
    }

    private fun confirmDelete() {
        val v = original ?: return
        if (dialog?.isShowing == true) return
        hideKeyboard()
        val d = AracDialogs.confirm(
            this,
            getString(R.string.arac_veh_delete_title, v.name),
            getString(R.string.arac_veh_delete_message),
            getString(R.string.arac_delete),
            destructive = true,
        ) {
            AracStore.deleteVehicle(this, v.id)
            AracReminders.schedule(this)
            finish()
        }
        if (!d.isShowing) d.show()
        dialog = d
    }

    /* ---------------- Saving ---------------- */

    private fun cleanText(box: EditText): String =
        box.text?.toString().orEmpty().trim().replace(Regex("\\s+"), " ")

    private fun save() {
        hideError(nameError)
        hideError(yearError)
        hideError(kmError)

        val name = cleanText(nameBox)
        if (name.isEmpty()) {
            showError(nameError, nameBox, getString(R.string.arac_veh_name_error))
            return
        }

        val maxYear = LocalDate.now().year + 1
        val yearText = yearBox.text?.toString()?.trim().orEmpty()
        var year = 0
        if (yearText.isNotEmpty()) {
            val y = if (yearText.all { it.isDigit() }) yearText.toIntOrNull() else null
            if (y == null || y < MIN_YEAR || y > maxYear) {
                showError(yearError, yearBox, getString(R.string.arac_veh_year_error, MIN_YEAR, maxYear))
                return
            }
            year = y
        }

        val kmText = kmBox.text?.toString()?.trim().orEmpty()
        var km: Int? = null
        if (kmText.isNotEmpty()) {
            val k = if (kmText.all { it.isDigit() }) kmText.toIntOrNull() else null
            if (k == null || k < 0 || k > MAX_KM) {
                showError(kmError, kmBox, getString(R.string.arac_veh_km_error))
                return
            }
            km = k
        }

        if (isNew && oilRow?.sw?.isChecked == true && oilLastKm == null && (km == null || km <= 0)) {
            showError(kmError, kmBox, getString(R.string.arac_veh_km_needed_oil))
            return
        }

        val plate = cleanText(plateBox).uppercase(Locale.ROOT).replace('İ', 'I')
        val model = cleanText(modelBox)
        val old = original
        if (old == null) {
            var v = AracVehicle(
                id = AracStore.newId(this),
                name = name,
                plate = plate,
                model = model,
                year = year,
                type = type,
                fuel = fuel,
                color = colorIndex,
            )
            if (km != null && km > 0) v = AracCalc.withKm(v, km)
            AracStore.saveVehicle(this, v)
            createReminders(v)
            AracStore.setSelected(this, v.id)
        } else {
            var v = old.copy(
                name = name,
                plate = plate,
                model = model,
                year = year,
                type = type,
                fuel = fuel,
                color = colorIndex,
            )
            if (km != null && km != old.km) v = AracCalc.withKm(v, km)
            AracStore.saveVehicle(this, v)
        }
        AracReminders.schedule(this)
        hideKeyboard()
        finish()
    }

    /* ---------------- Small helpers ---------------- */

    private fun hairline(startDp: Int): View {
        val line = View(this)
        val h = (resources.displayMetrics.density * 0.6f).roundToInt().coerceAtLeast(1)
        line.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h).apply {
            marginStart = aracDp(startDp)
        }
        line.setBackgroundColor(aracAlpha(aracColor(R.attr.arac_textPrimary, Color.BLACK), 0.10f))
        line.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        return line
    }

    private fun pressedBackground(): Drawable = StateListDrawable().apply {
        setEnterFadeDuration(60)
        setExitFadeDuration(240)
        addState(
            intArrayOf(android.R.attr.state_pressed),
            ColorDrawable(aracColor(R.attr.arac_glassPressed, 0x14000000)),
        )
        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    }

    /** Pill or row action: spring, TalkBack reads it as a button. Keeps a glass background if set. */
    private fun makeTappable(v: View, onTap: () -> Unit) {
        if (v.background == null) v.background = pressedBackground()
        v.isClickable = true
        v.isFocusable = true
        announceAsButton(v)
        v.aracPressSpring(0.97f)
        v.setOnClickListener { onTap() }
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
