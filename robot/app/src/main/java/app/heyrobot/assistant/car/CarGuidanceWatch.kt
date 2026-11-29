// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.content.Context
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.heyrobot.core.RLog
import app.heyrobot.core.car.CarDirectionsHold

// VOICE PROCESS. polish-car-5 (C-5.1): while car mode is on, Android's playback list is watched for a navigation-guidance
// player (your maps app's turn instruction), as RoutineHub's alarm watch reads alarms. CarDirectionsHold.Guidance carries it
// to Robot's voice (TurnFocus: an answer waits for the instruction, a sentence it cuts is said again) and to the
// announcements (HandsFreeMessages.busy). Only whether such a player is listed is read: nothing of the other app is kept or
// logged. Main thread.
internal object CarGuidanceWatch {
    private var audio: AudioManager? = null
    private var callback: AudioManager.AudioPlaybackCallback? = null

    /** Car mode started ([on]) or ended: the voice process's car signal (CarModeController's CarEffect.Logged and ClearLockCar, beside LockSignals.car). */
    fun car(ctx: Context, on: Boolean) = if (on) start(ctx) else stop()

    private fun start(ctx: Context) {
        if (callback != null) return
        val am = ctx.applicationContext.getSystemService(AudioManager::class.java) ?: return
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = seen(configs)
        }
        try {
            am.registerAudioPlaybackCallback(cb, Handler(Looper.getMainLooper()))
        } catch (t: Throwable) {
            RLog.w("guide_watch", t)
            return
        }
        audio = am
        callback = cb
        seen(try { am.activePlaybackConfigurations } catch (_: Throwable) { null })
    }

    private fun stop() {
        val cb = callback ?: return
        callback = null
        try { audio?.unregisterAudioPlaybackCallback(cb) } catch (_: Throwable) {}
        audio = null
        seen(null)
    }

    private fun seen(configs: List<AudioPlaybackConfiguration>?) {
        val on = callback != null && CarDirectionsHold.Guidance.guiding(configs.orEmpty().mapNotNull { runCatching { it.audioAttributes.usage }.getOrNull() })
        CarDirectionsHold.Guidance.seen(on, SystemClock.elapsedRealtime())
    }
}
