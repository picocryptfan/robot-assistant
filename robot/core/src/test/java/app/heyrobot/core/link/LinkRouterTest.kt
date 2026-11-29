// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.ConversationRouter
import app.heyrobot.core.HelperName
import app.heyrobot.core.HelperRouter
import app.heyrobot.core.RoutineRouter
import app.heyrobot.core.feedback.FeedbackRouter
import app.heyrobot.core.files.FilesRouter
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.lock.LockRouter
import app.heyrobot.core.messages.MessagesRouter
import app.heyrobot.core.skills.SkillFixtures
import app.heyrobot.core.skills.SkillRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime
import app.heyrobot.core.Read

/**
 * robot-to-robot-plan.md §4.3, D15 (LinkRouterTest; job L7): your words to another Robot in English and Québec French, the
 * people it counts as paired, and the misfires: everyday talk, texting, notes, the calendar, files, skills, routines, the web
 * and helpers keep their words, and the routers before it in the panel's order leave its phrases alone.
 */
class LinkRouterTest {
    private val now = ZonedDateTime.parse("2026-10-21T10:00:00-03:00[America/Halifax]")
    private val pairedNames = setOf("sam", "mom", "marie-ève", "uncle bob")
    private fun r(t: String, paired: Set<String> = pairedNames) = LinkRouter.route(t, now) { it.lowercase() in paired }

    private fun ask(who: String, kind: LinkAskKind, details: String, lang: Lang = Lang.EN) = LinkCommand.Ask(who, kind, details, lang)

