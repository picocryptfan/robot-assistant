// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 1.1, dated reminders (docs/pm/handoff-dated-reminders.md point 4): "remind me to … on <date>" is recognised before the
 * model (RoutineRouter, after brief reminders) and becomes add_event with an alert, whose card always asks and names the
 * calendar, and whose line Robot says is the card's own words.
 */
class DatedReminderTest {
    private val zone = ZoneId.of("America/Halifax")
    private val now = ZonedDateTime.of(2026, 10, 21, 17, 45, 0, 0, zone)

    private fun route(text: String) = RoutineRouter.route(text, now)

    private fun on(title: String, whenText: String) = RoutineCommand.RemindOn(title, whenText)

    private fun plain(s: String) = s.replace(' ', ' ').replace(' ', ' ')

    @Test fun mattsWordsAreADatedReminder() {
        assertEquals(on("Turn off Netflix", "on the twentieth of November"), route("Remind me to turn off Netflix on the twentieth of November."))
        assertEquals(on("Call the bank", "on the twentieth of November"), route("Remind me to call the bank on the twentieth of November."))
        assertEquals(on("Appeler le dentiste", "le vingt novembre"), route("Rappelle-moi d'appeler le dentiste le vingt novembre"))
        assertEquals(on("Appeler le dentiste", "le 20 novembre"), route("rappelle-moi d'appeler le dentiste le 20 novembre"))
    }

    @Test fun withATime() {
        assertEquals(on("Stretch", "today at 5:50 pm"), route("Remind me to stretch today at 5:50 pm"))
        assertEquals(on("Call Bob", "at 8 tomorrow morning"), route("remind me to call Bob at 8 tomorrow morning"))
        assertEquals(on("Bring the passport", "tomorrow at 8"), route("remind me tomorrow at 8 to bring the passport"))
        assertEquals(on("Appeler Bob", "demain à 8 h"), route("rappelle-moi demain à 8 h d'appeler Bob"))
        assertEquals(on("Pay the rent", "on November 20th at 9"), route("Hey Robot, remind me to pay the rent on November 20th at 9"))
        assertEquals(on("Call mom", "on Friday"), route("set a reminder to call mom on Friday"))
        assertEquals(on("Call mom", "for Friday at 3"), route("set a reminder for Friday at 3 to call mom"))
    }

    @Test fun briefRemindersComeFirst() {
        assertEquals(RoutineCommand.Remind("bring the passport", true), route("remind me tomorrow morning to bring the passport"))
        assertEquals(RoutineCommand.Remind("bring the passport", false), route("Remind me in the morning to bring the passport."))
    }

    @Test fun noDayNoDatedReminder() {
        // polish-rem-1 (R-1.1): a clock time with no day is the next time the clock shows it (17:45 now: tomorrow at 5).
        assertEquals(on("Call Bob", "tomorrow at 05:00"), route("remind me to call Bob at 5"))
        assertEquals(on("Call Bob", "tomorrow at 07:00"), route("remind me in the morning at 7 to call Bob"))
        // "in 20 minutes" is a timer's.
        for (t in listOf("remind me to call Bob", "remind me to call Bob in 20 minutes")) assertNull(t, route(t))
        // polish-rem-4 R-4.3: a part of the day alone is a dated reminder whose time Robot asks for (What time?), not a time.
        assertEquals(on("Call Bob", "tonight"), route("remind me to call Bob tonight"))
        val friday = route("remind me to call Bob on Friday evening")
        assertTrue("$friday", friday is RoutineCommand.RemindOn && friday.title == "Call Bob")
        // 1.1 (phone, 22 Oct): nothing to remind and no time is never a dated reminder either: Robot asks what and when.
        for (t in listOf("Remind me about it", "rappelle-moi ça")) assertEquals(t, RoutineCommand.RemindWhat, route(t))
    }

    @Test fun repliedInTheLanguageItWasSaidIn() {
        assertEquals(Lang.FR, RoutineRouter.lang("Rappelle-moi d'appeler le dentiste le vingt novembre", route("Rappelle-moi d'appeler le dentiste le vingt novembre")!!))
        assertEquals(Lang.EN, RoutineRouter.lang("Remind me to call the bank on the 20th", route("Remind me to call the bank on the 20th")!!))
    }

    @Test fun lockedItSaysToUnlock() {
        val c = route("Remind me to call the bank on the twentieth of November.")!!
        assertEquals("Unlock first: reminders only go in your calendar with the phone unlocked.", RoutineLockedPhone.refuse(c, locked = true))
        assertNull(RoutineLockedPhone.refuse(c, locked = false))
    }

    // ------------------------------------------------------------------ the call and its card

    @Test fun theAlertTravelsWithTheCall() {
        val a = Action.AddEvent("Call the bank", "on the twentieth of November", alert = true)
        val args = RoutineCodec.args(a)
        assertEquals(true, args["alert"])
        assertEquals(a, (ToolCalls.parse(RawToolCall("add_event", args)) as ParsedCall.Ok).action)
        // A plain event stays as it was.
        assertFalse(RoutineCodec.args(Action.AddEvent("Dentist", "Friday 3pm")).containsKey("alert"))
        assertFalse(((ToolCalls.parse(RawToolCall("add_event", mapOf("title" to "Dentist", "when" to "Friday 3pm"))) as ParsedCall.Ok).action as Action.AddEvent).alert)
    }

    private val allDay = EventPlan(at(11, 20), at(11, 21), true, 7L, "Personal", 2026, at(11, 20, 9))
    private val timed = EventPlan(at(10, 21, 18, 5), at(10, 21, 19, 5), false, 7L, "Personal", 2026, at(10, 21, 18, 5))

    private fun at(month: Int, day: Int, h: Int = 0, m: Int = 0) = ZonedDateTime.of(2026, month, day, h, m, 0, 0, zone)

    @Test fun theCardNamesTheCalendarAndTheAlert() {
        val a = Action.AddEvent("Call the bank", "on the twentieth of November", alert = true, plan = allDay)
        assertEquals("Add **Call the bank** on Fri Nov 20 (all day) to *Personal*, with an alert at 09:00", a.summary().en())
        assertEquals("Ajouter **Call the bank** le vendredi 20 novembre (toute la journée) à *Personal*, avec une alerte à 9 h",
            plain(a.summary().render(Langs.of(Lang.FR))))
        val inApp = a.copy(plan = allDay.copy(calendarId = null, calendarName = null))
        assertEquals("Add **Call the bank** on Fri Nov 20 (all day) in your calendar app, with an alert at 09:00", inApp.summary().en())
        // An alert already past is never promised.
        assertEquals("Add **Call the bank** on Wed Oct 21 (all day) to *Personal*",
            a.copy(plan = allDay.copy(start = at(10, 21), end = at(10, 22), alertAt = null)).summary().en())
    }

    @Test fun itsCardAlwaysAsksFirst() {
        val auto = RobotSettings().let { it.copy(approvals = it.approvals + (ToolName.ADD_EVENT to Approval.AUTO)) }
        assertEquals(GateDecision.RUN, ApprovalGate.decide(ToolName.ADD_EVENT, false, auto, asked = true))
        assertEquals(GateDecision.CONFIRM, ApprovalGate.decide(ToolName.ADD_EVENT, false, auto, setOf(AskWhy.REMINDER), asked = true))
        // A yes may answer it.
        assertNull(CardAnswer.tapFor(setOf(AskWhy.REMINDER)))
    }

