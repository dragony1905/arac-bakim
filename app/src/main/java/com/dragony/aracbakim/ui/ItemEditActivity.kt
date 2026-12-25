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
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.NestedScrollView
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracCalc
import com.dragony.aracbakim.data.AracItem
import com.dragony.aracbakim.data.AracItemType
import com.dragony.aracbakim.data.AracLevel
import com.dragony.aracbakim.data.AracPrefs
import com.dragony.aracbakim.data.AracRecord
import com.dragony.aracbakim.data.AracRecordKind
import com.dragony.aracbakim.data.AracStore
import com.dragony.aracbakim.data.AracVehicle
import com.dragony.aracbakim.remind.AracReminders
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Adds or edits one reminder ([AracItem]) of a vehicle: type, name, next date and / or km,
 * repeat intervals, last time done, when to remind and a note. An existing reminder also shows
 * its status (ring), a "Mark as done" button with a small sheet, and its past records.
 */
class ItemEditActivity : AracBaseActivity() {

    companion object {
        const val EXTRA_ID = "item_id"
        const val EXTRA_VEHICLE = "vehicle_id"
        const val EXTRA_TYPE = "type"

        fun intent(ctx: Context, vehicleId: Long, itemId: Long? = null, type: AracItemType? = null): Intent =
            Intent(ctx, ItemEditActivity::class.java).apply {
                putExtra(EXTRA_VEHICLE, vehicleId)
                if (itemId != null) putExtra(EXTRA_ID, itemId)
                if (type != null) putExtra(EXTRA_TYPE, type.id)
            }

        private const val S_TYPE = "s_type"
        private const val S_DUE = "s_due"
        private const val S_MONTHS = "s_months"
        private const val S_KM = "s_km"
        private const val S_LAST = "s_last"
        private const val S_FIXED = "s_fixed"
        private const val S_DAYS = "s_days"
        private const val S_REMIND_KM = "s_remind_km"
        private const val S_AUTO_DUE = "s_auto_due"
        private const val NO_DAY = Long.MIN_VALUE

        private const val CARD_RADIUS = 24f
        private val RED = 0xFFEF4444.toInt()
        private val MONTH_PILLS = listOf(0, 6, 12, 24)
        private val KM_PILLS = listOf(0, 5000, 10000, 15000, 20000)
        private val REMIND_KM_PILLS = listOf(500, 1000, 2000)
    }

    private lateinit var vehicle: AracVehicle
    private var item: AracItem? = null
    private var perDay: Double? = null
    private var ready = false

    // Form state (the EditTexts keep their own text).
    private var type: AracItemType = AracItemType.OIL
    private var dueDate: LocalDate? = null
    private var intervalMonths = 0
    private var intervalKm = 0
    private var lastDate: LocalDate? = null
    private var fixed = false
    private val remindDays = mutableSetOf<Int>()
    private var remindKm = AracItem.DEFAULT_REMIND_KM
    /** The due date was filled in by choosing a type (MTV), not by the user. */
    private var autoDue = false

    private lateinit var scroll: NestedScrollView
    private lateinit var bottomBar: FrameLayout
    private lateinit var titleBox: EditText
    private lateinit var dueKmBox: EditText
    private lateinit var lastKmBox: EditText
    private lateinit var noteBox: EditText
    private lateinit var typesFlow: AracFlowLayout
    private lateinit var repeatFlow: AracFlowLayout
    private lateinit var kmFlow: AracFlowLayout
    private lateinit var remindFlow: AracFlowLayout
    private lateinit var remindKmFlow: AracFlowLayout
    private lateinit var dueDateValue: TextView
    private lateinit var dueDateSub: TextView
    private lateinit var lastDateValue: TextView
    private lateinit var fixedSwitch: AracSwitch
    private lateinit var fixedHint: TextView
    private lateinit var kmInfo: TextView
    private lateinit var fillKm: TextView
    private lateinit var titleError: TextView
    private lateinit var dueError: TextView

    private var topInset = 0
    private var bottomInset = 0
    private val dialogs = ArrayList<Dialog>()
    private var doneDialog: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val itemId = intent.getLongExtra(EXTRA_ID, 0L)
        val existing = if (itemId != 0L) AracStore.item(this, itemId) else null
        if (itemId != 0L && existing == null) {
            finish()
            return
        }
        val vehicleId = existing?.vehicleId ?: intent.getLongExtra(EXTRA_VEHICLE, 0L)
        val v = AracStore.vehicle(this, vehicleId)
        if (v == null) {
            finish()
            return
        }
        vehicle = v
        item = existing
        perDay = AracCalc.kmPerDay(v, AracStore.records(this))

        setContentView(R.layout.arac_item_activity)
        bindViews()
        setUpInsets()
        styleSurfaces()

