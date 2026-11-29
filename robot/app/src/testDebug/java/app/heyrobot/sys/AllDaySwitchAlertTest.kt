// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.Manifest
import android.app.Application
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.calendar.PrivateRefusal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * polish-rem-6 R-6.2 (audit #16 R3): turning All day on or off in the Calendar tab's form (Calendars.update, as its
 * Save calls it) keeps the moment a Robot reminder rings. Reminders.MINUTES means minutes before the start, so the same
 * number is another moment once ALL_DAY flips. The checker's math: timed to all day, m <= 0 is -540 (9:00 that day) and
 * m >= 1440 is N*1440 - 540 (9:00, N days before); all day to timed, m <= 0 is 0 and m > 0 is ceil(m/1440)*1440;
 * duplicates go. Each test fails on the base: update never touches the Reminders rows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AllDaySwitchAlertTest {
    private val ctx = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("America/Halifax")
    private lateinit var p: FakeCalendarProvider

    private fun ms(day: Int, h: Int) = ZonedDateTime.of(2026, 11, day, h, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun utc(day: Int) = ZonedDateTime.of(2026, 11, day, 0, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

    @Before fun setUp() {
        shadowOf(ctx).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        p = Robolectric.buildContentProvider(FakeCalendarProvider::class.java).create(CalendarContract.AUTHORITY).get()
    }

    /** An event Robot added, as Calendars.insert left it, with its alerts ([minutes]). */
    private fun added(id: Long, title: String, begin: Long, end: Long, allDay: Boolean, vararg minutes: Int, rule: String? = null) {
        p.events[id] = mutableMapOf(Events._ID to id, Events.CALENDAR_ID to 7L, Events.TITLE to title, Events.EVENT_LOCATION to "",
            Events.DTSTART to begin, Events.ALL_DAY to if (allDay) 1 else 0, Events.EVENT_TIMEZONE to if (allDay) "UTC" else zone.id,
            Events.HAS_ALARM to 1, Events.DELETED to 0)
        if (rule == null) p.events[id]!![Events.DTEND] = end else { p.events[id]!![Events.RRULE] = rule; p.events[id]!![Events.DURATION] = "PT1H" }
        minutes.forEachIndexed { i, m -> p.reminders[id * 10 + i] = mutableMapOf(Reminders._ID to id * 10 + i, Reminders.EVENT_ID to id,
            Reminders.MINUTES to m, Reminders.METHOD to Reminders.METHOD_ALERT) }
        PrivateEventsFiles.recordAdded(ctx, id)
    }

    private fun alerts(id: Long) = p.reminders.values.filter { it[Reminders.EVENT_ID]?.toString() == "$id" }
        .map { (it[Reminders.MINUTES] as Number).toInt() }.sorted()

    private fun saved(r: PrivateRefusal?) = assertNull("Save was refused (selections the fake couldn't read: ${p.unread})", r)

    // EN, the audit's words: "Remind me to renew my passport on the 20th" (all day, its alert at 9:00, -540); in the form,
    // All day off, 14:00 to 15:00, Save. Fails on the base: still -540, 9 hours after 14:00, at 23:00 after the event.
    @Test fun aDatedReminderMovedToTwoRingsAtTwo() {
        added(3, "Renew my passport", utc(20), utc(21), true, -540)
        saved(Calendars.update(ctx, 3, "Renew my passport", "", ms(20, 14), ms(20, 15), false, zone))
        assertEquals("selections the fake couldn't read: ${p.unread}", listOf(0), alerts(3))
    }

    // FR: « Rappelle-moi d'appeler la banque vendredi à 15 h » (timed, at its start, 0); All day on, Save. Then a follow-up:
    // the form opened again for the place only keeps it (converted once, from the stored ALL_DAY). Fails on the base: 0,
    // midnight Friday, not 9:00.
    @Test fun aTimedReminderMadeAllDayRingsAtNineNotMidnight() {
        added(4, "Appeler la banque", ms(20, 15), ms(20, 16), false, 0)
        saved(Calendars.update(ctx, 4, "Appeler la banque", "", utc(20), utc(21), true, zone))
        assertEquals("selections the fake couldn't read: ${p.unread}", listOf(-540), alerts(4))
        saved(Calendars.update(ctx, 4, "Appeler la banque", "Caisse populaire", utc(20), utc(21), true, zone))
        assertEquals(listOf(-540), alerts(4))
    }

    // A day-before alert you added in the calendar app stays the day before: timed 1440 (15:00 Thursday) to all day gives
    // 900 (9:00 Thursday); all day 900 (9:00 the day before) to timed 14:00 gives 1440 (14:00 the day before). Fails on the
    // base: 1440 rings at midnight Thursday; 900 before 14:00 is 23:00 Thursday, not 14:00.
    @Test fun aDayBeforeAlertStaysTheDayBefore() {
        added(5, "Pay the hydro bill", ms(20, 15), ms(20, 16), false, 1440)
        saved(Calendars.update(ctx, 5, "Pay the hydro bill", "", utc(20), utc(21), true, zone))
        assertEquals("selections the fake couldn't read: ${p.unread}", listOf(900), alerts(5))
        added(6, "Renew my passport", utc(20), utc(21), true, 900)
        saved(Calendars.update(ctx, 6, "Renew my passport", "", ms(20, 14), ms(20, 15), false, zone))
        assertEquals(listOf(1440), alerts(6))
    }

    // Two alerts that meet once converted ring once: 0 and 30 before 15:00, made all day, are both 9:00. Fails on the
    // base: [0, 30] stay, midnight and 23:30 the day before.
    @Test fun twoAlertsThatMeetAreOne() {
        added(7, "Call the vet", ms(20, 15), ms(20, 16), false, 0, 30)
        saved(Calendars.update(ctx, 7, "Call the vet", "", utc(20), utc(21), true, zone))
        assertEquals("selections the fake couldn't read: ${p.unread}", listOf(-540), alerts(7))
    }

    // One day of a series Robot added (no sync id, so the day is split off as its own event, splitOff): « Rappelle-moi
    // tous les vendredis à 15 h d'appeler la banque », Friday Nov 27 made all day. Fails on the base: the copy takes the
    // series' 0 unchanged, so it rings at midnight.
    @Test fun aChangedDayOfARepeatingReminderKeepsItsMoment() {
        added(8, "Appeler la banque", ms(20, 15), ms(20, 16), false, 0, rule = "FREQ=WEEKLY;WKST=MO;BYDAY=FR")
        val r = Calendars.update(ctx, 8, "Appeler la banque", "", utc(27), utc(28), true, zone, instance = ms(27, 15))
        val copy = p.events.values.singleOrNull { it[Events._ID] != 8L && it[Events.ALL_DAY]?.toString() == "1" }
        assertNotNull("no day split off (refusal $r; selections the fake couldn't read: ${p.unread})", copy)
        assertEquals(listOf(-540), alerts((copy!![Events._ID] as Number).toLong()))
        assertEquals(listOf(0), alerts(8))
    }
}
