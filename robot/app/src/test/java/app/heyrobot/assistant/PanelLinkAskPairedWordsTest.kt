package app.heyrobot.assistant

import app.heyrobot.core.ContactMatcher
import app.heyrobot.core.ContactName
import app.heyrobot.core.Person
import app.heyrobot.core.link.LinkAskKind
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPeople
import app.heyrobot.core.link.LinkRouter
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

// voice-words-paired (Q120): "tell", "remind" and "send" (« dis », « rappelle », « envoie ») reach LinkRouter's L10 forms only
// when the person named is paired, by name exactly; anyone else keeps today's path (null here: the panel's other routers).
class PanelLinkAskPairedWordsTest {
    private val sam = Person("p-sam", "Sam")
    private val paired: (String) -> Boolean = { LinkPeople.named(it, listOf(sam)) }
    private val forms = linkedMapOf(
        "tell Sam I'm 10 minutes away" to LinkAskKind.ETA,
        "remind Sam to bring the chairs" to LinkAskKind.REMINDER,
        "send Sam Mom's contact" to LinkAskKind.CONTACT,
        "dis à Sam que je suis à 10 minutes" to LinkAskKind.ETA,
        "préviens Sam que je suis à 10 minutes" to LinkAskKind.ETA,
        "rappelle à Sam d'apporter les chaises" to LinkAskKind.REMINDER,
        "envoie à Sam le contact de maman" to LinkAskKind.CONTACT)

    @Test fun eachFormReachesAPairedRobot() {
        for ((q, kind) in forms) {
            assertFalse(q, PanelLinkAsk.hinted(q, files = false))
            val c = PanelLinkAsk.pairedWords(q, paired)
            assertEquals(q, kind, c?.kind)
            assertEquals(q, "Sam", c?.who)
        }
    }

    @Test fun previensWithOrWithoutItsAccent() {
        for (q in listOf("préviens Sam que je suis à 10 minutes", "previens Sam que je suis à 10 minutes")) {
            assertEquals(q, LinkAskKind.ETA, PanelLinkAsk.pairedWords(q, paired)?.kind)
        }
    }

    private fun known(vararg people: Person) = PanelLinkAsk.Known(0L, people.map { p -> PairingView(LinkIds.newId(), PairingPhase.ACTIVE,
        LinkMode.PRIVATE, 1_789_999_200L, p.name, p.id, Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0) },
        people.toList())

    // review-voice-words-paired M2: a HINT word ("cancel") beside "remind" no longer lets a prefix or "me" reach a Robot.
    @Test fun hintedWordsAskOnlySomeoneExactlyPaired() {
        val melissa = Person("p-melissa", "Melissa")
        val samantha = Person("p-samantha", "Samantha")
        assertTrue(PanelLinkAsk.hinted("remind me to cancel the dentist", files = false))
        assertNull(PanelLinkAsk.hintedRoute("remind me to cancel the dentist", false, known(melissa)))
        assertNull(PanelLinkAsk.hintedRoute("remind Sam to cancel the booking", false, known(samantha)))
        val c = PanelLinkAsk.hintedRoute("remind Sam to cancel the booking", false, known(sam)) as? LinkCommand.Ask
        assertEquals(LinkAskKind.REMINDER, c?.kind)
        assertEquals("Sam", c?.who)
        // fix-link-card-names: free/busy too asks only someone named exactly; the loose read still took "Sam" for Samantha.
        // r2r-msg-1-c (the main session's call on 163.16): the loose read is gone, so this proof is now a guard: nobody.
        assertNull(loose("is Sam free tomorrow", false, known(samantha)))
        assertNull(PanelLinkAsk.hintedRoute("is Sam free tomorrow", false, known(samantha)))
        val fb = PanelLinkAsk.hintedRoute("is Samantha free tomorrow", false, known(samantha)) as? LinkCommand.Ask
        assertEquals(LinkAskKind.FREE_BUSY, fb?.kind)
        assertEquals("Samantha", fb?.who)
    }

