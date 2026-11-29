// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import app.heyrobot.core.ListenWhy
import app.heyrobot.core.car.CarWakeLine
import android.media.AudioAttributes
import android.media.AudioManager
import app.heyrobot.sys.FeedbackFiles
import app.heyrobot.core.car.CarBottomSaid
import app.heyrobot.core.car.CarHalvesPhrase
import app.heyrobot.assistant.Phase
import app.heyrobot.assistant.PanelController
import app.heyrobot.core.car.CarGate
import app.heyrobot.core.car.CarTurnEnd
import app.heyrobot.core.car.CarBeside
import app.heyrobot.core.car.CarResume
import app.heyrobot.core.car.CarSession
import app.heyrobot.assistant.music.PanelMusic
import app.heyrobot.core.output.MusicAction
import app.heyrobot.core.car.CarTurn
import app.heyrobot.core.car.CarWhy
import app.heyrobot.lock.LockSignals
import app.heyrobot.core.i18n.HandsFreeStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.Playback
import app.heyrobot.core.headset.EntryKind
import app.heyrobot.core.output.SessionKind
import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import app.heyrobot.sys.ProtectedBroadcasts
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.service.notification.Condition
import app.heyrobot.assistant.RobotVoiceService
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.assistant.handsfree.HandsFreeHub
import app.heyrobot.assistant.handsfree.PanelHandsFree
import app.heyrobot.assistant.routines.RoutineSpeakingService
import app.heyrobot.core.RLog
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.car.CarEffect
import app.heyrobot.core.car.CarInput
import app.heyrobot.core.car.CarModeMachine
import app.heyrobot.core.car.CarNavigate
import app.heyrobot.core.car.CarPhase
import app.heyrobot.core.car.CarSettings
import app.heyrobot.core.car.CarState
import app.heyrobot.core.car.NavDestination
import app.heyrobot.core.car.NavPlan
import app.heyrobot.core.car.CarOpen
import app.heyrobot.core.i18n.LockStrings
import app.heyrobot.core.output.spoken
import app.heyrobot.lock.PhoneLockNow
import app.heyrobot.sys.MapsApps
import app.heyrobot.core.output.DevicePresence
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.Line
import app.heyrobot.core.output.Presence
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import app.heyrobot.sys.Assistant
import app.heyrobot.sys.AudioDevices
import app.heyrobot.sys.HandsFreeFiles
import app.heyrobot.voice.SessionRoute
import kotlinx.coroutines.launch

/** How long after a show a session must exist, and how long Android may take to open one. EST. */
private const val QUIET_CHECK_MS = 2_000L
private const val SHOW_CHECK_MS = 1_500L
/** The panel waits for the reply's last words: this often, at most this many times. EST. */
private const val CLOSE_STEP_MS = 300L
private const val CLOSE_TRIES = 200

// VOICE PROCESS (0.8). Car mode: core's CarModeMachine decides, this carries it out.
// Your car connecting (the device list, while car mode is on in Settings and a car is added) starts it in under a
// second; it ends 30 s after the car goes. On: the speaking service in the foreground with the car's notification
// (routines' RoutineSpeakingService, mediaPlayback: car mode speaks with the screen off for the whole drive), "Car mode
// on." through the car, the car screen if the screen is on, the trusted session after one unlock in the car (in memory
// only: a :voice restart ends it), Do Not Disturb's "Driving (Robot)" rule only with that switch and its access. Nothing
// waits for when you park (1.0): what needs the screen opens as it would outside the car. Main thread.

object CarModeController {
    private val app: Context get() = VoiceHub.app
    private val main get() = VoiceHub.main

    var state = CarState(); private set
    private var presence = Presence()
    private var running = false
    // polish-car-6 (C-6.2): the call watch while car mode is on, session or not; a call that began with the car screen in
    // front (or that Robot placed) brings it back once when it ends.
    private var modeListener: AudioManager.OnModeChangedListener? = null
    private var modeAm: AudioManager? = null
    private var inCall = false
    private var callFromCar = false
    private var unlock: BroadcastReceiver? = null
    private var leftoversCleared = false
    /** Screens showing car mode (CarModeActivity), told when it changes. */
    private val watchers = mutableListOf<() -> Unit>()

    val on: Boolean get() = state.on

    /** Robot opened a route since car mode came on: the car screen shows "Back to map" (handoff-car-media-maps). */
    @Volatile var routeThisDrive = false; private set

    /** A route opened in your maps app (the car screen, "navigate home", a tool's route): remembered for this drive only. */
    fun routeOpened() {
        if (on) { lastBeside = CarBeside.Last.Map; changed() }
        if (!on || routeThisDrive) return
        routeThisDrive = true
        changed()
        main.post { watchers.toList().forEach { it() } }
    }

    /** Car functions work on the lock screen now (the trusted session). */
    val trusted: Boolean get() = CarGate.trustedNow(state.trustedAt(System.currentTimeMillis()), PhoneLockNow.someoneElse(app))

