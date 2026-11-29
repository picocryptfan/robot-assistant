// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.headset

import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.0-later C-3.3 (polish-car-mode-findings.md): "Hey Robot" or the car's button, the chime, then nothing comes through (road
 * noise, a pause to think) / « Hey Robot », the question drowned out. Robot listens once more (the chime, a second listen) before
 * it gives up, so the driver needn't wake it again or look at the screen. Base: the first empty result ends the session
 * (End(NOTHING_HEARD)). The panel turns an empty transcript and a no-speech error alike into Heard(empty = true).
 */
class CarListensAgainTest {
    private val s = HeadsetSettings()
    private val radio = SeenDevice(RouteType.BT_A2DP, "MyCar", "XX:XX:XX:XX:12:34")
    private val call = radio.copy(type = RouteType.BT_SCO)
    private val devices = listOf(SeenDevice(RouteType.SPEAKER), radio, call)
    private val car = (RoutePlanner.plan(EntryKind.BVRA, devices, DeviceMemory(), s, false) as RouteDecision.Plan).plan

    /** The car's session from its start, the route up and listening, then [events]: the last state and the last step's effects. */
    private fun run(vararg events: SessionEvent): Pair<HeadsetSessionState, List<SessionEffect>> {
        var st = HeadsetSessionState()
        var last = emptyList<SessionEffect>()
        for (e in listOf(SessionEvent.Begin(RouteDecision.Plan(car), car = true), SessionEvent.RouteUp(call.copy(sink = false), 600)) + events)
            HeadsetSessionMachine.on(st, e, s, devices).let { st = it.first; last = it.second }
        return st to last
    }

    @Test fun aSilenceAfterHeyRobotListensOnceMore() {
        val (st, fx) = run(SessionEvent.Heard(empty = true))
        assertEquals("nothing heard the first time: still listening", SessionPhase.LISTENING, st.phase)
        assertFalse("the session doesn't end on the first silence", fx.any { it is SessionEffect.End })
        assertTrue("the chime again, so you know to speak", SessionEffect.Chime in fx)
        assertTrue("a second listen on the car's microphone", SessionEffect.Listen(car.capture, car.mic) in fx)
        assertTrue("the second listen has its backstop too (C-3.2)", SessionEffect.StartTimer(TimerKind.LISTEN, HeadsetSessionMachine.LISTEN_TIMEOUT_MS) in fx)
        assertFalse("the car's call route stays up for it", SessionEffect.ClearCommunication in fx)
    }

    @Test fun theQuestionAfterTheSilenceIsAnswered() {
        // "Hey Robot", silence, then "what time is it" / « quelle heure est-il »: answered with no second wake.
        val (st, _) = run(SessionEvent.Heard(empty = true), SessionEvent.Heard(empty = false))
        assertEquals(SessionPhase.BUSY, st.phase)
    }

    @Test fun aSecondSilenceEndsAsNothingHeard() {
        val (st, fx) = run(SessionEvent.Heard(empty = true), SessionEvent.Heard(empty = true))
        assertEquals(SessionPhase.ENDED, st.phase)
        assertEquals("one retry only", SessionEffect.End(EndWhy.NOTHING_HEARD), fx.last())
        assertTrue("the car's call route is let go", SessionEffect.ClearCommunication in fx)
        assertFalse("no third listen", SessionEffect.Chime in fx || fx.any { it is SessionEffect.Listen })
    }

    /** Neighbour (C-3.1): a stop during the second listen ends the session at once, as during the first. */
    @Test fun aStopDuringTheSecondListenEndsIt() {
        val (st, fx) = run(SessionEvent.Heard(empty = true), SessionEvent.Button(ButtonAction.STOP_LISTENING))
        assertEquals(SessionPhase.ENDED, st.phase)
        assertEquals(SessionEffect.End(EndWhy.BY_YOU), fx.last())
        assertTrue(SessionEffect.StopListening in fx && SessionEffect.ClearCommunication in fx)
    }

    /** Neighbour (C-3.2): the backstop ends a second listen that never reports back; it is never retried. */
    @Test fun theBackstopEndsTheSecondListen() {
        val (st, fx) = run(SessionEvent.Heard(empty = true), SessionEvent.ListenTimeout)
        assertEquals(SessionPhase.ENDED, st.phase)
        assertEquals(SessionEffect.End(EndWhy.NOTHING_HEARD), fx.last())
        assertTrue(SessionEffect.StopListening in fx && SessionEffect.ClearCommunication in fx)
    }

    /** Guard (passes on the base): a question cut at its cap was heard; it ends as before, with no second listen. */
    @Test fun aCutQuestionIsNoSilence() {
        val (st, fx) = run(SessionEvent.Heard(empty = false, cut = true))
        assertEquals(SessionPhase.ENDED, st.phase)
        assertEquals(SessionEffect.End(EndWhy.CUT_AT_CAP), fx.last())
    }
}
