// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Arg
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.ToolStrings

/**
 * fix-timers-143-b (review-fix-everyday-143 finding 9): the follow-ups about "it", in one table. Each entry names the tool
 * whose action "it" is, where its full words go ([To]), how it turns your words into those, and how long "it" holds
 * ([Holds]): the flashlight's right after the reply that switched it ("turn it off", « éteins-la »; fix-everyday-143), a
 * timer's while a timer Robot set in this conversation is still in its record, other turns between ("how long is left on
 * it", "cancel it", « annule-le »; fix-timers-143). Only turns from [said]'s since on count: a conversation reopened from
 * History carries nothing over. Nothing else carries over.
 */
object FollowUps {
    /** Where the full words go: the model's turn (the light counts as asked, ToolRouter.asked) or the routines (TimerAsk, the cancel). */
    enum class To { MODEL, ROUTINES, READ }
    /**
     * Robot's last reply did it, or one of its replies did it and the thing is still kept (the panel's kept), or
     * ([THEN_ITS_OWN]) a reply did it and every reply since answered this entry's own words with no action (merge-143-rc2-b:
     * "read it back", then "read it back" again, reads the note both times).
     */
    enum class Holds { LAST_REPLY, WHILE_KEPT, THEN_ITS_OWN, ASKED }
    /**
     * [answer] ([Holds.ASKED]): Robot's last reply asked about [tool]'s thing; your words that asked and your answer give the
     * full words, or null (a new ask: the question drops, nothing is made from it).
     */
    class Entry(val tool: ToolName, val to: To, val holds: Holds, val answer: ((asked: String, words: String) -> String?)? = null, val full: (String) -> String?)

    private val LEFT_EN = Regex("""^(?:so |and |ok |okay )?(?:how (?:much (?:more )?time|long)(?: is| s)? (?:left|remaining)(?: on (?:it|that))?|how much longer(?: on (?:it|that))?|how long (?:does it have|has it got) left|when (?:does|will) (?:it|that) (?:go off|ring|end|finish|be done))(?: now)?$""") // l10n: not text (a pattern)
    private val LEFT_FR = Regex("""^(?:et )?(?:combien de temps (?:il )?reste t il|il reste combien de temps|il reste combien|combien de temps il reste|combien il reste|quand (?:est ce qu )?(?:elle|il) (?:sonne|finit|se termine))(?: dessus)?$""") // l10n: not text (a pattern)
    private val CANCEL_EN = Regex("""^(?:please )?(?:can you |could you )?(?:cancel|stop|delete|remove|kill|end) (?:it|that|that one)(?: please)?$""") // l10n: not text (a pattern)
    private val CANCEL_FR = Regex("""^(?:peux tu |tu peux )?(?:annule|annuler|arrete|arreter|supprime|supprimer|enleve|enlever) (?:la|le|ca)(?: stp| svp| s il te plait)?$""") // l10n: not text (a pattern)

    // fix-followups-143 (phone-142-everyday-c 3-4): "read it back", « relis-la » after a note went to the model, which said it
    // from its memory of the turn; Robot reads the note just saved from the store (core ReadRouter, "read me my last note").
    private val READ_BACK_EN = Regex("""^(?:(?:ok|okay|now|so|and|great|thanks|perfect|good)\s+)*(?:please |can you |could you )?read (?:me )?(?:it|that|this|that note|the note|it all)(?: back| out| again| back again)?(?: to me)?(?: please)?$""") // l10n: not text (a pattern)
    private val READ_BACK_FR = Regex("""^(?:(?:ok|bon|merci|parfait|et|super)\s+)*(?:peux tu |tu peux )?(?:relis|lis|relire|lire)(?: moi)? (?:la|le|ca)(?: moi)?(?: encore)?(?: stp| svp| s il te plait)?$""") // l10n: not text (a pattern)

