// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.settings

import app.heyrobot.core.feedback.ReportMark
import app.heyrobot.core.feedback.ReportTurn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// fix-bugcard-drop (Pixel 8 bc7): a bug card left open forgets the turn once its 10 minutes pass, sent or not, and a card
// that comes back after the phone slept (its timer's clock stopped) finds it stale at once.
class CardTurnHeldTest {
    private val at = 1_000_000L
    private val turn = ReportTurn("what is two plus two", "2 + 2 = 4", at = at)
    private val json = turn.toJson()
    private val gone = at + ReportTurn.FRESH_MS + 1

    @Test fun anOpenCardShowsTheTurnWhileFresh() {
        val h = CardTurnHeld()
        assertEquals(turn.said, h.show(json, at + 60_000)?.said)
        assertFalse(h.stale(json, at + ReportTurn.FRESH_MS))
    }

    @Test fun afterASendTheCardKeepsShowingTheTurnOnlyWhileFresh() {
        val h = CardTurnHeld()
        h.show(json, at + 60_000)
        assertEquals(turn.said, h.show(null, at + 120_000)?.said)
        assertNull(h.show(null, gone))
    }

    @Test fun aCardLeftOpenPastTheTenMinutesForgetsTheTurn() {
        val h = CardTurnHeld()
        h.show(json, at + 60_000)
        // 11 minutes on, the screen back on: the timer may not have run, the card's check finds it stale.
        val back = at + 11 * 60_000L
        assertTrue(h.stale(json, back))
        assertNull(h.show(json, back))
        assertNull(h.show(null, back))
    }

    @Test fun theHeldTurnAloneGoingStaleIsSeenAfterASend() {
        val h = CardTurnHeld()
        h.show(json, at + 60_000)
        h.show(null, at + 120_000)
        assertTrue(h.stale(null, gone))
        h.forget()
        assertNull(h.show(null, at + 120_000))
        assertFalse(h.stale(null, gone))
    }

    /** fix-feedback-voice-log-d 4: a card opened during a drive forgets the mark's turn when the mark ends now, not 8 hours on. */
    @Test fun aMarksTurnGoesWhenTheMarkEnds() {
        val h = CardTurnHeld()
        val m = ReportMark(at + 5, at + ReportMark.CAR_MAX_MS, emptyList(), car = true)
        val marked = turn.copy(keep = ReportMark.CAR_MAX_MS, mark = m.at).toJson()
        val later = at + 3 * 3_600_000L
        assertNotNull(h.show(marked, at + 1))
        assertFalse(h.stale(marked, later, m))
        // Car mode ended: the mark now ends 10 minutes after, and the card's turn with it.
        val ended = m.copy(until = later + ReportTurn.FRESH_MS, car = false)
        assertFalse(h.stale(marked, later, ended))
        assertTrue(h.stale(marked, later + ReportTurn.FRESH_MS + 1, ended))
        // The mark gone: the turn goes too.
        assertTrue(h.stale(marked, later, null))
        // A turn kept without a mark lasts its own 10 minutes.
        assertFalse(h.stale(json, at + 1, null))
    }

    /** fix-feedback-voice-log-e 3: the card's turn lasts with the mark it was kept with, never with a newer one. */
    @Test fun aNewerMarkDoesntKeepAnEarlierMarksTurn() {
        val h = CardTurnHeld()
        val m1 = ReportMark(at + 5, at + ReportMark.CAR_MAX_MS, emptyList(), car = true)
        val marked = turn.copy(keep = ReportMark.CAR_MAX_MS, mark = m1.at).toJson()
        assertNotNull(h.show(marked, at + 1))
        // Parked an hour on, then driving again within 10 minutes and a second mark, for 8 hours.
        val parked = at + 3_600_000L
        val m2 = ReportMark(parked + 60_000, parked + 60_000 + ReportMark.CAR_MAX_MS, emptyList(), car = true)
        assertFalse(h.stale(marked, parked + 120_000, m1.copy(until = parked + ReportTurn.FRESH_MS, car = false)))
        assertTrue(h.stale(marked, parked + 120_000, m2))
        // The mark survives a round trip of the card's saved turn.
        assertEquals(m1.at, ReportTurn.fromJson(marked)!!.mark)
    }
}
