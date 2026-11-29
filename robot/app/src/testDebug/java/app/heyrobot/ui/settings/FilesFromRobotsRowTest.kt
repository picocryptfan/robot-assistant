// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.heyrobot.core.files.FileUsage
import app.heyrobot.core.files.IndexLoad
import app.heyrobot.core.files.Recovery
import app.heyrobot.ui.Page
import app.heyrobot.ui.testing.ActionLog
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.scrollToText
import app.heyrobot.ui.testing.show
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * files-1.5-link.md job 5: Settings › Files has "Files from other Robots", in English and Québec French, shown only while
 * Robot to Robot is on (the store's linkOn, LinkSettingsStore's on for the phone's store), and a tap opens Settings › Robot
 * to Robot (where each person's level for files is). Off, the page goes from its other rows to Backup reminder without it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class FilesFromRobotsRowTest {
    @get:Rule val rule = createComposeRule()
    private val log = ActionLog()

    private class Store(val link: Boolean) : FilesStore {
        override fun load(): IndexLoad = IndexLoad.Empty
        override fun usage() = FileUsage(0, 0)
        override fun deleteAll() = true
        override fun startOver(): Recovery? = null
        override fun locked() = false
        override fun changed() {}
        override fun linkOn() = link
    }

    private fun open(link: Boolean) {
        rule.show { FilesSettingsScreen(Store(link), log.actions, SnackbarHostState(), onBack = {}) }
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithText("Storage", substring = true).assertExists() }.isSuccess }
    }

    private fun opensRobotToRobot(row: String) {
        rule.scrollToText(row)
        rule.onNodeWithText(row).performClick()
        rule.waitForIdle()
        assertEquals(listOf("openPage ${Page.Settings(SettingsRoutes.LINK)}"), log)
    }

    @Test fun shownWhileRobotToRobotIsOnAndOpensIt() {
        open(link = true)
        opensRobotToRobot("Files from other Robots")
        rule.onNodeWithText("Each person's page in Robot to Robot says whether their Robot can send you files, and lists what came.").assertExists()
    }

    @Test fun hiddenWhileRobotToRobotIsOff() {
        open(link = false)
        // The row sits just before Backup reminder: with that composed, it would be too.
        rule.scrollToText("Backup reminder")
        assertEquals(0, rule.onAllNodes(hasText("Files from other Robots")).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText("Robot to Robot", substring = true)).fetchSemanticsNodes().size)
        assertEquals(emptyList<String>(), log)
    }

    @Test @Config(qualifiers = "fr-rCA-$PHONE")
    fun inQuebecFrench() {
        rule.show { FilesSettingsScreen(Store(true), log.actions, SnackbarHostState(), onBack = {}) }
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithText("Stockage", substring = true).assertExists() }.isSuccess }
        opensRobotToRobot("Fichiers d’autres Robots")
    }
}
