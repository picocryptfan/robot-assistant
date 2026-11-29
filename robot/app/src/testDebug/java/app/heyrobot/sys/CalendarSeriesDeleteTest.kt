// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.calendar.PrivateRefusal
import app.heyrobot.ui.calendar.CalendarSource
import app.heyrobot.ui.calendar.EventDraft
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * feat-calendar-series-delete: the Calendar tab's "Delete the series" on a series Robot added deletes its event row (the
 * provider drops every occurrence with it) and nothing else; "Delete this one" still leaves the rest; a series Robot
 * didn't add is refused. A provider that keeps its rows in a map and records each write.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CalendarSeriesDeleteTest {
    class Provider : ContentProvider() {
        val rows = linkedMapOf<Long, MutableMap<String, Any?>>()
        val writes = mutableListOf<String>()
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        private fun id(uri: Uri): Long? = uri.lastPathSegment?.toLongOrNull()
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
            val cols = projection ?: arrayOf(Events._ID)
            val hits = id(uri)?.let { listOfNotNull(rows[it]) }
                ?: rows.values.filter { selection == null || (selection.contains(Events.ORIGINAL_ID) && it[Events.ORIGINAL_ID]?.toString() == args?.firstOrNull()) }
            return MatrixCursor(cols).apply { hits.forEach { r -> addRow(cols.map { r[it] }) } }
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri? { writes += "insert"; return null }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
            val r = id(uri)?.let { rows[it] } ?: return 0
            writes += "update:${id(uri)}"
            values?.keySet()?.forEach { r[it] = values.get(it) }
            return 1
        }
        override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int {
            writes += "delete:${id(uri)}"
            return if (id(uri)?.let { rows.remove(it) } != null) 1 else 0
        }
    }

    private val ctx = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("America/Halifax")
    private fun ms(day: Int, h: Int) = ZonedDateTime.of(2026, 11, day, h, 0, 0, 0, zone).toInstant().toEpochMilli()
    private lateinit var p: Provider

    private fun series(id: Long, rule: String, title: String) = mutableMapOf<String, Any?>(Events._ID to id, Events.TITLE to title, Events.RRULE to rule,
        Events.DTSTART to ms(20, 9), Events.DURATION to "PT1H", Events.ALL_DAY to 0, Events.EVENT_TIMEZONE to zone.id, Events.CALENDAR_ID to 1L, Events.DELETED to 0)

    @Before fun setUp() {
        shadowOf(ctx).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        p = Robolectric.buildContentProvider(Provider::class.java).create(CalendarContract.AUTHORITY).get()
        p.rows[1] = series(1, "FREQ=WEEKLY;WKST=MO;BYDAY=FR", "Team meeting")
        p.rows[2] = series(2, "FREQ=DAILY", "Walk")
        p.rows[3] = mutableMapOf(Events._ID to 3L, Events.TITLE to "Dentist", Events.DTSTART to ms(23, 14), Events.DTEND to ms(23, 15), Events.ALL_DAY to 0, Events.DELETED to 0)
        p.rows[4] = series(4, "FREQ=WEEKLY;WKST=MO;BYDAY=MO", "Someone else's")
        listOf(1L, 2L, 3L).forEach { PrivateEventsFiles.recordAdded(ctx, it) }
    }

    private fun copy() = p.rows.mapValues { it.value.toMap() }
    private fun draft(id: Long, instance: Long?) = EventDraft(phoneId = id, title = p.rows[id]!![Events.TITLE] as String, date = LocalDate.of(2026, 11, 27), instance = instance)

    @Test fun theSeriesGoesWholeAndNothingElse() {
        val before = copy()
        assertNull(CalendarSource.delete(ctx, draft(1, ms(27, 9)).copy(instance = null))) // as the tab's deleteSeries sends it
        assertEquals(listOf("delete:1"), p.writes)
        assertEquals(before - 1L, copy())
        assertTrue(1L !in PrivateEventsFiles.added(ctx))
        assertEquals(setOf(2L, 3L), PrivateEventsFiles.added(ctx))
    }

    @Test fun deleteThisOneStillLeavesTheRest() {
        val before = copy()
        assertNull(CalendarSource.delete(ctx, draft(1, ms(27, 9))))
        assertEquals(listOf("update:1"), p.writes)
        val after = copy()
        assertEquals(before - 1L, after - 1L)
        assertEquals(before.getValue(1)[Events.RRULE], after.getValue(1)[Events.RRULE])
        assertNotNull(after.getValue(1)[Events.EXDATE])
        assertTrue(1L in PrivateEventsFiles.added(ctx))
    }

    @Test fun aSeriesRobotDidntAddHasNoSeriesDelete() {
        val before = copy()
        assertEquals(PrivateRefusal.NOT_FOUND, Calendars.delete(ctx, 4, null))
        assertEquals(emptyList<String>(), p.writes)
        assertEquals(before, copy())
    }

    // feat-calendar-series-delete-b: the confirm counts the days changed in the series, not the ones deleted (cancelled).
    @Test fun theFormCountsChangedDaysNotDeletedOnes() {
        p.rows[5] = mutableMapOf(Events._ID to 5L, Events.ORIGINAL_ID to 1L, Events.TITLE to "Team meeting", Events.DTSTART to ms(27, 10), Events.DELETED to 0)
        p.rows[6] = mutableMapOf(Events._ID to 6L, Events.ORIGINAL_ID to 1L, Events.STATUS to Events.STATUS_CANCELED, Events.DELETED to 0)
        assertEquals(1, Calendars.series(ctx, 1)!!.changed)
        assertEquals(0, Calendars.series(ctx, 2)!!.changed)
    }

    @Test fun theFormReadsWhichEventsRepeat() {
        assertEquals(Calendars.Series("FREQ=WEEKLY;WKST=MO;BYDAY=FR", ms(20, 9), false), Calendars.series(ctx, 1))
        assertNull(Calendars.series(ctx, 3))
        assertNull(Calendars.series(ctx, 99))
    }
}
