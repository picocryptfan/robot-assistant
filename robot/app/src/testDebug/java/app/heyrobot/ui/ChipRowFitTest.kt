// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui

import app.heyrobot.Repo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.heyrobot.R
import app.heyrobot.core.Tip
import app.heyrobot.ui.classic.ClassicSuggestions
import app.heyrobot.ui.settings.AppPauseScreen
import app.heyrobot.ui.testing.plainRowsOfChips
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.textFitProblems
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.internal.TimeLimitedStatement

/**
 * fix-chip-wrap-143, from the phone (1.4.2): App pause's "Wait before Open" showed 5, 10 and 20 seconds and crushed the
 * fourth choice into a strip one letter wide. Rows of choices wrap instead: on a 360 dp phone at text size 1.0, 1.3 and
 * 2.0, in English and French, every label stays whole (no word split, nothing clipped or cut with "…"); and no plain Row
 * in the app's sources holds a loop of chips.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1600dp-xhdpi")
class ChipRowFitTest {
    @get:Rule(order = -2) val timeout = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }
    @get:Rule val rule = createComposeRule()

    private fun fits() = assertEquals(emptyList<String>(), rule.textFitProblems())

    private fun appPause() {
        rule.show { AppPauseScreen(onBack = {}) }
        rule.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.lock_pause_seconds, 30)).assertExists()
        fits()
    }

    private val tipsEn = listOf(Tip("Set a timer for ten minutes"), Tip("What's on my calendar tomorrow?"), Tip("Remind me to water the plants"))
    private val tipsFr = listOf(Tip("Mets une minuterie de dix minutes"), Tip("Qu'est-ce que j'ai à l'agenda demain ?"), Tip("Rappelle-moi d'arroser les plantes"))

    private fun tips(t: List<Tip>) {
        rule.show(classic = true) { ClassicSuggestions(t) {} }
        rule.onNodeWithText(t.last().text).assertExists()
        fits()
    }

    @Test fun appPauseEn() = appPause()
    @Test @Config(fontScale = 1.3f) fun appPauseEnLarger() = appPause()
    @Test @Config(fontScale = 2f) fun appPauseEnLargest() = appPause()
    @Test @Config(qualifiers = "+fr-rCA") fun appPauseFr() = appPause()
    @Test @Config(qualifiers = "+fr-rCA", fontScale = 1.3f) fun appPauseFrLarger() = appPause()
    @Test @Config(qualifiers = "+fr-rCA", fontScale = 2f) fun appPauseFrLargest() = appPause()

    @Test fun tipsEn() = tips(tipsEn)
    @Test @Config(fontScale = 1.3f) fun tipsEnLarger() = tips(tipsEn)
    @Test @Config(fontScale = 2f) fun tipsEnLargest() = tips(tipsEn)
    @Test @Config(qualifiers = "+fr-rCA") fun tipsFr() = tips(tipsFr)
    @Test @Config(qualifiers = "+fr-rCA", fontScale = 1.3f) fun tipsFrLarger() = tips(tipsFr)
    @Test @Config(qualifiers = "+fr-rCA", fontScale = 2f) fun tipsFrLargest() = tips(tipsFr)

    /** The whole kind, in every screen's source: chips in a loop sit in a FlowRow, never a plain Row. */
    @Test fun noPlainRowHoldsALoopOfChips() {
        val root = File(Repo.root, "app/src/main/java")
        val found = root.walk().filter { it.extension == "kt" }.flatMap { f -> plainRowsOfChips(f.readText()).map { "${f.relativeTo(root)}:$it" } }.toList()
        assertEquals(emptyList<String>(), found)
    }

    @Test fun theScanFindsARowOfChipsAndPassesAFlowRow() {
        val row = "Row(Modifier) {\n    for (w in waits) FilterChip(selected = true, onClick = {}, label = { Text(\"x\") })\n}\n"
        assertEquals(listOf(2), plainRowsOfChips("val a = 1\n$row"))
        assertTrue(plainRowsOfChips("Flow$row").isEmpty())
    }
}
