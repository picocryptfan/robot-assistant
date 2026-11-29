// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.assistant.ToolExecutor
import app.heyrobot.core.Action
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.EventText
import app.heyrobot.core.Prepared
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.TimeZone
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.internal.TimeLimitedStatement

/**
 * polish-rem-alerts (2.0-gaps gap 2; the user, 21 Nov 2026: "yes", Robot rings its own alert for reminders it added, only
 * when no app on the phone shows calendar alerts). On the base Robot writes the alert row and nothing in Robot takes the
 * calendar's EVENT_REMINDER: on a phone with no calendar app the card says "with an alert at 9:00" and nothing rings.
 *
 * From your side: you say "remind me at 9 to call Robot test" (« rappelle-moi à 9 h d'appeler Robot test »); the model's
 * add_event comes to ToolExecutor with the alert (PanelController's remindAlert), its time as ISO so the test reads the same
 * at any hour. The card is the line Robot says; "9:00" is AlarmManager delivering Robot's own alarm set for 9:00 (each alarm
 * Robot set for that minute goes off, as on the phone: the alarm's delivery is the clock, the wall clock can't move in a
 * Robolectric test); what you see is the notice ShadowNotificationManager holds. The phone's zone is a fixed offset where it
 * is 05:xx now, so 9:00, noon and 23:30 today are all still to come whenever the test runs.
 *
 * "No app shows calendar alerts": no receiver for android.intent.action.EVENT_REMINDER (scheme content) in the package
 * manager but Robot's own. "An app shows them": one from another package, as AOSP Calendar, Etar and the Pixel's calendar
 * app declare it. The calendar is a fake provider: Calendars, Events, Reminders and Instances (one-offs and FREQ=DAILY);
 * another app's change notifies its observers and sends PROVIDER_CHANGED, as the real provider does.
 * Left out: A-7 (no event gets an alert without "remind me" on the base, polish-reminders question 7 unanswered); A-8 is
 * read in A-1 and A-5 (the notice's title and text carry the words and the time; the card's line is one plain sentence).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RobotReminderAlertTest {
    // A wait that hangs fails after a minute, on Robolectric's own thread (JUnit's Timeout moves the test off the main looper).
    @get:Rule(order = -2) val timeout = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }

    class Provider : ContentProvider() {
        val events = linkedMapOf<Long, MutableMap<String, Any?>>()
        val reminders = mutableListOf<MutableMap<String, Any?>>()
        var next = 100L // fix-ownalerts-open: a row sets the next event's id
        private val calendar = mapOf<String, Any?>(CalendarContract.Calendars._ID to 1L, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME to "Robot test",
            CalendarContract.Calendars.ACCOUNT_NAME to "Robot test", CalendarContract.Calendars.ACCOUNT_TYPE to CalendarContract.ACCOUNT_TYPE_LOCAL,
            CalendarContract.Calendars.OWNER_ACCOUNT to "Robot test", CalendarContract.Calendars.IS_PRIMARY to 1, CalendarContract.Calendars.VISIBLE to 1,
            CalendarContract.Calendars.SYNC_EVENTS to 1, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL to CalendarContract.Calendars.CAL_ACCESS_OWNER)
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        private fun idOf(uri: Uri): Long? = uri.pathSegments.getOrNull(1)?.toLongOrNull()?.takeIf { uri.pathSegments.size == 2 }

        /** "col = ?" and "col = 5" clauses must hold where the row has that column; any other clause is let through. */
        private fun matches(row: Map<String, Any?>, selection: String?, args: Array<out String>?): Boolean {
            if (selection == null) return true
            return Regex("""(\w+)\s*=\s*(\?|-?\d+)""").findAll(selection).all { m ->
                val col = m.groupValues[1]
                val want = if (m.groupValues[2] == "?") args?.getOrNull(selection.substring(0, m.range.first).count { it == '?' }) else m.groupValues[2]
                !row.containsKey(col) || row[col]?.toString() == want
            }
        }

        private fun durMs(d: String?): Long {
            if (d == null) return 0
            Regex("^P(\\d+)S$").find(d)?.let { return it.groupValues[1].toLong() * 1000 }
            Regex("^P(\\d+)D$").find(d)?.let { return it.groupValues[1].toLong() * 86_400_000 }
            return try { java.time.Duration.parse(d).toMillis() } catch (_: Exception) { 0 }
        }

        private fun instances(from: Long, to: Long): List<Map<String, Any?>> = events.values.flatMap { e ->
            val start = (e[Events.DTSTART] as? Number)?.toLong() ?: return@flatMap emptyList()
            val len = (e[Events.DTEND] as? Number)?.toLong()?.minus(start) ?: durMs(e[Events.DURATION]?.toString())
            val daily = e[Events.RRULE]?.toString()?.contains("FREQ=DAILY") == true
            val begins = if (daily) generateSequence(start) { it + 86_400_000 }.takeWhile { it < to }.take(800).toList() else listOf(start)
            begins.filter { it + len >= from && it < to }.map { b -> e + mapOf(Instances.EVENT_ID to e[Events._ID], Instances.BEGIN to b, Instances.END to b + len) }
        }

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
            val s = uri.pathSegments
            val rows: List<Map<String, Any?>> = when (s.firstOrNull()) {
                "calendars" -> listOf(calendar)
                "events" -> (idOf(uri)?.let { listOfNotNull(events[it]) } ?: events.values.toList()).filter { matches(it, selection, args) }
                "reminders" -> reminders.filter { matches(it, selection, args) }
                "instances" -> instances(s.getOrNull(2)?.toLongOrNull() ?: 0, s.getOrNull(3)?.toLongOrNull() ?: Long.MAX_VALUE).filter { matches(it, selection, args) }
                else -> emptyList()
            }
            val cols: Array<String> = projection?.let { p -> Array(p.size) { p[it] } } ?: rows.firstOrNull()?.keys?.toTypedArray() ?: arrayOf(Events._ID)
            return MatrixCursor(cols).apply { rows.forEach { r -> addRow(cols.map { r[it] }) } }
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? {
            val v = values ?: return null
            val row = v.keySet().associateWith { v.get(it) }.toMutableMap()
            val id = next++
            return when (uri.pathSegments.firstOrNull()) {
                "events" -> { row[Events._ID] = id; row.putIfAbsent(Events.DELETED, 0); events[id] = row; ContentUris.withAppendedId(Events.CONTENT_URI, id) }
                "reminders" -> { row[Reminders._ID] = id; reminders += row; ContentUris.withAppendedId(Reminders.CONTENT_URI, id) }
                else -> null
            }
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
            val id = idOf(uri)
            val hits: List<MutableMap<String, Any?>> = when (uri.pathSegments.firstOrNull()) {
                "events" -> id?.let { listOfNotNull(events[it]) } ?: events.values.filter { matches(it, selection, args) }
                "reminders" -> reminders.filter { (id == null || it[Reminders._ID] == id) && matches(it, selection, args) }
                else -> emptyList()
            }
            hits.forEach { r -> values?.keySet()?.forEach { k -> r[k] = values.get(k) } }
            if (hits.isNotEmpty()) context?.contentResolver?.notifyChange(uri, null)
            return hits.size
        }

        override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int {
            val id = idOf(uri)
            val n = when (uri.pathSegments.firstOrNull()) {
                "events" -> {
                    val gone = id?.let { listOf(it) } ?: events.filterValues { matches(it, selection, args) }.keys.toList()
                    gone.forEach { e -> events.remove(e); reminders.removeAll { it[Reminders.EVENT_ID]?.toString() == e.toString() } }
                    gone.size
                }
                "reminders" -> reminders.count { matches(it, selection, args) }.also { reminders.removeAll { r -> matches(r, selection, args) } }
                else -> 0
            }
            if (n > 0) context?.contentResolver?.notifyChange(uri, null)
            return n
        }
    }

    private val ctx = ApplicationProvider.getApplicationContext<Application>()
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val am get() = ctx.getSystemService(AlarmManager::class.java)
    private lateinit var p: Provider
    private val zoneBefore: TimeZone = TimeZone.getDefault()
    private val fired = mutableListOf<ShadowAlarmManager.ScheduledAlarm>()
    private val alertsApp = ComponentName("org.example.calendar", "org.example.calendar.AlertReceiver")

    @Before fun setUp() {
        // A fixed offset where it is 05:xx now: 9:00, noon and 23:30 today are all ahead, whatever the hour the test runs.
        val utc = ZonedDateTime.now(ZoneOffset.UTC)
        val o = (5 - utc.hour).let { if (it < -12) it + 24 else it }
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.ofHours(o)))
        shadowOf(ctx).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR, Manifest.permission.POST_NOTIFICATIONS)
        p = Robolectric.buildContentProvider(Provider::class.java).create(CalendarContract.AUTHORITY).get()
        // This module's Robolectric registers no manifest receiver (polish-rem-alerts round b: its alarms and TodayRefresh's
        // matched nothing), so the receiver the manifest declares is registered here: first the manifest is read, so a missing
        // or wrong entry still fails every row; then OwnAlertReceiver with the manifest's actions and Robot's alarm, which
        // reaches it by class name on the phone.
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(java.io.File(app.heyrobot.Repo.root, "app/src/main/AndroidManifest.xml"))
        val ns = "http://schemas.android.com/apk/res/android"
        val rs = doc.getElementsByTagName("receiver").let { nl -> (0 until nl.length).map { nl.item(it) as org.w3c.dom.Element } }
            .filter { it.getAttributeNS(ns, "name") == ".sys.OwnAlertReceiver" }
        assertEquals("the manifest declares OwnAlertReceiver once", 1, rs.size)
        assertEquals("OwnAlertReceiver's process", ":voice", rs[0].getAttributeNS(ns, "process"))
        assertEquals("OwnAlertReceiver is exported", "false", rs[0].getAttributeNS(ns, "exported"))
        val actions = rs[0].getElementsByTagName("action").let { nl -> (0 until nl.length).map { (nl.item(it) as org.w3c.dom.Element).getAttributeNS(ns, "name") } }.toSet()
        assertEquals("OwnAlertReceiver's actions", setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED), actions)
        ctx.registerReceiver(OwnAlertReceiver(), IntentFilter(OwnAlerts.ACTION_RING).apply { actions.forEach { addAction(it) } }, android.content.Context.RECEIVER_NOT_EXPORTED)
    }

    @After fun tearDown() = TimeZone.setDefault(zoneBefore)

    private fun today(h: Int, m: Int = 0): ZonedDateTime = ZonedDateTime.now().with(LocalTime.of(h, m))
    private fun iso(t: ZonedDateTime) = "%sT%02d:%02d".format(t.toLocalDate(), t.hour, t.minute)
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** You say it, the card shows, you say yes: the card's words (its note and the line Robot says after), in [lang]. */
    private fun remind(title: String, whenText: String, lang: Lang = Lang.EN): String {
        val ex = ToolExecutor(ctx, RobotSettings(), lang = lang) { true }
        val prepared = ex.prepare(Action.AddEvent(title, whenText, alert = true))
        assertTrue("$title: no card ($prepared)", prepared is Prepared.Ready)
        val ready = prepared as Prepared.Ready
        val r = ex.run(ready.action)
        assertEquals("$title: not added (${r.detail})", ActionStatus.DONE, r.status)
        idle()
        val l = Langs.of(lang)
        return listOfNotNull(ready.noteText?.render(l), r.spokenText?.render(l) ?: r.spoken ?: r.detail).joinToString(" ")
    }

    /** An app that shows calendar alerts is installed ([on]) or removed, and the system says so. */
    private fun alertsApp(on: Boolean) {
        val spm = shadowOf(ctx.packageManager)
        val pkg = alertsApp.packageName
        if (on) {
            spm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ApplicationInfo().apply { packageName = pkg } })
            spm.addReceiverIfNotPresent(alertsApp)
            spm.addIntentFilterForReceiver(alertsApp, IntentFilter(CalendarContract.ACTION_EVENT_REMINDER).apply { addDataScheme("content") })
        } else spm.removePackage(pkg)
        ctx.sendBroadcast(Intent(if (on) Intent.ACTION_PACKAGE_ADDED else Intent.ACTION_PACKAGE_FULLY_REMOVED, Uri.parse("package:$pkg")))
        idle()
    }

    /** Another app changed the calendar: the provider's own broadcast after a change. */
    private fun providerChanged() {
        ctx.sendBroadcast(Intent(Intent.ACTION_PROVIDER_CHANGED, CalendarContract.CONTENT_URI))
        idle()
    }

    private fun eventId(title: String): Long = p.events.values.first { it[Events.TITLE] == title }[Events._ID] as Long

    /** [at] comes: every alarm Robot set for that minute goes off, and one it sets for the same minute then goes off too. */
    private fun ringAt(at: ZonedDateTime) {
        val t = at.toInstant().toEpochMilli()
        repeat(10) {
            val due = shadowOf(am).scheduledAlarms.filter { a -> abs(a.triggerAtTime - t) <= 60_000 && a.operation != null && fired.none { it === a } }
            if (due.isEmpty()) return
            due.sortedBy { it.triggerAtTime }.forEach { a -> fired += a; a.operation?.send(); idle() }
        }
    }

    private fun text(n: Notification): String = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT)
        .mapNotNull { n.extras?.getCharSequence(it)?.toString() }.joinToString(" ")
    private fun notices(words: String): List<Notification> = shadowOf(nm).allNotifications.filter { text(it).contains(words) }

    /** The notice for [words], waited for a few seconds (a receiver may post from its own thread); null when none came. */
    private fun noticeFor(words: String): Notification? {
        val end = System.currentTimeMillis() + 5_000
        while (true) {
            idle()
            notices(words).firstOrNull()?.let { return it }
            if (System.currentTimeMillis() > end) return null
            Thread.sleep(20)
        }
    }

    private fun noNotice(words: String, why: String) {
        repeat(15) { idle(); Thread.sleep(20) }
        assertTrue(why, notices(words).isEmpty())
    }

    private fun card(lang: Lang, h: Int, m: Int = 0) = (if (lang == Lang.FR) "avec une alerte à " else "with an alert at ") + EventText.clock(h, m).render(Langs.of(lang))

    // A-1. Fails on the base at noticeFor: nothing in Robot takes the alert, so no notice comes at 9:00.
    @Test fun a1NoAppShowsAlertsRobotRingsAtNine() = ringsAtNine("call Robot test", Lang.EN)

    // A-1, French (tu). Fails on the base as above.
    @Config(qualifiers = "fr-rCA")
    @Test fun a1FrenchRobotRingsAtNine() = ringsAtNine("appeler Robot test", Lang.FR)

    private fun ringsAtNine(title: String, lang: Lang) {
        val nine = today(9)
        val said = remind(title, iso(nine), lang)
        assertTrue("the card keeps its alert: $said", said.contains(card(lang, 9)))
        noNotice(title, "a notice before 9:00")
        ringAt(nine)
        val n = noticeFor(title)
        assertNotNull("9:00 came and no Robot notice showed \"$title\"", n)
        // A-8: what TalkBack reads is the notice's title and text: a title that says what it is, the words and the time in it.
        val time = EventText.clock(9, 0).render(Langs.of(lang))
        assertTrue("the notice has no title: ${text(n!!)}", !n.extras.getCharSequence(Notification.EXTRA_TITLE).isNullOrBlank())
        assertTrue("the notice doesn't say the time $time: ${text(n)}", text(n).contains(time))
        assertEquals("one notice for one reminder", 1, notices(title).size)
    }

    // A-2. An app showing alerts at the card but removed before 9:00: Robot decides at 9:00 and rings. Fails on the base at
    // noticeFor (no notice ever).
    @Test fun a2AppRemovedBeforeNineRobotRings() {
        alertsApp(true)
        val nine = today(9)
        assertTrue(remind("call Robot test", iso(nine)).contains(card(Lang.EN, 9)))
        alertsApp(false)
        ringAt(nine)
        assertNotNull("the alerts app was removed before 9:00 and nothing rang", noticeFor("call Robot test"))
    }

    // A-2. No app at the card, one installed before 9:00: no Robot notice then (only when no app shows alerts); removed before
    // 9:05: the 9:05 one rings. Fails on the base at the last assertion (no notice ever).
    @Test fun a2AppInstalledBeforeNineNoNoticeThenRemovedRings() {
        val nine = today(9)
        val nineOh5 = today(9, 5)
        remind("call Robot test", iso(nine))
        remind("water the plants Robot test", iso(nineOh5))
        alertsApp(true)
        ringAt(nine)
        noNotice("call Robot test", "an app shows calendar alerts at 9:00, and Robot rang too")
        alertsApp(false)
        ringAt(nineOh5)
        assertNotNull("no app showed alerts at 9:05 and nothing rang", noticeFor("water the plants Robot test"))
    }

    // A-3. Deleted in another app before 9:15: no notice; moved from 9:00 to 10:00: the notice at 10:00, not 9:00; an event
    // Robot didn't add (with an alert at 9:30): never a Robot notice. Fails on the base at the 10:00 notice.
    @Test fun a3DeletedMovedAndNotRobots() {
        val nine = today(9)
        remind("call Robot test", iso(nine))
        remind("pick up the parcel Robot test", iso(today(9, 15)))
        val other = ContentValues().apply {
            put(Events.CALENDAR_ID, 1L); put(Events.TITLE, "dentist Robot test"); put(Events.DTSTART, today(9, 30).toInstant().toEpochMilli())
            put(Events.DTEND, today(10, 30).toInstant().toEpochMilli()); put(Events.EVENT_TIMEZONE, TimeZone.getDefault().id); put(Events.HAS_ALARM, 1)
        }
        val otherId = ContentUris.parseId(ctx.contentResolver.insert(Events.CONTENT_URI, other)!!)
        ctx.contentResolver.insert(Reminders.CONTENT_URI, ContentValues().apply { put(Reminders.EVENT_ID, otherId); put(Reminders.MINUTES, 0); put(Reminders.METHOD, Reminders.METHOD_ALERT) })
        // Another app: the 9:15 one deleted, the 9:00 one moved an hour later.
        ctx.contentResolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, eventId("pick up the parcel Robot test")), null, null)
        val moved = p.events[eventId("call Robot test")]!!
        val hour = 3_600_000L
        ctx.contentResolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, eventId("call Robot test")), ContentValues().apply {
            put(Events.DTSTART, (moved[Events.DTSTART] as Number).toLong() + hour)
            (moved[Events.DTEND] as? Number)?.let { put(Events.DTEND, it.toLong() + hour) }
        }, null, null)
        providerChanged()
        listOf(nine, today(9, 15), today(9, 30)).forEach { ringAt(it) }
        noNotice("call Robot test", "a notice at the old time of a moved reminder")
        noNotice("pick up the parcel Robot test", "a notice for a reminder deleted in another app")
        noNotice("dentist Robot test", "a Robot notice for an event Robot didn't add")
        ringAt(today(10))
        val n = noticeFor("call Robot test")
        assertNotNull("the reminder moved to 10:00 didn't ring at 10:00", n)
        assertTrue("its notice doesn't say 10:00: ${text(n!!)}", text(n).contains(EventText.clock(10, 0).render(Langs.of(Lang.EN))))
    }

    // A-4. "Every day at 9 remind me to call Robot test": a notice each day at 9:00, and after a restart (every alarm gone,
    // BOOT_COMPLETED) the next one still rings. Fails on the base at the first noticeFor.
    @Test fun a4RepeatingRingsEachDayAndAfterARestart() {
        val nine = today(9)
        remind("call Robot test", "every day at 9:00")
        ringAt(nine)
        assertNotNull("today's 9:00 didn't ring", noticeFor("call Robot test"))
        nm.cancelAll() // you swiped it away
        ringAt(nine.plusDays(1))
        assertNotNull("tomorrow's 9:00 didn't ring", noticeFor("call Robot test"))
        nm.cancelAll()
        shadowOf(am).scheduledAlarms.toList().forEach { a -> a.operation?.let { am.cancel(it) } } // a restart drops every alarm
        ctx.sendBroadcast(Intent(Intent.ACTION_BOOT_COMPLETED))
        idle()
        ringAt(nine.plusDays(2))
        assertNotNull("after a restart the next 9:00 didn't ring", noticeFor("call Robot test"))
    }

    // A-5. Robot's notices off and no app shows alerts: the card says Robot can't reach you and how to allow its notices
    // (Android's word, notifications), never "with an alert at 9:00". Fails on the base: the card claims the alert.
    @Test fun a5NoticesOffCardSaysSo() = noticesOff("call Robot test", Lang.EN)

    // A-5, French. Fails on the base as above.
    @Config(qualifiers = "fr-rCA")
    @Test fun a5FrenchNoticesOffCardSaysSo() = noticesOff("appeler Robot test", Lang.FR)

    private fun noticesOff(title: String, lang: Lang) {
        shadowOf(nm).setNotificationsEnabled(false)
        val said = remind(title, iso(today(9)), lang)
        assertFalse("the card claims an alert Robot can't show: $said", said.contains(card(lang, 9)))
        assertTrue("the card doesn't say how to allow Robot's notifications: $said", said.contains("notification", ignoreCase = true))
    }

    // A-6. Nothing in Robot quiets it by the clock: 23:30's posts as noon's, on the same channel with its sound (quiet hours
    // are the phone's Do Not Disturb); on the lock screen the words stay hidden. Fails on the base at the noon notice.
    @Test fun a6LateNightRingsAsAtNoonWordsHiddenWhenLocked() {
        remind("call Robot test", iso(today(12)))
        remind("lock the door Robot test", iso(today(23, 30)))
        ringAt(today(12))
        val noon = noticeFor("call Robot test")
        assertNotNull("noon's reminder didn't ring", noon)
        ringAt(today(23, 30))
        val night = noticeFor("lock the door Robot test")
        assertNotNull("23:30's reminder didn't ring", night)
        assertEquals("23:30's notice is on another channel than noon's", noon!!.channelId, night!!.channelId)
        assertEquals("23:30's notice alerts differently from noon's", noon.groupAlertBehavior, night.groupAlertBehavior)
        val ch = nm.getNotificationChannel(night.channelId)
        assertNotNull("no channel for Robot's reminders", ch)
        assertTrue("the reminders' channel makes no sound (${ch.importance})", ch.importance >= NotificationManager.IMPORTANCE_DEFAULT && ch.sound != null)
        assertNotEquals("the words show on the lock screen", Notification.VISIBILITY_PUBLIC, night.visibility)
        night.publicVersion?.let { assertFalse("the lock-screen form shows the words: ${text(it)}", text(it).contains("lock the door")) }
    }

    // Round b (check-polish-rem-alerts 1 and 4): Robot moves or deletes a reminder it added, by voice (PanelCorrect) or in the
    // Calendar screen (CalendarSource). The voice delete is "undo that" (« annule ça »): CorrectRouter hears no "cancel that".
    private val noHands = object : app.heyrobot.assistant.PanelCorrect.Hands {
        override fun nextAlarm(): Long? = null
        override fun sendDismiss(hour: Int, minute: Int) = false
        override fun run(action: Action) = error("an event's change sets no alarm")
    }

    /** "Remind me …" in the panel, whose executor records it for "no, …" as the panel's does: the event's id. */
    private fun remindRecorded(title: String, whenText: String, lang: Lang): Long {
        app.heyrobot.assistant.PanelCorrect.forget()
        val ex = ToolExecutor(ctx, RobotSettings(), lang = lang, records = true) { true }
        val prepared = ex.prepare(Action.AddEvent(title, whenText, alert = true))
        assertTrue("$title: no card ($prepared)", prepared is Prepared.Ready)
        assertEquals("$title: not added", ActionStatus.DONE, ex.run((prepared as Prepared.Ready).action).status)
        idle()
        return eventId(title)
    }

    /** You say [said] right after: PanelCorrect hears it and does it. */
    private fun say(said: String) {
        val pc = app.heyrobot.assistant.PanelCorrect
        val ask = pc.route(said)
        assertNotNull("\"$said\" isn't heard as a change of the reminder", ask)
        pc.handle(ctx, ask!!, noHands) { false }
        pc.forget()
        idle()
    }

    /** Robot's own alarms for [event] still set. */
    private fun ownAlarms(event: Long) = shadowOf(am).scheduledAlarms.filter { a ->
        a.operation?.let { shadowOf(it).savedIntent }?.let { it.action == OwnAlerts.ACTION_RING && it.getLongExtra(OwnAlerts.EXTRA_EVENT, -1L) == event } == true
    }

    private fun ringsOnceAtEight(title: String, lang: Lang) {
        ringAt(today(8))
        val n = noticeFor(title)
        assertNotNull("$title: the reminder moved to 8:00 didn't ring at 8:00", n)
        assertTrue("its notice doesn't say 8:00: ${text(n!!)}", text(n).contains(EventText.clock(8, 0).render(Langs.of(lang))))
        ringAt(today(9))
        repeat(15) { idle(); Thread.sleep(20) }
        assertEquals("$title: it rang again at the old 9:00", 1, notices(title).size)
    }

    private fun noAlarmLeft(event: Long, title: String) {
        assertTrue("$title: the event is still there", p.events.values.none { it[Events.TITLE] == title })
        assertEquals("$title: Robot's alarm for the deleted reminder is still set", 0, ownAlarms(event).size)
        assertTrue("$title: its entry is still kept", OwnAlerts.load(ctx).none { it.event == event })
        ringAt(today(9))
        noNotice(title, "$title: a notice for a deleted reminder")
    }

    // B-1. "Remind me at 9 to call Sam", then "no, make it 8": a notice at 8:00, once, none at 9:00. Fails at 466221ac1 at
    // "didn't ring at 8:00": Robot's alarm stays at 9:00 (and there the event, read again, has passed).
    @Test fun b1MovedByVoiceRingsAtEightOnce() = movedByVoice("call Sam Robot test", "no, make it 8", Lang.EN)

    @Test fun b1FrenchMovedByVoiceRingsAtEightOnce() = movedByVoice("appeler Sam Robot test", "non, mets-le à 8 h", Lang.FR)

    private fun movedByVoice(title: String, said: String, lang: Lang) {
        val id = remindRecorded(title, iso(today(9)), lang)
        say(said)
        assertEquals("$title: the event isn't at 8:00", today(8).toInstant().toEpochMilli(), (p.events[id]!![Events.DTSTART] as Number).toLong())
        ringsOnceAtEight(title, lang)
    }

    // B-2. The same moved in the Calendar screen (its Save on Robot's event). Fails at 466221ac1 at "didn't ring at 8:00".
    @Test fun b2MovedInTheCalendarScreenRingsAtEightOnce() {
        val title = "call Sam Robot test"
        remind(title, iso(today(9)))
        val zone = java.time.ZoneId.systemDefault()
        val d = app.heyrobot.ui.calendar.EventDraft.of(Calendars.row(ctx, eventId(title))!!, zone)
        org.junit.Assert.assertNull("the Calendar screen didn't save the move",
            app.heyrobot.ui.calendar.CalendarSource.save(ctx, d.copy(start = LocalTime.of(8, 0), end = d.end.minusHours(1)), zone))
        idle()
        ringsOnceAtEight(title, Lang.EN)
    }

    // B-3. Deleted by "undo that": no alarm left and nothing posts. Fails at 466221ac1 at "alarm ... is still set".
    @Test fun b3UndoneByVoiceLeavesNoAlarm() = undoneByVoice("call Sam Robot test", "undo that", Lang.EN)

    @Test fun b3FrenchUndoneByVoiceLeavesNoAlarm() = undoneByVoice("appeler Sam Robot test", "annule ça", Lang.FR)

    private fun undoneByVoice(title: String, said: String, lang: Lang) {
        val id = remindRecorded(title, iso(today(9)), lang)
        say(said)
        noAlarmLeft(id, title)
    }

    // B-4. Deleted in the Calendar screen: no alarm left and nothing posts. Fails at 466221ac1 at "alarm ... is still set".
    @Test fun b4DeletedInTheCalendarScreenLeavesNoAlarm() {
        val title = "call Sam Robot test"
        remind(title, iso(today(9)))
        val id = eventId(title)
        val d = app.heyrobot.ui.calendar.EventDraft.of(Calendars.row(ctx, id)!!, java.time.ZoneId.systemDefault())
        org.junit.Assert.assertNull("the Calendar screen didn't delete it", app.heyrobot.ui.calendar.CalendarSource.delete(ctx, d))
        idle()
        noAlarmLeft(id, title)
    }

    // B-5. An all-day reminder for tomorrow (9:00 on its day), then the phone's zone moves 3 hours east before it's due: it
    // rings once, at 9:00 in the new zone. Fails at 466221ac1 at "didn't ring at 9:00 in the new zone": the receiver takes
    // no TIMEZONE_CHANGED, its alarm stays at the old zone's 9:00, and there that day's 9:00 has passed.
    @Test fun b5AllDayRingsOnceAfterAZoneChangeEast() {
        val title = "call Robot test"
        val day = today(9).plusDays(1).toLocalDate()
        val id = remindRecorded(title, day.toString(), Lang.EN)
        assertEquals("$title: not an all-day event", "1", p.events[id]!![Events.ALL_DAY]?.toString())
        val oldNine = ZonedDateTime.of(day, LocalTime.of(9, 0), java.time.ZoneId.systemDefault())
        val east = ZoneOffset.ofTotalSeconds(TimeZone.getDefault().rawOffset / 1000 + 3 * 3600)
        TimeZone.setDefault(TimeZone.getTimeZone(east))
        ctx.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
        idle()
        ringAt(ZonedDateTime.of(day, LocalTime.of(9, 0), east))
        assertNotNull("$title: the all-day reminder didn't ring at 9:00 in the new zone", noticeFor(title))
        ringAt(oldNine)
        repeat(15) { idle(); Thread.sleep(20) }
        assertEquals("$title: it rang again at the old zone's 9:00", 1, notices(title).size)
    }

    // B-6. A tap on the notice opens Robot's Calendar tab. Fails at 466221ac1 at "a tap on the notice opens nothing".
    @Test fun b6TapOnTheNoticeOpensTheCalendarTab() {
        remind("call Robot test", iso(today(9)))
        ringAt(today(9))
        val n = noticeFor("call Robot test")
        assertNotNull("today's 9:00 didn't ring", n)
        val tap = n!!.contentIntent
        assertNotNull("a tap on the notice opens nothing", tap)
        val sp = shadowOf(tap)
        assertTrue("the notice's tap isn't a screen", sp.isActivityIntent)
        assertEquals("the tap opens another screen than Robot's", "app.heyrobot.ui.MainActivity", sp.savedIntent.component?.className)
        assertEquals("the tap opens another page than the Calendar tab", AppPages.CALENDAR, app.heyrobot.ui.settings.AppRoutes.of(sp.savedIntent, true))
    }

    /** [title] rings at [at]: its notice's tap. */
    private fun tapOf(title: String, at: ZonedDateTime): android.app.PendingIntent {
        ringAt(at)
        val n = noticeFor(title)
        assertNotNull("$title didn't ring", n)
        return n!!.contentIntent.also { assertNotNull("$title: a tap on the notice opens nothing", it) }
    }

    private fun page(tap: android.app.PendingIntent) = app.heyrobot.ui.settings.AppRoutes.of(shadowOf(tap).savedIntent, true)

    /**
     * fix-ownalerts-open (fixup-compile-1 item 6): a PendingIntent is its request code and its Intent less the extras, so an
     * alert for event 5,010 and another notice of Robot's that opens MainActivity under code 5,010 were one PendingIntent,
     * and FLAG_UPDATE_CURRENT gave the alert's tap the other's page. The other notice here stands for any such one.
     */
    @Test fun b7AlertForEvent5010KeepsItsOwnTapBesideAnotherNoticeUsingCode5010() = ownTapBeside5010()

    private fun ownTapBeside5010() {
        p.next = 5_010L
        remind("call Robot test", iso(today(9)))
        assertEquals("the event didn't get id 5,010", 5_010L, eventId("call Robot test"))
        val alert = tapOf("call Robot test", today(9))
        val other = android.app.PendingIntent.getActivity(ctx, 5_010, Intent().setClassName(ctx.packageName, "app.heyrobot.ui.MainActivity")
            .putExtra(AppPages.EXTRA, "another notice's page").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        assertEquals("the other notice's tap opens another page than its own", "another notice's page", shadowOf(other).savedIntent.getStringExtra(AppPages.EXTRA))
        assertEquals("the alert's tap opens another notice's page", AppPages.CALENDAR, page(alert))
        assertFalse("the alert's tap and the other notice's are one PendingIntent", alert === other)
    }

    /** fix-ownalerts-open: two events whose ids share their low 32 bits (event.toInt() is the request code) each keep their own alarm and tap. */
    @Test fun b8TwoEventsSharingTheirLow32BitsEachRingAndOpenTheirOwn() {
        p.next = (1L shl 32) + 7
        remind("call Sam Robot test", iso(today(9)))
        p.next = 7L
        remind("call Kim Robot test", iso(today(10)))
        val high = eventId("call Sam Robot test")
        val low = eventId("call Kim Robot test")
        assertEquals("the two events' ids don't share their low 32 bits", high.toInt(), low.toInt())
        assertTrue("Sam's alarm went when Kim's was set (one PendingIntent for both)", ownAlarms(high).isNotEmpty())
        assertTrue("Kim's alarm isn't set", ownAlarms(low).isNotEmpty())
        val sam = tapOf("call Sam Robot test", today(9))
        val kim = tapOf("call Kim Robot test", today(10))
        assertFalse("the two events' taps are one PendingIntent", sam === kim)
        assertFalse("the two events' taps have one identity", shadowOf(sam).savedIntent.filterEquals(shadowOf(kim).savedIntent))
        assertEquals("Sam's tap opens another page than the Calendar tab", AppPages.CALENDAR, page(sam))
        assertEquals("Kim's tap opens another page than the Calendar tab", AppPages.CALENDAR, page(kim))
    }
}
