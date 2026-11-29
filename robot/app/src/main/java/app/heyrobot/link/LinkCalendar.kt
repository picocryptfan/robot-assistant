// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.link

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars as Cal
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import app.heyrobot.core.CalendarInfo
import app.heyrobot.core.CalendarPick
import app.heyrobot.core.link.BusyCalendars
import app.heyrobot.core.link.requests.Span
import app.heyrobot.r2r.DeskCalendar
import app.heyrobot.sys.PrivateEventsFiles
import app.heyrobot.sys.LinkSettingsStore
import app.heyrobot.sys.SettingsStore
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

// THE :link PROCESS. 1.5, Robot to Robot (robot-to-robot-plan.md §4.1, §4.4, Q3; job L7): your calendar as the desk's handlers
// (the link module's FreeBusyHandler and EventsHandler) use it, so free/busy and plans are answered on their own while the
// phone is locked and :voice isn't running. Deliberately narrow (the main session's condition of 28 Oct, for L15's review):
//
//   - Reading: the event instances' begin, end, all-day flag, availability and calendar id, and nothing else. No title, place,
//     description, organizer or attendee is ever loaded into :link's memory; declined and cancelled events are left out by
//     the query's selection, not by reading them. Only the calendars you chose for free/busy (link_settings.json's busyFrom;
//     none chosen: the visible ones you own, core BusyCalendars, polish-r2r-4 P-4.2). "Free" events (availability FREE) don't count as busy.
//   - Writing: a plan you or Robot accepted goes into the calendar Settings › Calendar picks for add_event (its own pick when
//     none is chosen), with the plan's title and place only. Robot moves and removes only the events it added, by the ids
//     kept in each plan's sealed record: never another event of yours.
//
// Without READ_CALENDAR (or WRITE_CALENDAR to add) each call answers null or false, and the desk makes a card instead.

internal class LinkCalendar(private val app: Context) : DeskCalendar {
    override fun zone(): ZoneId = ZoneId.systemDefault()

    private fun granted(p: String) = app.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    override fun busy(from: Long, to: Long): List<Span>? = spans(from, to, own = false)

    override fun clashes(from: Long, to: Long): List<Span>? = spans(from, to, own = true)

    override fun canAdd(): Boolean = access(app) && target(app)

