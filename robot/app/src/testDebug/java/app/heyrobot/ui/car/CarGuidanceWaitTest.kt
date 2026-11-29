// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import android.media.AudioAttributes
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import app.heyrobot.assistant.car.CarModeController
import app.heyrobot.voice.AndroidTextToSpeech
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowTextToSpeech

/**
 * polish-car-5-test, C-5.1 (b, c): in car mode the maps app is already saying "In 200 metres, turn right" (« Dans 200
 * mètres, tournez à droite ») when Robot's answer is ready. The answer waits for the instruction to end, then is said
 * once. Reached through Android's playback list (a navigation-guidance player), as the alarm watch reads alarms.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarGuidanceWaitTest {
    @get:Rule(order = -2) val timeout = CarDrive.timeLimit()
    @get:Rule(order = -1) val drive = CarDrive.on()

    private val audio get() = shadowOf(CarDrive.app.getSystemService(AudioManager::class.java))
    private val guidance = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val voices = mutableListOf<AndroidTextToSpeech>()

    @After fun quiet() {
        audio.setActivePlaybackConfigurationsFor(emptyList(), true)
        for (v in voices) runCatching { v.stop(); v.release() }
        CarDrive.idle()
    }

    private fun anAnswerReadyDuringATurnInstruction(lang: String, sentence: String, word: String) {
        assertTrue("$lang: car mode is on", CarModeController.on)
        audio.setActivePlaybackConfigurationsFor(listOf(guidance), true) // the maps app's instruction starts
        CarDrive.idle()
        val v = AndroidTextToSpeech(CarDrive.app, "").also { voices += it }
        val engine = Shadow.extract<ShadowTextToSpeech>(ShadowTextToSpeech.getLastTextToSpeechInstance())
        engine.onInitListener.onInit(TextToSpeech.SUCCESS)
        CarDrive.idle()
        v.speak(sentence)
        CarDrive.idle()
        assertEquals("$lang: Robot says nothing while the turn instruction plays", emptyList<String>(), engine.spokenTextList.toList())
        audio.setActivePlaybackConfigurationsFor(emptyList(), true) // the instruction ends
        CarDrive.idle()
        val said = engine.spokenTextList.toList()
        assertEquals("$lang: the answer is said once the instruction ends, once: $said", 1, said.size)
        assertTrue("$lang: it's the answer asked for: $said", said[0].contains(word))
    }

    // C-5.1 (b, c): fails on 9a5901c1b at "Robot says nothing": nothing in Robot watches for a navigation-guidance player.
    @Test fun anAnswerReadyDuringATurnInstructionWaitsForItToEnd() =
        anAnswerReadyDuringATurnInstruction("EN", "It's 3 degrees and cloudy in Halifax this afternoon.", "Halifax")

    // C-5.1 (b, c): as above, in French.
    @Test fun anAnswerReadyDuringATurnInstructionWaitsForItToEndInFrench() =
        anAnswerReadyDuringATurnInstruction("FR", "Il fait 3 degrés et c'est nuageux à Halifax cet après-midi.", "Halifax")
}
