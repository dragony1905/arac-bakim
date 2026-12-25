package com.dragony.aracbakim.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracCalc
import com.dragony.aracbakim.data.AracLevel
import com.dragony.aracbakim.data.AracPalette
import com.dragony.aracbakim.data.AracPrefs
import com.dragony.aracbakim.data.AracRecordKind
import com.dragony.aracbakim.data.AracStatus
import com.dragony.aracbakim.data.AracStore
import com.dragony.aracbakim.data.AracVehicle
import com.dragony.aracbakim.remind.AracNotifier
import com.dragony.aracbakim.remind.AracReminders
import kotlin.math.roundToInt

/**
 * The main screen: the selected vehicle (odometer, most urgent reminder), quick actions and three
 * tabs — reminders, history, statistics. The tab contents are built by AracMainReminders,
 * AracMainHistory and AracMainStats.
 */
class MainActivity : AracBaseActivity() {

    private lateinit var content: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var notifBanner: View
    private lateinit var chipsScroll: View
    private lateinit var chipRow: LinearLayout
    private lateinit var welcome: View
    private lateinit var section: View
    private lateinit var hero: View
    private lateinit var heroTile: View
    private lateinit var heroEmoji: TextView
    private lateinit var heroName: TextView
    private lateinit var heroLine: TextView
    private lateinit var kmBox: View
    private lateinit var heroKm: TextView
    private lateinit var heroUpdated: TextView
    private lateinit var heroNudge: TextView
    private lateinit var ringBox: View
    private lateinit var ring: AracDaysRing
    private lateinit var ringLabel: TextView
    private lateinit var tabs: AracSegmentedControl
    private lateinit var tabContent: LinearLayout
    private lateinit var fab: View

    private var tab = 0
    private var historyFilter = 0
    private var resumed = false
    private var current: AracVehicle? = null
    private var currentStatuses: List<AracStatus> = emptyList()

    private val renderNow = Runnable { if (resumed) render() }
    private val storeListener = AracStore.Listener {
        runOnUiThread {
            content.removeCallbacks(renderNow)
            content.post(renderNow)
        }
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        AracPrefs.setAskedNotifications(this)
        updateNotifBanner()
        AracReminders.schedule(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.arac_main_activity)
        tab = (savedInstanceState?.getInt(K_TAB, 0) ?: 0).coerceIn(0, 2)
        historyFilter = (savedInstanceState?.getInt(K_FILTER, 0) ?: 0).coerceIn(0, 3)

        bindViews()
        setupInsets()
        setupStatic()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
        if (resumed) render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(K_TAB, tab)
        outState.putInt(K_FILTER, historyFilter)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        AracStore.addListener(storeListener)
        render()
        updateNotifBanner()
        maybeAskNotificationsOnce()
        AracReminders.schedule(this)
    }

    override fun onPause() {
        resumed = false
        AracStore.removeListener(storeListener)
        content.removeCallbacks(renderNow)
        super.onPause()
    }

    /** A notification can open this screen on a given vehicle. */
    private fun handleIntent(i: Intent?) {
        val id = i?.getLongExtra(EXTRA_VEHICLE, 0L) ?: 0L
        if (id > 0L) {
            i?.removeExtra(EXTRA_VEHICLE)
            if (AracStore.vehicle(this, id) != null) AracStore.setSelected(this, id)
        }
    }

    /* ---------------- Setup ---------------- */

    private fun bindViews() {
        content = findViewById(R.id.arac_main_content)
        titleView = findViewById(R.id.arac_main_title)
        notifBanner = findViewById(R.id.arac_main_notif)
        chipsScroll = findViewById(R.id.arac_main_vehicles)
        chipRow = findViewById(R.id.arac_main_vehicle_chips)
        welcome = findViewById(R.id.arac_main_welcome)
        section = findViewById(R.id.arac_main_vehicle_section)
        hero = findViewById(R.id.arac_main_hero)
        heroTile = findViewById(R.id.arac_main_hero_tile)
        heroEmoji = findViewById(R.id.arac_main_hero_emoji)
        heroName = findViewById(R.id.arac_main_hero_name)
        heroLine = findViewById(R.id.arac_main_hero_line)
        kmBox = findViewById(R.id.arac_main_km_box)
        heroKm = findViewById(R.id.arac_main_km)
        heroUpdated = findViewById(R.id.arac_main_km_updated)
        heroNudge = findViewById(R.id.arac_main_km_nudge)
        ringBox = findViewById(R.id.arac_main_ring_box)
        ring = findViewById(R.id.arac_main_ring)
        ringLabel = findViewById(R.id.arac_main_ring_label)
        tabs = findViewById(R.id.arac_main_tabs)
        tabContent = findViewById(R.id.arac_main_tab_content)
        fab = findViewById(R.id.arac_main_fab)
    }

