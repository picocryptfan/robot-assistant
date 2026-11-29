// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-20-rc1-rem-b (rc1 finding 4): after "what's on my calendar next week", "and the week after?" and "what's on Monday?"
 * got "I don't have access to your calendar" with Calendar granted; the model answered from the turn before. Now the
 * follow-up is the read's ask in full, which offers read_calendar again.
 */
class CalendarFollowUpTest {
    private fun readTurn(ask: String) = listOf(ChatTurn("1", TurnRole.USER, ask, 0L),
        ChatTurn("2", TurnRole.ASSISTANT, "Next week you have the dentist on Tuesday.", 1L,
            actions = listOf(ActionRecord(ToolName.READ_CALENDAR, "Read your calendar", ActionStatus.DONE))))

    @Test fun aDayAloneAfterACalendarReadIsTheFullAsk() {
        val h = readTurn("what's on my calendar next week")
        assertEquals("what's on my calendar the week after next", FollowUps.said("and the week after?", h, FollowUps.To.MODEL))
        assertEquals("what's on my calendar on monday", FollowUps.said("and Monday?", h, FollowUps.To.MODEL))
        assertEquals("what's on my calendar on monday", FollowUps.said("what's on Monday?", h, FollowUps.To.MODEL))
        assertEquals("what's on my calendar tomorrow", FollowUps.said("and tomorrow?", h, FollowUps.To.MODEL))
        val fr = readTurn("qu'est-ce que j'ai la semaine prochaine")
        assertEquals("qu'est-ce que j'ai à l'agenda lundi", FollowUps.said("et lundi ?", fr, FollowUps.To.MODEL))
        assertEquals("qu'est-ce que j'ai à l'agenda la semaine d'après", FollowUps.said("Et la semaine d'après ?", fr, FollowUps.To.MODEL))
        assertTrue(ToolName.READ_CALENDAR in ToolRouter.asked(FollowUps.said("and the week after?", h, FollowUps.To.MODEL)!!))
    }

    @Test fun onlyRightAfterTheReadAndOnlyADayAlone() {
        val h = readTurn("what's on my calendar next week")
        val later = h + ChatTurn("3", TurnRole.USER, "tell me a joke", 2L) + ChatTurn("4", TurnRole.ASSISTANT, "Why did the chicken…", 3L)
        assertNull(FollowUps.said("and monday?", later, FollowUps.To.MODEL))
        assertNull(FollowUps.said("and monday?", listOf(h[0], h[1].copy(actions = listOf(ActionRecord(ToolName.READ_CALENDAR, "x", ActionStatus.NEEDS_PERMISSION)))), FollowUps.To.MODEL))
        assertNull(FollowUps.said("and the week after?", h, FollowUps.To.ROUTINES))
        assertNull(FollowUps.said("what's on tv on monday", h, FollowUps.To.MODEL))
        assertNull(FollowUps.said("monday is my birthday", h, FollowUps.To.MODEL))
        assertNull(FollowUps.said("and monday?", h, FollowUps.To.MODEL, plain = false))
    }
}
