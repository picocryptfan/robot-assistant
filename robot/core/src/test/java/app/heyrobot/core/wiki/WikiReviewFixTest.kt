// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.wiki

import app.heyrobot.core.ActionRecord
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.FollowUps
import app.heyrobot.core.ToolName
import app.heyrobot.core.TurnRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** fix-wiki-review-143: review-wiki-followups-143's must-fixes 1 to 7, from your side: what you ask, what Robot does. */
class WikiReviewFixTest {
    private class Copy(override val lang: String, val pages: Map<String, String>) : WikiCopy {
        override val date: String? = null
        override fun titles(query: String, max: Int) = pages.keys.filter { it.equals(query, true) }.map { WikiCopy.Hit(it, it) }
        override fun search(query: String, max: Int) = titles(query, max)
        override fun article(path: String) = pages[path]?.let { WikiCopy.Page(path, path, it) }
    }
    private val today = LocalDate.of(2026, 11, 14)
    private val curie = "<p><b>Maria Salomea Skłodowska-Curie</b> (née Skłodowska; 7 November 1867&nbsp;&ndash; 4 July 1934), known simply as <b>Marie Curie</b>, was a Polish and naturalised-French physicist and chemist who conducted pioneering research on radioactivity.</p>"
    private val montgomery = WikiFollow.said("r0", "Who wrote Anne of Green Gables?", "Anne of Green Gables", "Lucy Maud Montgomery wrote it.", null)

    @Test fun `1 who was Marie Curie then how old was she is Marie Curie`() {
        val s = WikiFollow.said("r1", "Who was Marie Curie?", "Marie Curie", "Marie Curie was a Polish and naturalised-French physicist and chemist. She shared the 1903 Nobel Prize in Physics with Pierre Curie.", null)
        val ask = WikiFollow.ask("How old was she when she died?", listOf(s), true, false)
        assertEquals(WikiFollow.Ask.Age("Marie Curie", WikiFollow.At.DEATH, null, "en"), ask)
        val line = WikiFollow.dated(ask!!, listOf(Copy("en", mapOf("Marie Curie" to curie))), today)!!
        assertTrue(line, line.startsWith("Marie Curie died on 4 July 1934, at 66."))
    }

    @Test fun `2 tell me about Marie Curie after another person is still Marie Curie`() {
        val s = WikiFollow.said("r1", "Tell me about Marie Curie", "Marie Curie", "Marie Curie was a Polish and naturalised-French physicist and chemist. She was the first woman to win a Nobel Prize.", montgomery)
        assertEquals(WikiFollow.Ask.Age("Marie Curie", WikiFollow.At.DEATH, null, "en"), WikiFollow.ask("How old was she when she died?", listOf(montgomery, s), true, false))
        // No person kept at all: still counted from her article, never a Look the model counts.
        val plain = WikiFollow.said("r1", "Tell me about Marie Curie", "Marie Curie", "Marie Curie was a physicist and chemist.", null)
        assertEquals(WikiFollow.Ask.Age("Marie Curie", WikiFollow.At.DEATH, null, "en"), WikiFollow.ask("How old was she when she died?", listOf(plain), true, false))
    }

    @Test fun `3 elle and sa after the Eiffel Tower are the tower`() {
        val anne = WikiFollow.said("r0", "Qui a écrit Anne… la maison aux pignons verts ?", "Anne… la maison aux pignons verts", "Lucy Maud Montgomery l'a écrit.", null)
        val tour = WikiFollow.said("r1", "Où se trouve la tour Eiffel ?", "Tour Eiffel", "La tour Eiffel se trouve à Paris, sur le Champ-de-Mars.", anne)
        for (q in listOf("Quand a-t-elle été construite ?", "Quelle est sa hauteur ?"))
            assertEquals(q, "Tour Eiffel", (WikiFollow.ask(q, listOf(anne, tour), true, false) as WikiFollow.Ask.Look).subject)
        // With a person's verb, « elle » is still the person.
        assertEquals("Lucy Maud Montgomery", (WikiFollow.ask("Où est-elle née ?", listOf(anne), true, false) as WikiFollow.Ask.Look).subject)
    }

