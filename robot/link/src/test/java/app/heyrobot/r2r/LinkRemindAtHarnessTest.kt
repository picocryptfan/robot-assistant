// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.r2r

import app.heyrobot.core.Person
import app.heyrobot.core.PersonSource
import app.heyrobot.core.Read
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.link.ContactCard
import app.heyrobot.core.link.DeskCard
import app.heyrobot.core.link.DeskEntry
import app.heyrobot.core.link.LinkCardText
import app.heyrobot.core.link.DeskChoice
import app.heyrobot.core.link.DeskNoticeKind
import app.heyrobot.core.link.DeskState
import app.heyrobot.core.link.DeskWay
import app.heyrobot.core.link.DeskYes
import app.heyrobot.core.link.LinkAsk
import app.heyrobot.core.link.LinkCapability
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevel
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.PairCode
import app.heyrobot.core.link.PairCodeForm
import app.heyrobot.core.link.UseCodeResult
import app.heyrobot.core.link.requests.CardOffer
import app.heyrobot.core.link.requests.EtaTell
import app.heyrobot.core.link.requests.LinkBody
import app.heyrobot.core.link.requests.LinkRequest
import app.heyrobot.core.link.requests.LinkRequests
import app.heyrobot.core.link.requests.QAsk
import app.heyrobot.core.link.requests.QReply
import app.heyrobot.core.link.requests.RemOffer
import app.heyrobot.core.link.requests.RequestType
import app.heyrobot.core.link.requests.Span
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

/**
 * polish-r2r-1 (polish-r2r-findings.md P-1.1, audits #20, #12, #31; the user's yes to polish-r2r.md question 1, 21 Nov 2026):
 * Alex says "remind Sam to pick up the kids at 5". Sam's Yes adds an event with its alert at 5 to the calendar Robot adds to
 * (DeskCalendar), named on the button, and Undo takes it off. Answer on its own stays a brief line (a paired person can't make
 * your phone ring), and so does a Yes where the calendar can't be written. Two Robots in one JVM, as LinkRestHarnessTest.
 */
class LinkRemindAtHarnessTest {
    @get:Rule val tmp = TemporaryFolder(File("build/tmp").apply { mkdirs() })
    @get:Rule val timeout: Timeout = Timeout.seconds(60)

    private val t0 = 1_790_000_000_000L // 2026-09-21 21:33 UTC: 13:33 at -08:00, so "at 5" is 17:00 the same day
    private val zone: ZoneId = ZoneOffset.ofHours(-8)
    private val now = Instant.ofEpochMilli(t0).atZone(zone)
    private val robots = ArrayList<TestRobot>()

    @After fun tearDown() { for (r in robots) r.node?.close() }

    /** Sam's brief reminders: each line with its day (the day said, else whenAt's day in Sam's zone). */
    class Reminders(private val zone: ZoneId) : DeskReminders {
        val list = CopyOnWriteArrayList<Triple<String, String, LocalDate>>()
        override fun add(pairing: String, text: String, whenAt: Long): String? = add(pairing, text, whenAt, null)
        override fun add(pairing: String, text: String, whenAt: Long, day: LocalDate?): String? =
            "rem-${list.size}".also { list += Triple(it, text, day ?: Instant.ofEpochSecond(whenAt).atZone(zone).toLocalDate()) }
        override fun remove(token: String): Boolean = list.removeIf { it.first == token }
    }

    /**
     * The calendar Robot adds to, as Robot's own events. [alertAt]: event id to its alert (Unix seconds); polish-r2r-1 gives
     * DeskCalendar the alert and this fake records it here, in the override of the call it adds.
     */
    class Calendar(private val zone: ZoneId) : DeskCalendar {
        class Event(val title: String, val start: Long, val minutes: Long)
        val events = ConcurrentHashMap<Long, Event>()
        val alertAt = ConcurrentHashMap<Long, Long>()
        @Volatile var writable = true
        /** polish-r2r-1-e: false when the calendar takes the event but refuses its alert. */
        @Volatile var alerts = true
        private var next = 1L
        override fun zone(): ZoneId = zone
        override fun busy(from: Long, to: Long): List<Span>? = emptyList()
        @Synchronized override fun add(title: String, place: String?, start: Long, minutes: Long): Long? =
            if (!writable) null else (next++).also { events[it] = Event(title, start, minutes) }
        override fun move(id: Long, start: Long, minutes: Long): Boolean = false
        override fun remove(id: Long): Boolean { alertAt.remove(id); return events.remove(id) != null }
        override fun alert(id: Long, start: Long, at: Long): Boolean = (alerts && events.containsKey(id)).also { if (it) alertAt[id] = at }
    }