    /** Car mode listens for your car: on in Settings with a car added, or running. */
    val wantsDevices: Boolean get() = running && HandsFreeHub.car.on && (CarSettings.hasCar(HandsFreeHub.memory) || state.phase != CarPhase.OFF)

    private val settings: CarSettings get() = HandsFreeFiles.store(app).carSettings()

    val END_TEXT = Line(HandsFreeStrings.endingCar())

    /** HandsFreeHub.reload: Settings changed (car mode turned off ends it), and the devices are read again. */
    fun reload() {
        running = true
        if (!leftoversCleared) {
            leftoversCleared = true
            for (e in CarModeMachine.leftovers(state)) try { apply(e) } catch (t: Throwable) { RLog.w("car_effect", t) }
        }
        if (!HandsFreeHub.car.on && state.phase != CarPhase.OFF) input(CarInput.End(now()))
        if (!settings.resume) clearKept(null) else dropForgotten()
        devicesChanged()
        reconcile()
        if (on) VoiceHub.listenTuning()
    }

    fun stop() {
        // Robot's voice stopping isn't you ending the drive: what it had is kept (feat-car-resume-143).
        shutdown = true
        try { if (state.phase != CarPhase.OFF) input(CarInput.End(now())) } finally { shutdown = false }
        running = false
        presence = Presence()
        reconcile()
    }

    /** "Car mode", "I'm driving", the notification's Start, the car screen. */
    fun start() = input(CarInput.Start(now()))

    /** The app's Car mode button and its shortcut (1.2.4): car mode for no car, until you end it. */
    fun startByHand() = input(CarInput.Start(now(), byHand = true))

    /** "End car mode", the notification's End, the car screen's End. */
    fun end() = input(CarInput.End(now()))

    fun watch(w: () -> Unit) { watchers += w }
    fun unwatch(w: () -> Unit) { watchers -= w }

    private fun now() = System.currentTimeMillis()

    private const val UI_MODE_PREF = "android_car_mode_on"

    // ------------------------------------------------------------------ your car

    /** The device list changed: remembered cars connecting or gone (car mode counts its own grace). */
    fun devicesChanged() {
        playIfCarMedia()
        if (!running || !HandsFreeHub.car.on) return
        tickIfDue()
        CarModeMachine.forgotten(state, HandsFreeHub.memory, now()).forEach { input(it) }
        val seen = HandsFreeHub.devices().filter { it.sink }
        val (p, events) = DevicePresence.onDevices(presence, HandsFreeHub.memory, seen, now()) { 0L }
        presence = p
        for (e in events) {
            if (e.device.role != DeviceRole.CAR) continue
            VoiceLog.add(VoiceEvent.DEVICE_PRESENCE, if (e.connected) 1 else 0, e.device.number, 2)
            input(if (e.connected) CarInput.CarSeen(e.device, e.at) else CarInput.CarGone(e.device, e.at))
        }
    }

    /** A timer that slept through its moment runs now: the screen came on, or a device changed. */
    private fun tickIfDue() {
        if (CarModeMachine.due(state, now())) input(CarInput.Tick(now()))
    }

    /** The car this car mode is for, as Android lists it now (its call entry first), or null. */
    fun carSeen(): SeenDevice? {
        if (!on) return null
        val car = state.car?.let { HandsFreeHub.memory.byNumber(it) } ?: return null
        return HandsFreeHub.devices().filter { it.sink && HandsFreeHub.memory.find(it, DeviceRole.CAR)?.number == car.number }
            .sortedBy { if (it.type == RouteType.BT_SCO) 0 else 1 }.firstOrNull()
    }

    /** The app last put beside the car screen this drive: the screen's way back to your map follows it. */
    @Volatile var lastBeside: CarBeside.Last? = null; private set
    /** Apps car mode saw playing this drive: only these and your music app may take the tile with a paused song. */
    val playedThisDrive: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Apps Robot put beside the car screen this drive, oldest first: the Maps button's swap picks the one last used. */
    val besideThisDrive: MutableList<String> = java.util.concurrent.CopyOnWriteArrayList()

    fun besideOpened(last: CarBeside.Last) {
        if (!on) return
        lastBeside = last
        if (last is CarBeside.Last.App) { besideThisDrive.remove(last.pkg); besideThisDrive.add(last.pkg) }
        changed()
        main.post { watchers.toList().forEach { it() } }
    }

    /** The car screen is in front or split: Talk, the car's button and "hey robot" open no panel (handoff item 3). */
    @Volatile var screenUp = false
        set(v) { field = v; if (v) screenOwed = false }
    /** This show has no panel, so the car screen shows its lines. */
    @Volatile var quietTurn = false; private set
    /** Android didn't take a show without a window this drive: the panel opens, and closes when the reply has been spoken. */
    @Volatile private var windowNeeded = false