    @Test fun `4 which article only for a question about a work`() {
        // "Remind me at 5 to call Mom" did something; "When is it?" is the reminder's, never "which article?".
        assertNull(WikiFollow.ask("When is it?", listOf(montgomery), false, true))
        assertNull(WikiFollow.ask("What time is it for?", listOf(montgomery), false, true))
        assertTrue(WikiFollow.ask("Who wrote it?", listOf(montgomery), false, true) is WikiFollow.Ask.Which)
    }

    @Test fun `5 a span is never a number from the reply that isn't the article's date`() {
        val tower = "<p>The <b>CN Tower</b> (French: <i>Tour CN</i>) is a 553.3&nbsp;m-high (1,815.3&nbsp;ft) concrete communications and observation tower in Toronto, Ontario, Canada. Built on the former Railway Lands, it was completed in 1976.</p>"
        val s = WikiFollow.said("r0", "How tall is the CN Tower?", "CN Tower", "The CN Tower is 553.3 metres tall. It was completed in 1976.", null)
        val ask = WikiFollow.ask("How long ago was that?", listOf(s), true, false) as WikiFollow.Ask.Span
        val line = WikiFollow.dated(ask, listOf(Copy("en", mapOf("CN Tower" to tower))), today)!!
        assertTrue(line, line.contains("49 or 50 years ago (1976)") && !line.contains("553"))
        // A year the model said that the article doesn't hold: can't tell.
        val wrong = WikiFollow.dated(WikiFollow.Ask.Span("CN Tower", WikiDates.Day(1977), "en"), listOf(Copy("en", mapOf("CN Tower" to tower))), today)!!
        assertTrue(wrong, wrong.contains("can't tell") && !wrong.contains("1977"))
    }

    @Test fun `6 BC dates are never read as AD`() {
        val alexander = "<p><b>Alexander III of Macedon</b> (Ancient Greek: Ἀλέξανδρος; 20 or 21 July 356 BC&nbsp;&ndash; 10 or 11 June 323 BC), most commonly known as <b>Alexander the Great</b>, was a king of the ancient Greek kingdom of Macedon.</p>"
        val caesar = "<p><b>Gaius Julius Caesar</b> (12 July 100 BC&nbsp;&ndash; 15 March 44 BC) was a Roman general and statesman.</p>"
        assertTrue(WikiDates.all("356 BC, 323 av. J.-C.").isEmpty())
        for ((who, page, at) in listOf(Triple("Alexander the Great", alexander, WikiFollow.At.DEATH), Triple("Julius Caesar", caesar, WikiFollow.At.NOW))) {
            val line = WikiFollow.dated(WikiFollow.Ask.Age(who, at, null, "en"), listOf(Copy("en", mapOf(who to page))), today)!!
            assertTrue(line, line.contains("can't tell") && !line.contains(Regex("\\d")))
        }
    }

    @Test fun `7 read that again after another answer is not the note`() {
        val note = listOf(ChatTurn("n1", TurnRole.USER, "Take a note", 0L),
            ChatTurn("n2", TurnRole.ASSISTANT, "Saved your note.", 1L, actions = listOf(ActionRecord(ToolName.ADD_NOTE, "Add a note", ActionStatus.DONE))))
        assertEquals("read me my last note", FollowUps.said("Read it back", note, FollowUps.To.READ))
        val after = note + listOf(ChatTurn("w1", TurnRole.USER, "Who wrote Anne of Green Gables?", 2L), ChatTurn("w2", TurnRole.ASSISTANT, "Lucy Maud Montgomery wrote it.", 3L))
        assertNull(FollowUps.said("Read that again", after, FollowUps.To.READ))
    }
}
