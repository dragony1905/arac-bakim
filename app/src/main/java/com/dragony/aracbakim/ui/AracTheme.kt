package com.dragony.aracbakim.ui

import android.app.Activity
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.dragony.aracbakim.data.AracPrefs
import com.dragony.aracbakim.R

/** Maps the shared [AracPrefs] choices (look and accent) to Arac's theme overlays. */
internal object AracTheme {

    private fun accentOverlay(id: String): Int = when (id) {
        "teal" -> R.style.ThemeOverlay_Arac_Teal
        "lavender" -> R.style.ThemeOverlay_Arac_Lavender
        "rose" -> R.style.ThemeOverlay_Arac_Rose
        "sunset" -> R.style.ThemeOverlay_Arac_Sunset
        else -> R.style.ThemeOverlay_Arac_Ocean
    }

    /** Call before super.onCreate so the views are inflated with the right colors. */
    fun apply(activity: Activity) {
        val theme = activity.theme
        theme.applyStyle(accentOverlay(AracPrefs.accent(activity)), true)
        when (AracPrefs.themeMode(activity)) {
            "black" -> theme.applyStyle(R.style.ThemeOverlay_Arac_Black, true)
            "white" -> theme.applyStyle(R.style.ThemeOverlay_Arac_White, true)
        }
    }
}

/**
 * Base for Arac's screens: applies the accent / plain overlays, draws edge-to-edge, and
 * recreates itself when the look was changed in Settings.
 */
abstract class AracBaseActivity : AppCompatActivity() {

    private var themeStamp: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AracTheme.apply(this)
        themeStamp = AracPrefs.stamp(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            val light = !aracIsNight()
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    override fun onResume() {
        super.onResume()
        val now = AracPrefs.stamp(this)
        if (themeStamp != null && themeStamp != now) {
            themeStamp = now
            recreate()
        }
    }
}
