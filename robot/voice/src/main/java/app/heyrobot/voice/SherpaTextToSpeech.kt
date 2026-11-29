// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.heyrobot.core.Playback
import app.heyrobot.core.RLog
import app.heyrobot.core.SpeechText
import app.heyrobot.core.TtsBench
import app.heyrobot.core.VoiceBundle
import app.heyrobot.core.VoiceChoice
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.tts.LoadBucket
import app.heyrobot.core.tts.TtsText
import app.heyrobot.core.tts.VoiceForAppProcess
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask

// VOICE PROCESS ONLY, :voice module only (sherpa-onnx). Replies read aloud by Kokoro v1.0 fp32 (af_heart, or
// ff_siwis for French replies) or Kitten nano 0.8 fp32 (docs/voice-plan.md 4.8-4.9). Pieces of text are queued as
// the reply streams (the panel's SentenceSplitter makes the first one short); one "robot-tts" thread synthesises
// them in order, sentence by sentence (sherpa calls back once per sentence), and writes the audio into a
// streaming AudioTrack (assistant usage, speech content; or voice-communication usage with "Call audio", CallAudio)
// while the previous piece plays. stop() pauses and flushes the track at once and drops the queue; isSpeaking stays
// true until the last sample has played.
//
// The everyday set, E6 (docs/plans/everyday-set-plan.md §6.3, D17): Robot's voices for other apps share this engine and its
// worker in :voice (an isolated process can't open the voices or espeak-ng's data by name; app tts/RobotTtsService says
// more). Another app's piece runs on the worker as soon as the piece Robot is making now is done, before Robot's next one
// (submitForApp): the app waits for at most one of Robot's sentences, and Robot for at most one of the app's. It never
// touches Robot's track, focus, call audio or speaking state, and Android plays its audio. Every text, Robot's and the
// app's, enters sherpa through generate(), which starts with core TtsText.native (our audit's F9).

