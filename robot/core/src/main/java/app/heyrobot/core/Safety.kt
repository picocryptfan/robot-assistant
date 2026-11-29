// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Fmt
import app.heyrobot.core.i18n.InfoStrings
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.ListKind
import app.heyrobot.core.i18n.Msg
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.TurnStrings
import app.heyrobot.core.i18n.UiLabel
import app.heyrobot.core.i18n.UiStrings
import java.util.Locale

// Pure. Settings › Safety & privacy (0.4.0): every rule that makes an action ask first, or keeps something on the phone,
// is a switch with a sensible default, so each person picks their own safety level. ApprovalGate reads them.

/**
 * "Safety cards": when content Robot didn't write (screen text, a photo, what a read tool found, a helper's words) makes an
 * action that writes or leaves the phone show its card even under "Just do it".
 */
enum class SafetyCards(private val titleMsg: Msg, private val detailMsg: Msg) {
    /** Before 0.4.0's switch, the only rule: any content in the conversation, every such action asks. */
    AFTER_READING(TurnStrings.cardsAfterReading, TurnStrings.cardsAfterReadingDetail),
    /**
     * The default: content forces a card for an action you didn't ask for in your own words this time, and (1.0.1) for
     * any action that changes or opens something, since content could have chosen its details.
     */
    UNASKED(TurnStrings.cardsUnasked, TurnStrings.cardsUnaskedDetail),
    /** Content never forces a card; only not being sure who (or which) does. */
    UNSURE_ONLY(TurnStrings.cardsUnsureOnly, TurnStrings.cardsUnsureOnlyDetail);

    /** The choice and what it means, in words without a language yet (1.1: Settings shows them with `str()`). */
    val titleText: Phrase get() = titleMsg()
    val detailText: Phrase get() = detailMsg()

    /** The same in English. */
    val title: String get() = titleText.en()
    val detail: String get() = detailText.en()
}

/**
 * Why a prepared action shows its card even under "Just do it", besides the conversation's content. Each has its switch
 * in Settings › Safety & privacy except [PICK].
 */
enum class AskWhy {
    /** Not certain who or which: several people or places, a near match, a number or address the model wrote, an app name that matched loosely. */
    WHO,
    /** The one place it would go belongs to a name learned from a Cheogram notification (whoever sent it chose it). */
    LEARNED,
    /** It deletes files: a photo or video (Android still asks too), or Robot's cache. */
    DELETE,
    /** A list to choose from that isn't about safety (which app's cache to clear): always a card. */
    PICK,
    /**
     * It would go online for the first time ("Find the nearest place online: Ask the first time"): always a card that
     * says what would leave the phone, answered by a tap.
     */
    ONLINE,
    /**
     * 0.7: a message other people wrote is in the conversation, and this would send something to someone other than its
     * sender (a text, an email, a helper, anything online): always a card, answered by a tap (core messages
     * MessageQuarantine). Not a switch: you asked that messages can never trigger actions.
     */
    MESSAGE,
    /**
     * 0.9, a web search's own rule: "Ask before searching: Always ask", or a query with words that aren't yours (core web
     * QueryCheck: from a web page, the screen or another AI). Always a card; a yes may answer it.
     */
    SEARCH,
    /** 0.9: a web search with words from something Robot read on your phone (QueryCheck's personal words): a card answered by a tap. */
    SEARCH_PERSONAL,
    /** 0.9: a Termux command or script shows its Run / Edit / Cancel card (TermuxPolicy's CARD): a yes may answer it. */
    TERMUX,
    /** 0.9: a Termux command with a warning, one Robot couldn't read fully, or "Never (tap only)": always a card, answered by a tap. */
    COMMAND,
    /** 0.9: a Termux command in a conversation with content Robot didn't write (rule 3): always a card, answered by a tap. */
    FROM_CONTENT,
    /**
     * 1.4, Robot Files (F9): a helper's card that would send what Robot found in or read from your files (Personal.FILES):
     * answered only by a tap, never a spoken yes, whatever "Voice yes can send personal content" says. A helper card's
     * reason only, never the approval gate's (ApprovalGate.decide never sees it).
     */
    FILES,
    /**
     * The everyday set's Ask Robot (E7): a helper's card that would send what another app shared (Personal.SHARED):
     * answered only by a tap, as [FILES]. A helper card's reason only, never the approval gate's.
     */
    SHARED,
    /**
     * A helper's card that would send a list Robot read out (Personal.LISTS): answered only by a tap, as [FILES]. A helper
     * card's reason only, never the approval gate's.
     */
    LISTS,
    /**
     * 1.1: a dated reminder ("remind me to … on the 20th", or an alarm offered as one): an event with an alert, always on
     * add_event's card, which a yes may answer, whatever Settings › Actions says for new events.
     */
    REMINDER,
    /**
     * 1.4, Robot Lists (lists-plan.md §8.2, D6; LS4): add_to_list with items that aren't all runs of your own words this turn,
     * a conversation holding content, or a list it would make: always a card ("Add to Shopping" and the items), answered by a
     * tap, whatever Safety cards says.
     */
    LIST_SUGGESTED,
    /**
     * Skills connections (C4, plan §5.4): a connection step's card. Its own rule shows it when Robot's model picked one of
     * its values from your list; a spoken yes may answer it only as D14 allows (the step's action says when not:
     * Action.tapOnly).
     */
    CONNECTION,
    /** The first call to a connection's host (D13): Allow for this connection, Just this time or Cancel, answered by a tap. */
    CONNECTION_FIRST,
    /**
     * A connection step that locks, unlocks or opens, deletes or can spend money, or that sends a value Robot's model wrote or
     * Robot read from an answer or the phone (the brief's rule, design §3.5): answered by a tap.
     */
    CONNECTION_TAP,
}

