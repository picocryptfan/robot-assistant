// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * polish-car-3 round b (check-polish-car-3 item 2): car mode with no car audio link listens on the phone with no session.
 * "Hey Robot" then silence gets the sorry line, then the chime, then one more listen on the phone's microphone; a second
 * silence ends it. Earbuds outside car mode, and a car's own session (its machine's retry), never take this path.
 */
class CarPhoneRetryTest {
    private val root: File = Repo.root
    private fun code(path: String) = Source.strip(File(root, "app/src/main/java/app/heyrobot/assistant/$path").readText(), keepStrings = false)
    private fun hands() = code("handsfree/PanelHandsFree.kt")
    private fun panel() = code("PanelController.kt")

    @Test fun carModeWithNoCarLinkOwesOneMoreListen() {
        val phone = hands().substringAfter("fun onShow(").substringAfter("CarTurn.listensOnPhone(").substringBefore("return Show(speak = true, listenNow")
        assertTrue("the phone's own listen in car mode owes one retry", "phoneRetry = true" in phone)
    }

    @Test fun theRetryIsOnceAndOnlyInCarModeWithNoSession() {
        val h = hands()
        val r = h.substringAfter("fun retryOnPhone()", "").substringBefore("\n")
        assertTrue("once: the retry is used up", "phoneRetry = false" in r)
        assertTrue("car mode only, never earbuds or a car session (its machine retries)", "CarModeController.on" in r && "session == null" in r)
        assertTrue("a new show starts with none owed", "phoneRetry = false" in h.substringAfter("private fun reset()").substringBefore("fun heard("))
        assertTrue("a question heard uses it up", "phoneRetry = false" in h.substringAfter("fun heard(empty: Boolean").substringBefore("fun atReplyEnd("))
    }

    @Test fun anEmptyTranscriptSaysSorryThenListensAgain() {
        val src = panel()
        val i = src.indexOf("PanelHandsFree.heard(text.isBlank()")
        val f = src.substring(src.lastIndexOf("override fun onFinal", i), src.indexOf("override fun onError", i))
        val sorry = f.indexOf("missedQuestion(NoQuestion.EMPTY)")
        val retry = f.indexOf("PanelHandsFree.retryOnPhone()")
        assertTrue("an empty transcript in car mode on the phone listens again", retry >= 0)
        assertTrue("after the sorry line", sorry in 0 until retry)
    }

    @Test fun noSpeechListensAgain() {
        val src = panel()
        val i = src.indexOf("keepListening.missed(reason == SpeechToText.Reason.NO_SPEECH)")
        val e = src.substring(i, src.indexOf("if (_state.value.speak) VoiceHub.tts.prewarm()", i)).substringAfter("cue(Cue.CHIME)", "")
        assertTrue("no speech in car mode on the phone listens again, after the missed chime", "PanelHandsFree.retryOnPhone()" in e && "NO_SPEECH" in e)
    }

    @Test fun theSecondListenWaitsForTheVoiceThenChimes() {
        val l = panel().substringAfter("private fun listenAfterVoice()", "").substringBefore("private fun ")
        val wait = l.indexOf("VoiceHub.tts.isSpeaking")
        val cue = l.indexOf("Cues.listening(")
        val open = l.indexOf("handsFreeListen()")
        assertTrue("the sorry line first, then the chime", wait in 0 until cue)
        assertTrue("then the microphone, a chime's length later", cue < open)
        assertTrue("never on a closed panel", "shown" in l)
    }
}
