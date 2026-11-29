// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import java.util.Locale

// Pure. The tool schemas are part of every prompt (about 4,200 tokens of context in all), so a conversation is told
// only about the tool groups its questions need (docs/phase-2.md "Fitting the tools"). The router reads the words of
// a question; a conversation keeps the union of every group it has used, so groups are only ever added, and adding
// one rebuilds the conversation once through the existing rebuild path (:brain sees a different tool list).

enum class ToolGroup {
    /** Timer, alarm, open app, the two maps tools, flashlight: always described. */
    CORE,
    PEOPLE,
    NOTES,
    CALENDAR,
    /** The weather (0.4.0): described only when a question speaks of it. */
    WEATHER,
    /** The phone's storage, battery and memory (0.4.0). */
    PHONE,
    /** 0.7: remember and forget, described only with Memory on (Settings › Memory) and words that call for them. */
    MEMORY,
    /** Web search (0.9): described only when the words call for it (core web WebRouter) and web search is on. */
    WEB,
    /** 0.9: Termux (TermuxRouter's words), described only while Settings › Termux is on. */
    TERMUX,
    /**
     * 1.1, Skills phase B: your own skills, at most 3, found for a question's words (core skills SkillSelect). No ToolName
     * is in it: its tools are the skills' specs (BrainMsg.Generate.skills), and it gives way after Termux and web search.
     */
    SKILLS,
    /**
     * 1.4, Robot Files (files-1.4-plan.md §5.1, D7): find_files and read_file, described only while Robot Files is on and
     * the phone unlocked, with no phone lock, for words about your files. Appended last: ToolBudget.OPTIONAL's "the rest"
     * runs in reverse, so it is the first of them to give way after memory's tools.
     */
    FILES,
    /**
     * Skills connections (C4): a skill's steps that reach your connections and apps (ToolName.CONNECTION, HAND_OFF). Never
     * described to a model, so never a group a conversation uses (ToolRouter.used) or one that gives way (ToolBudget).
     */
    CONNECTIONS,
    /**
     * 1.4, Robot Lists (lists-plan.md §8.2, D6; job LS4): add_to_list, described only while Lists is on and the phone
     * unlocked, with no phone lock, for words about your lists. While Lists is on, "list" and « liste » are its words, not
     * NOTES' ([route]'s lists). Appended last: the first of "the rest" to give way (ToolBudget.OPTIONAL runs it in reverse).
     */
    LISTS,
    /**
     * The everyday set's sums (everyday-set-plan.md §4.4, D8): calculate, described only when a question has number words
     * beside an operator ("3 times 45", "18%", « 12 fois 7 », "convert"), never with a dose's words. Appended last: the first of
     * "the rest" to give way (ToolBudget), and it costs about one line.
     */
    SUMS,
    /**
     * 1.5, Robot to Robot (robot-to-robot-plan.md §4.3; job L7): ask_robot, described only while Robot to Robot is on with
     * someone paired and the phone unlocked, for words naming someone's Robot ("Sam's robot", « le robot de Sam »). Your own
     * words to another Robot go through LinkRouter first, without the model.
     */
    LINK,
}

object ToolRouter {
    /**
     * English plus the obvious French words. Single words also match their plain endings (texts, texting, notes).
     * A word too many only costs tokens; a word too few costs a turn in which the model can't do what was asked.
     */
    private val PEOPLE = setOf("text", "message", "tell", "reply", "email", "mail", "write to", "number", "contact", "phone",
        "sms", "e mail", "texto", "courriel", "telephone", "write", "cell", "mobile", "msg", "dm", "ping", "reach", "address",
        "ecris", "ecrire", "dis a", "dire a")
    private val NOTES = setOf("note", "remember", "write down", "list", "jot", "liste", "save", "remind", "reminder", "rappelle", "rappelez moi", "me rappeler",
        "fais moi penser", "faites moi penser", "me faire penser")
    private val CALENDAR = setOf("calendar", "event", "appointment", "meeting", "schedule", "agenda", "busy", "free", "today",
        "tomorrow", "tonight", "weekend", "week", "morning", "afternoon", "evening", "coming up", "remind", "reminder",
        "rendez vous", "rdv", "calendrier", "reunion", "demain", "aujourdhui", "rappelle",
        // polish-rem-1 (R-1.3): vous forms and questions (« Rappelez-moi », « Pouvez-vous me rappeler », « Faites-moi penser »).
        "rappelez moi", "me rappeler", "fais moi penser", "faites moi penser", "me faire penser",
        // 1.1 (phone, 22 Oct): « Ajoute un film ce soir de 22 h à 1 h » named no day, so add_event wasn't described and the
        // model set a timer. French's parts of the day and week, and noon and midnight in both languages.
        "soir", "soiree", "ce soir", "cette nuit", "matin", "matinee", "apres midi", "avant midi", "midi", "minuit", "noon", "midnight",
        "semaine", "fin de semaine", "evenement") + WEEKDAYS + MONTHS + JOURS
    private val WEEKDAYS get() = setOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
    private val JOURS get() = setOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
    /** Not "march" or "may": they are everyday verbs as well. */
    private val MONTHS get() = setOf("january", "february", "april", "june", "july", "august", "september", "october", "november", "december")