    /** What the loose read (prefix, near spelling, any word) makes of [q]: proves each null below isn't for want of a match. */
    private fun loose(q: String, files: Boolean, k: PanelLinkAsk.Known) =
        LinkRouter.route(q, ZonedDateTime.now(), files) { LinkPeople.isPaired(it, k.views, k.people) }

    // fix-link-card-names (review-fix-voice-words-paired L3): "me" and "we" read as a prefix of a paired name put that person on
    // the card. Every paired ask now names someone exactly, so these keep today's path.
    // r2r-msg-1-c (the main session's call on 163.16): LinkPeople.isPaired no longer reads loosely, so the `loose` lines that
    // proved the loose read paired "me", "we", "Melisa" and « moi » now expect nobody: the loose read is gone, they are guards.
    @Test fun sendMeTheReceiptNamesNobody() {
        val k = known(Person("p-melissa", "Melissa"))
        assertTrue(PanelLinkAsk.hinted("send me the receipt", files = true))
        assertNull(loose("send me the receipt", true, k))
        assertNull(PanelLinkAsk.hintedRoute("send me the receipt", true, k))
    }

    @Test fun areWeFreeTomorrowNamesNobody() {
        val k = known(Person("p-wendy", "Wendy"))
        assertTrue(PanelLinkAsk.hinted("are we free tomorrow", files = false))
        assertNull(loose("are we free tomorrow", false, k))
        assertNull(PanelLinkAsk.hintedRoute("are we free tomorrow", false, k))
        val c = PanelLinkAsk.hintedRoute("is Wendy free tomorrow", false, k) as? LinkCommand.Ask
        assertEquals(LinkAskKind.FREE_BUSY, c?.kind)
        assertEquals("Wendy", c?.who)
    }

    // review-fix-voice-words-paired L1: a near spelling or « moi » on the hinted path picks nobody, whatever the kind.
    @Test fun aNearSpellingOrMoiNamesNobody() {
        val melissa = known(Person("p-melissa", "Melissa"))
        for (q in listOf("remind Melisa to cancel the dentist", "is Melisa free tomorrow", "cancel the dinner with Melisa")) {
            assertNull(q, loose(q, false, melissa))
            assertNull(q, PanelLinkAsk.hintedRoute(q, false, melissa))
        }
        val moira = known(Person("p-moira", "Moira"))
        for (q in listOf("rappelle à moi d'annuler le dentiste", "est-ce que moi est libre demain")) {
            assertNull(q, loose(q, false, moira))
            assertNull(q, PanelLinkAsk.hintedRoute(q, false, moira))
        }
        val c = PanelLinkAsk.hintedRoute("cancel the dinner with Melissa", false, melissa) as? LinkCommand.Ask
        assertEquals(LinkAskKind.CANCEL_PLAN, c?.kind)
        assertEquals("Melissa", c?.who)
    }

    @Test fun someoneNotPairedKeepsTodaysPath() {
        for (q in forms.keys) {
            assertNull(q, PanelLinkAsk.pairedWords(q.replace("Sam", "Alex"), paired))
            assertNull(q, PanelLinkAsk.pairedWords(q) { false })
        }
    }

    @Test fun meIsNeverAPerson() {
        for (q in listOf("remind me to bring the chairs", "tell me a joke", "send me the lease", "tell me I'm 10 minutes away",
            "send me Mom's contact", "rappelle-moi d'apporter les chaises", "dis-moi que je suis à 10 minutes")) {
            assertNull(q, PanelLinkAsk.pairedWords(q) { true })
        }
    }

    @Test fun aPairedNameInsideALongerOneIsNotThem() {
        for (q in listOf("tell Samantha I'm 10 minutes away", "remind Sam's mom to bring the chairs", "send Samuel Mom's contact",
            "rappelle à Samantha d'apporter les chaises")) {
            assertNull(q, PanelLinkAsk.pairedWords(q, paired))
        }
        assertFalse(LinkPeople.named("Samantha", listOf(sam)))
        assertFalse(LinkPeople.named("Sam's mom", listOf(sam)))
    }

