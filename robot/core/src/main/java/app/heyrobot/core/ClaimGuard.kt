// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.PanelStrings
import app.heyrobot.core.i18n.Phrase

/**
 * 1.4.3 (fix-model-claims-143): pure, one per model round in which no tool ran, after [LiveHedge]. On rc6 a French list
 * remove the router missed went to the model, which has no remove tool, and it replied « Je viens de retirer le lait »
 * with nothing done. Only a tool changes a list, an alarm, a timer, a reminder, a message, a setting or an event, so a
 * sentence that states such a change as done ("I've removed", "Done, I set", « j'ai ajouté », « c'est fait, j'ai mis »)
 * in a round without one is false: it is never shown or spoken, and the round's reply ends with an honest line in the
 * turn's language ([honest]) instead. Telling ("I found", "Paris is…", « j'ai trouvé ») passes untouched.
 *
 * Like [LiveHedge], each sentence's start is held back only while it could still become a claim (at most [hold]
 * characters); one that starts any other way passes at once. A claim holds the rest of the round: if the round ends in
 * tool calls after all ([flush] with `calls`), it was the model announcing them and goes out as written.
 */
/**
 * fix-20-rc1-rem-b (rc1 finding 4): [calendar], read_calendar was offered this round and Calendar is granted, so "I don't
 * have access to your calendar" (« je n'ai pas accès à ton agenda ») is false too: it is held like a claim, and [noAccess]
 * tells the caller to read the calendar itself ([calendarDay]) in its place.
 */
class ClaimGuard(private val question: String, private val hold: Int = HOLD, private val calendar: Boolean = false) {
    private val held = StringBuilder()
    private var atStart = true
    private var inClaim = false
    /** polish-mkt-6-b: in a turn about a reminder, a promise is read anywhere in a sentence, not only at its start. */
    private val claim = when {
        calendar -> if (kind(question) == Kind.REMINDER) CLAIM_REMINDER_CALENDAR else CLAIM_CALENDAR
        kind(question) == Kind.REMINDER -> CLAIM_REMINDER
        else -> CLAIM
    }

    /** True once the round ended on "no access to your calendar" with [calendar]: the caller reads the calendar instead. */
    var noAccess = false
        private set

    /** True once the round ended on a claim no tool made: the caller adds [honest] in place of it. */
    var claimed = false
        private set

    /** Streamed text: what to show and speak now (possibly nothing yet). */
    fun feed(chunk: String): String {
        if (inClaim) { held.append(chunk); return "" }
        val out = StringBuilder()
        for ((i, c) in chunk.withIndex()) {
            if (!atStart) {
                out.append(c)
                if (c in ENDS) atStart = true
                continue
            }
            held.append(c)
            val m = claim.matcher(held)
            val match = m.lookingAt()
            if (match && m.end() < held.length) {
                inClaim = true
                held.append(chunk, i + 1, chunk.length)
                return out.toString()
            }
            if (held.isBlank() || ((match || m.hitEnd()) && held.length < hold)) continue
            out.append(held)
            held.setLength(0)
            atStart = c in ENDS
        }
        return out.toString()
    }

    /** The round ended, [calls] whether in tool calls: what is still held back, or nothing for a claim no tool made. */
    fun flush(calls: Boolean): String {
        val said = inClaim || claim.matcher(held).lookingAt()
        val out = if (said && !calls) "" else held.toString()
        claimed = said && !calls
        noAccess = claimed && calendar && NO_ACCESS_ANY.matcher(held).find()
        held.setLength(0)
        inClaim = false
        atStart = true
        return out
    }

    /** The honest line for the claim, by what the question was about. */
    fun honest(): Phrase = when (kind(question)) {
        Kind.LIST -> PanelStrings.claimList()
        Kind.ALARM -> PanelStrings.claimAlarm()
        Kind.TIMER -> PanelStrings.claimTimer()
        Kind.REMINDER -> PanelStrings.claimReminder()
        Kind.MESSAGE -> PanelStrings.claimMessage()
        Kind.EVENT -> PanelStrings.claimEvent()
        Kind.SETTING -> PanelStrings.claimSetting()
        Kind.OTHER -> PanelStrings.claimOther()
    }

    enum class Kind { LIST, TIMER, ALARM, REMINDER, MESSAGE, EVENT, SETTING, OTHER }

