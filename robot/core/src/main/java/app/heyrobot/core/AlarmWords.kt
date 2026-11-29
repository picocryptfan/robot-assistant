// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

// Pure. 1.1 (docs/pm/handoff-dated-reminders.md points 2 and 3): an alarm is set only for a time you said, on the day it
// will ring. On a 1.1 phone "Remind me to turn off [a subscription] on the twentieth of November" set an alarm for 18:00
// that evening: the model made the time up, and Android's set-alarm intent has no date (it rings the next time the clock
// shows that hour). So set_alarm is checked against your own words this turn before it runs.

/**
 * What your own words said this turn ([words], never screen text or a tool's results), read at [now]: the days and clock
 * times in them (WhenParser.find). Null where nothing is checked (a routine's step, a skill, a helper's turn).
 */
class TurnWords(val words: String, val now: ZonedDateTime, val lang: Lang) {
    /** The days and clock times in [words], read once, and only when an alarm is to be checked. */
    val mentions: List<Mention> by lazy { WhenParser.find(words, now, lang) }

    companion object {
        fun of(words: String, now: ZonedDateTime, lang: Lang): TurnWords = TurnWords(words, now, lang)
    }
}

/** How a set_alarm call fits your words. */
sealed class AlarmFit {
    /** A time you said, on the day it rings. */
    data object Ok : AlarmFit()

    /** No clock time in your words: Robot asks "What time?". */
    data object NoTime : AlarmFit()

    /** A time you said, but not the call's ([said]): back to the model as a bad call. */
    data class OtherTime(val said: Mention) : AlarmFit()

    /**
     * Your words name [day], and the alarm would ring on another: it is never set; the dated reminder is offered instead,
     * at [time] that day (null: all day, with its alert at 9:00).
     */
    data class OtherDay(val day: LocalDate, val time: LocalTime?) : AlarmFit()
}

object AlarmWords {
    /** What the model is told when your words gave no time (Gemma reads "the user", as ActionOutcome.FOR_MODEL). */
    const val NO_TIME = "Not set: the user said no clock time. Ask them what time; never guess one." // l10n: not text (what the model reads)

    /** What the model is told when the call's time isn't one you said. */
    const val OTHER_TIME = "Not set: hour and minute must be the time the user said" // l10n: not text (what the model reads)

    /** What the model is told when the alarm was offered as a calendar reminder instead. */
    const val OFFERED = "Not set as an alarm: an alarm can't ring on another day, so a calendar event with an alert was offered instead." // l10n: not text (what the model reads)

    /**
     * 1.1 (phone, 22 Oct: « Ajoute un film ce soir de 22 h à 1 h » set a 1-minute timer): [heard] asks for an event (core
     * ToolRouter.asksEvent) or names a time range (« de 22 h à 1 h », "from 10 pm to 1 am"). Then a timer or an alarm your
     * words don't name never runs without its card (Turn).
     */
    fun event(heard: TurnWords): Boolean =
        ToolRouter.asksEvent(heard.words) || heard.mentions.any { it.clock && !it.relative && it.span.end != null }

    /**
     * 1.1.2 (a Pixel 10, 23 Oct: « Ajoute un film ce soir de 22 h a 1 h » gave 22 h-23 h on the card): an add_event whose
     * words name a start but no end takes the end of the range you said from that start; your words win over the model's
     * length. Otherwise [a] as it was.
     */
    fun saidEnd(a: Action.AddEvent, heard: TurnWords): Action.AddEvent {
        val call = (WhenParser.parse(a.whenText, heard.now, heard.lang) as? Read.Ok)?.value ?: return a
        if (call.allDay || call.end != null) return a
        val said = heard.mentions.firstOrNull { it.clock && it.span.start == call.start && it.span.end?.isAfter(call.start) == true } ?: return a
        return a.copy(minutes = Duration.between(call.start, said.span.end).toMinutes().toInt())
    }

