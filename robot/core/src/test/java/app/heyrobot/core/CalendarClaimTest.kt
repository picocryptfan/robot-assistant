// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-20-rc1-rem-b (rc1 finding 4): "and the week after?" got "I don't have access to your calendar" with Calendar
 * granted and read_calendar offered. That sentence is dropped, and Robot reads the calendar for the question's day.
 */
class CalendarClaimTest {
    private fun run(g: ClaimGuard, text: String, calls: Boolean = false) = g.feed(text) + g.flush(calls)

    @Test fun noAccessIsDroppedWhenTheReadWasOfferedAndGranted() {
        for (s in listOf("I don't have access to your calendar for the week after next.", "I'm sorry, but I don't have access to your calendar.",
            "I can't access your calendar, but you can check it in your calendar app.", "Je n'ai pas accès à ton calendrier pour la semaine d'après.",
            "Désolé, je n'ai pas accès à ton agenda.")) {
            val g = ClaimGuard("and the week after?", calendar = true)
            assertEquals(s, "", run(g, s))
            assertTrue(s, g.claimed)
            assertTrue(s, g.noAccess)
        }
    }

    @Test fun withoutTheReadOfferedAndGrantedItPasses() {
        val s = "I don't have access to your calendar."
        val g = ClaimGuard("and the week after?")
        assertEquals(s, run(g, s))
        assertFalse(g.claimed)
        assertFalse(g.noAccess)
    }

    @Test fun anAnswerAChangeClaimAndAnnouncedCallsStayAsBefore() {
        val s = "You have the dentist on Tuesday at 10."
        val g = ClaimGuard("what's on my calendar next week", calendar = true)
        assertEquals(s, run(g, s))
        assertFalse(g.noAccess)
        val c = ClaimGuard("add lunch with Sam to my calendar", calendar = true)
        assertEquals("", run(c, "I've added lunch with Sam."))
        assertTrue(c.claimed)
        assertFalse(c.noAccess)
        val t = ClaimGuard("and monday?", calendar = true)
        assertEquals("I don't have access to your calendar.", run(t, "I don't have access to your calendar.", calls = true))
        assertFalse(t.noAccess)
    }

    @Test fun robotsOwnReadTakesTheQuestionsDay() {
        val now = ZonedDateTime.now()
        for (q in listOf("what's on my calendar the week after next", "what's on my calendar on monday", "and Monday?"))
            assertTrue(q, WhenParser.range(ClaimGuard.calendarDay(q, now), now, Lang.EN) is Read.Ok)
        assertTrue(WhenParser.range(ClaimGuard.calendarDay("et lundi ?", now), now, Lang.FR) is Read.Ok)
        assertEquals("today", ClaimGuard.calendarDay("what's on my calendar", now))
    }
}
