package com.dragony.aracbakim.remind

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dragony.aracbakim.R
import com.dragony.aracbakim.data.AracCalc
import com.dragony.aracbakim.data.AracItem
import com.dragony.aracbakim.data.AracLevel
import com.dragony.aracbakim.data.AracPrefs
import com.dragony.aracbakim.data.AracStatus
import com.dragony.aracbakim.data.AracStore
import com.dragony.aracbakim.data.AracVehicle
import com.dragony.aracbakim.ui.AracText
import com.dragony.aracbakim.ui.ItemEditActivity
import com.dragony.aracbakim.ui.MainActivity
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The reminder notifications ("🛢️ Oil change · My car" — "In 7 days · 12 Mar 2027"). */
object AracNotifier {

    const val CHANNEL = "arac_reminders"
    private const val TAG = "arac"
    private const val TAG_NUDGE = "arac_nudge"

    private const val SLOT_DATE = 0
    private const val SLOT_KM = 1
    private const val SLOT_TEST = 2

    fun createChannels(base: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val ctx = AracPrefs.localized(base)
        val nm = base.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            CHANNEL, ctx.getString(R.string.arac_channel), NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = ctx.getString(R.string.arac_channel_desc) }
        nm.createNotificationChannel(ch)
    }

    fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    /* ---------------- Text ---------------- */

    private fun title(ctx: Context, v: AracVehicle, item: AracItem): String =
        "${item.type.emoji}  ${AracText.itemTitle(ctx, item)} · ${v.name}"

    /** "In 7 days · 12 Mar 2027", "Today · 12 Mar 2027" or "Overdue · 12 Mar 2027". */
    private fun dateText(ctx: Context, due: LocalDate): String {
        val left = ChronoUnit.DAYS.between(LocalDate.now(), due)
        val whenText = if (left < 0) ctx.getString(R.string.arac_main_notif_overdue) else AracText.relative(ctx, left)
        return whenText + " · " + AracText.date(ctx, due)
    }

    /** "1.000 km left (130.000 km)" or "Overdue · 250 km over". */
    private fun kmText(ctx: Context, dueKm: Int, left: Int): String =
        if (left < 0) ctx.getString(R.string.arac_main_notif_km_over, AracText.number(ctx, -left))
        else ctx.getString(R.string.arac_main_notif_km_left, AracText.number(ctx, left), AracText.number(ctx, dueKm))

    /** One line for any status (used by the test notification). */
    private fun statusText(ctx: Context, s: AracStatus): String {
        if (s.level == AracLevel.DONE) return AracText.dueLine(ctx, s)
        val d = s.daysLeft
        val k = s.kmLeft
        val due = s.dueDate
        if (k != null && k < 0) return kmText(ctx, s.dueKm, k)
        val est = s.estDate
        val kmFirst = k != null && (d == null || (est != null && est.isBefore(LocalDate.now().plusDays(d))))
        return if (kmFirst && k != null) kmText(ctx, s.dueKm, k)
        else if (due != null) dateText(ctx, due)
        else AracText.dueLine(ctx, s)
    }

    /* ---------------- Showing ---------------- */

    private fun itemOpenIntent(base: Context, v: AracVehicle, item: AracItem, slot: Int): PendingIntent {
        val main = Intent(base, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_VEHICLE, v.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val edit = ItemEditActivity.intent(base, v.id, item.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivities(
            base, requestCode(item.id, slot), arrayOf(main, edit),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun requestCode(id: Long, slot: Int): Int = ((id * 4 + slot) and 0x3FFFFFFF).toInt()

    private fun post(base: Context, tag: String, id: Int, builder: NotificationCompat.Builder): Boolean {
        if (!canPost(base)) return false
        return try {
            NotificationManagerCompat.from(base).notify(tag, id, builder.build())
            true
        } catch (se: SecurityException) {
            // the permission was taken away in the meantime
            false
        } catch (e: Exception) {
            false
        }
    }

    private fun builder(base: Context, color: Int, title: String, text: String, note: String, open: PendingIntent) =
        NotificationCompat.Builder(base, CHANNEL)
            .setSmallIcon(R.drawable.arac_ic_notif)
            .setColor(color)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (note.isBlank()) text else text + "\n" + note.trim()))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())

    private fun showItem(base: Context, v: AracVehicle, item: AracItem, text: String, slot: Int): Boolean {
        val ctx = AracPrefs.localized(base)
        val b = builder(base, item.type.color, title(ctx, v, item), text, item.note, itemOpenIntent(base, v, item, slot))
        return post(base, TAG, requestCode(item.id, slot), b)
    }

    /** A date reminder for [item], due on [due]. */
    fun showDate(base: Context, v: AracVehicle, item: AracItem, due: LocalDate) {
        val ctx = AracPrefs.localized(base)
        showItem(base, v, item, dateText(ctx, due), SLOT_DATE)
    }

    /** A km reminder: [left] km to go before [dueKm] (negative = passed). */
    fun showKm(base: Context, v: AracVehicle, item: AracItem, dueKm: Int, left: Int) {
        val ctx = AracPrefs.localized(base)
        showItem(base, v, item, kmText(ctx, dueKm, left), SLOT_KM)
    }

    /** "Update the odometer": the km was entered [days] days ago. Opens the main screen. */
    fun showNudge(base: Context, v: AracVehicle, days: Long) {
        val ctx = AracPrefs.localized(base)
        val open = PendingIntent.getActivity(
            base, ((v.id and 0x0FFFFFFF) + 0x40000000L).toInt(),
            Intent(base, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_VEHICLE, v.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = ctx.getString(R.string.arac_main_notif_nudge_text, v.name, days.toInt().coerceAtMost(9999))
        val b = builder(
            base, AracPrefs.accentColor(base),
            "${v.type.emoji}  " + ctx.getString(R.string.arac_main_notif_nudge_title), text, "", open,
        )
        post(base, TAG_NUDGE, (v.id and 0x3FFFFFFF).toInt(), b)
    }

    /**
     * A sample for the most urgent reminder of the selected vehicle (or any vehicle), from
     * Settings ("Send a test notification"). False when there are no reminders or notifications are off.
     */
    fun showTest(base: Context): Boolean {
        if (!canPost(base)) return false
        val ctx = AracPrefs.localized(base)
        val selected = AracStore.selected(base)
        val order = listOfNotNull(selected) + AracStore.vehicles(base).filter { it.id != selected?.id }
        for (v in order) {
            val statuses = AracCalc.statuses(base, v)
            val s = statuses.firstOrNull { it.level != AracLevel.DONE } ?: statuses.firstOrNull() ?: continue
            return showItem(base, v, s.item, statusText(ctx, s), SLOT_TEST)
        }
        return false
    }
}
