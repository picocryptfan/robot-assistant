// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import android.util.AtomicFile
import app.heyrobot.R
import app.heyrobot.core.EventText
import app.heyrobot.core.RLog
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.ToolStrings
import app.heyrobot.lock.PhoneLockNow
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.json.JSONArray
import org.json.JSONObject

/**
 * polish-rem-alerts (2.0-gaps gap 2; the user, 21 Nov 2026): Robot rings its own alert for a reminder it added, only when no
 * app on the phone shows calendar alerts. Robot's insert of an alert row makes an entry here (the event, when its alert
 * rings, its words and language) with an exact alarm; at the alarm Robot reads the event again and decides then: gone, no
 * notice; moved, the new time is set; an app now shows alerts, no notice (it rings there); else a notice on its own channel.
 * Only events Robot added have an entry: nothing is written into the event. D18 (polish-mkt-2) uses this receiver too.
 *
 * The file holds this phone's event ids, so it is never in a backup (core RestoreSafety): a restored phone has no entries,
 * and the reminders Robot added before ring only where an app shows calendar alerts.
 */
object OwnAlerts {
    const val FILE = "own_alerts.json"
    const val ACTION_RING = "app.heyrobot.action.OWN_ALERT"
    /** fix-ownalerts-open: the alert notice's open has its own action, so it equals no other notice's open on any API level. */
    const val ACTION_OPEN = "app.heyrobot.action.OWN_ALERT_OPEN" // l10n: not text (an intent action)
    const val EXTRA_EVENT = "event"
    const val CHANNEL = "robot_reminders"
    const val RECEIVER = "app.heyrobot.sys.OwnAlertReceiver"
    private const val TAG = "robot_own_alert"
    /** An alarm delivered up to a minute off its time is still that time's (AlarmManager's own slack). */
    private const val SLACK = 60_000L
    private val lock = Any()

    data class Entry(val event: Long, val at: Long, val words: String, val lang: Lang)

    private fun file(ctx: Context) = AtomicFile(File(ctx.filesDir, FILE))

    fun load(ctx: Context): List<Entry> = synchronized(lock) {
        try {
            val f = file(ctx)
            if (!f.baseFile.exists()) emptyList() else JSONArray(String(f.readFully(), Charsets.UTF_8)).let { a ->
                (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
                    Entry(o.getLong("event"), o.getLong("at"), o.optString("words"), Lang.of(o.optString("lang")))
                }
            }
        } catch (t: Throwable) {
            RLog.w("own_alert_load", t)
            emptyList()
        }
    }

    private fun save(ctx: Context, entries: List<Entry>) {
        val f = file(ctx)
        val s = f.startWrite()
        try {
            val a = JSONArray()
            entries.forEach { e -> a.put(JSONObject().put("event", e.event).put("at", e.at).put("words", e.words).put("lang", e.lang.id)) }
            s.write(a.toString().toByteArray(Charsets.UTF_8))
            f.finishWrite(s)
        } catch (t: Throwable) {
            f.failWrite(s)
            throw t
        }
    }

    private fun put(ctx: Context, e: Entry) = synchronized(lock) { save(ctx, load(ctx).filter { it.event != e.event } + e) }
    private fun drop(ctx: Context, event: Long) = synchronized(lock) { save(ctx, load(ctx).filter { it.event != event }) }

    /**
     * Robot's insert wrote [event]'s alert row, ringing first at [at]: its entry and alarm. True when the alert will show:
     * an app shows calendar alerts, or Robot's notifications are allowed (the card says so otherwise).
     */
    fun added(ctx: Context, event: Long, at: Long, words: String, lang: Lang): Boolean {
        try {
            put(ctx, Entry(event, at, words, lang))
            arm(ctx, event, at)
        } catch (t: Throwable) {
            RLog.w("own_alert_add", t)
        }
        return appShowsAlerts(ctx) || canNotify(ctx)
    }

    /** Another app takes the calendar's alert broadcast (Robot's own package left out; `<queries>` lets Robot see it). */
    fun appShowsAlerts(ctx: Context): Boolean = try {
        val i = Intent(CalendarContract.ACTION_EVENT_REMINDER, Uri.parse("content://${CalendarContract.AUTHORITY}/0"))
        ctx.packageManager.queryBroadcastReceivers(i, 0).any { it.activityInfo?.packageName?.let { p -> p != ctx.packageName } == true }
    } catch (t: Throwable) {
        RLog.w("own_alert_apps", t)
        false
    }

