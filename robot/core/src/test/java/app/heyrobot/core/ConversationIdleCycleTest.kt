// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-conversation-idle-stop-c, L8: a pause that comes and goes by itself (heat, another app taking the microphone)
 * can't keep a session open with nobody talking: forty minutes with no line saved ends it, paused or not.
 */
class ConversationIdleCycleTest {
    private val t0 = 5_000L
    private fun min(m: Int) = t0 + m * 60_000L

    /** The review's case: 9 minutes running, 25 paused, again and again, nobody talking. Ticks once a minute. */
    private fun firstEnd(idle: IdleStop, lines: (Int) -> Int = { 0 }, busy: Boolean = false, upTo: Int = 300): Int? {
        for (m in 0..upTo) {
            val paused = m % 34 >= 9
            if (idle.tick(min(m), lines(m), paused = paused, busy = busy && !paused)) return m
        }
        return null
    }

    @Test fun aPauseThatComesAndGoesEndsAfterFortyMinutesWithNobodyTalking() {
        val idle = IdleStop(t0)
        assertEquals(40, firstEnd(idle))
        assertEquals(40, idle.minutes)
        assertFalse(idle.endedPaused)
    }

    @Test fun aLineSavedStartsTheFortyMinutesAgain() {
        // A line at minute 36 (running): the cycle then ends forty minutes later, at 76 (paused then: 76 % 34 = 8, running).
        assertEquals(76, firstEnd(IdleStop(t0), lines = { if (it >= 36) 1 else 0 }))
    }

    @Test fun openSpeechHoldsTheFortyMinutesBackForTheGraceOnly() {
        // Busy at every running tick: held to 42 (40 + 2), running then.
        assertEquals(42, firstEnd(IdleStop(t0), busy = true))
    }

    @Test fun theOtherLimitsStillSpeakForThemselves() {
        val running = IdleStop(t0)
        assertTrue(running.ends(min(10), paused = false, busy = false))
        assertEquals(10, running.minutes)
        val paused = IdleStop(t0)
        assertFalse(paused.ends(min(5), paused = false, busy = false))
        assertFalse(paused.ends(min(6), paused = true, busy = false))
        assertFalse(paused.ends(min(35), paused = true, busy = false))
        assertTrue(paused.ends(min(36), paused = true, busy = false))
        assertTrue(paused.endedPaused)
        assertEquals(30, paused.minutes)
    }
}
