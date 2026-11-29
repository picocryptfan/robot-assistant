// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.InfoStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.ToolStrings
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

// Pure. 1.4.2 (fix-calendar-repeat; a Pixel 10, 13 Nov 2026: "put on my calendar every second Friday …" was refused
// with "say the date like …"): a repeating event, read from your words by Robot (never a rule the model writes), written
// as the event's RRULE with a DURATION (the provider wants one, not DTEND, for a repeating event).

/**
 * How an event repeats: every [interval] days, weeks, months or years; a weekly one on [days]; a monthly one on
 * [monthDay] or on the [nth] (1 to 4, -1 the last) of [days]' one weekday; a yearly one on [month] [monthDay]. Read from
 * words ([RepeatWords]) it may leave the day out ("every 2 weeks"); [resolve] takes it from the first date.
 */
data class Repeat(val freq: Freq, val interval: Int = 1, val days: Set<DayOfWeek> = emptySet(), val monthDay: Int? = null,
    val nth: Int? = null, val month: Int? = null, val until: LocalDate? = null, val untilZone: java.time.ZoneId? = null) {
    // polish-rem-4 (R-4.2): [until] is its last day; [untilZone] that of a timed series (its RRULE's UNTIL the end of that day in UTC), null for an all-day one.
    enum class Freq { DAILY, WEEKLY, MONTHLY, YEARLY }

    /** The day it leaves out, from [anchor] (the first date it may fall on). */
    fun resolve(anchor: LocalDate): Repeat = when {
        freq == Freq.WEEKLY && days.isEmpty() -> copy(days = setOf(anchor.dayOfWeek))
        freq == Freq.MONTHLY && nth == null && monthDay == null -> copy(monthDay = anchor.dayOfMonth)
        freq == Freq.YEARLY && month == null -> copy(month = anchor.monthValue, monthDay = anchor.dayOfMonth)
        else -> this
    }

    /** [d] is a day of its pattern (any period: [occurrences] keeps to the [interval]). */
    fun matches(d: LocalDate): Boolean = when (freq) {
        Freq.DAILY -> true
        Freq.WEEKLY -> d.dayOfWeek in days
        Freq.MONTHLY -> if (nth == null) d.dayOfMonth == monthDay
        else d.dayOfWeek in days && (if (nth > 0) (d.dayOfMonth - 1) / 7 + 1 == nth else d.plusWeeks(1).monthValue != d.monthValue)
        Freq.YEARLY -> d.monthValue == month && d.dayOfMonth == monthDay
    }

    /** The first day of the pattern from [anchor] on ([skipAnchor]: after it), or null (none within eight years). */
    fun first(anchor: LocalDate, skipAnchor: Boolean): LocalDate? =
        generateSequence(if (skipAnchor) anchor.plusDays(1) else anchor) { it.plusDays(1) }.take(366 * 8 + 1).firstOrNull(::matches)

    /** The days it falls on from [first], as the provider expands its RRULE (the [interval] counted from [first]'s period). */
    fun occurrences(first: LocalDate): Sequence<LocalDate> =
        generateSequence(first) { it.plusDays(1) }.take(366 * 40).filter { d ->
            matches(d) && when (freq) {
                Freq.DAILY -> ChronoUnit.DAYS.between(first, d) % interval == 0L
                Freq.WEEKLY -> ChronoUnit.WEEKS.between(first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
                    d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) % interval == 0L
                Freq.MONTHLY -> ChronoUnit.MONTHS.between(YearMonth.from(first), YearMonth.from(d)) % interval == 0L
                Freq.YEARLY -> (d.year - first.year) % interval == 0
            }
        }.takeWhile { until == null || !it.isAfter(until) }

    /** The RRULE the provider stores (RFC 5545), weeks starting on Monday. */
    fun rrule(): String = buildString {
        append("FREQ=").append(freq.name) // l10n: not text (RFC 5545)
        if (interval > 1) append(";INTERVAL=").append(interval) // l10n: not text (RFC 5545)
        when (freq) {
            Freq.WEEKLY -> append(";WKST=MO;BYDAY=").append(days.sorted().joinToString(",") { code(it) }) // l10n: not text (RFC 5545)
            Freq.MONTHLY -> if (nth != null) append(";BYDAY=").append(nth).append(code(days.single())) // l10n: not text (RFC 5545)
            else append(";BYMONTHDAY=").append(monthDay) // l10n: not text (RFC 5545)
            Freq.YEARLY -> append(";BYMONTH=").append(month).append(";BYMONTHDAY=").append(monthDay) // l10n: not text (RFC 5545)
            Freq.DAILY -> Unit
        }
        until?.let { d -> append(";UNTIL=").append(untilZone?.let { z -> d.plusDays(1).atStartOfDay(z).minusSeconds(1).withZoneSameInstant(java.time.ZoneOffset.UTC).format(UNTIL_UTC) } ?: d.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)) } // l10n: not text (RFC 5545)
    }

    /** "Every 2 weeks on Friday" / « Toutes les 2 semaines le vendredi ». */
    fun text(): Phrase = until?.let { ToolStrings.repeatUntil("repeat" to pattern(), "last" to EventText.dayText(it, it.year)) } ?: pattern()

    private fun pattern(): Phrase = when (freq) {
        Freq.DAILY -> ToolStrings.repeatDaily()
        Freq.WEEKLY -> when {
            days == WEEKDAYS -> ToolStrings.repeatWeekdays()
            interval == 1 -> ToolStrings.repeatWeekly("days" to dayList())
            else -> ToolStrings.repeatWeeks("n" to interval.toString(), "days" to dayList())
        }
        Freq.MONTHLY -> if (nth != null) ToolStrings.repeatMonthNth("nth" to NTH.getValue(nth)(), "day" to dayName(days.single()))
        else ToolStrings.repeatMonthDay("day" to monthDayText(monthDay!!))
        Freq.YEARLY -> ToolStrings.repeatYearly("month" to EventText.monthText(month!!), "day" to monthDayText(monthDay!!))
    }

    private fun dayList(): Phrase = days.sorted().map(::dayName).reduce { a, b -> ToolStrings.repeatAnd("a" to a, "b" to b) }

    companion object {
        val WEEKDAYS = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        private val NAMES = listOf(ToolStrings.dayMonday, ToolStrings.dayTuesday, ToolStrings.dayWednesday, ToolStrings.dayThursday,
            ToolStrings.dayFriday, ToolStrings.daySaturday, ToolStrings.daySunday)
        private val NTH = mapOf(1 to ToolStrings.nthFirst, 2 to ToolStrings.nthSecond, 3 to ToolStrings.nthThird, 4 to ToolStrings.nthFourth,
            -1 to ToolStrings.nthLast)

        private fun code(d: DayOfWeek): String = d.name.take(2)
        private val UNTIL_UTC = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'") // l10n: not text (RFC 5545)

        /**
         * feat-calendar-series-delete: the repeat whose [rrule] is [rule] exactly, or null: only a rule Robot writes reads
         * back, so one with an end, a count or anything else another app wrote isn't put in words.
         */
        fun parse(rule: String?, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Repeat? {
            if (rule.isNullOrBlank()) return null
            val parts = rule.split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val freq = Freq.entries.firstOrNull { it.name == parts["FREQ"] } ?: return null // l10n: not text (RFC 5545)
            val interval = parts["INTERVAL"]?.let { it.toIntOrNull() ?: return null } ?: 1 // l10n: not text (RFC 5545)
            val byDay = parts["BYDAY"].orEmpty().split(',').filter { it.isNotEmpty() } // l10n: not text (RFC 5545)
            val nth = if (freq == Freq.MONTHLY && byDay.size == 1) byDay[0].dropLast(2).toIntOrNull() else null
            val days = byDay.map { d -> DayOfWeek.entries.firstOrNull { code(it) == d.takeLast(2) } ?: return null }.toSet()
            // polish-rem-4 (R-4.2): an end as Robot writes it, a timed series' end of its last day in UTC (read in [zone]) or an all-day one's date.
            val u = parts["UNTIL"] // l10n: not text (RFC 5545)
            val until = if (u == null) null else (if (u.length == 8) runCatching { LocalDate.parse(u, java.time.format.DateTimeFormatter.BASIC_ISO_DATE) }
                else runCatching { java.time.LocalDateTime.parse(u, UNTIL_UTC).atOffset(java.time.ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDate() }).getOrNull() ?: return null
            val r = Repeat(freq, interval, days, parts["BYMONTHDAY"]?.toIntOrNull(), nth, parts["BYMONTH"]?.toIntOrNull(), until, // l10n: not text (RFC 5545)
                if (u != null && u.length != 8) zone else null)
            return r.takeIf { runCatching { it.rrule() == rule && it.text().en().isNotEmpty() }.getOrDefault(false) }
        }
        private fun dayName(d: DayOfWeek): Phrase = NAMES[d.value - 1]()
        private fun monthDayText(day: Int): Phrase = if (day == 1) InfoStrings.firstOfMonth() else Phrase.plain(day.toString())

        /** The provider's DURATION for [start] to [end]: whole days for an all-day event ("P1D"), else seconds ("P3600S"). */
        fun duration(start: ZonedDateTime, end: ZonedDateTime, allDay: Boolean): String =
            if (allDay) "P${maxOf(1, ChronoUnit.DAYS.between(start.toLocalDate(), end.toLocalDate()))}D" // l10n: not text (RFC 5545)
            else "P${maxOf(60, ChronoUnit.SECONDS.between(start, end))}S" // l10n: not text (RFC 5545)

        /** A DURATION as the provider stores it ("P3600S", "PT1H30M", "P1D", "P1W") in milliseconds, or null. */
        fun durationMillis(text: String?): Long? {
            val m = Regex("""([+-])?P(?:(\d+)W)?(?:(\d+)D)?(?:T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?""").matchEntire(text?.trim()?.uppercase(Locale.ROOT) ?: return null) ?: return null
            val g = m.groupValues
            val n = { i: Int -> g[i].toLongOrNull() ?: 0L }
            val ms = ((((n(2) * 7 + n(3)) * 24 + n(4)) * 60 + n(5)) * 60 + n(6)) * 1000
            return if (g[1] == "-") -ms else ms
        }
    }
}

/** A repeating add_event read: its first occurrence ([span], with its end) and how it repeats. */
/** fix-calendar-start-143: [moved], a start said by its date that isn't one of the repeat's days (the card says so). */
data class Repeating(val span: WhenSpan, val repeat: Repeat, val moved: Phrase? = null)

/** fix-calendar-repeat-c: what ToolExecutor.prepareEvent writes for an add_event: its first span and its repeat (null: once). */
data class EventTimes(val span: WhenSpan, val repeat: Repeat?, val moved: Phrase? = null)

object RepeatWords {
    /** What [read] found: no repeat words, a repeat ([said] the words, [rest] the text without them), or one it can't write. */
    sealed class Found {
        data object None : Found()
        data object Unsupported : Found()
        data class Ok(val repeat: Repeat, val said: String, val rest: String, val end: End? = null) : Found()
    }

    /** polish-rem-4 (R-4.2): how a series ends: for [n] [unit]s from its first day, after [n] times, or on a date. */
    sealed class End {
        data class For(val n: Long, val unit: ChronoUnit) : End()
        data class Times(val n: Int) : End()
        data class On(val month: Int, val day: Int, val year: Int?) : End()
    }

    private val DAY_WORDS = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY, "lundi" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "mardi" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY, "mercredi" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "jeudi" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY, "vendredi" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY, "samedi" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY, "dimanche" to DayOfWeek.SUNDAY,
    )
    private val MONTH_WORDS = listOf(
        listOf("january", "jan", "janvier"), listOf("february", "feb", "fevrier"), listOf("march", "mar", "mars"), listOf("april", "apr", "avril"),
        listOf("may", "mai"), listOf("june", "jun", "juin"), listOf("july", "jul", "juillet"), listOf("august", "aug", "aout"),
        listOf("september", "sept", "sep", "septembre"), listOf("october", "oct", "octobre"), listOf("november", "nov", "novembre"),
        listOf("december", "dec", "decembre"),
    ).flatMapIndexed { i, ws -> ws.map { it to i + 1 } }.toMap()
    private val NUMBERS = mapOf("one" to 1, "un" to 1, "two" to 2, "deux" to 2, "other" to 2, "second" to 2, "2nd" to 2, "three" to 3, "trois" to 3,
        "four" to 4, "quatre" to 4, "five" to 5, "cinq" to 5, "six" to 6)
    private val NTHS = mapOf("first" to 1, "1st" to 1, "premier" to 1, "premiere" to 1, "1er" to 1, "1re" to 1, "second" to 2, "2nd" to 2,
        "deuxieme" to 2, "2e" to 2, "third" to 3, "3rd" to 3, "troisieme" to 3, "3e" to 3, "fourth" to 4, "4th" to 4, "quatrieme" to 4, "4e" to 4,
        "last" to -1, "dernier" to -1, "derniere" to -1)

    private val D = "(${DAY_WORDS.keys.sortedByDescending { it.length }.joinToString("|")})s?"
    // fix-cr-14-rem-4-b: the day's word may be said again between days ("and on Thursday", « et le jeudi », "on Wednesday").
    private val DS = "($D(?:(?: and| et)?(?: on| les?)? $D)*)" // l10n: not text (a pattern)
    private val M = "(${MONTH_WORDS.keys.sortedByDescending { it.length }.joinToString("|")})"
    private val N = "(\\d{1,2}|${NUMBERS.keys.sortedByDescending { it.length }.joinToString("|")})"
    private val NTH = "(${NTHS.keys.sortedByDescending { it.length }.joinToString("|")})"
    private const val DN = "(\\d{1,2}(?:st|nd|rd|th|er|e)?|premier)"
    private const val EVERY = "(?:every|each|chaque|tous les|toutes les)"
    private val EVERY_WEEKS = "(?:every|each|chaque|toutes les|aux|a toutes les) $N (?:weeks?|semaines?)" // l10n: not text (a pattern)
    private const val FORTNIGHT = "(?:biweekly|bi weekly|fortnightly)"

    private fun day(w: String): DayOfWeek = DAY_WORDS.getValue(w.removeSuffix("s").let { if (it in DAY_WORDS) it else w })
    private fun days(s: String): Set<DayOfWeek> = Regex(D).findAll(s).map { day(it.groupValues[1]) }.toSet()
    private fun num(w: String): Int = w.toIntOrNull() ?: NUMBERS.getValue(w)
    private fun dayNum(w: String): Int = if (w == "premier") 1 else w.takeWhile { it.isDigit() }.toInt()

    private class Rule(pattern: String, val make: (List<String>) -> Repeat?) {
        val re = Regex("\\b(?:$pattern)\\b")
    }

    private fun weekly(n: Int, ds: Set<DayOfWeek> = emptySet()) = Repeat(Repeat.Freq.WEEKLY, n, ds)
    private fun monthly(day: Int) = Repeat(Repeat.Freq.MONTHLY, monthDay = day)
    private fun yearly(month: String, day: String) = Repeat(Repeat.Freq.YEARLY, month = MONTH_WORDS.getValue(month), monthDay = dayNum(day))

    // The most precise first: "the first Monday of the month" before "every Monday", "every weekday" before "every day".
    private val RULES = listOf(
        // fix-calendar-repeat-c: "every" or "each" is said ("the last Friday of the month" alone is one day).
        Rule("(?:every|each|chaque) (?:the |le )?$NTH $D (?:of|du|de) (?:the |le )?(?:month|mois)|(?:(?:the|le) )?$NTH $D (?:of|de) (?:every|each|chaque|tous les) (?:month|mois)") { g ->
            val i = if (g[1].isNotEmpty()) 1 else 3; Repeat(Repeat.Freq.MONTHLY, days = setOf(day(g[i + 1])), nth = NTHS.getValue(g[i])) },
        Rule("(?:monthly|every month|each month|chaque mois|tous les mois) (?:on )?(?:the |le )?$NTH $D") { g ->
            Repeat(Repeat.Freq.MONTHLY, days = setOf(day(g[2])), nth = NTHS.getValue(g[1])) },
        Rule("(?:every|each) (?:other|second|2nd) $DS|un $D sur deux|(?:tous les|toutes les) deux $D") { g ->
            weekly(2, if (g[1].isNotEmpty()) days(g[1]) else setOf(day(g.drop(4).first { it.isNotEmpty() }))) },
        // fix-cr-14-rem-4-b: "every 2 weeks on Thursday" before the days-first rule, which would read "starting Monday, every 2 weeks" as Mondays.
        Rule("$EVERY_WEEKS (?:on|le|les) (?:a |the )?$DS") { g -> weekly(num(g[1]), days(g[2])) },
        // m16-1: the days said first ("Monday and Thursday every 2 weeks") before "every 2 weeks" alone takes the rule; each reads a day set.
        Rule("(?:on |le |les )?$DS (?:every|toutes les|aux) $N (?:weeks|semaines)") { g -> weekly(num(g[4]), days(g[1])) },
        Rule(EVERY_WEEKS) { g -> weekly(num(g[1])) },
        // fix-cr-14-rem-4-b: the days said first here too ("Tuesday and Thursday fortnightly").
        Rule("(?:on |le |les )?$DS $FORTNIGHT|$FORTNIGHT(?: on (?:a |the )?$DS)?") { g ->
            weekly(2, g[1].ifEmpty { g[4] }.let { if (it.isEmpty()) emptySet() else days(it) }) },
        Rule("(?:every|each) week ?days?|(?:on )?weekdays|(?:tous les|chaque) jours? (?:de|en) semaine|en semaine|(?:(?:chaque|tous les) jours? |(?:chaque semaine|toutes les semaines) )du lundis? au vendredis?|du lundi au vendredi (?:chaque semaine|toutes les semaines)|(?:chaque|tous les) lundis? au vendredis?|(?:every|each) (?:day |week )?(?:from )?monday (?:to|through|thru) friday|(?:from )?monday (?:to|through|thru) friday (?:every|each) week") {
            weekly(1, Repeat.WEEKDAYS) },
        Rule("every ?day|each day|daily|tous les jours|chaque jour|quotidiennement") { Repeat(Repeat.Freq.DAILY) }, // l10n: not text (a pattern)
        Rule("$EVERY $DS") { g -> weekly(1, days(g[1])) },
        Rule("(?:weekly|every week|each week|chaque semaine|toutes les semaines) (?:on |le )?(?:a |the )?$DS") { g -> weekly(1, days(g[1])) },
        // "on Fridays" and "on Mondays and Wednesdays", never "on Friday" or "on Weds" (one Wednesday).
        Rule("on $DS") { g -> if (Regex("[a-z]+").findAll(g[1]).all { it.value in setOf("and", "et", "on") || it.value.endsWith("days") }) weekly(1, days(g[1])) else null }, // l10n: not text (words read)
        Rule("(?:every|each) month on (?:the )?$DN|(?:monthly|chaque mois|tous les mois) (?:on )?(?:the |le )?$DN") { g ->
            monthly(dayNum(g.drop(1).first { it.isNotEmpty() })) },
        Rule("(?:on )?the $DN (?:of )?(?:every|each) month|le $DN (?:de chaque|de tous les|chaque) mois") { g ->
            monthly(dayNum(g.drop(1).first { it.isNotEmpty() })) },
        Rule("(?:every|each) year on (?:the )?$M $DN|(?:yearly|annually) on $M $DN|(?:every|each) $M $DN|(?:on )?$M $DN every year") { g ->
            val i = listOf(1, 3, 5, 7).first { g[it].isNotEmpty() }; yearly(g[i], g[i + 1]) },
        Rule("(?:every|each) year on the $DN of $M|(?:chaque annee|tous les ans) le $DN $M|le $DN $M (?:de chaque annee|chaque annee|tous les ans)|(?:tous les|chaque) $DN $M") { g ->
            val i = listOf(1, 3, 5, 7).first { g[it].isNotEmpty() }; yearly(g[i + 1], g[i]) },
        Rule("every week|each week|weekly|chaque semaine|toutes les semaines") { weekly(1) }, // l10n: not text (a pattern)
        Rule("every month|each month|monthly|chaque mois|tous les mois") { Repeat(Repeat.Freq.MONTHLY) }, // l10n: not text (a pattern)
        Rule("every year|each year|yearly|annually|chaque annee|tous les ans") { Repeat(Repeat.Freq.YEARLY) }, // l10n: not text (a pattern)
    )

    /** Words that ask for a repeat no rule above reads ("every last weekday of the month", "every 3 hours"). */
    private val ASKS = Regex("\\b(?:every|each|daily|weekly|monthly|yearly|annually|biweekly|fortnightly|repeat\\w*|recurring|weekdays|chaque|tous les|toutes les|sur deux|aux deux|quotidien\\w*|hebdomadaire\\w*|mensuel\\w*|annuel\\w*)\\b") // l10n: not text (a pattern)

    /** fix-calendar-repeat-c: a time after "until" (an end time: "9 until 10am", « jusqu'à 17 h »), not the series' end. */
    private val TIME_NEXT = "(?:noon|midnight|midi|minuit|\\d{1,2}(?:[:.h]\\d{2})?(?: ?(?:am|pm|a\\.m\\.?|p\\.m\\.?|h|heures?|o.?clock))?\\b(?! ?(?:st|nd|rd|th|er|e)\\b| $M\\b| ?[/-] ?\\d))" // l10n: not text (a pattern)

    /** fix-calendar-repeat-c: words that end a series ("until June 30", "for 6 weeks", « jusqu'au 30 juin »): no UNTIL or COUNT yet. */
    private val ENDS = Regex("\\b(?:until|till|through|thru|ending|jusqu(?:['\\u2019] ?| )(?:aux|au|a|en))\\b(?! (?:on |at |le |a )?$TIME_NEXT)" + // l10n: not text (a pattern)
        "|\\b(?:for|pendant|durant)(?: the next| the following| les)? (?:\\d{1,3}|$N|a|an|un|une) (?:weeks?|months?|years?|days?|times|occurrences?|semaines?|mois|ans|annees?|jours?|fois)\\b" + // l10n: not text (a pattern)
        "|\\b(?:\\d{1,3}|$N) (?:times|fois)\\b(?! (?:a|per|par)\\b)") // l10n: not text (a pattern)

    // polish-rem-4 (R-4.2): the ends Robot writes: "for 10 days", « pendant 2 semaines », "10 times", « 10 fois », "until December 22", « jusqu'au 22 décembre ».
    private val END_N = mapOf("a" to 1, "an" to 1, "one" to 1, "un" to 1, "une" to 1, "two" to 2, "deux" to 2, "three" to 3, "trois" to 3, "four" to 4, // l10n: not text (words Robot hears)
        "quatre" to 4, "five" to 5, "cinq" to 5, "six" to 6, "seven" to 7, "sept" to 7, "eight" to 8, "huit" to 8, "nine" to 9, "neuf" to 9, "ten" to 10, // l10n: not text (words Robot hears)
        "dix" to 10, "eleven" to 11, "onze" to 11, "twelve" to 12, "douze" to 12, "fifteen" to 15, "quinze" to 15, "twenty" to 20, "vingt" to 20, "thirty" to 30, "trente" to 30) // l10n: not text (words Robot hears)
    private val END_NUM = "(\\d{1,3}|${END_N.keys.sortedByDescending { it.length }.joinToString("|")})" // l10n: not text (a pattern)
    private val END_FOR = "\\b(?:for|pendant|durant)(?: the next| the following| les)? $END_NUM (days?|weeks?|months?|years?|jours?|semaines?|mois|ans|annees?)\\b" // l10n: not text (a pattern)
    private val END_TIMES = "\\b(?:for )?$END_NUM (?:times|fois|occurrences?)\\b(?! (?:a|per|par)\\b)" // l10n: not text (a pattern)
    private val END_ON = "\\b(?:until|till|til|through|thru|ending(?: on)?|jusqu(?:['\\u2019] ?| )(?:au|a)(?: le)?) (?:the )?" + // l10n: not text (a pattern)
        "(?:$M (\\d{1,2})(?:st|nd|rd|th)?|(\\d{1,2}|premier)(?:st|nd|rd|th|er|e)? (?:of )?$M)(?: (\\d{4}))?\\b" // l10n: not text (a pattern)
    private val END = Regex("$END_FOR|$END_TIMES|$END_ON") // l10n: not text (a pattern)
    private val END_ALL = Regex("^(?:$END_FOR|$END_TIMES|$END_ON)$") // l10n: not text (a pattern)

    private fun endOf(m: MatchResult): End? {
        val g = m.groupValues
        fun n(w: String) = (w.toIntOrNull() ?: END_N[w])?.takeIf { it in 1..999 }
        return when {
            g[1].isNotEmpty() -> n(g[1])?.let { End.For(it.toLong(), when (g[2].first()) { 'd', 'j' -> ChronoUnit.DAYS; 'w', 's' -> ChronoUnit.WEEKS; 'm' -> ChronoUnit.MONTHS; else -> ChronoUnit.YEARS }) }
            g[3].isNotEmpty() -> n(g[3])?.let { End.Times(it) }
            else -> End.On(MONTH_WORDS.getValue(g[4].ifEmpty { g[7] }), dayNum(g[5].ifEmpty { g[6] }), g[8].toIntOrNull())
        }
    }

    /** polish-rem-4 (R-4.2): [text] is an end Robot writes and nothing else (", 10 times", "until December 22"). */
    fun endsAll(text: String): Boolean = normalize(text).let { t -> END_ALL.matches(t) && END.find(t)?.let(::endOf) != null }

    /** polish-rem-4 (R-4.2): [w] split before an end said last ("… à 9 h, 10 fois": "… à 9 h" and "10 fois"), or null. */
    private fun endLast(w: String): Pair<String, String>? {
        val ws = w.trim().split(Spaces.RUN)
        return (1 until ws.size).firstOrNull { endsAll(ws.drop(it).joinToString(" ")) }
            ?.let { k -> ws.take(k).joinToString(" ").trimEnd(',', ' ') to ws.drop(k).joinToString(" ") }
    }

    /** [text] lower case, without accents or most punctuation (times keep their ':' and '.'). */
    fun normalize(text: String): String = Fold.marks(text.lowercase(Locale.ROOT))
        .replace(Regex("[,;!?«»\"“”()]"), " ").replace(Spaces.RUN, " ").trim()

    /** The repeat [text] asks for, if any. A rule that reads an impossible day (the 32nd) counts as one it can't write. */
    fun read(text: String): Found {
        val t = normalize(text)
        for (rule in RULES) {
            val m = rule.re.find(t) ?: continue
            val r = try { rule.make(m.groupValues) } catch (_: NoSuchElementException) { null } ?: continue
            if (!valid(r)) return Found.Unsupported
            // fix-calendar-fr-daily-142: « à 9 h à partir du 18 novembre » keeps its « le », else "9 h 18" reads as 9:18.
            // fix-calendar-fr-start: « à partir d'aujourd'hui » read "fromaujourd'hui"; « dès », « à compter de » start one too.
            val rest = (t.removeRange(m.range)).replace(Regex("\\b(?:a partir du|a compter du|commencant le|des le) (?=\\d|(?:$FR_DAYS)\\b)"), "starting le ")
                .replace(Regex("\\b(?:a partir|a compter) (?:du\\b|de\\b|d['’])|\\bdes (?=aujourd|demain|apres demain|$D\\b)"), "from ").replace(Spaces.RUN, " ").trim()
            // fix-calendar-repeat-c: an end Robot doesn't write yet gets its line, never an endless series or the date hint.
            // polish-rem-4 (R-4.2): an end it reads goes with the repeat; any other still gets the line.
            val e = END.find(rest)
            val ending = e?.let(::endOf)
            val left = if (e == null || ending == null) rest else rest.removeRange(e.range).replace(Spaces.RUN, " ").trim()
            if (ENDS.containsMatchIn(left)) return Found.Unsupported
            return Found.Ok(r, m.value, left, ending)
        }
        return if (ASKS.containsMatchIn(t)) Found.Unsupported else Found.None
    }

    /**
     * polish-rem-4 (R-4.1): the repeat [text] says, whole and nothing else ("every other Monday", « un lundi sur deux »,
     * "monthly on the 1st"), as [read] would read it; null when the words say more or something else.
     */
    fun whole(text: String): Repeat? {
        val t = normalize(text)
        for (rule in RULES) {
            val m = rule.re.matchEntire(t) ?: continue
            val r = try { rule.make(m.groupValues) } catch (_: NoSuchElementException) { null } ?: continue
            return r.takeIf { valid(it) }
        }
        return null
    }

    /** Words that may be left over beside a repeat ("every Friday starting …", « à partir du … »). */
    private val FILLER = setOf("on", "at", "the", "from", "starting", "le", "a", "de", "du", "des", "then", "after", "that", "puis", "ensuite", "apres", "ca", "cela") // l10n: not text (words read)

    /**
     * fix-calendar-repeat-b: "starting the 20th", « à partir du 20 » (read as "starting 20"): a day of the month that starts the
     * series, never a time ("starting 9 am", "starting 20 h"), nor a date with its month (fix-calendar-repeat-d: "starting 4
     * December", « à partir du 20 janvier » go to WhenParser whole).
     */
    private val START_DAY = Regex("\\b(?:starting|beginning)(?: on| from)?(?: the| le)? (\\d{1,2})(?:st|nd|rd|th|er|e)?\\b(?!\\s?(?:[:.h]|am\\b|pm\\b|a\\.m|p\\.m|o.?clock)| (?:of |de )?$M\\b)") // l10n: not text (a pattern)
    private val START = Regex("\\b(?:starting|beginning)(?: on| from)?\\b") // l10n: not text (a pattern)

    /** fix-calendar-start-143: a day of the month in words after "starting" ("the thirteenth", « le treize »), as its number. */
    private val DAY_NUMBERS: Map<String, Int> = buildMap {
        val units = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth") // l10n: not text (words read)
        units.forEachIndexed { i, w -> put(w, i + 1); put("twenty-$w", 21 + i); put("twenty $w", 21 + i) }
        listOf("tenth", "eleventh", "twelfth", "thirteenth", "fourteenth", "fifteenth", "sixteenth", "seventeenth", "eighteenth", "nineteenth") // l10n: not text (words read)
            .forEachIndexed { i, w -> put(w, 10 + i) }
        put("twentieth", 20); put("thirtieth", 30); put("thirty-first", 31); put("thirty first", 31) // l10n: not text (words read)
        val fr = listOf("premier", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix", "onze", "douze", "treize", // l10n: not text (words read)
            "quatorze", "quinze", "seize", "dix-sept", "dix-huit", "dix-neuf", "vingt", "vingt et un", "vingt-deux", "vingt-trois", "vingt-quatre",
            "vingt-cinq", "vingt-six", "vingt-sept", "vingt-huit", "vingt-neuf", "trente", "trente et un")
        fr.forEachIndexed { i, w -> put(w, i + 1); put(w.replace('-', ' '), i + 1) }
    }
    private val FR_DAYS = DAY_NUMBERS.keys.filter { !it.endsWith("st") && !it.endsWith("th") && !it.endsWith("nd") && !it.endsWith("rd") }
        .sortedByDescending { it.length }.joinToString("|")
    private val DAY_WORD = Regex("\\b(starting|beginning)((?: on| from)?(?: the| le)? )(${DAY_NUMBERS.keys.sortedByDescending { it.length }.joinToString("|")})\\b(?! (?:week|$D))") // l10n: not text (a pattern)
    private val M_WORD = Regex("\\b$M\\b") // l10n: not text (a pattern)
    private val YEAR = Regex("\\b(?:19|20)\\d\\d\\b") // l10n: not text (a pattern)

    /**
     * fix-calendar-start-143: the [day] of a month a series starts on: this month's or next month's still to come, or one
     * just passed, at most [back] days (one repeat) back: "starting the 13th" said on the 14th is yesterday, "starting the 1st"
     * of a weekly one is next month's; of these, the nearest that [fits] the repeat's days, else the nearest (which the caller
     * says isn't one). Null (fix-calendar-143-rc2-b): this month has no such day and none is in reach back; Robot asks, never
     * moves it to another month.
     */
    private fun nearestMonthDay(day: Int, today: LocalDate, back: Long, fits: (LocalDate) -> Boolean): LocalDate? {
        val month = today.withDayOfMonth(1)
        // review-143-rc2 Low 5: this month's day, gone, when next month has none (the 29th on 31 Jan 2027): this month has it,
        // so null ("This month has no day …") is only for a day this month lacks.
        val next = if (day > month.lengthOfMonth()) null
        else month.withDayOfMonth(day).let { mine -> mine.takeIf { !it.isBefore(today) } ?: month.plusMonths(1).takeIf { day <= it.lengthOfMonth() }?.withDayOfMonth(day) ?: mine }
        val last = (1L..back).map { today.minusDays(it) }.firstOrNull { it.dayOfMonth == day }
        val near = listOfNotNull(last, next).sortedBy { kotlin.math.abs(ChronoUnit.DAYS.between(today, it)) }
        return near.firstOrNull(fits) ?: near.firstOrNull()
    }

    /** fix-calendar-143-rc2: a whole day said, and the words that join a start to its repeat. */
    private val ALL_DAY = Regex("\\b(?:all day|all-day|whole day|toute la journee|journee complete)\\b") // l10n: not text (a pattern)
    private val THEN = Regex("\\b(?:then|puis|ensuite)\\b|\\b(?:after|apres) (?:that|ca|cela)\\b") // l10n: not text (a pattern)

    /**
     * fix-calendar-143-rc2-b (the main session's call 1, replacing fix-143-rc1's flat 7 days): how far back a series' start
     * is kept as said, one repeat (7 days weekly, 14 every second week, a month monthly), so it keeps the person's rhythm;
     * beyond, the next such date.
     */
    private fun oneRepeatBack(r: Repeat, today: LocalDate): Long = when (r.freq) {
        Repeat.Freq.DAILY -> r.interval.toLong()
        Repeat.Freq.WEEKLY -> 7L * r.interval
        Repeat.Freq.MONTHLY -> ChronoUnit.DAYS.between(today.minusMonths(r.interval.toLong()), today)
        Repeat.Freq.YEARLY -> ChronoUnit.DAYS.between(today.minusYears(r.interval.toLong()), today)
    }

    /** fix-calendar-start-143: "starting last Friday", « à partir de vendredi dernier »: the one before today. */
    private val YESTERDAY = Regex("\\b(?:from)?(?:yesterday|hier)\\b") // l10n: not text (a pattern)
    private val LAST_DAY = Regex("\\blast $D\\b|\\b$D dernier\\b") // l10n: not text (a pattern)

    /**
     * fix-calendar-repeat-b: the add_event's status for [r]: a repeat Robot can't write ends the turn on Robot's own line
     * (FAILED settles it, ActionOutcome.settles); words the model may put right stay INVALID.
     */
    fun status(r: Read.Unreadable): ActionStatus =
        if (r.detail == ToolStrings.repeatUnsupported().en() || r.detail == InfoStrings.timePassed().en()) ActionStatus.FAILED
        else ActionStatus.INVALID

    private fun valid(r: Repeat): Boolean = r.interval in 1..52 && r.monthDay?.let { it in 1..31 } != false &&
        (r.month == null || r.monthDay!! <= java.time.Month.of(r.month).maxLength())

    /**
     * An add_event's [whenText] that names a repeat: its first occurrence from [now] (the next day of the pattern on or
     * after the day named, today counting while its time is still to come; no time, a whole day) and its end, as
     * [Events.times] has it. Null: no repeat words. [Read.Unreadable]: a repeat Robot can't write, or the rest unreadable.
     */
    fun plan(whenText: String, minutes: Int?, now: ZonedDateTime, defaultMinutes: Int, lang: Lang): Read<Repeating>? {
        val found = when (val f = read(whenText)) {
            Found.None -> return null
            Found.Unsupported -> return Read.Unreadable(ToolStrings.repeatUnsupported())
            is Found.Ok -> f
        }
        val today = now.toLocalDate()
        var anchor = today
        var time: LocalTime? = null
        var length: Duration? = null
        // fix-calendar-repeat-b: "starting the 20th" names the first date; "starting next Friday" leaves the date to WhenParser.
        var rest = DAY_WORD.replace(found.rest) { m -> "${m.groupValues[1]}${m.groupValues[2]}${DAY_NUMBERS.getValue(m.groupValues[3])}" }
        // fix-calendar-start-143: a start said by its date, which the repeat's days must hold (said, never moved).
        var named = false
        // fix-calendar-143-rc2 (cal-143-09): a start said in words ("starting today at 9") is the first day even when its time is gone.
        var said = false
        // fix-calendar-143-rc2 (cal-143-01): "then … after that", « puis … après ça » join the start to the repeat: not a time.
        rest = rest.replace(THEN, " ").replace(Spaces.RUN, " ").trim()
        START_DAY.find(rest)?.let { m ->
            val day = m.groupValues[1].toInt().takeIf { it in 1..31 } ?: return Read.Unreadable(ToolStrings.repeatUnsupported())
            anchor = nearestMonthDay(day, today, oneRepeatBack(found.repeat, today)) { d -> found.repeat.resolve(d).matches(d) }
                ?: return Read.Unreadable(ToolStrings.repeatNoSuchDay("day" to day.toString()))
            rest = rest.removeRange(m.range)
            named = true
            said = true
        }
        YESTERDAY.find(rest)?.let { m -> anchor = today.minusDays(1); rest = rest.removeRange(m.range); said = true }
        LAST_DAY.find(rest)?.let { m ->
            said = true
            anchor = today.minusDays(1).with(TemporalAdjusters.previousOrSame(day(m.groupValues[1].ifEmpty { m.groupValues[2] })))
            rest = rest.removeRange(m.range)
        }
        rest = rest.replace(START, " ").replace(Spaces.RUN, " ").trim()
        if (rest.split(' ').any { it.isNotEmpty() && it !in FILLER }) {
            val s = when (val r = WhenParser.parse(rest, now, lang)) {
                is Read.Unreadable -> return r
                is Read.Ok -> r.value
            }
            if (WhenParser.find(rest, now, lang).any { it.dated }) {
                anchor = s.start.toLocalDate()
                said = true
                named = named || rest.any { it.isDigit() }
                // fix-calendar-start-143: "starting November 13" said on the 14th is this year's, not next year's (WhenParser's for a one-off);
                // fix-143-rc1: only when just passed, so "starting June 1" said in November is next June.
                val lastYear = anchor.minusYears(1)
                if (M_WORD.containsMatchIn(rest) && !YEAR.containsMatchIn(rest) && lastYear.dayOfMonth == anchor.dayOfMonth &&
                    ChronoUnit.DAYS.between(lastYear, today) in 1..oneRepeatBack(found.repeat, today)) anchor = lastYear
            }
            if (!s.allDay) {
                time = s.start.toLocalTime()
                length = s.end?.let { Duration.between(s.start, it) }
            }
        }
        // fix-calendar-start-143: a start already gone is fine for a series: it fixes which days (13 Nov, 27 Nov, …).
        val repeat = found.repeat.resolve(anchor)
        val passed = !said && time != null && anchor == today && now.toLocalDate().atTime(time).atZone(now.zone).isBefore(now.truncatedTo(ChronoUnit.MINUTES))
        val first = repeat.first(anchor, passed) ?: return Read.Unreadable(ToolStrings.repeatUnsupported())
        // polish-rem-4 (R-4.2): an end is the last day the series falls on within it, so it stops there (never COUNT=N for N days or weeks).
        val ended = found.end?.let { e ->
            val limit = when (e) {
                is End.For -> first.plus(e.n, e.unit).minusDays(1)
                is End.Times -> null
                is End.On -> runCatching { LocalDate.of(e.year ?: today.year, e.month, e.day) }.getOrNull()?.let { if (e.year == null && it.isBefore(today)) it.plusYears(1) else it }
                    ?: return Read.Unreadable(ToolStrings.repeatUnsupported())
            }
            val days = repeat.occurrences(first)
            val last = (if (e is End.Times) days.take(e.n) else days.takeWhile { !it.isAfter(limit!!) }).lastOrNull()
                ?: return Read.Unreadable(ToolStrings.repeatEndsFirst("end" to EventText.dayText(limit!!, today.year), "first" to EventText.dayText(first, today.year)))
            repeat.copy(until = last, untilZone = if (time == null) null else now.zone)
        } ?: repeat
        val start = if (time == null) first.atStartOfDay(now.zone) else ZonedDateTime.of(first, time, now.zone)
        val end = if (time == null) first.plusDays(1).atStartOfDay(now.zone)
        else start.plus(length ?: Duration.ofMinutes((minutes ?: defaultMinutes).toLong()))
        val moved = if (named && first != anchor) ToolStrings.repeatStartOff("day" to EventText.dayText(anchor, today.year), "first" to EventText.dayText(first, today.year)) else null
        val note = listOfNotNull(moved, nextNote(start, time == null, ended, now)).let { if (it.size > 1) Phrase.Join(it) else it.firstOrNull() }
        return Read.Ok(Repeating(WhenSpan(start, end, time == null), ended, note))
    }

    /**
     * fix-calendar-143-rc2-c (the main session's call 5): a series starting at [start] whose first occurrence is before [now]
     * (a whole day: before today): its next one to come; null when the first is still to come.
     */
    fun nextAfter(start: ZonedDateTime, allDay: Boolean, repeat: Repeat, now: ZonedDateTime): LocalDate? {
        fun gone(d: LocalDate) = if (allDay) d.isBefore(now.toLocalDate()) else ZonedDateTime.of(d, start.toLocalTime(), start.zone).isBefore(now)
        if (!gone(start.toLocalDate())) return null
        return repeat.occurrences(start.toLocalDate()).firstOrNull { !gone(it) }
    }

    /** fix-calendar-143-rc2-c: the card's and the reply's line for [nextAfter]: the first date and the next; null as it is. */
    fun nextNote(start: ZonedDateTime, allDay: Boolean, repeat: Repeat, now: ZonedDateTime): Phrase? =
        nextAfter(start, allDay, repeat, now)?.let {
            ToolStrings.repeatNext("first" to EventText.dayText(start.toLocalDate(), now.year), "next" to EventText.dayText(it, now.year))
        }

    /**
     * fix-calendar-repeat-c: an add_event's first span and its repeat (null: once), as ToolExecutor.prepareEvent writes it:
     * a repeat in the words as [plan] reads it, else [Events.times]. [Read.Unreadable]: [status] gives the add's status.
     */
    fun eventTimes(said: Action.AddEvent, now: ZonedDateTime, defaultMinutes: Int, lang: Lang): Read<EventTimes> {
        // polish-rem-1-d (question 163.13): in a French reminder (an alert) « 5 h » is as said, 05:00, with a day or a repeat too,
        // unless a part of the day says otherwise; an appointment's is read as spoken (17:00). The words kept are as said.
        // polish-rem-4 (R-4.2): an end said last stays apart, so « à 9 h, 10 fois » isn't read as 9:10.
        val a = if (said.alert && lang == Lang.FR) said.copy(whenText = endLast(said.whenText)?.let { (h, e) -> asSaid(h, now) + ", " + e } ?: asSaid(said.whenText, now)) else said
        return when (val r = plan(a.whenText, a.minutes, now, defaultMinutes, lang)) {
            // polish-rem-4 (R-4.3): a reminder for a part of the day alone ("tonight", « ce soir ») asks what time, never a guessed one.
            null -> if (a.alert && WhenParser.reads(a.whenText, now, lang)?.let { it.period && !it.clock } == true)
                Read.Unreadable(app.heyrobot.core.i18n.SkillStrings.askTime())
            else when (val t = Events.times(a, now, defaultMinutes, lang)) {
                is Read.Unreadable -> t
                is Read.Ok -> Read.Ok(EventTimes(t.value, null))
            }
            is Read.Unreadable -> r
            // fix-calendar-143-rc2 (CAL-1): a daily or weekly series with no time asks for it, as a one-off with no day does; a
            // whole day only when said ("all day"). A monthly or yearly one (rent, a birthday) stays a whole day. [plan] still reads it.
            // polish-rem-4 (R-4.1): a reminder's (an alert) is a whole day's, its alert at the default hour, as a one-off reminder's is.
            is Read.Ok -> if (!a.alert && r.value.span.allDay && r.value.repeat.freq.let { it == Repeat.Freq.DAILY || it == Repeat.Freq.WEEKLY } &&
                !ALL_DAY.containsMatchIn(normalize(a.whenText))) Read.Unreadable(ToolStrings.repeatAskTime())
            else Read.Ok(EventTimes(r.value.span, r.value.repeat, r.value.moved))
        }
    }

    /** polish-rem-1-d: a French clock as said, « 5 h », « 6 h 30 », « 5 heures ». */
    private val FR_CLOCK = Regex("\\b(\\d{1,2})\\s*h(?:eures?)?(?:\\s*(\\d{2}))?\\b", RegexOption.IGNORE_CASE) // l10n: not text (words Robot hears)

    /** [w] with each clock WhenParser would read as spoken written as said (« 5 h » as 05:00), unless a part of the day is said. */
    private fun asSaid(w: String, now: ZonedDateTime): String {
        val found = WhenParser.find(w, now, Lang.FR)
        if (found.any { it.part }) return w
        // polish-rem-1-e (the main session's call, 27 Nov): a clock for a day whose as-said hour has gone ("aujourd'hui à 5 h" at
        // 14:00) is the one still ahead, as spoken (17:00); « demain à 5 h », or today's still ahead, stays as said.
        fun gone(m: Mention) = m.dated && FR_CLOCK.find(m.said)?.let { c ->
            val h = c.groupValues[1].toInt()
            h <= 23 && !m.span.start.toLocalDate().atTime(h, c.groupValues[2].ifEmpty { "0" }.toInt() % 60).atZone(now.zone).isAfter(now)
        } == true
        return found.filter { it.clock && !it.marked && !gone(it) }.fold(w) { acc, m ->
            acc.replace(m.said, FR_CLOCK.replace(m.said) { c -> "%02d:%02d".format(c.groupValues[1].toInt(), c.groupValues[2].ifEmpty { "0" }.toInt()) }) // l10n: not text (words WhenParser reads)
        }
    }
}