    @Test fun robotsLineIsTheCardsWords() {
        assertEquals("Added to Personal: “Call the bank”, Fri Nov 20 (all day), with an alert at 09:00.", EventText.added("Call the bank", allDay, alert = true).en())
        assertEquals("Ajouté à Personal : « Appeler la banque », vendredi 20 novembre (toute la journée), avec une alerte à 9 h.",
            plain(EventText.added("Appeler la banque", allDay, alert = true).render(Langs.of(Lang.FR))))
        assertEquals("Added to Personal: “Stretch”, Wed Oct 21, 18:05–19:05, with an alert at 18:05.", EventText.added("Stretch", timed, alert = true).en())
        // The alert's row didn't go in: the line says so, never claims it.
        assertEquals("Added to Personal: “Call the bank”, Fri Nov 20 (all day). Its alert couldn't be set: add one in your calendar app.",
            EventText.added("Call the bank", allDay, alert = false).en())
        // An event without an alert.
        assertEquals("Added to Personal: “Dentist”, Wed Oct 21, 18:05–19:05.", EventText.added("Dentist", timed.copy(alertAt = null), alert = false).en())
        assertTrue(ActionOutcome.line(Outcome(ToolName.ADD_EVENT, ActionStatus.DONE, "Added to the calendar.",
            spokenText = EventText.added("Call the bank", allDay, true), spoken = EventText.added("Call the bank", allDay, true).en())).contains("Fri Nov 20"))
    }

    // ------------------------------------------------------------------ polish-rem-1: remind me the way people say it

    private fun sunday(h: Int, m: Int = 0) = ZonedDateTime.of(2026, 11, 15, h, m, 0, 0, zone)

    private fun monday(h: Int) = ZonedDateTime.of(2026, 11, 16, h, 0, 0, 0, zone)

    /** A reminder as you see it: its title, its plan, its card's words and Robot's line once it's added. */
    private data class ReminderCard(val title: String, val plan: EventPlan, val shown: String, val said: String)

    /**
     * The card for [words] said at [at]: the router's reminder as PanelRoutines hands it on (an event with its alert), read
     * as ToolExecutor.prepareEvent reads it, in the language it was said in. Null when the words make no reminder.
     */
    private fun card(words: String, at: ZonedDateTime): ReminderCard? {
        val r = RoutineRouter.route(words, at) as? RoutineCommand.RemindOn ?: return null
        val lang = RoutineRouter.lang(words, r) ?: Lang.EN
        val a = Action.AddEvent(r.title, r.whenText, alert = true)
        val t = when (val read = RepeatWords.eventTimes(a, at, RobotSettings().eventMinutes, lang)) {
            is Read.Ok -> read.value
            else -> return null
        }
        val plan = EventPlan(t.span.start, t.span.end!!, t.span.allDay, 7L, "Personal", at.year, EventAlert.at(t.span, at), t.repeat)
        val l = Langs.of(lang)
        return ReminderCard(r.title, plan, plain(a.copy(plan = plan).summary().render(l)), plain(EventText.added(r.title, plan, alert = true).render(l)))
    }

    /**
     * [said], with no day, makes the reminder [dated] makes (the same words with their day): its title, its start and its
     * alert at [start], with the card and Robot's line naming the [day] and the [alert].
     */
    private class Same(val said: String, val dated: String, val at: ZonedDateTime, val start: ZonedDateTime, val day: String, val alert: String)

    private fun sameAs(vararg cases: Same) {
        // The forms with their day make their cards on the base too: they check the cards' own words first.
        for (k in cases) {
            val d = card(k.dated, k.at)
            assertEquals(k.dated, k.start to k.start, d?.plan?.let { it.start to it.alertAt })
            assertTrue("${k.dated} → $d", d!!.shown.contains(k.day) && d.shown.contains(k.alert) && d.said.contains(k.alert))
        }
        fun seen(words: String, k: Same) = card(words, k.at).let { c -> "${k.said} → ${c?.let { it.title to it.plan }}, " +
            "names its day and alert: ${c != null && c.shown.contains(k.day) && c.shown.contains(k.alert) && c.said.contains(k.alert)}" }
        assertEquals(cases.map { seen(it.dated, it) }, cases.map { seen(it.said, it) })
    }

    /** What [words] make, and the language Robot answers in. */
    private fun heard(words: String) = route(words).let { "$it ${it?.let { c -> RoutineRouter.lang(words, c) }}" }

    // R-1.1 (audit #1 R1, #10 R2): a time with no day gets its reminder, today while it's ahead, with its alert and card.
    // Fails on the base: remindOn's dated() needs a day (RoutineRouter.kt:572-575), so route gives null: the model gets it.
    @Test fun aTimeWithNoDayIsTodayWhileItIsAhead() {
        sameAs(Same("remind me to call Bob at 5", "remind me to call Bob today at 5", sunday(14), sunday(17), "Sun Nov 15", "with an alert at 17:00"),
            // At 20:00 "at 9" is 9 tonight, the next time the clock shows it, never 9 tomorrow morning.
            Same("remind me at 9 to take my pills", "remind me to take my pills today at 9 pm", sunday(20), sunday(21), "Sun Nov 15", "with an alert at 21:00"))
    }

    // R-1.1: once that time has passed today, it's the next time the clock shows it, tomorrow, and the card names the day.
    // Fails on the base: as above, route gives null.
    @Test fun aTimeWithNoDayThatHasPassedIsTomorrow() {
        sameAs(Same("remind me to call Bob at 5", "remind me to call Bob tomorrow at 5 am", sunday(18), monday(5), "Mon Nov 16", "with an alert at 05:00"),
            // Baseline row 963: "in the morning at 7" is 07:00, here tomorrow's.
            Same("remind me in the morning at 7 to call Bob", "remind me to call Bob at 7 tomorrow morning", sunday(14), monday(7), "Mon Nov 16", "with an alert at 07:00"))
    }

    // R-1.1, in French: « à 17 h 30 » with no day is today while it's ahead, tomorrow once it has passed (« h » as said).
    // Fails on the base: as above, route gives null.
    @Test fun uneHeureSansJourDonneSonRappel() {
        sameAs(Same("Rappelle-moi d'appeler Bob à 17 h 30", "Rappelle-moi d'appeler Bob aujourd'hui à 17 h 30", sunday(14), sunday(17, 30),
            "dimanche 15 novembre", "avec une alerte à 17 h 30"),
            Same("rappelle-moi à 17 h d'appeler Bob", "rappelle-moi demain à 17 h d'appeler Bob", sunday(18), monday(17), "lundi 16 novembre", "avec une alerte à 17 h"))
    }

    // R-1.2 (audit #3 R1): a reminder's title never holds another time. Fails on the base: remindOn takes the first ending
    // that reads as a day and keeps all before it as the title, unchecked (RoutineRouter.kt:576-591): one Friday reminder.
    @Test fun aTitleNeverHoldsAnotherTime() {
        val said = listOf("remind me to call Mom tomorrow at 5 and to water the plants on Friday", "remind me on Friday to call Mom tomorrow at 5",
            "Remind me to pay the rent on the 1st and call the bank Friday")
        val time = Regex("""\d|tomorrow""", RegexOption.IGNORE_CASE)
        assertEquals(emptyList<String>(), said.map { it to RoutineRouter.route(it, sunday(14)) }
            .filter { (_, r) -> r is RoutineCommand.RemindOn && time.containsMatchIn(r.title) }.map { (s, r) -> "$s → $r" })
    }

    // R-1.2, in French. Fails on the base: as above; « vendredi » is the ending that reads as a day.
    @Test fun unTitreNeGardeJamaisUneAutreHeure() {
        val said = listOf("Rappelle-moi d'appeler maman demain à 17 h et d'arroser les plantes vendredi", "Rappelle-moi vendredi d'appeler maman demain à 17 h")
        val time = Regex("""\d|demain""", RegexOption.IGNORE_CASE)
        assertEquals(emptyList<String>(), said.map { it to RoutineRouter.route(it, sunday(14)) }
            .filter { (_, r) -> r is RoutineCommand.RemindOn && time.containsMatchIn(r.title) }.map { (s, r) -> "$s → $r" })
    }

