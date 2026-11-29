// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.heyrobot.core.car.CarInfo
import app.heyrobot.core.car.CarLayout
import app.heyrobot.core.car.CarWidget
import app.heyrobot.core.everyday.MusicApp
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.shot
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.assertNoTouchProblems
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Bitmap
import app.heyrobot.core.car.CarLarge
import app.heyrobot.ui.car.CarNextTurn
import app.heyrobot.ui.car.CarPlaces

private const val HALF = "w411dp-h420dp-xhdpi"
private const val HALF_FR = "fr-rCA-w411dp-h420dp-xhdpi"

/**
 * The bottom screen's widget (docs/plans/car-screens-plan.md): a stand-in widget above the buttons, the swap to the media
 * player and back, a turn over it, the media player over the lock screen, and every target big at 200% font.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = HALF)
class CarSlotScreenTest {
    @get:Rule val rule = createComposeRule()
    private val calls = ArrayList<String>()
    private val stand = "Stand-in widget" // l10n: not text (a test's stand-in)
    private val actions = CarScreenActions(swapBottom = { calls += "swap" }, gas = { calls += "gas" }, home = { calls += "home" }, widget = { m, shown ->
        if (shown) Box(m.background(Color(0xFF2E5E4E))) { Text(stand, color = Color.White) } else calls += "hidden"
    })
    private val radio = CarWidget(MusicApp("org.example.radio", "a".repeat(64), "Radio"), "org.example.radio.NowPlaying", 7)
    private val split = CarScreenState(music = CarMusicUi("Radio app", "Harvest Moon", playing = true, artist = "Neil Young"),
        beside = true, layout = CarLayout(info = CarInfo.WIDGET, widget = radio))

    private fun draw(s: CarScreenState) = rule.show { CarModeScreen(s, actions) }

    @Test fun theWidgetShowsWithItsSwap() {
        draw(split)
        rule.onNodeWithText(stand).assertExists()
        rule.onNodeWithContentDescription("Media player").performClick()
        assertEquals(listOf("swap"), calls)
        rule.shot("car_slot_widget")
        rule.assertNoTouchProblems()
    }

    @Test @Config(qualifiers = HALF_FR) fun theSwapIsInFrench() {
        draw(split)
        rule.onNodeWithContentDescription("Lecteur multimédia").assertExists()
    }

    // The widget's side has no words of its own (its button is an icon), so the French shot is the swapped side.
    @Test @Config(qualifiers = HALF_FR) fun theSwappedSideIsInFrench() {
        draw(split.copy(swapped = true))
        rule.onNodeWithContentDescription("Précédent").assertExists()
        rule.onNodeWithContentDescription("Radio").assertExists()
        rule.shot("car_slot_widget_fr")
    }

    @Test fun swappedShowsTheMediaPlayerAndTheWidgetsApp() {
        draw(split.copy(swapped = true))
        rule.onNodeWithText(stand).assertDoesNotExist()
        rule.onNodeWithText("Harvest Moon").assertExists()
        rule.onNodeWithContentDescription("Radio").assertExists()
        rule.assertNoTouchProblems()
    }

    @Test fun aTurnTakesTheSlotAndTheWidgetWaits() {
        draw(split.copy(turn = CarTurnUi(words = "What's the weather")))
        rule.onNodeWithText(stand).assertDoesNotExist()
        rule.onNodeWithText("What's the weather", substring = true).assertExists()
        assertEquals("hidden", calls.lastOrNull())
        rule.shot("car_slot_turn")
    }

    @Test fun lockedShowsTheMediaPlayerAndNoSwap() {
        draw(split.copy(widgetOff = true))
        rule.onNodeWithText(stand).assertDoesNotExist()
        rule.onNodeWithText("Harvest Moon").assertExists()
        rule.onNodeWithContentDescription("Radio").assertDoesNotExist()
    }

    @Test @Config(qualifiers = PHONE, fontScale = 2f) fun theLargestFontKeepsEveryTarget() {
        draw(split.copy(beside = false))
        rule.onNodeWithText(stand).assertExists()
        rule.shot("car_slot_large_font")
        rule.assertNoTouchProblems()
    }

    // car-directions-2: Directions' turn and places, and its swap with the media player.
    private val directions = CarScreenState(music = CarMusicUi("Radio app", "Harvest Moon", playing = true, artist = "Neil Young"),
        layout = CarLayout(large = CarLarge.MAP, info = CarInfo.DIRECTIONS))
    private fun arrow() = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
    private fun turn(street: String, arrow: Boolean = true) = directions.copy(nextTurn = CarNextTurn("190 m", street, true, if (arrow) arrow() else null))

    // car-directions-3 (review 1, 9): the lock screen check is the keyguard's, not the widget's; no street in the logs.
    @Test fun aPrivateTurnLockedWithNoWidgetShowsNoStreet() {
        draw(directions.copy(nextTurn = CarNextTurn("190 m", "Barrington St", false), locked = true))
        rule.onNodeWithText("190 m").assertDoesNotExist()
        rule.onNodeWithText("Barrington St").assertDoesNotExist()
    }

    @Test fun aPublicTurnShowsOverTheLockScreen() {
        draw(directions.copy(nextTurn = CarNextTurn("190 m", "Barrington St", true), locked = true))
        rule.onNodeWithText("190 m").assertExists()
    }

    @Test fun aTurnPrintsNoStreet() {
        org.junit.Assert.assertFalse("Barrington" in CarNextTurn("190 m", "Barrington St", true).toString())
    }

    @Test fun theTurnShowsItsArrowDistanceAndStreet() {
        draw(turn("Boulevard Albert Ier"))
        rule.onNodeWithText("190 m").assertExists()
        rule.onNodeWithText("Boulevard Albert Ier", substring = true).assertExists()
        rule.onNodeWithContentDescription("Next turn").assertExists()
        rule.onNodeWithText("Nearest gas").assertDoesNotExist()
        rule.shot("car_slot_directions_turn")
        rule.assertNoTouchProblems()
    }

    @Test fun aTurnWithNoArrow() {
        draw(turn("Avenue de Monte-Carlo", arrow = false))
        rule.onNodeWithContentDescription("Next turn").assertDoesNotExist()
        rule.onNodeWithText("190 m").assertExists()
        rule.shot("car_slot_directions_no_arrow")
    }

    @Test fun aLongStreetKeepsWholeWords() {
        draw(turn("Avenue de la Princesse Grace toward Boulevard du Larvotto and Monte-Carlo Beach"))
        rule.onNodeWithText("190 m").assertExists()
        rule.shot("car_slot_directions_long_street")
        rule.assertNoTouchProblems()
    }

    @Test @Config(qualifiers = PHONE, fontScale = 2f) fun theTurnAtTheLargestFont() {
        draw(turn("Boulevard Albert Ier"))
        rule.onNodeWithText("190 m").assertExists()
        rule.shot("car_slot_directions_large_font")
        rule.assertNoTouchProblems()
    }

    @Test @Config(qualifiers = HALF_FR) fun theTurnAndPlacesInFrench() {
        draw(directions.copy(places = CarPlaces(home = true, work = true)))
        rule.onNodeWithText("Domicile").performClick()
        rule.onNodeWithText("Travail").assertExists()
        rule.onNodeWithText("Essence").assertExists()
        rule.onNodeWithContentDescription("Lecteur multimédia").assertExists()
        assertEquals(listOf("home"), calls)
        rule.shot("car_slot_directions_places_fr")
        rule.assertNoTouchProblems()
    }

    @Test fun placesWithNoneSaved() {
        draw(directions)
        rule.onNodeWithText("Home").assertDoesNotExist()
        rule.onNodeWithText("Map").assertExists()
        rule.onNodeWithText("Nearest gas").performClick()
        assertEquals(listOf("gas"), calls)
        rule.shot("car_slot_directions_no_places")
        rule.assertNoTouchProblems()
    }

    @Test fun directionsSwapsToTheMediaPlayer() {
        draw(turn("Boulevard Albert Ier").copy(swapped = true))
        rule.onNodeWithText("Harvest Moon").assertExists()
        rule.onNodeWithText("190 m").assertDoesNotExist()
        rule.onNodeWithContentDescription("Directions").performClick()
        assertEquals(listOf("swap"), calls)
    }

    @Test fun noSwapWhilePhoneLockClosesYourMaps() {
        draw(turn("Boulevard Albert Ier").copy(mapsCloses = true))
        rule.onNodeWithText("Harvest Moon").assertExists()
        rule.onNodeWithText("190 m").assertDoesNotExist()
        rule.onNodeWithContentDescription("Directions").assertDoesNotExist()
    }
}
