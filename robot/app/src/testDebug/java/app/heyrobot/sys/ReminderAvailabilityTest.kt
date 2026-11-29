// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.Manifest
import android.app.Application
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.EventAlert
import app.heyrobot.core.EventPlan
import app.heyrobot.core.WhenSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-rem-6 R-6.1 (audit #19 R3, #9 R1, #15 R2): a reminder Robot writes into your calendar is free, so a friend's
 * Robot or a shared work calendar never sees you busy for it and it never blocks a plan; an event you asked for stays
 * busy. Plans as ToolExecutor.addEvent makes them (the card's alert from EventAlert.at; alertPassed once it has gone),
 * written through Calendars.insert into the phone's calendar. Each test fails on the base: insert writes no
 * Events.AVAILABILITY, so the provider's default, busy (0), applies.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReminderAvailabilityTest {
    private val ctx = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("America/Halifax")
    // Said on Wed Nov 18 2026 at 17:45.
    private val now = ZonedDateTime.of(2026, 11, 18, 17, 45, 0, 0, zone)
    private lateinit var p: FakeCalendarProvider

    private fun at(day: Int, h: Int = 0, m: Int = 0) = ZonedDateTime.of(2026, 11, day, h, m, 0, 0, zone)

    /** A reminder's plan: its alert as the card makes it, or none (alertPassed) once that moment has gone. */
    private fun reminder(span: WhenSpan): EventPlan {
        val alert = EventAlert.at(span, now)
        return EventPlan(span.start, span.end!!, span.allDay, 7L, "Personal", now.year, alert, alertPassed = alert == null, reminder = true)
    }

    /** An event you asked for ("add …"): no alert. */
    private fun event(span: WhenSpan) = EventPlan(span.start, span.end!!, span.allDay, 7L, "Personal", now.year, null)

    private fun row(title: String) = p.events.values.single { it[Events.TITLE] == title }

    /** The availability the phone's calendar holds for [title] once Robot added it; null when Robot wrote none (busy). */
    private fun written(title: String, plan: EventPlan): Int? {
        assertNotNull("Robot added nothing for $title", Calendars.insert(ctx, title, plan))
        return (row(title)[Events.AVAILABILITY] as Number?)?.toInt()
    }

    @Before fun setUp() {
        shadowOf(ctx).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        p = Robolectric.buildContentProvider(FakeCalendarProvider::class.java).create(CalendarContract.AUTHORITY).get()
    }

    // EN, the audit's words: "Remind me to pay the hydro bill on the 20th" (also "Don't let me forget the hydro bill on
    // the 20th", "remnd me to pay the hydro bill on the 20th"): all day Fri Nov 20, its alert at 9:00. Fails on the base:
    // null (busy), so the whole 20th shows blocked. "Add a dentist appointment Friday at 3" stays busy after the fix.
    @Test fun anAllDayReminderLeavesTheDayFree() {
        val plan = reminder(WhenSpan(at(20), at(21), true))
        assertEquals(at(20, 9), plan.alertAt)
        assertEquals(Events.AVAILABILITY_FREE, written("Pay the hydro bill", plan))
        val dentist = written("Dentist", event(WhenSpan(at(20, 15), at(20, 16), false)))
        assertTrue("an event you asked for stays busy: $dentist", dentist == null || dentist == Events.AVAILABILITY_BUSY)
    }

    // FR, timed: « Rappelle-moi vendredi à 15 h d'appeler la banque »: Fri Nov 20 15:00 to 16:00 (eventMinutes, 60, kept
    // under question 3's default), its alert at 15:00. Fails on the base: null, busy from 15:00 to 16:00.
    @Test fun aTimedReminderIsFreeAndKeepsItsHour() {
        val plan = reminder(WhenSpan(at(20, 15), at(20, 16), false))
        assertEquals(at(20, 15), plan.alertAt)
        assertEquals(Events.AVAILABILITY_FREE, written("Appeler la banque", plan))
        val r = row("Appeler la banque")
        assertEquals(3_600_000L, (r[Events.DTEND] as Number).toLong() - (r[Events.DTSTART] as Number).toLong())
    }

    // Tomorrow, EN and FR: "Remind me tomorrow at 8 to bring the passport", « Rappelle-moi demain à 8 h d'apporter le
    // passeport »: Thu Nov 19 8:00. Fails on the base: null for both.
    @Test fun tomorrowMorningsReminderIsFreeInBothLanguages() {
        assertEquals(Events.AVAILABILITY_FREE, written("Bring the passport", reminder(WhenSpan(at(19, 8), at(19, 9), false))))
        assertEquals(Events.AVAILABILITY_FREE, written("Apporter le passeport", reminder(WhenSpan(at(19, 8), at(19, 9), false))))
    }

    // Today, too late for an alert: "Remind me to call the bank today" said at 22:30, past the last offer (21:00), adds the
    // day with no alert (alertAt null, alertPassed). It is still a reminder: keyed on the alert asked for, not alertAt (the
    // checker). Fails on the base: null.
    @Test fun aReminderWhoseAlertHasGoneIsStillFree() {
        val plan = EventPlan(at(18), at(19), true, 7L, "Personal", now.year, null, alertPassed = true, reminder = true)
        assertEquals(Events.AVAILABILITY_FREE, written("Call the bank", plan))
    }

    // Settings › Calendar on "your calendar app": the editor opens prefilled and you save it there, free too (the
    // checker's insertIntent extra). Fails on the base: the intent carries no availability (-1).
    @Test fun theEditorHandOffOpensItFree() {
        val i = Calendars.insertIntent("Pay the hydro bill", reminder(WhenSpan(at(20), at(21), true)))
        assertEquals(Events.AVAILABILITY_FREE, i.getIntExtra(Events.AVAILABILITY, -1))
    }

    // Finding 3 (check-polish-rem-6, the main session's ruling): "add the dentist Thursday at 3 and alert me 30 minutes
    // before" / « ajoute le dentiste jeudi à 15 h et alerte-moi 30 minutes avant »: an event with an alert from the model
    // alone (no reminder mark from Robot's own reminder paths) goes in busy, as any event you add; reminders stay free (the
    // rows above). Fails on the base at the first assertEquals: free() keyed on the alert alone, so it was written FREE.
    @Test fun anAppointmentWithAnAlertStaysBusy() {
        val plan = EventPlan(at(19, 15), at(19, 16), false, 7L, "Personal", now.year, at(19, 15))
        assertEquals(Events.AVAILABILITY_BUSY, written("Dentist", plan) ?: Events.AVAILABILITY_BUSY)
        assertEquals(Events.AVAILABILITY_BUSY, written("Dentiste", plan) ?: Events.AVAILABILITY_BUSY)
    }
}