    /** The weather, English and French ("will it rain", "cloud cover tomorrow", "quel temps", "météo"). */
    private val WEATHER = setOf("weather", "forecast", "rain", "rainy", "snow", "snowy", "temperature", "cloud", "cloudy", "cloud cover",
        "wind", "windy", "umbrella", "sunny", "storm", "stormy", "thunder", "thunderstorm", "hail", "fog", "foggy", "drizzle", "sleet",
        "frost", "freezing", "humid", "humidity", "degree", "degrees", "hot", "cold", "warm", "chilly", "heat", "heatwave", "uv",
        "sunglasses", "outside", "nice out", "the high", "the low", "jacket", "coat", "sunscreen", "chaud", "froid", "chaleur",
        "canicule", "dehors", "frais",
        "meteo", "pluie", "pleuvoir", "pleut", "neige", "neiger", "nuage", "nuageux", "vent", "venteux",
        "parapluie", "soleil", "ensoleille", "orage", "brouillard", "grele", "gel", "degres", "quel temps", "previsions", "manteau")

    /** The phone itself: storage, battery, memory, and freeing them ("free up space", "libérer de la place"). */
    private val PHONE = setOf("storage", "space", "free up", "clean up", "memory", "ram", "battery", "charge", "disk", "gigabytes", "gb",
        "megabytes", "cache", "phone status", "pick up my phone", "picked up my phone", "pickups", "unlocked my phone", "pris mon telephone", "running out", "taking up", "stockage", "espace", "memoire", "batterie", "liberer", "libere",
        "de la place", "nettoyer", "nettoie", "delete", "biggest", "largest", "force stop", "kill", "plein", "pleine", "supprime",
        "supprimer", "efface", "effacer", "plus grosses", "plus gros")
    /**
     * fix-143-lows-e: "delete Robot test" (an event's name), "delete Robot notes", « supprime Robot test »: the rule below,
     * so the delete words alone don't make it the phone's.
     */
    private const val DEL = "(?:delete|deletes|deleted|deleting|supprime|supprimes|supprimer|supprimez|efface|effaces|effacer|effacez)" // l10n: not text (pattern)
    private const val OWN = "(?:cache|caches|app|apps|application|appli|data|donnees|files|fichiers|storage|stockage|memory|memoire|stuff|junk|temp|temporary)" // l10n: not text (pattern)
    // fix-143-lows-e, the rule in one line: PHONE's delete words go when the words after the delete verb name Robot and one
    // of its notes, lists, events, reminders or tests ("delete the last Robot note", « supprime la note de Robot »), and nothing that is stored
    // (Robot's cache, app or data, photos, videos, downloads, models, voices) and no second thing ("and", « et », "or").
    private val THING = Regex("(?:notes?|lists?|listes?|events?|evenements?|reminders?|rappels?|tests?)") // l10n: not text (pattern)
    // fix-lows-143 (review-fix-143-lows-e): free_storage's photo and video names (pics, clips, recordings), and audio or vocale
    // as "voice note" is; "everything" / « tout » only when no note, list or event comes after it.
    // fix-lows-143-b (review-fix-lows-143, 5): "except" / « sauf » keeps the storage card, which deletes nothing on its own.
    // fix-lows-143-c (review-fix-lows-143-b, 3): besides, apart (from), hormis too, and "other" only before "than" (below).
    private val STORED = Regex("(?:$OWN|and|et|or|ou|but|except|besides|apart|sauf|excepte|hormis|room|photos?|pictures?|pics?|images?|videos?|vids?|clips?|movies?|films?|selfies?|" + // l10n: not text (pattern)
        "screenshots?|shots?|captures?|recordings?|enregistrements?|apks?|audio|vocales?|" + // l10n: not text (pattern)
        "downloads?|telechargements?|models?|modeles?|voices?|voix|music|musique)") // l10n: not text (pattern)
    private val ALL = setOf("everything", "tout") // l10n: not text (heard words)
    private val DEL_WORD = Regex(DEL)
    private fun deletesRobotThing(words: List<String>): Boolean {
        val rest = words.dropWhile { !it.matches(DEL_WORD) }.drop(1)
        // fix-lows-143-b (review-fix-lows-143, 4): « tout de suite » is "now", not "everything".
        val all = rest.indices.firstOrNull { rest[it] in ALL && !(rest.getOrNull(it + 1) == "de" && rest.getOrNull(it + 2) == "suite") } ?: -1 // l10n: not text (heard words)
        if (all >= 0 && rest.drop(all + 1).none { it.matches(THING) }) return false
        return rest.any { it == "robot" || it == "robots" } && rest.any { it.matches(THING) } && rest.none { it.matches(STORED) } && // l10n: not text (heard words)
            rest.indices.none { rest[it] == "other" && rest.getOrNull(it + 1) == "than" } // l10n: not text (heard words)
    }
    private val DELETE = setOf("delete", "supprime", "supprimer", "efface", "effacer")
    /** 0.7, what you ask Robot to keep about you or drop ("remember that …", "souviens-toi", "oublie ça"). */
    private val MEMORY = setOf("remember", "forget", "know about me", "keep in mind", "memorize", "memorise", "souviens", "rappelle toi",
        "retiens", "oublie", "garde en memoire", "sais sur moi")
    /**
     * 1.4, Robot Files (files-1.4-plan.md §5.1): your files by their kinds' words, and "my files". A word too many only costs
     * the two tools' tokens; the tools exist only while Robot Files is on and the phone unlocked ([tools]' files).
     */
    private val FILES = setOf("receipt", "bill", "invoice", "statement", "document", "lease", "warranty", "contract", "slip", "tax slip",
        "my files", "my file", "robot files", "recu", "facture", "bail", "garantie", "contrat", "feuillet", "mes fichiers", "mon fichier",
        "fichiers de robot")
    /**
     * 1.4, Robot Lists (§8.2): your lists by their nouns and the default lists' words. NOTES keeps "list" and « liste » while
     * Lists is off ([route]'s lists), so those phrases reach add_note as before.
     */
    private val LISTS = setOf("list", "liste", "checklist", "groceries", "grocery", "to do", "todo", "epicerie", "a faire", "courses")
    /** NOTES' words for a list, which LISTS takes while Lists is on. */
    private val LIST_NOUNS = setOf("list", "liste")
    /** 1.5 L7: someone's Robot named, as said: "Sam's robot", "James' robot", « le robot de Sam », « le robot d'Ève ». */
    private val ROBOT_NAMED = Regex("""\b\p{L}+(?:'s|s') robots?\b|\brobots? (?:de |d')\p{L}""")
    private val NOT_ROBOT_NAMED = Regex("""\b(?:it's|that's|what's|there's|here's|he's|she's|who's|let's) robot\b""")
    private val ELISION = Regex("""\b([dljnsmtc]|qu)['’](?=\p{L})""")

