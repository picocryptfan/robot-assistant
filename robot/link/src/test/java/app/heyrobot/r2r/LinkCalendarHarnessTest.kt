// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.r2r

import app.heyrobot.core.link.DeskChoice
import app.heyrobot.core.link.DeskNoticeKind
import app.heyrobot.core.link.DeskState
import app.heyrobot.core.link.DeskWay
import app.heyrobot.core.link.DeskYes
import app.heyrobot.core.link.LinkCapability
import app.heyrobot.core.link.LinkLevel
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPlan
import app.heyrobot.core.link.PairCodeForm
import app.heyrobot.core.link.PlanState
import app.heyrobot.core.link.UseCodeResult
import app.heyrobot.core.link.requests.EvCancel
import app.heyrobot.core.link.requests.EvDecline
import app.heyrobot.core.link.requests.EvChange
import app.heyrobot.core.link.requests.EventFields
import app.heyrobot.core.link.requests.FbAsk
import app.heyrobot.core.link.requests.EvPropose
import app.heyrobot.core.link.requests.FbReply
import app.heyrobot.core.link.requests.LinkBody
import app.heyrobot.core.link.requests.LinkCaps
import app.heyrobot.core.link.requests.LinkRequest
import app.heyrobot.core.link.requests.LinkRequests
import app.heyrobot.core.link.requests.Span
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import app.heyrobot.core.link.requests.AckState
import app.heyrobot.core.link.requests.RequestType
import app.heyrobot.core.link.requests.RequestRead
import app.heyrobot.core.link.LinkProblem
import app.heyrobot.core.link.requests.RemOffer
import app.heyrobot.core.link.LinkAsk
import app.heyrobot.core.link.LinkRouter
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.Read
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.StrictJson

/**
 * robot-to-robot-plan.md §4.1, §4.2, D18, RR4, RR5 (job L7): free/busy and plans between two Robots in one JVM, each over a
 * calendar of its own (a fake one that holds only times: the interface has no title to give). Free/busy answers carry busy
 * blocks on 30-minute steps only, and an answer is kept only when it answers something you asked. A plan accepted on its own
 * stays inside the working hours, when free, 3 a day from one person; Undo takes it off and tells them; a cancel on either side
 * takes it off both calendars; another Robot never reaches a plan you have with someone else.
 */
class LinkCalendarHarnessTest {
    @get:Rule val tmp = TemporaryFolder(File("build/tmp").apply { mkdirs() })

    private val t0 = 1_790_000_000_000L // 2026-09-21 21:33 UTC
    private val robots = ArrayList<TestRobot>()
    private val zone: ZoneId = ZoneOffset.UTC

    @After fun tearDown() { for (r in robots) r.node?.close() }

    /** A calendar of times only: busy spans set by the test, plus the events Robot added. */
    class FakeCalendar(private val zone: ZoneId) : DeskCalendar {
        class Event(val title: String, val place: String?, var start: Long, var minutes: Long)
        val busy = java.util.concurrent.CopyOnWriteArrayList<Span>()
        val events = java.util.concurrent.ConcurrentHashMap<Long, Event>()
        @Volatile var readable = true
        /** polish-r2r-4-test: false when Robot has no calendar it may write to (no permission, or none writable): add() returns null, as LinkCalendar.add does. */
        @Volatile var writable = true
        /** polish-r2r-4-c: busy in a calendar shared with you as editor, not yours: never sent (BusyCalendars), still a clash for Robot's own picks. */
        val shared = java.util.concurrent.CopyOnWriteArrayList<Span>()
        /** Every id remove() was called with. */
        val removed = java.util.concurrent.CopyOnWriteArrayList<Long>()
        private var next = 100L
        override fun zone() = zone
        val asked = java.util.concurrent.CopyOnWriteArrayList<Span>()
        override fun busy(from: Long, to: Long): List<Span>? {
            asked += Span(from, to)
            return if (!readable) null else (busy + events.values.map { Span(it.start, it.start + it.minutes * 60) }).filter { it.end > from && it.start < to }
        }
        @Synchronized override fun add(title: String, place: String?, start: Long, minutes: Long): Long? { if (!writable) return null; val id = next++; events[id] = Event(title, place, start, minutes); return id }
        override fun move(id: Long, start: Long, minutes: Long): Boolean = events[id]?.let { it.start = start; it.minutes = minutes; true } ?: false
        override fun remove(id: Long): Boolean { removed += id; return events.remove(id) != null }
    }

    private class Bot(val r: TestRobot, val env: TestDeskEnv, val cal: FakeCalendar)

    /** Each robot's plans handler, by name (m31-2: its onChange). */
    private val eventHandlers = java.util.concurrent.ConcurrentHashMap<String, EventsHandler>()

