// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import app.heyrobot.assistant.music.MusicDoor
import app.heyrobot.assistant.music.PanelMusic
import app.heyrobot.core.car.CarResume
import app.heyrobot.core.car.CarSession
import app.heyrobot.core.everyday.EverydaySettings
import app.heyrobot.core.everyday.MusicApp
import app.heyrobot.core.music.MusicPlayCode
import app.heyrobot.core.music.PlayRequest
import app.heyrobot.core.output.MusicAction
import app.heyrobot.sys.MusicApps
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder

/**
 * polish-car-6's later part C-6.4 (docs/plans/2.0-later.md §4; docs/ops/reports/polish-car-mode-findings.md:397, low):
 * the music you had going comes back on in the car, never from the phone in your pocket. "My podcast started playing out
 * of my pocket instead of the car." / « Mon balado a commencé à jouer dans ma poche au lieu de l'auto. » Back in the same
 * car within 30 minutes, car mode keeps Play for your music app (CarResume.back) and sends it only once Android plays
 * media through that car (its A2DP or LE audio entry among media's devices, not just listed), re-checked as the device
 * list changes (devicesChanged), after the 3 s floor and before a deadline; past it, no Play. A car paired for calls only
 * never plays on its own. Play is what reaches your music app (PanelMusic's port: playIn, or a media key). No words: the
 * same in English and French. Both rows fail on the base at their assertEquals: resume() sends Play 3 s after "Car mode
 * on." whatever plays media (CarModeController.kt:399-401). The rows that need the car's own media link (media 8 s
 * later: Play then, once) are phone rows: Robolectric's audio devices carry no address, so no car is matched here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PolishCar6MusicWaitsForCarTest : PolishCar6Drive() {
    private val podcasts = "com.example.podcasts"
    private val played = mutableListOf<String>()
    private var phonePort: PanelMusic.Port? = null

    /** Your music app as PanelMusic reaches it: what got Play (or a media key) is kept. */
    private inner class Player : PanelMusic.Port {
        override fun settings(): EverydaySettings = TODO("not reached by car mode's Play")
        override fun save(app: MusicApp?) {}
        override val carMode = true
        override val wakePhrases = emptyList<String>()
        override fun playingAsAsked() = false
        override fun playingNow() = false
        override fun key(a: MusicAction): Boolean { played += "key ${a.name}"; return true }
        override fun yieldFocus() {}
        override fun cue() {}
        override val phoneLockOn = false
        override fun lockAllows(pkg: String) = true
        override fun apps(): List<MusicApps.Found> = emptyList()
        override fun pin(f: MusicApps.Found): MusicApp? = null
        override fun check(app: MusicApp): MusicApps.PinNow = TODO("not reached by car mode's Play")
        override suspend fun play(app: MusicApp, r: PlayRequest, before: () -> Unit): MusicPlayCode = TODO("not reached by car mode's Play")
        override suspend fun now(app: MusicApp): Pair<MusicPlayCode, MusicDoor.Now?> = TODO("not reached by car mode's Play")
        override suspend fun reported(app: MusicApp) = false
        override suspend fun playIn(pkg: String): Boolean { played += pkg; return true }
        override suspend fun wait(ms: Long) {}
        override fun clock() = System.currentTimeMillis()
    }

    @Before fun music() {
        phonePort = PanelMusic.port
        PanelMusic.port = Player()
        // The last drive in this car (car 1), a minute ago: your podcast app was playing.
        app.getSharedPreferences("car", Context.MODE_PRIVATE).edit()
            .putString("resume_1", CarResume.encode(CarSession(1, music = podcasts, playing = true, at = System.currentTimeMillis() - 60_000))).commit()
    }

    @After fun musicBack() {
        phonePort?.let { PanelMusic.port = it }
        app.getSharedPreferences("car", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** What Android lists as outputs now. */
    private fun outputs(vararg types: Int) =
        shadowOf(app.getSystemService(AudioManager::class.java)).setOutputDevices(types.map { AudioDeviceInfoBuilder.newBuilder().setType(it).build() })

    /** A car paired for calls only (its call link, nothing for media): your podcast doesn't start on the phone, then or later. */
    @Test fun aCarForCallsOnlyNeverPlaysFromThePocket() {
        outputs(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        carModeStarts()
        pass(40_000)
        assertEquals("Play with media on the phone's own speaker", emptyList<String>(), played)
    }

    /** The car's call link is up and earbuds still hold media (an A2DP entry that isn't the car's): no Play, the list changing or not. */
    @Test fun earbudsHoldingMediaGetNoPlay() {
        outputs(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        carModeStarts()
        CarModeController.devicesChanged()
        pass(40_000)
        assertEquals("Play with media on the earbuds, not the car", emptyList<String>(), played)
    }

    private var linked = false
    private var realLink: (() -> Boolean)? = null

    /** polish-car-6-b: the car's media link as a test sets it (mediaLink), put back after. */
    @Before fun link() { realLink = CarModeController.mediaLink; CarModeController.mediaLink = { linked } }

    @After fun unlink() { realLink?.let { CarModeController.mediaLink = it } }

    // polish-car-6-b F2: fails at 4034c7d94 at "no Play during the call": the kept Play (CarModeController.kt:420)
    // checks the drive, the floor and the media link, not the call, and callChanged (:587-595) doesn't look again.
    /** You're on a call as you get in and the car links media: Play waits out the call, past the 30 s, then goes out once. */
    @Test fun aCallWhenMediaLinksHoldsPlayUntilItEnds() {
        linked = true
        phone(AudioManager.MODE_IN_CALL)
        carModeStarts()
        pass(40_000)
        assertEquals("no Play during the call", emptyList<String>(), played)
        phone(AudioManager.MODE_NORMAL)
        pass(1_000)
        assertEquals("the call ends: one Play", listOf(podcasts), played)
        CarModeController.devicesChanged()
        pass(40_000)
        assertEquals("and only one", listOf(podcasts), played)
    }

    // polish-car-6-b, the C-6.4 neighbour that must still hold (a phone row until mediaLink): passes at 4034c7d94.
    /** The car's calls link first and its media 8 s later: one Play then, none after. */
    @Test fun mediaEightSecondsAfterCallsPlaysOnce() {
        carModeStarts()
        pass(3_000)
        assertEquals("calls only so far: no Play", emptyList<String>(), played)
        linked = true
        CarModeController.devicesChanged()
        pass(1_000)
        assertEquals("media 8 s after calls: one Play", listOf(podcasts), played)
        CarModeController.devicesChanged()
        pass(40_000)
        assertEquals("once", listOf(podcasts), played)
    }
}