    @Test fun robotToRobotOffOrNobodyPairedChangesNothing() {
        for (q in forms.keys) {
            assertNull(q, PanelLinkAsk.pairedWords(q, null as PanelLinkAsk.Known?))
            assertNull(q, PanelLinkAsk.pairedWords(q, PanelLinkAsk.Known(0L, emptyList(), listOf(sam))))
        }
    }

    // fix-cr-14c-link (c14c-A1): "tell" and "let ... know" reach the ETA rule for anyone paired, and a cue anywhere beside an
    // amount anywhere made a plain message an ETA card ("10 minutes away") for Mom's Robot, the rest of the words dropped.
    private val family: (String) -> Boolean = { LinkPeople.named(it, listOf(sam, Person("p-mom", "Mom"), Person("p-maman", "Maman"))) }

    @Test fun aMessageWithATimeInItIsNoEta() {
        // Each is an ETA on 4a1a9d979 ("back in", "away", "from", « je suis à », « j'arrive » anywhere, the first amount anywhere).
        val plain = listOf("tell Mom I'll call her back in 10 minutes", "tell Mom I'm going away for 2 hours",
            "let Sam know I'm leaving from work in 10 minutes", "tell Mom I'll be away from my phone for 20 minutes",
            "dis à Sam que je suis à l'épicerie pour 20 minutes", "dis à Maman que j'arrive pas à trouver mes clés depuis 10 minutes")
        assertEquals(emptyList<String>(), plain.filter { PanelLinkAsk.pairedWords(it, family) != null })
        // No cue: null on 4a1a9d979 too; « dans 10 minutes » alone must not make it an ETA.
        assertNull(PanelLinkAsk.pairedWords("dis à Maman que je te rappelle dans 10 minutes", family))
    }

    @Test fun anEtaToSomeonePairedStaysAnEta() {
        val etas = linkedMapOf("tell Sam I'm 10 minutes away" to "Sam", "tell Mom I'll be home in 20 minutes" to "Mom",
            "tell Mom I'll be back in 10 minutes" to "Mom", "let Sam know I'm 5 minutes from work" to "Sam",
            "tell Mom I'm on my way, 10 minutes" to "Mom", "dis à Maman que j'arrive dans 10 minutes" to "Maman",
            "dis à Sam que je suis à 5 minutes" to "Sam", "dis à Maman qu'on arrive dans cinq minutes" to "Maman")
        for ((q, who) in etas) {
            val c = PanelLinkAsk.pairedWords(q, family)
            assertEquals(q, LinkAskKind.ETA, c?.kind)
            assertEquals(q, who, c?.who)
        }
    }

    // r2r-msg-1-c (the main session's call on 163.16): a whole first name that is one paired person's reaches that person in the
    // app too, in English and in French; a part of it, or a first name two people share, reaches nobody.
    @Test fun aWholeFirstNameReachesThatOnePerson() {
        val k = known(Person("p-samroy", "Sam Roy"), Person("p-lea", "Léa Gagnon"), Person("p-marie", "Marie-Ève Gagnon"))
        for ((q, who) in listOf("ask Sam's robot to bring chips" to "Sam", "demande au robot de Léa d'apporter des chips" to "Léa",
                "ask Marie Ève a question: are you coming?" to "Marie Ève")) {
            val c = PanelLinkAsk.hintedRoute(q, false, k) as? LinkCommand.Ask
            assertEquals(q, LinkAskKind.QUESTION, c?.kind)
            assertEquals(q, who, c?.who)
            assertEquals(q, 1, PanelLinkAsk.exactly(who, k).size)
        }
        assertEquals(listOf("p-samroy"), PanelLinkAsk.exactly("Sam", k).map { it.person.id })
        assertFalse(PanelLinkAsk.hintedRoute("ask Sa's robot to bring chips", false, k) is LinkCommand.Ask)
        assertFalse(PanelLinkAsk.hintedRoute("demande au robot de Marie d'apporter des chips", false, k) is LinkCommand.Ask)
        val twoSams = known(Person("p-samroy", "Sam Roy"), Person("p-samlee", "Sam Lee"))
        assertFalse(PanelLinkAsk.hintedRoute("ask Sam's robot to bring chips", false, twoSams) is LinkCommand.Ask)
        assertEquals(emptyList<String>(), PanelLinkAsk.exactly("Sam", twoSams).map { it.person.id })
    }

