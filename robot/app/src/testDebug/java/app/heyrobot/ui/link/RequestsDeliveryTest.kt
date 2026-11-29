// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.link

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.heyrobot.core.Person
import app.heyrobot.core.link.DeskEntry
import app.heyrobot.core.link.DeskLine
import app.heyrobot.core.link.DeskState
import app.heyrobot.core.link.DeskView
import app.heyrobot.core.link.DeskWay
import app.heyrobot.core.link.LinkSettings
import app.heyrobot.core.link.requests.FbAsk
import app.heyrobot.core.link.requests.LinkRequest
import app.heyrobot.core.link.requests.RequestType
import app.heyrobot.ui.testing.ActionLog
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.waitForText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * r2r-msg-2 (docs/plans/r2r-messages.md "Delivery and message states"), written before the fix: Alex's Requests page while
 * :link's desk comes up (rc4's empty Requests, M2-6) and as TalkBack reads it (M2-8), over [LinkScreensTest]'s fake :link.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class RequestsDeliveryTest {
    @get:Rule val rule = createComposeRule()
    private val log = ActionLog()
    private val sam = Person(UUID.randomUUID().toString(), "Sam Tremblay")
    private val v = LinkScreensTest.view(person = sam.id)
    private val at = 1_792_000_800L

    /** Alex's ask of Sam's Robot ("when they're free Friday"), as its out line in [state]. */
    private fun line(lang: String, state: DeskState): DeskLine {
        val r = LinkRequest.of(FbAsk(at + 86_400, at + 2 * 86_400), at, lang)
        return DeskLine(DeskEntry(r.id, v.id, DeskWay.OUT, RequestType.FB_ASK.code, state, at, at + 60), r)
    }
    private fun port(read: () -> DeskView?): LinkPort {
        val base = LinkScreensTest.FakePort(LinkSettings(on = true, name = "Alex")).apply { ready = true; people = listOf(sam); views = listOf(v) }
        return object : LinkPort by base { override fun desk(): DeskView? = read() }
    }

    /**
     * M2-6. Fails on the base at "starting": a null desk (asked before :link's desk is up) reads "Robot couldn't read your
     * requests just now" (RequestsScreen.kt:124), and the page asks again only when you come back to it.
     */
    private fun deskComesUp(starting: String, delivered: String, lang: String) {
        val up = AtomicBoolean(false)
        val desk = DeskView(emptyList(), listOf(line(lang, DeskState.DELIVERED)), emptyList(), emptyMap())
        val port = port { if (up.get()) desk else null }
        rule.show { RequestsScreen(port, log.actions, SnackbarHostState()) {} }
        rule.waitForText(starting, substring = true)
        rule.onNodeWithText("couldn't read your requests", substring = true).assertDoesNotExist()
        up.set(true)
        rule.waitForText(delivered, substring = true, ms = 30_000) // fills in on its own, without leaving the page
        rule.onNodeWithText(starting, substring = true).assertDoesNotExist()
    }

    @Test fun m2_6_deskNotYetUp_saysItsStarting_neverUnavailable_thenFillsIn() = deskComesUp("starting", "Delivered", "en")

    @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    @Test fun m2_6_french_demarre_puisLaDemandeLivreeArrive() = deskComesUp("démarre", "Livrée", "fr")

    /** One node of the merged tree (one TalkBack item) whose text, description and state hold every one of [parts]. */
    private fun oneItem(vararg parts: String) = SemanticsMatcher("one item reading ${parts.joinToString(", ")}") { n ->
        val said = (n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(n.config.getOrNull(SemanticsProperties.StateDescription))).joinToString(" ")
        parts.all { said.contains(it) }
    }

    /**
     * M2-8 (2.0-gaps gap 5): TalkBack reads each Requests line as one item, who and the state together. Fails on the base if
     * the line's title and summary stay two items (PreferenceItem with no click isn't merged); may already pass. The time
     * isn't asserted: its words are dateText's, which the line shares with every other page.
     */
    @Test fun m2_8_talkBackReadsEachLineAsOneItem_whoAndTheState() {
        val port = port { DeskView(emptyList(), listOf(line("en", DeskState.DELIVERED)), emptyList(), emptyMap()) }
        rule.show { RequestsScreen(port, log.actions, SnackbarHostState()) {} }
        rule.waitForText("Delivered", substring = true)
        assertTrue("one item holds Sam's name and Delivered", rule.onAllNodes(oneItem("Sam Tremblay", "Delivered")).fetchSemanticsNodes().isNotEmpty())
    }
}
