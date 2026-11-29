// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZonedDateTime

/**
 * r2r-msg-1 (r2r-messages.md, Jobs row 1 and Flows item 2; phone-r2r-1 Part C): what you ask someone's Robot goes as a
 * question in your words, whatever its first word. On d4d809364 a question goes only after a question word
 * (LinkRouter.kt:116-117); anything else after "Sam's Robot" falls to the catch at 134-139 and comes back NotYet ("… Other
 * requests come later", 185-190), and "ask Sam a question: …" fits no rule (null: ordinary talk for the model).
 * Default: the words keep their case and accents from the first word after the name ("to bring chips"), since the card
 * shows exactly what goes; a colon after the name and the end's "?" aren't part of them.
 * Guards (pass today): words that fit a card still make that card, a thing asked for stays NotYet, nothing else is an ask.
 */
class LinkRouterQuestionTest {
    private val now = ZonedDateTime.parse("2026-10-21T10:00:00-03:00[America/Halifax]")
    private val pairedNames = setOf("sam", "lea", "mom")
    private fun r(t: String, paired: Set<String>) = LinkRouter.route(t, now) { LinkRouter.foldSame(it.trim()) in paired }

    /** What the router made of a phrase, words and all (LinkCommand's own toString never shows your words). */
    private fun shown(c: LinkCommand?): String = when (c) {
        null -> "null"
        is LinkCommand.Ask -> "Ask(${c.who}, ${c.kind}, ${c.details}, ${c.lang})"
        else -> "${c::class.simpleName}(${c.who}, ${c.lang})"
    }
    private fun ask(who: String, kind: LinkAskKind, details: String, lang: Lang) = shown(LinkCommand.Ask(who, kind, details, lang))
    private fun q(who: String, details: String, lang: Lang = Lang.EN) = ask(who, LinkAskKind.QUESTION, details, lang)

    /** Every phrase at once, so one failure shows them all, as "what you say -> what goes". */
    private fun check(cases: List<Pair<String, String>>, paired: Set<String> = pairedNames) = assertEquals(
        cases.joinToString("\n") { "${it.first} -> ${it.second}" },
        cases.joinToString("\n") { "${it.first} -> ${shown(r(it.first, paired))}" })

    /** Fails on d4d809364: "to" and "may" aren't question words (LinkRouter.kt:116), so the catch (134-139) says NotYet. */
    @Test fun anyWordsToTheirRobotGoAsAQuestion() = check(listOf(
        "ask Sam's Robot to bring chips" to q("Sam", "to bring chips"),
        "ask Sam's robot may I bring a friend" to q("Sam", "may I bring a friend"),
        "Ask Sam's Robot To Bring Chips" to q("Sam", "To Bring Chips"),
        "Robot, ask Sam's Robot to bring chips" to q("Sam", "to bring chips"),
        "please ask Sam's robot may I bring a friend?" to q("Sam", "may I bring a friend"),
    ))

    /** Fails on d4d809364: « d'apporter », « de m'appeler » and a colon aren't question words (LinkRouter.kt:117): NotYet (134-139). */
    @Test fun anyWordsToTheirRobotGoAsAQuestionInFrench() = check(listOf(
        "demande au Robot de Léa d'apporter des chips" to q("Léa", "d'apporter des chips", Lang.FR),
        "demande au robot de Léa de m'appeler ce soir" to q("Léa", "de m'appeler ce soir", Lang.FR),
        "demande au Robot de Léa : tu peux venir ?" to q("Léa", "tu peux venir", Lang.FR),
        "demande a Robot de Léa d'apporter des chips" to q("Léa", "d'apporter des chips", Lang.FR),
        "Demande au ROBOT de Léa d'apporter des chips" to q("Léa", "d'apporter des chips", Lang.FR),
        "stp demande au robot de Léa de m'appeler ce soir" to q("Léa", "de m'appeler ce soir", Lang.FR),
    ))