    private fun pairedView(p: Person) = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE, 1_789_999_200L, p.name, p.id,
        Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)
    /** [paired] paired, and [others] in your People too, not paired. */
    private fun knownWith(paired: List<Person>, others: List<Person>) = PanelLinkAsk.Known(0L, paired.map { pairedView(it) }, paired + others)
    private val samRoy = Person("p-roy", "Sam Roy", aliases = listOf("Bro"), nicknames = listOf("Sammy"))
    private val samLee = Person("p-lee", "Sam Lee")
    private fun sentAs(q: String, k: PanelLinkAsk.Known) = PanelLinkAsk.pairedWords(q, k)?.let { "${it.kind} ${it.who}" } ?: "null"
    private fun sends(k: PanelLinkAsk.Known, cases: Map<String, String>) =
        assertEquals(cases.map { "${it.key} -> ${it.value}" }, cases.keys.map { "$it -> ${sentAs(it, k)}" })

    /**
     * r2r-msg-1-d, break 4 (163.20 b), fails on 8e87a57d1: pairedWords reads with LinkPeople.isNamed, which is isPaired since
     * r2r-msg-1-c (LinkAsk.kt:290), so a whole first name pairs ("Sam" for Sam Roy, firstNamed over the paired only) even when
     * Sam Lee, in your People and not paired, shares it: "tell Sam I'm 10 minutes away" goes Robot to Robot to Sam Roy. A whole
     * first name pairs only when no other contact shares it; otherwise null, the contacts' way (contactsAskWhichSamToday). A
     * name, alias or nickname said in full still pairs.
     */
    @Test fun aFirstNameAnotherContactSharesGoesTheContactsWay() = sends(knownWith(listOf(samRoy), listOf(samLee)), linkedMapOf(
        "tell Sam I'm 10 minutes away" to "null",
        "remind Sam to bring the chairs" to "null",
        "send Sam Mom's contact" to "null",
        "dis à Sam que je suis à 10 minutes" to "null",
        "rappelle à Sam d'apporter les chaises" to "null",
        "envoie à Sam le contact de maman" to "null",
        "tell Sam Roy I'm 10 minutes away" to "ETA Sam Roy",
        "tell Sammy I'm 10 minutes away" to "ETA Sammy",
        "tell Bro I'm 10 minutes away" to "ETA Bro",
        "dis à Sam Roy que je suis à 10 minutes" to "ETA Sam Roy",
    ))

    /** r2r-msg-1-d guards for break 4, pass on 8e87a57d1: nobody else shares "Sam" ("Samantha" doesn't), so it still pairs. */
    @Test fun aFirstNameNoOtherContactSharesStillPairs() {
        sends(knownWith(listOf(samRoy), emptyList()), linkedMapOf(
            "tell Sam I'm 10 minutes away" to "ETA Sam",
            "rappelle à Sam d'apporter les chaises" to "REMINDER Sam"))
        sends(knownWith(listOf(samRoy), listOf(Person("p-samantha", "Samantha"))), linkedMapOf(
            "tell Sam I'm 10 minutes away" to "ETA Sam"))
        sends(knownWith(listOf(samRoy, samLee), emptyList()), linkedMapOf(
            "tell Sam I'm 10 minutes away" to "null",
            "tell Sam Lee I'm 10 minutes away" to "ETA Sam Lee"))
    }

    /**
     * r2r-msg-1-d, break 4's other half, passes on 8e87a57d1: the contacts' way with two Sams, as today (2.0): "Sam" matches Sam
     * Roy and Sam Lee alike, so the card asks which (ContactMatcher.best keeps both, sure is false) and never picks one alone.
     */
    @Test fun contactsAskWhichSamToday() {
        val both = ContactMatcher.best("Sam", listOf(ContactName("s:1", "Sam Roy"), ContactName("s:2", "Sam Lee")))
        assertEquals(setOf("Sam Roy", "Sam Lee"), both.map { it.name }.toSet())
        assertFalse(ContactMatcher.sure(both, destinations = 1))
    }

    /**
     * r2r-msg-1-e, breaks 1 to 3 end to end (check-r2r-msg-1-d), fails on aaa20913b: « Sam ou Léa » and "Sam's robot or Léa's
     * robot" make a question card for Sam alone (LinkRouter.kt:127 and 309), and « Léa où et quand » makes none (TOGETHER_FR,
     * 232). An ask naming two people makes no card; a question to Léa makes hers, « ou » inside it and all.
     */
    @Test fun anAskNamingTwoPeopleMakesNoCard() {
        val k = known(Person("p-samroy", "Sam Roy"), Person("p-lea", "Léa"))
        fun card(q: String) = (PanelLinkAsk.hintedRoute(q, false, k) as? LinkCommand.Ask)?.let { "${it.kind} ${it.who}" } ?: "none"
        val cases = linkedMapOf(
            "demande au robot de Sam ou Léa d'apporter des chips" to "none",
            "Demandez au robot de Léa ou Sam s'il est libre vendredi" to "none",
            "ask Sam's robot or Léa's robot where the party is" to "none",
            "demande au robot de Sam, Léa et Max d'apporter des chips" to "none",
            "demande au robot de Léa où et quand est la fête" to "QUESTION Léa",
            "demande au robot de Léa si c'est vendredi ou samedi" to "QUESTION Léa",
            "demande au robot de Sam où Léa a mis les clés" to "QUESTION Sam",
        )
        assertEquals(cases.map { "${it.key} -> ${it.value}" }, cases.keys.map { "$it -> ${card(it)}" })
    }

    /**
     * r2r-msg-1-f, breaks 1 to 4 end to end (check-r2r-msg-1-e), fails on 744143651: another() (LinkRouter.kt:246-256) reads one
     * word after « ou », "or", "and" or a comma and takes it for a name only when it's capitalised or paired, so "and also Léa's
     * robot", « ou à Léa », or Max and Léo (in your People, not paired) in lower case leave Sam a question card; in capitals the
     * « EST » of « OU EST » is a second person and « si et quand » reads as two people (TOGETHER_FR, :233), so Léa gets none;
     * "both Sam" says "not paired". Someone else asked makes no card; a name inside the question stays in Sam's.
     */
    @Test fun aSecondPersonAskedHoweverJoinedMakesNoCard() {
        val k = knownWith(listOf(Person("p-sam", "Sam Roy"), Person("p-lea", "Léa")), listOf(Person("p-max", "Max"), Person("p-leo", "Léo")))
        fun card(q: String) = when (val c = PanelLinkAsk.hintedRoute(q, false, k)) {
            null -> "none"
            is LinkCommand.Ask -> "${c.kind} ${c.who.lowercase()}"
            else -> c::class.simpleName ?: "?"
        }
        val cases = linkedMapOf(
            "ask Sam's robot and also Léa's robot where the party is" to "none",
            "Demandez au robot de Sam puis à celui de Léa où est la fête" to "none",
            "demande au robot de Sam ou à Léa d'apporter des chips" to "none",
            "Demandez au robot de Sam ou bien de Léa d'apporter des chips" to "none",
            "ask sam's robot or max where the party is" to "none",
            "demande au robot de sam ou à celui de max où est la fête" to "none",
            "demande au robot de sam, max et léo d'apporter des chips" to "none",
            "Demandez au robot de sam, max et léo d'apporter des chips" to "none",
            "ask both Sam's robot and Léa's robot where the party is" to "none",
            "demande au robot de Léa si et quand elle peut venir" to "QUESTION léa",
            "DEMANDE AU ROBOT DE LÉA OU EST LA FÊTE" to "QUESTION léa",
            "ask Sam's robot if Léa and I can come" to "QUESTION sam",
            "demande au robot de Sam si Léa ou moi on peut venir" to "QUESTION sam",
            "ask Sam's robot if Max can come" to "QUESTION sam",
        )
        assertEquals(cases.map { "${it.key} -> ${it.value}" }, cases.keys.map { "$it -> ${card(it)}" })
    }

    /**
     * r2r-msg-1-g, breaks 1 to 3 end to end (check-r2r-msg-1-f), fails on 216d50462: another() (LinkRouter.kt:276-278) counts a
     * second name only right after "or", "and", « ou », « et » or a comma, or after « à » or « de » when it's paired, so "then
     * Léa", "and then max" (in your People, not paired), « puis à Léa », « ou bien Léa » and « ou à Olivier » leave Sam a
     * question card, and the French form (:285) reads « Sam puis Léa » and « Sam Vendredi » as the name. Someone else named
     * before the question: no card; one Robot asked alone, names inside the question and a capital that isn't a name: Sam's.
     */
    @Test fun aSecondPersonAfterAnyWordsMakesNoCard() {
        val k = knownWith(listOf(Person("p-sam", "Sam Roy"), Person("p-lea", "Léa")), listOf(Person("p-max", "Max"), Person("p-oli", "Olivier")))
        fun card(q: String) = when (val c = PanelLinkAsk.hintedRoute(q, false, k)) {
            null -> "none"
            is LinkCommand.Ask -> "${c.kind} ${c.who.lowercase()}"
            else -> c::class.simpleName ?: "?"
        }
        val cases = linkedMapOf(
            "ask Sam's robot then Léa where the party is" to "none",
            "ask sam's robot and then max where the party is" to "none",
            "ask Sam's robot as well as Léa's where the party is" to "none",
            "demande au robot de Sam puis à Léa où est la fête" to "none",
            "Demandez au robot de Sam ainsi qu'à Léa d'apporter des chips" to "none",
            "demande au robot de Sam ou bien Léa où est la fête" to "none",
            "demande au robot de sam ou à max où est la fête" to "none",
            "Demandez au robot de Sam ou à Olivier où est la fête" to "none",
            "demande au robot de Sam puis Léa où est la fête" to "none",
            "demande au robot de Sam Vendredi ou samedi pour la fête" to "QUESTION sam",
            "ask Sam's robot where the party is" to "QUESTION sam",
            "ask Sam's robot if Léa and Max can come" to "QUESTION sam",
            "demande au robot de Sam si Léa puis Max passent" to "QUESTION sam",
            "ask Sam's robot Friday or Saturday for the party" to "QUESTION sam",
        )
        assertEquals(cases.map { "${it.key} -> ${it.value}" }, cases.keys.map { "$it -> ${card(it)}" })
    }

    // polish-r2r-6 (P-6.1, P-6.2): the other French verb forms and the ETAs people say reach Sam's Robot (Sam paired). Fails on
    // the base: PAIRED_HINT (PanelLinkAsk.kt:66) has « dis » and « rappelle » but not « dire », « dites », « rappeler » or
    // « rappelez », so those never reach LinkRouter; the ETAs reach it and get null (no amount or no cue, LinkAsk.kt:189).
    @Test fun otherFrenchFormsAndEverydayEtasReachAPairedRobot() {
        val cases = linkedMapOf("tu peux dire à Sam que je suis à 10 minutes" to "ETA Sam", "dites à Sam que je suis à 10 minutes" to "ETA Sam",
            "pourrais-tu rappeler à Sam d'apporter la tente" to "REMINDER Sam", "rappelez à Sam d'apporter la tente" to "REMINDER Sam",
            "tell Sam I'll be there in 10" to "ETA Sam", "tell Sam I'm 10 minutes out" to "ETA Sam",
            "dis à Sam que je vais être là dans 10 minutes" to "ETA Sam", "dis à Sam que je suis à un quart d'heure" to "ETA Sam")
        assertEquals(cases.map { "${it.key} -> ${it.value}" }, cases.keys.map { q -> "$q -> ${PanelLinkAsk.pairedWords(q, paired)?.let { "${it.kind} ${it.who}" }}" })
    }
}