    /**
     * Asked as the session prepares a show from [source] (null for anything not Robot's own): whether it has no panel.
     * [trusted]: Robot's own show or the system's (ShowGate.userShow). fix-car-stay: with the car screen up, any of them, the
     * screen capture's aside (its crop needs the panel) and the lock screen's button (fix-car-stay-b: its panel
     * waits for a tap on the mic, as in 1.3.0); with no car or headset the phone's mic hears it (CarTurn.listensOnPhone).
     */
    fun prepareShow(source: String?, trusted: Boolean): Boolean {
        quietTurn = CarTurn.quiet(on, screenUp, trusted && source != RobotVoiceService.SRC_CAPTURE && source != RobotVoiceService.SRC_KEYGUARD, windowNeeded)
        notifyWatchers()
        return quietTurn
    }

    /** The session opened with no panel but no question came of it (nothing to wait for): it closes, and the mic with it. */
    fun quietShown() {
        listenHeld = 0
        if (quietTurn) main.postDelayed({ quietCheck() }, QUIET_CHECK_MS)
    }

    /** fix-car-stay-b: idle polls in a row held only for a listen Robot said would come (CarTurnEnd.listenHeld). */
    private var listenHeld = 0

    /** fix-car-stay: a turn with no panel the phone's mic hears stays while it listens, thinks, asks or speaks (CarTurnEnd.quietDone). */
    private fun quietCheck() {
        if (!quietTurn) return
        val s = PanelController.state.value
        // fix-car-stay-b: idle isn't done while a card waits for a yes or Robot is about to listen for an answer; fix-car-stay-c:
        // nor while a reply waits out its 3 seconds or is on its way (closing would leave it unsent).
        val idle = s.phase == Phase.IDLE
        val speaking = VoiceHub.tts.isSpeaking
        listenHeld = CarTurnEnd.listenHeld(listenHeld, PanelController.listenComing, idle, speaking)
        val waits = CarTurnLines.of(s)?.ui?.ask != null || CarTurnEnd.listenHolds(listenHeld) || CarTurnLines.sending(s)
        if (CarTurnEnd.quietDone(quietTurn, PanelHandsFree.active, idle, speaking, waits)) PanelController.hideAfterAnnouncement()
        else main.postDelayed({ quietCheck() }, QUIET_CHECK_MS)
    }

    /** fix-car-stay: the car screen's own opener while it's started (CarModeActivity): an app Robot opens goes beside it. */
    @Volatile var besideOpener: ((Intent) -> Boolean)? = null

    /** Opens [i] beside the car screen while it's up (CarSplitOpen); null when it isn't, and the caller opens it as before. */
    fun openBeside(i: Intent): Boolean? = if (on && screenUp) besideOpener?.invoke(i) else null

    @Volatile private var refusedSplit = false

    /** Android put the app over the car screen, not beside it (core CarSplit.covered): the car screen comes back and says so. */
    fun splitRefused() {
        refusedSplit = true
        main.post { openScreen() }
    }

    /** Whether the car screen has that to say (once). */
    fun takeRefusedSplit(): Boolean = refusedSplit.also { refusedSplit = false }

    fun sessionHidden() {
        privateTurn = false
        if (!quietTurn) return
        quietTurn = false
        notifyWatchers()
    }

    /** A private answer is on show in this turn: the car screen draws it, so it takes the session's FLAG_SECURE too. */
    @Volatile var privateTurn = false; private set

    fun secure(on: Boolean) {
        privateTurn = on
        notifyWatchers()
    }

    /** Android said it couldn't show a session: from now on this drive it has a window. [again] shows it. */
    fun showFailed(source: String?, again: () -> Unit) {
        val fromCar = source == RobotVoiceService.SRC_HEADSET || source == RobotVoiceService.SRC_WAKE
        if (!on || !screenUp || !fromCar || windowNeeded) return
        windowNeeded = true
        quietTurn = false
        again()
    }

    /** The question is over: with the car screen up the panel goes once the reply has been spoken, window or none. */
    fun turnEnded() {
        if (CarTurnEnd.closes(quietTurn, on, screenUp)) main.post { closeWhenSaid(CLOSE_TRIES) }
    }

    /** Whether a question heard through a session ([session]) or not leaves a text box that stays (CarTurnEnd.boxStays). */
    fun boxStays(session: Boolean): Boolean = CarTurnEnd.boxStays(quietTurn, on, screenUp, session)

    private fun closeWhenSaid(tries: Int, held: Boolean = false) {
        // fix-car-stay-d: closing in a reply's 3 seconds would leave it unsent and nothing said (onHide, stopWindow).
        // fix-car-stay-g: what held it goes on (held), so a question said in the reply's 3 seconds is answered first.
        val sending = CarTurnLines.sending(PanelController.state.value)
        if (CarTurnEnd.closeWaits(VoiceHub.tts.isSpeaking, sending, tries)) main.postDelayed({ closeWhenSaid(tries - 1, held || sending) }, CLOSE_STEP_MS)
        else if (!PanelHandsFree.active) PanelController.hideAfterAnnouncement(held = held)
    }

    private fun notifyWatchers() { main.post { watchers.toList().forEach { it() } } }

    // ------------------------------------------------------------------ the drive's session (feat-car-resume-143)

