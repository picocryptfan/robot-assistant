// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * polish-rem-5 R-5.2 (audit #20): "What's on next week?" reads the week in day order, each day's all-day items first
 * (as the Calendar tab lists it), and the 10-event cap keeps the first ten in that order. On the base,
 * CalendarFormat.inRange (Calendar.kt:229) puts every all-day item of the range ahead of every timed one, so Friday's
 * reminder is read before Monday's dentist, and ten all-day items push Monday out of the reply. These tests fail there.
 * CalendarTest.aWeekShowsEachEventsDay (lines 101-107) pins the old order; the builder changes it.
 */
class CalendarWeekOrderTest {
    private val zone = ZoneId.of("America/Toronto")
    private fun at(month: Int, day: Int, h: Int = 0, m: Int = 0) = ZonedDateTime.of(2026, month, day, h, m, 0, 0, zone)
    private fun ms(t: ZonedDateTime) = t.toInstant().toEpochMilli()
    /** An all-day event as CalendarContract stores it (and as Robot saves a dated reminder with no time): midnight to midnight UTC. */
    private fun allDay(month: Int, day: Int, title: String, days: Long = 1) = CalendarEvent(
        LocalDate.of(2026, month, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        LocalDate.of(2026, month, day).plusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), true, title, null)
    private fun timed(start: ZonedDateTime, end: ZonedDateTime, title: String) = CalendarEvent(ms(start), ms(end), false, title, null)

    private val saturday = at(10, 10, 9, 5)
    private val monday = at(10, 12, 8)

    /**
     * What the person says, the day words read_calendar gets for it (French « cette semaine » reaches the tool as
     * "this week", StepPhrases.kt:407), when they ask, and the reply language. "This week" runs from today to Sunday
     * night, so it holds Monday only when asked on a Monday; "next week" from Saturday is the same Mon Oct 12 to 19.
     */
    private data class Ask(val said: String, val day: String, val now: ZonedDateTime, val lang: Lang)
    private val asks = listOf(
        Ask("What's on next week?", "next week", saturday, Lang.EN),
        Ask("What do I have next week?", "next week", saturday, Lang.EN),
        Ask("Qu'est-ce que j'ai la semaine prochaine ?", "next week", saturday, Lang.FR),
        Ask("What's on this week?", "this week", monday, Lang.EN),
        Ask("Qu'est-ce que j'ai cette semaine ?", "this week", monday, Lang.FR),
    )
    private fun range(a: Ask) = (WhenParser.range(a.day, a.now) as Read.Ok).value

    /** [titles] as they come in [text] (the card or the spoken line); one missing leaves the list short. */
    private fun order(text: String, titles: List<String>) = titles.filter { it in text }.sortedBy { text.indexOf(it) }

    /** The order the person meets the events in: the model's results, the card as shown and the line text-call mode says. */
    private fun assertReadInOrder(a: Ask, events: List<CalendarEvent>, expected: List<String>) {
        val r = range(a)
        val l = Langs.of(a.lang)
        assertEquals(a.said, expected, CalendarFormat.results(events, r).map { it["title"] })
        assertEquals(a.said, expected, order(CalendarFormat.linesText(events, r).render(l), expected))
        assertEquals(a.said, expected, order(CalendarFormat.linesText(events, r, spoken = true).render(l), expected))
    }

    // R-5.2: a dentist Monday at 9:00 and dated reminders (all day) Wednesday and Friday are read Mon, Wed, Fri.
    // Fails on the base: the reply reads Wed "Call the bank", Fri "Pay rent", then Mon "Dentist".
    @Test fun aWeekReadsDayByDay() {
        val events = listOf(allDay(10, 16, "Pay rent"), timed(at(10, 12, 9), at(10, 12, 10), "Dentist"), allDay(10, 14, "Call the bank"))
        for (a in asks) assertReadInOrder(a, events, listOf("Dentist", "Call the bank", "Pay rent"))
    }

    // R-5.2: eleven all-day reminders later in the week don't push Monday's 9:00 out of the ten read; the ten kept are
    // the first ten in day order. Fails on the base: the ten all-day items come first and "Dentist" isn't read at all.
    @Test fun tenAllDayItemsDontPushOutMondaysMeeting() {
        val days = listOf(13, 13, 14, 14, 15, 15, 16, 16, 17, 17, 18)
        val reminders = days.mapIndexed { i, d -> allDay(10, d, "Reminder ${'A' + i}") }
        val events = reminders + timed(at(10, 12, 9), at(10, 12, 10), "Dentist")
        val expected = listOf("Dentist") + reminders.take(9).map { it.title }
        for (a in asks) {
            val r = range(a)
            assertEquals(a.said, expected, CalendarFormat.results(events, r).map { it["title"] })
            val card = CalendarFormat.linesText(events, r).render(Langs.of(a.lang)).lines()
            assertEquals(a.said, 10, card.size)
            assertEquals(a.said + ": " + card.first(), true, "Dentist" in card.first())
            // The count still says how many there are: "Showing 10 of 12".
            assertEquals(a.said, CalendarFormat.detailText(12, r).render(Langs.of(a.lang)), CalendarFormat.detailText(CalendarFormat.inRange(events, r).size, r).render(Langs.of(a.lang)))
        }
    }

    // R-5.2, the checker's day key (the event's day clamped to the range's first day): a trip that began on Saturday and a
    // show that runs from Sunday 23:00 into Monday group under Monday, the trip with Monday's all-day items, the show after
    // them and before Monday's 9:00. Fails on the base: Wednesday's all-day item is read before the show and the dentist.
    @Test fun anOngoingEventReadsUnderTheWeeksFirstDay() {
        val events = listOf(timed(at(10, 12, 9), at(10, 12, 10), "Dentist"), allDay(10, 14, "Call the bank"), allDay(10, 12, "Holiday"),
            timed(at(10, 11, 23), at(10, 12, 1), "Late show"), allDay(10, 10, "Trip", days = 4))
        for (a in asks.filter { it.day == "next week" }) assertReadInOrder(a, events, listOf("Trip", "Holiday", "Late show", "Dentist", "Call the bank"))
    }
}