    // R-1.3 (audit #4 R1): the vous forms make the reminder the tu forms make, in French. Fails on the base: DATED_LEAD and
    // the French checks know only the tu leads (RoutineRouter.kt:556-557, 571), so route gives null.
    @Test fun rappelezMoiFaitLeMemeRappel() {
        val forms = listOf(
            "Rappelez-moi d'appeler le dentiste demain à 10 h" to "Rappelle-moi d'appeler le dentiste demain à 10 h",
            "Faites-moi penser de payer le loyer le 1er décembre" to "Fais-moi penser de payer le loyer le 1er décembre",
            "Mettez un rappel lundi à 9 h pour le recyclage" to "Mets un rappel lundi à 9 h pour le recyclage")
        assertEquals(forms.map { it.second }, forms.map { it.second }.filter { route(it) is RoutineCommand.RemindOn })
        assertEquals(forms.map { (vous, tu) -> "$vous → ${heard(tu)}" }, forms.map { (vous, _) -> "$vous → ${heard(vous)}" })
    }

    // R-1.3: a question, tu or vous (« tu peux-tu » is common in Quebec), makes the same reminder. Fails on the base: FILLER
    // strips « peux tu » but nothing then reads « me rappeler » as a lead (RoutineRouter.kt:260-264), so route gives null.
    @Test fun peuxTuMeRappelerFaitLeMemeRappel() {
        val want = "Rappelle-moi d'appeler maman vendredi à 17 h"
        assertTrue(heard(want), route(want) is RoutineCommand.RemindOn)
        val asks = listOf("Peux-tu me rappeler d'appeler maman vendredi à 17 h ?", "Pouvez-vous me rappeler d'appeler maman vendredi à 17 h ?",
            "Tu peux-tu me rappeler d'appeler maman vendredi à 17 h")
        assertEquals(asks.map { "$it → ${heard(want)}" }, asks.map { "$it → ${heard(it)}" })
    }

    // R-1.3: the vous form of a moment reminder too. Fails on the base: the moment leads are tu only (RoutineRouter.kt:540, 548).
    @Test fun rappelezMoiQuandJeDebranche() {
        val forms = listOf("Rappelez-moi de sortir le linge quand je débranche mon téléphone" to "Rappelle-moi de sortir le linge quand je débranche mon téléphone",
            "Rappelez-moi de prendre mon sac quand je sors de l'auto" to "Rappelle-moi de prendre mon sac quand je sors de l'auto")
        assertEquals(forms.map { it.second }, forms.map { it.second }.filter { route(it) is RoutineCommand.RemindWhen })
        assertEquals(forms.map { (vous, tu) -> "$vous → ${route(tu)}" }, forms.map { (vous, _) -> "$vous → ${route(vous)}" })
    }

    // polish-rem-1: « Rappelez-moi » before a number is "call me back", never a reminder; one reminder with "and" in its
    // title stays one.
    @Test fun rappelezMoiAuNumeroNEstPasUnRappel() {
        assertNull(route("Rappelez-moi au 555-0123"))
        assertNull(route("Pouvez-vous me rappeler au 555-0123"))
        assertEquals(on("Buy milk and eggs", "on Friday"), route("remind me to buy milk and eggs on Friday"))
    }

    // R-1.3, in English: "create a reminder" is a lead too. Fails on the base: DATED_LEAD has set, add and make a reminder,
    // not create (RoutineRouter.kt:556-557), so route gives null.
    @Test fun createAReminderIsAReminder() {
        assertEquals(on("Call Mom", "tomorrow at 9"), route("create a reminder to call Mom tomorrow at 9"))
    }

    // R-1.3: when the router misses a vous form, the model is still shown the calendar's tools. Fails on the base: ToolRouter's
    // CALENDAR words know only « rappelle » (Groups.kt:71-77).
    @Test fun theModelSeesTheCalendarForVousForms() {
        val said = listOf("Faites-moi penser de payer le loyer", "Rappelez-moi de payer le loyer")
        assertEquals(said, said.filter { ToolGroup.CALENDAR in ToolRouter.route(it) })
    }

    // R-1.3: chat-only mode hears these asks as an event too. Fails on the base: ChatOnly's add_event patterns know only
    // « rappelle moi » and "remind me" leads (ChatOnly.kt:129).
    @Test fun chatOnlyHearsEveryReminderLead() {
        val said = listOf("Rappelez-moi d'appeler le dentiste demain à 10 h", "Peux-tu me rappeler d'appeler maman vendredi à 17 h",
            "Pouvez-vous me rappeler d'appeler maman vendredi à 17 h", "don't let me forget to call Mom tomorrow at 9")
        assertEquals(said.map { "$it → ${ToolName.ADD_EVENT}" }, said.map { "$it → ${ChatOnly.actionAsked(it)}" })
    }

    // ------------------------------------------------------------------ polish-rem-1-b: the gaps check-polish-rem-1 found

    /** [words] said at [at] as its card reads in short: title, start, alert, repeat and the language Robot answers in. */
    private fun shortCard(words: String, at: ZonedDateTime): String? {
        val r = RoutineRouter.route(words, at) as? RoutineCommand.RemindOn ?: return null
        val lang = RoutineRouter.lang(words, r) ?: Lang.EN
        val t = when (val read = RepeatWords.eventTimes(Action.AddEvent(r.title, r.whenText, alert = true), at, RobotSettings().eventMinutes, lang)) {
            is Read.Ok -> read.value
            else -> return "unreadable $r"
        }
        return "${r.title} ${t.span.start.toLocalDateTime()}${if (t.span.allDay) " all day" else ""}, alert ${EventAlert.at(t.span, at)?.toLocalDateTime()}, " +
            "repeat ${t.repeat?.rrule()}, $lang"
    }

    private fun shortCards(at: ZonedDateTime, vararg said: Pair<String, String>) =
        assertEquals(said.map { (s, c) -> "$s → $c" }, said.map { (s, _) -> "$s → ${shortCard(s, at)}" })

    // polish-rem-1-b (check 12a, 12d; a regression): a time that names a thing in the title ("my 3 pm appointment", "a table
    // for 7") is the title's own, so the day makes the card, title kept whole, as before polish-rem-1. Fails on the head: a
    // title with any time is refused (RoutineRouter.kt:627), so route gives null and the model gets it, with no alert.
    @Test fun aTitleWithItsOwnTimeKeepsItsReminder() {
        // Without the title's own time the card is made, on the head too.
        assertEquals("Cancel my appointment 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, EN",
            shortCard("remind me tomorrow to cancel my appointment", sunday(14)))
        val tomorrow = "Cancel my 3 pm appointment 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, EN"
        shortCards(sunday(14), "remind me tomorrow to cancel my 3 pm appointment" to tomorrow,
            // A typo When.kt already reads.
            "remind me tomorow to cancel my 3 pm appointment" to tomorrow,
            "remind me on Friday to book a table for 7" to "Book a table for 7 2026-11-20T00:00 all day, alert 2026-11-20T09:00, repeat null, EN",
            // Saturday has passed this week (it's Sunday): next Saturday.
            "remind me on Saturday to book a table for 7" to "Book a table for 7 2026-11-21T00:00 all day, alert 2026-11-21T09:00, repeat null, EN",
            // Today, a time still ahead, and the title's own time kept.
            "remind me at 2:30 to cancel my 3 pm appointment" to "Cancel my 3 pm appointment 2026-11-15T14:30, alert 2026-11-15T14:30, repeat null, EN")
    }