    private const val RESUME_PREF = "resume_"
    /** After car mode starts again, play waits this long: "Car mode on." is said first. EST. */
    private const val PLAY_AFTER_MS = 3_000L
    /** polish-car-6 (C-6.4): a kept Play that found no media link to this car by then is dropped; Play stays on the tile. EST. */
    private const val PLAY_DEADLINE_MS = 30_000L
    /** The kept Play waiting for Android to play media through this car: its app, its drive (state.since), and whether the 3 s floor has passed. */
    private class KeptPlay(val pkg: String, val since: Long) { @Volatile var floorPassed = false; @Volatile var late = false }
    @Volatile private var keptPlay: KeptPlay? = null
    @Volatile private var shutdown = false
    /** The music app on the tile (one this drive saw playing, or your pinned one) and whether it played. */
    @Volatile private var music: String? = null
    @Volatile private var musicPlaying = false
    /** car-directions-2: the bottom swap shows its other side; kept for car mode resume. */
    @Volatile var bottomSwapped = false; private set

    fun swapBottom(on: Boolean) {
        bottomSwapped = on
        changed()
    }
    /** What goes back beside the car screen once it's up and the locks allow it: the only app Robot opens by itself. */
    @Volatile private var reopen: CarBeside.Last? = null
    /** fix-car-resume-143-b: what waits for your unlock (the phone was locked), and your unlock since (CarResume.afterUnlock). */
    @Volatile private var reopenLocked: CarBeside.Last? = null
    @Volatile private var unlockedAt: Long? = null
    /** polish-car-1 (C-1.1): ShowCarScreen met a dark screen: the car screen opens at your unlock, once, in this drive. */
    @Volatile private var screenOwed = false
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private val saveRun = Runnable { val car = state.car; if (state.phase == CarPhase.ACTIVE && car != null) write(car) }

    private fun prefs() = app.getSharedPreferences("car", Context.MODE_PRIVATE)

    /** Something kept changed: written a moment after the last change, while car mode runs in a car. */
    private fun changed() {
        if (!on) return
        main.removeCallbacks(saveRun)
        main.postDelayed(saveRun, CarResume.SAVE_AFTER_MS)
    }

    private fun saveNow() {
        main.removeCallbacks(saveRun)
        state.car?.let { write(it) }
    }

    private fun write(car: Int) {
        if (!settings.resume) return
        val s = CarSession(car, lastBeside?.takeIf { it != CarBeside.Last.Unknown }, besideThisDrive.toList(), playedThisDrive.toSet(), routeThisDrive, music, musicPlaying, now(), bottomSwapped)
        prefs().edit().putString(RESUME_PREF + car, CarResume.encode(s)).apply()
    }

    /** [car]'s kept drive, or every car's (null): ended by you, or the switch is off. */
    private fun clearKept(car: Int?) {
        val p = prefs()
        val keys = if (car != null) listOf(RESUME_PREF + car) else p.all.keys.filter { it.startsWith(RESUME_PREF) }
        if (keys.isNotEmpty()) p.edit().apply { keys.forEach { remove(it) } }.apply()
    }

    /** fix-car-resume-143-b: a car you forgot keeps nothing (CarResume.forgotten). */
    private fun dropForgotten() {
        val kept = prefs().all.keys.mapNotNull { k -> k.takeIf { it.startsWith(RESUME_PREF) }?.removePrefix(RESUME_PREF)?.toIntOrNull() }
        CarResume.forgotten(kept, HandsFreeHub.memory).forEach { clearKept(it) }
    }

    /** Car mode ended for [why]: the car going (or Robot's voice stopping) keeps the drive, you ending it clears it. */
    private fun ended(why: CarWhy?, was: CarState) {
        main.removeCallbacks(saveRun)
        val car = was.car ?: return
        if (!CarResume.keeps(why, shutdown)) clearKept(car)
        else if (was.phase == CarPhase.ACTIVE) write(car)
    }

    /** Car mode is on again: in the same car, what it had comes back (CarResume.back). */
    private fun resume() {
        val car = state.car ?: return
        val back = CarResume.back(CarResume.decode(prefs().getString(RESUME_PREF + car, null)), car, now(), settings.resume) ?: return
        lastBeside = back.last
        back.beside.forEach { besideThisDrive.remove(it); besideThisDrive.add(it) }
        playedThisDrive.addAll(back.played)
        routeThisDrive = back.route
        bottomSwapped = back.swapped
        music = back.music
        musicPlaying = back.play
        reopen = back.last
        // fix-car-resume-143-b: in the kept app, not whichever played last, and only in the same drive.
        val since = state.since
        val play = back.music?.takeIf { back.play }
        // polish-car-6 (C-6.4): never from your pocket. Play waits for this car's media link, re-checked as devices change.
        val kept = play?.let { KeptPlay(it, since) }
        keptPlay = kept
        if (kept != null) {
            main.postDelayed({ kept.floorPassed = true; playIfCarMedia() }, PLAY_AFTER_MS)
            main.postDelayed({ dropKeptPlay(kept) }, PLAY_DEADLINE_MS)
        }
    }

