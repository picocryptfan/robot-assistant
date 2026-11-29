// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.voice

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import app.heyrobot.core.Playback
import app.heyrobot.core.RLog
import app.heyrobot.core.car.CarDirectionsHold
import app.heyrobot.core.output.VolumePolicy

// VOICE PROCESS. 1.1: other apps' music and video pause while you ask Robot something, and start again after the
// answer. The one place Robot asks Android for audio focus (ProcessIsolationTest), so every request has the same
// requester and nests: a question takes AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE (Android's guidance for speech
// recognition: players pause on the transient loss and resume when the focus comes back) from the moment it starts
// listening (SherpaSpeechToText.start; never while the wake word only listens for its word) until the panel says the turn
// is over (PanelMediaPause), and Robot's voice speaking inside it changes nothing. Outside a question Robot's voice asks
// as before 1.1 (may duck), or for a transient gain when OutputGuard decided a long answer pauses other sound.
//
// One requester matters: a request without a listener is filed under the AudioManager alone, so the voice's own request
// would replace the question's, and letting go of it would hand the focus back to the music mid-answer.
//
// During a call (another app's, or the phone's), nothing changes: the question takes no focus and the voice asks no more
// than it did before (FocusPlan.mayTake: the normal mode, or the communication mode Robot holds itself for a headset).
//
// The everyday set's music (everyday-set-plan.md §3.3, D3): a question notes whether media was playing before it takes the
// focus (once paused by Robot, AudioManager.isMusicActive reads false), so a bare "pause" counts only when something
// played. "Play", "next song" and "play Radiohead" let go of the focus first ([FocusKeeper.yieldToPlayer]) and Robot asks
// for none again until the turn is over, so the player takes the focus cleanly and a follow-up listen in the same turn (a
// headset or car session's window) doesn't pause the song you just started. "Pause" keeps the focus: the key goes while
// Robot holds it.

/** Pure. The focus Robot asks for (an AudioManager constant, [NONE] for none). */
internal object FocusPlan {
    const val NONE = 0
    const val MAY_DUCK = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
    const val TRANSIENT = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
    const val EXCLUSIVE = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE

    /**
     * [turn]: a question is under way (from its first listen to the panel's end of the turn). [speaking]: Robot's voice
     * plays. [pause]: OutputGuard asked this speaking run to pause other sound (VolumePolicy.PAUSE_OTHERS). [mayTake]: the
     * phone is in no call ([mayTake]).
     */
    fun gain(turn: Boolean, speaking: Boolean, pause: Boolean, mayTake: Boolean, reading: Boolean = false): Int = when {
        turn && mayTake -> EXCLUSIVE
        // Read it to me (read-it-to-me-plan.md §5): a reading pauses other sound from its first piece to its pause or end,
        // between pieces too, and never during a call.
        reading && mayTake -> TRANSIENT
        speaking -> if (pause && mayTake) TRANSIENT else MAY_DUCK
        else -> NONE
    }

    /**
     * May a question take the focus, or the voice ask for more than ducking? Only in the phone's normal mode, or in the
     * communication mode when Robot holds it itself ([robotHolds]: a headset session's route, its own call audio). Never
     * in a call, a ringing or call screening, even while Robot holds a route (the rule HandsFreeHub.callActive uses).
     */
    fun mayTake(mode: Int, robotHolds: Boolean): Boolean =
        mode == AudioManager.MODE_NORMAL || (mode == AudioManager.MODE_IN_COMMUNICATION && robotHolds)

    /** OutputGuard's volume as a speaking run's ask: only PAUSE_OTHERS pauses; DUCK_OTHERS, NORMAL and CALL may duck. */
    fun pauses(v: VolumePolicy): Boolean = v == VolumePolicy.PAUSE_OTHERS
}

/**
 * The turn's focus and the voice's, as one requester ([Port]). A question holds the focus from its first listen ([listen])
 * until the panel ends the turn ([end]: after [GRACE_MS], once Robot's voice is quiet; at once when the panel closes) or
 * [SAFETY_MS] pass with nothing heard, spoken or done in the panel. Thread-safe; [Port.later] runs on one thread.
 */
