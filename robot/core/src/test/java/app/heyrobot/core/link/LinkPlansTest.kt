// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.link.requests.EventFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * robot-to-robot-plan.md §3.4, D18 (job L7): a plan's record as :link keeps it (strict, capped, round trip), keyed by pairing
 * and plan id so one Robot's request never reaches another pairing's plan, and the plans' rules (3 a day on their own, kept 30
 * days, the plans ahead, an older change ignored).
 */
class LinkPlansTest {
    private val sam = LinkIds.newId()
    private val mom = LinkIds.newId()
    private val t = 1_790_000_000L - 1_790_000_000L % 60

    private fun plan(pairing: String = sam, id: String = LinkIds.newId(), mine: Boolean = true, state: PlanState = PlanState.PROPOSED,
        times: List<Long> = listOf(t + 86_400, t + 90_000), at: Long = t, aloneAt: Long = 0) =
        LinkPlan(id, pairing, mine, state, 1, LinkIds.newId(), EventFields("Dinner at Joe's", times, 90, "Joe's", "Bring the wine\nand a corkscrew", null), at, at,
            sent = if (mine) LinkIds.newId() else null, aloneAt = aloneAt)

    /** L16: "cancel the dentist with Sam" with no such plan does nothing; only words that name no plan mean the next one. */
    @Test fun aPlanYourWordsDontNameIsNeverCancelledInstead() {
        val next = plan()
        fun titled(title: String, at: Long) = LinkPlan(LinkIds.newId(), sam, true, PlanState.PROPOSED, 1, LinkIds.newId(), EventFields(title, listOf(t + at), 90), t, t, sent = LinkIds.newId())
        val party = titled("Party", 100_000)
        val later = titled("Dentist appointment", 200_000)
        val ahead = listOf(next, party, later)
        // The next plan, when your words name none.
        for (none in listOf("", "  ", "the plan", "our plans", "my next plan", "that one", "the next one", "the plan with Sam", "Sam's plan", "notre prochain plan", "le plan avec Sam", "le rendez-vous"))
            assertEquals(none, next, PlanRules.named(ahead, none, "Sam"))
        // The one your words name, whatever the case, accents and small words.
        assertEquals(later, PlanRules.named(ahead, "the dentist", "Sam"))
        assertEquals(later, PlanRules.named(ahead, "DENTIST with Sam.", "Sam"))
        assertNull(PlanRules.named(ahead, "le dîner", "Sam"))
        assertEquals(next, PlanRules.named(ahead, "dinner at Joe's", "Sam"))
        // Named but not there: nothing, never the next one.
        assertNull(PlanRules.named(ahead, "the gym", "Sam"))
        assertNull(PlanRules.named(ahead, "the dentist on the moon", "Sam"))
        assertNull(PlanRules.named(ahead, "TV", "Sam"))
        // A word inside a title's word isn't its name ("art" in Party).
        assertNull(PlanRules.named(ahead, "art", "Sam"))
        assertNull(PlanRules.named(emptyList(), "", "Sam"))
    }

    /** m23-2: the plan "cancel ... with Sam" said at [at] picks: the router's details, then named with your clock and language. */
    private fun cancels(said: String, ahead: List<LinkPlan>, at: ZonedDateTime): LinkPlan? {
        val cmd = LinkRouter.route(said, at) { it.equals("Sam", ignoreCase = true) }
        val ask = cmd as? LinkCommand.Ask ?: throw AssertionError("not a cancel for Sam: $cmd")
        assertEquals(said, LinkAskKind.CANCEL_PLAN, ask.kind)
        return PlanRules.named(ahead, ask.details, ask.who, at, ask.lang)
    }