    /** "Stop YouTube", "close Chrome", "arrête YouTube": a verb that may stop an app, then (not) one of these (0.4.0). */
    private val STOP_VERBS = setOf("stop", "close", "quit", "kill", "arrete", "arreter", "ferme", "fermer", "quitte")
    private val NOT_AN_APP = setOf("it", "that", "this", "talking", "listening", "reading", "speaking", "playing", "the", "a", "an", "me",
        "now", "please", "there", "here", "timer", "timers", "alarm", "alarms", "recording", "music", "le", "la", "les", "l", "ca", "cela",
        "de", "du", "des", "un", "une", "moi", "tout", "being", "doing", "worrying", "your", "my", "ton", "ta", "mon", "ma")

    /** "tell me a joke" is not about telling someone: "tell" counts only when it isn't followed by me or us. */
    private val NOT_PEOPLE = setOf("tell me", "tell us")
    /** "free up space" is about the phone, not about being free (0.4.0): "free" is a calendar word only otherwise. */
    private val NOT_CALENDAR = setOf("free up", "free space", "free memory", "free storage", "free ram")

    /** "let Sarah know", "let my sister know". */
    private val LET_KNOW = Regex("""\blet (?:\w+ ){1,3}know\b""")
    /**
     * A clock time ("3pm", "3 p.m.", "15:30", "15h", "15h30", and as the transcriber and French write it, « 22 h », « 9 h 30 »),
     * an ordinal day ("the 14th"), March or May with a day.
     */
    private val WHEN = Regex("""\d\s?[ap]\.?m\b|\d:\d\d|\b\d{1,2}h\d{0,2}\b|\b\d{1,2} h(?: ?\d{2})?\b|\b\d{1,2}(?:st|nd|rd|th)\b|\b(?:march|may) \d{1,2}\b|\b\d{1,2} (?:of )?(?:march|may)\b""")