    private fun robot(name: String, push: FakePushServer, rem: ((LinkStateStore) -> DeskHandler)? = null): Bot {
        val env = TestDeskEnv()
        val cal = FakeCalendar(zone)
        val r = TestRobot(tmp.newFolder(), FakeEnv(t0), null, 0, null, push, name, deskEnv = env,
            more = { st -> listOf(FreeBusyHandler(st, view(cal)), EventsHandler(st, view(cal)) { env.settings }.also { eventHandlers[name] = it }) + listOfNotNull(rem?.invoke(st)) })
        robots += r; r.n().start(); r.n().wake()
        return Bot(r, env, cal)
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

    private fun sent(b: Bot, id: String): DeskState? = on(b) { it.view()!!.lines.firstOrNull { l -> l.entry.id == id && l.entry.way == DeskWay.OUT }?.entry?.state }

    private fun level(b: Bot, pairing: String, cap: LinkCapability, level: LinkLevel) {
        if (level == LinkLevel.AUTO) assertTrue(b.r.n().setLevel(pairing, cap, LinkLevel.ASK).get(10, TimeUnit.SECONDS))
        assertTrue(b.r.n().setLevel(pairing, cap, level).get(10, TimeUnit.SECONDS))
    }

    private fun plan(b: Bot, pairing: String, id: String): LinkPlan? = on(b) { it.plans().firstOrNull { p -> p.pairing == pairing && p.id == id } }

    private fun replies(b: Bot) = on(b) { it.view()!!.lines.filter { l -> l.entry.way == DeskWay.REPLY } }

    /** Tomorrow (22 Sep 2026, UTC) at [h]:[m]. */
    private fun at(h: Int, m: Int = 0, days: Long = 1): Long = ZonedDateTime.of(2026, 9, 21, h, m, 0, 0, zone).plusDays(days).toEpochSecond()

    @Test fun freeBusyOnItsOwnSendsBusyBlocksOnlyAndTheAnswerIsKeptForYou() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.FREE_BUSY, LinkLevel.AUTO)
        // Sam's evening: 18:10 to 18:40 and 20:00 to 21:00 busy; something outside the window too.
        sam.cal.busy += Span(at(18, 10), at(18, 40)); sam.cal.busy += Span(at(20), at(21)); sam.cal.busy += Span(at(9), at(10))
        val ask = send(matt, samOnMatt, FbAsk(at(17), at(23)))
        until("Matt's Sent says Answered") { sent(matt, ask.id) == DeskState.ANSWERED_BY_THEM }
        until("Matt keeps Sam's answer") { replies(matt).isNotEmpty() }
        val line = replies(matt).single()
        assertEquals(DeskState.REPLIED, line.entry.state)
        assertFalse(line.entry.seen)
        val reply = line.request!!.body as FbReply
        assertEquals(ask.id, reply.re)
        // Widened to 30-minute steps from the window's start, never outside it, never a title (FbReply has no field for one).
        assertEquals(listOf(Span(at(18), at(19)), Span(at(20), at(21))), reply.busy)
        assertTrue(on(matt) { it.notices() }.notices.any { it.kind == DeskNoticeKind.REPLIED && it.pairing == samOnMatt })
        // Said once: marked seen.
        assertTrue(on(matt) { it.seen(line.entry.id) })
        assertTrue(replies(matt).single().entry.seen)
        // On Sam's side: handled on its own, no Undo (an answer sent can't be taken back).
        val handled = on(sam) { it.view()!!.lines.single { l -> l.entry.id == ask.id } }
        assertEquals(DeskState.HANDLED, handled.entry.state)
        assertNull(handled.entry.undo)
    }

    @Test fun freeBusyAtAskMeFirstIsACardWhoseYesSendsTheBlocks() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.FREE_BUSY, LinkLevel.ASK)
        sam.cal.busy += Span(at(12), at(13))
        val ask = send(matt, samOnMatt, FbAsk(at(9), at(17)))
        until("a card on Sam's side") { sam.r.box.count() == 1 }
        val card = on(sam) { it.view()!!.cards.single() }
        assertEquals(DeskYes.SEND_BUSY, card.yes)
        // Without calendar access the yes can't be done: the card stays.
        sam.cal.readable = false
        assertFalse(on(sam) { it.answer(card.id, DeskChoice.YES) })
        sam.cal.readable = true
        assertTrue(on(sam) { it.answer(card.id, DeskChoice.YES) })
        until("Matt keeps Sam's answer") { replies(matt).isNotEmpty() }
        assertEquals(listOf(Span(at(12), at(13))), (replies(matt).single().request!!.body as FbReply).busy)
        assertEquals(DeskState.ANSWERED_BY_THEM, sent(matt, ask.id))
    }

    @Test fun anAnswerToNothingYouAskedIsNeverKept() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        // Sam's Robot "answers" an ask Matt never sent (and one that names Sam's own request id).
        send(sam, mattOnSam, FbReply(app.heyrobot.core.link.LinkIds.newId(), at(9), at(10), emptyList()))
        idle(matt, sam)
        assertTrue(replies(matt).isEmpty())
        assertTrue(on(matt) { it.notices() }.notices.none { it.kind == DeskNoticeKind.REPLIED })
        assertNotNull(samOnMatt)
    }

    @Test fun aPlanOnItsOwnStaysInsideTheLimitsAndUndoTakesItOffBothCalendars() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.AUTO)
        sam.cal.busy += Span(at(18, 30), at(19, 30))
        // 22:00 is outside Sam's working hours (9:00 to 21:00), 19:00 is busy, 20:00 is free: 20:00 is taken.
        val id = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(19), at(20), at(22)), 60, "Joe's")) }!!
        assertEquals(PlanState.PROPOSED, plan(matt, samOnMatt, id)!!.state)
        until("Matt's plan accepted") { plan(matt, samOnMatt, id)?.state == PlanState.ACCEPTED }
        assertEquals(at(20), plan(matt, samOnMatt, id)!!.time)
        // Both calendars hold it, at 20:00, with Matt's title and place.
        val samEvent = sam.cal.events.values.single()
        assertEquals("Dinner", samEvent.title); assertEquals("Joe's", samEvent.place); assertEquals(at(20), samEvent.start); assertEquals(60L, samEvent.minutes)
        until("in Matt's calendar") { matt.cal.events.size == 1 }
        assertEquals(at(20), matt.cal.events.values.single().start)
        assertEquals(DeskState.REPLIED, replies(matt).single().entry.state)
        // Sam's side lists it as handled, with Undo: off Sam's calendar, cancelled, and Matt's Robot told.
        val handled = on(sam) { it.view()!!.lines.single { l -> l.entry.way == DeskWay.IN && l.entry.state == DeskState.HANDLED } }
        assertNotNull(handled.entry.undo)
        assertTrue(on(sam) { it.undo(handled.entry.id) })
        assertTrue(sam.cal.events.isEmpty())
        assertEquals(PlanState.CANCELLED, plan(sam, mattOnSam, id)!!.state)
        until("off Matt's calendar too") { matt.cal.events.isEmpty() }
        assertEquals(PlanState.CANCELLED, plan(matt, samOnMatt, id)!!.state)
        assertEquals(2, replies(matt).size)
    }

    @Test fun onItsOwnAtMostThreeADayAndNeverOutsideTheHoursOrWhenBusy() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.AUTO)
        val ids = (0 until 3).map { i -> on(matt) { it.propose(samOnMatt, EventFields("Plan $i", listOf(at(10 + 2 * i)), 30)) }!! }
        until("three accepted on their own") { ids.all { plan(sam, mattOnSam, it)?.state == PlanState.ACCEPTED } }
        assertEquals(3, sam.cal.events.size)
        // The fourth from Matt the same day is a card, never on its own.
        on(matt) { it.propose(samOnMatt, EventFields("Plan 3", listOf(at(17)), 30)) }!!
        until("a card") { sam.r.box.count() == 1 }
        assertEquals(DeskYes.ADD_EVENT, on(sam) { it.view()!!.cards.single().yes })
        // A plan only outside the hours, or only when busy: a card too.
        sam.env.settings = sam.env.settings.copy(hours = app.heyrobot.core.link.EventAlone.Hours(java.time.LocalTime.of(9, 0), java.time.LocalTime.of(21, 0)))
        sam.r.env.clock.addAndGet(86_400_000L)
        on(matt) { it.propose(samOnMatt, EventFields("Late", listOf(at(22, days = 2)), 30)) }!!
        until("a second card") { sam.r.box.count() == 2 }
        assertEquals(3, sam.cal.events.size)
    }

    @Test fun aCardsYesTakesTheTimeYouPickAndDeclineTellsThem() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        val a = on(matt) { it.propose(samOnMatt, EventFields("Lunch", listOf(at(12), at(13)), 45)) }!!
        until("a card") { sam.r.box.count() == 1 }
        val card = on(sam) { it.view()!!.cards.single() }
        assertTrue(on(sam) { it.answer(card.id, DeskChoice.SECOND) })
        assertEquals(at(13), sam.cal.events.values.single().start)
        until("Matt's plan accepted at 13:00") { plan(matt, samOnMatt, a)?.time == at(13) }
        assertEquals(PlanState.ACCEPTED, plan(matt, samOnMatt, a)!!.state)
        // A third time that isn't there: not answered, the card would stay (here it's gone already).
        val b = on(matt) { it.propose(samOnMatt, EventFields("Coffee", listOf(at(15)), 30)) }!!
        until("a second card") { sam.r.box.count() == 1 }
        val c2 = on(sam) { it.view()!!.cards.single() }
        assertFalse(on(sam) { it.answer(c2.id, DeskChoice.THIRD) })
        assertTrue(on(sam) { it.answer(c2.id, DeskChoice.DECLINE) })
        until("Matt's plan declined") { plan(matt, samOnMatt, b)?.state == PlanState.DECLINED }
        assertEquals(1, sam.cal.events.size)
        assertEquals(PlanState.DECLINED, plan(sam, mattOnSam, b)!!.state)
    }

    /**
     * m31-2: Sam taps No on your plan's card and you're told, as for a Yes: an answer line and a notice, and group plans hear of
     * it (the handler's onChange). On the base the DECLINED ack lands first (LinkDesk.kt:397-400), acked() marks the plan
     * declined with no onChange (CalendarHandlers.kt:253-260), and ev.decline is then taken as old news (:220): nothing to see.
     */
    /** polish-r2r-4-test: Friday 25 Sep 2026 (UTC) at [h]:[m], "Friday" said on Monday 21 Sep. */
    private fun fri(h: Int, m: Int = 0): Long = at(h, m, days = 4)

    /** No calendar Robot may write to; [permission] false: Robot can't read it either (calendar access never given). */
    private fun noCalendar(b: Bot, permission: Boolean) { b.cal.writable = false; b.cal.readable = permission }

    /** Alex proposes [event] to Sam, Sam's card comes, and Sam taps [choice] on it. */
    private fun proposeAndTap(alex: Bot, sam: Bot, samOnAlex: String, event: EventFields, choice: DeskChoice): String {
        val id = on(alex) { it.propose(samOnAlex, event) }!!
        until("Sam's card") { sam.r.box.count() == 1 }
        val card = on(sam) { it.view()!!.cards.single() }
        on(sam) { it.answer(card.id, choice) } // the result's type may change (P-4.1b's third result): the outcome is read below
        return id
    }

    /**
     * polish-r2r-4 P-4.1a: Sam never gave Robot calendar access. Alex: "plan dinner with Sam Friday at 7" (« planifie un souper
     * avec Sam vendredi à 19 h »); Sam taps Yes. The plan is accepted with no event: Alex's plan shows accepted at 19:00, Sam's
     * is ACCEPTED with cal 0, the card is gone and remove(0) was never called. Fails on the base: accept() returns null at
     * `cal.add(...) ?: return null` (CalendarHandlers.kt:325) before EvAccept goes, so "timed out: Alex's plan accepted".
     */
    @Test fun aYesWithNoCalendarAccessStillAcceptsThePlan() {
        val push = FakePushServer()
        val alex = robot("Alex", push); val sam = robot("Sam", push)
        val (samOnAlex, alexOnSam) = pair(alex, sam)
        idle(alex, sam)
        level(sam, alexOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        noCalendar(sam, permission = false)
        val id = proposeAndTap(alex, sam, samOnAlex, EventFields("Dinner", listOf(fri(19)), 60), DeskChoice.YES)
        until("Alex's plan accepted") { plan(alex, samOnAlex, id)?.state == PlanState.ACCEPTED }
        assertEquals(fri(19), plan(alex, samOnAlex, id)!!.time)
        val mine = plan(sam, alexOnSam, id)!!
        assertEquals(PlanState.ACCEPTED, mine.state); assertEquals(fri(19), mine.time); assertEquals(0L, mine.cal)
        assertTrue("the card goes once answered", on(sam) { it.view()!!.cards.isEmpty() })
        assertTrue(sam.cal.events.isEmpty()); assertFalse("remove(0) is never called", 0L in sam.cal.removed)
    }

    /**
     * polish-r2r-4 P-4.1a, no calendar Robot can write to (access given, every calendar read-only). Alex: "plan dinnr with Sam
     * friday at 7 or 8" (« planifie un souper avec Sam vendredi à 19 h ou 20 h »); Sam taps the 20:00 button: accepted at 20:00
     * on both sides with cal 0. Fails on the base as the Yes does: add() returns null, the button's answer sends nothing.
     */
    @Test fun aTimeButtonWithNoWritableCalendarStillAcceptsThatTime() {
        val push = FakePushServer()
        val alex = robot("Alex", push); val sam = robot("Sam", push)
        val (samOnAlex, alexOnSam) = pair(alex, sam)
        idle(alex, sam)
        level(sam, alexOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        noCalendar(sam, permission = true)
        val id = proposeAndTap(alex, sam, samOnAlex, EventFields("Dinner", listOf(fri(19), fri(20)), 60), DeskChoice.SECOND)
        until("Alex's plan accepted at 20:00") { plan(alex, samOnAlex, id)?.let { it.state == PlanState.ACCEPTED && it.time == fri(20) } == true }
        val mine = plan(sam, alexOnSam, id)!!
        assertEquals(PlanState.ACCEPTED, mine.state); assertEquals(fri(20), mine.time); assertEquals(0L, mine.cal)
        assertTrue(sam.cal.events.isEmpty()); assertFalse("remove(0) is never called", 0L in sam.cal.removed)
    }

    /**
     * polish-r2r-4 P-4.1c: at Answer on its own with no calendar access, nothing goes on its own and a card is made (Robot can't
     * check Sam is free, D18; aPlanOnItsOwnStaysInsideTheLimits... shows the same level accepting with a calendar). Passes on
     * the base (pick() needs busy times): it keeps the P-4.1a fix from accepting blind on its own.
     */
    @Test fun onItsOwnWithNoCalendarAccessNothingGoesAndACardIsMade() {
        val push = FakePushServer()
        val alex = robot("Alex", push); val sam = robot("Sam", push)
        val (samOnAlex, alexOnSam) = pair(alex, sam)
        idle(alex, sam)
        level(sam, alexOnSam, LinkCapability.EVENTS, LinkLevel.AUTO)
        noCalendar(sam, permission = false)
        val id = on(alex) { it.propose(samOnAlex, EventFields("Coffee", listOf(at(10)), 30)) }!!
        until("Sam's card") { sam.r.box.count() == 1 }
        idle(alex, sam)
        assertEquals(PlanState.PROPOSED, plan(alex, samOnAlex, id)!!.state)
        assertTrue("not accepted on its own", plan(sam, alexOnSam, id)?.state != PlanState.ACCEPTED)
        assertTrue(sam.cal.events.isEmpty())
    }

    /**
     * polish-r2r-4-c: the fake as the handlers see it, by method name so this compiles on b02cb4321, which has neither: busy() is
     * what goes out (owned only, as LinkCalendar.busy with none chosen), clashes() Robot's own checks (every calendar, shared
     * ones too, as at 05ef9452c), canAdd() whether Robot can write the plan to a calendar.
     */
    private fun view(cal: FakeCalendar): DeskCalendar = java.lang.reflect.Proxy.newProxyInstance(DeskCalendar::class.java.classLoader, arrayOf(DeskCalendar::class.java)) { _, m, a ->
        when (m.name) {
            "clashes" -> cal.busy(a[0] as Long, a[1] as Long)?.let { b -> b + cal.shared.filter { it.end > a[0] as Long && it.start < a[1] as Long } }
            "canAdd" -> cal.writable
            else -> try { m.invoke(cal, *(a ?: arrayOf())) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
        }
    } as DeskCalendar

    /**
     * polish-r2r-4-c finding 1 (P-4.1a): Sam never gave Robot calendar access. Alex: "plan dinner with Sam Friday at 7" (« planifie
     * un souper avec Sam vendredi à 19 h »). Sam's card says Accept (LinkStrings.accept, « Accepter »), not "Add to my calendar":
     * Robot can't add it. Yes sends ev.accept, ACCEPTED with cal 0; access given, the permission result adds it once. Fails on
     * the base at "the card's button": EventsHandler.yes is ADD_EVENT whatever the calendar (CalendarHandlers.kt:132).
     */
    @Test fun aPlanRobotCantAddSaysAcceptAndIsAddedOnceAccessComes() {
        val push = FakePushServer()
        val alex = robot("Alex", push); val sam = robot("Sam", push)
        val (samOnAlex, alexOnSam) = pair(alex, sam)
        idle(alex, sam)
        level(sam, alexOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        noCalendar(sam, permission = false)
        val id = on(alex) { it.propose(samOnAlex, EventFields("Dinner", listOf(fri(19)), 60)) }!!
        until("Sam's card") { sam.r.box.count() == 1 }
        val card = on(sam) { it.view()!!.cards.single() }
        assertEquals("the card's button", DeskYes.ACCEPT, card.yes)
        on(sam) { it.answer(card.id, DeskChoice.YES) }
        until("Alex's plan accepted") { plan(alex, samOnAlex, id)?.state == PlanState.ACCEPTED }
        assertEquals(0L, plan(sam, alexOnSam, id)!!.cal)
        sam.cal.writable = true; sam.cal.readable = true
        backfill(sam); backfill(sam)
        assertEquals("added once", fri(19), sam.cal.events.values.single().start)
    }

    /** polish-r2r-4-c, neighbour: with calendar access the card still says "Add to my calendar" (« Ajouter à mon agenda »). */
    @Test fun aPlanRobotCanAddStillSaysAddToMyCalendar() {
        val push = FakePushServer()
        val alex = robot("Alex", push); val sam = robot("Sam", push)
        val (samOnAlex, alexOnSam) = pair(alex, sam)
        idle(alex, sam)
        level(sam, alexOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        on(alex) { it.propose(samOnAlex, EventFields("Dinner", listOf(fri(19)), 60)) }!!
        until("Sam's card") { sam.r.box.count() == 1 }
        assertEquals(DeskYes.ADD_EVENT, on(sam) { it.view()!!.cards.single() }.yes)
    }

    /**
     * polish-r2r-4-c finding 2: Sam has an event at 14:00 Friday in a calendar shared with Sam as editor, nothing chosen. Alex:
     * "coffee with Sam Friday at 2 or 4" (« un café avec Sam vendredi à 14 h ou 16 h »); Robot on its own picks 16:00: a clash
     * in any calendar double-books Sam. "Is Sam free Friday" from Alex still sends only Sam's own calendars' busy time. Fails
     * on the base at "picks 16:00": pick() reads busy(), which counts owned calendars only (CalendarHandlers.kt:325).
     */
    @Test fun onItsOwnRobotSkipsATimeBusyInASharedCalendarButNeverSendsIt() {
        val push = FakePushServer()
        val alex = robot("Alex", push); val sam = robot("Sam", push)
        val (samOnAlex, alexOnSam) = pair(alex, sam)
        idle(alex, sam)
        level(sam, alexOnSam, LinkCapability.EVENTS, LinkLevel.AUTO)
        level(sam, alexOnSam, LinkCapability.FREE_BUSY, LinkLevel.AUTO)
        sam.cal.shared += Span(fri(14), fri(15)); sam.cal.busy += Span(fri(10), fri(11))
        val id = on(alex) { it.propose(samOnAlex, EventFields("Coffee", listOf(fri(14), fri(16)), 30)) }!!
        until("Alex's plan accepted") { plan(alex, samOnAlex, id)?.state == PlanState.ACCEPTED }
        assertEquals("picks 16:00", fri(16), plan(sam, alexOnSam, id)!!.time)
        val ask = send(alex, samOnAlex, FbAsk(fri(9), fri(17)))
        until("Alex keeps Sam's answer") { replies(alex).any { (it.request?.body as? FbReply)?.re == ask.id } }
        val reply = replies(alex).first { (it.request?.body as? FbReply)?.re == ask.id }.request!!.body as FbReply
        assertEquals("only owned calendars go out (and the coffee Robot added)", listOf(Span(fri(10), fri(11)), Span(fri(16), fri(16, 30))), reply.busy)
    }

    /** P-4.1d: what the calendar permission's result calls on each phone's desk, looked up by name so this compiles on the base. */
    private fun backfill(b: Bot) {
        val m = LinkDesk::class.java.methods.firstOrNull { it.name == "backfill" && it.parameterCount == 0 }
            ?: throw AssertionError("no LinkDesk.backfill(): calendar access given later adds nothing (P-4.1d)")
        on(b) { m.invoke(it) }
    }

    /**
     * polish-r2r-4 P-4.1d: neither phone had calendar access when Sam said yes to lunch tomorrow at 12:00 and dinner Friday at
     * 19:00. On Tuesday at 15:00 both give it, and the permission result adds each accepted plan still to come, on both sides:
     * Friday's dinner lands once in each calendar (a second result adds nothing), tomorrow's lunch, now past, isn't added.
     * Fails on the base: the yeses send nothing (P-4.1a), and nothing retries a plan with cal 0 (CalendarHandlers.kt:210, 340).
     */
    @Test fun calendarAccessGivenLaterAddsTheAcceptedPlansStillToComeOnBothSides() {
        val push = FakePushServer()
        val alex = robot("Alex", push); val sam = robot("Sam", push)
        val (samOnAlex, alexOnSam) = pair(alex, sam)
        idle(alex, sam)
        level(sam, alexOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        noCalendar(alex, permission = false); noCalendar(sam, permission = false)
        val lunch = proposeAndTap(alex, sam, samOnAlex, EventFields("Lunch", listOf(at(12)), 45), DeskChoice.YES)
        until("lunch accepted") { plan(alex, samOnAlex, lunch)?.state == PlanState.ACCEPTED }
        until("Sam's lunch card gone") { sam.r.box.count() == 0 }
        val dinner = proposeAndTap(alex, sam, samOnAlex, EventFields("Dinner", listOf(fri(19)), 60), DeskChoice.YES)
        until("dinner accepted") { plan(alex, samOnAlex, dinner)?.state == PlanState.ACCEPTED }
        idle(alex, sam)
        assertEquals(0L, plan(alex, samOnAlex, dinner)!!.cal); assertEquals(0L, plan(sam, alexOnSam, dinner)!!.cal)
        for (b in listOf(alex, sam)) { b.r.env.clock.set(at(15) * 1000); b.cal.writable = true; b.cal.readable = true }
        for (b in listOf(alex, sam)) { backfill(b); backfill(b) }
        for ((b, p) in listOf(alex to samOnAlex, sam to alexOnSam)) {
            val e = b.cal.events.values.single()
            assertEquals("Dinner", e.title); assertEquals(fri(19), e.start); assertEquals(60L, e.minutes)
            assertTrue("the plan keeps its new event", plan(b, p, dinner)!!.cal > 0)
            assertEquals("a past plan isn't added", 0L, plan(b, p, lunch)?.cal ?: 0L)
        }
    }

    /** rem-5-b: Sam's brief reminders, as Sam's phone files them. */
    class FakeReminders : DeskReminders {
        val added = java.util.concurrent.CopyOnWriteArrayList<RemOffer>()
        override fun add(pairing: String, text: String, whenAt: Long): String? = add(pairing, text, whenAt, null)
        override fun add(pairing: String, text: String, whenAt: Long, day: java.time.LocalDate?): String? { added += RemOffer(text, whenAt, day); return "r${added.size}" }
        override fun remove(token: String) = true
    }

    /**
     * rem-5-b: the request types Sam's Robot on 1.4.3 lists in every hello and caps: LinkCaps.SUPPORTED as at d4d809364
     * (LinkTypes.kt: RequestType.entries less sp.request, sp.reply and sp.settle), copied by wire name.
     */
    private val supported143: Set<RequestType> = listOf(
        "caps", "net.hint", "mode.raise", "mode.lower", "unpair", "ack", "fb.ask", "fb.reply", "ev.propose",
        "ev.accept", "ev.decline", "ev.change", "ev.cancel", "file.offer", "file.accept", "file.key", "file.decline",
        "file.done", "file.ask", "grp.status", "fold.join", "fold.op", "fold.leave", "card.offer", "eta.tell",
        "rem.offer", "q.ask", "q.reply", "ls.offer", "ls.op", "ls.leave",
    ).map { RequestType.of(it)!! }.toSet()

    private val envelope143 = setOf("v", "id", "at", "ttl", "lang", "type", "body")

    /** rem-5-b: why 1.4.3's ObjS (d4d809364, LinkSchema.kt:110-120) rejects a reminder's plaintext: null when it reads it. */
    private fun keys143(plain: ByteArray): String? {
        val m = StrictJson.parse(String(plain, Charsets.UTF_8).trimEnd(' '))?.value as? Map<*, *> ?: return "not JSON"
        if (m.keys != envelope143) return "envelope keys ${m.keys}"
        val body = (m["body"] as? Map<*, *>)?.keys ?: emptySet<Any?>()
        return if (setOf("text", "when").containsAll(body)) null else "body keys $body"
    }

    /**
     * rem-5-b: Sam's Robot on 1.4.3 reads a request as 1.4.3 does: a type it doesn't list ([supported143]) never lands (it
     * ignores a type it doesn't know), and a reminder must be the envelope's seven keys and a body of "text" and "when" only
     * (ObjS at d4d809364, in LinkRequests.decodeOrThrow), else it's dropped as LinkNode.onRequest drops it (no ack).
     */
    private fun as143(plain: ByteArray, cap: Int): RequestRead? {
        // Picked by what today's reader makes of it, never by the wire's "type" name: the first form compared that name with
        // RequestType.code, never matched, and let "day" through.
        val read = StandInParser.decode(plain, cap)
        val body = (read as? RequestRead.Ok)?.request?.body ?: return read
        if (body.type !in supported143) return RequestRead.Bad(LinkProblem.BAD_FIELD)
        val b = body as? RemOffer ?: return read
        if (b.day != null) return RequestRead.Bad(LinkProblem.BAD_FIELD)
        if (keys143(plain) != null) return RequestRead.Bad(LinkProblem.BAD_KEYS)
        return read
    }

    /**
     * rem-5-b break 1, the main session's call (27 Nov 2026): the sender picks the form per peer before encoding, from the
     * types that peer last listed (LinkCaps.fromBitmap of its caps; none when they never came):
     * LinkAsk.reminder(words, now, lang, peer). Looked up by name so this class compiles on 997cbe314, which has only the
     * three-argument reminder: there every peer gets the one form, "day" and all.
     */
    private fun pick(words: String, now: ZonedDateTime, lang: Lang, peer: Set<RequestType>): LinkBody {
        val perPeer = LinkAsk::class.java.methods.firstOrNull {
            it.name == "reminder" && it.parameterCount == 4 && it.parameterTypes[3].isAssignableFrom(Set::class.java)
        }
        val r = perPeer?.invoke(LinkAsk, words, now, lang, peer) ?: LinkAsk.reminder(words, now, lang)
        return (r as Read.Ok<*>).value as LinkBody
    }

    /**
     * rem-5-b: [said] to your Robot in Halifax, as the panel sends it: LinkRouter, the form [pick]ed from the peer's caps as
     * your Robot holds them, LinkRequest, the bytes queued. [caps], when given, is set there first: the peer's last hello.
     */
    private fun remind(from: Bot, pairing: String, said: String, caps: Set<RequestType>? = null): LinkBody {
        val node = from.r.n()
        if (caps != null) node.onLinkThread { from.r.state.pairings[pairing]!!.caps = LinkCaps.bitmap(caps) }.get(10, TimeUnit.SECONDS)
        var peer = emptySet<RequestType>()
        node.onLinkThread { peer = LinkCaps.fromBitmap(from.r.state.pairings[pairing]!!.caps) }.get(10, TimeUnit.SECONDS)
        val now = java.time.Instant.ofEpochMilli(from.r.env.now()).atZone(ZoneId.of("America/Halifax"))
        val ask = LinkRouter.route(said, now) { it.equals("Sam", ignoreCase = true) } as LinkCommand.Ask
        val offer = pick(ask.details, now, ask.lang, peer)
        val r = LinkRequest.of(offer, from.r.env.now() / 1000, if (ask.lang == Lang.FR) "fr" else "en", LinkRequests.DEFAULT_TTL)
        assertNull(said, node.queue(pairing, offer.type.code, r.id, r.at, r.ttl, LinkRequests.encode(r)!!).get(10, TimeUnit.SECONDS))
        return offer
    }

    private fun friday(b: Bot) = java.time.Instant.ofEpochMilli(b.r.env.now()).atZone(ZoneId.of("America/Halifax")).toLocalDate()
        .with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.FRIDAY))

    /**
     * rem-5-b break 1: "remind Sam on Friday to bring the tent" reaches Sam's Robot on 1.4.3, in your zone and west of it, EN
     * and FR, as it did before rem-5. Sam's Robot lists 1.4.3's types ([supported143], as your Robot holds its caps), files
     * rem.offer only and reads as [as143]; your Robot sends through [remind]. On 997cbe314 every peer gets rem.offer with
     * "day" (LinkBodies.kt:720, LinkAsk.kt:212), 1.4.3's ObjS rejects the key and LinkNode.kt:760 drops the request with no
     * ack: no card ever comes.
     */
    @Test fun aDayReminderReachesARobotOn143() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val got = FakeReminders()
        val sam = robot("Sam", push) { st -> object : DeskHandler by RemindersHandler(st, got) { override val types = setOf(RequestType.REM_OFFER) } }
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.REMINDERS, LinkLevel.ASK)
        sam.r.reads = ::as143
        val old = java.util.TimeZone.getDefault()
        var n = 0
        try {
            for (zone in listOf("America/Halifax", "America/Vancouver")) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zone))
                for (said in listOf("remind Sam on Friday to bring the tent", "rappelle à Sam vendredi d'apporter la tente")) {
                    remind(matt, samOnMatt, said, supported143); n++
                    until("Sam's Robot on 1.4.3 in $zone has \"$said\"") { sam.r.box.count() + got.added.size == n }
                }
            }
        } finally { java.util.TimeZone.setDefault(old) }
    }

    /**
     * rem-5-b guard: a fixed Sam lists this build's caps (its own hello, as your Robot holds it), so the day travels as a
     * request type this build lists and 1.4.3 doesn't, and Sam's Robot reads a RemOffer for Friday, in your zone and west of
     * it, EN and FR (m23-1, m31-3 stay closed). On 997cbe314 the day rides rem.offer, a type 1.4.3 lists: the first assert.
     */
    @Test fun twoFixedRobotsStillSendTheDay() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val got = FakeReminders()
        val sam = robot("Sam", push) { st -> RemindersHandler(st, got) }
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.REMINDERS, LinkLevel.ASK)
        val seen = java.util.concurrent.CopyOnWriteArrayList<RemOffer>()
        sam.r.reads = { p, c -> StandInParser.decode(p, c).also { (it as? RequestRead.Ok)?.request?.body?.let { b -> if (b is RemOffer) seen += b } } }
        val old = java.util.TimeZone.getDefault()
        try {
            for (zone in listOf("America/Halifax", "America/Vancouver")) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zone))
                for (said in listOf("remind Sam on Friday to bring the tent", "rappelle à Sam vendredi d'apporter la tente")) {
                    val offer = remind(matt, samOnMatt, said) as RemOffer
                    assertFalse("$said in $zone: the day goes as a type 1.4.3 doesn't list, not ${offer.type}", offer.type in supported143)
                    assertTrue("$said in $zone: ${offer.type} is in this build's caps", offer.type in LinkCaps.SUPPORTED)
                    until("Sam's Robot in $zone reads \"$said\" for Friday") { seen.any { it.text == offer.text && it.day == friday(matt) } }
                }
            }
        } finally { java.util.TimeZone.setDefault(old) }
    }

    /**
     * rem-5-b guard: to a peer whose caps never came (none held for it) the sender picks the old form, rem.offer with
     * d4d809364's body key for key ("text" and "when", no "day"), EN and FR. On 997cbe314 the one form carries "day".
     */
    @Test fun aPeerWhoseCapsNeverCameGetsTheOldForm() {
        val now = ZonedDateTime.of(2026, 11, 25, 10, 0, 0, 0, ZoneId.of("America/Halifax"))
        for (said in listOf("remind Sam on Friday to bring the tent", "rappelle à Sam vendredi d'apporter la tente")) {
            val ask = LinkRouter.route(said, now) { it.equals("Sam", ignoreCase = true) } as LinkCommand.Ask
            val offer = pick(ask.details, now, ask.lang, emptySet())
            assertEquals(said, RequestType.REM_OFFER, offer.type)
            assertNull(said, (offer as RemOffer).day)
            val r = LinkRequest.of(offer, now.toEpochSecond(), if (ask.lang == Lang.FR) "fr" else "en", LinkRequests.DEFAULT_TTL)
            assertNull(said, keys143(LinkRequests.encode(r)!!))
        }
    }

    /**
     * rem-5-b break 3: Sam's level for plans is Off, so their Robot declines your proposal by its ack; group plans hear of it as
     * of a card's No (the handler's onChange). On cf5741d4b acked() marks the plan declined and calls no onChange
     * (CalendarHandlers.kt:256-264).
     */
    @Test fun aNoByLevelTellsGroupPlansAsACardsNoDoes() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.OFF)
        val changed = java.util.concurrent.CopyOnWriteArrayList<PlanState>()
        eventHandlers.getValue("Matt").onChange = { p, _ -> changed += p.state }
        val a = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(19), at(20)), 90)) }!!
        until("Matt's plan declined") { plan(matt, samOnMatt, a)?.state == PlanState.DECLINED }
        until("onChange for the No by level") { PlanState.DECLINED in changed }
    }

    /** rem-5-b: what [h] holds in memory goes, as on a restart (each collection it holds emptied); its state store stays. */
    private fun restart(h: Any) {
        for (f in h.javaClass.declaredFields) {
            if (!java.util.Collection::class.java.isAssignableFrom(f.type) && !java.util.Map::class.java.isAssignableFrom(f.type)) continue
            f.isAccessible = true
            (f.get(h) as? MutableCollection<*>)?.clear(); (f.get(h) as? MutableMap<*, *>)?.clear()
        }
    }

    /**
     * rem-5-b break 3: Sam's DECLINED ack lands, your Robot restarts, then Sam's ev.decline comes: it's still Sam's answer, a
     * line and a notice (m31-2). On cf5741d4b the note that the ack came first is only in memory (CalendarHandlers.kt:200), so
     * after the restart ev.decline is old news (:223) and the No is silent again.
     */
    @Test fun aCardsNoAfterARestartStillTellsYou() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        val a = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(19), at(20)), 90)) }!!
        until("a card") { sam.r.box.count() == 1 }
        val h = eventHandlers.getValue("Matt")
        val sentId = plan(matt, samOnMatt, a)!!.sent!!
        matt.r.n().onLinkThread { h.acked(samOnMatt, sentId, RequestType.EV_PROPOSE, AckState.DECLINED) }.get(10, TimeUnit.SECONDS)
        assertEquals(PlanState.DECLINED, plan(matt, samOnMatt, a)?.state)
        restart(h)
        assertTrue(on(sam) { it.answer(it.view()!!.cards.single().id, DeskChoice.DECLINE) })
        until("Matt has Sam's No as an answer") { replies(matt).any { it.request?.body is EvDecline } }
        until("Matt is told Sam answered") { on(matt) { it.notices() }.notices.any { it.kind == DeskNoticeKind.REPLIED && it.pairing == samOnMatt } }
    }

    @Test fun aCardsNoTellsYouAsAYesDoes() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        val changed = java.util.concurrent.CopyOnWriteArrayList<PlanState>()
        eventHandlers.getValue("Matt").onChange = { p, _ -> changed += p.state }
        val a = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(19), at(20)), 90)) }!!
        until("a card") { sam.r.box.count() == 1 }
        assertTrue(on(sam) { it.answer(it.view()!!.cards.single().id, DeskChoice.DECLINE) })
        until("Matt's plan declined") { plan(matt, samOnMatt, a)?.state == PlanState.DECLINED }
        until("Matt has Sam's No as an answer") { replies(matt).any { it.request?.body is EvDecline } }
        assertEquals(DeskState.REPLIED, replies(matt).single { it.request?.body is EvDecline }.entry.state)
        until("Matt is told Sam answered") { on(matt) { it.notices() }.notices.any { it.kind == DeskNoticeKind.REPLIED && it.pairing == samOnMatt } }
        until("onChange for the No") { PlanState.DECLINED in changed }
        assertTrue(sam.cal.events.isEmpty() && matt.cal.events.isEmpty())
        // A follow-up: the next plan's Yes still tells Matt, and Sam's No stays one answer.
        val b = on(matt) { it.propose(samOnMatt, EventFields("Coffee", listOf(at(15)), 30)) }!!
        until("a second card") { sam.r.box.count() == 1 }
        assertTrue(on(sam) { it.answer(it.view()!!.cards.single().id, DeskChoice.YES) })
        until("Matt's coffee accepted") { plan(matt, samOnMatt, b)?.state == PlanState.ACCEPTED }
        until("two answers") { replies(matt).size == 2 }
        assertEquals(1, replies(matt).count { it.request?.body is EvDecline })
    }

    @Test fun aCancelOnOneSideTakesItOffTheOtherAndAWaitingCardGoes() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        val a = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(19)), 90)) }!!
        until("a card") { sam.r.box.count() == 1 }
        assertTrue(on(sam) { it.answer(it.view()!!.cards.single().id, DeskChoice.YES) })
        until("accepted") { plan(matt, samOnMatt, a)?.state == PlanState.ACCEPTED }
        until("in Matt's calendar") { matt.cal.events.size == 1 }
        // Matt cancels: off both calendars, and Sam keeps a line saying so.
        assertTrue(on(matt) { it.cancelPlan(samOnMatt, a) })
        assertTrue(matt.cal.events.isEmpty())
        until("off Sam's calendar") { sam.cal.events.isEmpty() }
        assertEquals(PlanState.CANCELLED, plan(sam, mattOnSam, a)!!.state)
        assertTrue(replies(sam).any { it.request?.body is EvCancel })
        // A plan cancelled while its card waits: the card goes (nothing left to answer).
        val b = on(matt) { it.propose(samOnMatt, EventFields("Movie", listOf(at(21)), 120)) }!!
        until("a card") { sam.r.box.count() == 1 }
        assertTrue(on(matt) { it.cancelPlan(samOnMatt, b) })
        until("Sam knows it's cancelled") { plan(sam, mattOnSam, b)?.state == PlanState.CANCELLED }
        val v = on(sam) { it.view()!! }
        assertTrue(v.cards.isEmpty())
        assertEquals(0, sam.r.box.count())
        assertTrue(sam.cal.events.isEmpty())
    }

    @Test fun aYesNeverTakesATimeThatHasPassed() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        send(matt, samOnMatt, EvPropose("a".repeat(32), 1, EventFields("Lunch", listOf(at(9, days = 0), at(23, days = 0)), 30)))
        until("a card") { sam.r.box.count() == 1 }
        val card = on(sam) { it.view()!!.cards.single() }
        assertFalse("the time that has passed, picked", on(sam) { it.answer(card.id, DeskChoice.FIRST) })
        assertTrue(sam.cal.events.isEmpty())
        assertTrue(on(sam) { it.answer(card.id, DeskChoice.YES) })
        assertEquals("the one still to come", at(23, days = 0), sam.cal.events.values.single().start)
    }

    @Test fun aPlanWhoseTimesHaveAllPassedGoesAsExpired() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        val r = send(matt, samOnMatt, EvPropose("b".repeat(32), 1, EventFields("Breakfast", listOf(at(9, days = 0), at(10, days = 0)), 30)))
        until("listed as expired") { on(sam) { it.view()!!.lines.any { l -> l.entry.id == r.id && l.entry.state == DeskState.EXPIRED } } }
        assertTrue(on(sam) { it.view()!!.cards.isEmpty() })
        assertTrue(sam.cal.events.isEmpty())
    }

    @Test fun freeBusyOnItsOwnLooksBackAnHourAtMost() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.FREE_BUSY, LinkLevel.AUTO)
        val near = send(matt, samOnMatt, FbAsk(at(21, days = 0), at(23, days = 0))) // 33 minutes ago: a clock that's off, or a slow road.
        until("answered on its own") { on(matt) { it.view()!!.lines.any { l -> l.entry.way == DeskWay.REPLY && (l.request?.body as? FbReply)?.re == near.id } } }
        assertTrue(on(sam) { it.view()!!.cards.isEmpty() })
        val past = send(matt, samOnMatt, FbAsk(at(9, days = -30), at(9, days = -29)))
        until("a card for the look back") { on(sam) { it.view()!!.cards.any { c -> c.request.id == past.id } } }
        assertEquals("only the first was answered", 1, on(matt) { it.view()!!.lines.count { l -> l.entry.way == DeskWay.REPLY } })
    }

    @Test fun theirChangeIsAlwaysACardEvenOnItsOwn() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.AUTO)
        val a = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(18)), 60)) }!!
        until("accepted on its own") { plan(matt, samOnMatt, a)?.state == PlanState.ACCEPTED }
        send(matt, samOnMatt, EvChange(a, 3, EventFields("Bank visit", listOf(at(19)), 60)))
        until("a change card") { on(sam) { it.view()!!.cards.size == 1 } }
        assertEquals("not moved", at(18), sam.cal.events.values.single().start)
        assertEquals("not retitled", "Dinner", sam.cal.events.values.single().title)
        assertTrue(on(sam) { it.answer(it.view()!!.cards.single().id, DeskChoice.YES) })
        assertEquals(at(19), sam.cal.events.values.single().start)
    }

    @Test fun timesFarApartAskTheCalendarOnlyAboutThemselves() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        sam.cal.busy += Span(at(12), at(13))
        send(matt, samOnMatt, EvPropose("c".repeat(32), 1, EventFields("Lunch", listOf(at(12), at(12, days = 20_000)), 30)))
        until("a card") { sam.r.box.count() == 1 }
        sam.cal.asked.clear()
        assertTrue(on(sam) { it.answer(it.view()!!.cards.single().id, DeskChoice.YES) })
        assertEquals("the first time is busy", at(12, days = 20_000), sam.cal.events.values.single().start)
        assertEquals(listOf(Span(at(12), at(12, 30)), Span(at(12, days = 20_000), at(12, 30, days = 20_000))), sam.cal.asked.toList())
    }

    @Test fun theirChangeMovesThePlanYouHaveAndAnOlderOneIsIgnored() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        val a = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(19)), 60)) }!!
        until("a card") { sam.r.box.count() == 1 }
        assertTrue(on(sam) { it.answer(it.view()!!.cards.single().id, DeskChoice.YES) })
        until("accepted") { plan(matt, samOnMatt, a)?.state == PlanState.ACCEPTED }
        send(matt, samOnMatt, EvChange(a, 3, EventFields("Dinner", listOf(at(20)), 60)))
        until("a change card") { sam.r.box.count() == 1 }
        val card = on(sam) { it.view()!!.cards.single() }
        assertEquals(DeskYes.MOVE_EVENT, card.yes)
        assertTrue(on(sam) { it.answer(card.id, DeskChoice.YES) })
        assertEquals(at(20), sam.cal.events.values.single().start)
        assertEquals(3L, plan(sam, mattOnSam, a)!!.rev)
        // An older change arriving late (rev 2) is stale: its card goes.
        send(matt, samOnMatt, EvChange(a, 2, EventFields("Dinner", listOf(at(18)), 60)))
        idle(matt, sam)
        assertTrue(on(sam) { it.view()!!.cards.isEmpty() })
        assertEquals(at(20), sam.cal.events.values.single().start)
    }

    /** L16, finding 11: a change that retitles a plan retitles your calendar too, so the two never disagree. */
    @Test fun aChangedTitleOrPlaceReachesYourCalendar() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.ASK)
        val a = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(19)), 60)) }!!
        until("a card") { sam.r.box.count() == 1 }
        assertTrue(on(sam) { it.answer(it.view()!!.cards.single().id, DeskChoice.YES) })
        until("accepted") { plan(matt, samOnMatt, a)?.state == PlanState.ACCEPTED }
        send(matt, samOnMatt, EvChange(a, 3, EventFields("Bank visit", listOf(at(20)), 60, "Main St")))
        until("a change card") { sam.r.box.count() == 1 }
        assertTrue(on(sam) { it.answer(it.view()!!.cards.single().id, DeskChoice.YES) })
        val e = sam.cal.events.values.single()
        assertEquals("Bank visit", e.title)
        assertEquals("Main St", e.place)
        assertEquals(at(20), e.start)
        assertEquals("Bank visit", plan(sam, mattOnSam, a)!!.event.title)
    }

    @Test fun anotherRobotNeverReachesAPlanYouHaveWithSomeoneElse() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push); val mom = robot("Mom", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        val (momOnMatt, mattOnMom) = pair(matt, mom)
        idle(matt, sam, mom)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.AUTO)
        val a = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(19)), 60)) }!!
        until("accepted") { plan(matt, samOnMatt, a)?.state == PlanState.ACCEPTED }
        until("in Matt's calendar") { matt.cal.events.size == 1 }
        // Mom's Robot names the same plan id: Matt's plan with Sam, and his calendar, stay as they are.
        send(mom, mattOnMom, EvCancel(a, 9))
        idle(matt, sam, mom)
        assertEquals(PlanState.ACCEPTED, plan(matt, samOnMatt, a)!!.state)
        assertEquals(1, matt.cal.events.size)
        assertNull(plan(matt, momOnMatt, a)?.takeIf { it.state != PlanState.CANCELLED })
    }

    @Test fun plansSurviveAReadOfTheStateAndKeepTheirCalendarEvent() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.EVENTS, LinkLevel.AUTO)
        val a = on(matt) { it.propose(samOnMatt, EventFields("Dinner", listOf(at(19)), 60)) }!!
        until("accepted") { plan(sam, mattOnSam, a)?.state == PlanState.ACCEPTED }
        // The records as :link reads them at its next start.
        val again = LinkStateStore(sam.r.records).also { it.load() }
        val p = again.plans.values.single()
        assertEquals(a, p.id); assertEquals(mattOnSam, p.pairing); assertEquals(sam.cal.events.keys.single(), p.cal); assertTrue(p.aloneAt > 0)
    }

    // rem-5-c A ---------------------------------------------------------------------------------------------------------------

    /**
     * rem-5-c: the field this build keeps on a pairing's record for the caps bitmap it last sent that pairing (0, or null, for
     * none: a record 1.4.3 wrote has no such note). The tester's seam for this round (fix-cr-14-rem-5-c Job 1), set by
     * reflection so the class compiles on 8f8ba7e64, where the field isn't there and nothing reads it.
     */
    private val sentField = "sentCaps"

    /** rem-5-c: [b]'s record for [pairing] as a pairing made on 1.4.3 leaves it: the peer's caps as 1.4.3 listed them, nothing sent. */
    private fun madeOn143(b: Bot, pairing: String) {
        b.r.n().onLinkThread {
            val p = b.r.state.pairings[pairing]!!
            p.caps = LinkCaps.bitmap(supported143)
            p.javaClass.declaredFields.firstOrNull { it.name == sentField }?.let { f ->
                f.isAccessible = true
                when (f.type) { java.lang.Long.TYPE -> f.setLong(p, 0L); java.lang.Integer.TYPE -> f.setInt(p, 0); else -> f.set(p, null) }
            }
            b.r.state.put(p)
        }.get(10, TimeUnit.SECONDS)
    }

    /**
     * rem-5-c: [b]'s Robot starts again on the same phone, as after an update: its node closed, a new one over the same key,
     * records and state, made as TestRobot's init makes it. Unlike a new TestRobot (round b: a new SoftLinkKey), its sessions open.
     */
    private fun startAgain(b: Bot, push: FakePushServer) {
        val r = b.r
        r.node!!.close()
        r.node = LinkNode(r.stores, r.state, r.env, r.decoder, r.desk ?: r.sink, r.direct, r.tor, r.push, push.poster, r.log, { r.name })
        r.desk?.attach(r.n().deskOut)
        r.n().start(); r.n().wake()
    }

    private fun heldFor(b: Bot, pairing: String): Set<RequestType> {
        var s = emptySet<RequestType>()
        b.r.n().onLinkThread { s = LinkCaps.fromBitmap(b.r.state.pairings[pairing]!!.caps) }.get(10, TimeUnit.SECONDS)
        return s
    }

    /**
     * rem-5-c A: you and Sam paired before either of you updated (each record as [madeOn143] leaves it), then both Robots start
     * on this build, no new pairing: each tells the other what it now lists, so "remind Sam on Friday to bring the tent" goes as
     * rem.day and Sam's Robot reads it for Friday, in your zone and west of it, EN and FR (the card for a body with its day shows
     * only the day: LinkRestTest.aCardForADayShowsThatDayAndNoTime). On 8f8ba7e64 caps go only at pairing and moves
     * (LinkNode.kt:1351, 1408): your Robot keeps Sam's 1.4.3 caps, the first until fails, and Friday would go as rem.offer and
     * be filed on Thursday for Sam.
     */
    @Test fun aPairingMadeOn143LearnsTheDayOnceBothUpdate() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val got = FakeReminders()
        val sam = robot("Sam", push) { st -> RemindersHandler(st, got) }
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.REMINDERS, LinkLevel.ASK)
        madeOn143(matt, samOnMatt); madeOn143(sam, mattOnSam)
        startAgain(matt, push); startAgain(sam, push)
        idle(matt, sam)
        until("your Robot learns, with no new pairing, that Sam's lists rem.day") { RequestType.REM_DAY in heldFor(matt, samOnMatt) }
        until("Sam's Robot learns the same of yours") { RequestType.REM_DAY in heldFor(sam, mattOnSam) }
        val seen = java.util.concurrent.CopyOnWriteArrayList<RemOffer>()
        sam.r.reads = { p, c -> StandInParser.decode(p, c).also { (it as? RequestRead.Ok)?.request?.body?.let { b -> if (b is RemOffer) seen += b } } }
        val old = java.util.TimeZone.getDefault()
        try {
            for (zone in listOf("America/Halifax", "America/Vancouver")) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zone))
                for (said in listOf("remind Sam on Friday to bring the tent", "rappelle à Sam vendredi d'apporter la tente")) {
                    val offer = remind(matt, samOnMatt, said) as RemOffer
                    assertEquals("$said in $zone", RequestType.REM_DAY, offer.type)
                    assertEquals("$said in $zone", friday(matt), offer.day)
                    until("Sam's Robot in $zone reads \"$said\" for Friday") { seen.any { it.text == offer.text && it.day == friday(matt) } }
                }
            }
        } finally { java.util.TimeZone.setDefault(old) }
    }

    /**
     * rem-5-c guard: Sam's Robot stays on 1.4.3 ([as143], 1.4.3's types) while yours updates and starts again: Sam's gets your
     * caps and keeps working, your Robot still holds Sam's 1.4.3 caps, and "remind Sam on Friday" goes as rem.offer with no
     * "day" and reaches Sam's Robot, in both zones, EN and FR. On 8f8ba7e64 nothing is sent at start: the first until fails.
     * (Sam's Robot here runs this build's code reading as 1.4.3: a fix that has a Robot answer caps with its own would make it
     * list this build's types, which a real 1.4.3 never sends.)
     */
    @Test fun aRobotOn143KeepsWorkingAfterYourCaps() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val got = FakeReminders()
        val sam = robot("Sam", push) { st -> object : DeskHandler by RemindersHandler(st, got) { override val types = setOf(RequestType.REM_OFFER) } }
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        level(sam, mattOnSam, LinkCapability.REMINDERS, LinkLevel.ASK)
        madeOn143(matt, samOnMatt); madeOn143(sam, mattOnSam)
        sam.r.reads = ::as143
        startAgain(matt, push)
        idle(matt, sam)
        until("Sam's Robot on 1.4.3 gets your caps") { RequestType.REM_DAY in heldFor(sam, mattOnSam) }
        assertEquals("your Robot still holds Sam's 1.4.3 caps", supported143, heldFor(matt, samOnMatt))
        val old = java.util.TimeZone.getDefault()
        var n = 0
        try {
            for (zone in listOf("America/Halifax", "America/Vancouver")) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zone))
                for (said in listOf("remind Sam on Friday to bring the tent", "rappelle à Sam vendredi d'apporter la tente")) {
                    val offer = remind(matt, samOnMatt, said) as RemOffer; n++
                    assertEquals("$said in $zone", RequestType.REM_OFFER, offer.type)
                    assertNull("$said in $zone", offer.day)
                    until("Sam's Robot on 1.4.3 in $zone has \"$said\"") { sam.r.box.count() + got.added.size == n }
                }
            }
        } finally { java.util.TimeZone.setDefault(old) }
    }

    /**
     * rem-5-c guard: your Robot tells Sam's what it lists once after the update, and not again at its next start while the list
     * is the same (an eta.tell sent after that start lands with no caps before it). On 8f8ba7e64 none goes: the first until fails.
     */
    @Test fun capsGoOnceAndNotAgainWhileTheListStaysTheSame() {
        val push = FakePushServer()
        val matt = robot("Matt", push); val sam = robot("Sam", push)
        val (samOnMatt, mattOnSam) = pair(matt, sam)
        idle(matt, sam)
        madeOn143(matt, samOnMatt); madeOn143(sam, mattOnSam)
        val caps = java.util.Collections.synchronizedSet(HashSet<String>()); val etas = java.util.Collections.synchronizedSet(HashSet<String>())
        sam.r.reads = { p, c -> StandInParser.decode(p, c).also { (it as? RequestRead.Ok)?.request?.let { q ->
            if (q.body.type == RequestType.of("caps")) caps += q.id
            if (q.body is app.heyrobot.core.link.requests.EtaTell) etas += q.id
        } } }
        startAgain(matt, push)
        idle(matt, sam)
        until("Sam's Robot gets your caps after the update") { caps.size == 1 }
        startAgain(matt, push)
        idle(matt, sam)
        send(matt, samOnMatt, app.heyrobot.core.link.requests.EtaTell(5, "the cottage"))
        until("Sam's Robot gets the eta.tell") { etas.size == 1 }
        idle(matt, sam)
        assertEquals("caps sent to Sam's Robot, the list unchanged since", 1, caps.size)
        assertTrue(mattOnSam.isNotEmpty())
    }
}
