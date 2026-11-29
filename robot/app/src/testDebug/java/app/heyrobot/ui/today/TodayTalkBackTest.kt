// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.today

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.DayInput
import app.heyrobot.core.ListGlance
import app.heyrobot.core.NoteGlance
import app.heyrobot.core.Today
import app.heyrobot.core.TodayInput
import app.heyrobot.core.TodayPage
import app.heyrobot.core.TodayView
import app.heyrobot.core.i18n.Lang
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.assertNoTouchProblems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.swipeDown
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSettings
import androidx.compose.ui.test.onAllNodesWithText
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId
import java.time.ZonedDateTime
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.MaterialTheme

/**
 * talkback-today (TB-3; review-talkback-2-0 findings 7, 11 and 12): the Today page as TalkBack reads it, English and French (tu). The clock is Monday
 * 23 November 2026, 9:15 in Halifax; Monday has two events, Tuesday none, Wednesday one. Tests only: each fails on the
 * base (feature/merge-20-forward 27a043f2d) for the reason in its comment. Waits are capped (waitUntil 5 s), no latch.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class TodayTalkBackTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("America/Halifax")
    private val now = ZonedDateTime.of(2026, 11, 23, 9, 15, 0, 0, zone)
    private fun ms(day: Int, h: Int) = ZonedDateTime.of(2026, 11, day, h, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    /** What each clickable node says to TalkBack; the week strip's days are among them. */
    private fun stripSays(vararg days: String) {
        rule.waitForIdle()
        val heard = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ") }
        for (d in days) assertTrue("no day in the week strip says \"$d\"; TalkBack hears $heard", d in heard)
    }

    private fun ev(title: String, day: Int, h: Int) = CalendarEvent(ms(day, h), ms(day, h) + 3_600_000L, false, title, null)
    private val events = listOf(ev("Dentist", 23, 14), ev("Pick up the car", 23, 17), ev("Haircut", 25, 10))

    private fun view(): TodayView = TodayPage.view(TodayInput(Today.picture(DayInput(now, events, listOf("Bring the library books"), 3)), events,
        listOf(ListGlance("g", "Groceries", 4), ListGlance("t", "To-do", 3)), 2, 1,
        NoteGlance("n1", "Parking", listOf("Level 3, row F"), true)))

    private val actions = TodayActions(
        talk = {}, openTime = {}, allowCalendar = {}, openList = {}, openReminders = {}, openFiles = {}, openRobots = {}, openNote = {},
        add = { _, done -> done(true) }, pick = {}, gettingStarted = {}, reorder = {}, fetchWeather = {}, weatherTown = {},
    )

    private fun page(lang: Lang = Lang.EN) = rule.show { TodayScreen(view(), true, lang, emptyList(), actions) }

    // TD-1 (finding 7). Fails on the base: Today's Day says its date and count but not "Today" ("Monday 23 November,
    // 2 events"); the words are today_calendar_today_date inside today_day_events, none new.
    @Test fun eachStripDaySaysItsDateItsCountAndToday() {
        page()
        stripSays("Today, Monday 23 November, 2 events", "Tuesday 24 November, nothing on the calendar", "Wednesday 25 November, 1 event")
    }

    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    fun eachStripDaySaysItsDateItsCountAndTodayInFrench() {
        page(Lang.FR)
        stripSays("Aujourd\u2019hui, lundi 23 novembre, 2 événements", "mardi 24 novembre, rien à l\u2019agenda", "mercredi 25 novembre, 1 événement")
    }

    // TD-3 (finding 11). The brief says 200 %, but the strip isn't drawn from 199 % (TodayScreen's `fontScale < 1.99f`),
    // so this is 190 % on an 840 dp screen, where it is. Fails on the base: the day number sits in a Box of exactly 32 dp
    // (`size(32.dp)`), shorter than the number's own line at this size, so it's cut and the day's column is shorter than
    // the label, the number's line and the dots together; the circle has to be at least 32 dp and grow with the number.
    @Test @Config(qualifiers = "w840dp-h900dp-xhdpi", fontScale = 1.9f)
    fun theDayNumberShowsWholeAtLargeText() {
        var label = 0f
        var number = 0f
        var dp = 0f
        rule.show {
            val density = LocalDensity.current
            val type = MaterialTheme.typography
            label = with(density) { type.labelMedium.run { if (lineHeight.isSp) lineHeight else fontSize }.toPx() }
            number = with(density) { type.bodyLarge.run { if (lineHeight.isSp) lineHeight else fontSize }.toPx() }
            dp = density.density
            TodayScreen(view(), true, Lang.EN, emptyList(), actions)
        }
        rule.waitForIdle()
        val day = rule.onAllNodes(hasContentDescription("Monday 23 November", substring = true) and hasClickAction()).fetchSemanticsNodes()
        assertTrue("the week strip isn't drawn at 190 % on 840 dp", day.isNotEmpty())
        val tall = day.first().size.height
        val needs = label + maxOf(32 * dp, number) + 8 * dp
        assertTrue("today's column is $tall px; its label, the day number's line and the dots need $needs px", tall >= needs - 1.5f)
    }

    // TD-4 (finding 12). Fails on the base: Today's waiting lines (Tap: a reminder, a list) are clickable Text with no
    // role, so TalkBack never says they can be pressed; each needs Role.Button.
    @Test fun theWaitingLinesAreButtons() {
        page()
        waitingLinesAreButtons()
    }

    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    fun theWaitingLinesAreButtonsInFrench() {
        page(Lang.FR)
        waitingLinesAreButtons()
    }

    private fun waitingLinesAreButtons() {
        for (what in listOf("Bring the library books", "Groceries")) {
            val lines = rule.onAllNodes(hasText(what, substring = true) and hasClickAction()).fetchSemanticsNodes()
            assertTrue("no waiting line names $what", lines.isNotEmpty())
            assertTrue("the line for $what has no Role.Button", lines.all { it.config.getOrNull(SemanticsProperties.Role) == Role.Button })
        }
    }
}
