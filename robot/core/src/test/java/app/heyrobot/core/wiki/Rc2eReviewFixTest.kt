// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.wiki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// fix-review-143-rc2-e (1): review-143-rc2-e's first must-fix, from your side: after "Who was Marie Curie?", a place, a prize or a
// word before "she" isn't someone else, and "she" still means her; a name before "she" in the same turn is still the one she means.
class Rc2eReviewFixTest {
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

    @Test fun `1 a place or a thing named after her keeps her, EN and FR`() {
        for (q in listOf("Was she born in Poland?", "Did she win the Nobel Prize?", "Hey, is she still alive?", "And was she married?", "Did she marry Pierre Curie?"))
            assertEquals(q, "Marie Curie", about(q, listOf(curie), true))
        // A yes or no question isn't the copy's kind (WikiTurn.follows); one with a question word goes to it, about her.
        assertTrue(goes("When did she win the Nobel Prize?", listOf(curie), true))
        for (q in listOf("Est-elle née en Pologne ?", "Il a gagné le prix Nobel ?", "Et elle est née où ?"))
            assertEquals(q, "Marie Curie", about(q, listOf(curieFr), true))
        assertTrue(goes("Quand a-t-elle gagné le prix Nobel ?", listOf(curieFr), true))
        // A turn in between about a timer still keeps her.
        assertEquals("Marie Curie", about("Was she born in Poland?", listOf(curie), false, listOf("Set a timer for 5 minutes", "Timer set for 5 minutes.")))
    }

    @Test fun `1 a name before she is still the one she means, EN and FR`() {
        for (q in listOf("Alex is coming over. When is she coming?", "Alex is coming over, when will she get here?", "Hey, Alex is here. Is she hungry?"))
            assertNull(q, about(q, listOf(curie), true))
        for (q in listOf("Alex arrive bientôt. Quand arrive-t-elle ?", "Alex arrive bientôt, quand va-t-elle arriver ?"))
            assertNull(q, about(q, listOf(curieFr), true))
    }
}
