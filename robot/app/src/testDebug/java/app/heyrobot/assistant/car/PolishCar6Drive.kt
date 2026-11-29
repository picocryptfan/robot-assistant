// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.Manifest
import android.app.Application
import android.media.AudioManager
import android.os.Looper
import android.os.PowerManager
import app.heyrobot.assistant.RobotVoiceService
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.assistant.handsfree.HandsFreeHub
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.car.CarInput
import app.heyrobot.core.car.CarModeMachine
import app.heyrobot.core.car.CarSettings
import app.heyrobot.core.car.CarState
import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import app.heyrobot.voice.TextToSpeech
import org.junit.After
import org.junit.Before
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * polish-car-6 (calls and the battery come first): the drive its tests share. Robot's voice is a fake that keeps what
 * it says; a call is Android's audio mode, as apps see it; the screen is lit; car mode starts as on the phone (the car
 * connects, car mode's service comes up and calls serviceStarted, the machine's Started). No Timeout rule: nothing here
 * waits on a latch, and a Timeout rule moves a Robolectric test off its main looper.
 */
abstract class PolishCar6Drive {
    protected class Voice : TextToSpeech {
        val said = mutableListOf<String>()
        override fun speak(sentence: String) { said += sentence }
        override fun stop() {}
        override val isSpeaking = false
        override fun configure(rate: Float, voice: String) {}
        override fun setListener(listener: TextToSpeech.Listener?) {}
        override fun release() {}
    }

    protected val voice = Voice()
    protected val app: Application get() = RuntimeEnvironment.getApplication()
    private val car = DeviceMemory().remember(SeenDevice(RouteType.BT_SCO, "MyCar", "XX:XX:XX:XX:12:34"), DeviceRole.CAR, 0)!!.first.byNumber(1)!!

    protected fun field(c: Class<*>, name: String) = c.getDeclaredField(name).apply { isAccessible = true }
    protected fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** The phone's call state: MODE_RINGTONE, MODE_IN_CALL, MODE_CALL_SCREENING, MODE_IN_COMMUNICATION or MODE_NORMAL. */
    protected fun phone(mode: Int) {
        app.getSystemService(AudioManager::class.java).mode = mode
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Before fun drive() {
        field(VoiceHub::class.java, "app").set(null, app)
        field(VoiceHub::class.java, "tts").set(null, voice)
        field(HandsFreeHub::class.java, "session").set(null, null)
        field(CarModeController::class.java, "state").set(null, CarState())
        CarModeController.screenUp = false
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(true)
    }

    @After fun parked() {
        field(CarModeController::class.java, "state").set(null, CarState())
        CarModeController.screenUp = false
        field(VoiceHub::class.java, "active").set(null, false)
        field(VoiceHub::class.java, "loaded").set(null, RobotSettings())
        RobotVoiceService.instance = null
    }

    /** The car connects and car mode's service comes up. */
    protected fun carModeStarts() {
        val connected = CarModeMachine.on(CarState(), CarInput.CarSeen(car, System.currentTimeMillis()), CarSettings()).first
        field(CarModeController::class.java, "state").set(null, connected)
        CarModeController.serviceStarted()
        pass(5_000)
    }

    /** The drive is over: car mode off, what it said and opened forgotten. */
    protected fun carModeOff() {
        field(CarModeController::class.java, "state").set(null, CarState())
        voice.said.clear()
        carScreens()
    }

    /** How many times the car screen opened since the last look. */
    protected fun carScreens(): Int {
        var n = 0
        while (true) {
            val i = shadowOf(app).nextStartedActivity ?: return n
            if (i.component?.className == CarModeActivity::class.java.name) n++
        }
    }

    /** "Hey robot" is set up and would listen but for the phone's power (VoiceHub.wantListening's other terms hold). */
    protected fun wakeWordReady(settings: RobotSettings = RobotSettings()) {
        field(VoiceHub::class.java, "loaded").set(null, settings)
        field(VoiceHub::class.java, "active").set(null, true)
        RobotVoiceService.instance = Robolectric.buildService(RobotVoiceService::class.java).get()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    protected fun batterySaver(on: Boolean) {
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(on)
        shadowOf(Looper.getMainLooper()).idle()
    }
}
