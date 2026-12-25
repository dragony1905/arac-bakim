package com.dragony.aracbakim.remind

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.dragony.aracbakim.data.AracCalc
import com.dragony.aracbakim.data.AracItem
import com.dragony.aracbakim.data.AracPrefs
import com.dragony.aracbakim.data.AracStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Reminder timing. One daily alarm at the reminder time ([AracPrefs.remindMinute]); when it
 * fires (or the app opens, or the phone restarts) [sync] shows:
 *  - date reminders whose moment (due day minus N days, at the reminder time) fell between the
 *    last check and now,
 *  - km reminders once the estimated km left is at or under the item's limit (once per due km),
 *    and once more when the km is passed,
 *  - a weekly nudge to enter the odometer when it is 14+ days old and something is due by km.
 * Every shown reminder is remembered by a key, so nothing repeats. No exact-alarm permission:
 * setAndAllowWhileIdle may arrive a few minutes late, which is fine here.
 */
object AracReminders {

    const val ACTION_FIRE = "com.dragony.aracbakim.action.REMIND"

    private fun millis(date: LocalDate, minuteOfDay: Int): Long =
        LocalDateTime.of(date, LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** The next reminder-time moment after [now] (today's if still ahead, else tomorrow's). */
    fun nextMoment(ctx: Context, now: Long = System.currentTimeMillis()): Long {
        val minute = AracPrefs.remindMinute(ctx)
        val today = LocalDate.now()
        val t = millis(today, minute)
        return if (t > now) t else millis(today.plusDays(1), minute)
    }

    private fun hasKmItems(items: List<AracItem>): Boolean =
        items.any { AracCalc.nextDueKm(it) > 0 || it.intervalKm > 0 }

    /**
     * Shows what came due since the last check and sets the next alarm. Called on app start,
     * from the alarm, after a restart and when the clock changes.
     */
    @Synchronized
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        val last = AracPrefs.lastCheck(app)
        if (last > 0L && now > last) {
            try {
                checkDue(app, last, now)
            } catch (e: Exception) {
                // a bad record must not stop the alarm from being set again
            }
        }
        AracPrefs.setLastCheck(app, now)
        schedule(app)
    }

    private fun checkDue(app: Context, last: Long, now: Long) {
        val minute = AracPrefs.remindMinute(app)
        val today = LocalDate.now()
        val records = AracStore.records(app)
        val nudgeOn = AracPrefs.kmNudge(app)
        for (v in AracStore.vehicles(app)) {
            val items = AracStore.itemsOf(app, v.id)
            if (items.isEmpty()) continue
            val perDay = AracCalc.kmPerDay(v, records)
            for (item in items) {
                // Date reminders
                val due = AracCalc.nextDueDate(item)
                if (due != null && !today.isAfter(due.plusDays(1))) {
                    val hits = item.remindDays.filter { d ->
                        val at = millis(due.minusDays(d.toLong()), minute)
                        at > last && at <= now
                    }
                    val fresh = hits.filter { d -> !AracPrefs.wasNotified(app, dateKey(item, due, d)) }
                    if (fresh.isNotEmpty()) {
                        hits.forEach { d -> AracPrefs.markNotified(app, dateKey(item, due, d)) }
                        AracNotifier.showDate(app, v, item, due)
                    }
                }
                // Km reminders
                val st = AracCalc.status(item, v, perDay, today)
                val left = st.kmLeft
                if (left != null && st.dueKm > 0) {
                    val kKey = "k:${item.id}:${st.dueKm}"
                    val oKey = "ko:${item.id}:${st.dueKm}"
                    if (left < 0) {
                        if (!AracPrefs.wasNotified(app, oKey)) {
                            AracPrefs.markNotified(app, oKey)
                            AracPrefs.markNotified(app, kKey)
                            AracNotifier.showKm(app, v, item, st.dueKm, left)
                        }
                    } else if (item.remindKm > 0 && left <= item.remindKm) {
                        if (!AracPrefs.wasNotified(app, kKey)) {
                            AracPrefs.markNotified(app, kKey)
                            AracNotifier.showKm(app, v, item, st.dueKm, left)
                        }
                    }
                }
            }
            // Odometer nudge, at most once a week per vehicle
            if (nudgeOn && hasKmItems(items)) {
                val since = AracCalc.daysSinceKm(v)
                if (since != null && since >= 14) {
                    val week = Math.floorDiv(today.toEpochDay() + 3, 7L) // weeks start on Monday
                    val nKey = "n:${v.id}:$week"
                    if (!AracPrefs.wasNotified(app, nKey)) {
                        AracPrefs.markNotified(app, nKey)
                        AracNotifier.showNudge(app, v, since)
                    }
                }
            }
        }
    }

    private fun dateKey(item: AracItem, due: LocalDate, d: Int): String = "d:${item.id}:${due.toEpochDay()}:$d"

    /** Sets (or clears, when there is nothing to remind about) the single daily alarm. */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            app, 1, Intent(app, AracAlarmReceiver::class.java).setAction(ACTION_FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (AracStore.items(app).isEmpty()) {
            am.cancel(pi)
            return
        }
        val at = nextMoment(app)
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: Exception) {
            try {
                am.set(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (ignored: Exception) {
            }
        }
    }
}
