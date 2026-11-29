// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import android.content.Intent
import android.view.WindowManager
import app.heyrobot.assistant.car.CarModeActivity
import app.heyrobot.assistant.car.CarModeController
import app.heyrobot.core.car.CarPhase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** polish-car-1, C-1.1 and C-1.2: the car screen comes up when you unlock, and stays on while the phone charges. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarScreenThereTest {
    @get:Rule val timeout = CarDrive.timeLimit()

    @After fun clean() = CarDrive.end()

    // C-1.1: fails on the base: ShowCarScreen is dropped while the screen is dark, and the unlock only ticks and sends Unlocked.
    @Test fun carModeOnWithTheScreenOffOpensTheCarScreenWhenIUnlock() {
        CarDrive.saved("{}")
        CarDrive.screen(false)
        CarDrive.start()
        assertEquals(CarPhase.ACTIVE, CarModeController.state.phase)
        assertEquals("nothing opens over a dark screen", 0, CarDrive.carScreensStarted())
        CarDrive.screen(true)
        CarDrive.send(Intent.ACTION_SCREEN_ON)
        CarDrive.send(Intent.ACTION_USER_PRESENT)
        assertEquals("my unlock opens the car screen, once", 1, CarDrive.carScreensStarted())
    }

    // C-1.2 (the user's yes, question 1): fails on the base: a saved false (1.4's untouched default) stays off, so charging leaves the screen to time out.
    @Test fun whileChargingTheCarScreenStaysOnAndUnpluggedItTimesOut() {
        CarDrive.saved("""{"keepScreenOn":false}""")
        CarDrive.power(false)
        CarDrive.screen(true)
        CarDrive.start()
        val car = Robolectric.buildActivity(CarModeActivity::class.java).setup()
        val keptOn = { car.get().window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0 }
        assertFalse("unplugged: the screen times out as usual", keptOn())
        CarDrive.power(true)
        assertTrue("charging: the car screen stays on", keptOn())
        CarDrive.power(false)
        assertFalse("unplugged again: it times out as usual", keptOn())
        car.pause().stop().destroy()
    }
}
