// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class WhenParserTest {
    private val zone = ZoneId.of("America/Toronto")
    /** Saturday 10 October 2026, 09:05. */
    private val now = ZonedDateTime.of(2026, 10, 10, 9, 5, 0, 0, zone)
    /** Monday 12 October 2026, 10:00. */
    private val monday = ZonedDateTime.of(2026, 10, 12, 10, 0, 0, 0, zone)

    private fun at(month: Int, day: Int, h: Int = 0, m: Int = 0, year: Int = 2026) = ZonedDateTime.of(year, month, day, h, m, 0, 0, zone)

    private fun ok(text: String, n: ZonedDateTime = now): WhenSpan {
        val r = WhenParser.parse(text, n)
        assertTrue("“$text” → $r", r is Read.Ok)
        return (r as Read.Ok).value
    }

    private fun timed(text: String, start: ZonedDateTime, end: ZonedDateTime? = null, n: ZonedDateTime = now) {
        val s = ok(text, n)
        assertEquals("“$text” start", start, s.start)
        assertEquals("“$text” end", end, s.end)
        assertEquals("“$text” all day", false, s.allDay)
    }

    private fun day(text: String, month: Int, d: Int, year: Int = 2026, n: ZonedDateTime = now) {
        val s = ok(text, n)
        assertEquals("“$text”", WhenSpan(at(month, d, year = year), at(month, d, year = year).plusDays(1), true), s)
    }

    private fun unreadable(text: String, detail: String = WhenParser.SAY_DATE, n: ZonedDateTime = now) {
        assertEquals("“$text”", Read.Unreadable(detail), WhenParser.parse(text, n))
    }

    @Test fun todayTomorrowAndTheParts() {
        timed("tomorrow 3pm", at(10, 11, 15))
        timed("tomorrow at 3:30 pm", at(10, 11, 15, 30))
        timed("today at 5", at(10, 10, 17))
        timed("this afternoon at 3", at(10, 10, 15))
        timed("this morning at 11", at(10, 10, 11))
        timed("tonight at 8", at(10, 10, 20))
        timed("tonight", at(10, 10, 20))
        timed("this evening", at(10, 10, 18))
        timed("tomorrow morning", at(10, 11, 9))
        timed("day after tomorrow at 10am", at(10, 12, 10))
        day("today", 10, 10)
        day("tomorrow", 10, 11)
    }

    @Test fun weekdaysAreTheNextOneAndNextMeansTheFollowingWeek() {
        timed("Tuesday at 3", at(10, 13, 15))
        timed("Friday 9 to 10:30", at(10, 16, 9), at(10, 16, 10, 30))
        timed("Monday morning", at(10, 12, 9))
        day("Friday", 10, 16)
        // Today is Saturday: the next Saturday is a week away.
        day("Saturday", 10, 17)
        // On a Saturday "next Friday" (the Friday of the following week) is the coming Friday ...
        day("next Friday", 10, 16)
        // ... on a Monday it is the one after.
        day("Friday", 10, 16, n = monday)
        day("next Friday", 10, 23, n = monday)
        day("Friday next week", 10, 23, n = monday)
        day("this Monday", 10, 12, n = monday)
        day("on Wednesday", 10, 14, n = monday)
    }

    @Test fun inSoManyMinutesHoursOrDays() {
        timed("in 20 minutes", at(10, 10, 9, 25))
        timed("in 2 hours", at(10, 10, 11, 5))
        timed("in an hour", at(10, 10, 10, 5))
        timed("in half an hour", at(10, 10, 9, 35))
        timed("in 90 mins", at(10, 10, 10, 35))
        day("in 3 days", 10, 13)
        day("in 2 weeks", 10, 24)
    }

    @Test fun monthNamesWithADayAndAnOptionalYear() {
        day("October 14", 10, 14)
        day("14 Oct", 10, 14)
        day("Oct. 14th", 10, 14)
        day("the 14th of October", 10, 14)
        day("October 14, 2027", 10, 14, 2027)
        timed("October 14 at 9", at(10, 14, 9))
        timed("Oct 14 2pm", at(10, 14, 14))
        // Already past this year: next year's, for a month and a day only.
        day("March 3", 3, 3, 2027)
        day("March 3 2026", 3, 3, 2026)
        // Today is not past.
        day("October 10", 10, 10)
        day("the 14th", 10, 14)
        day("the 5th", 11, 5)
        unreadable("February 30")
    }

    @Test fun isoDatesAndTimes() {
        day("2026-10-14", 10, 14)
        timed("2026-10-14T15:00", at(10, 14, 15))
        timed("2026-10-14 15:30", at(10, 14, 15, 30))
        // With an offset: the same instant in the phone's zone (EDT is UTC-4).
        timed("2026-10-14T19:00Z", at(10, 14, 15))
        // Without seconds a "-hh:mm" is the end of a range (docs: RFC 3339 puts an offset after the seconds).
        timed("2026-10-14T15:00-04:00", at(10, 14, 15), at(10, 15, 4))
        timed("2026-10-14T15:00:00-04:00", at(10, 14, 15))
        timed("2026-10-14T21:00+02:00", at(10, 14, 15))
        // An ISO date in the past stays (the year was said).
        day("2026-01-02", 1, 2)
        unreadable("2026-13-01")
    }

    @Test fun clockTimesInEveryForm() {
        timed("3pm", at(10, 10, 15))
        timed("3 p.m.", at(10, 10, 15))
        timed("3:30 pm", at(10, 10, 15, 30))
        timed("15:00", at(10, 10, 15))
        timed("15h", at(10, 10, 15))
        timed("15h30", at(10, 10, 15, 30))
        timed("3 o'clock", at(10, 10, 15))
        timed("noon", at(10, 10, 12))
        timed("half past 3", at(10, 10, 15, 30))
        timed("at three thirty", at(10, 10, 15, 30))
        // A time with no date is the next time it comes: 8:00 and 9:00 have passed today, midnight is tonight's.
        timed("8am", at(10, 11, 8))
        timed("9", at(10, 11, 9))
        timed("quarter to 9", at(10, 11, 8, 45))
        timed("midnight", at(10, 11, 0))
        timed("tomorrow at noon", at(10, 11, 12))
        timed("09:30", at(10, 10, 9, 30))
    }

    @Test fun rangesAndLengths() {
        // 9:00 has passed (it is 9:05): the next 9 to 10:30 is tomorrow's.
        timed("9 to 10:30", at(10, 11, 9), at(10, 11, 10, 30))
        timed("10 to 11:30", at(10, 10, 10), at(10, 10, 11, 30))
        timed("from 2 to 4pm", at(10, 10, 14), at(10, 10, 16))
        timed("2-4pm", at(10, 10, 14), at(10, 10, 16))
        timed("Friday 9-10:30", at(10, 16, 9), at(10, 16, 10, 30))
        timed("between 2 and 3", at(10, 10, 14), at(10, 10, 15))
        timed("10 to 2", at(10, 10, 10), at(10, 10, 14))
        timed("11 to 1pm", at(10, 10, 11), at(10, 10, 13))
        timed("tomorrow 11pm to 1am", at(10, 11, 23), at(10, 12, 1))
        timed("15:00-16:30", at(10, 10, 15), at(10, 10, 16, 30))
        timed("3pm for 2 hours", at(10, 10, 15), at(10, 10, 17))
        timed("tomorrow 3pm for 30 minutes", at(10, 11, 15), at(10, 11, 15, 30))
        timed("Tuesday at 2 for an hour and a half", at(10, 13, 14), at(10, 13, 15, 30))
    }

    @Test fun allDay() {
        day("all day tomorrow", 10, 11)
        day("tomorrow all day", 10, 11)
        day("all day", 10, 10)
        day("Friday all-day", 10, 16)
    }

    @Test fun numericDatesAreNeverGuessed() {
        unreadable("10/11", WhenParser.SAY_MONTH)
        unreadable("10/11 at 3pm", WhenParser.SAY_MONTH)
        unreadable("10/11/2026", WhenParser.SAY_MONTH)
        unreadable("10.11.", WhenParser.SAY_MONTH)
        assertTrue(WhenParser.SAY_MONTH.startsWith("say the month's name"))
    }

    @Test fun whatCannotBeReadSaysHow() {
        assertEquals("Say the date like \"tomorrow 3pm\" or \"October 14 at 9\"", WhenParser.SAY_DATE)
        unreadable("")
        unreadable("whenever")
        unreadable("soon")
        unreadable("next week")
        // Two different days: not a guess.
        unreadable("tomorrow Friday")
        unreadable("in 2 hours on Friday")
        unreadable("at 25:00")
    }

    @Test fun shortFormsAndTheLexiconSeam() {
        timed("tmrw 3pm", at(10, 11, 15))
        timed("Tues at 3", at(10, 13, 15))
        day("Sept 14", 9, 14, 2027)
        // Another language maps its words onto the parser's own (French comes in phase 4).
        val fr = Lexicon(mapOf("demain" to "tomorrow", "vendredi" to "friday"))
        assertEquals(at(10, 11, 15), (WhenParser.parse("demain 15h", now, fr) as Read.Ok).value.start)
        assertEquals(at(10, 16), (WhenParser.parse("vendredi", now, fr) as Read.Ok).value.start)
        unreadable("demain")
    }

    @Test fun daylightSavingTimeIsTheZones() {
        // Clocks go back on Sunday 1 November 2026 in Toronto: 15:00 that day is EST.
        val s = ok("tomorrow 3pm", ZonedDateTime.of(2026, 10, 31, 10, 0, 0, 0, zone))
        assertEquals("-05:00", s.start.offset.id)
        assertEquals(15, s.start.hour)
        assertNull(s.end)
    }

    // ------------------------------------------------------------------ 0.2.0 review A (B1, M1, M2, M3, minor 10)

    @Test fun relativeFormsAreReadOrRefusedNeverGuessed() {
        // B1: these read a stray number as a clock time in 0.2.0.
        day("two weeks from now", 10, 24)
        day("3 days from now", 10, 13)
        day("in 1 month", 11, 10)
        day("in 6 months", 4, 10, 2027)
        timed("1 hour from now", at(10, 10, 10, 5))
        timed("an hour from now", at(10, 10, 10, 5))
        timed("20 minutes from now", at(10, 10, 9, 25))
        timed("half an hour from now", at(10, 10, 9, 35))
        timed("in one and a half hours", at(10, 10, 10, 35))
        timed("in 2 and a half hours", at(10, 10, 11, 35))
        timed("in an hour and a half", at(10, 10, 10, 35))
        day("a week from Friday", 10, 23)
        day("two weeks from today", 10, 24)
        day("a week from tomorrow", 10, 18)
        day("Friday after next", 10, 23)
        timed("Friday after next at 3", at(10, 23, 15))
        day("Friday the week after next", 10, 23)
        // Allowed to stay unreadable, as long as they never give a wrong date.
        unreadable("first Monday of November")
        unreadable("the 14th of next month")
        unreadable("dentist in 2 months")
        unreadable("in 1.5 days")
        unreadable("3 days ago")
        unreadable("Tuesday or Wednesday")
        unreadable("week of the 19th")
    }

    @Test fun leftoverWordsOrNumbersMakeItUnreadable() {
        unreadable("Tuesday at 3 with Sam")
        unreadable("Tuesday 3 4")
        unreadable("at 3 and 4")
        unreadable("half 3")
        unreadable("tomorrow at 3 before lunch")
        // Filler is fine.
        timed("on Tuesday at 3", at(10, 13, 15))
        day("this coming Friday", 10, 16)
        timed("Tuesday at 3pm sharp", at(10, 13, 15))
    }

    @Test fun nightHoursAreThatNightsEarlyMorning() {
        // M1: tonight at 12 / 12 midnight became noon, tonight at 1 became 13:00, tonight at 2am was in the past.
        timed("tonight at 12", at(10, 11, 0))
        timed("at 12 midnight", at(10, 11, 0))
        timed("12 midnight", at(10, 11, 0))
        timed("tonight at midnight", at(10, 11, 0))
        timed("tomorrow at midnight", at(10, 12, 0))
        timed("tonight at 1", at(10, 11, 1))
        timed("tonight at 2am", at(10, 11, 2))
        timed("tonight at 4", at(10, 11, 4))
        timed("tonight at 5", at(10, 10, 17))
        timed("tonight at 11", at(10, 10, 23))
        timed("tomorrow night at 1", at(10, 12, 1))
        timed("Friday night at 2", at(10, 17, 2))
        timed("this evening at 12", at(10, 11, 0))
        timed("this evening at 8", at(10, 10, 20))
        timed("12 noon", at(10, 10, 12))
        // Said after midnight, "tonight" is the night under way.
        timed("tonight at 1", at(10, 11, 1), n = ZonedDateTime.of(2026, 10, 11, 0, 30, 0, 0, zone))
    }

    @Test fun aRangeCrossingMidnightEndsThatNight() {
        // M2: these ended the next afternoon.
        timed("10pm to 2", at(10, 10, 22), at(10, 11, 2))
        timed("11pm to 12", at(10, 10, 23), at(10, 11, 0))
        timed("9pm to 1", at(10, 10, 21), at(10, 11, 1))
        timed("8pm-2", at(10, 10, 20), at(10, 11, 2))
        timed("20:00 to 2", at(10, 10, 20), at(10, 11, 2))
        timed("22h to 1", at(10, 10, 22), at(10, 11, 1))
        timed("tonight at 11 to 1", at(10, 10, 23), at(10, 11, 1))
        timed("11pm to midnight", at(10, 10, 23), at(10, 11, 0))
        timed("22:00 to 03:00", at(10, 10, 22), at(10, 11, 3))
    }

    @Test fun anIsoTimeWithADashIsARangeNotAnOffset() {
        // M3: read as a UTC offset in 0.2.0.
        timed("2026-10-14 15:00-16:00", at(10, 14, 15), at(10, 14, 16))
        timed("2026-10-14T09:00-10:30", at(10, 14, 9), at(10, 14, 10, 30))
        timed("2026-10-14 9:00-10:00", at(10, 14, 9), at(10, 14, 10))
        timed("2026-10-14T15:00 to 16:30", at(10, 14, 15), at(10, 14, 16, 30))
        timed("2026-10-14T15:00 to 2026-10-14T16:30", at(10, 14, 15), at(10, 14, 16, 30))
        // With seconds (RFC 3339), a "-hh:mm" is the offset; "+hh:mm" and Z are offsets either way.
        timed("2026-10-14T15:00:00-04:00", at(10, 14, 15))
        timed("2026-10-14T19:00:00Z", at(10, 14, 15))
        timed("2026-10-14T21:00+02:00", at(10, 14, 15))
        // An offset that doesn't exist is unreadable (0.2.0 threw, which became "Something went wrong").
        unreadable("2026-10-14T15:00:00+19:00")
        unreadable("2026-10-14T15:00+15:00")
        unreadable("2026-10-14T15:00:00-13:00")
    }

    @Test fun addEventRefusesATimeThatHasPassed() {
        fun times(w: String, n: ZonedDateTime = now) = Events.times(Action.AddEvent("x", w), n, 60)
        val evening = ZonedDateTime.of(2026, 10, 10, 21, 0, 0, 0, zone)
        assertEquals(Read.Unreadable(Events.PASSED), times("Friday this week"))
        assertEquals(Read.Unreadable(Events.PASSED), times("today at 8", evening))
        assertEquals(Read.Unreadable(Events.PASSED), times("tonight", evening))
        assertEquals(Read.Unreadable(Events.PASSED), times("this evening", evening))
        assertEquals(Read.Unreadable(Events.PASSED), times("yesterday"))
        assertEquals("That time has passed.", Events.PASSED) // fix-calendar-start-143: one true sentence
        // Today all day, and later today, are fine; read_calendar may still read past days.
        assertTrue(times("today") is Read.Ok)
        assertTrue(times("tonight at 11", evening) is Read.Ok)
        assertTrue(WhenParser.range("yesterday", now) is Read.Ok)
    }

    // ------------------------------------------------------------------ read_calendar's days and weeks

    private fun range(text: String, from: ZonedDateTime, to: ZonedDateTime, n: ZonedDateTime = now) {
        assertEquals("“$text”", Read.Ok(DayRange(from, to)), WhenParser.range(text, n))
    }

    @Test fun rangesForTheCalendar() {
        range("today", at(10, 10), at(10, 11))
        range("", at(10, 10), at(10, 11))
        range("tomorrow", at(10, 11), at(10, 12))
        range("tomorrow afternoon", at(10, 11), at(10, 12))
        range("Friday", at(10, 16), at(10, 17))
        range("October 14", at(10, 14), at(10, 15))
        range("2026-10-20", at(10, 20), at(10, 21))
        // Weeks run Monday to Sunday; "this week" is what's left of it.
        range("next week", at(10, 12), at(10, 19))
        range("this week", at(10, 10), at(10, 12))
        range("this week", at(10, 12), at(10, 19), monday)
        range("next week", at(10, 19), at(10, 26), monday)
        range("the weekend", at(10, 10), at(10, 12))
        range("this weekend", at(10, 17), at(10, 19), monday)
        range("next weekend", at(10, 17), at(10, 19))
        range("the week after next", at(10, 19), at(10, 26))
        range("the weekend after next", at(10, 24), at(10, 26))
        range("week", at(10, 10), at(10, 12))
        assertEquals(7L, (WhenParser.range("next week", now) as Read.Ok).value.days)
        // The week words count only as the whole text (0.2.0 read "two weeks from now" as today).
        range("two weeks from now", at(10, 24), at(10, 25))
        assertEquals(Read.Unreadable(WhenParser.SAY_DATE), WhenParser.range("week of the 19th", now))
        assertEquals(Read.Unreadable(WhenParser.SAY_DATE), WhenParser.range("my weekend plans", now))
        assertEquals(Read.Unreadable(WhenParser.SAY_MONTH), WhenParser.range("10/11", now))
        assertEquals(Read.Unreadable(WhenParser.SAY_DATE), WhenParser.range("my birthday", now))
    }

    // m18-3: "<n> to <hour>" after "at", "by" or "around" is one time, n minutes before the hour. Fails on the base:
    // CLOCK_RANGE (When.kt:150) takes "at ten to seven" as a range from 10:00 to 19:00.
    @Test fun tenToSevenIsATime() {
        val wrong = listOf("set an alarm at ten to seven" to (6 to 50), "wake me up at 10 to 7" to (6 to 50), "at five to six" to (5 to 55),
            "around twenty to eight" to (7 to 40), "by twenty-five to nine" to (8 to 35), "meet me around ten to three" to (2 to 50))
            .filter { (w, t) -> WhenParser.find(w, now, Lang.EN).let { ms -> ms.any { it.span.end != null } || ms.none { it.clock && it.sameTime(t.first, t.second) } } }
        assertEquals(emptyList<Any>(), wrong)
        val tomorrow = ok("tomorrow at 10 to 7 pm")
        assertEquals(at(10, 11, 18, 50), tomorrow.start)
        assertEquals(null, tomorrow.end)
    }

    // Guard (passes on the base): "from X to Y" and "between" stay ranges.
    @Test fun fromTenToSevenStaysARange() {
        timed("from 10 to 7", at(10, 10, 10), at(10, 10, 19))
        timed("from ten to seven", at(10, 10, 10), at(10, 10, 19))
        timed("between 10 and 7", at(10, 10, 10), at(10, 10, 19))
    }

    // m14-1, s01-1, s02-2 (code-review-14 question 1, answered 21 Nov: reminders too): "tomorrow" said before 05:00 is the
    // coming day, so a reminder "tomorrow at 9" said at 00:30 is 9:00 that morning. The guards first (pass on the base): at
    // 05:30 and before midnight it is the next day. Then fails on the base: When.kt:303 always adds a day.
    @Test fun tomorrowSaidAfterMidnightIsTheComingDay() {
        timed("tomorrow at 9", at(10, 11, 9), n = at(10, 10, 5, 30))
        timed("tomorrow at 9", at(10, 10, 9), n = at(10, 9, 23, 50))
        val late = at(10, 10, 0, 30)
        timed("tomorrow at 9", at(10, 10, 9), n = late)
        timed("tomorrow at 9am", at(10, 10, 9), n = at(10, 10, 4, 0))
        timed("tomorrow 2pm to 3pm", at(10, 10, 14), at(10, 10, 15), n = at(10, 10, 1, 10))
        day("tomorrow", 10, 10, n = late)
        day("tmrw", 10, 10, n = late)
    }

    // ------------------------------------------------------------------ fix-cr-14-rem-1-c, written before the fix

    // Break 1: before 05:00 "tomorrow" is the coming day, so "the day after tomorrow" and "a week from tomorrow" count from
    // it. The guards first (pass on the base): at 05:30 and at 23:50 nothing changes. Then fails on the base: When.kt:255
    // (DAY_AFTER_TOMORROW) and WEEKS_FROM still add to the calendar date, a day after the new "tomorrow".
    @Test fun dayAfterTomorrowSaidAfterMidnightCountsFromTheComingDay() {
        timed("day after tomorrow at 10am", at(10, 12, 10), n = at(10, 10, 5, 30))
        timed("day after tomorrow at 10am", at(10, 11, 10), n = at(10, 9, 23, 50))
        val late = at(10, 10, 0, 30)
        timed("the day after tomorrow at 9", at(10, 11, 9), n = late)
        timed("day after tomorrow at 10am", at(10, 11, 10), n = at(10, 10, 4, 0))
        day("day after tomorrow", 10, 11, n = late)
        timed("a week from tomorrow at 9am", at(10, 17, 9), n = late)
        day("two weeks from tomorrow", 10, 24, n = late)
        // 1 Nov 2026, 01:30 comes twice (EDT, then EST): both are before 05:00.
        timed("day after tomorrow at 10am", at(11, 2, 10), n = at(11, 1, 1, 30))
        timed("day after tomorrow at 10am", at(11, 2, 10), n = at(11, 1, 1, 30).withLaterOffsetAtOverlap())
    }

    // Break 2: "tomorrow" before 05:00 is today only while the time is still to come; a time already past stays on the next
    // day. The guard first (passes on the base): 7am at 04:30 is this morning. Then fails on the base: When.kt:310 makes
    // "tomorrow" today whatever the time, so 4:15am said at 04:30 lands 15 minutes in the past.
    @Test fun tomorrowAtATimeAlreadyPastBeforeFiveIsTheNextDay() {
        val n = at(10, 10, 4, 30)
        timed("tomorrow at 7am", at(10, 10, 7), n = n)
        timed("tomorrow at 4:15am", at(10, 11, 4, 15), n = n)
        timed("tomorrow at 2am", at(10, 11, 2), n = n)
        timed("tomorrow at 4am", at(10, 11, 4), n = at(10, 10, 4, 59))
    }

    // Break 3: "make it" followed by a time leads it, as "at" does (the main session's call, 21 Nov). Fails on the base: the
    // number is bare (When.kt:383) and "it" isn't in LEADS (:552), so find() skips it; "ten to seven" needs "at" before it
    // (TO_HOUR) and reads as the range 10:00 to 19:00 (CLOCK_RANGE).
    @Test fun makeItLeadsATime() {
        val n = at(10, 10, 22, 0)
        val miss = listOf("no, make it 7" to (7 to 0), "make it seven" to (7 to 0), "no, make it 7 tomorrow instead" to (7 to 0),
            "make it 6.30 tomorrow" to (6 to 30), "no, make it ten to seven" to (6 to 50), "Make It 10 To 7" to (6 to 50))
            .filterNot { (w, t) -> WhenParser.find(w, n, Lang.EN).any { it.clock && it.span.end == null && it.sameTime(t.first, t.second) } }
            .map { (w, _) -> "$w: " + WhenParser.find(w, n, Lang.EN) }
        assertEquals("", miss.joinToString("\n"))
    }

    // Guard for break 3 (passes on the base): a count after "make it" is still no time.
    @Test fun makeItWithAUnitIsNoTime() {
        val n = at(10, 10, 22, 0)
        for (w in listOf("no, make it 7 minutes", "make it 5 people", "make it 2 hours")) {
            assertTrue(w, WhenParser.find(w, n, Lang.EN).none { it.clock })
        }
    }

    // Break 4: "five to twelve pm" is 11:55 am: at 12 the am/pm flips. The guards first (pass on the base). Then fails on the
    // base: TO_HOUR (When.kt:365) keeps the meridiem on the hour before, so "five to twelve pm" reads 23:55.
    @Test fun toTwelveFlipsTheHalfOfTheDay() {
        timed("at five to twelve", at(10, 10, 11, 55))
        timed("at ten to seven pm", at(10, 10, 18, 50))
        timed("at five to one pm", at(10, 10, 12, 55))
        timed("at five to twelve pm", at(10, 10, 11, 55))
        timed("at 10 to 12 pm", at(10, 10, 11, 50))
        timed("at five to twelve am", at(10, 10, 23, 55))
    }

    // ------------------------------------------------------------------ fix-cr-14-rem-1-d, written before the fix

    // Break 1, a regression from 70e3b72b9: before 05:00 an hour from 1 to 4 with no am or pm reads as the afternoon, and that
    // one reading decides the day as well as the time, so every hour lands on the coming day, as "at 5" does, for a reminder
    // and an event alike. Fails on the base at 02:00 and 04:30: When.kt:428-429 checks the morning hour (4:00 has gone at
    // 04:30) but keeps the afternoon reading, so "tomorrow at 4" lands on Sunday 16:00, a day late. Each miss: the words,
    // when they were said, where they landed.
    @Test fun anUnmarkedHourBeforeFiveLandsOnTheComingDay() {
        val said = listOf("tomorrow at 1" to (13 to 0), "tomorrow at 1:30" to (13 to 30), "tomorrow at 2" to (14 to 0),
            "tomorrow at 3" to (15 to 0), "tomorrow at 4" to (16 to 0), "Tomorrow At 4:15" to (16 to 15), "tomorrow at 5" to (17 to 0))
        val miss = mutableListOf<String>()
        for (n in listOf(at(10, 10, 0, 30), at(10, 10, 2, 0), at(10, 10, 4, 30))) for ((w, t) in said) {
            val want = at(10, 10, t.first, t.second)
            val reminder = (WhenParser.parse(w, n, Lang.EN) as? Read.Ok)?.value?.start
            if (reminder != want) miss += "$w (${n.toLocalTime()}): $reminder"
            val event = WhenParser.find("add a meeting $w", n, Lang.EN).firstOrNull { it.clock }?.span?.start
            if (event != want) miss += "add a meeting $w (${n.toLocalTime()}): $event"
        }
        val range = WhenParser.find("add a meeting tomorrow from 2 to 3", at(10, 10, 4, 30), Lang.EN).firstOrNull { it.clock }?.span
        if (range?.start != at(10, 10, 14) || range?.end != at(10, 10, 15)) miss += "add a meeting tomorrow from 2 to 3 (04:30): $range"
        assertEquals("", miss.joinToString("\n"))
    }

    // Guards for break 1 (pass on the base): "at 5" keeps the coming day before 05:00; with am or pm said, that half of the
    // day decides (4am already gone at 04:30 is the next morning, 4pm is this afternoon); from 05:00 "tomorrow" is the
    // calendar's.
    @Test fun anHourWithItsHalfOfTheDayKeepsItsDay() {
        for (n in listOf(at(10, 10, 0, 30), at(10, 10, 2, 0), at(10, 10, 4, 30))) timed("tomorrow at 5", at(10, 10, 17), n = n)
        timed("tomorrow at 4 am", at(10, 11, 4), n = at(10, 10, 4, 30))
        timed("tomorrow at 4 pm", at(10, 10, 16), n = at(10, 10, 4, 30))
        timed("tomorrow at 1:30 am", at(10, 11, 1, 30), n = at(10, 10, 2, 0))
        timed("tomorrow at 4", at(10, 11, 16), n = at(10, 10, 5, 30))
    }

    // Break 2, a regression from round c (When.kt:429): on 1 Nov 2026 in Halifax 01:30 comes twice, and in the second pass
    // (UTC-4) "tomorrow at 1:45 am" is 15 minutes away, this morning, at the offset in force then. The guards first (pass on
    // the base): in the first pass it is 15 minutes away too, and in the second 1:15 has gone, so it is 2 Nov. Then fails on
    // the base: the past check builds 01:45 at the first pass's offset (UTC-3), 45 minutes ago, so it lands on 2 Nov.
    @Test fun inTheHourThatComesTwiceAMorningTimeStillToComeIsToday() {
        val first = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, ZoneId.of("America/Halifax"))
        val second = first.withLaterOffsetAtOverlap()
        fun lands(w: String, n: ZonedDateTime) = (WhenParser.parse(w, n, Lang.EN) as? Read.Ok)?.value?.start
        assertEquals(first.plusMinutes(15).toInstant(), lands("tomorrow at 1:45 am", first)?.toInstant())
        assertEquals("2026-11-02T01:15", lands("tomorrow at 1:15 am", second)?.toLocalDateTime().toString())
        assertEquals(second.plusMinutes(15).toInstant(), lands("tomorrow at 1:45 am", second)?.toInstant())
    }
}