class SherpaTextToSpeech internal constructor(
    private val ctx: Context,
    private val kokoro: ModelSlot<OfflineTts>,
    private val kitten: ModelSlot<OfflineTts>,
) : TextToSpeech {
    /**
     * [speaker]: another voice of the loaded model for this piece (a helper's), null for the chosen one; [lang] that
     * voice's language for this piece ("fr"), null for English.
     */
    private class Item(val text: String, val gen: Int, val speaker: Int? = null, val lang: String? = null)

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "robot-tts") }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var playback = Playback.ASSISTANT
    /** The playback the current [track] was built with. */
    private var trackPlayback = Playback.ASSISTANT
    /** 0.8: a headset or car session's pin ([setPin]), and the one the current [track] was built with. */
    @Volatile private var pin: OutputPin? = null
    private var trackPin: OutputPin? = null
    private var runPlayback = Playback.ASSISTANT

    /** Guards the queue, [speaking], [pumping] and the run statistics. Taken before [trackLock], never after. */
    private val stateLock = Any()
    private val queue = ArrayDeque<Item>()
    private var speaking = false
    private var pumping = false
    @Volatile private var gen = 0

    /** Guards [track] and [written]; held only for short, non-blocking calls. */
    private val trackLock = Any()
    private var track: AudioTrack? = null
    /** Frames written since the last flush. */
    private var written = 0L

    /** When (elapsedRealtime) the head should reach [written]: see [EchoGuard.headInGap]. */
    private var drainedAt = 0L
    /** C-5.1: a turn instruction plays: the track pauses where it is, and plays on after it (TurnFocus's wait). */
    private val waiter = TurnFocus.Waiter { wait ->
        synchronized(trackLock) {
            track?.let { t ->
                try {
                    if (wait) { if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.pause() }
                    else if (t.playState == AudioTrack.PLAYSTATE_PAUSED && written > headLocked()) t.play()
                } catch (_: Throwable) {}
            }
        }
    }

    init { TurnFocus.addWaiter(waiter) }
    private val echo = EchoGuard(SAMPLE_RATE)

    /** E6: another app's pieces waiting for [worker], each run before Robot's next queued piece ([runAppWork]). */
    private val appWork = ConcurrentLinkedQueue<FutureTask<AppPiece>>()
    /** E6: when each voice last spoke for another app (elapsedRealtime): Robot's own run doesn't free it meanwhile. */
    private val appUsedAt = ConcurrentHashMap<VoiceBundle, Long>()
    /** E6: other apps' requests being spoken now (OtherAppsVoice): memory pressure doesn't free their voice mid-request. */
    internal val appRequests = java.util.concurrent.atomic.AtomicInteger(0)
    /**
     * E6: where Robot's voice played for another app, in ms of elapsedRealtime (Android plays it, so its place is the time
     * it was handed over plus its length), so a wake phrase it says isn't taken for you ([appWakeSafe]). Keeps no text.
     */
    private val appEcho = EchoGuard(1_000)

    @Volatile private var rate = 1.0f
    @Volatile private var choice = VoiceChoice.DEFAULT
    private var listener: TextToSpeech.Listener? = null

    /**
     * The voice could not be loaded: these pieces should be spoken another way (VoiceOutput uses the phone's voice),
     * each with whether it was another voice's (a helper's), so it keeps sounding different.
     */
    internal var onUnavailable: ((List<Pair<String, Boolean>>) -> Unit)? = null

    // One speaking run, for the log (numbers only).
    private var runStart = 0L
    private var firstAudioMs = -1L
    private var runPieces = 0
    private var runFrames = 0L
    private var runSynthMs = 0L

    private fun slot(b: VoiceBundle?): ModelSlot<OfflineTts>? = when (b) {
        VoiceBundle.KOKORO -> kokoro
        VoiceBundle.KITTEN -> kitten
        else -> null
    }

    /** Can [c] be spoken by this engine now (its model downloaded, verified, not broken)? */
    internal fun usable(c: VoiceChoice): Boolean = slot(c.bundle)?.let { it.refresh(); it.state.usable } == true

    override fun configure(rate: Float, voice: String) {
        this.rate = rate.coerceIn(0.5f, 2.0f)
        choice = VoiceChoice.of(voice)
    }

    override fun setListener(listener: TextToSpeech.Listener?) {
        this.listener = listener
    }

    override val isSpeaking: Boolean get() = synchronized(stateLock) { speaking }

    override fun speak(sentence: String) = enqueue(sentence, null, null)

    override fun speakOther(sentence: String, speaker: Int?, lang: String?) = enqueue(sentence, speaker, lang)

    private fun enqueue(sentence: String, speaker: Int?, lang: String?) {
        // Again here, whoever calls: sherpa logs CJK text and unpronounceable pieces whatever its debug flag.
        val text = SpeechText.sayable(sentence)
        if (text.isEmpty()) return
        synchronized(stateLock) {
            queue.addLast(Item(text, gen, speaker, lang))
            if (!speaking) {
                speaking = true
                runStart = SystemClock.elapsedRealtime()
                firstAudioMs = -1
                runPieces = 0
                runFrames = 0
                runSynthMs = 0
                changed(true)
            }
            if (!pumping) {
                pumping = true
                worker.execute(::pump)
            }
        }
    }

    override fun stop() {
        synchronized(stateLock) {
            gen++
            queue.clear()
            synchronized(trackLock) {
                track?.let {
                    try {
                        it.pause()
                        it.flush()
                    } catch (_: Throwable) {}
                }
                written = 0
                echo.reset()
            }
            if (speaking) {
                speaking = false
                logRun(stopped = true)
                changed(false)
            }
        }
    }

    /** Called with [stateLock] held. */
    private fun changed(on: Boolean) {
        try {
            if (on) {
                // A run keeps the playback it started with (the track is rebuilt for the next one if it changed); call
                // audio only if the phone isn't in another app's call.
                runPlayback = if (playback == Playback.CALL && CallAudio.begin(ctx, this)) Playback.CALL else Playback.ASSISTANT
                // 1.1: inside a question's focus (TurnFocus) this changes nothing; outside one it ducks or pauses other sound.
                TurnFocus.speaking(ctx, this, runPlayback, true)
            } else {
                TurnFocus.speaking(ctx, this, runPlayback, false)
                CallAudio.end(ctx, this)
            }
        } catch (_: Throwable) {}
        main.post { listener?.onSpeakingChanged(on) }
    }

    /** Worker: speak queued pieces, then wait for the audio to play out (or for more text, or stop()). */
    private fun pump() {
        var lastHead = -1L
        var stuckSince = 0L
        while (true) {
            // E6: another app's piece goes before Robot's next one.
            runAppWork()
            val item = synchronized(stateLock) { queue.removeFirstOrNull() }
            if (item != null) {
                if (item.gen == gen) synth(item)
                lastHead = -1
                continue
            }
            // C-5.1: a track paused for a turn instruction is waiting, not stuck (read before stateLock: TurnFocus's own lock).
            val waits = TurnFocus.waiting
            val done = synchronized(stateLock) {
                when {
                    queue.isNotEmpty() -> false
                    !speaking -> { pumping = false; true }
                    else -> {
                        val head = synchronized(trackLock) { headLocked() }
                        // A track that stops moving (a routing change, a tiny tail under its start threshold) must
                        // not leave Robot "speaking" for ever.
                        val now = SystemClock.elapsedRealtime()
                        if (head != lastHead || waits) { lastHead = head; stuckSince = now }
                        if (playedOutLocked() || now - stuckSince > STUCK_MS) {
                            synchronized(trackLock) { resetTrackLocked() }
                            speaking = false
                            pumping = false
                            logRun(stopped = false)
                            changed(false)
                            true
                        } else false
                    }
                }
            }
            if (done) return
            Thread.sleep(25)
        }
    }

    private fun headLocked(): Long = track?.let { it.playbackHeadPosition.toLong() and 0xFFFFFFFFL } ?: 0L

    private fun playedOutLocked(): Boolean = synchronized(trackLock) { written == 0L || headLocked() >= written }

    private fun resetTrackLocked() {
        track?.let {
            try {
                it.pause()
                it.flush()
            } catch (_: Throwable) {}
        }
        written = 0
        echo.reset()
    }

    /** Worker: one queued piece. */
    private fun synth(item: Item) {
        val c = choice
        val s = slot(c.bundle)
        val tts = s?.get { create(c.bundle!!, it) }
        if (tts == null) {
            // Missing, broken or failed to load: hand this run to the phone's voice.
            fallBack(item, c, s?.state?.name ?: "none")
            return
        }
        // Only the chosen voice stays loaded (E6: and one another app spoke with in the last 5 minutes).
        val unchosen = if (c.bundle == VoiceBundle.KOKORO) VoiceBundle.KITTEN else VoiceBundle.KOKORO
        if (!appUsedLately(unchosen)) slot(unchosen)?.release()
        // No audio track: the phone's voice says it instead of dropping the piece.
        val t = ensureTrack(tts.sampleRate()) ?: return fallBack(item, c, "track")
        val t0 = SystemClock.elapsedRealtime()
        val start = synchronized(trackLock) { written }
        // Clock times as espeak must get them in this piece's language: the model's « 12:30 », Robot's English "7:02".
        val text = PieceText.of(item.text, item.speaker, item.lang, c.lang)
        echo.open(start, text, sounding = false)
        var frames = 0L
        val ok = generate(tts, text, generation(c, item.speaker, item.lang)) { samples ->
            if (frames == 0L) synchronized(stateLock) {
                if (firstAudioMs < 0 && item.gen == gen) firstAudioMs = SystemClock.elapsedRealtime() - runStart
                if (item.gen == gen) echo.sounding()
            }
            frames += samples.size
            write(t, samples, item.gen)
        }
        // After a stop() the frame count restarted (and the guard was reset): close at the start.
        echo.close(synchronized(trackLock) { if (gen == item.gen) written else start })
        synchronized(stateLock) {
            runPieces++
            runFrames += frames
            runSynthMs += SystemClock.elapsedRealtime() - t0
        }
        // The voice loaded but sherpa failed before any audio: say it with the phone's voice rather than nothing.
        if (!ok && frames == 0L && item.gen == gen) fallBack(item, c, "generate")
    }

    /** Worker: hand [item] and the rest of its run to the phone's voice (VoiceOutput), quietly. */
    private fun fallBack(item: Item, c: VoiceChoice, why: String) {
        val rest = synchronized(stateLock) {
            val r = (listOf(item) + queue.filter { it.gen == item.gen }).map { it.text to (it.speaker != null) }
            queue.clear()
            // Quietly: VoiceOutput carries on with the phone's voice, so the panel stays "speaking".
            speaking = false
            try { TurnFocus.speaking(ctx, this, runPlayback, false) } catch (_: Throwable) {}
            CallAudio.end(ctx, this)
            r
        }
        RLog.i("tts_fallback", "voice" to RLog.Code(c.id), "why" to RLog.Code(why))
        onUnavailable?.invoke(rest)
    }

    /**
     * The only way Robot runs sherpa's TTS: [sink] always goes in a [TtsCallback], whose class declares the
     * invoke([F)Ljava/lang/Integer; the JNI looks up (a Kotlin lambda has no such method, and nothing plays).
     * False if sherpa or the sink failed (logged, numbers only).
     */
    private fun generate(tts: OfflineTts, text: String, config: GenerationConfig, sink: TtsSink): Boolean {
        // E6: the one filter in front of the library, for every text whoever wrote it (core TtsText.native; our audit's F9).
        val safe = TtsText.native(text)
        if (safe.isEmpty()) return true
        val cb = TtsCallback(sink)
        val ok = try {
            // The last step before espeak-ng: no control character, whatever came before (core SpeechText.forEngine).
            tts.generateWithConfigAndCallback(SpeechText.forEngine(safe), config, cb)
            true
        } catch (e: Throwable) {
            RLog.w("tts_generate", e)
            false
        }
        cb.failure()?.let { RLog.w("tts_callback", it) }
        return ok && cb.failure() == null
    }

    private fun generation(c: VoiceChoice, other: Int? = null, otherLang: String? = null) = GenerationConfig(
        sid = other ?: c.speaker,
        speed = rate,
        // Kokoro reads French with espeak's "fr" when asked per call; English uses the model's "en-us". Another voice
        // (a helper's) says which language its sentence is in.
        extra = (if (other == null) c.lang else otherLang)?.let { mapOf("lang" to it) },
    )

    /** Writes [samples] without blocking under the lock; false once a stop() made them stale. */
    private fun write(t: AudioTrack, samples: FloatArray, itemGen: Int): Boolean {
        var off = 0
        while (off < samples.size) {
            val n = synchronized(trackLock) {
                if (gen != itemGen) return false
                // C-5.1: while a turn instruction plays nothing more is written, and the track stays paused where it is.
                if (TurnFocus.waiting) {
                    if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.pause()
                    return@synchronized 0
                }
                if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
                val w = t.write(samples, off, samples.size - off, AudioTrack.WRITE_NON_BLOCKING)
                if (w > 0) {
                    written += w
                    drainedAt = SystemClock.elapsedRealtime() + (written - headLocked()) * 1000 / SAMPLE_RATE
                }
                w
            }
            if (n < 0) return false
            off += n
            // The buffer holds several seconds: synthesis this far ahead of playback can wait.
            if (n == 0) Thread.sleep(20)
        }
        return true
    }

    private fun ensureTrack(rate: Int): AudioTrack? = synchronized(trackLock) {
        track?.let { if (it.sampleRate == rate && trackPlayback == runPlayback && trackPin === pin) return it }
        track?.release()
        track = null
        written = 0
        echo.reset()
        try {
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val p = runPlayback
            val t = AudioTrack.Builder()
                .setAudioAttributes(CallAudio.attributes(p))
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(min, rate * 4 * BUFFER_S))
                .build()
            // Start playing after 0.1 s of audio, not once the whole multi-second buffer is full.
            try { t.setStartThresholdInFrames(rate / 10) } catch (_: Throwable) {}
            // 0.8: a headset or car session pins the voice to its device and hears every route change while it plays.
            val pinned = pin
            if (pinned != null) {
                pinned.device?.let { try { t.setPreferredDevice(it) } catch (_: Throwable) {} }
                try { t.addOnRoutingChangedListener({ r -> pinned.onRouted(r.routedDevice) }, main) } catch (_: Throwable) {}
            }
            track = t
            trackPlayback = p
            trackPin = pinned
            t
        } catch (e: Throwable) {
            RLog.w("tts_track", e)
            null
        }
    }

    /** sherpa-onnx OfflineTts for [b] from its verified directory, with the espeak-ng data copied first. */
    private fun create(b: VoiceBundle, dir: File): OfflineTts {
        val data = EspeakData.ensure(ctx) ?: throw IllegalStateException("espeak-ng data")
        // If espeak cannot initialise, sherpa exits the process: never get there.
        check(File(data, "phontab").isFile && File(data, "phondata").isFile)
        for (f in b.files) require(File(dir, f.name).length() == f.bytes) { "size" }
        val p = dir.absolutePath
        val model = when (b) {
            // fp32, not int8 (3x slower on the CPU path); lang is required for v1.0 (or the process exits), and
            // no lexicon: English always goes through espeak in 1.13.8.
            VoiceBundle.KOKORO -> OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(model = "$p/model.onnx", voices = "$p/voices.bin", tokens = "$p/tokens.txt", dataDir = data, lang = "en-us"),
                numThreads = THREADS, debug = false, provider = "cpu",
            )
            VoiceBundle.KITTEN -> OfflineTtsModelConfig(
                kitten = OfflineTtsKittenModelConfig(model = "$p/model.fp32.onnx", voices = "$p/voices.bin", tokens = "$p/tokens.txt", dataDir = data),
                numThreads = THREADS, debug = false, provider = "cpu",
            )
            VoiceBundle.STT, VoiceBundle.SPEAKERS -> throw IllegalArgumentException("not a voice")
        }
        // debug = false above: with it on, sherpa logs the text being spoken.
        return OfflineTts(null, OfflineTtsConfig(model = model, maxNumSentences = 1, silenceScale = 0.2f))
    }

    /** Called with [stateLock] held. */
    private fun logRun(stopped: Boolean) {
        RLog.i("tts_run", "voice" to RLog.Code(choice.id), "pieces" to runPieces, "firstAudioMs" to firstAudioMs,
            "audioMs" to runFrames * 1000 / SAMPLE_RATE, "synthMs" to runSynthMs, "stopped" to stopped)
    }

    override fun stopWordSafe(heardAt: Long): Boolean = synchronized(trackLock) { !echo.mayBeEcho(headAt(heardAt)) }

    override fun wakeWordSafe(heardAt: Long): Boolean = synchronized(trackLock) { !echo.mayBeWakeEcho(headAt(heardAt)) }

    override fun saidStopLike(heardAt: Long): Boolean = synchronized(trackLock) { echo.stopLikeWithin(headAt(heardAt), EchoGuard.NOTE_MS) }

    /**
     * Where the track's head was at [heardAt] (elapsedRealtime), with [trackLock] held: the head moves at most at the
     * sample rate, so this is no later than where it was, which keeps the window after a piece no shorter than it is.
     */
    private fun headAt(heardAt: Long): Long {
        val ago = (SystemClock.elapsedRealtime() - heardAt).coerceAtLeast(0L)
        val head = headLocked()
        return EchoGuard.headInGap((head - ago * SAMPLE_RATE / 1000).coerceAtLeast(0L), head, written, drainedAt, heardAt, SAMPLE_RATE)
    }

    override fun setWakeWords(words: List<String>) {
        echo.wakeWords = EchoGuard.wakeRegex(words)
        appEcho.wakeWords = echo.wakeWords
    }

    override fun setPlayback(p: Playback) {
        playback = p
    }

    override fun setPin(pin: OutputPin?) {
        this.pin = pin
    }

    /** Ms of audio played in the current run (for the barge-in test and the voice log). */
    internal val playedMs: Long get() = synchronized(trackLock) { headLocked() * 1000 / SAMPLE_RATE }

    override fun prewarm() {
        val c = choice
        val s = slot(c.bundle) ?: return
        if (s.value != null || !usable(c)) return
        worker.execute { s.get { create(c.bundle!!, it) } }
    }

    /** Frees the voices (they load again on next use). */
    internal fun unload() {
        worker.execute {
            kokoro.release()
            kitten.release()
        }
    }

    override fun trim(): Boolean {
        if (isSpeaking || appRequests.get() > 0 || (kokoro.value == null && kitten.value == null)) return false
        unload()
        return true
    }

    /** VoiceEngines' idle check: free a voice not used for 5 minutes (never while speaking or with text queued). */
    internal fun unloadIfIdle() {
        worker.execute {
            val busy = synchronized(stateLock) { speaking || queue.isNotEmpty() }
            kokoro.releaseIfIdle(busy)
            kitten.releaseIfIdle(busy)
        }
    }

    override fun release() {
        TurnFocus.dropWaiter(waiter)
        stop()
        worker.execute {
            kokoro.release()
            kitten.release()
            synchronized(trackLock) {
                track?.release()
                track = null
            }
        }
    }

    /**
     * "Test voice speed" (benchmark thread): load [c] afresh, then time to first audio of the 5-word first chunk
     * (after one warm-up) and of the 16-word sentence, and that sentence's real-time factor. Nothing is played.
     */
    internal fun bench(c: VoiceChoice, firstChunk: String, sentence: String): TtsBench? = worker.submit(Callable {
        if (isSpeaking) return@Callable null
        val s = slot(c.bundle) ?: return@Callable null
        s.release()
        val t0 = SystemClock.elapsedRealtime()
        val tts = s.get { create(c.bundle!!, it) } ?: return@Callable null
        val loadMs = SystemClock.elapsedRealtime() - t0
        fun run(text: String): Triple<Long, Long, Long> {
            val start = SystemClock.elapsedRealtime()
            var first = -1L
            var frames = 0L
            val ok = generate(tts, text, GenerationConfig(sid = c.speaker, speed = 1.0f, extra = c.lang?.let { mapOf("lang" to it) })) { x ->
                if (first < 0) first = SystemClock.elapsedRealtime() - start
                frames += x.size
                true
            }
            // No audio is a failed test, not a 0 ms "result".
            check(ok && frames > 0) { "no audio" }
            return Triple(first, SystemClock.elapsedRealtime() - start, frames * 1000 / tts.sampleRate())
        }
        run(firstChunk)
        val (firstChunkMs, _, _) = run(firstChunk)
        val (sentenceFirst, genMs, audioMs) = run(sentence)
        // Keep only the chosen voice loaded.
        if (c.bundle != choice.bundle) s.release()
        TtsBench(c, loadMs, firstChunkMs, sentenceFirst, audioMs, genMs)
    }).get()

    // ------------------------------------------------------------------ another app's text (E6)

    /**
     * Another app's [piece] (already core TtsText.forApp's) in [voice] at [speed], made on [worker] once the piece Robot is
     * making now is done and before Robot's next one: its samples, whole. [stopped]: the app stopped it (checked between
     * sherpa's sentences). Never Robot's track, focus or speaking state.
     */
    internal fun submitForApp(voice: VoiceChoice, speed: Float, piece: String, stopped: () -> Boolean): Future<AppPiece> {
        val task = FutureTask { synthForApp(voice, speed, piece, stopped) }
        appWork.add(task)
        // Robot's run, if one is going, takes it between its pieces; else this does.
        worker.execute(::runAppWork)
        return task
    }

    /** Worker: every waiting piece of another app's, in order. */
    private fun runAppWork() {
        while (true) (appWork.poll() ?: return).run()
    }

    private fun appUsedLately(b: VoiceBundle): Boolean = appUsedAt[b]?.let { SystemClock.elapsedRealtime() - it < IdlePolicy.IDLE_MS } == true

    /** Worker. */
    private fun synthForApp(voice: VoiceChoice, speed: Float, piece: String, stopped: () -> Boolean): AppPiece {
        if (stopped()) return AppPiece.Stopped
        val b = voice.bundle ?: return AppPiece.Missing
        val s = slot(b) ?: return AppPiece.Missing
        if (!usable(voice)) return AppPiece.Missing
        val loaded = s.value != null
        val t0 = SystemClock.elapsedRealtime()
        val tts = s.get { create(b, it) } ?: return AppPiece.Missing
        if (!loaded) VoiceLog.add(VoiceEvent.VOICE_FOR_APP_LOAD, VoiceForAppProcess.VOICE, LoadBucket.of(SystemClock.elapsedRealtime() - t0))
        appUsedAt[b] = SystemClock.elapsedRealtime()
        val out = AppSamples()
        // Clock times as espeak must get them in the voice's language, as for Robot's own pieces.
        val text = PieceText.of(piece, null, null, voice.lang)
        val config = GenerationConfig(sid = voice.speaker, speed = speed, extra = voice.lang?.let { mapOf("lang" to it) })
        val ok = generate(tts, text, config) { x -> !stopped() && out.add(x) }
        return when {
            stopped() -> AppPiece.Stopped
            out.size > 0 || ok -> AppPiece.Audio(out.toArray(), tts.sampleRate())
            else -> AppPiece.Failed
        }
    }

    /** E6: Robot's voice is about to play another app's [text] from [startMs] to [endMs] (elapsedRealtime). */
    internal fun appPlayed(text: String, startMs: Long, endMs: Long) = appEcho.onPiece(startMs, endMs, text)

    /** E6: a wake phrase heard at [heardAt] can't be Robot's voice reading another app's text (VoiceHub.onWake). */
    internal fun appWakeSafe(heardAt: Long): Boolean = !appEcho.mayBeWakeEcho(heardAt)

    companion object {
        /** Kokoro and Kitten both produce 24 kHz. */
        const val SAMPLE_RATE = 24_000
        const val THREADS = 4
        /** Seconds of audio the track buffers ahead of playback. */
        private const val BUFFER_S = 6
        private const val STUCK_MS = 2_500L
    }
}

