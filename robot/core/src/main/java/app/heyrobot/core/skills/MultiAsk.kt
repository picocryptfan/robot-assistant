// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.skills

import app.heyrobot.core.Action
import app.heyrobot.core.ClockAsk
import app.heyrobot.core.NoteDictation
import app.heyrobot.core.RawToolCall
import app.heyrobot.core.RoutineCommand
import app.heyrobot.core.RoutineRouter
import app.heyrobot.core.RoutineStep
import app.heyrobot.core.StepPhrases
import app.heyrobot.core.ToolName
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.lists.ListRef
import app.heyrobot.core.lists.ListRole
import app.heyrobot.core.lists.ListsCommand
import app.heyrobot.core.lists.ListsRouter
import java.time.LocalTime
import java.time.ZonedDateTime

// Pure. Idea 6 (docs/plans/multi-request-plan.md): several requests in one sentence, split in code only where every
// piece parses by itself on Robot's no-model paths (a list's add, a timer, an alarm, a reminder, a note; after a reminder's
// lead, "and water the plants on Friday" is that lead's reminder too). Pieces are cut
// only at commas, "and", "then", « et », « puis », « pis », « ensuite »; the cut with the fewest pieces wins, so "add salt
// and pepper to the shopping list" stays one item, and a sentence that is one request whole is never split. A sentence
// naming money or security is never split; messages and calls never parse as a piece, so "text Sam and Kim" stays one
// request. Anything else is null: the routers and the models, as before.

object MultiAsk {
    enum class Kind(val tool: ToolName) { LIST(ToolName.ADD_TO_LIST), TIMER(ToolName.SET_TIMER), ALARM(ToolName.SET_ALARM), REMINDER(ToolName.ADD_EVENT), NOTE(ToolName.ADD_NOTE) }

    /** One request: its tool call, as a typed command would make it, and [said]: your words for it (its card line). */
    data class Part(val kind: Kind, val call: RawToolCall, val said: String)

    /** The most requests split from one sentence: a plan's default cap. */
    const val MAX = SkillPlans.CAP
    private const val MAX_CHARS = 400
    private const val MAX_PIECES = 12

    private val SEP = Regex("""\s*,\s*(?:(?:and then|and also|and|then|also|et puis|et ensuite|et|puis|pis|ensuite|aussi)\s+)?|\s+(?:and then|and also|and|then|also|et puis|et ensuite|et|puis|pis|ensuite|aussi)\s+""", RegexOption.IGNORE_CASE) // l10n: not text (words Robot hears)
    private val NEVER = Regex("""\b(?:pay|pays|paid|payment|transfer|e transfer|etransfer|bank|banking|password|passcode|pin|unlock|credit card|debit card|bitcoin|crypto|paie|paye|payer|paiement|virement|banque|mot de passe|nip|code secret|deverrouille|deverrouiller|carte de credit|carte de debit)\b""") // l10n: not text (words Robot hears)
    private val FRENCH = Regex("""\b(?:mets|met|ajoute|rappelle|rappelez|rappeler|faites|mettez|ajoutez|regle|reveille|minuterie|minuteur|reveil|liste|epicerie|et|puis|pis|ensuite|prends|note)\b""") // l10n: not text (words Robot hears)
    private val NON_ALNUM = Regex("[^a-z0-9]+")

    private fun fold(s: String): String = StepPhrases.plain(s.lowercase()).replace(NON_ALNUM, " ").trim()

