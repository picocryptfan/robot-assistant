// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.i18n.HandsFreeStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.output.GuardSettings
import app.heyrobot.core.output.Keep
import app.heyrobot.core.output.Line
import app.heyrobot.core.output.OutputContext
import app.heyrobot.core.output.OutputDecision
import app.heyrobot.core.output.OutputGuard
import app.heyrobot.core.output.PhoneState
import app.heyrobot.core.output.ReadAloud
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import app.heyrobot.core.output.SessionKind
import app.heyrobot.core.output.SpeechClass
import app.heyrobot.core.output.SpeechSource
import app.heyrobot.core.output.Trust
import app.heyrobot.core.output.Utterance

/**
 * polish-car-9 (C-9.1; the user, 21 Nov 2026, question 7): a reminder that goes off while car mode is on, or starting, is
 * said through the car once, after car mode's own line: "Reminder: stop for gas." / « Rappel : mettre de l'essence. ». The
 * notice stays as the record. Its words are personal: OutputGuard decides, and locked outside car mode's trusted session
 * it is "A reminder is waiting." once and never the words (car mode never asks you to unlock: you may be driving), and it is
 * kept for the unlock (OutputGuard's Keep.UNLOCK); during a
 * call it waits until the call ends. Pure; the app's CarReminderLine keeps the one
 * queue. The guard is asked in the car's session with your settings, so a long one is shortened while driving; your own
 * note isn't held by "Read message text aloud" (that is for messages and calendar titles, polish-car-9-c). Car mode's ACTIVE
 * phase is the car being there (it ends 30 s after the car goes), so the session's car is never "gone" here.
 */
object CarReminders {
    /** A reminder waits this long at most for car mode's line, your maps app's turn instruction or the unlock; a call holds it without the cap. EST. */
    const val HOLD_MS = 120_000L

    /** A stand-in for the car the ACTIVE phase stands for (the same device both ways, so never "gone"): the guard's device rule is car mode's own phase here. */
    private val CAR = SeenDevice(RouteType.SPEAKER)
    private val WAITING = Line(HandsFreeStrings.carReminderWaiting())

    /** "Reminder: stop for gas." in [lang], the words as you set them. */
    fun words(text: String, lang: Lang): String {
        val t = text.trim().trimEnd('.', ' ')
        val line = Line(HandsFreeStrings.carReminder("words" to t)).get(lang)
        // A note cut where it was saved (MomentReminders.MAX_TEXT) ends in "…", and one may end in "?" or "!": no "." after it.
        return if (t.isNotEmpty() && t.last() in "…?!" && line.endsWith(t.last() + ".")) line.dropLast(1) else line
    }

    /** What car mode does with a reminder now. */
    sealed interface Out {
        /** Say [line], the reminder's words, and it is done. */
        data class Words(val line: String) : Out
        /** Locked outside the trusted session: kept for the unlock; [line] ("A reminder is waiting.") is said once for all held. */
        data class Unlock(val line: String) : Out
        /** Not now (a call): it waits. */
        object Wait : Out
    }

    /** What car mode does with [text] now (check-polish-car-9 finding 1: a reminder held for the unlock stays queued). */
    fun out(text: String, lang: Lang, phone: PhoneState, trusted: Boolean, guard: GuardSettings = GuardSettings()): Out {
        val line = words(text, lang)
        val u = Utterance(SpeechClass.PERSONAL, SpeechSource.ROUTINE, line.length)
        val ctx = OutputContext(SessionKind.CAR, CAR, Trust.NOT_PRIVATE, phone, sessionDevice = CAR, carTrusted = trusted, lockAllowsPersonal = trusted)
        return when (val d = OutputGuard.decide(u, ctx, guard.copy(readAloud = ReadAloud.ALWAYS))) {
            // Shortened as a long answer is in the car; nothing follows a reminder, so no "Want more?" (the notice keeps it all).
            is OutputDecision.Speak -> Out.Words(if (d.shorten) CarSpeech.shorten(line, lang).spoken.removeSuffix(" " + CarSpeech.WANT_MORE.get(lang)) else line)
            is OutputDecision.Hold -> if (d.keep == Keep.UNLOCK && d.sayUnlock) Out.Unlock(WAITING.get(lang)) else Out.Wait
            else -> Out.Wait
        }
    }

    /** What car mode says for [text] now: its line, "A reminder is waiting.", or null while it must wait (a call). */
    fun said(text: String, lang: Lang, phone: PhoneState, trusted: Boolean, guard: GuardSettings = GuardSettings()): String? = when (val o = out(text, lang, phone, trusted, guard)) {
        is Out.Words -> o.line
        is Out.Unlock -> o.line
        Out.Wait -> null
    }
}