    private class Bot(val r: TestRobot, val reminders: Reminders, val cal: Calendar)

    /** polish-r2r-1 hands [cal] to RemindersHandler here; the base's takes none, so its Yes can only make a brief line. */
    private fun remindersHandler(st: LinkStateStore, rem: DeskReminders, cal: DeskCalendar): DeskHandler = RemindersHandler(st, rem, cal)

    private fun robot(name: String, push: FakePushServer): Bot {
        val rem = Reminders(zone); val cal = Calendar(zone)
        val r = TestRobot(tmp.newFolder(), FakeEnv(t0), null, 0, null, push, name, deskEnv = TestDeskEnv(),
            more = { st -> listOf(remindersHandler(st, rem, cal)) })
        robots += r; r.n().start(); r.n().wake()
        return Bot(r, rem, cal)
    }

    private fun until(what: String, timeoutMs: Long = 15_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (check()) return; Thread.sleep(20) }
        throw AssertionError("timed out: $what")
    }

    private fun idle(vararg bs: Bot) {
        repeat(3) { for (b in bs) { b.r.n().pump().get(10, TimeUnit.SECONDS); b.r.n().settle().get(10, TimeUnit.SECONDS) }; Thread.sleep(50) }
    }

    private fun active(r: TestRobot, not: Set<String> = emptySet()): String {
        until("an active pairing") { r.n().pairings().get().any { it.value == PairingState.ACTIVE && it.key !in not } }
        return r.n().pairings().get().entries.first { it.value == PairingState.ACTIVE && it.key !in not }.key
    }

    private fun pair(a: Bot, b: Bot): Pair<String, String> {
        val beforeA = a.r.n().pairings().get().keys; val beforeB = b.r.n().pairings().get().keys
        val code = a.r.n().makeCode(LinkMode.PRIVATE, false).get(20, TimeUnit.SECONDS).code!!
        assertEquals(UseCodeResult.SENT, b.r.n().useCode(code.text(), PairCodeForm.PASTED, LinkMode.PRIVATE).get(30, TimeUnit.SECONDS).result)
        return active(a.r, beforeA) to active(b.r, beforeB)
    }

    private fun send(from: Bot, pairing: String, body: LinkBody): LinkRequest {
        val r = LinkRequest.of(body, from.r.env.now() / 1000, "en", LinkRequests.DEFAULT_TTL)
        assertNull(from.r.n().queue(pairing, body.type.code, r.id, r.at, r.ttl, LinkRequests.encode(r)!!).get(10, TimeUnit.SECONDS))
        return r
    }

    private fun <T> on(b: Bot, block: (LinkDesk) -> T): T = b.r.n().onLinkThread { block(b.r.desk!!) }.get(10, TimeUnit.SECONDS)

    private fun level(b: Bot, pairing: String, cap: LinkCapability, level: LinkLevel) {
        if (level == LinkLevel.AUTO) assertTrue(b.r.n().setLevel(pairing, cap, LinkLevel.ASK).get(10, TimeUnit.SECONDS))
        assertTrue(b.r.n().setLevel(pairing, cap, level).get(10, TimeUnit.SECONDS))
    }

    private fun handled(b: Bot) = on(b) { it.view()!!.lines.filter { l -> l.entry.way == DeskWay.IN && l.entry.state == DeskState.HANDLED } }

    /** Alex's Robot reads the words as for a peer on this build (Sam's caps list every type it knows). */
    private fun offer(words: String, lang: Lang): RemOffer = (LinkAsk.reminder(words, now, lang, RequestType.values().toSet()) as Read.Ok).value

    private fun at(hour: Int) = now.withHour(hour).withMinute(0).withSecond(0).withNano(0).toEpochSecond()

    /** The Yes button as Requests, the panel and the notice show it at [now] (Unix seconds), [alert] whether the calendar can be written. */
    private fun button(card: DeskCard, now: Long, alert: Boolean): Phrase? = LinkCardText.yes(card.yes, card.request, zone, now) { alert }

    /** The answered line under Requests for [e] (RequestsScreen.kt:172, :231). */
    private fun line(e: DeskEntry): Phrase = LinkCardText.state(e, Phrase.plain("Alex"))

    private fun entry(b: Bot, id: String): DeskEntry = on(b) { s -> s.view()!!.lines.map { it.entry }.single { it.id == id } }

    /** Both Robots' clocks at [sec] (Unix seconds), the card already on Sam's side. */
    private fun clock(sec: Long, vararg bs: Bot) { for (b in bs) b.r.env.clock.set(sec * 1000) }

    private fun card(sam: Bot, words: String): DeskCard {
        until("a card on Sam's side for $words") { on(sam) { it.view()!!.cards.size } == 1 }
        return on(sam) { it.view()!!.cards.single() }
    }

    private fun paired(lvl: LinkLevel): Triple<Bot, Bot, String> {
        val push = FakePushServer()
        val alex = robot("Alex", push); val sam = robot("Sam", push)
        val (samOnAlex, alexOnSam) = pair(alex, sam)
        idle(alex, sam)
        level(sam, alexOnSam, LinkCapability.REMINDERS, lvl)
        return Triple(alex, sam, samOnAlex)
    }

    /**
     * P-1.1a, EN and FR, the user's words and "remind Mom to take her pills at 8 pm": Yes adds an event at the time said, with
     * its alert then, titled with the words, and Undo takes it off. Fails on the base at "an event at 17:00": RemindersHandler
     * has no calendar, so Yes puts a line in Sam's brief for the day and nothing rings at 5 (RestHandlers.kt:68-71).
     */
    @Test fun yesToATimedReminderAddsAnEventWithItsAlertAtThatTimeAndUndoTakesItOff() {
        val (alex, sam, samOnAlex) = paired(LinkLevel.ASK)
        for ((words, lang, hour) in listOf(Triple("pick up the kids at 5", Lang.EN, 17), Triple("aller chercher les enfants à 17 h", Lang.FR, 17),
                Triple("take her pills at 8 pm", Lang.EN, 20))) {
            val o = offer(words, lang)
            send(alex, samOnAlex, o)
            until("a card on Sam's side for $words") { on(sam) { it.view()!!.cards.size } == 1 }
            val card = on(sam) { it.view()!!.cards.single() }
            assertTrue("$words: Yes", on(sam) { it.answer(card.id, DeskChoice.YES) })
            val id = sam.cal.events.keys.singleOrNull()
            assertEquals("$words: an event at $hour:00", at(hour), id?.let { sam.cal.events[it]?.start })
            assertTrue("$words: titled with the words", id?.let { sam.cal.events[it] }!!.title.contains(o.text))
            assertEquals("$words: its alert at $hour:00", at(hour), id?.let { sam.cal.alertAt[it] })
            // Undo as the person taps it: on the answered line under Requests (RequestsScreen.kt:161), by its entry id.
            assertTrue("$words: Undo", on(sam) { s -> s.undo(s.view()!!.lines.single { it.entry.way == DeskWay.IN && it.entry.state == DeskState.ANSWERED }.entry.id) })
            assertTrue("$words: Undo takes the event off", sam.cal.events.isEmpty() && sam.cal.alertAt.isEmpty())
        }
    }

    /**
     * P-1.1b, EN and FR: with no time said ("remind Sam to bring the tent"), Yes adds the brief line for today and nothing to the
     * calendar. A guard: it passes on the base, and fails if a reminder with no time becomes an event at the minute it was sent.
     */
    @Test fun yesToADayOnlyReminderIsABriefLineForToday() {
        val (alex, sam, samOnAlex) = paired(LinkLevel.ASK)
        for ((i, said) in listOf("bring the tent" to Lang.EN, "apporter la tente" to Lang.FR).withIndex()) {
            send(alex, samOnAlex, offer(said.first, said.second))
            until("a card on Sam's side for ${said.first}") { on(sam) { it.view()!!.cards.size } == 1 }
            val card = on(sam) { it.view()!!.cards.single() }
            assertTrue(on(sam) { it.answer(card.id, DeskChoice.YES) })
            assertEquals(i + 1, sam.reminders.list.size)
            assertEquals(now.toLocalDate(), sam.reminders.list.last().third)
            assertTrue("${said.first}: nothing in the calendar", sam.cal.events.isEmpty())
        }
    }

    /**
     * P-1.1d: a timed reminder handled on its own (Sam set Reminders to Answer on its own) is a brief line, never an event or an
     * alert. A guard: it passes on the base, and fails if a paired person's reminder sets an alert without Sam's tap.
     */
    @Test fun aTimedReminderAnsweredOnItsOwnIsABriefLineAndNeverAnAlert() {
        val (alex, sam, samOnAlex) = paired(LinkLevel.AUTO)
        send(alex, samOnAlex, offer("pick up the kids at 5", Lang.EN))
        until("handled on its own") { handled(sam).size == 1 }
        assertEquals("pick up the kids", sam.reminders.list.single().second)
        assertTrue(sam.cal.events.isEmpty() && sam.cal.alertAt.isEmpty())
    }

    /**
     * P-1.1d: where Sam's Robot can't write the calendar (no permission, no calendar), Yes still lands as the brief line for the
     * day. A guard: it passes on the base, and fails if the new path drops the reminder when the calendar refuses it.
     */
    @Test fun yesWhereTheCalendarCantBeWrittenLandsAsTheBriefLine() {
        val (alex, sam, samOnAlex) = paired(LinkLevel.ASK)
        sam.cal.writable = false
        send(alex, samOnAlex, offer("pick up the kids at 5", Lang.EN))
        until("a card on Sam's side") { on(sam) { it.view()!!.cards.size } == 1 }
        val card = on(sam) { it.view()!!.cards.single() }
        assertTrue(on(sam) { it.answer(card.id, DeskChoice.YES) })
        assertEquals(now.toLocalDate(), sam.reminders.list.single().third)
        assertTrue(sam.cal.events.isEmpty())
    }

    /**
     * polish-r2r-1-e M1, EN and FR: Alex at 1:33 sends "pick up the kids at 2 pm"; Sam opens the card at 3. The button doesn't
     * promise an alert, Yes adds the brief line and no event, and the answered line says so, not just "You answered". Fails at
     * eecb84a1c at "no alert on the button": the button and RemindersHandler.event never compare the time with now
     * (LinkCardText.kt:166-168, RestHandlers.kt:71-78).
     */
    @Test fun aCardOpenedAfterItsTimeIsABriefLineWithNoEvent() {
        val (alex, sam, samOnAlex) = paired(LinkLevel.ASK)
        for ((i, row) in listOf(Triple("pick up the kids at 2 pm", Lang.EN, 14), Triple("aller chercher les enfants à 16 h", Lang.FR, 16)).withIndex()) {
            val (words, lang, hour) = row
            val o = offer(words, lang)
            assertEquals("$words: the time said", at(hour), o.whenAt)
            send(alex, samOnAlex, o)
            val card = card(sam, words)
            clock(at(hour + 1), alex, sam)
            assertEquals("$words: no alert on the button", LinkStrings.addReminder(), button(card, at(hour + 1), true))
            assertTrue("$words: Yes", on(sam) { it.answer(card.id, DeskChoice.YES) })
            assertTrue("$words: no event", sam.cal.events.isEmpty() && sam.cal.alertAt.isEmpty())
            assertEquals("$words: the brief line", i + 1, sam.reminders.list.size)
            assertNotEquals("$words: the answered line says no alert", LinkStrings.answered(), line(entry(sam, card.request.id)))
        }
    }

    /**
     * polish-r2r-1-e M1: the card shown at 1:59 for 2 pm names the alert; Yes at 2:01 adds the brief line, no event in the past,
     * and the answered line says no alert. Fails at eecb84a1c at "no event": Yes adds an event at 2:00 (RestHandlers.kt:75).
     */
    @Test fun aCardShownBeforeItsTimeAndAnsweredAfterIsABriefLine() {
        val (alex, sam, samOnAlex) = paired(LinkLevel.ASK)
        send(alex, samOnAlex, offer("pick up the kids at 2 pm", Lang.EN))
        val card = card(sam, "2 pm")
        clock(at(14) - 60, alex, sam)
        assertNotEquals("at 1:59: the button names the alert", LinkStrings.addReminder(), button(card, at(14) - 60, true))
        clock(at(14) + 60, alex, sam)
        assertTrue("Yes at 2:01", on(sam) { it.answer(card.id, DeskChoice.YES) })
        assertTrue("no event", sam.cal.events.isEmpty() && sam.cal.alertAt.isEmpty())
        assertEquals("the brief line", "pick up the kids", sam.reminders.list.single().second)
        assertNotEquals("the answered line says no alert", LinkStrings.answered(), line(entry(sam, card.request.id)))
    }

    /**
     * polish-r2r-1-e M2: with no calendar permission the button doesn't promise an alert, and after Yes (a brief line) the
     * answered line says no alert. Fails at eecb84a1c at "no alert on the button" (LinkCardText.kt:166-168).
     */
    @Test fun yesWithNoCalendarPermissionPromisesNoAlertAndSaysSo() {
        val (alex, sam, samOnAlex) = paired(LinkLevel.ASK)
        sam.cal.writable = false
        send(alex, samOnAlex, offer("pick up the kids at 5", Lang.EN))
        val card = card(sam, "at 5")
        assertEquals("no alert on the button", LinkStrings.addReminder(), button(card, now.toEpochSecond(), false))
        assertTrue(on(sam) { it.answer(card.id, DeskChoice.YES) })
        assertEquals("the brief line", 1, sam.reminders.list.size)
        assertNotEquals("the answered line says no alert", LinkStrings.answered(), line(entry(sam, card.request.id)))
    }

    /**
     * polish-r2r-1-e M2: the calendar takes the event but refuses its alert: Yes takes the event off, adds the brief line, and
     * the answered line says no alert. Fails at eecb84a1c at "the answered line" ("You answered", LinkCardText.kt:139).
     */
    @Test fun anAlertRefusedAtYesSaysItWentToTheBriefWithNoAlert() {
        val (alex, sam, samOnAlex) = paired(LinkLevel.ASK)
        sam.cal.alerts = false
        send(alex, samOnAlex, offer("pick up the kids at 5", Lang.EN))
        val card = card(sam, "at 5")
        assertTrue(on(sam) { it.answer(card.id, DeskChoice.YES) })
        assertTrue("no event left", sam.cal.events.isEmpty() && sam.cal.alertAt.isEmpty())
        assertEquals("the brief line", 1, sam.reminders.list.size)
        assertNotEquals("the answered line says no alert", LinkStrings.answered(), line(entry(sam, card.request.id)))
    }

    /** polish-r2r-1-e, a neighbour: Yes before the time names the alert, adds the event with it, and says "You answered". Passes at eecb84a1c. */
    @Test fun aYesBeforeItsTimeKeepsItsAlertAndSaysAnswered() {
        val (alex, sam, samOnAlex) = paired(LinkLevel.ASK)
        send(alex, samOnAlex, offer("pick up the kids at 5", Lang.EN))
        val card = card(sam, "at 5")
        assertNotEquals("the button names the alert", LinkStrings.addReminder(), button(card, now.toEpochSecond(), true))
        assertTrue(on(sam) { it.answer(card.id, DeskChoice.YES) })
        assertEquals("its alert at 5", at(17), sam.cal.alertAt.values.single())
        assertTrue("no brief line", sam.reminders.list.isEmpty())
        assertEquals("the answered line", LinkStrings.answered(), line(entry(sam, card.request.id)))
    }
}
