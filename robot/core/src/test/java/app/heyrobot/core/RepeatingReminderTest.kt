// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-rem-4, R-4.1 (docs/ops/reports/polish-reminders-findings.md; audit #2 R1, high): a repeat in a reminder keeps its
 * repeat and its alert, and Robot's line says it will ring. From the person's side: the words said, the card made from
 * them (as PanelRoutines hands the router's reminder on: an event with its alert) and the line Robot says once it's added.
 */
class RepeatingReminderTest {
    private val zone = ZoneId.of("America/Halifax")

    /** Sunday 15 Nov 2026 and Monday 16 Nov 2026 at [h]. */
    private fun sunday(h: Int) = ZonedDateTime.of(2026, 11, 15, h, 0, 0, 0, zone)
    private fun monday(h: Int) = ZonedDateTime.of(2026, 11, 16, h, 0, 0, 0, zone)

    private fun plain(s: String) = s.replace(' ', ' ').replace(' ', ' ')

    /** The reminder [words] make at [at]: its title, first date, alert and repeat, in the language said; null when none. */
    private fun card(words: String, at: ZonedDateTime): Pair<String, String>? {
        val r = RoutineRouter.route(words, at) as? RoutineCommand.RemindOn ?: return null
        val lang = RoutineRouter.lang(words, r) ?: Lang.EN
        val t = when (val read = RepeatWords.eventTimes(Action.AddEvent(r.title, r.whenText, alert = true), at, RobotSettings().eventMinutes, lang)) {
            is Read.Ok -> read.value
            else -> return "unreadable $r" to ""
        }
        val plan = EventPlan(t.span.start, t.span.end!!, t.span.allDay, 7L, "Personal", at.year, EventAlert.at(t.span, at), t.repeat)
        val shown = "${r.title} ${t.span.start.toLocalDateTime()}${if (t.span.allDay) " all day" else ""}, alert ${plan.alertAt?.toLocalDateTime()}, " +
            "repeat ${t.repeat?.rrule()}, $lang"
        return shown to plain(EventText.added(r.title, plan, alert = true).render(Langs.of(lang)))
    }

    private fun cards(vararg said: Triple<ZonedDateTime, String, String>) =
        assertEquals(said.map { (_, s, c) -> "$s → $c" }, said.map { (at, s, _) -> "$s → ${card(s, at)?.first ?: "no card (the model's)"}" })

    /**
     * R-4.1 point 5: a series with its alert gets a line that names the alert, in English and French, all-day ones too (their
     * alert at the default hour). The first is the audit's own words. Fails on the base: Calendar.kt's EventText.added picks
     * ToolStrings.eventAddedRepeat for a series whose alert went in, "Added to Personal: “Take out the bins”. Every Monday,
     * from …", which says nothing of an alert, so the person can't tell it will ring (the model's series never does).
     */
    @Test fun aRepeatingRemindersLineSaysItWillRing() {
        val said = listOf(sunday(20) to "Remind me to take out the bins every Monday at 9", sunday(14) to "remind me to take my pills every day at 8 am",
            sunday(20) to "remind me every weekday at 7:30 am to take my pills", sunday(20) to "remind me to call Mom every Saturday",
            sunday(20) to "Rappelle-moi de sortir les poubelles tous les lundis à 9 h", sunday(20) to "rappelle-moi de sortir les poubelles chaque lundi à 9 h",
            sunday(20) to "rappelle-moi d'appeler maman tous les samedis")
        assertEquals(said.map { (_, s) -> "$s → names its alert" }, said.map { (at, s) ->
            val c = card(s, at)
            val fr = c?.first?.endsWith(", FR") == true
            val rings = c != null && c.second.contains(if (fr) "alerte" else "alert", ignoreCase = true) &&
                !c.second.contains(if (fr) "n'a pas pu" else "couldn't", ignoreCase = true) && !c.second.contains(if (fr) "pass" else "had passed", ignoreCase = true)
            "$s → " + when {
                c == null -> "no card (the model's)"
                !c.first.contains("repeat FREQ") -> "one-off: ${c.first}"
                rings -> "names its alert"
                else -> "says nothing of its alert: ${c.second}"
            }
        })
    }

    /**
     * R-4.1 points 1 to 3: a repeat RepeatWords already reads (every other Monday, « un lundi sur deux », daily,
     * « quotidiennement », two weekdays, monthly on the 1st) keeps its repeat and its alert, titled without the repeat's
     * words; said before, on or after the day's time. Fails on the base: remindOn's REPEAT_SAID knows none of these, so the
     * longest dated ending wins ("Monday at 9", "at 8 am", "on the 1st") and the rest goes in the title: a one-off titled
     * "Put out the recycling every other", "Take my pills daily", "Pay the rent monthly", or no card at all.
     */
    @Test fun aRepeatRobotReadsIsNeverAOneOff() {
        val other = "Put out the recycling 2026-11-16T09:00, alert 2026-11-16T09:00, repeat FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO, EN"
        val autre = "Sortir le recyclage 2026-11-16T09:00, alert 2026-11-16T09:00, repeat FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO, FR"
        cards(Triple(sunday(20), "remind me to put out the recycling every other Monday at 9", other),
            Triple(monday(8), "remind me to put out the recycling every other Monday at 9", other),
            Triple(monday(10), "remind me to put out the recycling every other Monday at 9", other.replace("2026-11-16", "2026-11-23")),
            // A follow-up turn, a typo in the title and no capital.
            Triple(sunday(20), "and remind me to put out the recyling every other monday at 9", other.replace("recycling", "recyling")),
            Triple(sunday(20), "rappelle-moi de sortir le recyclage un lundi sur deux à 9 h", autre),
            Triple(sunday(20), "rappelle-moi de sortir le recyclage tous les deux lundis à 9 h", autre),
            Triple(sunday(14), "remind me to take my pills daily at 8 am", "Take my pills 2026-11-16T08:00, alert 2026-11-16T08:00, repeat FREQ=DAILY, EN"),
            Triple(sunday(14), "rappelle-moi de prendre mes pilules quotidiennement à 8 h", "Prendre mes pilules 2026-11-16T08:00, alert 2026-11-16T08:00, repeat FREQ=DAILY, FR"),
            Triple(sunday(20), "remind me to go to the gym every Tuesday and Thursday at 7 am",
                "Go to the gym 2026-11-17T07:00, alert 2026-11-17T07:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=TU,TH, EN"),
            Triple(sunday(20), "rappelle-moi d'aller au gym tous les mardis et jeudis à 7 h",
                "Aller au gym 2026-11-17T07:00, alert 2026-11-17T07:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=TU,TH, FR"),
            Triple(sunday(20), "remind me to pay the rent monthly on the 1st",
                "Pay the rent 2026-12-01T00:00 all day, alert 2026-12-01T09:00, repeat FREQ=MONTHLY;BYMONTHDAY=1, EN"))
    }
}
