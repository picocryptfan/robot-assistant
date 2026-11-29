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
import java.lang.reflect.Method
import kotlinx.coroutines.runBlocking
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
import org.robolectric.annotation.Config

/**
 * D19-1 (check-polish-car-8): car mode with no car Bluetooth counts the car's two sentences per turn, but the count and a
 * waiting "Want more?" were reset only in route() (PanelHandsFree.kt:313). A turn that messages, routines, skills, files,
 * links, the everyday set or helper mode take skips route() (PanelController.kt:1535-1536), so after a two-sentence answer
 * "text Marc I'm on my way" said nothing of its read-back (:289), and with "Want more?" waiting the voice yes stayed
 * "Want more?"'s. The panel starts such a turn with `PanelHandsFree.notRouted()`; [otherTurn] calls it when it exists
 * (it doesn't at 391aa54cd, and the read-back's assert names what goes wrong). The read-back's own words are
 * PanelMessages'; here two sentences of its shape.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarTurnNotRoutedTest {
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

    private fun field(c: Class<*>, name: String) = c.getDeclaredField(name).apply { isAccessible = true }
    private fun reset() = PanelHandsFree::class.java.getDeclaredMethod("reset").apply { isAccessible = true }.invoke(PanelHandsFree)
    private fun carMode(on: Boolean) = field(CarModeController::class.java, "state").set(null, if (on) CarState(phase = CarPhase.ACTIVE) else CarState())
    private fun turn(lang: Lang?) = field(PanelHandsFree::class.java, "turn").set(null, lang?.let { Langs.of(it) })
    private val notRouted: Method? get() = PanelHandsFree::class.java.methods.firstOrNull { it.name == "notRouted" && it.parameterCount == 0 }
    /** A turn another flow takes, started as the panel starts it (PanelController skips route()). */
    private fun otherTurn() { notRouted?.invoke(PanelHandsFree) }
    private fun answer(lines: List<String>) = lines.map { PanelHandsFree.allow(it) { false } }
    private fun fresh(lang: Lang) { reset(); voice.said.clear(); turn(lang) }

    private val five = mapOf(
        Lang.EN to listOf(
            "Peggy's Cove is a small fishing village on the Atlantic coast of Nova Scotia.",
            "Its lighthouse is one of the most photographed in Canada.",
            "The village sits on a granite headland about 45 minutes from Halifax.",
            "Fewer than a hundred people live there all year.",
            "In summer the parking lot fills by mid-morning.",
        ),
        Lang.FR to listOf(
            "Peggy's Cove est un petit village de pêcheurs sur la côte atlantique de la Nouvelle-Écosse.",
            "Son phare est l'un des plus photographiés au Canada.",
            "Le village est sur un cap de granit à environ 45 minutes d'Halifax.",
            "Moins de cent personnes y vivent toute l'année.",
            "L'été, le stationnement est plein dès le milieu de la matinée.",
        ),
    )
    /** "text Marc I'm on my way" / « texte à Marc je suis en route »: the read-back and its question. */
    private val readBack = mapOf(
        Lang.EN to listOf("To Marc: I'm on my way.", "Send it?"),
        Lang.FR to listOf("À Marc\u00a0: je suis en route.", "Je l'envoie\u202f?"),
    )
    private val langs = listOf(Lang.EN, Lang.FR)

    @Before fun setUp() {
        field(VoiceHub::class.java, "app").set(null, RuntimeEnvironment.getApplication())
        field(VoiceHub::class.java, "tts").set(null, voice)
        field(HandsFreeHub::class.java, "session").set(null, null)
        carMode(true)
    }

    @After fun tearDown() {
        reset(); turn(null); carMode(false)
    }

    // Fails at 391aa54cd at the read-back's assert: the count is still 2 from the answer (PanelHandsFree.kt:289).
    @Test fun afterATwoSentenceAnswerTheTextsReadBackIsSaid() {
        for (lang in langs) {
            fresh(lang)
            assertEquals("$lang: the answer's two sentences", listOf(true, true), answer(five.getValue(lang).take(2)))
            assertFalse("$lang: two sentences ask nothing more", PanelHandsFree.atReplyEnd())
            otherTurn()
            assertEquals("$lang: the text's read-back is said in full", listOf(true, true), answer(readBack.getValue(lang)))
            assertFalse("$lang: nothing else waits, so the spoken yes is the text's", PanelHandsFree.asking)
        }
    }

    // Fails at 391aa54cd at the read-back's assert: "Want more?" waiting holds every sentence (PanelHandsFree.kt:289).
    @Test fun withWantMoreWaitingTheTextsReadBackIsSaidAndTheYesIsItsOwn() {
        for (lang in langs) {
            fresh(lang)
            assertEquals("$lang: two said, three held", listOf(true, true, false, false, false), answer(five.getValue(lang)))
            assertTrue("$lang: \"Want more?\" asked", PanelHandsFree.atReplyEnd())
            otherTurn()
            assertEquals("$lang: the text's read-back is said in full", listOf(true, true), answer(readBack.getValue(lang)))
            assertFalse("$lang: the spoken yes is the text's, not \"Want more?\"'s", PanelHandsFree.asking)
            assertFalse("$lang: the held answer isn't offered after the text", PanelHandsFree.atReplyEnd())
        }
    }

    // Neighbour (passes at 391aa54cd and must still): after the text, a question through route() keeps the car's two.
    @Test fun aPlainAnswerAfterTheTextStillStopsAtTwo() {
        for (lang in langs) {
            fresh(lang)
            answer(five.getValue(lang).take(2)); otherTurn(); answer(readBack.getValue(lang))
            PanelHandsFree.route(if (lang == Lang.EN) "tell me about Peggy's Cove" else "parle-moi de Peggy's Cove")
            assertEquals("$lang: two said, three held", listOf(true, true, false, false, false), answer(five.getValue(lang)))
        }
    }
}
