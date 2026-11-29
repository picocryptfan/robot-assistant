package app.heyrobot.ui.link

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.heyrobot.core.Person
import app.heyrobot.core.link.BlockedView
import app.heyrobot.core.link.DeskCard
import app.heyrobot.core.link.DeskView
import app.heyrobot.core.link.DeskYes
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkSettings
import app.heyrobot.core.link.PairCodeForm
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.UseCodeResult
import app.heyrobot.core.link.requests.FileAsk
import app.heyrobot.core.link.requests.LinkRequest
import app.heyrobot.sys.UsedCodeReply
import app.heyrobot.ui.testing.ActionLog
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.onRow
import app.heyrobot.ui.testing.scrollToText
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.waitForText
import app.heyrobot.R
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * talkback-link (D34a, TB-2: review-talkback-2-0.md findings 3, 6, 9, 10, 12; 2.0-gaps.md gap 5): Robot to Robot's screens
 * as someone on TalkBack meets them. Each row reads what a node says in the merged tree TalkBack moves through (its content
 * description and text, live region, heading, role), never which code ran. English here, French in LinkTalkBackFrenchTest;
 * the people are made up. Every row fails on the base (feature/merge-20-forward 27a043f2d) for the reason in its comment.
 */
abstract class LinkTalkBackRows {
    @get:Rule val rule = createComposeRule()
    // No JUnit Timeout rule: it runs the body off Robolectric's main thread, and a paused main looper then refuses every
    // Compose action. Each wait here is bounded instead: waitUntil at 5 s, the waiting row's latch at 30 s.
    private val log = ActionLog()

    /** The word on each card's Decline button and on each Unblock, as Robot says them today. */
    abstract val decline: String
    abstract val unblock: String
    abstract val lang: String
    abstract val samWords: String
    abstract val alexWords: String

    private fun s(id: Int, vararg args: Any): String = RuntimeEnvironment.getApplication().getString(id, *args)
    private fun waitFor(text: String) = rule.waitForText(text, substring = true)
    private fun waitSays(text: String) = rule.waitUntil(5_000) { rule.onAllNodes(LinkTalkBack.says(text)).fetchSemanticsNodes().isNotEmpty() }

    // L-1 (finding 3): a waiting card from Sam and one from Alex. The summary, "their words" and the words are one stop, and
    // each button names its person ("Decline Sam's request", « Refuser la demande de Sam »), so no two Declines sound alike.
    // Fails on the base: the words are a stop of their own, and both cards' buttons say just "Decline" and "Send a file".
    @Test fun aWaitingRequestIsOneStopAndItsButtonsSayWhose() {
        rule.show { RequestsScreen(LinkTalkBack.requestsPort(lang, samWords, alexWords), log.actions, SnackbarHostState()) {} }
        waitSays(samWords)
        waitSays(alexWords)
        LinkTalkBack.assertOneStop(rule.onAllNodes(LinkTalkBack.says(samWords)).fetchSemanticsNodes(), samWords, "Sam")
        LinkTalkBack.assertOneStop(rule.onAllNodes(LinkTalkBack.says(alexWords)).fetchSemanticsNodes(), alexWords, "Alex")
        LinkTalkBack.assertButtonsSayWhose(rule.onAllNodes(LinkTalkBack.isButton).fetchSemanticsNodes().map(LinkTalkBack::spoken), decline)
    }

    // L-2 (finding 6), the title of a note waiting for you (Attention: an ended pairing here) is a heading.
    // Fails on the base: Attention's title is plain text.
    @Test fun aNoteWaitingForYouHasItsTitleAsAHeading() {
        val id = LinkIds.newId()
        val port = LinkScreensTest.FakePort(LinkSettings(on = true)).apply {
            people = listOf(LinkTalkBack.sam); views = listOf(LinkScreensTest.view(id, phase = PairingPhase.ENDED, person = LinkTalkBack.sam.id))
        }
        rule.show { PairingScreen(port, id, log.actions, SnackbarHostState(), {}, pollMs = 0) }
        val title = s(R.string.link_ended_title, "Sam Tremblay")
        waitSays(title)
        rule.onNode(LinkTalkBack.says(title) and LinkTalkBack.heading).assertExists("the note's title isn't a heading: TalkBack can't jump to it")
    }