    @Test fun freeBusyInEnglish() {
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, "Friday evening"), r("ask Sam's robot when Sam is free Friday evening"))
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, "tomorrow"), r("Hey Robot, ask Sam's robot if she's free tomorrow?"))
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, "next week"), r("ask Sam's robot for his availability next week"))
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, "Friday evening"), r("is Sam free Friday evening"))
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, ""), r("is Sam free?"))
        assertEquals(ask("Mom", LinkAskKind.FREE_BUSY, "this weekend"), r("when is Mom free this weekend"))
        assertEquals(ask("Mom", LinkAskKind.FREE_BUSY, "tomorrow"), r("is Mom available tomorrow"))
        assertEquals(ask("Uncle Bob", LinkAskKind.FREE_BUSY, "Saturday"), r("check if Uncle Bob is free Saturday"))
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, "tonight"), r("is Sam busy tonight"))
        // Naming their Robot claims the phrase even for someone not paired (Robot then says so).
        assertEquals(ask("Jo", LinkAskKind.FREE_BUSY, "Friday"), r("ask Jo's robot when Jo is free Friday"))
    }

    @Test fun freeBusyInQuebecFrench() {
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, "vendredi soir", Lang.FR), r("demande au robot de Sam s'il est libre vendredi soir"))
        assertEquals(ask("Marie-Ève", LinkAskKind.FREE_BUSY, "demain", Lang.FR), r("demande au robot de Marie-Ève si elle est disponible demain"))
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, "demain", Lang.FR), r("est-ce que Sam est libre demain?"))
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, "samedi", Lang.FR), r("Sam est-il libre samedi"))
        assertEquals(ask("Mom", LinkAskKind.FREE_BUSY, "", Lang.FR), r("quand est-ce que Mom est libre"))
        assertEquals(ask("Mom", LinkAskKind.FREE_BUSY, "la semaine prochaine", Lang.FR), r("quand Mom est disponible la semaine prochaine"))
        assertEquals(ask("Sam", LinkAskKind.FREE_BUSY, "ce soir", Lang.FR), r("Sam est libre ce soir"))
    }

    @Test fun plansInBothLanguages() {
        assertEquals(ask("Sam", LinkAskKind.PLAN, "dinner Friday at 7 or Saturday at 6"), r("propose dinner with Sam Friday at 7 or Saturday at 6"))
        assertEquals(ask("Sam", LinkAskKind.PLAN, "a coffee tomorrow at 10"), r("suggest a coffee with Sam tomorrow at 10"))
        assertEquals(ask("Mom", LinkAskKind.PLAN, "lunch tomorrow at noon"), r("invite Mom to lunch tomorrow at noon"))
        assertEquals(ask("Uncle Bob", LinkAskKind.PLAN, "a walk tomorrow at 7"), r("plan a walk with Uncle Bob tomorrow at 7"))
        assertEquals(ask("Jo", LinkAskKind.PLAN, "dinner Friday at 7"), r("propose dinner with Jo's robot Friday at 7"))
        assertEquals(ask("Sam", LinkAskKind.PLAN, "un souper vendredi à 19 h ou samedi à 18 h", Lang.FR),
            r("propose un souper avec Sam vendredi à 19 h ou samedi à 18 h"))
        assertEquals(ask("Mom", LinkAskKind.PLAN, "dîner demain à midi", Lang.FR), r("invite Mom à dîner demain à midi"))
        // No clock time: not a plan for their Robot (the calendar or the model takes it).
        assertNull(r("propose dinner with Sam on Friday"))
        assertNull(r("invite Mom to the wedding"))
        // Someone not paired: ordinary talk.
        assertNull(r("plan a trip with Jo Friday at 7"))
    }

    @Test fun cancelAndTightening() {
        assertEquals(ask("Sam", LinkAskKind.CANCEL_PLAN, "plan"), r("cancel my plan with Sam"))
        assertEquals(ask("Sam", LinkAskKind.CANCEL_PLAN, "dinner"), r("cancel dinner with Sam"))
        assertEquals(ask("Sam", LinkAskKind.CANCEL_PLAN, "plan", Lang.FR), r("annule mon plan avec Sam"))
        assertEquals(LinkCommand.StopAlone("Sam", Lang.EN), r("stop answering Sam on your own"))
        assertEquals(LinkCommand.StopAlone("Sam", Lang.EN), r("stop answering Sam's robot on your own"))
        assertEquals(LinkCommand.StopAlone("Mom", Lang.EN), r("don't answer Mom by yourself anymore"))
        assertEquals(LinkCommand.StopAlone("Sam", Lang.FR), r("arrête de répondre à Sam tout seul"))
        assertEquals(LinkCommand.StopAlone("Sam", Lang.FR), r("arrête de répondre toute seule au robot de Sam"))
        assertEquals(LinkCommand.StopAlone("Mom", Lang.FR), r("ne réponds plus à Mom automatiquement"))
        // Only someone paired.
        assertNull(r("cancel my plan with Jo"))
        assertNull(r("stop answering Jo on your own"))
    }

    @Test fun aRobotYouArentPairedWithIsSaidSo() {
        assertEquals(LinkCommand.NotPaired("Zed", Lang.EN), r("ask Zed's robot for the lasagna recipe"))
        assertEquals(LinkCommand.NotPaired("Zed", Lang.FR), r("demande au robot de Zed la recette de lasagne"))
    }

    @Test fun nobodyPairedAnyRobotYouNameIsSaidNotPaired() {
        val at = now
        for (q in listOf("ask Zed's robot for a pasta recipe", "ask Zed's robot for the weather", "ask Zed's robot when Zed is free Friday", "ask Zed's robot where the party is", "propose dinner with Zed's robot Friday at 7"))
            assertEquals(q, LinkCommand.NotPaired("Zed", Lang.EN), LinkRouter.named(q, at))
        assertEquals(LinkCommand.NotPaired("Zed", Lang.FR), LinkRouter.named("demande au robot de Zed la recette de lasagne", at))
        for (q in listOf("what's a robot", "is Zed free Friday", "tell Zed I'm 10 minutes away", "ask this robot for a recipe", "demande au robot de chercher une recette", "demande au robot de me dire la météo", "ask his robot where it is"))
            assertEquals(q, null, LinkRouter.named(q, at))
    }

    @Test fun aLowercaseFirstNameStillCountsWhenItsPaired() {
        assertEquals(LinkCommand.NotYet("pierre", Lang.FR), r("demande au robot de pierre la recette de lasagne", setOf("pierre")))
        assertEquals(LinkCommand.NotPaired("Pierre", Lang.FR), r("demande au robot de Pierre la recette de lasagne", emptySet()))
    }

    @Test fun notPairedWordsSayWhatRobotCanTell() {
        assertEquals("You're not paired with Zed's Robot. Pair in Settings › Robot to Robot.", LinkRouter.notPairedWords("Zed", on = true, paired = false).render(Langs.EN))
        assertEquals("Robot to Robot is off, so you're not paired with Zed's Robot right now. Turn it on and pair in Settings › Robot to Robot.", LinkRouter.notPairedWords("Zed", on = false, paired = null).render(Langs.EN))
        for (paired in listOf(true, null)) assertEquals("Couldn't send it to Zed's Robot. Try again.", LinkRouter.notPairedWords("Zed", on = true, paired = paired).render(Langs.EN))
    }

    @Test fun somethingRobotToRobotCantAskYetIsSaidSo() {
        assertEquals(LinkCommand.NotYet("Mom", Lang.EN), r("ask Mom's robot for the lasagna recipe"))
        assertEquals(LinkCommand.NotYet("Mom", Lang.FR), r("demande au robot de Mom la recette de lasagne"))
    }

    /** Everyday talk, with the people paired: none of these is Robot to Robot's. */
    @Test fun etaRemindersQuestionsAndCardsInBothLanguages() {
        assertEquals(ask("Sam", LinkAskKind.ETA, "I'm 10 minutes away"), r("tell Sam I'm 10 minutes away"))
        assertEquals(ask("Mom", LinkAskKind.ETA, "I'm about 20 minutes from home"), r("let Mom know I'm about 20 minutes from home"))
        assertEquals(ask("Uncle Bob", LinkAskKind.ETA, "I'll be there in half an hour"), r("tell Uncle Bob I'll be there in half an hour"))
        assertEquals(ask("Sam", LinkAskKind.ETA, "je suis à 10 minutes", Lang.FR), r("dis à Sam que je suis à 10 minutes"))
        assertEquals(ask("Mom", LinkAskKind.ETA, "j'arrive dans une demi-heure", Lang.FR), r("préviens Mom que j'arrive dans une demi-heure"))
        assertEquals(ask("Sam", LinkAskKind.REMINDER, "bring the charger tomorrow"), r("remind Sam to bring the charger tomorrow"))
        assertEquals(ask("Mom", LinkAskKind.REMINDER, "acheter du lait", Lang.FR), r("rappelle à Mom d'acheter du lait"))
        assertEquals(ask("Mom", LinkAskKind.CONTACT, "Uncle Bob"), r("send Mom Uncle Bob's number"))
        assertEquals(ask("Sam", LinkAskKind.CONTACT, "Dr Lee"), r("send Sam the contact card for Dr Lee"))
        assertEquals(ask("Sam", LinkAskKind.CONTACT, "Marie-Ève", Lang.FR), r("envoie à Sam les coordonnées de Marie-Ève"))
        assertEquals(ask("Sam", LinkAskKind.QUESTION, "where the party is"), r("ask Sam's robot where the party is"))
        assertEquals(ask("Jo", LinkAskKind.QUESTION, "what time dinner is"), r("ask Jo's robot what time dinner is"))
        assertEquals(ask("Mom", LinkAskKind.QUESTION, "où est la fête", Lang.FR), r("demande au robot de Mom où est la fête"))
        // Free/busy still wins its own phrases; something else asked of their Robot is still "not yet".
        assertEquals(LinkAskKind.FREE_BUSY, (r("ask Sam's robot if she's free tomorrow") as LinkCommand.Ask).kind)
        assertEquals(LinkCommand.NotYet("Mom", Lang.EN), r("ask Mom's robot for the lasagna recipe"))
    }

    @Test fun misfires() {
        for (t in listOf(
            "tell Sam I'm running late", "tell Sam I'm 10 minutes late", "remind me to call Sam tomorrow", "send Sam a text",
            "send Sam the photos", "tell Jo I'm 10 minutes away", "dis à Sam que je suis en retard", "rappelle-moi d'appeler Sam",
            "text Sam I'm free tomorrow", "tell Mom I'm available Friday", "reply to Sam: free Friday evening", "remind me to propose a toast to Sam",
            "add dinner with Sam Friday at 7 to my calendar", "what's on my calendar Friday", "am I free Friday evening", "are you free",
            "is it free tomorrow", "is the pool free Saturday", "when is the library free", "plan a trip to Montréal", "plan my week",
            "search the web for a robot vacuum", "ask Claude when Sam is free", "file this receipt", "cancel the timer", "cancel my alarm",
            "cancel the 7 o'clock alarm", "stop answering the phone", "stop", "free up space", "invite", "call Sam", "robot", "hey robot",
            "what's the weather Friday evening", "remember that Sam is free on Fridays", "my robot is broken", "is this robot free software",
            "dis à Sam que je suis libre vendredi", "est-ce que je suis libre demain", "quand est-ce que le magasin est ouvert",
            "annule la minuterie", "propose-moi une recette", "arrête de parler", "libère de l'espace", "écris à Mom que je suis disponible",
        )) assertNull(t, r(t))
        // Nobody paired: only the phrases that name someone's Robot.
        assertNull(r("is Sam free Friday", paired = emptySet()))
        assertTrue(r("ask Sam's robot when Sam is free Friday", paired = emptySet()) is LinkCommand.Ask)
    }

    /** The routers before it in the panel's order (D15) leave its phrases alone, so they reach it. */
    @Test fun theRoutersBeforeItLeaveItsPhrasesAlone() {
        val phrases = listOf("ask Sam's robot when Sam is free Friday evening", "is Sam free tomorrow", "when is Mom free this weekend",
            "propose dinner with Sam Friday at 7 or Saturday at 6", "invite Mom to lunch tomorrow at noon", "cancel my plan with Sam",
            "stop answering Sam on your own", "ask Mom's robot for the lasagna recipe", "demande au robot de Sam s'il est libre vendredi soir",
            "est-ce que Sam est libre demain", "propose un souper avec Sam vendredi à 19 h ou samedi à 18 h", "annule mon plan avec Sam",
            "arrête de répondre à Sam tout seul", "tell Sam I'm 10 minutes away", "dis à Sam que je suis à 10 minutes",
            "remind Sam to bring the charger tomorrow", "rappelle à Mom d'acheter du lait", "send Mom Uncle Bob's number",
            "envoie à Sam les coordonnées de Marie-Ève", "ask Sam's robot where the party is", "demande au robot de Mom où est la fête")
        for (t in phrases) {
            assertTrue(t, r(t) != null)
            assertNull(t, MessagesRouter.route(t))
            assertNull(t, ConversationRouter.route(t, running = false))
            assertNull(t, FeedbackRouter.route(t))
            assertNull(t, LockRouter.route(t, now, listOf("Bedtime")))
            assertNull(t, RoutineRouter.route(t, now, listOf("Evening routine")))
            assertNull(t, SkillRouter.route(t, listOf(SkillFixtures.headingHome(), SkillFixtures.pasta())))
            assertNull(t, FilesRouter.route(t))
            assertNull(t, HelperRouter.route(t, listOf(HelperName.CLAUDE)))
        }
    }

    /** Your words never reach a log through a command's toString. */
    @Test fun commandsSayNothingOfYourWords() {
        for (c in listOf(r("ask Sam's robot when Sam is free Friday evening")!!, r("stop answering Sam on your own")!!, r("ask Mom's robot for the lasagna recipe")!!)) {
            assertTrue(c.toString(), !c.toString().contains("Sam") && !c.toString().contains("Mom") && !c.toString().contains("Friday"))
        }
    }

    // polish-r2r-6 (P-6.1, polish-r2r-findings.md): French lead-ins, vous forms, « est-tu », « le robot à Sam » and « svp » /
    // « s'il vous plaît » give the command their tu form gives (Sam paired; Zed with nobody paired). Fails on the base
    // (27a043f2d): LEAD (LinkRouter.kt:68) strips « peux-tu », « pourrais-tu », « pouvez-vous » but leaves the infinitive
    // (« demander », « dire », « rappeler », « annuler », « envoyer ») and the rules (:102-127) read only « demande », « dis »,
    // « rappelle », « annule », « envoie »; LEAD has no « tu peux »; no rule reads « est-tu » or « es-tu » (:107); ROBOT_FR (:77)
    // takes « de » or « d' », never « à ».
    @Test fun frenchLeadInsAndVousFormsGiveTheTuCommand() {
        val tuForms = linkedMapOf("demande au robot de Sam où est la fête" to LinkAskKind.QUESTION,
            "demande au robot de Sam s'il est libre vendredi" to LinkAskKind.FREE_BUSY, "Sam est-il libre vendredi" to LinkAskKind.FREE_BUSY,
            "Sam est-il dispo demain" to LinkAskKind.FREE_BUSY, "dis à Sam que je suis à 10 minutes" to LinkAskKind.ETA,
            "rappelle à Sam d'apporter la tente" to LinkAskKind.REMINDER, "annule mon plan avec Sam" to LinkAskKind.CANCEL_PLAN,
            "envoie à Sam les coordonnées de Marie-Ève" to LinkAskKind.CONTACT)
        // The tu forms route on the base, so no row below passes by both being null.
        assertEquals(emptyList<String>(), tuForms.filter { (t, k) -> (r(t) as? LinkCommand.Ask)?.kind != k }.keys.toList())
        val same = linkedMapOf(
            "peux-tu demander au robot de Sam où est la fête" to "demande au robot de Sam où est la fête",
            "Peux-tu demander au robot de Sam où est la fête ?" to "demande au robot de Sam où est la fête",
            "tu peux demander au robot de Sam où est la fête" to "demande au robot de Sam où est la fête",
            "pourrais-tu demander au robot de Sam où est la fête" to "demande au robot de Sam où est la fête",
            "pouvez-vous demander au robot de Sam où est la fête" to "demande au robot de Sam où est la fête",
            "Demandez au robot de Sam où est la fête" to "demande au robot de Sam où est la fête",
            "demandez au robot de Sam où est la fête s'il vous plaît" to "demande au robot de Sam où est la fête",
            "peux tu demander au robot de sam ou est la fete" to "demande au robot de sam ou est la fete", // typed fast: no hyphen, no accents
            "peux-tu demander au robot de Sam s'il est libre vendredi" to "demande au robot de Sam s'il est libre vendredi",
            "demandez au robot de Sam s'il est libre vendredi" to "demande au robot de Sam s'il est libre vendredi",
            "demande au robot à Sam s'il est libre vendredi" to "demande au robot de Sam s'il est libre vendredi",
            "demande au robot à Sam où est la fête" to "demande au robot de Sam où est la fête",
            "Sam est-tu libre vendredi" to "Sam est-il libre vendredi",
            "Sam es-tu libre vendredi" to "Sam est-il libre vendredi",
            "Sam est-tu dispo demain" to "Sam est-il dispo demain",
            "tu peux dire à Sam que je suis à 10 minutes" to "dis à Sam que je suis à 10 minutes",
            "dites à Sam que je suis à 10 minutes" to "dis à Sam que je suis à 10 minutes",
            "pourrais-tu rappeler à Sam d'apporter la tente" to "rappelle à Sam d'apporter la tente",
            "rappelez à Sam d'apporter la tente" to "rappelle à Sam d'apporter la tente",
            "annulez mon plan avec Sam" to "annule mon plan avec Sam",
            "annulez mon plan avec Sam svp" to "annule mon plan avec Sam",
            "pouvez-vous annuler mon plan avec Sam s'il vous plait" to "annule mon plan avec Sam",
            "envoyez à Sam les coordonnées de Marie-Ève" to "envoie à Sam les coordonnées de Marie-Ève")
        assertEquals(emptyList<String>(), same.filter { (v, tu) -> r(tu) !is LinkCommand.Ask || r(v) != r(tu) }.keys.toList())
        // Nobody paired: the vous or lead-in form names Zed's Robot as the tu form does, so the panel says "not paired".
        val none = emptySet<String>()
        assertTrue(r("demande au robot de Zed où est la fête", none) is LinkCommand.Ask)
        assertEquals(r("demande au robot de Zed où est la fête", none), r("peux-tu demander au robot de Zed où est la fête", none))
        assertEquals(r("demande au robot de Zed où est la fête", none), r("Demandez au robot de Zed où est la fête", none))
    }

    // polish-r2r-6 (P-6.1), the English control: passes on the base and must keep passing.
    @Test fun englishLeadInsAskTheRobotAsBefore() {
        assertEquals(ask("Sam", LinkAskKind.QUESTION, "where the party is"), r("can you ask Sam's robot where the party is"))
        assertEquals(ask("Sam", LinkAskKind.QUESTION, "where the party is"), r("could you ask Sam's robot where the party is please"))
    }

    /** An ETA command as the card shows it: kind, who, language and the minutes LinkAsk reads from its details. */
    private fun etaOf(t: String, paired: Set<String> = pairedNames): String {
        val c = r(t, paired) as? LinkCommand.Ask ?: return "none"
        if (c.kind != LinkAskKind.ETA) return c.kind.toString()
        return "ETA ${c.who.lowercase()} ${if (c.lang == Lang.FR) "FR" else "EN"} ${(LinkAsk.eta(c.details) as? Read.Ok)?.value?.minutes}"
    }

    // polish-r2r-6 (P-6.2): ETAs as people say them, Sam paired, his Robot named or not (polish-r2r.md question 4: "tell Sam I'll
    // be there in 10" goes Robot to Robot, not a text), reach Sam's Robot with the minutes said. Fails on the base: amount()
    // (LinkAsk.kt:189) needs a minutes or hours word, so "there in 10" has none; "out", « vais être là » and « j'suis là » are no
    // cues (CUE_BEFORE :173, CUE_AFTER :174); HOURS (:164) reads "a quarter of an hour" as 60, "an hour and a quarter" as 61,
    // « un quart d'heure » as nothing; and the FR rule (LinkRouter.kt:121) reads « au robot de Sam » as a name nobody is paired under.
    @Test fun etasAsPeopleSayThemReachTheirRobot() {
        val etas = linkedMapOf(
            "tell Sam's Robot I'll be there in 10" to "ETA sam EN 10",
            "tell Sam's Robot I'm 10 minutes out" to "ETA sam EN 10",
            "tell Sam I'll be there in 10" to "ETA sam EN 10",
            "tell Sam I'm 10 minutes out" to "ETA sam EN 10",
            "let Sam know I'm about a quarter of an hour away" to "ETA sam EN 15",
            "tell Sam I'm an hour and a quarter away" to "ETA sam EN 75",
            "tell sams robot im 10 min out" to "ETA sam EN 10", // the typo: no apostrophes, "min"
            "dis au robot de Sam que je vais être là dans 10 minutes" to "ETA sam FR 10",
            "dis au robot de Sam que je vais être là dans un quart d'heure" to "ETA sam FR 15",
            "dis au robot de Sam que j'suis là dans 10" to "ETA sam FR 10",
            "dis à Sam que je vais être là dans 10 minutes" to "ETA sam FR 10",
            "dis à Sam que je suis à un quart d'heure" to "ETA sam FR 15",
            "dis à Sam que j'suis à 10 minutes" to "ETA sam FR 10",
            "dis à Sam que je suis à une heure et quart" to "ETA sam FR 75")
        assertEquals(etas.map { "${it.key} -> ${it.value}" }, etas.keys.map { "$it -> ${etaOf(it)}" })
    }

    // polish-r2r-6 (P-6.2), what stays: no amount ("I'm late": r2r-msg-6 drafts that later), a clock time or an absence is no ETA.
    // Passes on the base; a fix that reads any bare number or "out" alone fails it.
    @Test fun lateAClockTimeOrAnAbsenceIsNoEta() {
        for (t in listOf("tell Sam I'm late", "tell Sam's Robot I'm late", "tell Sam I'll be there at 10", "tell Sam I'm out for 20 minutes",
            "dis à Sam que je suis en retard", "dis à Sam que je vais être là à 10 h")) assertEquals(t, "none", etaOf(t))
    }

    // polish-r2r-6: the routers before LinkRouter in the panel's order leave the new forms alone, so they reach it. Should pass on
    // the base; a failure is a finding (another router takes the words first, as MessagesRouter's « tu peux » lead could).
    @Test fun theRoutersBeforeItLeaveTheNewFormsAlone() {
        for (t in listOf("peux-tu demander au robot de Sam où est la fête",
            "tu peux demander au robot de Sam où est la fête",
            "pourrais-tu demander au robot de Sam où est la fête",
            "pouvez-vous demander au robot de Sam où est la fête",
            "Demandez au robot de Sam où est la fête",
            "Sam est-tu libre vendredi",
            "demande au robot à Sam s'il est libre vendredi",
            "tu peux dire à Sam que je suis à 10 minutes",
            "dites à Sam que je suis à 10 minutes",
            "pourrais-tu rappeler à Sam d'apporter la tente",
            "annulez mon plan avec Sam svp",
            "tell Sam's Robot I'll be there in 10",
            "tell Sam I'll be there in 10",
            "tell Sam I'm 10 minutes out",
            "let Sam know I'm about a quarter of an hour away",
            "tell sams robot im 10 min out",
            "dis au robot de Sam que je vais être là dans 10 minutes",
            "dis au robot de Sam que j'suis là dans 10",
            "dis à Sam que je suis à un quart d'heure")) {
            assertNull(t, MessagesRouter.route(t))
            assertNull(t, ConversationRouter.route(t, running = false))
            assertNull(t, FeedbackRouter.route(t))
            assertNull(t, LockRouter.route(t, now, listOf("Bedtime")))
            assertNull(t, RoutineRouter.route(t, now, listOf("Evening routine")))
            assertNull(t, SkillRouter.route(t, listOf(SkillFixtures.headingHome(), SkillFixtures.pasta())))
            assertNull(t, FilesRouter.route(t))
            assertNull(t, HelperRouter.route(t, listOf(HelperName.CLAUDE)))
        }
    }

    // 2.0-later, polish-r2r-6 later parts (P-6.3 to P-6.7, polish-r2r-findings.md): what the panel would send, words and all
    // (LinkCommand.Ask's own toString never shows them).
    private fun asked(t: String, paired: Set<String> = pairedNames): String = when (val c = r(t, paired)) {
        null -> "null"
        is LinkCommand.Ask -> "${c.who} ${c.kind} ${c.details} ${c.lang}"
        else -> c.toString()
    }
    private fun rows(cases: Map<String, String>) = assertEquals(cases.map { "${it.key} -> ${it.value}" }, cases.keys.map { "$it -> ${asked(it)}" })

    // P-6.3: everyday ways of proposing a plan to someone paired make a plan, EN and FR. Fails on 2d88d4949: PLAN_TITLE_FIRST
    // (LinkRouter.kt:211-212) reads only propose, suggest, plan, « propose », « suggère », « planifie » with the title first;
    // PLAN_NAME_FIRST (:215-217) only invite and "ask Sam's robot"; no "let's", "set up", "book", "arrange", « organise »,
    // « prévois », and « propose à Sam un souper » reads « a sam un souper vendredi » as the title.
    @Test fun everydayWaysOfProposingAPlanMakeAPlan() = rows(linkedMapOf(
        "set up dinner with Sam Friday at 7" to "Sam PLAN dinner Friday at 7 EN",
        "let's do dinner with Sam Friday at 7" to "Sam PLAN dinner Friday at 7 EN",
        "lets do dinner with sam friday at 7" to "sam PLAN dinner friday at 7 EN", // typed fast: no apostrophe, no capitals
        "book lunch with Sam tomorrow at noon" to "Sam PLAN lunch tomorrow at noon EN",
        "arrange a coffee with Mom tomorrow at 10" to "Mom PLAN a coffee tomorrow at 10 EN",
        "organize a barbecue with Uncle Bob Saturday at 5" to "Uncle Bob PLAN a barbecue Saturday at 5 EN",
        "ask Sam to dinner Friday at 7" to "Sam PLAN dinner Friday at 7 EN",
        "organise un souper avec Sam vendredi à 19 h" to "Sam PLAN un souper vendredi à 19 h FR",
        "propose à Sam un souper vendredi à 19 h" to "Sam PLAN un souper vendredi à 19 h FR",
        "prévois un dîner avec Mom demain à midi" to "Mom PLAN un dîner demain à midi FR"))

    // P-6.3, what stays (passes on 2d88d4949): no one named, someone not paired or no clock time is no plan (the calendar or the
    // model takes it), and asking Sam to do something is no outing. A fix that reads any "set up" or "ask NAME to" as a plan fails it.
    @Test fun aPlanStillNeedsSomeonePairedAndAClockTime() {
        for (t in listOf("set up dinner Friday at 7", "set up dinner with Jo Friday at 7", "let's do dinner with Jo Friday at 7",
            "set up dinner with Sam on Friday", "book lunch with Sam tomorrow", "set up an alarm for 7", "let's go",
            "organise un souper vendredi à 19 h", "organise un souper avec Jo vendredi à 19 h", "propose à Jo un souper vendredi à 19 h"))
            assertEquals(t, "null", asked(t))
        for (t in listOf("ask Sam to call me Friday at 7", "ask Sam to pick up the kids tomorrow at 3"))
            assertTrue(t, (r(t) as? LinkCommand.Ask)?.kind != LinkAskKind.PLAN)
    }

    // P-6.4: a contact card with the recipient last, as people say it ("send Mom's number to Sam", « envoie le numéro de maman
    // à Sam »), and « du ». Fails on 2d88d4949: the contact rules (LinkRouter.kt:117-119) need the recipient right after the verb,
    // and the French one « de » or « d' » before the contact, never « du ».
    @Test fun aContactCardWithTheRecipientLast() = rows(linkedMapOf(
        "send Mom's number to Sam" to "Sam CONTACT Mom EN",
        "share the plumber's contact with Sam" to "Sam CONTACT the plumber EN",
        "give Uncle Bob's number to Marie-Ève" to "Marie-Ève CONTACT Uncle Bob EN",
        "envoie le numéro de maman à Sam" to "Sam CONTACT maman FR",
        "envoie les coordonnées du plombier à Sam" to "Sam CONTACT le plombier FR",
        "donne à Sam le numéro du plombier" to "Sam CONTACT le plombier FR"))

    // P-6.4, what stays (passes on 2d88d4949): nobody paired at the end, no one to send it to, or not a contact.
    @Test fun aContactCardStillNeedsSomeonePairedToSendItTo() {
        for (t in listOf("send Mom's number to Jo", "send Mom's number", "send the plumber's number to me", "envoie le numéro de maman à Jo"))
            assertEquals(t, "null", asked(t))
        assertTrue((r("send Mom's photo to Sam") as? LinkCommand.Ask)?.kind != LinkAskKind.CONTACT)
        assertEquals("Mom CONTACT Uncle Bob EN", asked("send Mom Uncle Bob's number")) // the recipient first, as before
    }

    // P-6.5: other ways of asking whether someone paired is free. Fails on 2d88d4949: the free/busy rules (LinkRouter.kt:102-111)
    // read only free, available, busy, « libre », « dispo », « disponible », and "when is/are/will", never "when's", "around",
    // "have time", « là » or « du temps ».
    @Test fun otherWaysOfAskingIfSomeoneIsFree() = rows(linkedMapOf(
        "is Sam around Friday" to "Sam FREE_BUSY Friday EN",
        "is Sam around this weekend?" to "Sam FREE_BUSY this weekend EN",
        "when's Sam free next week" to "Sam FREE_BUSY next week EN",
        "whens sam free next week" to "sam FREE_BUSY next week EN", // typed fast
        "does Sam have time Friday" to "Sam FREE_BUSY Friday EN",
        "Sam est-il là vendredi?" to "Sam FREE_BUSY vendredi FR",
        "est-ce que Sam a du temps vendredi" to "Sam FREE_BUSY vendredi FR"))

    // P-6.5, what stays (passes on 2d88d4949): someone not paired, a place, or something Sam has is no free/busy ask.
    @Test fun aroundOrTimeAboutSomethingElseIsNoFreeBusy() {
        for (t in listOf("is Jo around Friday", "is the pharmacy around here open Friday", "does Sam have the tickets",
            "est-ce que Jo a du temps vendredi", "Jo est-il là vendredi")) assertEquals(t, "null", asked(t))
    }

    // P-6.6: a correction sends the last amount said. Fails on 2d88d4949: an amount counts only with nothing but "away" or a place
    // after it (ETA_TAIL, LinkAsk.kt:182), so ", no, 15" leaves no amount and the words go to texting with no ETA card.
    @Test fun aCorrectionSendsTheLastAmountSaid() {
        val etas = linkedMapOf(
            "tell Sam I'll be there in 10 minutes, no, 15" to "ETA sam EN 15",
            "tell Sam I'm 10 minutes away, no, 15" to "ETA sam EN 15",
            "tell Sam I'm 10 minutes away, actually 20" to "ETA sam EN 20",
            "dis à Sam que je suis à 10, non 15 minutes" to "ETA sam FR 15",
            "dis à Sam que je suis à 10 minutes, non, 15" to "ETA sam FR 15")
        assertEquals(etas.map { "${it.key} -> ${it.value}" }, etas.keys.map { "$it -> ${etaOf(it)}" })
    }

    // P-6.6, what stays (passes on 2d88d4949): one amount, a correction that ends on "away", a number in a place.
    @Test fun oneAmountOrANumberInAPlaceKeepsItsMinutes() {
        val etas = linkedMapOf("tell Sam I'm 10 minutes away" to "ETA sam EN 10",
            "tell Sam I'm 10 minutes, no, 15 minutes away" to "ETA sam EN 15",
            "tell Sam I'm 15 minutes away from exit 10" to "ETA sam EN 15")
        assertEquals(etas.map { "${it.key} -> ${it.value}" }, etas.keys.map { "$it -> ${etaOf(it)}" })
    }

    // P-6.7: "…, thanks", « …, merci » is no part of the ask. Fails on 2d88d4949: TAIL (LinkRouter.kt:70) has no "thanks",
    // "thank you" or « merci », so they end up in the question, window or reminder sent, and after an ETA's amount leave no ETA.
    @Test fun thanksIsNoPartOfTheAsk() {
        rows(linkedMapOf(
            "ask Sam's robot where the party is, thanks" to "Sam QUESTION where the party is EN",
            "ask Sam's robot what time dinner is, thank you" to "Sam QUESTION what time dinner is EN",
            "is Sam free Friday evening, thanks" to "Sam FREE_BUSY Friday evening EN",
            "remind Sam to bring the chairs, thanks" to "Sam REMINDER bring the chairs EN",
            "demande au robot de Sam où est la fête, merci" to "Sam QUESTION où est la fête FR",
            "demande au robot de Sam où est la fête, merci beaucoup" to "Sam QUESTION où est la fête FR",
            "Sam est-il libre vendredi, merci" to "Sam FREE_BUSY vendredi FR"))
        assertEquals("ETA sam EN 10", etaOf("tell Sam I'm 10 minutes away, thanks"))
        assertEquals("ETA sam FR 10", etaOf("dis à Sam que je suis à 10 minutes, merci"))
    }

    // P-6.7, what stays (passes on 2d88d4949): thanks that is the question itself stays in it.
    @Test fun thanksThatIsTheQuestionStays() = rows(linkedMapOf(
        "ask Sam's robot if the kids said thanks" to "Sam QUESTION if the kids said thanks EN",
        "demande au robot de Sam s'il a dit merci" to "Sam QUESTION s'il a dit merci FR"))
}
