// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.everyday.MusicApp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** feat-car-pair-143: the fourth button switches between two apps you set (car-screens-plan.md A7). */
class CarSwitchTest {
    private val maps = MusicApp("org.example.maps", "a".repeat(64), "Maps")
    private val radio = MusicApp("org.example.radio", "b".repeat(64), "Radio")
    private val switch = CarFourth.Switch(maps, radio)
    private val swapMusic = CarMusicChoice.Open(MusicApp("org.example.other", "c".repeat(64), "Other"))

    /** What the button shows and opens now, as the car screen works it out. */
    private fun next(last: CarBeside.Last?, beside: Boolean): MusicApp {
        val swap = CarBeside.swap(last, maps.pkg, switch, beside, swapMusic)
        assertEquals(swap, CarMusicChoice.Open(CarBeside.next(switch, last, maps.pkg, beside)))
        val tap = CarBeside.tap(switch, CarBeside.back(last, maps.pkg, switch, CarLarge.MAP, beside), swap, swapMusic) as CarBeside.Tap.Follow
        assertEquals(swap, tap.choice)
        return (tap.choice as CarMusicChoice.Open).app
    }

    /**
     * One tap: the app opens beside the car screen (split stays) and Robot records it; one that won't open records nothing
     * (CarModeActivity.openApp's `if (!switch || opened)`, CarSwitchWiringTest).
     */
    private fun tap(last: CarBeside.Last?, opened: Boolean = true, blocked: Boolean = false): CarBeside.Last? {
        val app = next(last, beside = last != null)
        return (if (opened) CarBeside.appOpen(app.pkg, opened, blocked, last) else null) ?: last
    }

    @Test fun fromFullScreenTheFirstThenTheSecondThenBack() {
        assertEquals(maps, next(null, beside = false))
        assertEquals(maps, next(CarBeside.Last.App(radio.pkg), beside = false))
        val one = tap(null)
        assertEquals(CarBeside.Last.App(maps.pkg), one)
        assertEquals(radio, next(one, beside = true))
        val two = tap(one)
        assertEquals(CarBeside.Last.App(radio.pkg), two)
        assertEquals(maps, next(two, beside = true))
        assertEquals(CarBeside.Last.App(maps.pkg), tap(two))
    }

    @Test fun yourMapOpenedByTheMapsButtonCountsAsTheFirst() {
        assertEquals(radio, next(CarBeside.Last.Map, beside = true))
    }

    @Test fun afterAHandMadeChangeOneExtraTapAtMost() {
        // Robot put the first app there; you put the second there by hand. The button still offers the second (one
        // tap that changes nothing you see), then the first.
        var last: CarBeside.Last? = CarBeside.Last.App(maps.pkg)
        val seen = mutableListOf<MusicApp>()
        repeat(2) { seen += next(last, beside = true); last = tap(last) }
        assertEquals(listOf(radio, maps), seen)
        // An app Robot can't name, or another app: the first.
        assertEquals(maps, next(CarBeside.Last.Unknown, beside = true))
        assertEquals(maps, next(CarBeside.Last.App("org.example.else"), beside = true))
    }

    @Test fun anAppThatWontOpenLeavesTheButtonAsItWas() {
        val before = CarBeside.Last.Map
        assertEquals(radio, next(before, beside = true))
        assertEquals(before, tap(before, opened = false))
        assertEquals(radio, next(tap(before, opened = false), beside = true))
        // The music app's own open still says Robot can't be sure, as before: the switch doesn't take that path.
        assertEquals(CarBeside.Last.Unknown, CarBeside.appOpen(radio.pkg, opened = false, blocked = false, last = before))
    }

