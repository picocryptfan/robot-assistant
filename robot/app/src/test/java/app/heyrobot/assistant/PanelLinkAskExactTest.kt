package app.heyrobot.assistant

import app.heyrobot.core.Person
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.link.LinkAskKind
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPeople
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Q120 (review-fix-link-card-names L1 to L3): ask_robot's card and "stop answering … on your own" pick a paired person only by
// an exact name, alias or nickname, whichever path brought the words (the model's ask_robot too); "me", "we", « moi », « on » never.
class PanelLinkAskExactTest {
    private val melissa = Person("p-melissa", "Melissa")
    private val samantha = Person("p-samantha", "Samantha")
    private val wendy = Person("p-wendy", "Wendy")
    private val ondine = Person("p-ondine", "Ondine")
    private val moira = Person("p-moira", "Moira")

    private fun known(vararg people: Person) = PanelLinkAsk.Known(0L, people.map { p -> PairingView(LinkIds.newId(), PairingPhase.ACTIVE,
        LinkMode.PRIVATE, 1_789_999_200L, p.name, p.id, Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0) },
        people.toList())

    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)

    private fun names(who: String, k: PanelLinkAsk.Known) = PanelLinkAsk.exactly(who, k).map { it.person.name }

    // L1: the model's ask_robot(person "Sam") with Samantha paired, or (person "me") with Melissa: no card names them.
    @Test fun theModelsPersonPicksOnlyAnExactName() {
        val k = known(melissa, samantha, wendy, ondine, moira)
        for (who in listOf("Sam", "me", "Me", "moi", "we", "on", "Melisa", "Wend")) {
            assertTrue(who, LinkPeople.find(who, k.views, k.people).isNotEmpty()) // the loose lookup would pick someone
            assertEquals(who, emptyList<String>(), names(who, k))
            // review-lows-sweep-dev14 call 2: a word for yourself gets a line of its own.
            val line = if (who.lowercase() in setOf("me", "moi", "we", "on")) LinkStrings.thatsYou() else LinkStrings.noSuchName()
            assertEquals(who, line.en(), PanelLinkAsk.nobody(who, k).en())
            assertEquals(who, line.render(fr), PanelLinkAsk.nobody(who, k).render(fr))
        }
        assertEquals(listOf("Samantha"), names("Samantha", k))
        assertEquals(listOf("Melissa"), names(" melissa ", k))
    }

    @Test fun anExactAliasOrNicknameStillPicksThem() {
        val sam = Person("p-samantha", "Samantha", aliases = listOf("Sam"))
        val k = known(sam, melissa)
        assertEquals(listOf("Samantha"), names("Sam", k))
        assertEquals(listOf("Samantha"), names("sam", k))
    }

    // « on » and "me" are never a person, even as someone's exact alias.
    @Test fun aWordForYourselfIsNeverAPersonEvenAsAnAlias() {
        val k = known(Person("p-x", "Xavier", aliases = listOf("on", "me")))
        assertEquals(emptyList<String>(), names("on", k))
        assertEquals(emptyList<String>(), names("me", k))
    }

    // L2: "stop answering me on your own" reads as a stop for "me"; with Melissa paired it picks nobody.
    @Test fun stopAnsweringMeOnYourOwnPicksNobody() {
        val k = known(melissa)
        val c = PanelLinkAsk.hintedRoute("stop answering me on your own", false, k)
        assertTrue("$c", c is LinkCommand.StopAlone)
        val who = (c as LinkCommand.StopAlone).who
        assertTrue(who, LinkPeople.find(who, k.views, k.people).isNotEmpty())
        assertEquals(emptyList<String>(), names(who, k))
        assertEquals(LinkStrings.thatsYou().en(), PanelLinkAsk.nobody(who, k).en())
    }

    // review-lows-sweep-dev14 call 2: the way forward in the same line, and never a paired person's name.
    @Test fun noSuchNameSaysTheWayForwardAndNamesNobody() {
        val k = known(melissa, samantha)
        assertEquals("No paired Robot has that name. Use their name as it is in People.", PanelLinkAsk.nobody("Sam", k).en())
        assertEquals("Aucun Robot jumel\u00e9 ne porte ce nom. Utilise son nom tel qu\u2019il est dans Personnes.", PanelLinkAsk.nobody("Sam", k).render(fr))
        assertEquals("That word means you. Use the other person's name as it is in People.", PanelLinkAsk.nobody("me", k).en())
        for (who in listOf("Sam", "me", "Melisa")) for (s in listOf(PanelLinkAsk.nobody(who, k).en(), PanelLinkAsk.nobody(who, k).render(fr)))
            assertTrue(s, !s.contains("Samantha") && !s.contains("Melissa"))
    }

    // L3: a Robot named by words nobody is paired under, even loosely, stays an ask and says not paired (takeIf's keep branch).
    @Test fun aRobotNobodyLikeIsPairedStaysAnAskAndSaysNotPaired() {
        val k = known(melissa, samantha)
        val c = PanelLinkAsk.hintedRoute("ask Bob's robot when he's free tomorrow", false, k)
        assertTrue("$c", c is LinkCommand.Ask)
        assertEquals(LinkAskKind.FREE_BUSY, (c as LinkCommand.Ask).kind)
        assertEquals("Bob", c.who)
        assertEquals(emptyList<String>(), names("Bob", k))
        assertEquals(LinkStrings.notPaired("name" to "Bob").en(), PanelLinkAsk.nobody("Bob", k).en())
    }

    // lows-sweep-dev14 (review-fix-link-card-names-b L2): a word for yourself with a mark or another case is still you.
    @Test fun aWordForYourselfWithAMarkIsStillYou() {
        val k = known(Person("p-x", "Xavier", aliases = listOf("on", "me")))
        for (w in listOf("Me.", "On!", "MOI ?", " me, ", "Nous…")) org.junit.Assert.assertTrue(w, PanelLinkAsk.exactly(w, k).isEmpty())
    }
}
