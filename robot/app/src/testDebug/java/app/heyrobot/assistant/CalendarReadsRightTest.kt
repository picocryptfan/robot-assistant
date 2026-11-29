// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Instances
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.Action
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.DayRange
import app.heyrobot.core.Executed
import app.heyrobot.core.Prepared
import app.heyrobot.core.Read
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.WhenParser
import app.heyrobot.core.calendar.PrivateEdits
import app.heyrobot.core.calendar.PrivateEvent
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.sys.Calendars
import app.heyrobot.sys.PrivateEventsFiles
import app.heyrobot.sys.SoftMemoryKeys
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.time.ZonedDateTime

/**
 * polish-rem-5 (R-5.1, R-5.3): what read_calendar says, from the person's side. The person asks ("What's on today?",
 * « Qu'est-ce que j'ai jeudi ? »); the model calls read_calendar with the day words, taken here as given; the executor
 * prepares and runs it as the panel does, and the reply is read as shown and spoken, in English and in French.
 * The phone's calendar is a stand-in provider over SQLite, so the app's own selection really filters the rows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CalendarReadsRightTest {
    private val ctx: Application = ApplicationProvider.getApplicationContext()
    private fun ms(t: ZonedDateTime) = t.toInstant().toEpochMilli()

    /** The phone's Instances table: the columns Calendars.events reads and selects on, filtered by real SQL. */
    class FakeInstances : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
            if (!uri.toString().startsWith(Instances.CONTENT_URI.toString())) return null
            val cols = p?.joinToString { "\"$it\"" } ?: "*"
            val order = o?.replace(Regex("""\b(begin|end)\b"""), "\"$1\"")
            return db!!.rawQuery("SELECT $cols FROM instances" + (s?.let { " WHERE $it" } ?: "") + (order?.let { " ORDER BY $it" } ?: ""), a?.map { it }?.toTypedArray())
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun getType(uri: Uri): String? = null
        companion object { @Volatile var db: SQLiteDatabase? = null }
    }

    @Before fun setUp() {
        ShadowStatFs.registerStats(ctx.filesDir, 1_000_000, 1_000_000, 1_000_000)
        PrivateEventsFiles.testKeys = SoftMemoryKeys()
        FakeInstances.db = SQLiteDatabase.create(null).apply {
            execSQL("CREATE TABLE instances (\"${Instances.BEGIN}\" INTEGER, \"${Instances.END}\" INTEGER, ${Instances.ALL_DAY} INTEGER, " +
                "${Instances.TITLE} TEXT, ${Instances.EVENT_LOCATION} TEXT, ${Instances.EVENT_ID} INTEGER, ${Instances.CALENDAR_DISPLAY_NAME} TEXT, " +
                "${Instances.ACCESS_LEVEL} INTEGER, ${Instances.VISIBLE} INTEGER, ${Instances.STATUS} INTEGER, ${Instances.SELF_ATTENDEE_STATUS} INTEGER)")
        }
        Robolectric.setupContentProvider(FakeInstances::class.java, CalendarContract.AUTHORITY)
    }

    @After fun clean() {
        PrivateEventsFiles.testKeys = null
        PanelPrivateEvents.forget()
        FakeInstances.db?.close()
        FakeInstances.db = null
        ctx.filesDir.deleteRecursively()
    }

    /** One timed instance on the phone's calendar; [self] is your attendee status (null: your own event, no attendees). */
    private fun phoneEvent(title: String, begin: ZonedDateTime, self: Int?, id: Long) {
        FakeInstances.db!!.insert("instances", null, ContentValues().apply {
            put(Instances.BEGIN, ms(begin)); put(Instances.END, ms(begin.plusMinutes(5))); put(Instances.ALL_DAY, 0)
            put(Instances.TITLE, title); put(Instances.EVENT_ID, id); put(Instances.CALENDAR_DISPLAY_NAME, "Work")
            put(Instances.ACCESS_LEVEL, 0); put(Instances.VISIBLE, 1); put(Instances.STATUS, CalendarContract.Events.STATUS_CONFIRMED)
            if (self == null) putNull(Instances.SELF_ATTENDEE_STATUS) else put(Instances.SELF_ATTENDEE_STATUS, self)
        })
    }

    /** A private event, saved in the Calendar tab's vault as the tab saves it (only Robot knows it). */
    private fun privateEvent(title: String, begin: ZonedDateTime) {
        val x = PrivateEvent(PrivateEdits.newId(), title, ms(begin), ms(begin.plusHours(1)), false)
        PrivateEventsFiles.vault(ctx).update { f, now -> PrivateEdits.save(f, x, now) }
    }

    private fun range(day: String, lang: Lang): DayRange = (WhenParser.range(day, ZonedDateTime.now(), lang) as Read.Ok).value

    /** 15:00 on the range's day, or just inside it when the range starts later (asked on that day after 15:00). */
    private fun at15(r: DayRange): ZonedDateTime = r.from.toLocalDate().atTime(15, 0).atZone(r.from.zone).let { if (it.isBefore(r.from)) r.from.plusMinutes(5) else it }

    /** read_calendar for [day], prepared and run as the panel does, in the reply language [lang]. */
    private fun ask(said: String, day: String, lang: Lang): Executed {
        val ex = ToolExecutor(ctx, RobotSettings(), lang = lang) { true }
        val p = ex.prepare(Action.ReadCalendar(day))
        assertTrue("$said: $p", p is Prepared.Ready)
        return ex.run((p as Prepared.Ready).action)
    }

    /** Everything the reply shows and says, in [lang]: the summary, the card's lines and the spoken line. */
    private fun shown(e: Executed, lang: Lang) = listOfNotNull(e.text, e.bodyText, e.spokenText).joinToString("\n") { it.render(Langs.of(lang)) }

    private fun titles(e: Executed) = e.results.orEmpty().map { it["title"] }

    // R-5.1 (audit #17): you declined "Team sync" in your calendar app; it is left out of what's on, today or tomorrow, in
    // English and French, and out of Calendars.events, which Today, the brief, hands-free, heads-up and the Calendar tab read.
    // An accepted, a tentative and your own event are still read. Fails on the base: DAY_SELECTION keeps declined instances,
    // so "Team sync" is in the results and is read out.
    @Test fun aDeclinedInvitationIsLeftOutOfWhatsOn() {
        Access.grant(ctx)
        val asks = listOf(Triple("What's on today?", "today", Lang.EN), Triple("What do I have tomorrow?", "tomorrow", Lang.EN),
            Triple("Qu'est-ce que j'ai aujourd'hui ?", "today", Lang.FR), Triple("Qu'est-ce que j'ai demain ?", "tomorrow", Lang.FR))
        for ((said, day, lang) in asks) {
            FakeInstances.db!!.execSQL("DELETE FROM instances")
            val r = range(day, lang)
            phoneEvent("Team sync", r.from.plusMinutes(10), Attendees.ATTENDEE_STATUS_DECLINED, 1)
            phoneEvent("Lunch with Sam", r.from.plusMinutes(20), Attendees.ATTENDEE_STATUS_ACCEPTED, 2)
            phoneEvent("Dentist", r.from.plusMinutes(30), null, 3)
            phoneEvent("Planning", r.from.plusMinutes(40), Attendees.ATTENDEE_STATUS_TENTATIVE, 4)
            val kept = listOf("Lunch with Sam", "Dentist", "Planning")
            assertEquals(said, kept, Calendars.events(ctx, r).map { it.title })
            val e = ask(said, day, lang)
            assertEquals(said, ActionStatus.DONE, e.status)
            assertEquals(said, kept, titles(e))
            val text = shown(e, lang)
            assertFalse("$said: $text", "Team sync" in text)
            assertTrue("$said: $text", kept.all { it in text })
        }
    }

    // R-5.3 (audit #22): "Physio, Thursday 15:00" is a private event only Robot knows; you never granted calendar access.
    // "What's on Thursday?" (FR « Qu'est-ce que j'ai jeudi ? ») reads it. Fails on the base: prepareRead answers
    // "allow calendar access" before private events are looked at, so the read never runs.
    @Test fun aPrivateEventIsReadWithoutCalendarAccess() {
        privateEvent("Physio", at15(range("Thursday", Lang.EN)))
        for ((said, lang) in listOf("What's on Thursday?" to Lang.EN, "Qu'est-ce que j'ai jeudi ?" to Lang.FR)) {
            val e = ask(said, "Thursday", lang)
            assertEquals(said, ActionStatus.DONE, e.status)
            assertTrue("$said: ${titles(e)}", "Physio" in titles(e))
            assertTrue("$said: ${shown(e, lang)}", "Physio" in shown(e, lang))
        }
    }

    // R-5.3: with calendar access, the private event is read with the phone's own events, in time order, for Thursday and
    // for tomorrow, EN and FR. Fails on the base: read_calendar reads only the phone's calendar, so "Physio" and "Haircut"
    // are missing (and with no phone event that day it says "Nothing on Thu…").
    @Test fun aPrivateEventIsReadWithThePhonesEvents() {
        Access.grant(ctx)
        val thursday = range("Thursday", Lang.EN)
        val tomorrow = range("tomorrow", Lang.EN)
        phoneEvent("Team lunch", thursday.from.toLocalDate().atTime(12, 0).atZone(thursday.from.zone), null, 1)
        privateEvent("Physio", at15(thursday))
        privateEvent("Haircut", at15(tomorrow))
        val asks = listOf(Triple("What's on Thursday?", "Thursday", Lang.EN), Triple("Qu'est-ce que j'ai jeudi ?", "Thursday", Lang.FR),
            Triple("Anything tomorrow?", "tomorrow", Lang.EN), Triple("Qu'est-ce que j'ai demain ?", "tomorrow", Lang.FR))
        for ((said, day, lang) in asks) {
            val e = ask(said, day, lang)
            val mine = if (day == "Thursday") "Physio" else "Haircut"
            assertEquals(said, ActionStatus.DONE, e.status)
            assertTrue("$said: ${titles(e)}", mine in titles(e))
            assertTrue("$said: ${shown(e, lang)}", mine in shown(e, lang))
            if (day == "Thursday") assertEquals(said, listOf("Team lunch", "Physio"), titles(e).filter { it == "Team lunch" || it == "Physio" })
        }
    }

    // R-5.3: the phone is locked, so the vault can't open; the reply says private events wait for the unlock (the line the
    // guide gives for Today and the brief) and never a private title. Fails on the base: the reply is "Nothing on …" with
    // no word of the private events.
    @Test fun lockedThePrivateEventsWaitForTheUnlock() {
        Access.grant(ctx)
        privateEvent("Physio", at15(range("tomorrow", Lang.EN)))
        shadowOf(ctx.getSystemService(KeyguardManager::class.java)).apply { setKeyguardLocked(true); setIsDeviceLocked(true) }
        assertTrue(PrivateEventsFiles.now(ctx).locked)
        val lines = mapOf(Lang.EN to "Unlock your phone to hear your private events.",
            Lang.FR to "Déverrouille ton téléphone pour entendre tes événements privés.")
        for ((said, lang) in listOf("What's on tomorrow?" to Lang.EN, "Qu'est-ce que j'ai demain ?" to Lang.FR)) {
            val text = shown(ask(said, "tomorrow", lang), lang)
            assertTrue("$said: $text", lines.getValue(lang) in text)
            assertFalse("$said: $text", "Physio" in text)
        }
    }

    // polish-rem-5-b 2 (check-polish-rem-5): "What's on Thursday?" reads the private "Physio" (read_calendar's hold), and the
    // model's reply says it in its own case: "you have physio at 3" (FR « tu as physio à 15 h »). History keeps no "physio".
    // Fails at 4eac29ffa at the assertFalse: hide matches the title only as written ("Physio"), so "physio" is kept.
    @Test fun historyKeepsNoPrivateTitleWhateverCaseTheReplyUses() {
        privateEvent("Physio", at15(range("Thursday", Lang.EN)))
        val asks = listOf(Triple("What's on Thursday?", Lang.EN, "you have physio at 3"), Triple("Qu'est-ce que j'ai jeudi ?", Lang.FR, "tu as physio à 15 h"))
        for ((said, lang, reply) in asks) {
            assertEquals(said, ActionStatus.DONE, ask(said, "Thursday", lang).status)
            val turn = app.heyrobot.core.ChatTurn("r-$lang", app.heyrobot.core.TurnRole.ASSISTANT, reply, 0L)
            val kept = PanelPrivateEvents.forHistory(turn, Langs.of(lang)).text
            assertFalse("$said: $kept", "physio" in kept.lowercase())
        }
    }

    // polish-rem-5-b 1: a helper's read_calendar, prepared as the panel prepares a helper's (remote) call. Without calendar
    // access it asks for it and reads nothing; with access it reads the phone's "Team lunch" and never the private "Physio".
    // Your own turn still reads "Physio" (R-5.3).
    @Test fun aHelpersReadLeavesThePrivateEventOut() {
        val thursday = range("Thursday", Lang.EN)
        privateEvent("Physio", at15(thursday))
        val ex = ToolExecutor(ctx, RobotSettings(), lang = Lang.EN) { true }
        val refused = ex.prepareForHelper(Action.ReadCalendar("Thursday"))
        assertTrue("$refused", refused is Prepared.Refused)
        Access.grant(ctx)
        phoneEvent("Team lunch", at15(thursday).plusMinutes(10), null, 1)
        val p = ex.prepareForHelper(Action.ReadCalendar("Thursday"))
        assertTrue("$p", p is Prepared.Ready)
        val e = ex.run((p as Prepared.Ready).action)
        assertEquals(ActionStatus.DONE, e.status)
        assertEquals(listOf("Team lunch"), titles(e))
        assertFalse(shown(e, Lang.EN), "Physio" in shown(e, Lang.EN))
        assertTrue("Physio" in titles(ask("What's on Thursday?", "Thursday", Lang.EN)))
    }

    private object Access {
        fun grant(app: Application) = shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
    }
}