/**
 * The TextToSpeech the assistant uses: the chosen sherpa-onnx voice when its model is ready, the phone's own
 * voice (AndroidTextToSpeech, made only when needed) when the model is missing, broken or failed, or when the
 * person picked it. The engine is chosen when a speaking run starts, so a reply never switches voices midway
 * unless the model fails to load.
 *
 * E6 (everyday-set-plan.md §6.3, D16): the phone's voice is another engine than Robot, always (OtherEngines.pick, which
 * notes the default before Robot in [stateDir]). With none on the phone, "System voice" is Heart (Settings › Voice says
 * why), and a voice whose model is missing has no stand-in: Robot stays quiet and logs it, never speaking through itself.
 */
class VoiceOutput internal constructor(private val ctx: Context, private val sherpa: SherpaTextToSpeech, private val stateDir: File? = null) : TextToSpeech {
    private val main = Handler(Looper.getMainLooper())
    private var system: AndroidTextToSpeech? = null
    @Volatile private var active: TextToSpeech? = null
    /** The last sentence given to a voice sounds like "stop"; when the voice last went quiet (elapsedRealtime). */
    @Volatile private var lastStopLike = false
    @Volatile private var quietSince = 0L
    @Volatile private var choice = VoiceChoice.DEFAULT
    @Volatile private var rate = 1.0f
    @Volatile private var playback = Playback.ASSISTANT
    @Volatile private var wakeWords: List<String> = emptyList()
    private var listener: TextToSpeech.Listener? = null
    /** What the panel was last told (main thread). */
    private var reported = false

