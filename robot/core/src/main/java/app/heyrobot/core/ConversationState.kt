// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.TurnStrings
import org.json.JSONObject
import app.heyrobot.core.i18n.Lang

// Pure. A conversation session's settings as each face uses them, and its heartbeat file for crash recovery
// (docs/conversation-mode.md 1.6): filesDir/transcripts/.session.json says a session is running, written atomically
// every 30 s. When :voice starts and finds one with no service holding it, the transcript is closed as interrupted and
// Robot offers Resume; it never starts recording again by itself, and after your own "Stop" in Active apps it doesn't ask.

/** A transcript's state (meta.json). */
enum class SessionStatus { RUNNING, ENDED, INTERRUPTED }

/** Conversation mode's settings for one face of a session. */
object ConversationSettings {
    /** The Interpreter tells two people apart, whatever the setting says. */
    const val INTERPRETER_SPEAKERS = 2
    val SPEAKER_CHOICES = 2..6

    /** The Interpreter always translates; the transcript does when "Translate" is on. */
    fun translate(s: RobotSettings, mode: ConvMode): Boolean = mode == ConvMode.INTERPRET || s.convTranslate

    /** Speak translations: as set, else on in the Interpreter and off in the transcript. */
    fun speak(s: RobotSettings, mode: ConvMode): Boolean = s.convSpeak ?: (mode == ConvMode.INTERPRET)

    fun maxSpeakers(s: RobotSettings, mode: ConvMode): Int = if (mode == ConvMode.INTERPRET) INTERPRETER_SPEAKERS else s.convMaxSpeakers

    /** Lines are labelled by voice: the speaker model is downloaded and verified ([modelReady]) and "Tell speakers apart" isn't off. */
    fun speakers(s: RobotSettings, modelReady: Boolean): Boolean = modelReady && s.convSpeakers != false

    /** The speaker model's download is offered (with its size): it isn't there, and you didn't turn speaker labels off. */
    fun offerSpeakerModel(s: RobotSettings, modelReady: Boolean): Boolean = !modelReady && s.convSpeakers != false

    /** The open segment's words while people talk: as set, screen on only, and off once the phone is warm. */
    fun partials(s: RobotSettings, screenOn: Boolean, warm: Boolean): Boolean = s.convPartials && screenOn && !warm

    /** The language of Robot's summaries: as set, else yours (1.1: "Robot answers in" when it is fixed, else the menus' language [ui]). */
    fun summaryLang(s: RobotSettings, ui: Lang): String = s.convSummaryLang ?: LangLabel.yours(ui, s.replyLang)
}

/** The running session's heartbeat (filesDir/transcripts/.session.json). Times are wall clock, ms. */
data class SessionHeartbeat(val id: String, val mode: ConvMode, val startedAt: Long, val beatAt: Long, val lastLineAt: Long = 0, val lines: Int = 0) {
    fun toJson(): String = JSONObject().put("id", id).put("mode", mode.name).put("startedAt", startedAt).put("beatAt", beatAt)
        .put("lastLineAt", lastLineAt).put("lines", lines).toString()

    companion object {
        const val FILE = ".session.json"

        fun fromJson(text: String?): SessionHeartbeat? = try {
            val o = JSONObject(text ?: return null)
            SessionHeartbeat(o.getString("id").also { require(TranscriptIds.valid(it)) }, enumOr(o.optString("mode"), ConvMode.TRANSCRIBE),
                o.optLong("startedAt"), o.optLong("beatAt"), o.optLong("lastLineAt"), o.optInt("lines").coerceAtLeast(0))
        } catch (_: Exception) { null }
    }
}

object SessionRecovery {
    const val BEAT_MS = 30_000L

    enum class Action {
        /** Nothing to do: no heartbeat, or the service holds the session. */
        NONE,
        /** Close it as interrupted and post "Transcription stopped unexpectedly. Saved up to 14:32. Resume". */
        OFFER_RESUME,
        /** Close it as ended, without asking: you stopped Robot yourself (Active apps). */
        CLOSE,
    }

