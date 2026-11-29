// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import app.heyrobot.core.car.CarInfo
import app.heyrobot.core.car.CarLarge
import app.heyrobot.core.car.CarLayout
import app.heyrobot.core.car.CarMessageLine
import app.heyrobot.core.car.CarMessagesNow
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

/** polish-car-2 C-2.3 and TB-1 T-3, T-4: the media buttons stay put through a turn; TalkBack hears the song and the whole message. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class CarPolish2MediaTest {
    // Outermost, on Robolectric's main thread (FeedbackScreenTest): a frame that never comes fails in a minute.
    @get:Rule(order = -2) val timeout = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }
    @get:Rule val rule = createComposeRule()

    private val actions = CarScreenActions(
        talk = {}, apps = {}, settings = {}, fourth = {}, maps = {}, openMusic = {}, yes = {}, cancel = {},
        closeSheet = {}, pick = { _, _ -> }, addApps = {},
    )
    private val song = CarMusicUi("Radio app", "Harvest Moon", playing = true, artist = "Neil Young")
    private val small = CarLayout(large = CarLarge.MAP, info = CarInfo.MEDIA)
    private val big = CarLayout(large = CarLarge.MEDIA, info = CarInfo.DIRECTIONS)
    private fun draw(s: CarScreenState) { rule.show { CarModeScreen(s, actions) } }

    /** What TalkBack reads for a node: its description, else its text. */
    private fun spoken(n: SemanticsNode): String {
        val described = n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        return described.ifEmpty { n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } }.joinToString(" ")
    }

    /** A turn's lines in one language, and the media buttons' names. */
    private class Lines(val partial: String, val reply: String, val refusal: String, val buttons: List<String>)
    private val en = Lines("what time is", "It's 4:20 in the afternoon.", "That app is closed", listOf("Previous", "Pause", "Next"))
    private val fr = Lines("quelle heure est", "Il est 16 h 20.", "Cette appli est fermée", listOf("Précédent", "Pause", "Suivant"))

    // C-2.3: with the info panel on the media player, Previous, Pause and Next stay where they were while Robot listens,
    // while its reply shows and after a refusal. Fails on the base at the first assertEquals ("listening"): a turn takes
    // the slot before MediaSmall, so the three buttons are gone (null).
    @Test fun theMediaButtonsStayThroughATurn() = mediaStays(en)
    // C-2.3 in French. Fails on the base as above.
    @Test @Config(qualifiers = FR) fun theMediaButtonsStayThroughATurnFrench() = mediaStays(fr)
    // C-2.3 beside the map (HALF). Fails on the base as above.
    @Test @Config(qualifiers = HALF) fun theMediaButtonsStayBesideTheMap() = mediaStays(en, beside = true)
    // C-2.3 beside the map in French. Fails on the base as above.
    @Test @Config(qualifiers = HALF_FR) fun theMediaButtonsStayBesideTheMapFrench() = mediaStays(fr, beside = true)
    // C-2.3 on its side (WIDE). Fails on the base as above.
    @Test @Config(qualifiers = WIDE) fun theMediaButtonsStayOnItsSide() = mediaStays(en)
    // C-2.3 on its side in French. Fails on the base as above.
    @Test @Config(qualifiers = WIDE_FR) fun theMediaButtonsStayOnItsSideFrench() = mediaStays(fr)

    private fun mediaStays(l: Lines, beside: Boolean = false) {
        val before = CarScreenState(music = song, layout = small, beside = beside)
        var s by mutableStateOf(before)
        rule.show { CarModeScreen(s, actions) }
        fun where() = l.buttons.map { rule.onAllNodesWithContentDescription(it).fetchSemanticsNodes().singleOrNull()?.boundsInRoot }
        val placed = where()
        assertTrue("the media buttons before the turn: $placed", placed.all { it != null })
        for ((what, now) in listOf(
            "listening" to before.copy(turn = CarTurnUi(listening = true, words = l.partial)),
            "reply" to before.copy(turn = CarTurnUi(words = l.reply)),
            "refusal" to before.copy(said = l.refusal),
        )) {
            s = now
            rule.waitForIdle()
            assertEquals(what, placed, where())
        }
    }

    // T-3 (finding 4): Now playing's merged node says the song and the artist; "Open Radio app" is only its click label.
    // Fails on the base at the first assertTrue: its content description "Open Radio app" replaces both.
    @Test fun nowPlayingSaysTheSongAndTheArtist() = nowPlaying("Open Radio app")
    // T-3 in French (« Ouvrir Radio app »). Fails on the base as above.
    @Test @Config(qualifiers = FR) fun nowPlayingSaysTheSongAndTheArtistFrench() = nowPlaying("Ouvrir Radio app")

    private fun nowPlaying(open: String) {
        draw(CarScreenState(music = song, layout = big))
        val node = rule.onNode(SemanticsMatcher("click label '$open'") { it.config.getOrNull(SemanticsActions.OnClick)?.label == open }).fetchSemanticsNode()
        val said = spoken(node)
        assertTrue("TalkBack says '$said'", "Harvest Moon" in said && "Neil Young" in said)
        assertTrue("TalkBack says '$said'", open !in said)
    }

    private val longEn = "Running ten minutes late because the bridge is closed, so I'll take the long way round by the harbour " +
        "and meet you at the rink after the warm-up. Keep my skates in the car please, and grab a coffee for Sam."
    private val longFr = "J’ai dix minutes de retard parce que le pont est fermé, alors je fais le grand tour par le port " +
        "et je te rejoins à l’aréna après l’échauffement. Garde mes patins dans l’auto, et prends un café pour Sam."

    // T-4 (finding 5): the latest message is one stop holding who and the whole text, uncut, though the screen shows it
    // cut. Fails on the base at the assertTrue: who and text are two nodes, and the text node holds cutToFit's cut.
    @Test fun aMessageIsOneStopWithItsWholeText() = message(longEn)
    // T-4 in French. Fails on the base as above.
    @Test @Config(qualifiers = FR) fun aMessageIsOneStopWithItsWholeTextFrench() = message(longFr)
    // T-4 beside the map, where the line has less room. Fails on the base as above.
    @Test @Config(qualifiers = HALF) fun aMessageIsOneStopWithItsWholeTextBesideTheMap() = message(longEn, beside = true)

    private fun message(text: String, beside: Boolean = false) {
        val messages = CarMessagesNow(CarMessagesNow.State.SHOWN, listOf(CarMessageLine("Marie", text)))
        draw(CarScreenState(music = song, layout = CarLayout(large = CarLarge.MAP, info = CarInfo.LATEST_MESSAGE), beside = beside, messages = messages))
        val stops = rule.onAllNodes(hasText("Marie", substring = true) or hasContentDescription("Marie", substring = true)).fetchSemanticsNodes().map { spoken(it) }
        assertTrue("TalkBack's stops: $stops", stops.any { "Marie" in it && text in it })
    }
}
