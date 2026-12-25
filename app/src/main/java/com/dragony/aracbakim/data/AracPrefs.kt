package com.dragony.aracbakim.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import java.util.Locale
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * Look, language and reminder settings. Stored in "arac_prefs" (on the phone only).
 */
object AracPrefs {

    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"
    const val MODE_BLACK = "black"
    const val MODE_WHITE = "white"
    val modes = listOf(MODE_SYSTEM, MODE_LIGHT, MODE_DARK, MODE_BLACK, MODE_WHITE)

    const val ACCENT_OCEAN = "ocean"
    const val ACCENT_TEAL = "teal"
    const val ACCENT_LAVENDER = "lavender"
    const val ACCENT_ROSE = "rose"
    const val ACCENT_SUNSET = "sunset"
    val accents = listOf(ACCENT_OCEAN, ACCENT_TEAL, ACCENT_LAVENDER, ACCENT_ROSE, ACCENT_SUNSET)
    const val DEFAULT_ACCENT = ACCENT_OCEAN

    /** "" = follow the phone, "tr", "en" */
    val languages = listOf("", "tr", "en")

    private const val PREFS = "arac_prefs"
    private const val K_MODE = "theme_mode"
    private const val K_ACCENT = "accent"
    private const val K_LANG = "language"
    private const val K_REMIND_MIN = "remind_minute_of_day"
    private const val K_LAST_CHECK = "last_check"
    private const val K_ASKED_NOTIF = "asked_notifications"
    private const val K_CURRENCY = "currency"
    private const val K_KM_NUDGE = "km_nudge"
    private const val K_NOTIFIED = "notified_keys"

    /** Currency signs the settings screen offers (shown after the amount, "1.250 ₺"). */
    val currencies = listOf("₺", "$", "€", "£")

    /** Reminder time presets the settings screen offers (minute of day). */
    val REMIND_PRESETS = listOf(8 * 60, 9 * 60, 10 * 60, 12 * 60, 18 * 60, 20 * 60)
    const val DEFAULT_REMIND_MINUTE = 9 * 60

    fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun p(ctx: Context) = prefs(ctx)

    fun themeMode(ctx: Context): String =
        p(ctx).getString(K_MODE, MODE_SYSTEM)?.takeIf { it in modes } ?: MODE_SYSTEM

    fun setThemeMode(ctx: Context, v: String) {
        p(ctx).edit().putString(K_MODE, v).apply()
        applyNightMode(ctx)
    }

    fun accent(ctx: Context): String =
        p(ctx).getString(K_ACCENT, DEFAULT_ACCENT)?.takeIf { it in accents } ?: DEFAULT_ACCENT

    fun setAccent(ctx: Context, v: String) = p(ctx).edit().putString(K_ACCENT, v).apply()

    fun language(ctx: Context): String =
        p(ctx).getString(K_LANG, "")?.takeIf { it in languages } ?: ""

    /** Saves and switches the app's language (the open screens are recreated by AppCompat). */
    fun setLanguage(ctx: Context, v: String) {
        p(ctx).edit().putString(K_LANG, v).apply()
        AppCompatDelegate.setApplicationLocales(
            if (v.isBlank()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(v)
        )
    }

    /** Time of day the reminders arrive, as minutes after midnight (default 09:00). */
    fun remindMinute(ctx: Context): Int =
        p(ctx).getInt(K_REMIND_MIN, DEFAULT_REMIND_MINUTE).coerceIn(0, 24 * 60 - 1)

    fun setRemindMinute(ctx: Context, v: Int) =
        p(ctx).edit().putInt(K_REMIND_MIN, v.coerceIn(0, 24 * 60 - 1)).apply()

    /** "09:00" for a minute of day. */
    fun formatMinute(v: Int): String = String.format(Locale.ROOT, "%02d:%02d", v / 60, v % 60)

    /** Last moment the reminders were checked (0 = never). */
    fun lastCheck(ctx: Context): Long = p(ctx).getLong(K_LAST_CHECK, 0L)
    fun setLastCheck(ctx: Context, v: Long) = p(ctx).edit().putLong(K_LAST_CHECK, v).apply()

    fun askedNotifications(ctx: Context): Boolean = p(ctx).getBoolean(K_ASKED_NOTIF, false)
    fun setAskedNotifications(ctx: Context) = p(ctx).edit().putBoolean(K_ASKED_NOTIF, true).apply()

    fun currency(ctx: Context): String = p(ctx).getString(K_CURRENCY, "₺")?.takeIf { it.isNotBlank() } ?: "₺"
    fun setCurrency(ctx: Context, v: String) = p(ctx).edit().putString(K_CURRENCY, v).apply()

    /** Remind to enter the odometer when it was not updated for 14 days (default on). */
    fun kmNudge(ctx: Context): Boolean = p(ctx).getBoolean(K_KM_NUDGE, true)
    fun setKmNudge(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(K_KM_NUDGE, v).apply()

    /** Keys of reminders already shown (so a km reminder or a nudge is shown once). */
    fun wasNotified(ctx: Context, key: String): Boolean =
        p(ctx).getStringSet(K_NOTIFIED, emptySet())?.contains(key) == true

    fun markNotified(ctx: Context, key: String) {
        val cur = (p(ctx).getStringSet(K_NOTIFIED, emptySet()) ?: emptySet()).toMutableList()
        cur.remove(key)
        cur.add(key)
        val keep = if (cur.size > 300) cur.takeLast(300) else cur
        p(ctx).edit().putStringSet(K_NOTIFIED, keep.toSet()).apply()
    }

    /** Changes whenever the look changes, so open screens know to recreate themselves. */
    fun stamp(ctx: Context): String = themeMode(ctx) + "/" + accent(ctx)

    /** Light / dark follows the mode: black counts as dark, white as light. */
    fun applyNightMode(ctx: Context) {
        AppCompatDelegate.setDefaultNightMode(
            when (themeMode(ctx)) {
                MODE_LIGHT, MODE_WHITE -> AppCompatDelegate.MODE_NIGHT_NO
                MODE_DARK, MODE_BLACK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    /** Accent color as a plain int, for places without a theme (notifications). */
    fun accentColor(ctx: Context): Int = when (accent(ctx)) {
        ACCENT_TEAL -> 0xFF0D9488.toInt()
        ACCENT_OCEAN -> 0xFF2563EB.toInt()
        ACCENT_ROSE -> 0xFFE11D48.toInt()
        ACCENT_SUNSET -> 0xFFEA580C.toInt()
        else -> 0xFF7C3AED.toInt()
    }

    /** [ctx] with the app's chosen language, for text built outside a screen (notifications). */
    fun localized(ctx: Context): Context {
        val lang = language(ctx)
        if (lang.isBlank()) return ctx
        val config = Configuration(ctx.resources.configuration)
        config.setLocale(Locale.forLanguageTag(lang))
        return ctx.createConfigurationContext(config)
    }
}