    /** [own]: Robot's own clash checks (BusyCalendars.clashes); else what goes out (BusyCalendars.counts). */
    private fun spans(from: Long, to: Long, own: Boolean): List<Span>? {
        if (to <= from || !granted(Manifest.permission.READ_CALENDAR)) return null
        val chosen = LinkSettingsStore.current(app).busyCalendars
        // A day further on each side: all-day events are stored midnight to midnight UTC.
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, (from - DAY) * 1000); ContentUris.appendId(it, (to + DAY) * 1000) }.build()
        val out = ArrayList<Span>()
        return try {
            app.contentResolver.query(uri, BUSY_PROJECTION, BUSY_SELECTION, null, null)?.use { c ->
                while (c.moveToNext()) {
                    if (!c.isNull(3) && c.getInt(3) == Events.AVAILABILITY_FREE) continue
                    val id = c.getLong(4)
                    if (if (own) !BusyCalendars.clashes(id, chosen) else !BusyCalendars.counts(if (c.isNull(5)) 0 else c.getInt(5), id, chosen)) continue
                    val allDay = !c.isNull(2) && c.getInt(2) == 1
                    val s = if (allDay) localDay(c.getLong(0)) else c.getLong(0) / 1000
                    val e = if (allDay) localDay(c.getLong(1)) else c.getLong(1) / 1000
                    if (e > s && e > from && s < to) out += Span(s, e)
                }
            }
            out
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** An all-day event's UTC midnight as the same date's midnight in your zone. */
    private fun localDay(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone()).toEpochSecond()

    override fun add(title: String, place: String?, start: Long, minutes: Long): Long? {
        if (!granted(Manifest.permission.READ_CALENDAR) || !granted(Manifest.permission.WRITE_CALENDAR)) return null
        val cal = CalendarPick.choose(writable(), SettingsStore.load(app).eventCalendar) ?: return null
        val v = ContentValues().apply {
            put(Events.CALENDAR_ID, cal.id)
            put(Events.TITLE, title)
            if (place != null) put(Events.EVENT_LOCATION, place)
            put(Events.DTSTART, start * 1000)
            put(Events.DTEND, (start + minutes * 60) * 1000)
            put(Events.EVENT_TIMEZONE, zone().id)
            put(Events.ALL_DAY, 0)
        }
        return try { app.contentResolver.insert(Events.CONTENT_URI, v)?.let { ContentUris.parseId(it) }?.takeIf { it > 0 } } catch (_: RuntimeException) { null }
            ?.also { added = it }
    }

    /** polish-r2r-1: the event [add] just made, the only one [alert] may give an alert (once). */
    @Volatile private var added = 0L

    override fun move(id: Long, start: Long, minutes: Long): Boolean {
        if (id <= 0 || !granted(Manifest.permission.WRITE_CALENDAR)) return false
        val v = ContentValues().apply {
            put(Events.DTSTART, start * 1000)
            put(Events.DTEND, (start + minutes * 60) * 1000)
            put(Events.EVENT_TIMEZONE, zone().id)
        }
        return try { app.contentResolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, id), v, null, null) > 0 } catch (_: RuntimeException) { false }
    }

    override fun remove(id: Long): Boolean {
        if (id <= 0 || !granted(Manifest.permission.WRITE_CALENDAR)) return false
        return try { app.contentResolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, id), null, null) > 0 } catch (_: RuntimeException) { false }
    }

    /** polish-r2r-1: a reminder's alert on the event Robot added, recorded as Robot's (calendar_added.json, for OwnAlerts). */
    override fun alert(id: Long, start: Long, at: Long): Boolean {
        if (id <= 0 || id != added || !granted(Manifest.permission.WRITE_CALENDAR)) return false
        added = 0L
        val r = ContentValues().apply {
            put(Reminders.EVENT_ID, id)
            put(Reminders.MINUTES, maxOf(0L, (start - at) / 60))
            put(Reminders.METHOD, Reminders.METHOD_ALERT)
        }
        val ok = try { app.contentResolver.insert(Reminders.CONTENT_URI, r) != null } catch (_: RuntimeException) { false }
        if (ok) PrivateEventsFiles.recordAdded(app, id)
        return ok
    }

    /** polish-r2r-1-e M2: whether a reminder's Yes can add its event (the permission and a calendar Robot adds to). */
    fun canAlert(): Boolean = granted(Manifest.permission.WRITE_CALENDAR) && CalendarPick.choose(writable(), SettingsStore.load(app).eventCalendar) != null

    /** The calendars Robot may add to, as CalendarPick reads them: ids, account and owner only (no calendar's name is needed). */
    private fun writable(): List<CalendarInfo> {
        val out = ArrayList<CalendarInfo>()
        try {
            val sel = "${Cal.CALENDAR_ACCESS_LEVEL} >= ? AND ${Cal.SYNC_EVENTS} = 1 AND ${Cal.VISIBLE} = 1"
            app.contentResolver.query(Cal.CONTENT_URI, CALENDAR_PROJECTION, sel, arrayOf(Cal.CAL_ACCESS_CONTRIBUTOR.toString()), Cal._ID)?.use { c ->
                while (c.moveToNext()) {
                    out += CalendarInfo(id = c.getLong(0), name = "", account = c.getString(1).orEmpty(), owner = c.getString(2),
                        primary = !c.isNull(3) && c.getInt(3) == 1, visible = true)
                }
            }
        } catch (_: RuntimeException) {}
        return out
    }

    companion object {
        /** polish-r2r-4-e: calendar access given (read and write); the card's line offers Allow without it (sys Calendars.Plan, f). */
        fun access(ctx: Context): Boolean = app.heyrobot.sys.Calendars.Plan.access(ctx)

        /**
         * polish-r2r-4-e: a calendar Robot may write a plan to (your choice, or the one CalendarPick takes); call with [access].
         * f: main's twin is sys Calendars.Plan.target; this one keeps :link's narrow query (no calendar names).
         */
        fun target(ctx: Context): Boolean = try {
            CalendarPick.choose(LinkCalendar(ctx.applicationContext ?: ctx).writable(), SettingsStore.load(ctx).eventCalendar) != null
        } catch (_: RuntimeException) { false }

        /** polish-r2r-4-e: MainActivity's permission result: calendar access just given runs [backfill] (an accepted plan lands now). */
        fun allowed(result: Map<String, Boolean>, backfill: () -> Unit) = app.heyrobot.sys.Calendars.Plan.allowed(result, backfill)

        private const val DAY = 86_400L

        /** What :link reads of an event, and only this (ProcessIsolationTest pins it); its calendar's access level for BusyCalendars. */
        val BUSY_PROJECTION = arrayOf(Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.AVAILABILITY, Instances.CALENDAR_ID, Instances.CALENDAR_ACCESS_LEVEL)

        /** Visible calendars, without the events you declined or that were cancelled. */
        val BUSY_SELECTION = "${Instances.VISIBLE} = 1 AND (${Instances.SELF_ATTENDEE_STATUS} IS NULL OR ${Instances.SELF_ATTENDEE_STATUS} != " +
            "${Attendees.ATTENDEE_STATUS_DECLINED}) AND (${Instances.STATUS} IS NULL OR ${Instances.STATUS} != ${Events.STATUS_CANCELED})"

        /** What :link reads of a calendar, to pick the one to add to. */
        val CALENDAR_PROJECTION = arrayOf(Cal._ID, Cal.ACCOUNT_NAME, Cal.OWNER_ACCOUNT, Cal.IS_PRIMARY)
    }
}