    companion object {
        const val HOLD = 120
        private const val ENDS = ".!?\n"

        /** Lead-ins before a claim, or a claim on their own: "Done.", "Sure, ...", « C'est fait, ... ». */
        private const val DONE = """(?:all\s+done|done|all\s+set|c['’]est\s+fait|voil[àa],?\s+c['’]est\s+fait|c['’]est\s+r[ée]gl[ée])"""
        private const val LEAD = """(?:$DONE|ok(?:ay)?|sure|alright|all\s+right|got\s+it|no\s+problem|of\s+course|perfect|great|""" +
            """d['’]accord|parfait|voil[àa]|bien\s+s[ûu]r|entendu|pas\s+de\s+probl[èe]me|super|c['’]est\s+not[ée])"""

        /** "I've removed", "I just added", "I have set", "I turned off" (never "I found", "I made", "I created", "I've taken that into account"). */
        private const val EN = """I(?:['’]ve|\s+have)?(?:\s+(?:just|now|already|also|gone\s+ahead\s+and))?\s+""" +
            """(?:added|removed|deleted|set|scheduled|sent|texted|messaged|cancell?ed|turned|switched|enabled|disabled|""" +
            """updated|changed|saved|cleared|crossed|marked|started|stopped|booked|moved|""" +
            // "put" only with where it went ("I've put milk on your list"), never "I've put the steps below".
            """put(?=\s+(?:[^.!?\n]{0,40}?\s)?(?:on|in|onto|into)\s+(?:your|the|a)\s+(?:[\p{L}'’-]+\s+){0,2}?(?:lists?|calendar)(?!\p{L})))"""

        /** « Je viens de retirer », « j'ai ajouté », « je t'ai mis », « je l'ai enlevé » (never « j'ai trouvé », « j'ai créé »). */
        private const val FR_INF = """retirer|enlever|ajouter|mettre|supprimer|effacer|r[ée]gler|programmer|envoyer|""" + // l10n: not text (a pattern for the model's replies)
            """annuler|changer|modifier|activer|d[ée]sactiver|d[ée]marrer|lancer|arr[êe]ter|planifier|rayer|cocher|enregistrer|""" +
            """[ée]teindre|allumer|fixer|placer|r[ée]server|texter"""
        private const val FR_PP = """(?:retir|enlev|ajout|supprim|effac|r[ée]gl|programm|envoy|annul|chang|modifi|""" +
            """activ|d[ée]sactiv|d[ée]marr|lanc|arr[êe]t|planifi|ray|coch|enregistr|fix|plac|r[ée]serv|text)[ée]e?s?|mise?s?|[ée]teinte?s?|allum[ée]e?s?"""
        private const val FR = """(?:je\s+viens\s+(?:de\s+|d['’]\s*)(?:(?:te|t['’]|l['’]|le|la|les|lui)\s*)?(?:$FR_INF)|""" +
            """(?:j['’]\s*|je\s+(?:t['’]|l['’]|les\s+|lui\s+|te\s+l['’])\s*)ai\s+(?:(?:bien|d[ée]j[àa]|aussi|maintenant)\s+)?(?:$FR_PP))"""

        /**
         * fix-phone-143-rc3 (EVD-1 FR): with no torch event, the model wrote « (Turn the flashlight on: done.) La lampe de
         * poche est maintenant allumée. »: a copy of how a done step is replayed to it (Conversation's "(summary: done.)"),
         * then the light's state as if changed. Both are claims in a round no tool ran.
         */
        /**
         * polish-mkt-6 (M-6.2): a promise to remind later, "I'll remind you", « je vais te le rappeler », « je te rappellerai »,
         * is a reminder set, so it is held like a claim in a round no tool ran. An offer ("I can remind you if …") passes, and
         * (polish-mkt-6-b) so does telling, "I'll remind you that I can't …": the word after "you" is read before it is held.
         */
        private const val PROMISE = """I(?:['’]ll|\s+will)\s+remind\s+you(?:\s+(?!that[^\p{L}])[\p{L}\p{N}]+|[^\p{L}\p{N}\s]|$)|je\s+(?:vais\s+te\s+(?:le\s+|l['’]\s*)?rappeler|te\s+(?:le\s+|l['’]\s*)?rappellerai)"""

        private const val ECHO = """\([^()\n]{1,80}?:\s*done\.?\)"""
        private const val STATE = """(?:the\s+|your\s+)?(?:flashlight|torch)\s+is\s+(?:now\s+)?(?:on|off)\s*[.!,]|""" + // l10n: not text (a pattern for the model's replies)
            """(?:la\s+|ta\s+)?(?:lampe(?:\s+de\s+poche)?|torche)\s+est\s+(?:maintenant\s+)?(?:allum[ée]e|[ée]teinte)\s*[.!,]"""

        /** polish-mkt-6-b: a promise after words of its own, "Sure! When you get home, I'll remind you", in a reminder's turn. */
        private const val MID = """[^.!?\n]{1,110}?(?<![\p{L}\p{N}'’])(?:$PROMISE)"""

        private fun claimPattern(more: String) = java.util.regex.Pattern.compile(
            """\s*(?:(?:$LEAD)\s*[,!.:—–-]?\s+)?(?:$EN|$FR|$PROMISE|$DONE\s*[.!]|$ECHO|$STATE$more)(?!\p{L})""",
            java.util.regex.Pattern.CASE_INSENSITIVE or java.util.regex.Pattern.UNICODE_CASE,
        )
        private val CLAIM = claimPattern("")
        private val CLAIM_REMINDER = claimPattern("|$MID")

        /** fix-20-rc1-rem-b: "I don't have access to your calendar", "I'm sorry, but I can't see your schedule", « je n'ai pas accès à ton agenda ». */
        private const val NO_ACCESS = """(?:(?:I['’]m\s+)?sorry[,!.]?\s+(?:but\s+)?|unfortunately,?\s+|d[ée]sol[ée]e?[,!.]?\s+(?:mais\s+)?|malheureusement,?\s+)?(?:""" +
            """I(?:\s+(?:don['’]t|do\s+not|can['’]t|cannot|can\s+not|am\s+(?:not\s+able|unable)\s+to)|['’]m\s+(?:not\s+able|unable)\s+to)\s+(?:currently\s+)?""" +
            """(?:have\s+access\s+to|access|see|read|view|check|look\s+at)\s+(?:your|the)\s+(?:calendar|agenda|schedule)|""" +
            """je\s+n['’]\s*ai\s+pas\s+acc[èe]s\s+(?:[àa]\s+)?(?:ton|ta|votre|l['’])\s*(?:calendrier|agenda)|""" +
            """je\s+ne\s+peux\s+pas\s+(?:acc[ée]der\s+[àa]|voir|lire|consulter)\s+(?:ton|ta|votre|l['’])\s*(?:calendrier|agenda))"""
        private val CLAIM_CALENDAR = claimPattern("|$NO_ACCESS")
        private val CLAIM_REMINDER_CALENDAR = claimPattern("|$MID|$NO_ACCESS")
        private val NO_ACCESS_ANY = java.util.regex.Pattern.compile(NO_ACCESS, java.util.regex.Pattern.CASE_INSENSITIVE or java.util.regex.Pattern.UNICODE_CASE)

        /** fix-20-rc1-rem-b: the day words in [question] read_calendar reads ("the week after next", « lundi »), longest first, else today. */
        fun calendarDay(question: String, now: java.time.ZonedDateTime = java.time.ZonedDateTime.now()): String {
            val w = question.trim().trimEnd('?', '.', '!', ' ', '\u00a0', '\u202f').split(Regex("""\s+""")).filter { it.isNotEmpty() }
            for (i in w.indices) {
                val s = w.drop(i).joinToString(" ")
                if (app.heyrobot.core.i18n.Lang.entries.any { WhenParser.range(s, now, it) is Read.Ok }) return s
            }
            return "today" // l10n: not text (read_calendar's day)
        }

        private val KINDS = listOf(
            Kind.LIST to Regex("""\b(?:lists?|listes?|shopping|epicerie|groceries)\b"""),
            Kind.TIMER to Regex("""\b(?:timers?|minuteries?|minuteurs?|countdown)\b"""),
            Kind.ALARM to Regex("""\b(?:alarms?|alarmes?|reveils?|wake\s+me)\b"""),
            Kind.REMINDER to Regex("""\b(?:remind\w*|rappel\w*)\b"""),
            Kind.MESSAGE to Regex("""\b(?:text|texte|texto|textos|message|messages|sms|send|envoie|ecris)\b"""),
            Kind.EVENT to Regex("""\b(?:calendar|agenda|calendrier|event|events|evenements?|rendez-vous|meeting)\b"""),
            Kind.SETTING to Regex("""\b(?:settings?|reglages?|parametres?|wi-?fi|bluetooth|volume|brightness|luminosite|flashlight|lampe|do\s+not\s+disturb|ne\s+pas\s+deranger|turn\s+(?:on|off)|active|desactive)\b"""),
        )

        /** What [question] is about, for its honest line: the first kind it names, in the order above. */
        fun kind(question: String): Kind = ActionOutcome.plain(question).let { q -> KINDS.firstOrNull { it.second.containsMatchIn(q) }?.first ?: Kind.OTHER }
    }
}
