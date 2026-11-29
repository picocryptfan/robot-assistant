// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// fix-caller-name-contact-call: Android screens only numbers not in your contacts, so a contact who calls within the
// notice's minute gets no onScreenCall to clear it. The audio mode says when the screened call is over.
// fix-caller-name-silent-ring (review M2): by behaviour, through a fake audio mode: the mode table, the end, the counter.
class CallerCallEndTest {
    /** The phone's audio mode, moved by hand; [changed] is the listener while one is registered. */
    private class FakeModes(var mode: Int = NORMAL) : CallerCallEnd.Modes {
        var changed: ((Int) -> Unit)? = null
        override fun now() = mode
        override fun listen(changed: (Int) -> Unit): Boolean { this.changed = changed; return true }
        override fun stop() { changed = null }
        fun to(vararg modes: Int) = modes.forEach { mode = it; changed?.invoke(it) }
    }

    private var cancels = 0
    private var now = 0L // ms since screening
    private fun end(modes: FakeModes) = CallerCallEnd(modes, { now }) { cancels++ }

    @Test fun aContactsCallAfterTheEndFindsNothingUp() {
        val m = FakeModes()
        end(m).ring(on = true)
        assertEquals(1, cancels) // the last caller's notice
        m.to(RINGTONE, NORMAL) // declined, missed or hung up: its notice comes down here
        assertEquals(2, cancels)
        m.to(RINGTONE, IN_CALL, NORMAL) // the contact's call, answered: nothing left to end
        assertEquals(2, cancels)
    }

    @Test fun notBeforeItRings() {
        val m = FakeModes()
        end(m).ring(on = true)
        m.to(NORMAL)
        assertEquals(1, cancels)
        m.to(RINGTONE, NORMAL)
        assertEquals(2, cancels)
    }

    @Test fun aWaitingCallEndsWithTheLastCall() {
        val m = FakeModes(IN_CALL) // another call was already on
        end(m).ring(on = true)
        m.to(NORMAL)
        assertEquals(2, cancels)
    }

    @Test fun theLatestScreenedCallTakesOver() {
        val m = FakeModes()
        val e = end(m)
        e.ring(on = true)
        m.to(RINGTONE)
        e.ring(on = true) // a second unknown call while the first rings
        m.to(NORMAL)
        assertEquals(3, cancels)
        m.to(RINGTONE, NORMAL)
        assertEquals(3, cancels)
    }

    @Test fun nothingScreenedNothingEnds() {
        val e = end(FakeModes())
        e.changed(RINGTONE)
        e.changed(NORMAL)
        assertEquals(0, cancels)
    }

    /** Review L2: with Caller name off nothing listens; on, the listener lasts until the call is over. */
    @Test fun listensOnlyWhileOnAndInACall() {
        val m = FakeModes()
        val e = end(m)
        e.ring(on = false)
        assertEquals(1, cancels) // the last notice still comes down
        assertNull(m.changed)
        e.ring(on = true)
        assertNotNull(m.changed)
        m.to(RINGTONE, NORMAL)
        assertNull(m.changed)
        e.ring(on = true)
        m.to(RINGTONE)
        e.ring(on = false) // switched off, then another unknown call
        assertNull(m.changed)
    }

    /**
     * Review H1: on vibrate, silent or Do Not Disturb, Telecom never sets RINGTONE, so a declined or missed call shows no
     * end. Its notice lives a ring's length instead of a minute.
     */
    @Test fun aSilentRingDeclinedTimesOutWithTheRing() {
        val m = FakeModes()
        end(m).ring(on = true)
        m.to(NORMAL, NORMAL) // declined at 5 s, then a contact's silent ring: the mode never moves
        assertEquals(1, cancels) // no end seen
        assertEquals(30_000L, CallerCallEnd.noticeMs(ringerNormal = false, ringVolume = 5, filterAll = true, ringtoneSet = true)) // vibrate or silent
        assertEquals(30_000L, CallerCallEnd.noticeMs(ringerNormal = true, ringVolume = 0, filterAll = true, ringtoneSet = true))
        assertEquals(30_000L, CallerCallEnd.noticeMs(ringerNormal = true, ringVolume = 5, filterAll = false, ringtoneSet = true)) // Do Not Disturb
        assertEquals(30_000L, CallerCallEnd.noticeMs(ringerNormal = true, ringVolume = 5, filterAll = true, ringtoneSet = false)) // None (review L1)
        assertEquals(60_000L, CallerCallEnd.noticeMs(ringerNormal = true, ringVolume = 5, filterAll = true, ringtoneSet = true)) // heard: its end is seen
    }

