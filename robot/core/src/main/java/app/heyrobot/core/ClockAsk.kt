// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.BriefStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.Phrase
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// Pure. 1.1.2: with no model to ask (none downloaded, or it couldn't load), "what time is it" and "set a timer for
// 10 minutes" went unanswered. Both are Robot's own to answer from your words: the time from the phone's clock, the
// timer as set_timer's call with the length you said (StepPhrases' timer phrases, as a routine's step reads them).

object ClockAsk {
    sealed class Answer {
        /** What time it is, in the brief's words ("It's 7:02, Thursday October 29."). */
        data class Say(val text: Phrase, val lang: Lang) : Answer()

        /** set_timer with the length you said; it runs as the model's call would (its approval, the lock, its card). */
        data class Call(val call: RawToolCall) : Answer()
    }

    private val LEAD = listOf("hey robot", "hi robot", "ok robot", "okay robot", "dis robot", "robot", "hey", "ok", "okay", "please",
        "can you", "could you", "peux tu", "pourrais tu", "est ce que tu peux", "sil te plait", "sil vous plait", "alors", "euh", "um")
    private val TAIL = listOf("please", "right now", "now", "sil te plait", "sil vous plait", "svp", "robot", "maintenant", "la")

    private val TIME_EN = setOf("what time is it", "whats the time", "what is the time", "tell me the time",
        "do you have the time", "what time it is", "time", "the time", "what time")
    private val TIME_FR = setOf("quelle heure est il", "quelle heure il est", "quelle heure quil est", "il est quelle heure",
        "cest quelle heure", "y est quelle heure", "dis moi lheure", "donne moi lheure", "lheure", "quelle heure", "tas lheure",
        "tu as lheure", "as tu lheure")
    // feat-home-time: the time in your home zone (core HomeTime), from the same clock.
    private val HOME_EN = setOf("what time is it at home", "whats the time at home", "what is the time at home", "what time is it back home",
        "whats the time back home", "what time at home", "time at home", "the time at home", "what time is it at home for me",
        "tell me the time at home", "what time is it home", "what time is it back at home")
    private val HOME_FR = setOf("quelle heure est il a la maison", "il est quelle heure a la maison", "quelle heure il est a la maison",
        "cest quelle heure a la maison", "quelle heure a la maison", "lheure a la maison", "quelle heure est il chez moi",
        "il est quelle heure chez moi", "quelle heure il est chez moi", "quelle heure est il chez nous", "il est quelle heure chez nous",
        "quelle heure quil est a la maison", "y est quelle heure a la maison", "cest quelle heure chez nous", "tas lheure a la maison")

    /** Your words, lower case, without accents, apostrophes ("cest", StepPhrases.plain) or punctuation, without a greeting or a "please" around them. */
    internal fun plain(text: String): String {
        var s = " " + StepPhrases.plain(text.lowercase()).replace(Regex("[^a-z0-9]+"), " ").trim() + " "
        var cut = true
        while (cut) {
            cut = false
            LEAD.firstOrNull { s.startsWith(" $it ") }?.let { s = s.substring(it.length + 1); cut = true }
            TAIL.firstOrNull { s.endsWith(" $it ") && s.length > it.length + 2 }?.let { s = s.substring(0, s.length - it.length - 1); cut = true }
        }
        return s.trim()
    }

    /**
     * feat-home-time: "what time is it at home" read at [now], with or without the model (the model doesn't know your home):
     * the time in [home] (null: the phone's own zone), with its own date. Null for anything else. While home is only Robot's
     * guess ([guessed], core HomeTime), the answer names [city] (its name in the answer's language) and says where to set home
     * (review MF1: installed in Paris, back in Halifax, "At home" alone took Paris for your choice).
     */
    fun home(text: String, now: ZonedDateTime, home: ZoneId?, guessed: Boolean = false,
             city: (String, Lang) -> String = { id, _ -> HomeTime.city(id) }): Answer.Say? = homeAt(plain(text), now, home, guessed, city)

    /** [text] asks the time at home (so home's file is read only then). */
    fun asksHome(text: String): Boolean = plain(text).let { it in HOME_EN || it in HOME_FR }

    private fun homeAt(p: String, now: ZonedDateTime, home: ZoneId?, guessed: Boolean, city: (String, Lang) -> String): Answer.Say? {
        val fr = p in HOME_FR
        if (!fr && p !in HOME_EN) return null
        val lang = if (fr) Lang.FR else Lang.EN
        val zone = home ?: now.zone
        val there = HomeTime.at(now.toInstant(), zone)
        val t = there.toLocalTime()
        val name = if (guessed && home != null) city(zone.id, lang) else null
        // On home time it's your own clock, said as "what time is it" says it.
        if (HomeTime.sameClock(zone, now.zone, now.toInstant())) {
            val time = if (fr) BriefClock.fr(t) else BriefClock.nowEn(t)
            return Answer.Say(name?.let { BriefStrings.homeTimeSameGuess("city" to it, "time" to time) } ?: BriefStrings.homeTimeSame("time" to time), lang)
        }
        val time = if (fr) BriefClock.fr(t) else halfOfDay(t)
        return Answer.Say(name?.let { BriefStrings.homeTimeGuess("city" to it, "time" to time, "date" to there.toLocalDate()) }
            ?: BriefStrings.homeTime("time" to time, "date" to there.toLocalDate()), lang)
    }

    /** "7:30 a.m.", "8 p.m.", "noon", "midnight" (review M3: Halifax and Tokyo are 13 hours apart). */
    private fun halfOfDay(t: LocalTime): String = when {
        t.minute == 0 && (t.hour == 0 || t.hour == 12) -> BriefClock.en(t)
        else -> (if (t.hour < 12) BriefStrings.homeAm else BriefStrings.homePm)("time" to BriefClock.en(t)).render(Langs.EN)
    }

    /**
     * What [text] asks, read at [now], when it is only the time here or a timer; null for anything else (the model's, if any).
     * The time at home is [home]'s, asked with home's zone read (review L1: none here would say "Your phone is on home time").
     */
    fun route(text: String, now: ZonedDateTime): Answer? {
        val p = plain(text)
        if (p.isEmpty()) return null
        val fr = p in TIME_FR
        if (fr || p in TIME_EN) {
            val lang = if (fr) Lang.FR else Lang.EN
            val t = now.toLocalTime()
            return Answer.Say(BriefStrings.timeAndDate("time" to if (fr) BriefClock.fr(t) else BriefClock.nowEn(t), "date" to now.toLocalDate()), lang)
        }
        val acts = StepPhrases.steps(p)
        if (acts.unparsed.isNotEmpty() || acts.refused.isNotEmpty()) return null
        val timer = ((acts.steps.singleOrNull() as? RoutineStep.Tool)?.action as? Action.SetTimer) ?: return null
        if (timer.seconds <= 0) return null
        return Answer.Call(RawToolCall(ToolName.SET_TIMER.id, mapOf("seconds" to timer.seconds)))
    }
}
