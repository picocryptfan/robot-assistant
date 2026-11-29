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
 * polish-rem-2 (docs/ops/reports/polish-reminders-findings.md, R-2.1 and R-2.2): never promise an alert that won't ring,
 * from the person's side: the words, the card, the Reminders row written and Robot's line after Add.
 *
 * ToolExecutor.prepareEvent and addEvent (app) read ZonedDateTime.now(), so no unit test reaches them. [prepare] and
 * [confirm] do what they do on the base, line for line. The fix moves that choice into core, ToolExecutor calls it, and
 * these two helpers call it too; the assertions stay as they are.
 */
class AlertPromiseTest {
    private val zone = ZoneId.of("America/Halifax")

    /** Sunday 15 November 2026 at [h]:[m]. */
    private fun sun(h: Int, m: Int = 0) = ZonedDateTime.of(2026, 11, 15, h, m, 0, 0, zone)

    private fun plain(s: String) = s.replace('\u00A0', ' ').replace('\u202F', ' ')

    /** The card as shown. */
    private fun Action.AddEvent.card(lang: Lang) = plain(if (lang == Lang.EN) summary().en() else summary().render(Langs.of(lang)))

    /** "Remind me … <day>": the router's dated reminder, made add_event with its alert (as PanelRoutines does). */
    private fun remind(words: String, now: ZonedDateTime): Action.AddEvent {
        val (title, whenText) = RoutineRouter.route(words, now) as RoutineCommand.RemindOn
        return Action.AddEvent(title, whenText, alert = true)
    }

    /**
     * The card ToolExecutor.prepareEvent makes of [a] at [now], with a calendar Robot may write to: the span and repeat
     * (RepeatWords.eventTimes), then the alert (EventAlert.at, worked out on the first date).
     */
    private fun prepare(a: Action.AddEvent, now: ZonedDateTime, lang: Lang = Lang.EN): Action.AddEvent {
        val t = (RepeatWords.eventTimes(a, now, 60, lang) as Read.Ok).value
        val alertAt = if (a.alert) EventAlert.plan(t.span, t.repeat, now).at else null
        return a.copy(plan = EventPlan(t.span.start, t.span.end!!, t.span.allDay, 7L, "Personal", now.year, alertAt, t.repeat, alertPassed = a.alert && alertAt == null))
    }

    /**
     * Add tapped at [now] (ToolExecutor.addEvent): Calendars.insert writes EventAlert.row of the card's plan as it stands,
     * and Robot's line is EventText.added, with the alert when that row went in. The row written, and the line.
     */
    private fun confirm(card: Action.AddEvent, now: ZonedDateTime, lang: Lang = Lang.EN): Pair<EventAlert.Row?, String> {
        val p = EventAlert.confirmed(card.plan!!, now)
        val row = EventAlert.row(p)
        val line = EventText.added(card.title, p, row != null, now)
        return row to plain(if (lang == Lang.EN) line.en() else line.render(Langs.of(lang)))
    }

    // ------------------------------------------------------------------ R-2.1: a passed alert is never dropped without a word

    /**
     * R-2.1 (audit #11, #5 and #18): "Remind me today to call the school" said at 14:00 is an all-day reminder whose 9:00
     * alert has gone. Before Add, the card says so and offers an alert still to come; Add writes it. Fails on the base:
     * EventAlert.at gives null, so the card is the plain "Add … (all day) to Personal", with no word of any alert, and no
     * row is ever written.
     */
    @Test fun aReminderForTodayAfterNineSaysItsAlertHasPassed() {
        val now = sun(14)
        val card = prepare(remind("Remind me today to call the school", now), now)
        val shown = card.card(Lang.EN)
        assertTrue(shown, shown.contains("alert", ignoreCase = true))
        val alertAt = card.plan!!.alertAt
        assertTrue("the alert offered is still to come: $alertAt", alertAt != null && alertAt.isAfter(now))
        assertNotNull(confirm(card, now.plusMinutes(1)).first)
    }

    /**
     * R-2.1 in French: « Rappelle-moi aujourd'hui d'appeler l'école » at 14 h. Fails on the base as in English: the card
     * reads « Ajouter … (toute la journée) à Personal », with no word of the alert, and none is offered.
     */
    @Test fun unRappelPourAujourdhuiApres9hDitQueSonAlerteEstPassee() {
        val now = sun(14)
        val card = prepare(remind("Rappelle-moi aujourd'hui d'appeler l'école", now), now, Lang.FR)
        val shown = card.card(Lang.FR)
        assertTrue(shown, shown.contains("alerte", ignoreCase = true))
        val alertAt = card.plan!!.alertAt
        assertTrue("l'alerte offerte est encore à venir : $alertAt", alertAt != null && alertAt.isAfter(now))
        assertNotNull(confirm(card, now.plusMinutes(1), Lang.FR).first)
    }

