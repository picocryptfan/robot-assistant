// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.calendar

import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.EventAlert
import app.heyrobot.core.EventKind
import app.heyrobot.core.calendar.CalendarAgenda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * fix-20-rc2-cal (rc2 CAL-5, CAL-6): the Calendar tab's form as a person uses it. Each case opens an event as the tab does
 * (EventDraft.of), taps what a person would (the All day switch is d.copy(allDay = ...), the time picker EventDraft.at) and
 * checks what the form reads and what Save sends to the calendar (EventDraft.span, Calendars.update's alert switch).
 */
class EventFormAllDayTest {
    private val halifax = ZoneId.of("America/Halifax")
    private fun ms(s: String) = ZonedDateTime.parse(s).toInstant().toEpochMilli()
    private val title = "Renew Robot test passport z4"
    /** "remind me to renew Robot test passport z4 on December 2 at 9", as Robot added it. */
    private val timed = CalendarEvent(ms("2026-12-02T09:00:00-04:00"), ms("2026-12-02T10:00:00-04:00"), false, title, null, id = 140, kind = EventKind.PHONE)
    /** The same once All day was switched on and saved: the provider's midnight to midnight UTC (rc2 row: dtstart 1796169600000). */
    private val allDay = CalendarEvent(ms("2026-12-02T00:00:00Z"), ms("2026-12-03T00:00:00Z"), true, title, null, id = 140, kind = EventKind.PHONE)

    @Test fun switchedOnThenOffInOneFormKeepsItsTimes() {
        val d = EventDraft.of(timed, halifax).copy(allDay = true).copy(allDay = false)
        assertEquals(LocalTime.of(9, 0) to LocalTime.of(10, 0), d.start to d.end)
        assertEquals(timed.begin to timed.end, d.span(halifax))
    }

    // CAL-5: fails on the base, which read "Starts: 12:00 am, Ends: 8:00 pm" (the start in UTC, the end in the phone's zone).
    @Test fun anAllDayEventSwitchedOffIsNineToTenThatDay() {
        val d = EventDraft.of(allDay, halifax).copy(allDay = false)
        assertEquals(LocalDate.of(2026, 12, 2), d.date)
        assertEquals(LocalTime.of(9, 0) to LocalTime.of(10, 0), d.start to d.end)
        assertEquals(ms("2026-12-02T09:00:00-04:00") to ms("2026-12-02T10:00:00-04:00"), d.span(halifax))
    }

    // CAL-5's row, "off at 14:00: minutes 0 and dtstart 14:00": an hour that day, its alert kept at the start. Fails on the
    // base, whose 20-hour span moved the end to 10:00 the next day.
    @Test fun switchedOffAndStartingAtTwoSavesTwoPmThatDayWithItsAlert() {
        val d = EventDraft.of(allDay, halifax).copy(allDay = false).at(true, LocalTime.of(14, 0))
        assertEquals(LocalTime.of(14, 0) to LocalTime.of(15, 0), d.start to d.end)
        assertEquals(ms("2026-12-02T14:00:00-04:00") to ms("2026-12-02T15:00:00-04:00"), d.span(halifax))
        assertEquals(listOf(EventAlert.Row(0)), EventAlert.switched(listOf(EventAlert.Row(-540)), toAllDay = false))
    }

    // CAL-6: the 1 Dec occurrence of "remind me to Robot test undo z4 every tuesday at 11" opens its form, for that day.
    @Test fun aSeriesOccurrenceOpensItsForm() {
        val occ = CalendarEvent(ms("2026-12-01T11:00:00-04:00"), ms("2026-12-01T12:00:00-04:00"), false, "Robot test undo z4", null, id = 141, kind = EventKind.PHONE)
        assertTrue(CalendarAgenda.editable(occ, setOf(141L)))
        val d = EventDraft.of(occ, halifax)
        assertEquals(141L to occ.begin, d.phoneId to d.instance)
        assertEquals(LocalDate.of(2026, 12, 1), d.date)
        assertEquals(LocalTime.of(11, 0) to LocalTime.of(12, 0), d.start to d.end)
    }
}
