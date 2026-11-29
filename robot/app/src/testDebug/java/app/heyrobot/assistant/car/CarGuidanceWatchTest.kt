// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import app.heyrobot.core.car.CarDirectionsHold
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioManager
import java.time.Duration

/**
 * polish-car-5 round c: car mode's announcement hold. While car mode is on, CarGuidanceWatch reads Android's playback list;
 * a message that comes while your maps app's voice guidance plays waits (HandsFreeMessages.busy reads
 * CarDirectionsHold.Guidance.waits) and is announced once the instruction ends (the hold hears the end, once).
 * HandsFreeMessages' own queue isn't reached here (its decide needs the messages link): a phone row does that.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarGuidanceWatchTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val audio: ShadowAudioManager get() = shadowOf(app.getSystemService(AudioManager::class.java))
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    /** What the announcement hold hears: an instruction started (true) or ended (false). */
    private val heard = mutableListOf<Boolean>()
    private val guidance = AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
    private val music = AudioAttributes.USAGE_MEDIA

    @Before fun carModeOn() {
        CarDirectionsHold.Guidance.seen(false, SystemClock.elapsedRealtime())
        CarDirectionsHold.Guidance.watch { heard += it }
        CarGuidanceWatch.car(app, true)
        idle()
    }

    @After fun carModeOff() {
        CarGuidanceWatch.car(app, false)
        idle()
    }

    /** Android's playback list now: a player per usage. */
    private fun playing(vararg usages: Int) {
        audio.setActivePlaybackConfigurationsFor(usages.map { AudioAttributes.Builder().setUsage(it).build() }, true)
        idle()
    }

    /** A message that comes now waits (HandsFreeMessages.busy). */
    private fun aMessageWaits() = CarDirectionsHold.Guidance.waits(SystemClock.elapsedRealtime())

    @Test fun aMessageDuringATurnInstructionWaitsAndComesOnceItEnds() {
        // "In 300 metres, turn right onto Barrington Street": 4 s of your maps app's voice.
        playing(guidance)
        assertTrue("a text that comes now waits for the instruction", aMessageWaits())
        pass(4_000)
        assertTrue("still waiting 4 s into it", aMessageWaits())
        playing()
        assertFalse("the instruction is over: the message is announced", aMessageWaits())
        assertEquals("the hold hears the instruction start and end, once each", listOf(true, false), heard)
    }

    @Test fun aMessageDuringAFrenchInstructionOverMusicComesWhenTheInstructionEnds() {
        // « Dans 500 mètres, prenez la sortie 12 vers Dartmouth », over your music, which plays on after it.
        playing(music)
        assertFalse("music alone holds no message", aMessageWaits())
        playing(music, guidance)
        assertTrue("the instruction holds the message", aMessageWaits())
        pass(5_000)
        playing(music)
        assertFalse("the instruction ended: the message comes, though the music plays on", aMessageWaits())
        assertEquals(listOf(true, false), heard)
    }

    @Test fun anInstructionThatNeverLeavesTheListHoldsAMessageAtMostTheCap() {
        playing(guidance)
        pass(CarDirectionsHold.Guidance.CAP_MS - 500)
        assertTrue("9.5 s on, still held", aMessageWaits())
        pass(1_000)
        assertFalse("past the 10 s cap a message no longer waits", aMessageWaits())
    }

    @Test fun carModeEndingDuringAnInstructionLetsTheMessageCome() {
        playing(guidance)
        assertTrue(aMessageWaits())
        CarGuidanceWatch.car(app, false)
        idle()
        assertFalse("car mode is off: nothing holds the message", aMessageWaits())
        assertEquals(listOf(true, false), heard)
        playing(guidance)
        assertFalse("with car mode off the maps app's voice isn't watched", aMessageWaits())
    }
}
