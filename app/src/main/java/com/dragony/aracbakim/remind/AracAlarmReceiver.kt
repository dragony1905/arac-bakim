package com.dragony.aracbakim.remind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The daily reminder alarm, plus restart / app update / clock changes: show what is due, set the next alarm. */
class AracAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                AracNotifier.createChannels(app)
                AracReminders.sync(app)
            } catch (e: Exception) {
                // never crash the receiver; the next alarm or app start tries again
                try { AracReminders.schedule(app) } catch (ignored: Exception) { }
            } finally {
                pending.finish()
            }
        }.start()
    }
}