internal class FocusKeeper(private val port: Port) {
    interface Port {
        /** The phone is in its normal mode, or its communication mode is Robot's own (FocusPlan.mayTake). */
        fun mayTake(): Boolean
        /** Asks for [gain] with [p]'s attributes, replacing what this requester held. */
        fun request(gain: Int, p: Playback)
        /** Lets go of what this requester held: the music comes back. */
        fun abandon()
        /** Runs [r] after [ms] (a pending run of the same [r] is replaced). */
        fun later(r: Runnable, ms: Long)
        fun cancel(r: Runnable)
        fun log(event: String, gain: Int) {}
        /** Media is playing now (another app's music or video), read before Robot's question pauses it. */
        fun playing(): Boolean = false
        /** C-5.1: Robot's voice waits ([on]: a turn instruction plays) or goes on. */
        fun hold(on: Boolean) {}
    }

    private data class Want(val gain: Int, val playback: Playback)

    private var turn = false
    /** The panel said the turn is over: it ends once the voice is quiet. */
    private var ending = false
    /** Who speaks now (SherpaTextToSpeech, AndroidTextToSpeech) and with which playback. */
    private val speakers = LinkedHashMap<Any, Playback>()
    private var pause = false
    /** What was last asked for (null: nothing, or let go). */
    private var held: Want? = null
    /** Another app took the focus for good: nothing is asked again until the turn and the voice are over. */
    private var lost = false
    /** Media was playing as this turn first listened (§3.3), before its focus paused it. */
    private var playingAtStart = false
    /** Read it to me: a reading is on (not paused). */
    private var reading = false
    /**
     * C-5.1: another app took the focus for a moment (your maps app's turn instruction): the voice waits and nothing is asked
     * again until the focus comes back, or [SHORT_CAP_MS] pass.
     */
    private var short = false
    /** C-5.1, car mode: a navigation-guidance player plays (CarDirectionsHold.Guidance); [guideDone]: this one waited its cap. */
    private var guide = false
    private var guideDone = false
    private var waits = false

    private val shortCap: Runnable = Runnable {
        synchronized(this) {
            if (!short) return@synchronized
            // C-6.2: a ringing or active call is never where Robot starts talking again: the wait lasts as long as the call.
            if (!port.mayTake()) {
                port.log("focus_cap_call", held?.gain ?: FocusPlan.NONE)
                port.later(shortCap, SHORT_CAP_MS)
                return@synchronized
            }
            short = false
            port.log("focus_back_cap", held?.gain ?: FocusPlan.NONE)
            update()
            apply()
        }
    }
    private val guideCap: Runnable = Runnable {
        synchronized(this) {
            if (!guide) return@synchronized
            // C-6.2: as the short loss's cap, never during a ringing or active call.
            if (!port.mayTake()) {
                port.log("guide_cap_call", held?.gain ?: FocusPlan.NONE)
                port.later(guideCap, CarDirectionsHold.Guidance.CAP_MS)
                return@synchronized
            }
            guide = false
            guideDone = true
            port.log("guide_cap", held?.gain ?: FocusPlan.NONE)
            update()
        }
    }

    private val release = Runnable { synchronized(this) { if (turn && ending && speakers.isEmpty()) finish("focus_ended") } }
    private val safety = Runnable {
        synchronized(this) {
            if (!turn) return@synchronized
            // Never while the voice speaks: an answer read for longer than the limit keeps the music paused.
            if (speakers.isNotEmpty()) touch() else finish("focus_safety")
        }
    }

    /** True while a question holds the focus. */
    val holding: Boolean @Synchronized get() = turn

    /** C-5.1: Robot's voice waits for a turn instruction (a short loss, or car mode's guidance). */
    val waiting: Boolean @Synchronized get() = waits

    /** Android: another app took the focus for a moment (LOSS_TRANSIENT, LOSS_TRANSIENT_CAN_DUCK). */
    @Synchronized
    fun shortLoss() {
        // A late callback for a request let go, or a loss for good: nothing to wait for.
        if (held == null || lost || short) return
        short = true
        port.log("focus_short", held?.gain ?: FocusPlan.NONE)
        port.later(shortCap, SHORT_CAP_MS)
        update()
    }

    /** Android: the focus came back (AUDIOFOCUS_GAIN): the voice goes on, and what changed meanwhile is asked for. */
    @Synchronized
    fun gained() {
        if (!short) return
        short = false
        port.cancel(shortCap)
        port.log("focus_back", held?.gain ?: FocusPlan.NONE)
        update()
        apply()
    }