        // Starting values: the saved reminder, the type's defaults, or what was on screen before a rotation.
        if (existing != null) {
            type = existing.type
            dueDate = existing.dueDate
            intervalMonths = existing.intervalMonths
            intervalKm = existing.intervalKm
            lastDate = existing.lastDate
            fixed = existing.fixed
            remindDays.addAll(existing.remindDays)
            remindKm = existing.remindKm
        } else {
            val extra = intent.getStringExtra(EXTRA_TYPE)
            type = if (extra.isNullOrBlank()) AracItemType.OIL else AracItemType.of(extra)
            applyTypeDefaults()
            remindDays.addAll(AracItem.DEFAULT_REMIND_DAYS)
        }
        if (savedInstanceState != null) {
            restoreState(savedInstanceState)
        } else if (existing != null) {
            titleBox.setText(existing.title)
            if (existing.dueKm > 0) dueKmBox.setText(existing.dueKm.toString())
            if (existing.lastKm > 0) lastKmBox.setText(existing.lastKm.toString())
            noteBox.setText(existing.note)
        }

        findViewById<TextView>(R.id.arac_item_heading)
            .setText(if (existing == null) R.string.arac_item_new_title else R.string.arac_item_edit_title)
        findViewById<TextView>(R.id.arac_item_vehicle).text =
            vehicle.type.emoji + "  " + vehicle.name

        setUpTopAndBottom()
        setUpRows()
        setUpEditTexts()

        renderTypes()
        renderTitleHint()
        renderDueDate()
        renderRepeat()
        renderFixed()
        renderKmInterval()
        renderKmInfo()
        renderLastDate()
        renderRemind()

