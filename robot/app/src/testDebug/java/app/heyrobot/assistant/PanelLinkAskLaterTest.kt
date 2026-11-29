// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Context
import app.heyrobot.core.Person
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.link.LinkAskKind
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPeople
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import app.heyrobot.sys.LinkSettingsStore
import app.heyrobot.core.Action
import app.heyrobot.core.Prepared
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 2.0-later rows for polish-r2r-3 (polish-r2r-findings.md), through the panel's route and ask_robot's card as the must rows go.
 * P-3.1: Grandma's new phone paired again and tied to Mom; the old pairing never ended. Base: every ask is "More than one
 * person is called Mom". P-3.3: a refresh empties the copy before it reads, so an ask in that window (or after a failed read)
 * acts as if nobody were paired. P-3.5: "Sam" only nearly matches Samuel; Robot says no paired Robot has that name.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class PanelLinkAskLaterTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private val mom = Person("p-mom", "Mom", aliases = listOf("maman"))
    private val sam = Person("p-sam", "Sam")

    private fun pairing(claimed: String, person: String?, created: Long = 1_789_999_200L) = PairingView(LinkIds.newId(), PairingPhase.ACTIVE,
        LinkMode.PRIVATE, created, claimed, person, Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)

    private fun known(views: List<PairingView>, people: List<Person>, at: Long = System.currentTimeMillis()): PanelLinkAsk.Known {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        return PanelLinkAsk.Known(at, views, people).also { PanelLinkAsk.known = it }
    }

    private fun card(c: LinkCommand.Ask, lang: Lang) = PanelLinkAsk.prepare(ctx, Action.AskRobot(c.who, c.kind.wire, c.details), lang, 60)

    private fun askOf(q: String, c: LinkCommand?, who: String): LinkCommand.Ask {
        assertTrue("$q: a free/busy ask of $who's Robot, got $c", c is LinkCommand.Ask && c.kind == LinkAskKind.FREE_BUSY)
        return c as LinkCommand.Ask
    }

    /** What Robot says to [q] when no card goes up: the panel's not-paired reply, or the card's refusal; null: the model guesses. */
    private fun reply(q: String, lang: Lang): Phrase? = when (val c = PanelLinkAsk.route(ctx, q)) {
        is LinkCommand.NotPaired -> PanelLinkAsk.notPaired(ctx, c)
        is LinkCommand.Ask -> (card(c, lang) as? Prepared.Refused)?.text
        else -> null
    }

    @Before fun clean() { PanelLinkAsk.forget() }

    @After fun off() { LinkSettingsStore.update(ctx) { it.copy(on = false) }; PanelLinkAsk.forget() }

    /** P-3.1: two Robots tied to Mom: the ask goes to the newest pairing. Base: whichOne ("More than one person is called Mom"). */
    @Test fun twoRobotsForMomAskTheNewest() {
        val old = pairing("Mom", mom.id, 1_789_999_200L)
        val new = pairing("Mom", mom.id, 1_794_999_200L)
        val k = known(listOf(old, new), listOf(mom))
        for ((q, lang) in listOf("ask Mom's Robot if she's free Sunday" to Lang.EN, "demande au Robot de maman si elle est libre dimanche" to Lang.FR,
            "is mom free sunday" to Lang.EN, "Ask moms robot if shes free sunday" to Lang.EN)) {
            val c = askOf(q, PanelLinkAsk.route(ctx, q), "Mom")
            assertEquals("$q: one Robot, the newest", listOf(new.id), LinkPeople.find(c.who, k.views, k.people).map { it.pairing.id })
            assertFalse("$q: the card goes up, never 'say their full name'", card(c, lang) is Prepared.Refused)
        }
    }

    /** Neighbour (P-3.4's must case, passes on the base): two different people called Sam still get "which one". */
    @Test fun twoDifferentSamsStillAskWhichOne() {
        known(listOf(pairing("Sam", "p-roy"), pairing("Sam", "p-lee")), listOf(Person("p-roy", "Sam Roy"), Person("p-lee", "Sam Lee")))
        val c = LinkCommand.Ask("Sam", LinkAskKind.FREE_BUSY, "", Lang.EN)
        assertTrue(card(c, Lang.EN) is Prepared.Refused)
    }

    /** P-3.3: the panel opened after a minute: the copy is old and the read runs. The ask still gets its card. Base: known = null. */
    @Test fun anOldCopyStillGivesTheCardWhileTheReadRuns() {
        known(listOf(pairing("Sam", sam.id)), listOf(sam), at = System.currentTimeMillis() - 120_000)
        for (q in listOf("is Sam free Friday at 7", "est-ce que Sam est libre vendredi à 19 h ?")) {
            askOf(q, PanelLinkAsk.route(ctx, q), "Sam")
            val until = System.currentTimeMillis() + 2_000
            while (System.currentTimeMillis() < until) { assertNotNull("$q: the copy is never emptied before the read", PanelLinkAsk.known); Thread.sleep(20) }
            assertEquals(q, "Sam", askOf(q, PanelLinkAsk.route(ctx, q), "Sam").who)
        }
    }

    /** Guard (passes on the base): with a fresh copy the same words get the card, so the row above fails only on the refresh. */
    @Test fun aFreshCopyGivesTheCard() {
        known(listOf(pairing("Sam", sam.id)), listOf(sam))
        for (q in listOf("is Sam free Friday at 7", "est-ce que Sam est libre vendredi à 19 h ?")) askOf(q, PanelLinkAsk.route(ctx, q), "Sam")
    }

    /** P-3.5 rc4 (passes on the base: exact names): "is Sam free" with only Samantha paired puts no card up for Samantha. */
    @Test fun samIsNeverSamantha() {
        known(listOf(pairing("Samantha", "p-sa")), listOf(Person("p-sa", "Samantha")))
        for ((q, lang) in listOf("is Sam free Friday at 7" to Lang.EN, "est-ce que Sam est libre vendredi à 19 h ?" to Lang.FR)) {
            val c = PanelLinkAsk.route(ctx, q)
            if (c is LinkCommand.Ask) assertTrue("$q: no card for Samantha", card(c, lang) is Prepared.Refused)
        }
    }

    /** P-3.5's rest: "ask Sam's robot …" with only Samuel paired: Robot says no paired Robot has that name. Base: not paired, or the model. */
    @Test fun aNearNameSaysNoPairedRobotHasIt() {
        known(listOf(pairing("Samuel", "p-su")), listOf(Person("p-su", "Samuel")))
        assertEquals(LinkStrings.noSuchName().en(), reply("ask Sam's robot if he's free Friday", Lang.EN)?.en())
        assertEquals(LinkStrings.noSuchName().render(fr), reply("demande au robot de Sam s'il est libre vendredi", Lang.FR)?.render(fr))
    }
}