    /** Robot may post its reminders: notifications allowed and the reminders' channel not turned off. Creates the channel. */
    fun canNotify(ctx: Context): Boolean = try {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        channel(ctx)
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED && nm.areNotificationsEnabled() &&
            (nm.getNotificationChannel(CHANNEL)?.importance ?: NotificationManager.IMPORTANCE_NONE) != NotificationManager.IMPORTANCE_NONE
    } catch (t: Throwable) {
        RLog.w("own_alert_can_notify", t)
        false
    }

    /**
     * fix-ownalerts-open: a PendingIntent is its request code and its Intent less the extras, so the code (the event's low
     * 32 bits) alone let two events, or an event and another notice's code, share one; the event's full id makes it its own.
     */
    private fun identity(what: String, event: Long): String = "own-alert-$what:$event" // l10n: not text (a PendingIntent's identity)

    /** Intent.setIdentifier is API 29: on 28 the intent stays as it was (the open still has its own action). */
    private fun identified(i: Intent, what: String, event: Long): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) i.setIdentifier(identity(what, event)) else i

    private fun intent(ctx: Context, event: Long): PendingIntent = PendingIntent.getBroadcast(ctx, event.toInt(),
        identified(Intent(ACTION_RING).setClassName(ctx.packageName, RECEIVER).putExtra(EXTRA_EVENT, event), "ring", event),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun arm(ctx: Context, event: Long, at: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val t = maxOf(at, System.currentTimeMillis())
        if (RoutineAlarms.exact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, intent(ctx, event))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, intent(ctx, event))
    }

    /**
     * check-polish-rem-alerts 1 and 4: Robot moved or deleted [event] (the panel's "no, make it 8" and "undo that", the
     * Calendar screen's Save and Delete). Its entry's time is worked out again from now and its alarm set there (the same
     * PendingIntent, so the old time's alarm goes), or the entry and its alarm go when no alert of it is left to ring.
     */
    fun changed(ctx: Context, event: Long): Unit = synchronized(lock) {
        val e = load(ctx).firstOrNull { it.event == event } ?: return
        try { again(ctx, e, System.currentTimeMillis()) } catch (t: Throwable) { RLog.w("own_alert_changed", t) }
    }

    /** [e]'s first alert at [from] or later, read from the calendar now: its entry and alarm, or neither when none. */
    private fun again(ctx: Context, e: Entry, from: Long) {
        val due = next(ctx, e.event, from)
        if (due == null) {
            drop(ctx, e.event)
            ctx.getSystemService(AlarmManager::class.java).cancel(intent(ctx, e.event))
        } else {
            put(ctx, e.copy(at = due.alert))
            arm(ctx, e.event, due.alert)
        }
    }

    /** After a restart or an update (every alarm gone): each entry's alarm again; one that passed meanwhile goes off now. */
    fun rearm(ctx: Context): Unit = load(ctx).forEach { e -> try { arm(ctx, e.event, e.at) } catch (t: Throwable) { RLog.w("own_alert_rearm", t) } }

    /**
     * check-polish-rem-alerts 2: the clock or the zone changed. Each entry's time is worked out again (an all-day one's from
     * the new zone's midnight), from its old time when that came first, so one due meanwhile still rings, now.
     */
    fun recompute(ctx: Context): Unit = synchronized(lock) {
        val now = System.currentTimeMillis()
        load(ctx).forEach { e -> try { again(ctx, e, minOf(e.at, now) - SLACK) } catch (t: Throwable) { RLog.w("own_alert_recompute", t) } }
    }

    /** An occurrence of the event: its start, whether all-day, and when its alert rings. */
    private data class Due(val begin: Long, val allDay: Boolean, val alert: Long)

    /** The first occurrence of [event] whose alert rings at [from] or later, with its alert row as it is now; null when none. */
    private fun next(ctx: Context, event: Long, from: Long): Due? {
        val cr = ctx.contentResolver
        val allDay = cr.query(ContentUris.withAppendedId(Events.CONTENT_URI, event), arrayOf(Events._ID, Events.DELETED, Events.ALL_DAY), null, null, null)?.use { c ->
            if (!c.moveToFirst() || (!c.isNull(1) && c.getInt(1) != 0)) return null
            !c.isNull(2) && c.getInt(2) != 0
        } ?: return null
        val minutes = cr.query(Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES, Reminders.METHOD), "${Reminders.EVENT_ID} = ?", arrayOf(event.toString()), null)?.use { c ->
            generateSequence { if (c.moveToNext()) c else null }
                .filter { it.isNull(1) || it.getInt(1) == Reminders.METHOD_ALERT || it.getInt(1) == Reminders.METHOD_DEFAULT }
                .map { it.getInt(0) }.firstOrNull()
        } ?: return null
        fun alertOf(begin: Long): Long = if (allDay) {
            Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - minutes * 60_000L
        } else begin - minutes * 60_000L
        // All-day occurrences start at UTC midnight: a day either side covers every zone.
        val lo = from + minutes * 60_000L - 86_400_000L * 2
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, lo); ContentUris.appendId(it, from + 400L * 86_400_000L) }.build()
        return cr.query(uri, arrayOf(Instances.BEGIN, Instances.EVENT_ID), "${Instances.EVENT_ID} = ?", arrayOf(event.toString()), null)?.use { c ->
            generateSequence { if (c.moveToNext()) c.getLong(0) else null }.toList()
        }.orEmpty().map { Due(it, allDay, alertOf(it)) }.filter { it.alert >= from }.minByOrNull { it.alert }
    }

    /**
     * [event]'s alarm went off. Its entry's time is the moment (never the wall clock: an alarm may come late). The event read
     * again decides: gone or its alert removed, the entry goes; moved later, its new time is set; else it rings, as a notice
     * only when no app shows calendar alerts, and a series sets its next time.
     */
    fun ring(ctx: Context, event: Long): Unit = synchronized(lock) {
        val e = load(ctx).firstOrNull { it.event == event } ?: return
        try {
            val due = next(ctx, event, e.at - SLACK)
            when {
                due == null -> drop(ctx, event)
                due.alert > e.at + SLACK -> { put(ctx, e.copy(at = due.alert)); arm(ctx, event, due.alert) }
                else -> {
                    if (!appShowsAlerts(ctx) && canNotify(ctx)) post(ctx, e, due)
                    val after = next(ctx, event, due.alert + SLACK)
                    if (after == null) drop(ctx, event) else { put(ctx, e.copy(at = after.alert)); arm(ctx, event, after.alert) }
                }
            }
        } catch (t: Throwable) {
            RLog.w("own_alert_ring", t)
        }
    }

    private fun channel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, ToolStrings.ownAlertChannel().render(AppLanguage.langs(ctx)),
            NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
    }

    /** The notice: what it is, the words and the time; on the lock screen (and behind Robot's phone lock) only what it is. */
    private fun post(ctx: Context, e: Entry, due: Due) {
        val l = Langs.of(e.lang)
        val title = ToolStrings.ownAlertTitle().render(l)
        val words = e.words.takeUnless { PhoneLockNow.on(ctx) }
        val text = when {
            words == null -> null
            due.allDay -> words
            else -> Instant.ofEpochMilli(due.begin).atZone(ZoneId.systemDefault()).let { t ->
                ToolStrings.ownAlertText("title" to words, "time" to EventText.clock(t.hour, t.minute)).render(l)
            }
        }
        val public = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_robot).setContentTitle(title).build()
        // check-polish-rem-alerts 3: a tap opens Robot's Calendar tab (no Snooze in 2.0).
        val open = PendingIntent.getActivity(ctx, e.event.toInt(), identified(Intent(ACTION_OPEN).setClassName(ctx.packageName, "app.heyrobot.ui.MainActivity") // l10n: not text (a class name)
            .putExtra(AppPages.EXTRA, AppPages.CALENDAR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "open", e.event), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_robot)
            .setContentTitle(title)
            .setWhen(due.alert)
            .setShowWhen(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
        text?.let { b.setContentText(it).setStyle(Notification.BigTextStyle().bigText(it)) }
        ctx.getSystemService(NotificationManager::class.java).notify(TAG, e.event.toInt(), b.build())
        RLog.i("own_alert_posted")
    }
}

/**
 * polish-rem-alerts: Robot's own reminder alarms (OwnAlerts), in :voice beside the timers' receiver. Not exported: only
 * Robot's own PendingIntent and the system's BOOT_COMPLETED and MY_PACKAGE_REPLACED reach it (those set the alarms again),
 * and TIME_SET and TIMEZONE_CHANGED (those work the times out again).
 */
class OwnAlertReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            OwnAlerts.ACTION_RING -> intent.getLongExtra(OwnAlerts.EXTRA_EVENT, -1L).takeIf { it >= 0 }?.let { OwnAlerts.ring(ctx, it) }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> OwnAlerts.rearm(ctx)
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> OwnAlerts.recompute(ctx)
        }
    }
}