    // polish-rem-2-b R-2.3: other words for it too: "don't let me forget", « (peux-tu / pourriez-vous) me rappeler », « n'oublie
    // pas de me rappeler », and « rapelle-moi » typed with one p.
    private val REMIND = Regex("\\bremind me\\b|\\bdo(?:n['’]?t| not) let me forget\\b|\\brap{1,2}el{1,2}(?:e|ez)[-\\s]+moi\\b|\\bme\\s+rap{1,2}el{1,2}er\\b|" +
        "\\bfai(?:s|tes)[-\\s]+moi penser\\b", RegexOption.IGNORE_CASE) // l10n: not text (a pattern)

    /** polish-rem-2-b R-2.3: [heard] asks to be reminded (the words [remindAlert] reads). */
    fun reminds(heard: TurnWords): Boolean = REMIND.containsMatchIn(respelled(heard.words))

    // fix-20-rc1-rem (rc1's phone, 1 and 2): "remnd me", "remidn me" read as nothing asked, so a weekly event went in with no
    // alert. "remind" one letter off (one dropped, added or changed, or two swapped) right before "me" reads as "remind";
    // the real words one off ("reminds", "rewind") stay as they are.
    private val BEFORE_ME = Regex("\\b(\\p{L}{5,7})(?=\\s+me\\b)", RegexOption.IGNORE_CASE) // l10n: not text (a pattern)
    private val NOT_REMIND = setOf("remind", "reminds", "rewind", "rewinds", "remand", "rebind") // l10n: not text (heard words)

    // fix-20-rc2-every (rc2's phone, wrong reply 1): "evry monday" read as no repeat, so the reminder rang once, titled "… evry".
    // "every" one letter off right before a day or a period reads as "every", « chaque » the same before a French one; the
    // real words one off ("very", "ever", "Avery", « chèque ») stay as they are.
    private val BEFORE_PERIOD = Regex("\\b(\\p{L}{4,6})(?=\\s+(?:other\\s+)?(?:(?:mon|tues|wednes|thurs|fri|satur|sun)day|day|weekday|week|weekend|month|year)s?\\b)",
        RegexOption.IGNORE_CASE) // l10n: not text (a pattern)
    private val BEFORE_PERIOD_FR = Regex("\\b(\\p{L}{5,7})(?=\\s+(?:lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche|jour|semaine|mois|ann[ée]e)\\b)",
        RegexOption.IGNORE_CASE) // l10n: not text (a pattern)
    private val NOT_EVERY = setOf("every", "ever", "very", "eery", "emery", "avery", "evert") // l10n: not text (heard words)
    private val NOT_CHAQUE = setOf("chaque", "chèque", "cheque", "chique") // l10n: not text (heard words)

    /**
     * [words] with "remind" typed one letter off before "me" spelled out ("remnd me" is "remind me"), and "every" or « chaque »
     * one letter off before a day or a period ("evry monday" is "every monday"); else as they were.
     */
    fun respelled(words: String): String = BEFORE_ME.replace(words) { m ->
        if (m.value.lowercase() !in NOT_REMIND && oneOff(m.value.lowercase(), "remind")) "remind" else m.value } // l10n: not text (heard words)
        .let { w -> BEFORE_PERIOD.replace(w) { m -> if (m.value.lowercase() !in NOT_EVERY && oneOff(m.value.lowercase(), "every")) "every" else m.value } } // l10n: not text (heard words)
        .let { w -> BEFORE_PERIOD_FR.replace(w) { m -> if (m.value.lowercase() !in NOT_CHAQUE && oneOff(m.value.lowercase(), "chaque")) "chaque" else m.value } } // l10n: not text (heard words)

    /** [a] is [b] with one letter dropped or two side by side swapped, or ([change]) one added or changed. */
    internal fun oneOff(a: String, b: String, change: Boolean = true): Boolean {
        if (a == b || (!change && a.length > b.length)) return false
        if (a.length == b.length) {
            val d = a.indices.filter { a[it] != b[it] }
            return (change && d.size == 1) || (d.size == 2 && d[1] == d[0] + 1 && a[d[0]] == b[d[1]] && a[d[1]] == b[d[0]])
        }
        val (s, l) = if (a.length < b.length) a to b else b to a
        return l.length - s.length == 1 && l.indices.any { l.removeRange(it, it + 1) == s }
    }

