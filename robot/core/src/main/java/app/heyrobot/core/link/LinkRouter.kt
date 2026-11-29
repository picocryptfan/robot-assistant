// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.Fold
import app.heyrobot.core.Read
import app.heyrobot.core.WhenParser
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.i18n.Phrase
import java.time.ZonedDateTime

// Pure. 1.5, Robot to Robot (robot-to-robot-plan.md §4.3, D15; job L7): your words to another Robot, in English and Québec French,
// heard without the model. The panel asks it after Robot Files' router and before hands-free (PanelController); it claims only a
// phrase that names someone's Robot ("ask Sam's robot …", « demande au robot de Sam … ») or a Robot to Robot verb with someone
// you're paired with ([paired] says who is), so "is the pool free Friday" or "plan a trip with Mom" (not paired) stays ordinary
// talk, and texting, notes, files, skills, routines, the web and hands-free keep their own words (LinkRouterTest's misfires).
//
//   Free/busy   "ask Sam's robot when Sam is free Friday evening", "is Sam free tomorrow", "when is Sam free next week";
//               « demande au robot de Sam s'il est libre vendredi soir », « est-ce que Sam est libre demain »,
//               « quand est-ce que Sam est libre »
//   A plan      "propose dinner with Sam Friday at 7 or Saturday at 6", "invite Sam to lunch tomorrow at noon"; « propose un
//               souper avec Sam vendredi à 19 h ou samedi à 18 h », « invite Sam à dîner demain à midi ». Only with a clock
//               time in the words (else it isn't a plan for another Robot).
//   Cancel      "cancel my plan with Sam", "cancel dinner with Sam"; « annule mon plan avec Sam »
//   Tighten     "stop answering Sam on your own", « arrête de répondre à Sam tout seul »: done at once (§4.2), never a card
//   L10         "tell Sam I'm 10 minutes away", « dis à Sam que je suis à 10 minutes » (an ETA: only with an amount);
//               "remind Sam to bring the charger", « rappelle à Sam d'apporter le chargeur »; "send Sam Mom's contact",
//               « envoie à Sam le contact de maman »; "ask Sam's robot where the party is", « demande au robot de Sam où est la fête »
//   A question  r2r-msg-1: any other words to the Robot of someone paired go as a question, as said: "ask Sam's robot to bring
//               chips", « demande au robot de Sam d'apporter des chips », "ask Sam a question: …", « pose une question à Sam : … »
//   Files       (route's files switch, off until the panel sends them; files-1.5-link.md §3 job 1) "send Sam the dinner receipt",
//               "share the lease with Mom", "ask Mom's robot for the lasagna recipe", "ask Sam to send me the receipt", "get the
//               warranty from Sam"; « envoie à Sam le reçu du souper », « demande au robot de maman la recette de lasagne »,
//               « demande la facture à Sam ». Only when the words name a kind of file and nothing else (FILE_WORDS, NOT_FILE).
//   Not yet     "ask Mom's robot for the lasagna recipe" (files off): a thing asked for (EN "for …" or a noun, FR an
//               article) isn't a question; a request Robot to Robot can't make yet is said so, never guessed
//
// Each sends nothing itself: a request becomes one ask_robot call of your own words (the card shows exactly what goes), and
// tightening goes through LinkService's SET_LEVEL.

/** What your words ask of another Robot. [who]: the person as you named them (your words, never logged). */
sealed class LinkCommand {
    abstract val who: String
    abstract val lang: Lang

    /** An ask_robot request: [details] are the words its kind reads (LinkAsk). */
    data class Ask(override val who: String, val kind: LinkAskKind, val details: String, override val lang: Lang) : LinkCommand() {
        override fun toString(): String = "Ask($kind, $lang)" // l10n: not text (never your words in a log)
    }

    /** "Stop answering Sam on your own": every capability Robot answers on its own for them goes back to Ask me first. */
    data class StopAlone(override val who: String, override val lang: Lang) : LinkCommand() {
        override fun toString(): String = "StopAlone($lang)" // l10n: not text (never your words in a log)
    }

    /** Something asked of another Robot that Robot to Robot can't ask yet (a recipe, a file: later jobs). */
    /** L16: their Robot named, and you aren't paired with it. */
    data class NotPaired(override val who: String, override val lang: Lang) : LinkCommand() {
        override fun toString(): String = "NotPaired($lang)" // l10n: not text (never your words in a log)
    }

    data class NotYet(override val who: String, override val lang: Lang) : LinkCommand() {
        override fun toString(): String = "NotYet($lang)" // l10n: not text (never your words in a log)
    }
}

object LinkRouter {
    private val LEAD = listOf("hey robot, ", "robot, ", "hey robot ", "robot ", "please ", "can you ", "could you ", "would you ", "s'il te plait ", "stp ", "peux-tu ", "peux tu ", // l10n: not text (words Robot hears)
        "est-ce que tu peux ", "tu peux ", "tu pourrais ", "vous pouvez ", "pourrais tu ", "pourriez vous ", "ok ", "okay ", "pouvez-vous ", "pouvez vous ", "pourrais-tu ", "pourriez-vous ", "est-ce que vous pouvez ") // l10n: not text (words Robot hears) // l10n: not text (words Robot hears)
    private val TAIL = listOf(" please", " s'il te plait", " s'il vous plait", " stp", " svp", " for me", " pour moi", // l10n: not text (words Robot hears)
        // polish-r2r-6 (P-6.7): thanks after a comma closes the ask; "if the kids said thanks" keeps it.
        ", thanks", ", thank you", ", thanks a lot", ", thanks so much", ", thank you so much", ", merci", ", merci beaucoup", ", merci bien") // l10n: not text (words Robot hears)

    // A name: one to three words of letters ("Sam", "Marie-Ève", "Uncle Bob"); a word never ends on an apostrophe or a hyphen,
    // so "Sam's robot" reads as Sam.
    private const val WORD = "\\p{L}(?:[\\p{L}'-]*\\p{L})?" // l10n: not text (a parser's pattern)
    private const val NAME = "($WORD(?: $WORD){0,2}?)" // l10n: not text (a parser's pattern)
    private const val ROBOT_EN = "(?:'s|s'|s) robot" // l10n: not text (a parser's pattern)
    // polish-r2r-6: « le robot à Sam » too, never « à quelle heure », « à propos de ».
    private const val ROBOT_FR = "robot (?:de |d'|a (?!(?:quel|quelle|quels|quelles|qui|quoi|quand|combien|comment|pourquoi|propos)\\b))" // l10n: not text (a parser's pattern)
    private const val FREE_EN = "(?:free|available)" // l10n: not text (a parser's pattern)
    /** polish-r2r-6 (P-6.5): what may follow "around", « là » or "have time" in a free/busy ask: a day or time, never a place. */
    private const val WHEN_EN = "(?:today|tonight|tomorrow|this|next|on|at|after|before|later|sometime|in the|over the|the weekend|monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b" // l10n: not text (a parser's pattern)
    private const val WHEN_FR = "(?:aujourd'hui|demain|apres-demain|ce |cette |cet |lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche|en fin de semaine|la fin de semaine|la semaine|le week-end|le weekend|en soiree|en matinee|apres|avant|vers|a \\d|le \\d)" // l10n: not text (a parser's pattern)
    private const val FREE_FR = "(?:libre|libres|disponible|disponibles|dispo)" // l10n: not text (a parser's pattern)

