// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Looper
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.core.ListenWhy
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.car.CarInput
import app.heyrobot.core.car.CarModeMachine
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * polish-car-6-b (docs/ops/reports/check-polish-car-6.md F1, F3, F5): a line meant for the car is never said from the
 * phone's speaker once the car is gone (the grace after it leaves, ENDING, counts as gone), nor once its cause has
 * ended; a dialer you backed out of doesn't bring the car screen up after someone else's call.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PolishCar6CarGoneTest : PolishCar6Drive() {
    private val myCar = DeviceMemory().remember(SeenDevice(RouteType.BT_SCO, "MyCar", "XX:XX:XX:XX:12:34"), DeviceRole.CAR, 0)!!.first.byNumber(1)!!

    /** The phone on the charger, or off it, as Android's battery broadcast says. */
    private fun charger(on: Boolean) {
        @Suppress("DEPRECATION")
        app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_PLUGGED, if (on) BatteryManager.BATTERY_PLUGGED_USB else 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** You park and turn the car off: its Bluetooth goes, and car mode waits out its grace. */
    private fun carGone() {
        CarModeController.input(CarInput.CarGone(myCar, System.currentTimeMillis()))
        pass(500)
    }

    private fun theUnplugRow(lang: Lang, onlyCarModeOn: String, stillGrace: String, nothing: String) {
        charger(true)
        wakeWordReady(RobotSettings(wakeOnlyWhileCharging = true))
        carModeStarts()
        pass(5_000)
        assertEquals(onlyCarModeOn, listOf(CarModeMachine.CAR_ON.get(lang)), voice.said)
        carGone()
        charger(false)
        VoiceHub.applyListening(ListenWhy.NOT_CHARGING)
        pass(5_000)
        assertTrue(stillGrace, CarModeController.on)
        assertEquals(nothing, listOf(CarModeMachine.CAR_ON.get(lang)), voice.said)
    }

    // F1: fails at 4034c7d94 at "nothing is said from the pocket": sayWhenQuiet (CarModeController.kt:611-619) checks
    // state.on, true in ENDING, and CarVoice.say falls back to the phone's speaker.
    @Test fun theCarGoesThenIUnplugAndThePhoneSaysNothing() =
        theUnplugRow(Lang.EN, "charging in the car: only Car mode on.", "car mode waits out its grace", "nothing is said from the pocket")

    // F1 (FR): fails at 4034c7d94 at « rien n'est dit dans la poche », as above.
    @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    @Test fun lAutoSEteintPuisJeDebrancheEtLeTelephoneNeDitRien() =
        theUnplugRow(Lang.FR, "en charge dans l'auto : seulement « Mode auto activé. »", "le mode auto attend la fin de son délai", "rien n'est dit dans la poche")

    // F1: fails at 4034c7d94 at "the call ends after the car went: nothing from the pocket": the line held behind the
    // call is said 2 s after it ends, in ENDING, from the phone.
    @Test fun aLineHeldBehindACallIsntSaidOnceTheCarIsGone() {
        wakeWordReady()
        carModeStarts()
        phone(AudioManager.MODE_IN_CALL)
        batterySaver(true)
        VoiceHub.applyListening(ListenWhy.BATTERY_SAVER)
        pass(10_000)
        assertEquals("nothing over the call", listOf(CarModeMachine.CAR_ON.get(Lang.EN)), voice.said)
        carGone()
        phone(AudioManager.MODE_NORMAL)
        pass(5_000)
        assertTrue("car mode waits out its grace", CarModeController.on)
        assertEquals("the call ends after the car went: nothing from the pocket", listOf(CarModeMachine.CAR_ON.get(Lang.EN)), voice.said)
    }

    // F5: fails at 4034c7d94 at "Battery Saver went off during the call: nothing said after it": the held line isn't
    // checked again when it's said (CarModeController.kt:616).
    @Test fun batterySaverOffBeforeTheCallEndsIsntSaidLate() {
        wakeWordReady()
        carModeStarts()
        phone(AudioManager.MODE_IN_CALL)
        batterySaver(true)
        VoiceHub.applyListening(ListenWhy.BATTERY_SAVER)
        pass(10_000)
        batterySaver(false)
        phone(AudioManager.MODE_NORMAL)
        pass(5_000)
        assertEquals("Battery Saver went off during the call: nothing said after it", listOf(CarModeMachine.CAR_ON.get(Lang.EN)), voice.said)
    }

    // F3: fails at 4034c7d94 at "a call Robot didn't place doesn't bring the car screen up": callPlaced
    // (CarModeController.kt:597) sets callFromCar before the dialer's result, and it stays set.
    @Test fun iBackOutOfTheDialerAndALaterCallDoesntBringTheCarScreen() {
        carModeStarts()
        carScreens()
        CarModeController.callPlaced()
        // You back out of the dialer. Two minutes later a call comes in and you take it on the phone.
        pass(120_000)
        phone(AudioManager.MODE_IN_CALL)
        phone(AudioManager.MODE_NORMAL)
        pass(1_000)
        assertEquals("a call Robot didn't place doesn't bring the car screen up", 0, carScreens())
    }

    // F3's neighbour (C-6.2): passes at 4034c7d94.
    @Test fun aCallRobotPlacedBringsTheCarScreenBack() {
        carModeStarts()
        carScreens()
        CarModeController.callPlaced()
        pass(5_000)
        phone(AudioManager.MODE_IN_CALL)
        phone(AudioManager.MODE_NORMAL)
        pass(1_000)
        assertEquals("the call Robot placed ends: the car screen comes back, once", 1, carScreens())
    }
}