    /**
     * polish-rem-2 R-2.3: a "remind me" turn the model handles: its add_event (which has no alert of its own) gets the alert
     * you asked for, but only when its start is a day and time you said ("tomorrow at 3 pm"; an all-day one, a day you
     * said), so another event the model adds in the same turn gets none. Otherwise [a] as it was.
     */
    fun remindAlert(a: Action.AddEvent, heard: TurnWords): Action.AddEvent {
        if (a.alert || !reminds(heard)) return a
        val call = (WhenParser.parse(a.whenText, heard.now, heard.lang) as? Read.Ok)?.value ?: return a
        val day = call.start.toLocalDate()
        val said = if (call.allDay) heard.mentions.any { it.dated && it.span.start.toLocalDate() == day }
        else heard.mentions.any { it.clock && it.sameTime(call.start.hour, call.start.minute) &&
            (it.span.start.toLocalDate() == day || heard.mentions.any { d -> d.dated && d.span.start.toLocalDate() == day }) }
        return if (said) a.copy(alert = true, reminder = true) else a
    }

    /** The day an alarm for [h]:[m] rings, set at [now]: today if that time is still to come, else tomorrow. */
    fun rings(h: Int, m: Int, now: ZonedDateTime): LocalDate =
        if (LocalTime.of(h, m).isAfter(now.toLocalTime())) now.toLocalDate() else now.toLocalDate().plusDays(1)

    /**
     * [a] against [heard]. A day your words name comes first: when it isn't the day the alarm would ring ("on the 20th",
     * "next Friday", "tomorrow at 7" said at 6 a.m.), [AlarmFit.OtherDay]. Then a clock time: none is [AlarmFit.NoTime]; the
     * call must match one you said ("7" is 07:00 or 19:00; "7 pm" only 19:00; "in 20 minutes" the minute it falls on).
     */
    fun check(a: Action.SetAlarm, heard: TurnWords): AlarmFit {
        val clocks = heard.mentions.filter { it.clock || it.relative }
        val matches = clocks.filter { fits(it, a, heard.now) }
        val ring = rings(a.hour, a.minute, heard.now)
        heard.mentions.firstOrNull { it.dated }?.let { d ->
            // The reading of the hour the alarm takes decides the day too ("tomorrow at 4:15" at 04:30 is the next 04:15).
            val day = (d.other?.takeIf { it.hour == a.hour && it.minute == a.minute } ?: d.span.start).toLocalDate()
            if (day != ring) {
                val time = if (matches.isNotEmpty()) LocalTime.of(a.hour, a.minute) else clocks.firstOrNull { it.clock }?.time
                return AlarmFit.OtherDay(day, time)
            }
        }
        return when {
            clocks.isEmpty() -> AlarmFit.NoTime
            matches.isNotEmpty() -> AlarmFit.Ok
            else -> AlarmFit.OtherTime(clocks.first())
        }
    }

    private fun fits(m: Mention, a: Action.SetAlarm, now: ZonedDateTime): Boolean {
        if (m.relative) {
            val ring = ZonedDateTime.of(rings(a.hour, a.minute, now), LocalTime.of(a.hour, a.minute), now.zone)
            return Duration.between(m.span.start, ring).abs() <= Duration.ofMinutes(2)
        }
        return m.sameTime(a.hour, a.minute)
    }

    /**
     * The dated reminder offered for [fit] instead of the alarm: an event with an alert on [OtherDay.day], at its time or
     * all day, titled [title]. Its words are ISO (WhenParser reads them exactly).
     */
    fun reminder(fit: AlarmFit.OtherDay, title: String): Action.AddEvent {
        val whenText = fit.time?.let { "${fit.day}T" + String.format(Locale.ROOT, "%02d:%02d", it.hour, it.minute) } ?: fit.day.toString() // l10n: not text (ISO for the parser)
        return Action.AddEvent(title, whenText, alert = true, reminder = true)
    }
}
