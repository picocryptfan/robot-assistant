// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.calls

import app.heyrobot.core.i18n.CallerStrings
import app.heyrobot.core.i18n.Phrase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Pure. The caller notice's words for what [CallerName.find] gave (design A). */
object CallerShow {
    /** A confirmed People entry's name, else "Robot has seen this number". */
    fun title(f: CallerFound): Phrase = when (f) {
        is CallerFound.Person -> Phrase.Plain(f.name)
        is CallerFound.Seen -> CallerStrings.seen()
    }

    /** Where and when, with the quote, then "+2 more"; a date outside [today]'s year gives its year. */
    fun text(f: CallerFound, zone: ZoneId, today: LocalDate = LocalDate.now(zone)): Phrase = when (f) {
        is CallerFound.Person -> CallerStrings.fromPeople()
        is CallerFound.Seen -> {
            val d = Instant.ofEpochMilli(f.at).atZone(zone).toLocalDate()
            val date: Any = if (d.year == today.year) d else CallerStrings.dayYear("day" to d, "year" to d.year.toString())
            val msg = when (f.place) {
                CallerPlace.TEXT_FROM -> CallerStrings.textFrom
                CallerPlace.CALENDAR -> CallerStrings.calendar
                CallerPlace.FILE -> CallerStrings.file
                CallerPlace.TEXT -> CallerStrings.text
            }
            val line = msg("date" to date, "quote" to f.quote)
            if (f.more > 0) Phrase.join(line, CallerStrings.more(f.more)) else line
        }
    }
}
