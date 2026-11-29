// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.InfoStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.ToolStrings
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// Pure. The calendar side of add_event and read_calendar (docs/phase-2.md "Calendar"): which calendar a new event goes
// into, the times an add_event means, the text of the cards, and what read_calendar tells the model. The app process
// reads and writes CalendarContract; GrapheneOS ships no calendar app, so your own (Etar, Fossify Calendar,
// DAVx5's calendars) is whatever the provider holds.

/** A calendar Robot may add events to (CalendarContract.Calendars with at least contributor access). */
data class CalendarInfo(val id: Long, val name: String, val account: String, val owner: String?, val primary: Boolean, val visible: Boolean = true, val access: Int = 0)

object CalendarPick {
    /** Settings value: no calendar chosen, Robot picks ([choose]). */
    const val AUTO = -1L

    /**
     * The calendar new events go into: the one chosen in settings while it is still there, else the first visible
     * writable one, the primary calendar or one its own account owns
     * (OWNER_ACCOUNT) first. Null: none, so the calendar app's
     * editor opens instead (Intent.ACTION_INSERT).
     */
    fun choose(calendars: List<CalendarInfo>, chosen: Long): CalendarInfo? {
        calendars.firstOrNull { it.id == chosen && chosen != AUTO }?.let { return it }
        return calendars.filter { it.visible }
            .sortedBy { if (it.primary) 0 else if (it.owner != null && it.owner == it.account) 1 else 2 }
            .firstOrNull()
    }

    /** fix-calendar-repeat-f: the calendar chosen in Settings ([chosen]) is gone from [calendars], so [choose] fell back. */
    fun gone(calendars: List<CalendarInfo>, chosen: Long): Boolean = chosen != AUTO && calendars.none { it.id == chosen }

    /** fix-143-rc1 (review-143-rc1 L4): the card's note: the start moved and the chosen calendar gone are both said. */
    fun note(moved: app.heyrobot.core.i18n.Phrase?, gone: app.heyrobot.core.i18n.Phrase?): app.heyrobot.core.i18n.Phrase? =
        listOfNotNull(moved, gone).let { if (it.size > 1) app.heyrobot.core.i18n.Phrase.Join(it) else it.firstOrNull() }
}

/** One event (an instance of it) as CalendarContract.Instances has it. All-day events are midnight to midnight UTC. */
/**
 * An event as the day views read it. H3: [id], the provider's event id (0: none, a private event); [calendar], its
 * calendar's name; [kind], whose it is; [key], a private event's id.
 */
data class CalendarEvent(val begin: Long, val end: Long, val allDay: Boolean, val title: String, val location: String?,
    val id: Long = 0, val calendar: String? = null, val kind: EventKind = EventKind.PHONE, val key: String? = null,
    /** Marked private or confidential in its calendar app (the provider's access level): Caller name never shows it. */
    val private: Boolean = false,
    /** polish-rem-6 (R-6.3): when its first alert rings (epoch ms), from its Reminders rows; null: none, or not read. */
    val alert: Long? = null)

/** H3: an event of the phone's calendar provider, or a private one only Robot knows (core calendar PrivateEvents). */
enum class EventKind { PHONE, PRIVATE }

object Events {
    /** add_event for a time already gone ("today at 8" said at 9, "Friday this week" on a Saturday). */
    val PASSED: String get() = InfoStrings.timePassed().en()

    /**
     * The start and end add_event means: the end that was said, else the tool's duration_minutes, else
     * [defaultMinutes] (Settings); a whole day ends at the next midnight. A start already past (a day before today for
     * a whole day) is refused rather than added silently. 1.1: the words are read in [lang] first, then the other
     * language (WhenParser.parse with a language).
     */
    fun times(a: Action.AddEvent, now: ZonedDateTime, defaultMinutes: Int, lang: Lang = Lang.EN): Read<WhenSpan> =
        when (val r = WhenParser.parse(a.whenText, now, lang)) {
            is Read.Unreadable -> r
            is Read.Ok -> {
                val s = r.value
                val passed = if (s.allDay) s.start.toLocalDate().isBefore(now.toLocalDate()) else s.start.isBefore(now.truncatedTo(ChronoUnit.MINUTES))
                if (passed) Read.Unreadable(InfoStrings.timePassed())
                else {
                    val end = s.end ?: if (s.allDay) s.start.toLocalDate().plusDays(1).atStartOfDay(s.start.zone)
                    else s.start.plusMinutes((a.minutes ?: defaultMinutes).toLong())
                    Read.Ok(s.copy(end = end))
                }
            }
        }
}

