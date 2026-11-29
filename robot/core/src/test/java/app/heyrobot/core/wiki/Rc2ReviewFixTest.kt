// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.wiki

import app.heyrobot.core.ActionRecord
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.FollowUps
import app.heyrobot.core.ToolName
import app.heyrobot.core.TurnRole
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.lists.ListsCommand
import app.heyrobot.core.lists.ListsRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** fix-review-143-rc2: review-143-rc2's must-fix and Lows 2, 3, 4, 6 and 7, from your side: what you say, what Robot does. */
class Rc2ReviewFixTest {
    private class Copy(override val lang: String, val pages: Map<String, String>) : WikiCopy {
        override val date: String? = null
        override fun titles(query: String, max: Int) = pages.keys.filter { it.equals(query, true) }.map { WikiCopy.Hit(it, it) }
        override fun search(query: String, max: Int) = titles(query, max)
        override fun article(path: String) = pages[path]?.let { WikiCopy.Page(path, path, it) }
    }
    private val today = LocalDate.of(2026, 11, 15)
    private val curie = WikiFollow.said("r1", "Who was Marie Curie?", "Marie Curie", "Marie Curie was a Polish and naturalised-French physicist and chemist. She shared the 1903 Nobel Prize in Physics.", null)
    private val curieFr = WikiFollow.said("r1", "Qui était Marie Curie ?", "Marie Curie", "Marie Curie était une physicienne et chimiste. Elle est née le 7 novembre 1867 à Varsovie.", null)
    private fun goes(q: String, said: List<WikiFollow.Said>, lastIsWiki: Boolean, lastActed: Boolean = false): Boolean =
        WikiFollow.ask(q, said, lastIsWiki, lastActed)?.let { WikiTurn.follows(it, q, false, false, false) } == true

    @Test fun `1 she after a chat about a friend is never Marie Curie`() {
        // "Who was Marie Curie?", then a chat (Robot's last reply wasn't the copy's), then words about someone else.
        for (q in listOf("When is she coming?", "What should I get her?", "How old is she?", "Is she still alive?"))
            assertFalse(q, goes(q, listOf(curie), lastIsWiki = false))
        // An action in between with the turns since not known (none passed) ends it, fail closed; with them known, "she"
        // holds across a timer that brings up no one (test 8, fix-review-143-rc2-b).
        assertFalse(goes("When is she coming?", listOf(curie), lastIsWiki = false, lastActed = true))
        for (q in listOf("Quand vient-elle ?", "Quel âge a-t-elle ?", "Est-elle toujours en vie ?", "Où est-elle née ?"))
            assertFalse(q, goes(q, listOf(curieFr), lastIsWiki = false))
        // Right after her article, a question no article answers stays out of it.
        assertFalse(goes("Is she coming tonight?", listOf(curie), lastIsWiki = true))
        assertFalse(goes("Est-ce qu'elle vient ce soir ?", listOf(curieFr), lastIsWiki = true))
    }

    // fix-review-143-rc2-b (2): the main session's call: turns that bring up no one else keep "she"; someone else ends it.
    private fun subject(q: String, said: List<WikiFollow.Said>, since: List<String>?): String? =
        WikiFollow.ask(q, said, false, true, since)?.takeIf { WikiTurn.follows(it, q, false, false, false) }?.let { (it as? WikiFollow.Ask.Look)?.subject ?: (it as? WikiFollow.Ask.Age)?.person }

    @Test fun `8 she holds across a timer, a list or a note that bring up no one`() {
        val timer = listOf("Set a timer for 10 minutes", "Timer set for 10 minutes.", "How long is left on it?", "About 9 minutes left.")
        val list = listOf("Add milk to my shopping list", "Added milk to your shopping list.")
        val note = listOf("Take a note: buy stamps", "Saved your note.")
        for (since in listOf(timer, list, note)) {
            assertEquals(since.toString(), "Marie Curie", subject("When did she die?", listOf(curie), since))
            assertEquals(since.toString(), "Marie Curie", subject("Where was she born?", listOf(curie), since))
        }
        val minuterie = listOf("Mets une minuterie de 5 minutes", "Minuterie de 5 minutes réglée.", "Il reste combien de temps dessus ?", "Il reste 4 minutes.")
        assertEquals("Marie Curie", subject("Où est-elle née ?", listOf(curieFr), minuterie))
        assertEquals("Marie Curie", subject("Il est mort où ?", listOf(curieFr.copy(person = "Marie Curie")), minuterie))
    }

