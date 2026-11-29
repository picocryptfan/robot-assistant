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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import app.heyrobot.core.calendar.PrivateRefusal

/**
 * talkback-today (TB-3; review-talkback-2-0 findings 7, 8 and 12): the Calendar tab as TalkBack reads it, English and French (tu). The clock is Monday
 * 23 November 2026, 9:15 in Halifax; Monday has two events, Tuesday none, Wednesday one. Tests only: each fails on the
 * base (feature/merge-20-forward 27a043f2d) for the reason in its comment. Waits are capped (waitUntil 5 s), no latch.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class CalendarTalkBackTest {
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

    private val phone = listOf(
        CalendarEvent(ms(23, 14), ms(23, 15), false, "Dentist", "214 Main St", id = 11, calendar = "Family"),
        CalendarEvent(ms(25, 10), ms(25, 11), false, "Haircut", null, id = 13, calendar = "Family"))
    private val mine = PrivateEvent("a".repeat(32), "Surprise party planning", ms(23, 19), ms(23, 20), false, null, 1)

    private fun view(): CalendarView {
        val events = CalendarAgenda.join(phone, listOf(mine))
        return CalendarView(now, now.toLocalDate(), CalendarAgenda.days(events, now.toLocalDate(), zone), true, PrivateState.OK, emptySet<Long>(),
            events.filter { it.end > now.toInstant().toEpochMilli() }.minByOrNull { it.begin })
    }

    private var refusal: PrivateRefusal? = PrivateRefusal.REFUSED
    private val actions = CalendarActions(history = {}, allow = {}, jump = {}, openInApp = { true }, deleteSeries = { null }, series = { null },
        addInApp = {}, directions = {}, save = { refusal }, delete = {}, startOver = {})
    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    private fun page(lang: Lang = Lang.EN) = rule.show { CalendarScreen(view(), lang, actions) }

    private fun tap(m: SemanticsMatcher) {
        val n = rule.onNode(m and hasClickAction())
        runCatching { n.performScrollTo() }
        n.performClick()
        rule.mainClock.advanceTimeBy(1_000)
    }

    // TD-1 (finding 7). Fails on the base: StripDay's contentDescription is the date only ("Monday 23 November"), no count
    // and no "Today"; the words are today_calendar_today_date, today_day_events and today_day_none, none new.
    @Test fun eachStripDaySaysItsDateItsCountAndToday() {
        page()
        stripSays("Today, Monday 23 November, 2 events", "Tuesday 24 November, nothing on the calendar", "Wednesday 25 November, 1 event")
    }

    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    fun eachStripDaySaysItsDateItsCountAndTodayInFrench() {
        page(Lang.FR)
        stripSays("Aujourd\u2019hui, lundi 23 novembre, 2 événements", "mardi 24 novembre, rien à l\u2019agenda", "mercredi 25 novembre, 1 événement")
    }

    // TD-2 (finding 8). Fails on the base: the refusal under Save (EventForm's `why?.let { Text(...) }`) is plain text, so
    // a person who taps Save hears nothing; it has to be a polite live region, there only after the tap.
    @Test fun aRefusedSaveIsSaidAfterTheTap() = refusedSaveIsLive("Save", "Your calendar didn't take that change, so nothing was saved.")

    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    fun aRefusedSaveIsSaidAfterTheTapInFrench() = refusedSaveIsLive("Enregistrer", "Ton agenda n\u2019a pas accepté ce changement", Lang.FR)

    private fun refusedSaveIsLive(save: String, why: String, lang: Lang = Lang.EN) {
        page(lang)
        tap(hasText("Surprise party planning", substring = true))
        rule.onNode(hasText(why, substring = true)).assertDoesNotExist()
        tap(hasText(save))
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(why, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText(why, substring = true) and polite).assertExists()
    }

    // TD-4 (finding 12). Fails on the base: AddChoice's "In your calendar app" is a clickable Text with no role, so
    // TalkBack never says it can be pressed; it needs Role.Button.
    @Test fun inYourCalendarAppIsAButton() = addInAppIsAButton("Add an event", "In your calendar app")

    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    fun inYourCalendarAppIsAButtonInFrench() = addInAppIsAButton("Ajouter un événement", "Dans ton appli d\u2019agenda", Lang.FR)

    private fun addInAppIsAButton(add: String, inApp: String, lang: Lang = Lang.EN) {
        page(lang)
        tap(hasText(add))
        rule.onNode(hasText(inApp) and hasClickAction()).assertExists()
        rule.onNode(hasText(inApp) and button).assertExists()
    }

    // Round b (check-talkback-today F1, F2): the reason's node is on screen before any refusal, so its first words are a
    // change TalkBack says, and each save clears it before the answer, so a second refusal for the same reason is said
    // again: on the test clock, the reason is empty for 250 ms after each Save, then back. Fails on 32d669103:
    // the reason's Text appears only with a refusal and `why` is never cleared; on 3ccdbf5a7 it is empty for one frame only.
    @Test fun twoSavesRefusedForTheSameReasonEachChangeTheReason() =
        sameRefusalTwice("Save", "Your calendar didn't take that change, so nothing was saved.")

    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    fun twoSavesRefusedForTheSameReasonEachChangeTheReasonInFrench() =
        sameRefusalTwice("Enregistrer", "Ton agenda n\u2019a pas accepté ce changement", Lang.FR)

    private fun sameRefusalTwice(save: String, why: String, lang: Lang = Lang.EN) {
        page(lang) // actions.save answers `refusal`, REFUSED
        tap(hasText("Surprise party planning", substring = true))
        fun reasons() = rule.onAllNodes(polite and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes().map { n -> n.config[SemanticsProperties.Text].joinToString("") { it.text } }
        assertTrue("before a save the form has no empty polite node for the reason: ${reasons()}", "" in reasons())
        rule.mainClock.autoAdvance = false // the test clock moves only when the row says
        repeat(2) { i ->
            rule.onNode(hasText(save) and hasClickAction()).performClick()
            rule.mainClock.advanceTimeBy(200)
            assertTrue("save ${i + 1}: the reason is back within 200 ms, too soon for TalkBack to hear a change: ${reasons()}",
                reasons().none { it.contains(why) })
            rule.mainClock.advanceTimeBy(100)
            assertTrue("save ${i + 1}: the reason isn't back 300 ms after Save: ${reasons()}", reasons().any { it.contains(why) })
        }
    }
}