/** fix-calendar-143-rc2 (review-143-rc1 item 6): the day a one-off whose time has gone is offered on instead. */
object EventOffer {
    /** How far back a day may be and still be offered again ("lunch yesterday at 9"); beyond, Robot's own line. */
    private const val MAX_BACK_DAYS = 7L
    private val WEEKDAY = Regex("\\b(?:mon|tues|wednes|thurs|fri|satur|sun)day\\b|\\b(?:lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)\\b") // l10n: not text (a pattern)

    /**
     * The span [Events.times] refused as passed, moved to the next such day: today's time gone, tomorrow at it; yesterday,
     * today (a whole day, or its time still to come) else tomorrow; a weekday named ("Friday this week" on a Saturday), the
     * same weekday next. Null: not one Robot moves (no date read, or further back); the add then ends on "That time has passed."
     */
    fun next(a: Action.AddEvent, now: ZonedDateTime, defaultMinutes: Int, lang: Lang = Lang.EN): WhenSpan? {
        val s = (WhenParser.parse(a.whenText, now, lang) as? Read.Ok)?.value ?: return null
        val today = now.toLocalDate()
        val first = s.start.toLocalDate()
        val back = ChronoUnit.DAYS.between(first, today)
        if (back !in 0..MAX_BACK_DAYS) return null
        val weekday = WEEKDAY.containsMatchIn(RepeatWords.normalize(a.whenText))
        if (back >= 2 && !weekday) return null
        val step = if (weekday) 7L else 1L
        val cut = now.truncatedTo(ChronoUnit.MINUTES)
        fun gone(d: LocalDate) = if (s.allDay) d.isBefore(today) else ZonedDateTime.of(d, s.start.toLocalTime(), now.zone).isBefore(cut)
        var d = first
        while (gone(d)) d = d.plusDays(step)
        val shift = ChronoUnit.DAYS.between(first, d)
        if (shift == 0L) return null
        val start = s.start.plusDays(shift)
        val end = s.end?.plusDays(shift) ?: if (s.allDay) d.plusDays(1).atStartOfDay(s.start.zone) else start.plusMinutes((a.minutes ?: defaultMinutes).toLong())
        return WhenSpan(start, end, s.allDay)
    }
}

object EventText {
    private val WEEKDAYS = listOf(InfoStrings.mon, InfoStrings.tue, InfoStrings.wed, InfoStrings.thu, InfoStrings.fri, InfoStrings.sat, InfoStrings.sun)
    private val MONTHS = listOf(InfoStrings.jan, InfoStrings.feb, InfoStrings.mar, InfoStrings.apr, InfoStrings.may, InfoStrings.jun, InfoStrings.jul,
        InfoStrings.aug, InfoStrings.sep, InfoStrings.oct, InfoStrings.nov, InfoStrings.dec)
    private val HOURS = listOf(InfoStrings.hour0, InfoStrings.hour1, InfoStrings.hour2, InfoStrings.hour3, InfoStrings.hour4, InfoStrings.hour5,
        InfoStrings.hour6, InfoStrings.hour7, InfoStrings.hour8, InfoStrings.hour9)

    fun day(d: LocalDate, currentYear: Int): String = dayText(d, currentYear).en()

    private val ADDRESS = Regex("^[^\\s@]+@[^\\s@]+$") // l10n: not text (a pattern)

    /**
     * polish-rem-2 R-2.4: a calendar as the card and Robot's line name it: its own name, but "your calendar" (« ton agenda »)
     * for one named by an email address (a Google account's own calendar), which is never read out.
     */
    fun calendarName(name: String?): Any = if (name != null && ADDRESS.matches(name.trim())) ToolStrings.yourCalendar() else name.orEmpty()