    /** The kept Play goes out once, after the 3 s floor, in its own drive, when Android plays media through this car. */
    private fun playIfCarMedia() {
        val k = synchronized(this) {
            val k = keptPlay ?: return
            // Still this drive and not yet through the car: kept for the next device change. Otherwise taken, once.
            if (on && state.since == k.since && (!k.floorPassed || !mediaLink() || HandsFreeHub.callActive(unknownIsCall = true))) return
            keptPlay = null
            k
        }
        val play = k.pkg
        val since = k.since
        if (on && state.since == since) scope.launch { try { PanelMusic.carKey(MusicAction.PLAY, play) } catch (t: Throwable) { RLog.w("car_resume", t) } }
    }

    /** Past the deadline without the car's media link (a car paired for calls, earbuds holding media): no Play. */
    private fun dropKeptPlay(k: KeptPlay) {
        val dropped = synchronized(this) {
            // polish-car-6-b (F2): a call holds the kept Play past the deadline; callChanged looks again as it ends.
            if (keptPlay === k && HandsFreeHub.callActive(unknownIsCall = true)) { k.late = true; return }
            (keptPlay === k).also { if (it) keptPlay = null }
        }
        if (dropped) RLog.i("car_resume_no_media", "after_ms" to PLAY_DEADLINE_MS)
    }

    /** Whether this car links media now: [mediaInCar], or a test's own (Robolectric's devices carry no address). */
    internal var mediaLink: () -> Boolean = { mediaInCar() }

    /** Media plays through this car now: its A2DP or LE audio entry among media's devices, not only listed (RoutePlan.carPlan). */
    private fun mediaInCar(): Boolean = try {
        val car = carSeen()
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        car != null && app.getSystemService(AudioManager::class.java).getAudioDevicesForAttributes(attrs).map { AudioDevices.seen(app, it) }
            .any { it.samePhysical(car) && (it.type == RouteType.BT_A2DP || it.type == RouteType.BLE_HEADSET || it.type == RouteType.BLE_SPEAKER) }
    } catch (_: Throwable) { false }

    /** The car screen, once up: what goes back beside it, once. */
    fun takeReopen(): CarBeside.Last? {
        reopen?.let { reopen = null; return it }
        val kept = reopenLocked ?: return null
        return when (CarResume.afterUnlock(unlockedAt, now())) {
            CarResume.Reopen.WAIT -> null
            CarResume.Reopen.OPEN -> kept.also { reopenLocked = null }
            CarResume.Reopen.DROP -> { reopenLocked = null; null }
        }
    }

    /** The phone is locked: it waits for your unlock and goes back just after it, never at a later change in the drive. */
    fun keepReopen(last: CarBeside.Last) { if (on) { reopenLocked = last; unlockedAt = null } }

    /** The car screen's tile shows [pkg] ([playing]); only an app this drive saw playing or your pinned one ([pinned]) is kept. */
    fun tileNow(pkg: String?, playing: Boolean, pinned: String?) {
        if (!on) return
        val kept = pkg?.takeIf { it in playedThisDrive || it == pinned }
        val m = kept ?: music
        val p = playing && kept != null
        if (m == music && p == musicPlaying) return
        music = m
        musicPlaying = p
        changed()
    }

    // ------------------------------------------------------------------ the machine

    fun input(i: CarInput) {
        val was = state
        val (next, fx) = CarModeMachine.on(state, i, settings)
        // fix-feedback-voice-log: a mark said while driving lasts until 10 minutes after Car mode ends.
        if (state.on && !next.on) Thread { FeedbackFiles.carEnded(app) }.start()
        state = next
        // feat-car-resume-143: what you had as the car went is what comes back; nothing after it is written.
        if (was.phase == CarPhase.ACTIVE && next.phase == CarPhase.ENDING) saveNow()
        // fix-car-resume-143-b: car mode on for another car ends the first car's drive (kept) and starts the other's.
        val step = CarResume.step(was, next, fx.filterIsInstance<CarEffect.Logged>().firstOrNull { !it.on }?.why)
        if (step.ends) ended(step.why, was)
        if (!next.on || step.ends) { reopenLocked = null; callFromCar = false; wakeSaid.clear(); unlockedAt = null; screenOwed = false; routeThisDrive = false; bottomSwapped = false; lastBeside = null; playedThisDrive.clear(); besideThisDrive.clear(); windowNeeded = false; music = null; musicPlaying = false; reopen = null }
        if (i is CarInput.Unlocked) unlockedAt = i.at
        if (step.starts) resume()
        for (e in fx) try { apply(e) } catch (t: Throwable) { RLog.w("car_effect", t, "effect" to RLog.Code(e.javaClass.simpleName.lowercase())) }
        // polish-car-6 (C-6.3): a new drive says a wake-word pause once, after "Car mode on.".
        if (was.phase == CarPhase.CONNECTED && next.phase == CarPhase.ACTIVE) { wakeSaid.clear(); callFromCar = false; wakeChanged(VoiceHub.wakePause(), start = true) }
        reconcile()
        HandsFreeHub.reconcile()
        watchers.toList().forEach { it() }
    }