/** The one-time line after updating to 0.4.0 ([RobotSettings.safetyNotice]); tapping it opens Settings › Safety & privacy. */
object SafetyNotice {
    /** The line, in words without a language yet (1.1). */
    val text: Phrase get() = TurnStrings.safetyNotice("page" to UiStrings.inSettings(UiStrings.safety))

    val TEXT: String get() = text.en()
}

/** What Robot may do while the phone is locked, as the panel and the model are told. */
object LockScreen {
    /** Questions always; actions only those in Settings › Safety & privacy › "Works on the lock screen". */
    val DEFAULT: Set<ToolName> = setOf(ToolName.SET_TIMER, ToolName.SET_ALARM)

    /** The actions that may be allowed there (Robot's own internal tool never is). */
    val CHOICES: List<ToolName> get() = ToolName.entries.filter { !it.internal }

    /** "questions, timers and alarms" (the panel's status line), "questions only"; in [l] (1.1: the menus' language). */
    fun allowed(tools: Set<ToolName>, l: Langs = Langs.EN): String {
        val names = CHOICES.filter { it in tools }.map { lower(it, l) }
        if (names.isEmpty()) return TurnStrings.lockQuestionsOnly().render(l)
        return Fmt.list(listOf(TurnStrings.lockQuestions().render(l)) + names, ListKind.AND, l.say)
    }

    /** The empty panel's headline on the lock screen, in [l] (1.1: the menus' language). */
    fun headline(tools: Set<ToolName>, l: Langs = Langs.EN): String = when {
        tools == DEFAULT -> TurnStrings.lockAskOrTimer().render(l)
        tools.isEmpty() -> TurnStrings.lockAsk().render(l)
        else -> TurnStrings.lockAskOrUse("list" to CHOICES.filter { it in tools }.joinToString(", ") { lower(it, l) }).render(l)
    }

    /** A tool's title inside a sentence: "timers", « minuteries » (its first letter; a brand name keeps its capitals). */
    private fun lower(t: ToolName, l: Langs): String = t.titleText.render(l).replaceFirstChar { it.lowercase(Locale.ROOT) }

    /**
     * The system prompt's line while locked. The default set keeps the exact words Robot always used (the prompt's tokens
     * are counted and cached); another set names its actions. The model's words: English.
     */
    fun promptLine(tools: Set<ToolName>): String = when {
        tools == DEFAULT -> " The phone is locked: you can answer questions and set timers and alarms only." // l10n: not text (model prompt)
        tools.isEmpty() -> " The phone is locked: you can answer questions only." // l10n: not text (model prompt)
        else -> " The phone is locked: you can answer questions and use only these actions: " + // l10n: not text (model prompt)
            CHOICES.filter { it in tools }.joinToString(", ") { it.title.lowercase(Locale.ROOT) } + "."
    }
}

