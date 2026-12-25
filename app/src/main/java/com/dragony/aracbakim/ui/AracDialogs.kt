package com.dragony.aracbakim.ui

import android.animation.ObjectAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.dragony.aracbakim.R
import java.text.NumberFormat
import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** One row of [AracDialogs.choice]: an emoji tile, a title and an optional muted subtitle. */
data class AracOption(val emoji: String, val title: String, val subtitle: String? = null)

/**
 * Liquid Glass dialogs used across the app: a confirmation card, a number sheet (direct typing +
 * preset pills), a date sheet (day / month / year boxes + preset pills) and a bottom list sheet.
 * Every EditText comes from an XML layout (code-built boxes did not always take focus).
 * Dialogs close themselves when their activity is destroyed (rotation), so nothing leaks.
 */
object AracDialogs {

    private const val RADIUS = 28f
    private const val RED = 0xFFFF3B30.toInt()
    private const val RED_2 = 0xFFE11D48.toInt()

    /* ======================= confirm ======================= */

    /** Glass centered card: icon tile, title, message, Cancel + confirm pill (red when destructive). */
    fun confirm(
        activity: Activity,
        title: String,
        message: String,
        confirmText: String,
        destructive: Boolean = true,
        onConfirm: () -> Unit,
    ): Dialog {
        val ctx: Context = activity
        val dialog = newDialog(activity)
        val root = LayoutInflater.from(activity).inflate(R.layout.arac_dlg_confirm, FrameLayout(activity), false)
        val card = root.findViewById<View>(R.id.arac_dlg_card)
        card.background = cardBackground(ctx)

        val accent = ctx.aracColor(R.attr.arac_accent, Color.BLUE)
        val tint = if (destructive) RED else accent
        root.findViewById<View>(R.id.arac_dlg_icon_tile).background = AracGlass.iconTile(ctx, tint, 26f)
        root.findViewById<ImageView>(R.id.arac_dlg_icon).apply {
            setImageResource(if (destructive) R.drawable.arac_ic_trash else R.drawable.arac_ic_info)
            imageTintList = ColorStateList.valueOf(tint)
        }
        root.findViewById<TextView>(R.id.arac_dlg_title).text = title
        root.findViewById<TextView>(R.id.arac_dlg_message).apply {
            text = message
            visibility = if (message.isBlank()) View.GONE else View.VISIBLE
        }

        val cancel = root.findViewById<TextView>(R.id.arac_dlg_cancel)
        val ok = root.findViewById<TextView>(R.id.arac_dlg_ok)
        ok.text = confirmText
        styleButtons(ctx, cancel, ok, destructive)

        var finished = false
        cancel.setOnClickListener { dialog.dismiss() }
        ok.setOnClickListener {
            if (finished) return@setOnClickListener
            finished = true
            dialog.dismiss()
            onConfirm()
        }
        present(activity, dialog, root, card, bottom = false, softInput = hiddenKeyboard())
        return dialog
    }

    /* ======================= numberInput ======================= */

