// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.ReplyLang
import app.heyrobot.core.i18n.ReplyLangChoice
import app.heyrobot.core.wiki.WikiCopy
import app.heyrobot.core.wiki.WikiFollow
import app.heyrobot.core.wiki.WikiRoute
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-phone-143-rc3-b: the Pixel 8's rc3 findings (phone-143-rc3-c.md; FU-7 from fix-phone-143-rc3.md), from your side. */
class Rc3bPhoneFixTest {
    // FU-7. The articles as a "mini" pack holds them (lead and infobox, parentheses kept): excerpts of Wikipedia's own
    // HTML for the lead, 15 Nov 2026, trimmed.
    private val lucyEn = "<p>Canadian novelist (1874–1942)</p><table class=\"infobox\"><tr><th class=\"infobox-label\">Born</th><td class=\"infobox-data\">" +
        "<span style=\"display:none\">(<span class=\"bday\">1874-11-30</span>)</span>November 30, 1874<br/>New London, Prince Edward Island, Canada</td></tr>" +
        "<tr><th>Died</th><td>April 24, 1942<span style=\"display:none\">(1942-04-24)</span> (aged<span>&nbsp;</span>67)<br/>Toronto, Ontario, Canada</td></tr>" +
        "<tr><th>Spouse</th><td>Ewen MacDonald (m. 1911)</td></tr></table><p><b>Lucy Maud Montgomery</b> (November 30, 1874 – April 24, 1942), published as " +
        "<b>L. M. Montgomery</b>, was a Canadian author best known for a collection of novels, essays, short stories, and poetry beginning in 1908 with <i>Anne of Green Gables</i>.</p>"
    private val lucyFr = "<p><b>Lucy Maud Montgomery</b>, née le <time class=\"nowrap bday\" datetime=\"1874-11-30\">30 novembre 1874</time> à Clifton et morte le " +
        "<time datetime=\"1942-04-24\">24 avril 1942</time> à Toronto, est une écrivaine canadienne principalement connue pour sa série de romans débutée en 1908 " +
        "par <i>Anne… la maison aux pignons verts</i>.</p>"
    private fun anneEn(out: String) = "<table class=\"infobox\"><tr><th>Author</th><td>Lucy Maud Montgomery</td></tr><tr><th>Publication date</th><td>$out</td></tr></table>" +
        "<p><i><b>Anne of Green Gables</b></i> is a 1908 novel by Canadian author Lucy Maud Montgomery.</p>"
    private fun anneFr(out: String) = "<p><i><b>Anne… la maison aux pignons verts</b></i> (<i>Anne of Green Gables</i>) est un roman de Lucy Maud Montgomery publié en $out.</p>"

    private class Copy(override val lang: String, val pages: Map<String, String>) : WikiCopy {
        override val date: String? = null
        override fun titles(query: String, max: Int) = pages.keys.filter { it.equals(query, true) }.map { WikiCopy.Hit(it, it) }
        override fun search(query: String, max: Int) = titles(query, max)
        override fun article(path: String) = pages[path]?.let { WikiCopy.Page(path, path, it) }
    }

    private fun age(lang: String, who: String, work: String, reply: String, follow: String, pages: Map<String, String>): String {
        val said = WikiFollow.said("r1", who, work, reply, null)
        val a = WikiFollow.ask(follow, listOf(said), lastIsWiki = true, lastActed = false) ?: error("no follow-up: $follow")
        return WikiFollow.dated(a, listOf(Copy(lang, pages)), LocalDate.of(2026, 11, 15))!!
    }

    @Test fun `FU-7 she was 33 when Anne came out`() {
        val en = "Who wrote Anne of Green Gables?"
        assertTrue(WikiRoute.goes(en))
        val reply = "Anne of Green Gables was written by Lucy Maud Montgomery, a Canadian author. It came out in 1908."
        val day = age("en", en, "Anne of Green Gables", reply, "How old was she when it came out?", mapOf("Lucy Maud Montgomery" to lucyEn, "Anne of Green Gables" to anneEn("June 1908")))
        assertTrue(day, day.contains("33") && !day.contains("34"))
        val year = age("en", en, "Anne of Green Gables", reply, "How old was she when it came out?", mapOf("Lucy Maud Montgomery" to lucyEn, "Anne of Green Gables" to anneEn("1908")))
        assertTrue(year, year.contains("33 or 34"))
    }

