package com.dragony.aracbakim.ui

import android.Manifest
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracPrefs
import com.dragony.aracbakim.data.AracStore
import com.dragony.aracbakim.remind.AracNotifier
import com.dragony.aracbakim.remind.AracReminders
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Settings, laid out like iOS Settings: grouped Liquid Glass cards for the look
 * (theme mode + accent), reminders (time, km nudge, test), notifications, units (currency),
 * language, data (backup / restore / CSV export / delete all) and about.
 */
class SettingsActivity : AracBaseActivity() {

    private var resetDialog: Dialog? = null
    private var timeDialog: Dialog? = null
    private var notificationValue: TextView? = null
    private var remindValue: TextView? = null
    private var recreatePending = false

    /** Android 13+: the notification permission, asked from "Send a test notification". */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            refreshNotificationValue()
            if (granted) sendTestNotification()
        }

    private val backupLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) writeBackup(uri)
        }

    private val csvLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            if (uri != null) writeCsv(uri)
        }

    private val restoreLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) readBackup(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.arac_activity_settings)

        val content = findViewById<LinearLayout>(R.id.arac_set_content)
        val side = aracDp(20)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.arac_set_root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            content.setPadding(bars.left + side, bars.top, bars.right + side, bars.bottom + aracDp(28))
            insets
        }

        val back = findViewById<ImageView>(R.id.arac_set_back)
        back.background = AracGlass.circle(this)
        back.aracPressSpring()
        back.setOnClickListener { finish() }

        listOf(
            R.id.arac_set_card_appearance,
            R.id.arac_set_card_reminders,
            R.id.arac_set_card_notifications,
            R.id.arac_set_card_units,
            R.id.arac_set_card_language,
            R.id.arac_set_card_data,
            R.id.arac_set_card_about,
        ).forEach { id ->
            findViewById<View>(id).apply {
                background = AracGlass.card(this@SettingsActivity, CARD_RADIUS)
                clipToOutline = true
            }
        }
        findViewById<View>(R.id.arac_set_appearance_divider).setBackgroundColor(hairlineColor())

        buildThemeTiles()
        buildSwatches()
        buildReminderRows()
        buildNotificationRows()
        buildUnits()
        buildLanguage()
        buildDataRows()
        buildAboutRows()
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationValue()
    }

    override fun onDestroy() {
        resetDialog?.setOnDismissListener(null)
        resetDialog?.dismiss()
        resetDialog = null
        timeDialog?.setOnDismissListener(null)
        timeDialog?.dismiss()
        timeDialog = null
        super.onDestroy()
    }

    private fun refreshNotificationValue() {
        notificationValue?.setText(if (AracNotifier.canPost(this)) R.string.arac_on else R.string.arac_off)
    }

    /** Remembers that a recreate is on its way (AppCompat may start one for a light/dark switch). */
    override fun recreate() {
        recreatePending = true
        super.recreate()
    }

    /* ---------------- Appearance: theme mode ---------------- */

    private fun themeLabel(mode: String): Int = when (mode) {
        AracPrefs.MODE_LIGHT -> R.string.arac_set_theme_light
        AracPrefs.MODE_DARK -> R.string.arac_set_theme_dark
        AracPrefs.MODE_BLACK -> R.string.arac_set_theme_black
        AracPrefs.MODE_WHITE -> R.string.arac_set_theme_white
        else -> R.string.arac_set_theme_system
    }

    private fun buildThemeTiles() {
        val row = findViewById<LinearLayout>(R.id.arac_set_theme_tiles)
        row.removeAllViews()
        val current = AracPrefs.themeMode(this)
        val accent = aracColor(R.attr.arac_accent, Color.BLUE)
        val accent2 = aracColor(R.attr.arac_accent2, accent)
        val muted = aracColor(R.attr.arac_textMuted, Color.GRAY)
        AracPrefs.modes.forEach { mode ->
            val selected = mode == current
            val tile = layoutInflater.inflate(R.layout.arac_item_theme_tile, row, false)
            tile.findViewById<View>(R.id.arac_set_tile_ring).background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = aracDpf(17f)
                setColor(Color.TRANSPARENT)
                setStroke(aracDp(2), if (selected) accent else Color.TRANSPARENT)
            }
            tile.findViewById<View>(R.id.arac_set_tile_preview).background =
                ThemePreviewDrawable(mode, accent, accent2, aracDpf(14f), aracDpf(1f))
            val name = getString(themeLabel(mode))
            tile.findViewById<TextView>(R.id.arac_set_tile_label).apply {
                text = name
                setTextColor(if (selected) accent else muted)
                typeface = aracFont(if (selected) R.font.inter_semibold else R.font.inter_medium)
            }
            tile.contentDescription = if (selected) getString(R.string.arac_selected, name) else name
            tile.isSelected = selected
            tile.isClickable = true
            tile.isFocusable = true
            announceAsButton(tile)
            tile.aracPressSpring(0.93f)
            tile.setOnClickListener { pickTheme(mode) }
            row.addView(tile)
        }
    }

    private fun pickTheme(mode: String) {
        if (mode == AracPrefs.themeMode(this) || recreatePending) return
        val nightBefore = aracIsNight()
        val nightAfter = when (mode) {
            AracPrefs.MODE_LIGHT, AracPrefs.MODE_WHITE -> false
            AracPrefs.MODE_DARK, AracPrefs.MODE_BLACK -> true
            else -> systemIsNight()
        }
        // Also switches AppCompat's light/dark mode. When that flips, AppCompat recreates the
        // open screens by itself (on Android 9+ through our recreate(), which sets the flag).
        AracPrefs.setThemeMode(this, mode)
        if (recreatePending) return
        if (nightBefore == nightAfter || Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) recreate()
    }

    private fun systemIsNight(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /* ---------------- Appearance: accent ---------------- */

    private class Swatch(val id: String, @StringRes val label: Int, @ColorInt val c1: Int, @ColorInt val c2: Int)

    private val swatches = listOf(
        Swatch(AracPrefs.ACCENT_OCEAN, R.string.arac_set_accent_ocean, 0xFF2563EB.toInt(), 0xFF06B6D4.toInt()),
        Swatch(AracPrefs.ACCENT_TEAL, R.string.arac_set_accent_teal, 0xFF0D9488.toInt(), 0xFF34D399.toInt()),
        Swatch(AracPrefs.ACCENT_LAVENDER, R.string.arac_set_accent_lavender, 0xFF7C3AED.toInt(), 0xFFEC4899.toInt()),
        Swatch(AracPrefs.ACCENT_ROSE, R.string.arac_set_accent_rose, 0xFFE11D48.toInt(), 0xFFF472B6.toInt()),
        Swatch(AracPrefs.ACCENT_SUNSET, R.string.arac_set_accent_sunset, 0xFFEA580C.toInt(), 0xFFF59E0B.toInt()),
    )

    private fun buildSwatches() {
        val row = findViewById<LinearLayout>(R.id.arac_set_swatches)
        row.removeAllViews()
        val current = AracPrefs.accent(this)
        swatches.firstOrNull { it.id == current }?.let {
            findViewById<TextView>(R.id.arac_set_accent_name).setText(it.label)
        }
        val size = aracDp(44)
        swatches.forEach { s ->
            val selected = s.id == current
            val cell = FrameLayout(this)
            cell.layoutParams = LinearLayout.LayoutParams(0, aracDp(52), 1f)

            val dot = FrameLayout(this)
            dot.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            val fill = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(s.c1, s.c2)).apply {
                shape = GradientDrawable.OVAL
                setStroke(aracDp(1), 0x33FFFFFF)
            }
            dot.background = if (selected) {
                val ring = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(aracDp(2), s.c1)
                }
                LayerDrawable(arrayOf<Drawable>(ring, fill)).apply {
                    val i = aracDp(5)
                    setLayerInset(1, i, i, i, i)
                }
            } else {
                LayerDrawable(arrayOf<Drawable>(fill)).apply {
                    val i = aracDp(3)
                    setLayerInset(0, i, i, i, i)
                }
            }
            if (selected) {
                val tick = ImageView(this)
                tick.layoutParams = FrameLayout.LayoutParams(aracDp(18), aracDp(18), Gravity.CENTER)
                tick.setImageResource(R.drawable.arac_ic_tick)
                tick.imageTintList = ColorStateList.valueOf(Color.WHITE)
                tick.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                dot.addView(tick)
            }
            val name = getString(s.label)
            dot.contentDescription = if (selected) getString(R.string.arac_selected, name) else name
            dot.isSelected = selected
            dot.isClickable = true
            dot.isFocusable = true
            announceAsButton(dot)
            dot.aracPressSpring(0.86f)
            dot.setOnClickListener {
                if (s.id == AracPrefs.accent(this) || recreatePending) return@setOnClickListener
                AracPrefs.setAccent(this, s.id)
                recreate()
            }
            cell.addView(dot)
            row.addView(cell)
        }
    }

    /* ---------------- Reminders ---------------- */

    private fun buildReminderRows() {
        val card = findViewById<LinearLayout>(R.id.arac_set_card_reminders)
        val time = addRow(card, R.drawable.arac_ic_clock, R.string.arac_set_remind_time, R.string.arac_set_remind_time_sub)
        remindValue = time.findViewById<TextView>(R.id.arac_set_row_value).apply {
            text = AracPrefs.formatMinute(AracPrefs.remindMinute(this@SettingsActivity))
            visibility = View.VISIBLE
        }
        showChevron(time)
        makeTappable(time) { showTimeDialog() }

        addSwitchRow(
            card, R.drawable.arac_set_ic_gauge, R.string.arac_set_km_nudge, R.string.arac_set_km_nudge_sub,
            AracPrefs.kmNudge(this),
        ) { on ->
            AracPrefs.setKmNudge(this, on)
            AracReminders.schedule(this)
        }

        val test = addRow(card, R.drawable.arac_ic_bell, R.string.arac_set_test, R.string.arac_set_test_sub)
        showChevron(test)
        makeTappable(test) { onTestTapped() }
    }

    private fun onTestTapped() {
        if (AracNotifier.canPost(this)) {
            sendTestNotification()
            return
        }
        val needsPermission = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (!needsPermission) {
            // Permission is there but notifications are switched off for the app.
            openNotificationSettings()
            return
        }
        val askedBefore = AracPrefs.askedNotifications(this)
        if (askedBefore && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            // Denied for good: Android won't show the prompt again, so open the app's settings.
            openNotificationSettings()
        } else {
            AracPrefs.setAskedNotifications(this)
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun sendTestNotification() {
        AracNotifier.createChannels(this)
        val shown = try {
            AracNotifier.showTest(this)
        } catch (e: SecurityException) {
            false
        }
        Toast.makeText(
            this,
            if (shown) R.string.arac_set_test_sent else R.string.arac_set_test_none,
            Toast.LENGTH_SHORT,
        ).show()
    }

    /** Glass sheet with preset pills and two boxes (hour, minute) to type any time. */
    private fun showTimeDialog() {
        if (timeDialog?.isShowing == true) return
        val root = layoutInflater.inflate(R.layout.arac_set_dialog_time, FrameLayout(this), false)
        val card = root.findViewById<View>(R.id.arac_set_time_card)
        val radius = 28f
        val solid = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = aracDpf(radius)
            setColor(aracColor(android.R.attr.colorBackground, Color.WHITE))
        }
        card.background = LayerDrawable(arrayOf(solid, AracGlass.card(this, radius)))
        val accent = aracColor(R.attr.arac_accent, Color.BLUE)
        root.findViewById<View>(R.id.arac_set_time_icon_tile).background = AracGlass.iconTile(this, accent, 26f)
        root.findViewById<ImageView>(R.id.arac_set_time_icon).imageTintList = ColorStateList.valueOf(accent)

        val hourBox = root.findViewById<EditText>(R.id.arac_set_time_hour)
        val minuteBox = root.findViewById<EditText>(R.id.arac_set_time_minute)
        listOf(hourBox, minuteBox).forEach { box ->
            box.background = AracGlass.pill(this)
            box.typeface = aracFont(R.font.inter_semibold)
        }
        val current = AracPrefs.remindMinute(this)
        hourBox.setText(String.format(java.util.Locale.ROOT, "%02d", current / 60))
        minuteBox.setText(String.format(java.util.Locale.ROOT, "%02d", current % 60))

        // Preset pills: two rows of three.
        val presetsBox = root.findViewById<LinearLayout>(R.id.arac_set_time_presets)
        val primary = aracColor(R.attr.arac_textPrimary, Color.BLACK)
        val pills = ArrayList<Pair<Int, TextView>>()
        fun typedMinute(): Int? {
            val h = hourBox.text?.toString()?.trim().orEmpty().toIntOrNull() ?: return null
            val mText = minuteBox.text?.toString()?.trim().orEmpty()
            val m = if (mText.isEmpty()) 0 else (mText.toIntOrNull() ?: return null)
            if (h !in 0..23 || m !in 0..59) return null
            return h * 60 + m
        }
        fun highlight() {
            val typed = typedMinute()
            pills.forEach { (minute, pill) ->
                val on = minute == typed
                pill.background = if (on) AracGlass.accentPill(this) else AracGlass.pill(this)
                pill.setTextColor(if (on) Color.WHITE else primary)
                pill.isSelected = on
                val label = AracPrefs.formatMinute(minute)
                pill.contentDescription = if (on) getString(R.string.arac_selected, label) else label
            }
        }
        AracPrefs.REMIND_PRESETS.chunked(3).forEachIndexed { rowIndex, chunk ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { if (rowIndex > 0) topMargin = aracDp(8) }
            chunk.forEachIndexed { i, minute ->
                val pill = TextView(this)
                pill.layoutParams = LinearLayout.LayoutParams(0, aracDp(42), 1f).apply {
                    if (i > 0) marginStart = aracDp(8)
                }
                pill.gravity = Gravity.CENTER
                pill.includeFontPadding = false
                pill.maxLines = 1
                pill.textSize = 15f
                pill.typeface = aracFont(R.font.inter_semibold)
                pill.text = AracPrefs.formatMinute(minute)
                pill.isClickable = true
                pill.isFocusable = true
                announceAsButton(pill)
                pill.aracPressSpring(0.93f)
                pill.setOnClickListener {
                    hourBox.setText(String.format(java.util.Locale.ROOT, "%02d", minute / 60))
                    minuteBox.setText(String.format(java.util.Locale.ROOT, "%02d", minute % 60))
                    highlight()
                }
                pills += minute to pill
                row.addView(pill)
            }
            presetsBox.addView(row)
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = highlight()
        }
        hourBox.addTextChangedListener(watcher)
        minuteBox.addTextChangedListener(watcher)
        highlight()

        val cancel = root.findViewById<TextView>(R.id.arac_set_time_cancel)
        cancel.background = AracGlass.pill(this)
        val save = root.findViewById<TextView>(R.id.arac_set_time_save)
        save.background = AracGlass.accentPill(this)
        listOf(cancel, save).forEach {
            announceAsButton(it)
            it.aracPressSpring(0.95f)
        }

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(root)
        dialog.setCanceledOnTouchOutside(true)
        cancel.setOnClickListener { dialog.dismiss() }
        save.setOnClickListener {
            val minute = typedMinute()
            if (minute == null) {
                Toast.makeText(this, R.string.arac_set_time_invalid, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AracPrefs.setRemindMinute(this, minute)
            remindValue?.text = AracPrefs.formatMinute(AracPrefs.remindMinute(this))
            AracReminders.schedule(this)
            dialog.dismiss()
        }
        dialog.setOnDismissListener { timeDialog = null }
        timeDialog = dialog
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

    /* ---------------- Notifications ---------------- */

    private fun buildNotificationRows() {
        val card = findViewById<LinearLayout>(R.id.arac_set_card_notifications)
        val row = addRow(
            card, R.drawable.arac_ic_bell, R.string.arac_set_notifications, R.string.arac_set_notifications_sub,
        )
        notificationValue = row.findViewById<TextView>(R.id.arac_set_row_value).apply {
            visibility = View.VISIBLE
        }
        showChevron(row)
        makeTappable(row) { openNotificationSettings() }
    }

    private fun openNotificationSettings() {
        openFirst(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    /* ---------------- Units ---------------- */

    private fun currencyLabel(sign: String): String = when (sign) {
        "₺" -> getString(R.string.arac_set_currency_try)
        "\$" -> getString(R.string.arac_set_currency_usd)
        "€" -> getString(R.string.arac_set_currency_eur)
        "£" -> getString(R.string.arac_set_currency_gbp)
        else -> sign
    }

    private fun buildUnits() {
        val seg = findViewById<AracSegmentedControl>(R.id.arac_set_currency)
        val list = AracPrefs.currencies
        seg.setSegments(list.map { currencyLabel(it) })
        seg.setSelectedIndex(list.indexOf(AracPrefs.currency(this)).coerceAtLeast(0))
        seg.setOnSegmentSelectedListener { i ->
            val sign = list.getOrElse(i) { list.first() }
            if (sign == AracPrefs.currency(this)) return@setOnSegmentSelectedListener
            AracPrefs.setCurrency(this, sign)
        }
    }

    /* ---------------- Language ---------------- */

    private fun buildLanguage() {
        val seg = findViewById<AracSegmentedControl>(R.id.arac_set_language)
        val langs = AracPrefs.languages
        seg.setSegments(
            listOf(
                getString(R.string.arac_set_lang_system),
                getString(R.string.arac_set_lang_tr),
                getString(R.string.arac_set_lang_en),
            )
        )
        seg.setSelectedIndex(langs.indexOf(AracPrefs.language(this)).coerceAtLeast(0))
        seg.setOnSegmentSelectedListener { i ->
            val lang = langs.getOrElse(i) { "" }
            if (lang == AracPrefs.language(this)) return@setOnSegmentSelectedListener
            // Channel names follow the new language right away.
            AracNotifier.createChannels(localized(lang))
            // Let the thumb finish its slide before the screens are recreated.
            seg.postDelayed({
                if (!isFinishing && !isDestroyed) AracPrefs.setLanguage(this, lang)
            }, 260L)
        }
    }

    /** The application context with [lang] ("" = the phone's languages). */
    private fun localized(lang: String): Context {
        val locales = if (lang.isBlank()) Resources.getSystem().configuration.locales
        else LocaleList.forLanguageTags(lang)
        val config = Configuration(applicationContext.resources.configuration)
        config.setLocales(locales)
        return applicationContext.createConfigurationContext(config)
    }

    /* ---------------- Data ---------------- */

    private fun buildDataRows() {
        val card = findViewById<LinearLayout>(R.id.arac_set_card_data)

        val backup = addRow(card, R.drawable.arac_ic_upload, R.string.arac_set_backup, R.string.arac_set_backup_sub)
        showChevron(backup)
        makeTappable(backup) {
            try {
                backupLauncher.launch(BACKUP_FILE_PREFIX + LocalDate.now() + ".json")
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, R.string.arac_set_open_failed, Toast.LENGTH_SHORT).show()
            }
        }

        val restore = addRow(card, R.drawable.arac_ic_download, R.string.arac_set_restore, R.string.arac_set_restore_sub)
        showChevron(restore)
        makeTappable(restore) {
            try {
                restoreLauncher.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, R.string.arac_set_open_failed, Toast.LENGTH_SHORT).show()
            }
        }

        val csv = addRow(card, R.drawable.arac_set_ic_table, R.string.arac_set_csv, R.string.arac_set_csv_sub)
        showChevron(csv)
        makeTappable(csv) {
            try {
                csvLauncher.launch(CSV_FILE_PREFIX + LocalDate.now() + ".csv")
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, R.string.arac_set_open_failed, Toast.LENGTH_SHORT).show()
            }
        }

        val row = addRow(card, R.drawable.arac_ic_trash, R.string.arac_set_reset, R.string.arac_set_reset_sub, RED)
        row.findViewById<TextView>(R.id.arac_set_row_title).setTextColor(RED)
        makeTappable(row) { confirmReset() }
    }

    private fun writeBackup(uri: Uri) {
        val ok = try {
            val bytes = AracStore.exportJson(this).toByteArray(Charsets.UTF_8)
            val out = contentResolver.openOutputStream(uri)
            if (out == null) {
                false
            } else {
                out.use { it.write(bytes) }
                true
            }
        } catch (e: Exception) {
            false
        }
        Toast.makeText(
            this,
            if (ok) R.string.arac_set_backup_done else R.string.arac_set_backup_failed,
            Toast.LENGTH_SHORT,
        ).show()
    }

    /** CSV with a UTF-8 byte order mark, so Excel shows Turkish letters right. */
    private fun writeCsv(uri: Uri) {
        val ok = try {
            val bytes = ("\uFEFF" + AracStore.exportCsv(this)).toByteArray(Charsets.UTF_8)
            val out = contentResolver.openOutputStream(uri)
            if (out == null) {
                false
            } else {
                out.use { it.write(bytes) }
                true
            }
        } catch (e: Exception) {
            false
        }
        Toast.makeText(
            this,
            if (ok) R.string.arac_set_csv_done else R.string.arac_set_csv_failed,
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun readBackup(uri: Uri) {
        val text = try {
            contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
        } catch (e: Exception) {
            null
        }
        if (text == null) {
            Toast.makeText(this, R.string.arac_set_restore_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val n = try {
            AracStore.importJson(this, text)
        } catch (e: Exception) {
            -1
        }
        when {
            n < 0 -> Toast.makeText(this, R.string.arac_set_restore_invalid, Toast.LENGTH_SHORT).show()
            n == 0 -> Toast.makeText(this, R.string.arac_set_restore_none, Toast.LENGTH_LONG).show()
            else -> Toast.makeText(
                this,
                resources.getQuantityString(R.plurals.arac_set_restore_done, n, n),
                Toast.LENGTH_SHORT,
            ).show()
        }
        AracReminders.schedule(this)
    }

    private fun confirmReset() {
        if (resetDialog?.isShowing == true) return
        val root = layoutInflater.inflate(R.layout.arac_dialog_confirm, FrameLayout(this), false)
        val card = root.findViewById<View>(R.id.arac_set_dialog_card)
        val radius = 28f
        val solid = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = aracDpf(radius)
            setColor(aracColor(android.R.attr.colorBackground, Color.WHITE))
        }
        card.background = LayerDrawable(arrayOf(solid, AracGlass.card(this, radius)))
        root.findViewById<View>(R.id.arac_set_dialog_icon).background = AracGlass.iconTile(this, RED, 26f)
        root.findViewById<TextView>(R.id.arac_set_dialog_title).setText(R.string.arac_set_reset_title)
        root.findViewById<TextView>(R.id.arac_set_dialog_message).setText(R.string.arac_set_reset_message)

        val cancel = root.findViewById<TextView>(R.id.arac_set_dialog_cancel)
        cancel.background = AracGlass.pill(this)
        val delete = root.findViewById<TextView>(R.id.arac_set_dialog_delete)
        delete.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = aracDpf(999f)
            setColor(RED)
        }
        listOf(cancel, delete).forEach {
            announceAsButton(it)
            it.aracPressSpring(0.95f)
        }

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(root)
        dialog.setCanceledOnTouchOutside(true)
        cancel.setOnClickListener { dialog.dismiss() }
        delete.setOnClickListener {
            AracStore.clearAll(this)
            AracReminders.schedule(this)
            dialog.dismiss()
            Toast.makeText(this, R.string.arac_set_reset_done, Toast.LENGTH_SHORT).show()
        }
        dialog.setOnDismissListener { resetDialog = null }
        resetDialog = dialog
        dialog.show()
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(Gravity.CENTER)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(if (aracIsNight()) 0.55f else 0.32f)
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

    /* ---------------- About ---------------- */

    private fun buildAboutRows() {
        val card = findViewById<LinearLayout>(R.id.arac_set_card_about)
        val version = addRow(card, R.drawable.arac_ic_info, R.string.arac_set_version)
        version.findViewById<TextView>(R.id.arac_set_row_value).apply {
            text = appVersion()
            visibility = View.VISIBLE
        }
        val source = addRow(card, R.drawable.arac_ic_code, R.string.arac_set_source, R.string.arac_set_source_sub)
        showChevron(source)
        makeTappable(source) {
            openFirst(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)))
        }
    }

    @Suppress("DEPRECATION")
    private fun appVersion(): String =
        try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }

    /* ---------------- Rows ---------------- */

    private fun hairlineColor(): Int = aracAlpha(aracColor(R.attr.arac_textPrimary, Color.BLACK), 0.10f)

    /** Adds a row (with a hairline above it when it isn't the first) and returns it. */
    private fun addRow(
        card: LinearLayout,
        @DrawableRes icon: Int,
        @StringRes title: Int,
        @StringRes subtitle: Int = 0,
        @ColorInt tint: Int = aracColor(R.attr.arac_accent, Color.BLUE),
    ): View {
        if (card.childCount > 0) {
            val line = View(this)
            val h = (resources.displayMetrics.density * 0.6f).roundToInt().coerceAtLeast(1)
            line.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h).apply {
                marginStart = aracDp(58)
            }
            line.setBackgroundColor(hairlineColor())
            line.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            card.addView(line)
        }
        val row = layoutInflater.inflate(R.layout.arac_item_setting_row, card, false)
        // iOS Settings look: a solid colored tile with a white glyph, readable in every theme
        row.findViewById<View>(R.id.arac_set_row_tile).background =
            android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = aracDpf(9f)
                setColor(tint)
            }
        row.findViewById<ImageView>(R.id.arac_set_row_icon).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        row.findViewById<TextView>(R.id.arac_set_row_title).setText(title)
        if (subtitle != 0) {
            row.findViewById<TextView>(R.id.arac_set_row_subtitle).apply {
                setText(subtitle)
                visibility = View.VISIBLE
            }
        }
        card.addView(row)
        return row
    }

    private fun showChevron(row: View) {
        row.findViewById<View>(R.id.arac_set_row_chevron).visibility = View.VISIBLE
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

    /** A row with a trailing [AracSwitch]; tapping anywhere on the row flips it. */
    private fun addSwitchRow(
        card: LinearLayout,
        @DrawableRes icon: Int,
        @StringRes title: Int,
        @StringRes subtitle: Int,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ) {
        val row = addRow(card, icon, title, subtitle)
        val sw = row.findViewById<AracSwitch>(R.id.arac_set_row_switch)
        sw.visibility = View.VISIBLE
        sw.setChecked(checked, false)
        sw.contentDescription = getString(title)
        sw.onCheckedChange = onChange
        row.background = pressedBackground()
        row.aracPressSpring(0.98f)
        row.setOnClickListener { sw.performClick() }
        // TalkBack goes to the texts and the switch itself, not the row.
        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun announceAsButton(v: View) {
        ViewCompat.setAccessibilityDelegate(v, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        })
    }

    /** Starts the first intent some app can handle. */
    private fun openFirst(vararg intents: Intent) {
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (e: ActivityNotFoundException) {
                // try the next one
            } catch (e: SecurityException) {
                // try the next one
            }
        }
        Toast.makeText(this, R.string.arac_set_open_failed, Toast.LENGTH_SHORT).show()
    }

    /* ---------------- Theme preview tile ---------------- */

    /** A mini phone screen for one theme mode: background, a title line, a card and an accent bar. */
    private class ThemePreviewDrawable(
        private val mode: String,
        @ColorInt private val accent: Int,
        @ColorInt private val accent2: Int,
        private val radius: Float,
        private val unit: Float,
    ) : Drawable() {

        private class Look(val top: Int, val bottom: Int, val card: Int, val line: Int, val border: Int)

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val clip = Path()
        private val half = Path()

        private val light = Look(0xFFF5F7FC.toInt(), 0xFFE2E7F2.toInt(), 0xE6FFFFFF.toInt(), 0x330B0C12, 0x1F000000)
        private val dark = Look(0xFF1A1D29.toInt(), 0xFF05060A.toInt(), 0x2EFFFFFF, 0x59FFFFFF, 0x2EFFFFFF)

        private fun look(): Look = when (mode) {
            AracPrefs.MODE_LIGHT -> light
            AracPrefs.MODE_DARK -> dark
            AracPrefs.MODE_BLACK -> Look(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF1C1C1E.toInt(), 0x59FFFFFF, 0x38FFFFFF)
            AracPrefs.MODE_WHITE -> Look(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFF2F2F7.toInt(), 0x26000000, 0x24000000)
            else -> Look(0, 0, 0x99FFFFFF.toInt(), 0x66808080, 0x24000000)
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val l = b.left.toFloat()
            val t = b.top.toFloat()
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            val lk = look()

            val save = canvas.save()
            rect.set(l, t, l + w, t + h)
            clip.reset()
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.clipPath(clip)

            paint.style = Paint.Style.FILL
            if (mode == AracPrefs.MODE_SYSTEM) {
                // Light in the upper-left half, dark in the lower-right half.
                paint.shader = LinearGradient(l, t, l, t + h, light.top, light.bottom, Shader.TileMode.CLAMP)
                canvas.drawRect(rect, paint)
                paint.shader = LinearGradient(l, t, l, t + h, dark.top, dark.bottom, Shader.TileMode.CLAMP)
                half.reset()
                half.moveTo(l + w, t)
                half.lineTo(l + w, t + h)
                half.lineTo(l, t + h)
                half.close()
                canvas.drawPath(half, paint)
            } else {
                paint.shader = LinearGradient(l, t, l, t + h, lk.top, lk.bottom, Shader.TileMode.CLAMP)
                canvas.drawRect(rect, paint)
            }
            paint.shader = null

            val pad = 7f * unit
            // Title line
            paint.color = lk.line
            rect.set(l + pad, t + 11f * unit, l + pad + w * 0.42f, t + 15f * unit)
            canvas.drawRoundRect(rect, 2f * unit, 2f * unit, paint)
            // Card
            paint.color = lk.card
            rect.set(l + pad - unit, t + h * 0.32f, l + w - pad + unit, t + h * 0.62f)
            canvas.drawRoundRect(rect, 6f * unit, 6f * unit, paint)
            // Accent button
            paint.shader = LinearGradient(l + pad, t, l + w - pad, t, accent, accent2, Shader.TileMode.CLAMP)
            rect.set(l + pad, t + h - pad - 10f * unit, l + w - pad, t + h - pad)
            canvas.drawRoundRect(rect, 5f * unit, 5f * unit, paint)
            paint.shader = null
            canvas.restoreToCount(save)

            // Hairline border so every preview stands out on any background
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = unit
            paint.color = lk.border
            val i = unit / 2f
            rect.set(l + i, t + i, l + w - i, t + h - i)
            canvas.drawRoundRect(rect, radius - i, radius - i, paint)
            paint.style = Paint.Style.FILL
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private companion object {
        const val CARD_RADIUS = 22f
        const val RED = 0xFFFF3B30.toInt()
        const val SOURCE_URL = "https://github.com/dragony1905/arac-bakim"
        const val BACKUP_FILE_PREFIX = "arac-bakim-yedek-"
        const val CSV_FILE_PREFIX = "arac-bakim-kayitlar-"
    }
}
