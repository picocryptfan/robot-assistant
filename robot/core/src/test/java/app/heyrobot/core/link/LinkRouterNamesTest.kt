// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.Person
import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZonedDateTime

/**
 * r2r-msg-1, second round (check-r2r-msg-1.md, findings 1 to 4 and 6): who your words name, with people paired the way the
 * app pairs them (PanelLinkAsk.kt:97: LinkPeople.isPaired over your People and pairings, so ContactMatcher's alias, EXACT,
 * PREFIX, WORD and FUZZY matches), where LinkRouterQuestionTest pairs by an exact set of names. The rules this round holds to:
 * a question goes only to a paired person the words name for sure; a pronoun or a determiner is never a name; in the question
 * rules a name matches a paired name, alias or nickname by whole words, never by prefix; with a colon the name is everything
 * before it; without one the longest whole-word match wins, and a word that can't be part of a name (« de », « le ») never
 * joins it. Nobody named for sure: the words go nowhere (null: your own Robot answers; NotPaired when "X's robot" names
 * someone not paired). Default kept from job 1: the words go as said from the first word after the name (« de venir souper »).
 */
class LinkRouterNamesTest {
    private val now = ZonedDateTime.parse("2026-10-21T10:00:00-03:00[America/Halifax]")
    private var ids = 0
    private val nothing = "null"

    /** Someone in your People, with [aliases] (what you call them: "Mom", « ma mère »). */
    private fun person(name: String, vararg aliases: String) = Person("p-${++ids}", name, aliases = aliases.toList())