    val TABLE = listOf(
        Entry(ToolName.FLASHLIGHT, To.MODEL, Holds.LAST_REPLY) { t ->
            LightFollowUp.switch(t)?.let { (on, fr) -> if (fr) (if (on) "allume la lampe de poche" else "éteins la lampe de poche") else (if (on) "turn on the flashlight" else "turn off the flashlight") } }, // l10n: not text (the model reads it)
        Entry(ToolName.SET_TIMER, To.ROUTINES, Holds.WHILE_KEPT) { t0 ->
            val t = OwnTimerPhrases.spelled(t0) // fix-143-tim-c: "cancle it"
            when {
                LEFT_EN.matches(t) -> "how much time is left on my timer" // l10n: not text (the router reads it)
                CANCEL_EN.matches(t) -> "cancel my timer" // l10n: not text (the router reads it)
                LEFT_FR.matches(t) -> "combien de temps reste-t-il à ma minuterie" // l10n: not text (the router reads it)
                CANCEL_FR.matches(t) -> "annule la minuterie" // l10n: not text (the router reads it)
                else -> null
            } },
        // fix-wiki-review-143 (7): only right after the note was saved, or its read-back; after another reply, "read that" may mean that one.
        Entry(ToolName.ADD_NOTE, To.READ, Holds.THEN_ITS_OWN) { t ->
            when {
                READ_BACK_EN.matches(t) -> "read me my last note" // l10n: not text (the router reads it)
                READ_BACK_FR.matches(t) -> "lis-moi ma dernière note" // l10n: not text (the router reads it)
                else -> null
            } },
        // polish-rem-4-b (R-4.3): "Remind me tonight to call Mom" asks "What time?"; a time next ("8", "at 8 pm", « 20 h ») is its answer.
        Entry(ToolName.ADD_EVENT, To.ROUTINES, Holds.ASKED, answer = ::timeAnswer) { null },
        // fix-20-rc1-rem-b (rc1 finding 4): "and the week after?", "and Monday?", "what's on Monday?", « et lundi ? » right
        // after a calendar read are that read's ask in full, so the model reads your calendar again, never answers from before.
        Entry(ToolName.READ_CALENDAR, To.MODEL, Holds.LAST_REPLY) { t -> calendarAsk(t) },
    )

    private const val WEEKDAY_EN = """(?:next )?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)""" // l10n: not text (a pattern)
    private const val DAY_EN = """$WEEKDAY_EN|today|tonight|tomorrow|the day after tomorrow|the day after|this week|next week|the week after next|the week after|this weekend|next weekend|the weekend""" // l10n: not text (a pattern)
    private const val DAY_FR = """(?:lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)(?: prochain)?|aujourd hui|ce soir|apres demain|demain|cette semaine|la semaine prochaine|la semaine d apres|la semaine suivante|ce week end|le week end prochain|la fin de semaine""" // l10n: not text (a pattern)
    private val CAL_EN = Regex("""^(?:(?:and|so|ok|okay) )?(?:(?:what about|how about|and for|whats on|what s on|what is on|what do i have|anything) )?(?:on |for )?($DAY_EN)$""") // l10n: not text (a pattern)
    private val CAL_FR = Regex("""^(?:(?:et|pis|puis) )?(?:(?:pour|qu est ce que j ai|j ai quoi|quoi de prevu) )?($DAY_FR)$""") // l10n: not text (a pattern)
    private val FR_SPELLED = mapOf("aujourd hui" to "aujourd'hui", "apres demain" to "après-demain", "la semaine d apres" to "la semaine d'après", // l10n: not text (the model reads it)
        "ce week end" to "ce week-end", "le week end prochain" to "le week-end prochain") // l10n: not text (the model reads it)

    /** fix-20-rc1-rem-b: [t] (normalized) a day alone after a calendar read, as the read's ask in full, or null. */
    private fun calendarAsk(t: String): String? {
        CAL_EN.matchEntire(t)?.let { m ->
            val d = m.groupValues[1]
            val day = when { d == "the week after" -> "the week after next"; Regex(WEEKDAY_EN).matches(d) -> "on $d"; else -> d } // l10n: not text (the model reads it)
            return "what's on my calendar $day" // l10n: not text (the model reads it)
        }
        return CAL_FR.matchEntire(t)?.let { m -> "qu'est-ce que j'ai à l'agenda " + (FR_SPELLED[m.groupValues[1]] ?: m.groupValues[1]) } // l10n: not text (the model reads it)
    }

