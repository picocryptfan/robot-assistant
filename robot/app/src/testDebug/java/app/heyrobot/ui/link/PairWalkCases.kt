// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.link

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.heyrobot.R
import app.heyrobot.core.LookSettings
import app.heyrobot.core.Person
import app.heyrobot.core.link.CodeState
import app.heyrobot.core.link.DeskView
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkSettings
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.UseCodeResult
import app.heyrobot.sys.UsedCodeReply
import app.heyrobot.ui.Page
import app.heyrobot.ui.testing.ActionLog
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.theme.RobotTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.robolectric.RuntimeEnvironment
import org.robolectric.internal.TimeLimitedStatement
import java.util.UUID

/** The plan's new strings in one language (docs/plans/r2r-pair-walkthrough.md, Strings): a list is a line with the other person's name between its parts. */
class PairWords(
    val s7: List<String>, val s8: List<String>, val s9: String, val s10: String, val s11: String, val s12: String, val s13: List<String>,
    val s14: List<String>, val s16: List<String>, val s17: List<String>, val s18: String, val s19: String, val s20: String, val s21: List<String>,
)

/**
 * r2r-pair-walkthrough's tests from your side (docs/plans/r2r-pair-walkthrough.md, T2 to T7): one pairing walkthrough on both
 * phones, over [LinkScreensTest.FakePort]; C shows the code, U uses it, Sam is the other phone. [PairWalkTest] runs them in English
 * and [PairWalkFrenchTest] in Québec French, each with the plan's new strings ([PairWords]); strings that exist come from the
 * catalogs. Each fails on release/1.4 995216796 (rc4) for the reason its comment gives.
 */
abstract class PairWalkCases {
    @get:Rule val rule = createComposeRule()
    // A wait that hangs fails with the test's name instead of stalling the suite (report-ways-in-f, 9 Nov 2026); on the test's own
    // thread, which a paused main looper needs (JUnit's Timeout runs the test on another and fails every one).
    @get:Rule(order = -2) val timeout = TestRule { base, _ -> TimeLimitedStatement(90_000, base) }
    protected abstract val w: PairWords
    private val log = ActionLog()
    private val sam = Person(UUID.randomUUID().toString(), "Sam Tremblay")

    private fun s(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)
    private fun port(vararg views: PairingView) = LinkScreensTest.FakePort(LinkSettings(on = true, name = "Matt")).apply { ready = true; people = listOf(sam); this.views = views.toList() }
    private fun view(id: String = LinkIds.newId(), phase: PairingPhase = PairingPhase.ACTIVE, person: String? = null, mode: LinkMode = LinkMode.PRIVATE,
        lowerOffered: Boolean = false) = LinkScreensTest.view(id, phase, person = person, mode = mode, lowerOffered = lowerOffered)
    private fun pairPage(port: LinkPort) = rule.show { PairScreen(port, log.actions, SnackbarHostState(), {}, pollMs = 20) }

    /** A line whose text holds [parts] in this order (the other person's name, as this phone names them, goes between them). */
    private fun line(parts: List<String>) = SemanticsMatcher("a line with “${parts.joinToString("…")}”") { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { inOrder(it.text, parts) }
    }
    private fun line(text: String) = line(listOf(text))
    private fun inOrder(text: String, parts: List<String>): Boolean {
        var at = 0
        for (p in parts) { val i = text.indexOf(p, at); if (i < 0) return false; at = i + p.length }
        return true
    }
    private fun shows(m: SemanticsMatcher) = rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()
    /** Waits for [m]; failing, says what never showed. */
    private fun see(m: SemanticsMatcher, ms: Long = 10_000) {
        try { rule.waitUntil(ms) { shows(m) } } catch (t: Throwable) { throw if (t is AssertionError) t else AssertionError("never shown: ${m.description}") }
    }
    private fun tap(text: String) {
        val m = hasText(text) and hasClickAction()
        see(m)
        rule.onAllNodes(m).onFirst().apply { runCatching { performScrollTo() } }.performClick()
    }
    /** They match counts only once the number has shown 1 s (F6): that second passes on the page's clock and on the wall clock. */
    private fun pastTheGuard() { rule.mainClock.advanceTimeBy(1_500); Thread.sleep(1_100) }