    /**
     * fix-caller-name-silent-ring-b (review M1): Do Not Disturb lets starred contacts through, so an unknown call rings
     * silently (the mode stays normal) and a starred contact's call 10 s later rings aloud. That ring is another call's:
     * the unknown call's notice comes down with it, and nothing is watched after.
     */
    @Test fun aRingFirstSeenLateIsAnotherCalls() {
        val m = FakeModes()
        end(m).ring(on = true)
        m.to(NORMAL)
        now = 10_000L
        m.to(RINGTONE) // the starred contact's ring
        assertEquals(2, cancels)
        assertNull(m.changed)
        m.to(IN_CALL, NORMAL)
        assertEquals(2, cancels)
    }

    /** Review M1: the watched call's own ring, seen within 5 s of screening, still waits for the call's end. */
    @Test fun aRingSeenSoonIsTheCallsOwn() {
        val m = FakeModes()
        end(m).ring(on = true)
        now = 4_000L
        m.to(RINGTONE)
        assertEquals(1, cancels)
        now = 40_000L
        m.to(IN_CALL) // answered
        assertEquals(1, cancels)
        m.to(NORMAL)
        assertEquals(2, cancels)
    }

    /** Review M1: a silent ring answered late: IN_CALL isn't a ring, so the notice stays through the call to its end. */
    @Test fun aSilentRingAnsweredLateEndsWithTheCall() {
        val m = FakeModes()
        end(m).ring(on = true)
        now = 12_000L
        m.to(IN_CALL)
        assertEquals(1, cancels)
        m.to(NORMAL)
        assertEquals(2, cancels)
    }

    /**
     * fix-caller-name-silent-ring-b (review L4): the listener comes before the mode is read. A ring that starts between
     * the two sends no event, so it's seen only if the read comes second; swap them in ring() and this fails.
     */
    @Test fun aRingStartingAsTheListenerComesIsSeen() {
        val m = object : CallerCallEnd.Modes {
            var mode = NORMAL
            var changed: ((Int) -> Unit)? = null
            override fun now() = mode
            override fun listen(changed: (Int) -> Unit): Boolean { this.changed = changed; mode = RINGTONE; return true }
            override fun stop() { changed = null }
        }
        CallerCallEnd(m, { now }) { cancels++ }.ring(on = true)
        m.mode = NORMAL
        m.changed?.invoke(NORMAL)
        assertEquals(2, cancels)
    }

    @Test fun aSearchInTimePosts() {
        val m = FakeModes()
        val e = end(m)
        val n = e.ring(on = true)
        m.to(RINGTONE)
        var shown = false
        e.post(n) { shown = true }
        assertTrue(shown)
    }

    @Test fun aSearchFinishingAfterItsCallPostsNothing() {
        val m = FakeModes()
        val e = end(m)
        val n = e.ring(on = true)
        m.to(RINGTONE, NORMAL)
        var shown = false
        e.post(n) { shown = true }
        assertFalse(shown)
    }

    @Test fun aLaterCallStopsAnEarlierSearch() {
        val e = end(FakeModes())
        val first = e.ring(on = true)
        val second = e.ring(on = true)
        val shown = mutableListOf<Long>()
        e.post(first) { shown += first }
        e.post(second) { shown += second }
        assertEquals(listOf(second), shown)
    }

    /** AudioManager's modes: ringing and phone calls count, a streamed call (6, review L1) too; normal, VoIP (3) and unknown don't. */
    @Test fun whichModesAreACall() {
        mapOf(-2 to false, -1 to false, 0 to false, 1 to true, 2 to true, 3 to false, 4 to true, 5 to true, 6 to true)
            .forEach { (mode, call) -> assertEquals("mode $mode", call, CallerCallEnd.phoneCall(mode)) }
    }

    private companion object { const val NORMAL = 0; const val RINGTONE = 1; const val IN_CALL = 2 }
}
