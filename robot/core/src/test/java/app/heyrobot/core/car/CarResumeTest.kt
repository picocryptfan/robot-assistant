// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.output.DeviceFamily
import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.RememberedDevice
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** feat-car-resume-143: car mode picks up where you left it, in the same car. */
class CarResumeTest {
    private val at = 1_700_000_000_000L
    private val drive = CarSession(
        car = 3, last = CarBeside.Last.App("org.example.podcasts"), beside = listOf("org.example.music", "org.example.podcasts"),
        played = setOf("org.example.music"), route = true, music = "org.example.music", playing = true, at = at,
    )

    @Test fun backWithinHalfAnHourBringsEverythingAndPlays() {
        val b = CarResume.back(drive, 3, at + 29 * 60_000L)!!
        assertEquals(CarBeside.Last.App("org.example.podcasts"), b.last)
        assertEquals(listOf("org.example.music", "org.example.podcasts"), b.beside)
        assertEquals(setOf("org.example.music"), b.played)
        assertTrue(b.route)
        assertEquals("org.example.music", b.music)
        assertTrue(b.play)
        assertTrue(CarResume.back(drive, 3, at + CarResume.FRESH_MS)!!.play)
    }

    @Test fun pausedMusicComesBackOnTheTileWithoutPlay() {
        val b = CarResume.back(drive.copy(playing = false), 3, at + 60_000L)!!
        assertEquals("org.example.music", b.music)
        assertFalse(b.play)
    }

    @Test fun afterHalfAnHourOnlyTheAppsComeBack() {
        val b = CarResume.back(drive, 3, at + CarResume.FRESH_MS + 1)!!
        assertEquals(CarBeside.Last.App("org.example.podcasts"), b.last)
        assertEquals(listOf("org.example.music", "org.example.podcasts"), b.beside)
        assertEquals("org.example.music", b.music)
        assertEquals(setOf("org.example.music"), b.played)
        assertFalse(b.play)
        assertFalse(b.route)
        // A clock that went back counts as old.
        assertFalse(CarResume.back(drive, 3, at - 1)!!.play)
    }

    @Test fun endedByYouKeepsNothingTheCarGoingKeepsIt() {
        assertTrue(CarResume.keeps(CarWhy.CAR_GONE))
        assertTrue(CarResume.keeps(null, shutdown = true))
        assertFalse(CarResume.keeps(CarWhy.ENDED_BY_YOU))
        assertFalse(CarResume.keeps(CarWhy.TIMEOUT))
        assertFalse(CarResume.keeps(null))
    }

    @Test fun anotherCarOrNoneGetsNothing() {
        assertNull(CarResume.back(drive, 4, at + 1))
        assertNull(CarResume.back(drive, null, at + 1))
        assertNull(CarResume.back(null, 3, at + 1))
    }

    @Test fun switchOffGetsNothing() {
        assertNull(CarResume.back(drive, 3, at + 1, on = false))
    }

    @Test fun theKeptFormHoldsOnlyPackageNamesFlagsAndATime() {
        val dirty = drive.copy(
            last = CarBeside.Last.App("Bohemian Rhapsody"), beside = listOf("org.example.music", "123 Main Street"),
            played = setOf("org.example.music", "Queen - A Night at the Opera"), music = "Now playing: news",
        )
        val o = JSONObject(CarResume.encode(dirty))
        val keys = o.keys().asSequence().toSet()
        assertTrue(keys.toString(), setOf("v", "car", "map", "last", "beside", "played", "route", "music", "playing", "at").containsAll(keys))
        for (k in keys) when (val v = o.get(k)) {
            is String -> assertTrue("$k=$v", CarResume.isPkg(v))
            is JSONArray -> for (i in 0 until v.length()) assertTrue("$k=${v.get(i)}", CarResume.isPkg(v.getString(i)))
            is Boolean, is Int, is Long -> {}
            else -> throw AssertionError("$k is ${v.javaClass}")
        }
        assertFalse(o.has("last"))
        assertFalse(o.has("music"))
        assertFalse(o.getBoolean("playing"))
        assertEquals(at, o.getLong("at"))
        assertEquals(3, o.getInt("car"))
    }

    @Test fun theKeptFormReadsBack() {
        assertEquals(drive, CarResume.decode(CarResume.encode(drive)))
        val map = drive.copy(last = CarBeside.Last.Map)
        assertEquals(map, CarResume.decode(CarResume.encode(map)))
        assertNull(CarResume.decode("not json"))
        assertNull(CarResume.decode(null))
        assertNull(CarResume.decode("""{"v":2,"car":3}"""))
    }