    private val LEAD = Regex("""^(?:hey|ok|okay)\s+robot\b[\s,]*""", RegexOption.IGNORE_CASE) // l10n: not text (words Robot hears)
    // polish-rem-4-c (check-polish-rem-4-b 1): the answer's lead word, "8 30" as "8:30", and words that make it another ask ("8 more minutes").
    private val LEAD_EN = Regex("""^(?:at|around|about) """) // l10n: not text (a pattern)
    private val LEAD_FR = Regex("""^(?:à|a|vers) """) // l10n: not text (a pattern)
    private val SPACED = Regex("""^(\d{1,2}) (\d{2})\b""") // l10n: not text (a pattern)
    private val OTHER_ASK = Regex("""\b(?:more|minutes?|mins?|seconds?|secs?|hours?|hrs?|days?|weeks?|secondes?|jours?|semaines?|de plus|encore)\b""") // l10n: not text (a pattern)
    // polish-rem-4-c (check-polish-rem-4-b 2): words that end the question; nothing is added (FollowUps.dropped).
    private val DROP_EN = Regex("""^(?:no |nah )?(?:cancel|never mind|nevermind|forget it)(?: it| that)?(?: please)?$""") // l10n: not text (a pattern)
    private val DROP_FR = Regex("""^(?:non )?(?:annule|laisse tomber|oublie ca)(?: ca| le| la)?(?: stp| svp| s il te plait)?$""") // l10n: not text (a pattern)

    /**
     * polish-rem-4-c: "cancel" / « annule » right after Robot asked "What time?" for a reminder: Robot's own line that
     * nothing was added, not a turn for the model, and the question ends (its reply isn't the question). Else null.
     */
    fun dropped(question: String, history: List<ChatTurn>, since: Long): RoutineCommand? {
        val e = TABLE.firstOrNull { it.holds == Holds.ASKED } ?: return null
        asked(e, history, since) ?: return null
        val t = LightFollowUp.norm(LEAD.replace(question.trim(), ""))
        return when { DROP_EN.matches(t) -> RoutineCommand.RemindDropped(false); DROP_FR.matches(t) -> RoutineCommand.RemindDropped(true); else -> null }
    }

    /** The reminder [asked] words with a part of the day alone ("tonight", « ce soir »): their language and that part as said, else null. */
    private fun partAlone(asked: String, now: java.time.ZonedDateTime): Pair<Lang, String>? {
        val r = RoutineRouter.route(asked, now) as? RoutineCommand.RemindOn ?: return null
        val lang = RoutineRouter.lang(asked, r) ?: Lang.EN
        // polish-rem-4 (R-4.3): Mention.period is a part of the day alone (part is one with a clock); find skips it, reads doesn't.
        return (lang to r.whenText).takeIf { WhenParser.reads(r.whenText, now, lang)?.let { it.period && !it.clock } == true }
    }

    /** [asked] with [words]' time after its part of the day ("tonight at 8", « ce soir à 20 h »), or null when [words] say no time. */
    private fun timeAnswer(asked: String, words: String): String? {
        val now = java.time.ZonedDateTime.now()
        val (lang, part) = partAlone(asked, now) ?: return placeAnswer(asked, words, now)
        val w = LEAD.replace(words.trim(), "").trim().trimEnd('.', '!', ' ').lowercase()
        // polish-rem-4-c: read as When.kt reads a time (WhenParser), so "eight", "eight thirty", « huit heures » answer as "8" does.
        if (w.isEmpty() || w.split(Regex("""\s+""")).size > 5 || OTHER_ASK.containsMatchIn(w)) return null
        val time = if (lang == Lang.FR) LEAD_FR.replace(w, "") else SPACED.replace(LEAD_EN.replace(w, "")) { "${it.groupValues[1]}:${it.groupValues[2]}" }
        val clock = (if (lang == Lang.FR) "à " else "at ") + time // l10n: not text (words WhenParser reads)
        val m = WhenParser.reads(clock, now, lang) ?: return null
        if (!m.clock || m.dated || m.relative || m.period) return null
        val i = asked.indexOf(part, ignoreCase = true).takeIf { it >= 0 } ?: return null
        val full = asked.substring(0, i + part.length) + " " + clock + asked.substring(i + part.length)
        val r = RoutineRouter.route(full, now) as? RoutineCommand.RemindOn ?: return null
        return full.takeIf { WhenParser.reads(r.whenText, now, lang)?.clock == true }
    }

