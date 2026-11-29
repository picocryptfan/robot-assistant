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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * check-polish-r2r-3 (round b), route then prepare as PanelLinkAskFollowUpTest. 1: after "When?", an answer that is another ask
 * ("what's on my calendar tonight", « c'est quoi la météo ce soir ») is a new ask: the kept question drops, nothing for Sam; a
 * plain "tonight" (« ce soir ») still finishes it. 2: two paired Sams: Robot asks which one, never "no paired Robot has that name".
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class PanelLinkAskAnswerTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private val sam = Person("p-sam", "Sam")
    private val samLee = Person("p-sam-lee", "Sam Lee")
    private val samRoy = Person("p-sam-roy", "Sam Roy")

    private fun paired(vararg people: Person) {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        PanelLinkAsk.known = PanelLinkAsk.Known(System.currentTimeMillis(), people.map { p -> PairingView(LinkIds.newId(), PairingPhase.ACTIVE,
            LinkMode.PRIVATE, 1_789_999_200L, p.name, p.id, Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0) },
            people.toList())
    }

    private fun card(who: String, details: String, lang: Lang) = PanelLinkAsk.prepare(ctx, Action.AskRobot(who, LinkAskKind.FREE_BUSY.wire, details), lang, 60)

    /** Turn 1: the words reach the card, which asks "When?". */
    private fun asksWhen(q: String, lang: Lang) {
        val a = PanelLinkAsk.route(ctx, q)
        assertTrue("$q: a free/busy ask", a is LinkCommand.Ask && a.kind == LinkAskKind.FREE_BUSY)
        a as LinkCommand.Ask
        assertTrue("$q: refused, it asks when", card(a.who, a.details, lang) is Prepared.Refused)
    }

    @Before fun clean() { PanelLinkAsk.forget() }

    @After fun off() { LinkSettingsStore.update(ctx) { it.copy(on = false) }; PanelLinkAsk.forget() }

    /** 1. Base: Sam's card for this evening comes up and the request gets no answer. */
    @Test fun anotherAskWithTonightIsANewAsk() {
        for ((q, other, lang) in listOf(Triple("is Sam free for dinner", "what's on my calendar tonight", Lang.EN),
            Triple("est-ce que Sam est libre pour souper", "c'est quoi la météo ce soir", Lang.FR))) {
            paired(sam)
            asksWhen(q, lang)
            assertNull("$other: a new ask, nothing for Sam", PanelLinkAsk.route(ctx, other))
            assertNull("$other: the kept question dropped", PanelLinkAsk.route(ctx, if (lang == Lang.EN) "Friday evening" else "vendredi soir"))
            PanelLinkAsk.forget()
        }
    }

    /** Guard (passes on the base): a plain "tonight" is still the answer. */
    @Test fun tonightAloneStillFinishesIt() {
        for ((q, answer, lang) in listOf(Triple("is Sam free for dinner", "tonight", Lang.EN), Triple("est-ce que Sam est libre pour souper", "ce soir", Lang.FR))) {
            paired(sam)
            asksWhen(q, lang)
            val b = PanelLinkAsk.route(ctx, answer)
            assertTrue("$answer: finishes the ask", b is LinkCommand.Ask && b.who == "Sam" && b.kind == LinkAskKind.FREE_BUSY)
            PanelLinkAsk.forget()
        }
    }

    /** 2. Base: noSuchName ("No paired Robot has that name"), though the kept ask waits for "Sam Lee". */
    @Test fun twoSamsAreAskedWhichOne() {
        for ((details, lang) in listOf("Friday" to Lang.EN, "vendredi" to Lang.FR)) {
            paired(samLee, samRoy)
            val r = card("Sam", details, lang)
            assertTrue("$lang: refused", r is Prepared.Refused)
            val text = checkNotNull((r as Prepared.Refused).text) { "$lang: the refusal has words" }
            assertEquals("$lang: which one", LinkStrings.whichOne("name" to "Sam").render(fr), text.render(fr))
            assertEquals("$lang: which one", LinkStrings.whichOne("name" to "Sam").en(), text.en())
            assertFalse("$lang: never no such name", text.en() == LinkStrings.noSuchName().en())
            PanelLinkAsk.forget()
        }
    }
}