    /**
     * Glass card with one big EditText (direct typing, opens the keyboard) + optional preset pills.
     * decimals = 0 -> whole numbers, > 0 -> decimal ("," or "." accepted). [suffix] is shown after
     * the box. The result is clamped to min..max. allowEmpty -> an empty box returns null;
     * otherwise an empty box keeps the dialog open with a short error.
     */
    fun numberInput(
        activity: Activity,
        title: String,
        message: String? = null,
        initial: Double? = null,
        decimals: Int = 0,
        suffix: String = "",
        presets: List<Double> = emptyList(),
        presetLabel: ((Double) -> String)? = null,
        min: Double = 0.0,
        max: Double = 999_999_999.0,
        allowEmpty: Boolean = false,
        onDone: (Double?) -> Unit,
    ): Dialog {
        val ctx: Context = activity
        val dialog = newDialog(activity)
        val root = LayoutInflater.from(activity).inflate(R.layout.arac_dlg_number, FrameLayout(activity), false)
        val card = root.findViewById<View>(R.id.arac_dlg_card)
        card.background = cardBackground(ctx)

        root.findViewById<TextView>(R.id.arac_dlg_title).text = title
        root.findViewById<TextView>(R.id.arac_dlg_message).apply {
            val m = message?.trim().orEmpty()
            text = m
            visibility = if (m.isEmpty()) View.GONE else View.VISIBLE
        }

        val digits = decimals.coerceIn(0, 6)
        val lo = minOf(min, max)
        val hi = maxOf(min, max)
        val locale = AracText.locale(ctx)

        val boxWrap = root.findViewById<View>(R.id.arac_dlg_number_box)
        boxWrap.background = AracGlass.pill(ctx)
        val box = root.findViewById<EditText>(R.id.arac_dlg_number)
        box.typeface = ctx.aracFont(R.font.inter_semibold)
        val signed = lo < 0.0
        if (digits > 0 || signed) {
            val accepted = "0123456789" + (if (digits > 0) ".," else "") + (if (signed) "-" else "")
            box.keyListener = DigitsKeyListener.getInstance(accepted)
            var type = InputType.TYPE_CLASS_NUMBER
            if (digits > 0) type = type or InputType.TYPE_NUMBER_FLAG_DECIMAL
            if (signed) type = type or InputType.TYPE_NUMBER_FLAG_SIGNED
            // Keeps the number keyboard while the key listener also takes "," and ".".
            box.setRawInputType(type)
        }

        val suffixView = root.findViewById<TextView>(R.id.arac_dlg_suffix)
        if (suffix.isNotBlank()) {
            suffixView.text = suffix
            suffixView.visibility = View.VISIBLE
        }
        val error = root.findViewById<TextView>(R.id.arac_dlg_error)

        /** Plain text for the box: no grouping, so it is easy to edit ("124580", "42,5"). */
        fun plain(v: Double): String =
            if (digits == 0) {
                v.roundToLong().toString()
            } else {
                NumberFormat.getNumberInstance(locale).apply {
                    isGroupingUsed = false
                    minimumFractionDigits = 0
                    maximumFractionDigits = digits
                }.format(v)
            }

        fun typed(): Double? = parseBox(box.text?.toString())

        // Preset pills
        val flow = root.findViewById<AracFlowLayout>(R.id.arac_dlg_presets)
        val pills = ArrayList<Pair<Double, TextView>>()
        fun highlight() {
            val v = typed()
            pills.forEach { (p, chip) ->
                val on = v != null && abs(v - p) < 1e-6 * maxOf(1.0, abs(p))
                if (chip.isSelected != on) AracChips.style(chip, on)
            }
        }
        presets.forEach { p ->
            val label = presetLabel?.invoke(p) ?: if (digits == 0) {
                AracText.number(ctx, p.roundToLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt())
            } else {
                AracText.decimal(ctx, p, digits)
            }
            val chip = AracChips.make(ctx, label, 38)
            chip.setOnClickListener {
                box.setText(plain(p))
                box.setSelection(box.length())
                highlight()
            }
            pills += p to chip
            flow.addView(chip)
        }
        flow.visibility = if (pills.isEmpty()) View.GONE else View.VISIBLE

        initial?.takeIf { !it.isNaN() && !it.isInfinite() }?.let {
            box.setText(plain(it))
            box.selectAll()
        }
        highlight()

        box.addTextChangedListener(afterChange {
            if (error.visibility != View.GONE) error.visibility = View.GONE
            highlight()
        })

        val cancel = root.findViewById<TextView>(R.id.arac_dlg_cancel)
        val ok = root.findViewById<TextView>(R.id.arac_dlg_ok)
        ok.setText(R.string.arac_done)
        styleButtons(ctx, cancel, ok, destructive = false)

        var finished = false
        fun finish(value: Double?) {
            if (finished) return
            finished = true
            hideKeyboard(ctx, box)
            dialog.dismiss()
            onDone(value)
        }

        fun showError() {
            error.setText(R.string.arac_dlg_enter_number)
            error.visibility = View.VISIBLE
            ObjectAnimator.ofFloat(boxWrap, View.TRANSLATION_X, 0f, 14f, -11f, 8f, -5f, 2f, 0f).apply {
                duration = 380L
                start()
            }
        }

        fun submit() {
            val raw = box.text?.toString()?.trim().orEmpty()
            if (raw.isEmpty()) {
                if (allowEmpty) finish(null) else showError()
                return
            }
            val v = parseBox(raw)
            if (v == null) {
                showError()
                return
            }
            val f = 10.0.pow(digits)
            val rounded = (v * f).roundToLong() / f
            finish(rounded.coerceIn(lo, hi))
        }

        box.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                submit()
                true
            } else {
                false
            }
        }
        boxWrap.setOnClickListener {
            box.requestFocus()
            box.setSelection(box.length())
            showKeyboard(ctx, box)
        }
        cancel.setOnClickListener { dialog.dismiss() }
        ok.setOnClickListener { submit() }

        present(
            activity, dialog, root, card, bottom = false,
            softInput = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
        if (dialog.isShowing) {
            box.requestFocus()
            box.postDelayed({
                if (dialog.isShowing) {
                    box.requestFocus()
                    showKeyboard(ctx, box)
                }
            }, 140L)
        }
        return dialog
    }

    /* ======================= dateInput ======================= */

    /**
     * Glass card with DD / MM / YYYY boxes (number keyboard, auto-advance), a line that shows the
     * chosen date in words or "invalid date", and preset pills (default: Today, +1 month,
     * +6 months, +1 year, +2 years). allowClear adds a "No date" pill that returns null.
     */
    fun dateInput(
        activity: Activity,
        title: String,
        initial: LocalDate?,
        presets: List<Pair<String, LocalDate>>? = null,
        allowClear: Boolean = false,
        onDone: (LocalDate?) -> Unit,
    ): Dialog {
        val ctx: Context = activity
        val dialog = newDialog(activity)
        val root = LayoutInflater.from(activity).inflate(R.layout.arac_dlg_date, FrameLayout(activity), false)
        val card = root.findViewById<View>(R.id.arac_dlg_card)
        card.background = cardBackground(ctx)
        root.findViewById<TextView>(R.id.arac_dlg_title).text = title

        val day = root.findViewById<EditText>(R.id.arac_dlg_day)
        val month = root.findViewById<EditText>(R.id.arac_dlg_month)
        val year = root.findViewById<EditText>(R.id.arac_dlg_year)
        listOf(day, month, year).forEach { b ->
            b.background = AracGlass.card(ctx, 18f)
            b.typeface = ctx.aracFont(R.font.inter_semibold)
        }
        val words = root.findViewById<TextView>(R.id.arac_dlg_date_words)
        val primary = ctx.aracColor(R.attr.arac_textPrimary, Color.BLACK)
        val muted = ctx.aracColor(R.attr.arac_textMuted, Color.GRAY)
        val wordsFormat = DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", AracText.locale(ctx))

        val cancel = root.findViewById<TextView>(R.id.arac_dlg_cancel)
        val ok = root.findViewById<TextView>(R.id.arac_dlg_ok)
        ok.setText(R.string.arac_done)
        styleButtons(ctx, cancel, ok, destructive = false)

        fun current(): LocalDate? {
            val dText = day.text?.toString()?.trim().orEmpty()
            val mText = month.text?.toString()?.trim().orEmpty()
            val yText = year.text?.toString()?.trim().orEmpty()
            if (yText.length != 4) return null
            val d = dText.toIntOrNull() ?: return null
            val m = mText.toIntOrNull() ?: return null
            val y = yText.toIntOrNull() ?: return null
            if (y !in 1900..2200) return null
            return try {
                LocalDate.of(y, m, d)
            } catch (e: DateTimeException) {
                null
            }
        }

        val flow = root.findViewById<AracFlowLayout>(R.id.arac_dlg_presets)
        val pills = ArrayList<Pair<LocalDate, TextView>>()

        fun update() {
            val d = current()
            val allEmpty = day.length() == 0 && month.length() == 0 && year.length() == 0
            when {
                d != null -> {
                    words.text = d.format(wordsFormat)
                    words.setTextColor(primary)
                }
                allEmpty -> {
                    words.setText(R.string.arac_dlg_type_date)
                    words.setTextColor(muted)
                }
                else -> {
                    words.setText(R.string.arac_dlg_invalid_date)
                    words.setTextColor(RED)
                }
            }
            ok.isEnabled = d != null
            ok.alpha = if (d != null) 1f else 0.45f
            pills.forEach { (date, chip) ->
                val on = d != null && d == date
                if (chip.isSelected != on) AracChips.style(chip, on)
            }
        }

        var filling = false
        fun fill(d: LocalDate) {
            filling = true
            day.setText(String.format(Locale.ROOT, "%02d", d.dayOfMonth))
            month.setText(String.format(Locale.ROOT, "%02d", d.monthValue))
            year.setText(String.format(Locale.ROOT, "%04d", d.year))
            filling = false
            update()
        }

        var finished = false
        fun finish(value: LocalDate?) {
            if (finished) return
            finished = true
            hideKeyboard(ctx, year)
            dialog.dismiss()
            onDone(value)
        }

        // Preset pills
        val today = LocalDate.now()
        val list = presets ?: listOf(
            ctx.getString(R.string.arac_dlg_today) to today,
            ctx.getString(R.string.arac_dlg_plus_1m) to today.plusMonths(1),
            ctx.getString(R.string.arac_dlg_plus_6m) to today.plusMonths(6),
            ctx.getString(R.string.arac_dlg_plus_1y) to today.plusYears(1),
            ctx.getString(R.string.arac_dlg_plus_2y) to today.plusYears(2),
        )
        list.forEach { (label, date) ->
            val chip = AracChips.make(ctx, label, 38)
            chip.setOnClickListener {
                fill(date)
                hideKeyboard(ctx, year)
                listOf(day, month, year).forEach { it.clearFocus() }
            }
            pills += date to chip
            flow.addView(chip)
        }
        if (allowClear) {
            val clear = AracChips.make(ctx, ctx.getString(R.string.arac_dlg_no_date), 38)
            clear.setOnClickListener { finish(null) }
            flow.addView(clear)
        }
        flow.visibility = if (flow.childCount == 0) View.GONE else View.VISIBLE

        // Auto-advance after the digits are complete; backspace on an empty box goes back.
        day.addTextChangedListener(afterChange { s ->
            if (!filling && day.hasFocus()) {
                val first = s.firstOrNull()
                if (s.length >= 2 || (s.length == 1 && first != null && first in '4'..'9')) {
                    month.requestFocus()
                }
            }
            update()
        })
        month.addTextChangedListener(afterChange { s ->
            if (!filling && month.hasFocus()) {
                val first = s.firstOrNull()
                if (s.length >= 2 || (s.length == 1 && first != null && first in '2'..'9')) {
                    year.requestFocus()
                }
            }
            update()
        })
        year.addTextChangedListener(afterChange { update() })
        month.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_DEL && event.action == KeyEvent.ACTION_DOWN && month.length() == 0) {
                day.requestFocus()
                day.setSelection(day.length())
                true
            } else {
                false
            }
        }
        year.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_DEL && event.action == KeyEvent.ACTION_DOWN && year.length() == 0) {
                month.requestFocus()
                month.setSelection(month.length())
                true
            } else {
                false
            }
        }
        year.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                val d = current()
                if (d != null) finish(d) else hideKeyboard(ctx, year)
                true
            } else {
                false
            }
        }

        if (initial != null) fill(initial) else update()

        cancel.setOnClickListener { dialog.dismiss() }
        ok.setOnClickListener {
            val d = current() ?: return@setOnClickListener
            finish(d)
        }

        present(
            activity, dialog, root, card, bottom = false,
            softInput = WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
        return dialog
    }

    /* ======================= choice ======================= */

    /** Glass list sheet of options (emoji tile, title, subtitle, tick on [selected]); tapping one closes and calls onPick. */
    fun choice(
        activity: Activity,
        title: String,
        options: List<AracOption>,
        selected: Int = -1,
        onPick: (Int) -> Unit,
    ): Dialog {
        val ctx: Context = activity
        val dialog = newDialog(activity)
        val inflater = LayoutInflater.from(activity)
        val root = inflater.inflate(R.layout.arac_dlg_choice, FrameLayout(activity), false)
        val card = root.findViewById<View>(R.id.arac_dlg_card)
        card.background = cardBackground(ctx)

        val primary = ctx.aracColor(R.attr.arac_textPrimary, Color.BLACK)
        val accent = ctx.aracColor(R.attr.arac_accent, Color.BLUE)
        root.findViewById<View>(R.id.arac_dlg_grabber).background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.aracDpf(999f)
            setColor(aracAlpha(primary, 0.18f))
        }
        root.findViewById<TextView>(R.id.arac_dlg_title).apply {
            text = title
            visibility = if (title.isBlank()) View.GONE else View.VISIBLE
        }

        // Height-capped list: at most ~70% of the screen for the whole sheet.
        val screenH = ctx.resources.displayMetrics.heightPixels
        val maxListH = ((screenH * 0.7f).roundToInt() - ctx.aracDp(150)).coerceAtLeast(ctx.aracDp(160))
        val scroll = CappedScrollView(activity, maxListH)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        val list = LinearLayout(activity)
        list.orientation = LinearLayout.VERTICAL
        scroll.addView(
            list,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        root.findViewById<FrameLayout>(R.id.arac_dlg_list_holder).addView(
            scroll,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val hairline = aracAlpha(primary, 0.10f)
        val lineH = (ctx.resources.displayMetrics.density * 0.6f).roundToInt().coerceAtLeast(1)
        var picked = false
        var selectedRow: View? = null
        options.forEachIndexed { i, o ->
            if (i > 0) {
                val line = View(activity)
                line.setBackgroundColor(hairline)
                line.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                list.addView(
                    line,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, lineH).apply {
                        marginStart = ctx.aracDp(64)
                        marginEnd = ctx.aracDp(8)
                    },
                )
            }
            val row = inflater.inflate(R.layout.arac_dlg_choice_row, list, false)
            row.background = rowBackground(ctx)
            row.findViewById<View>(R.id.arac_dlg_row_tile).background = AracGlass.iconTile(ctx, accent, 12f)
            row.findViewById<TextView>(R.id.arac_dlg_row_emoji).text = o.emoji
            row.findViewById<TextView>(R.id.arac_dlg_row_title).text = o.title
            val sub = o.subtitle?.trim().orEmpty()
            row.findViewById<TextView>(R.id.arac_dlg_row_subtitle).apply {
                text = sub
                visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
            }
            val isSel = i == selected
            row.findViewById<ImageView>(R.id.arac_dlg_row_tick).apply {
                imageTintList = ColorStateList.valueOf(accent)
                visibility = if (isSel) View.VISIBLE else View.INVISIBLE
            }
            if (isSel) {
                row.findViewById<TextView>(R.id.arac_dlg_row_title).typeface = ctx.aracFont(R.font.inter_semibold)
                selectedRow = row
            }
            val spoken = if (sub.isEmpty()) o.title else o.title + ", " + sub
            row.contentDescription = if (isSel) ctx.getString(R.string.arac_selected, spoken) else spoken
            row.isSelected = isSel
            announceAsButton(row)
            row.aracPressSpring(0.98f)
            row.setOnClickListener {
                if (picked) return@setOnClickListener
                picked = true
                dialog.dismiss()
                onPick(i)
            }
            list.addView(row)
        }

        val cancel = root.findViewById<TextView>(R.id.arac_dlg_cancel)
        cancel.background = AracGlass.pill(ctx)
        announceAsButton(cancel)
        cancel.aracPressSpring(0.96f)
        cancel.setOnClickListener { dialog.dismiss() }

        present(activity, dialog, root, card, bottom = true, softInput = hiddenKeyboard())

        selectedRow?.let { row ->
            scroll.post {
                val y = (row.top - (scroll.height - row.height) / 2).coerceAtLeast(0)
                scroll.scrollTo(0, y)
            }
        }
        return dialog
    }

    /* ======================= shared ======================= */

    private fun newDialog(activity: Activity): Dialog {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOwnerActivity(activity)
        return dialog
    }

    private fun hiddenKeyboard(): Int =
        WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE

    /** Sets the content, the window look (transparent, dimmed), ties it to the activity and shows it. */
    private fun present(activity: Activity, dialog: Dialog, root: View, card: View, bottom: Boolean, softInput: Int) {
        val ctx: Context = activity
        dialog.setContentView(root)
        // A tap on the clear margin around the card closes it, like a tap outside.
        root.setOnClickListener { dialog.cancel() }
        card.isClickable = true
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(if (bottom) Gravity.BOTTOM else Gravity.CENTER)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(if (ctx.aracIsNight()) 0.55f else 0.32f)
            w.clearFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            )
            w.setSoftInputMode(softInput)
        }
        bindToActivity(activity, dialog, root)
        if (activity.isFinishing || activity.isDestroyed) return
        try {
            dialog.show()
        } catch (e: WindowManager.BadTokenException) {
            return
        }
        if (bottom) {
            card.alpha = 0f
            card.translationY = ctx.aracDpf(320f)
            card.animate()
                .alpha(1f).translationY(0f)
                .setDuration(340L)
                .setInterpolator(DecelerateInterpolator(2f))
                .start()
        } else {
            card.alpha = 0f
            card.scaleX = 0.9f
            card.scaleY = 0.9f
            card.animate()
                .alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(320L)
                .setInterpolator(OvershootInterpolator(1.3f))
                .start()
        }
    }

    /**
     * Closes the dialog when its activity is destroyed (rotation, finish), so no window leaks.
     * The observer goes away again once the dialog's content leaves the window. No static refs.
     */
    private fun bindToActivity(activity: Activity, dialog: Dialog, root: View) {
        val owner = activity as? LifecycleOwner ?: return
        val lifecycle = owner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY && dialog.isShowing) {
                try {
                    dialog.dismiss()
                } catch (e: Exception) {
                    // The window is already gone.
                }
            }
        }
        lifecycle.addObserver(observer)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                lifecycle.removeObserver(observer)
            }
        })
    }

    /** Solid window color under the glass so text stays readable over any screen. */
    private fun cardBackground(ctx: Context): Drawable {
        val solid = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.aracDpf(RADIUS)
            setColor(ctx.aracColor(android.R.attr.colorBackground, Color.WHITE))
        }
        return LayerDrawable(arrayOf<Drawable>(solid, AracGlass.card(ctx, RADIUS)))
    }

    /** Red gradient pill with the same white sheen as the accent pill. */
    private fun redPill(ctx: Context): Drawable {
        val r = ctx.aracDpf(999f)
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(RED, RED_2)).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x40FFFFFF, 0x00FFFFFF, 0x00FFFFFF),
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setStroke(ctx.aracDp(1), 0x33FFFFFF)
        }
        return LayerDrawable(arrayOf<Drawable>(base, sheen))
    }

    /** Transparent row that shows a soft rounded wash while pressed. */
    private fun rowBackground(ctx: Context): Drawable {
        val pressed = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.aracDpf(16f)
            setColor(ctx.aracColor(R.attr.arac_glassPressed, 0x14000000))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
    }

    private fun styleButtons(ctx: Context, cancel: TextView, ok: TextView, destructive: Boolean) {
        cancel.background = AracGlass.pill(ctx)
        ok.background = if (destructive) redPill(ctx) else AracGlass.accentPill(ctx)
        ok.setTextColor(Color.WHITE)
        listOf(cancel, ok).forEach {
            announceAsButton(it)
            it.aracPressSpring(0.95f)
        }
    }

    private fun announceAsButton(v: View) {
        ViewCompat.setAccessibilityDelegate(v, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        })
    }

    private fun afterChange(block: (String) -> Unit): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) = block(s?.toString().orEmpty())
    }

    /**
     * Reads the number box. The box never shows grouping, so a single "," or "." is the decimal
     * point ("42,5", "42.5"); anything else goes through [AracText.parseNumber].
     */
    private fun parseBox(text: String?): Double? {
        val s = text?.trim()?.replace(" ", "")?.replace("\u00A0", "").orEmpty()
        if (s.isEmpty()) return null
        val separators = s.count { it == ',' || it == '.' }
        val v = if (separators <= 1) s.replace(',', '.').toDoubleOrNull() else AracText.parseNumber(s)
        return v?.takeIf { !it.isNaN() && !it.isInfinite() }
    }

    private fun showKeyboard(ctx: Context, box: EditText) {
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.showSoftInput(box, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard(ctx: Context, view: View) {
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }
}

/** A ScrollView that never grows taller than [maxHeightPx] (the choice sheet's list). */
private class CappedScrollView(context: Context, private val maxHeightPx: Int) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val size = MeasureSpec.getSize(heightMeasureSpec)
        val cap = if (mode == MeasureSpec.UNSPECIFIED) maxHeightPx else minOf(size, maxHeightPx)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
    }
}