    // fix-20-rc1-rem (rc1's phone, 3): "at 6 pm then" after the answer to a reminder for a place set an alarm: it's that reminder at that time.
    private val THEN = Regex("""\s+(?:then|instead|alors|plutot|plutôt)$""") // l10n: not text (a pattern)

    /** [asked], a reminder for a place ("when I get home"), at [words]' time instead ("remind me to water the plants at 6 pm"), or null. */
    private fun placeAnswer(asked: String, words: String, now: java.time.ZonedDateTime): String? {
        val lang = (RoutineRouter.route(asked, now) as? RoutineCommand.RemindWhere)?.lang ?: return null
        val bare = RoutineRouter.withoutPlace(asked) ?: return null
        val w = THEN.replace(LEAD.replace(words.trim(), "").trim().trimEnd('.', '!', ' ').lowercase(), "")
        if (w.isEmpty() || w.split(Regex("""\s+""")).size > 5 || OTHER_ASK.containsMatchIn(w)) return null
        val time = if (lang == Lang.FR) LEAD_FR.replace(w, "") else SPACED.replace(LEAD_EN.replace(w, "")) { "${it.groupValues[1]}:${it.groupValues[2]}" }
        val clock = (if (lang == Lang.FR) "à " else "at ") + time // l10n: not text (words WhenParser reads)
        val m = WhenParser.reads(clock, now, lang) ?: return null
        if (!m.clock || m.dated || m.relative || m.period) return null
        val full = "$bare $clock"
        val r = RoutineRouter.route(full, now) as? RoutineCommand.RemindOn ?: return null
        return full.takeIf { WhenParser.reads(r.whenText, now, lang)?.clock == true }
    }

    /** [e]'s question: Robot's last reply from [since] on asked it, and your words that asked it, or null. */
    private fun asked(e: Entry, history: List<ChatTurn>, since: Long): String? {
        val turns = history.filter { it.time >= since }
        val i = turns.indexOfLast { it.role == TurnRole.ASSISTANT && (it.text.isNotBlank() || it.actions.isNotEmpty()) }.takeIf { it > 0 } ?: return null
        val reply = turns[i]
        if (reply.actions.any { it.status.succeeded }) return null
        // fix-20-rc1-rem: the answer to a reminder for a place asks for another way to set it, a time among them.
        val ask = listOf(app.heyrobot.core.i18n.SkillStrings.askTime(), app.heyrobot.core.i18n.RoutineStrings.momentPlace(), app.heyrobot.core.i18n.RoutineStrings.momentPlaceCar())
        val asks = reply.actions.any { it.tool == e.tool } || LightFollowUp.norm(reply.text).let { t ->
            Lang.entries.any { l -> t.isNotEmpty() && ask.any { a -> t == LightFollowUp.norm(a.render(app.heyrobot.core.i18n.Langs.of(l))) } } }
        return turns[i - 1].takeIf { asks && it.role == TurnRole.USER }?.text
    }

    private fun did(turn: ChatTurn, tool: ToolName) = turn.actions.any { it.tool == tool && it.status.succeeded }

    /** fix-143-rc1 (review-143-rc1 M2): your words about a timer ("what timers do I have", "how long is left on it"). */
    private val TIMER_WORDS = Regex("""\b(?:timers?|minuteries?)\b""") // l10n: not text (a pattern)