    private fun setupInsets() {
        val side = aracDp(20)
        val fabMargin = aracDp(22)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.arac_main_root)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            content.setPadding(bars.left + side, bars.top, bars.right + side, bars.bottom + aracDp(120))
            fab.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = bars.bottom + aracDp(24)
                marginEnd = bars.right + fabMargin
            }
            insets
        }
    }

    private fun setupStatic() {
        findViewById<ImageView>(R.id.arac_main_settings).apply {
            background = AracGlass.circle(this@MainActivity)
            aracPressSpring(0.9f)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }

        notifBanner.background = AracGlass.card(this, 20f)
        findViewById<ImageView>(R.id.arac_main_notif_icon).imageTintList =
            ColorStateList.valueOf(aracColor(R.attr.arac_accent, Color.BLUE))
        findViewById<TextView>(R.id.arac_main_notif_action).apply {
            background = AracGlass.accentPill(this@MainActivity)
            aracPressSpring()
            setOnClickListener { enableNotifications() }
        }

        welcome.background = AracGlass.card(this, 28f)
        findViewById<TextView>(R.id.arac_main_add_vehicle).apply {
            background = AracGlass.accentPill(this@MainActivity)
            aracPressSpring()
            setOnClickListener { openNewVehicle() }
        }

        hero.background = AracGlass.card(this, 28f)
        findViewById<ImageView>(R.id.arac_main_edit_vehicle).apply {
            background = AracGlass.circle(this@MainActivity)
            aracPressSpring(0.9f)
            setOnClickListener { current?.let { startActivity(VehicleEditActivity.intent(this@MainActivity, it.id)) } }
        }
        kmBox.aracPressSpring(0.97f)
        kmBox.setOnClickListener { askKm() }
        ringBox.aracPressSpring(0.95f)
        ringBox.setOnClickListener {
            val v = current ?: return@setOnClickListener
            val s = currentStatuses.firstOrNull() ?: return@setOnClickListener
            startActivity(ItemEditActivity.intent(this, v.id, s.item.id))
        }

        setupQuick(R.id.arac_main_quick_fuel, AracRecordKind.FUEL.emoji, R.string.arac_main_quick_fuel) {
            openRecord(AracRecordKind.FUEL)
        }
        setupQuick(R.id.arac_main_quick_service, AracRecordKind.SERVICE.emoji, R.string.arac_main_quick_service) {
            openRecord(AracRecordKind.SERVICE)
        }
        setupQuick(R.id.arac_main_quick_expense, AracRecordKind.EXPENSE.emoji, R.string.arac_main_quick_expense) {
            openRecord(AracRecordKind.EXPENSE)
        }
        setupQuick(R.id.arac_main_quick_km, "📍", R.string.arac_main_quick_km) { askKm() }

        tabs.setSegments(
            listOf(
                getString(R.string.arac_main_tab_reminders),
                getString(R.string.arac_main_tab_history),
                getString(R.string.arac_main_tab_stats),
            )
        )
        tabs.setSelectedIndex(tab, false)
        tabs.setOnSegmentSelectedListener { i ->
            tab = i
            renderTab()
        }

        fab.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(aracColor(R.attr.arac_accent, Color.BLUE), aracColor(R.attr.arac_accent2, Color.BLUE)),
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(aracDp(1), 0x40FFFFFF)
        }
        fab.aracPressSpring(0.88f)
        fab.setOnClickListener { showAddMenu() }
    }

    private fun setupQuick(id: Int, emoji: String, label: Int, onClick: () -> Unit) {
        val v = findViewById<View>(id)
        v.background = AracGlass.card(this, 20f)
        v.findViewById<TextView>(R.id.arac_main_quick_emoji).text = emoji
        v.findViewById<TextView>(R.id.arac_main_quick_label).setText(label)
        v.contentDescription = getString(label)
        v.aracPressSpring(0.94f)
        v.setOnClickListener { onClick() }
    }

    /* ---------------- Actions ---------------- */

    private fun openNewVehicle() = startActivity(VehicleEditActivity.intent(this))

    private fun openRecord(kind: AracRecordKind) {
        val v = current ?: return openNewVehicle()
        startActivity(RecordEditActivity.intent(this, v.id, null, kind))
    }

    private fun askKm() {
        val v = current ?: return
        val steps = listOf(100, 500, 1000)
        AracDialogs.numberInput(
            this,
            title = getString(R.string.arac_main_km_title),
            message = getString(R.string.arac_main_km_message),
            initial = if (v.km > 0) v.km.toDouble() else null,
            decimals = 0,
            suffix = getString(R.string.arac_km_unit),
            presets = if (v.km > 0) steps.map { (v.km + it).toDouble() } else emptyList(),
            presetLabel = { p -> "+" + AracText.number(this, (p - v.km).roundToInt()) },
            min = 0.0,
            max = 9_999_999.0,
        ) { value ->
            if (value != null) {
                AracStore.updateKm(this, v.id, value.roundToInt())
                AracReminders.schedule(this)
            }
        }
    }

    private fun showAddMenu() {
        val v = current
        if (v == null) {
            openNewVehicle()
            return
        }
        val options = listOf(
            AracOption(AracRecordKind.FUEL.emoji, getString(R.string.arac_main_menu_fuel), getString(R.string.arac_main_menu_fuel_sub)),
            AracOption(AracRecordKind.SERVICE.emoji, getString(R.string.arac_main_menu_service), getString(R.string.arac_main_menu_service_sub)),
            AracOption(AracRecordKind.EXPENSE.emoji, getString(R.string.arac_main_menu_expense), getString(R.string.arac_main_menu_expense_sub)),
            AracOption("🔔", getString(R.string.arac_main_menu_item), getString(R.string.arac_main_menu_item_sub)),
            AracOption("📍", getString(R.string.arac_main_menu_km), AracText.km(this, v.km)),
            AracOption("🚘", getString(R.string.arac_main_menu_vehicle), getString(R.string.arac_main_menu_vehicle_sub)),
        )
        AracDialogs.choice(this, getString(R.string.arac_main_menu_title), options) { i ->
            when (i) {
                0 -> openRecord(AracRecordKind.FUEL)
                1 -> openRecord(AracRecordKind.SERVICE)
                2 -> openRecord(AracRecordKind.EXPENSE)
                3 -> AracMainReminders.pickType(this, v)
                4 -> askKm()
                5 -> openNewVehicle()
            }
        }
    }

    /* ---------------- Notifications ---------------- */

    private fun needsPermission(): Boolean = Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    private fun updateNotifBanner() {
        val show = AracStore.vehicles(this).isNotEmpty() && !AracNotifier.canPost(this) &&
            (AracPrefs.askedNotifications(this) || Build.VERSION.SDK_INT < 33)
        notifBanner.visibility = if (show) View.VISIBLE else View.GONE
    }

    /** Asks once, after the first vehicle was added (the reason is clear then). */
    private fun maybeAskNotificationsOnce() {
        if (AracStore.vehicles(this).isEmpty() || AracPrefs.askedNotifications(this)) return
        if (needsPermission()) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            AracPrefs.setAskedNotifications(this)
        }
    }

    private fun enableNotifications() {
        if (needsPermission() && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        val intents = listOf(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        )
        for (i in intents) {
            try {
                startActivity(i)
                return
            } catch (e: ActivityNotFoundException) {
                // try the next one
            }
        }
    }

    /* ---------------- Rendering ---------------- */

    private fun render() {
        val vehicles = AracStore.vehicles(this)
        val v = AracStore.selected(this)
        current = v
        if (v == null) {
            currentStatuses = emptyList()
            titleView.setText(R.string.arac_main_title)
            welcome.visibility = View.VISIBLE
            section.visibility = View.GONE
            chipsScroll.visibility = View.GONE
            notifBanner.visibility = View.GONE
            return
        }
        titleView.setText(if (vehicles.size > 1) R.string.arac_main_title else R.string.app_name)
        welcome.visibility = View.GONE
        section.visibility = View.VISIBLE
        renderChips(vehicles, v)
        currentStatuses = AracCalc.statuses(this, v)
        renderHero(v, currentStatuses)
        updateNotifBanner()
        renderTab()
    }

    private fun renderChips(vehicles: List<AracVehicle>, selected: AracVehicle) {
        chipRow.removeAllViews()
        if (vehicles.size <= 1) {
            chipsScroll.visibility = View.GONE
            return
        }
        chipsScroll.visibility = View.VISIBLE
        vehicles.forEachIndexed { i, v ->
            val chip = AracChips.make(this, "${v.type.emoji}  ${v.name}", 38)
            chip.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, aracDp(38)).apply {
                if (i > 0) marginStart = aracDp(8)
            }
            AracChips.style(chip, v.id == selected.id)
            chip.setOnClickListener {
                if (v.id != selected.id) AracStore.setSelected(this, v.id)
            }
            chipRow.addView(chip)
        }
        val add = AracChips.make(this, "+", 38)
        add.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, aracDp(38)).apply {
            marginStart = aracDp(8)
        }
        add.contentDescription = getString(R.string.arac_main_add_vehicle)
        add.setOnClickListener { openNewVehicle() }
        chipRow.addView(add)
    }

    private fun renderHero(v: AracVehicle, statuses: List<AracStatus>) {
        val color = AracPalette.color(v.color)
        heroTile.background = AracGlass.iconTile(this, color, 15f)
        heroEmoji.text = v.type.emoji
        heroName.text = v.name
        val line = AracText.vehicleLine(this, v)
        heroLine.text = line
        heroLine.visibility = if (line.isBlank()) View.GONE else View.VISIBLE

        heroKm.text = if (v.km > 0) AracText.km(this, v.km) else getString(R.string.arac_main_km_enter)
        val since = AracCalc.daysSinceKm(v)
        heroUpdated.text = when {
            since == null || v.km <= 0 -> getString(R.string.arac_main_km_tap)
            since == 0L -> getString(R.string.arac_main_updated_today)
            since == 1L -> getString(R.string.arac_main_updated_yesterday)
            else -> resources.getQuantityString(R.plurals.arac_main_updated_days, since.toInt().coerceAtMost(99999), since.toInt())
        }
        val kmBased = statuses.any { it.dueKm > 0 || it.item.intervalKm > 0 }
        heroNudge.visibility = if (kmBased && since != null && since >= 14) View.VISIBLE else View.GONE
        kmBox.contentDescription = getString(R.string.arac_main_km_desc, heroKm.text, heroUpdated.text)

        val top = statuses.firstOrNull()
        if (top == null) {
            ringBox.visibility = View.GONE
            return
        }
        ringBox.visibility = View.VISIBLE
        val accent = aracColor(R.attr.arac_accent, Color.BLUE)
        val lc = AracText.levelColor(top.level, accent)
        val (num, unit) = AracText.countdown(this, top)
        ring.number = num
        ring.unit = unit
        if (top.level == AracLevel.OK) {
            ring.setColors(accent, aracColor(R.attr.arac_accent2, accent))
        } else {
            ring.setColors(lc, aracAlpha(lc, 0.7f))
        }
        ring.setProgress(if (top.level == AracLevel.DONE) 1f else top.progress)
        val name = AracText.itemTitle(this, top.item)
        ringLabel.text = "${top.item.type.emoji} $name"
        ringBox.contentDescription = getString(R.string.arac_main_ring_desc, name, "$num $unit".trim())
    }

    private fun renderTab() {
        val v = current ?: return
        tabContent.removeAllViews()
        when (tab) {
            0 -> AracMainReminders.render(this, tabContent, v, currentStatuses)
            1 -> AracMainHistory.render(this, tabContent, v, historyFilter) { f ->
                historyFilter = f
                renderTab()
            }
            else -> AracMainStats.render(this, tabContent, v) { AracMainHistory.pickKind(this, v) }
        }
    }

    companion object {
        /** Opens the screen on this vehicle (from a notification). */
        const val EXTRA_VEHICLE = "vehicle_id"
        private const val K_TAB = "tab"
        private const val K_FILTER = "history_filter"
    }
}