    // polish-rem-1-b (check 12F1; the regression, in French): « mon rendez-vous de 15 h » is the title's own time. Fails on
    // the head: as above, route gives null.
    @Test fun unTitreAvecSaPropreHeureGardeSonRappel() {
        // Without the title's own time the card is made, on the head too.
        assertEquals("Annuler mon rendez-vous 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, FR",
            shortCard("rappelle-moi demain d'annuler mon rendez-vous", sunday(14)))
        val demain = "Annuler mon rendez-vous de 15 h 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, FR"
        shortCards(sunday(14), "rappelle-moi demain d'annuler mon rendez-vous de 15 h" to demain,
            "Pouvez-vous me rappeler demain d'annuler mon rendez-vous de 15 h" to demain,
            "rappelle-moi vendredi de réserver une table pour 7" to "Réserver une table pour 7 2026-11-20T00:00 all day, alert 2026-11-20T09:00, repeat null, FR")
    }

    // polish-rem-1-b (check 11F2, 11F3): « h » is the 24-hour clock, so « à 5 h » is 05:00 and « à 9 h » 09:00 (the plan:
    // « h » as said), the next time the clock shows them; never 17 h or 21 h. Fails on the head: a bare « 5 h » is read like
    // "at 5" (When.kt:387): 17:00 at 14:00, and « 9 h » 21:00 at 20:00.
    @Test fun cinqHeuresResteCinqHeures() {
        // While 9 h is still ahead it's today, on the head too.
        assertEquals("Prendre mes pilules 2026-11-15T09:00, alert 2026-11-15T09:00, repeat null, FR", shortCard("rappelle-moi à 9 h de prendre mes pilules", sunday(8)))
        val bob = "Appeler Bob 2026-11-16T05:00, alert 2026-11-16T05:00, repeat null, FR"
        shortCards(sunday(14), "rappelle-moi à 5 h d'appeler Bob" to bob, "rappelle-moi d'appeler Bob à 5 h" to bob, "rappelle-moi à 5h d'appeler Bob" to bob)
        shortCards(sunday(20), "rappelle-moi à 9 h de prendre mes pilules" to "Prendre mes pilules 2026-11-16T09:00, alert 2026-11-16T09:00, repeat null, FR")
    }

    // polish-rem-1-b (check 11q, 11F6): a repeating ask keeps its repeat and alert (docs/ops/reports/polish-reminders.md,
    // batch 4: "every Monday at 9" keeps its repeat), titled without "every day"; never a one-off tonight. "at 8" is the next
    // time the clock shows it (R-1.1). Fails on the head: remindOn reads only "at 8" and keeps "every day" in the title: a
    // one-off at 20:00 titled "Take my pills every day".
    @Test fun everyDayIsARepeatingReminderNeverAOneOff() {
        val pills = "Take my pills 2026-11-15T20:00, alert 2026-11-15T20:00, repeat FREQ=DAILY, EN"
        shortCards(sunday(14), "remind me to take my pills every day at 8" to pills, "remind me every day at 8 to take my pills" to pills,
            "rappelle-moi de prendre mes pilules tous les jours à 8 h" to "Prendre mes pilules 2026-11-16T08:00, alert 2026-11-16T08:00, repeat FREQ=DAILY, FR")
    }

    // ------------------------------------------------------------------ polish-rem-1-c: the breaks check-polish-rem-1-b found

    // polish-rem-1-c (check-polish-rem-1-b N12, N13; break 1, made by b60ea3b18): in a reminder « 5 h » stays 05:00 as said,
    // but a part of the day always wins: « ce soir à 8 h » is 20:00, « demain après-midi à 3 h » 15:00, with its card. Fails
    // on 04356795b: When.kt:931-934 zero-pads « N h », so it reads as 24-hour: « ce soir à 8 h » is 08:00, passed: no card
    // ("That time has passed."), and « après-midi à 3 h » is 03:00. release/1.4 d4d809364: not there (b60ea3b18 isn't in it).
    @Test fun unePartieDuJourGagneDansUnRappel() {
        // « 5 h » alone stays as said (cinqHeuresResteCinqHeures), and « matin » keeps the morning, on the head too.
        assertEquals("Appeler Bob 2026-11-16T05:00, alert 2026-11-16T05:00, repeat null, FR", shortCard("rappelle-moi à 5 h d'appeler Bob", sunday(14)))
        assertEquals("Appeler Bob 2026-11-16T05:00, alert 2026-11-16T05:00, repeat null, FR", shortCard("rappelle-moi demain matin à 5 h d'appeler Bob", sunday(14)))
        val poubelles = "Sortir les poubelles 2026-11-15T20:00, alert 2026-11-15T20:00, repeat null, FR"
        shortCards(sunday(14), "rappelle-moi ce soir à 8 h de sortir les poubelles" to poubelles,
            "rappelle-moi de sortir les poubelles ce soir à 8 h" to poubelles,
            "rappelle-moi à 8 h du soir de sortir les poubelles" to poubelles,
            "rappelle-moi demain après-midi à 3 h d'appeler Bob" to "Appeler Bob 2026-11-16T15:00, alert 2026-11-16T15:00, repeat null, FR",
            "rappelle-moi vendredi soir à 7 h d'appeler Bob" to "Appeler Bob 2026-11-20T19:00, alert 2026-11-20T19:00, repeat null, FR")
    }

    // polish-rem-1-c (check-polish-rem-1-b R1, R2, R14; break 2): a repeat's hour is read on the repeat's own day, as "on Monday
    // at 9" reads it, never from the clock when it's said: "every Monday at 9" is Mondays 09:00 said on Sunday at 20:00 or on
    // Monday at 10:00; "every Sunday at 5" is Sundays 17:00 said on Sunday at 18:00. Fails on 04356795b: remindOn reads the ask
    // without its repeat (RoutineRouter.kt:618-626), so the hour is the next time the clock shows it from now: 21:00 at 20:00 and
    // at 10:00, 05:00 at 18:00. release/1.4 d4d809364: not this path (its remindOn has no repeat reading; read, not run there).
    @Test fun aRepeatsHourIsReadOnItsOwnDay() {
        // "every day" keeps the next time the clock shows it (everyDayIsARepeatingReminderNeverAOneOff), the day said once reads
        // "at 9" as the morning, and French « h » is as said, on the head too.
        assertEquals("Take my pills 2026-11-15T20:00, alert 2026-11-15T20:00, repeat FREQ=DAILY, EN", shortCard("remind me every day at 8 to take my pills", sunday(14)))
        assertEquals("Call Bob 2026-11-16T09:00, alert 2026-11-16T09:00, repeat null, EN", shortCard("remind me on Monday at 9 to call Bob", sunday(20)))
        shortCards(sunday(20), "rappelle-moi tous les lundis à 9 h d'appeler Bob" to "Appeler Bob 2026-11-16T09:00, alert 2026-11-16T09:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO, FR")
        shortCards(sunday(18), "rappelle-moi chaque dimanche à 17 h d'appeler maman" to "Appeler maman 2026-11-22T17:00, alert 2026-11-22T17:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=SU, FR")
        val mondays = "Call Bob 2026-11-16T09:00, alert 2026-11-16T09:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO, EN"
        val sundays = "Call Mom 2026-11-22T17:00, alert 2026-11-22T17:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=SU, EN"
        val said = listOf(Triple(sunday(20), "remind me every Monday at 9 to call Bob", mondays),
            Triple(sunday(20), "remind me to call Bob every Monday at 9", mondays), Triple(sunday(20), "remind me each Monday at 9 to call Bob", mondays),
            Triple(monday(10), "remind me every Monday at 9 to call Bob", "Call Bob 2026-11-23T09:00, alert 2026-11-23T09:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO, EN"),
            Triple(sunday(18), "remind me every Sunday at 5 to call Mom", sundays), Triple(sunday(18), "remind me to call Mom every Sunday at 5", sundays))
        assertEquals(said.map { (at, s, c) -> "${at.toLocalDateTime()} $s → $c" }, said.map { (at, s, _) -> "${at.toLocalDateTime()} $s → ${shortCard(s, at)}" })
    }