    private fun apply(e: CarEffect) {
        when (e) {
            CarEffect.StartService -> if (!RoutineSpeakingService.startCar(app)) input(CarInput.StartRefused(now()))
            CarEffect.StopService -> {
                RoutineSpeakingService.carEnded()
                CarNotices.ended(app)
            }
            is CarEffect.Notify -> CarNotices.startNotice(app)
            // polish-car-6 (C-6.2): car mode's own lines are never said over a call (OutputGuard rule 1).
            is CarEffect.Say -> if (!HandsFreeHub.callActive(unknownIsCall = true)) CarVoice.say(e.line.get(HandsFreeHub.lang))
            CarEffect.ShowCarScreen -> { val lit = screenOn(); if (lit) openScreen(); screenOwed = !lit }
            is CarEffect.CarModeFlag -> {
                if (!e.on) HandsFreeHub.session?.takeIf { it.kind == SessionKind.CAR }?.cancel()
                if (!e.on) CarVoice.letGo()
                VoiceHub.listenTuning()
            }
            is CarEffect.SetDnd -> CarDnd.set(app, e.on)
            is CarEffect.AndroidCarMode -> try {
                val ui = app.getSystemService(UiModeManager::class.java)
                // Off only if Robot turned it on: another app's Android car mode isn't Robot's to end.
                val prefs = app.getSharedPreferences("car", Context.MODE_PRIVATE)
                if (e.on) { ui.enableCarMode(0); prefs.edit().putBoolean(UI_MODE_PREF, true).apply() }
                else if (prefs.getBoolean(UI_MODE_PREF, false)) { ui.disableCarMode(0); prefs.edit().remove(UI_MODE_PREF).apply() }
            } catch (t: Throwable) { RLog.w("car_ui_mode", t) }
            is CarEffect.Trusted -> {
                VoiceLog.add(VoiceEvent.CAR_TRUSTED, if (e.on) 1 else 0, e.why.id)
                RoutineSpeakingService.refreshCar()
            }
            is CarEffect.Logged -> {
                VoiceLog.add(VoiceEvent.CAR_MODE, if (e.on) 1 else 0, e.why.id)
                // 1.1, Phone lock (§9.3): only car mode your remembered car started counts, never one you asked for.
                LockSignals.car(app, e.on, e.on && state.startedBy == CarWhy.CAR_CONNECTED && state.car != null)
                // polish-car-5 (C-5.1): the turn-instruction watch runs while car mode is on (from car mode's side: :lock names no assistant code).
                CarGuidanceWatch.car(app, e.on)
            }
            CarEffect.ClearLockCar -> LockSignals.car(app, false, false).also { CarGuidanceWatch.car(app, false) }
            is CarEffect.WakeAt -> main.postDelayed({ input(CarInput.Tick(now())) }, (e.at - now()).coerceAtLeast(0) + 50)
        }
    }

    /** RoutineSpeakingService is in the foreground with car mode's notification. */
    fun serviceStarted() {
        if (state.phase == CarPhase.CONNECTED) input(CarInput.Started(now(), HandsFreeHub.callActive(unknownIsCall = true)))
    }

    /** Android refused the service from the background: "Car connected · Start car mode" waits for your tap. */
    fun serviceRefused() {
        if (state.phase == CarPhase.CONNECTED) input(CarInput.StartRefused(now()))
    }

    private fun screenOn(): Boolean = try { app.getSystemService(PowerManager::class.java).isInteractive } catch (_: Throwable) { false }

