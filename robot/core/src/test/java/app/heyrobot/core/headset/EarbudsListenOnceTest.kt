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
class EarbudsListenOnceTest {
    private val s = HeadsetSettings()
    private val radio = SeenDevice(RouteType.BT_A2DP, "MyCar", "XX:XX:XX:XX:12:34")
    private val call = radio.copy(type = RouteType.BT_SCO)
    private val devices = listOf(SeenDevice(RouteType.SPEAKER), radio, call)
    private val car = (RoutePlanner.plan(EntryKind.BVRA, devices, DeviceMemory(), s, false) as RouteDecision.Plan).plan

    /** The car's session from its start, the route up and listening, then [events]: the last state and the last step's effects. */
    private fun run(vararg events: SessionEvent): Pair<HeadsetSessionState, List<SessionEffect>> {
        var st = HeadsetSessionState()
        var last = emptyList<SessionEffect>()
        for (e in listOf(SessionEvent.Begin(RouteDecision.Plan(car), car = false), SessionEvent.RouteUp(call.copy(sink = false), 600)) + events)
            HeadsetSessionMachine.on(st, e, s, devices).let { st = it.first; last = it.second }
        return st to last
    }

    /** polish-car-3 round b: outside car mode (earbuds, a headset), nothing heard ends the turn: one listen, as before. */
    @Test fun outsideCarModeASilenceEndsTheTurn() {
        val (st, fx) = run(SessionEvent.Heard(empty = true))
        assertTrue("one listen only: the session ends as nothing heard", SessionEffect.End(EndWhy.NOTHING_HEARD) in fx)
        assertTrue("no chime and no second listen", SessionEffect.Chime !in fx && fx.none { it is SessionEffect.Listen })
        assertTrue("not marked as retried", !st.retried)
    }
}
