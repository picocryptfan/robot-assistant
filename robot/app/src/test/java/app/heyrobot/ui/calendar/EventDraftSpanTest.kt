// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.calendar

import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.EventKind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * code-review-14b l05-1 (fix-cr-14-rem-12): an event opened in the Calendar tab, changed and saved keeps its length. Each case
 * opens an event as the tab does (EventDraft.of), changes what a person would, and checks the start and end the save sends
 * to the calendar or the private events (EventDraft.span, CalendarTab's save). Its own file: fix-cr-14-rem-4 adds
 * CalendarScreenTest.kt.
 */
class EventDraftSpanTest {
    private val halifax = ZoneId.of("America/Halifax")
    private fun ms(s: String) = ZonedDateTime.parse(s).toInstant().toEpochMilli()
    private fun phone(begin: String, end: String, allDay: Boolean, title: String = "Trip to Halifax") =
        CalendarEvent(ms(begin), ms(end), allDay, title, null, id = 41, kind = EventKind.PHONE)
    private fun mine(begin: String, end: String, allDay: Boolean, title: String = "Trip to Halifax") =
        CalendarEvent(ms(begin), ms(end), allDay, title, null, kind = EventKind.PRIVATE, key = "p-41")

    /** What the save sends for [e] opened in [zone] and [change]d: its start and end. */
    private fun saved(e: CalendarEvent, zone: ZoneId, change: (EventDraft) -> EventDraft) = change(EventDraft.of(e, zone)).span(zone)

    // l05-1: "Add Trip to Halifax on Friday, all day", stretched to Sunday in the calendar app, its place edited in Robot.
    // Fails on the base: EventDraft.of keeps the begin date only and span() ends the next day (Saturday 00:00 UTC).
    @Test fun aThreeDayTripKeepsItsSundayAfterItsPlaceIsEdited() {
        for (e in listOf(phone("2026-11-27T00:00:00Z", "2026-11-30T00:00:00Z", true), mine("2026-11-27T00:00:00Z", "2026-11-30T00:00:00Z", true))) {
            val once = saved(e, halifax) { it.copy(place = "Halifax Central Library") }
            assertEquals(e.kind.name, e.begin to e.end, once)
            // Opened again and edited again (the title): still Friday to Sunday.
            val twice = saved(e.copy(begin = once.first, end = once.second, location = "Halifax Central Library"), halifax) { it.copy(title = "Trip to Halifax, Mom's") }
            assertEquals(e.kind.name, e.begin to e.end, twice)
        }
    }

    // l05-1, east of UTC: all-day events are midnight to midnight UTC, so the end date must be read in UTC too (in Halifax,
    // 26 Dec 00:00 UTC is still the 25th). Fails on the base: Christmas at Mom's, 24 to 25 Dec, saves as the 24th alone.
    @Test fun aTwoDayAllDayEventKeepsItsEndInTokyoAndHalifax() {
        val e = phone("2026-12-24T00:00:00Z", "2026-12-26T00:00:00Z", true, "Christmas at Mom's")
        for (zone in listOf(ZoneId.of("Asia/Tokyo"), halifax)) {
            assertEquals(zone.id, e.begin to e.end, saved(e, zone) { it.copy(title = "Noël chez maman") })
        }
    }

    // l05-1, timed and over a day: a hockey tournament Friday 6 PM to Sunday 3 PM, a conference Friday 9 to Saturday 5, a
    // shift of exactly 24 hours. Fails on the base: they save as Friday 6 PM to Saturday 3 PM, Friday 9 to 5, and 0 minutes.
    @Test fun timedEventsOverADayKeepTheirEndAfterAnEdit() {
        for ((b, en) in listOf("2026-11-27T18:00:00-04:00" to "2026-11-29T15:00:00-04:00", "2026-11-27T09:00:00-04:00" to "2026-11-28T17:00:00-04:00",
            "2026-11-27T10:00:00-04:00" to "2026-11-28T10:00:00-04:00")) {
            for (e in listOf(phone(b, en, false, "Hockey tournament"), mine(b, en, false, "Hockey tournament"))) {
                assertEquals("$b ${e.kind}", e.begin to e.end, saved(e, halifax) { it.copy(place = "Moncton") })
            }
        }
    }

    // l05-1, across the clock change (Halifax falls back 1 Nov 2026 at 2:00): Saturday 8 PM to Monday 8 AM keeps both ends.
    // Fails on the base: it saves as Saturday 8 PM to Sunday 8 AM.
    @Test fun aWeekendAcrossTheClockChangeKeepsItsEnd() {
        val e = phone("2026-10-31T20:00:00-03:00", "2026-11-02T08:00:00-04:00", false, "Cottage weekend")
        assertEquals(e.begin to e.end, saved(e, halifax) { it.copy(place = "Lunenburg") })
    }

    // l05-1, its end time changed: the tournament now ends Sunday at 4 PM, not Saturday. Fails on the base (Saturday 4 PM).
    @Test fun changingTheEndTimeOfAnEventOverADayKeepsItsEndDay() {
        val e = phone("2026-11-27T18:00:00-04:00", "2026-11-29T15:00:00-04:00", false, "Hockey tournament")
        assertEquals(e.begin to ms("2026-11-29T16:00:00-04:00"), saved(e, halifax) { it.copy(end = LocalTime.of(16, 0)) })
    }

    // l05-1 guards (pass on the base; the fix must keep them): an evening over midnight under a day, and one all-day day.
    @Test fun eventsOfADayOrLessAreUnchanged() {
        val late = phone("2026-11-27T22:00:00-04:00", "2026-11-28T01:00:00-04:00", false, "Birthday party")
        assertEquals(late.begin to late.end, saved(late, halifax) { it.copy(place = "The Carleton") })
        val day = phone("2026-11-27T00:00:00Z", "2026-11-28T00:00:00Z", true, "Day off")
        assertEquals(day.begin to day.end, saved(day, halifax) { it.copy(place = "Home") })
    }

    // l05-1, its date moved in Robot's one-date form (the main session's call, 27 Nov 2026): an event over a day keeps its
    // length on the clock. The trip and the tournament a week later, the cottage weekend a week earlier (no clock change).
    @Test fun movingTheDateOfAnEventOverADayKeepsItsLength() {
        for (e in listOf(phone("2026-11-27T00:00:00Z", "2026-11-30T00:00:00Z", true), mine("2026-11-27T00:00:00Z", "2026-11-30T00:00:00Z", true)))
            assertEquals(e.kind.name, ms("2026-12-04T00:00:00Z") to ms("2026-12-07T00:00:00Z"), saved(e, halifax) { it.copy(date = LocalDate.of(2026, 12, 4)) })
        val hockey = mine("2026-11-27T18:00:00-04:00", "2026-11-29T15:00:00-04:00", false, "Hockey tournament")
        assertEquals(ms("2026-12-04T18:00:00-04:00") to ms("2026-12-06T15:00:00-04:00"), saved(hockey, halifax) { it.copy(date = LocalDate.of(2026, 12, 4)) })
        val cottage = phone("2026-10-31T20:00:00-03:00", "2026-11-02T08:00:00-04:00", false, "Cottage weekend")
        assertEquals(ms("2026-10-24T20:00:00-03:00") to ms("2026-10-26T08:00:00-03:00"), saved(cottage, halifax) { it.copy(date = LocalDate.of(2026, 10, 24)) })
    }
}