    fun openScreen() {
        try {
            app.startActivity(Intent().setClassName(app.packageName, CarModeActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (t: Throwable) {
            RLog.w("car_screen", t)
        }
    }

    // ------------------------------------------------------------------ the unlock (trusted session)

    private fun reconcile() {
        val want = running && state.on
        if (want && unlock == null) {
            unlock = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    tickIfDue()
                    if (i.action == Intent.ACTION_USER_PRESENT) input(CarInput.Unlocked(now()))
                    // polish-car-1 (C-1.1): the car screen owed since a dark screen opens now (over the lock in the trusted session).
                    // Not in the end grace (polish-car-1-f, F1): it stays owed, for the car coming back in the grace.
                    if (screenOwed && state.phase == CarPhase.ACTIVE && !screenUp && !HandsFreeHub.callActive(unknownIsCall = true) && (i.action == Intent.ACTION_USER_PRESENT || trusted)) { screenOwed = false; openScreen() }
                }
            }.also { ProtectedBroadcasts.register(app, it, ProtectedBroadcasts.filter(Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON), main) }
        } else if (!want && unlock != null) {
            try { app.unregisterReceiver(unlock) } catch (_: Throwable) {}
            unlock = null
        }
        val am = if (state.on) try { app.getSystemService(AudioManager::class.java) } catch (_: Throwable) { null } else null
        if (am !== modeAm) {
            modeListener?.let { l -> try { modeAm?.removeOnModeChangedListener(l) } catch (_: Throwable) {} }
            modeListener = null
            modeAm = null
            if (am != null) try {
                val l = AudioManager.OnModeChangedListener { callChanged() }
                inCall = HandsFreeHub.callActive(unknownIsCall = true)
                am.addOnModeChangedListener(app.mainExecutor, l)
                modeListener = l
                modeAm = am
            } catch (t: Throwable) { RLog.w("car_mode_listener", t) }
        }
    }

    /** polish-car-6 (C-6.2): the phone's audio mode changed while car mode is on. */
    private fun callChanged() {
        if (HandsFreeHub.callActive(unknownIsCall = true)) {
            inCall = true
            // polish-car-6-b (F3): a call Robot placed is one that starts soon after it opened the dialer.
            if (screenUp || android.os.SystemClock.elapsedRealtime() - placedAt < PLACED_MS) { callFromCar = true; placedAt = Long.MIN_VALUE / 2 }
            return
        }
        // polish-car-6-b (F2): the kept Play the call held goes out now if this car links media; past its deadline, dropped.
        playIfCarMedia()
        keptPlay?.takeIf { it.late }?.let { dropKeptPlay(it) }
        if (!inCall && !state.screenHeld) return
        inCall = false
        val up = callFromCar
        callFromCar = false
        if (state.on && (up || state.screenHeld)) input(CarInput.CallEnded(now(), up))
    }

    /** polish-car-6 (C-6.2): Robot opens the dialer or places a call while car mode is on: the car screen comes back after it. */
    fun callPlaced() { if (on) placedAt = android.os.SystemClock.elapsedRealtime() }
    private var placedAt = Long.MIN_VALUE / 2
    private const val PLACED_MS = 60_000L

    // polish-car-6 (C-6.3): "hey robot" paused mid-drive is said once per drive and cause (core CarWakeLine).
    private var wakeBefore: ListenWhy? = null
    private val wakeSaid = mutableSetOf<ListenWhy>()

    /** VoiceHub.applyListening, on the main thread: the wake word's pause now (null: it listens). [start]: car mode just came on. */
    fun wakeChanged(now: ListenWhy?, start: Boolean = false) {
        val line = CarWakeLine.next(state.on, if (start) null else wakeBefore, now, wakeSaid)
        wakeBefore = now
        if (line != null && now != null) { wakeSaid += now; sayWhenQuiet(line, now, 0) }
    }

    /** Never over a call, a turn or Robot speaking: the next quiet moment, looked for every 2 s for up to 3 minutes. */
    private fun sayWhenQuiet(line: Line, cause: ListenWhy, tries: Int) {
        main.postDelayed({
            // polish-car-6-b (F1, F5): to the car only (its grace after it leaves counts as gone), while [cause] holds.
            if (state.on && (state.phase != CarPhase.ACTIVE || VoiceHub.wakePause() != cause)) RLog.i("car_wake_line", "gone" to true)
            else if (state.on) {
                val busy = HandsFreeHub.callActive(unknownIsCall = true) || HandsFreeHub.session != null || VoiceHub.tts.isSpeaking
                if (!busy) CarVoice.say(line.get(HandsFreeHub.lang))
                else if (tries < 90) sayWhenQuiet(line, cause, tries + 1)
                else RLog.i("car_wake_line", "dropped" to true)
            }
        }, 2_000)
    }

    // ------------------------------------------------------------------ the car screen's buttons

    /** Talk: the car's session, heard through the car, with no panel while the car screen is up. */
    fun talk() {
        showTalk()
        // Android may refuse a session with no window and not say so (below API 34's callback): then it gets one.
        main.postDelayed({
            if (on && screenUp && !windowNeeded && !PanelController.shown) { windowNeeded = true; showTalk() }
        }, SHOW_CHECK_MS)
    }

    private fun showTalk() {
        RobotVoiceService.instance?.show(RobotVoiceService.SRC_HEADSET, Bundle().apply { putString(HandsFreeHub.ARG_ENTRY, EntryKind.BVRA.name) })
    }

    /**
     * The car screen's Navigate home, from [here] (the position the screen found first, or null) in your maps app, beside
     * the car screen when Android allows it. Phone lock first, as the spoken one: only when every active lock has Maps on.
     * Off the main thread (it reads files and package signers).
     */
    /** The car screen's answer to "swap the bottom" and its kin, while it's up (set from onStart to onStop). */
    @Volatile var bottomScreen: ((CarHalvesPhrase) -> CarBottomSaid)? = null

    fun bottom(p: CarHalvesPhrase): CarBottomSaid =
        bottomScreen?.invoke(p) ?: CarBottomSaid.NOT_SHOWN

    fun navigateHome(ctx: Context, to: NavDestination = NavDestination.Home): String {
        val lang = HandsFreeHub.lang
        val s = settings
        val locked = Assistant.keyguard(ctx)
        val lockOn = PhoneLockNow.on(ctx)
        if (CarOpen.maps(locked, trusted, lockOn, lockOn && PhoneLockNow.mapsInCar(ctx)) == CarOpen.Gate.PHONE_LOCK) {
            val no = spoken(LockStrings.appClosed(), lang)
            CarVoice.say(no)
            return no
        }
        val plan = CarNavigate.plan(to, s, locked, trusted, lang)
        VoiceLog.add(VoiceEvent.CAR_NAV, plan.kind)
        val home = if (to == NavDestination.Work) s.work else s.home
        if (plan is NavPlan.Route && home != null) {
            val said = when (val o = MapsApps.open(ctx, MapsApps.route(ctx, home.lat to home.lon, home.label), launch = { CarSplitOpen.start(ctx, it) })) {
                MapsApps.Opened.Done -> { routeOpened(); plan.say }
                is MapsApps.Opened.Repick -> spoken(MapsApps.replacedText(), lang)
                MapsApps.Opened.None -> spoken(HandsFreeStrings.noOrganicMaps(), lang)
            }
            CarVoice.say(said)
            return said
        }
        CarVoice.say(plan.say)
        return plan.say
    }
}

/**
 * What car mode says by itself ("Car mode on."): through the car as a call when "Speak through the car as a call" is on
 * and the car's call route is there (cars mute their radio for it), released as soon as it is said; else as usual.
 */
object CarVoice {
    private val owner = Any()
    private var held = false

