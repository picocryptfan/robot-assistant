// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import app.heyrobot.core.RobotSettings
import app.heyrobot.core.ListenWhy
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.core.car.CarModeMachine
import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * polish-car-6 C-6.3: when "hey robot" pauses for Battery Saver (or "only while charging" off the charger) while car
 * mode is on, Robot says so once through the car, with the way that still works (the car's voice button or Talk).
 * The charger slipping out mid-drive needs a real power change: a phone row (SKIPPED, no phone).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PolishCar6WakePausedTest : PolishCar6Drive() {
    // C-6.3: fails on the base at "one line says hey robot is paused": wantListening (VoiceHub.kt:423-424) stops the
    // wake word with no word through the car; the only notice is silent (WakeNotices).
    @Test fun batterySaverComesOnMidDriveAndRobotTellsMeOnce() {
        wakeWordReady()
        carModeStarts()
        assertEquals("the drive starts as usual", listOf(CarModeMachine.CAR_ON.get(Lang.EN)), voice.said)
        // Two hours in, the battery reaches 20% and Battery Saver comes on.
        batterySaver(true)
        VoiceHub.applyListening(ListenWhy.BATTERY_SAVER)
        pass(10_000)
        val told = voice.said.drop(1)
        assertEquals("one line says hey robot is paused", 1, told.size)
        assertTrue("it names Battery Saver: $told", told[0].contains("Battery Saver"))
        assertTrue("and the way that still works: $told", told[0].contains("Talk"))
        // Battery Saver goes off and on again in the same drive.
        batterySaver(false)
        batterySaver(true)
        VoiceHub.applyListening(ListenWhy.BATTERY_SAVER)
        pass(10_000)
        assertEquals("a second change in the same drive says nothing", 2, voice.said.size)
    }

    // C-6.3: fails on the base at "after Car mode on., one line says hey robot is paused" (nothing reads the pause at start).
    @Test fun batterySaverAlreadyOnWhenCarModeStartsIsSaidAfterCarModeOn() {
        wakeWordReady()
        batterySaver(true)
        VoiceHub.applyListening(ListenWhy.BATTERY_SAVER)
        pass(10_000)
        assertEquals("car mode off: nothing is said", emptyList<String>(), voice.said)
        carModeStarts()
        pass(10_000)
        assertEquals("Car mode on. first", CarModeMachine.CAR_ON.get(Lang.EN), voice.said.firstOrNull())
        assertEquals("after Car mode on., one line says hey robot is paused", 2, voice.said.size)
        assertTrue("it names Battery Saver: ${voice.said}", voice.said[1].contains("Battery Saver"))
    }

    // C-6.3 (FR): fails on the base at « une phrase dit que “Hey robot” est en pause », as the first test.
    @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    @Test fun leconomiseurDeBatterieSAllumeEnRouteEtRobotLeDitUneFois() {
        wakeWordReady()
        carModeStarts()
        batterySaver(true)
        VoiceHub.applyListening(ListenWhy.BATTERY_SAVER)
        pass(10_000)
        val told = voice.said.drop(1)
        assertEquals("une phrase dit que “Hey robot” est en pause", 1, told.size)
        assertTrue("elle nomme l'économiseur de batterie : $told", told[0].contains("économiseur de batterie"))
        assertTrue("et le bouton qui marche encore : $told", told[0].contains("Parler"))
    }

    // C-6.3: fails on the base at "one line says hey robot waits for the charger": NOT_CHARGING gets no notice at all
    // (VoiceHub.kt:412 there passes paused=false) and nothing through the car.
    @Test fun onlyWhileChargingOnAndTheCarDoesntChargeRobotSaysWhyHeyRobotIsQuiet() {
        wakeWordReady(RobotSettings(wakeOnlyWhileCharging = true))
        carModeStarts()
        pass(10_000)
        assertEquals("Car mode on. first", CarModeMachine.CAR_ON.get(Lang.EN), voice.said.firstOrNull())
        assertEquals("one line says hey robot waits for the charger", 2, voice.said.size)
        assertTrue("it says the phone isn't charging: ${voice.said}", voice.said[1].contains("charging"))
    }
}
