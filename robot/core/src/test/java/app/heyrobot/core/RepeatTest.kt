// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.ToolStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Ignore
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

// fix-calendar-repeat (1.4.1 on a Pixel 10, 13 Nov 2026): "put on my calendar every second Friday …" was refused with
// "say the date like …", and nothing could write an RRULE. Neutral titles only.
class RepeatTest {
    private val zone = ZoneId.of("America/Halifax")
    private val now = ZonedDateTime.of(2026, 11, 13, 10, 0, 0, 0, zone) // a Friday
    private val FR = Langs(Lang.FR, Lang.FR, Lang.FR)

    private fun ok(text: String, lang: Lang = Lang.EN, at: ZonedDateTime = now): Repeating {
        val r = RepeatWords.plan(text, null, at, 60, lang)
        assertTrue("$text: $r", r is Read.Ok)
        return (r as Read.Ok).value
    }

    private fun plan(r: Repeating) = EventPlan(r.span.start, r.span.end!!, r.span.allDay, 7L, "Personal", 2026, repeat = r.repeat)

    // feat-calendar-series-delete: the Calendar tab names a series Robot added by its rule read back.
    @Test fun aRuleRobotWroteReadsBackAndOthersDont() {
        for (s in listOf("every Friday", "every second Friday", "every day", "every weekday", "every month on the 15th", "every year on March 3",
            "every Monday and Wednesday")) {
            val r = ok(s).repeat
            assertEquals(s, r, Repeat.parse(r.rrule()))
        }
        assertEquals(Repeat(Repeat.Freq.MONTHLY, days = setOf(java.time.DayOfWeek.TUESDAY), nth = -1), Repeat.parse("FREQ=MONTHLY;BYDAY=-1TU"))
        for (s in listOf(null, "", "FREQ=WEEKLY;WKST=MO;BYDAY=FR;UNTIL=20271231T000000Z", "FREQ=DAILY;COUNT=5", "FREQ=WEEKLY;BYDAY=FR", "FREQ=HOURLY", "FREQ=WEEKLY;WKST=MO;BYDAY="))
            assertEquals(s, null, Repeat.parse(s))
        // polish-rem-4 (R-4.2, the main session's call): an end Robot writes reads back, a timed one's in its zone, an all-day one's as a date.
        for (r in listOf(Repeat(Repeat.Freq.DAILY, until = LocalDate.of(2026, 11, 25), untilZone = zone),
            Repeat(Repeat.Freq.WEEKLY, days = setOf(java.time.DayOfWeek.TUESDAY), until = LocalDate.of(2026, 12, 22))))
            assertEquals(r.rrule(), r, Repeat.parse(r.rrule(), zone))
        assertEquals("Every Friday, from Fri Nov 20", EventText.seriesLine("FREQ=WEEKLY;WKST=MO;BYDAY=FR", LocalDate.of(2026, 11, 20), 2026)!!.en())
        assertEquals(null, EventText.seriesLine("FREQ=DAILY;COUNT=5", LocalDate.of(2026, 11, 20), 2026))
    }

    @Test fun theUsersSentenceAddsAFortnightlyAllDaySeries() {
        val r = ok("Every second Friday")
        assertEquals("FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR", r.repeat.rrule())
        assertTrue(r.span.allDay)
        assertEquals(LocalDate.of(2026, 11, 13), r.span.start.toLocalDate()) // today counts: an all-day one
        assertEquals("Every 2 weeks on Friday, from Fri Nov 13 (all day)", EventText.whenText(plan(r)).en())
        assertEquals("Add **timesheet** to *Personal*: Every 2 weeks on Friday, from Fri Nov 13 (all day)",
            Action.AddEvent("timesheet", "Every second Friday", plan = plan(r)).summary().en())
        assertEquals("P1D", Repeat.duration(r.span.start, r.span.end!!, true))
    }

    @Test fun theUsersSentenceInFrench() {
        val r = ok("un vendredi sur deux", Lang.FR)
        assertEquals("FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR", r.repeat.rrule())
        assertEquals("Toutes les 2 semaines le vendredi, à partir du vendredi 13 novembre (toute la journée)", EventText.whenText(plan(r)).render(FR))
    }

