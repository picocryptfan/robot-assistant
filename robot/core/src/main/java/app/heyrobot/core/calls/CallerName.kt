// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.calls

import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.Person
import app.heyrobot.core.files.FileEntry
import app.heyrobot.core.files.FilesSettings
import app.heyrobot.core.files.TravelMode
import app.heyrobot.core.messages.MessageThread
import kotlin.math.abs

// Pure. Caller name for 1.5, design A (docs/plans/caller-name-1.5.md): a call from a number that isn't in your contacts
// shows where and when Robot has seen the number (a text from it, your calendar, Robot Files, another text) with a short
// quote. No name is ever picked out of free text; only a confirmed People entry holding the number shows as a name.
// Nothing here is logged: no number, quote or match.

/**
 * The call's STIR/SHAKEN result (`Call.Details.getCallerNumberVerificationStatus`). [FAILED] shows nothing (a spoofed
 * number would borrow your dentist's history); [NOT_VERIFIED] shows, since many carriers pass on no result at all.
 */
enum class CallerVerification { PASSED, NOT_VERIFIED, FAILED }

/** What may be searched (the lock rule). */
enum class CallerSource { TEXTS, CALENDAR, FILES }

/** Where the number was seen, in the order the notice picks from (design A's place order). */
enum class CallerPlace { TEXT_FROM, CALENDAR, FILE, TEXT }

/**
 * One thing that may hold the number. [text]: what is searched (a text's words; an event's title and location; a file's
 * field values and its text). [at]: a text's time, an event's start, a file's filing (ms). [from]: a text's sender's
 * key (its number), never the name its app gave; [fromMe]: a text you sent, never shown. [title]: an event's title or a
 * file's name; [location]: an event's; [merchant]: a file's merchant field.
 */
data class CallerClue(
    val source: CallerSource,
    val text: String,
    val at: Long = 0L,
    val title: String? = null,
    val location: String? = null,
    val merchant: String? = null,
    val from: String? = null,
    val fromMe: Boolean = false,
) {
    override fun toString(): String = "CallerClue($source)" // l10n: not text (never a number or a quote in a log)
}

/** What the lock allows: the sources searched, whether People may name the caller, and never the lock screen. */
data class CallerScope(val sources: Set<CallerSource>, val onLockScreen: Boolean, val people: Boolean = true)

/** What the notice shows. */
sealed interface CallerFound {
    /** A confirmed People entry holding the number on 10 digits: its name. */
    data class Person(val name: String) : CallerFound {
        override fun toString(): String = "CallerFound.Person" // l10n: not text (toString for logs: never a name or a quote)
    }

    /** The best [place], its [at], a [quote] without the number, and [more] other places that hold it. */
    data class Seen(val place: CallerPlace, val at: Long, val quote: String, val more: Int) : CallerFound {
        override fun toString(): String = "CallerFound.Seen($place, more=$more)" // l10n: not text (toString for logs: never a name or a quote)
    }
}

object CallerName {
    /** Robot's own limit for the whole search; Android's Telecom waits about 5 s for a screening app's answer. */
    const val BUDGET_MS = 1_500L
    const val QUOTE_MAX = 70
    const val WORDS_BEFORE = 8
    const val WORDS_AFTER = 4
    private const val LOOSE = 7
    /** Between a number's digits: spaces, dots, hyphens, dashes and brackets, at most two in a row. */
    private const val SEPS = " \u00a0\u202f.-\u2010\u2011\u2013()" // l10n: not text (characters matched, never shown)
    private val STOPS = charArrayOf('?', '!', '\n', '\r') // l10n: not text (characters matched, never shown)
    /** Digits before a gap between a number's groups: 902 | 555 | 0148, after any leading 1. */
    private val GROUP_ENDS = setOf(0, 3, 6)
    private val SPACES = Regex("""\s+""")
    /** Left at a quote's ends once the number is out: "Kevin here, 902…" gives "Kevin here". */
    private const val EDGE = ",;:/-\u2013\u2014" // l10n: not text (characters trimmed, never shown)
    private val EMPTY_BRACKETS = Regex("""\(\s*\)""")
    /** A label just before a run that makes it an account, order, invoice, reference, policy, member or card number. */
    private val LABELS = setOf("account", "acct", "order", "invoice", "inv", "reference", "ref", "policy", "member", "card",
        "compte", "commande", "facture", "référence", "réf", "police", "membre", "carte") // l10n: not text (words matched, never shown)
    /** Allowed between such a label and its run: "Account no. 5065550112", "numéro de compte : 4185550111". */
    private val LABEL_FILL = setOf("no", "n°", "nº", "no°", "num", "number", "numéro", "nr", "de", "du", "is", "est", "#") // l10n: not text (words matched, never shown)
    private const val LABEL_LOOK = 4

