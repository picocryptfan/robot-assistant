// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.link

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.heyrobot.R
import app.heyrobot.core.Person
import app.heyrobot.core.link.CodeState
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.LinkSettings
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import app.heyrobot.core.link.requests.RequestType
import app.heyrobot.ui.testing.ActionLog
import app.heyrobot.ui.testing.show
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.internal.TimeLimitedStatement
import java.util.UUID

/**
 * r2r-pair-walkthrough-h: the check's items on the walk page (docs/ops/reports/check-r2r-pair-walkthrough.md), from your side
 * over [LinkScreensTest.FakePort], in English. Each fails on 6edde0859 for the reason its comment gives.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xhdpi")
class PairWalkFixTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule(order = -2) val timeout = TestRule { base, _ -> TimeLimitedStatement(90_000, base) }
    private val log = ActionLog()
    private val sam = Person(UUID.randomUUID().toString(), "Sam Tremblay")

    private fun s(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)
    private fun port() = LinkScreensTest.FakePort(LinkSettings(on = true, name = "Matt")).apply { ready = true; people = listOf(sam) }
    private fun pairPage(port: LinkPort) = rule.show { PairScreen(port, log.actions, SnackbarHostState(), {}, pollMs = 20) }
    private fun line(text: String) = SemanticsMatcher("a line with “$text”") { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text in it.text } }
    private fun shows(m: SemanticsMatcher) = rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()
    private fun see(m: SemanticsMatcher, ms: Long = 10_000) {
        try { rule.waitUntil(ms) { shows(m) } } catch (t: Throwable) { throw if (t is AssertionError) t else AssertionError("never shown: ${m.description}") }
    }
    private fun tap(text: String) {
        val m = hasText(text) and hasClickAction()
        see(m)
        rule.onAllNodes(m).onFirst().apply { runCatching { performScrollTo() } }.performClick()
    }
    private fun pastTheGuard() { rule.mainClock.advanceTimeBy(1_500); Thread.sleep(1_100) }
    /** Sam's pairing, Active; [caps]: what their Robot listed (empty: not come yet). */
    private fun samView(id: String, caps: Set<RequestType> = emptySet()) = PairingView(id, PairingPhase.ACTIVE, LinkMode.PRIVATE, 1_790_000_000L, "Sam", sam.id,
        Verified.NO, 0, null, LinkLevels.of(LinkPreset.SOMEONE_ELSE), false, false, 0, "", 0, caps = caps)
    /** C's walk with Sam stored at [step], as :link keeps it after a restart or a Back: Pair resumes it. */
    private fun storedWalk(port: LinkScreensTest.FakePort, id: String, step: String, caps: Set<RequestType> = emptySet()) {
        port.views = listOf(samView(id, caps))
        port.walks[id] = "C" to step
        port.codeState = CodeState.USED to id
    }

    /** Item 1: They don't match while :link doesn't take the unpair: it says it wasn't saved, and Compare stays. Fails on 6edde0859: S12 "Robot ended this pairing" showed with the pairing still Active. */
    @Test fun aNoMatchLinkDidNotTakeSaysSoAndKeepsCompare() {
        val id = LinkIds.newId()
        val fake = port()
        storedWalk(fake, id, "COMPARE")
        pairPage(object : LinkPort by fake { override fun unpair(pairing: String) = false })
        see(line("67890")); pastTheGuard()
        tap(s(R.string.link_walk_no_match))
        rule.waitUntil(5_000) { log.contains("say ${s(R.string.link_not_saved)}") }
        assertFalse("S12 shown", shows(line(s(R.string.link_walk_ended_here))))
        see(line(s(R.string.link_walk_no_match)))
    }

    /** Item 5: Pair with someone while Sam's walk waits at Compare resumes it, and Pair with someone else goes back to the mode list. Fails on 6edde0859: no way back but finishing Sam's. */
    @Test fun aResumedWalkOffersToPairSomeoneElse() {
        val id = LinkIds.newId()
        val fake = port()
        storedWalk(fake, id, "COMPARE")
        pairPage(fake)
        see(line("67890"))
        tap(s(R.string.link_walk_someone_else))
        see(line(s(R.string.link_mode_question)))
        assertFalse("Sam's walk ended", "setWalk ENDED" in fake.calls)
    }

    /** Item 6: Sam's Robot is older (its caps without pair.step): after They match, S7 waits 2 minutes, then gives way to the line that says it won't tell. Fails on 6edde0859: S7 and S17 ("It will when Robot is open there") stayed for good. */
    @Test fun anOlderRobotGetsATimeoutNotAnEndlessWait() {
        val id = LinkIds.newId()
        val fake = port()
        storedWalk(fake, id, "COMPARE", RequestType.entries.filter { it != RequestType.PAIR_STEP }.toSet())
        pairPage(fake)
        see(line("67890")); pastTheGuard()
        tap(s(R.string.link_they_match))
        val s7 = s(R.string.link_walk_their_compare, "Sam Tremblay")
        see(line(s7))
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(125_000)
        rule.mainClock.autoAdvance = true
        see(line(s(R.string.link_walk_older, "Sam Tremblay")))
        assertFalse("S7 still shown", shows(line(s7)))
        assertFalse("S17 shown", shows(line(s(R.string.link_walk_silent, "Sam Tremblay"))))
    }
}
