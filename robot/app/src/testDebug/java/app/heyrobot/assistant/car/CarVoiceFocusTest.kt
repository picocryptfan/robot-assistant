// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.media.AudioManager
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.heyrobot.core.output.VolumePolicy
import app.heyrobot.voice.AndroidTextToSpeech
import app.heyrobot.voice.TurnFocus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAudioManager
import org.robolectric.shadows.ShadowTextToSpeech

/**
 * polish-car-5-test, C-5.1: Robot's voice and the maps app's turn instructions take turns. Robot is answering ("what's
 * the weather" / « quel temps il fait ») with the phone's own voice when the maps app says "In 200 metres, turn right"
 * (« Dans 200 mètres, tournez à droite »): Android tells Robot with a short focus loss. Robot's voice stops for the
 * instruction, says the cut sentence again once it ends, and doesn't take the focus back while it plays.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarVoiceFocusTest {
    @get:Rule val timeLimit: TestRule = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }

    private val app get() = RuntimeEnvironment.getApplication()
    private val audio: ShadowAudioManager get() = shadowOf(app.getSystemService(AudioManager::class.java))
    private val voices = mutableListOf<AndroidTextToSpeech>()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Before fun freshAudio() {
        // TurnFocus keeps the first AudioManager it saw; a test JVM makes a new Application (and AudioManager) per test.
        TurnFocus::class.java.getDeclaredField("audio").apply { isAccessible = true }.set(null, null)
        TurnFocus.volume(VolumePolicy.DUCK_OTHERS) // a short answer: other sound lowers, as on the phone
    }

    @After fun quiet() {
        for (v in voices) runCatching { v.stop(); v.release() }
        TurnFocus.end(now = true)
        idle()
    }

    /** Robot's phone voice, ready, starts saying [sentence]; returns the engine's record of what it said. */
    private fun saying(sentence: String): ShadowTextToSpeech {
        val v = AndroidTextToSpeech(app, "").also { voices += it }
        val engine = Shadow.extract<ShadowTextToSpeech>(ShadowTextToSpeech.getLastTextToSpeechInstance())
        engine.onInitListener.onInit(TextToSpeech.SUCCESS)
        idle()
        val starts = holdEachSentenceOpen(engine)
        v.speak(sentence)
        idle()
        assertEquals("the phone's voice has started the sentence and is still saying it", 1, starts.size)
        return engine
    }

    /**
     * Robolectric's engine posts onStart, then from it onDone, so one idle() would end the sentence before the turn
     * instruction comes. The engine's word that a sentence ended is held back (the sentence is still being said);
     * everything else reaches Robot as sent. Returns the ids the engine started.
     */
    private fun holdEachSentenceOpen(engine: ShadowTextToSpeech): List<String?> {
        val robots = engine.utteranceProgressListener
        assertNotNull("Robot's voice listens to the phone's voice", robots)
        val starts = mutableListOf<String?>()
        ShadowTextToSpeech.getLastTextToSpeechInstance().setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { starts += utteranceId; robots.onStart(utteranceId) }
            override fun onDone(utteranceId: String?) = Unit // still being said
            @Deprecated("Deprecated in Java") // l10n: not text (a note for developers)
            override fun onError(utteranceId: String?) = robots.onError(utteranceId)
            override fun onError(utteranceId: String?, errorCode: Int) = robots.onError(utteranceId, errorCode)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = robots.onStop(utteranceId, interrupted)
        })
        return starts
    }

    private fun robotsAsk(lang: String): ShadowAudioManager.AudioFocusRequest {
        val r = audio.lastAudioFocusRequest
        assertNotNull("$lang: Robot's voice asked Android for the audio focus", r)
        return r!!
    }

    private fun aTurnInstructionMidSentence(lang: String, sentence: String, word: String) {
        val engine = saying(sentence)
        val said = engine.spokenTextList.toList()
        assertEquals("$lang: Robot starts its answer: $said", 1, said.size)
        assertTrue("$lang: it's the answer asked for: $said", said[0].contains(word))
        val ask = robotsAsk(lang)
        // The maps app's turn instruction starts.
        ask.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        idle()
        assertTrue("$lang: Robot's voice stops while the turn instruction plays", engine.isStopped)
        // The instruction ends.
        ask.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        idle()
        assertEquals("$lang: after the instruction the cut sentence is said again from its start, once", listOf(said[0], said[0]), engine.spokenTextList.toList())
    }

    // C-5.1 (a): fails on 9a5901c1b at "pause when ducked": the request has no setWillPauseWhenDucked(true), so Android
    // ducks Robot's voice under the instruction (or never tells Robot, with the phone's voice in another app) instead of telling it.
    @Test fun robotAsksToBeToldOfATurnInstructionNotDuckedUnderIt() {
        saying("It's 3 degrees and cloudy in Halifax this afternoon.")
        assertTrue("Robot's ask lets Android tell it of a turn instruction (pause when ducked) instead of ducking it",
            robotsAsk("EN").audioFocusRequest.willPauseWhenDucked())
    }

    // C-5.1 (a): fails on 9a5901c1b at "Robot's voice stops": TurnFocus's listener acts only on AUDIOFOCUS_LOSS.
    @Test fun aTurnInstructionMidAnswerStopsRobotThenTheSentenceIsSaidAgain() =
        aTurnInstructionMidSentence("EN", "It's 3 degrees and cloudy in Halifax this afternoon.", "Halifax")

    // C-5.1 (a): as above, in French.
    @Test fun aTurnInstructionMidAnswerStopsRobotThenTheSentenceIsSaidAgainInFrench() =
        aTurnInstructionMidSentence("FR", "Il fait 3 degrés et c'est nuageux à Halifax cet après-midi.", "Halifax")

    // C-5.1 (C2's short-loss state): fails on 9a5901c1b at "no new ask": a longer sentence later in the answer turns the
    // duck into a pause with a new request, which takes the focus back from the maps app and cuts its instruction off.
    @Test fun robotDoesntTakeTheFocusBackWhileATurnInstructionPlays() {
        saying("It's 3 degrees and cloudy in Halifax this afternoon.")
        val ask = robotsAsk("EN")
        assertEquals("a short answer only lowers other sound", AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, ask.durationHint)
        ask.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        idle()
        TurnFocus.volume(VolumePolicy.PAUSE_OTHERS) // the answer's next sentence is long
        idle()
        assertSame("no new ask for the focus while the turn instruction plays", ask.audioFocusRequest, audio.lastAudioFocusRequest?.audioFocusRequest)
    }
}
