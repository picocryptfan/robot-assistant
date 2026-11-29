// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.read

import app.heyrobot.Repo
import app.heyrobot.core.i18n.HandsFreeStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LockStrings
import app.heyrobot.core.i18n.Phrase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-sec-14-g (security-14 Vuln 4, round 5): you hand the phone over under a Phone lock and your notes stay yours.
 * "Walk me through my note about the trip" (or "my last note", or a shared page) answers the closed-now line and opens no
 * steps, so nothing of the note is shown or said before the lock's cover. A lock that starts while steps are open ends
 * them and cuts their voice; a new hands-free session's "repeat" never says the last one's question; and a lock that came
 * on between "Is it private?" and your yes keeps the held lines unsaid. StepVoice and PanelHandsFree are Android halves
 * no unit test runs: the refusal is run here, and the wiring is pinned where it happens.
 */
class StepsUnderPhoneLockTest {
    private fun code(path: String) = Repo.collapsed(path)
    private val read = code("assistant/read/PanelRead.kt")
    private val steps = read.substringAfter("private suspend fun steps(").substringBefore("fun stepMarks(")
    private val voice = code("assistant/steps/StepVoice.kt")
    private val hands = code("assistant/handsfree/PanelHandsFree.kt")
    private fun has(text: String, part: String) = assertTrue(part, text.contains(part))
    private fun said(p: Phrase?, lang: Lang) = p?.render(Langs(lang, lang, lang))

    @Test fun underAPhoneLockStepByStepAnswersTheClosedNowLine() {
        for (lang in listOf(Lang.EN, Lang.FR)) {
            val closed = said(LockStrings.closedNow(), lang)
            assertEquals(closed, said(PanelRead.stepsRefusal(keyguard = false, phoneLock = true), lang))
            assertEquals(closed, said(PanelRead.stepsRefusal(keyguard = true, phoneLock = true), lang))
        }
    }

    /** Unchanged: the lock screen alone says "unlock first", and with neither the steps go ahead. */
    @Test fun withNoLockTheStepsGoAheadAndTheLockScreenSaysUnlockFirst() {
        for (lang in listOf(Lang.EN, Lang.FR)) {
            assertEquals(said(HandsFreeStrings.readUnlockFirst(), lang), said(PanelRead.stepsRefusal(keyguard = true, phoneLock = false), lang))
        }
        assertNull(PanelRead.stepsRefusal(keyguard = false, phoneLock = false))
    }

    /** The refusal comes first: before a note is looked up, a shared page taken, or a StepSession started. */
    @Test fun aNoteOrASharedPageIsNeverReadUnderAPhoneLock() {
        val first = steps.substringBefore("var secret")
        has(first, "stepsRefusal(keyguard(ctx), phoneLock(ctx))?.let { return it }")
        has(read, "private fun phoneLock(ctx: Context): Boolean = try { PhoneLockNow.on(ctx) } catch (t: Throwable) { RLog.w(\"read_lock\", t); true }")
        assertTrue(steps.indexOf("StepVoice.start(") > steps.indexOf("stepsRefusal("))
    }

    @Test fun aLockThatStartsWhileStepsAreOpenEndsThemAndCutsTheVoice() {
        has(code("assistant/VoiceHub.kt"), "Cmd.PHONE_LOCK -> { ReadingVoice.lockStarted(); StepVoice.lockStarted();")
        val lock = voice.substringAfter("fun lockStarted() {").substringBefore("private fun inCall()")
        has(lock, "PhoneLockNow.someoneElse(app) } catch (t: Throwable) { RLog.w(\"steps_lock\", t); true }")
        has(lock, "gen++ stop() VoiceHub.stopVoice(TtsStop.OTHER)")
    }

    @Test fun aNewHandsFreeSessionsRepeatNeverSaysTheLastOnesQuestion() {
        has(hands.substringAfter("private fun reset() {").substringBefore("fun heard("), "lastPrompt = \"\"")
    }

    @Test fun aLockBetweenThePrivateQuestionAndTheYesKeepsTheHeldLinesUnsaid() {
        val yes = hands.substringAfter("private fun private(replyId: String, yes: Boolean").substringBefore("private fun more(")
        has(yes, "if (session?.let { personalPlays(it) } == true) p.second.forEach { VoiceHub.tts.speak(it) }")
        assertTrue(yes.split("VoiceHub.tts.speak").size == 2)
    }
}