    /** At :voice start: [beat] from the file (null: none), whether a service holds a session, and whether you stopped Robot. */
    fun decide(beat: SessionHeartbeat?, serviceRunning: Boolean, stoppedByUser: Boolean): Action = when {
        beat == null || serviceRunning -> Action.NONE
        stoppedByUser -> Action.CLOSE
        else -> Action.OFFER_RESUME
    }

    /** When the transcript is saved up to: its last line, else the last heartbeat. */
    fun savedUpTo(beat: SessionHeartbeat): Long = if (beat.lastLineAt > 0) beat.lastLineAt else beat.beatAt
}

/**
 * The one-time consent reminder (docs/conversation-mode.md 8): before the first session Robot says to tell the people
 * you're talking with, and you tick "I'll tell people". The :voice process keeps when you did (conv_consent.json); the
 * main app writes settings.json, where Settings › Conversation › "Show the reminder again" sets
 * [RobotSettings.convReminderAt]. The reminder shows again until a newer tick.
 */
data class ConsentRecord(val at: Long) {
    fun toJson(): String = JSONObject().put("at", at).toString()

    companion object {
        const val FILE = "conv_consent.json"

        /** "Before you transcribe or translate a conversation …" (shown before the first session, and again when asked). */
        val text: Phrase get() = TurnStrings.consentText()
        val TEXT: String get() = text.en()
        /** The checkbox. */
        val tick: Phrase get() = TurnStrings.consentTick()
        val TICK: String get() = tick.en()
        /** The subtle line at each start, and on the notification. */
        val line: Phrase get() = TurnStrings.consentLine()
        val LINE: String get() = line.en()

        fun fromJson(text: String?): ConsentRecord? = try {
            JSONObject(text ?: return null).optLong("at", 0).takeIf { it > 0 }?.let(::ConsentRecord)
        } catch (_: Exception) { null }

        /** The reminder is needed: never ticked, or ticked before Settings asked to show it again. */
        fun needed(record: ConsentRecord?, s: RobotSettings): Boolean = record == null || record.at <= s.convReminderAt
    }
}

/** Whether a session may start on the lock screen (docs/conversation-mode.md 1.7). */
/** fix-conversation-idle-stop-c, L7: the conversation screen's cards, so it shows one Start button at a time. */
object ConversationCards {
    /** The start card shows: nothing on, and no lines to show (none heard, or a screen over the lock screen). */
    fun start(active: Boolean, hasLines: Boolean, locked: Boolean): Boolean = !active && (!hasLines || locked)

    /** The saved card's Start shows only when neither the start card nor the reminder ([asking]) does. */
    fun savedStart(asking: Boolean, active: Boolean, hasLines: Boolean, locked: Boolean): Boolean =
        !asking && !start(active, hasLines, locked)
}

object ConversationLock {
    /** Starting needs an unlocked phone unless "Start from the lock screen" is on. */
    fun mayStart(locked: Boolean, s: RobotSettings): Boolean = !locked || s.convStartLocked

    /**
     * 1.1.2, FA8g (docs/plans/phone-lock-design.md §5.2): during a phone lock ([phoneLock]) nothing starts or resumes,
     * whatever "Start from the lock screen" says, and a session running when one starts stops ([stopsFor]). Otherwise as
     * above.
     */
    fun mayStart(locked: Boolean, s: RobotSettings, phoneLock: Boolean): Boolean = !phoneLock && mayStart(locked, s)

    /** A session that is on ([active]: running, paused or starting) stops when a phone lock is on, keeping what it has. */
    fun stopsFor(phoneLock: Boolean, active: Boolean): Boolean = phoneLock && active

    /** A screen opened over the lock screen shows only the lines heard since then; unlocked, the whole transcript. */
    fun showsEarlier(locked: Boolean): Boolean = !locked
}