    @Test fun overTheLockScreenTheSameGatesAsAnyOpen() {
        // A lock that refuses records nothing, so the button stays as it was; the gate is CarOpen.app, as for any app.
        assertEquals(CarOpen.Gate.UNLOCK, CarOpen.app(radio.pkg, keyguard = true, trusted = false, phoneLock = false, lockApps = emptySet()))
        assertEquals(CarOpen.Gate.PHONE_LOCK, CarOpen.app(radio.pkg, keyguard = false, trusted = false, phoneLock = true, lockApps = emptySet()))
        assertEquals(CarOpen.Gate.OPEN, CarOpen.app(radio.pkg, keyguard = true, trusted = true, phoneLock = false, lockApps = emptySet()))
        val before = CarBeside.Last.App(maps.pkg)
        assertEquals(before, tap(before, opened = false, blocked = true))
        assertEquals(radio, next(before, beside = true))
    }

    @Test fun noWayBackToTheMapWhileTheSwitchHoldsIt() {
        assertEquals(CarBeside.Back.NONE, CarBeside.back(CarBeside.Last.App(radio.pkg), maps.pkg, switch, CarLarge.MAP, beside = true))
        val other = CarFourth.Switch(radio, MusicApp("org.example.podcasts", "d".repeat(64), "Podcasts"))
        assertEquals(CarBeside.Back.INFO, CarBeside.back(CarBeside.Last.App(radio.pkg), maps.pkg, other, CarLarge.MAP, beside = true))
    }

    @Test fun keptInTheLayoutAndOldLayoutsStillLoad() {
        val l = CarLayout(fourth = switch)
        assertEquals(l, CarLayout.fromJson(JSONObject(l.toJson().toString())))
        // Before 1.4.3: no switch key; each choice reads as it did.
        assertEquals(CarFourth.Action(CarAction.MAPS), CarLayout.fromJson(JSONObject("""{"large":"MAP","info":"MEDIA","fourth":"MAPS"}""")).fourth)
        assertEquals(CarLayout(), CarLayout.fromJson(JSONObject("""{"large":"MAP","info":"MEDIA"}""")))
        val app = JSONObject().put("package", radio.pkg).put("sha256", radio.sha256).put("label", radio.label)
        assertEquals(CarFourth.App(radio), CarLayout.fromJson(JSONObject().put("fourthApp", app)).fourth)
        // The same app twice, or one missing or unsigned: not a switch.
        val same = JSONObject().put("first", app).put("second", app)
        assertEquals(CarFourth.Action(CarAction.NAVIGATE_HOME), CarLayout.fromJson(JSONObject().put("fourth", "NAVIGATE_HOME").put("fourthSwitch", same)).fourth)
        val unsigned = JSONObject().put("first", app).put("second", JSONObject().put("package", maps.pkg).put("label", "Maps"))
        assertEquals(CarLayout().fourth, CarLayout.fromJson(JSONObject().put("fourthSwitch", unsigned)).fourth)
    }

    @Test fun carModeResumeBringsBackWhichOneWasBeside() {
        val kept = CarResume.decode(CarResume.encode(CarSession(car = 1, last = CarBeside.Last.App(radio.pkg), at = 5)))
        assertEquals(maps, next(kept?.last, beside = true))
        val map = CarResume.decode(CarResume.encode(CarSession(car = 1, last = CarBeside.Last.Map, at = 5)))
        assertEquals(radio, next(map?.last, beside = true))
    }

    /** fix-car-pair-143-b: with the first app gone or re-signed, a tap from full screen (or beside) reaches the second. */
    @Test fun withTheFirstGoneATapReachesTheSecond() {
        for (last in listOf(null, CarBeside.Last.Map, CarBeside.Last.App(maps.pkg), CarBeside.Last.App(radio.pkg), CarBeside.Last.Unknown)) {
            for (beside in listOf(false, true)) {
                assertEquals(radio, CarBeside.next(switch, last, maps.pkg, beside, firstGone = true))
                assertEquals(CarMusicChoice.Open(radio), CarBeside.swap(last, maps.pkg, switch, beside, swapMusic, firstGone = true))
            }
        }
        assertEquals(maps, CarBeside.next(switch, null, maps.pkg, beside = false))
    }
}