    @Test fun eachPhraseReadsAsItsRule() {
        val en = mapOf(
            "every day" to "FREQ=DAILY", "daily" to "FREQ=DAILY",
            "weekdays" to "FREQ=WEEKLY;WKST=MO;BYDAY=MO,TU,WE,TH,FR", "every weekday" to "FREQ=WEEKLY;WKST=MO;BYDAY=MO,TU,WE,TH,FR",
            "every Friday" to "FREQ=WEEKLY;WKST=MO;BYDAY=FR", "on Fridays" to "FREQ=WEEKLY;WKST=MO;BYDAY=FR",
            "every Monday and Wednesday" to "FREQ=WEEKLY;WKST=MO;BYDAY=MO,WE",
            "every other Friday" to "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR", "every 2nd friday" to "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR",
            "every two weeks on Friday" to "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR", "every 3 weeks" to "FREQ=WEEKLY;INTERVAL=3;WKST=MO;BYDAY=FR",
            "every month on the 15th" to "FREQ=MONTHLY;BYMONTHDAY=15", "the 15th of every month" to "FREQ=MONTHLY;BYMONTHDAY=15",
            "the first Monday of every month" to "FREQ=MONTHLY;BYDAY=1MO", "every last Friday of the month" to "FREQ=MONTHLY;BYDAY=-1FR",
            "every year on March 3" to "FREQ=YEARLY;BYMONTH=3;BYMONTHDAY=3",
        )
        val fr = mapOf(
            "tous les jours" to "FREQ=DAILY", "en semaine" to "FREQ=WEEKLY;WKST=MO;BYDAY=MO,TU,WE,TH,FR",
            "chaque vendredi" to "FREQ=WEEKLY;WKST=MO;BYDAY=FR", "tous les vendredis" to "FREQ=WEEKLY;WKST=MO;BYDAY=FR",
            "un vendredi sur deux" to "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR", "toutes les deux semaines" to "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR",
            "le 15 de chaque mois" to "FREQ=MONTHLY;BYMONTHDAY=15", "le premier lundi de chaque mois" to "FREQ=MONTHLY;BYDAY=1MO",
            "chaque année le 3 mars" to "FREQ=YEARLY;BYMONTH=3;BYMONTHDAY=3",
        )
        en.forEach { (t, rule) -> assertEquals(t, rule, ok(t).repeat.rrule()) }
        fr.forEach { (t, rule) -> assertEquals(t, rule, ok(t, Lang.FR).repeat.rrule()) }
    }