    /** [number] on 10 digits (a leading 1 dropped from 11), else null: hidden, short, or outside the 10-digit plan. */
    fun ten(number: String?): String? {
        val d = number?.filter(Char::isDigit) ?: return null
        return when {
            d.length == 10 -> d
            d.length == 11 && d[0] == '1' -> d.substring(1)
            else -> null
        }
    }

    /** Loose: the last 7 digits agree. Only to stay silent when unsure (a confirmed People entry without its area code). */
    fun same(a: String?, b: String?): Boolean {
        val x = a?.filter(Char::isDigit) ?: return false
        val y = b?.filter(Char::isDigit) ?: return false
        return x.length >= LOOSE && y.length >= LOOSE && x.takeLast(LOOSE) == y.takeLast(LOOSE)
    }

    private fun touching(c: Char): Boolean = c.isLetterOrDigit() || c == '#' || c == '_'

    /**
     * Phone-shaped runs in [text] with whether each stands free: digits with at most two separators between them, a "+"
     * or "(" allowed first. A run touching a letter, a digit or "#" isn't free, so an account or order number never
     * matches, nor any part of it.
     */
    fun runs(text: String): List<Pair<IntRange, Boolean>> {
        val out = mutableListOf<Pair<IntRange, Boolean>>()
        var i = 0
        while (i < text.length) {
            if (!text[i].isDigit()) { i++; continue }
            var start = i
            if (start > 0 && text[start - 1] == '(') start--
            if (start > 0 && text[start - 1] == '+') start--
            var end = i
            var j = i + 1
            // fix-caller-name-seen-c: a run ends at a separator after its 10th digit (11th after a leading 1), so "0148. 3" never
            // joins; three separators are allowed only between a number's groups ("902 - 555 - 0148"), never after a lone digit.
            val lead = if (text[i] == '1') 1 else 0
            var digits = 1
            while (j < text.length) {
                if (text[j].isDigit()) { end = j; digits++; j++; continue }
                if (digits >= 10 + lead) {
                    // fix-caller-name-seen-d: past it, a lone "-" or "." then a digit continues a longer run ("902-555-0148-22"
                    // never matches); a space, or ". ", ends it.
                    if ((text[j] == '-' || text[j] == '.') && j + 1 < text.length && text[j + 1].isDigit()) { j++; continue }
                    break
                }
                val gap = if (digits - lead in GROUP_ENDS) 3 else 2
                var k = j
                while (k < text.length && k - j < gap && text[k] in SEPS) k++
                if (k > j && k < text.length && text[k].isDigit()) j = k else break
            }
            val free = (start == 0 || !touching(text[start - 1])) && (end + 1 >= text.length || !touching(text[end + 1]))
            out += (start..end) to free
            i = end + 1
        }
        return out
    }

    /** Whether the run starting at [start] follows an account, order, invoice, reference, policy, member or card label. */
    fun labelled(text: String, start: Int): Boolean {
        // fix-caller-name-seen-c: a label before a "?", "!" or line break belongs to the sentence or line before, not this number.
        val from = if (start == 0) 0 else text.lastIndexOfAny(STOPS, start - 1) + 1
        val before = text.substring(from, start).split(SPACES).map { w -> w.lowercase().trim { !it.isLetterOrDigit() && it != '°' && it != 'º' && it != '#' } }
            .filter { it.isNotEmpty() }.takeLast(LABEL_LOOK).asReversed()
        for (w in before) {
            if (w.trimEnd('#') in LABELS) return true
            if (w !in LABEL_FILL) return false
        }
        return false
    }

    /**
     * Where [text] holds the number [ten] on 10 digits, with digit boundaries (never inside a longer run) and no account,
     * order or other number's label just before it ([labelled]).
     */
    fun matches(text: String, ten: String): List<IntRange> =
        runs(text).filter { (r, free) -> free && ten(text.substring(r)) == ten && !labelled(text, r.first) }.map { it.first }

    /** Every run in [text] ending in [ten]'s last 7 digits, in any form: left out of a quote. */
    private fun own(text: String, ten: String): List<IntRange> = runs(text).map { it.first }.filter { r ->
        val d = text.substring(r).filter(Char::isDigit)
        d.length >= LOOSE && d.takeLast(LOOSE) == ten.takeLast(LOOSE)
    }

    private fun without(text: String, ten: String): String {
        val sb = StringBuilder()
        var last = 0
        for (r in own(text, ten)) {
            sb.append(text, last, r.first).append(' ')
            last = r.last + 1
        }
        sb.append(text, last, text.length)
        return sb.toString().replace(EMPTY_BRACKETS, " ").replace(SPACES, " ").replace(" ,", ",").trim { it.isWhitespace() || it in EDGE }
    }

