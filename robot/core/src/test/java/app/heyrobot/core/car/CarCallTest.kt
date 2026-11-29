// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** polish-car-6 (C-6.2): car mode allows for calls; the machine's side, with no audio manager. */
class CarCallTest {
    private val settings = CarSettings()
    private val connected = CarState(phase = CarPhase.CONNECTED, car = 1, present = setOf(1), startedBy = CarWhy.CAR_CONNECTED)

    @Test fun withNoCallCarModeOnIsSaidAndTheScreenShows() {
        val (s, fx) = CarModeMachine.on(connected, CarInput.Started(1_000), settings)
        assertTrue(s.on)
        assertTrue("Car mode on. is said", fx.any { it is CarEffect.Say })
        assertTrue("the car screen shows", CarEffect.ShowCarScreen in fx)
        assertFalse(s.screenHeld)
    }

    @Test fun startedDuringACallSaysNothingAndHoldsTheScreenUntilTheCallEnds() {
        val (s, fx) = CarModeMachine.on(connected, CarInput.Started(1_000, callActive = true), settings)
        assertTrue("car mode is on all the same", s.on)
        assertFalse("nothing said over the call", fx.any { it is CarEffect.Say })
        assertFalse("no car screen over the call", CarEffect.ShowCarScreen in fx)
        assertTrue("the rest of the start runs", fx.any { it is CarEffect.Logged } && CarEffect.CarModeFlag(true) in fx)
        val (after, end) = CarModeMachine.on(s, CarInput.CallEnded(2_000), settings)
        assertEquals("the call ends: the car screen, once, and no late line", listOf(CarEffect.ShowCarScreen), end)
        assertEquals("a second call's end opens nothing", emptyList<CarEffect>(), CarModeMachine.on(after, CarInput.CallEnded(3_000), settings).second)
    }

    @Test fun aCallThatBeganWithTheCarScreenInFrontBringsItBack() {
        val on = CarModeMachine.on(connected, CarInput.Started(1_000), settings).first
        assertEquals(listOf(CarEffect.ShowCarScreen), CarModeMachine.on(on, CarInput.CallEnded(2_000, screenWasUp = true), settings).second)
        assertEquals("a call from elsewhere, screen not in front: nothing", emptyList<CarEffect>(), CarModeMachine.on(on, CarInput.CallEnded(2_000), settings).second)
    }

    @Test fun aCallEndingAfterCarModeEndedOpensNothing() {
        assertEquals(emptyList<CarEffect>(), CarModeMachine.on(CarState(), CarInput.CallEnded(2_000, screenWasUp = true), settings).second)
    }
}