    /**
     * The groups this question needs: always CORE, plus each group one of its words appears in. 1.4: [lists], Lists is on
     * (Settings › Lists): your lists' words route to LISTS, and "list" and « liste » no longer to NOTES.
     */
    fun route(question: String, lists: Boolean = false): Set<ToolGroup> {
        val words = words(question)
        val padded = " " + words.joinToString(" ") + " "
        val plain = Fold.plain(question)
        fun has(keys: Set<String>) = keys.any { k ->
            if (' ' in k) padded.contains(" $k ")
            else words.withIndex().any { (i, w) ->
                inflects(w, k) && !(k == "tell" && i + 1 < words.size && "tell ${words[i + 1]}" in NOT_PEOPLE) && // l10n: not text (heard words)
                    !(k == "free" && i + 1 < words.size && "free ${words[i + 1]}" in NOT_CALENDAR) // l10n: not text (heard words)
            }
        }
        return buildSet {
            add(ToolGroup.CORE)
            if (has(PEOPLE) || LET_KNOW.containsMatchIn(padded)) add(ToolGroup.PEOPLE)
            if (has(if (lists) NOTES - LIST_NOUNS else NOTES)) add(ToolGroup.NOTES)
            if (has(CALENDAR) || WHEN.containsMatchIn(plain)) add(ToolGroup.CALENDAR)
            if (has(WEATHER)) add(ToolGroup.WEATHER)
            if (has(if (deletesRobotThing(words)) PHONE - DELETE else PHONE) || stopsAnApp(words)) add(ToolGroup.PHONE)
            // "Remember to buy milk" stays a note (MemoryCommands.staysNote): memory's tools aren't described for it.
            if (has(MEMORY) && !app.heyrobot.core.memory.MemoryCommands.staysNote(question)) add(ToolGroup.MEMORY)
            if (app.heyrobot.core.web.WebRouter.wants(question)) add(ToolGroup.WEB)
            if (app.heyrobot.core.termux.TermuxRouter.calls(question)) add(ToolGroup.TERMUX)
            if (has(FILES)) add(ToolGroup.FILES)
            if (lists && has(LISTS)) add(ToolGroup.LISTS)
            if (sums(question)) add(ToolGroup.SUMS)
            if (ROBOT_NAMED.containsMatchIn(plain.replace('’', '\'')) && !NOT_ROBOT_NAMED.containsMatchIn(plain)) add(ToolGroup.LINK)
        }
    }

    /** A number word, as speech-to-text may write one, for [sums]. */
    private const val NUMBER_WORD = "(?:\\d+(?:[.,]\\d+)?|\\b(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|" +
        "fifty|hundred|thousand|un|une|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|onze|douze|quinze|vingt|trente|quarante|cinquante|cent|mille)\\b)"