    // FU-7 FR (fix-phone-143-rc3-c): on the phone (rc3, fu7d/fu7e) the question was typed in its guillemets, « Qui a écrit … ? »,
    // as French quotes it; at 85bf47c5c WikiRoute.goes was false for it and WikiFollow.ask null for « Quel âge avait-elle … ? ».
    @Test fun `FU-7 in French the title goes to the copy and she was 33 at its parution`() {
        for (fr in listOf("Qui a écrit Anne… la maison aux pignons verts ?", "Qui a écrit Anne... la maison aux pignons verts ?", "Qui a écrit Anne… la maison aux pignons verts\u00A0?",
                "« Qui a écrit Anne… la maison aux pignons verts ? »", "«\u00A0Qui a écrit Anne... la maison aux pignons verts\u202F?\u00A0»", "“Qui a écrit Anne… la maison aux pignons verts ?”")) {
            assertTrue(fr, WikiRoute.goes(fr))
            assertEquals(fr, "Anne… la maison aux pignons verts", WikiRoute.subject(fr)?.replace("...", "…"))
        }
        val fr = "Qui a écrit Anne… la maison aux pignons verts ?"
        val work = "Anne… la maison aux pignons verts"
        val reply = "Anne… la maison aux pignons verts a été écrit par Lucy Maud Montgomery, une écrivaine canadienne. Le roman est paru en 1908."
        val follow = "Quel âge avait-elle à sa parution ?"
        for ((q, f) in listOf(fr to follow, fr to "Quel âge avait-elle à sa parution\u00A0?", "« $fr »" to "« $follow »")) {
            val day = age("fr", q, work, reply, f, mapOf("Lucy Maud Montgomery" to lucyFr, work to anneFr("juin 1908")))
            assertTrue(day, day.contains("33") && !day.contains("34"))
        }
        val year = age("fr", fr, work, reply, follow, mapOf("Lucy Maud Montgomery" to lucyFr, work to anneFr("1908")))
        assertTrue(year, year.contains("33 ou 34"))
    }

    // EVD-2 FR: « Éteins-la » in a new conversation, right after English turns, was answered in English.
    @Test fun `EVD-2 a short French switch is answered in French after English`() {
        for (q in listOf("« Éteins-la »", "Éteins-la", "Éteins-le", "Allume-la", "Ferme-la")) {
            val router = ReplyLang.commandLang(q)
            assertEquals(q, Lang.FR, router)
            assertEquals(q, Lang.FR, ReplyLang.decide(null as LangGuess?, router, ReplyLang.Last(Lang.EN, 1_000L), 2_000L, Lang.EN, ReplyLangChoice.SPOKEN))
        }
        val said = LightFollowUp.what("« Éteins-la »", emptyList())!!.render(Langs.of(Lang.FR))
        assertTrue(said, said.startsWith("Qu’est-ce que tu veux que j’éteigne"))
        assertEquals(Lang.EN, ReplyLang.commandLang("Turn it off"))
    }

    // FU-4 and FU-5: "Take a note: …" saved at once (your words asked for it), « Prends une note : … » showed the card.
    @Test fun `FU-4 and FU-5 a note asked for is asked for in both languages`() {
        for (q in listOf("Take a note: Robot test the spare key is under the mat", "« Prends une note : Robot test la clé est sous le tapis »",
            "Prends une note : Robot test la clé est sous le tapis", "Prends en note : la clé est sous le tapis", "Fais une note : la clé est sous le tapis"))
            assertTrue(q, ToolName.ADD_NOTE in ToolRouter.asked(q))
    }
}