    /** Car mode's guidance watch: a turn instruction plays ([on]) or ended. One wait of at most the cap per instruction. */
    @Synchronized
    fun guidance(on: Boolean) {
        if (!on) {
            guideDone = false
            if (!guide) return
            guide = false
            port.cancel(guideCap)
            port.log("guide_done", held?.gain ?: FocusPlan.NONE)
            update()
            return
        }
        if (guide || guideDone) return
        guide = true
        port.log("guide_wait", held?.gain ?: FocusPlan.NONE)
        port.later(guideCap, CarDirectionsHold.Guidance.CAP_MS)
        update()
    }

    private fun update() {
        val w = short || guide
        if (w == waits) return
        waits = w
        port.hold(w)
    }

    /** The gain asked for now, [FocusPlan.NONE] for none. */
    val gain: Int @Synchronized get() = held?.gain ?: FocusPlan.NONE

    /**
     * Whether media was playing as this turn first listened (§3.3), or null when no question holds the turn (a typed
     * question, a call): then the caller asks [Port.playing] itself.
     */
    val playingNote: Boolean? @Synchronized get() = if (turn) playingAtStart else null

    /** A question starts listening. False during a call: the turn takes no focus. */
    @Synchronized
    fun listen(): Boolean {
        if (!port.mayTake()) return false
        // A new turn notes what played before its focus pauses it; a follow-up listen keeps the first note (by then the
        // music is paused by Robot). Robot's own voice isn't media: while it speaks, nothing is noted as playing.
        if (!turn) playingAtStart = speakers.isEmpty() && try { port.playing() } catch (_: Throwable) { false }
        if (!turn) lost = false
        turn = true
        ending = false
        port.cancel(release)
        touch()
        apply()
        return true
    }

    /** The panel is still busy with the turn (a phase changed): it isn't over, and the safety limit starts again. */
    @Synchronized
    fun keep() {
        if (!turn) return
        ending = false
        port.cancel(release)
        touch()
    }

    /** The panel says the turn is over ([now]: it closed). The music comes back once the voice is quiet. */
    @Synchronized
    fun end(now: Boolean) {
        if (!turn) return
        ending = true
        if (speakers.isNotEmpty()) return
        if (now) finish("focus_closed") else port.later(release, GRACE_MS)
    }

    /** [owner]'s speaking run started or ended, with [p] the playback it runs with. */
    @Synchronized
    fun speaking(owner: Any, p: Playback, on: Boolean) {
        if (on) speakers[owner] = p else if (speakers.remove(owner) == null) return
        if (speakers.isEmpty()) pause = false
        if (turn) {
            touch()
            if (ending && speakers.isEmpty()) port.later(release, GRACE_MS)
        }
        apply()
    }

    /** OutputGuard's volume for the sentence about to be queued: a speaking run only ever goes from ducking to pausing. */
    @Synchronized
    fun volume(v: VolumePolicy) {
        val p = FocusPlan.pauses(v)
        pause = if (speakers.isEmpty()) p else pause || p
        apply()
    }

    /** Read it to me: a reading starts or resumes ([on]), or pauses or ends. */
    @Synchronized
    fun reading(on: Boolean) {
        if (reading == on) return
        reading = on
        apply()
    }

    /**
     * Android: another app took the focus for good (you asked for music, or started a video). Nothing is asked again until
     * the turn and the voice are over, so a follow-up listen in the same turn doesn't pause what you just started.
     */
    @Synchronized
    fun lostForGood() {
        // A late callback for a request already let go changes nothing.
        if (held == null) return
        if (!lost) port.log("focus_lost", held?.gain ?: FocusPlan.NONE)
        lost = true
    }

    /**
     * The music: the player is about to start ("play", "next song", by name, §3.3): let go of the focus now, and ask for
     * none again until the turn and the voice are over, as when another app takes it for good ([lostForGood]). Nothing
     * while no question holds the focus.
     */
    @Synchronized
    fun yieldToPlayer() {
        if (!turn) return
        port.log("focus_yield", held?.gain ?: FocusPlan.NONE)
        lost = true
        if (held != null) {
            held = null
            port.abandon()
        }
    }

