// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.wiki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// fix-review-143-rc2-d: review-143-rc2-d's Lows 3 and 5, from your side: what you say after Wikipedia's answer, and the age
// Robot gives for a lead whose death is written in words it didn't know.
class Rc2dReviewFixTest {
    private class Copy(override val lang: String, val pages: Map<String, String>) : WikiCopy {
        override val date: String? = null
        override fun titles(query: String, max: Int) = pages.keys.filter { it.equals(query, true) }.map { WikiCopy.Hit(it, it) }
        override fun search(query: String, max: Int) = titles(query, max)
        override fun article(path: String) = pages[path]?.let { WikiCopy.Page(path, path, it) }
    }
    private val today = LocalDate.of(2026, 11, 15)
    private val curie = WikiFollow.said("r1", "Who was Marie Curie?", "Marie Curie", "Marie Curie was a Polish and naturalised-French physicist and chemist. She shared the 1903 Nobel Prize in Physics.", null)
    private val curieFr = WikiFollow.said("r1", "Qui était Marie Curie ?", "Marie Curie", "Marie Curie était une physicienne et chimiste. Elle est née le 7 novembre 1867 à Varsovie.", null)
    private fun goes(q: String, said: List<WikiFollow.Said>, lastIsWiki: Boolean, since: List<String>? = null): Boolean =
        WikiFollow.ask(q, said, lastIsWiki, false, since)?.let { WikiTurn.follows(it, q, false, false, false) } == true
    private fun about(q: String, said: List<WikiFollow.Said>, lastIsWiki: Boolean, since: List<String>? = null): String? =
        when (val a = WikiFollow.ask(q, said, lastIsWiki, false, since)) { is WikiFollow.Ask.Look -> a.subject; is WikiFollow.Ask.Age -> a.person; else -> null }

    // Low 3. Parakeet writes names with their capital (docs/voice-plan.md: "punctuation and capitalisation"), so a name is
    // still found by its capital; a name first in its sentence counts when a verb follows it.
    @Test fun `3 someone named first in the same turn is the one she means, EN and FR`() {
        for (q in listOf("Alex is coming over, when will she get here?", "Alex is coming over, how old is she?", "Sam said she'd call, where was she born?")) {
            assertNull(q, about(q, listOf(curie), true))
            assertFalse(q, goes(q, listOf(curie), true))
        }
        for (q in listOf("Alex arrive bientôt, quand va-t-elle arriver ?", "Alex arrive bientôt, quel âge a-t-elle ?", "Sam dit qu'elle appelle, où est-elle née ?")) {
            assertNull(q, about(q, listOf(curieFr), true))
            assertFalse(q, goes(q, listOf(curieFr), true))
        }
        // A capital at a sentence's start alone isn't a name.
        for (q in listOf("When was she born?", "Where was she born?", "What is she known for?", "How old was she when she died?"))
            assertEquals(q, "Marie Curie", about(q, listOf(curie), true))
        assertTrue(goes("When was she born?", listOf(curie), true))
        for (q in listOf("Où est-elle née ?", "Quand est-elle morte ?", "Quel âge avait-elle à sa mort ?"))
            assertEquals(q, "Marie Curie", about(q, listOf(curieFr), true))
        assertTrue(goes("Où est-elle née ?", listOf(curieFr), true))
    }

    @Test fun `3 a turn in between that starts with a name ends she, one that starts with a word keeps her`() {
        assertNull(about("When did she die?", listOf(curie), false, listOf("Alex is coming over at six.", "Sounds good.")))
        assertNull(about("Quand est-elle morte ?", listOf(curieFr), false, listOf("Alex arrive à six heures.", "D'accord.")))
        assertEquals("Marie Curie", about("When did she die?", listOf(curie), false, listOf("Set a timer for 5 minutes", "Timer set for 5 minutes.")))
        assertEquals("Marie Curie", about("Quand est-elle morte ?", listOf(curieFr), false, listOf("Mets une minuterie de 5 minutes", "Minuterie réglée pour 5 minutes.")))
    }

    private fun ageNow(lang: String, page: String): String =
        WikiFollow.dated(WikiFollow.Ask.Age("John Smith", WikiFollow.At.NOW, null, lang), listOf(Copy(lang, mapOf("John Smith" to page))), today)!!

    // Low 5: "passed away", « disparu », or a dash before a date Robot can't read: never an age as if alive.
    @Test fun `5 a death in other words or after a dash is never an age as if alive, EN and FR`() {
        assertEquals(WikiDates.Day(1920, 5, 12) to WikiDates.Day(2001, 6, 3), WikiDates.lifespan("John Smith (born 12 May 1920 in London, passed away 3 June 2001) was a painter."))
        assertEquals(WikiDates.Day(1920, 5, 12) to WikiDates.Day(2001, 6, 3), WikiDates.lifespan("Jean Tremblay (né le 12 mai 1920 à Paris et disparu le 3 juin 2001 à Lyon) est un peintre."))
        for ((lang, page) in listOf(
            "en" to "<p><b>John Smith</b> (born 12 May 1920 in London, passed away 3 June 2001) was a painter.</p>",
            "fr" to "<p><b>John Smith</b> (né le 12 mai 1920 à Londres et disparu le 3 juin 2001) est un peintre.</p>")) {
            val l = ageNow(lang, page)
            assertFalse(l, l.contains("106"))
            assertTrue(l, l.contains("2001"))
        }
        // Words with no date it can read, or a dash before one: Robot can't tell.
        for ((lang, page) in listOf(
            "en" to "<p><b>John Smith</b> (born 12 May 1920 in London; passed away in the spring of his last year) was a painter.</p>",
            "en" to "<p><b>John Smith</b> (12 May 1920 – c. spring of his eightieth year) was a painter.</p>",
            "fr" to "<p><b>John Smith</b> (né le 12 mai 1920 à Londres, disparu en mer au printemps de sa dernière année) est un peintre.</p>",
            "fr" to "<p><b>John Smith</b> (12 mai 1920 – vers le printemps de sa dernière année) est un peintre.</p>")) {
            val l = ageNow(lang, page)
            assertTrue(l, !l.contains(Regex("\\d")))
        }
        // Still alive: the age.
        assertTrue(ageNow("en", "<p><b>John Smith</b> (born 12 May 1920 in London) is a painter.</p>").contains("106"))
    }
}
