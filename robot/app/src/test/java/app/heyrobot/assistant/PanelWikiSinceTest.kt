// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import app.heyrobot.core.ChatTurn
import app.heyrobot.core.TurnRole
import app.heyrobot.core.wiki.WikiFollow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// fix-review-143-rc2-d (2), review-143-rc2-d Low 4: the turns since the copy's last answer, sliced by PanelWiki itself from the
// conversation as you had it, so an off-by-one at either end fails here: the answer's own reply ("She shared…") or this
// question ("she") read as a turn since would end "she"; Robot's last reply left out would keep her after someone else.
class PanelWikiSinceTest {
    private val replies = mapOf("en" to "Marie Curie was a Polish and naturalised-French physicist and chemist. She shared the 1903 Nobel Prize in Physics.",
        "fr" to "Marie Curie était une physicienne et chimiste. Elle est née le 7 novembre 1867 à Varsovie.")
    private val curie = WikiFollow.said("r1", "Who was Marie Curie?", "Marie Curie", replies.getValue("en"), null)
    private val curieFr = WikiFollow.said("r1", "Qui était Marie Curie ?", "Marie Curie", replies.getValue("fr"), null)
    private fun u(id: String, text: String) = ChatTurn(id, TurnRole.USER, text, 0L)
    private fun a(id: String, text: String) = ChatTurn(id, TurnRole.ASSISTANT, text, 0L)

    /** The conversation: the question and its answer, [between] (your words and Robot's), then [q] and this turn's reply. */
    private fun about(q: String, said: WikiFollow.Said, vararg between: String): String? {
        val turns = listOf(u("u1", "q"), a("r1", replies.getValue(said.lang))) + between.mapIndexed { i, t -> if (i % 2 == 0) u("u${i + 2}", t) else a("a${i + 2}", t) } +
            listOf(u("uq", q), a("now", ""))
        return when (val f = wikiFollow(q, listOf(said), turns, "now")) { is WikiFollow.Ask.Look -> f.subject; is WikiFollow.Ask.Age -> f.person; else -> null }
    }

    @Test fun `the turn right after the answer keeps her, EN and FR`() {
        assertEquals("Marie Curie", about("When was she born?", curie))
        assertEquals("Marie Curie", about("Où est-elle née ?", curieFr))
    }

    @Test fun `a turn in between that brings up no one keeps her, EN and FR`() {
        assertEquals("Marie Curie", about("When did she die?", curie, "Set a timer for 5 minutes", "Timer set for 5 minutes."))
        assertEquals("Marie Curie", about("Quand est-elle morte ?", curieFr, "Mets une minuterie de 5 minutes", "Minuterie réglée pour 5 minutes."))
    }

    @Test fun `Robot's last reply bringing up someone else ends her, EN and FR`() {
        assertNull(about("When did she die?", curie, "Read the last one", "From Sam Lee: running late, see you at six."))
        assertNull(about("Quand est-elle morte ?", curieFr, "Lis le dernier", "De Sam Lee : en retard, à six heures."))
    }
}
