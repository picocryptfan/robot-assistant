// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.calendar

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.heyrobot.core.DayRange
import app.heyrobot.core.i18n.Lang
import app.heyrobot.sys.Calendars
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.show
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-rem-6's later part R-6.3 (docs/plans/2.0-later.md §7; docs/ops/reports/polish-reminders-findings.md:596, audit #32
 * R4, medium): in the Calendar tab you can tell a reminder from an event. A row whose event alerts says when, "Alert at
 * 15:00" / « Alerte à 15 h » (with a bell), in the row's own semantics so TalkBack reads it too; the time comes from the
 * Reminders rows of the range's events (begin minus minutes), read by Calendars.events for every surface, never from
 * HAS_ALARM alone (1 on most calendar-app events, and left set when the Reminders row failed); and no row says "Reminder"
 * / « Rappel », which on Today means a brief reminder. The phone's calendar is a fake provider answering by column name;
 * the tab is CalendarScreen fed from Calendars.events through CalendarRead, as CalendarSource.read feeds it. Both rows
 * fail on the base at their first assertEquals: CalendarEvent has no alert and the rows show the time, title and label
 * only. The form's line for events Robot added is a phone row here (the list stays behind the form, so no test here can
 * tell the form's line from the row's).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class CalendarAlertLineTest {
    @get:Rule val rule = createComposeRule()

    /** The phone's calendar: instances as listed, reminders for the event ids a query names (all of them when it names none). */
    class FakeCalendar : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            val asked = selectionArgs.orEmpty().toSet() + Regex("\\d+").findAll(selection.orEmpty()).map { it.value }
            fun named(rows: List<Map<String, Any?>>, id: String) = if (selection == null && selectionArgs == null) rows else rows.filter { it[id].toString() in asked }
            val rows = when (uri.pathSegments.firstOrNull()) {
                "instances" -> instances
                "reminders" -> named(reminders, Reminders.EVENT_ID)
                "events" -> named(instances, "_id")
                else -> emptyList()
            }
            val cols = projection ?: rows.flatMap { it.keys }.distinct().toTypedArray()
            return MatrixCursor(cols).apply { rows.forEach { r -> addRow(cols.map { r[it] }) } }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    companion object {
        val instances = mutableListOf<Map<String, Any?>>()
        val reminders = mutableListOf<Map<String, Any?>>()
    }

    private val zone = ZoneId.of("America/Halifax")
    private val now = ZonedDateTime.of(2026, 11, 3, 9, 15, 0, 0, zone)
    private fun ms(h: Int, m: Int = 0) = ZonedDateTime.of(2026, 11, 3, h, m, 0, 0, zone).toInstant().toEpochMilli()

    private fun event(id: Long, title: String, h: Int) = mapOf<String, Any?>(Instances.BEGIN to ms(h), Instances.END to ms(h, 30), Instances.ALL_DAY to 0,
        Instances.TITLE to title, Instances.EVENT_LOCATION to null, Instances.EVENT_ID to id, "_id" to id, Instances.CALENDAR_DISPLAY_NAME to "Personal",
        Instances.CALENDAR_ID to 7L, Instances.ACCESS_LEVEL to 0, Instances.HAS_ALARM to 1, Instances.VISIBLE to 1, Instances.STATUS to 1,
        Instances.SELF_ATTENDEE_STATUS to 1, Instances.RRULE to null)

    private fun alert(id: Long, eventId: Long, minutes: Int) =
        mapOf<String, Any?>("_id" to id, Reminders.EVENT_ID to eventId, Reminders.MINUTES to minutes, Reminders.METHOD to Reminders.METHOD_ALERT)

    @Before fun calendar() {
        instances.clear(); reminders.clear()
        // A reminder Robot added (alert at its time), a dentist's visit with an alert 30 minutes before, and a lunch whose
        // calendar app set HAS_ALARM with no alert row.
        instances += listOf(event(12, "Call the bank", 15), event(13, "Team lunch", 12), event(14, "Dentist", 10))
        reminders += listOf(alert(1, 12, 0), alert(2, 14, 30))
        Robolectric.setupContentProvider(FakeCalendar::class.java, CalendarContract.AUTHORITY)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_CALENDAR)
    }

    private fun actions() = CalendarActions(history = {}, allow = {}, jump = {}, openInApp = { true }, deleteSeries = { null }, series = { null },
        addInApp = {}, directions = {}, save = { null }, delete = {}, startOver = {})

    private fun page(lang: Lang) {
        val day = now.toLocalDate()
        val all = Calendars.events(RuntimeEnvironment.getApplication(), DayRange(day.atStartOfDay(zone), day.plusDays(1).atStartOfDay(zone)))
        val view = CalendarRead(day, all, true, PrivateState.OK, setOf(12L)).view(now)
        rule.show { CalendarScreen(view, lang, actions()) }
    }

    /** What the rows naming [title] say, as TalkBack reads them (merged: texts and descriptions). */
    private fun row(title: String) = rule.onAllNodes(hasText(title, substring = true)).fetchSemanticsNodes().joinToString(" | ") { n ->
        (n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() })
            .joinToString(" ")
    }.replace('\u00A0', ' ').replace('\u202F', ' ')

    private fun check(lang: Lang, bank: Regex, dentist: Regex, word: Regex) {
        page(lang)
        val rows = listOf("Call the bank", "Dentist", "Team lunch").associateWith { row(it) }
        assertEquals(listOf("Call the bank: alerts", "Dentist: alerts", "Team lunch: no alert"), listOf(
            "Call the bank: " + if (bank.containsMatchIn(rows.getValue("Call the bank"))) "alerts" else rows.getValue("Call the bank"),
            "Dentist: " + if (dentist.containsMatchIn(rows.getValue("Dentist"))) "alerts" else rows.getValue("Dentist"),
            "Team lunch: " + if (word.containsMatchIn(rows.getValue("Team lunch"))) rows.getValue("Team lunch") else "no alert"))
        // Never "Reminder" / « Rappel »: on Today that's a brief reminder.
        assertEquals(emptyList<String>(), rows.values.filter { Regex("(?i)\\b(reminder|rappel)").containsMatchIn(it) })
    }

    // EN: "3:00 Call the bank · Added by Robot" says "Alert at 15:00" (or 3:00 PM); the dentist's says 9:30; the lunch says none.
    @Test fun aRowThatAlertsSaysWhen() = check(Lang.EN, Regex("Alert at (15:00|3:00 ?[AaPp]\\.? ?[Mm]\\.?)"), Regex("Alert at 0?9:30"), Regex("(?i)\\balert"))

    // FR, at twice the text size: « Alerte à 15 h », « Alerte à 9 h 30 », rien pour le dîner d'équipe.
    @Test @Config(qualifiers = "fr-rCA-w360dp-h740dp-xhdpi", fontScale = 2f)
    fun inFrenchARowThatAlertsSaysWhen() = check(Lang.FR, Regex("Alerte à 15 h"), Regex("Alerte à 0?9 h 30"), Regex("(?i)\\balerte"))

    // Finding 1 (check-polish-rem-6): "remind me Friday to call the bank" goes in all day, its alert at 9:00 written as -540
    // (EventAlert.row), the same row switched() writes when a timed reminder is made all day (0 becomes -540). Its row says
    // "Alert at 9:00"; a lunch with the provider's default alert (-1) and a visit with none say nothing. Fails on the base at
    // the assertEquals: Calendars.withAlerts skipped every negative row, so the all-day row had no line.
    private fun allDay(lang: Lang, nine: Regex, word: Regex) {
        instances.clear(); reminders.clear()
        val utc = ZonedDateTime.of(2026, 11, 3, 0, 0, 0, 0, java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        instances.add(event(15, "Call the bank", 0) + mapOf<String, Any?>(Instances.BEGIN to utc, Instances.END to utc + 86_400_000L, Instances.ALL_DAY to 1))
        instances.add(event(13, "Team lunch", 12)); instances.add(event(14, "Dentist", 10))
        reminders += listOf(alert(1, 15, -540), alert(2, 13, -1))
        page(lang)
        val rows = listOf("Call the bank", "Team lunch", "Dentist").associateWith { row(it) }
        fun none(t: String) = "$t: " + if (word.containsMatchIn(rows.getValue(t))) rows.getValue(t) else "no alert"
        assertEquals(listOf("Call the bank: alerts", "Team lunch: no alert", "Dentist: no alert"), listOf(
            "Call the bank: " + if (nine.containsMatchIn(rows.getValue("Call the bank"))) "alerts" else rows.getValue("Call the bank"),
            none("Team lunch"), none("Dentist")))
    }

    @Test fun anAllDayReminderSaysAlertAtNine() = allDay(Lang.EN, Regex("Alert at (0?9:00|9:00 ?[Aa]\\.? ?[Mm]\\.?)"), Regex("(?i)\\balert"))

    // FR, at twice the text size: « Alerte à 9 h », rien pour les autres.
    @Test @Config(qualifiers = "fr-rCA-w360dp-h740dp-xhdpi", fontScale = 2f)
    fun inFrenchAnAllDayReminderSaysAlerteANeufHeures() = allDay(Lang.FR, Regex("Alerte à 0?9 h(?! ?\\d)"), Regex("(?i)\\balerte"))
}
