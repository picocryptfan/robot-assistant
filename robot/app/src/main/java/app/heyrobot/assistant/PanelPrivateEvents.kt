// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import app.heyrobot.core.BriefText
import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.CalendarFormat
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.EventKind
import app.heyrobot.core.i18n.BriefStrings
import app.heyrobot.core.i18n.Langs
import java.text.Normalizer

/**
 * Today fix (review-today-first, finding 3): private events are sealed on this phone, so a reply that says their titles
 * ("how's my day", the brief) is kept with "a private event" in place of each title, in the conversation, in History and
 * in its backups, as PanelFileAnswer keeps a private file's answer. What was shown and said at the time is unchanged.
 */
object PanelPrivateEvents {
    private val titles = LinkedHashMap<String, Set<String>>()
    /** fix-126-review 6: titles dropped with a reply that hadn't ended, still hidden should that reply end after all. */
    private val dropped = HashSet<String>()

    /** [events] were read for [replyId]: the private ones' titles, as written and as Robot says them, are kept out of History. */
    fun read(replyId: String, events: List<CalendarEvent>?) {
        val t = titlesOf(events)
        if (t.isNotEmpty()) synchronized(titles) { titles[replyId] = titles[replyId].orEmpty() + t }
    }

    /**
     * polish-rem-5 R-5.3: [events] were read where the reply's id isn't known (read_calendar, in the executor): their
     * private titles stay out of History for the rest of this conversation, as [dropped] keeps them (fail closed).
     */
    fun hold(events: List<CalendarEvent>?) {
        val t = titlesOf(events)
        if (t.isNotEmpty()) synchronized(titles) { dropped += t }
    }

    private fun titlesOf(events: List<CalendarEvent>?): Set<String> = events.orEmpty().filter { it.kind == EventKind.PRIVATE }
        .flatMap { listOf(it.title.trim(), BriefText.clean(it.title, CalendarFormat.TITLE)) }.filter { it.isNotBlank() }.toSet()

    /** [turn] as the conversation and History keep it. */
    fun forHistory(turn: ChatTurn, langs: Langs): ChatTurn {
        val t = synchronized(titles) {
            // fix-today-review-b: the reply ends here, and with it every one read before it (a reply it replaced, whose turn
            // never comes here), so no title waits in memory for a reply that won't end.
            // fix-126-review 6: fail closed, their titles stay hidden in this conversation.
            titles[turn.id]?.also { while (titles.keys.first().let { k -> titles.remove(k)?.let { if (k != turn.id) dropped += it }; k != turn.id }) Unit }
                .orEmpty().plus(dropped).takeIf { it.isNotEmpty() }
        } ?: return turn
        return turn.copy(text = hide(turn.text, t, BriefStrings.privateEvent().render(langs)))
    }

    /** [text] with each of [titles] (the longest first, so a title inside another is never left half) as [placeholder]. */
    fun hide(text: String, titles: Set<String>, placeholder: String): String =
        // fix-today-review 5: whole words only, so a private "Gym" leaves "Gymnastics" as it is.
        // polish-rem-5-b 2: matched as you'd read it, case and accents folded ("physio", "medecin"), in the text as written.
        titles.filter { it.isNotBlank() }.sortedByDescending { it.length }.fold(text) { s, t ->
            val re = Regex("(?<![\\p{L}\\p{N}_])" + Regex.escape(fold(t)) + "(?![\\p{L}\\p{N}_])")
            val out = StringBuilder()
            var at = 0
            for (m in re.findAll(fold(s))) { out.append(s, at, m.range.first).append(placeholder); at = m.range.last + 1 }
            out.append(s, at, s.length).toString()
        }

    private val MARKS = Regex("\\p{M}+")

    /** [s] lower-cased without its accents, one char for each of its chars, so a match's place is the same in [s]. */
    private fun fold(s: String): String = buildString(s.length) {
        for (c in s) append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD).replace(MARKS, "").lowercase().singleOrNull() ?: c.lowercaseChar())
    }

    /** The replies whose titles wait (for tests). */
    internal fun waiting(): Int = synchronized(titles) { titles.size }

    /** A new conversation: nothing waits. */
    fun forget() = synchronized(titles) { titles.clear(); dropped.clear() }
}