    fun say(text: String) {
        val app = VoiceHub.app
        // A session already routes Robot's voice.
        if (HandsFreeHub.session == null && !held && HandsFreeHub.car.settings.speakAsCall) {
            val sco = CarModeController.carSeen()?.takeIf { it.type == RouteType.BT_SCO }?.let { AudioDevices.info(app, it, outputs = true) }
            if (sco != null && SessionRoute.take(app, owner, sco)) {
                held = true
                VoiceHub.tts.setPlayback(Playback.CALL)
                VoiceHub.main.postDelayed(release, 400)
            } else if (sco != null) {
                // 1.4.2: refused (the car's call route not ready yet): nothing of it is held, and the line goes through
                // the car's media as usual.
                SessionRoute.release(app, owner)
            }
        }
        VoiceHub.tts.speak(text)
    }

    /** Car mode ended: nothing of car mode's own lines holds the call route once the one being said is done. */
    fun letGo() {
        VoiceHub.main.removeCallbacks(release)
        if (held) VoiceHub.main.post(release) else SessionRoute.release(VoiceHub.app, owner)
    }

    private val release: Runnable = object : Runnable {
        override fun run() {
            if (!held) return
            if (VoiceHub.tts.isSpeaking) return run { VoiceHub.main.postDelayed(this, 300) }
            held = false
            SessionRoute.release(VoiceHub.app, owner)
            // A headset session that began meanwhile set its own playback.
            if (HandsFreeHub.session == null) VoiceHub.tts.setPlayback(VoiceHub.settings.playback)
        }
    }
}

/**
 * "Do Not Disturb while driving" (off): Robot's own "Driving (Robot)" rule of TYPE_DRIVING, made
 * once and switched with car mode; your own override wins, as Android does. Only with Do Not Disturb access, which you
 * grant from Settings › Car mode's row; without it nothing happens.
 */
object CarDnd {
    private const val PREF = "car_dnd_rule"

    fun set(ctx: Context, on: Boolean) {
        // Off with no rule made yet: nothing to turn off, and no rule to make for it.
        if (!on && ctx.getSharedPreferences("car", Context.MODE_PRIVATE).getString(PREF, null) == null) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val ok = try {
            // The driving rule's type and builder are Android 15's (Robot targets Android 17 phones).
            if (!nm.isNotificationPolicyAccessGranted || android.os.Build.VERSION.SDK_INT < 35) false else {
                val id = ruleId(ctx, nm)
                nm.setAutomaticZenRuleState(id, Condition(condition(ctx), "Driving", if (on) Condition.STATE_TRUE else Condition.STATE_FALSE))
                true
            }
        } catch (t: Throwable) {
            RLog.w("car_dnd", t)
            false
        }
        VoiceLog.add(VoiceEvent.CAR_DND, if (on) 1 else 0, if (ok) 1 else 0)
    }

    /** The rule's condition, named after Robot's application ID (ai.robot_app since 1.0). */
    private fun condition(ctx: Context): Uri = Uri.parse("condition://${ctx.packageName}/driving")

    @android.annotation.SuppressLint("NewApi") // Called only on Android 15 and later (set).
    private fun ruleId(ctx: Context, nm: NotificationManager): String {
        val prefs = ctx.getSharedPreferences("car", Context.MODE_PRIVATE)
        prefs.getString(PREF, null)?.takeIf { nm.getAutomaticZenRule(it) != null }?.let { return it }
        // Android's Do Not Disturb settings list it: the menus' language.
        val name = HandsFreeStrings.drivingRobot().render(HandsFreeHub.screen)
        val rule = AutomaticZenRule.Builder(name, condition(ctx))
            .setType(AutomaticZenRule.TYPE_DRIVING)
            .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            .setConfigurationActivity(ComponentName(ctx.packageName, "app.heyrobot.ui.MainActivity"))
            .build()
        val id = nm.addAutomaticZenRule(rule)
        prefs.edit().putString(PREF, id).apply()
        return id
    }
}
