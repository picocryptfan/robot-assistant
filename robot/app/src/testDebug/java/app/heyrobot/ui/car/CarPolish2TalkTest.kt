// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import app.heyrobot.assistant.Notice
import app.heyrobot.assistant.PanelState
import app.heyrobot.assistant.Phase
import app.heyrobot.assistant.UiTurn
import app.heyrobot.assistant.car.CarTurnLines
import app.heyrobot.core.TurnRole
import app.heyrobot.core.car.CarInfo
import app.heyrobot.core.car.CarLarge
import app.heyrobot.core.car.CarLayout
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.internal.TimeLimitedStatement

private const val FR = "fr-rCA-w411dp-h891dp-xhdpi"
private const val HALF = "w411dp-h420dp-xhdpi"
private const val HALF_FR = "fr-rCA-w411dp-h420dp-xhdpi"
private const val WIDE = "w914dp-h359dp-xhdpi"
private const val WIDE_FR = "fr-rCA-w914dp-h359dp-xhdpi"

/**
 * polish-car-2 C-2.1 and TB-1 T-1: a glance at Talk, or TalkBack on it, tells listening, working, speaking and a problem
 * apart. The turn comes from CarTurnLines.of(PanelState), as CarModeActivity builds it, so the phase reaches the screen.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class CarPolish2TalkTest {
    // Outermost, on Robolectric's main thread (FeedbackScreenTest): a frame that never comes fails in a minute.
    @get:Rule(order = -2) val timeout = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }
    @get:Rule val rule = createComposeRule()

    private var onTalk: () -> Unit = {}
    private val actions = CarScreenActions(
        talk = { onTalk() }, apps = {}, settings = {}, fourth = {}, maps = {}, openMusic = {}, yes = {}, cancel = {},
        closeSheet = {}, pick = { _, _ -> }, addApps = {},
    )
    private val song = CarMusicUi("Radio app", "Harvest Moon", playing = true, artist = "Neil Young")
    private val small = CarLayout(large = CarLarge.MAP, info = CarInfo.MEDIA)

    /** One turn's words in one language: what streams while you speak, what you asked, Robot's answer, a problem. */
    private class Words(val partial: String, val asked: String, val answer: String, val problem: String)
    private val en = Words("what's the weather", "what's the weather in Halifax", "It's 12 degrees in Halifax with light rain.", "I can't reach the weather right now.")
    private val fr = Words("quel temps fait", "quel temps fait-il à Halifax", "Il fait 12 degrés à Halifax, avec un peu de pluie.", "Je ne peux pas joindre la météo pour l’instant.")

    private fun turn(phase: Phase, partial: String = "", turns: List<UiTurn> = emptyList(), notice: Notice? = null) =
        CarTurnLines.of(PanelState("c", turns, phase, partial = partial, notice = notice))?.ui
    private fun asked(w: Words) = UiTurn("u", TurnRole.USER, w.asked)
    private fun answered(w: Words) = UiTurn("a", TurnRole.ASSISTANT, w.answer)
    private fun listening(w: Words) = turn(Phase.LISTENING, partial = w.partial)
    private fun working(w: Words) = turn(Phase.THINKING, turns = listOf(asked(w)))
    private fun speaking(w: Words) = turn(Phase.SPEAKING, turns = listOf(asked(w), answered(w)))
    private fun problem(w: Words) = turn(Phase.IDLE, notice = Notice(w.problem))

    /** What TalkBack reads for a node: its description, else its text, then its state. */
    private fun spoken(n: SemanticsNode): String {
        val described = n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        val text = n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
        return (described.ifEmpty { text } + listOfNotNull(n.config.getOrNull(SemanticsProperties.StateDescription))).joinToString(" ")
    }

    // T-1 (finding 1): Talk keeps its name; its state and one polite live node say listening, working, speaking; while
    // Robot speaks a tap stops it. Fails on the base at the first Talk lookup after the tap: the label swaps to "Listening…".
    @Test fun talkKeepsItsNameAndSaysWhatRobotIsDoing() = talkSays(en, "Talk", "Listening…", "Stop")
    // T-1 in French (tu): « Parler », « À l’écoute… », « Arrêter ». Fails on the base as above: the label becomes « À l’écoute… ».
    @Test @Config(qualifiers = FR) fun talkKeepsItsNameAndSaysWhatRobotIsDoingFrench() = talkSays(fr, "Parler", "À l’écoute…", "Arrêter")

    private fun talkSays(w: Words, talk: String, listeningWord: String, stop: String) {
        var now by mutableStateOf<CarTurnUi?>(null)
        onTalk = { now = listening(w) }
        rule.show { CarModeScreen(CarScreenState(music = song, layout = small, turn = now), actions) }
        assertTrue("idle Talk has no state", SemanticsProperties.StateDescription !in rule.onNodeWithContentDescription(talk).fetchSemanticsNode().config)
        rule.onNodeWithContentDescription(talk).performClick()
        rule.waitForIdle()
        val heard = rule.onNodeWithContentDescription(talk).fetchSemanticsNode()
        assertEquals("listening state", listeningWord, heard.config.getOrNull(SemanticsProperties.StateDescription))
        liveSays(listeningWord, w.partial)

        now = working(w)
        rule.waitForIdle()
        val work = rule.onNodeWithContentDescription(talk).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        assertTrue("working state '$work'", work != null && work != listeningWord && w.asked !in work)
        liveSays(work!!, w.asked)

        now = speaking(w)
        rule.waitForIdle()
        val node = rule.onNodeWithContentDescription(talk).fetchSemanticsNode()
        val speak = node.config.getOrNull(SemanticsProperties.StateDescription)
        assertTrue("speaking state '$speak'", speak != null && speak != listeningWord && speak != work && w.answer !in speak)
        liveSays(speak!!, w.answer)
        assertEquals("Talk's click label while Robot speaks", stop, node.config[SemanticsActions.OnClick].label)
    }

    /** One polite live node on the screen, saying the state and never the streamed words. */
    private fun liveSays(state: String, streamed: String) {
        val live = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)).fetchSemanticsNodes()
        assertEquals("polite live nodes: ${live.map { spoken(it) }}", 1, live.size)
        val said = spoken(live.single())
        assertTrue("live node says '$said'", state in said && streamed !in said)
    }

    // C-2.1: at a glance, Talk looks different idle, listening, working, speaking (Stop) and after a problem, each from
    // the others. Fails on the base at "Talk looks the same": Tile's fill and mic depend only on `accent`, so all five match.
    @Test fun talkShowsEachPhase() = talkMarks(en)
    // C-2.1 in French. Fails on the base as above.
    @Test @Config(qualifiers = FR) fun talkShowsEachPhaseFrench() = talkMarks(fr)
    // C-2.1 beside the map (HALF). Fails on the base as above.
    @Test @Config(qualifiers = HALF) fun talkShowsEachPhaseBesideTheMap() = talkMarks(en, beside = true)
    // C-2.1 beside the map in French. Fails on the base as above.
    @Test @Config(qualifiers = HALF_FR) fun talkShowsEachPhaseBesideTheMapFrench() = talkMarks(fr, beside = true)
    // C-2.1 on its side (WIDE). Fails on the base as above.
    @Test @Config(qualifiers = WIDE) fun talkShowsEachPhaseOnItsSide() = talkMarks(en)
    // C-2.1 on its side in French. Fails on the base as above.
    @Test @Config(qualifiers = WIDE_FR) fun talkShowsEachPhaseOnItsSideFrench() = talkMarks(fr)

    private val talkNames = setOf("Talk", "Listening…", "Parler", "À l’écoute…")
    private val talkTile = SemanticsMatcher("the Talk tile") { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it in talkNames } == true }
    private var view: View? = null
    /** The Talk tile's pixels. captureToImage's 2 s redraw wait times out on this screen (polish-car-1's C-1.3 too), so the view is drawn into a bitmap. */
    private fun talkPixels(): IntArray {
        rule.waitForIdle()
        val v = view!!
        val whole = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); v.draw(Canvas(it)) }
        val b = rule.onNode(talkTile).fetchSemanticsNode().boundsInRoot
        val l = b.left.toInt().coerceAtLeast(0)
        val t = b.top.toInt().coerceAtLeast(0)
        val w = b.right.toInt().coerceAtMost(whole.width) - l
        val h = b.bottom.toInt().coerceAtMost(whole.height) - t
        assertTrue("the Talk tile is on the screen: $b in ${whole.width}x${whole.height}", w > 0 && h > 0)
        return IntArray(w * h).also { whole.getPixels(it, 0, w, l, t, w, h) }
    }

    private fun talkMarks(w: Words, beside: Boolean = false) {
        var now by mutableStateOf<CarTurnUi?>(null)
        rule.show { view = LocalView.current; CarModeScreen(CarScreenState(music = song, layout = small, beside = beside, turn = now), actions) }
        val looks = linkedMapOf<String, IntArray>("idle" to talkPixels())
        for ((name, t) in listOf("listening" to listening(w), "working" to working(w), "speaking" to speaking(w), "problem" to problem(w))) {
            now = t
            rule.waitForIdle()
            looks[name] = talkPixels()
        }
        val names = looks.keys.toList()
        val same = names.flatMap { a -> names.filter { it > a && looks.getValue(a).contentEquals(looks.getValue(it)) }.map { "$a = $it" } }
        assertTrue("Talk looks the same: $same", same.isEmpty())
    }

    // C-2.1: while Robot works, your words show in onSurfaceVariant; its reply in onSurface. Fails on the base at the
    // first assertEquals: TurnLines draws every line in onSurface.
    @Test fun yourWordsAreSofterThanRobotsReply() = wordsColours(en)
    // C-2.1 in French. Fails on the base as above.
    @Test @Config(qualifiers = FR) fun yourWordsAreSofterThanRobotsReplyFrench() = wordsColours(fr)
    // C-2.1 beside the map. Fails on the base as above.
    @Test @Config(qualifiers = HALF) fun yourWordsAreSofterBesideTheMap() = wordsColours(en, beside = true)
    // C-2.1 on its side in French. Fails on the base as above.
    @Test @Config(qualifiers = WIDE_FR) fun yourWordsAreSofterOnItsSideFrench() = wordsColours(fr)

    private fun colourOf(text: String): Color {
        val layouts = ArrayList<TextLayoutResult>()
        rule.onNode(hasText(text.take(12), substring = true), useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.first().layoutInput.style.color
    }

    private fun wordsColours(w: Words, beside: Boolean = false) {
        var colours: ColorScheme? = null
        var now by mutableStateOf(working(w))
        rule.show { colours = MaterialTheme.colorScheme; CarModeScreen(CarScreenState(music = song, layout = small, beside = beside, turn = now), actions) }
        assertEquals("your words while Robot works", colours!!.onSurfaceVariant, colourOf(w.asked))
        now = speaking(w)
        rule.waitForIdle()
        assertEquals("Robot's reply", colours!!.onSurface, colourOf(w.answer))
    }
}