    /** r2r-msg-1-c: STOP is PAIRED, or a word for yourself ("stop answering me …"): the panel says that's you. */
    private enum class Needs { ROBOT, PAIRED, STOP }
    private val SELF = setOf("me", "myself", "us", "we", "moi", "nous") // l10n: not text (words Robot hears)

    /** [swap]: group 2 the name and group 1 the rest ("send the receipt to Sam"). */
    private class Rule(val re: Regex, val lang: Lang, val needs: Needs, val make: (who: String, rest: String, lang: Lang) -> LinkCommand?, val swap: Boolean = false, val thing: Boolean = make is FileMake)

    private fun fb(who: String, rest: String, lang: Lang) = LinkCommand.Ask(who, LinkAskKind.FREE_BUSY, rest, lang)
    private fun stop(who: String, @Suppress("UNUSED_PARAMETER") rest: String, lang: Lang) = LinkCommand.StopAlone(who, lang)
    private fun cancel(who: String, rest: String, lang: Lang) = LinkCommand.Ask(who, LinkAskKind.CANCEL_PLAN, rest, lang)
    /** L10: an ETA only when the words say an amount and how far ("tell Mom I'm available Friday" isn't one). */
    private fun eta(who: String, rest: String, lang: Lang) = if (LinkAsk.eta(rest) is Read.Ok) LinkCommand.Ask(who, LinkAskKind.ETA, rest, lang) else null
    private fun remind(who: String, rest: String, lang: Lang) = LinkCommand.Ask(who, LinkAskKind.REMINDER, rest, lang)
    private fun question(who: String, rest: String, lang: Lang) = LinkCommand.Ask(who, LinkAskKind.QUESTION, rest, lang)
    private fun contact(who: String, rest: String, lang: Lang) = LinkCommand.Ask(who, LinkAskKind.CONTACT, rest, lang)
    // polish-r2r-6 (P-6.4): « du plombier », « des voisins » name « le plombier », « les voisins ».
    private fun contactFr(who: String, rest: String, lang: Lang) = contact(who, when {
        rest.startsWith("du ", ignoreCase = true) -> "le " + rest.substring(3) // l10n: not text (words Robot hears)
        rest.startsWith("des ", ignoreCase = true) -> "les " + rest.substring(4) // l10n: not text (words Robot hears)
        else -> rest
    }, lang)