    /**
     * fix-143-rc1 (review-143-rc1 M2): [e]'s thing is the last thing Robot did in [turns]: a reply did it, and every reply
     * since answered words of yours about it ("how long is left on it", "what timers do I have") with no other tool's
     * action. A reply to anything else (an event, a note, the flashlight, a chat) ends it.
     */
    private fun lastThing(e: Entry, turns: List<ChatTurn>): Boolean {
        var asked = false
        for (i in turns.indices.reversed()) {
            val t = turns[i]
            if (t.role != TurnRole.ASSISTANT) continue
            if (did(t, e.tool)) return true
            // fix-143-tim-c (TIM-8): words about it answered since another tool's action ("how long is left on it" after the
            // light) make it the last thing again, when a reply before did it.
            if (t.actions.any { it.tool != e.tool }) return asked && turns.subList(0, i).any { it.role == TurnRole.ASSISTANT && did(it, e.tool) }
            val words = turns.getOrNull(i - 1)?.takeIf { it.role == TurnRole.USER }?.let { LightFollowUp.norm(it.text) } ?: return false
            if (!TIMER_WORDS.containsMatchIn(words) && e.full(words) == null) return false
            asked = true
        }
        return false
    }

    /** merge-143-rc2-b: a reply in [turns] did [e]'s thing, and every reply since answered [e]'s own words with no action. */
    private fun thenItsOwn(e: Entry, turns: List<ChatTurn>): Boolean {
        for (i in turns.indices.reversed()) {
            val t = turns[i]
            if (t.role != TurnRole.ASSISTANT) continue
            if (did(t, e.tool)) return true
            if (t.actions.isNotEmpty()) return false
            val words = turns.getOrNull(i - 1)?.takeIf { it.role == TurnRole.USER }?.let { LightFollowUp.norm(it.text) } ?: return false
            // fix-review-143-rc2 (7): "pause reading", « mets la lecture en pause » control the read-back; they don't end it.
            if (e.full(words) == null && !readControl(words)) return false
        }
        return false
    }

    private fun readControl(words: String) = app.heyrobot.core.read.ReadRouter.route(words, app.heyrobot.core.read.ReadState.PLAYING).let {
        it == app.heyrobot.core.read.ReadCommand.Pause || it == app.heyrobot.core.read.ReadCommand.Resume ||
            it == app.heyrobot.core.read.ReadCommand.Back || it == app.heyrobot.core.read.ReadCommand.Stop
    }

    /** fix-143-rc1 (review-143-rc1 M3): the record of one of Robot's own timers set ([set]: it was), for its "it". */
    fun ownTimerSet(c: TimerCommand, set: Boolean): ActionRecord? =
        if (c is TimerCommand.Set && set) ActionRecord(ToolName.SET_TIMER, ToolStrings.timerSet("duration" to Arg.Seconds(c.seconds)).en(), ActionStatus.DONE) else null

    // fix-143-tim-c (two timers): Robot asked which timer to cancel; "the first one", "the roast", "the one ending at 11:48",
    // « la deuxième » answer it, as the words in full. Only right after that reply, and never words that start another ask.
    private val WHICH_DROP = setOf("the", "la", "le", "l", "one", "timer", "minuterie", "celle", "celui", "please", "robot", "stp", "svp") // l10n: not text (words a which answer drops)
    private val WHICH_NOT = setOf("what", "how", "tell", "play", "open", "call", "text", "send", "set", "turn", "show", "remind", "add", "read", // l10n: not text (words that start another ask)
        "is", "are", "can", "could", "will", "do", "does", "i", "it", "who", "where", "when", "why", "no", "non", "never", "nevermind", "neither", // l10n: not text
        "none", "cancel", "stop", "quelle", "quel", "ou", "qui", "quand", "pourquoi", "ouvre", "joue", "appelle", "dis", "mets", "rien", "aucune", "annule", "arrete") // l10n: not text
    private val WHICH_ALL = setOf("all", "both", "les", "deux", "toutes", "tous") // l10n: not text (both of them)
    // fix-143-tim-d (check-fix-143-tim-c High 8): "keep the roast", "not the roast", « garde le rôti »: the roast kept, the other cancelled.
    private val WHICH_KEEP = setOf("keep", "not", "leave", "except", "but", "garde", "gardez", "pas", "sauf") // l10n: not text