    /**
     * Digits or number words beside an operator ("3 times 45", "350 / 7", "18 %", « 12 fois 7 », « 18 pour cent »). A minus or
     * a slash only between spaces: "2026-10-14", "514-555-0101" and "10/11" are a date and a number, not sums.
     */
    private val SUM_SIGNS = Regex(
        "$NUMBER_WORD(?:\\s*[+*×÷^x%]\\s*|\\s+[-/]\\s+|\\s+(?:times|fois|divided by|divise par|multiplied by|multiplie par|plus|minus|moins)\\s+)\\$?$NUMBER_WORD|" +
            "$NUMBER_WORD\\s*(?:%|percent\\b|pour ?cent\\b)")

    /** Words that ask for a sum by themselves. */
    private val SUM_WORDS = setOf("calculate", "calcule", "calculer", "convert", "convertis", "convertir", "percent", "percentage", "pourcentage", "square root",
        "racine carree", "power of", "puissance", "split", "tip", "pourboire")

    /**
     * Never with a dose's words (§4.6): a medicine, a pill, milligrams, micrograms, IU, cc, a dose. Sums leave dose questions to the
     * model as before, and calculate isn't even described for them.
     */
    private val DOSE = setOf("mg", "mcg", "milligram", "milligrams", "milligramme", "milligrammes", "microgram", "micrograms", "ug", "iu", "cc", "dose",
        "doses", "dosage", "posologie", "pill", "pills", "tablet", "tablets", "capsule", "capsules", "comprime", "comprimes", "pilule", "pilules", "medicine",
        "medication", "medicament", "medicaments", "ibuprofen", "ibuprofene", "acetaminophen", "acetaminophene", "tylenol", "advil", "motrin", "aspirin",
        "aspirine", "insulin", "insuline", "syrup", "sirop", "amoxicillin", "amoxicilline", "drops", "gouttes")

    /** 1.6, the everyday set: this question may need calculate ([ToolGroup.SUMS]). */
    fun sums(question: String): Boolean {
        val words = words(question)
        if (words.any { it in DOSE || it.endsWith("mg") && it.dropLast(2).all(Char::isDigit) }) return false
        val plain = Fold.plain(question)
        val padded = " " + words.joinToString(" ") + " "
        val hasDigit = plain.any(Char::isDigit)
        return SUM_SIGNS.containsMatchIn(plain) || SUM_WORDS.any { k -> (if (' ' in k) padded.contains(" $k ") else k in words) && (hasDigit || k !in setOf("split", "tip", "pourboire")) }
    }

    /**
     * The always-described tools, each by its own words (0.4.0, "Safety cards: When you didn't ask for it"): CORE is in
     * every route, so it can't say which of them the person asked for.
     */
    private val TIMER = setOf("timer", "countdown", "minuteur", "minuterie", "chrono", "chronometre")
    /** "Remind me in 20 minutes …": a timer is what the model may rightly set. */
    private val REMIND_IN = setOf("remind", "rappelle", "rappelez moi", "me rappeler")
    private val ALARM = setOf("alarm", "wake me", "wake up", "alarme", "reveil", "reveille", "reveiller")
    private val LIGHT = setOf("flashlight", "torch", "torchlight", "torche", "light", "lamp", "lampe", "lumiere", "flash") // plurals by inflects
    private val OPEN = setOf("open", "launch", "start", "ouvre", "ouvrir", "lance", "lancer", "demarre")
    private val OPEN_LEAD = setOf("please", "you", "to", "and", "then", "just", "now", "robot", "hey", "ok", "okay", "lets",
        "tu", "vous", "svp", "plait", "et", "puis", "alors", "pour", "peux", "veux")
    private val MAP = setOf("map", "maps", "directions", "direction", "navigate", "navigation", "route", "take me", "get to", "how do i get",
        "where is", "wheres", "find", "nearest", "closest", "near me", "nearby", "carte", "itineraire", "aller a", "emmene", "trouve",
        "plus proche", "pres de", "ou est")