/**
 * A card answered in words (0.4.0, Settings › Safety & privacy › "Answer cards by voice"): while a card waits, a spoken
 * or typed "yes", "do it", "go ahead", "send it", "oui", "envoie" confirms it and "no", "cancel", "never mind", "non",
 * "annule" declines it ([TextCommand.cancelKind]'s words). Everything said must be used up, so "yes but at 5" or "send it
 * to Sam" is neither: the card keeps waiting for a tap.
 */
object CardAnswer {
    enum class Kind { YES, NO }

    /** The waiting card, as far as a spoken or typed answer goes ([Card.tapFor], [Card.choices], what its tap sends). */
    data class Waiting(val choices: Int = 0, val tapFor: AskWhy? = null, val personal: Boolean = false, val confirm: String? = null,
        /** 0.9: the card's own words for why a tap is needed (a Termux command's: "This command deletes files…"). */
        val say: String? = null)

    /** What an answer does: decline, confirm, take the card's only choice, or say why a tap is needed ([Reply.say]). */
    enum class Does { DECLINE, CONFIRM, CHOOSE_ONLY, TAP }
    /** [text]: 1.1, [say] in words without a language yet (Robot says it in the reply language). */
    data class Reply(val does: Does, val say: String? = null) {
        var text: Phrase? = say?.let(Phrase::plain)
            private set

        constructor(does: Does, text: Phrase) : this(does, text.en()) {
            this.text = text
        }
    }

    val PROMPT: String get() = TurnStrings.sayYesOrNo().en()
    val TAP_ONE: String get() = TurnStrings.tapOne().en()
    val TAP_LEARNED: String get() = TurnStrings.tapLearned().en()
    val TAP_UNSURE: String get() = TurnStrings.tapUnsure().en()
    val TAP_ONLINE: String get() = tapOnline().en()
    val TAP_SEARCH: String get() = TurnStrings.tapSearch().en()

    /** The first-use card's three buttons, by the names the card shows (the menus' language). */
    private fun tapOnline(): Phrase = TurnStrings.tapOnline("always" to UiLabel(UiStrings.allowAlways), "once" to UiLabel(InfoStrings.justThisTime),
        "no" to UiLabel(InfoStrings.no))

    /**
     * Why a card needs a tap, whatever is said ([Card.tapFor]): a name learned from a Cheogram notification (whoever sent
     * it chose it), not being sure who or which (several people, a near match, a number or address the model wrote, a
     * loose app name), or going online for the first time. Null: a yes may answer it.
     */
    fun tapFor(why: Set<AskWhy>): AskWhy? = listOf(AskWhy.MESSAGE, AskWhy.LEARNED, AskWhy.WHO, AskWhy.ONLINE, AskWhy.SEARCH_PERSONAL, AskWhy.FROM_CONTENT,
        AskWhy.COMMAND, AskWhy.LIST_SUGGESTED, AskWhy.CONNECTION_FIRST, AskWhy.CONNECTION_TAP).firstOrNull { it in why }

    /** What Robot says when a yes can't answer a card that needs a tap for [why]. */
    fun tapWords(why: AskWhy): String = tapText(why).en()

    /** [tapWords] in words without a language yet (1.1). */
    fun tapText(why: AskWhy): Phrase = when (why) {
        AskWhy.LEARNED -> TurnStrings.tapLearned()
        AskWhy.WHO -> TurnStrings.tapUnsure()
        AskWhy.ONLINE -> tapOnline()
        AskWhy.MESSAGE -> app.heyrobot.core.messages.MessageQuarantine.cardLineText()
        AskWhy.SEARCH_PERSONAL -> TurnStrings.tapSearch()
        AskWhy.FROM_CONTENT -> TurnStrings.tapFromContent("run" to UiLabel(UiStrings.run))
        AskWhy.COMMAND -> TurnStrings.tapCommand("run" to UiLabel(UiStrings.run))
        AskWhy.FILES -> TurnStrings.tapFiles()
        AskWhy.LIST_SUGGESTED -> app.heyrobot.core.i18n.ListsStrings.tapSuggested()
        // Skills connections (C4): the first-use card's buttons, and a step's own Run.
        AskWhy.CONNECTION_FIRST -> app.heyrobot.core.i18n.ConnStrings.tapFirst("allow" to UiLabel(app.heyrobot.core.i18n.ConnStrings.allow),
            "once" to UiLabel(InfoStrings.justThisTime))
        AskWhy.CONNECTION_TAP, AskWhy.CONNECTION -> app.heyrobot.core.i18n.ConnStrings.tapStep()
        AskWhy.SHARED -> TurnStrings.tapShared()
        AskWhy.LISTS -> TurnStrings.tapLists()
        else -> TurnStrings.tapOne()
    }

