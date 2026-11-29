// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.link

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars as Cal
import android.provider.CalendarContract.Instances
import app.heyrobot.sys.LinkSettingsStore
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * polish-r2r-4 P-4.2 (polish-r2r-findings.md): Alex asks "is Sam free Friday" (« est-ce que Sam est libre vendredi »), and
 * what Sam's phone sends is LinkCalendar.busy (CalendarHandlers.kt:84-90). Sam's phone shows Sam's own calendar (access 700),
 * Mom's shared read-only (200), the kids' hockey share Sam may change (600) and Jo's free/busy-only share (100), each with one
 * event on Friday. With none chosen only Sam's own event counts; a choice wins; every box ticked counts them all. The fake
 * provider is SQLite, so any selection on the standard columns works (by calendar id, by CALENDAR_ACCESS_LEVEL on Calendars or
 * on Instances). The first test fails on the base: every visible calendar counts (LinkCalendar.kt:52), four spans, not one.
 * The other two pass there and keep the explicit choice as it is.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LinkCalendarOwnedTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(60)

    class FakeCalendarProvider : ContentProvider() {
        lateinit var db: SQLiteDatabase
        override fun onCreate(): Boolean {
            db = SQLiteDatabase.create(null)
            val cal = "${Cal.CALENDAR_DISPLAY_NAME} TEXT, ${Cal.ACCOUNT_NAME} TEXT, ${Cal.ACCOUNT_TYPE} TEXT, ${Cal.OWNER_ACCOUNT} TEXT, " +
                "${Cal.IS_PRIMARY} INTEGER, ${Cal.CALENDAR_ACCESS_LEVEL} INTEGER, ${Cal.VISIBLE} INTEGER, ${Cal.SYNC_EVENTS} INTEGER"
            db.execSQL("CREATE TABLE cals (${Cal._ID} INTEGER PRIMARY KEY, $cal)")
            db.execSQL("CREATE TABLE inst (${Instances._ID} INTEGER PRIMARY KEY, ${Instances.EVENT_ID} INTEGER, ${Instances.CALENDAR_ID} INTEGER, " +
                "${Instances.TITLE} TEXT, ${Instances.BEGIN} INTEGER, \"${Instances.END}\" INTEGER, ${Instances.ALL_DAY} INTEGER, " +
                "${Instances.AVAILABILITY} INTEGER, ${Instances.SELF_ATTENDEE_STATUS} INTEGER, ${Instances.STATUS} INTEGER, $cal)")
            return true
        }
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
            val seg = uri.pathSegments
            val (table, extra, extraArgs) = when {
                seg.size == 1 && seg[0] == "calendars" -> Triple("cals", null, emptyList())
                seg.size >= 4 && seg[0] == "instances" && seg[1] == "when" ->
                    Triple("inst", "${Instances.BEGIN} < CAST(? AS INTEGER) AND \"${Instances.END}\" > CAST(? AS INTEGER)", listOf(seg[3], seg[2]))
                else -> return null
            }
            val where = listOfNotNull(selection?.let { "($it)" }, extra).joinToString(" AND ").ifEmpty { null }
            val args = (selectionArgs.orEmpty().toList() + extraArgs).toTypedArray().takeIf { it.isNotEmpty() }
            return db.query(table, projection?.map { it }?.toTypedArray(), where, args, null, null, sortOrder)
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    private val app = RuntimeEnvironment.getApplication()
    private lateinit var provider: FakeCalendarProvider

    /** Friday 25 Sep 2026 at [h]:00 UTC, in Unix seconds. */
    private fun fri(h: Int) = ZonedDateTime.of(2026, 9, 25, h, 0, 0, 0, ZoneOffset.UTC).toEpochSecond()

    private fun calendar(id: Long, name: String, owner: String, access: Int, primary: Int, hour: Int) {
        val c = ContentValues().apply {
            put(Cal.CALENDAR_DISPLAY_NAME, name); put(Cal.ACCOUNT_NAME, "sam@example.com"); put(Cal.ACCOUNT_TYPE, "com.google")
            put(Cal.OWNER_ACCOUNT, owner); put(Cal.IS_PRIMARY, primary); put(Cal.CALENDAR_ACCESS_LEVEL, access); put(Cal.VISIBLE, 1); put(Cal.SYNC_EVENTS, 1)
        }
        provider.db.insert("cals", null, ContentValues(c).apply { put(Cal._ID, id) })
        provider.db.insert("inst", null, ContentValues(c).apply {
            put(Instances._ID, id * 10); put(Instances.EVENT_ID, id * 10); put(Instances.CALENDAR_ID, id); put(Instances.TITLE, "$name's event")
            put(Instances.BEGIN, fri(hour) * 1000); put(Instances.END, fri(hour + 1) * 1000); put(Instances.ALL_DAY, 0)
            put(Instances.AVAILABILITY, CalendarContract.Events.AVAILABILITY_BUSY)
        })
    }

    @Before fun setUp() {
        LinkSettingsStore.forget()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        provider = Robolectric.buildContentProvider(FakeCalendarProvider::class.java)
            .create(ProviderInfo().apply { authority = CalendarContract.AUTHORITY }).get()
        calendar(1, "Sam", "sam@example.com", Cal.CAL_ACCESS_OWNER, 1, 10)
        calendar(2, "Mom", "mom@example.com", Cal.CAL_ACCESS_READ, 0, 13)
        calendar(3, "Kids' hockey", "coach@example.com", Cal.CAL_ACCESS_EDITOR, 0, 15)
        calendar(4, "Jo", "jo@example.com", Cal.CAL_ACCESS_FREEBUSY, 0, 17)
    }

    @After fun tearDown() { LinkSettingsStore.forget() }

    private fun choose(ids: Set<Long>?) = assertEquals(true, LinkSettingsStore.update(app) { it.copy(busyCalendars = ids) })

    private fun friday() = LinkCalendar(app).busy(fri(0), fri(0) + 86_400)!!.map { it.start to it.end }.sortedBy { it.first }

    @Test fun withNoneChosenOnlyYourOwnCalendarsBusyTimesGo() {
        choose(null)
        assertEquals("only Sam's own 10:00 event, not Mom's, the hockey share's or Jo's", listOf(fri(10) to fri(11)), friday())
    }

    @Test fun aCalendarYouChooseCountsEvenAShare() {
        choose(setOf(2L))
        assertEquals(listOf(fri(13) to fri(14)), friday())
    }

    @Test fun everyBoxTickedCountsThemAll() {
        choose(setOf(1L, 2L, 3L, 4L))
        assertEquals(listOf(10, 13, 15, 17).map { fri(it) to fri(it + 1) }, friday())
    }
}