    /**
     * The actions that write or leave the phone, each asked for only by a word that asks for it (the router's topic words
     * are too wide for this: "what does this message say?" routes to texting, "is it open today?" to the calendar).
     * Exact words, not their endings ("messages", "texts" and "emails" are things, not requests).
     */
    private val TEXT_ASK = setOf("text", "texto", "sms", "message", "msg", "dm", "tell", "reply", "ping", "send", "write to", "ecris", "ecrire",
        "envoie", "envoyer", "dis a", "dire a", "reponds", "repondre")
    private val EMAIL_ASK = setOf("email", "e mail", "mail", "courriel", "send", "reply", "write to", "ecris", "ecrire", "envoie", "envoyer",
        "reponds", "repondre")
    private val NOTE_ASK = setOf("note", "remember", "remind", "write down", "jot", "save", "take a note", "make a note", "retiens", "souviens",
        "rappelle", "enregistre", "sauvegarde", "prends note",
        "prends une note", "prends en note", "fais une note") // fix-phone-143-rc3-b (FU-5): « une » before « note » named a thing
    /** A new event: one of these, with the calendar's words ([route]'s CALENDAR: a day, a time, "calendar"). */
    private val EVENT_ASK = setOf("schedule", "book", "remind", "rappelle", "rappelez moi", "me rappeler", "fais moi penser", "faites moi penser",
        "me faire penser", "planifie", "reserve", "programme")
    /** "Add milk to my list", "put lunch on Friday": a note or an event, by the group the rest of the words name. */
    private val ADD = setOf("add", "put", "create", "make", "ajoute", "ajouter", "mets", "mettre", "cree", "creer")
    /** Freeing memory or storage: with the phone's words ([route]'s PHONE). */
    private val FREE_ASK = setOf("free up", "clean up", "clear", "delete", "remove", "kill", "force stop", "stop", "close", "quit", "unload",
        "liberer", "libere", "nettoie", "nettoyer", "supprime", "supprimer", "efface", "effacer", "vide", "vider", "ferme", "fermer", "arrete",
        "arreter", "quitte")
    /** 0.7: keeping something about you ([route]'s MEMORY): a memory the model proposes without these words is a card. */
    private val REMEMBER_ASK = setOf("remember", "keep in mind", "memorize", "memorise", "souviens", "rappelle toi", "retiens", "garde en memoire",
        "n oublie pas", "call me", "appelle moi", "i prefer", "je prefere")
    private val FORGET_ASK = setOf("forget", "oublie", "oublier")
    /** "Tell me a joke", "can you tell what this is": not about telling someone. */
    private val NOT_TOLD = setOf("me", "us", "what", "whether", "if", "how", "why", "who", "when", "where", "which", "the", "a", "apart")
    /**
     * Right before a word, these make it a thing named, not an action asked for: "this message", "the email", "my
     * calendar", "cette note". An action's word never follows one.
     */
    private val NAMING = setOf("this", "that", "these", "those", "the", "a", "an", "my", "your", "his", "her", "their", "our", "its", "any",
        "new", "last", "latest", "ce", "cet", "cette", "ces", "le", "la", "les", "l", "un", "une", "mon", "ma", "mes", "ton", "ta", "tes", "son",
        "sa", "ses", "notre", "nos", "votre", "vos", "leur", "leurs", "du", "des", "de", "d")