    /** "Tue Oct 14", "Tue Oct 14 2027" (another year) / « mardi 14 octobre », « vendredi 1er octobre 2027 ». */
    fun dayText(d: LocalDate, currentYear: Int): Phrase {
        val weekday = WEEKDAYS[d.dayOfWeek.value - DayOfWeek.MONDAY.value]()
        val month = monthText(d.monthValue)
        val day = dayOfMonth(d)
        return if (d.year != currentYear) InfoStrings.dayShortYear("weekday" to weekday, "month" to month, "day" to day, "year" to d.year.toString())
        else InfoStrings.dayShort("weekday" to weekday, "month" to month, "day" to day)
    }

    /** A month's name: "Oct", « octobre ». */
    fun monthText(month: Int): Phrase = MONTHS[month - 1]()

    /** The day of the month: "1", « 1er ». */
    fun dayOfMonth(d: LocalDate): Phrase = if (d.dayOfMonth == 1) InfoStrings.firstOfMonth() else Phrase.plain(d.dayOfMonth.toString())

    /** A time of day: "07:30", "15:00" (a 24-hour clock, as 1.0 wrote it) / « 7 h 30 », « 15 h ». */
    fun clock(hour: Int, minute: Int): Phrase {
        val h: Any = if (hour in 0..9) HOURS[hour]() else hour.toString()
        return if (minute == 0) InfoStrings.clockHour("h" to h) else InfoStrings.clock("h" to h, "m" to minute.toString().padStart(2, '0'))
    }

    private fun clock(t: ZonedDateTime): Phrase = clock(t.hour, t.minute)

    /** "Tue Oct 14, 15:00–16:00", "Tue Oct 14 (all day)", "Tue Oct 14, 23:00 – Wed Oct 15, 01:00". */
    fun span(start: ZonedDateTime, end: ZonedDateTime, allDay: Boolean, currentYear: Int): String = spanText(start, end, allDay, currentYear).en()

    /** feat-calendar-series-delete: a series' repeat line, "Every Friday, from Fri Nov 20"; null when [rrule] isn't one Robot words ([Repeat.parse]). */
    fun seriesLine(rrule: String?, first: LocalDate, currentYear: Int): Phrase? =
        Repeat.parse(rrule)?.let { ToolStrings.repeatFrom("repeat" to it.text(), "first" to dayText(first, currentYear)) }

    /** 1.4.2: [plan]'s when: its [spanText], or how it repeats and its first occurrence ("Every 2 weeks on Friday, from Fri Nov 13 (all day)"). */
    fun whenText(plan: EventPlan): Phrase {
        val span = spanText(plan.start, plan.end, plan.allDay, plan.currentYear)
        return plan.repeat?.let { ToolStrings.repeatFrom("repeat" to it.text(), "first" to span) } ?: span
    }

    /** [span] in words without a language yet. */
    fun spanText(start: ZonedDateTime, end: ZonedDateTime, allDay: Boolean, currentYear: Int): Phrase {
        val first = dayText(start.toLocalDate(), currentYear)
        if (allDay) {
            val last = end.toLocalDate().minusDays(1).let { if (it.isBefore(start.toLocalDate())) start.toLocalDate() else it }
            return if (last == start.toLocalDate()) InfoStrings.dayAllDayParen("day" to first)
            else InfoStrings.daysAllDayParen("from" to first, "to" to dayText(last, currentYear))
        }
        return if (start.toLocalDate() == end.toLocalDate()) InfoStrings.dayTimes("day" to first, "from" to clock(start), "to" to clock(end))
        else InfoStrings.daysTimes("day" to first, "from" to clock(start), "day2" to dayText(end.toLocalDate(), currentYear), "to" to clock(end))
    }

