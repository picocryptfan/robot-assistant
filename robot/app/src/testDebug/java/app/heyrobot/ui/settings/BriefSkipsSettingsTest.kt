// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsOn
import app.heyrobot.core.BriefItem
import app.heyrobot.core.BriefSkips
import app.heyrobot.core.RoutineSettings
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.onRow
import app.heyrobot.ui.testing.scrollToText
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.touchTargetProblems
import app.heyrobot.ui.today.BriefSkipCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Idea 33: the home page's card, and Settings › Routines putting a left-out part back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class BriefSkipsSettingsTest {
    @get:Rule val rule = createComposeRule()

    private fun data(out: Set<BriefItem>) = RoutinesData(settings = RoutineSettings(briefEnabled = true, briefLeftOut = out))

    @Test fun theCardAsksAndHidesOnAnAnswer() {
        var done = 0
        rule.show { BriefSkipCard(app.heyrobot.core.BriefOffer(BriefItem.NEWS, 4, 5)) { done++ } }
        rule.onNodeWithText("Leave it out of the brief?").assertExists()
        rule.onNodeWithText("In the news: you skipped this part in 4 of your last 5 briefs. Settings › Routines can put it back.").assertExists()
        assertEquals(emptyList<String>(), rule.touchTargetProblems())
        rule.onNodeWithText("Keep it").performClick()
        assertEquals(1, done)
        rule.onNodeWithText("Leave it out").performClick()
        assertEquals(2, done)
    }

    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    fun theCardInFrench() {
        rule.show { BriefSkipCard(app.heyrobot.core.BriefOffer(BriefItem.WEATHER, 4, 5)) {} }
        rule.onNodeWithText("L’enlever du résumé\u202F?").assertExists()
        rule.onNodeWithText("L’enlever").assertExists()
        rule.onNodeWithText("La garder").assertExists()
    }

    @Test fun aLeftOutPartShowsOffAndGoesBack() {
        val back = ArrayList<BriefItem>()
        val saved = ArrayList<RoutineSettings>()
        rule.show { BriefSettingsScreen(data(setOf(BriefItem.WEATHER, BriefItem.NEWS)), RoutineActions(putBack = { back += it }, settings = { saved += it }), SnackbarHostState(), onBack = {}) }
        rule.scrollToText("Weather")
        rule.onRow("Weather").assertIsOff().performClick()
        assertEquals(listOf(BriefItem.WEATHER), back)
        rule.scrollToText("In the news")
        rule.onRow("In the news").performClick()
        assertEquals(listOf(BriefItem.WEATHER, BriefItem.NEWS), back)
        assertEquals(setOf(BriefItem.NEWS), saved.first().briefLeftOut)
        assertEquals(setOf(BriefItem.WEATHER), saved.last().briefLeftOut)
    }

    @Test fun turningAPartOffStartsItsCountAgain() {
        val back = ArrayList<BriefItem>()
        rule.show { BriefSettingsScreen(data(emptySet()), RoutineActions(putBack = { back += it }), SnackbarHostState(), onBack = {}) }
        rule.scrollToText("Weather")
        rule.onRow("Weather").assertIsOn().performClick()
        assertEquals(listOf(BriefItem.WEATHER), back)
    }

    @Test fun theAnswerIsWrittenAfterTheCardIsGone() {
        // Review L1: the card goes at once; its answer is still written.
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = app.heyrobot.sys.RoutineFiles.store(ctx)
        val all = setOf(BriefItem.WEATHER, BriefItem.NEWS)
        repeat(4) { store.editSkips { it.heard(all, setOf(BriefItem.NEWS)) } }
        val shown = androidx.compose.runtime.mutableStateOf(true)
        rule.show { if (shown.value) BriefSkipCard(app.heyrobot.core.BriefOffer(BriefItem.NEWS, 4, 5)) { shown.value = false } }
        rule.onNodeWithText("Keep it").performClick()
        rule.waitForIdle()
        app.heyrobot.sys.BriefSkipFiles.settle()
        assertEquals(0, store.skips().skips(BriefItem.NEWS))
        org.junit.Assert.assertNull(store.skips().offer(System.currentTimeMillis()))
        assertEquals(emptySet<BriefItem>(), store.settings().briefLeftOut)
    }

    // fix-cr-14-rem-9 (d01-1): the card never asks to leave Reminders out, even when handed them; fails on the base, where
    // the card asks about any part it is given.
    @Test fun theCardNeverAsksAboutReminders() {
        rule.show { BriefSkipCard(app.heyrobot.core.BriefOffer(BriefItem.REMINDERS, 4, 5)) {} }
        rule.onNodeWithText("Leave it out of the brief?").assertDoesNotExist()
        rule.onNodeWithText("Leave it out").assertDoesNotExist()
    }

    // fix-cr-14-rem-9 (d01-1), French: fails on the base for the same reason.
    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    fun theCardNeverAsksAboutRemindersInFrench() {
        rule.show { BriefSkipCard(app.heyrobot.core.BriefOffer(BriefItem.REMINDERS, 5, 5)) {} }
        rule.onNodeWithText("L\u2019enlever du résumé\u202F?").assertDoesNotExist()
        rule.onNodeWithText("L\u2019enlever").assertDoesNotExist()
    }

    // fix-cr-14-rem-9 (d01-1): a skip of Reminders saved before the fix is ignored, so Settings › Routines shows Brief
    // reminders on, as the brief says them; fails on the base, where the switch reads the saved skip and shows off.
    @Test fun aSavedSkipOfRemindersShowsThemOn() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = app.heyrobot.sys.RoutineFiles.store(ctx)
        store.editSettings { it.copy(briefEnabled = true, briefLeftOut = setOf(BriefItem.REMINDERS)) }
        rule.show { BriefSettingsScreen(RoutinesData(settings = store.settings()), RoutineActions(), SnackbarHostState(), onBack = {}) }
        rule.scrollToText("Brief reminders")
        rule.onRow("Brief reminders").assertIsOn()
    }

    @Test fun theCardSaysTheRealCount() {
        rule.show { BriefSkipCard(app.heyrobot.core.BriefOffer(BriefItem.NEWS, 5, 5)) {} }
        rule.onNodeWithText("In the news: you skipped this part in 5 of your last 5 briefs. Settings › Routines can put it back.").assertExists()
    }
}