        if (existing != null) {
            findViewById<View>(R.id.arac_item_hero_box).visibility = View.VISIBLE
            findViewById<View>(R.id.arac_item_card_delete).visibility = View.VISIBLE
            renderHero(animate = savedInstanceState == null)
            renderHistory()
        }
        ready = true
    }

    override fun onResume() {
        super.onResume()
        if (!ready) return
        val id = item?.id ?: return
        // A record may have been edited from the history list.
        val stored = AracStore.item(this, id) ?: return
        item = stored
        AracStore.vehicle(this, vehicle.id)?.let { vehicle = it }
        perDay = AracCalc.kmPerDay(vehicle, AracStore.records(this))
        renderHero(animate = false)
        renderHistory()
        renderKmInfo()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!ready) return
        outState.putString(S_TYPE, type.id)
        outState.putLong(S_DUE, dueDate?.toEpochDay() ?: NO_DAY)
        outState.putInt(S_MONTHS, intervalMonths)
        outState.putInt(S_KM, intervalKm)
        outState.putLong(S_LAST, lastDate?.toEpochDay() ?: NO_DAY)
        outState.putBoolean(S_FIXED, fixed)
        outState.putIntArray(S_DAYS, remindDays.sorted().toIntArray())
        outState.putInt(S_REMIND_KM, remindKm)
        outState.putBoolean(S_AUTO_DUE, autoDue)
    }

    private fun restoreState(s: Bundle) {
        s.getString(S_TYPE)?.let { type = AracItemType.of(it) }
        dueDate = s.getLong(S_DUE, NO_DAY).takeIf { it != NO_DAY }?.let { LocalDate.ofEpochDay(it) }
        intervalMonths = s.getInt(S_MONTHS, intervalMonths)
        intervalKm = s.getInt(S_KM, intervalKm)
        lastDate = s.getLong(S_LAST, NO_DAY).takeIf { it != NO_DAY }?.let { LocalDate.ofEpochDay(it) }
        fixed = s.getBoolean(S_FIXED, fixed)
        s.getIntArray(S_DAYS)?.let { arr ->
            remindDays.clear()
            remindDays.addAll(arr.toList())
        }
        remindKm = s.getInt(S_REMIND_KM, remindKm)
        autoDue = s.getBoolean(S_AUTO_DUE, false)
    }

    override fun onDestroy() {
        dialogs.forEach {
            it.setOnDismissListener(null)
            if (it.isShowing) it.dismiss()
        }
        dialogs.clear()
        doneDialog = null
        super.onDestroy()
    }

    /* ---------------- Setup ---------------- */

    private fun bindViews() {
        scroll = findViewById(R.id.arac_item_scroll)
        bottomBar = findViewById(R.id.arac_item_bottom)
        titleBox = findViewById(R.id.arac_item_title)
        dueKmBox = findViewById(R.id.arac_item_due_km)
        lastKmBox = findViewById(R.id.arac_item_last_km)
        noteBox = findViewById(R.id.arac_item_note)
        typesFlow = findViewById(R.id.arac_item_types)
        repeatFlow = findViewById(R.id.arac_item_repeat_flow)
        kmFlow = findViewById(R.id.arac_item_km_flow)
        remindFlow = findViewById(R.id.arac_item_remind_flow)
        remindKmFlow = findViewById(R.id.arac_item_remind_km_flow)
        dueDateValue = findViewById(R.id.arac_item_due_date)
        dueDateSub = findViewById(R.id.arac_item_due_date_sub)
        lastDateValue = findViewById(R.id.arac_item_last_date)
        fixedSwitch = findViewById(R.id.arac_item_fixed)
        fixedHint = findViewById(R.id.arac_item_fixed_hint)
        kmInfo = findViewById(R.id.arac_item_km_info)
        fillKm = findViewById(R.id.arac_item_fill_km)
        titleError = findViewById(R.id.arac_item_title_error)
        dueError = findViewById(R.id.arac_item_error)
    }

    /** Status / navigation bars and the keyboard: the content scrolls under them, Save stays above. */
    private fun setUpInsets() {
        val content = findViewById<LinearLayout>(R.id.arac_item_content)
        val side = aracDp(20)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.arac_item_root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottom = maxOf(bars.bottom, ime.bottom)
            val imeChanged = bottom != bottomInset
            topInset = bars.top
            bottomInset = bottom
            content.setPadding(bars.left + side, bars.top, bars.right + side, bottom + aracDp(16 + 54 + 12 + 28))
            bottomBar.setPadding(bars.left + side, aracDp(16), bars.right + side, bottom + aracDp(12))
            if (imeChanged && ime.bottom > 0) scroll.postDelayed({ keepFocusVisible() }, 120L)
            insets
        }
    }

    private fun styleSurfaces() {
        listOf(
            R.id.arac_item_hero,
            R.id.arac_item_card_type,
            R.id.arac_item_card_name,
            R.id.arac_item_card_date,
            R.id.arac_item_card_km,
            R.id.arac_item_card_last,
            R.id.arac_item_card_remind,
            R.id.arac_item_card_note,
            R.id.arac_item_card_delete,
        ).forEach { id ->
            findViewById<View>(id).apply {
                background = AracGlass.card(this@ItemEditActivity, CARD_RADIUS)
                clipToOutline = true
            }
        }
        listOf(R.id.arac_item_due_km_box, R.id.arac_item_last_km_box).forEach { id ->
            findViewById<View>(id).background = AracGlass.pill(this)
        }
        colorHairlines(findViewById(R.id.arac_item_content))

        // Soft fade behind the floating Save pill so the content scrolling under it stays readable.
        val bg = aracColor(android.R.attr.colorBackground, Color.WHITE)
        bottomBar.background = GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(aracAlpha(bg, 0.94f), aracAlpha(bg, 0.7f), aracAlpha(bg, 0f)),
        )
    }

    private fun colorHairlines(group: ViewGroup) {
        val color = aracAlpha(aracColor(R.attr.arac_textPrimary, Color.BLACK), 0.10f)
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (c.tag == "hairline") c.setBackgroundColor(color)
            if (c is ViewGroup) colorHairlines(c)
        }
    }

    private fun setUpTopAndBottom() {
        val back = findViewById<ImageView>(R.id.arac_item_back)
        back.background = AracGlass.circle(this)
        announceAsButton(back)
        back.aracPressSpring()
        back.setOnClickListener { finish() }

        val save = findViewById<TextView>(R.id.arac_item_save)
        save.background = AracGlass.accentPill(this)
        announceAsButton(save)
        save.aracPressSpring(0.96f)
        save.setOnClickListener { save() }

        val markDone = findViewById<TextView>(R.id.arac_item_mark_done)
        markDone.background = AracGlass.accentPill(this)
        markDone.compoundDrawablesRelative[0]?.let { d ->
            val s = aracDp(20)
            d.setBounds(0, 0, s, s)
            markDone.setCompoundDrawablesRelative(d, null, null, null)
        }
        announceAsButton(markDone)
        markDone.aracPressSpring(0.96f)
        markDone.setOnClickListener { showDoneDialog() }

        findViewById<View>(R.id.arac_item_delete_tile).background = GradientDrawable().apply {
            cornerRadius = aracDpf(9f)
            setColor(RED)
        }
        makeTappable(findViewById(R.id.arac_item_delete)) { confirmDelete() }
    }

    private fun setUpRows() {
        makeTappable(findViewById(R.id.arac_item_due_date_row)) {
            clearFocusAndKeyboard()
            show(
                AracDialogs.dateInput(
                    this, getString(R.string.arac_item_next_date_dialog), dueDate ?: computedDueDate(),
                    allowClear = true,
                ) { d ->
                    dueDate = d
                    autoDue = false
                    renderDueDate()
                    hideDueError()
                }
            )
        }
        makeTappable(findViewById(R.id.arac_item_last_date_row)) {
            clearFocusAndKeyboard()
            show(
                AracDialogs.dateInput(
                    this, getString(R.string.arac_item_last_date_dialog), lastDate,
                    presets = pastPresets(), allowClear = true,
                ) { d ->
                    lastDate = d
                    renderLastDate()
                    renderDueDate()
                    hideDueError()
                }
            )
        }

        val fixedRow = findViewById<View>(R.id.arac_item_fixed_row)
        fixedSwitch.onCheckedChange = { on ->
            fixed = on
            renderFixedHint()
        }
        fixedRow.background = pressedBackground()
        fixedRow.isClickable = true
        fixedRow.aracPressSpring(0.98f)
        fixedRow.setOnClickListener { fixedSwitch.performClick() }
        fixedRow.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO

        fillKm.background = AracGlass.pill(this)
        announceAsButton(fillKm)
        fillKm.aracPressSpring(0.94f)
        fillKm.setOnClickListener {
            if (intervalKm <= 0 || vehicle.km <= 0) return@setOnClickListener
            val target = AracCalc.estimatedKm(vehicle, perDay) + intervalKm
            dueKmBox.setText(target.toString())
            hideDueError()
        }
    }

    private fun setUpEditTexts() {
        val boxes = listOf(titleBox, dueKmBox, lastKmBox, noteBox)
        boxes.forEach { box ->
            box.setOnFocusChangeListener { _, has -> if (has) keepFocusVisible() }
        }
        listOf(titleBox, dueKmBox, lastKmBox).forEach { box ->
            box.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) {
                    clearFocusAndKeyboard()
                    true
                } else {
                    false
                }
            }
        }
        // Tapping the glass box around a km field focuses the field.
        mapOf(R.id.arac_item_due_km_box to dueKmBox, R.id.arac_item_last_km_box to lastKmBox).forEach { (id, box) ->
            findViewById<View>(id).setOnClickListener { focusAndShowKeyboard(box) }
        }
        titleBox.addTextChangedListener(afterChange {
            if (titleError.visibility == View.VISIBLE && titleBox.text.toString().isNotBlank()) {
                titleError.visibility = View.GONE
            }
        })
        dueKmBox.addTextChangedListener(afterChange {
            renderKmInfo()
            hideDueError()
        })
        lastKmBox.addTextChangedListener(afterChange {
            renderKmInfo()
            hideDueError()
        })
    }

    /* ---------------- Type ---------------- */

    /** A new reminder takes the type's usual intervals (and the next MTV day for vehicle tax). */
    private fun applyTypeDefaults() {
        intervalMonths = type.months
        intervalKm = type.km
        fixed = type.fixed
        if (type == AracItemType.MTV && dueDate == null) {
            dueDate = AracCalc.nextMtvDate()
            autoDue = true
        } else if (type != AracItemType.MTV && autoDue) {
            dueDate = null
            autoDue = false
        }
    }

    private fun renderTypes() {
        typesFlow.removeAllViews()
        AracItemType.entries.forEach { t ->
            val label = t.emoji + "  " + AracText.itemTypeName(this, t)
            typesFlow.addView(chip(label, t == type) { pickType(t) })
        }
    }

    private fun pickType(t: AracItemType) {
        if (t == type) return
        type = t
        if (item == null) {
            applyTypeDefaults()
            renderDueDate()
            renderRepeat()
            renderFixed()
            renderKmInterval()
            renderKmInfo()
        }
        renderTypes()
        renderTitleHint()
        if (t != AracItemType.CUSTOM) titleError.visibility = View.GONE
    }

    private fun renderTitleHint() {
        titleBox.hint = AracText.itemTypeName(this, type)
    }

    /* ---------------- Date ---------------- */

    private fun computedDueDate(): LocalDate? {
        val last = lastDate ?: return null
        return if (intervalMonths > 0) last.plusMonths(intervalMonths.toLong()) else null
    }

    private fun renderDueDate() {
        val d = dueDate
        val accent = aracColor(R.attr.arac_accent, Color.BLUE)
        val muted = aracColor(R.attr.arac_textMuted, Color.GRAY)
        if (d != null) {
            dueDateValue.text = AracText.date(this, d)
            dueDateValue.setTextColor(accent)
            dueDateSub.text = AracText.relative(this, ChronoUnit.DAYS.between(LocalDate.now(), d))
            dueDateSub.visibility = View.VISIBLE
        } else {
            dueDateValue.setText(R.string.arac_none)
            dueDateValue.setTextColor(muted)
            val computed = computedDueDate()
            if (computed != null) {
                dueDateSub.text = getString(R.string.arac_item_from_last, AracText.date(this, computed))
                dueDateSub.visibility = View.VISIBLE
            } else {
                dueDateSub.visibility = View.GONE
            }
        }
    }

    private fun monthsLabel(m: Int): String =
        if (m % 12 == 0) resources.getQuantityString(R.plurals.arac_item_years_short, m / 12, m / 12)
        else resources.getQuantityString(R.plurals.arac_item_months_short, m, m)

    private fun renderRepeat() {
        repeatFlow.removeAllViews()
        MONTH_PILLS.forEach { m ->
            val label = when (m) {
                0 -> getString(R.string.arac_none)
                6 -> getString(R.string.arac_item_rep_6m)
                12 -> getString(R.string.arac_item_rep_1y)
                else -> getString(R.string.arac_item_rep_2y)
            }
            repeatFlow.addView(chip(label, intervalMonths == m) {
                intervalMonths = m
                renderRepeat()
                renderDueDate()
                hideDueError()
            })
        }
        val custom = intervalMonths !in MONTH_PILLS
        val label = if (custom) monthsLabel(intervalMonths) else getString(R.string.arac_other_value)
        repeatFlow.addView(chip(label, custom) { askMonths() })
    }

    private fun askMonths() {
        clearFocusAndKeyboard()
        show(
            AracDialogs.numberInput(
                this,
                title = getString(R.string.arac_item_months_dialog),
                message = getString(R.string.arac_item_months_message),
                initial = intervalMonths.takeIf { it > 0 }?.toDouble(),
                decimals = 0,
                suffix = getString(R.string.arac_item_months_suffix),
                presets = listOf(3.0, 4.0, 18.0, 36.0, 48.0, 60.0),
                presetLabel = { monthsLabel(it.roundToInt()) },
                min = 1.0,
                max = 120.0,
            ) { v ->
                if (v != null) {
                    intervalMonths = v.roundToInt().coerceIn(1, 120)
                    renderRepeat()
                    renderDueDate()
                    hideDueError()
                }
            }
        )
    }

    private fun renderFixed() {
        fixedSwitch.setChecked(fixed, false)
        renderFixedHint()
    }

    private fun renderFixedHint() {
        fixedHint.setText(if (fixed) R.string.arac_item_fixed_on else R.string.arac_item_fixed_off)
    }

    /* ---------------- Kilometre ---------------- */

    private fun typedDueKm(): Int = AracText.parseInt(dueKmBox.text?.toString()) ?: 0
    private fun typedLastKm(): Int = AracText.parseInt(lastKmBox.text?.toString()) ?: 0

    private fun renderKmInfo() {
        val typed = typedDueKm()
        val lastKm = typedLastKm()
        val known = vehicle.km > 0
        val cur = AracCalc.estimatedKm(vehicle, perDay)
        val target = when {
            typed > 0 -> typed
            lastKm > 0 && intervalKm > 0 -> lastKm + intervalKm
            else -> 0
        }
        val parts = ArrayList<String>()
        parts += if (known) getString(R.string.arac_item_now_km, AracText.km(this, cur))
        else getString(R.string.arac_item_km_unknown)
        if (typed == 0 && target > 0) parts += getString(R.string.arac_item_from_last, AracText.km(this, target))
        if (target > 0 && known) {
            val left = target - cur
            parts += if (left >= 0) getString(R.string.arac_item_km_left, AracText.km(this, left))
            else getString(R.string.arac_item_km_over, AracText.km(this, -left))
        }
        if (target == 0 && known) parts += getString(R.string.arac_item_no_km)
        kmInfo.text = parts.joinToString(" · ")

        val offerFill = typed == 0 && intervalKm > 0 && known
        if (offerFill) {
            fillKm.text = getString(R.string.arac_item_fill_km, AracText.number(this, cur + intervalKm))
            fillKm.visibility = View.VISIBLE
        } else {
            fillKm.visibility = View.GONE
        }
    }

    private fun renderKmInterval() {
        kmFlow.removeAllViews()
        KM_PILLS.forEach { k ->
            val label = if (k == 0) getString(R.string.arac_none) else AracText.number(this, k)
            kmFlow.addView(chip(label, intervalKm == k) {
                intervalKm = k
                renderKmInterval()
                renderKmInfo()
                hideDueError()
            })
        }
        val custom = intervalKm !in KM_PILLS
        val label = if (custom) AracText.km(this, intervalKm) else getString(R.string.arac_other_value)
        kmFlow.addView(chip(label, custom) { askKm() })
    }

    private fun askKm() {
        clearFocusAndKeyboard()
        show(
            AracDialogs.numberInput(
                this,
                title = getString(R.string.arac_item_km_dialog),
                initial = intervalKm.takeIf { it > 0 }?.toDouble(),
                decimals = 0,
                suffix = getString(R.string.arac_km_unit),
                presets = listOf(7500.0, 25000.0, 30000.0, 40000.0, 60000.0, 90000.0),
                presetLabel = { AracText.number(this, it.roundToInt()) },
                min = 100.0,
                max = 500000.0,
            ) { v ->
                if (v != null) {
                    intervalKm = v.roundToInt().coerceIn(100, 500000)
                    renderKmInterval()
                    renderKmInfo()
                    hideDueError()
                }
            }
        )
    }

    /* ---------------- Last done ---------------- */

    private fun pastPresets(): List<Pair<String, LocalDate>> {
        val today = LocalDate.now()
        return listOf(
            getString(R.string.arac_today) to today,
            getString(R.string.arac_item_yesterday) to today.minusDays(1),
            getString(R.string.arac_item_week_ago) to today.minusWeeks(1),
            getString(R.string.arac_item_month_ago) to today.minusMonths(1),
            getString(R.string.arac_item_year_ago) to today.minusYears(1),
        )
    }

    private fun renderLastDate() {
        val d = lastDate
        if (d != null) {
            lastDateValue.text = AracText.date(this, d)
            lastDateValue.setTextColor(aracColor(R.attr.arac_accent, Color.BLUE))
        } else {
            lastDateValue.setText(R.string.arac_none)
            lastDateValue.setTextColor(aracColor(R.attr.arac_textMuted, Color.GRAY))
        }
    }

    /* ---------------- Reminders ---------------- */

    private fun remindDayLabel(d: Int): String = when (d) {
        0 -> getString(R.string.arac_item_rd_0)
        1 -> getString(R.string.arac_item_rd_1)
        3 -> getString(R.string.arac_item_rd_3)
        7 -> getString(R.string.arac_item_rd_7)
        14 -> getString(R.string.arac_item_rd_14)
        30 -> getString(R.string.arac_item_rd_30)
        else -> resources.getQuantityString(R.plurals.arac_item_rd_n, d, d)
    }

    private fun renderRemind() {
        remindFlow.removeAllViews()
        // The editor's choices, plus any other day a backup brought in (so it can be turned off).
        val days = (AracItem.REMIND_DAY_CHOICES + remindDays).distinct().sorted()
        days.forEach { d ->
            remindFlow.addView(chip(remindDayLabel(d), d in remindDays) {
                if (d in remindDays) remindDays.remove(d) else remindDays.add(d)
                renderRemind()
            })
        }
        remindKmFlow.removeAllViews()
        val kms = if (remindKm > 0 && remindKm !in REMIND_KM_PILLS) (REMIND_KM_PILLS + remindKm).sorted()
        else REMIND_KM_PILLS
        kms.forEach { k ->
            remindKmFlow.addView(chip(AracText.km(this, k), remindKm == k) {
                remindKm = if (remindKm == k) 0 else k
                renderRemind()
            })
        }
    }

    /* ---------------- Status hero and history ---------------- */

    private fun renderHero(animate: Boolean) {
        val cur = item ?: return
        val st = AracCalc.status(cur, vehicle, perDay)
        val accent = aracColor(R.attr.arac_accent, Color.BLUE)
        val accent2 = aracColor(R.attr.arac_accent2, accent)
        val levelColor = AracText.levelColor(st.level, accent)

        val ring = findViewById<AracDaysRing>(R.id.arac_item_ring)
        val (number, unit) = AracText.countdown(this, st)
        ring.number = number
        ring.unit = unit
        ring.setColors(levelColor, accent2)
        ring.setProgress(st.progress, animate)

        findViewById<TextView>(R.id.arac_item_hero_title).text =
            cur.type.emoji + "  " + AracText.itemTitle(this, cur)
        findViewById<TextView>(R.id.arac_item_hero_due).apply {
            text = AracText.dueLine(this@ItemEditActivity, st)
            setTextColor(
                if (st.level == AracLevel.OVERDUE || st.level == AracLevel.SOON) levelColor
                else aracColor(R.attr.arac_textPrimary, Color.BLACK)
            )
        }
        val lastParts = listOfNotNull(
            cur.lastDate?.let { AracText.date(this, it) },
            cur.lastKm.takeIf { it > 0 }?.let { AracText.km(this, it) },
        )
        findViewById<TextView>(R.id.arac_item_hero_last).apply {
            if (lastParts.isEmpty()) {
                visibility = View.GONE
            } else {
                text = getString(R.string.arac_item_last_line, lastParts.joinToString(" · "))
                visibility = View.VISIBLE
            }
        }
        val est = st.estDate
        findViewById<TextView>(R.id.arac_item_hero_est).apply {
            if (est != null && st.kmLeft != null && st.level != AracLevel.DONE) {
                text = getString(R.string.arac_item_est, AracText.date(this@ItemEditActivity, est))
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }
        findViewById<View>(R.id.arac_item_hero).contentDescription = listOf(
            AracText.itemTitle(this, cur), "$number $unit", AracText.dueLine(this, st),
        ).joinToString(", ")
    }

    private fun renderHistory() {
        val cur = item ?: return
        val box = findViewById<LinearLayout>(R.id.arac_item_history)
        val header = findViewById<View>(R.id.arac_item_history_title)
        box.removeAllViews()
        val list: List<AracRecord> = AracStore.recordsOf(this, vehicle.id)
            .filter { it.kind == AracRecordKind.SERVICE && (it.itemId == cur.id || it.category == cur.type.id) }
            .take(10)
        if (list.isEmpty()) {
            header.visibility = View.GONE
            box.visibility = View.GONE
            return
        }
        header.visibility = View.VISIBLE
        box.visibility = View.VISIBLE
        list.forEach { r ->
            val row = layoutInflater.inflate(R.layout.arac_item_history_row, box, false)
            row.background = AracGlass.card(this, 18f)
            row.findViewById<TextView>(R.id.arac_item_hist_date).text = AracText.date(this, r.date)
            val sub = listOfNotNull(
                r.km.takeIf { it > 0 }?.let { AracText.km(this, it) },
                r.note.trim().takeIf { it.isNotEmpty() },
            ).joinToString(" · ")
            row.findViewById<TextView>(R.id.arac_item_hist_sub).apply {
                text = sub
                visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
            }
            row.findViewById<TextView>(R.id.arac_item_hist_cost).text =
                if (r.cost > 0) AracText.money(this, r.cost) else "—"
            row.isClickable = true
            row.isFocusable = true
            announceAsButton(row)
            row.aracPressSpring(0.97f)
            row.setOnClickListener { startActivity(RecordEditActivity.intent(this, vehicle.id, r.id)) }
            box.addView(row)
        }
    }

    /* ---------------- Mark as done ---------------- */

    private fun showDoneDialog() {
        if (doneDialog?.isShowing == true) return
        val stored = item?.let { AracStore.item(this, it.id) } ?: return
        clearFocusAndKeyboard()

        val root = layoutInflater.inflate(R.layout.arac_item_done, FrameLayout(this), false)
        val card = root.findViewById<View>(R.id.arac_item_done_card)
        val radius = 28f
        val solid = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = aracDpf(radius)
            setColor(aracColor(android.R.attr.colorBackground, Color.WHITE))
        }
        card.background = LayerDrawable(arrayOf<Drawable>(solid, AracGlass.card(this, radius)))
        val accent = aracColor(R.attr.arac_accent, Color.BLUE)
        root.findViewById<View>(R.id.arac_item_done_icon_tile).background = AracGlass.iconTile(this, accent, 24f)
        root.findViewById<ImageView>(R.id.arac_item_done_icon).imageTintList = ColorStateList.valueOf(accent)
        root.findViewById<TextView>(R.id.arac_item_done_subtitle).text =
            stored.type.emoji + "  " + AracText.itemTitle(this, stored)

        var doneDate = LocalDate.now()
        val dateValue = root.findViewById<TextView>(R.id.arac_item_done_date)
        val dateRow = root.findViewById<View>(R.id.arac_item_done_date_row)
        fun showDate() {
            dateValue.text = AracText.date(this, doneDate)
            dateRow.contentDescription = getString(R.string.arac_item_done_date) + ", " + dateValue.text
        }
        showDate()
        dateRow.background = AracGlass.pill(this)
        announceAsButton(dateRow)
        dateRow.aracPressSpring(0.97f)

        val kmBox = root.findViewById<EditText>(R.id.arac_item_done_km)
        val costBox = root.findViewById<EditText>(R.id.arac_item_done_cost)
        val noteField = root.findViewById<EditText>(R.id.arac_item_done_note)
        root.findViewById<View>(R.id.arac_item_done_km_box).background = AracGlass.pill(this)
        root.findViewById<View>(R.id.arac_item_done_cost_box).background = AracGlass.pill(this)
        noteField.background = AracGlass.card(this, 18f)
        root.findViewById<TextView>(R.id.arac_item_done_currency).text = AracPrefs.currency(this)
        val est = AracCalc.estimatedKm(vehicle, perDay)
        if (est > 0) kmBox.setText(est.toString())
        root.findViewById<View>(R.id.arac_item_done_km_box).setOnClickListener { focusAndShowKeyboard(kmBox) }
        root.findViewById<View>(R.id.arac_item_done_cost_box).setOnClickListener { focusAndShowKeyboard(costBox) }

        val cancel = root.findViewById<TextView>(R.id.arac_item_done_cancel)
        cancel.background = AracGlass.pill(this)
        val save = root.findViewById<TextView>(R.id.arac_item_done_save)
        save.background = AracGlass.accentPill(this)
        listOf(cancel, save).forEach {
            announceAsButton(it)
            it.aracPressSpring(0.95f)
        }

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(root)
        dialog.setCanceledOnTouchOutside(true)
        dateRow.setOnClickListener {
            show(
                AracDialogs.dateInput(
                    this, getString(R.string.arac_item_done_date_dialog), doneDate,
                    presets = pastPresets(), allowClear = false,
                ) { d ->
                    if (d != null) {
                        doneDate = d
                        showDate()
                    }
                }
            )
        }
        cancel.setOnClickListener { dialog.dismiss() }
        save.setOnClickListener {
            val km = AracText.parseInt(kmBox.text?.toString()) ?: 0
            val cost = (AracText.parseNumber(costBox.text?.toString()) ?: 0.0).coerceAtLeast(0.0)
            val note = noteField.text?.toString()?.trim().orEmpty()
            // The form's settings (intervals, fixed, ...) count for the next due date too.
            val source = buildItem(stored)
            AracCalc.markDone(this, source, doneDate, km, cost, note)
            AracReminders.schedule(this)
            hideKeyboard(noteField)
            dialog.dismiss()
            afterMarkDone()
        }
        dialog.setOnDismissListener {
            dialogs.remove(dialog)
            doneDialog = null
        }
        doneDialog = dialog
        dialogs += dialog
        dialog.show()
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.CENTER)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(if (aracIsNight()) 0.55f else 0.32f)
            // Let the boxes take focus and bring up the keyboard when tapped.
            w.clearFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            )
            w.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
        card.alpha = 0f
        card.scaleX = 0.9f
        card.scaleY = 0.9f
        card.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(320L)
            .setInterpolator(OvershootInterpolator(1.3f))
            .start()
    }

    /** Reloads the moved-on reminder into the form and the status card; stays on the screen. */
    private fun afterMarkDone() {
        val id = item?.id ?: return
        val updated = AracStore.item(this, id) ?: return
        item = updated
        AracStore.vehicle(this, vehicle.id)?.let { vehicle = it }
        perDay = AracCalc.kmPerDay(vehicle, AracStore.records(this))

        dueDate = updated.dueDate
        autoDue = false
        lastDate = updated.lastDate
        intervalMonths = updated.intervalMonths
        intervalKm = updated.intervalKm
        fixed = updated.fixed
        dueKmBox.setText(if (updated.dueKm > 0) updated.dueKm.toString() else "")
        lastKmBox.setText(if (updated.lastKm > 0) updated.lastKm.toString() else "")
        hideDueError()

        renderDueDate()
        renderRepeat()
        renderFixed()
        renderKmInterval()
        renderKmInfo()
        renderLastDate()
        renderHero(animate = true)
        renderHistory()
        scroll.smoothScrollTo(0, 0)

        val st = AracCalc.status(updated, vehicle, perDay)
        val msg = if (st.level == AracLevel.DONE) getString(R.string.arac_item_done_toast_once)
        else getString(R.string.arac_item_done_toast, AracText.dueLine(this, st))
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    /* ---------------- Save / delete ---------------- */

    private fun buildItem(base: AracItem?): AracItem {
        val b = base ?: AracItem(id = AracStore.newId(this), vehicleId = vehicle.id, type = type)
        return b.copy(
            type = type,
            title = titleBox.text?.toString()?.trim().orEmpty(),
            intervalMonths = intervalMonths.coerceIn(0, 240),
            intervalKm = intervalKm.coerceIn(0, 1_000_000),
            dueDate = dueDate,
            dueKm = typedDueKm(),
            lastDate = lastDate,
            lastKm = typedLastKm(),
            remindDays = remindDays.filter { it in 0..365 }.distinct().sorted(),
            remindKm = remindKm.coerceIn(0, 100_000),
            fixed = fixed,
            note = noteBox.text?.toString()?.trim().orEmpty(),
        )
    }

    private fun save() {
        val title = titleBox.text?.toString()?.trim().orEmpty()
        if (type == AracItemType.CUSTOM && title.isEmpty()) {
            titleError.visibility = View.VISIBLE
            scrollToView(findViewById(R.id.arac_item_card_name))
            focusAndShowKeyboard(titleBox)
            return
        }
        val hasDate = dueDate != null || (intervalMonths > 0 && lastDate != null)
        val hasKm = typedDueKm() > 0 || (intervalKm > 0 && typedLastKm() > 0)
        // A finished one-time job (marked done, nothing left to repeat) can still be edited.
        val doneOnce = item != null && lastDate != null && intervalMonths <= 0 && intervalKm <= 0
        if (!hasDate && !hasKm && !doneOnce) {
            dueError.visibility = View.VISIBLE
            clearFocusAndKeyboard()
            scrollToView(findViewById(R.id.arac_item_card_date))
            return
        }
        AracStore.saveItem(this, buildItem(item))
        AracReminders.schedule(this)
        clearFocusAndKeyboard()
        finish()
    }

    private fun hideDueError() {
        if (dueError.visibility == View.VISIBLE) dueError.visibility = View.GONE
    }

    private fun confirmDelete() {
        val cur = item ?: return
        clearFocusAndKeyboard()
        show(
            AracDialogs.confirm(
                this,
                title = getString(R.string.arac_item_delete_title),
                message = getString(R.string.arac_item_delete_message),
                confirmText = getString(R.string.arac_delete),
                destructive = true,
            ) {
                AracStore.deleteItem(this, cur.id)
                AracReminders.schedule(this)
                Toast.makeText(this, R.string.arac_deleted, Toast.LENGTH_SHORT).show()
                finish()
            }
        )
    }

    /* ---------------- Keyboard and scrolling ---------------- */

    /** Keeps the focused box between the status bar and the Save pill / keyboard. */
    private fun keepFocusVisible() {
        val f = currentFocus as? EditText ?: return
        scroll.post {
            if (!f.isAttachedToWindow || !f.hasFocus()) return@post
            val r = Rect(0, 0, f.width, f.height)
            try {
                scroll.offsetDescendantRectToMyCoords(f, r)
            } catch (e: IllegalArgumentException) {
                return@post
            }
            val obscured = bottomInset + aracDp(16 + 54 + 12)
            val top = scroll.scrollY + topInset + aracDp(12)
            val bottom = scroll.scrollY + scroll.height - obscured - aracDp(16)
            when {
                r.bottom > bottom -> scroll.smoothScrollBy(0, minOf(r.bottom - bottom, r.top - top).coerceAtLeast(0))
                r.top < top -> scroll.smoothScrollBy(0, r.top - top)
            }
        }
    }

    private fun scrollToView(v: View) {
        scroll.post {
            val r = Rect(0, 0, v.width, v.height)
            try {
                scroll.offsetDescendantRectToMyCoords(v, r)
            } catch (e: IllegalArgumentException) {
                return@post
            }
            scroll.smoothScrollTo(0, (r.top - topInset - aracDp(56)).coerceAtLeast(0))
        }
    }

    private fun focusAndShowKeyboard(box: EditText) {
        box.requestFocus()
        box.setSelection(box.text?.length ?: 0)
        box.post {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(box, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard(v: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun clearFocusAndKeyboard() {
        val f = currentFocus ?: return
        hideKeyboard(f)
        f.clearFocus()
    }

    /* ---------------- Small helpers ---------------- */

    private fun show(d: Dialog) {
        dialogs += d
    }

    private fun chip(label: String, on: Boolean, onTap: () -> Unit): TextView =
        AracChips.make(this, label, 36).apply {
            AracChips.style(this, on)
            contentDescription = if (on) getString(R.string.arac_selected, label) else label
            setOnClickListener { onTap() }
        }

    private fun afterChange(block: () -> Unit): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) = block()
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

    /** Whole-row action: pressed highlight, a soft spring and TalkBack reads it as a button. */
    private fun makeTappable(row: View, onTap: () -> Unit) {
        row.background = pressedBackground()
        row.isClickable = true
        row.isFocusable = true
        announceAsButton(row)
        row.aracPressSpring(0.98f)
        row.setOnClickListener { onTap() }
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
