// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.calendar

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.calendar.CalendarAgenda
import app.heyrobot.core.calendar.PrivateEvent
import app.heyrobot.core.i18n.Lang
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.assertNoTouchProblems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSettings
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The Calendar tab (home-design H3) at 360 dp, at twice the text size, in French, light and dark: nothing cut, every tap
 * target 48 dp with words TalkBack reads; a private event and one Robot added open the form, anyone else's opens in the
 * calendar app; leave-by is the next event's place and one tap to the maps app; History is behind the clock icon.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class CalendarScreenTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("America/Halifax")
    private val now = ZonedDateTime.of(2026, 11, 3, 9, 15, 0, 0, zone)
    private fun ms(h: Int, m: Int = 0, day: Int = 3) = ZonedDateTime.of(2026, 11, day, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private val dentist = CalendarEvent(ms(14, 30), ms(15, 30), false, "Dentist", "214 Main St", id = 11, calendar = "Family")
    private val added = CalendarEvent(ms(17), ms(18), false, "Pick up the car", null, id = 12, calendar = "Family")
    private val private = PrivateEvent("a".repeat(32), "Surprise party planning", ms(19), ms(20), false, null, 1)

    private fun view(readable: Boolean = true, state: PrivateState = PrivateState.OK): CalendarView {
        val events = CalendarAgenda.join(if (readable) listOf(dentist, added) else null, listOf(private))
        return CalendarView(now, now.toLocalDate(), CalendarAgenda.days(events, now.toLocalDate(), zone), readable, state, setOf(12L),
            events.filter { it.end > now.toInstant().toEpochMilli() }.minByOrNull { it.begin })
    }

    private val taps = mutableListOf<String>()
    private val friday = app.heyrobot.sys.Calendars.Series("FREQ=WEEKLY;WKST=MO;BYDAY=FR", ZonedDateTime.of(2026, 11, 20, 17, 0, 0, 0, zone).toInstant().toEpochMilli(), false)
    private fun actions(opens: Boolean = true, series: (Long) -> app.heyrobot.sys.Calendars.Series? = { null },
        seriesResult: () -> app.heyrobot.core.calendar.PrivateRefusal? = { null }) =
        CalendarActions(history = { taps += "history" }, allow = { taps += "allow" }, jump = { taps += "jump:$it" },
        openInApp = { taps += "app:${it.title}"; opens }, deleteSeries = { taps += "series:${it.title}:${it.instance}"; seriesResult() }, series = series, addInApp = { taps += "addapp" }, directions = { taps += "maps:$it" },
        save = { taps += "save:${it.title}"; null }, delete = { taps += "delete:${it.title}" }, startOver = { taps += "startOver" })

    private fun page(v: CalendarView = view(), lang: Lang = Lang.EN, dark: Boolean = false, a: CalendarActions = actions()) =
        rule.show(dark = dark) { CalendarScreen(v, lang, a) }

    private fun nothingCut() {
        val width = rule.onRoot().fetchSemanticsNode().size.width
        val cut = rule.onAllNodes(SemanticsMatcher("text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true)
            .fetchSemanticsNodes().mapNotNull { n ->
                val out = mutableListOf<TextLayoutResult>()
                n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
                val r = out.firstOrNull() ?: return@mapNotNull null
                val edge = n.boundsInRoot.left < -1f || n.positionInRoot.x + n.size.width > width + 1f
                r.layoutInput.text.text.takeIf { edge || (0 until r.lineCount).any { r.isLineEllipsized(it) } }
            }
        assertEquals(emptyList<String>(), cut)
    }

    private fun checks() {
        rule.waitForIdle()
        rule.assertNoTouchProblems()
        nothingCut()
    }

    private fun tap(text: String) {
        rule.onNode(hasText(text, substring = true) and hasClickAction()).performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1_000)
    }


    @Test fun onlyPrivateAndRobotAddedEventsOpenTheForm() {
        page()
        checks()
        tap("Dentist")
        assertEquals(listOf("app:Dentist"), taps)
        tap("Pick up the car")
        rule.onNode(hasText("Change the event")).assertExists()
        rule.onNode(hasText("What") and hasText("Pick up the car")).assertExists()
        rule.onNode(hasText("Cancel") and hasClickAction()).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        tap("Surprise party planning")
        rule.onNode(hasText("Delete this event") and hasClickAction()).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(listOf("app:Dentist", "delete:Surprise party planning"), taps)
        rule.onNode(hasText("Added by Robot")).assertExists()
        rule.onNode(hasText("Private")).assertExists()
    }

    // feat-calendar-series-delete: a series Robot added could lose one day only; the whole of it needed another app.
    @Test fun aSeriesRobotAddedDeletesOneOrAllOnceNamed() {
        page(a = actions(series = { if (it == 12L) friday else null }))
        tap("Pick up the car")
        rule.onNode(hasText("Delete this event")).assertDoesNotExist()
        rule.onNode(hasText("Delete this one") and hasClickAction()).assertExists()
        tap("Delete the series")
        rule.onNode(hasText("This deletes every event in the series: Every Friday, from Fri Nov 20.")).assertExists()
        rule.waitForIdle()
        rule.assertNoTouchProblems()
        tap("Keep the series")
        rule.onNode(hasText("This deletes every event", substring = true)).assertDoesNotExist()
        assertEquals(emptyList<String>(), taps)
        tap("Delete the series")
        tap("Delete them all")
        assertEquals(listOf("series:Pick up the car:${added.begin}"), taps)
        tap("Pick up the car")
        tap("Delete this one")
        tap("Delete it") // polish-rem-6 (R-6.4): an event Robot added goes once you say so.
        assertEquals(listOf("series:Pick up the car:${added.begin}", "delete:Pick up the car"), taps)
    }

    // feat-calendar-series-delete-b: a changed day is named in the confirm; a refused delete keeps the form open and says so.
    @Test fun theConfirmCountsAChangedDayAndARefusalKeepsTheForm() {
        var result: app.heyrobot.core.calendar.PrivateRefusal? = app.heyrobot.core.calendar.PrivateRefusal.REFUSED
        page(a = actions(series = { if (it == 12L) friday.copy(changed = 1) else null }, seriesResult = { result }))
        tap("Pick up the car")
        tap("Delete the series")
        rule.onNode(hasText("This deletes every event in the series, including 1 day you changed: Every Friday, from Fri Nov 20.")).assertExists()
        tap("Delete them all")
        rule.onNode(hasText("Robot couldn't delete the series. It's still in your calendar.")).assertExists()
        rule.onNode(hasText("Delete them all") and hasClickAction()).assertExists()
        result = null
        tap("Delete them all")
        rule.onNode(hasText("Delete them all")).assertDoesNotExist()
        assertEquals(2, taps.count { it.startsWith("series:") })
    }

    @Test fun twoChangedDaysArePlural() {
        page(a = actions(series = { if (it == 12L) friday.copy(changed = 2) else null }))
        tap("Pick up the car")
        tap("Delete the series")
        rule.onNode(hasText("including 2 days you changed: Every Friday", substring = true)).assertExists()
    }

    @Test @Config(qualifiers = "fr-rCA-w360dp-h740dp-xhdpi")
    fun twoChangedDaysArePluralInFrench() {
        page(a = actions(series = { if (it == 12L) friday.copy(changed = 2) else null }))
        tap("Pick up the car")
        tap("Supprimer la série")
        rule.onNode(hasText("y compris 2 jours que tu as modifiés\u00a0: ", substring = true)).assertExists()
    }

    @Test @Config(qualifiers = "fr-rCA-w360dp-h740dp-xhdpi", fontScale = 2f)
    fun theSeriesDeleteInFrenchAtTwiceTheTextSize() {
        page(lang = Lang.FR, a = actions(series = { if (it == 12L) friday else null }))
        tap("Pick up the car")
        tap("Supprimer la série")
        rule.onNode(hasText("Cela supprime tous les événements de la série", substring = true)).assertExists()
        rule.onNode(hasText("Tout supprimer") and hasClickAction()).assertExists()
        rule.waitForIdle()
        rule.assertNoTouchProblems()
    }

    @Test fun anEventThatDoesntRepeatHasNoSeriesDelete() {
        page(a = actions(series = { if (it == 11L) friday else null }))
        tap("Pick up the car")
        rule.onNode(hasText("Delete this event") and hasClickAction()).assertExists()
        rule.onNode(hasText("Delete the series")).assertDoesNotExist()
        rule.onNode(hasText("Delete this one")).assertDoesNotExist()
    }

    // fix-calendar-occ-tap: with no app for the view intent the tap only logged and nothing showed.
    @Test fun withNoAppForItAnEventShowsRobotsOwnDetail() {
        page(a = actions(opens = false, series = { if (it == 11L) friday else null }))
        val places = rule.onAllNodes(hasText("214 Main St")).fetchSemanticsNodes().size
        tap("Dentist")
        assertEquals(listOf("app:Dentist"), taps)
        rule.onNode(hasText("No app opened this event, so here it is as Robot reads it.")).assertExists()
        rule.onNode(hasText("Every Friday, from Fri Nov 20")).assertExists()
        rule.onAllNodes(hasText("214 Main St")).assertCountEquals(places + 1)
        rule.onNode(hasText("Delete", substring = true)).assertDoesNotExist()
        rule.waitForIdle()
        rule.assertNoTouchProblems()
        rule.onNode(hasText("OK") and hasClickAction()).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNode(hasText("No app opened", substring = true)).assertDoesNotExist()
    }

    @Test fun leaveByIsTheNextPlaceAndOneTapToTheMapsApp() {
        page()
        rule.onNode(hasText("Next: Dentist", substring = true)).assertExists()
        rule.onNode(hasContentDescription("Directions to 214 Main St in your maps app") and hasClickAction()).performScrollTo().performClick()
        assertEquals(listOf("maps:214 Main St"), taps)
    }

    // m09-1: the agenda row, the Next line and the event's own detail read "2:30" with no PM on the base.
    @Test fun englishTimesSayAmOrPm() {
        page(a = actions(opens = false))
        rule.onNode(hasText("Next: Dentist at 2:30 PM")).assertExists()
        rule.onNode(hasText("5:00 PM", substring = true)).assertExists()
        rule.onNode(hasText("7:00 PM", substring = true)).assertExists()
        val shown = rule.onAllNodes(hasText("2:30 PM", substring = true)).fetchSemanticsNodes().size
        tap("Dentist")
        rule.onAllNodes(hasText("2:30 PM", substring = true)).assertCountEquals(shown + 1)
    }

    // m09-1: the finding's case, tomorrow's 6 AM flight and 6 PM dinner: both rows read "6:00" on the base.
    @Test fun aMorningAndAnEveningEventReadApart() {
        val flight = CalendarEvent(ms(6, day = 4), ms(7, day = 4), false, "Flight", null, id = 31, calendar = "Family")
        val dinner = CalendarEvent(ms(18, day = 4), ms(19, day = 4), false, "Dinner", null, id = 32, calendar = "Family")
        page(CalendarRead(now.toLocalDate(), listOf(flight, dinner), true, PrivateState.OK, emptySet()).view(now))
        rule.onNode(hasText("6:00 AM", substring = true)).assertExists()
        rule.onNode(hasText("6:00 PM", substring = true)).assertExists()
    }

    // m09-1: a phone set to 24-hour time still gets "2:30" on the base. The tab reads the phone's setting itself
    // (DateFormat.is24HourFormat), so the row, the Next line and the detail follow it.
    @Test fun aPhoneOn24HourTimeGets24HourTimes() {
        ShadowSettings.set24HourTimeFormat(true)
        try {
            page(a = actions(opens = false))
            rule.onNode(hasText("Next: Dentist at 14:30")).assertExists()
            rule.onNode(hasText("17:00", substring = true)).assertExists()
            rule.onNode(hasText("19:00", substring = true)).assertExists()
            val shown = rule.onAllNodes(hasText("14:30", substring = true)).fetchSemanticsNodes().size
            tap("Dentist")
            rule.onAllNodes(hasText("14:30", substring = true)).assertCountEquals(shown + 1)
            rule.onNode(hasText("2:30", substring = true)).assertDoesNotExist()
        } finally { ShadowSettings.set24HourTimeFormat(false) }
    }

    private fun read(vararg es: CalendarEvent) = CalendarRead(now.toLocalDate(), es.toList(), true, PrivateState.OK, emptySet())
    private val evening = ZonedDateTime.of(2026, 11, 3, 20, 0, 0, 0, zone)
    private val nextWeek = CalendarEvent(ms(9, day = 10), ms(10, day = 10), false, "Dentist", "214 Main St", id = 41, calendar = "Family")

    // m09-2: today only (question 4). On the base next is the earliest timed event in the 14 days read, so next Tuesday's
    // dentist is the leave-by line, "Next: Dentist at 9:00" with Directions and no day.
    @Test fun onlyANextWeekEventShowsNoLeaveByLine() {
        val v = read(nextWeek).view(now)
        assertNull(v.next)
        assertTrue(v.days.any { d -> d.events.any { it.title == "Dentist" } }) // still in the agenda, under its day
        page(v)
        rule.onNode(hasText("Next:", substring = true)).assertDoesNotExist()
        rule.onNode(hasContentDescription("Directions to 214 Main St in your maps app")).assertDoesNotExist()
    }

    // m09-2: the evening, nothing left today: tomorrow's 8:00 is not tonight's leave-by, nor 00:15 said at 23:30. Both are next on the base.
    @Test fun tomorrowsFirstEventIsNotTodaysLeaveBy() {
        val breakfast = CalendarEvent(ms(8, day = 4), ms(9, day = 4), false, "Breakfast", "12 Elm St", id = 42, calendar = "Family")
        assertNull(read(breakfast, nextWeek).view(evening).next)
        val bus = CalendarEvent(ms(0, 15, day = 4), ms(1, day = 4), false, "Meet the bus", "Bus station", id = 43, calendar = "Family")
        assertNull(read(bus).view(ZonedDateTime.of(2026, 11, 3, 23, 30, 0, 0, zone)).next)
        page(read(breakfast, nextWeek).view(evening))
        rule.onNode(hasText("Next:", substring = true)).assertDoesNotExist()
    }

    // m09-2: later today is still the leave-by line, ahead of next week's (a guard, as on the base); once it has begun, none
    // (fails on the base: next week's dentist takes its place).
    @Test fun laterTodayIsStillTheLeaveByLine() {
        val tonight = CalendarEvent(ms(21), ms(22), false, "Concert", "5 Hall Rd", id = 44, calendar = "Family")
        val r = read(nextWeek, tonight)
        assertEquals("Concert", r.view(evening).next?.title)
        assertNull(r.view(ZonedDateTime.of(2026, 11, 3, 21, 5, 0, 0, zone)).next)
        page(r.view(evening))
        rule.onNode(hasText("Next: Concert", substring = true)).assertExists()
    }

    @Test fun historyIsBehindTheClock() {
        page()
        rule.onNode(hasContentDescription("History") and hasClickAction()).performClick()
        assertEquals(listOf("history"), taps)
    }

    @Test fun addingAskWhereAndAPrivateOneSaves() {
        page()
        tap("Add an event")
        tap("In your calendar app")
        assertEquals(listOf("addapp"), taps)
        tap("Add an event")
        tap("Kept only in Robot")
        rule.onNode(hasText("New private event")).assertExists()
    }

    /**
     * The real form, not a stand-in: it settles (a value-based text field in a dialog window never let Robolectric go
     * idle, today-h4), keeps its fields to their caps, and saves only on Save.
     */
    @Test fun theFormSettlesAndSavesOnlyOnSave() {
        page()
        tap("Add an event")
        tap("Kept only in Robot")
        rule.onNode(hasText("New private event")).assertExists()
        rule.onNode(hasText("What") and hasSetTextAction()).performTextReplacement("Picnic " + "x".repeat(300))
        rule.onNode(hasText("Where (optional)") and hasSetTextAction()).performTextReplacement("Point Pleasant Park")
        rule.waitForIdle()
        assertEquals(emptyList<String>(), taps)
        rule.assertNoTouchProblems()
        rule.onNode(hasText("Save") and hasClickAction()).performClick()
        rule.waitForIdle()
        assertEquals(1, taps.size)
        assertEquals("save:Picnic " + "x".repeat(app.heyrobot.core.calendar.PrivateEventsCodec.MAX_TITLE - 7), taps.single())
        rule.onAllNodes(hasText("New private event")).assertCountEquals(0)
    }

    @Test @Config(qualifiers = "fr-rCA-w360dp-h740dp-xhdpi", fontScale = 2f)
    fun theFormInFrenchAtTwiceTheTextSize() {
        page(lang = Lang.FR)
        tap("Surprise party planning")
        rule.waitForIdle()
        rule.onNode(hasText("Surprise party planning") and hasSetTextAction()).assertExists()
        rule.assertNoTouchProblems()
    }

    @Test fun withoutTheCalendarPrivateEventsStillShowAndItAsks() {
        page(view(readable = false))
        checks()
        rule.onNode(hasText("Surprise party planning")).assertExists()
        tap("Allow")
        assertEquals(listOf("allow"), taps)
    }

    /** Today fix (review-today-first, finding 2): private events Robot can't open offer Start over, as Lists does, after a confirm. */
    @Test fun unreadableOffersStartOver() {
        page(view(state = PrivateState.UNREADABLE))
        rule.onNode(hasText("Robot can't open your private events on this phone", substring = true)).assertExists()
        tap("Start over")
        assertEquals(emptyList<String>(), taps)
        rule.onNode(hasText("Start over with private events?")).assertExists()
        rule.onAllNodes(hasText("Start over") and hasClickAction()).let { it[it.fetchSemanticsNodes().size - 1] }.performClick()
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(listOf("startOver"), taps)
    }

    @Test fun lockedSaysSo() {
        page(view(state = PrivateState.LOCKED))
        rule.onNode(hasText("Unlock your phone to see your private events.")).assertExists()
    }

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi")
    fun onA360dpPhone() { page(); checks(); rule.onNodeWithTag(CALENDAR_STRIP).assertExists() }

    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f)
    fun atTwiceTheTextSize() { page(); checks(); rule.onAllNodesWithTag(CALENDAR_STRIP).assertCountEquals(0) }

    @Test @Config(qualifiers = "fr-rCA-w360dp-h740dp-xhdpi", fontScale = 2f)
    fun inFrenchAtTwiceTheTextSize() {
        page(lang = Lang.FR)
        checks()
        rule.onNode(hasText("Ajouter un événement") and hasClickAction()).assertExists()
        rule.onNode(hasText("Agenda")).assertExists()
    }

    @Test fun inTheDark() { page(dark = true); checks() }

    @Test fun theDayHeadingsAreHeadings() {
        page()
        val headings = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).fetchSemanticsNodes()
        assertTrue(headings.size.toString(), headings.size >= 2)
        rule.onNode(hasText("Today, ", substring = true) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
    }
}