    // polish-rem-1-c (check-polish-rem-1-b R9, M9, M10; break 3): "everyday" naming a thing ("everyday plates") and "a" before a
    // thing's time ("a 7 pm table") are the title's own, so the day makes the card, title whole. Fails on 04356795b: "everyday"
    // is a repeat to remindOn (REPEAT_SAID, RoutineRouter.kt:671), so the title loses it and "everyday" alone is the when:
    // unreadable, no card; and English "a" is in TIME_AT as a folded « à » (:667), so ledByAt (:676) takes "a 7 pm" for the
    // reminder's when and made() refuses the title: no card. release/1.4 d4d809364: not there (its made() checks no title time).
    @Test fun anEverydayThingOrAThreePmMeetingKeepsItsReminder() {
        // A thing's own time after "my" keeps its card (aTitleWithItsOwnTimeKeepsItsReminder), on the head too.
        assertEquals("Cancel my 3 pm appointment 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, EN",
            shortCard("remind me tomorrow to cancel my 3 pm appointment", sunday(14)))
        shortCards(sunday(14), "remind me tomorrow to buy everyday plates" to "Buy everyday plates 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, EN",
            "remind me on Friday to wash my everyday shoes" to "Wash my everyday shoes 2026-11-20T00:00 all day, alert 2026-11-20T09:00, repeat null, EN",
            "remind me tomorrow to book a 7 pm table" to "Book a 7 pm table 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, EN",
            "remind me on Friday to confirm a 3 pm meeting" to "Confirm a 3 pm meeting 2026-11-20T00:00 all day, alert 2026-11-20T09:00, repeat null, EN",
            "remind me tomorrow to cancel a 10:30 appointment" to "Cancel a 10:30 appointment 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, EN")
    }

    // polish-rem-1-c (check-polish-rem-1-b M11, M12; break 4): a clock at the title's end with no word before it ("call Mom 5 pm",
    // « appeler maman 17 h ») is the reminder's time on the day said: tomorrow at 17:00, never an all-day card with a 09:00 alert
    // titled "Call Mom 5 pm". Fails on 04356795b: ledByAt (RoutineRouter.kt:676) takes an unled time for the title's own, so
    // made() keeps it in the title and "tomorrow" alone is the when. release/1.4 d4d809364: the same break, read, not run (its
    // made() keeps any title whole).
    @Test fun aClockAtTheTitlesEndIsTheReminderTime() {
        // "set a reminder for 6" (round b) and a time led by « pour » (the thing's own) stay as they are, on the head too.
        assertEquals("Call Mom 2026-11-15T18:00, alert 2026-11-15T18:00, repeat null, EN", shortCard("set a reminder for 6 to call Mom", sunday(14)))
        assertEquals("Réserver pour 19 h 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, FR", shortCard("rappelle-moi lundi de réserver pour 19 h", sunday(14)))
        shortCards(sunday(14), "remind me tomorrow to call Mom 5 pm" to "Call Mom 2026-11-16T17:00, alert 2026-11-16T17:00, repeat null, EN",
            "remind me tomorrow to call Mom 5:30 pm" to "Call Mom 2026-11-16T17:30, alert 2026-11-16T17:30, repeat null, EN",
            "remind me on Friday to call the dentist 10 am" to "Call the dentist 2026-11-20T10:00, alert 2026-11-20T10:00, repeat null, EN",
            "rappelle-moi demain d'appeler maman 17 h" to "Appeler maman 2026-11-16T17:00, alert 2026-11-16T17:00, repeat null, FR",
            "rappelle-moi vendredi d'appeler le dentiste 10 h 30" to "Appeler le dentiste 2026-11-20T10:30, alert 2026-11-20T10:30, repeat null, FR")
    }

    // polish-rem-1-c (check-polish-rem-1-b A2; break 5): « et rappelle-moi … », a French follow-up, makes its French card and
    // Robot answers in French. Fails on 04356795b: remindOn skips « et » (RoutineRouter.kt:608) but RoutineRouter.lang's french()
    // looks for a French lead at the start, finds « et », and RemindOn falls to Lang.EN (:393). release/1.4 d4d809364: not the
    // same (its remindOn doesn't skip « et »: no card, the model answers; read, not run there).
    @Test fun etRappelleMoiRepondEnFrancais() {
        // "and remind me …" (round b) answers in English, on the head too.
        assertEquals("Call Bob 2026-11-15T18:00, alert 2026-11-15T18:00, repeat null, EN", shortCard("and remind me to call Bob at 6", sunday(14)))
        val bob = "Appeler Bob 2026-11-15T18:00, alert 2026-11-15T18:00, repeat null, FR"
        shortCards(sunday(14), "et rappelle-moi d'appeler Bob à 18 h" to bob, "Et rappelle-moi à 18 h d'appeler Bob" to bob,
            "et peux-tu me rappeler d'appeler Bob à 18 h" to bob,
            "et rappelle-moi demain d'appeler Bob" to "Appeler Bob 2026-11-16T00:00 all day, alert 2026-11-16T09:00, repeat null, FR")
    }

    // s01-1, s02-2 (code-review-14 question 1, answered 21 Nov: reminders too): "remind me to call the bank tomorrow at 9"
    // said at 00:30 goes on the calendar at 9:00 that morning, not a day late. Fails on the base: its words read as Thursday
    // (When.kt:303). Each entry: where the reminder lands, or why it didn't.
    @Test fun remindMeTomorrowAfterMidnightIsThatMorning() {
        val late = at(10, 21, 0, 30)
        fun lands(words: String, lang: Lang): Any {
            val cmd = RoutineRouter.route(words, late) as? RoutineCommand.RemindOn ?: return "not a dated reminder: $words"
            val (_, whenText) = cmd
            return (WhenParser.parse(whenText, late, lang) as? Read.Ok)?.value?.start ?: "unreadable: $whenText"
        }
        val said = listOf("Remind me to call the bank tomorrow at 9" to Lang.EN, "remind me to call the bank tomorow at 9am" to Lang.EN,
            "Rappelle-moi d'appeler la banque demain à 9 h" to Lang.FR)
        assertEquals(said.map { at(10, 21, 9) }, said.map { (w, l) -> lands(w, l) })
    }

    // ------------------------------------------------------------------ polish-rem-1-d: R7, R11 and the gaps check-polish-rem-1-c found

    /** [shortCard] without its alert, as the check's probe printed it (/home/user/Robot/logs/check-polish-rem-1-c/). */
    private fun probeCard(words: String, at: ZonedDateTime) = shortCard(words, at)?.replace(Regex(", alert [^,]+"), "")