    /**
     * The actions the person asked for in their own words ([question]: what they typed or said this turn, never screen
     * text, a photo or what a tool found), for "Safety cards: When you didn't ask for it". Each always-described tool by
     * its own words; each action that writes or leaves the phone by a word that asks for it, never one that only names
     * a thing ([NAMING]); the read tools by their group's words ([route]): they only matter for the weather, which goes
     * online. A word missed here only shows a card; a word too many skips one, so the lists ask rather than guess.
     * Robot's own ask_claude never counts (it always shows its card).
     */
    fun asked(question: String, lists: Boolean = false): Set<ToolName> {
        val words = words(question)
        val padded = " " + words.joinToString(" ") + " "
        fun has(keys: Set<String>) = keys.any { k -> if (' ' in k) padded.contains(" $k ") else words.any { inflects(it, k) } }
        /** One of [keys] as a request: the word itself (no ending), not right after a word that names a thing. */
        fun asks(keys: Set<String>): Boolean = keys.any { k ->
            val n = k.split(' ')
            (0..words.size - n.size).any { i ->
                (0 until n.size).all { j -> words[i + j] == n[j] } && (i == 0 || words[i - 1] !in NAMING) &&
                    !(k == "tell" && i + 1 < words.size && words[i + 1] in NOT_TOLD)
            }
        }
        val groups = route(question, lists)
        return buildSet {
            if (has(TIMER) || has(REMIND_IN)) add(ToolName.SET_TIMER)
            if (has(ALARM)) add(ToolName.SET_ALARM)
            if (has(LIGHT)) add(ToolName.FLASHLIGHT)
            if (asksOpen(words)) add(ToolName.OPEN_APP)
            if (has(MAP)) { add(ToolName.MAPS_SEARCH); add(ToolName.MAPS_NAVIGATE) }
            if (asks(TEXT_ASK) || LET_KNOW.containsMatchIn(padded)) add(ToolName.SEND_TEXT)
            if (asks(EMAIL_ASK)) add(ToolName.DRAFT_EMAIL)
            if (asks(NOTE_ASK) || (asks(ADD) && ToolGroup.NOTES in groups)) add(ToolName.ADD_NOTE)
            if ((asks(EVENT_ASK) || asks(ADD)) && ToolGroup.CALENDAR in groups) add(ToolName.ADD_EVENT)
            if (asks(FREE_ASK) && ToolGroup.PHONE in groups) { add(ToolName.FREE_MEMORY); add(ToolName.FREE_STORAGE) }
            if (ToolGroup.MEMORY in groups && has(REMEMBER_ASK)) add(ToolName.REMEMBER)
            if (ToolGroup.MEMORY in groups && has(FORGET_ASK)) add(ToolName.FORGET)
            // 1.4: "add oat milk to my list" (the gate's own check of your words decides the card: lists-plan.md D6).
            if (asks(ADD) && ToolGroup.LISTS in groups) add(ToolName.ADD_TO_LIST)
            for (t in ToolName.entries) if (t.reads && t.group != ToolGroup.CORE && t.group in groups) add(t)
            remove(ToolName.ASK_HELPER)
        }
    }

    /**
     * L16: "open the camera", "please open Maps", "can you open Maps"; not "what time does the store open" or "when does the
     * game start tonight". The word itself with something after it, first or right after a word that only leads up to it.
     */
    private fun asksOpen(words: List<String>): Boolean = words.indices.any { i ->
        words[i] in OPEN && i + 1 < words.size && (i == 0 || words[i - 1] in OPEN_LEAD)
    }

    /**
     * 1.1 (phone, 22 Oct): your words ask for an event ("add a movie tonight", « planifie un appel ce soir »): a verb that
     * adds or schedules, not right after a word that names a thing, with the calendar's words ([route]). "Remind me" alone
     * isn't one: a reminder at a time may still be an alarm (AlarmWords).
     */
    fun asksEvent(question: String): Boolean {
        val words = words(question)
        val verbs = EVENT_ASK + ADD - REMIND
        return ToolGroup.CALENDAR in route(question) && words.withIndex().any { (i, w) -> w in verbs && (i == 0 || words[i - 1] !in NAMING) }
    }

    /** [asksEvent]'s words that aren't an event's by themselves. */
    private val REMIND = setOf("remind", "rappelle", "rappelez moi", "me rappeler", "fais moi penser", "faites moi penser", "me faire penser")

    /** "Stop YouTube", "close the Signal app", "arrête Chrome"; not "stop the timer", "stop talking" or "close the door". */
    private fun stopsAnApp(words: List<String>): Boolean = words.withIndex().any { (i, w) ->
        w in STOP_VERBS && i + 1 < words.size && (words[i + 1] !in NOT_AN_APP || words.drop(i + 1).any { it == "app" || it == "appli" || it == "application" })
    }

    /** The groups a saved conversation already used: its questions' words and the tools its answers ran. */
    fun used(turns: List<ChatTurn>, lists: Boolean = false): Set<ToolGroup> = buildSet {
        add(ToolGroup.CORE)
        for (t in turns) {
            if (t.role == TurnRole.USER) addAll(route(t.text, lists))
            // (A skill's connection step is never the model's: its group isn't one a conversation describes.)
            t.actions.forEach { if (it.tool.group != ToolGroup.CONNECTIONS) add(it.tool.group) }
        }
    }

