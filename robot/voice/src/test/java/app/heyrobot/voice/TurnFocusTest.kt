// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.voice

import android.media.AudioManager
import app.heyrobot.core.Playback
import app.heyrobot.core.output.VolumePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.1, other apps' sound while you ask (TurnFocus): the focus asked for in each phase (a question listening, a short
 * answer, a long answer, OutputGuard's DUCK_OTHERS and PAUSE_OTHERS), the voice's request nested in the question's (one
 * requester: letting go of the voice never hands the focus back mid-turn), the release on every way a turn ends, as the
 * panel reports it (PanelMediaPause: keep while busy, end when idle, end now when closed), the safety limit, and calls
 * left alone. The port records what Android was asked, in order; its clock is driven by hand.
 */
class TurnFocusTest {
    private class FakePort : FocusKeeper.Port {
        var mode = AudioManager.MODE_NORMAL
        var ours = false
        val asked = mutableListOf<String>()
        /** Pending timers by runnable, with the time they fire. */
        val timers = LinkedHashMap<Runnable, Long>()
        var now = 0L
        override fun mayTake() = FocusPlan.mayTake(mode, ours)
        override fun request(gain: Int, p: Playback) { asked += "take ${name(gain)}${if (p == Playback.CALL) " call" else ""}" }
        override fun abandon() { asked += "give" }
        override fun later(r: Runnable, ms: Long) { timers[r] = now + ms }
        override fun cancel(r: Runnable) { timers.remove(r) }
        /** What the voices were told: wait (true) or go on (false). */
        val holds = mutableListOf<Boolean>()
        override fun hold(on: Boolean) { holds += on }
        /** Another app's music plays (the everyday set's note, §3.3). */
        var playingNow = false
        override fun playing() = playingNow

        /** Moves the clock on by [ms], running each timer that comes due. */
        fun pass(ms: Long) {
            val until = now + ms
            while (true) {
                val next = timers.entries.filter { it.value <= until }.minByOrNull { it.value } ?: break
                timers.remove(next.key)
                now = next.value
                next.key.run()
            }
            now = until
        }

        fun name(g: Int) = when (g) {
            FocusPlan.EXCLUSIVE -> "exclusive"
            FocusPlan.TRANSIENT -> "transient"
            FocusPlan.MAY_DUCK -> "duck"
            else -> "?$g"
        }
    }

    private val port = FakePort()
    private val k = FocusKeeper(port)
    private val sherpa = Any()
    private val phoneVoice = Any()
    private val grace = FocusKeeper.GRACE_MS

    /** The panel's view of a turn's phases (PanelMediaPause.check on each change). */
    private fun busy() = k.keep()
    private fun idle() = k.end(now = false)
    private fun speak(on: Boolean, owner: Any = sherpa, p: Playback = Playback.ASSISTANT) = k.speaking(owner, p, on)

    // ------------------------------------------------------------------ the focus per phase