    init {
        sherpa.setListener { changed() }
        sherpa.onUnavailable = { pieces ->
            main.post {
                // Never back into Robot: with no other engine the pieces go unsaid.
                val s = OtherEngines.pick(ctx, stateDir)?.let(::systemTts)
                active = s
                if (s != null) replay(pieces, s) else RLog.i("tts_none", "why" to RLog.Code("fallback"))
                changed()
            }
        }
    }

    /** The phone's voice on [engine] (never Robot's own: OtherEngines.pick), made again when the engine changed. */
    private fun systemTts(engine: String): AndroidTextToSpeech = system?.takeIf { it.engine == engine } ?: AndroidTextToSpeech(ctx, engine).also {
        system?.release()
        it.configure(rate, "")
        it.setPlayback(playback)
        it.setWakeWords(wakeWords)
        it.setListener { changed() }
        system = it
    }

    /** Main thread: tell the panel when the combined state changes. */
    private fun changed() {
        val now = isSpeaking
        if (now == reported) return
        reported = now
        if (!now) {
            active = null
            quietSince = SystemClock.elapsedRealtime()
        }
        listener?.onSpeakingChanged(now)
    }

    /** The engine for a new speaking run; null when there is none (no voice downloaded and no other engine). */
    private fun pick(): TextToSpeech? {
        if (choice != VoiceChoice.SYSTEM && sherpa.usable(choice)) return sherpa
        OtherEngines.pick(ctx, stateDir)?.let { return systemTts(it) }
        // E6 (D16): Robot is the phone's only engine. "System voice" is Heart; a missing voice has no stand-in.
        if (choice == VoiceChoice.SYSTEM && sherpa.usable(VoiceChoice.HEART)) {
            sherpa.configure(rate, VoiceChoice.HEART.id)
            return sherpa
        }
        RLog.i("tts_none", "voice" to RLog.Code(choice.id))
        return null
    }