    val TAP_FROM_CONTENT: String get() = tapText(AskWhy.FROM_CONTENT).en()
    val TAP_COMMAND: String get() = tapText(AskWhy.COMMAND).en()

    /** What Robot says when [card] starts waiting and replies are spoken: how it may be answered ("no" always works). */
    fun prompt(card: Waiting): String = promptText(card).en()

    /** [prompt] in words without a language yet (1.1). A card's own words ([Waiting.say]) are as the card has them. */
    fun promptText(card: Waiting): Phrase = when {
        card.tapFor != null -> TurnStrings.orSayNo("why" to (card.say?.let(Phrase::plain) ?: tapText(card.tapFor)))
        card.choices > 1 -> TurnStrings.tapOneOrNo()
        else -> TurnStrings.sayYesOrNo()
    }

    /**
     * What [text] does to the waiting [card]: null when it isn't a plain yes or no ([of]), or it was [spoken] with
     * "Answer cards by voice" off ([voiceCards]; a typed answer still works then). A no always declines. A yes confirms,
     * except a card that needs a tap ([Waiting.tapFor]), one with several choices, or one whose tap sends personal content
     * to a helper unless "Voice yes can send personal content" ([voiceYesPersonal]); a card with one choice takes it.
     */
    fun reply(text: String, card: Waiting, voiceCards: Boolean, voiceYesPersonal: Boolean, spoken: Boolean, wakePhrases: List<String> = emptyList()): Reply? {
        if (spoken && !voiceCards) return null
        val kind = of(text, wakePhrases) ?: return null
        return when {
            kind == Kind.NO -> Reply(Does.DECLINE)
            card.tapFor != null -> Reply(Does.TAP, card.say?.let(Phrase::plain) ?: tapText(card.tapFor))
            card.choices > 1 -> Reply(Does.TAP, TurnStrings.tapOne())
            card.personal && !voiceYesPersonal -> Reply(Does.TAP,
                card.confirm?.let { TurnStrings.tapToShare("button" to it) } ?: TurnStrings.tapButtonToShare())
            card.choices == 1 -> Reply(Does.CHOOSE_ONLY)
            else -> Reply(Does.CONFIRM)
        }
    }

    private val YES = phrases(
        "yes", "yeah", "yep", "yup", "sure", "ok", "okay", "do it", "do that", "go ahead", "go for it", "go", "send it", "send", "send that",
        "confirm", "confirmed", "absolutely", "definitely", "of course", "please do", "yes please", "sounds good", "right", "correct",
        "oui", "ouais", "daccord", "vas y", "allez y", "allez", "envoie", "envoie le", "envoie la", "envoyer", "fais le", "fais ca", "cest bon",
        "bien sur", "parfait", "exactement", "confirme",
    )
    /** Allowed around the yes: the wake phrase (heard whole while Robot waits), politeness, "it", "now". */
    private val AROUND = phrases(
        "hey robot", "hi robot", "ok robot", "okay robot", "robot", "um", "uh", "euh", "hmm", "please", "thanks", "thank you", "merci",
        "sil te plait", "sil vous plait", "it", "that", "now", "then", "alors", "maintenant", "oh", "well", "yes", "oui",
    )
    private const val MAX_WORDS = 8

    private fun phrases(vararg p: String): List<List<String>> = p.map { it.split(' ') }

    private fun at(w: List<String>, i: Int, list: List<List<String>>): List<String>? =
        list.filter { p -> i + p.size <= w.size && p.indices.all { w[i + it] == p[it] } }.maxByOrNull { it.size }