    // polish-rem-1-d (check-polish-rem-1-c R7, made by round c): a repeat with no time is a repeating reminder on its day, titled
    // without the repeat, or the model's (no card); never a when Robot can't read, so never "say a date". Fails on the merge
    // 54424397e: remindOn claims "every monday" as the when, which RepeatWords can't read: "unreadable", and Robot asks for a
    // date (round b left it to the model).
    @Test fun aRepeatWithNoTimeIsARepeatingReminderOrTheModels() {
        val mondays = "repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO"
        val said = listOf(Triple("remind me every Monday to call Bob", "Call Bob 2026-11-16", "$mondays, EN"),
            Triple("remind me to call Bob every Monday", "Call Bob 2026-11-16", "$mondays, EN"),
            Triple("Remind me each Monday to call Bob", "Call Bob 2026-11-16", "$mondays, EN"),
            Triple("remind me every day to water the plants", "Water the plants 2026-11-1[56]", "repeat FREQ=DAILY, EN"),
            Triple("Remind me to water the plants every day.", "Water the plants 2026-11-1[56]", "repeat FREQ=DAILY, EN"),
            Triple("rappelle-moi tous les lundis d'appeler Bob", "Appeler Bob 2026-11-16", "$mondays, FR"),
            Triple("rappelle-moi d'appeler Bob chaque lundi", "Appeler Bob 2026-11-16", "$mondays, FR"),
            Triple("rappelle-moi de prendre mes pilules tous les jours", "Prendre mes pilules 2026-11-1[56]", "repeat FREQ=DAILY, FR"))
        fun fine(start: String, tail: String, card: String?) = card == null || Regex("${start}T\\S+( all day)?, alert \\S+, $tail").matches(card)
        val ok = "a repeating card or the model's"
        assertEquals(said.map { (s, _, _) -> "$s → $ok" },
            said.map { (s, start, tail) -> shortCard(s, sunday(20)).let { "$s → ${if (fine(start, tail, it)) ok else it}" } })
    }

    // polish-rem-1-d (check-polish-rem-1-c R11, made by round c): a repeat with an end ("every day until Friday") keeps the repeat
    // and its end out of the title: a repeating card that ends then, or, while the code can't hold the end, the model's (no card);
    // never a one-off card on the end's day. Fails on the merge 54424397e: round c's skip rule takes "Friday" for the when and
    // leaves "every day until" in the title: a one-off all-day Friday card titled "Take my pills every day until".
    @Test fun aRepeatWithAnEndIsNeverAOneOff() {
        val said = listOf("remind me to take my pills every day until Friday" to "Take my pills",
            "remind me every day until Friday to take my pills" to "Take my pills",
            "remind me to take my pills every day at 8 until Friday" to "Take my pills",
            "remind me to call Bob every Monday until December" to "Call Bob",
            "rappelle-moi de prendre mes pilules tous les jours jusqu'à vendredi" to "Prendre mes pilules",
            "rappelle-moi tous les jours jusqu'à vendredi de prendre mes pilules" to "Prendre mes pilules")
        fun fine(title: String, card: String?) = card == null ||
            Regex("$title 2026-11-1[56]T\\S+( all day)?, alert \\S+, repeat FREQ=\\w+;[^,]*UNTIL=[^,]+, (EN|FR)").matches(card)
        val ok = "a repeating card that ends, or the model's"
        assertEquals(said.map { (s, _) -> "$s → $ok" },
            said.map { (s, title) -> shortCard(s, sunday(14)).let { "$s → ${if (fine(title, it)) ok else it}" } })
    }

    // polish-rem-1-d (check-polish-rem-1-c R1, R5, V2, V3; gaps): a time said before the repeat ("at 9 every Monday", « à 9 h tous
    // les lundis ») or after it with no "at" ("every day 8 am", « tous les jours 8 h ») makes the repeating card, as "every Monday
    // at 9" does (aRepeatsHourIsReadOnItsOwnDay). Fails on the merge 54424397e: no card for any; remindOn's day-first regex returns
    // null for a time before the repeat, and round c's skip rule drops a repeat followed by a clock with no "at".
    @Test fun aTimeBeforeTheRepeatOrWithoutAtMakesTheCard() {
        val mondays = "Call Bob 2026-11-16T09:00, alert 2026-11-16T09:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO, EN"
        val lundis = "Appeler Bob 2026-11-16T09:00, alert 2026-11-16T09:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO, FR"
        shortCards(sunday(20), "remind me at 9 every Monday to call Bob" to mondays, "remind me at 9 am every Monday to call Bob" to mondays,
            "remind me to call Bob at 9 every Monday" to mondays,
            "rappelle-moi à 9 h tous les lundis d'appeler Bob" to lundis, "rappelle-moi à 9 h chaque lundi d'appeler Bob" to lundis)
        val pills = "Take my pills 2026-11-16T08:00, alert 2026-11-16T08:00, repeat FREQ=DAILY, EN"
        val pilules = "Prendre mes pilules 2026-11-16T08:00, alert 2026-11-16T08:00, repeat FREQ=DAILY, FR"
        shortCards(sunday(14), "remind me every day 8 am to take my pills" to pills, "remind me to take my pills every day 8 am" to pills,
            "remind me every day 8:00 am to take my pills" to pills,
            "rappelle-moi tous les jours 8 h de prendre mes pilules" to pilules, "rappelle-moi de prendre mes pilules tous les jours 8 h" to pilules)
    }

    // polish-rem-1-d (question 163.13, the user said yes to the picks; check-polish-rem-1-c F1, F4, C6): inside a reminder « N h »
    // reads as said, 05:00, with or without a day, as « à 5 h » already does (cinqHeuresResteCinqHeures); a part of the day still
    // wins (unePartieDuJourGagneDansUnRappel). Everything that isn't a reminder keeps WhenFrenchTest's "read as spoken"
    // (roundCClosedStaysClosed). Fails on the merge 54424397e: with a day, remindOn's dated return skips asSaid, so « 5 h » is
    // read as spoken: 17:00.
    @Test fun cinqHeuresAvecUnJourResteCinqHeures() {
        // Without a day, and with a part of the day, on the merge too.
        assertEquals("Appeler Bob 2026-11-16T05:00, alert 2026-11-16T05:00, repeat null, FR", shortCard("rappelle-moi à 5 h d'appeler Bob", sunday(14)))
        assertEquals("Appeler Bob 2026-11-20T19:00, alert 2026-11-20T19:00, repeat null, FR", shortCard("rappelle-moi vendredi soir à 7 h d'appeler Bob", sunday(14)))
        val bob = "Appeler Bob 2026-11-16T05:00, alert 2026-11-16T05:00, repeat null, FR"
        shortCards(sunday(14), "rappelle-moi demain à 5 h d'appeler Bob" to bob, "rappelle-moi d'appeler Bob demain à 5 h" to bob,
            "rappelle-moi lundi à 5 h d'appeler Bob" to bob,
            "rappelle-moi demain d'appeler maman 5 h" to "Appeler maman 2026-11-16T05:00, alert 2026-11-16T05:00, repeat null, FR",
            "rappelle-moi vendredi à 6 h 30 d'appeler Bob" to "Appeler Bob 2026-11-20T06:30, alert 2026-11-20T06:30, repeat null, FR",
            "rappelle-moi tous les lundis à 5 h de sortir les poubelles" to
                "Sortir les poubelles 2026-11-16T05:00, alert 2026-11-16T05:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO, FR",
            "rappelle-moi chaque vendredi à 5 h d'appeler Bob" to "Appeler Bob 2026-11-20T05:00, alert 2026-11-20T05:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=FR, FR",
            "rappelle-moi lundi après-midi à 5 h d'appeler Bob" to "Appeler Bob 2026-11-16T17:00, alert 2026-11-16T17:00, repeat null, FR")
    }