    /** [s] on one line, cut at a word to [QUOTE_MAX] characters, "…" included, when longer. */
    fun cut(s: String): String {
        val t = s.replace(SPACES, " ").trim()
        if (t.length <= QUOTE_MAX) return t
        val head = t.substring(0, QUOTE_MAX - 1)
        val space = head.lastIndexOf(' ')
        val kept = (if (space > 0) head.substring(0, space) else head).trimEnd(' ', ',', ';', ':', '-', '–', '(')
        return "$kept…"
    }

    private fun words(s: String): List<String> = s.split(SPACES).filter { w -> w.any(Char::isLetterOrDigit) }

    /** Up to [before] words before the number and [after] after it, the number left out; "" when there are none. */
    private fun around(text: String, ten: String, before: Int, after: Int): String {
        val m = matches(text, ten).firstOrNull() ?: return ""
        val pre = words(without(text.substring(0, m.first), ten))
        val post = words(without(text.substring(m.last + 1), ten))
        val b = pre.takeLast(before)
        val a = post.take(after)
        if (b.isEmpty() && a.isEmpty()) return ""
        val s = buildString {
            if (pre.size > b.size) append('…')
            append(b.joinToString(" "))
            if (a.isNotEmpty()) append(if (b.isEmpty()) "… " else " … ").append(a.joinToString(" "))
            if (post.size > a.size && a.isNotEmpty()) append('…')
        }
        return cut(s)
    }

    private fun first(ten: String, vararg s: String?): String? =
        s.filterNotNull().map { cut(without(it, ten)) }.firstOrNull { q -> q.any(Char::isLetterOrDigit) }

    /** The quote for [clue] seen at [place], or "" when there is nothing but the number. */
    fun quote(place: CallerPlace, clue: CallerClue, ten: String): String = when (place) {
        // People say who they are first: the text's start.
        CallerPlace.TEXT_FROM -> first(ten, clue.text).orEmpty()
        CallerPlace.CALENDAR -> first(ten, clue.title, clue.location).orEmpty()
        CallerPlace.FILE -> first(ten, clue.title, clue.merchant) ?: around(clue.text, ten, WORDS_BEFORE, 0)
        CallerPlace.TEXT -> around(clue.text, ten, WORDS_BEFORE, WORDS_AFTER)
    }

    /** Where [clue] holds [ten], or null. A text you sent: never. */
    fun place(clue: CallerClue, ten: String): CallerPlace? {
        if (clue.fromMe) return null
        return when (clue.source) {
            CallerSource.TEXTS -> when {
                clue.from != null && matches(clue.from, ten).isNotEmpty() -> CallerPlace.TEXT_FROM
                matches(clue.text, ten).isNotEmpty() -> CallerPlace.TEXT
                else -> null
            }
            CallerSource.CALENDAR -> CallerPlace.CALENDAR.takeIf { matches(clue.text, ten).isNotEmpty() }
            CallerSource.FILES -> CallerPlace.FILE.takeIf { matches(clue.text, ten).isNotEmpty() }
        }
    }

    /**
     * Picks one: the first place in [CallerPlace]'s order; within it, the newest text from the number, the event nearest
     * [wall], the newest file, the newest text mentioning it. [CallerFound.Seen.more]: the other places holding it (twenty
     * texts from the number are one place).
     */
    fun best(seen: List<CallerFound.Seen>, wall: Long): CallerFound.Seen? {
        val place = seen.minOfOrNull { it.place } ?: return null
        val of = seen.filter { it.place == place }
        val pick = when (place) {
            CallerPlace.CALENDAR -> of.minBy { abs(it.at - wall) }
            CallerPlace.TEXT_FROM, CallerPlace.FILE, CallerPlace.TEXT -> of.maxBy { it.at }
        }
        return pick.copy(more = seen.map { it.place }.distinct().size - 1)
    }

    /**
     * What to show for [number], or null. Nothing when: the number is hidden or not on 10 digits; its verification
     * failed ([CallerVerification.FAILED]: a spoofed number would borrow someone's history); it is [known] (in your
     * contacts, or unsure); a confirmed People entry matches it only loosely; nothing in [scope] holds it; or the search
     * ran past [budgetMs] by [now] from [start], the call's arrival. A confirmed People entry holding it gives its name.
     * [wall]: now on the wall clock, for the event nearest it.
     */
    fun find(
        number: String?, verification: CallerVerification, sources: List<Pair<CallerSource, () -> List<CallerClue>>>, scope: CallerScope,
        now: () -> Long, wall: Long, budgetMs: Long = BUDGET_MS, known: () -> Boolean = { false },
        people: () -> List<Person> = { emptyList() }, start: Long = now(),
    ): CallerFound? {
        val key = ten(number) ?: return null
        if (verification == CallerVerification.FAILED || known()) return null
        if (scope.people) {
            val confirmed = try { people().filter { it.confirmed } } catch (_: Exception) { return null }
            val named = confirmed.firstOrNull { p -> p.phones.any { ten(it.number) == key } }?.name?.trim()?.takeIf { it.isNotEmpty() }
            if (named != null) return CallerFound.Person(named).takeIf { now() - start <= budgetMs }
            // An entry written without its area code may be this number: unsure, so nothing.
            if (confirmed.any { p -> p.phones.any { ten(it.number) == null && same(it.number, key) } }) return null
        }
        val seen = mutableListOf<CallerFound.Seen>()
        for ((source, read) in sources) {
            if (source !in scope.sources) continue
            if (now() - start > budgetMs) return null
            val clues = try { read() } catch (_: Exception) { emptyList() }
            for (c in clues) {
                if (c.source != source) continue
                val place = place(c, key) ?: continue
                val q = quote(place, c, key)
                if (q.isNotEmpty()) seen += CallerFound.Seen(place, c.at, q, 0)
            }
        }
        if (now() - start > budgetMs) return null
        return best(seen, wall)
    }