    /** fix-143-tim-d (check-fix-143-tim-c High 1, the medium): a yes in everyday words leads ("yeah that's fine", « ouais,
     *  envoie-lui »), a half-heard one too ("yeh", "yess"); a pause ("wait", « attends »); words asking about the card. */
    private val YES_LEAD = phrases("yes", "yeah", "yep", "yup", "yea", "sure", "ok", "okay", "perfect", "great", "fine", "absolutely",
        "definitely", "of course", "correct", "sounds good", "thats fine", "thats good", "thats right", "thats ok", "thats okay",
        "oui", "ouais", "daccord", "parfait", "exactement", "bien sur", "cest bon", "cest ca", "cest parfait", "dac")
    private val HALF_YES = Regex("y(e+s+|e+a*h+|e+a+|a+h+|e+p+|u+p+)|oui+|ouai+s*")
    private val HOLD = phrases("wait", "hold on", "hang on", "one sec", "one second", "a sec", "a second", "just a sec", "just a second",
        "attends", "attendez", "une seconde", "un instant", "une minute")
    private val ABOUT = phrases("repeat", "read it", "read that", "read the message", "read the text", "say that", "relis", // l10n: not text
        "relire", "repete", "repeter", "come again", "redis", "redire") // l10n: not text
    /** fix-143-tim-i (check-fix-143-tim-h 2): "read me", « lis-moi », « lis-le » ask about the card only with nothing after them but
     *  words about it ([onlyCard]: "Read me the message", "Read me what you wrote", « Lis-le-moi »); "Read me the news" is an ask. */
    private val READ = phrases("read me", "lis moi", "lis le") // l10n: not text
    /** fix-143-tim-h: "again"/« encore » with a word for hearing it ("Tell me again", "Say it again in French"). */
    private val AGAIN = setOf("again", "encore") // l10n: not text
    private val HEAR = phrases("say", "said", "read", "tell", "repeat", "come", "dit", "redis", "relis") // l10n: not text
    /** fix-143-tim-i (check-fix-143-tim-h 1, 3 and 4): a who or what question asks about the card when the card is the thing it
     *  asks about: one of its words is in [CARD] and every other is a question word or in [BARE] ("Who's this for?", « À qui ? »,
     *  "What's that again?", « T'as dit quoi ? »). Any other word is the thing asked about ("Who sang that song?", "What time is it
     *  again?", "What should I write in a birthday card?"), so no list of single words decides it. */
    private val QUESTION = setOf("who", "whos", "whom", "qui", "what", "whats", "quoi", "quest") // l10n: not text
    /** The card, saying, writing or sending it, and to or for whom: "it", "that", "this", the message, the text, « ça », « c'est ». */
    private val CARD = setOf("it", "that", "thats", "this", "message", "text", "texto", "number", "numero", "ca", "cest", "cetait", // l10n: not text
        "say", "said", "write", "wrote", "ecrit", "dit", "send", "sent", "sending", "texting", "envoies", "lenvoies", "to", "for", "pour", "a", // l10n: not text
        "il", "elle", "quil") // l10n: not text
    /** fix-143-tim-k (check-fix-143-tim-j 2): "read me" asks about the card with a [CARD] word after it other than these ("Read me
     *  what you're sending", "Read me what it says"; "Read me a story", "Read me the weather for tomorrow" don't), or a [DRAFT] word. */
    private val TO = setOf("to", "for", "pour", "a") // l10n: not text
    private val DRAFT = setOf("draft", "reply", "written", "brouillon", "reponse", "envoyer") // l10n: not text
    /** Words with no thing of their own: be, do, you, I, the, again, back, « tu », « as », « j'ai », « déjà ». Not "me" ("Who sent me…"). */
    private val BARE = setOf("is", "was", "are", "am", "did", "does", "do", "you", "i", "the", "again", "back", "exactly", "please", // l10n: not text
        "sorry", "tu", "as", "tas", "jai", "ai", "ce", "que", "le", "la", "moi", "encore", "deja", "est", "etait", "just", "going", "being", // l10n: not text
        "now", "youre", "im", "youve") // l10n: not text
    /** fix-143-tim-i (check-fix-143-tim-h 1): after a lone word, besides [AROUND]'s ("Again, please?", « Encore une fois ? »). */
    private val AFTER_LONE = phrases("une fois", "deja", "exactly") // l10n: not text

