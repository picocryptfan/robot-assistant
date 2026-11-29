// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.read

import app.heyrobot.core.RoutineRoute
import app.heyrobot.core.output.GuardSettings
import app.heyrobot.core.output.PhoneState
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import app.heyrobot.core.output.Trust
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-sec-14-k: a note read step by step is as private as the note; its lines follow the private-output rule. */
class StepOutputTest {
    private val line = "Step 2 of 5. Add the PIN 4471 to the door code."
    private val unlocked = PhoneState(locked = false)
    private val privateOnly = GuardSettings(personalOnlyPrivate = true)
    private val speaker = SeenDevice(RouteType.BT_A2DP, "Kitchen speaker", "00:11:22:33:44:55")
    private val buds = SeenDevice(RouteType.BT_A2DP, "Buds", "00:11:22:33:44:66")

    @Test fun aStepLineIsNotSaidOnABluetoothSpeakerNotMarkedPrivate() {
        assertFalse(ReadOutput.mayPlayStep(line, RoutineRoute(speaker, Trust.NOT_PRIVATE), unlocked, privateOnly))
        assertFalse(ReadOutput.mayPlayStep(line, RoutineRoute(speaker, Trust.ASK), unlocked, privateOnly))
    }

    @Test fun aStepLineIsSaidOnThePhonesSpeakerAndOnPrivateHeadphones() {
        assertTrue(ReadOutput.mayPlayStep(line, RoutineRoute(), unlocked, privateOnly))
        assertTrue(ReadOutput.mayPlayStep(line, RoutineRoute(SeenDevice(RouteType.SPEAKER)), unlocked, privateOnly))
        assertTrue(ReadOutput.mayPlayStep(line, RoutineRoute(buds, Trust.PRIVATE), unlocked, privateOnly))
    }

    @Test fun withTheRuleOffASpeakerSaysItAsBefore() {
        assertTrue(ReadOutput.mayPlayStep(line, RoutineRoute(speaker, Trust.NOT_PRIVATE), unlocked, GuardSettings(personalOnlyPrivate = false)))
    }

    @Test fun aLockedPhoneHoldsAStepLineAsItHoldsAReadingPiece() {
        assertFalse(ReadOutput.mayPlayStep(line, RoutineRoute(), PhoneState(locked = true), privateOnly))
    }
}
