// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import app.heyrobot.assistant.car.CarModeActivity
import app.heyrobot.ui.testing.PHONE
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** polish-car-1, C-1.3: a phone in light theme still gets a dark car screen. Robolectric's phone is in light theme unless a test says night. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class CarScreenDarkTest {
    @get:Rule(order = -2) val timeout = CarDrive.timeLimit()
    @get:Rule(order = -1) val drive = CarDrive.on()

    // C-1.3: fails on the base: CarModeActivity calls RobotTheme with no dark, so the car screen follows the phone's light theme.
    // The compose rule timed out before its capture on this screen, so it opens as the C-1.2 test does and is drawn into a bitmap.
    @Test fun aPhoneInLightThemeStillGetsADarkCarScreen() {
        val car = Robolectric.buildActivity(CarModeActivity::class.java).setup()
        try {
            val l = mostlyLuminance(CarDrive.drawn(car.get()))
            assertTrue("most of the car screen is dark: luminance $l, under 0.05", l < 0.05f)
        } finally { runCatching { car.pause().stop().destroy() } }
    }
}