    /** C: Pair › At a distance › Share code, and the code shows. */
    private fun share(port: LinkScreensTest.FakePort) {
        see(line(s(R.string.link_mode_anonymous)))
        tap(s(R.string.link_distance))
        tap(s(R.string.link_share_code))
        see(line(port.codeText))
    }
    /** Their hello used C's code: :link holds the pairing, and C's walk at Who is this. */
    private fun helloCame(port: LinkScreensTest.FakePort, id: String) {
        port.views = listOf(view(id))
        port.walks[id] = "C" to "WHO"
        port.codeState = CodeState.USED to id
    }
    /** Who is this: Sam Tremblay, from People ([maker]: C's words, else U's). */
    private fun pickSam(maker: Boolean = true) {
        see(line(if (maker) s(R.string.link_who_maker, "Sam") else s(R.string.link_who_sender, "Sam")))
        tap("Sam Tremblay")
    }
    /** Compare: the 60 digits, then the guard's second. */
    private fun atCompare() { see(line("67890")); pastTheGuard() }
    private fun walkToCompare(port: LinkScreensTest.FakePort, id: String) { share(port); helloCame(port, id); pickSam(); atCompare() }
    /** Compare later, then Someone else (plans and files only) on the permissions step. */
    private fun laterThenPreset() { tap(s(R.string.link_compare_later)); tap(s(R.string.link_preset_else)) }
    /** Done: S16, and S14 until Sam's Robot is done too; then Done opens Sam's page. */
    private fun doneAfterSam(port: LinkScreensTest.FakePort, id: String) {
        see(line(w.s16))
        see(line(w.s14))
        port.theirStep[id] = "DONE"
        try { rule.waitUntil(10_000) { !shows(line(w.s14)) } } catch (t: Throwable) { throw AssertionError("still shown: ${w.s14}") }
        tap(s(R.string.link_done))
        rule.waitUntil(5_000) { log.contains("openPage ${Page.Settings(LinkRoutes.pairing(id))}") }
    }
    /** "Verified." said: a snackbar, which MainActivity shows on the one host every page shares. */
    private fun noVerifiedSaid() = assertEquals("“Verified.” said as a snackbar", emptyList<String>(), log.filter { it == "say ${s(R.string.link_match_saved)}" })

    /** T2: the code was used while :link's client reconnected, so the first reads of pairings() got nothing: the page still ends on Who is this. Fails on the base: Who is this read pairings() once, got nothing, and stayed blank. */
    @Test fun t2WhoIsThisShowsAfterFirstReadsOfNothing() {
        val id = LinkIds.newId()
        val port = port()
        pairPage(port)
        share(port)
        port.nullPairings.set(3)
        helloCame(port, id)
        see(line(s(R.string.link_who_maker, "Sam")))
    }

    /** T2: Android recreated the Pair page while its code was open: the same code shows, and only one was made. Fails on the base: the code lived only in remember, so the recreated page made a second one. */
    @Test fun t2ARecreatedPairPageKeepsItsOneCode() {
        val port = port()
        val restore = StateRestorationTester(rule)
        restore.setContent {
            RobotTheme(dark = false, look = LookSettings(wallpaperColors = false)) {
                Surface(color = MaterialTheme.colorScheme.surface) { PairScreen(port, log.actions, SnackbarHostState(), {}, pollMs = 20) }
            }
        }
        share(port)
        port.codeText = "ROBOT-PAIR-GhIjKl" // what a second code would read
        restore.emulateSavedInstanceStateRestore()
        see(line("ROBOT-PAIR-AbCdEf"))
        rule.waitForIdle()
        assertFalse(shows(line("ROBOT-PAIR-GhIjKl")))
        assertEquals(1, port.calls.count { it.startsWith("makeCode") })
    }

