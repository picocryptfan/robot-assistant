// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import app.heyrobot.core.car.CarInfo
import app.heyrobot.core.car.CarLarge
import app.heyrobot.core.car.CarLayout
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.textFitProblems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
private const val WIDE_FR = "fr-rCA-w914dp-h359dp-xhdpi"
private const val SPLIT_34 = "w411dp-h240dp-xhdpi"
private const val SPLIT_34_FR = "fr-rCA-w411dp-h240dp-xhdpi"

/** polish-car-2 C-2.2 and TB-1 T-2, T-5: a card's question is heard as it comes, and Yes and Cancel are told apart at a glance. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class CarPolish2AnswersTest {
    // Outermost, on Robolectric's main thread (FeedbackScreenTest): a frame that never comes fails in a minute.
    @get:Rule(order = -2) val timeout = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }
    @get:Rule val rule = createComposeRule()

    private val actions = CarScreenActions(
        talk = {}, apps = {}, settings = {}, fourth = {}, maps = {}, openMusic = {}, yes = {}, cancel = {},
        closeSheet = {}, pick = { _, _ -> }, addApps = {},
    )
    private val song = CarMusicUi("Radio app", "Harvest Moon", playing = true, artist = "Neil Young")
    private val small = CarLayout(large = CarLarge.MAP, info = CarInfo.MEDIA)
    private var view: View? = null
    private fun draw(s: CarScreenState) { rule.show { view = LocalView.current; CarModeScreen(s, actions) } }
    private fun asking(q: String, yes: String? = null, tapOnly: Boolean = false, beside: Boolean = false, layout: CarLayout = small) =
        CarScreenState(music = song, layout = layout, beside = beside, turn = CarTurnUi(ask = CarAskUi(q, yes = yes, tapOnly = tapOnly)))

    /**
     * A button's fill: the colour most of its pixels have. captureToImage's 2 s redraw wait times out on the car screen
     * (as for Talk in CarPolish2TalkTest), so the view is drawn into a bitmap and the button cropped by its bounds.
     */
    private fun fill(name: String): Int {
        rule.waitForIdle()
        val v = view!!
        val whole = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); v.draw(Canvas(it)) }
        val b = rule.onNodeWithContentDescription(name).fetchSemanticsNode().boundsInRoot
        val l = b.left.toInt().coerceAtLeast(0)
        val t = b.top.toInt().coerceAtLeast(0)
        val w = b.right.toInt().coerceAtMost(whole.width) - l
        val h = b.bottom.toInt().coerceAtMost(whole.height) - t
        assertTrue("$name is on the screen: $b in ${whole.width}x${whole.height}", w > 0 && h > 0)
        val px = IntArray(w * h).also { whole.getPixels(it, 0, w, l, t, w, h) }
        return px.toList().groupingBy { it }.eachCount().maxBy { it.value }.key
    }

    // C-2.2: Yes (with its tick) and Cancel (with its X) don't share one fill. Fails on the base at assertNotEquals:
    // both are PanelButton in surfaceContainerHighest.
    @Test fun yesAndCancelLookDifferent() = fillsDiffer(asking("Send 'On my way' to Sam?"), "Yes", "Cancel")
    // C-2.2 in French. Fails on the base as above.
    @Test @Config(qualifiers = FR) fun yesAndCancelLookDifferentFrench() = fillsDiffer(asking("Envoyer « J’arrive » à Sam ?"), "Oui", "Annuler")
    // C-2.2 on a card only a tap answers (Approve). Fails on the base as above.
    @Test fun approveAndCancelLookDifferent() = fillsDiffer(asking("Share your place with Sam?", tapOnly = true), "Approve", "Cancel")
    // C-2.2 beside the map. Fails on the base as above.
    @Test @Config(qualifiers = HALF) fun yesAndCancelLookDifferentBesideTheMap() = fillsDiffer(asking("Send 'On my way' to Sam?", beside = true), "Yes", "Cancel")
    // C-2.2 on its side in French, Approve. Fails on the base as above.
    @Test @Config(qualifiers = WIDE_FR) fun approveAndCancelLookDifferentOnItsSideFrench() = fillsDiffer(asking("Partager ta position avec Sam ?", tapOnly = true), "Approuver", "Annuler")

    private fun fillsDiffer(s: CarScreenState, yes: String, cancel: String) {
        draw(s)
        assertNotEquals("$yes has the same main fill as $cancel", fill(yes), fill(cancel))
    }

    // C-2.2: in the short split (SPLIT_34) Yes and Cancel are the same width, each at least 72 dp, and "Approve" shows
    // whole or as the icon alone. Fails on the base at the width assertEquals: Yes is fixed at 96 dp and Cancel at 112 dp.
    @Test @Config(qualifiers = SPLIT_34) fun inTheShortSplitApproveAndCancelAreTheSameWidth() = sameWidth("Approve", "Cancel")
    // C-2.2 in French (« Approuver », « Annuler »). Fails on the base as above.
    @Test @Config(qualifiers = SPLIT_34_FR) fun inTheShortSplitApproveAndCancelAreTheSameWidthFrench() = sameWidth("Approuver", "Annuler")

    private fun sameWidth(yes: String, cancel: String) {
        draw(CarScreenState(music = song, beside = true, turn = CarTurnUi(ask = CarAskUi("Share your place with Sam?", tapOnly = true))))
        val y = rule.onNodeWithContentDescription(yes).getUnclippedBoundsInRoot()
        val c = rule.onNodeWithContentDescription(cancel).getUnclippedBoundsInRoot()
        assertEquals("$yes $y, $cancel $c", (c.right - c.left).value, (y.right - y.left).value, 1f)
        assertTrue("$yes $y, $cancel $c", minOf(y.right - y.left, y.bottom - y.top, c.right - c.left, c.bottom - c.top) >= 72.dp)
        val cut = rule.textFitProblems().filter { it.startsWith("'$yes'") || it.startsWith("'$cancel'") }
        assertTrue("$cut", cut.isEmpty())
    }

    // T-5 (finding 11): at 200 % font, Yes and Cancel grow so their words show whole, or show the icon alone with the name
    // kept for TalkBack. Fails on the base at the cut assertion: the fixed height(Target) clips "Send it now"'s two lines.
    @Test @Config(qualifiers = PHONE, fontScale = 2f) fun atTheLargestFontYesAndCancelAreWhole() = largeFont("Send it now", "Cancel")
    // T-5 in French (« Tout envoyer », « Annuler »; « Envoie-le » fits one line on the base). Fails on the base as above.
    @Test @Config(qualifiers = FR, fontScale = 2f) fun atTheLargestFontYesAndCancelAreWholeFrench() = largeFont("Tout envoyer", "Annuler")
    // T-5 in the short split: « Approuver » at 200 % in a 96 dp Yes. Fails on the base at the cut assertion.
    @Test @Config(qualifiers = SPLIT_34_FR, fontScale = 2f) fun atTheLargestFontInTheShortSplitApproveIsWholeFrench() = largeFont(null, "Annuler", split = true, yesName = "Approuver")

    private fun largeFont(yes: String?, cancel: String, split: Boolean = false, yesName: String = yes!!) {
        // The short split as CarLayoutScreenTest draws it: the default layout beside the map.
        draw(CarScreenState(music = song, layout = if (split) CarLayout() else small, beside = split, turn = CarTurnUi(ask = CarAskUi("Send 'On my way' to Sam?", yes = yes, tapOnly = split))))
        val cut = rule.textFitProblems().filter { it.startsWith("'$yesName'") || it.startsWith("'$cancel'") }
        assertTrue("cut at 200 %: $cut", cut.isEmpty())
        for (name in listOf(yesName, cancel)) {
            val b = rule.onNodeWithContentDescription(name).getUnclippedBoundsInRoot()
            assertTrue("$name $b", b.bottom - b.top >= 72.dp && b.right - b.left >= 72.dp)
        }
    }

    // T-2 (finding 2): a card arriving is one polite live node holding the question, so TalkBack says it without moving
    // focus, and Yes then Cancel come after it. Fails on the base at the LiveRegion assertEquals: AskWords isn't live.
    @Test fun aCardArrivingIsSaidAsItComes() = cardLive("Call Marie Martin?", "Yes", "Cancel")
    // T-2 in French. Fails on the base as above.
    @Test @Config(qualifiers = FR) fun aCardArrivingIsSaidAsItComesFrench() = cardLive("Appeler Marie Martin ?", "Oui", "Annuler")
    // T-2 beside the map, where Yes and Cancel sit beside the question. Fails on the base as above.
    @Test @Config(qualifiers = SPLIT_34) fun aCardArrivingIsSaidAsItComesInTheShortSplit() = cardLive("Call Marie Martin?", "Yes", "Cancel", beside = true)

    private fun cardLive(q: String, yes: String, cancel: String, beside: Boolean = false) {
        var s by mutableStateOf(CarScreenState(music = song, layout = if (beside) CarLayout() else small, beside = beside))
        rule.show { CarModeScreen(s, actions) }
        s = s.copy(turn = CarTurnUi(ask = CarAskUi(q)))
        rule.waitForIdle()
        val question = rule.onAllNodes(hasText(q, substring = true)).fetchSemanticsNodes()
        assertEquals("nodes holding the question", 1, question.size)
        assertEquals("the question's live region", LiveRegionMode.Polite, question.single().config.getOrNull(SemanticsProperties.LiveRegion))
        val order = rule.onAllNodes(hasText(q, substring = true) or hasContentDescription(yes) or hasContentDescription(cancel)).fetchSemanticsNodes().map { it.id }
        val ids = listOf(question.single().id, rule.onNodeWithContentDescription(yes).fetchSemanticsNode().id, rule.onNodeWithContentDescription(cancel).fetchSemanticsNode().id)
        assertEquals("question, then Yes, then Cancel", ids, order)
    }
}
