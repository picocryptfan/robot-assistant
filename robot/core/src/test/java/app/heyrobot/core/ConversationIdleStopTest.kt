// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** conversation-idle-stop: a forgotten Conversation mode ends after ten minutes with nobody talking, on a fake clock. */
class ConversationIdleStopTest {
    private val t0 = 5_000L
    private fun min(m: Int, s: Int = 0) = t0 + m * 60_000L + s * 1_000L

    @Test fun nineFiftyNineKeepsItAndTenMinutesEndsIt() {
        val idle = IdleStop(t0)
        assertFalse(idle.ends(min(9, 59), paused = false, busy = false))
        assertTrue(idle.ends(min(10), paused = false, busy = false))
    }

    @Test fun speechAtNineMinutesStartsTheTenMinutesAgain() {
        val idle = IdleStop(t0)
        assertFalse(idle.ends(min(9), paused = false, busy = false))
        idle.heard(min(9))
        assertFalse(idle.ends(min(10), paused = false, busy = false))
        assertFalse(idle.ends(min(18, 59), paused = false, busy = false))
        assertTrue(idle.ends(min(19), paused = false, busy = false))
    }

    // Noise opens a segment that decodes to nothing: it holds the end only while open, and never starts the time again.
    @Test fun noiseDoesntKeepItGoing() {
        val idle = IdleStop(t0)
        assertFalse(idle.ends(min(10), paused = false, busy = true))
        assertTrue(idle.ends(min(10, 30), paused = false, busy = false))
        // Steady noise the detector takes for speech: the grace runs out.
        val steady = IdleStop(t0)
        assertFalse(steady.ends(min(11, 59), paused = false, busy = true))
        assertTrue(steady.ends(min(12), paused = false, busy = true))
    }

    @Test fun someoneMidAnswerIsntCutOff() {
        val idle = IdleStop(t0)
        assertFalse(idle.ends(min(10), paused = false, busy = true))
        assertFalse(idle.ends(min(10, 50), paused = false, busy = true))
        idle.heard(min(10, 55))
        assertFalse(idle.ends(min(11), paused = false, busy = false))
        assertFalse(idle.ends(min(20, 54), paused = false, busy = false))
        assertTrue(idle.ends(min(20, 55), paused = false, busy = false))
    }

    // The microphone is closed while paused: the old half hour applies, and going on gives ten fresh minutes.
    @Test fun pausedItEndsAfterHalfAnHourAndGoingOnStartsAgain() {
        val idle = IdleStop(t0)
        assertFalse(idle.ends(min(5), paused = true, busy = false))
        assertFalse(idle.ends(min(29, 59), paused = true, busy = false))
        assertFalse(idle.ends(min(29, 59) + 1, paused = false, busy = false))
        assertFalse(idle.ends(min(39, 59), paused = false, busy = false))
        assertTrue(idle.ends(min(40), paused = false, busy = false))
        val left = IdleStop(t0)
        assertTrue(left.ends(min(30), paused = true, busy = false))
    }

    @Test fun robotsOwnVoiceOpensNoSegment() {
        val rules = SegmentRules()
        val loud = FloatArray(rules.frameSamples) { 0.3f }
        val robot = SegmentCutter(rules)
        repeat(200) { robot.frame(loud, speech = true, robotSpeaking = true) }
        assertFalse(robot.open)
        val person = SegmentCutter(rules)
        repeat(200) { person.frame(loud, speech = true, robotSpeaking = false) }
        assertTrue(person.open)
    }

    // Locked, the notice says to unlock first unless conversation mode may start on the lock screen; unlocked, never.
    @Test fun theNoticeAsksToUnlockOnlyWhereItCantStartLocked() {
        val allowed = RobotSettings(convStartLocked = true)
        val notAllowed = RobotSettings(convStartLocked = false)
        assertFalse(IdleStop.unlockFirst(false, notAllowed))
        assertFalse(IdleStop.unlockFirst(false, allowed))
        assertFalse(IdleStop.unlockFirst(true, allowed))
        assertTrue(IdleStop.unlockFirst(true, notAllowed))
    }

    // fix-conversation-idle-stop, M2: the end says which limit fired, and its minutes.
    @Test fun aPausedSessionsEndSaysPausedAndThirtyMinutes() {
        val running = IdleStop(t0)
        assertTrue(running.ends(min(10), paused = false, busy = false))
        assertFalse(running.endedPaused)
        assertEquals(10, running.minutes)
        val paused = IdleStop(t0)
        assertFalse(paused.ends(min(29, 59), paused = true, busy = false))
        assertTrue(paused.ends(min(30), paused = true, busy = false))
        assertTrue(paused.endedPaused)
        assertEquals(30, paused.minutes)
    }