    override fun speak(sentence: String) {
        if (sentence.isBlank()) return
        val t = active ?: pick()?.also { active = it } ?: return
        lastStopLike = EchoGuard.soundsLikeStop(sentence)
        t.speak(sentence)
    }

    override fun speakOther(sentence: String, speaker: Int?, lang: String?) {
        if (sentence.isBlank()) return
        val t = active ?: pick()?.also { active = it } ?: return
        lastStopLike = EchoGuard.soundsLikeStop(sentence)
        t.speakOther(sentence, speaker, lang)
    }

    override fun stop() {
        sherpa.stop()
        system?.stop()
        active = null
    }

    override val isSpeaking: Boolean get() = sherpa.isSpeaking || system?.isSpeaking == true

    override fun configure(rate: Float, voice: String) {
        this.rate = rate
        choice = VoiceChoice.of(voice)
        sherpa.configure(rate, voice)
        system?.configure(rate, "")
    }

    override fun setListener(listener: TextToSpeech.Listener?) {
        this.listener = listener
    }

    override fun release() {
        sherpa.release()
        system?.release()
    }

    override fun prewarm() {
        if (choice != VoiceChoice.SYSTEM) sherpa.prewarm()
    }

    override fun trim(): Boolean = !isSpeaking && sherpa.trim()

