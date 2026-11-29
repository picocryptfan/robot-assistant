// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Context
import app.heyrobot.core.Action
import app.heyrobot.core.Person
import app.heyrobot.core.Prepared
import app.heyrobot.core.Read
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.link.LinkAsk
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import app.heyrobot.sys.LinkSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment


/**
 * 2.0-later, polish-r2r-6 later parts (P-6.3 to P-6.7, polish-r2r-findings.md): said in the panel with Sam paired, the everyday
 * ways of proposing a plan, sending a contact, asking if someone's free, correcting an ETA and saying thanks reach Sam's Robot
 * as the card a person would get. Through PanelLinkAsk.route, so the hint gates (HINT, PAIRED_HINT, PanelLinkAsk.kt:56-66) count:
 * "set up", "let's", « organise », "around" and « là » are in neither today, and a plan through PAIRED_HINT's "let" is dropped
 * by pairedWords (L10 kinds only, :72-76).
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class PanelLinkAskLaterRowsTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val sam = Person("p-sam", "Sam")
    private val view = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE, 1_789_999_200L, "Samuel", sam.id,
        Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)

    @Before fun samPaired() {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        PanelLinkAsk.known = PanelLinkAsk.Known(System.currentTimeMillis(), listOf(view), listOf(sam))
    }
    @After fun off() { LinkSettingsStore.update(ctx) { it.copy(on = false) }; PanelLinkAsk.forget() }

    /** What the panel made of [q], words and all (LinkCommand's own toString never shows your words). */
    private fun said(q: String): String = when (val c = PanelLinkAsk.route(ctx, q)) {
        null -> "null"
        is LinkCommand.Ask -> "Ask(${c.who}, ${c.kind}, ${c.details}, ${c.lang})"
        else -> "${c::class.simpleName}(${c.who}, ${c.lang})"
    }

    /** The card ask_robot's call shows for [q]: its kind, then the words on it. */
    private fun card(q: String, lang: Lang): String {
        val c = PanelLinkAsk.route(ctx, q) as? LinkCommand.Ask ?: return "no ask"
        val a = PanelLinkAsk.args(c)
        val p = PanelLinkAsk.prepare(ctx, Action.AskRobot(a["person"] as String, a["request"] as String, a["details"] as String), lang, 60)
        val ready = ((p as? Prepared.Ready)?.action as? Action.AskRobot)?.ready ?: return "no card: $p"
        return "${ready.kind}: ${ready.summary.render(Langs.of(lang))}"
    }

    /** Guard (passes on 2d88d4949): today's words make a plan card and an ETA card, so the rows below fail only on the words. */
    @Test fun todaysWordsAlreadyMakeAPlanCardAndAnEtaCard() {
        val plan = card("propose dinner with Sam Friday at 7", Lang.EN)
        assertTrue(plan, plan.startsWith("PLAN: ") && plan.contains("dinner"))
        val eta = card("tell Sam I'm 10 minutes away", Lang.EN)
        assertTrue(eta, eta.startsWith("ETA: ") && eta.contains("10"))
    }

    /** P-6.3. Fails on 2d88d4949: no hint word in "set up" or « organise »; "let's" reaches only pairedWords, which drops a plan. */
    @Test fun everydayPlanWordsMakeAPlanCard() {
        assertEquals("Ask(Sam, PLAN, dinner Friday at 7, EN)", said("set up dinner with Sam Friday at 7"))
        assertEquals("Ask(Sam, PLAN, dinner Friday at 7, EN)", said("let's do dinner with Sam Friday at 7"))
        assertEquals("Ask(Sam, PLAN, un souper vendredi à 19 h, FR)", said("organise un souper avec Sam vendredi à 19 h"))
        assertEquals("Ask(Sam, PLAN, un souper vendredi à 19 h, FR)", said("propose à Sam un souper vendredi à 19 h"))
        val en = card("set up dinner with Sam Friday at 7", Lang.EN)
        assertTrue(en, en.startsWith("PLAN: ") && en.contains("dinner"))
        val fr = card("organise un souper avec Sam vendredi à 19 h", Lang.FR)
        assertTrue(fr, fr.startsWith("PLAN: ") && fr.contains("souper"))
    }

    /** P-6.4. Fails on 2d88d4949: the router reads a contact card only with the recipient right after the verb. */
    @Test fun theRecipientLastSendsAContact() {
        assertEquals("Ask(Sam, CONTACT, Mom, EN)", said("send Mom's number to Sam"))
        assertEquals("Ask(Sam, CONTACT, maman, FR)", said("envoie le numéro de maman à Sam"))
    }

    /** P-6.5. Fails on 2d88d4949: no hint word in "is Sam around" or « Sam est-il là », so the router is never asked. */
    @Test fun aroundOrLaAsksIfSamIsFree() {
        assertEquals("Ask(Sam, FREE_BUSY, Friday, EN)", said("is Sam around Friday"))
        assertEquals("Ask(Sam, FREE_BUSY, vendredi, FR)", said("Sam est-il là vendredi?"))
    }

    /** P-6.6. Fails on 2d88d4949: ", no, 15" leaves no amount the router reads, so no ETA card. The card shows the last amount. */
    @Test fun aCorrectedEtaShowsTheLastAmount() {
        val en = card("tell Sam I'll be there in 10 minutes, no, 15", Lang.EN)
        assertTrue(en, en.startsWith("ETA: ") && en.contains("15"))
        val fr = card("dis à Sam que je suis à 10, non 15 minutes", Lang.FR)
        assertTrue(fr, fr.startsWith("ETA: ") && fr.contains("15"))
    }

    /** P-6.7. Fails on 2d88d4949: "thanks" and « merci » stay in what's sent (LinkRouter TAIL has neither). */
    @Test fun thanksStaysOffTheCard() {
        assertEquals("Ask(Sam, QUESTION, where the party is, EN)", said("ask Sam's Robot where the party is, thanks"))
        assertEquals("Ask(Sam, QUESTION, où est la fête, FR)", said("demande au Robot de Sam où est la fête, merci"))
        assertEquals("Ask(Sam, FREE_BUSY, Friday evening, EN)", said("is Sam free Friday evening, thanks"))
    }

    // polish-r2r-6-b (check-polish-r2r-6 M1, L3, L6): each fails on 24ae4c0db at its assertEquals.
    /** M1: a meeting or a call with Sam stays on your own calendar (the model's event); fails on 24ae4c0db: a plan card for Sam's Robot. */
    @Test fun aMeetingWithSamStaysOnYourCalendar() {
        for (q in listOf("set up a meeting with Sam Friday at 3", "book a call with Sam Friday at 3", "arrange a meeting with Sam Friday at 3",
            "organise une réunion avec Sam vendredi à 15 h", "prévois un appel avec Sam vendredi à 15 h")) assertEquals(q, "null", said(q))
    }

    /** M1's neighbours (pass on 24ae4c0db): "plan" takes any title as before, an outing still makes a card, no one paired is no ask. */
    @Test fun anOutingOrAPlanStillMakesACard() {
        val plan = card("plan dinner with Sam Friday at 7", Lang.EN)
        assertTrue(plan, plan.startsWith("PLAN: ") && plan.contains("dinner"))
        assertEquals("Ask(Sam, PLAN, lunch tomorrow at noon, EN)", said("book lunch with Sam tomorrow at noon"))
        assertEquals("Ask(Sam, PLAN, un café demain à 10 h, FR)", said("prévois un café avec Sam demain à 10 h"))
        assertEquals("null", said("add a meeting Friday at 3"))
    }

    /** L3: "no, thanks" that is the message stays in it. Fails on 24ae4c0db: the reminder reads "tell them no". */
    @Test fun noThanksThatIsTheMessageStays() {
        assertEquals("Ask(Sam, REMINDER, tell them no, thanks, EN)", said("remind Sam to tell them no, thanks"))
        assertEquals("Ask(Sam, REMINDER, leur dire non, merci, FR)", said("rappelle à Sam de leur dire non, merci"))
    }

    /** L6: a correction changes the minutes, never a place's number. Fails on 24ae4c0db: 10 minutes, "exit 15". */
    @Test fun aCorrectionLeavesThePlacesNumber() {
        assertEquals("15", minutes("tell Sam I'm 10 minutes from exit 5, no, 15"))
        assertEquals("15", minutes("dis à Sam que je suis à 10 minutes de la sortie 5, non, 15"))
    }

    private fun minutes(q: String): String = (((PanelLinkAsk.route(ctx, q) as? LinkCommand.Ask)?.let { LinkAsk.eta(it.details) } as? Read.Ok)?.value?.minutes).toString()
}
