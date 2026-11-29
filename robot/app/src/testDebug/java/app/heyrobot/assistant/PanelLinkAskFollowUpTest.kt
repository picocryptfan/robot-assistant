// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.app.KeyguardManager
import android.content.Context
import app.heyrobot.core.Action
import app.heyrobot.core.Person
import app.heyrobot.core.Prepared
import app.heyrobot.core.Read
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.link.LinkAsk
import app.heyrobot.core.link.LinkAskKind
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import app.heyrobot.core.link.requests.FbAsk
import app.heyrobot.sys.LinkSettingsStore
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * polish-r2r-3 P-3.4 (polish-r2r-findings.md): Robot asks "When?" or "Say their full name", Alex answers, and the answer
 * finishes the ask: one card, with every check prepare() makes. Each turn runs as the panel runs it: PanelLinkAsk.route, then
 * ask_robot's card (prepare). On the base the answer ("Friday evening", "Sam Lee") has no hint word, so route gives null and
 * nothing finishes the request. The "nothing kept" rows are guards: they pass on the base and must still pass after the fix.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class PanelLinkAskFollowUpTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val sam = Person("p-sam", "Sam")
    private val samLee = Person("p-sam-lee", "Sam Lee")
    private val samRoy = Person("p-sam-roy", "Sam Roy")

    private fun pairing(p: Person) = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE, 1_789_999_200L, p.name, p.id,
        Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)

    private fun paired(vararg people: Person): PanelLinkAsk.Known {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        return PanelLinkAsk.Known(System.currentTimeMillis(), people.map(::pairing), people.toList()).also { PanelLinkAsk.known = it }
    }

    private fun card(who: String, kind: LinkAskKind, details: String, lang: Lang): Prepared =
        PanelLinkAsk.prepare(ctx, Action.AskRobot(who, kind.wire, details), lang, 60)

    private fun window(words: String, lang: Lang): FbAsk? = when (val r = LinkAsk.window(words, ZonedDateTime.now(), lang)) {
        is Read.Ok -> r.value
        else -> null
    }

    private fun lock(on: Boolean) = shadowOf(ctx.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(on)

    /** Turn 1: Alex's words reach ask_robot's card, which can't go yet (it asks "When?"). True on the base too. */
    private fun asksWhen(q: String, lang: Lang) {
        val a = PanelLinkAsk.route(ctx, q)
        assertTrue("$q: an ask", a is LinkCommand.Ask)
        a as LinkCommand.Ask
        assertEquals(LinkAskKind.FREE_BUSY, a.kind)
        assertTrue("$q: refused, it asks when", card(a.who, a.kind, a.details, lang) is Prepared.Refused)
    }

    /** Turn 2: the answer alone gives the full ask, for [who], over the window the answer says, and the card goes up. */
    private fun finishes(answer: String, who: String, lang: Lang): LinkCommand.Ask {
        val b = PanelLinkAsk.route(ctx, answer)
        assertTrue("$answer: finishes the ask (base: null, no hint word)", b is LinkCommand.Ask)
        b as LinkCommand.Ask
        assertEquals(who, b.who)
        assertEquals(LinkAskKind.FREE_BUSY, b.kind)
        assertEquals(lang, b.lang)
        assertNotNull(window(answer, lang))
        assertEquals(answer, window(answer, lang), window(b.details, lang))
        assertFalse("$answer: the card goes up", card(b.who, b.kind, b.details, lang) is Prepared.Refused)
        return b
    }

    @Before fun clean() { PanelLinkAsk.forget() }

    @After fun off() {
        lock(false)
        LinkSettingsStore.update(ctx) { it.copy(on = false) }
        PanelLinkAsk.forget()
    }

    /** The user's words, two other phrasings and a typo: "When?" answered gives a FREE_BUSY card for Sam over the answer's time. */
    @Test fun anAnswerToWhenFinishesTheAsk() {
        for ((q, answer) in listOf("is Sam free for dinner" to "Friday evening", "is Sam free?" to "Friday at 7pm",
            "is Sam free for diner" to "friday evening")) {
            paired(sam)
            asksWhen(q, Lang.EN)
            finishes(answer, "Sam", Lang.EN)
            PanelLinkAsk.forget()
        }
    }

    /** « est-ce que Sam est libre pour souper », « Quand ? », « vendredi soir »: the card in French. */
    @Test fun enFrancaisAussi() {
        paired(sam)
        asksWhen("est-ce que Sam est libre pour souper", Lang.FR)
        finishes("vendredi soir", "Sam", Lang.FR)
    }

    /** Two Sams: "is Sam free Friday" gets "Say their full name"; "Sam Lee" gives a card for Sam Lee, Friday. Base: null. */
    @Test fun aFullNameAnswersWhichOne() {
        val k = paired(samLee, samRoy)
        PanelLinkAsk.route(ctx, "is Sam free Friday")
        assertTrue(card("Sam", LinkAskKind.FREE_BUSY, "Friday", Lang.EN) is Prepared.Refused)
        val b = PanelLinkAsk.route(ctx, "Sam Lee")
        assertTrue("Sam Lee: finishes the ask (base: null)", b is LinkCommand.Ask)
        b as LinkCommand.Ask
        assertEquals(LinkAskKind.FREE_BUSY, b.kind)
        assertEquals(listOf(samLee.id), PanelLinkAsk.exactly(b.who, k).map { it.person.id })
        assertEquals(window("Friday", Lang.EN), window(b.details, Lang.EN))
        assertFalse(card(b.who, b.kind, b.details, Lang.EN) is Prepared.Refused)
    }

    /** One turn only: after the card, a second answer is a new question. Base: fails at the first answer. */
    @Test fun aSecondAnswerIsANewQuestion() {
        paired(sam)
        asksWhen("is Sam free for dinner", Lang.EN)
        finishes("Friday evening", "Sam", Lang.EN)
        assertNull(PanelLinkAsk.route(ctx, "Saturday evening"))
    }

    /** Guard: another question in between drops the ask; the weather turn is the weather's, and "Friday evening" after it is not Sam's. */
    @Test fun anotherQuestionDropsIt() {
        paired(sam)
        asksWhen("is Sam free for dinner", Lang.EN)
        assertNull(PanelLinkAsk.route(ctx, "what's the weather"))
        assertNull(PanelLinkAsk.route(ctx, "Friday evening"))
    }

    /** Guard: a turn while locked says nothing and drops the ask; unlocked again, "Friday evening" is not Sam's. */
    @Test fun aLockDropsIt() {
        paired(sam)
        asksWhen("is Sam free for dinner", Lang.EN)
        lock(true)
        assertNull(PanelLinkAsk.route(ctx, "Friday evening"))
        lock(false)
        assertNull(PanelLinkAsk.route(ctx, "Friday evening"))
    }

    /** Guard: Robot to Robot turned off drops the ask. */
    @Test fun turningItOffDropsIt() {
        paired(sam)
        asksWhen("is Sam free for dinner", Lang.EN)
        LinkSettingsStore.update(ctx) { it.copy(on = false) }
        assertNull(PanelLinkAsk.route(ctx, "Friday evening"))
        paired(sam)
        assertNull(PanelLinkAsk.route(ctx, "Friday evening"))
    }

    /** Guard: a full name matching neither Sam keeps nothing, and "Sam Lee" after it is a new question. */
    @Test fun aFullNameMatchingNeitherKeepsNothing() {
        paired(samLee, samRoy)
        assertTrue(card("Sam", LinkAskKind.FREE_BUSY, "Friday", Lang.EN) is Prepared.Refused)
        assertNull(PanelLinkAsk.route(ctx, "Sam Wu"))
        assertNull(PanelLinkAsk.route(ctx, "Sam Lee"))
    }
}
