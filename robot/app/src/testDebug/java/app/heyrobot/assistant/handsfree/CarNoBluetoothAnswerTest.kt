// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.handsfree

import app.heyrobot.assistant.VoiceHub
import app.heyrobot.assistant.car.CarModeController
import app.heyrobot.assistant.routines.PanelRoutines
import app.heyrobot.core.Card
import app.heyrobot.core.Executed
import app.heyrobot.core.RoutineStep
import app.heyrobot.core.car.CarPhase
import app.heyrobot.core.car.CarState
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.voice.TextToSpeech
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.Method

/**
 * C-8.4 (polish-car-mode-findings.md, "Car mode with no car Bluetooth reads whole answers aloud"): car mode started by hand
 * in a car with no Bluetooth (aux, USB, a rental, a phone on the dash) has no hands-free session (PanelHandsFree.onShow
 * cancels it when CarTurn.listensOnPhone), so allow() lets every sentence through and "Want more?" is never asked. The car's
 * style follows car mode instead: two sentences, "Want more?" at the reply's end, "yes" the next two, "no thanks" "Okay.".
 * Through the panel's own allow(), route() and handle(), Robot's voice faked to hear what it says. The reply's end with no
 * session is pinned as `PanelHandsFree.atReplyEnd(): Boolean` (no arguments: the no-session twin of atReplyEnd(s) that the
 * checker has finishReply call while car mode is on); it doesn't exist on the head, and [replyEnd] names that.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarNoBluetoothAnswerTest {
    private class Voice : TextToSpeech {
        val said = mutableListOf<String>()
        override fun speak(sentence: String) { said += sentence }
        override fun stop() {}
        override val isSpeaking = false
        override fun configure(rate: Float, voice: String) {}
        override fun setListener(listener: TextToSpeech.Listener?) {}
        override fun release() {}
    }

    private val voice = Voice()
    private val heard = mutableListOf<String>()
    private fun host(lang: Lang) = object : PanelRoutines.Host {
        override val speak = true
        override val locked = false
        override fun text(replyId: String, text: String) {}
        override fun append(replyId: String, text: String) {}
        override fun say(sentence: String, personal: Boolean) { heard += sentence }
        override suspend fun ask(replyId: String, card: Card, tapOnly: String?) = false
        override fun show(replyId: String, card: Card) {}
        override suspend fun tool(replyId: String, step: RoutineStep.Tool): Executed? = null
        override fun finish(replyId: String) {}
        override fun quoted(replyId: String) {}
        override suspend fun leave() {}
        override fun langs(said: String?, router: Lang?) = Langs.of(lang)
    }

    private fun field(c: Class<*>, name: String) = c.getDeclaredField(name).apply { isAccessible = true }
    private fun reset() = PanelHandsFree::class.java.getDeclaredMethod("reset").apply { isAccessible = true }.invoke(PanelHandsFree)
    private fun carMode(on: Boolean) = field(CarModeController::class.java, "state").set(null, if (on) CarState(phase = CarPhase.ACTIVE) else CarState())
    /** The language of the turn, as handle() sets it from the host. */
    private fun turn(lang: Lang?) = field(PanelHandsFree::class.java, "turn").set(null, lang?.let { Langs.of(it) })
    private val noSessionEnd: Method? get() = PanelHandsFree::class.java.methods.firstOrNull { it.name == "atReplyEnd" && it.parameterCount == 0 }

    /** The reply's end with no session: true when something more was said ("Want more?"). */
    private fun replyEnd(): Boolean {
        val m = noSessionEnd
        assertNotNull("with no session, the reply's end has PanelHandsFree.atReplyEnd() to ask \"Want more?\" (C-8.4)", m)
        return m!!.invoke(PanelHandsFree) as Boolean
    }

    /** The answer [lines], sentence by sentence as the panel passes them to allow(): which ones were said. */
    private fun answer(lines: List<String>) = lines.map { PanelHandsFree.allow(it) { false } }

    /** A fresh question in car mode with no car: nothing held, nothing said yet. */
    private fun fresh(lang: Lang = Lang.EN) {
        reset(); voice.said.clear(); heard.clear(); carMode(true); turn(lang)
    }

    /** You answer "Want more?" with [said]: what Robot says. */
    private fun follow(said: String, yes: Boolean, lang: Lang): List<String> {
        val cmd = PanelHandsFree.route(said)
        assertEquals("\"$said\" answers \"Want more?\"", PanelHandsFree.Cmd.More(yes), cmd)
        voice.said.clear(); heard.clear()
        runBlocking { PanelHandsFree.handle("r2", cmd!!, host(lang)) }
        return voice.said + heard
    }

    private val peggy = listOf(
        "Peggy's Cove is a small fishing village on the Atlantic coast of Nova Scotia.",
        "Its lighthouse is one of the most photographed in Canada.",
        "The village sits on a granite headland about 45 minutes from Halifax.",
        "Fewer than a hundred people live there all year.",
        "In summer the parking lot fills by mid-morning.",
    )
    private val peggyFr = listOf(
        "Peggy's Cove est un petit village de pêcheurs sur la côte atlantique de la Nouvelle-Écosse.",
        "Son phare est l'un des plus photographiés au Canada.",
        "Le village est sur un cap de granit à environ 45 minutes d'Halifax.",
        "Moins de cent personnes y vivent toute l'année.",
        "L'été, le stationnement est plein dès le milieu de la matinée.",
    )

    @Before fun setUp() {
        field(VoiceHub::class.java, "app").set(null, RuntimeEnvironment.getApplication())
        field(VoiceHub::class.java, "tts").set(null, voice)
        field(HandsFreeHub::class.java, "session").set(null, null)
        fresh()
    }

    @After fun tearDown() {
        reset(); turn(null); carMode(false)
    }

    // "Hey Robot, tell me about Peggy's Cove" (also typed, or "what's Peggy's Cove like?"): five sentences come back.
    // Fails on the head at the first assert: with no session allow() returns true for all five (PanelHandsFree.kt:250).
    @Test fun tellMeAboutPeggysCoveSaysTwoSentencesThenWantMore() {
        assertEquals("car mode, no car: two sentences said, the rest held", listOf(true, true, false, false, false), answer(peggy))
        assertTrue(replyEnd())
        assertEquals(listOf("Want more?"), voice.said)
    }

    // The follow-up: "yes" says the next two, then "Want more?" again for the fifth. Fails on the head as above.
    @Test fun yesSaysTheNextTwoThenAsksAgain() {
        for (yes in listOf("yes", "yeah", "yep")) {
            fresh()
            assertEquals(yes, listOf(true, true, false, false, false), answer(peggy))
            assertTrue(yes, replyEnd())
            assertEquals(yes, peggy.subList(2, 4), follow(yes, true, Lang.EN))
            voice.said.clear()
            assertTrue(yes, replyEnd())
            assertEquals(yes, listOf("Want more?"), voice.said)
        }
    }

    // "no thanks": "Okay." and nothing held is read. Fails on the head as above.
    @Test fun noThanksSaysOkayAndReadsNothingMore() {
        for (no in listOf("no thanks", "no", "nope")) {
            fresh()
            assertEquals(no, listOf(true, true, false, false, false), answer(peggy))
            assertTrue(no, replyEnd())
            assertEquals(no, listOf("Okay."), follow(no, false, Lang.EN))
        }
    }

    // French: « Hey Robot, parle-moi de Peggy's Cove ». « Tu en veux plus ? » (HandsFreeStrings.wantMore), « ouais »,
    // « non merci » → « D'accord. ». Fails on the head as above.
    @Test fun parleMoiDePeggysCoveDeuxPhrasesPuisTuEnVeuxPlus() {
        fresh(Lang.FR)
        assertEquals(listOf(true, true, false, false, false), answer(peggyFr))
        assertTrue(replyEnd())
        assertEquals(listOf("Tu en veux plus?"), voice.said)
        assertEquals(peggyFr.subList(2, 4), follow("ouais", true, Lang.FR))
        fresh(Lang.FR)
        answer(peggyFr); turn(Lang.FR)
        assertTrue(replyEnd())
        assertEquals(listOf("D’accord."), follow("non merci", false, Lang.FR))
    }

    // The offline Wikipedia copy: three sentences and its credit line. The credit is said and takes neither of the two
    // places (car() keeps it out of the count). Fails on the head: all four are said.
    @Test fun theWikipediaCreditIsNotOneOfTheTwo() {
        val credit = "From Wikipedia on this phone, November 2026."
        PanelHandsFree.credit(credit)
        assertEquals(listOf(true, true, false, true), answer(peggy.take(3) + credit))
        assertTrue(replyEnd())
        assertEquals(listOf("Want more?"), voice.said)
    }

    // The next question starts a fresh count, and what the last answer held is never read. Fails on the head as above.
    @Test fun theNextQuestionStartsAFreshCount() {
        assertEquals(listOf(true, true, false), answer(peggy.take(3)))
        assertTrue(replyEnd())
        PanelHandsFree.route("how far is Lunenburg")
        assertEquals(listOf(true, true, false), answer(listOf("Lunenburg is about an hour and a half away.", "Take Highway 103 west.", "The old town is a World Heritage Site.")))
        assertEquals(listOf("Want more?"), voice.said)
    }

    // Neighbour (passes on the head and must still): car mode off, no session, every sentence is said and nothing is asked.
    @Test fun carModeOffSaysTheWholeAnswer() {
        carMode(false)
        assertEquals(List(5) { true }, answer(peggy))
        noSessionEnd?.invoke(PanelHandsFree)
        assertEquals(emptyList<String>(), voice.said)
    }

    // Neighbour: in car mode with no car, an answer of one or two sentences is said whole with no question after.
    @Test fun aShortAnswerIsSaidWholeWithNoQuestion() {
        assertEquals(listOf(true), answer(listOf("It's 2:10 PM.")))
        noSessionEnd?.invoke(PanelHandsFree)
        fresh()
        assertEquals(listOf(true, true), answer(listOf("It's 14 degrees.", "Rain after 4.")))
        noSessionEnd?.invoke(PanelHandsFree)
        assertEquals(emptyList<String>(), voice.said)
    }
}