    /** [event]: the log line's name (why the turn ended). */
    private fun finish(event: String) {
        port.log(event, held?.gain ?: FocusPlan.NONE)
        turn = false
        ending = false
        port.cancel(release)
        port.cancel(safety)
        apply()
    }

    private fun touch() {
        port.later(safety, SAFETY_MS)
    }

    private fun apply() {
        val may = port.mayTake()
        val g = FocusPlan.gain(turn, speakers.isNotEmpty(), pause, may, reading)
        val want = if (g == FocusPlan.NONE) null else Want(g, if (turn && may) Playback.ASSISTANT else speakers.values.firstOrNull() ?: Playback.ASSISTANT)
        if (want == null) {
            // Nothing wanted: the turn and the voice are over, so a loss (or a yield to the player) is forgotten too.
            lost = false
            if (short) {
                short = false
                port.cancel(shortCap)
                update()
            }
            if (held == null) return
            held = null
            port.abandon()
            return
        }
        if (want == held) return
        // C-5.1: a turn instruction plays: a new request (the end of a turn, a longer sentence) would cut it off.
        if (short) return
        // Lost for good: the other app keeps it until this is over.
        if (lost) return
        held = want
        port.request(want.gain, want.playback)
    }

    companion object {
        /** The panel's end of a turn waits this long, so a listen that follows at once (350 ms) keeps the music paused. */
        const val GRACE_MS = 500L
        /** A turn with nothing heard, spoken or done in the panel for this long lets the music come back (a turn that hangs). */
        const val SAFETY_MS = 60_000L
        /** C-5.1: a short loss with no GAIN after this long lets the voice go on (about 10 s, an instruction is a few); never during a call (C-6.2). */
        const val SHORT_CAP_MS = 10_000L
    }
}

/** The :voice process's [FocusKeeper] on Android's AudioManager, with one listener so every request is the same requester. */
object TurnFocus {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var audio: AudioManager? = null
    private var request: AudioFocusRequest? = null