    /** Fails on d4d809364: no rule reads "ask <name> a question" (LinkRouter.kt:88-118), so it's null and goes to the model. */
    @Test fun askSomeonePairedAQuestion() = check(listOf(
        "ask Sam a question: can you bring chips?" to q("Sam", "can you bring chips"),
        "ask Sam a question can you bring chips" to q("Sam", "can you bring chips"),
        "pose une question à Léa : tu viens ce soir ?" to q("Léa", "tu viens ce soir", Lang.FR),
        "pose une question a Léa : tu viens ce soir ?" to q("Léa", "tu viens ce soir", Lang.FR),
    ))

    /**
     * Guard (passes today): words that fit a card make that card first: free/busy (LinkRouter.kt:90, 92), a question word
     * (116-117) and a plan with a clock time (121-129).
     */
    @Test fun wordsThatFitACardStillMakeThatCard() = check(listOf(
        "ask Sam's robot if they're free Friday" to ask("Sam", LinkAskKind.FREE_BUSY, "Friday", Lang.EN),
        "demande au robot de Léa si elle est libre vendredi" to ask("Léa", LinkAskKind.FREE_BUSY, "vendredi", Lang.FR),
        "ask Sam's robot where the party is" to q("Sam", "where the party is"),
        "ask Sam's robot can you bring chips" to q("Sam", "can you bring chips"),
        "demande au robot de Léa où est la fête" to q("Léa", "où est la fête", Lang.FR),
        "ask Sam's robot to plan dinner Friday at 7" to ask("Sam", LinkAskKind.PLAN, "dinner Friday at 7", Lang.EN),
        "propose dinner with Sam Friday at 7 or Saturday at 6" to ask("Sam", LinkAskKind.PLAN, "dinner Friday at 7 or Saturday at 6", Lang.EN),
        "propose un souper avec Léa vendredi à 19 h" to ask("Léa", LinkAskKind.PLAN, "un souper vendredi à 19 h", Lang.FR),
    ))

    /** Guard (passes today): a thing asked for, not a question, is still "not yet" (as LinkRouterTest 104, 115-116, 136). */
    @Test fun aThingAskedForStaysNotYet() = check(listOf(
        "ask Mom's robot for the lasagna recipe" to shown(LinkCommand.NotYet("Mom", Lang.EN)),
        "demande au robot de Léa la recette de lasagne" to shown(LinkCommand.NotYet("Léa", Lang.FR)),
    ))

    /** Guard (passes today): none of these asks someone's Robot (the last with Sam not paired and no Robot named). */
    @Test fun nothingElseIsAnAsk() {
        check(listOf("ask me later", "remind me to ask Sam about chips", "take a note ask Sam's robot to bring chips", "play Ask Me").map { it to "null" })
        check(listOf("ask Sam to bring chips" to "null"), paired = emptySet())
    }

    /** Guard (passes today): with nobody paired, the same words say you're not paired with Zed's Robot (rc4, LinkRouter.named). */
    @Test fun withNobodyPairedTheyStillSayNotPaired() {
        assertEquals(shown(LinkCommand.NotPaired("Zed", Lang.EN)), shown(LinkRouter.named("ask Zed's Robot to bring chips", now)))
        assertEquals(shown(LinkCommand.NotPaired("Zed", Lang.FR)), shown(LinkRouter.named("demande au robot de Zed d'apporter des chips", now)))
    }

    /**
     * r2r-msg-1-e, break 3 (check-r2r-msg-1-d), fails on aaa20913b: TOGETHER_FR (LinkRouter.kt:232) reads any word before « et »
     * as a second name, so « robot de Léa où et quand est la fête » is two people and goes to the model. A question word isn't a
     * name: it's a question to Léa. The English row passes today and stays.
     */
    @Test fun whereAndWhenAfterOneNameIsAQuestion() = check(listOf(
        "demande au robot de Léa où et quand est la fête" to q("Léa", "où et quand est la fête", Lang.FR),
        "demande au robot de Léa quand et où est la fête" to q("Léa", "quand et où est la fête", Lang.FR),
        "Demandez au robot de Léa où et quand est la fête" to q("Léa", "où et quand est la fête", Lang.FR),
        "Pouvez-vous demander au robot de Léa quand et où est la fête ?" to q("Léa", "quand et où est la fête", Lang.FR),
        "ask Léa's robot where and when the party is" to q("Léa", "where and when the party is"),
    ))
}
