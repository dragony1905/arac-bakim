package com.dragony.aracbakim

import android.app.Application
import com.dragony.aracbakim.data.AracPrefs
import com.dragony.aracbakim.remind.AracNotifier
import com.dragony.aracbakim.remind.AracReminders

/** Startup: light/dark mode, the reminder channel, then catch up on reminders and set the next alarm. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AracPrefs.applyNightMode(this)
        AracNotifier.createChannels(this)
        val app = this
        Thread {
            try {
                AracReminders.sync(app)
            } catch (e: Exception) {
                // reminders are retried by the next alarm or app start
            }
        }.start()
    }
}