    // L-2 (finding 6), Pair, waiting for their Robot: the waiting line is a polite live node holding the progress bar, so
    // its change to the result is heard and the bar is no unlabelled stop. Their answer is held on a latch, then fails.
    // Fails on the base: no live region on the line, and the bar is a node of its own with no words.
    @Test fun waitingForTheirRobotIsOneLiveLineThatTurnsToItsResult() {
        val port = LinkTalkBack.WaitingPort()
        try {
            rule.show { PairScreen(port, log.actions, SnackbarHostState(), {}, pollMs = 20) }
            val far = s(R.string.link_distance)
            waitSays(far)
            rule.onRow(far).performClick()
            val have = s(R.string.link_have_code)
            waitSays(have)
            rule.onRow(have).performClick()
            rule.waitUntil(5_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasSetTextAction()).performTextInput("ROBOT-PAIR-AbCdEf")
            rule.onNode(hasText(s(R.string.link_pair_button)) and hasClickAction()).performClick()
            rule.waitUntil(5_000) { port.sent }
            val waiting = s(R.string.link_waiting_answer)
            waitSays(waiting)
            rule.onNode(LinkTalkBack.says(waiting) and LinkTalkBack.polite).assertExists("the waiting line isn't a live region: its change to the result goes unheard")
            val bare = rule.onAllNodes(LinkTalkBack.bar and !LinkTalkBack.says(waiting) and !LinkTalkBack.hidden).fetchSemanticsNodes()
            assertTrue("the progress bar is a stop of its own, with no words: ${bare.map(LinkTalkBack::spoken)}", bare.isEmpty())
            port.answer.countDown()
            val failed = s(R.string.link_failed)
            waitSays(failed)
            rule.onNode(LinkTalkBack.says(failed) and LinkTalkBack.polite).assertExists("the result replaces the waiting line unheard")
        } finally {
            port.answer.countDown()
        }
    }

    // L-3 (finding 9): Settings with Sam and Alex blocked: each button says whose, "Unblock Sam" (« Débloquer Sam »).
    // Fails on the base: every button says just "Unblock" (« Débloquer »).
    @Test fun eachBlockedPersonsButtonSaysWhose() {
        rule.show { LinkSettingsScreen(LinkTalkBack.blockedPort(), log.actions, SnackbarHostState()) {} }
        waitFor("Matt")
        val labels = mutableSetOf<String>()
        for (who in listOf("Sam", "Alex")) {
            rule.scrollToText(who)
            labels += rule.onAllNodes(LinkTalkBack.isButton).fetchSemanticsNodes().map(LinkTalkBack::spoken)
        }
        val unblocks = labels.filter { unblock in it }
        assertTrue("no $unblock button: $labels", unblocks.isNotEmpty())
        for (who in listOf("Sam", "Alex")) assertTrue("$who's $unblock doesn't say whose: $unblocks", unblocks.any { who in it })
    }

    // L-4 (finding 10): the safety number is spoken digit by digit, "1 2 3 4 5, 6 7 8 9 0, …", and shown in its groups.
    // Fails on the base: each group of five is spoken as one number ("12345 67890 …").
    @Test fun theSafetyNumberIsSpokenDigitByDigit() {
        val id = LinkIds.newId()
        val port = LinkScreensTest.FakePort(LinkSettings(on = true)).apply {
            people = listOf(LinkTalkBack.sam); views = listOf(LinkScreensTest.view(id, person = LinkTalkBack.sam.id))
        }
        rule.show { SafetyScreen(port, id, log.actions, SnackbarHostState()) {} }
        waitFor("12345   67890   12345")
        val prefix = s(R.string.link_safety_number_description, "").substringBefore(':').trim()
        val said = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription)).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }.filter { it.startsWith(prefix) }
        assertTrue("no spoken safety number", said.isNotEmpty())
        val apart = LinkTalkBack.digitsApart(LinkScreensTest.FakePort().safety(id))
        for (d in said) {
            assertTrue("each group is read as one number, not digit by digit: '$d'", !Regex("\\d\\d").containsMatchIn(d))
            assertTrue("digits apart, groups by commas ('$apart'): '$d'", apart in d)
        }
    }

    // L-5 (finding 12): a bad bridge typed, the line under the field turns from its help to "Robot can't use that as a bridge
    // line" in a polite live node, or the field carries it as its error. Fails on the base: the change is silent (no live
    // region, and the field's error is Material's own "Invalid input", not the line).
    // Robolectric settles with a text field in a dialog only on a small screen (LinkScreensTest).
    @Test @Config(qualifiers = "+w320dp-h640dp-mdpi")
    fun aBadBridgeLineIsAnnounced() {
        val port = LinkScreensTest.FakePort(LinkSettings(on = true, name = "Matt")).apply { ready = true }
        rule.show { BridgesScreen(port, log.actions, SnackbarHostState()) {} }
        waitFor("Tor")
        val own = s(R.string.link_bridges_own)
        rule.scrollToText(own)
        rule.onRow(own).performClick()
        waitSays(s(R.string.link_bridges_own_help))
        rule.onNode(hasSetTextAction()).performTextInput("obfs4 not a bridge\nControlPort 9051")
        val bad = s(R.string.link_bridges_own_bad)
        waitSays(bad)
        val live = rule.onAllNodes(LinkTalkBack.says(bad) and LinkTalkBack.polite).fetchSemanticsNodes().isNotEmpty()
        val error = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().any { it.config.getOrNull(SemanticsProperties.Error)?.contains(bad) == true }
        assertTrue("'$bad' comes unannounced: neither a polite live region nor the field's error", live || error)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = PHONE)