    /** [text]'s requests, two to [MAX], each its own no-model request; null when it isn't that (today's path). [lists]: Lists is on. */
    fun split(text: String, now: ZonedDateTime, lists: Boolean = true): List<Part>? {
        val t = text.trim().trimEnd('.', '!', '?', ' ')
        if (t.isEmpty() || t.length > MAX_CHARS || NEVER.containsMatchIn(fold(t))) return null
        val atoms = mutableListOf<String>()
        val seps = mutableListOf<String>()
        var at = 0
        for (m in SEP.findAll(t)) {
            atoms += t.substring(at, m.range.first)
            seps += m.value
            at = m.range.last + 1
        }
        atoms += t.substring(at)
        if (atoms.size < 2 || atoms.size > MAX_PIECES || atoms.any { it.isBlank() }) return null
        // One request whole is today's path; but a list's add takes any words, so a sentence that also cuts into
        // whole requests ("add tomatoes to the shopping list then add nails to the hardware list") is those requests.
        val whole = part(t, now, lists)
        if (whole != null && whole.kind != Kind.LIST) return null
        val n = atoms.size
        val memo = HashMap<Int, Part?>()
        // polish-rem-1-b: a piece takes the reminder lead of the nearest piece before it that has one, wherever it stands.
        val leads = atoms.map { RoutineRouter.reminderLead(it) }
        fun parsed(i: Int, j: Int): Part? = memo.getOrPut(i * 64 + j) {
            val s = buildString { for (k in i..j) { append(atoms[k]); if (k < j) append(seps[k]) } }
            part(s, now, lists) ?: (i - 1 downTo 0).firstOrNull { leads[it] != null }?.let { k -> again(s, leads[k]!!, { verb(atoms[k], now) }, now) }
        }
        // best[i]: the fewest requests that say atoms i until the end, each a whole request.
        val best = arrayOfNulls<List<Part>>(n + 1)
        best[n] = emptyList()
        for (i in n - 1 downTo 0) for (j in i until n) {
            val rest = best[j + 1] ?: continue
            if (i == 0 && j == n - 1 && whole != null) continue
            val p = parsed(i, j) ?: continue
            if (best[i] == null || rest.size + 1 < best[i]!!.size) best[i] = listOf(p) + rest
        }
        return best[0]?.takeIf { it.size in 2..MAX }
    }

    /** The language [text] surely speaks, for the card and the voice. */
    fun lang(text: String): Lang = if (FRENCH.containsMatchIn(fold(text))) Lang.FR else Lang.EN

    /** [s] as one request on a no-model path, or null. */
    internal fun part(s: String, now: ZonedDateTime, lists: Boolean): Part? {
        val said = s.trim().trim(',', ' ').trimEnd('.', '!', '?', ' ')
        if (said.isEmpty()) return null
        (ClockAsk.route(said, now) as? ClockAsk.Answer.Call)?.let { return Part(Kind.TIMER, it.call, said) }
        alarm(said)?.let { return Part(Kind.ALARM, it, said) }
        NoteDictation.direct(said)?.let { return Part(Kind.NOTE, it, said) }
        if (lists) list(said)?.let { return Part(Kind.LIST, it, said) }
        reminder(said, now)?.let { return Part(Kind.REMINDER, it, said) }
        return null
    }

    private fun alarm(s: String): RawToolCall? {
        // Without punctuation first (as ClockAsk reads a timer), then with it ("6:30").
        for (text in listOf(ClockAsk.plain(s), StepPhrases.plain(s.lowercase()).trim())) {
            val acts = StepPhrases.steps(text)
            if (acts.unparsed.isNotEmpty() || acts.refused.isNotEmpty()) continue
            val a = (acts.steps.singleOrNull() as? RoutineStep.Tool)?.action as? Action.SetAlarm ?: continue
            return RawToolCall(ToolName.SET_ALARM.id, mapOf("hour" to a.hour, "minute" to a.minute))
        }
        return null
    }

    private fun list(s: String): RawToolCall? {
        val c = ListsRouter.route(s) as? ListsCommand.Add ?: return null
        val name: String? = when (val r = c.list) {
            is ListRef.Role -> if (r.role == ListRole.SHOPPING) null else r.role.names.first()
            is ListRef.Named -> r.name
            else -> return null
        }
        if (c.words.isBlank()) return null
        return RawToolCall(ToolName.ADD_TO_LIST.id, if (name == null) mapOf("items" to c.words) else mapOf("items" to c.words, "list" to name))
    }

