package app.heyrobot.sys

import android.provider.CalendarContract
import app.heyrobot.core.EventPlan
import app.heyrobot.core.Read
import app.heyrobot.core.RepeatWords
import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

// fix-calendar-start-143 (1.4.2, 14 Nov 2026): the calendar app's editor showed Thu 18 Nov to Fri 19 Nov for an all-day Fri 19 Nov.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CalendarIntentTest {
    private val now = ZonedDateTime.of(2026, 11, 14, 18, 26, 0, 0, ZoneId.of("America/Halifax"))

    private fun plan(words: String, lang: Lang = Lang.EN): EventPlan {
        val r = (RepeatWords.plan(words, null, now, 60, lang) as Read.Ok).value
        return EventPlan(r.span.start, r.span.end!!, r.span.allDay, null, null, 2026, repeat = r.repeat)
    }

    private fun day(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    @Test fun anAllDayStartIsItsDayInUtcAndInThePhonesZone() {
        for ((words, lang) in listOf("every second Friday starting yesterday" to Lang.EN, "à partir du treize, puis un vendredi sur deux" to Lang.FR)) {
            val i = Calendars.insertIntent("Test report", plan(words, lang))
            val begin = i.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0)
            val end = i.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0)
            val nov13 = LocalDate.of(2026, 11, 13)
            for (zone in listOf(now.zone, ZoneOffset.UTC)) {
                assertEquals("$words $zone", nov13, day(begin, zone))
                assertEquals("$words $zone", nov13, day(end, zone)) // its last day, never midnight (an editor would take the day after)
            }
            assertTrue(i.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false))
            assertEquals("FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR", i.getStringExtra(CalendarContract.Events.RRULE))
            assertEquals("Test report", i.getStringExtra(CalendarContract.Events.TITLE))
            // The default calendar app's own editor: no app or screen named.
            assertNull(i.`package`)
            assertNull(i.component)
        }
    }

    @Test fun aTimedEventKeepsItsTimes() {
        val p = plan("every Friday at 9")
        val (b, e) = Calendars.intentTimes(p)
        assertEquals(p.start.toInstant().toEpochMilli(), b)
        assertEquals(p.end.toInstant().toEpochMilli(), e)
    }
}