    /**
     * The tools described for [groups], in a fixed order. Tools turned Off in settings are never described, nor
     * send_text when the texting app is Off. ask_claude only with [askHelper] (a helper on, escalation not Off:
     * HelperSettings.localTool). remember and forget only with [memory] (0.7: Settings › Memory's main switch); web_search only
     * with [web] (0.9: Settings › Web search on and set up); a Termux tool only when in [termux] (0.9: Settings › Termux on,
     * set up, and that tool on); browser_search only with [browser] (1.0: the question names a search engine or the browser).
     * 1.4: find_files and read_file only with [files] (Robot Files on, the phone unlocked, no phone lock); add_to_list only with
     * [lists] (Lists on, the phone unlocked, no phone lock). 1.5: ask_robot only with [link] (Robot to Robot on, someone paired,
     * the phone unlocked).
     */
    fun tools(groups: Set<ToolGroup>, settings: RobotSettings, askHelper: Boolean = false, memory: Boolean = false, web: Boolean = false,
        termux: Set<ToolName> = emptySet(), browser: Boolean = false, files: Boolean = false, lists: Boolean = false, link: Boolean = false): List<ToolName> = ToolName.entries.filter { t ->
        t.group in groups && t.forModel && settings.approval(t) != Approval.OFF && !(t == ToolName.SEND_TEXT && settings.textApp == TextApp.OFF) &&
            (t != ToolName.ASK_HELPER || askHelper) && (t.group != ToolGroup.MEMORY || memory) && (t != ToolName.WEB_SEARCH || web) && (!t.termux || t in termux) &&
            (t != ToolName.BROWSER_SEARCH || browser) && (t.group != ToolGroup.FILES || files) && (t.group != ToolGroup.LISTS || lists) && (t.group != ToolGroup.LINK || link)
    }

    /**
     * fix-everyday-c ("and tomorrow?" after "what's the weather", Pixel 8, 5 Nov 2026): a short follow-up names no tool of its
     * own, so the model's weather call counted as unasked and, with the forecast in the conversation, waited on a card. A
     * follow-up takes its subject from the turn before: its read tools ([ToolName.reads]: the weather, a search of your
     * notes) count as asked again. Nothing that writes or leaves for someone carries over: those need this turn's words.
     */
    fun asked(question: String, before: String?, lists: Boolean = false): Set<ToolName> {
        val now = asked(question, lists)
        if (before.isNullOrBlank() || !followUp(question)) return now
        return now + asked(before, lists).filter { it.reads }
    }

    /** "and tomorrow?", "what about Paris", « et demain ? », « pis pour samedi »: a few words that lean on the turn before. */
    fun followUp(question: String): Boolean {
        val w = words(question)
        if (w.isEmpty() || w.size > FOLLOW_MAX) return false
        val lead = w.take(2).joinToString(" ")
        return w[0] in FOLLOW_ONE || lead in FOLLOW_TWO
    }

    private const val FOLLOW_MAX = 6
    private val FOLLOW_ONE = setOf("and", "et", "pis", "puis")
    private val FOLLOW_TWO = setOf("what about", "how about", "what of", "same for", "and for", "quen est", "qu en", "pour demain", "et pour")

    /** "core.people" for the logs (a fixed identifier, never the question). */
    fun label(tools: Collection<ToolName>): String =
        ToolGroup.entries.filter { g -> tools.any { it.group == g } }.joinToString(".") { it.name.lowercase(Locale.ROOT) }.ifEmpty { "none" }

    private fun words(s: String): List<String> =
        Fold.plain(s)
            // French elision is two words ("d'espace", "l'appli"); "what's" and "aujourd'hui" stay one.
            .replace(ELISION, "$1 ")
            .replace("'", "").replace("’", "")
            .split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    /** text → texts, texted, texting; note → notes, noted; schedule → scheduled, scheduling. */
    private fun inflects(w: String, k: String): Boolean =
        w == k || w == k + "s" || w == k + "es" || w == k + "ed" || w == k + "d" || w == k + "ing" ||
            (k.endsWith("e") && w == k.dropLast(1) + "ing")
}