    @Test fun `8 someone else brought up between ends she, EN and FR`() {
        val friend = listOf("My friend is visiting tomorrow", "That sounds fun. What are you planning?")
        val named = listOf("Sarah is coming over tonight", "Have a great evening with Sarah.")
        val read = listOf("Read my messages", "Message from Sam: I'll be there at 6.")
        val timerThenFriend = listOf("Set a timer for 10 minutes", "Timer set for 10 minutes.") + friend
        for (since in listOf(friend, named, read, timerThenFriend))
            for (q in listOf("When is she coming?", "What should I get her?", "How old is she?", "When was she born?", "Is she still alive?"))
                assertEquals("$q after $since", null, subject(q, listOf(curie), since))
        val soeur = listOf("Ma sœur vient ce soir", "Super, passe une belle soirée.")
        val message = listOf("Lis mes messages", "Message de Julie : j'arrive à 18 h.")
        val nommee = listOf("Je soupe avec Julie", "Bon souper avec Julie.")
        for (since in listOf(soeur, message, nommee))
            for (q in listOf("Quand vient-elle ?", "Qu'est-ce que je lui achète ?", "Quel âge a-t-elle ?", "Où est-elle née ?"))
                assertEquals("$q after $since", null, subject(q, listOf(curieFr), since))
        // Turns not known end it too.
        assertEquals(null, subject("When did she die?", listOf(curie), null))
    }

    @Test fun `1 she right after her article is still Marie Curie`() {
        assertEquals(WikiFollow.Ask.Look("When was Marie Curie born", "Marie Curie"), WikiFollow.ask("When was she born?", listOf(curie), true, false))
        assertTrue(goes("When was she born?", listOf(curie), true))
        assertEquals("Marie Curie", (WikiFollow.ask("Où est-elle née ?", listOf(curieFr), true, false) as WikiFollow.Ask.Look).subject)
        assertTrue(goes("Où est-elle née ?", listOf(curieFr), true))
        // Every turn since about her: the follow-up's reply keeps her for the next one.
        val born = WikiFollow.said("r2", "When was Marie Curie born", "Marie Curie", "Marie Curie was born on 7 November 1867 in Warsaw.", curie,
            WikiFollow.Ask.Look("When was Marie Curie born", "Marie Curie"))
        assertEquals(WikiFollow.Ask.Age("Marie Curie", WikiFollow.At.DEATH, null, "en"), WikiFollow.ask("How old was she when she died?", listOf(curie, born), true, false))
    }

    @Test fun `2 L M Montgomery with initials is the person she means`() {
        val en = WikiFollow.said("r1", "Who wrote Anne of Green Gables?", "Anne of Green Gables", "Anne of Green Gables was written by L. M. Montgomery, who grew up on Prince Edward Island.", null)
        assertEquals("L. M. Montgomery", en.person)
        assertEquals(WikiFollow.Ask.Age("L. M. Montgomery", WikiFollow.At.PUBLICATION, "Anne of Green Gables", "en"), WikiFollow.ask("How old was she when it came out?", listOf(en), true, false))
        assertEquals("L. M. Montgomery", (WikiFollow.ask("When was she born?", listOf(en), true, false) as WikiFollow.Ask.Look).subject)
        val fr = WikiFollow.said("r1", "Qui a écrit Anne… la maison aux pignons verts ?", "Anne… la maison aux pignons verts",
            "Anne… la maison aux pignons verts a été écrit par L. M. Montgomery, qui a grandi à l'Île-du-Prince-Édouard.", null)
        assertEquals("L. M. Montgomery", fr.person)
        assertEquals(WikiFollow.Ask.Age("L. M. Montgomery", WikiFollow.At.PUBLICATION, "Anne… la maison aux pignons verts", "fr"),
            WikiFollow.ask("Quel âge avait-elle à sa parution ?", listOf(fr), true, false))
    }