    // fix-conversation-idle-stop, L2: the tick's wiring, a new line count is speech heard; the same count is not.
    @Test fun theTickTakesANewLineCountAsSpeech() {
        val idle = IdleStop(t0)
        assertFalse(idle.tick(t0, savedLines = 0, paused = false, busy = false))
        assertFalse(idle.tick(min(9), savedLines = 1, paused = false, busy = false))
        assertFalse(idle.tick(min(18, 59), savedLines = 1, paused = false, busy = false))
        assertTrue(idle.tick(min(19), savedLines = 1, paused = false, busy = false))
        val held = IdleStop(t0)
        assertFalse(held.tick(t0, savedLines = 4, paused = false, busy = false))
        assertFalse(held.tick(min(10), savedLines = 4, paused = false, busy = true))
        assertTrue(held.tick(min(12), savedLines = 4, paused = false, busy = true))
        val paused = IdleStop(t0)
        assertFalse(paused.tick(t0, savedLines = 4, paused = true, busy = false))
        assertFalse(paused.tick(min(10), savedLines = 4, paused = true, busy = false))
        assertTrue(paused.tick(min(30), savedLines = 4, paused = true, busy = false))
    }

    // fix-conversation-idle-stop, M1: the way to start again works with your settings.
    @Test fun theNoticeNamesAPhraseThatWorksOrTheStartButton() {
        val s = RobotSettings()
        assertEquals(IdleStop.Again("Hey Robot"), IdleStop.again(s, wakeListens = true, locked = false))
        assertEquals(IdleStop.Again(null), IdleStop.again(s.copy(wakeWord = false), wakeListens = true, locked = false))
        assertEquals(IdleStop.Again(null), IdleStop.again(s, wakeListens = false, locked = false))
        val own = s.copy(wakePhrases = listOf(WakePhrase(1, "hey robot", enabled = false), WakePhrase(2, "computer"), WakePhrase(3, "jarvis")))
        assertEquals(IdleStop.Again("Computer"), IdleStop.again(own, wakeListens = true, locked = false))
        val both = s.copy(wakePhrases = listOf(WakePhrase(2, "computer"), WakePhrase(1, "Hey Robot")))
        assertEquals(IdleStop.Again("Hey Robot"), IdleStop.again(both, wakeListens = true, locked = false))
        val none = s.copy(wakePhrases = listOf(WakePhrase(1, "hey robot", enabled = false)))
        assertEquals(IdleStop.Again(null), IdleStop.again(none, wakeListens = true, locked = false))
        val locked = IdleStop.again(s.copy(convStartLocked = false), wakeListens = true, locked = true)
        assertTrue(locked.unlock)
    }

    // fix-conversation-idle-stop-b, M4: the microphone is said to be off only when the wake word doesn't keep it open.
    @Test fun theMicrophoneIsSaidOffOnlyWhenNothingListensOn() {
        assertEquals(IdleStop.Stopped.TRANSCRIBING, IdleStop.stopped(paused = false, wakeListens = true))
        assertEquals(IdleStop.Stopped.MICROPHONE, IdleStop.stopped(paused = false, wakeListens = false))
        assertEquals(IdleStop.Stopped.PAUSED, IdleStop.stopped(paused = true, wakeListens = true))
        assertEquals(IdleStop.Stopped.PAUSED, IdleStop.stopped(paused = true, wakeListens = false))
    }

    // fix-conversation-idle-stop-b, L4: the thirty minutes count from when the pause began, not from the last line.
    @Test fun aPauseAfterNineQuietMinutesLastsThirtyMinutes() {
        val idle = IdleStop(t0)
        assertFalse(idle.ends(min(9), paused = false, busy = false))
        assertFalse(idle.ends(min(9), paused = true, busy = false))
        assertFalse(idle.ends(min(30), paused = true, busy = false))
        assertFalse(idle.ends(min(38, 59), paused = true, busy = false))
        assertTrue(idle.ends(min(39), paused = true, busy = false))
        assertTrue(idle.endedPaused)
        assertEquals(30, idle.minutes)
    }

    // fix-conversation-idle-stop-b, L5: with no phrase to say, locked, and no start on the lock screen, it says to unlock.
    @Test fun theTapPathSaysToUnlockWhereALockedStartIsRefused() {
        val off = RobotSettings().copy(wakeWord = false, convStartLocked = false)
        assertEquals(IdleStop.Again(null, unlock = true), IdleStop.again(off, wakeListens = false, locked = true))
        assertEquals(IdleStop.Again(null), IdleStop.again(off, wakeListens = false, locked = false))
        assertEquals(IdleStop.Again(null), IdleStop.again(off.copy(convStartLocked = true), wakeListens = false, locked = true))
    }
}
