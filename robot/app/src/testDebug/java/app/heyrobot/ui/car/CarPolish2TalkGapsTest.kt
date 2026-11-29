// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import app.heyrobot.assistant.PanelState
import app.heyrobot.assistant.Phase
import app.heyrobot.assistant.UiAction
import app.heyrobot.assistant.UiTurn
import app.heyrobot.assistant.car.CarTurnLines
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.TurnRole
import app.heyrobot.core.car.CarInfo
import app.heyrobot.core.car.CarLarge
import app.heyrobot.core.car.CarLayout
import app.heyrobot.ui.common.ReplyCardState
import app.heyrobot.ui.common.ReplyCardView
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.internal.TimeLimitedStatement

private const val FR = "fr-rCA-w411dp-h891dp-xhdpi"

/**
 * polish-car-2 round e, check-polish-car-2 findings 1 to 3: Talk says what Robot is doing while a card is read out and
 * while it waits for your yes; a tap that ends the turn is offered as Stop; the panel's line and Talk never disagree.
 * Turns come from CarTurnLines.of(PanelState), as CarModeActivity builds them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class CarPolish2TalkGapsTest {
    // Outermost, on Robolectric's main thread (FeedbackScreenTest): a frame that never comes fails in a minute.
    @get:Rule(order = -2) val timeout = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }
    @get:Rule val rule = createComposeRule()

    private val actions = CarScreenActions(
        talk = {}, apps = {}, settings = {}, fourth = {}, maps = {}, openMusic = {}, yes = {}, cancel = {},
        closeSheet = {}, pick = { _, _ -> }, addApps = {},
    )
    private val song = CarMusicUi("Radio app", "Harvest Moon", playing = true, artist = "Neil Young")
    private val small = CarLayout(large = CarLarge.MAP, info = CarInfo.MEDIA)

    /** Talk's words in one language: its name, the Stop action, and the three states. */
    private class Words(val talk: String, val stop: String, val listening: String, val working: String, val speaking: String,
        val question: String, val headline: String, val reply: String, val asked: String, val answer: String)
    private val en = Words("Talk", "Stop", "Listening…", "Thinking…", "Speaking…",
        "Send 'On my way' to Sam?", "Reply to **Sam** · Texts", "On my way", "text Sam on my way", "Sent.")
    private val fr = Words("Parler", "Arrêter", "À l’écoute…", "Je réfléchis…", "Je parle…",
        "Envoyer « J’arrive » à Sam ?", "Répondre à **Sam** · Textos", "J’arrive", "écris à Sam j’arrive", "C’est envoyé.")

    private fun ui(s: PanelState) = CarTurnLines.of(s)?.ui
    /** The action card branch (CarTurnLines.kt:42-48): a pending card, read out ([talking]) or hearing your answer. */
    private fun actionCard(w: Words, talking: Boolean = false, hearing: Phase? = null) = ui(PanelState("c",
        listOf(UiTurn("a", TurnRole.ASSISTANT, "", actions = listOf(UiAction("act", null, w.question, ActionStatus.PENDING, null)))),
        Phase.CONFIRMING, cardHearing = hearing, talking = talking))
    /** The reply card branch (CarTurnLines.kt:49-53): a reply waiting on your yes, in [phase] with your words so far. */
    private fun replyCard(w: Words, talking: Boolean = false, hearing: Phase? = null, phase: Phase = Phase.CONFIRMING, partial: String = "") =
        ui(PanelState("c", listOf(UiTurn("a", TurnRole.ASSISTANT, "").copy(reply = ReplyCardView(w.headline, ReplyCardState.WAITING, text = w.reply))),
            phase, partial = partial, cardHearing = hearing, talking = talking))

    private var now by mutableStateOf<CarTurnUi?>(null)
    private fun showing(t: CarTurnUi?) {
        now = t
        rule.waitForIdle()
    }
    private fun start() { rule.show { CarModeScreen(CarScreenState(music = song, layout = small, turn = now), actions) } }
    private fun talkState(w: Words) = rule.onNodeWithContentDescription(w.talk).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
    private fun talkClickLabel(w: Words) = rule.onNodeWithContentDescription(w.talk).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label

    // Finding 1: while an action card is read out, TalkBack hears "Talk" with "Speaking…" and Stop; while Robot waits for
    // your yes, "Talk" with "Listening…"; the question stays the one live node. Fails on 172f644e4 at "Talk's state while
    // the card is read out": the ask branch builds a CarTurnUi with no state, so Talk has none.
    @Test fun anActionCardReadOutThenHeard() = cardStates(en) { talking, hearing -> actionCard(en, talking, hearing) }
    // Finding 1, the action card in French (« Je parle… », « À l’écoute… »). Fails on 172f644e4 as above.
    @Test @Config(qualifiers = FR) fun anActionCardReadOutThenHeardFrench() = cardStates(fr) { talking, hearing -> actionCard(fr, talking, hearing) }
    // Finding 1, the reply card branch. Fails on 172f644e4 as above.
    @Test fun aReplyCardReadOutThenHeard() = cardStates(en) { talking, hearing -> replyCard(en, talking, hearing) }
    // Finding 1, the reply card in French. Fails on 172f644e4 as above.
    @Test @Config(qualifiers = FR) fun aReplyCardReadOutThenHeardFrench() = cardStates(fr) { talking, hearing -> replyCard(fr, talking, hearing) }

    // Round f, check-polish-car-2 round c (finding 1 half closed): a message card's spoken yes comes through a normal listen
    // (PanelMessages.kt:745, messagesListen, startListening), which sets Phase.LISTENING and its partial and never
    // cardHearing; Robot's words are done, so talking is false. While Robot waits for your yes to "text Sam on my way",
    // before your words and as they come, Talk says "Listening…" and offers Stop, and the question stays the one live node.
    // Fails on 974522caa at "Talk's state while the reply card hears your yes, no words yet": CarTurnLines.kt:43's card is
    // null without cardHearing or talking, so Talk has no state.
    @Test fun aReplyCardHeardThroughANormalListen() = replyCardListening(en, "yes")
    // Round f in French (« À l’écoute… », « Arrêter »). Fails on 974522caa as above.
    @Test @Config(qualifiers = FR) fun aReplyCardHeardThroughANormalListenFrench() = replyCardListening(fr, "oui")

    private fun replyCardListening(w: Words, yes: String) {
        start()
        for ((what, partial) in listOf("no words yet" to "", "as your \"$yes\" comes" to yes)) {
            showing(replyCard(w, phase = Phase.LISTENING, partial = partial))
            assertEquals("Talk's state while the reply card hears your yes, $what", w.listening, talkState(w))
            assertEquals("Talk's click label while the reply card hears your yes, $what", w.stop, talkClickLabel(w))
            val live = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)).fetchSemanticsNodes()
            assertEquals("polite live nodes while the reply card hears your yes, $what", 1, live.size)
            val said = live.single().config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text }
            assertTrue("the live node is the question while the reply card hears your yes, $what: $said", "Sam" in said)
        }
    }

    private fun cardStates(w: Words, card: (Boolean, Phase?) -> CarTurnUi?) {
        start()
        showing(card(true, null))
        assertEquals("Talk's state while the card is read out", w.speaking, talkState(w))
        assertEquals("Talk's click label while the card is read out", w.stop, talkClickLabel(w))
        showing(card(false, Phase.LISTENING))
        assertEquals("Talk's state while Robot waits for your yes", w.listening, talkState(w))
        val live = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)).fetchSemanticsNodes()
        assertEquals("polite live nodes while the card waits", 1, live.size)
    }

    // Finding 2: a tap on Talk ends the turn in every phase (CarModeActivity's talk), so TalkBack offers it as Stop in each.
    // Fails on 172f644e4 at "Talk's click label while listening": the Stop label comes only while Robot speaks.
    @Test fun talkOffersStopWheneverATapEndsTheTurn() = stopInEveryPhase(en)
    // Finding 2 in French (« Arrêter »). Fails on 172f644e4 as above.
    @Test @Config(qualifiers = FR) fun talkOffersStopWheneverATapEndsTheTurnFrench() = stopInEveryPhase(fr)

    private fun stopInEveryPhase(w: Words) {
        start()
        val asked = UiTurn("u", TurnRole.USER, w.asked)
        val phases = listOf(
            "listening" to ui(PanelState("c", emptyList(), Phase.LISTENING, partial = w.asked.take(8))),
            "working" to ui(PanelState("c", listOf(asked), Phase.THINKING)),
            "speaking" to ui(PanelState("c", listOf(asked, UiTurn("a", TurnRole.ASSISTANT, w.answer)), Phase.SPEAKING)),
            "a card read out" to actionCard(w, talking = true),
            "a card hearing your yes" to actionCard(w, hearing = Phase.LISTENING),
        )
        for ((what, t) in phases) {
            showing(t)
            assertEquals("Talk's click label while $what", w.stop, talkClickLabel(w))
        }
        // After the turn a tap starts a new one: no Stop on the kept reply.
        showing(ui(PanelState("c", listOf(asked, UiTurn("a", TurnRole.ASSISTANT, w.answer)), Phase.IDLE)))
        assertNotEquals("Talk's click label after the turn", w.stop, talkClickLabel(w))
    }

    // Finding 3: while Robot works on words it hasn't shown yet (transcribing before any partial, or thinking with no
    // turn), the panel's line never says another state than Talk. Fails on 172f644e4 at "the panel says … while Talk
    // says …": TurnLines falls back to "Listening…" while Talk says "Thinking…".
    @Test fun thePanelLineAndTalkNeverDisagree() = agree(en)
    // Finding 3 in French (« À l’écoute… » against « Je réfléchis… »). Fails on 172f644e4 as above.
    @Test @Config(qualifiers = FR) fun thePanelLineAndTalkNeverDisagreeFrench() = agree(fr)

    private fun agree(w: Words) {
        start()
        val states = setOf(w.listening, w.working, w.speaking)
        for ((what, t) in listOf(
            "listening, no words yet" to ui(PanelState("c", emptyList(), Phase.LISTENING)),
            "transcribing, no words yet" to ui(PanelState("c", emptyList(), Phase.TRANSCRIBING)),
            "thinking, no words yet" to ui(PanelState("c", emptyList(), Phase.THINKING)),
        )) {
            showing(t)
            val talk = talkState(w)
            val shown = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
                .flatMap { n -> n.config[SemanticsProperties.Text].map { it.text } }.filter { it in states }
            assertTrue("$what: the panel says $shown while Talk says $talk", shown.all { it == talk })
        }
    }
}