    /**
     * Whether the number is in your contacts, as [find]'s `known`: true whenever Robot can't tell (no contacts permission
     * [granted], a failed or empty [lookup]), so nothing shows. Telecom doesn't screen contacts' calls, but without the
     * permission a contact can't be told apart.
     */
    fun inContacts(granted: Boolean, lookup: () -> Boolean?): Boolean =
        !granted || try { lookup() != false } catch (_: Exception) { true }

    /**
     * The lock rule: a lock screen showing ([keyguard], secure or swipe), nothing at all; unlocked, every source; locked, no Files (its key needs an unlocked phone) and texts only when Read my
     * messages may read them on the lock screen ([textsLocked]); someone else's Phone lock, nothing at all. Nothing ever
     * shows on the lock screen (the plan's question 1: no).
     */
    fun scope(locked: Boolean, someoneElse: Boolean, textsOn: Boolean, textsLocked: Boolean, keyguard: Boolean): CallerScope = when {
        someoneElse || keyguard -> CallerScope(emptySet(), false, people = false)
        !locked -> CallerScope(setOfNotNull(CallerSource.TEXTS.takeIf { textsOn }, CallerSource.CALENDAR, CallerSource.FILES), false)
        else -> CallerScope(setOfNotNull(CallerSource.TEXTS.takeIf { textsOn && textsLocked }, CallerSource.CALENDAR), false)
    }
}

/** The clues each source gives, as the service reads them. */
object CallerClues {
    /** Every text in Read my messages' buffer; the sender's name its app gave is never read. */
    fun texts(threads: List<MessageThread>): List<CallerClue> = threads.flatMap { t ->
        t.messages.map { m -> CallerClue(CallerSource.TEXTS, m.text, at = m.time, from = m.senderKey, fromMe = m.fromMe) }
    }

    /** An event's title and location (never its description or attendees); one marked private gives nothing (fix-caller-name-seen-c). */
    fun calendar(events: List<CalendarEvent>): List<CallerClue> = events.filter { !it.private }.map { e ->
        CallerClue(CallerSource.CALENDAR, listOfNotNull(e.title, e.location).joinToString("\n"), at = e.begin, title = e.title, location = e.location)
    }

    /** Robot Files' entries outside the drawers travel mode hides; a file's name only when it was named. */
    fun files(entries: List<FileEntry>, fs: FilesSettings): List<CallerClue> = entries.filter { !TravelMode.hidden(it.drawer, fs) }.map { e ->
        CallerClue(CallerSource.FILES, (e.fields.values.map { it.value } + e.text).joinToString("\n"), at = e.from.at,
            title = e.name.takeIf { e.named }, merchant = e.fields["merchant"]?.value)
    }
}

/** caller_name.json (not settings.json, which stays at schema 13): off by default; a damaged file is off. */
data class CallerNameSettings(val on: Boolean = false) {
    fun toJson(): String = org.json.JSONObject().put("v", 1).put("on", on).toString()

    companion object {
        const val FILE = "caller_name.json"

        /**
         * Caller name's one switch. 1.4 hid it (hide-caller-name-1.4); 1.5 shows it with design A, after its review. While
         * false there is no Settings row, a saved file reads as off ([read]) and the manifest disables CallerNameService
         * (android:enabled, which CallerNameHiddenTest keeps in step with this).
         */
        const val AVAILABLE = true

        /** The saved file as the app sees it: [fromJson], but always off while [AVAILABLE] is false. */
        fun read(s: String?): CallerNameSettings = if (AVAILABLE) fromJson(s) else CallerNameSettings()
        fun fromJson(s: String?): CallerNameSettings = try {
            if (s.isNullOrBlank()) CallerNameSettings() else CallerNameSettings(org.json.JSONObject(s).optBoolean("on", false))
        } catch (_: Exception) { CallerNameSettings() }
    }
}