    /** An active pairing you said is [p]. */
    private fun view(p: Person) = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE, 1_789_999_200L, p.name, p.id,
        Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)

    /** What goes for [text] with [people] paired, matched as the app matches them. */
    private fun r(text: String, people: List<Person>, files: Boolean = false, known: ((String) -> Boolean)? = null): LinkCommand? {
        val views = people.map { view(it) }
        if (known != null) return LinkRouter.route(text, now, files, known) { LinkPeople.isPaired(it, views, people) }
        return LinkRouter.route(text, now, files) { LinkPeople.isPaired(it, views, people) }
    }

    /** What the router made of a phrase, words and all (LinkCommand's own toString never shows your words). */
    private fun shown(c: LinkCommand?): String = when (c) {
        null -> "null"
        is LinkCommand.Ask -> "Ask(${c.who}, ${c.kind}, ${c.details}, ${c.lang})"
        is LinkCommand.NotYet -> "NotYet(${c.who}, ${c.lang})"
        is LinkCommand.NotPaired -> "NotPaired(${c.who}, ${c.lang})"
        else -> c.toString()
    }
    private fun ask(who: String, kind: LinkAskKind, details: String, lang: Lang) =
        shown(LinkCommand.Ask(who = who, kind = kind, details = details, lang = lang))
    private fun q(who: String, details: String, lang: Lang = Lang.EN) = ask(who, LinkAskKind.QUESTION, details, lang)
    private fun notYet(who: String, lang: Lang) = shown(LinkCommand.NotYet(who = who, lang = lang))
    private fun notPaired(who: String, lang: Lang) = shown(LinkCommand.NotPaired(who = who, lang = lang))

    /** Every phrase at once with [people] paired, so one failure shows them all, as "what you say -> what goes". */
    private fun routes(people: List<Person>, cases: List<Pair<String, String>>, files: Boolean = false, known: ((String) -> Boolean)? = null) = assertEquals(
        cases.map { "${it.first} -> ${it.second}" },
        cases.map { "${it.first} -> ${shown(r(it.first, people, files, known))}" })

    /**
     * Findings 1 and 4, fails on 62128db01: a pronoun is read as a name and PREFIX (People.kt:123) pairs it: "me" is Mel, "her"
     * is Hermine, the "thi" of "this robot" is Thierry, the "hi" of "his robot" is Hilary, « me » is Mel and « lui » is Luis.
     * "ask NAME a question" (LinkRouter.kt:122) and the catch for their Robot (202-208) then send your words to
     * them as a question.
     */
    @Test fun aPronounIsNeverAName() = routes(
        listOf(person("Mel"), person("Hermine Roy"), person("Thierry Cormier"), person("Hilary"), person("Luis Moreno")),
        listOf(
            "ask me a question about capitals" to nothing,
            "can you ask me a question about history" to nothing,
            "ask me a question: what's the capital of Peru?" to nothing,
            "ask her a question about the trip" to nothing,
            "ask this robot to set a timer" to nothing,
            "ask his robot to bring chips" to nothing,
            "demande au robot de me rappeler d'acheter du lait" to nothing,
            "demande au robot de lui dire que j'arrive" to nothing,
        ),
    )

    /**
     * Finding 2, fails on 62128db01: « pose une question à NAME » (LinkRouter.kt:123) reads only the first word as the name,
     * colon or not (NAME is lazy and the colon optional), so « ma » pairs by PREFIX with Marc or Marie, « mon » with Monique,
     * and « Marie Ève » goes to a Marie with « Ève » in the words.
     */
    @Test fun aQuestionTakesTheWholeName() = routes(
        listOf(person("Marc Leblanc"), person("Marie Tremblay"), person("Marie-Ève Gagnon"), person("Monique Roy")),
        listOf(
            "pose une question à ma mère : tu viens ?" to nothing,
            "pose une question à ma mère tu viens ce soir" to nothing,
            "pose une question à mon frère : tu viens ?" to nothing,
            "pose une question à Marie Ève : tu viens ?" to q("Marie Ève", "tu viens", Lang.FR),
            "pose une question à Marie Ève tu viens ce soir" to q("Marie Ève", "tu viens ce soir", Lang.FR),
        ),
    )

    /**
     * Finding 2, fails on 62128db01: with a colon the name is everything before it, so what you call someone, possessive and
     * all (an alias, ContactMatcher.POSSESSIVE), names them; today « ma » alone is the name and « mère » goes in the words.
     */
    @Test fun anAliasBeforeTheColonIsTheName() = routes(
        listOf(person("Diane Roy", "ma mère"), person("Marc Leblanc")),
        listOf("pose une question à ma mère : tu viens ?" to q("ma mère", "tu viens", Lang.FR)),
    )

    /**
     * Finding 3, fails on 62128db01: the French catch (LinkRouter.kt:149-150) tries names of 3, 2, then 1 words, and
     * WORD (People.kt:124) lets « de » start Desrosiers and « le » start Leblanc: Jean-Paul gets « venir souper » meant for Paul,
     * and « le numéro de la salle » loses its « le », gets past the thing guard (153) and goes as a question.
     */
    @Test fun aWordThatCantBeANameNeverJoinsIt() = routes(
        listOf(person("Paul"), person("Jean-Paul Desrosiers"), person("Marc Leblanc")),
        listOf(
            "demande au robot de Paul de venir souper" to q("Paul", "de venir souper", Lang.FR),
            "demande au robot de Jean-Paul de venir souper" to q("Jean-Paul", "de venir souper", Lang.FR),
            "demande au robot de Jean-Paul Desrosiers de venir souper" to q("Jean-Paul Desrosiers", "de venir souper", Lang.FR),
            "demande au robot de Marc le numéro de la salle" to notYet("Marc", Lang.FR),
        ),
    )

    /**
     * Finding 6, fails on 62128db01: words that start with a determiner or a possessive are taken for a thing asked for
     * (THING_EN and THING_FR, LinkRouter.kt:152-153) and come back NotYet, though they hold a question.
     */
    @Test fun wordsThatStartWithADeterminerStillGo() = routes(
        listOf(person("Sam Roy"), person("Léa Gagnon")),
        listOf(
            "ask Sam's robot a quick question: are you coming?" to q("Sam", "a quick question: are you coming"),
            "ask Sam's robot my mom wants to know if you're coming" to q("Sam", "my mom wants to know if you're coming"),
            "demande au robot de Léa : le souper est à quelle heure ?" to q("Léa", "le souper est à quelle heure", Lang.FR),
            "demande au robot de Léa ma mère veut savoir si tu viens" to q("Léa", "ma mère veut savoir si tu viens", Lang.FR),
        ),
    )

    /**
     * Guard (passes today): what job 1 got right holds with people paired as the app pairs them: one word of a name, an alias
     * or a longer name sends your words as a question, cards still go first, a thing asked for stays NotYet, and a Robot you
     * aren't paired with is NotPaired.
     */
    @Test fun whatJobOneGotRightStillHolds() = routes(
        listOf(person("Sam Roy"), person("Léa Gagnon"), person("Diane Roy", "Mom", "Maman"), person("Paul"),
            person("Jean-Paul Desrosiers"), person("Oncle Bob"), person("Marie-Ève Gagnon")),
        listOf(
            "ask Sam's Robot to bring chips" to q("Sam", "to bring chips"),
            "demande au Robot de Léa d'apporter des chips" to q("Léa", "d'apporter des chips", Lang.FR),
            "ask Sam a question: can you bring chips?" to q("Sam", "can you bring chips"),
            "pose une question à Léa : tu viens ce soir ?" to q("Léa", "tu viens ce soir", Lang.FR),
            "ask my mom a question: are you coming?" to q("my mom", "are you coming"),
            "ask Marie Ève a question: are you coming?" to q("Marie Ève", "are you coming"),
            "ask Paul's robot to come for dinner" to q("Paul", "to come for dinner"),
            "ask Jean Paul's robot to come for dinner" to q("Jean Paul", "to come for dinner"),
            "demande au robot d'Oncle Bob d'apporter des chips" to q("Oncle Bob", "d'apporter des chips", Lang.FR),
            "ask Sam's robot if they're free Friday" to ask("Sam", LinkAskKind.FREE_BUSY, "Friday", Lang.EN),
            "demande au robot de Léa si elle est libre vendredi" to ask("Léa", LinkAskKind.FREE_BUSY, "vendredi", Lang.FR),
            "ask Sam's robot where the party is" to q("Sam", "where the party is"),
            "ask Mom's robot for the lasagna recipe" to notYet("Mom", Lang.EN),
            "demande au robot de maman la recette de lasagne" to notYet("maman", Lang.FR),
            "ask Zed's robot to bring chips" to notPaired("Zed", Lang.EN),
            "demande au robot de Zed d'apporter des chips" to notPaired("Zed", Lang.FR),
        ),
    )

    /**
     * r2r-msg-1-c, break 1 (check-r2r-msg-1-b.md), fails on 89702cdd2: a possessive or "the" before a common word is read as a
     * name and LinkPeople.isPaired pairs it through ContactMatcher's PREFIX, WORD or FUZZY (People.kt:123-125): "my son" is
     * Sonia, "the car" and "my car" Caroline, "the van" Vanessa, "the guys" Guy, "my man" Manon, "my bro" Brody, « mon char »
     * Monique Charron, on the question, free/busy and plan paths. The call (163.16): a name pairs only by its exact name, alias
     * or nickname; nobody named so is null, or NotPaired when "X's robot" names them.
     */
    @Test fun aCommonWordIsNeverSomeonePaired() = routes(
        listOf(person("Sonia Roy"), person("Caroline Roy"), person("Vanessa Roy"), person("Guy Martin"), person("Manon Roy"),
            person("Brody Smith"), person("Monique Charron")),
        listOf(
            "ask my son a question about his homework" to nothing,
            "is my son free Saturday" to nothing,
            "invite my son to lunch tomorrow at noon" to nothing,
            "plan dinner with my son tomorrow at 7" to nothing,
            "ask my son's robot to bring chips" to notPaired("my son", Lang.EN),
            "is the car free Saturday" to nothing,
            "when is the car free" to nothing,
            "is my car free Saturday" to nothing,
            "is the van free tomorrow" to nothing,
            "ask the guys a question about Friday" to nothing,
            "ask my man a question: are you coming?" to nothing,
            "ask my bro's robot to bring chips" to notPaired("my bro", Lang.EN),
            "est-ce que mon char est libre samedi" to nothing,
            "quand est-ce que mon char est libre" to nothing,
        ),
    )

    /**
     * r2r-msg-1-c, break 2, fails on 89702cdd2: a short name or a typo that is no one's exact name, alias or nickname still pairs
     * through PREFIX or FUZZY: "Al" is Alex Martin, "Mel" Mélanie Roy, « Marie » Marie-Ève Gagnon, "Samm" Sam. It goes nowhere
     * (null), or NotPaired when "X's robot" names them, never to another person.
     */
    @Test fun aShortNameOrATypoIsNeverSomeoneElse() = routes(
        listOf(person("Alex Martin"), person("Marie-Ève Gagnon"), person("Mélanie Roy"), person("Sam")),
        listOf(
            "ask Al's robot to bring chips" to notPaired("Al", Lang.EN),
            "ask Al a question: are you coming?" to nothing,
            "is Al free Friday" to nothing,
            "is Mel free Friday" to nothing,
            "pose une question à Al : tu viens ?" to nothing,
            "demande au robot de Marie d'apporter des chips" to notPaired("Marie", Lang.FR),
            "Marie est libre vendredi" to nothing,
            "ask Samm's robot to bring chips" to notPaired("Samm", Lang.EN),
            "demande au robot de Samm d'apporter des chips" to notPaired("Samm", Lang.FR),
        ),
    )

    /**
     * r2r-msg-1-c, break 3, fails on 89702cdd2: "ask X's robot to plan|for|about …" (LinkRouter.kt:213, 270-275) takes any X as
     * named, skipping isName and the pairing: the "thi" of "this robot" makes a plan for Thierry, the "hi" of "his robot" one
     * for Hilary, the "it" of "its robot" one for whoever the card finds. A pronoun names nobody on the plan path either.
     */
    @Test fun thePlanPathNamesNoPronoun() = routes(
        listOf(person("Thierry Cormier"), person("Hilary Roy"), person("Sam")),
        listOf(
            "ask this robot to plan dinner tomorrow at 7" to nothing,
            "ask this robot for a table tomorrow at 7" to nothing,
            "ask his robot about lunch tomorrow at noon" to nothing,
            "ask its robot about dinner tomorrow at 7" to nothing,
        ),
    )

    /**
     * r2r-msg-1-c, break 4, fails on 89702cdd2: a paired French name holding « de » can't be said, as isName (LinkRouter.kt:350)
     * keeps « de » out of every name: « Marie de Rivière » goes as Marie with « de Rivière » in the words (another Marie paired
     * or not), or nowhere; « Jean de Brébeuf s'il est libre » goes as a question, not free/busy. Said whole, the exact name is
     * the name.
     */
    @Test fun aFrenchNameWithDeIsSaidWhole() = routes(
        listOf(person("Marie de Rivière"), person("Marie Tremblay"), person("Jean de Brébeuf")),
        listOf(
            "demande au robot de Marie de Rivière d'apporter des chips" to q("Marie de Rivière", "d'apporter des chips", Lang.FR),
            "pose une question à Marie de Rivière : tu viens ?" to q("Marie de Rivière", "tu viens", Lang.FR),
            "est-ce que Marie de Rivière est libre vendredi" to ask("Marie de Rivière", LinkAskKind.FREE_BUSY, "vendredi", Lang.FR),
            "demande au robot de Jean de Brébeuf s'il est libre vendredi" to
                ask("Jean de Brébeuf", LinkAskKind.FREE_BUSY, "vendredi", Lang.FR),
            "pose une question à Jean de Brébeuf : tu viens souper ?" to q("Jean de Brébeuf", "tu viens souper", Lang.FR),
            "est-ce que Jean de Brébeuf est libre demain" to ask("Jean de Brébeuf", LinkAskKind.FREE_BUSY, "demain", Lang.FR),
        ),
    )

    /**
     * r2r-msg-1-c guards, pass on 89702cdd2 and must still: what the check saw hold. A pronoun is nobody ("is he free Friday"
     * with Henri paired), capitals and lower case change nothing, a nickname is a name ("Bob" for Robert Smith, "Mel" for
     * Mélanie Roy), and a word after a name that can't be in it stays in the words (« de venir souper » with Paul paired).
     */
    @Test fun whatTheCheckSawHoldStillHolds() = routes(
        listOf(person("Henri Cormier"), Person("p-bob", "Robert Smith", nicknames = listOf("Bob")),
            Person("p-mel", "Mélanie Roy", nicknames = listOf("Mel")), person("Sam"), person("Paul"), person("Jean-Paul Desrosiers")),
        listOf(
            "is he free Friday" to nothing,
            "when is he free" to nothing,
            "est-ce qu'il est libre vendredi" to nothing,
            "ask Bob's robot to bring chips" to q("Bob", "to bring chips"),
            "demande au robot de Bob d'apporter des chips" to q("Bob", "d'apporter des chips", Lang.FR),
            "is Mel free Friday" to ask("Mel", LinkAskKind.FREE_BUSY, "Friday", Lang.EN),
            "ask me a question about Mel" to nothing,
            "ASK SAM'S ROBOT TO BRING CHIPS" to q("SAM", "TO BRING CHIPS"),
            "ask sam's robot to bring chips" to q("sam", "to bring chips"),
            "demande au robot de Paul de venir souper" to q("Paul", "de venir souper", Lang.FR),
            "DEMANDE AU ROBOT DE PAUL DE VENIR SOUPER" to q("PAUL", "DE VENIR SOUPER", Lang.FR),
        ),
    )

    /**
     * r2r-msg-1-c, breaks 5 to 7 (low; a commit of their own, to revert if left), fail on 89702cdd2: a comma after "X's robot"
     * or « robot de Léa » (THEIR_ROBOT takes only a colon or a space); vous and polite forms (« demandez », « peux-tu demander »,
     * « posez »: every rule starts at « demande » or « pose »); « Paul sa femme » (« sa » joins the name and PREFIX pairs
     * « Paul sa » with Paul Savard); « s'il vous plaît » and « svp » kept in the words.
     */
    @Test fun commasPoliteFormsAndPleaseAreNotPartOfTheAsk() = routes(
        listOf(person("Sam"), person("Léa"), person("Paul"), person("Paul Savard")),
        listOf(
            "ask Sam's robot, can you bring chips?" to q("Sam", "can you bring chips"),
            "ask Sam's robot, bring chips" to q("Sam", "bring chips"),
            "ask Zed's robot, can you bring chips?" to notPaired("Zed", Lang.EN),
            "demande au robot de Léa, peux-tu apporter des chips ?" to q("Léa", "peux-tu apporter des chips", Lang.FR),
            "peux-tu demander au robot de Léa d'apporter des chips ?" to q("Léa", "d'apporter des chips", Lang.FR),
            "demandez au robot de Léa d'apporter des chips" to q("Léa", "d'apporter des chips", Lang.FR),
            "pouvez-vous demander au robot de Léa si elle est libre vendredi" to ask("Léa", LinkAskKind.FREE_BUSY, "vendredi", Lang.FR),
            "posez une question à Léa : vous venez ce soir ?" to q("Léa", "vous venez ce soir", Lang.FR),
            "pose une question à Paul sa femme vient-elle ?" to q("Paul", "sa femme vient-elle", Lang.FR),
            "demande au robot de Léa d'apporter des chips, s'il vous plaît" to q("Léa", "d'apporter des chips", Lang.FR),
            "demande au robot de Léa d'apporter des chips svp" to q("Léa", "d'apporter des chips", Lang.FR),
        ),
    )

    /**
     * r2r-msg-1-d, break 1 (check-r2r-msg-1-c), fails on 8e87a57d1: with Sam Roy and Sam Lee both paired, firstNamed gives null
     * (two share "Sam", LinkAsk.kt:277), so paired("Sam") is false and ASK_ROBOTS says NotPaired for any nameLike words
     * (LinkRouter.kt:312): Robot says "Sam isn't paired". Two people whose whole first name it is give null (the model's path,
     * as on 2.0); "not paired" only when nobody paired is named. Either Sam by full name still goes to that Sam.
     */
    @Test fun aFirstNameTwoPairedPeopleShareIsNeverNotPaired() = routes(
        listOf(person("Sam Roy"), person("Sam Lee"), person("Léa")),
        listOf(
            "ask Sam's robot to bring chips" to nothing,
            "ask Sam’s robot to bring chips" to nothing,
            "ask Sams robot to bring chips" to nothing,
            "ask Sam's robot, can you bring chips?" to nothing,
            "ask Sam's robot for the lasagna recipe" to nothing,
            "is Sam free Friday" to nothing,
            "demande au robot de Sam d'apporter des chips" to nothing,
            "demandez au robot de Sam d'apporter des chips" to nothing,
            "Pourriez-vous demander au robot de Sam d'apporter des chips ?" to nothing,
            "est-ce que Sam est libre vendredi" to nothing,
            "ask Sam Roy's robot to bring chips" to q("Sam Roy", "to bring chips"),
            "demande au robot de Sam Lee d'apporter des chips" to q("Sam Lee", "d'apporter des chips", Lang.FR),
            "ask Léa's robot to bring chips" to q("Léa", "to bring chips"),
            "ask Zed's robot to bring chips" to notPaired("Zed", Lang.EN),
        ),
    )

    /**
     * r2r-msg-1-d, break 2 (163.20 a), fails on 8e87a57d1: firstNamed takes only the stored name's first word (LinkAsk.kt:282,
     * substringBefore(' ')), so Marie Ève Gagnon's first name is « Marie »: « robot de Marie Ève » pairs « Marie » and the words
     * start « Ève … »; "Mary Ann", "Jean Paul" and « Jean-Paul » pair nobody ("isn't paired", or null). The stored name's
     * leading words, short of the whole name, are its first name, the longest said one first.
     */
    @Test fun aFirstNameOfTwoWordsIsSaidWhole() = routes(
        listOf(person("Marie Ève Gagnon"), person("Mary Ann Smith"), person("Jean Paul Tremblay")),
        listOf(
            "demande au robot de Marie Ève d'apporter des chips" to q("Marie Ève", "d'apporter des chips", Lang.FR),
            "Pourriez-vous demander au robot de Marie Ève d'apporter des chips ?" to q("Marie Ève", "d'apporter des chips", Lang.FR),
            "est-ce que Marie Ève est libre vendredi" to ask("Marie Ève", LinkAskKind.FREE_BUSY, "vendredi", Lang.FR),
            "demande au robot de Jean-Paul d'apporter des chips" to q("Jean-Paul", "d'apporter des chips", Lang.FR),
            "demande au robot de Jean Paul de venir souper" to q("Jean Paul", "de venir souper", Lang.FR),
            "ask Mary Ann's robot to bring chips" to q("Mary Ann", "to bring chips"),
            "is Mary Ann free Friday" to ask("Mary Ann", LinkAskKind.FREE_BUSY, "Friday", Lang.EN),
            "ask Jean Paul's robot to bring chips" to q("Jean Paul", "to bring chips"),
            "ask Mary Ann Smith's robot to bring chips" to q("Mary Ann Smith", "to bring chips"),
        ),
    )

    /**
     * r2r-msg-1-d, break 3 (low, already on 2.0), fails on 8e87a57d1: nameLike accepts "and" (LinkRouter.kt:366), so "ask Sam
     * and Léa's robot …" says "Sam and Léa isn't paired". Two or more people named together give null: one Robot at a time.
     */
    @Test fun twoPeopleNamedTogetherGoNowhere() = routes(
        listOf(person("Sam"), person("Léa")),
        listOf(
            "ask Sam and Léa's robot to bring chips" to nothing,
            "ask Sam and Zed's robot to bring chips" to nothing,
            "ask Sam and Léa's robots to bring chips" to nothing,
            "demande au robot de Sam et Léa d'apporter des chips" to nothing,
            "demande aux robots de Sam et Léa d'apporter des chips" to nothing,
            "ask Léa's robot to bring chips" to q("Léa", "to bring chips"),
        ),
    )

    /**
     * r2r-msg-1-d guards, pass on 8e87a57d1 (check-r2r-msg-1-c's held cases, 163.16's names): the whole first name of one paired
     * person ("Sam" for Sam Roy) with 's, ’s or no apostrophe and a pronoun beside it; a typo is never them; « Marie » isn't
     * Marie-Ève, « Marie Ève » is; « Marie » is Marie Tremblay when she's paired too.
     */
    @Test fun whatRoundCHeldStillHolds() {
        routes(listOf(person("Sam Roy"), person("Marie-Ève Gagnon")), listOf(
            "ask Sam's robot to bring chips" to q("Sam", "to bring chips"),
            "ask Sam’s robot to bring chips" to q("Sam", "to bring chips"),
            "ask Sams robot to bring chips" to q("Sam", "to bring chips"),
            "ask Sam's robot if he can bring chips" to q("Sam", "if he can bring chips"),
            "demande au robot de Sam s'il peut apporter des chips" to q("Sam", "s'il peut apporter des chips", Lang.FR),
            "ask Samm's robot to bring chips" to notPaired("Samm", Lang.EN),
            "ask Sam Roy's robot to bring chips" to q("Sam Roy", "to bring chips"),
            "demande au robot de Marie d'apporter des chips" to notPaired("Marie", Lang.FR),
            "demande au robot de Marie Ève d'apporter des chips" to q("Marie Ève", "d'apporter des chips", Lang.FR),
            "demande au robot de Marie-Ève d'apporter des chips" to q("Marie-Ève", "d'apporter des chips", Lang.FR),
        ))
        routes(listOf(person("Marie-Ève Gagnon"), person("Marie Tremblay")), listOf(
            "demande au robot de Marie d'apporter des chips" to q("Marie", "d'apporter des chips", Lang.FR),
        ))
    }

    /**
     * r2r-msg-1-e, break 1 (check-r2r-msg-1-d), fails on aaa20913b: rule 127 (LinkRouter.kt:127) reads the folded text, where
     * « ou » (or) is « où » (where), a question word, so « robot de Sam ou Léa d'apporter des chips » sends Sam a card asking
     * « ou Léa d'apporter des chips ». « ou » before another name (paired, or after « de » or « à celui de ») ends the ask:
     * nobody, the model's path. The English row passes today and stays.
     */
    @Test fun ouBetweenTwoNamesSendsNobody() {
        routes(listOf(person("Sam Roy"), person("Léa")), listOf(
            "demande au robot de Sam ou Léa d'apporter des chips" to nothing,
            "demande au robot de Sam OU Léa d'apporter des chips" to nothing,
            "Demande au robot de Sam ou de Léa d'apporter des chips" to nothing,
            "demande au robot de Sam ou à celui de Léa où est la fête" to nothing,
            "demande au robot de Sam ou Léa où est la fête" to nothing,
            "demande au robot de Léa ou Sam s'il est libre vendredi" to nothing,
            "demande au robot de Sam Roy ou Léa d'apporter des chips" to nothing,
            "Demandez au robot de Sam ou Léa d'apporter des chips" to nothing,
            "Demandez au robot de Sam ou de Léa d'apporter des chips" to nothing,
            "Pouvez-vous demander au robot de Sam ou Léa s'il est libre vendredi ?" to nothing,
            "ask Sam or Léa's robot to bring chips" to nothing,
        ))
        routes(listOf(person("Sam Roy"), person("Sam Lee"), person("Léa")), listOf(
            "demande au robot de Sam Roy ou Léa d'apporter des chips" to nothing,
        ))
    }

    /**
     * r2r-msg-1-e, break 2 (check-r2r-msg-1-d), fails on aaa20913b: THEIR_ROBOT (LinkRouter.kt:237, read at 309) takes all the
     * words after "Sam's robot" or « robot de Sam, » as the question, so "ask Sam's robot or Léa's robot where the party is"
     * sends Sam a card naming Léa. "or", "and" or a comma before another person's Robot or name ends the ask: nobody.
     */
    @Test fun anotherRobotOrNameAfterTheFirstSendsNobody() = routes(
        listOf(person("Sam Roy"), person("Léa")),
        listOf(
            "ask Sam's robot or Léa's robot where the party is" to nothing,
            "ask Sam's robot and Léa's robot to bring chips" to nothing,
            "ask Sam's robot, Léa's robot and Max's robot to bring chips" to nothing,
            "demande au robot de Sam, Léa et Max d'apporter des chips" to nothing,
            "Demandez au robot de Sam, Léa et Max d'apporter des chips" to nothing,
        ),
    )

    /**
     * r2r-msg-1-e guards, pass on aaa20913b: « où » with or without its accent starts a question (a typed « ou est Léa » stays
     * one), « ou », "or" and "and" inside a question to one person stay in it, one person's asks go as before, and two people
     * named together still go nowhere.
     */
    @Test fun whatRoundDHeldStillHolds() = routes(
        listOf(person("Sam Roy"), person("Léa")),
        listOf(
            "demande au robot de Sam où Léa a mis les clés" to q("Sam", "où Léa a mis les clés", Lang.FR),
            "demande au robot de Sam ou est Léa" to q("Sam", "ou est Léa", Lang.FR),
            "Demande au robot de Léa OÙ est la fête" to q("Léa", "OÙ est la fête", Lang.FR),
            "Demandez au robot de Léa où est la fête" to q("Léa", "où est la fête", Lang.FR),
            "demande au robot de Léa si c'est vendredi ou samedi" to q("Léa", "si c'est vendredi ou samedi", Lang.FR),
            "Demandez au robot de Léa si c'est vendredi ou samedi" to q("Léa", "si c'est vendredi ou samedi", Lang.FR),
            "demande au robot de Léa si elle veut de la pizza ou des sushis" to q("Léa", "si elle veut de la pizza ou des sushis", Lang.FR),
            "demande au robot de Léa si Sam ou Max vient" to q("Léa", "si Sam ou Max vient", Lang.FR),
            "ask Léa's robot whether Sam or Max is coming" to q("Léa", "whether Sam or Max is coming"),
            "ask Léa's robot where and when the party is" to q("Léa", "where and when the party is"),
            "demande au robot de Sam d'apporter des chips" to q("Sam", "d'apporter des chips", Lang.FR),
            "demande au robot de Sam Roy où est la fête" to q("Sam Roy", "où est la fête", Lang.FR),
            "ask Sam's robot where the party is" to q("Sam", "where the party is"),
            "ask Sam and Léa's robots if they're free Friday" to nothing,
            "demande au robot de Sam et Léa d'apporter des chips" to nothing,
        ),
    )

    /**
     * r2r-msg-1-f, break 1 (check-r2r-msg-1-e), fails on 744143651: another() (LinkRouter.kt:246-256) reads only the one word
     * right after "or", "and", « ou », « et » or a comma, so "also", "as well as", "maybe", "and/or", "&", "then", « ainsi qu'à »,
     * « puis à » or « peut-être » before the second person's Robot leave Sam a card meant for two. However they're joined, a
     * second person named to be asked before the question starts sends nobody.
     */
    @Test fun moreWordsBeforeASecondRobotSendNobody() {
        routes(listOf(person("Sam Roy"), person("Léa")), listOf(
            "ask Sam's robot and also Léa's robot where the party is" to nothing,
            "ask Sam's robot as well as Léa's robot where the party is" to nothing,
            "ask Sam's robot or maybe Léa's robot where the party is" to nothing,
            "ask Sam's robot and/or Léa's robot where the party is" to nothing,
            "ask Sam's robot & Léa's robot where the party is" to nothing,
            "ask Sam's robot, then Léa's robot, where the party is" to nothing,
            "demande au robot de Sam ainsi qu'à celui de Léa où est la fête" to nothing,
            "demande au robot de Sam puis à celui de Léa où est la fête" to nothing,
            "demande au robot de Sam ou peut-être de Léa d'apporter des chips" to nothing,
            "Demandez au robot de Sam ainsi qu'à celui de Léa où est la fête" to nothing,
            "Demandez au robot de Sam puis à celui de Léa d'apporter des chips" to nothing,
        ))
        routes(listOf(person("Sam Roy"), person("Sam Lee"), person("Léa")), listOf(
            "ask Sam Roy's robot and also Léa's robot where the party is" to nothing,
            "demande au robot de Sam Lee puis à celui de Léa où est la fête" to nothing,
        ))
    }

    /**
     * r2r-msg-1-f, break 2 (check-r2r-msg-1-e, nobody on develop/2.0 either), fails on 744143651: after « ou », ANOTHER
     * (LinkRouter.kt:238) skips only « de », « d' » or « à celui de », so the « à » of « ou à Léa » or the « bien » of « ou bien
     * de Léa » is read as the second person, isn't one, and Sam gets the card. English "or else" is the same break.
     */
    @Test fun aWordAfterOuBeforeTheSecondNameSendsNobody() = routes(
        listOf(person("Sam Roy"), person("Léa")),
        listOf(
            "demande au robot de Sam ou à Léa d'apporter des chips" to nothing,
            "demande au robot de Sam ou bien de Léa d'apporter des chips" to nothing,
            "demande au robot de Sam ou bien à Léa où est la fête" to nothing,
            "Demandez au robot de Sam ou à Léa d'apporter des chips" to nothing,
            "Demandez au robot de Sam ou bien de Léa s'il est libre vendredi" to nothing,
            "ask Sam's robot, or else Léa's robot, where the party is" to nothing,
        ),
    )

    /**
     * r2r-msg-1-f, break 3 (check-r2r-msg-1-e), fails on 744143651: TOGETHER_FR (LinkRouter.kt:233) lets any word but a question
     * word stand between the name and « et », and « si » isn't one, so « robot de Léa si et quand … » reads as two people and goes
     * to the model; another() (:254) takes any capitalised word for a name, so in capitals the « EST » after « OU », or the
     * "WHERE" after "ROBOT,", is a second person. All ask Léa: a name is someone paired or known, not a capital.
     */
    @Test fun capitalsAndSiEtQuandStillAskOnePerson() = routes(
        listOf(person("Sam Roy"), person("Léa")),
        listOf(
            "demande au robot de Léa si et quand elle peut venir" to q("Léa", "si et quand elle peut venir", Lang.FR),
            "Demandez au robot de Léa si et quand elle peut venir" to q("Léa", "si et quand elle peut venir", Lang.FR),
            "DEMANDE AU ROBOT DE LÉA OU EST LA FÊTE" to q("LÉA", "OU EST LA FÊTE", Lang.FR),
            "DEMANDEZ AU ROBOT DE LÉA OU EST LA FÊTE" to q("LÉA", "OU EST LA FÊTE", Lang.FR),
            "ASK LÉA'S ROBOT, WHERE IS THE PARTY" to q("LÉA", "WHERE IS THE PARTY"),
            "ask Léa's robot if and when she can come" to q("Léa", "if and when she can come"),
        ),
    )

    /**
     * r2r-msg-1-f, break 4 (check-r2r-msg-1-e, the same on develop/2.0), fails on 744143651: "ask both Sam's robot and Léa's
     * robot" reads "both Sam" as the Robot's name, nobody is paired under it, and Robot says "not paired". Two people asked:
     * nobody, without that message.
     */
    @Test fun bothBeforeTwoRobotsSendsNobodyWithoutNotPaired() = routes(
        listOf(person("Sam Roy"), person("Léa")),
        listOf(
            "ask both Sam's robot and Léa's robot where the party is" to nothing,
            "ask both Sam's robot and Léa's robot to bring chips" to nothing,
            "Ask both Sam's and Léa's robots if they're free Friday" to nothing,
            "demande à la fois au robot de Sam et à celui de Léa où est la fête" to nothing,
            "Demandez à la fois au robot de Sam et à celui de Léa d'apporter des chips" to nothing,
        ),
    )

    /**
     * r2r-msg-1-f guards, pass on 744143651: a name inside the question stays in it (check-r2r-msg-1-e's held rows); with two
     * Sams the full name picks one and the first name alone sends nothing; file asks (files on) go to one person as before, or
     * to nobody when they name two.
     */
    @Test fun namesInTheQuestionTwoSamsAndFilesStillHold() {
        routes(listOf(person("Sam Roy"), person("Léa")), listOf(
            "ask Sam's robot if Léa and I can come" to q("Sam", "if Léa and I can come"),
            "demande au robot de Sam si Léa ou moi on peut venir" to q("Sam", "si Léa ou moi on peut venir", Lang.FR),
            "Demandez au robot de Sam si Léa ou moi pouvons venir" to q("Sam", "si Léa ou moi pouvons venir", Lang.FR),
            "ask Sam's robot whether Léa or Max is bringing chips" to q("Sam", "whether Léa or Max is bringing chips"),
            "demande au robot de Léa où Sam et Max vont souper" to q("Léa", "où Sam et Max vont souper", Lang.FR),
        ))
        routes(listOf(person("Sam Roy"), person("Sam Lee"), person("Léa")), listOf(
            "ask Sam Roy's robot if Sam Lee is coming" to q("Sam Roy", "if Sam Lee is coming"),
            "demande au robot de Sam Lee où est la fête" to q("Sam Lee", "où est la fête", Lang.FR),
            "ask Sam's robot where the party is" to nothing,
        ))
        routes(listOf(person("Sam Roy"), person("Sam Lee"), person("Léa")), listOf(
            "send Sam Lee the dinner receipt" to ask("Sam Lee", LinkAskKind.FILE_SEND, "dinner receipt", Lang.EN),
            "ask Sam Lee to send me the hotel receipt" to ask("Sam Lee", LinkAskKind.FILE_ASK, "hotel receipt", Lang.EN),
            "demande à Sam Roy de m'envoyer le reçu" to ask("Sam Roy", LinkAskKind.FILE_ASK, "reçu", Lang.FR),
            "envoie à Sam le reçu du souper" to nothing,
            "send Sam Lee and Léa the dinner receipt" to nothing,
        ), files = true)
        routes(listOf(person("Sam Roy"), person("Léa")), listOf(
            "envoie à Sam ou à Léa le reçu du souper" to nothing,
        ), files = true)
    }

    /**
     * r2r-msg-1-g, break 1 (check-r2r-msg-1-f, new against 2.0), fails on 216d50462: another() (LinkRouter.kt:276-277) counts
     * a paired name only when the words after the Robot start with "or", "and", « ou », « et » or a comma and the name comes
     * right after one of those or after « à » or « de », so "then Léa", "and also Léa", "plus Léa's", "and/or Léa", « puis à
     * Léa » and « ainsi qu'à Léa », in capitals or lower case, leave Sam a question card holding the second name. A second
     * person named before the question, whatever joins them: nobody.
     */
    @Test fun aSecondPersonAfterAnyJoinerSendsNobody() = routes(
        listOf(person("Sam Roy"), person("Léa")),
        listOf(
            "ask Sam's robot then Léa where the party is" to nothing,
            "ask Sam's robot and then Léa where the party is" to nothing,
            "ask Sam's robot and also Léa where the party is" to nothing,
            "ask Sam's robot as well as Léa where the party is" to nothing,
            "ask Sam's robot as well as Léa's where the party is" to nothing,
            "ask Sam's robot or maybe Léa where the party is" to nothing,
            "ask Sam's robot plus Léa's where the party is" to nothing,
            "ask Sam's robot and/or Léa where the party is" to nothing,
            "ask sam's robot then léa where the party is" to nothing,
            "demande au robot de Sam puis à Léa où est la fête" to nothing,
            "demande au robot de Sam ainsi qu'à Léa où est la fête" to nothing,
            "demande au robot de sam puis à léa où est la fête" to nothing,
            "Demandez au robot de Sam puis à Léa d'apporter des chips" to nothing,
            "Demandez au robot de Sam ainsi qu'à Léa où est la fête" to nothing,
        ),
    )

    /**
     * r2r-msg-1-g, break 2 (check-r2r-msg-1-f, the same on 2.0), fails on 216d50462: after « ou » another() (LinkRouter.kt:
     * 277-278) takes a list only when names and joiners alternate word for word, and a name after « à » only when it's paired,
     * so « ou bien Léa », "or rather Léa's" and « ou à Olivier » (nobody paired) leave Sam a card, and « ou de Pierre » ends the
     * names at « de » (Pierre reads as an infinitive, :267). Any name after « à » or « de » before the question: nobody.
     */
    @Test fun aSecondNameAfterOuBienOrAOrDeSendsNobody() = routes(
        listOf(person("Sam Roy"), person("Léa")),
        listOf(
            "demande au robot de Sam ou bien Léa où est la fête" to nothing,
            "Demandez au robot de Sam ou bien Léa où est la fête" to nothing,
            "ask Sam's robot or rather Léa's where the party is" to nothing,
            "demande au robot de Sam ou à Olivier où est la fête" to nothing,
            "Demandez au robot de Sam ou à Olivier d'apporter des chips" to nothing,
            "demande au robot de Sam ou de Pierre où est la fête" to nothing,
        ),
    )

    /**
     * r2r-msg-1-g, break 3 (check-r2r-msg-1-f), fails on 216d50462: THEIR_ROBOT's French form (LinkRouter.kt:285) tries the
     * longest of up to 3 words as the name, so « Sam puis Léa » and « Sam Vendredi » are the Robot asked (English names end at
     * "'s robot", so this one is French only). The name asked is the paired person's name as round d matches it: a second
     * person after it sends nobody, and a capitalised word that isn't a name stays in the question.
     */
    @Test fun aFrenchNameIsThePairedNameNotTheNextWords() = routes(
        listOf(person("Sam Roy"), person("Léa")),
        listOf(
            "demande au robot de Sam puis Léa où est la fête" to nothing,
            "Demandez au robot de Sam puis Léa d'apporter des chips" to nothing,
            "demande au robot de sam puis léa où est la fête" to nothing,
            "demande au robot de Sam Vendredi ou samedi pour la fête" to q("Sam", "Vendredi ou samedi pour la fête", Lang.FR),
            "Demandez au robot de Sam Vendredi ou samedi pour la fête" to q("Sam", "Vendredi ou samedi pour la fête", Lang.FR),
        ),
    )

    /**
     * r2r-msg-1-g guards, pass on 216d50462: one Robot asked alone, names inside the question (round f's held rows), a name in
     * lower case, a capitalised word that isn't a name, and file asks (files on, as on develop/2.0 4a1a9d979) go to one person.
     */
    @Test fun oneRobotAskedAloneAndNamesInTheQuestionStillHold() {
        routes(listOf(person("Sam Roy"), person("Léa")), listOf(
            "ask Sam's robot where the party is" to q("Sam", "where the party is"),
            "demande au robot de Léa où est la fête" to q("Léa", "où est la fête", Lang.FR),
            "ask Sam's robot if Léa and Max can come" to q("Sam", "if Léa and Max can come"),
            "demande au robot de Sam si Léa puis Max passent" to q("Sam", "si Léa puis Max passent", Lang.FR),
            "Demandez au robot de Sam si Léa et Max peuvent venir" to q("Sam", "si Léa et Max peuvent venir", Lang.FR),
            "ask sam's robot where léa is" to q("sam", "where léa is"),
            "ask Sam's robot Friday or Saturday for the party" to q("Sam", "Friday or Saturday for the party"),
        ))
        routes(listOf(person("Sam Roy"), person("Léa")), listOf(
            "send Léa the dinner receipt" to ask("Léa", LinkAskKind.FILE_SEND, "dinner receipt", Lang.EN),
            "ask Sam to send me the hotel receipt" to ask("Sam", LinkAskKind.FILE_ASK, "hotel receipt", Lang.EN),
            "Demandez à Léa de m'envoyer le reçu" to ask("Léa", LinkAskKind.FILE_ASK, "reçu", Lang.FR),
        ), files = true)
    }

    /**
     * r2r-msg-1-h (check-r2r-msg-1-g, routes[0] to [7], tu and vous where the probe has them), fails on ae2ccad4a: another()
     * (LinkRouter.kt:275) ends the span at a determiner in a question too, so "my", "his", "the", « sa » end it before the second
     * person, and a question card goes to Sam. Paired: Sam, Léa; Max is in your People, not paired.
     */
    @Test fun aDeterminerBeforeASecondPersonInAQuestionSendsNobody() = routes(
        listOf(person("Sam Roy"), person("Léa")),
        listOf(
            "ask Sam's robot and my sister Léa where the party is" to nothing, // fails: "my" ends the span before Léa
            "ask Sam's robot and his sister Léa where the party is" to nothing, // fails: "his" ends it before Léa
            "ask Sam's robot then my brother Max where the party is" to nothing, // fails: "my" ends it before Max (known)
            "ask Sam's robot and the robot of Léa where the party is" to nothing, // fails: "the" ends it before "robot of Léa"
            "ask Sam's robot and my friend's robot where the party is" to nothing, // fails: "my" ends it before "friend's robot"
            "ask Sam's robot and Léa the time of the party" to nothing, // passes: Léa comes before "the"
            "demande au robot de Sam et à ma sœur Léa où est la fête" to nothing, // passes on ae2ccad4a (check g's routes[6])
            "demande au robot de Sam puis à sa blonde Léa où est la fête" to nothing, // fails: « sa » ends it before Léa
            "Demandez au robot de Sam et à ma sœur Léa où est la fête" to nothing, // vous, passes (check g's routes[9])
            "Demandez au robot de Sam puis à votre amie Léa où est la fête" to nothing, // vous, passes (check g's routes[10])
        ),
        known = { it.trim().lowercase() in setOf("max", "olivier") },
    )
}
