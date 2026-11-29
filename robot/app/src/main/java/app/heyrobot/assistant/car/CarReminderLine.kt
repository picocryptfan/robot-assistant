// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import android.os.SystemClock
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.assistant.handsfree.HandsFreeHub
import app.heyrobot.core.car.CarDirectionsHold
import app.heyrobot.core.car.CarPhase
import app.heyrobot.core.car.CarReminders

// VOICE PROCESS. polish-car-9 (C-9.1): the car's one queue for reminders said in car mode. RoutineHub hands it what went
// off (its notices already posted); car mode off, nothing is queued and nothing changes. Starting, a reminder waits for
// car mode's "Car mode on."; then each is said once, in order, never over Robot's voice, a hands-free turn or your maps
// app's turn instruction (CarDirectionsHold.Guidance, the one hold), and dropped after CarReminders.HOLD_MS (the notice
// stays). Locked outside the trusted session it stays queued for the unlock, with one "A reminder is waiting." for all held; a
// call holds it without the cap, which starts again when the call ends (check-polish-car-9 findings 1 and 2). Main thread.
object CarReminderLine {
    private class Held(val text: String, var at: Long)

    private const val STEP_MS = 300L
    private val queue = ArrayDeque<Held>()
    private var unlockSaid = false
    private val again = Runnable { next() }

    /** Any thread: [texts] went off. Queued only while car mode is on or starting. */
    fun wentOff(texts: List<String>) {
        if (texts.isEmpty()) return
        VoiceHub.main.post {
            if (CarModeController.state.phase == CarPhase.OFF) return@post
            val now = SystemClock.elapsedRealtime()
            texts.forEach { queue.addLast(Held(it, now)) }
            next()
        }
    }

    private fun next() {
        VoiceHub.main.removeCallbacks(again)
        val now = SystemClock.elapsedRealtime()
        val phone = HandsFreeHub.phone()
        if (phone.callActive) queue.forEach { it.at = now }
        while (queue.isNotEmpty() && now - queue.first().at > CarReminders.HOLD_MS) queue.removeFirst()
        if (queue.isEmpty()) { unlockSaid = false; return }
        if (CarModeController.state.phase == CarPhase.OFF) { unlockSaid = false; return queue.clear() }
        if (CarModeController.state.phase != CarPhase.ACTIVE || busy(now)) return later()
        val guard = HandsFreeHub.headset.settings.guard(HandsFreeHub.headset.safety, HandsFreeHub.car.settings.readAloud)
        when (val out = CarReminders.out(queue.first().text, HandsFreeHub.lang, phone, CarModeController.trusted, guard)) {
            is CarReminders.Out.Words -> {
                queue.removeFirst()
                CarVoice.say(out.line)
                if (queue.isNotEmpty()) later() else unlockSaid = false
            }
            is CarReminders.Out.Unlock -> {
                if (!unlockSaid) { unlockSaid = true; CarVoice.say(out.line) }
                later()
            }
            CarReminders.Out.Wait -> later()
        }
    }

    private fun later() { VoiceHub.main.postDelayed(again, STEP_MS) }

    private fun busy(now: Long): Boolean =
        HandsFreeHub.session != null || VoiceHub.tts.isSpeaking || CarDirectionsHold.Guidance.waits(now)
}