    /** T3: Verified is this phone's own They match, never a snackbar: another pairing's They match says nothing on this walk, whose Compare shows S10, then S9 after its own tap. Fails on the base: the other pairing's tap says "Verified." (a snackbar that can show late, on any page), and Compare has neither S10 nor S9. */
    @Test fun t3VerifiedOnlyFromThisPhonesOwnTheyMatch() {
        val other = view(person = sam.id)
        val id = LinkIds.newId()
        val port = port(other)
        var page by mutableIntStateOf(0)
        rule.show { if (page == 0) SafetyScreen(port, other.id, log.actions, SnackbarHostState()) {} else PairScreen(port, log.actions, SnackbarHostState(), {}, pollMs = 20) }
        atCompare()
        tap(s(R.string.link_they_match))
        rule.waitUntil(5_000) { "verify" in port.calls }
        runCatching { rule.waitUntil(2_000) { log.any { it.startsWith("say ") } } } // what that tap says, said before the walk opens
        rule.runOnIdle { page = 1 }
        walkToCompare(port, id)
        noVerifiedSaid()
        see(line(w.s10))
        tap(s(R.string.link_they_match))
        see(line(w.s9))
        noVerifiedSaid()
    }

    /** T4: C left as the code was used (Share opens a messaging app) and opened Pair again: it is at Who is this, and goes on to Done (S16, S14 until Sam's Robot is done), whose Done opens Sam's page. Fails on the base: a reopened Pair page starts at the mode pick. */
    @Test fun t4TheCodesPhoneReopenedAfterShareIsWalkedToDone() {
        val id = LinkIds.newId()
        val port = port()
        var open by mutableIntStateOf(1)
        rule.show { if (open > 0) key(open) { PairScreen(port, log.actions, SnackbarHostState(), {}, pollMs = 20) } }
        share(port)
        rule.runOnIdle { open = 0 }
        helloCame(port, id)
        rule.runOnIdle { open = 2 }
        pickSam()
        atCompare()
        laterThenPreset()
        doneAfterSam(port, id)
    }

    /** T4: U is walked as C is: the code pasted, C's answer, Who is this, Compare later, a preset, then Done (S16, S14 until Sam's Robot is done), whose Done opens Sam's page. Fails on the base: the preset closes the walk and opens the permissions page; there is no Done step. */
    @Test fun t4TheCodeUsersPhoneIsWalkedToDone() {
        val id = LinkIds.newId()
        val port = port(view(id, phase = PairingPhase.SENT)).apply { used = UsedCodeReply(UseCodeResult.SENT, id) }
        pairPage(port)
        see(line(s(R.string.link_mode_anonymous)))
        tap(s(R.string.link_distance))
        tap(s(R.string.link_have_code))
        rule.onNode(hasSetTextAction()).performTextInput("Here's my code: ROBOT-PAIR-AbCdEf")
        tap(s(R.string.link_pair_button))
        port.walks[id] = "U" to "HELLO"
        see(line(s(R.string.link_waiting_answer)))
        port.walks[id] = "U" to "WHO"
        port.views = listOf(view(id))
        pickSam(maker = false)
        atCompare()
        laterThenPreset()
        doneAfterSam(port, id)
    }

    /** T5: on Compare after this phone's They match, S9 and S7; then S8 once Sam's match comes. Fails on the base: They match goes straight on to the presets, and nothing tells either phone what the other did. */
    @Test fun t5CompareShowsSamsStepThenSamsMatch() {
        val id = LinkIds.newId()
        val port = port()
        pairPage(port)
        walkToCompare(port, id)
        tap(s(R.string.link_they_match))
        see(line(w.s9))
        see(line(w.s7))
        port.theirAnswer[id] = "match"
        port.theirStep[id] = "PERMS"
        see(line(w.s8))
    }

    /** T5: Sam's phone found no match: this one ends the pairing too and says S13. Fails on the base: nothing carries Sam's answer, so Compare stays as it was. */
    @Test fun t5SamsNoMatchEndsItHereWithS13() {
        val id = LinkIds.newId()
        val port = port()
        pairPage(port)
        walkToCompare(port, id)
        port.theirAnswer[id] = "no match"
        port.theirStep[id] = "ENDED"
        see(line(w.s13))
    }

