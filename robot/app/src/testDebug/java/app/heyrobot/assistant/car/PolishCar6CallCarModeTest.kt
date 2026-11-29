// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.media.AudioManager
import app.heyrobot.core.car.CarModeMachine
import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * polish-car-6 C-6.2: car mode allows for calls. A car that connects during a call starts car mode without "Car mode
 * on." over the call and without the car screen over the call's mute and hang-up; the screen comes up once the call
 * ends. A call that began with the car screen in front brings it back when it ends. The dialer Robot opens for "call
 * Mom" (Place) needs the flow: a phone row (SKIPPED, no phone).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PolishCar6CallCarModeTest : PolishCar6Drive() {
    // C-6.2: fails on the base at "Robot says nothing over the call": Started emits Say(CAR_ON) and ShowCarScreen with
    // no call check (CarMode.kt:191-199), and CarVoice.say speaks anyway (CarModeController.kt:599).
    @Test fun myCarConnectsDuringACallRobotSaysNothingAndTheCarScreenWaitsUntilIHangUp() {
        // No call, as every day: the line and the car screen (this drive works).
        carModeStarts()
        assertEquals("no call: Car mode on. is said", listOf(CarModeMachine.CAR_ON.get(Lang.EN)), voice.said)
        assertEquals("no call: the car screen opens", 1, carScreens())
        carModeOff()
        // You're on a call as you get in; the call moves to the car and car mode starts.
        phone(AudioManager.MODE_IN_CALL)
        carModeStarts()
        assertEquals("Robot says nothing over the call", emptyList<String>(), voice.said)
        assertEquals("the car screen doesn't cover the call's mute and hang-up", 0, carScreens())
        assertTrue("car mode is on all the same", CarModeController.on)
        phone(AudioManager.MODE_NORMAL)
        assertEquals("you hang up: the car screen comes up, once", 1, carScreens())
        assertEquals("and Car mode on., stale by now, isn't said late", emptyList<String>(), voice.said)
    }

    // C-6.2 (FR): fails on the base at « Robot ne dit rien pendant que ça sonne », as above, with the phone ringing.
    @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    @Test fun monAutoSeConnectePendantUnAppelRobotNeDitRienEtLEcranAttend() {
        carModeStarts()
        assertEquals("sans appel : « Mode auto activé. »", listOf(CarModeMachine.CAR_ON.get(Lang.FR)), voice.said)
        carModeOff()
        phone(AudioManager.MODE_RINGTONE)
        carModeStarts()
        assertEquals("Robot ne dit rien pendant que ça sonne", emptyList<String>(), voice.said)
        assertEquals("l'écran de l'auto attend", 0, carScreens())
        phone(AudioManager.MODE_IN_CALL)
        phone(AudioManager.MODE_NORMAL)
        assertEquals("tu raccroches : l'écran de l'auto revient, une fois", 1, carScreens())
    }

    // C-6.2 (c): fails on the base at "the call ends: the car screen is back in front": nothing in car/ or handsfree/
    // hears a call end (HandsFreeHub's mode listener runs only with a session, HandsFreeHub.kt:262).
    @Test fun aCallThatBeginsWithTheCarScreenInFrontBringsItBackWhenItEnds() {
        carModeStarts()
        carScreens()
        CarModeController.screenUp = true
        // A call starts with the car screen in front; the Phone app then covers it.
        phone(AudioManager.MODE_IN_CALL)
        CarModeController.screenUp = false
        assertEquals("nothing opens during the call", 0, carScreens())
        phone(AudioManager.MODE_NORMAL)
        assertEquals("the call ends: the car screen is back in front, once", 1, carScreens())
    }
}