    private val changes: AudioManager.OnAudioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> keeper.lostForGood()
            // C-5.1: a turn instruction (or a call ringing): the voice waits for it; Read it to me pauses itself below.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (readingFocus == null) keeper.shortLoss()
            AudioManager.AUDIOFOCUS_GAIN -> keeper.gained()
        }
        // Read it to me: every change goes to the reading too (a short loss pauses it, a gain resumes it).
        readingFocus?.invoke(change)
    }

    private val keeper: FocusKeeper = FocusKeeper(object : FocusKeeper.Port {
        override fun mayTake(): Boolean {
            val am = audio ?: return false
            return FocusPlan.mayTake(try { am.mode } catch (_: Throwable) { -1 }, CallAudio.held)
        }

        override fun request(gain: Int, p: Playback) {
            val am = audio ?: return
            // C-5.1: told of a turn instruction (and paused for it) rather than ducked under it, also with the phone's voice.
            val r = AudioFocusRequest.Builder(gain).setAudioAttributes(CallAudio.attributes(p)).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(changes, main).build()
            request = r
            val res = try { am.requestAudioFocus(r) } catch (t: Throwable) { RLog.w("focus", t); AudioManager.AUDIOFOCUS_REQUEST_FAILED }
            log("focus_take", gain, res)
        }

        override fun abandon() {
            val am = audio ?: return
            val r = request ?: return
            request = null
            try { am.abandonAudioFocusRequest(r) } catch (t: Throwable) { RLog.w("focus", t) }
            log("focus_give", FocusPlan.NONE)
        }

        override fun later(r: Runnable, ms: Long) {
            main.removeCallbacks(r)
            main.postDelayed(r, ms)
        }

        override fun cancel(r: Runnable) = main.removeCallbacks(r)

        override fun log(event: String, gain: Int) = log(event, gain, -1)

        private fun log(event: String, gain: Int, result: Int) = RLog.i(event, "gain" to gain, "result" to result)

        override fun playing(): Boolean = mediaPlaying()

        override fun hold(on: Boolean) {
            main.post { for (w in synchronized(waiters) { waiters.toList() }) try { w.waitChanged(on) } catch (t: Throwable) { RLog.w("focus_wait", t) } }
        }
    })

    /** C-5.1: Robot's voices (SherpaTextToSpeech, AndroidTextToSpeech), told on the main thread when they wait or go on. */
    fun interface Waiter { fun waitChanged(wait: Boolean) }

    private val waiters: MutableSet<Waiter> = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(java.util.WeakHashMap<Waiter, Boolean>()))

    init {
        CarDirectionsHold.Guidance.watch { keeper.guidance(it) }
        if (CarDirectionsHold.Guidance.playing) keeper.guidance(true)
    }

    fun addWaiter(w: Waiter) { waiters += w }
    fun dropWaiter(w: Waiter) { waiters -= w }

    /** C-5.1: Robot's voice waits now (a turn instruction plays): a voice holds its next sentence. */
    val waiting: Boolean get() = keeper.waiting

    /** A cue Robot plays itself (Cues) sounds until this time (uptime), with what played as it started. */
    @Volatile private var cue: Pair<Long, Boolean>? = null

    /**
     * Media is playing now: the music stream is active and some player has media or game usage (§3.3). Android gives no
     * app another app's player state (AudioPlaybackConfiguration's state is a system API in android-36), so the
     * stream's activity stands for it. While one of Robot's own cues sounds (the headset chime is on the music stream),
     * what played as it started counts instead.
     */
    private fun mediaPlaying(): Boolean {
        val am = audio ?: return false
        cue?.let { (until, was) -> if (android.os.SystemClock.uptimeMillis() < until) return was }
        return try {
            am.isMusicActive && am.activePlaybackConfigurations.any {
                it.audioAttributes.usage == android.media.AudioAttributes.USAGE_MEDIA || it.audioAttributes.usage == android.media.AudioAttributes.USAGE_GAME
            }
        } catch (t: Throwable) {
            RLog.w("focus_playing", t)
            false
        }
    }

    private fun init(ctx: Context) {
        if (audio == null) audio = ctx.applicationContext.getSystemService(AudioManager::class.java)
    }

    /** Read it to me's listener for focus changes, set while a reading holds the session (main thread). */
    @Volatile private var readingFocus: ((Int) -> Unit)? = null

    /** Read it to me (ReadingVoice): a reading plays ([on]) or not; [onChange] hears the focus changes while it is on. */
    fun reading(ctx: Context, on: Boolean, onChange: ((Int) -> Unit)? = null) {
        init(ctx)
        readingFocus = if (on) onChange else null
        keeper.reading(on)
    }

    /** SherpaSpeechToText: a question starts listening (before its first frame is read). */
    fun listen(ctx: Context) {
        init(ctx)
        keeper.listen()
    }

    /** The panel is still in its turn. */
    fun keep() = keeper.keep()

    /** The panel's turn is over ([now]: the panel closed). */
    fun end(now: Boolean = false) = keeper.end(now)

    /** Robot's voice: a speaking run started or ended ([owner]: the engine), with the playback it runs with. */
    fun speaking(ctx: Context, owner: Any, p: Playback, on: Boolean) {
        init(ctx)
        keeper.speaking(owner, p, on)
    }

    /** OutputGuard's volume for the sentence about to be queued (DUCK_OTHERS ducks, PAUSE_OTHERS pauses other sound). */
    fun volume(v: VolumePolicy) = keeper.volume(v)

    /**
     * The music (§3.3): whether media was playing as you started asking. The question's note while one holds the turn,
     * else (a typed question takes no focus) whether it plays now.
     */
    fun playingAsAsked(ctx: Context): Boolean {
        init(ctx)
        return keeper.playingNote ?: mediaPlaying()
    }

    /** The music: whether media plays now (after "play music", to see whether anything came back). */
    fun playingNow(ctx: Context): Boolean {
        init(ctx)
        return mediaPlaying()
    }

    /** The music (§3.3): the player is about to start; Robot lets go of the focus for the rest of the turn. */
    fun yieldToPlayer() = keeper.yieldToPlayer()

    /** Cues: one of Robot's own sounds starts on the music stream, for [ms]: what plays now is noted first. */
    internal fun cueStarts(ms: Int) {
        val was = cue?.takeIf { android.os.SystemClock.uptimeMillis() < it.first }?.second ?: mediaPlaying()
        cue = (android.os.SystemClock.uptimeMillis() + ms + CUE_TAIL_MS) to was
    }

    /** A cue's sound lingers a little after its tone ends. */
    private const val CUE_TAIL_MS = 400L
}
