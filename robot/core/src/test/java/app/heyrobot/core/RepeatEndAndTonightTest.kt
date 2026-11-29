// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertTrue
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-rem-4's later parts (docs/plans/2.0-later.md §5; docs/ops/reports/polish-reminders-findings.md), from the
 * person's side as RepeatingReminderTest: the words said, the card made from them (the router's reminder as an event
 * with its alert) and the line Robot says once it's added, or what it asks instead.
 *
 * R-4.2 (RF:435, audit #8 R1, medium): a repeat with an end is read, not refused. "For 10 days" ends on the tenth day,
 * "10 times" after the tenth, "until December 22" on that day: RRULE UNTIL (a timed event's is the end of that day in its
 * zone, in UTC, 20261223T035959Z in Halifax; an all-day one's the bare date) or the COUNT that ends the same day, never
 * COUNT=N for N days or weeks, and the line names the last day. Fails on the base at endsOnItsLastDay's assertEquals:
 * Repeat.kt's ENDS pattern makes the repeat Unsupported, so the card is ToolStrings.repeatUnsupported and nothing is added.
 *
 * R-4.3 (RF:459, from audit #10): a part of the day alone with a title ("tonight", "Friday evening", « ce soir ») is a
 * reminder, and Robot asks "What time?" / « À quelle heure ? » before the card (the read's line, which prepareEvent says as
 * the turn's end), never a guessed time and never the model. Fails on the base at its assertEquals: remindOn leaves a
 * part of the day alone to the model (route is null). The answer making the card is a phone row; the neighbour below
 * pins the evening reading the answer needs ("tonight at 8" is 20:00 today).
 */
class RepeatEndAndTonightTest {
    private val zone = ZoneId.of("America/Halifax")

    /** Sunday 15 Nov 2026 and Monday 16 Nov 2026 at [h]. */
    private fun sunday(h: Int) = ZonedDateTime.of(2026, 11, 15, h, 0, 0, 0, zone)
    private fun monday(h: Int) = ZonedDateTime.of(2026, 11, 16, h, 0, 0, 0, zone)

    private fun plain(s: String) = s.replace('\u00A0', ' ').replace('\u202F', ' ')

    private class Card(val shown: String, val said: String, val lang: Lang)

    /** The reminder [words] make at [at] and Robot's line; for a read Robot can't make, "<title>: asks" and its line; null: the model's. */
    private fun card(words: String, at: ZonedDateTime): Card? {
        val r = RoutineRouter.route(words, at) as? RoutineCommand.RemindOn ?: return null
        val lang = RoutineRouter.lang(words, r) ?: Lang.EN
        val t = when (val read = RepeatWords.eventTimes(Action.AddEvent(r.title, r.whenText, alert = true), at, RobotSettings().eventMinutes, lang)) {
            is Read.Ok -> read.value
            is Read.Unreadable -> return Card("${r.title}: asks", plain(read.why.render(Langs.of(lang))), lang)
        }
        val plan = EventPlan(t.span.start, t.span.end!!, t.span.allDay, 7L, "Personal", at.year, EventAlert.at(t.span, at), t.repeat)
        val shown = "${r.title} ${t.span.start.toLocalDateTime()}${if (t.span.allDay) " all day" else ""}, alert ${plan.alertAt?.toLocalDateTime()}, " +
            "repeat ${t.repeat?.rrule()}"
        return Card(shown, plain(EventText.added(r.title, plan, alert = true).render(Langs.of(lang))), lang)
    }

    /** [said] at [at]: a [freq] repeat whose rule matches [end], and a line naming [month] [day] (either order, short or long). */
    private class Ends(val at: ZonedDateTime, val said: String, val freq: String, end: String, month: String, day: Int) {
        val end = Regex(end)
        val last = Regex("(?i)\\b$month\\w*\\.? $day\\b|\\b$day $month")
    }

    private fun ends(vararg cases: Ends) = assertEquals(cases.map { "${it.said} → ends on its last day, named" }, cases.map { e ->
        val c = card(e.said, e.at)
        "${e.said} → " + when {
            c == null -> "no card (the model's)"
            c.shown.endsWith(": asks") -> "refused: ${c.said}"
            !c.shown.contains("repeat FREQ=${e.freq}") -> "not that repeat: ${c.shown}"
            !e.end.containsMatchIn(c.shown) -> "no end, or the wrong one: ${c.shown}"
            !e.last.containsMatchIn(c.said) -> "the line doesn't name the last day: ${c.said}"
            else -> "ends on its last day, named"
        }
    })

    /** R-4.2: for N days or weeks, N times, until a date; the audit's words first, then other ways to say it, French, a typo, a follow-up. */
    @Test fun endsOnItsLastDay() {
        val tenDays = "UNTIL=20261126T035959Z|COUNT=10\\b"
        ends(Ends(sunday(20), "Remind me to take my antibiotics every day at 8 for 10 days", "DAILY", tenDays, "nov", 25),
            Ends(sunday(20), "remind me to take my antibiotics daily at 8 for 10 days", "DAILY", tenDays, "nov", 25),
            Ends(sunday(20), "remind me to take my antibiotcs every day at 8 for ten days", "DAILY", tenDays, "nov", 25),
            Ends(sunday(20), "and remind me to take my antibiotics every day at 8 for 10 days", "DAILY", tenDays, "nov", 25),
            Ends(sunday(20), "Rappelle-moi de prendre mes antibiotiques chaque jour à 8 h pendant 10 jours", "DAILY", tenDays, "nov", 25),
            Ends(sunday(20), "rappelle-moi de prendre mes antibiotiques tous les jours à 8 h pendant 10 jours", "DAILY", tenDays, "nov", 25),
            // Said after the day's 8:00: a bare hour is the next time the clock shows it (the main session's call), 20:00 from Monday, the last Wednesday the 25th.
            Ends(monday(10), "Remind me to take my antibiotics every day at 8 for 10 days", "DAILY", "UNTIL=20261126T035959Z|COUNT=10\\b", "nov", 25),
            // Two days a week for 2 weeks: four alerts (Mon 16 to Wed 25), never COUNT=2.
            Ends(sunday(20), "remind me to stretch every Monday and Wednesday at 7 for 2 weeks", "WEEKLY",
                "UNTIL=2026112[6-9]T035959Z|UNTIL=20261130T035959Z|COUNT=4\\b", "nov", 25),
            Ends(sunday(20), "Remind me to water the plants every Monday at 9, 10 times", "WEEKLY", "COUNT=10\\b|UNTIL=20270119T035959Z", "jan", 18),
            Ends(sunday(20), "Rappelle-moi d'arroser les plantes chaque lundi à 9 h, 10 fois", "WEEKLY", "COUNT=10\\b|UNTIL=20270119T035959Z", "jan", 18),
            Ends(sunday(20), "Remind me to take my pill every Tuesday at 9 until December 22", "WEEKLY", "UNTIL=20261223T035959Z", "d[eé]c", 22),
            Ends(sunday(20), "remind me to take my pill every Tuesday until December 22", "WEEKLY", "UNTIL=(20261222(?!T)|20261223T035959Z)", "d[eé]c", 22),
            Ends(sunday(20), "Rappelle-moi de prendre ma pilule chaque mardi à 9 h jusqu'au 22 décembre", "WEEKLY", "UNTIL=20261223T035959Z", "d[eé]c", 22))
    }

    /** Neighbour (holds on the base): a repeat with no end keeps no end. */
    @Test fun aRepeatWithNoEndHasNone() {
        listOf("Remind me to take my pills every day at 8", "Rappelle-moi de prendre mes pilules tous les jours à 8 h").forEach { s ->
            val c = card(s, sunday(20))?.shown ?: "no card"
            assertTrue("$s → $c", c.contains("repeat FREQ=DAILY") && !c.contains("UNTIL") && !c.contains("COUNT"))
        }
    }

    /** R-4.3: a part of the day alone asks what time; the plan's words first, then other ways, French, a typo, a follow-up, another day. */
    @Test fun aPartOfTheDayAloneAsksWhatTime() {
        val said = listOf(Triple(sunday(15), "Remind me tonight to call Mom", "Call Mom"), Triple(sunday(15), "remind me to call Mom tonight", "Call Mom"),
            Triple(sunday(15), "Remind me this evening to water the plants", "Water the plants"), Triple(sunday(15), "remind me tonight to cal Mom", "Cal Mom"),
            Triple(sunday(15), "and remind me tonight to call Mom", "Call Mom"), Triple(sunday(15), "Remind me Friday evening to call Mom", "Call Mom"),
            Triple(sunday(15), "Rappelle-moi ce soir d'appeler maman", "Appeler maman"), Triple(sunday(15), "rappelle-moi d'appeler maman ce soir", "Appeler maman"),
            Triple(sunday(15), "Rappelle-moi vendredi soir d'appeler maman", "Appeler maman"))
        assertEquals(said.map { (_, s, title) -> "$s → $title: What time?" }, said.map { (at, s, _) ->
            val c = card(s, at)
            val asks = Regex(if (c?.lang == Lang.FR) "^À quelle heure\\b.*\\?$" else "^What time\\b.*\\?$")
            "$s → " + when {
                c == null -> "the model's"
                !c.shown.endsWith(": asks") -> "a guessed time: ${c.shown}"
                !asks.matches(c.said.trim()) -> "${c.shown} something else: ${c.said}"
                else -> "${c.shown.removeSuffix(": asks")}: What time?"
            }
        })
    }

    /** Neighbour (should hold on the base; not run here): with a time, "tonight" is that evening, as the answer to "What time?" will be. */
    @Test fun tonightWithATimeIsThisEvening() {
        val said = listOf("Remind me tonight at 8 to call Mom" to "Call Mom 2026-11-15T20:00", "remind me to call Mom tonight at 8:30" to "Call Mom 2026-11-15T20:30",
            "Rappelle-moi ce soir à 20 h d'appeler maman" to "Appeler maman 2026-11-15T20:00")
        assertEquals(said.map { (s, at) -> "$s → $at" }, said.map { (s, _) -> "$s → " + (card(s, sunday(15))?.shown?.substringBefore(",") ?: "the model's") })
    }
}
