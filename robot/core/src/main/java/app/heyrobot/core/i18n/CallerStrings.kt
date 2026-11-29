// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.i18n

// Caller name for 1.5 (docs/plans/caller-name-1.5.md, design A): the notice while a number you don't have rings. It says
// where and when Robot has seen the number, with a short quote, and never guesses a name. Ids start with "caller."; the
// area is "people". Québec French (tu); render() adds its spaces. The switch's words are in values/strings_people.xml.

object CallerStrings : Strings("caller", area = "people") {
    /** The title, unless a confirmed People entry names the caller. */
    val seen = s("seen", "Robot has seen this number", "Robot a déjà vu ce numéro")
    /** Under a confirmed People entry's name. */
    val fromPeople = s("from_people", "From your People in Robot", "Dans tes Personnes de Robot")
    /** {date}: when; {quote}: its start, without the number. Never the sender's name. */
    val textFrom = s("text_from", "This number texted you, {date}: “{quote}”", "Ce numéro t'a texté, {date} : « {quote} »")
    /** {quote}: the event's title (its location when the title is empty). */
    val calendar = s("calendar", "Your calendar, {date}: “{quote}”", "Ton agenda, {date} : « {quote} »")
    /** {quote}: the file's name, else its merchant, else the words before the number. */
    val file = s("file", "Robot Files, filed {date}: “{quote}”", "Fichiers de Robot, classé le {date} : « {quote} »")
    /** Someone else's text that holds the number; {quote}: the words around it. */
    val text = s("text", "A text, {date}: “{quote}”", "Un texto, {date} : « {quote} »")
    /** A date in another year: {day} then {year}. */
    val dayYear = s("day_year", "{day}, {year}", "{day} {year}")
    /** Other places that hold the number. */
    val more = plural("more", "n", Plural(one = "+{n} more", other = "+{n} more"), Plural(one = "+{n} autre", other = "+{n} autres"))
    val channel = s("channel", "Caller name", "Nom de l'appelant")
}
