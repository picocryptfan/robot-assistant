// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.media.AudioManager
import app.heyrobot.assistant.handsfree.PanelHandsFree
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * polish-car-6 C-6.1: a call that rings during a turn with no session (car mode on the phone's mic and speaker, no car
 * Bluetooth; or any panel turn) stops Robot's answer. Each sentence asks PanelHandsFree.allow before it's said
 * (PanelController.kt:2622): during a ring or a call, none may start. The voice stopping mid-sentence at the ring, the
 * mic closing and the turn ending need the panel shown: phone rows (SKIPPED, no phone).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PolishCar6CallStopsTurnTest : PolishCar6Drive() {
    private fun robotMaySay(sentence: String) = PanelHandsFree.allow(sentence) { true }

    // C-6.1: fails on the base at "no sentence starts while the phone rings": with no session allow() returns true for
    // every sentence (PanelHandsFree.kt:251-252) and never asks HandsFreeHub.callActive.
    @Test fun aCallThatRingsWhileRobotReadsMyCalendarStopsTheAnswer() {
        // "Hey Robot, what's on my calendar this week?": car mode, the phone's own mic and speaker, no session.
        assertTrue("before the call the answer is read", robotMaySay("Thursday at 3:30 PM, the dentist on Spring Garden Road."))
        phone(AudioManager.MODE_RINGTONE)
        assertFalse("no sentence starts while the phone rings", robotMaySay("Friday at 9 AM, brunch for Mom's birthday."))
        phone(AudioManager.MODE_IN_CALL)
        assertFalse("nor once you answer: the rest of your calendar doesn't go into the call", robotMaySay("Saturday, nothing yet."))
        phone(AudioManager.MODE_NORMAL)
        assertTrue("you hang up: a new question is answered aloud again", robotMaySay("It's 4:12 PM."))
    }

    // C-6.1 (FR): fails on the base at « aucune phrase ne commence pendant que le téléphone sonne », as above.
    @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    @Test fun unAppelQuiSonnePendantQueRobotLitMonHoraireArreteLaReponse() {
        // « Hey Robot, c'est quoi mon horaire cette semaine ? »
        assertTrue("avant l'appel, la réponse est lue", robotMaySay("Jeudi à 15 h 30, le dentiste sur Spring Garden."))
        phone(AudioManager.MODE_RINGTONE)
        assertFalse("aucune phrase ne commence pendant que le téléphone sonne", robotMaySay("Vendredi à 9 h, le brunch de fête de maman."))
        phone(AudioManager.MODE_IN_CALL)
        assertFalse("ni une fois que tu réponds", robotMaySay("Samedi, rien encore."))
    }

    // C-6.1 part 3, not car-only: fails on the base at "while a call is being screened" (allow() checks no call at all).
    @Test fun aScreenedCallOrAnotherAppsVoiceCallStopsItToo() {
        phone(AudioManager.MODE_CALL_SCREENING)
        assertFalse("while a call is being screened", robotMaySay("Next: dentist at 3:30 PM."))
        // Another app's call (Robot holds no route of its own: SessionRoute.held is false).
        phone(AudioManager.MODE_IN_COMMUNICATION)
        assertFalse("while another app's voice call runs", robotMaySay("Next: dentist at 3:30 PM."))
    }
}