    /**
     * 1.1: Robot's own line after it added [title] as [plan] says, the card's words: the calendar, the title, when, and the
     * alert when one was asked for ([alert]: it went in; otherwise the line says to add it in the calendar app).
     * polish-rem-alerts: [shown] false when no app shows calendar alerts and Robot's notifications are off: the line says so.
     */
    fun added(title: String, plan: EventPlan, alert: Boolean, now: java.time.ZonedDateTime? = null, shown: Boolean = true): Phrase {
        // fix-calendar-repeat-c: a series' line too says when its alert couldn't be set.
        if (plan.repeat != null) {
            val alertAt = plan.alertAt
            val calendar = calendarName(plan.calendarName)
            val said = whenText(plan)
            // polish-rem-4 (R-4.1): a series whose alert went in names it, so you know it will ring.
            val line = when {
                (alertAt != null && !alert) || plan.alertPassed -> ToolStrings.eventAddedRepeatNoAlert("calendar" to calendar, "title" to title, "when" to said)
                alertAt != null -> ToolStrings.eventAddedRepeatAlert("calendar" to calendar, "title" to title, "when" to said, "alert" to clock(alertAt.hour, alertAt.minute))
                else -> ToolStrings.eventAddedRepeat("calendar" to calendar, "title" to title, "when" to said)
            }
            // fix-calendar-143-rc2-c: a first date already passed: the reply names the next one too.
            val next = now?.let { RepeatWords.nextNote(plan.start, plan.allDay, plan.repeat, it) }
            // polish-rem-2 R-2.1: the first dates' alerts had passed: the line names the date it first rings.
            val rings = plan.alertAt?.toLocalDate()?.takeIf { alert && it != plan.start.toLocalDate() &&
                it != now?.let { n -> RepeatWords.nextAfter(plan.start, plan.allDay, plan.repeat, n) } }
            val first = rings?.let { ToolStrings.repeatFirstAlert("day" to dayText(it, now?.year ?: plan.currentYear)) }
            val unseen = ToolStrings.alertUnseen().takeIf { alert && !shown && plan.alertAt != null && !plan.alertPassed }
            val parts = listOfNotNull(line, next, first, unseen)
            return if (parts.size == 1) line else Phrase.Join(parts)
        }
        val span = spanText(plan.start, plan.end, plan.allDay, plan.currentYear)
        val calendar = calendarName(plan.calendarName)
        val at = plan.alertAt
        return when {
            plan.alertPassed -> ToolStrings.eventAddedAlertPassed("calendar" to calendar, "title" to title, "when" to span)
            at == null -> ToolStrings.eventAdded("calendar" to calendar, "title" to title, "when" to span)
            alert && !shown -> Phrase.Join(listOf(ToolStrings.eventAdded("calendar" to calendar, "title" to title, "when" to span), ToolStrings.alertUnseen()))
            alert -> ToolStrings.eventAddedAlert("calendar" to calendar, "title" to title, "when" to span, "alert" to clock(at.hour, at.minute))
            else -> ToolStrings.eventAddedNoAlert("calendar" to calendar, "title" to title, "when" to span)
        }
    }

    /** "Sun Oct 11", or "Mon Oct 12 – Sun Oct 18" for a week. */
    fun range(r: DayRange): String = rangeText(r).en()

    /** [range] in words without a language yet. */
    fun rangeText(r: DayRange): Phrase {
        val y = r.from.year
        return if (r.days <= 1) dayText(r.from.toLocalDate(), y)
        else InfoStrings.dayRange("from" to dayText(r.from.toLocalDate(), y), "to" to dayText(r.to.toLocalDate().minusDays(1), y))
    }
}

object CalendarFormat {
    const val MAX_EVENTS = 10
    const val TITLE = 60
    const val LOCATION = 40

    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    /**
     * The events of [range] day by day (polish-rem-5 R-5.2), each day's all-day ones first, then by start, as the Calendar
     * tab lists them; an all-day event's dates are read in UTC. An event that began before the range (a trip, a show past
     * midnight) groups under its first day ([dayKey]). One-day ranges keep all-day first, then by start.
     */
    fun inRange(events: List<CalendarEvent>, range: DayRange): List<CalendarEvent> = events.filter { e ->
        if (e.allDay) {
            val first = utcDate(e.begin)
            val last = utcDate(e.end).minusDays(1).let { if (it.isBefore(first)) first else it }
            !last.isBefore(range.from.toLocalDate()) && first.isBefore(range.to.toLocalDate())
        } else {
            e.begin < range.to.toInstant().toEpochMilli() && e.end > range.from.toInstant().toEpochMilli() ||
                e.begin == e.end && e.begin >= range.from.toInstant().toEpochMilli() && e.begin < range.to.toInstant().toEpochMilli()
        }
    }.sortedWith(compareBy<CalendarEvent> { dayKey(it, range) }.thenBy { if (it.allDay) 0 else 1 }.thenBy { it.begin })