    /** fix-car-resume-143-b: car A's apps are never written as car B's. */
    @Test fun anotherCarEndsTheFirstCarsDriveKeptAndStartsItsOwn() {
        // CarMode.kt's end with another car connected: car 3 went, car 4 is here.
        val ending = CarState(phase = CarPhase.ENDING, car = 3, since = at, endsAt = at + 10, present = setOf(4), startedBy = CarWhy.CAR_CONNECTED)
        val (connected, fx) = CarModeMachine.on(ending, CarInput.Tick(at + 20), CarSettings())
        assertEquals(4, connected.car)
        val gone = CarResume.step(ending, connected, fx.filterIsInstance<CarEffect.Logged>().firstOrNull { !it.on }?.why)
        assertEquals(CarResume.Step(ends = true, why = CarWhy.CAR_GONE, starts = false), gone)
        val (active, _) = CarModeMachine.on(connected, CarInput.Started(at + 30), CarSettings())
        assertEquals(4, active.car)
        assertEquals(CarResume.Step(ends = false, why = null, starts = true), CarResume.step(connected, active, null))
        // On all along but for another car: car 3's drive ends kept, car 4's starts.
        val a3 = CarState(phase = CarPhase.ACTIVE, car = 3, since = at)
        assertEquals(CarResume.Step(true, CarWhy.CAR_GONE, true), CarResume.step(a3, a3.copy(car = 4), null))
        assertTrue(CarResume.keeps(CarResume.step(a3, a3.copy(car = 4), CarWhy.ENDED_BY_YOU).why))
        // Car mode for no car picking up the car, and the same car back in its grace: one drive.
        assertEquals(CarResume.Step(false, null, false), CarResume.step(a3.copy(car = null), a3, null))
        assertEquals(CarResume.Step(false, null, false), CarResume.step(a3.copy(phase = CarPhase.ENDING, endsAt = at), a3, null))
        // From off, and ended by you.
        assertEquals(CarResume.Step(false, null, true), CarResume.step(CarState(), a3, null))
        assertEquals(CarResume.Step(true, CarWhy.ENDED_BY_YOU, false), CarResume.step(a3, CarState(), CarWhy.ENDED_BY_YOU))
    }

    @Test fun aForgottenCarKeepsNothing() {
        val mem = DeviceMemory(devices = listOf(RememberedDevice(3, DeviceRole.CAR, DeviceFamily.OTHER, "")))
        assertEquals(listOf(4), CarResume.forgotten(listOf(3, 4), mem))
        assertEquals(listOf(3, 4), CarResume.forgotten(listOf(3, 4), DeviceMemory()))
        assertEquals(emptyList<Int>(), CarResume.forgotten(emptyList(), mem))
    }

    @Test fun whatWaitsForTheUnlockGoesBackJustAfterItOrNever() {
        assertEquals(CarResume.Reopen.WAIT, CarResume.afterUnlock(null, at + 60 * 60_000L))
        assertEquals(CarResume.Reopen.OPEN, CarResume.afterUnlock(at, at))
        assertEquals(CarResume.Reopen.OPEN, CarResume.afterUnlock(at, at + CarResume.UNLOCK_REOPEN_MS))
        assertEquals(CarResume.Reopen.DROP, CarResume.afterUnlock(at, at + CarResume.UNLOCK_REOPEN_MS + 1))
        assertEquals(CarResume.Reopen.DROP, CarResume.afterUnlock(at, at + 20 * 60_000L))
        assertEquals(CarResume.Reopen.DROP, CarResume.afterUnlock(at, at - 1))
    }

    @Test fun theSwitchIsOnByDefaultAndKeptOff() {
        assertTrue(CarSettings().resume)
        assertFalse(CarSettings().toJson().has("resume"))
        assertFalse(CarSettings.fromJson(CarSettings(resume = false).toJson()).resume)
    }

    /** car-directions-2: car mode resume brings back which side of the bottom swap showed. */
    @Test fun theBottomSwapComesBack() {
        val s = CarSession(car = 3, swapped = true, at = 1_000)
        val d = CarResume.decode(CarResume.encode(s))!!
        assertEquals(true, d.swapped)
        assertEquals(true, CarResume.back(d, 3, 2_000)!!.swapped)
        assertEquals(true, CarResume.back(d, 3, 1_000 + CarResume.FRESH_MS + 1)!!.swapped)
        assertEquals(false, CarResume.decode(CarResume.encode(s.copy(swapped = false)))!!.swapped)
        assertEquals(false, CarResume.decode("""{"v":1,"car":3}""")!!.swapped)
    }
}