    /** Between her sentences nothing plays, so nothing is guarded but the echo of a last sentence that said a word like "stop". */
    override fun stopWordSafe(heardAt: Long): Boolean = active?.stopWordSafe(heardAt) ?: !EchoGuard.ownVoiceTail(lastStopLike, quietSince, heardAt)

    override fun wakeWordSafe(heardAt: Long): Boolean = active?.wakeWordSafe(heardAt) ?: true

    override fun saidStopLike(heardAt: Long): Boolean = active?.saidStopLike(heardAt) ?: false

    override fun setWakeWords(words: List<String>) {
        sherpa.setWakeWords(words)
        wakeWords = words
        system?.setWakeWords(words)
    }

    override fun setPlayback(p: Playback) {
        playback = p
        sherpa.setPlayback(p)
        system?.setPlayback(p)
    }

    override fun setPin(pin: OutputPin?) = sherpa.setPin(pin)

    /** Which engine speaks now, for the voice log. */
    val usesPhoneVoice: Boolean get() = active != null && active !== sherpa
}

/** A failed voice's pieces, said by [tts] instead: another voice's (a helper's) stay in "the other voice" (a lower pitch). */
internal fun replay(pieces: List<Pair<String, Boolean>>, tts: TextToSpeech) {
    for ((text, other) in pieces) if (other) tts.speakOther(text, null) else tts.speak(text)
}