    /**
     * R-2.1 (audit #11, the checker's change 3): a series whose first alert has gone rings from the next date on, said on
     * Sunday 15 Nov at 14:00. "Every second Friday at 5 pm, starting November 13": a row of 0 minutes, and the line names
     * Fri Nov 27; "all day": a row of -540; "every month on the 15th": -540, and the line names Tue Dec 15. Fails on the
     * base: the alert is worked out on the first date only (EventAlert.at on 13 Nov, or today's 9:00), which has passed,
     * so no row is written for any date and nothing says so.
     */
    @Test fun aSeriesWhoseFirstAlertHasPassedRingsFromTheNextDate() {
        val now = sun(14)
        val sitter = prepare(Action.AddEvent("Pay the sitter", "every second Friday at 5 pm starting November 13", alert = true), now)
        val allDay = prepare(Action.AddEvent("Pay the sitter", "every second Friday all day starting November 13", alert = true), now)
        val rent = prepare(Action.AddEvent("Pay rent", "every month on the 15th", alert = true), now)
        listOf(sitter, allDay, rent).forEach { assertNotNull(it.whenText, it.plan!!.repeat) }
        val (row, line) = confirm(sitter, now)
        assertEquals(line, EventAlert.Row(0), row)
        assertTrue(line, line.contains("Nov 27"))
        assertEquals(EventAlert.Row(-540), confirm(allDay, now).first)
        val (rentRow, rentLine) = confirm(rent, now)
        assertEquals(rentLine, EventAlert.Row(-540), rentRow)
        assertTrue(rentLine, rentLine.contains("Dec 15"))
    }

    /**
     * R-2.1 in French, said the same Sunday at 14 h: « un vendredi sur deux à 17 h à partir du 13 novembre » (a row of 0,
     * the line names le 27 novembre) and « tous les mois le 15 » (-540, le 15 décembre). Fails on the base as in English:
     * no row for any date.
     */
    @Test fun uneSerieDontLaPremiereAlerteEstPasseeSonneDesLaSuivante() {
        val now = sun(14)
        val sitter = prepare(Action.AddEvent("Payer la gardienne", "un vendredi sur deux à 17 h à partir du 13 novembre", alert = true), now, Lang.FR)
        val rent = prepare(Action.AddEvent("Payer le loyer", "tous les mois le 15", alert = true), now, Lang.FR)
        listOf(sitter, rent).forEach { assertNotNull(it.whenText, it.plan!!.repeat) }
        val (row, line) = confirm(sitter, now, Lang.FR)
        assertEquals(line, EventAlert.Row(0), row)
        assertTrue(line, line.contains("27 novembre"))
        val (rentRow, rentLine) = confirm(rent, now, Lang.FR)
        assertEquals(rentLine, EventAlert.Row(-540), rentRow)
        assertTrue(rentLine, rentLine.contains("15 décembre"))
    }

    // ------------------------------------------------------------------ R-2.2: a card confirmed after its time

    /**
     * R-2.2 (audit #13): "Remind me today at 5:50 pm to stretch" said at 17:48, and Add tapped at 17:51: Robot neither
     * writes the 17:50 alert nor claims it. Tapped at 17:49, and for a series (its row serves every later date), nothing
     * changes. Fails on the base: addEvent writes the card's plan as it stands, a row of 0 minutes (17:50, already past),
     * and the line ends "with an alert at 17:50".
     */
    @Test fun aCardConfirmedAfterItsTimeClaimsNoPastAlert() {
        val card = prepare(remind("Remind me today at 5:50 pm to stretch", sun(17, 48)), sun(17, 48))
        val series = prepare(Action.AddEvent("Stretch", "every day at 5:50 pm", alert = true), sun(17, 48))
        val (early, earlyLine) = confirm(card, sun(17, 49))
        assertEquals(EventAlert.Row(0), early)
        assertTrue(earlyLine, earlyLine.contains("with an alert at 17:50"))
        assertEquals(EventAlert.Row(0), confirm(series, sun(17, 51)).first)
        val (row, line) = confirm(card, sun(17, 51))
        assertFalse(line, line.contains("with an alert at 17:50"))
        assertNull(row)
    }

    /**
     * R-2.2 in French: « Rappelle-moi aujourd'hui à 17 h 50 de m'étirer » à 17 h 48, Ajouter touché à 17 h 51. Fails on the
     * base as in English: the row of 0 minutes goes in and the line ends « avec une alerte à 17 h 50 ».
     */
    @Test fun uneCarteConfirmeeApresSonHeureNePrometAucuneAlertePassee() {
        val card = prepare(remind("Rappelle-moi aujourd'hui à 17 h 50 de m'étirer", sun(17, 48)), sun(17, 48), Lang.FR)
        val (early, earlyLine) = confirm(card, sun(17, 49), Lang.FR)
        assertEquals(EventAlert.Row(0), early)
        assertTrue(earlyLine, earlyLine.contains("avec une alerte à 17 h 50"))
        val (row, line) = confirm(card, sun(17, 51), Lang.FR)
        assertFalse(line, line.contains("avec une alerte à 17 h 50"))
        assertNull(row)
    }

    /**
     * R-2.2 (audit #13, the checker's case 3): "Remind me today to call the school" at 8:55, Add tapped at 9:05: it is
     * added, never refused, with no alert row and no alert claimed. Fails on the base: the row of -540 (9:00, already past)
     * goes in and the line ends "with an alert at 09:00".
     */
    @Test fun aDayReminderConfirmedAfterNineClaimsNoPastAlert() {
        val card = prepare(remind("Remind me today to call the school", sun(8, 55)), sun(8, 55))
        assertEquals(sun(9), card.plan!!.alertAt)
        val (row, line) = confirm(card, sun(9, 5))
        assertTrue(line, line.startsWith("Added to Personal: “Call the school”"))
        assertFalse(line, line.contains("with an alert at 09:00"))
        assertNull(row)
    }
}
