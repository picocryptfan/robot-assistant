// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.handsfree

import app.heyrobot.assistant.VoiceHub
import app.heyrobot.assistant.headset.HeadsetSession
import app.heyrobot.assistant.routines.PanelRoutines
import app.heyrobot.core.Card
import app.heyrobot.core.Executed
import app.heyrobot.core.RoutineStep
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.headset.EntryKind
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.HandsFreeCommand
import app.heyrobot.core.output.OutputLines
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import app.heyrobot.core.output.Trust
import app.heyrobot.voice.TextToSpeech
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * fix-cr-14-car-1: "say that again" and the held personal answer in a car or headset session, through PanelHandsFree's
 * own route() and handle(), with Robot's voice faked to see what it says. Robolectric routes no headphones, so OutputGuard
 * holds every line here as device-gone: what allow() keeps (`spoken`) and what atReplyEnd() leaves (`pendingPrivate`,
 * `lastPrompt`) are set as they stand after an answer, and the spoken half of m04-2 is a phone row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HandsFreeAgainTest {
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
    private val shown = mutableMapOf<String, String>()
    private val heard = mutableListOf<String>()
    private fun host(lang: Lang) = object : PanelRoutines.Host {
        override val speak = true
        override val locked = false
        override fun text(replyId: String, text: String) { shown[replyId] = text }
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
    @Suppress("UNCHECKED_CAST")
    private val spoken get() = field(PanelHandsFree::class.java, "spoken").get(null) as MutableList<String>
    private fun session(car: SeenDevice? = null) = field(HandsFreeHub::class.java, "session").set(null, HeadsetSession(EntryKind.BVRA, false, false, car))

    @Before fun setUp() {
        field(VoiceHub::class.java, "app").set(null, RuntimeEnvironment.getApplication())
        field(VoiceHub::class.java, "tts").set(null, voice)
        reset()
        session()
    }

    @After fun tearDown() {
        reset()
        field(HandsFreeHub::class.java, "session").set(null, null)
    }

    /** The answer was said aloud ([lines], as allow() keeps them), then you say [again]: what Robot says and shows. */
    private fun again(lines: List<String>, again: String, lang: Lang = Lang.EN, id: String = "r2"): List<String> {
        spoken += lines
        val cmd = PanelHandsFree.route(again)
        assertEquals("\"$again\" is hands-free's Repeat", PanelHandsFree.Cmd.Voice(HandsFreeCommand.Repeat), cmd)
        val before = voice.said.size
        runBlocking { PanelHandsFree.handle(id, cmd!!, host(lang)) }
        return voice.said.drop(before)
    }

    // m04-1: route() clears `spoken` before Repeat reads it (PanelHandsFree.kt:305), so on the base nothing is said
    // and the screen shows "…".
    @Test fun sayThatAgainSaysTheAnswerAgain() {
        val line = "Next: dentist at 3:30 PM."
        for (q in listOf("say that again", "Repeat that.", "what did you say?", "Can you repeat that?", "come again")) {
            reset(); session()
            assertEquals(q, listOf(line), again(listOf(line), q))
            assertEquals(q, line, shown["r2"])
        }
    }

    // m04-1 in French: « répète », « redis ça », « tu peux répéter ? ». Same base failure (PanelHandsFree.kt:305).
    @Test fun repeteRedisLaReponse() {
        val line = "Prochain : dentiste à 15 h 30."
        for (q in listOf("répète", "Redis ça", "tu peux répéter ?", "répète s'il te plaît")) {
            reset(); session()
            assertEquals(q, listOf(line), again(listOf(line), q, Lang.FR))
            assertEquals(q, line, shown["r2"])
        }
    }

    // m04-1: a two-sentence answer comes back whole and in order. Fails on the base: nothing is said.
    @Test fun bothSentencesComeBack() {
        val lines = listOf("It's 2:10 PM.", "Your timer has 4 minutes left.")
        assertEquals(lines, again(lines, "say that again"))
        assertEquals(lines.joinToString(" "), shown["r2"])
    }

    // m04-1, a follow-up: you miss it again and say "repeat that" a second time: the same answer. Fails on the base
    // (nothing either time); a fix that only reads the old list once would say nothing the second time.
    @Test fun aSecondRepeatSaysItAgain() {
        val line = "Next: dentist at 3:30 PM."
        assertEquals(listOf(line), again(listOf(line), "say that again"))
        assertEquals(listOf(line), again(emptyList(), "repeat that", id = "r3"))
    }

    // m04-1: after a new question, "repeat" says the new answer, never the old one with it. Fails on the base (nothing
    // said); guards a fix that stops clearing `spoken` altogether.
    @Test fun repeatSaysTheLatestAnswerOnly() {
        spoken += "Next: dentist at 3:30 PM."
        assertEquals(null, PanelHandsFree.route("how far is the moon"))
        assertEquals(listOf("About 384,000 kilometres."), again(listOf("About 384,000 kilometres."), "say that again"))
    }

    // m04-1 in a car session (the session's device is the car): the same base failure (PanelHandsFree.kt:305).
    @Test fun repeatInTheCar() {
        session(SeenDevice(RouteType.BT_SCO, "MyCar", "XX:XX:XX:XX:12:34"))
        assertEquals(listOf("It's 2:10 PM."), again(listOf("It's 2:10 PM."), "repeat that"))
    }

    // ---- m04-2: the held personal answer and "Is it headphones only you can hear?"

    private fun buds(tail: String) = SeenDevice(RouteType.BT_A2DP, "Buds $tail", "XX:XX:XX:XX:AB:$tail")

    /** New earbuds, remembered but not yet asked about; the question is pending with [held], as atReplyEnd() leaves it. */
    private fun asked(b: SeenDevice, held: List<String>, lang: Lang) {
        HandsFreeHub.editDevices { m -> m.remember(b, DeviceRole.HEADSET, 0)?.first ?: m }
        assertEquals("not yet asked about", Trust.ASK, HandsFreeHub.memory.trust(b))
        val n = HandsFreeHub.memory.find(b, DeviceRole.HEADSET)!!.number
        field(PanelHandsFree::class.java, "pendingPrivate").set(null, n to held)
        field(PanelHandsFree::class.java, "lastPrompt").set(null, OutputLines.privateQuestion(b.name, lang))
    }

    // m04-2: route() sets pendingPrivate to null before private() runs (PanelHandsFree.kt:309), so private() falls
    // back to (the session's headset, nothing held): on the base the "yes" is saved for no device (none is routed
    // here) and the held line is gone. The earbuds the question named must be saved as private.
    @Test fun yesSavesTheEarbudsTheQuestionNamed() {
        for ((q, tail) in listOf("yes" to "01", "Yes." to "02", "yeah" to "03")) {
            reset(); session()
            val b = buds(tail)
            asked(b, listOf("Next: dentist at 3:30 PM."), Lang.EN)
            val cmd = PanelHandsFree.route(q)
            assertTrue(q, cmd is PanelHandsFree.Cmd.Private && cmd.yes)
            runBlocking { PanelHandsFree.handle("r2", cmd!!, host(Lang.EN)) }
            assertEquals(q, Trust.PRIVATE, HandsFreeHub.memory.trust(b))
        }
    }

    // m04-2 in French: « oui ». Same base failure (PanelHandsFree.kt:309).
    @Test fun ouiEnregistreLesEcouteurs() {
        val b = buds("04")
        asked(b, listOf("Prochain : dentiste à 15 h 30."), Lang.FR)
        val cmd = PanelHandsFree.route("oui")
        assertTrue(cmd is PanelHandsFree.Cmd.Private && cmd.yes)
        runBlocking { PanelHandsFree.handle("r2", cmd!!, host(Lang.FR)) }
        assertEquals(Trust.PRIVATE, HandsFreeHub.memory.trust(b))
    }

    // m04-2, "no" (« non »): the earbuds are saved as not private, so personal answers stay on screen. Fails on the base
    // the same way (PanelHandsFree.kt:309: the question's device is dropped).
    @Test fun noSavesTheEarbudsAsNotPrivate() {
        for ((q, lang, tail) in listOf(Triple("no", Lang.EN, "05"), Triple("non", Lang.FR, "06"))) {
            reset(); session()
            val b = buds(tail)
            asked(b, listOf("Next: dentist at 3:30 PM."), lang)
            val cmd = PanelHandsFree.route(q)
            assertTrue(q, cmd is PanelHandsFree.Cmd.Private && !cmd.yes)
            runBlocking { PanelHandsFree.handle("r2", cmd!!, host(lang)) }
            assertEquals(q, Trust.NOT_PRIVATE, HandsFreeHub.memory.trust(b))
        }
    }

    // m04-2 guard (passes on the base): an answer that isn't yes or no ends the question, so a later "yes" to
    // something else is never taken as the headphones' answer. Guards a fix that clears pendingPrivate only in private().
    @Test fun anotherQuestionEndsThePrivateQuestion() {
        val b = buds("07")
        asked(b, listOf("Next: dentist at 3:30 PM."), Lang.EN)
        assertFalse(PanelHandsFree.route("what's the weather tomorrow") is PanelHandsFree.Cmd.Private)
        assertFalse(PanelHandsFree.route("yes") is PanelHandsFree.Cmd.Private)
        assertEquals(Trust.ASK, HandsFreeHub.memory.trust(b))
    }
}
