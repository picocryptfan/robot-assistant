// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.steps

import app.heyrobot.assistant.read.PanelRead
import app.heyrobot.core.ReplyVoice
import app.heyrobot.core.RoutineRoute
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.output.GuardSettings
import app.heyrobot.core.output.PhoneState
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import app.heyrobot.core.output.Trust
import app.heyrobot.core.read.ReadOutput
import app.heyrobot.core.steps.StepSession
import app.heyrobot.core.steps.StepSplit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * fix-sec-14-k-b (check-fix-sec-14-k medium 1): with "personal only in private headphones" on, "Hey Robot, next" (the
 * panel's way) and a question the page answers say nothing on a speaker not marked private: shown, unsaid. The panel's
 * own path: PanelRead.route, PanelRead.handle (StepVoice.panel), PanelRead.said, then the reply's voice (ReplyVoice).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StepPanelOutputTest {
    private val en = Langs(Lang.EN, Lang.EN, Lang.EN)
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private val pageEn = "Door code\n\n1. Open the box by the door.\n2. Enter the PIN 4471 on the keypad.\n3. Buy 2 cups flour."
    private val pageFr = "Code de porte\n\n1. Ouvre la boîte près de la porte.\n2. Entre le NIP 4471 sur le clavier.\n3. Achète 2 tasses de farine."
    private val unlocked = PhoneState(locked = false)
    private val on = GuardSettings(personalOnlyPrivate = true)
    private val off = GuardSettings(personalOnlyPrivate = false)
    private val speaker = RoutineRoute(SeenDevice(RouteType.BT_A2DP, "Kitchen speaker", "00:11:22:33:44:55"), Trust.NOT_PRIVATE)
    private val buds = RoutineRoute(SeenDevice(RouteType.BT_A2DP, "Buds", "00:11:22:33:44:66"), Trust.PRIVATE)

    private fun open(page: String) {
        val f = StepVoice::class.java
        f.getDeclaredField("session").apply { isAccessible = true }.set(null, StepSession(StepSplit.split(page), page, 0L).also { it.start(0L) })
        f.getDeclaredField("page").apply { isAccessible = true }.set(null, page)
    }

    @After fun close() {
        StepVoice::class.java.getDeclaredField("session").apply { isAccessible = true }.set(null, null)
        StepVoice::class.java.getDeclaredField("page").apply { isAccessible = true }.set(null, "")
    }

    /** What the panel shows and says for [q] (the wake word already taken off) with the steps of [page] open. */
    private fun panel(page: String, q: String, langs: Langs, route: RoutineRoute, s: GuardSettings): Pair<String, String> {
        open(page)
        val c = PanelRead.route(q)
        assertNotNull("$q goes to the open steps", c)
        val p = runBlocking { PanelRead.handle(RuntimeEnvironment.getApplication(), c!!, null) {} }
        val said = PanelRead.said(c!!, p, langs.voice) { t -> ReadOutput.mayPlayStep(t, route, unlocked, s) }
        val v = ReplyVoice()
        v.start("r")
        val heard = (v.feed("r", said.render(langs.voice), true) + listOfNotNull(v.finish("r", cancelled = false, speak = true))).joinToString(" ")
        return p.render(langs) to heard
    }

    @Test fun nextOnASpeakerNotMarkedPrivateIsShownUnsaid() {
        for ((page, q, langs) in listOf(Triple(pageEn, "next", en), Triple(pageFr, "suivant", fr))) {
            val (shown, heard) = panel(page, q, langs, speaker, on)
            assertTrue("$q: the next step shows", shown.contains("4471"))
            assertEquals("$q: nothing said on the speaker", "", heard)
        }
    }

    @Test fun aQuestionThePageAnswersOnASpeakerNotMarkedPrivateIsShownUnsaid() {
        for ((page, q, langs) in listOf(Triple(pageEn, "how much flour", en), Triple(pageFr, "combien de farine", fr))) {
            val (shown, heard) = panel(page, q, langs, speaker, on)
            assertTrue("$q: the page's line shows: $shown", shown.isNotBlank())
            assertEquals("$q: nothing said on the speaker", "", heard)
        }
    }

    @Test fun privateHeadphonesHearTheStep() {
        for ((page, q, langs) in listOf(Triple(pageEn, "next", en), Triple(pageFr, "suivant", fr), Triple(pageEn, "how much flour", en))) {
            val (_, heard) = panel(page, q, langs, buds, on)
            assertTrue("$q: said in private headphones", heard.isNotBlank())
        }
    }

    @Test fun withTheSettingOffTheSpeakerHearsItAsBefore() {
        for ((page, q, langs) in listOf(Triple(pageEn, "next", en), Triple(pageFr, "suivant", fr), Triple(pageFr, "combien de farine", fr))) {
            val (shown, heard) = panel(page, q, langs, speaker, off)
            assertTrue("$q: said as before", heard.isNotBlank())
            assertTrue("$q: shown as before", shown.isNotBlank())
        }
    }

    @Test fun aRouteThatCantBeToldHoldsTheLine() {
        open(pageEn)
        val c = PanelRead.route("next")!!
        val p = runBlocking { PanelRead.handle(RuntimeEnvironment.getApplication(), c, null) {} }
        assertEquals("", PanelRead.said(c, p, en.voice) { error("no route") }.render(en.voice))
    }

    @Test fun repliesThatArentStepsAreUntouched() {
        val p = app.heyrobot.core.i18n.Phrase.Plain("Reading your note.")
        assertEquals(p, PanelRead.said(app.heyrobot.core.read.ReadCommand.Shared, p, en) { false })
    }
}
