// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * polish-rem-2, R-2.4 (docs/ops/reports/polish-reminders-findings.md, audit #25): a calendar named by an email address
 * (a Google account's own calendar) is never read out: Robot says "your calendar" (« ton agenda », the glossary's word),
 * on the card and in its line after Add. A calendar Robot fell back to ("Famille") is still named.
 */
class CalendarNameSpokenTest {
    private val zone = ZoneId.of("America/Halifax")
    /** Sunday 15 November 2026, 10:00. */
    private val now = ZonedDateTime.of(2026, 11, 15, 10, 0, 0, 0, zone)

    private fun plain(s: String) = s.replace('\u00A0', ' ').replace('\u202F', ' ')

    /** "Remind me … Friday at 3 pm" as carded for a calendar named [calendar] (as ToolExecutor.prepareEvent makes it). */
    private fun reminder(words: String, lang: Lang, calendar: String): Action.AddEvent {
        val (title, whenText) = RoutineRouter.route(words, now) as RoutineCommand.RemindOn
        val a = Action.AddEvent(title, whenText, alert = true)
        val t = (RepeatWords.eventTimes(a, now, 60, lang) as Read.Ok).value
        return a.copy(plan = EventPlan(t.span.start, t.span.end!!, t.span.allDay, 7L, calendar, now.year, EventAlert.at(t.span, now), t.repeat))
    }

    /**
     * R-2.4: "Remind me to call the bank on Friday at 3 pm", the calendar named x@example.com: Robot says "Added to your
     * calendar: “Call the bank”, …", and the card names no address. Fails on the base: both open with "x@example.com"
     * (EventText.added and the card take CALENDAR_DISPLAY_NAME as it is).
     */
    @Test fun anAddressIsNeverReadOut() {
        val card = reminder("Remind me to call the bank on Friday at 3 pm", Lang.EN, "x@example.com")
        val line = EventText.added(card.title, card.plan!!, true, now).en()
        assertTrue(line, line.startsWith("Added to your calendar: “Call the bank”"))
        val shown = card.summary().en()
        assertFalse(shown, shown.contains("x@example.com"))
        assertTrue(shown, shown.contains("your calendar"))
    }

    /**
     * R-2.4 in French: « Rappelle-moi d'appeler la banque vendredi à 15 h ». A calendar named Famille is still named; one
     * named x@example.com is « ton agenda », in the line and on the card. Fails on the base: « Ajouté à x@example.com : … ».
     */
    @Test fun uneAdresseNEstJamaisLue() {
        val words = "Rappelle-moi d'appeler la banque vendredi à 15 h"
        val famille = reminder(words, Lang.FR, "Famille")
        val named = plain(EventText.added(famille.title, famille.plan!!, true, now).render(Langs.of(Lang.FR)))
        assertTrue(named, named.startsWith("Ajouté à Famille : « Appeler la banque »"))
        val card = reminder(words, Lang.FR, "x@example.com")
        val line = plain(EventText.added(card.title, card.plan!!, true, now).render(Langs.of(Lang.FR)))
        assertTrue(line, line.startsWith("Ajouté à ton agenda : « Appeler la banque »"))
        val shown = plain(card.summary().render(Langs.of(Lang.FR)))
        assertFalse(shown, shown.contains("x@example.com"))
        assertTrue(shown, shown.contains("ton agenda"))
    }

    // ------------------------------------------------------------------ polish-rem-2-b: R-2.4, the moved-calendar note

    /**
     * Guard, R-2.4: the note for a chosen calendar that is gone, given the fallback's name as the card gives it
     * (EventText.calendarName), shows no address: "your calendar", « ton agenda »; "Famille" is still named. Passes on the
     * head: the wording is right; the gap is the name ToolExecutor hands it (below).
     */
    @Test fun theGoneCalendarNoteNamesTheCalendarAsTheCardDoes() {
        fun note(name: String) = app.heyrobot.core.i18n.ToolStrings.chosenCalendarGone("calendar" to EventText.calendarName(name))
        val en = note("x@example.com").en()
        assertFalse(en, en.contains("x@example.com"))
        assertTrue(en, en.contains("your calendar"))
        val fr = plain(note("x@example.com").render(Langs.of(Lang.FR)))
        assertFalse(fr, fr.contains("x@example.com"))
        assertTrue(fr, fr.contains("ton agenda"))
        assertTrue(note("Famille").en().contains("Famille"))
    }

    /**
     * Gap R-2.4 (check-polish-rem-2): the chosen calendar is gone and Robot falls back to one named x@example.com: the card's
     * note shows the address. ToolExecutor.prepareEvent builds that note (ToolExecutor.kt:710) and has no unit harness (a
     * Context and the calendar provider), so this pins that its name goes through EventText.calendarName, as the card's
     * and the reply's do; if the note moves into core, repoint the pin there. Fails on the head: `"calendar" to cal.name`.
     */
    @Test fun theGoneCalendarNoteNeverShowsAnAddress() {
        val src = java.io.File(System.getProperty("user.dir"), "../app/src/main/java/app/heyrobot/assistant/ToolExecutor.kt").readText()
        val calls = Regex("chosenCalendarGone\\(([^()]*(?:\\([^()]*\\))?[^()]*)\\)").findAll(src).map { it.groupValues[1] }.toList()
        assertTrue("ToolExecutor builds the gone-calendar note", calls.isNotEmpty())
        calls.forEach { assertTrue("its calendar goes through EventText.calendarName: $it", it.contains("calendarName(")) }
    }
}