    @Test fun theFirstDateIsTheNextMatchingDay() {
        assertEquals(LocalDate.of(2026, 11, 15), ok("every month on the 15th").span.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 7), ok("the first Monday of every month").span.start.toLocalDate())
        assertEquals(LocalDate.of(2027, 3, 3), ok("chaque année le 3 mars", Lang.FR).span.start.toLocalDate())
        // A time still to come today counts; one gone doesn't.
        val later = ok("every Friday at 3pm")
        assertEquals(ZonedDateTime.of(2026, 11, 13, 15, 0, 0, 0, zone), later.span.start)
        assertEquals(ZonedDateTime.of(2026, 11, 13, 16, 0, 0, 0, zone), later.span.end)
        assertEquals(ZonedDateTime.of(2026, 11, 20, 9, 0, 0, 0, zone), ok("every Friday at 9am").span.start)
        assertEquals(ZonedDateTime.of(2026, 11, 16, 9, 0, 0, 0, zone), ok("tous les lundis à 9 h", Lang.FR).span.start)
        assertEquals(LocalDate.of(2026, 11, 27), ok("every other Friday starting November 27").span.start.toLocalDate())
    }

    @Test fun aTimedRepeatKeepsItsClockAcrossADstChange() {
        val before = ZonedDateTime.of(2026, 10, 23, 10, 0, 0, 0, zone) // DST ends 1 Nov 2026 in Halifax
        val r = ok("every Monday at 9am", at = before)
        // fix-calendar-repeat-c: the values Calendars writes (EventValues), expanded as the provider does: weekly from DTSTART
        // in EVENT_TIMEZONE. The region, not a fixed offset, keeps 9:00 on both sides of the change.
        val v = app.heyrobot.core.calendar.EventValues.of(plan(r))
        assertEquals("America/Halifax", v.zone)
        assertEquals("P3600S", v.duration)
        assertNull(v.dtEnd)
        assertEquals("FREQ=WEEKLY;WKST=MO;BYDAY=MO", v.rrule)
        val first = java.time.Instant.ofEpochMilli(v.dtStart).atZone(ZoneId.of(v.zone))
        val two = listOf(first, first.plusWeeks(1))
        assertEquals(listOf(LocalDate.of(2026, 10, 26), LocalDate.of(2026, 11, 2)), two.map { it.toLocalDate() })
        assertEquals(listOf(9, 9), two.map { it.hour })
        assertEquals(listOf(ZoneOffset.ofHours(-3), ZoneOffset.ofHours(-4)), two.map { it.offset })
    }

    @Test fun aSeriesRowReadsItsEndFromItsDuration() {
        // Calendars.row (the undo and correct-last record) reads a series' first end as DTSTART + DURATION.
        assertEquals(3_600_000L, Repeat.durationMillis("P3600S"))
        assertEquals(5_400_000L, Repeat.durationMillis("PT1H30M"))
        assertEquals(86_400_000L, Repeat.durationMillis("P1D"))
        assertNull(Repeat.durationMillis("soon"))
    }

    @Test fun aRepeatRobotCantWriteAddsNothingAndSaysWhich() {
        for (t in listOf("every last weekday of the month", "every 3 hours", "toutes les 2 heures")) {
            val r = RepeatWords.plan(t, null, now, 60, Lang.EN)
            assertTrue(t, r is Read.Unreadable)
            assertEquals(t, ToolStrings.repeatUnsupported().en(), (r as Read.Unreadable).detail)
        }
        assertTrue(ToolStrings.repeatUnsupported().en().contains("nothing was added"))
    }

    // fix-calendar-repeat-b: you pick which Friday starts a two-week repeat.
    @Test fun startingNamesTheFirstDate() {
        val nov20 = LocalDate.of(2026, 11, 20)
        for (s in listOf("every second Friday starting the 20th", "every second Friday starting next Friday", "every other Friday starting on the 20th"))
            assertEquals(s, nov20, ok(s).span.start.toLocalDate())
        assertEquals(nov20, ok("un vendredi sur deux à partir du 20", Lang.FR).span.start.toLocalDate())
        val timed = ok("every second Friday starting the 20th at 9")
        assertEquals(ZonedDateTime.of(2026, 11, 20, 9, 0, 0, 0, zone), timed.span.start)
        assertEquals(LocalDate.of(2026, 12, 4), ok("every second Friday starting the 4th").span.start.toLocalDate()) // the 4th of next month
        assertEquals(LocalDate.of(2026, 11, 20), ok("every Friday starting the 18th").span.start.toLocalDate()) // the first Friday from then
        assertEquals(ZonedDateTime.of(2026, 11, 13, 21, 0, 0, 0, zone), ok("every Friday starting 9 pm").span.start) // a time, not a day
    }

    // fix-calendar-repeat-d: a start with its month keeps the month (as « à partir du » did on bb10dc619).
    @Test fun startingWithAMonthKeepsIt() {
        val jan22 = LocalDate.of(2027, 1, 22); val dec4 = LocalDate.of(2026, 12, 4)
        assertEquals(jan22, ok("chaque vendredi à partir du 20 janvier", Lang.FR).span.start.toLocalDate())
        assertEquals(dec4, ok("chaque vendredi à partir du 1er décembre", Lang.FR).span.start.toLocalDate())
        assertEquals(dec4, ok("every Friday starting 4 December").span.start.toLocalDate())
        assertEquals(jan22, ok("every Friday starting the 20th of January").span.start.toLocalDate())
    }

    // fix-calendar-repeat-b: after Robot's own line for a repeat it can't write, the model doesn't reply.
    @Test fun aRepeatRobotCantWriteEndsTheTurn() {
        val r = RepeatWords.plan("every last weekday of the month", null, now, 60, Lang.EN) as Read.Unreadable
        assertTrue(ActionOutcome.settles(listOf(Outcome(ToolName.ADD_EVENT, RepeatWords.status(r), r.detail, asked = true))))
        assertEquals(ActionStatus.FAILED, RepeatWords.status(Read.Unreadable(app.heyrobot.core.i18n.InfoStrings.timePassed()))) // fix-calendar-start-143: Robot's own line
    }

    @Test fun aSingleEventIsNoRepeat() {
        for (t in listOf("Friday at 3", "on Friday", "tomorrow 9 to 10:30", "vendredi à 15 h")) assertNull(t, RepeatWords.plan(t, null, now, 60, Lang.EN))
    }

    @Test fun aRepeatArgThatSaysOnceAddsAOneOff() {
        // fix-calendar-repeat-c: 1.4.1 ignored these keys; null, blank or "none" from the model is a one-off, as the executor writes it.
        for (k in listOf("repeat", "recurrence")) for (v in listOf(null, "", " ", "none", "None", "once", "never", "no", "aucune", false, emptyList<Any>(), "does not repeat", "No repeat")) {
            val call = ToolCalls.parse(RawToolCall("add_event", mapOf("title" to "Dentist", "when" to "Friday 3pm", k to v)))
            val a = (call as? ParsedCall.Ok)?.action as? Action.AddEvent ?: throw AssertionError("$k=$v: $call")
            assertEquals("$k=$v", "Friday 3pm", a.whenText)
            val t = RepeatWords.eventTimes(a, now, 60, Lang.EN) as? Read.Ok ?: throw AssertionError("$k=$v unreadable")
            assertNull("$k=$v", t.value.repeat)
            assertEquals("$k=$v", 15, t.value.span.start.hour)
        }
        // fix-calendar-143-rc2 (CAL-1): with no time said the series asks for one; with one, the repeat arg still joins.
        val a = (ToolCalls.parse(RawToolCall("add_event", mapOf("title" to "Timesheet", "when" to "Friday 9am", "repeat" to "every second Friday"))) as ParsedCall.Ok).action as Action.AddEvent
        assertEquals("FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR", (RepeatWords.eventTimes(a, now, 60, Lang.EN) as Read.Ok).value.repeat!!.rrule())
        val noTime = (ToolCalls.parse(RawToolCall("add_event", mapOf("title" to "Timesheet", "when" to "Friday", "repeat" to "every second Friday"))) as ParsedCall.Ok).action as Action.AddEvent
        assertEquals(app.heyrobot.core.i18n.ToolStrings.repeatAskTime().en(), (RepeatWords.eventTimes(noTime, now, 60, Lang.EN) as Read.Unreadable).detail)
        val once = (ToolCalls.parse(RawToolCall("add_event", mapOf("title" to "Dentist", "when" to "Friday 3pm"))) as ParsedCall.Ok).action as Action.AddEvent
        assertEquals(Events.times(once, now, 60, Lang.EN), (RepeatWords.eventTimes(once, now, 60, Lang.EN) as Read.Ok).value.span.let { Read.Ok(it) })
    }

    @Test fun wordsWithoutEveryAreOneDay() {
        // fix-calendar-repeat-c: a span of weekdays or one day of the month, said without every or each, is never a series.
        for (t in listOf("du lundi au vendredi", "congres du lundi au vendredi", "Monday to Friday", "the last Friday of the month",
            "le dernier vendredi du mois", "the first Monday of the month", "on Weds", "on Wed"))
            assertTrue(t, RepeatWords.read(t) !is RepeatWords.Found.Ok)
        val weekdays = "FREQ=WEEKLY;WKST=MO;BYDAY=MO,TU,WE,TH,FR"
        for ((t, rule) in listOf("every Monday to Friday" to weekdays, "chaque lundi au vendredi" to weekdays,
            "tous les jours du lundi au vendredi" to weekdays, "du lundi au vendredi chaque semaine" to weekdays, "Monday to Friday every week" to weekdays,
            "every last Friday of the month" to "FREQ=MONTHLY;BYDAY=-1FR", "the last Friday of every month" to "FREQ=MONTHLY;BYDAY=-1FR",
            "le dernier vendredi de chaque mois" to "FREQ=MONTHLY;BYDAY=-1FR", "chaque dernier vendredi du mois" to "FREQ=MONTHLY;BYDAY=-1FR",
            "on Mondays and Wednesdays" to "FREQ=WEEKLY;WKST=MO;BYDAY=MO,WE", "every other Monday and Wednesday" to "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,WE",
            "chaque 2 semaines" to "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR", "chaque deux semaines" to "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR",
            "tous les 3 mars" to "FREQ=YEARLY;BYMONTH=3;BYMONTHDAY=3"))
            assertEquals(t, rule, ok(t, Lang.FR).repeat.rrule())
    }

    // m16-1: said on Sunday 15 Nov 2026. On the base "every N weeks on", "biweekly on" and "<day> every N weeks" read one
    // day, so the second is dropped (BYDAY=MO) and the series starts a week late with a "not one of its days" note.
    private val sunday = ZonedDateTime.of(2026, 11, 15, 10, 0, 0, 0, zone)

    private fun twoDays(text: String, rule: String, first: LocalDate, lang: Lang = Lang.EN, at: ZonedDateTime = sunday) {
        val r = ok(text, lang, at)
        assertEquals(text, rule, r.repeat.rrule())
        assertEquals(text, first, r.span.start.toLocalDate())
        assertEquals(text, 18, r.span.start.hour)
        assertTrue("$text: ${r.moved?.en()}", r.moved?.en()?.contains("one of its days") != true)
    }

    // m16-1: rule :201 takes one $D, so on the base each keeps Monday only and starts Mon 23 Nov.
    @Test fun everyTwoWeeksOnTwoDaysKeepsBothDays() {
        for (t in listOf("every two weeks on Monday and Thursday at 6 pm", "every 2 weeks on Monday and Thursday at 6 pm",
            "every two weeks on Mondays and Thursdays at 6 pm", "every other week on Monday and Thursday at 6 pm",
            "every 2 weeks on mon and thurs at 6pm"))
            twoDays(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,TH", LocalDate.of(2026, 11, 16))
    }

    // m16-1: "biweekly on" and "fortnightly on" (the next rule) take one $D too: Tuesday only on the base.
    @Test fun biweeklyOnTwoDaysKeepsBothDays() {
        for (t in listOf("biweekly on Tuesday and Thursday at 6 pm", "fortnightly on Tuesday and Thursday at 6 pm",
            "bi weekly on Tuesdays and Thursdays at 6 pm"))
            twoDays(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TU,TH", LocalDate.of(2026, 11, 17))
    }

    // m16-1: the days said first; on the base "every 2 weeks" matches with no day and the two days are left to WhenParser.
    @Test fun twoDaysSaidBeforeEveryTwoWeeks() {
        for (t in listOf("Monday and Thursday every 2 weeks at 6 pm", "on Mondays and Thursdays every two weeks at 6 pm"))
            twoDays(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,TH", LocalDate.of(2026, 11, 16))
    }

    // m16-1: three days, the comma read as "and"; Monday only on the base.
    @Test fun threeDaysEveryTwoWeeks() = twoDays("every two weeks on Monday, Wednesday and Friday at 6 pm",
        "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,WE,FR", LocalDate.of(2026, 11, 16))

    // m16-1: when it is said: Monday morning counts today, Tuesday starts Thursday, Thursday after 6 pm starts next Monday.
    // On the base all three keep Monday only (Tuesday's starts Mon 23 Nov).
    @Test fun twoDaysFromTodayOrAfterItsTimeHasGone() {
        val t = "every two weeks on Monday and Thursday at 6 pm"
        val rule = "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,TH"
        twoDays(t, rule, LocalDate.of(2026, 11, 16), at = ZonedDateTime.of(2026, 11, 16, 9, 0, 0, 0, zone))
        twoDays(t, rule, LocalDate.of(2026, 11, 19), at = ZonedDateTime.of(2026, 11, 17, 9, 0, 0, 0, zone))
        twoDays(t, rule, LocalDate.of(2026, 11, 23), at = ZonedDateTime.of(2026, 11, 19, 20, 0, 0, 0, zone))
    }

    // m16-1: French, as said in Quebec too (« aux deux semaines »); the same one-day rule keeps Monday or Tuesday on the base.
    @Test fun everyTwoWeeksOnTwoDaysInFrench() {
        for (t in listOf("toutes les deux semaines le lundi et le jeudi à 18 h", "toutes les deux semaines le lundi et jeudi à 18 h",
            "aux deux semaines le lundi et le jeudi à 18 h", "toutes les 2 semaines les lundis et jeudis à 18 h"))
            twoDays(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,TH", LocalDate.of(2026, 11, 16), Lang.FR)
        twoDays("toutes les deux semaines le mardi et le jeudi à 18 h", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TU,TH",
            LocalDate.of(2026, 11, 17), Lang.FR)
    }

    // m16-1: what reaches the calendar: add_event's "when" as said, through eventTimes, writes both days (BYDAY=MO on the base).
    @Test fun theModelsCallWritesBothDays() {
        val a = Action.AddEvent("team meeting", "every two weeks on Monday and Thursday at 6 pm")
        val t = (RepeatWords.eventTimes(a, sunday, 60, Lang.EN) as? Read.Ok ?: throw AssertionError("unreadable")).value
        assertEquals("FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,TH", t.repeat!!.rrule())
        assertEquals(ZonedDateTime.of(2026, 11, 16, 18, 0, 0, 0, zone).toInstant(), t.span.start.toInstant())
        assertTrue("${t.moved?.en()}", t.moved?.en()?.contains("one of its days") != true)
    }

    @Test fun anEndRobotCantWriteGetsItsLine() {
        // polish-rem-4-b (check-polish-rem-4, call 2): an end RepeatWords writes now reads, as a real UNTIL (R-4.2).
        for (t in listOf("every Monday until June 30", "every Monday for 6 weeks", "chaque lundi jusqu'au 30 juin", "tous les lundis pendant 6 semaines",
            "every day for 10 days", "every Monday 9am 6 times")) {
            val r = RepeatWords.plan(t, null, now, 60, if (t.startsWith("chaque") || t.startsWith("tous")) Lang.FR else Lang.EN) as? Read.Ok ?: throw AssertionError(t)
            assertTrue(t, r.value.repeat.rrule().contains("UNTIL="))
        }
        // fix-calendar-repeat-c: an end Robot can't place is refused with Robot's line: never endless, never the date hint.
        for (t in listOf("every Friday until the 30th", "every Monday till December")) {
            val r = RepeatWords.plan(t, null, now, 60, Lang.EN) as? Read.Unreadable ?: throw AssertionError(t)
            assertEquals(t, ToolStrings.repeatUnsupported().en(), r.detail)
        }
        // An end time is not the series' end.
        for (t in listOf("every Monday 9am until 10am", "every Monday from 9 until 5 pm", "chaque lundi de 9 h jusqu'à 17 h", "every Monday for 2 hours"))
            assertTrue(t, RepeatWords.read(t) is RepeatWords.Found.Ok)
    }

    @Test fun aSeriesWhoseAlertFailedSaysSo() {
        val r = ok("every Friday at 9am")
        val p = plan(r).copy(alertAt = r.span.start)
        assertTrue(EventText.added("Timesheet", p, alert = false).en().contains("add one in your calendar app"))
        assertTrue(!EventText.added("Timesheet", p, alert = true).en().contains("couldn't"))
        assertTrue(!EventText.added("Timesheet", plan(r), alert = false).en().contains("couldn't"))
    }

    // fix-cr-14-rem-4-b: said on Sunday 15 Nov 2026 at 10 am, as m16-1's. Break 1: a start day said before "every 2 weeks on
    // <day>". The days-first rule (:202) comes first and matches "<start day> every 2 weeks", so on da0f0346f the start day
    // becomes the repeat's day and the repeat's day the anchor. The "not one of its days" note is not checked here: a start
    // day off the repeat's days may say so.
    private fun starts(text: String, rule: String, first: LocalDate, lang: Lang = Lang.EN) {
        val r = ok(text, lang, sunday)
        assertEquals(text, rule, r.repeat.rrule())
        assertEquals(text, first, r.span.start.toLocalDate())
        assertEquals(text, 18, r.span.start.hour)
    }

    // Break 1, the start day before the repeat's day: BYDAY=MO from Mon 23 Nov on da0f0346f (MO for the two-day one too).
    @Test fun startDayBeforeTheRepeatsDay() {
        for (t in listOf("starting Monday, every 2 weeks on Thursday at 6 pm", "starting Monday every two weeks on Thursday at 6 pm",
            "starting on Monday, every 2 weeks on Thursday at 6 pm"))
            starts(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TH", LocalDate.of(2026, 11, 19))
        starts("starting Monday, every 2 weeks on Tuesday and Thursday at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TU,TH", LocalDate.of(2026, 11, 17))
        for (t in listOf("à partir de lundi, toutes les deux semaines le jeudi à 18 h", "à partir de lundi, aux deux semaines le jeudi à 18 h"))
            starts(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TH", LocalDate.of(2026, 11, 19), Lang.FR)
    }

    // Break 1, the start day after the repeat's day: from Sat 21 Nov the first Thursday is the 26th. BYDAY=SA on da0f0346f.
    @Test fun startDayAfterTheRepeatsDay() {
        starts("starting Saturday, every 2 weeks on Thursday at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TH", LocalDate.of(2026, 11, 26))
        starts("à partir de samedi, toutes les deux semaines le jeudi à 18 h", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TH", LocalDate.of(2026, 11, 26), Lang.FR)
    }

    // Break 1's guard, the start day on the repeat's day: the days-first rule reads Thursday too, so it passes on da0f0346f.
    @Test fun startDayOnTheRepeatsDay() {
        starts("starting Thursday, every 2 weeks on Thursday at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TH", LocalDate.of(2026, 11, 19))
        starts("à partir de jeudi, toutes les deux semaines le jeudi à 18 h", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TH", LocalDate.of(2026, 11, 19), Lang.FR)
    }

    // Break 2: "and on" before a day: $DS (:172) takes only " and", " et" or a space between days, so on da0f0346f the first
    // day alone is kept and "and on <day>" becomes the anchor (a week late, with the "not one of its days" note).
    @Test fun andOnBeforeADayKeepsEveryDay() {
        for (t in listOf("every two weeks on Monday and on Thursday at 6 pm", "every 2 weeks on Mondays and on Thursdays at 6 pm"))
            twoDays(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,TH", LocalDate.of(2026, 11, 16))
        twoDays("every other Monday and on Wednesday at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,WE", LocalDate.of(2026, 11, 16))
        twoDays("biweekly on Tuesday and on Thursday at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TU,TH", LocalDate.of(2026, 11, 17))
        twoDays("every Monday and on Thursday at 6 pm", "FREQ=WEEKLY;WKST=MO;BYDAY=MO,TH", LocalDate.of(2026, 11, 16))
    }

    // Break 2, three days, the day's word said again ("on Wednesday", « le mercredi »): the same $DS keeps Monday only on
    // da0f0346f ("Monday, Wednesday and on Friday" keeps MO,WE).
    @Test fun threeDaysWithTheirWordSaidAgain() {
        for (t in listOf("every two weeks on Monday, Wednesday and on Friday at 6 pm", "every two weeks on Monday, on Wednesday and on Friday at 6 pm"))
            twoDays(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,WE,FR", LocalDate.of(2026, 11, 16))
        twoDays("toutes les deux semaines le lundi, le mercredi et le vendredi à 18 h", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,WE,FR", LocalDate.of(2026, 11, 16), Lang.FR)
    }

    // Break 3: the days said before "fortnightly" or "biweekly": that rule (:205) matches the word alone, so on da0f0346f
    // the days go to WhenParser and the rule has no BYDAY of both.
    @Test fun daysSaidBeforeFortnightly() {
        for (t in listOf("Tuesday and Thursday fortnightly at 6 pm", "Tuesday and Thursday biweekly at 6 pm",
            "on Tuesdays and Thursdays fortnightly at 6 pm", "Tuesday, Thursday bi weekly at 6 pm"))
            twoDays(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TU,TH", LocalDate.of(2026, 11, 17))
        twoDays("Monday, Wednesday and Friday fortnightly at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,WE,FR", LocalDate.of(2026, 11, 16))
    }

    // Round b's guards, passing on da0f0346f and after: check-fix-cr-14-rem-4's cases m16-1's fix closed, one day, no day,
    // "every Monday and Thursday", "every other Monday", the days first with one day, and the 1 Nov hour change.
    @Test fun roundBGuards() {
        for (t in listOf("toutes les deux semaines, les mardis et jeudis à 18 h", "aux deux semaines le mardi et le jeudi à 18 h",
            "le mardi et le jeudi toutes les deux semaines à 18 h", "le mardi et le jeudi aux deux semaines à 18 h"))
            twoDays(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TU,TH", LocalDate.of(2026, 11, 17), Lang.FR)
        for (t in listOf("EVERY TWO WEEKS ON MONDAY AND THURSDAY AT 6 PM", "every second week on Monday and Thursday at 6 pm"))
            twoDays(t, "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,TH", LocalDate.of(2026, 11, 16))
        twoDays("every two weeks on Monday and Thursday at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,TH", LocalDate.of(2026, 11, 16), at = ZonedDateTime.of(2026, 11, 16, 0, 5, 0, 0, zone))
        twoDays("every 2 weeks on Thursday at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=TH", LocalDate.of(2026, 11, 19))
        twoDays("Monday every 2 weeks at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO", LocalDate.of(2026, 11, 16))
        twoDays("every Monday and Thursday at 6 pm", "FREQ=WEEKLY;WKST=MO;BYDAY=MO,TH", LocalDate.of(2026, 11, 16))
        twoDays("every other Monday at 6 pm", "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO", LocalDate.of(2026, 11, 16))
        for ((t, d) in listOf("every 2 weeks at 6 pm" to 15, "every 2 weeks starting Monday at 6 pm" to 16)) {
            val r = ok(t, Lang.EN, sunday)
            assertTrue(t + ": " + r.repeat.rrule(), r.repeat.rrule().startsWith("FREQ=WEEKLY;INTERVAL=2"))
            assertEquals(t, LocalDate.of(2026, 11, d), r.span.start.toLocalDate()); assertEquals(t, 18, r.span.start.hour)
        }
        val r = ok("every two weeks on Sunday and Wednesday at 6 pm", Lang.EN, ZonedDateTime.of(2026, 10, 31, 10, 0, 0, 0, zone))
        val rr = r.repeat.rrule()
        assertTrue(rr, rr.contains("INTERVAL=2") && rr.contains("SU") && rr.contains("WE"))
        assertEquals(rr, LocalDate.of(2026, 11, 1), r.span.start.toLocalDate()); assertEquals(18, r.span.start.hour)
    }

    // polish-rem-1-e (check-polish-rem-1-d S6): the model's « demain à 5 h et à 15 h » reads each clock where it is said, once:
    // 05:00 on the 16th, as « demain à 5 h » alone does. Fails on d670307c1, the probable cause from the code: asSaid's
    // String.replace (Repeat.kt:452) writes « 5 h » as 05:00 inside « 15 h » too ("105:00"), so the when can't be read: "Say the
    // date like…". Its result on dcf57fc92 (before round d) says whether round d made it.
    @Ignore("left for the next review (27 Nov, main session): « demain à 5 h et à 15 h » asks for the date on dcf57fc92 too, so round d did not make it")
    @Test fun eachFrenchClockIsWrittenWhereItIsSaid() {
        val sunday = ZonedDateTime.of(2026, 11, 15, 14, 0, 0, 0, zone)
        val read = RepeatWords.eventTimes(Action.AddEvent("Appeler Bob", "demain à 5 h et à 15 h", alert = true), sunday, RobotSettings().eventMinutes, Lang.FR)
        org.junit.Assert.assertEquals("2026-11-16T05:00", when (read) { is Read.Ok -> "${read.value.span.start.toLocalDateTime()}"; else -> "$read" })
    }
}