    // polish-rem-1-d guards: what check-polish-rem-1-c found closed stays closed (the event blocker E1-E6, read as spoken; breaks
    // 2 to 5; round b's G1-G10), and a price in the title ("pay Sam 12.50") makes no 12:50 reminder. Passes on the merge
    // 54424397e, as the check's probe read it there.
    @Test fun roundCClosedStaysClosed() {
        fun event(w: String) = when (val read = RepeatWords.eventTimes(Action.AddEvent("Dentiste", w, alert = false), sunday(14), RobotSettings().eventMinutes, Lang.FR)) {
            is Read.Ok -> read.value.span.start.toLocalDateTime().toString()
            else -> "unreadable"
        }
        val events = listOf("vendredi à 3 h" to "2026-11-20T15:00", "demain à 5 h" to "2026-11-16T17:00", "ce soir à 8 h" to "2026-11-15T20:00",
            "lundi à 10 h 30" to "2026-11-16T10:30", "demain à 5 h du matin" to "2026-11-16T05:00", "à 5 h" to "2026-11-15T17:00")
        assertEquals(events.map { (w, t) -> "$w → $t" }, events.map { (w, _) -> "$w → ${event(w)}" })
        val su = "repeat FREQ=WEEKLY;WKST=MO;BYDAY=SU"
        val mo = "repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO"
        val cards = listOf(Triple(sunday(14), "set a reminder for 6 to call Mom", "Call Mom 2026-11-15T18:00, repeat null, EN"),
            Triple(sunday(14), "set a reminder for 6:30 to call Mom", "Call Mom 2026-11-15T18:30, repeat null, EN"),
            Triple(sunday(14), "remind me tomorrow to call Dad", "Call Dad 2026-11-16T00:00 all day, repeat null, EN"),
            Triple(sunday(14), "rappelle-moi demain de confirmer mon rendez-vous", "Confirmer mon rendez-vous 2026-11-16T00:00 all day, repeat null, FR"),
            Triple(sunday(14), "remind me tomorrow to watch the 6 o'clock news", "Watch the 6 o'clock news 2026-11-16T00:00 all day, repeat null, EN"),
            Triple(sunday(14), "remind me every day at 8 to take my pills", "Take my pills 2026-11-15T20:00, repeat FREQ=DAILY, EN"),
            Triple(sunday(14), "rappelle-moi tous les jours à 20 h de prendre mes pilules", "Prendre mes pilules 2026-11-15T20:00, repeat FREQ=DAILY, FR"),
            Triple(sunday(14), "remind me to call Mom tomorrow at 5 please", "Call Mom 2026-11-16T17:00, repeat null, EN"),
            Triple(sunday(14), "rappelle-moi demain de réserver pour 19 h", "Réserver pour 19 h 2026-11-16T00:00 all day, repeat null, FR"),
            Triple(sunday(14), "rappelle-moi lundi de prendre mon rendez-vous de 15 h", "Prendre mon rendez-vous de 15 h 2026-11-16T00:00 all day, repeat null, FR"),
            Triple(sunday(14), "remind me tomorrow to pay Sam 12.50", "Pay Sam 12.50 2026-11-16T00:00 all day, repeat null, EN"),
            Triple(sunday(14), "remind me tomorrow to buy milk 3.50", "Buy milk 3.50 2026-11-16T00:00 all day, repeat null, EN"),
            Triple(sunday(23, 50), "remind me tomorrow to call Mom 5 pm", "Call Mom 2026-11-16T17:00, repeat null, EN"),
            Triple(sunday(14), "remind me to call Mom 5 pm", "Call Mom 2026-11-15T17:00, repeat null, EN"),
            Triple(sunday(14), "rappelle-moi lundi d'appeler le dentiste 10 h 30", "Appeler le dentiste 2026-11-16T10:30, repeat null, FR"),
            Triple(sunday(16), "remind me every Sunday at 5 to call Mom", "Call Mom 2026-11-15T17:00, $su, EN"),
            Triple(sunday(17, 30), "remind me every Sunday at 5 to call Mom", "Call Mom 2026-11-22T17:00, $su, EN"),
            Triple(sunday(23, 50), "remind me every Monday at 12 to call Bob", "Call Bob 2026-11-16T12:00, $mo, EN"),
            Triple(sunday(22), "rappelle-moi chaque lundi à 21 h de sortir les poubelles", "Sortir les poubelles 2026-11-16T21:00, $mo, FR"),
            Triple(at(10, 31, 20), "remind me every Sunday at 9 to call Bob", "Call Bob 2026-11-01T09:00, $su, EN"),
            Triple(at(10, 31, 20), "remind me every Sunday at 1:30 am to call Bob", "Call Bob 2026-11-01T01:30, $su, EN"),
            Triple(ZonedDateTime.of(2027, 3, 13, 20, 0, 0, 0, zone), "remind me every day at 2:30 am to take my pills", "Take my pills 2027-03-14T03:30, repeat FREQ=DAILY, EN"),
            Triple(at(11, 20, 20), "remind me every weekday at 7 to stretch", "Stretch 2026-11-23T07:00, repeat FREQ=WEEKLY;WKST=MO;BYDAY=MO,TU,WE,TH,FR, EN"),
            Triple(sunday(14), "remind me every day, at 8 am, to take my pills", "Take my pills 2026-11-16T08:00, repeat FREQ=DAILY, EN"),
            Triple(sunday(14), "remind me every day at 8 pm to take my pills.", "Take my pills 2026-11-15T20:00, repeat FREQ=DAILY, EN"),
            Triple(sunday(14), "remind me tomorrow to buy an everyday bag", "Buy an everyday bag 2026-11-16T00:00 all day, repeat null, EN"),
            Triple(sunday(14), "remind me on Friday to book a 7:30 table", "Book a 7:30 table 2026-11-20T00:00 all day, repeat null, EN"),
            Triple(sunday(14), "remind me tomorrow to cancel the 3 pm meeting", "Cancel the 3 pm meeting 2026-11-16T00:00 all day, repeat null, EN"),
            Triple(sunday(14), "rappelle-moi à 7 h du soir d'appeler Bob", "Appeler Bob 2026-11-15T19:00, repeat null, FR"),
            Triple(sunday(14), "rappelle-moi à 5 h 30 d'appeler Bob", "Appeler Bob 2026-11-16T05:30, repeat null, FR"),
            Triple(sunday(14), "rappelez-moi à 5 h d'appeler Bob", "Appeler Bob 2026-11-16T05:00, repeat null, FR"),
            Triple(sunday(14), "rappelle-moi à 11 h 30 ce soir d'appeler Bob", "Appeler Bob 2026-11-15T23:30, repeat null, FR"),
            Triple(sunday(4, 30), "rappelle-moi à 5 h d'appeler Bob", "Appeler Bob 2026-11-15T05:00, repeat null, FR"),
            Triple(sunday(9), "rappelle-moi cet après-midi à 3 h d'appeler Bob", "Appeler Bob 2026-11-15T15:00, repeat null, FR"),
            Triple(sunday(14), "rappelle-moi à 9 h du matin de prendre mes pilules", "Prendre mes pilules 2026-11-16T09:00, repeat null, FR"))
        assertEquals(cards.map { (at, s, c) -> "${at.toLocalDateTime()} $s → $c" }, cards.map { (at, s, _) -> "${at.toLocalDateTime()} $s → ${probeCard(s, at)}" })
    }

    // ------------------------------------------------------------------ fix-cr-14-rem-1-d, written before the fix

    private fun landsAt(words: String, n: ZonedDateTime, lang: Lang): Any? {
        val cmd = RoutineRouter.route(words, n) as? RoutineCommand.RemindOn ?: return "not a dated reminder"
        return (WhenParser.parse(cmd.whenText, n, lang) as? Read.Ok)?.value?.start ?: "unreadable: ${cmd.whenText}"
    }