    /** T6: C's code expired unused: S19, with S20, which makes a new code. Fails on the base: the page ignores a closed code and keeps showing the dead one. */
    @Test fun t6AnExpiredCodeSaysSoAndOffersANewOne() {
        val port = port()
        pairPage(port)
        share(port)
        port.codeEnd = "expired"
        port.codeState = CodeState.CLOSED to null
        see(line(w.s19))
        port.codeEnd = null
        port.codeState = CodeState.OPEN to null
        port.codeText = "ROBOT-PAIR-GhIjKl"
        tap(w.s20)
        see(line("ROBOT-PAIR-GhIjKl"))
    }

    /** T6: Sam's phone silent for 2 minutes at a waiting step (Done's S14): S17, counted on the page's clock, paused here. Fails on the base: there is no Done step, so neither S14 nor S17. */
    @Test fun t6SilentForTwoMinutesSaysS17() {
        val id = LinkIds.newId()
        val port = port()
        pairPage(port)
        walkToCompare(port, id)
        laterThenPreset()
        see(line(w.s14))
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(125_000)
        rule.mainClock.autoAdvance = true
        see(line(w.s17))
    }

    /** T6: Back mid-walk (the page closes) keeps the walk: People and Sam's page offer S18 until it's done. Fails on the base: nothing offers to finish it. */
    @Test fun t6BackMidWalkPeopleAndTheirPageOfferFinishPairing() {
        val id = LinkIds.newId()
        val port = port()
        var page by mutableIntStateOf(0)
        rule.show {
            when (page) {
                0 -> PairScreen(port, log.actions, SnackbarHostState(), { page = 1 }, pollMs = 20)
                1 -> LinkSettingsScreen(port, log.actions, SnackbarHostState()) {}
                else -> PairingScreen(port, id, log.actions, SnackbarHostState(), {})
            }
        }
        share(port)
        helloCame(port, id)
        see(line(s(R.string.link_who_maker, "Sam")))
        rule.runOnIdle { page = 1 }
        see(line(w.s18))
        rule.runOnIdle { page = 2 }
        see(line(w.s18))
    }

    /** T6: They don't match (S11) ends the pairing here at once: S12. Fails on the base: Compare has no S11. */
    @Test fun t6TheyDontMatchEndsItWithS12() {
        val id = LinkIds.newId()
        val port = port()
        pairPage(port)
        walkToCompare(port, id)
        tap(w.s11)
        see(line(w.s12))
    }

    /** T7: Sam's Robot asks to switch to Private: the ask is under Requests › Waiting for you, and is answered there. Fails on the base: Requests has no rows for switch asks (only Sam's page has it), so it says nothing is there. */
    @Test fun t7AnAskToSwitchToPrivateIsUnderWaitingForYouAndAnsweredThere() {
        val v = view(person = sam.id, mode = LinkMode.ANONYMOUS, lowerOffered = true)
        val fake = port(v)
        val port = object : LinkPort by fake { override fun desk() = DeskView.EMPTY }
        rule.show { RequestsScreen(port, log.actions, SnackbarHostState()) {} }
        see(line(s(R.string.link_requests_waiting)))
        see(line(s(R.string.link_lower_offered, "Sam Tremblay")))
        tap(s(R.string.link_switch_private))
        rule.waitUntil(5_000) { "lower" in fake.calls }
    }

    /** T7: Sam's Robot switched you both to Anonymous: Requests says so (S21) under Handled by Robot. Fails on the base: Requests has no rows for switches, so it says nothing is there. */
    @Test fun t7ASwitchToAnonymousIsUnderHandledByRobot() {
        val v = view(person = sam.id, mode = LinkMode.ANONYMOUS)
        val fake = port(v).apply { switched[v.id] = 1_792_000_000L }
        val port = object : LinkPort by fake { override fun desk() = DeskView.EMPTY }
        rule.show { RequestsScreen(port, log.actions, SnackbarHostState()) {} }
        see(line(s(R.string.link_requests_handled)))
        see(line(w.s21))
    }
}
