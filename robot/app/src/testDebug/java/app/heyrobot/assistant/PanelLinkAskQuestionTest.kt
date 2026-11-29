// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Context
import app.heyrobot.core.Action
import app.heyrobot.core.Person
import app.heyrobot.core.Prepared
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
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
 * r2r-msg-1 (phone-r2r-1 Part C): with Sam paired, "ask Sam's Robot to bring chips" came back "… Other requests come later":
 * LinkRouter takes a question only after a question word (LinkRouter.kt:116-117) and answers anything else after "Sam's
 * Robot" NotYet (134-139, 185-190). Said in the panel with Sam paired, your words make a question card that shows them.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class PanelLinkAskQuestionTest {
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

    /** Guard (passes today): after a question word the card is made and shows your words, so the tests below fail only on the router. */
    @Test fun aQuestionWordAlreadyShowsAQuestionCard() {
        assertEquals("Ask(Sam, QUESTION, where the party is, EN)", said("ask Sam's Robot where the party is"))
        val en = card("ask Sam's Robot where the party is", Lang.EN)
        assertTrue(en, en.startsWith("QUESTION: ") && en.contains("where the party is"))
        assertEquals("Ask(Sam, QUESTION, où est la fête, FR)", said("demande au Robot de Sam où est la fête"))
        val fr = card("demande au Robot de Sam où est la fête", Lang.FR)
        assertTrue(fr, fr.startsWith("QUESTION: ") && fr.contains("où est la fête"))
    }

    /** Fails on d4d809364: the router answers NotYet (LinkRouter.kt:134-139), so no question card is made. */
    @Test fun anyWordsToSamsRobotShowAQuestionCard() {
        assertEquals("Ask(Sam, QUESTION, to bring chips, EN)", said("ask Sam's Robot to bring chips"))
        val shown = card("ask Sam's Robot to bring chips", Lang.EN)
        assertTrue(shown, shown.startsWith("QUESTION: ") && shown.contains("to bring chips"))
    }

    /** Fails on d4d809364: « d'apporter » isn't a question word (LinkRouter.kt:117), so the router answers NotYet (134-139). */
    @Test fun anyWordsToSamsRobotShowAQuestionCardInFrench() {
        assertEquals("Ask(Sam, QUESTION, d'apporter des chips, FR)", said("demande au Robot de Sam d'apporter des chips"))
        val shown = card("demande au Robot de Sam d'apporter des chips", Lang.FR)
        assertTrue(shown, shown.startsWith("QUESTION: ") && shown.contains("apporter des chips"))
    }

    /**
     * Fails on d4d809364: no rule reads "ask <name> a question" (LinkRouter.kt:88-118), and none of its words is a hint word
     * (PanelLinkAsk.kt:56), so it never reaches the router.
     */
    @Test fun askSamAQuestionShowsAQuestionCard() {
        assertEquals("Ask(Sam, QUESTION, can you bring chips, EN)", said("ask Sam a question: can you bring chips?"))
        assertEquals("Ask(Sam, QUESTION, tu viens ce soir, FR)", said("pose une question à Sam : tu viens ce soir ?"))
        val shown = card("ask Sam a question: can you bring chips?", Lang.EN)
        assertTrue(shown, shown.startsWith("QUESTION: ") && shown.contains("can you bring chips"))
    }
}
