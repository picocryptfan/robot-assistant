// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import android.content.res.Configuration
import android.view.WindowInsetsController
import androidx.core.view.WindowCompat
import app.heyrobot.assistant.car.CarModeActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * polish-car-1-test round d, F2 (check-polish-car-1): on a light-theme phone the dark car screen's status and
 * navigation bars are dark style: light clock, battery and notification icons, and no light contrast scrim. Read through
 * the window's insets controller (what the system draws from), not only the decor view. Fails at df5fec550:
 * enableEdgeToEdge's default SystemBarStyle.auto follows the phone's light theme.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CarScreenDarkBarsTest {
    @get:Rule(order = -2) val timeout = CarDrive.timeLimit()
    @get:Rule(order = -1) val drive = CarDrive.on()

    private fun barsAreDark(where: String) {
        val night = CarDrive.app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        assertNotEquals("$where: the phone is in light theme", Configuration.UI_MODE_NIGHT_YES, night)
        val car = Robolectric.buildActivity(CarModeActivity::class.java).setup()
        try {
            val w = car.get().window
            val raw = w.insetsController!!.systemBarsAppearance
            assertEquals("$where: status bar icons are light (no APPEARANCE_LIGHT_STATUS_BARS)", 0, raw and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
            assertEquals("$where: navigation bar icons are light (no APPEARANCE_LIGHT_NAVIGATION_BARS)", 0, raw and WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
            val c = WindowCompat.getInsetsController(w, w.decorView)
            assertFalse("$where: status bar is dark style", c.isAppearanceLightStatusBars)
            assertFalse("$where: navigation bar is dark style", c.isAppearanceLightNavigationBars)
            assertFalse("$where: no light contrast scrim over 3-button navigation", w.isNavigationBarContrastEnforced)
        } finally { runCatching { car.pause().stop().destroy() } }
    }

    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    @Test fun lightThemePhoneCarScreenBarsAreDarkStyle() = barsAreDark("portrait")

    @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    @Test fun lightThemePhoneCarScreenBarsAreDarkStyleInFrench() = barsAreDark("portrait, French")

    @Config(qualifiers = "w914dp-h359dp-land-xhdpi")
    @Test fun lightThemePhoneCarScreenBarsAreDarkStyleInLandscape() = barsAreDark("landscape")

    @Config(qualifiers = "fr-rCA-w914dp-h359dp-land-xhdpi")
    @Test fun lightThemePhoneCarScreenBarsAreDarkStyleInLandscapeFrench() = barsAreDark("landscape, French")
}