    @Test fun thePlanPerPhase() {
        // A question listening (and everything after it in the turn): exclusive, the music pauses.
        assertEquals(FocusPlan.EXCLUSIVE, FocusPlan.gain(turn = true, speaking = false, pause = false, mayTake = true))
        assertEquals(FocusPlan.EXCLUSIVE, FocusPlan.gain(turn = true, speaking = true, pause = false, mayTake = true))
        assertEquals(FocusPlan.EXCLUSIVE, FocusPlan.gain(turn = true, speaking = true, pause = true, mayTake = true))
        // Outside a question: a short line ducks, a long answer pauses.
        assertEquals(FocusPlan.MAY_DUCK, FocusPlan.gain(turn = false, speaking = true, pause = false, mayTake = true))
        assertEquals(FocusPlan.TRANSIENT, FocusPlan.gain(turn = false, speaking = true, pause = true, mayTake = true))
        assertEquals(FocusPlan.NONE, FocusPlan.gain(turn = false, speaking = false, pause = true, mayTake = true))
        // During a call: never more than the voice asked before 1.1.
        assertEquals(FocusPlan.NONE, FocusPlan.gain(turn = true, speaking = false, pause = false, mayTake = false))
        assertEquals(FocusPlan.MAY_DUCK, FocusPlan.gain(turn = true, speaking = true, pause = true, mayTake = false))
        // Android's own values, so a typo can't swap them.
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE, FocusPlan.EXCLUSIVE)
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, FocusPlan.TRANSIENT)
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, FocusPlan.MAY_DUCK)
    }

    @Test fun outputGuardsVolumeMapsToTheVoicesAsk() {
        assertTrue(FocusPlan.pauses(VolumePolicy.PAUSE_OTHERS))
        for (v in listOf(VolumePolicy.NORMAL, VolumePolicy.DUCK_OTHERS, VolumePolicy.CALL)) assertFalse(v.name, FocusPlan.pauses(v))
    }

    @Test fun aReadingHoldsTheFocusBetweenItsPieces() {
        k.reading(true)
        speak(true)
        speak(false)
        // Between two pieces nothing is given back, so the music doesn't come in for a moment.
        assertEquals(listOf("take transient"), port.asked)
        k.reading(false)
        assertEquals(listOf("take transient", "give"), port.asked)
    }

    @Test fun aReadingTakesNoFocusDuringACall() {
        port.mode = AudioManager.MODE_IN_CALL
        k.reading(true)
        assertEquals(emptyList<String>(), port.asked)
    }

    @Test fun listeningTakesExclusiveFocusBeforeAnything() {
        assertTrue(k.listen())
        assertEquals(listOf("take exclusive"), port.asked)
        assertTrue(k.holding)
    }

    @Test fun aShortAnswerOutsideAQuestionDucks() {
        k.volume(VolumePolicy.DUCK_OTHERS)
        speak(true)
        speak(false)
        assertEquals(listOf("take duck", "give"), port.asked)
    }

    @Test fun aLongAnswerOutsideAQuestionPauses() {
        k.volume(VolumePolicy.PAUSE_OTHERS)
        speak(true)
        speak(false)
        assertEquals(listOf("take transient", "give"), port.asked)
    }

    @Test fun aLongSentenceLaterInTheRunTurnsTheDuckIntoAPauseAndNeverBack() {
        k.volume(VolumePolicy.DUCK_OTHERS)
        speak(true)
        k.volume(VolumePolicy.PAUSE_OTHERS)
        // The music has paused now, so OutputGuard sees nothing playing: the run stays paused.
        k.volume(VolumePolicy.NORMAL)
        speak(false)
        // The next run starts from its own first sentence.
        k.volume(VolumePolicy.DUCK_OTHERS)
        speak(true)
        speak(false)
        assertEquals(listOf("take duck", "take transient", "give", "take duck", "give"), port.asked)
    }

    @Test fun callAudioKeepsItsAttributesOutsideAQuestion() {
        speak(true, p = Playback.CALL)
        assertEquals(listOf("take duck call"), port.asked)
    }

    // ------------------------------------------------------------------ nesting

    @Test fun theVoiceNestsInsideTheQuestionAndNeverHandsTheFocusBack() {
        k.listen()
        busy() // transcribing
        busy() // thinking
        k.volume(VolumePolicy.PAUSE_OTHERS)
        speak(true)
        // A streamed answer: the voice stops between two sentences while the next is written.
        speak(false)
        port.pass(2_000)
        speak(true)
        speak(false)
        assertEquals("only the question's request, never let go while the turn runs", listOf("take exclusive"), port.asked)
        assertEquals(FocusPlan.EXCLUSIVE, k.gain)
        idle()
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun theVoiceInCallAudioKeepsTheQuestionsRequest() {
        k.listen()
        port.ours = true // CallAudio.begin: Robot's own communication mode
        port.mode = AudioManager.MODE_IN_COMMUNICATION
        speak(true, p = Playback.CALL)
        speak(false, p = Playback.CALL)
        port.ours = false
        port.mode = AudioManager.MODE_NORMAL
        idle()
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun thePhonesVoiceTakingOverFromRobotsKeepsTheTurn() {
        k.listen()
        speak(true, sherpa)
        // SherpaTextToSpeech.fallBack: it lets go, the phone's voice carries on.
        speak(false, sherpa)
        speak(true, phoneVoice)
        speak(false, phoneVoice)
        assertEquals(listOf("take exclusive"), port.asked)
    }

    // ------------------------------------------------------------------ every way a turn ends

    /** A spoken question, its answer said aloud, then the panel idle: the music comes back after the grace. */
    @Test fun theAnswerSpoken() {
        k.listen()
        busy(); busy()
        speak(true)
        busy() // the panel shows "speaking"
        speak(false)
        idle()
        port.pass(grace - 1)
        assertEquals(listOf("take exclusive"), port.asked)
        port.pass(1)
        assertEquals(listOf("take exclusive", "give"), port.asked)
        assertFalse(k.holding)
    }

    @Test fun theReplyOnlyOnScreen() {
        k.listen()
        busy(); busy(); busy() // transcribing, thinking, answering on screen
        idle()
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun cancelledWhileListening() {
        k.listen()
        // Stop: the question is dropped and the panel goes idle.
        idle()
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun cancelledWhileTheAnswerIsSpoken() {
        k.listen()
        busy()
        speak(true)
        idle() // Stop: the panel is idle at once, the voice stops a moment later
        port.pass(grace * 3)
        assertEquals("not while the voice still plays", listOf("take exclusive"), port.asked)
        speak(false)
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun thePanelClosed() {
        k.listen()
        busy()
        k.end(now = true)
        assertEquals("at once, without the grace", listOf("take exclusive", "give"), port.asked)
        assertTrue(port.timers.isEmpty())
    }

    @Test fun thePanelClosedWhileTheVoiceFinishes() {
        k.listen()
        speak(true)
        k.end(now = true)
        assertEquals(listOf("take exclusive"), port.asked)
        speak(false)
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun nothingHeard() {
        k.listen()
        idle() // "I didn't catch that": a chime, the panel idle
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun nothingHeardWithSorrySaidAloud() {
        k.listen()
        speak(true) // "Sorry, I didn't catch that."
        idle()
        speak(false)
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun anError() {
        k.listen()
        busy(); busy()
        idle() // failReply
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun aHeadsetSessionsFollowUpWindowClosing() {
        k.listen()
        busy()
        speak(true)
        speak(false)
        // The panel is idle, but the session holds the turn (PanelMediaPause): its chime, then the follow-up listen.
        busy()
        port.pass(850)
        k.listen()
        port.pass(6_000)
        // The window closes with nothing said (stopListeningQuietly): the panel idle, the session over.
        idle()
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun aListenThatFollowsAtOnceKeepsTheMusicPaused() {
        k.listen()
        speak(true)
        speak(false)
        idle()
        // 0.7's listen 350 ms after a message read aloud, or a card's answer.
        port.pass(350)
        k.listen()
        port.pass(grace * 2)
        assertEquals(listOf("take exclusive"), port.asked)
    }

    @Test fun theSafetyLimit() {
        k.listen()
        busy() // thinking, and then nothing more ever comes
        port.pass(FocusKeeper.SAFETY_MS - 1)
        assertEquals(listOf("take exclusive"), port.asked)
        port.pass(1)
        assertEquals(listOf("take exclusive", "give"), port.asked)
        assertFalse(k.holding)
        // The panel ending the turn later changes nothing.
        idle()
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun theSafetyLimitCountsFromTheLastThingHeardSpokenOrDone() {
        k.listen()
        port.pass(40_000)
        busy()
        port.pass(40_000)
        speak(true)
        // An answer read for longer than the limit keeps the music paused.
        port.pass(FocusKeeper.SAFETY_MS * 2)
        assertEquals(listOf("take exclusive"), port.asked)
        speak(false)
        port.pass(FocusKeeper.SAFETY_MS)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun theSafetyLimitIsAMinute() {
        assertEquals(60_000L, FocusKeeper.SAFETY_MS)
        assertTrue(FocusKeeper.GRACE_MS in 351L..600L)
    }

    // ------------------------------------------------------------------ left alone

    @Test fun aTypedQuestionTakesNoFocusOfItsOwn() {
        busy(); busy()
        idle()
        port.pass(grace)
        speak(true)
        speak(false)
        assertEquals("only the voice's own request, as before", listOf("take duck", "give"), port.asked)
    }

    @Test fun anotherAppsCallIsLeftAlone() {
        port.mode = AudioManager.MODE_IN_COMMUNICATION
        assertFalse(k.listen())
        busy()
        speak(true)
        k.volume(VolumePolicy.PAUSE_OTHERS)
        speak(false)
        idle()
        port.pass(FocusKeeper.SAFETY_MS)
        assertEquals("nothing more than the voice asked before 1.1", listOf("take duck", "give"), port.asked)
        assertTrue(port.timers.isEmpty())
    }

    @Test fun noCallModeIsEverTakenOverEvenWhileRobotHoldsARoute() {
        // A phone call, its ringing or call screening: never, even while a headset session holds Robot's route.
        for (mode in listOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_RINGTONE, AudioManager.MODE_CALL_SCREENING, AudioManager.MODE_CALL_REDIRECT,
            AudioManager.MODE_COMMUNICATION_REDIRECT, -1)) for (ours in listOf(false, true)) {
            assertFalse("$mode $ours", FocusPlan.mayTake(mode, ours))
            val p = FakePort().also { it.mode = mode; it.ours = ours }
            val keeper = FocusKeeper(p)
            assertFalse(keeper.listen())
            keeper.volume(VolumePolicy.PAUSE_OTHERS)
            keeper.speaking(sherpa, Playback.ASSISTANT, true)
            keeper.speaking(sherpa, Playback.ASSISTANT, false)
            keeper.end(now = true)
            assertEquals("$mode $ours: only the voice's ducking, as before 1.1", listOf("take duck", "give"), p.asked)
        }
        // Another app's call in communication mode, but not Robot's own.
        assertFalse(FocusPlan.mayTake(AudioManager.MODE_IN_COMMUNICATION, robotHolds = false))
        assertTrue(FocusPlan.mayTake(AudioManager.MODE_IN_COMMUNICATION, robotHolds = true))
        assertTrue(FocusPlan.mayTake(AudioManager.MODE_NORMAL, robotHolds = false))
        assertTrue(FocusPlan.mayTake(AudioManager.MODE_NORMAL, robotHolds = true))
    }

    @Test fun aHeadsetSessionsOwnCommunicationModeIsNoCall() {
        port.mode = AudioManager.MODE_IN_COMMUNICATION
        port.ours = true
        assertTrue(k.listen())
        assertEquals(listOf("take exclusive"), port.asked)
    }

    @Test fun aCallStartingInTheTurnIsNotTakenOver() {
        k.listen()
        port.mode = AudioManager.MODE_IN_COMMUNICATION
        speak(true)
        speak(false)
        idle()
        port.pass(grace)
        assertEquals(listOf("take exclusive", "take duck", "give"), port.asked)
    }

    @Test fun musicYouStartInTheTurnIsNotPausedAgain() {
        k.listen()
        // "Play music": the player takes the focus for good.
        k.lostForGood()
        speak(true) // "OK."
        speak(false)
        k.listen() // the session's follow-up
        idle()
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
        // The next question pauses again.
        k.listen()
        assertEquals(listOf("take exclusive", "give", "take exclusive"), port.asked)
    }

    @Test fun aLateLossAfterLettingGoChangesNothing() {
        k.listen()
        idle()
        port.pass(grace)
        k.lostForGood()
        speak(true)
        assertEquals(listOf("take exclusive", "give", "take duck"), port.asked)
    }

    @Test fun keepAndEndWithoutAQuestionDoNothing() {
        busy()
        idle()
        k.end(now = true)
        port.pass(FocusKeeper.SAFETY_MS)
        assertEquals(emptyList<String>(), port.asked)
        assertTrue(port.timers.isEmpty())
    }

    // The everyday set's music (everyday-set-plan.md §3.3, D3).

    @Test fun playLetsGoAtOnceAndAFollowUpListenInTheTurnTakesNothing() {
        k.listen()
        // "Next song": Robot lets go before the key, so the player takes the focus cleanly.
        k.yieldToPlayer()
        assertEquals(listOf("take exclusive", "give"), port.asked)
        assertEquals(FocusPlan.NONE, k.gain)
        // A line spoken in the same turn, and a headset session's follow-up listen, don't pause the song again.
        speak(true)
        speak(false)
        k.listen()
        busy()
        idle()
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
        // Once the turn is over, Robot's voice asks as before, and the next question pauses again.
        speak(true)
        speak(false)
        k.listen()
        assertEquals(listOf("take exclusive", "give", "take duck", "give", "take exclusive"), port.asked)
    }

    @Test fun pauseKeepsTheFocusUntilTheTurnEnds() {
        k.listen()
        // "Pause the music": the key goes while Robot holds the focus; nothing changes until the turn is over.
        idle()
        assertEquals(listOf("take exclusive"), port.asked)
        port.pass(grace)
        assertEquals(listOf("take exclusive", "give"), port.asked)
    }

    @Test fun yieldingWithoutAQuestionDoesNothing() {
        k.yieldToPlayer()
        speak(true)
        assertEquals(listOf("take duck"), port.asked)
    }

    @Test fun theTurnNotesWhatPlayedBeforeItsFocusPausedIt() {
        assertEquals(null, k.playingNote)
        port.playingNow = true
        k.listen()
        assertEquals(true, k.playingNote)
        // Robot's focus paused the music: a follow-up listen keeps the first note.
        port.playingNow = false
        k.listen()
        assertEquals(true, k.playingNote)
        idle()
        port.pass(grace)
        // No question holds the turn (a typed one): no note; the caller asks itself.
        assertEquals(null, k.playingNote)
        k.listen()
        assertEquals(false, k.playingNote)
    }

    @Test fun robotsOwnVoiceIsNeverNotedAsMusic() {
        port.playingNow = true
        speak(true)
        // You start asking while Robot speaks: what plays may be Robot itself.
        k.listen()
        assertEquals(false, k.playingNote)
    }

    @Test fun duringACallNothingIsNoted() {
        port.playingNow = true
        port.mode = AudioManager.MODE_IN_CALL
        assertFalse(k.listen())
        assertEquals(null, k.playingNote)
    }

    // polish-car-5 round c (the check's "Tests' gaps"): a ring, both caps, the call re-arm, guideDone, the want-null clear.
    private val answerVoice = Any()

    /** Car mode: you asked, and Robot's answer is being said (it holds the focus). */
    private fun answering() {
        assertTrue(k.listen())
        k.speaking(answerVoice, Playback.ASSISTANT, true)
    }

    @Test fun aRingWaitsPastTheCapUntilTheCallIsOver() {
        answering()
        val asked = port.asked.size
        port.mode = AudioManager.MODE_RINGTONE
        k.shortLoss() // the ringtone takes the focus for a moment (LOSS_TRANSIENT)
        assertTrue(k.waiting)
        port.pass(25_000) // it rings well past the 10 s cap
        assertTrue("the answer doesn't come back over the ringtone", k.waiting)
        assertEquals("nothing is asked while it rings", asked, port.asked.size)
        port.mode = AudioManager.MODE_IN_CALL
        port.pass(60_000) // you answered: a minute's call
        assertTrue("nor during the call", k.waiting)
        port.mode = AudioManager.MODE_NORMAL // hung up, and no focus comes back to Robot
        port.pass(10_000)
        assertFalse("the cap's next look after the call lets the answer go on", k.waiting)
        assertEquals(listOf(true, false), port.holds)
    }

    @Test fun aShortLossWithNoCallEndsAtTheCap() {
        answering()
        k.shortLoss() // your maps app's instruction, and the focus never comes back
        port.pass(9_000)
        assertTrue("9 s on, the answer still waits", k.waiting)
        port.pass(1_000)
        assertFalse("10 s on, the answer goes on", k.waiting)
        assertEquals(listOf(true, false), port.holds)
    }

    @Test fun aGuidanceWaitDuringARingLastsTheCall() {
        answering()
        port.mode = AudioManager.MODE_RINGTONE
        k.guidance(true)
        port.pass(25_000)
        assertTrue("an instruction's wait past its cap still waits for the ringing call", k.waiting)
        port.mode = AudioManager.MODE_NORMAL
        port.pass(10_000)
        assertFalse("the call is over: the answer goes on", k.waiting)
    }

    @Test fun oneInstructionHoldsTheAnswerOnceAndTheNextOneHoldsAgain() {
        answering()
        k.guidance(true)
        port.pass(10_000) // the instruction's player is still listed at the cap
        assertFalse("the cap lets the answer go on", k.waiting)
        k.guidance(true) // the same instruction reported again
        assertFalse("the same instruction doesn't hold the answer twice", k.waiting)
        k.guidance(false) // it ends
        k.guidance(true) // the next instruction
        assertTrue("the next one holds the answer again", k.waiting)
        k.guidance(false)
        assertFalse(k.waiting)
    }

    @Test fun aQuestionClosedDuringAnInstructionLeavesNoWaitBehind() {
        assertTrue(k.listen())
        k.shortLoss() // your maps app speaks while Robot listens
        assertTrue(k.waiting)
        k.end(now = true) // you closed the panel
        assertFalse("nothing waits once the turn is over", k.waiting)
        assertEquals("give", port.asked.last())
        assertEquals(false, port.holds.last())
        assertTrue(k.listen()) // the next question
        assertEquals("the next question takes the focus at once", "take exclusive", port.asked.last())
        assertFalse(k.waiting)
    }
}