    // Break 1 from your side, a regression from 70e3b72b9: before 05:00 "remind me … tomorrow at 4" goes on the calendar at
    // 16:00 the coming day, as "at 5" goes at 17:00, in English and French. Fails on the base at 02:00 and 04:30: said at
    // 04:30 "at 4" lands on Thursday 16:00 while "at 5" lands on Wednesday 17:00, and "at 1:30" said at 02:00 on Thursday
    // (When.kt:428-429: the morning hour decides the day, the afternoon one the time). Each miss: the words, when, where.
    @Test fun remindMeTomorrowAtAnHourBeforeFiveLandsOnTheComingDay() {
        val said = listOf("1" to (13 to 0), "1:30" to (13 to 30), "2" to (14 to 0), "3" to (15 to 0), "4" to (16 to 0), "5" to (17 to 0))
        val fr = mapOf("1:30" to "1 h 30")
        val miss = mutableListOf<String>()
        for (n in listOf(at(10, 21, 0, 30), at(10, 21, 2, 0), at(10, 21, 4, 30))) for ((h, t) in said) {
            val want = at(10, 21, t.first, t.second)
            for ((w, l) in listOf("remind me to call the bank tomorrow at $h" to Lang.EN,
                    "Rappelle-moi d'appeler la banque demain à ${fr[h] ?: "$h h"}" to Lang.FR)) {
                val got = landsAt(w, n, l)
                if (got != want) miss += "$w (${n.toLocalTime()}): $got"
            }
        }
        assertEquals("", miss.joinToString("\n"))
    }

    // Guards for break 1 (pass on the base): "at 5" said at 04:30 is the coming day, and the check's kept probes hold:
    // "tomorrow night at 9" at 00:30 is that evening, "tomorrow at 9" at 04:59 that morning.
    @Test fun remindMeTomorrowAtFiveKeepsTheComingDay() {
        val n = at(10, 21, 4, 30)
        assertEquals(at(10, 21, 17), landsAt("remind me to call the bank tomorrow at 5", n, Lang.EN))
        assertEquals(at(10, 21, 17), landsAt("Rappelle-moi d'appeler la banque demain à 5 h", n, Lang.FR))
        assertEquals(at(10, 21, 21), landsAt("remind me to call the bank tomorrow night at 9", at(10, 21, 0, 30), Lang.EN))
        assertEquals(at(10, 21, 9), landsAt("remind me to call the bank tomorrow at 9", at(10, 21, 4, 59), Lang.EN))
    }

    // polish-rem-1-e (check-polish-rem-1-d B17, made by round d): an end word inside the title ("go through", "until the end",
    // « jusqu'au bout ») is the title's: the card repeats every day and its title keeps its words. Fails on d670307c1: round d
    // sends a repeat to the model when an end word comes anywhere after it (RoutineRouter.kt:629), so the first three make no
    // card. "for a week" in a title guards the fix: only an end said right after the repeat is the repeat's. An EN bare hour may
    // read as 08:00 or 20:00 here; that reading isn't this test's subject. « 8 h » is 08:00 as said.
    @Test fun aTitlesEndWordStaysInTheTitle() {
        val said = listOf("remind me every day at 8 to go through the mail" to "Go through the mail 2026-11-1[56]T(08|20):00, repeat FREQ=DAILY, EN",
            "remind me every day at 9 to read until the end of the chapter" to "Read until the end of the chapter 2026-11-1[56]T(09|21):00, repeat FREQ=DAILY, EN",
            "rappelle-moi tous les jours à 8 h de lire jusqu'au bout" to "Lire jusqu.au bout 2026-11-16T08:00, repeat FREQ=DAILY, FR",
            "remind me every day at 8 to plan meals for a week" to "Plan meals for a week 2026-11-1[56]T(08|20):00, repeat FREQ=DAILY, EN")
        val ok = "a daily card, its title whole"
        assertEquals(said.map { (s, _) -> "$s → $ok" },
            said.map { (s, want) -> probeCard(s, sunday(14)).let { "$s → ${if (it != null && Regex(want).matches(it)) ok else it}" } })
    }

    // polish-rem-1-e (guard for B17's fix): an end said right after the repeat and its time stays the repeat's, also with an end
    // word in the title: a repeating card that ends, or the model's (no card); never a one-off card. The first three pass on
    // d670307c1 (round d's rule); the last ("for a week" right after the repeat) is unverified there: a one-off or unreadable
    // card from it is an end not heard.
    @Test fun anEndRightAfterTheRepeatStaysTheRepeats() {
        val said = listOf("remind me every day at 8 until Friday to go through the mail" to "Go through the mail",
            "remind me to go through the mail every day at 8 until Friday" to "Go through the mail",
            "rappelle-moi tous les jours à 8 h jusqu'à vendredi de lire jusqu'au bout" to "Lire jusqu.au bout",
            "remind me every day at 8 for a week to water the plants" to "Water the plants")
        fun fine(title: String, card: String?) = card == null ||
            Regex("$title 2026-11-1[56]T\\S+( all day)?, alert \\S+, repeat FREQ=\\w+;[^,]*(UNTIL|COUNT)=[^,]+, (EN|FR)").matches(card)
        val ok = "a repeating card that ends, or the model's"
        assertEquals(said.map { (s, _) -> "$s → $ok" },
            said.map { (s, title) -> shortCard(s, sunday(14)).let { "$s → ${if (fine(title, it)) ok else it}" } })
    }

    // polish-rem-1-e (check-polish-rem-1-d H1 and S5, made by round d): « aujourd'hui à 5 h » once 05:00 has gone today is 17:00
    // (the main session's call, 27 Nov); still ahead (04:00) it stays 05:00; « demain à 5 h » stays 05:00 (163.13); EN "today at
    // 5" keeps its reading, 17:00. Typed and as the model's call (alert=true). Fails on d670307c1 at 14:00, typed and called:
    // asSaid writes 05:00 on an explicit today without asking whether it has gone (Repeat.kt:451): "That time has passed."
    @Test fun aFrenchHourGoneTodayIsTheAfternoon() {
        fun called(w: String, at: ZonedDateTime, lang: Lang) =
            when (val read = RepeatWords.eventTimes(Action.AddEvent("Appeler Bob", w, alert = true), at, RobotSettings().eventMinutes, lang)) {
                is Read.Ok -> "${read.value.span.start.toLocalDateTime()}"
                else -> "$read"
            }
        val typed = listOf(Triple(sunday(14), "rappelle-moi aujourd'hui à 5 h d'appeler Bob", "Appeler Bob 2026-11-15T17:00, repeat null, FR"),
            Triple(sunday(4), "rappelle-moi aujourd'hui à 5 h d'appeler Bob", "Appeler Bob 2026-11-15T05:00, repeat null, FR"),
            Triple(sunday(14), "rappelle-moi demain à 5 h d'appeler Bob", "Appeler Bob 2026-11-16T05:00, repeat null, FR"),
            Triple(sunday(14), "remind me today at 5 to call Bob", "Call Bob 2026-11-15T17:00, repeat null, EN"))
        assertEquals(typed.map { (at, s, c) -> "${at.toLocalDateTime()} $s → $c" }, typed.map { (at, s, _) -> "${at.toLocalDateTime()} $s → ${probeCard(s, at)}" })
        val calls = listOf(Triple(sunday(14), "aujourd'hui à 5 h", Lang.FR), Triple(sunday(4), "aujourd'hui à 5 h", Lang.FR),
            Triple(sunday(14), "demain à 5 h", Lang.FR), Triple(sunday(14), "today at 5", Lang.EN))
        val want = listOf("2026-11-15T17:00", "2026-11-15T05:00", "2026-11-16T05:00", "2026-11-15T17:00")
        assertEquals(calls.zip(want).map { (c, w) -> "${c.first.toLocalDateTime()} ${c.third} ${c.second} → $w" },
            calls.map { (at, w, lang) -> "${at.toLocalDateTime()} $lang $w → ${called(w, at, lang)}" })
    }
}