    private fun whichTimer(t: String, history: List<ChatTurn>, since: Long, kept: (ToolName) -> Boolean): String? {
        val last = history.lastOrNull { it.role == TurnRole.ASSISTANT && it.time >= since } ?: return null
        val fr = whichFr(last.text) ?: return null
        if (!kept(ToolName.SET_TIMER)) return null
        val w = OwnTimerPhrases.spelled(t).split(' ').filter { it.isNotEmpty() && it !in WHICH_DROP }
        if (w.isEmpty() || w.size > 6 || w[0] in WHICH_NOT) return null
        if (w.all { it in WHICH_ALL }) return if (fr) "annule toutes les minuteries" else "cancel all timers" // l10n: not text (the router reads it)
        if (w[0] in WHICH_KEEP) {
            val k = w.drop(1).filter { it !in setOf("du", "de", "des", "d", "of", "for", "pour") } // l10n: not text
            if (k.isEmpty() || k.any { it in WHICH_NOT || it in WHICH_KEEP }) return null
            return (if (fr) "annule la minuterie sauf " else "cancel the timer except ") + k.joinToString(" ") // l10n: not text (the router reads it)
        }
        return (if (fr) "annule la minuterie " else "cancel the timer ") + w.joinToString(" ") // l10n: not text (the router reads it)
    }

    /** [reply] asked which timer to cancel (OwnTimerPanel's): false in English, true in French; null when it didn't. */
    private fun whichFr(reply: String): Boolean? {
        val r = reply.trim()
        for (n in 2L..10L) for (fr in listOf(false, true)) {
            val l = if (fr) app.heyrobot.core.i18n.Langs.of(app.heyrobot.core.i18n.Lang.FR) else app.heyrobot.core.i18n.Langs.EN
            if (r.startsWith(app.heyrobot.core.i18n.TimerStrings.which("count" to Arg.Count(n)).render(l))) return fr // l10n: not text (an argument's key)
        }
        return null
    }

    /** "It" still means [e]'s thing: Robot's replies in [history] from [since] on, and [kept] for one still in Robot's record. */
    fun holds(e: Entry, history: List<ChatTurn>, since: Long, kept: (ToolName) -> Boolean): Boolean {
        val replies = history.filter { it.role == TurnRole.ASSISTANT && it.time >= since }
        return when (e.holds) {
            Holds.LAST_REPLY -> replies.lastOrNull()?.let { did(it, e.tool) } == true
            Holds.WHILE_KEPT -> kept(e.tool) && lastThing(e, history.filter { it.time >= since })
            Holds.THEN_ITS_OWN -> thenItsOwn(e, history.filter { it.time >= since })
            Holds.ASKED -> asked(e, history, since) != null
        }
    }

    /**
     * The words in full ("turn off the flashlight", "cancel my timer") for [to] (null: either), or null. [plain]: a turn of
     * your own words only (no photo, no screen text, not in helper mode: review finding 1); [since]: when the conversation
     * was started or reopened; [kept]: the tool's thing is still in Robot's record.
     */
    fun said(question: String, history: List<ChatTurn>, to: To? = null, plain: Boolean = true, since: Long = Long.MIN_VALUE,
        kept: (ToolName) -> Boolean = { true }): String? {
        if (!plain) return null
        val t = LightFollowUp.norm(question)
        if (to == null || to == To.ROUTINES) whichTimer(t, history, since, kept)?.let { return it }
        return TABLE.firstNotNullOfOrNull { e -> if (to != null && e.to != to) null
            else if (e.holds == Holds.ASKED) asked(e, history, since)?.let { e.answer?.invoke(it, question) }
            else e.full(t)?.takeIf { holds(e, history, since, kept) } }
    }

    /**
     * The turn before this one among [asked] (your words, oldest first), for the read tools it carries over (fix-everyday-c):
     * the last one is this turn's own when it is [question] or [question] is its full words (review finding 3).
     */
    fun before(question: String, asked: List<String>): String? {
        val last = asked.lastOrNull()
        val mine = last != null && (last == question || TABLE.any { it.full(LightFollowUp.norm(last)) == question })
        return asked.getOrNull(asked.size - if (mine) 2 else 1)
    }
}
