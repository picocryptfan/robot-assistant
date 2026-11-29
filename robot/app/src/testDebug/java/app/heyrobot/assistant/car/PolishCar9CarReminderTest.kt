// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import android.os.PowerManager
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.assistant.handsfree.HandsFreeHub
import app.heyrobot.core.car.CarInput
import app.heyrobot.core.car.CarModeMachine
import app.heyrobot.core.car.CarSettings
import app.heyrobot.core.car.CarState
import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.ReadAloud
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import app.heyrobot.voice.TextToSpeech
import app.heyrobot.core.DeviceKind
import app.heyrobot.core.i18n.Langs
import app.heyrobot.sys.LockShade
import app.heyrobot.core.Moment
import app.heyrobot.core.MomentReminder
import app.heyrobot.core.MomentReminders
import app.heyrobot.sys.RoutineFiles
import app.heyrobot.assistant.routines.RoutineHub
import org.robolectric.internal.TimeLimitedStatement
import app.heyrobot.core.TriggerEvent
import android.media.AudioManager
import android.app.LocaleManager
import android.os.LocaleList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import app.heyrobot.core.output.OutputGuard
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.InvocationTargetException
import java.time.Duration
import java.time.ZonedDateTime

/**
 * polish-car-9 C-9.1 (2-0-testers-d: the must set's one row for this batch): "Remind me to stop for gas when I get in the
 * car" / « rappelle-moi de mettre de l'essence quand j'embarque dans l'auto ». The car connects, car mode starts and says
 * its line; then the reminder is said through the car, once: "Reminder: stop for gas." / « Rappel : mettre de l'essence. ».
 * The notice stays as the record. Car mode off: the notice only, as today. Locked and untrusted: "Unlock to hear it.",
 * never the words. The reminder goes off as on the phone, through RoutineHub's firing of the car's connect (its private
 * fire, by reflection: the presence tick's call) on the reminder as the router stores it. Robot's voice is a fake that
 * keeps the text handed to speech; car mode starts as in PolishCar6Drive (the machine's CarSeen, then serviceStarted).
 * Robolectric's clock moves only by hand. The car screen's pane isn't read here (the phone row does it).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PolishCar9CarReminderTest {
    @get:Rule val timeLimit: TestRule = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }

    private class Voice : TextToSpeech {
        val said = mutableListOf<String>()
        override fun speak(sentence: String) { said += sentence }
        override fun stop() {}
        override val isSpeaking = false
        override fun configure(rate: Float, voice: String) {}
        override fun setListener(listener: TextToSpeech.Listener?) {}
        override fun release() {}
    }

    private val voice = Voice()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val car = DeviceMemory().remember(SeenDevice(RouteType.BT_SCO, "MyCar", "XX:XX:XX:XX:12:34"), DeviceRole.CAR, 0)!!.first.byNumber(1)!!
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private val keyguard get() = shadowOf(app.getSystemService(KeyguardManager::class.java))
    private var langBefore: Any? = null

    private fun field(c: Class<*>, name: String) = c.getDeclaredField(name).apply { isAccessible = true }
    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    /** Five seconds on Robot's clock, a second at a time, with real time between for the routines' own thread. */
    private fun settle() = repeat(5) { pass(1_000); Thread.sleep(30) }
    private fun plain(s: String) = s.replace('\u00A0', ' ').replace('\u202F', ' ').replace('\u2019', '\'')
    private val said: List<String> get() = voice.said.map(::plain)

    @Before fun drive() {
        field(VoiceHub::class.java, "app").set(null, app)
        field(VoiceHub::class.java, "tts").set(null, voice)
        field(HandsFreeHub::class.java, "session").set(null, null)
        field(CarModeController::class.java, "state").set(null, CarState())
        // A reminder held for the unlock now stays queued: each test starts with car mode's queue empty, as with its state.
        (field(CarReminderLine::class.java, "queue").get(null) as MutableCollection<*>).clear()
        field(CarReminderLine::class.java, "unlockSaid").setBoolean(null, false)
        CarModeController.screenUp = false
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(true)
        // R-3.1 (develop/2.0): a moment goes off only while its notice can be posted, so notifications are on, as the
        // notice the rows read as the record says (fix-20-merge-c 3).
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        RoutineHub.init(app)
        // init returns once RoutineHub has a context, so it kept the first test's: its files and shade are this test's here.
        field(RoutineHub::class.java, "app").set(null, app)
    }

    @After fun parked() {
        field(CarModeController::class.java, "state").set(null, CarState())
        CarModeController.screenUp = false
        keyguard.setKeyguardLocked(false)
        audio.mode = AudioManager.MODE_NORMAL
        app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()
    }

    /** As "Remind me to … when I get in the car" leaves it in moments.json. */
    private fun forTheCar(id: String, text: String, created: Long = System.currentTimeMillis()): MomentReminder {
        val r = MomentReminder(id, text, Moment.CAR_ON, created)
        assertNotNull(RoutineFiles.store(app).editMoments { MomentReminders.add(it, r) })
        return r
    }

    /** The routines' side of the car connecting: RoutineHub fires the connect, as its presence tick does. */
    private fun routinesSeeTheCar() {
        val fire = RoutineHub::class.java.getDeclaredMethod("fire", TriggerEvent::class.java, ZonedDateTime::class.java, java.lang.Boolean.TYPE)
            .apply { isAccessible = true }
        try {
            fire.invoke(RoutineHub, TriggerEvent.Device(DeviceKind.CAR, "XX:XX:XX:XX:12:34", true), ZonedDateTime.now(), false)
        } catch (e: InvocationTargetException) {
            throw e.cause ?: e
        }
        settle()
    }

    /** Car mode's side of the same connect: the machine sees the car and asks for its service. */
    private fun carModeSeesTheCar() {
        val connected = CarModeMachine.on(CarState(), CarInput.CarSeen(car, System.currentTimeMillis()), CarSettings()).first
        field(CarModeController::class.java, "state").set(null, connected)
    }

    /** Car mode's service comes up: car mode is on and says its line. */
    private fun carModeOn() {
        CarModeController.serviceStarted()
        pass(5_000)
    }

    /** The notice's words in the shade, or null. */
    private fun notice(r: MomentReminder): String? = app.getSystemService(NotificationManager::class.java).activeNotifications
        .firstOrNull { it.id == LockShade.MOMENT_ID && it.tag == MomentReminders.noticeTag(r) }
        ?.notification?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun saidOnceAfter(first: String, line: String) {
        assertTrue("control: car mode said its own line ($said)", first in said)
        assertEquals("said once: $line ($said)", 1, said.count { it == line })
        assertTrue("after car mode's line ($said)", said.indexOf(line) > said.indexOf(first))
    }

    /** C-9.1, the person's words. Fails on the base at "said once": RoutineHub.momentsStep only posts the silent notice. */
    @Test fun remindMeToStopForGasWhenIGetInTheCarIsSaidAfterCarModeOn() {
        val r = forTheCar("m-gas01", "stop for gas")
        carModeSeesTheCar(); carModeOn()
        routinesSeeTheCar()
        assertEquals("control: the notice stays as the record", "stop for gas", notice(r))
        saidOnceAfter(CAR_ON_EN, "Reminder: stop for gas.")
    }

    /**
     * C-9.1 (the finding's (2)): it goes off on the same connect that starts car mode, before car mode is on (five seconds
     * before: the hold's cap must be longer). It waits for car mode's line, then is said once. Fails on the base at "said once".
     */
    @Test fun goingOffAsTheCarConnectsItWaitsForCarModesLine() {
        forTheCar("m-gas02", "stop for gas")
        carModeSeesTheCar()
        routinesSeeTheCar()
        assertFalse("not before car mode is on ($said)", "Reminder: stop for gas." in said)
        carModeOn(); settle()
        saidOnceAfter(CAR_ON_EN, "Reminder: stop for gas.")
    }

    /** C-9.1, a typo ("remind me to stop for gaz when i get in teh car"): the words as you set them. Fails on the base at "said once". */
    @Test fun aTypoStopForGazIsSaidAsSet() {
        forTheCar("m-gaz04", "stop for gaz")
        carModeSeesTheCar(); carModeOn()
        routinesSeeTheCar()
        saidOnceAfter(CAR_ON_EN, "Reminder: stop for gaz.")
    }

    /** C-9.1, two set for the car ("… stop for gas", then "… call Sam"): each said once, in the order set. Fails on the base at "said once". */
    @Test fun twoForTheCarAreEachSaidOnceInOrder() {
        val t = System.currentTimeMillis()
        forTheCar("m-gas05", "stop for gas", t)
        forTheCar("m-sam05", "call Sam", t + 1)
        carModeSeesTheCar(); carModeOn()
        routinesSeeTheCar()
        saidOnceAfter(CAR_ON_EN, "Reminder: stop for gas.")
        saidOnceAfter("Reminder: stop for gas.", "Reminder: call Sam.")
    }

    /** C-9.1, the follow-up drive: a one-off isn't said on the next one. Fails on the base at the first drive's "said once". */
    @Test fun theNextDriveDoesntSayItAgain() {
        forTheCar("m-gas06", "stop for gas")
        carModeSeesTheCar(); carModeOn()
        routinesSeeTheCar()
        saidOnceAfter(CAR_ON_EN, "Reminder: stop for gas.")
        field(CarModeController::class.java, "state").set(null, CarState())
        voice.said.clear()
        carModeSeesTheCar(); carModeOn()
        routinesSeeTheCar()
        assertTrue("control: the second drive's car mode line ($said)", CAR_ON_EN in said)
        assertFalse("not said again ($said)", said.any { it.startsWith("Reminder:") })
    }

    /**
     * C-9.1 (the finding's (3)): locked, in a session that isn't trusted, car mode says "Unlock to hear it."
     * (HandsFreeStrings.unlockToHear) and never the words. Fails on the base at "said once: Unlock to hear it.".
     */
    @Test fun lockedAndUntrustedItSaysUnlockToHearItNeverTheWords() {
        keyguard.setIsDeviceSecure(true)
        keyguard.setKeyguardLocked(true)
        forTheCar("m-gas07", "stop for gas")
        carModeSeesTheCar(); carModeOn()
        assertFalse("control: the session isn't trusted", CarModeController.trusted)
        routinesSeeTheCar()
        assertFalse("never the words ($said)", said.any { "gas" in it })
        assertFalse("never asks to unlock ($said)", said.any { "Unlock" in it })
        saidOnceAfter(CAR_ON_EN, "A reminder is waiting.")
    }

    /** C-9.1 guard, passes on the base: car mode off, the silent notice only, as today; nothing said. */
    @Test fun carModeOffItIsTheNoticeOnlyAsToday() {
        val r = forTheCar("m-gas08", "stop for gas")
        routinesSeeTheCar()
        assertEquals("stop for gas", notice(r))
        assertEquals(emptyList<String>(), said)
    }

    /**
     * check-polish-car-9 finding 1: locked outside the trusted session, then unlocked within 2 minutes: the words are said
     * once (the guard keeps it for the unlock, OutputGuard's Keep.UNLOCK). Fails on the base at "said once: Reminder: stop
     * for gas.": the reminder left the queue with "Unlock to hear it.".
     */
    @Test fun lockedThenUnlockedWithinTwoMinutesTheWordsAreSaidOnce() {
        keyguard.setIsDeviceSecure(true)
        keyguard.setKeyguardLocked(true)
        forTheCar("m-gas09", "stop for gas")
        carModeSeesTheCar(); carModeOn()
        assertFalse("control: the session isn't trusted", CarModeController.trusted)
        routinesSeeTheCar()
        assertFalse("control: not while locked ($said)", said.any { "gas" in it })
        pass(60_000)
        keyguard.setKeyguardLocked(false)
        settle()
        saidOnceAfter(CAR_ON_EN, "Reminder: stop for gas.")
    }

    /** Finding 1, two at once while locked: one waiting line, not two; unlocked, each said once in order. Fails on the base at "one waiting line". */
    @Test fun twoLockedAtOnceOneWaitingLineNotTwo() {
        keyguard.setIsDeviceSecure(true)
        keyguard.setKeyguardLocked(true)
        val t = System.currentTimeMillis()
        forTheCar("m-gas10", "stop for gas", t)
        forTheCar("m-sam10", "call Sam", t + 1)
        carModeSeesTheCar(); carModeOn()
        routinesSeeTheCar()
        assertEquals("one waiting line, not two ($said)", 1, said.count { it == "A reminder is waiting." })
        keyguard.setKeyguardLocked(false)
        settle()
        saidOnceAfter(CAR_ON_EN, "Reminder: stop for gas.")
        saidOnceAfter("Reminder: stop for gas.", "Reminder: call Sam.")
    }

    /**
     * Finding 2 (the main session's call): a reminder during a 3-minute call waits for the call's end, car mode still on,
     * then is said. Fails on the base at "said once": the 2-minute cap dropped it during the call.
     */
    @Test fun aReminderDuringAThreeMinuteCallIsSaidAfterTheCallEnds() {
        forTheCar("m-gas11", "stop for gas")
        carModeSeesTheCar(); carModeOn()
        audio.mode = AudioManager.MODE_IN_CALL
        routinesSeeTheCar()
        pass(180_000)
        assertFalse("not during the call ($said)", said.any { it.startsWith("Reminder:") })
        audio.mode = AudioManager.MODE_NORMAL
        settle()
        saidOnceAfter(CAR_ON_EN, "Reminder: stop for gas.")
    }

    /** C-9.1 in French: « Rappel: mettre de l'essence. » after « Mode auto activé. », the voice's form (VoiceForm: no space before « : »). */
    @Test fun inFrenchRappelIsSaidInCarMode() {
        app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags("fr-CA")
        forTheCar("m-ess12", "mettre de l'essence")
        carModeSeesTheCar(); carModeOn()
        routinesSeeTheCar()
        saidOnceAfter(CAR_ON_FR, "Rappel: mettre de l'essence.")
    }

    /** polish-car-9-c (b): in car mode Robot never asks to unlock; in French « Un rappel t'attend. », never « Déverrouille ». Fails at 8586338ee at "never asks to unlock". */
    @Test fun inFrenchLockedAndUntrustedAReminderIsWaitingNeverUnlock() {
        app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags("fr-CA")
        keyguard.setIsDeviceSecure(true)
        keyguard.setKeyguardLocked(true)
        forTheCar("m-ess13", "mettre de l'essence")
        carModeSeesTheCar(); carModeOn()
        assertFalse("control: the session isn't trusted", CarModeController.trusted)
        routinesSeeTheCar()
        assertFalse("never the words ($said)", said.any { "essence" in it })
        assertFalse("never asks to unlock ($said)", said.any { "Déverrouille" in it })
        saidOnceAfter(CAR_ON_FR, "Un rappel t'attend.")
    }

    /** polish-car-9-c (a): asked in the car's session, a long reminder while driving is shortened as a long answer is. Fails at 8586338ee at "shortened". */
    @Test fun aLongReminderWhileDrivingIsShortened() {
        forTheCar("m-long14", "stop for gas at the station on Main Street, then pick up milk, bread, eggs and coffee at the corner store, drop the library books at the branch on Elm, and call Sam about the cabin before he leaves at six")
        carModeSeesTheCar(); carModeOn()
        routinesSeeTheCar()
        assertTrue("control: car mode said its own line ($said)", CAR_ON_EN in said)
        assertTrue("shortened ($said)", said.any { it.startsWith("Reminder: stop for gas") && it.endsWith("\u2026") && it.length <= OutputGuard.DRIVING_MAX_CHARS + 1 })
        assertFalse("never the whole note ($said)", said.any { "leaves at six" in it })
    }

    /** polish-car-9-c (a): the car not trusted, read aloud at "ask each time", unlocked: your own note is said, no question. A guard: passes at 8586338ee too. */
    @Test fun untrustedAtAskUnlockedTheWordsAreSaidNoQuestion() {
        assertEquals("control: read aloud asks", ReadAloud.ASK, HandsFreeHub.car.settings.readAloud)
        forTheCar("m-gas15", "stop for gas")
        carModeSeesTheCar(); carModeOn()
        assertFalse("control: the session isn't trusted", CarModeController.trusted)
        routinesSeeTheCar()
        assertFalse("no question ($said)", said.any { it.endsWith("?") })
        saidOnceAfter(CAR_ON_EN, "Reminder: stop for gas.")
    }

    private companion object {
        const val CAR_ON_EN = "Car mode on."
        const val CAR_ON_FR = "Mode auto activ\u00e9."
    }
}