    /**
     * m23-2: "cancel Friday's dinner with Sam" reaches Friday's dinner, and naming the day reaches the later of two dinners. A
     * plan's title is kept without its day ("dinner", LinkAsk.kt:139-142), and on the base the day's words stay in the words
     * to match (LinkPlans.kt:213, NOT_A_NAME has no days): named finds none, and Robot says there's no such plan.
     */
    @Test fun aPlanNamedByItsDayIsTheOneOnThatDay() {
        val halifax = ZoneId.of("America/Halifax")
        val wed = ZonedDateTime.parse("2026-10-21T10:00:00-03:00[America/Halifax]")
        fun at(title: String, day: Int, h: Int, state: PlanState = PlanState.PROPOSED) = LinkPlan(LinkIds.newId(), sam, true, state, 1,
            LinkIds.newId(), EventFields(title, listOf(ZonedDateTime.of(2026, 10, day, h, 0, 0, 0, halifax).toEpochSecond()), 90), t, t, sent = LinkIds.newId())
        val lunch = at("Lunch", 22, 12); val dinner = at("Dinner", 23, 19); val dinner30 = at("Dinner", 30, 19)
        val diner = at("Dîner", 22, 12); val souper = at("Souper", 23, 19); val souper30 = at("Souper", 30, 19)
        val en = PlanRules.ahead(listOf(dinner30, dinner, lunch), sam, wed.toEpochSecond())
        val fr = PlanRules.ahead(listOf(souper30, souper, diner), sam, wed.toEpochSecond())
        fun name(p: LinkPlan?) = p?.let { "${it.event.title} on ${java.time.Instant.ofEpochSecond(it.event.times.first()).atZone(halifax).toLocalDate()}" } ?: "no plan"
        val wrong = mutableListOf<String>()
        fun expect(want: LinkPlan?, said: String, ahead: List<LinkPlan> = en) {
            runCatching { cancels(said, ahead, wed) }.fold({ if (it !== want) wrong += "$said: ${name(it)}, not ${name(want)}" }, { wrong += "$said: ${it.message}" })
        }
        // Wednesday 21 Oct: Friday is the 23rd, tomorrow the 22nd.
        expect(dinner, "cancel Friday's dinner with Sam")
        expect(dinner, "cancel dinner on Friday with Sam")
        expect(dinner, "cancel FRIDAY'S Dinner with Sam")
        expect(dinner, "cancel Friday's plan with Sam")
        expect(lunch, "cancel tomorrow's lunch with Sam")
        expect(lunch, "cancel tomorrow's plan with Sam")
        expect(dinner30, "cancel the dinner on the 30th with Sam")
        expect(dinner30, "cancel dinner on October 30 with Sam")
        expect(souper, "annule le souper de vendredi avec Sam", fr)
        expect(souper, "annule le souper vendredi avec Sam", fr)
        expect(souper30, "annule le souper du 30 octobre avec Sam", fr)
        expect(diner, "annule le dîner de demain avec Sam", fr)
        // Guards (pass on the base): a day with no such plan is nothing, never another plan instead; no day is the soonest.
        expect(null, "cancel Thursday's dinner with Sam")
        expect(null, "cancel Saturday's plan with Sam")
        expect(null, "annule le souper de jeudi avec Sam", fr)
        expect(dinner, "cancel dinner with Sam")
        // A follow-up: Friday's dinner is cancelled; saying it again is nothing, never the 30th's.
        val after = PlanRules.ahead(listOf(dinner30, at("Dinner", 23, 19, PlanState.CANCELLED), lunch), sam, wed.toEpochSecond())
        expect(null, "cancel Friday's dinner with Sam", after)
        expect(dinner30, "cancel dinner with Sam", after)
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun recordsRoundTripStrictly() {
        val p = plan().also { it.time = it.event.times[1]; it.cal = 42; it.state = PlanState.ACCEPTED }
        val b = LinkPlan.encode(p)
        val q = LinkPlan.decode(b)!!
        assertEquals(p.id, q.id); assertEquals(p.pairing, q.pairing); assertEquals(p.mine, q.mine); assertEquals(p.state, q.state)
        assertEquals(p.rev, q.rev); assertEquals(p.req, q.req); assertEquals(p.event, q.event); assertEquals(p.sent, q.sent)
        assertEquals(p.time, q.time); assertEquals(42L, q.cal); assertTrue(LinkPlan.encode(q).contentEquals(b))
        // Anything left over, cut short or out of its caps is no record.
        assertNull(LinkPlan.decode(b + 0))
        assertNull(LinkPlan.decode(b.copyOf(b.size - 1)))
        val badTime = b.copyOf().also { it[4 + 16 + 16 + 1 + 1 + 8 + 16 + 16 + 8 + 8 + 7] = 1 }
        assertNull(LinkPlan.decode(badTime))
        // A list for :voice.
        val all = LinkPlan.encodeAll(listOf(p, plan(mom, mine = false)))
        assertEquals(2, LinkPlan.decodeAll(all)!!.size)
        assertNull(LinkPlan.decodeAll(all + 0))
    }

    @Test fun aPlanIsReachedOnlyThroughItsOwnPairing() {
        val id = LinkIds.newId()
        val withSam = plan(sam, id)
        assertNotEquals(LinkPlan.key(sam, id), LinkPlan.key(mom, id))
        val plans = mapOf(LinkPlan.key(sam, id) to withSam)
        assertEquals(withSam, PlanRules.of(plans, sam, id))
        assertNull(PlanRules.of(plans, mom, id))
        assertNull(PlanRules.of(plans, sam, LinkIds.newId()))
        assertNull(PlanRules.of(plans, "not an id", id))
    }

    @Test fun threeADayOnTheirOwnFromOnePerson() {
        val now = t + 10_000
        val plans = listOf(plan(mine = false, aloneAt = now - 100), plan(mine = false, aloneAt = now - 86_399), plan(mine = false, aloneAt = now - 86_400),
            plan(mom, mine = false, aloneAt = now - 10), plan(mine = true), plan(mine = false))
        assertEquals(2, PlanRules.aloneLastDay(plans, sam, now))
        assertEquals(1, PlanRules.aloneLastDay(plans, mom, now))
    }

    @Test fun keptThirtyDaysAfterItEndsAndTheOnesAhead() {
        val p = plan(state = PlanState.ACCEPTED).also { it.time = it.event.times[0] }
        val end = p.event.times[0] + 90 * 60
        assertFalse(PlanRules.drop(p, end + 29 * 86_400))
        assertTrue(PlanRules.drop(p, end + 30 * 86_400))
        val c = plan(state = PlanState.CANCELLED).also { it.done = t }
        assertTrue(PlanRules.drop(c, t + 30 * 86_400))
        val later = plan(times = listOf(t + 200_000))
        val sooner = plan(times = listOf(t + 100_000))
        val gone = plan(times = listOf(t + 1_000))
        val other = plan(mom)
        assertEquals(listOf(sooner, later), PlanRules.ahead(listOf(later, gone, sooner, other, c), sam, t + 50_000))
    }

    @Test fun anOlderChangeArrivingLateIsIgnored() {
        val p = plan().also { it.rev = 3 }
        assertTrue(PlanRules.wins(p, 4, LinkIds.newId()))
        assertFalse(PlanRules.wins(p, 2, LinkIds.newId()))
    }

    @Test fun aRecordSaysNothingOfThePlan() {
        assertFalse(plan().toString().contains("Dinner"))
        assertFalse(plan().toString().contains("Joe"))
    }

    @Test fun desksRepliesAreListedAndTrimmedLikeIncomingOnes() {
        val now = t + 1_000_000
        val e = DeskEntry(LinkIds.newId(), sam, DeskWay.REPLY, 11, DeskState.REPLIED, now, now, plain = ByteArray(512))
        assertTrue(DeskRules.listed(e, now + 6 * 86_400))
        assertFalse(DeskRules.listed(e, now + 7 * 86_400))
        assertFalse(DeskRules.trim(e, now + 6 * 86_400))
        assertTrue(DeskRules.trim(e, now + 7 * 86_400))
        assertTrue(DeskEntry.decode(DeskEntry.encode(e))!!.let { it.way == DeskWay.REPLY && it.state == DeskState.REPLIED })
        assertEquals(listOf(0, 1, 2, 3, -1), listOf(DeskChoice.YES, DeskChoice.FIRST, DeskChoice.SECOND, DeskChoice.THIRD, DeskChoice.DECLINE).map { it.option })
    }
}