    /** A dated reminder or one at a time with no day ("remind me at 6 to …"), as RoutineRouter reads it alone. */
    private fun reminder(s: String, now: ZonedDateTime): RawToolCall? =
        (RoutineRouter.route(s, now) as? RoutineCommand.RemindOn)?.let { r ->
            RawToolCall(ToolName.ADD_EVENT.id, mapOf("title" to r.title, "when" to r.whenText, "alert" to true, app.heyrobot.core.Action.AddEvent.REMINDER to true))
        }

    private val TO_EN = Regex("""^to\s+""", RegexOption.IGNORE_CASE) // l10n: not text (words Robot hears)
    private val DE_FR = Regex("""^(?:de\s+|d['’]\s*)""", RegexOption.IGNORE_CASE) // l10n: not text (words Robot hears)

    /**
     * polish-rem-1 (R-1.2): piece [s], nothing by itself, after a sentence that starts with a reminder's [lead] ("remind me
     * to call Mom tomorrow at 5 and (to) water the plants on Friday"): that lead's reminder, with "to" or « de », « d' ».
     */
    private fun again(s: String, lead: Pair<String, Boolean>, verb: () -> String?, now: ZonedDateTime): Part? {
        val piece = s.trim().trim(',', ' ').trimEnd('.', '!', '?', ' ')
        val w = piece.replaceFirst(if (lead.second) DE_FR else TO_EN, "").trim()
        if (w.isEmpty()) return null
        fun led(x: String) = if (lead.second) lead.first + (if (x.first().lowercaseChar() in "aeiouyhàâéèêëîïôûù") " d'" else " de ") + x // l10n: not text (words Robot hears)
            else lead.first + " to " + x // l10n: not text (words Robot hears)
        var text = led(w)
        // polish-rem-1-b: "… call Mom at 5 and Dad at 6": a person alone, with no "to" or « de », takes the reminder's verb.
        if (w == piece) (RoutineRouter.route(text, now) as? RoutineCommand.RemindOn)?.let { r ->
            if (' ' !in r.title && (w.first().isUpperCase() || fold(r.title) in KIN)) verb()?.let { v -> text = led("$v $w") }
        }
        return reminder(text, now)?.let { Part(Kind.REMINDER, it, text) }
    }

    /** People said without a name's capital letter ("dad", « papa »). */
    private val KIN = setOf("mom", "mum", "mommy", "mother", "dad", "daddy", "father", "grandma", "grandpa", "granny", "nana", "maman", "papa",
        "mamie", "papi", "grand maman", "grand papa", "grand mere", "grand pere") // l10n: not text (words Robot hears)

    /** The verb of [atom]'s reminder when its title is a verb and one word ("Call Mom" → "call"), else null. */
    private fun verb(atom: String, now: ZonedDateTime): String? =
        (RoutineRouter.route(atom.trim().trim(',', ' '), now) as? RoutineCommand.RemindOn)?.title?.split(' ')?.takeIf { it.size == 2 }?.first()?.lowercase()

    /** An hour and minute you said; with no am or pm, an hour of 1 to 12 is the next time the clock shows it. */
    internal fun clock(h: String, m: String, ap: String, now: ZonedDateTime): LocalTime? {
        var hour = h.toIntOrNull() ?: return null
        val minute = if (m.isEmpty()) 0 else m.toIntOrNull() ?: return null
        if (hour > 23 || minute > 59) return null
        val p = ap.lowercase().filter { it.isLetter() }
        if (p.isNotEmpty()) {
            if (hour !in 1..12) return null
            hour = hour % 12 + if (p == "pm") 12 else 0
            return LocalTime.of(hour, minute)
        }
        if (hour !in 1..12) return LocalTime.of(hour, minute)
        val first = LocalTime.of(hour % 12, minute)
        val later = LocalTime.of(hour % 12 + 12, minute)
        val t = now.toLocalTime()
        return when {
            first.isAfter(t) -> first
            later.isAfter(t) -> later
            else -> first
        }
    }
}