    /** The day [e] reads under in [range]: its first day (UTC for all-day, the range's zone for timed), never before the range's first. */
    private fun dayKey(e: CalendarEvent, range: DayRange): LocalDate {
        val day = if (e.allDay) utcDate(e.begin) else Instant.ofEpochMilli(e.begin).atZone(range.from.zone).toLocalDate()
        val from = range.from.toLocalDate()
        return if (day.isBefore(from)) from else day
    }

    /** When an event is, for one day ("15:00–16:00", "all day") or with its day in a longer range ("Tue Oct 14 15:00–16:00"). */
    fun whenText(e: CalendarEvent, range: DayRange): String = whenPhrase(e, range).en()

    /** [whenText] in words without a language yet. */
    fun whenPhrase(e: CalendarEvent, range: DayRange): Phrase {
        val zone = range.from.zone
        val y = range.from.year
        val oneDay = range.days <= 1
        if (e.allDay) {
            val first = utcDate(e.begin)
            val last = utcDate(e.end).minusDays(1).let { if (it.isBefore(first)) first else it }
            return when {
                first == last && oneDay -> InfoStrings.allDay()
                first == last -> InfoStrings.dayAllDay("day" to EventText.dayText(first, y))
                else -> InfoStrings.daysAllDay("from" to EventText.dayText(first, y), "to" to EventText.dayText(last, y))
            }
        }
        val s = Instant.ofEpochMilli(e.begin).atZone(zone)
        val t = Instant.ofEpochMilli(e.end).atZone(zone)
        if (s.toLocalDate() == t.toLocalDate() || !t.isAfter(s)) {
            val times = if (!t.isAfter(s)) EventText.clock(s.hour, s.minute)
            else InfoStrings.times("from" to EventText.clock(s.hour, s.minute), "to" to EventText.clock(t.hour, t.minute))
            return if (oneDay && s.toLocalDate() == range.from.toLocalDate()) times else Phrase.join(EventText.dayText(s.toLocalDate(), y), times)
        }
        return Phrase.Join(listOf(EventText.dayText(s.toLocalDate(), y), EventText.clock(s.hour, s.minute), Phrase.plain("–"),
            EventText.dayText(t.toLocalDate(), y), EventText.clock(t.hour, t.minute)))
    }

