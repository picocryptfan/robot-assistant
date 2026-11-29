// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.headset

import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val phoneSpeaker = SeenDevice(RouteType.SPEAKER)
private val carRadio = SeenDevice(RouteType.BT_A2DP, "MyCar", "XX:XX:XX:XX:12:34")
private val carCall = carRadio.copy(type = RouteType.BT_SCO)
private val carMicIn = carCall.copy(sink = false)
private val usbSet = SeenDevice(RouteType.USB_HEADSET, "USB-C headset")
private val usbSetMic = usbSet.copy(sink = false)

/**
 * polish-car-3 ("Stop means stop; a press means listen"), from the driver's side, on the session machine that the car's
 * voice button (or a headset's) starts. C-3.1: stopping the answer with the button ends the turn, with no chime and no
 * open microphone after it (the user's pick, 21 Nov 2026). C-3.2: a session that listens never holds the car's call
 * route (radio and music muted) with no end: listening has a backstop that ends it as nothing heard.
 */
class StopMeansStopSessionTest {
    private val s = HeadsetSettings()
    private val devices = listOf(phoneSpeaker, carRadio, carCall)
    private val car = (RoutePlanner.plan(EntryKind.BVRA, devices, DeviceMemory(), s, false) as RouteDecision.Plan).plan
    private val usb = (RoutePlanner.plan(EntryKind.HOOK, listOf(phoneSpeaker, usbSet, usbSetMic), DeviceMemory(), s, false) as RouteDecision.Plan).plan

    private fun run(vararg events: SessionEvent): Pair<HeadsetSessionState, List<List<SessionEffect>>> {
        var st = HeadsetSessionState()
        val out = mutableListOf<List<SessionEffect>>()
        for (e in events) {
            val (n, fx) = HeadsetSessionMachine.on(st, e, s, devices)
            st = n
            out += fx
        }
        return st to out
    }

    // C-3.1: fails on the base at "no chime": BUSY's STOP_SPEAKING stays BUSY, and ReplyDone opens the follow-up (chime, listen).
    @Test fun theButtonsStopEndsTheAnswerWithNoFollowUpListen() {
        val (st, fx) = run(SessionEvent.Begin(RouteDecision.Plan(car)), SessionEvent.RouteUp(carMicIn, 600), SessionEvent.Heard(false),
            SessionEvent.Button(ButtonAction.STOP_SPEAKING), SessionEvent.ReplyDone)
        assertTrue("the press stops the voice at once", SessionEffect.StopSpeech in fx[3])
        val after = fx[3] + fx[4]
        assertFalse("no chime after a stop", after.any { it == SessionEffect.Chime })
        assertFalse("no microphone after a stop", after.any { it is SessionEffect.Listen })
        assertTrue("the session ends", after.any { it is SessionEffect.End })
        assertTrue("nothing listens after it", st.phase == SessionPhase.ENDED || st.phase == SessionPhase.IDLE)
        assertTrue("the car's call route is let go, so the radio comes back", SessionEffect.ClearCommunication in after)
    }

    // C-3.2: fails on the base at "listening arms a backstop": LISTENING has no timer, so a refused listen holds the route for good.
    @Test fun listeningOverTheCarsCallRouteHasABackstop() {
        val (_, fx) = run(SessionEvent.Begin(RouteDecision.Plan(car)), SessionEvent.RouteUp(carMicIn, 600))
        val timer = fx[1].filterIsInstance<SessionEffect.StartTimer>().firstOrNull()
        assertTrue("listening arms a backstop", timer != null)
        assertTrue("the backstop gives the question time", timer!!.ms >= 5_000)
        // A backstop of a kind the machine already knows must end the session; a new kind needs its own event (builder).
        val expiry: SessionEvent? = if (timer.kind == TimerKind.ROUTE) SessionEvent.RouteTimeout
            else if (timer.kind == TimerKind.FOLLOW_UP) SessionEvent.FollowUpExpired else null
        if (expiry != null) {
            val (st, end) = run(SessionEvent.Begin(RouteDecision.Plan(car)), SessionEvent.RouteUp(carMicIn, 600), expiry)
            assertEquals(SessionPhase.ENDED, st.phase)
            assertTrue("nothing heard", SessionEffect.End(EndWhy.NOTHING_HEARD) in end[2])
            assertTrue("the car's call route is let go", SessionEffect.ClearCommunication in end[2])
        }
        val (_, heard) = run(SessionEvent.Begin(RouteDecision.Plan(car)), SessionEvent.RouteUp(carMicIn, 600), SessionEvent.Heard(false))
        assertTrue("a heard question stops the backstop before the answer", SessionEffect.CancelTimers in heard[2])
    }

    // C-3.2: fails on the base at "listening arms a backstop": a wired or USB press goes straight to LISTENING with no timer.
    @Test fun aUsbHeadsetsListenHasABackstopToo() {
        val (st, fx) = run(SessionEvent.Begin(RouteDecision.Plan(usb)))
        assertEquals(SessionPhase.LISTENING, st.phase)
        assertTrue("listening arms a backstop", fx[0].any { it is SessionEffect.StartTimer })
    }
}
