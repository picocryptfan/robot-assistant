// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarDirectionsHoldTest {
    private val own = "ai.robot_app"
    private val maps = "org.example.maps"
    private val never: () -> String? = { throw AssertionError("another app's text was read") }

    private val car = OwnNotice("robot-car", "car", ongoing = true)
    private val noSweep: () -> Unit = { throw AssertionError("swept again") }

    /** The car screen asks with the car notice showing and seen, as with Real-time allowed. */
    // The listener has the car notice and your maps app's turn (key "nav").
    private fun CarDirectionsHold.ask(m: String?) = asked(m, listOf(car), { it == car.key || it == "nav" }, noSweep)

    private fun hold(carOn: Boolean = true) = CarDirectionsHold(own, "car").apply {
        asked(maps, emptyList(), { false }, noSweep)
        if (carOn) posted("robot-car", own, "car", ongoing = true, category = "service", title = never, text = never)
    }

    private fun CarDirectionsHold.turn(text: String, pkg: String = maps, category: String = "navigation", key: String = "nav") =
        posted(key, pkg, "nav-channel", ongoing = true, category = category, title = { text }, text = { "200 m" })

    @Test fun otherAppsNotificationsAreDroppedUnread() {
        val h = hold()
        h.posted("m1", "org.example.chat", "msgs", ongoing = false, category = "msg", title = never, text = never)
        h.posted("m2", "org.example.other", "nav", ongoing = true, category = "navigation", title = never, text = never)
        h.posted("m3", maps, "promo", ongoing = false, category = "promo", title = never, text = never)
        // Robot's own notifications are never read for text either, its car notice included.
        h.posted("r2", own, "talk", ongoing = true, category = "service", title = never, text = never)
        assertEquals(CarDirectionsNow(realtime = true, line = null), h.now())
    }

    @Test fun theLineShowsAndClears() {
        val h = hold()
        h.turn("Turn left on Barrington St")
        assertEquals("Turn left on Barrington St · 200 m", h.now().line)
        h.turn("Turn right on Spring Garden Rd")
        assertEquals("Turn right on Spring Garden Rd · 200 m", h.now().line)
        h.removed("other")
        assertTrue(h.now().line != null)
        h.removed("nav")
        assertEquals(CarDirectionsNow(realtime = true, line = null), h.now())
    }

    @Test fun nothingIsKeptOutsideCarMode() {
        val h = hold(carOn = false)
        h.posted("nav", maps, "nav", ongoing = true, category = "navigation", title = never, text = never)
        assertEquals(CarDirectionsNow(realtime = false, line = null), h.now())
        h.posted("robot-car", own, "car", ongoing = true, category = "service", title = never, text = never)
        h.turn("Turn left")
        assertEquals("Turn left · 200 m", h.now().line)
        // Car mode ended: its notice went, and the line with it; a turn after that isn't kept.
        h.removed("robot-car")
        assertEquals(CarDirectionsNow(), h.now())
        h.posted("nav", maps, "nav", ongoing = true, category = "navigation", title = never, text = never)
        assertEquals(CarDirectionsNow(), h.now())
    }

    @Test fun aRoutineSpeakingKeepsCarModeOn() {
        val h = hold()
        h.turn("Turn left")
        h.posted("robot-car", own, "routines", ongoing = true, category = "service", title = never, text = never)
        assertEquals("Turn left · 200 m", h.now().line)
        h.removed("robot-car")
        assertEquals(CarDirectionsNow(), h.now())
    }

    @Test fun theListenerGoingDropsEverything() {
        val h = hold()
        h.turn("Turn left")
        h.end()
        assertEquals(CarDirectionsNow(), h.now())
    }

    @Test fun anotherMapsAppDropsTheLine() {
        val h = hold()
        h.turn("Turn left")
        h.ask("org.example.othermaps")
        assertNull(h.now().line)
        h.turn("Turn left")
        assertNull(h.now().line)
        assertNull(hold().apply { ask(null); turn("Turn left") }.now().line)
    }

    @Test fun realTimeTurnedOffMidDriveDropsTheLineAndAsksForIt() {
        // Android sends no removal when Real-time goes off: NotificationManager still lists the car notice, the listener doesn't.
        val h = hold()
        h.turn("Turn left")
        assertEquals("Turn left · 200 m", h.ask(maps).line)
        assertEquals(CarDirectionsNow(realtime = false, line = null), h.asked(maps, listOf(car), { false }, noSweep))
        assertEquals(CarDirectionsNow(), h.now())
        // Car mode then ends with no removal either: nothing comes back on the next drive's first ask.
        assertEquals(CarDirectionsNow(realtime = false, line = null), h.asked(maps, listOf(car), { false }, noSweep))
        h.turn("Turn right")
        assertEquals(CarDirectionsNow(), h.now())
    }

    @Test fun theCarNoticeGoneWithoutARemovalEndsCarModeWithNoHint() {
        // Car mode ended while Real-time was off, the notice swiped away, or Robot's notifications off: no line, and nothing
        // to allow (Real-time may well be on).
        for (shown in listOf(emptyList(), listOf(OwnNotice("robot-other", "talk", ongoing = true)))) {
            val h = hold()
            h.turn("Turn left")
            assertEquals(CarDirectionsNow(realtime = true, line = null), h.asked(maps, shown, { true }, noSweep))
            assertEquals(CarDirectionsNow(), h.now())
        }
    }

    @Test fun realTimeAllowedMidDriveFindsTheTurn() {
        // Android sends no posts when Real-time is allowed: the ask sees the car notice and sweeps the listener's notices once.
        val h = hold(carOn = false)
        assertEquals(CarDirectionsNow(realtime = false, line = null), h.asked(maps, listOf(car), { false }, noSweep))
        var swept = 0
        val now = h.asked(maps, listOf(car), { it == car.key || it == "nav" }) {
            swept++
            h.posted(car.key, own, "car", ongoing = true, category = "service", title = never, text = never)
            h.turn("Turn left")
        }
        assertEquals(CarDirectionsNow(realtime = true, line = "Turn left · 200 m"), now)
        assertEquals(1, swept)
        assertEquals("Turn left · 200 m", h.ask(maps).line)
    }

    @Test fun aRoutineSpeakingAtConnectGivesNoHint() {
        // The notice is on a routine's channel when car mode is first looked for: no line yet, and no "allow Real-time".
        val h = hold(carOn = false)
        val routine = OwnNotice(car.key, "routines", ongoing = true)
        assertEquals(CarDirectionsNow(realtime = true, line = null), h.asked(maps, listOf(routine), { true }, noSweep))
        // Mid-drive, the same swap keeps car mode on.
        val on = hold().apply { turn("Turn left") }
        assertEquals("Turn left · 200 m", on.asked(maps, listOf(routine), { it == car.key || it == "nav" }, noSweep).line)
    }

    @Test fun theStartNoticeIsntCarMode() {
        // CarNotices.startNotice: the offer to start, on the car channel too, not ongoing.
        val h = hold(carOn = false)
        h.posted("robot-start", own, "car", ongoing = false, category = null, title = never, text = never)
        assertFalse(h.now().realtime)
        h.turn("Turn left")
        assertNull(h.now().line)
        val start = OwnNotice("robot-start", "car", ongoing = false)
        assertEquals(CarDirectionsNow(realtime = true, line = null), h.asked(maps, listOf(start), { true }, noSweep))
        assertFalse(h.now().realtime)
    }

    @Test fun theWireCarriesOnlyTheLine() {
        val n = CarDirectionsNow(true, "Turn left · 200 m")
        assertEquals(n, CarDirectionsNow.fromJson(n.toJson()))
        assertEquals(CarDirectionsNow(false, null), CarDirectionsNow.fromJson(CarDirectionsNow(false, null).toJson()))
        assertNull(CarDirectionsNow.fromJson("not json"))
        assertNull(CarDirectionsNow.fromJson(null))
        assertEquals(maps, CarDirectionsNow.mapsOf(CarDirectionsNow.ask(maps)))
        assertNull(CarDirectionsNow.mapsOf(CarDirectionsNow.ask(null)))
        assertEquals(CarDirectionText.MAX, CarDirectionsNow.fromJson("""{"realtime":true,"line":"${"y".repeat(500)}"}""")!!.line!!.length)
    }

    @Test fun aTurnGoneWhileRealtimeWasOffIsDropped() {
        val h = hold()
        h.turn("Turn left on Barrington St")
        assertEquals("Turn left on Barrington St · 200 m", h.ask(maps).line)
        // Real-time off, your maps app's notification gone with no removal sent, Real-time on again before the next look.
        assertEquals(CarDirectionsNow(realtime = true, line = null), h.asked(maps, listOf(car), { it == car.key }, noSweep))
    }
}