    /** read_calendar's answer for the model: up to [MAX_EVENTS] events with when, title (60 characters) and location (40). */
    fun results(events: List<CalendarEvent>, range: DayRange): List<Map<String, Any?>> = inRange(events, range).take(MAX_EVENTS).map { e ->
        buildMap {
            put("when", whenText(e, range))
            put("title", title(e).en())
            e.location?.replace(Spaces.RUN, " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { put("location", NoteSearch.cut(it, LOCATION)) }
        }
    }

    /** An event's title as shown (60 characters), or "(no title)". */
    private fun title(e: CalendarEvent): Phrase = e.title.takeIf { it.isNotBlank() }?.let { Phrase.plain(NoteSearch.cut(it.replace(Spaces.RUN, " "), TITLE)) }
        ?: InfoStrings.noTitle()

    /** The card's lines (and what text-call mode reads out): one event per line. */
    fun lines(results: List<Map<String, Any?>>): String =
        results.joinToString("\n") { r -> "${r["when"]} · ${r["title"]}" + (r["location"]?.let { " ($it)" } ?: "") }

    /**
     * [lines] of [events] (as [results] picks them) in words without a language yet: the card's body, in the reply language;
     * [spoken], as text-call mode reads them out (sentences, without the dots between when and what).
     */
    fun linesText(events: List<CalendarEvent>, range: DayRange, spoken: Boolean = false): Phrase = Phrase.Join(inRange(events, range).take(MAX_EVENTS).map { e ->
        val place = e.location?.replace(Spaces.RUN, " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { NoteSearch.cut(it, LOCATION) }
        val title = if (spoken) Phrase.plain(title(e).en().replace(" · ", " ")).takeIf { e.title.isNotBlank() } ?: title(e) else title(e)
        when {
            place == null && spoken -> Phrase.join(whenPhrase(e, range), title)
            place == null -> InfoStrings.eventLine("when" to whenPhrase(e, range), "title" to title)
            spoken -> InfoStrings.eventSpokenPlace("when" to whenPhrase(e, range), "title" to title, "place" to place.replace(" · ", " "))
            else -> InfoStrings.eventLinePlace("when" to whenPhrase(e, range), "title" to title, "place" to place)
        }
    }, if (spoken) ". " else "\n")

    /** "3 events on Sun Oct 11.", "Showing 10 of 14 events from Mon Oct 12 – Sun Oct 18.", "Nothing on Sun Oct 11." */
    fun detail(total: Int, range: DayRange): String = detailText(total, range).en()

    /** [detail] in words without a language yet. */
    fun detailText(total: Int, range: DayRange): Phrase {
        val y = range.from.year
        if (range.days <= 1) {
            val r = EventText.dayText(range.from.toLocalDate(), y)
            return when {
                total == 0 -> InfoStrings.nothingOn("when" to r)
                total > MAX_EVENTS -> InfoStrings.showingOn("shown" to MAX_EVENTS.toString(), "total" to total.toString(), "when" to r)
                else -> InfoStrings.eventsOn(total, "when" to r)
            }
        }
        // A week: "from Mon Oct 12 – Sun Oct 18", « du lundi 12 octobre au dimanche 18 octobre ».
        val from = EventText.dayText(range.from.toLocalDate(), y)
        val to = EventText.dayText(range.to.toLocalDate().minusDays(1), y)
        return when {
            total == 0 -> InfoStrings.nothingFrom("from" to from, "to" to to)
            total > MAX_EVENTS -> InfoStrings.showingFrom("shown" to MAX_EVENTS.toString(), "total" to total.toString(), "from" to from, "to" to to)
            else -> InfoStrings.eventsFrom(total, "from" to from, "to" to to)
        }
    }

    private fun utcDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
}

/**
 * 1.1, dated reminders (docs/pm/handoff-dated-reminders.md point 4): the alert of a reminder's event. Events another app
 * inserts get none of the calendar app's defaults, so Robot writes the alert itself, as one CalendarContract.Reminders
 * row. An all-day reminder rings at [ALL_DAY_AT] on its day; one at a time rings at that time.
 */
object EventAlert {
    /** When an all-day reminder's alert rings on its day. */
    val ALL_DAY_AT: LocalTime = LocalTime.of(9, 0)

    /** CalendarContract.Reminders.METHOD_ALERT. */
    const val METHOD_ALERT = 1

    /** A Reminders row: [minutes] before the event's start (negative: after it), and its [method]. */
    data class Row(val minutes: Int, val method: Int = METHOD_ALERT)

    /** When the alert of a reminder on [span] rings: 9:00 on an all-day one's day, else its start; null when that has passed at [now]. */
    fun at(span: WhenSpan, now: ZonedDateTime): ZonedDateTime? {
        val at = if (span.allDay) span.start.toLocalDate().atTime(ALL_DAY_AT).atZone(span.start.zone) else span.start
        return at.takeIf { it.isAfter(now) }
    }

    /**
     * polish-rem-6 (R-6.1): an event Robot adds as a reminder (its alert asked for, even one whose moment has gone) is free,
     * so it never shows you busy or blocks a meeting; an event you asked for stays busy.
     */
    fun free(plan: EventPlan): Boolean = plan.reminder && (plan.alertAt != null || plan.alertPassed) // check-polish-rem-6 finding 3: an alert alone stays busy

    /**
     * polish-rem-6 (R-6.2): [rows] as they ring at the same moment once the event turns all day ([toAllDay]) or timed. To all
     * day: 9:00 on the day as many whole days before as the alert was (a same-day one at 9:00 that day). To timed: an alert
     * on a day before rings at the start's time that many days before, one on the day at the start. Duplicates go.
     */
    fun switched(rows: List<Row>, toAllDay: Boolean): List<Row> {
        val day = 24 * 60
        val nine = ALL_DAY_AT.hour * 60 + ALL_DAY_AT.minute
        return rows.map { r ->
            val m = r.minutes
            r.copy(minutes = if (toAllDay) maxOf(m, 0) / day * day - nine else if (m > 0) (m + day - 1) / day * day else 0)
        }.distinct()
    }

    /**
     * [plan]'s Reminders row, or null without an alert. A timed event's is minutes before its start (0: at the start). An
     * all-day event's start is its day's midnight, which the provider reads in the phone's own zone for its alarms, so
     * 9:00 that day is 540 minutes after it: -540. A series' is worked out on the date its first alert rings (polish-rem-2).
     */
    fun row(plan: EventPlan): Row? {
        val at = plan.alertAt ?: return null
        return if (plan.allDay) Row(-(at.hour * 60 + at.minute))
        else Row(Duration.between(at, if (plan.repeat != null) plan.start.with(at.toLocalDate()) else plan.start).toMinutes().toInt())
    }

    /** polish-rem-2 R-2.1: the latest an all-day reminder whose 9:00 has gone is offered an alert today; later, none. */
    private val LAST_OFFER: LocalTime = LocalTime.of(21, 0)

    /** A reminder's alert as its card is made: when it rings (null: none), and the card's word on it (null: nothing to say). */
    data class Planned(val at: ZonedDateTime?, val note: Phrase?)

    /**
     * polish-rem-2 R-2.1: the alert of a reminder on [span] (the first date of [repeat]) as its card is made at [now]. A
     * series rings from the first date whose alert is still to come (its row serves every date). A one-off all-day reminder
     * for today whose 9:00 has gone is offered the next whole hour, up to [LAST_OFFER], and the card says so; later none,
     * and the card says that too. A passed time is never promised, and never dropped without a word.
     */
    fun plan(span: WhenSpan, repeat: Repeat?, now: ZonedDateTime): Planned {
        if (repeat != null) return Planned(repeat.occurrences(span.start.toLocalDate()).map { on(span, it) }.firstOrNull { it.isAfter(now) }, null)
        at(span, now)?.let { return Planned(it, null) }
        if (!span.allDay) return Planned(null, null)
        val passed = EventText.clock(ALL_DAY_AT.hour, ALL_DAY_AT.minute)
        val offer = now.truncatedTo(ChronoUnit.HOURS).plusHours(1)
        return if (offer.toLocalDate() == span.start.toLocalDate() && !offer.toLocalTime().isAfter(LAST_OFFER))
            Planned(offer, ToolStrings.alertPassedOffer("passed" to passed, "alert" to EventText.clock(offer.hour, offer.minute)))
        else Planned(null, ToolStrings.alertPassedNone("passed" to passed))
    }

    /** When the alert of [span]'s occurrence on [day] rings. */
    private fun on(span: WhenSpan, day: LocalDate): ZonedDateTime =
        if (span.allDay) day.atTime(ALL_DAY_AT).atZone(span.start.zone) else span.start.with(day)

    /**
     * polish-rem-2 R-2.2: [plan] as Add tapped at [now] writes it. A one-off whose alert passed while its card waited loses
     * it, and Robot's line says so ([EventPlan.alertPassed]); a series keeps its row, which serves every later date.
     */
    fun confirmed(plan: EventPlan, now: ZonedDateTime): EventPlan {
        val at = plan.alertAt ?: return plan
        return if (plan.repeat == null && !at.isAfter(now)) plan.copy(alertAt = null, alertPassed = true) else plan
    }
}
