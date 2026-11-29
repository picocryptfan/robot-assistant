// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import android.content.Intent
import app.heyrobot.assistant.car.CarModeActivity
import app.heyrobot.assistant.car.CarModeController
import app.heyrobot.core.car.CarInput
import app.heyrobot.core.car.CarPhase
import app.heyrobot.core.output.DeviceFamily
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.RememberedDevice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** polish-car-1-test round d: the car screen owed since a dark connect opens only while you drive, and only once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarScreenOwedTest {
    @get:Rule val timeout = CarDrive.timeLimit()

    @After fun clean() = CarDrive.end()

    private val car = RememberedDevice(7, DeviceRole.CAR, DeviceFamily.BLUETOOTH, "Test car")
    private fun now() = System.currentTimeMillis()
    private fun unlock() { CarDrive.screen(true); CarDrive.send(Intent.ACTION_SCREEN_ON); CarDrive.send(Intent.ACTION_USER_PRESENT) }
    private fun lock() { CarDrive.screen(false); CarDrive.send(Intent.ACTION_SCREEN_OFF) }
    private fun iClose(shown: org.robolectric.android.controller.ActivityController<CarModeActivity>) {
        shown.get().finish(); shown.pause().stop().destroy(); CarDrive.idle()
    }

    // F1 (check-polish-car-1): fails at df5fec550: the owed screen opens whenever `on`, and `on` covers ENDING too.
    @Test fun iParkWithTheScreenOffAndUnlockDuringTheEndGraceNoCarScreen() {
        CarDrive.saved("{}")
        CarDrive.screen(false)
        CarDrive.start()
        CarModeController.input(CarInput.CarSeen(car, now())); CarDrive.idle()
        assertEquals("the car connected with the phone in my pocket", CarPhase.ACTIVE, CarModeController.state.phase)
        assertEquals("driving with the car", 7, CarModeController.state.car)
        assertEquals("nothing opens over a dark screen", 0, CarDrive.carScreensStarted())
        CarModeController.input(CarInput.CarGone(car, now())); CarDrive.idle()
        assertEquals("I parked: the end grace", CarPhase.ENDING, CarModeController.state.phase)
        unlock()
        assertEquals("I unlock walking away from the car: no car screen", 0, CarDrive.carScreensStarted())
        lock(); unlock()
        assertEquals("nor at a second unlock in the grace", 0, CarDrive.carScreensStarted())
    }

    // The check's gap: a car screen I closed doesn't come back. Owed from a dark connect, opened at my unlock, then closed.
    @Test fun aCarScreenIClosedDoesNotComeBackAtTheNextUnlocks() {
        CarDrive.saved("{}")
        CarDrive.screen(false)
        CarDrive.start()
        unlock()
        assertEquals("my first unlock opens the owed car screen", 1, CarDrive.carScreensStarted())
        iClose(Robolectric.buildActivity(CarModeActivity::class.java).setup())
        lock(); unlock()
        assertEquals("closed by me: it doesn't come back at the next unlock", 0, CarDrive.carScreensStarted())
        lock(); unlock()
        assertEquals("nor at the one after", 0, CarDrive.carScreensStarted())
    }

    // Same, with the screen lit at connect: the car screen opens at once; closed, it stays closed through two unlocks.
    @Test fun aCarScreenIClosedAfterALitConnectStaysClosed() {
        CarDrive.saved("{}")
        CarDrive.screen(true)
        CarDrive.start()
        assertEquals("a lit screen gets the car screen at once", 1, CarDrive.carScreensStarted())
        iClose(Robolectric.buildActivity(CarModeActivity::class.java).setup())
        lock(); unlock()
        assertEquals("closed by me: it doesn't come back at the next unlock", 0, CarDrive.carScreensStarted())
        lock(); unlock()
        assertEquals("nor at the one after", 0, CarDrive.carScreensStarted())
    }
}