class LinkTalkBackTest : LinkTalkBackRows() {
    override val decline = "Decline"
    override val unblock = "Unblock"
    override val lang = "en"
    override val samWords = "the photos from Saturday"
    override val alexWords = "the map of the lake"
}

/** What the rows read and the ports they read it over. */
internal object LinkTalkBack {
    val sam = Person(UUID.randomUUID().toString(), "Sam Tremblay")
    val alex = Person(UUID.randomUUID().toString(), "Alex Roy")
    val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasClickAction()
    val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
    val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
    val bar = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
    val hidden = SemanticsMatcher("hidden from TalkBack") { n -> n.config.any { it.key.name == "HideFromAccessibility" || it.key.name == "InvisibleToUser" } }

    /** What TalkBack reads for a node: its content description and its text. */
    fun spoken(n: SemanticsNode): String =
        (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")

    fun says(text: String) = SemanticsMatcher("says '$text'") { spoken(it).contains(text) }

    /** "1 2 3 4 5, 6 7 8 9 0, …": each digit apart, the groups of five by commas. */
    fun digitsApart(digits: String) = digits.chunked(5).joinToString(", ") { g -> g.toList().joinToString(" ") }

    /** The stop holding a card's words also holds its summary and its "their words" line: the person's name twice. */
    fun assertOneStop(nodes: List<SemanticsNode>, words: String, name: String) {
        assertTrue("nothing says '$words'", nodes.isNotEmpty())
        for (n in nodes) {
            val said = spoken(n)
            assertTrue("'$words' is a stop of its own, apart from its summary and its their-words line: '$said'", Regex(Regex.escape(name)).findAll(said).count() >= 2)
        }
    }

    fun assertButtonsSayWhose(labels: List<String>, no: String) {
        assertEquals("two buttons sound alike: $labels", labels.size, labels.toSet().size)
        val declines = labels.filter { no in it }
        assertEquals("two cards, two $no buttons: $labels", 2, declines.size)
        assertTrue("each $no names its person: $declines", declines.any { "Sam" in it } && declines.any { "Alex" in it })
    }

    /** Sam and Alex each asking for a file, their words in the card. */
    fun requestsPort(lang: String, samWords: String, alexWords: String): LinkPort {
        val s = LinkScreensTest.view(person = sam.id, claimed = "Sam")
        val a = LinkScreensTest.view(person = alex.id, claimed = "Alex")
        val at = 1_792_000_800L
        val base = LinkScreensTest.FakePort(LinkSettings(on = true, name = "Matt")).apply { ready = true; people = listOf(sam, alex); views = listOf(s, a) }
        return object : LinkPort by base {
            override fun desk() = DeskView(listOf(
                DeskCard("c1", s.id, at, DeskYes.SEND_FILE, LinkRequest.of(FileAsk(samWords), at, lang)),
                DeskCard("c2", a.id, at + 60, DeskYes.SEND_FILE, LinkRequest.of(FileAsk(alexWords), at + 60, lang))), emptyList(), emptyList(), emptyMap())
        }
    }

    fun blockedPort(): LinkPort {
        val base = LinkScreensTest.FakePort(LinkSettings(on = true, name = "Matt")).apply { ready = true }
        return object : LinkPort by base {
            override fun blocked() = listOf(BlockedView(LinkIds.newId(), "Sam", 1_790_000_000L), BlockedView(LinkIds.newId(), "Alex", 1_790_000_100L))
        }
    }

    /** Your code is sent; their Robot's answer waits on [answer], then comes as no pairing (it failed). */
    class WaitingPort(base: LinkPort = LinkScreensTest.FakePort(LinkSettings(on = true, name = "Matt")).apply { ready = true; people = listOf(sam) }) : LinkPort by base {
        val pairing: String = LinkIds.newId()
        val answer = CountDownLatch(1)
        @Volatile var sent = false
        override fun useCode(text: String, form: PairCodeForm, mode: LinkMode): UsedCodeReply { sent = true; return UsedCodeReply(UseCodeResult.SENT, pairing) }
        override fun pairings(): List<PairingView> { if (sent) answer.await(); return emptyList() }
    }
}