    /** Rules on the folded words: group 1 the name; group 2 (when present) the rest (a window, a plan). */
    private val RULES: List<Rule> = listOf(
        // Free/busy, naming their Robot.
        Rule(Regex("^ask $NAME$ROBOT_EN (?:when|if|whether) .{0,40}?\\b$FREE_EN\\b ?(.*)$"), Lang.EN, Needs.ROBOT, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^ask $NAME$ROBOT_EN (?:for|about) (?:[\\p{L}']+ )?(?:free time|free busy|free/busy|availability|busy times) ?(.*)$"), Lang.EN, Needs.ROBOT, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^demande (?:au|a) $ROBOT_FR$NAME (?:s'il|si il|s'ils|si elle|si elles|si|quand) .{0,40}?\\b$FREE_FR\\b ?(.*)$"), Lang.FR, Needs.ROBOT, ::fb), // l10n: not text (a parser's pattern)
        // Free/busy, a person you're paired with.
        Rule(Regex("^(?:is|are) $NAME $FREE_EN ?(.*)$"), Lang.EN, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:is|are) $NAME around(?: ($WHEN_EN.*))?$"), Lang.EN, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:does|do) $NAME have (?:any |some )?(?:free )?time(?: ($WHEN_EN.*))?$"), Lang.EN, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^is $NAME busy (.+)$"), Lang.EN, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^when(?:'s|s| is| are| will) $NAME (?:be )?$FREE_EN ?(.*)$"), Lang.EN, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:check|find out|see) (?:when|if|whether) $NAME (?:is|'s|will be) $FREE_EN ?(.*)$"), Lang.EN, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:est-ce que|est ce que) $NAME (?:est|sera|serait) $FREE_FR ?(.*)$"), Lang.FR, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^$NAME (?:est-il|est-elle|est il|est elle|est-tu|es-tu|est tu|es tu) $FREE_FR ?(.*)$"), Lang.FR, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^$NAME (?:est-il|est-elle|est il|est elle) la(?: ($WHEN_FR.*))?$"), Lang.FR, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:est-ce que|est ce que) $NAME (?:a|aura|aurait) du temps(?: ($WHEN_FR.*))?$"), Lang.FR, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^quand (?:est-ce que |est ce que )?$NAME (?:est|sera) $FREE_FR ?(.*)$"), Lang.FR, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        Rule(Regex("^$NAME est $FREE_FR (.+)$"), Lang.FR, Needs.PAIRED, ::fb), // l10n: not text (a parser's pattern)
        // Tighten: at once.
        Rule(Regex("^stop answering $NAME(?:$ROBOT_EN)? (?:on your own|by yourself|automatically)$"), Lang.EN, Needs.STOP, ::stop), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:don't|dont|do not) answer $NAME(?:$ROBOT_EN)? (?:on your own|by yourself|automatically)(?: anymore| any more)?$"), Lang.EN, Needs.STOP, ::stop), // l10n: not text (a parser's pattern)
        Rule(Regex("^arrete de repondre (?:a |au $ROBOT_FR)$NAME (?:tout seul|toute seule|par toi-meme|automatiquement)$"), Lang.FR, Needs.STOP, ::stop), // l10n: not text (a parser's pattern)
        Rule(Regex("^arrete de repondre (?:tout seul|toute seule|automatiquement) (?:a |au $ROBOT_FR)$NAME$"), Lang.FR, Needs.STOP, ::stop), // l10n: not text (a parser's pattern)
        Rule(Regex("^ne reponds plus (?:a |au $ROBOT_FR)$NAME (?:tout seul|toute seule|automatiquement)$"), Lang.FR, Needs.STOP, ::stop), // l10n: not text (a parser's pattern)
        // L10: an ETA, a reminder, a contact card to someone paired; a question naming their Robot.
        Rule(Regex("^(?:tell|let) $NAME (?:know )?(?:that )?((?:i'm|i am|im|i'll|i will|ill|we're|we are|we'll|we will) .+)$"), Lang.EN, Needs.PAIRED, ::eta), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:dis|previens|avertis) (?:a |au $ROBOT_FR|au )?$NAME (?:que |qu')((?:je |j'|on |nous ).+)$"), Lang.FR, Needs.PAIRED, ::eta), // l10n: not text (a parser's pattern)
        Rule(Regex("^remi?nd $NAME (?:to|that|about|of) (.+)$"), Lang.EN, Needs.PAIRED, ::remind), // l10n: not text (a parser's pattern)
        Rule(Regex("^rappelle (?:a |au )$NAME (?:de |d'|qu'|que )(.+)$"), Lang.FR, Needs.PAIRED, ::remind), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:send|share|give) $NAME (?:the |a )?(?:contact|contact card|card|number|details) (?:for|of) (.+)$"), Lang.EN, Needs.PAIRED, ::contact, thing = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:send|share|give) $NAME (.+?)(?:'s|s') (?:contact|contact card|card|number|details|info)$"), Lang.EN, Needs.PAIRED, ::contact, thing = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:send|share|give) (.+?)(?:'s|s') (?:contact|contact card|card|number|phone number|details|info) (?:to|with) $NAME$"), Lang.EN, Needs.PAIRED, ::contact, swap = true, thing = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:envoie|partage|donne) (?:le contact|la fiche|le numero|les coordonnees) (?:de |d'|(?=du |des ))(.+?) (?:a|au) $NAME$"), Lang.FR, Needs.PAIRED, ::contactFr, swap = true, thing = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:envoie|partage|donne) (?:a |au )$NAME (?:le contact|la fiche|le numero|les coordonnees) (?:de |d'|(?=du |des ))(.+)$"), Lang.FR, Needs.PAIRED, ::contactFr, thing = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^ask $NAME$ROBOT_EN ((?:what|what's|whats|where|where's|when|who|why|how|which|whether|if|is|are|do|does|did|can|could|should|will|would|has|have)\\b.+)$"), Lang.EN, Needs.ROBOT, ::question), // l10n: not text (a parser's pattern)
        Rule(Regex("^demande (?:au|a) $ROBOT_FR$NAME ((?:ou|quand|qui|pourquoi|comment|quel|quelle|quels|quelles|combien|si|s'il|s'ils|s'elle|s'elles|ce que|ce qu'|est-ce que)\\b.+)$"), Lang.FR, Needs.ROBOT, ::question), // l10n: not text (a parser's pattern)
        // r2r-msg-1: a question for someone paired, said as one (speech gives no colon).
        Rule(Regex("^ask $NAME a question(?: ?:)? (.+)$"), Lang.EN, Needs.PAIRED, ::question), // l10n: not text (a parser's pattern)
        // r2r-msg-1-b: with a colon the name is everything before it (« ma mère »); without one the longest name of up to 3 words
        // that names someone paired, [isName] keeping a word that can't be in a name (« de », « tu ») out of it.
        Rule(Regex("^pose une question (?:a|au) ($WORD(?: $WORD){0,2}) ?: ?(.+)$"), Lang.FR, Needs.PAIRED, ::question), // l10n: not text (a parser's pattern)
    ) + (3 downTo 1).map { n -> // l10n: not text (a parser's pattern)
        Rule(Regex("^pose une question (?:a|au) ($WORD(?: $WORD){${n - 1}}) ([^:]+)$"), Lang.FR, Needs.PAIRED, ::question) // l10n: not text (a parser's pattern)
    }

    // Files: a determiner, then what ("the dinner receipt"), read only when it names a kind of file and nothing that isn't one.
    // A part or a page starts what's asked for too, and stays in it: "one of the tickets", "page 2 of the report", « une des
    // factures » (review-files-link-fixes M).
    private const val DET_EN = "(?:(?:the|my|a|an|this|that|these|those|our|his|her|their|your|some) |(?=(?:one|both|all|half|each|any|most|pages?|parts?) ))" // l10n: not text (a parser's pattern)
    private const val DET_FR = "(?:(?=(?:un|une) des? )|le |la |les |l'|mon |ma |mes |un |une |des |du |ce |cet |cette |ces |notre |nos |son |sa |ses |leur |leurs )" // l10n: not text (a parser's pattern)
    private const val SEND_EN = "(?:send|share|give|forward|pass)" // l10n: not text (a parser's pattern)
    private const val SEND_FR = "(?:envoie|envoye|partage|donne|transfere|fais suivre)" // l10n: not text (a parser's pattern)
    private const val ASK_EN = "(?:for|to (?:send|forward|give) (?:me|us)|to share)" // l10n: not text (a parser's pattern)
    private const val ASK_FR = "(?:de m'envoyer |de nous envoyer |de me transferer |de nous transferer |de partager )?" // l10n: not text (a parser's pattern)
    private val FILE_WORDS = Regex("\\b(?:files?|documents?|docs?|pdfs?|receipts?|recipes?|invoices?|bills?|tickets?|scans?|screenshots?|statements?|leases?|contracts?|forms?|warrant(?:y|ies)|manuals?|reports?|spreadsheets?|presentations?|slides|itinerar(?:y|ies)|boarding pass(?:es)?|certificates?|prescriptions?|attachments?|resume|cv" + // l10n: not text (words Robot hears)
        "|fichiers?|recus?|recettes?|factures?|billets?|numerisations?|captures? d'ecran|releves?|bail|baux|contrats?|formulaires?|garanties?|manuels?|rapports?|chiffriers?|itineraires?|cartes? d'embarquement|certificats?|ordonnances?|pieces? jointes?)\\b") // l10n: not text (words Robot hears)
    // A text, a note or a link about a receipt is still that; "and", "saying" or « que » make it a longer request: the model's.
    // M1: so do a comma, another clause ("then remind me", « pis dis-lui ») and a time (route: WhenParser); L1: a question about
    // a document ("the ticket price", « le prix du billet ») isn't a request for it.
    private val NOT_FILE = Regex("\\b(?:texts?|textos?|messages?|msg|sms|mms|e-?mails?|courriels?|mail|notes?|reminders?|rappels?|calls?|appels?|links?|liens?|locations?|position|contacts?|numbers?|numeros?|voice|vocal|say|says|saying|tell|telling|asking|because|and|that|which|et|que|qui|pour dire|disant|parce" + // l10n: not text (words Robot hears)
        "|then|also|plus|but|so|if|when|after|before|until|ask|remind|puis|pis|ensuite|mais|aussi|si|quand|lorsque|apres|avant|dis|demande|rappelle" + // l10n: not text (words Robot hears)
        "|prices?|costs?|totals?|amounts?|dates?|times?|prix|couts?|montants?|heures?)\\b|\\bqu'|[,;:]") // l10n: not text (words Robot hears)
    // "Share the bill with Sam", "ask Sam to share the bill": splitting it, not sending it, wherever the words say it (L1;
    // review-files-link-asks L1).
    private val SPLIT = Regex("\\b(?:share|sharing|split|splitting) (?:the |our |a |my )?(?:bill|check|cheque|tab)\\b|\\b(?:partage|partager|divise|diviser|separe|separer) (?:la |l')(?:facture|addition|note)\\b") // l10n: not text (a parser's pattern)
    // What's asked for is the words before a preposition: "the name on the ticket" asks for a name, "the receipt from dinner" for
    // a receipt (review-files-link-asks L2). « d' » isn't one, so « captures d'écran » and « facture d'hydro » stay whole. Each
    // language splits on its own words: English's " a " is an article ("the photos as a PDF"), French's « à » a preposition.
    private val AFTER_HEAD_EN = Regex(" (?:on|of|in|inside|from|for|at|about) ") // l10n: not text (a parser's pattern)
    private val AFTER_HEAD_FR = Regex(" (?:sur|de|du|des|dans|pour|a|au|aux) ") // l10n: not text (a parser's pattern)
    // A copy, a version, a page, a picture or a part of something is that something: past one, the next words say what's asked
    // for ("a copy of the lease", « le reste des billets »; review-files-link-fixes M). An adjective may come first ("latest").
    private val PART_EN = Regex("^(?:(?:the|a|an|my|your|this|that|its|his|her|their|our) )?(?:[a-z0-9]+ )?(?:copy|copies|versions?|pages?|pictures?|photos?|pics?|images?|one|ones|some|all|both|rest|parts?|half|each|any|most)(?: [0-9]+)?$") // l10n: not text (a parser's pattern)
    // English puts the file word before what's asked about ("the ticket seat", "the ticket's gate"): only a copy word or a
    // "please" may follow it (review-files-link-fixes L). French says « de » or « sur », which AFTER_HEAD_FR splits on.
    private val TAIL_EN = Regex("^(?: (?:copy|copies|versions?|pictures?|photos?|pics?|please|too|again|now|here))*$") // l10n: not text (a parser's pattern)
    private val PART_FR = Regex("^(?:l'|(?:le|la|les|un|une|mon|ma|mes|ton|ta|tes|son|sa|ses|ce|cette|ces|notre|nos|votre|vos|leur|leurs) )?(?:[a-z0-9]+ )?(?:copies?|versions?|pages?|photos?|images?|un|une|uns|unes|quelques-un(?:e)?s|certain(?:e)?s|tous|toutes|deux|reste|parties?|moitie|chacun(?:e)?)(?: [0-9]+)?$") // l10n: not text (a parser's pattern)

    /** A file rule's reading (route also refuses a time in [what] and a split bill, which need the clock and all the words). */
    private class FileMake(val kind: LinkAskKind) : (String, String, Lang) -> LinkCommand? {
        override fun invoke(who: String, what: String, lang: Lang): LinkCommand? {
            val f = foldSame(what)
            val fr = lang == Lang.FR
            val parts = f.split(if (fr) AFTER_HEAD_FR else AFTER_HEAD_EN)
            var i = 0
            while (i < parts.size - 1 && !FILE_WORDS.containsMatchIn(parts[i]) && (if (fr) PART_FR else PART_EN).matches(parts[i].trim())) i++
            val head = parts[i]
            val last = FILE_WORDS.findAll(head).lastOrNull() ?: return null
            if (!fr && !TAIL_EN.matches(head.substring(last.range.last + 1).trimEnd())) return null
            return if (what.length <= 60 && !NOT_FILE.containsMatchIn(f)) LinkCommand.Ask(who, kind, what, lang) else null
        }
    }

    private fun file(kind: LinkAskKind): (String, String, Lang) -> LinkCommand? = FileMake(kind)

    /** Files (route's [files] switch): a file to their Robot, a file asked of it. */
    private val FILE_RULES: List<Rule> = listOf(
        Rule(Regex("^$SEND_EN $NAME$ROBOT_EN $DET_EN(.+)$"), Lang.EN, Needs.ROBOT, file(LinkAskKind.FILE_SEND)), // l10n: not text (a parser's pattern)
        Rule(Regex("^$SEND_EN $NAME $DET_EN(.+)$"), Lang.EN, Needs.PAIRED, file(LinkAskKind.FILE_SEND)), // l10n: not text (a parser's pattern)
        Rule(Regex("^$SEND_EN $DET_EN(.+?) (?:to|with) $NAME$ROBOT_EN$"), Lang.EN, Needs.ROBOT, file(LinkAskKind.FILE_SEND), swap = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^$SEND_EN $DET_EN(.+?) (?:to|with) $NAME$"), Lang.EN, Needs.PAIRED, file(LinkAskKind.FILE_SEND), swap = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^$SEND_FR (?:au |a )$ROBOT_FR$NAME $DET_FR(.+)$"), Lang.FR, Needs.ROBOT, file(LinkAskKind.FILE_SEND)), // l10n: not text (a parser's pattern)
        Rule(Regex("^$SEND_FR (?:a |au )$NAME $DET_FR(.+)$"), Lang.FR, Needs.PAIRED, file(LinkAskKind.FILE_SEND)), // l10n: not text (a parser's pattern)
        Rule(Regex("^$SEND_FR $DET_FR(.+?) (?:au |a )$ROBOT_FR$NAME$"), Lang.FR, Needs.ROBOT, file(LinkAskKind.FILE_SEND), swap = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^$SEND_FR $DET_FR(.+?) (?:a|au|avec) $NAME$"), Lang.FR, Needs.PAIRED, file(LinkAskKind.FILE_SEND), swap = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^ask $NAME$ROBOT_EN $ASK_EN $DET_EN(.+)$"), Lang.EN, Needs.ROBOT, file(LinkAskKind.FILE_ASK)), // l10n: not text (a parser's pattern)
        Rule(Regex("^have $NAME$ROBOT_EN (?:send|forward|give) (?:me|us) $DET_EN(.+)$"), Lang.EN, Needs.ROBOT, file(LinkAskKind.FILE_ASK)), // l10n: not text (a parser's pattern)
        Rule(Regex("^ask $NAME $ASK_EN $DET_EN(.+)$"), Lang.EN, Needs.PAIRED, file(LinkAskKind.FILE_ASK)), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:get|fetch|request) $DET_EN(.+?) from $NAME$ROBOT_EN$"), Lang.EN, Needs.ROBOT, file(LinkAskKind.FILE_ASK), swap = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^(?:get|fetch|request) $DET_EN(.+?) from $NAME$"), Lang.EN, Needs.PAIRED, file(LinkAskKind.FILE_ASK), swap = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^demande (?:au|a) $ROBOT_FR$NAME $ASK_FR$DET_FR(.+)$"), Lang.FR, Needs.ROBOT, file(LinkAskKind.FILE_ASK)), // l10n: not text (a parser's pattern)
        Rule(Regex("^demande a $NAME $ASK_FR$DET_FR(.+)$"), Lang.FR, Needs.PAIRED, file(LinkAskKind.FILE_ASK)), // l10n: not text (a parser's pattern)
        Rule(Regex("^demande $DET_FR(.+?) (?:au |a )$ROBOT_FR$NAME$"), Lang.FR, Needs.ROBOT, file(LinkAskKind.FILE_ASK), swap = true), // l10n: not text (a parser's pattern)
        Rule(Regex("^demande $DET_FR(.+?) (?:a|au) $NAME$"), Lang.FR, Needs.PAIRED, file(LinkAskKind.FILE_ASK), swap = true), // l10n: not text (a parser's pattern)
    )

    /** Plans: group 1 the title words, group 2 the name, group 3 the times (or group 1 the name, group 2 title and times). */
    /** polish-r2r-6-b (M1): what an outing is called, folded (a plan with someone's Robot, not a meeting on your calendar). */
    private const val OUTING_EN = "(?:dinner|lunch|breakfast|brunch|supper|coffee|drinks?|drink|movies?|barbecue|bbq|picnic)" // l10n: not text (a parser's pattern)
    private const val OUTING_FR = "(?:souper|diner|dejeuner|brunch|cafe|verre|apero|film|cinema|barbecue|bbq|pique-nique)" // l10n: not text (a parser's pattern)
    private val PLAN_TITLE_FIRST = listOf(
        Regex("^(?:propose|suggest|plan) (.{1,60}?) with (.+)$") to Lang.EN, // l10n: not text (a parser's pattern)
        // polish-r2r-6-b (M1): the everyday verbs plan only an outing; "set up a meeting with Sam" stays on your own calendar.
        Regex("^(?:set up|let's do|lets do|let's have|lets have|book|arrange|organize|organise) ((?:a |an |the |some |our )?(?:$OUTING_EN)\\b.{0,60}?) with (.+)$") to Lang.EN, // l10n: not text (a parser's pattern)
        Regex("^(?:propose|suggere|planifie) (.{1,60}?) (?:avec|a) (.+)$") to Lang.FR, // l10n: not text (a parser's pattern)
        Regex("^(?:organise|prevois) ((?:un |une |le |la |des |du )?(?:$OUTING_FR)\\b.{0,60}?) (?:avec|a) (.+)$") to Lang.FR, // l10n: not text (a parser's pattern)
    )
    private val PLAN_NAME_FIRST = listOf(
        Regex("^invite $NAME (?:to|for) (.+)$") to Lang.EN, // l10n: not text (a parser's pattern)
        Regex("^ask $NAME$ROBOT_EN (?:to plan|for|about) (.+)$") to Lang.EN, // l10n: not text (a parser's pattern)
        Regex("^invite $NAME (?:a|au|aux|pour) (.+)$") to Lang.FR, // l10n: not text (a parser's pattern)
        // polish-r2r-6 (P-6.3): "ask Sam to dinner", « propose à Sam un souper »: an outing, never a favour ("ask Sam to call me").
        Regex("^ask $NAME (?:to|for) ((?:a |an )?(?:dinner|lunch|breakfast|brunch|supper|coffee|drinks?|a drink)\\b.*)$") to Lang.EN, // l10n: not text (a parser's pattern)
        Regex("^(?:propose|suggere) (?:a|au) $NAME (.+)$") to Lang.FR, // l10n: not text (a parser's pattern)
    )
    private val CANCEL_EN = Regex("^cancel (?:my |the |our )?(.{1,40}?) with $NAME(?:$ROBOT_EN)?$") // l10n: not text (a parser's pattern)
    private val CANCEL_FR = Regex("^annule (?:mon |le |notre |nos |mes |la )?(.{1,40}?) avec $NAME$") // l10n: not text (a parser's pattern)
    private val OWN_ROBOT = Regex("(?i)(?:'s|s'|’s|s) robot$") // l10n: not text (a parser's pattern)
    /** Anything else asked of a Robot you name: "ask Mom's robot for …", « demande au robot de maman … ». */
    private val ASK_ROBOT_EN = Regex("^ask $NAME$ROBOT_EN,? .+$") // l10n: not text (a parser's pattern)
    private val SPACES = Regex("\\s+")
    private val NO_THANKS = Regex("\\b(?:no|non|yes|oui)$") // l10n: not text (a parser's pattern)
    /** polish-r2r-6: an infinitive after a polite form, or vous (« peux-tu dire », « dites »), and the tu form the rules read. */
    private val VERB_FORMS = mapOf("demander" to "demande", "demandez" to "demande", "poser" to "pose", "posez" to "pose", // l10n: not text (words Robot hears)
        "dire" to "dis", "dites" to "dis", "rappeler" to "rappelle", "rappelez" to "rappelle", "annuler" to "annule", "annulez" to "annule", // l10n: not text (words Robot hears)
        "envoyer" to "envoie", "envoyez" to "envoie", "partager" to "partage", "partagez" to "partage", "donner" to "donne", "donnez" to "donne", // l10n: not text (words Robot hears)
        "prevenir" to "previens", "prevenez" to "previens", "avertir" to "avertis", "avertissez" to "avertis", "arreter" to "arrete", "arretez" to "arrete", // l10n: not text (words Robot hears)
        "transferer" to "transfere", "transferez" to "transfere") // l10n: not text (words Robot hears)
    private val WORDS = Regex("\\S+")
    private val ASK_ROBOT_FR = Regex("^demande (?:au|a) $ROBOT_FR$NAME,? .+$") // l10n: not text (a parser's pattern)
    /** A reminder with its day said first ("remind Sam on Friday to ...", « rappelle à Sam vendredi d'... »): group 1 the name and day. */
    private val REMIND_DAY_FIRST = listOf(
        Regex("^remi?nd (.{1,60}?) (?:to|that|about|of) (.+)$") to Lang.EN, // l10n: not text (a parser's pattern)
        Regex("^rappelle (?:a |au )(.{1,60}?) (?:de |d'|qu'|que )(.+)$") to Lang.FR, // l10n: not text (a parser's pattern)
    )
    /** Small words around a day said before the task ("on Friday", « ce vendredi »), as folded. */
    private val DAY_GLUE = setOf("on", "this", "for", "the", "le", "ce", "pour") // l10n: not text (words Robot hears)
    private val CANCELS = listOf(CANCEL_EN to Lang.EN, CANCEL_FR to Lang.FR)
    /**
     * r2r-msg-1-d: « robot de Sam et Léa … », where French reads a name a word at a time: two people named together. Only « et »:
     * folded, « ou » (or) is also « où » (where), which starts a question (« robot de Léa où est la fête »). r2r-msg-1-e: a
     * question word isn't a name (« robot de Léa où et quand … »); r2r-msg-1-f: nor « si » (« robot de Léa si et quand … »).
     */
    private const val Q_FR = "ou|quand|qui|pourquoi|comment|combien|quel|quelle|quels|quelles|si|s'il|s'ils|s'elle|s'elles" // l10n: not text (a parser's pattern)
    private val TOGETHER_FR = Regex("^demande (?:au|a|aux) robots? (?:de |d'|a )$WORD(?: (?!(?:$Q_FR)\\b)$WORD)? et ") // l10n: not text (a parser's pattern)
    /**
     * r2r-msg-1-f: the words a question or an ask starts with, in either language: who's asked is named before them. « ou »
     * without its accent as said is "or" (another() reads it); « de » or « d' » before an infinitive starts « d'apporter … ».
     */
    private val STARTS = Regex("^(?:what|what's|whats|where|where's|when|who|why|how|which|whether|if|is|are|do|does|did|can|could|should|will|would|has|have|to|for|about|$Q_FR|ce|est|est-ce|sont|sera)$") // l10n: not text (a parser's pattern)
    private val INFINITIVE = Regex("^\\p{L}+(?:er|ir|re|oir)$") // l10n: not text (a parser's pattern)
    private val JOINS = setOf(",", "or", "and", "ou", "et") // l10n: not text (words Robot hears)
    private val BEFORE_NAME = setOf("a", "au", "aux", "de") // l10n: not text (words Robot hears)
    private val ROBOTS = setOf("robot", "robots", "celui", "celle", "ceux") // l10n: not text (words Robot hears)
    private val PIECES = Regex("[^\\s,]+|,") // l10n: not text (a parser's pattern)
    private val THING_AT_EN = Regex("^$DET_EN") // l10n: not text (a parser's pattern)
    private val THING_AT_FR = Regex("^$DET_FR") // l10n: not text (a parser's pattern)
    private val ROBOT_LEAD = Regex("^(?:'s|s'|s) robots?\\b") // l10n: not text (a parser's pattern)

    /**
     * r2r-msg-1-f: the name ending before [at] in [f] ([orig] as said, the same length) is one of two or more people asked, however
     * they're joined. Between it and where the question starts ([STARTS]) another Robot is named ("Léa's robot", « robot de Léa »,
     * « celui de Max »), or, after "or", "and", « ou », « et » or a comma, someone paired or maybe paired is named (« ou bien à
     * Léa ») or a list of names ("or max", « sam, max et léo »). Names inside the question stay in it ("if Léa and I can come"); a
     * capital alone names nobody (« OU EST LA FÊTE »).
     * r2r-msg-1-g: whatever words join them ("then Léa", « puis à Léa », « ou bien Léa »), anyone paired or in your People ([known])
     * named before the question, or a name after « à » or « de » (a capital then lower case: « ou à Olivier », « ou de Pierre »).
     * In a file ask ([thing]) the span also ends where the thing asked for begins (the rules' DET_EN / DET_FR): "send Sam the
     * dinner receipt". r2r-msg-1-h: a question's span ends only where the question starts ("and my sister Léa where …").
     * r2r-msg-1-i: a contact card names a thing too ([Rule.thing]): « envoie à Sam les coordonnées de Marie-Ève ».
     */
    private fun another(orig: String, f: String, at: Int, paired: (String) -> Boolean?, known: (String) -> Boolean, lang: Lang, thing: Boolean = false): Boolean {
        val det = if (lang == Lang.EN) THING_AT_EN else THING_AT_FR
        val toks = PIECES.findAll(f, at + (ROBOT_LEAD.find(f.substring(at))?.value?.length ?: 0)).toList()
        fun said(i: Int) = orig.substring(toks[i].range.first, toks[i].range.last + 1)
        fun bare(i: Int): String {
            val t = toks[i].value
            val s = if (t.length > 2 && t[1] == '\'' && (t[0] == 'd' || t[0] == 'l')) said(i).substring(2) else said(i)
            return if (t.endsWith("'s")) s.dropLast(2) else if (t.endsWith("s'")) s.dropLast(1) else s // l10n: not text (words Robot hears)
        }
        fun someone(i: Int) = bare(i).let { it.isNotEmpty() && (paired(it) != false || known(it)) }
        fun capital(i: Int) = bare(i).let { it.length > 1 && it[0].isUpperCase() && it.drop(1).any(Char::isLowerCase) }
        fun verb(i: Int) = INFINITIVE.matches(foldSame(bare(i))) && !someone(i) && !capital(i)
        val end = toks.indices.firstOrNull { i ->
            val t = toks[i].value
            if (t == "ou") said(i).any { it == 'ù' || it == 'Ù' } // l10n: not text (words Robot hears)
            // The words' own « d'aller … » right after the name start them, as said in lower case, whoever is paired.
            else STARTS.matches(t) || t.startsWith("d'") && (verb(i) || i == 0 && INFINITIVE.matches(foldSame(bare(i))) && !capital(i)) || t == "de" && i + 1 < toks.size && verb(i + 1) || // l10n: not text (words Robot hears)
                thing && det.find(f.substring(toks[i].range.first)) != null
        } ?: toks.size
        val ws = toks.take(end).map { it.value }
        val robot = (0 until end).any { i ->
            val next = ws.getOrNull(i + 1)
            ws[i] in ROBOTS && next != null && (next == "de" || next.startsWith("d'")) || // l10n: not text (words Robot hears)
                (ws[i].endsWith("'s") || ws[i].endsWith("s'")) && (next == "robot" || next == "robots") // l10n: not text (words Robot hears)
        }
        if (robot) return true
        fun after(i: Int) = ws[i].startsWith("d'") || i > 0 && (ws[i - 1] in BEFORE_NAME || ws[i - 1].endsWith("'a")) // l10n: not text (words Robot hears)
        if ((0 until end).any { i -> ws[i] !in JOINS && (someone(i) || after(i) && capital(i)) }) return true
        if (end < 2 || ws[0] !in JOINS) return false
        return end % 2 == 0 && (1 until end).all { i -> (i % 2 == 1) != (ws[i] in JOINS) }
    }
    /**
     * r2r-msg-1: their Robot named, group 1 the name, group 2 your words after it (a colon or "a question" before them dropped).
     * French names have no "'s robot" to end them, so the longest of up to 3 words comes first (« robot d'Oncle Bob d'apporter … »).
     */
    private val THEIR_ROBOT = listOf(Regex("^ask $NAME$ROBOT_EN(?: a question)?(?: ?[:,])? (.+)$") to Lang.EN) + // l10n: not text (a parser's pattern)
        (3 downTo 1).map { n -> Regex("^demande (?:au|a) $ROBOT_FR($WORD(?: $WORD){${n - 1}})(?: ?[:,])? (.+)$") to Lang.FR } // l10n: not text (a parser's pattern)
    /**
     * A thing asked for, not a question ("for the lasagna recipe", « la recette de lasagne »): Robot to Robot can't ask it yet.
     * r2r-msg-1-b: words that start like one but hold a question (a colon, a question word, "you", « tu ») are a question:
     * "my mom wants to know if you're coming", « ma mère veut savoir si tu viens ». "for …" stays a thing.
     */
    private val ASKS_EN = Regex("\\b(?:if|whether|what|where|when|who|why|how|which|you)\\b|:") // l10n: not text (a parser's pattern)
    private val ASKS_FR = Regex("\\b(?:si|quand|qui|pourquoi|comment|quel|quelle|quels|quelles|combien|tu|vous)\\b|s'il|est-ce|\\bt'|:") // l10n: not text (a parser's pattern)
    private val THING_EN = Regex("^(?:for|the|a|an|some|my|your|his|her|their|our) ") // l10n: not text (a parser's pattern)
    private val THING_FR = Regex("^(?:(?:le|la|les|un|une|des|du|mon|ma|mes|ton|ta|tes|son|sa|ses|notre|nos|votre|vos|leur|leurs) |l')") // l10n: not text (a parser's pattern)
    private val ASK_ROBOTS = listOf(ASK_ROBOT_EN to Lang.EN, ASK_ROBOT_FR to Lang.FR)

    /**
     * [text] as a Robot to Robot command at [now], or null when it isn't one. [paired] says whether words name someone you're
     * paired with (LinkPeople.isPaired over your People and pairings); null: someone paired, but not one for sure (two share that
     * first name), and then nothing goes (r2r-msg-1-d: never "not paired"). [files]: a file to or from their Robot (FILE_SEND, FILE_ASK)
     * is read too; off until the panel can send one (files-1.5-link.md §3 jobs 2 and 3), so those words stay "not yet" or the model's.
     */
    fun route(text: String, now: ZonedDateTime, files: Boolean = false, known: (String) -> Boolean = { false }, paired: (String) -> Boolean?): LinkCommand? {
        val (orig, f) = trimmed(text) ?: return null
        if (!f.contains("robot") && !f.contains(' ')) return null
        // r2r-msg-1-d: two or more people named together with a Robot go nowhere: one Robot at a time.
        if (TOGETHER_FR.containsMatchIn(f)) return null
        // r2r-msg-1-c: [paired] names someone only as said (LinkPeople.isPaired), so "me" is not Mel nor « Paul de » Jean-Paul;
        // a Robot named by words nobody is paired under still needs words that can be a name ([nameLike]: not "this robot").
        fun cut(r: IntRange) = orig.substring(r.first, r.last + 1).trim()
        // Plans first: their words hold a person and times, and only a clock time makes them a plan.
        for ((re, lang) in PLAN_TITLE_FIRST) re.find(f)?.let { m ->
            // "with Uncle Bob Friday at 7": the longest run of up to 3 words that names someone paired (or their Robot), then times.
            val after = m.groups[2]!!.range.first
            val words = WORDS.findAll(f.substring(after)).map { (it.range.first + after)..(it.range.last + after) }.toList()
            for (n in minOf(3, words.size - 1) downTo 1) {
                var end = words[n - 1].last
                var restFrom = n
                val robot = f.substring(words[n - 1].first, end + 1).let { it.endsWith("'s") || it.endsWith("s'") } &&
                    words.getOrNull(n)?.let { f.substring(it.first, it.last + 1) == "robot" } == true
                if (robot) { restFrom = n + 1; end = words[n - 1].last - 2 }
                if (restFrom >= words.size) continue
                val who = orig.substring(words[0].first, end + 1).trim()
                val rest = orig.substring(words[restFrom].first).trim()
                val p = paired(who) ?: return null
                if ((robot && nameLike(who, lang) || p) && hasClock(rest, now, lang)) return LinkCommand.Ask(who, LinkAskKind.PLAN, cut(m.groups[1]!!.range) + " " + rest, lang)
            }
        }
        for ((re, lang) in PLAN_NAME_FIRST) re.find(f)?.let { m ->
            val who = cut(m.groups[1]!!.range)
            val named = re.pattern.contains("robot")
            val rest = cut(m.groups[2]!!.range)
            val p = paired(who) ?: return null
            if ((named && nameLike(who, lang) || p) && hasClock(rest, now, lang)) return LinkCommand.Ask(who, LinkAskKind.PLAN, rest, lang)
        }
        for ((re, lang) in CANCELS) re.find(f)?.let { m ->
            val who = cut(m.groups[2]!!.range)
            val p = paired(who) ?: return null
            if (p) return cancel(who, cut(m.groups[1]!!.range), lang)
        }
        for ((re, lang) in REMIND_DAY_FIRST) re.find(f)?.let { m ->
            // The name is the first 1 to 3 words of someone paired; the rest of group 1 only a day or time, moved to the end.
            val head = m.groups[1]!!.range
            val words = WORDS.findAll(f.substring(head.first, head.last + 1)).map { (it.range.first + head.first)..(it.range.last + head.first) }.toList()
            for (n in 1..minOf(3, words.size - 1)) {
                val who = orig.substring(words[0].first, words[n - 1].last + 1)
                val day = orig.substring(words[n].first, head.last + 1)
                // Two who share a first name: nothing goes, as everywhere else here (r2r-msg-1-d).
                if (onlyWhen(day, now, lang) && (paired(who) ?: return null)) return remind(who, cut(m.groups[2]!!.range) + " " + day, lang)
            }
        }
        for (rule in if (files) RULES + FILE_RULES else RULES) {
            val m = rule.re.find(f) ?: continue
            val (w, r) = if (rule.swap) 2 to 1 else 1 to 2
            // A name the pattern read with its Robot ("Sam's robot"): the person is Sam.
            val who = cut(m.groups[w]!!.range).replace(OWN_ROBOT, "")
            val p = paired(who) ?: return null
            // r2r-msg-1-g: the Robot asked is the paired or known name as said, never it and the next words (« Sam puis Léa », « Sam Vendredi »).
            if (!p && rule.needs == Needs.ROBOT && !known(who) && who.split(' ').let { w -> (1 until w.size).any { n -> w.take(n).joinToString(" ").let { paired(it) != false || known(it) } } }) continue
            if (rule.needs == Needs.PAIRED && !p) continue
            if (rule.needs == Needs.STOP && !p && foldSame(who) !in SELF) continue
            if (rule.needs == Needs.ROBOT && !p && !nameLike(who, rule.lang)) continue
            if ((p || rule.needs == Needs.ROBOT) && another(orig, f, m.groups[w]!!.range.last + 1, paired, known, rule.lang, rule.thing)) return null
            val g2: MatchGroup? = if (m.groups.size > r) m.groups[r] else null
            val rest = if (g2 == null || g2.value.isEmpty()) "" else cut(g2.range)
            if (rule.make is FileMake && (SPLIT.containsMatchIn(f) || WhenParser.find(rest, now, rule.lang).isNotEmpty())) continue
            rule.make(who, rest, rule.lang)?.let { return it }
        }
        // r2r-msg-1: their Robot named, someone paired, and no card took the words: they go as a question, as said.
        for ((re, lang) in THEIR_ROBOT) re.find(f)?.let { m ->
            val who = cut(m.groups[1]!!.range)
            val p = paired(who) ?: return null
            if (p && another(orig, f, m.groups[1]!!.range.last + 1, paired, known, lang)) return null
            if (p) {
                val words = m.groups[2]!!.value
                val thing = if (lang == Lang.EN) THING_EN else THING_FR
                val asks = if (lang == Lang.EN) ASKS_EN else ASKS_FR
                val forIt = lang == Lang.EN && words.startsWith("for ") // l10n: not text (words Robot hears)
                return if (thing.containsMatchIn(words) && (forIt || !asks.containsMatchIn(words))) LinkCommand.NotYet(who, lang)
                else question(who, cut(m.groups[2]!!.range), lang)
            }
        }
        // Their Robot named, but nothing Robot to Robot can ask yet.
        for ((re, lang) in ASK_ROBOTS) re.find(f)?.let { m ->
            val who = cut(m.groups[1]!!.range)
            val p = paired(who) ?: return null
            if (p) return LinkCommand.NotYet(who, lang)
            if (nameLike(who, lang)) return if (another(orig, f, m.groups[1]!!.range.last + 1, paired, known, lang)) null else LinkCommand.NotPaired(who, lang)
        }
        return null
    }

    /**
     * rc4: [text] when you can't be paired as far as Robot can tell (Robot to Robot off, nobody paired, or not read yet): anything
     * asked of a Robot you name is [LinkCommand.NotPaired], so nothing goes to the model, a helper or anyone else.
     */
    fun named(text: String, now: ZonedDateTime, files: Boolean = false): LinkCommand.NotPaired? = route(text, now, files) { false }?.let { LinkCommand.NotPaired(it.who, it.lang) }

    /**
     * What Robot says to [LinkCommand.NotPaired]. [on]: Robot to Robot's switch (off, the pairings can't be read). [paired]: read just
     * now, whether [who] is paired; null when it couldn't be read. Paired after all (the words came before the first read): nothing went.
     */
    fun notPairedWords(who: String, on: Boolean, paired: Boolean?): Phrase = when {
        !on -> LinkStrings.notPairedOff("name" to who)
        paired == false -> LinkStrings.notPaired("name" to who)
        else -> LinkStrings.couldntSend("name" to who)
    }

    // A robot's owner, not "ask this robot …" (read as "thi") or « demande au robot de chercher … »: for words nobody is paired under.
    private val NOT_A_NAME_EN = setOf("thi", "hi", "it") // l10n: not text (words Robot hears)
    private val NOT_A_NAME_FR = Regex("^(?:me|te|se|nous|vous|lui|leur|le|la|les|ne|y|en|ce|ca|[\\p{L}']+(?:er|ir|re|oir))(?: |$)") // l10n: not text (a parser's pattern)

    /**
     * r2r-msg-1-b: whether [who] can be a name at all, for words nobody is paired under ([nameLike]; r2r-msg-1-c: pairing is
     * exact, so it no longer guards [paired]): no pronoun ("me", "her", the "thi" of "this robot"), no
     * possessive alone, and no word that can't be in a name (« de », « le », « tu », an elided « d'… » in lower case). A
     * possessive may start what you call someone ("my mom", « ma mère »).
     */
    private val NEVER_EN = setOf("me", "you", "him", "her", "it", "us", "them", "he", "she", "they", "we", "i", "this", "that", "and", "or", // l10n: not text (words Robot hears)
        "these", "those", "thi", "hi", "myself", "yourself", "himself", "herself", "itself", "ourselves", "themselves", // l10n: not text (words Robot hears)
        "someone", "somebody", "anyone", "anybody", "everyone", "everybody") // l10n: not text (words Robot hears)
    private val WHOSE_EN = setOf("my", "your", "his", "her", "its", "our", "their") // l10n: not text (words Robot hears)
    private val NEVER_FR = setOf("me", "te", "se", "moi", "toi", "nous", "vous", "lui", "leur", "leurs", "eux", "il", "ils", "elle", // l10n: not text (words Robot hears)
        "elles", "on", "je", "tu", "le", "la", "les", "de", "du", "des", "a", "au", "aux", "et", "ou", "que", "ne", "y", "en", "ce", // l10n: not text (words Robot hears)
        "ca", "cela", "ceci", "un", "une", "si", "pour", "avec", "est", "qui", "quoi", "quand", "comment", "pourquoi", "combien") // l10n: not text (words Robot hears)
    private val WHOSE_FR = setOf("ma", "mon", "mes", "ta", "ton", "tes", "sa", "son", "ses", "notre", "nos", "votre", "vos", "leur", "leurs") // l10n: not text (words Robot hears)
    private val ELIDED = Regex("^(?:d|l|qu|j|m|t|s|n|c)'") // l10n: not text (a parser's pattern)

    private fun isName(who: String, lang: Lang): Boolean {
        val said = who.split(' ').filter { it.isNotEmpty() }
        val words = said.map { foldSame(it) }
        if (words.isEmpty()) return false
        val whose = if (lang == Lang.FR) WHOSE_FR else WHOSE_EN
        val never = if (lang == Lang.FR) NEVER_FR else NEVER_EN
        if (words.size == 1 && words[0] in whose) return false
        val from = if (words.size > 1 && words[0] in whose) 1 else 0
        return (from until words.size).all { i ->
            words[i] !in never && !(lang == Lang.FR && said[i].first().isLowerCase() && ELIDED.containsMatchIn(words[i]))
        }
    }

    private fun nameLike(who: String, lang: Lang): Boolean {
        if (!isName(who, lang)) return false
        val f = foldSame(who)
        return if (lang == Lang.FR) who.first().isUpperCase() || !NOT_A_NAME_FR.containsMatchIn(f) else f !in NOT_A_NAME_EN
    }

    /** At least one clock time in [words] (a plan needs one: "dinner with Sam on Friday" alone isn't a plan for their Robot). */
    /** Whether [words] are only a day or time ("on Friday", « vendredi »), small words aside. */
    private fun onlyWhen(words: String, now: ZonedDateTime, lang: Lang): Boolean {
        val found = WhenParser.find(words, now, lang).filter { it.dated || it.clock }
        if (found.isEmpty()) return false
        var rest = words
        for (m in found) rest = rest.replaceFirst(m.said, " ")
        return rest.split(' ').filter { it.isNotBlank() }.all { foldSame(it) in DAY_GLUE }
    }

    private fun hasClock(words: String, now: ZonedDateTime, lang: Lang): Boolean = WhenParser.find(words, now, lang).any { it.clock }

    /**
     * [text] without lead-ins and tail words, both as said and folded (lower case, no accents, ’ as '), the same length so a
     * match's range on the folded words cuts the words as said. Null when nothing is left.
     */
    private fun trimmed(text: String): Pair<String, String>? {
        var o = text.replace(SPACES, " ").trim().trimEnd('?', '!', '.', ',', ';', ':', '…').trim()
        var f = foldSame(o)
        var again = true
        while (again) {
            again = false
            for (l in LEAD) if (f.startsWith(l)) { o = o.substring(l.length); f = f.substring(l.length); again = true }
            // polish-r2r-6-b (L3): "no, thanks", « non, merci » is the message itself ("tell them no, thanks").
            for (t in TAIL) if (f.endsWith(t) && !(t.startsWith(",") && NO_THANKS.containsMatchIn(f.dropLast(t.length)))) { o = o.substring(0, o.length - t.length); f = f.substring(0, f.length - t.length); again = true }
            // r2r-msg-1-c: a comma left before what was dropped ("…des chips, s'il vous plaît").
            val comma = f.length - f.trimEnd(',', ' ').length
            if (comma > 0 && again) { o = o.substring(0, o.length - comma); f = f.substring(0, f.length - comma) }
        }
        // r2r-msg-1-c: the infinitive after a polite form, or vous (« peux-tu demander », « demandez », « posez »), reads as the verb.
        val verb = f.substringBefore(' ')
        if (verb.length < f.length) VERB_FORMS[verb]?.let { tu -> o = tu + o.substring(verb.length); f = tu + f.substring(verb.length) }
        return if (f.isBlank()) null else o to f
    }

    /** [text] names a kind of file (FILE_WORDS): no file command is read without one (review-files-link-asks L5). */
    fun namesFile(text: String): Boolean = FILE_WORDS.containsMatchIn(foldSame(text))

    /** Lower case without accents, one character for one (so ranges carry over to the words as said). */
    fun foldSame(s: String): String = buildString(s.length) {
        for (c in s) {
            val n = Fold.plain(c.toString())
            append(
                when {
                    c == '’' -> '\''
                    n.length == 1 -> n[0]
                    else -> c
                }
            )
        }
    }

    /** The language a command was matched in (its rule's). */
    fun lang(c: LinkCommand): Lang = c.lang
}