    /** fix-143-tim-e (check-fix-143-tim-d 1): after a yes or a pause, the words that start another ask ("OK, set another…",
     *  "Right, what time is it?", « D'accord, quelle heure est-il ? »). Not "send", "call" or « envoie »: a yes to the card leads with them. */
    private val ASK = phrases("what", "whats", "how", "hows", "when", "whens", "where", "wheres", "why", "which", "who", "whos", // l10n: not text
        "set", "remind", "play", "open", "turn", "show", "tell me", "start", "add", "put", "check", "find", "search", "look up", "read", // l10n: not text
        "go back", "back", "take", "make", "give me", "is it", "is there", "are there", "do i", "do you", "can you", "could you", // l10n: not text
        "would you", "will you", "timer", "alarm", "quelle", "quel", "quels", "quelles", "quand", "comment", "combien", "ou", // l10n: not text
        "pourquoi", "quest", "quoi", "mets", "joue", "ouvre", "montre", "lance", "demarre", "ajoute", "rappelle moi", "dis moi", // l10n: not text
        "est ce que", "minuteur", "minuterie", "alarme") // l10n: not text
    /** fix-143-tim-g (check-fix-143-tim-f 1): the words of another ask, so a question with an [ABOUT] word is about the card
     *  unless one is there: [ASK]'s verbs and nouns, its question words a card question never uses, "calling", "texting me",
     *  "sending me" ("Who's calling?", "Remind me again at 5", "Combien de temps encore ?"); a number too. */
    private val OTHER = phrases("set", "remind", "play", "open", "turn", "show", "start", "add", "put", "check", "find", "search", // l10n: not text
        "look up", "go back", "take", "make", "give me", "timer", "alarm", "mets", "joue", "ouvre", "montre", "lance", "demarre", // l10n: not text
        "ajoute", "rappelle moi", "minuteur", "minuterie", "alarme", "how", "hows", "when", "whens", "where", "wheres", "why", // l10n: not text
        "which", "quelle", "quel", "quels", "quelles", "quand", "combien", "pourquoi", "calling", "appelle", "texting me", // l10n: not text
        "sending me", "mappelle", "called", "texted") // l10n: not text

    /** fix-143-tim-f (check-fix-143-tim-e 2): a question word alone after a yes or a pause asks about the card ("Wait, what?"). */
    private val LONE = setOf("what", "whats", "how", "hows", "why", "which", "quoi", "comment", "pourquoi", "hein", // l10n: not text
        "sorry", "pardon", "huh", "who", "whos", "qui", "again", "encore") // l10n: not text

    /** fix-143-tim-c (TIM-3): [text] while a card waits is a new ask, not its answer; the panel declines the card and asks it
     *  right after, so a card left waiting never blocks every later ask. fix-143-tim-d: a yes in everyday words, a pause, filler
     *  alone or a question about the card leave it waiting. fix-143-tim-e (check-fix-143-tim-d 1): a yes or a pause leads a new
     *  ask too ("OK, set another…"): after one, a word of [ASK] makes it one; and a question is about the card ([aboutCard]) unless a
     *  word of another ask is in it ("Who's calling?", "Remind me again at 5" are new asks). */
    /** fix-143-tim-k (check-fix-143-tim-j 1): [cardWords], the card's own words (its contact's name), count as [CARD] words. */
    fun newAsk(text: String, wakePhrases: List<String> = emptyList(), cardWords: List<String> = emptyList()): Boolean {
        if (text.isBlank() || of(text, wakePhrases) != null) return false
        val w = HelperRouter.plain(TextCommand.stripWake(text, wakePhrases, loose = true)).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        var i = 0
        var led = false
        while (i < w.size) {
            val lead = at(w, i, YES_LEAD) ?: at(w, i, YES) ?: at(w, i, HOLD) ?: w[i].takeIf { HALF_YES.matches(it) }?.let { listOf(it) }
            val f = at(w, i, AROUND)
            when {
                lead != null && lead.size >= (f?.size ?: 0) -> { led = true; i += lead.size }
                f != null -> i += f.size
                else -> break
            }
        }
        if (i == w.size) return false
        // fix-143-tim-j (check-fix-143-tim-i 5), fix-143-tim-k (check-fix-143-tim-j 4): the name wherever it stands ("What did you
        // say, Robot?", "What did you say, Robot, please?") isn't what a question asks about.
        val names = (wakePhrases + NAME).map(::words).filter { it.isNotEmpty() }.sortedByDescending { it.size }
        val q = ArrayList<String>(w.size - i)
        var k = i
        while (k < w.size) names.firstOrNull { k + it.size <= w.size && w.subList(k, k + it.size) == it }?.let { k += it.size } ?: run { q += w[k++] }
        if (aboutCard(q, cardWords.flatMap(::words).toSet())) return false
        // fix-143-tim-g (check-fix-143-tim-f 2): a lone word ("What?", "Sorry, what?", « Pardon ? »), alone or after filler, waits too;
        // fix-143-tim-i (check-fix-143-tim-h 1): with filler after it too ("Again, please?", « Encore une fois ? »).
        var j = i
        var lone = false
        while (j < w.size) {
            val f = at(w, j, AROUND) ?: at(w, j, AFTER_LONE)
            when {
                w[j] in LONE -> { lone = true; j++ }
                f != null -> j += f.size
                else -> break
            }
        }
        if (lone && j == w.size) return false
        return !led || at(w, i, ASK) != null
    }

