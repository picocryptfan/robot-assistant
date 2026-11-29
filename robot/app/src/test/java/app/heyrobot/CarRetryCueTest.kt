// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot

import app.heyrobot.assistant.PanelKeepListening
import app.heyrobot.core.TtsStop
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * polish-car-3 round b (check-polish-car-3 items 1, 3, 4), on the app's side: in a car, "hey robot" then silence says the
 * sorry line, then the chime, then the microphone opens, so words said after the chime are heard; a refused listen isn't
 * tried again; only a stop you made (a spoken "stop" / « arrête », a tap, the volume key) ends the car's session.
 */
class CarRetryCueTest {
    private val root: File = Repo.root
    private fun code(path: String) = Source.strip(File(root, "app/src/main/java/app/heyrobot/assistant/$path").readText(), keepStrings = false)
    private fun session() = code("headset/HeadsetSession.kt")
    private fun listenRun() = session().substringAfter("private fun listen(capture: CaptureSource)").substringBefore("private fun watchReply(")

    @Test fun theSorryLineComesBeforeTheSessionHearsTheSilence() {
        val src = code("PanelController.kt")
        val i = src.indexOf("PanelHandsFree.heard(text.isBlank()")
        assertTrue("onFinal tells the session what it heard", i >= 0)
        val f = src.substring(src.lastIndexOf("override fun onFinal", i), src.indexOf("override fun onError", i))
        val sorry = f.indexOf("missedQuestion(NoQuestion.EMPTY)")
        assertTrue("nothing heard: the sorry line", sorry >= 0)
        assertTrue("the sorry line starts before the session's retry chimes", sorry < f.indexOf("PanelHandsFree.heard("))
    }

    @Test fun theSorryLineInEnglishAndFrench() {
        val s = File(root, "core/src/main/java/app/heyrobot/core/i18n/PanelStrings.kt").readText()
        assertTrue("the sorry line, as heard", "\"Sorry, I didn't catch that.\"" in s)
        assertTrue("its French", "\"Désolé, je n'ai pas compris.\"" in s)
    }

    @Test fun theRetrysChimeWaitsForTheVoiceThenTheMicrophoneOpens() {
        val apply = session().substringAfter("private fun apply(").substringBefore("private fun setCommunication(")
        val chime = apply.substringAfter("SessionEffect.Chime ->").substringBefore("is SessionEffect.Listen ->")
        assertTrue("the retry's chime is held while the sorry line plays, not played over it", "chimeOwed" in chime)
        val run = listenRun()
        val wait = run.indexOf("VoiceHub.tts.isSpeaking")
        val cue = run.indexOf("Cues.listening(")
        val open = run.indexOf("PanelController.handsFreeListen()")
        assertTrue("the held chime plays in the listen, once the voice is quiet", wait in 0 until cue)
        assertTrue("then the microphone opens, a chime's length later", cue < open)
    }

    @Test fun aRefusedListenIsNotTriedAgain() {
        val refused = listenRun().substringAfter("if (!PanelController.handsFreeListen())").substringBefore("\n")
        assertTrue("a refused first listen ends as the backstop does, not as a silence the car retries", "SessionEvent.ListenTimeout" in refused)
    }

    @Test fun onlyAStopYouMadeEndsTheCarsSession() {
        val hook = code("VoiceHub.kt").substringAfter("fun stopVoice(").substringBefore("PanelHandsFree.replyStopped()").substringAfterLast("\n")
        assertTrue("the panel closing or spoken replies turned off isn't your stop", "TtsStop.CLOSED" in hook && "TtsStop.MUTED" in hook)
        for (w in listOf(TtsStop.STOP_WORD, TtsStop.TAP, TtsStop.VOLUME_KEY, TtsStop.BUTTON, TtsStop.EARBUD))
            assertTrue("$w is yours: the car's session ends", PanelKeepListening.byYou(w))
    }
}
