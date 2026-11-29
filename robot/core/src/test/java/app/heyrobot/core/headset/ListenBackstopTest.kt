// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.headset

import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** polish-car-3: the listen's backstop (C-3.2) and a stop on the panel (C-3.1) end a car session and let its call route go. */
class ListenBackstopTest {
    private val s = HeadsetSettings()
    private val radio = SeenDevice(RouteType.BT_A2DP, "MyCar", "XX:XX:XX:XX:12:34")
    private val call = radio.copy(type = RouteType.BT_SCO)
    private val devices = listOf(SeenDevice(RouteType.SPEAKER), radio, call)
    private val car = (RoutePlanner.plan(EntryKind.BVRA, devices, DeviceMemory(), s, false) as RouteDecision.Plan).plan

    private fun run(vararg events: SessionEvent): Pair<HeadsetSessionState, List<SessionEffect>> {
        var st = HeadsetSessionState()
        var last = emptyList<SessionEffect>()
        for (e in events) HeadsetSessionMachine.on(st, e, s, devices).let { st = it.first; last = it.second }
        return st to last
    }

    @Test fun aListenThatNeverReportsBackEndsAsNothingHeard() {
        val (st, fx) = run(SessionEvent.Begin(RouteDecision.Plan(car)), SessionEvent.RouteUp(call.copy(sink = false), 600), SessionEvent.ListenTimeout)
        assertEquals(SessionPhase.ENDED, st.phase)
        assertTrue(SessionEffect.StopListening in fx)
        assertTrue("the car's call route is let go", SessionEffect.ClearCommunication in fx)
        assertEquals(SessionEffect.End(EndWhy.NOTHING_HEARD), fx.last())
    }

    @Test fun aStopOnThePanelEndsTheSessionWithNoFollowUp() {
        val (st, fx) = run(SessionEvent.Begin(RouteDecision.Plan(car)), SessionEvent.RouteUp(call.copy(sink = false), 600), SessionEvent.Heard(false), SessionEvent.Stopped)
        assertEquals(SessionPhase.ENDED, st.phase)
        assertTrue(SessionEffect.ClearCommunication in fx && SessionEffect.End(EndWhy.BY_YOU) in fx)
        assertFalse("the panel already stopped the voice and the turn", SessionEffect.CancelTurn in fx || SessionEffect.StopSpeech in fx)
        assertTrue("and the answer's end opens nothing", run(SessionEvent.Begin(RouteDecision.Plan(car)), SessionEvent.RouteUp(call.copy(sink = false), 600),
            SessionEvent.Heard(false), SessionEvent.Stopped, SessionEvent.ReplyDone).second.isEmpty())
    }

    @Test fun theBackstopOutlastsTheQuestionsCap() {
        assertTrue(HeadsetSessionMachine.LISTEN_TIMEOUT_MS > 30_000)
    }
}