    @Test fun `3 a death in words in the lead's brackets counts`() {
        val fr = WikiDates.lifespan("Jean Tremblay (né le 12 mai 1920 à Paris et mort le 3 juin 2001 à Lyon) est un peintre.")
        assertEquals(WikiDates.Day(1920, 5, 12) to WikiDates.Day(2001, 6, 3), fr)
        val en = WikiDates.lifespan("John Smith (born 12 May 1920 in London; died 3 June 2001) was a painter.")
        assertEquals(WikiDates.Day(1920, 5, 12) to WikiDates.Day(2001, 6, 3), en)
        // A hyphenated place is no dash between two dates: a marriage is no death.
        assertEquals(WikiDates.Day(1920, 5, 12) to null, WikiDates.lifespan("Paul Roy (born 12 May 1920 in Saint-Jean, Quebec; married 1950) was a painter."))
        // "How old would he be now": a dead man is never given an age as if alive.
        val line = WikiFollow.dated(WikiFollow.Ask.Age("John Smith", WikiFollow.At.NOW, null, "en"),
            listOf(Copy("en", mapOf("John Smith" to "<p><b>John Smith</b> (born 12 May 1920 in London; died 3 June 2001) was a painter.</p>"))), today)!!
        assertFalse(line, line.contains("106"))
        assertTrue(line, line.contains("2001"))
        // A death named whose date can't be read: Robot can't tell, never an age.
        for ((lang, page) in listOf("en" to "<p><b>John Smith</b> (born 12 May 1920 in London; died in the spring of his last year) was a painter.</p>",
            "fr" to "<p><b>John Smith</b> (né le 12 mai 1920 à Londres et mort au printemps de sa dernière année) est un peintre.</p>")) {
            val l = WikiFollow.dated(WikiFollow.Ask.Age("John Smith", WikiFollow.At.NOW, null, lang), listOf(Copy(lang, mapOf("John Smith" to page))), today)!!
            assertTrue(l, !l.contains(Regex("\\d")))
        }
    }

    @Test fun `4 elle after the Eiffel Tower is not Marie Curie, ages too`() {
        val tour = WikiFollow.said("r2", "Qu'est-ce que la tour Eiffel ?", "Tour Eiffel", "La tour Eiffel est une tour de fer puddlé de 330 mètres de hauteur située à Paris.", curieFr)
        val ask = WikiFollow.ask("Quel âge a-t-elle ?", listOf(curieFr, tour), true, false)
        assertTrue("$ask", (ask as? WikiFollow.Ask.Age)?.person != "Marie Curie")
        val tower = WikiFollow.said("r2", "What is the Eiffel Tower?", "Eiffel Tower", "The Eiffel Tower is a wrought-iron lattice tower in Paris.", curie)
        assertTrue((WikiFollow.ask("How old is it?", listOf(curie, tower), true, false) as? WikiFollow.Ask.Age)?.person != "Marie Curie")
    }

    @Test fun `6 the answer to which one matches with the same words stripped from the items`() {
        assertEquals("La Croix", ListsRouter.picked("La Croix", ListsCommand.Which(listOf("La Croix", "milk"), Lang.EN)))
        assertEquals("take-out boxes", ListsRouter.picked("take-out boxes", ListsCommand.Which(listOf("take-out boxes", "eggs"), Lang.EN)))
        assertEquals("la crème", ListsRouter.picked("la crème", ListsCommand.Which(listOf("la crème", "le lait"), Lang.FR)))
        assertEquals("la crème", ListsRouter.picked("enlève la crème", ListsCommand.Which(listOf("la crème", "le lait"), Lang.FR)))
    }

    private fun t(id: String, role: TurnRole, text: String, at: Long, note: Boolean = false) =
        ChatTurn(id, role, text, at, actions = if (note) listOf(ActionRecord(ToolName.ADD_NOTE, "Add a note", ActionStatus.DONE)) else emptyList())

    @Test fun `7 read it back after pause reading reads the saved note`() {
        val en = listOf(t("1", TurnRole.USER, "Take a note: the car is parked on level 3", 0), t("2", TurnRole.ASSISTANT, "Saved your note.", 1, note = true),
            t("3", TurnRole.USER, "Read it back", 2), t("4", TurnRole.ASSISTANT, "The car is parked on level 3.", 3),
            t("5", TurnRole.USER, "Pause reading", 4), t("6", TurnRole.ASSISTANT, "Paused.", 5))
        assertEquals("read me my last note", FollowUps.said("Read it back", en, FollowUps.To.READ))
        val fr = listOf(t("1", TurnRole.USER, "Prends une note : l'auto est au niveau 3", 0), t("2", TurnRole.ASSISTANT, "Note enregistrée.", 1, note = true),
            t("3", TurnRole.USER, "Relis-la", 2), t("4", TurnRole.ASSISTANT, "L'auto est au niveau 3.", 3),
            t("5", TurnRole.USER, "Mets la lecture en pause", 4), t("6", TurnRole.ASSISTANT, "En pause.", 5))
        assertEquals("lis-moi ma dernière note", FollowUps.said("Relis-la", fr, FollowUps.To.READ))
        // A chat in between still ends it.
        assertNull(FollowUps.said("Read it back", en + listOf(t("7", TurnRole.USER, "Tell me a joke", 6), t("8", TurnRole.ASSISTANT, "Why did…", 7)), FollowUps.To.READ))
    }
}
