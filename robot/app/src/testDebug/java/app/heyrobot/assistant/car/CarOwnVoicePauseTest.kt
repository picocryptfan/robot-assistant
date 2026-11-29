// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.media.AudioTrack
import android.os.Looper
import android.os.SystemClock
import app.heyrobot.core.car.CarDirectionsHold
import app.heyrobot.voice.SherpaTextToSpeech
import app.heyrobot.voice.TurnFocus
import app.heyrobot.voice.VoiceEngines
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.internal.TimeLimitedStatement
import java.nio.file.Files
import java.time.Duration

/**
 * polish-car-5 round c (the check's item 1): driving with Robot's own voice, your maps app's turn instruction starts after
 * the line's last sentence went to the track. The track pauses for it; the rest of the line must wait, not be thrown
 * away, and be said once the instruction ends, once. An announcement listens only after its whole question was said.
 * The engine (native) can't run here, so the line is the frames already on the track, as after its last sentence, and
 * the voice's own drain runs on a thread of the test. Robolectric's clock moves only by hand: the instruction's seconds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarOwnVoicePauseTest {
    @get:Rule val timeLimit: TestRule = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }

    private val app get() = RuntimeEnvironment.getApplication()
    private val rate = SherpaTextToSpeech.SAMPLE_RATE.toLong()
    private var voice: SherpaTextToSpeech? = null
    private var drain: Thread? = null

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    /** Real time for the drain to look again (every 25 ms); Robot's clock doesn't move meanwhile. */
    private fun settle() = Thread.sleep(300)
    /** [ms] pass on Robot's clock (an instruction, a gap). */
    private fun pass(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        settle()
    }
    /** Your maps app's turn instruction starts ([on]) or ends, as car mode's guidance watch sees its player. */
    private fun instruction(on: Boolean) {
        CarDirectionsHold.Guidance.seen(on, SystemClock.elapsedRealtime())
        idle()
        settle()
    }

    @Before fun fresh() {
        TurnFocus::class.java.getDeclaredField("audio").apply { isAccessible = true }.set(null, null)
        CarDirectionsHold.Guidance.seen(false, SystemClock.elapsedRealtime())
        idle()
    }

    @After fun quiet() {
        runCatching { voice?.stop() }
        drain?.join(2_000)
        CarDirectionsHold.Guidance.seen(false, SystemClock.elapsedRealtime())
        TurnFocus.end(now = true)
        idle()
    }

    private fun field(name: String) = SherpaTextToSpeech::class.java.getDeclaredField(name).apply { isAccessible = true }
    /** The line is still being said: Robot's voice reports itself speaking (an announcement listens once it stops). */
    private fun SherpaTextToSpeech.lineOn(): Boolean = field("speaking").getBoolean(this)
    /** Frames of the line on the track: its rest, waiting to play. */
    private fun SherpaTextToSpeech.lineFrames(): Long = field("written").getLong(this)
    private fun SherpaTextToSpeech.lineTrack(): AudioTrack? = field("track").get(this) as AudioTrack?
    private fun SherpaTextToSpeech.piecesLeft(): Int = (field("queue").get(this) as Collection<*>).size

    /** Robot's own voice is saying a line whose last sentence is on the track, [frames] of it not played yet. */
    private fun sayingTheLastSentence(frames: Long): SherpaTextToSpeech {
        VoiceEngines.init(app, Files.createTempDirectory("own-voice").toFile())
        val slot = { name: String -> VoiceEngines::class.java.getDeclaredField(name).apply { isAccessible = true }.get(null) }
        val make = SherpaTextToSpeech::class.java.declaredConstructors.first { it.parameterCount == 3 }.apply { isAccessible = true }
        val s = make.newInstance(app, slot("kokoroSlot"), slot("kittenSlot")) as SherpaTextToSpeech
        voice = s
        val ensure = SherpaTextToSpeech::class.java.getDeclaredMethod("ensureTrack", Int::class.javaPrimitiveType).apply { isAccessible = true }
        val t = ensure.invoke(s, SherpaTextToSpeech.SAMPLE_RATE) as AudioTrack?
        assertNotNull("Robot's voice has a track to play on", t)
        t!!.play()
        field("written").setLong(s, frames)
        field("speaking").setBoolean(s, true)
        field("pumping").setBoolean(s, true)
        val pump = SherpaTextToSpeech::class.java.getDeclaredMethod("pump").apply { isAccessible = true }
        drain = Thread { runCatching { pump.invoke(s) } }.apply { isDaemon = true; start() }
        settle()
        assertTrue("the line is being said", s.lineOn())
        return s
    }

    private fun saidToTheEnd(line: String, framesLeft: Long, instructionMs: Long) {
        val s = sayingTheLastSentence(framesLeft)
        instruction(true)
        assertTrue("$line: Robot's voice waits for the instruction", TurnFocus.waiting)
        assertEquals("$line: the track pauses where it is", AudioTrack.PLAYSTATE_PAUSED, s.lineTrack()?.playState)
        pass(instructionMs)
        assertTrue("$line: ${instructionMs / 1000} s into the instruction the line isn't over", s.lineOn())
        assertEquals("$line: the rest of the line is kept, not thrown away", framesLeft, s.lineFrames())
        instruction(false)
        assertFalse("$line: the instruction is over", TurnFocus.waiting)
        assertEquals("$line: the rest plays from where it paused", AudioTrack.PLAYSTATE_PLAYING, s.lineTrack()?.playState)
        assertTrue("$line: the rest is being said", s.lineOn())
        assertEquals("$line: said once: nothing written again", framesLeft, s.lineFrames())
        assertEquals("$line: said once: nothing queued again", 0, s.piecesLeft())
        // A track that stops moving after the instruction still ends the run, as before.
        pass(3_000)
        assertFalse("$line: a track stuck after the instruction still ends the run", s.lineOn())
    }

    private fun askedInFull(question: String, framesLeft: Long, instructions: List<Long>) {
        val s = sayingTheLastSentence(framesLeft)
        for ((i, ms) in instructions.withIndex()) {
            instruction(true)
            pass(ms)
            assertTrue("$question: instruction ${i + 1}: Robot doesn't listen, the question isn't said yet", s.lineOn())
            assertEquals("$question: instruction ${i + 1}: the rest of the question is kept", framesLeft, s.lineFrames())
            instruction(false)
            assertEquals("$question: after instruction ${i + 1} the question plays on", AudioTrack.PLAYSTATE_PLAYING, s.lineTrack()?.playState)
            pass(400)
            assertTrue("$question: Robot doesn't listen while the question plays", s.lineOn())
        }
        assertEquals("$question: said once: nothing queued again", 0, s.piecesLeft())
        assertEquals("$question: said once: nothing written again", framesLeft, s.lineFrames())
    }

    @Test fun aWeatherAnswerCutByATurnInstructionIsSaidToItsEnd() = saidToTheEnd(
        "what's the weather: \"...cloudy in Halifax this afternoon, with a high of 12.\"", framesLeft = 3 * rate, instructionMs = 4_000)

    @Test fun aFrenchWeatherAnswerCutByATurnInstructionIsSaidToItsEnd() = saidToTheEnd(
        "quel temps fait-il : « ...nuageux à Halifax cet après-midi, maximum de 12. »", framesLeft = 5 * rate + rate / 2, instructionMs = 5_000)

    @Test fun anAnnouncementCutByATurnInstructionIsAskedInFullBeforeRobotListens() =
        askedInFull("Message from Marie. Read it?", framesLeft = rate * 3 / 2, instructions = listOf(4_000L))

    @Test fun aFrenchAnnouncementCutByTwoInstructionsIsAskedInFullBeforeRobotListens() =
        askedInFull("Message de Marie. Je le lis ?", framesLeft = 2 * rate, instructions = listOf(3_000L, 3_500L))
}