    /** The words of [w] from [from] ask about the card: an [ABOUT] word, [READ] with only card words after it, [AGAIN] with a [HEAR]
     *  word, or a who or what question about the card ([QUESTION], [CARD], [BARE]), and no word of another ask ([OTHER], a number). fix-143-tim-g (check-fix-143-tim-f 1): a rule, not a
     *  list of the words around it. fix-143-tim-h (check-fix-143-tim-g 1): "who", "again", « qui », « dit » alone in a question don't. */
    private fun aboutCard(w: List<String>, named: Set<String>): Boolean {
        val r = said(w)
        if (r.indices.any { at(r, it, OTHER) != null } || r.any { x -> x.any(Char::isDigit) }) return false
        fun has(list: List<List<String>>) = r.indices.any { at(r, it, list) != null }
        fun card(x: String) = x in CARD || x in named
        fun onlyCard(s: List<String>) = s.all { card(it) || it in BARE || it in QUESTION }
        val afterRead = r.indices.firstNotNullOfOrNull { k -> at(r, k, READ)?.let { r.subList(k + it.size, r.size) } }
        return has(ABOUT) || (afterRead != null && (onlyCard(afterRead) || afterRead.any { (card(it) && it !in TO) || it in DRAFT })) || (r.any { it in AGAIN } && has(HEAR)) ||
            (r.any { it in QUESTION } && r.any(::card) && onlyCard(r))
    }

    private fun words(s: String) = HelperRouter.plain(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private val NAME = listOf("robot", "hey robot") // l10n: not text

    /** fix-143-tim-j (check-fix-143-tim-i 4 and 5): « viens de dire » is "said" (« dit »); « est-ce » without « que » is "it"
     *  (« c'est »: « Qui est-ce ? »), while « Qui est-ce que… » and « Qui est-ce qui a gagné ? » keep their words (fix-143-tim-k). */
    private fun said(r: List<String>): List<String> {
        val o = ArrayList<String>(r.size)
        var k = 0
        while (k < r.size) when {
            r.subList(k, minOf(k + 3, r.size)) == listOf("viens", "de", "dire") -> { o += "dit"; k += 3 } // l10n: not text
            r[k] == "est" && r.getOrNull(k + 1) == "ce" && r.getOrNull(k + 2) != "que" && r.getOrNull(k + 2) != "qui" -> { o += "cest"; k += 2 } // l10n: not text
            else -> { o += r[k]; k++ }
        }
        return o
    }

    /** [text] answers the waiting card, or null (it isn't a plain yes or no). [wakePhrases]: yours, said in front. */
    fun of(text: String, wakePhrases: List<String> = emptyList()): Kind? {
        if (text.isBlank()) return null
        if (TextCommand.cancelKind(text, wakePhrases) != null) return Kind.NO
        val w = HelperRouter.plain(TextCommand.stripWake(text, wakePhrases, loose = true)).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (w.isEmpty() || w.size > MAX_WORDS) return null
        var i = 0
        var yes = false
        while (i < w.size) {
            val y = at(w, i, YES)
            val f = at(w, i, AROUND)
            when {
                y != null && y.size >= (f?.size ?: 0) -> { yes = true; i += y.size }
                f != null -> i += f.size
                else -> return null
            }
        }
        return if (yes) Kind.YES else null
    }
}
