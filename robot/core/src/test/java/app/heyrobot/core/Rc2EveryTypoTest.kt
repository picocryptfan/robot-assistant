// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * fix-20-rc2-every: rc2's phone run (wrong reply 1, phone-2-0-rc2), the sentence as typed there. Fails on the base: "evry"
 * isn't a repeat word, so "evry monday at 9" was a one-off on Monday titled "Robot test recycling z3 evry", which rang once.
 */
class Rc2EveryTypoTest {
    private val sunday = ZonedDateTime.of(2026, 11, 15, 20, 0, 0, 0, ZoneId.of("America/Halifax"))

    /** The card [words] make on Sunday evening, as PanelRoutines hands the router's reminder on: title, start, alert, repeat. */
    private fun card(words: String): String {
        val r = RoutineRouter.route(words, sunday) as? RoutineCommand.RemindOn ?: return "no card (the model's)"
        val lang = RoutineRouter.lang(words, r) ?: Lang.EN
        val t = (RepeatWords.eventTimes(Action.AddEvent(r.title, r.whenText, alert = true), sunday, RobotSettings().eventMinutes, lang) as? Read.Ok)?.value
            ?: return "unreadable $r"
        val plan = EventPlan(t.span.start, t.span.end!!, t.span.allDay, 7L, "Personal", sunday.year, EventAlert.at(t.span, sunday), t.repeat)
        return "${r.title} ${t.span.start.toLocalDateTime()}, alert ${plan.alertAt?.toLocalDateTime()}, repeat ${t.repeat?.rrule()}, $lang"
    }

    /** The typed ask gets the clean ask's event: weekly on Monday, its alert, the title without the repeat's words. */
    @Test fun typedEveryKeepsItsRepeat() {
        val weekly = "Robot test recycling z3 2026-11-16T09:00, alert 2026-11-16T09:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO, EN"
        for (w in listOf("remnd me to Robot test recycling z3 evry monday at 9", "remind me to Robot test recycling z3 every monday at 9",
            "remind me to Robot test recycling z3 evrey monday at 9", "remind me to Robot test recycling z3 Evry Monday at 9")) assertEquals(w, weekly, card(w))
        val fr = "Sortir le recyclage 2026-11-16T09:00, alert 2026-11-16T09:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO, FR"
        for (w in listOf("rappelle-moi de sortir le recyclage chaqe lundi à 9 h", "rappelle-moi de sortir le recyclage chaque lundi à 9 h")) assertEquals(w, fr, card(w))
    }

    /** A real word one letter off "every" stays as said: the reminder is a one-off with it in its title. */
    @Test fun veryAndEverStayAsSaid() {
        assertEquals("Call a very old friend 2026-11-16T09:00, alert 2026-11-16T09:00, repeat null, EN", card("remind me at 9 on monday to call a very old friend"))
        for (w in listOf("the best ever week", "a very week", "call Avery monday at 9", "déposer un chèque lundi", "every monday", "evening monday"))
            assertEquals(w, AlarmWords.respelled(w))
        assertEquals("every week, every other monday, every day", AlarmWords.respelled("evrey week, evry other monday, eevry day"))
    }
}
