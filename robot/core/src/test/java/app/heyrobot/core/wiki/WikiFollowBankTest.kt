// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.wiki

import app.heyrobot.core.ActionRecord
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.FollowUps
import app.heyrobot.core.ToolName
import app.heyrobot.core.TurnRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * fix-wiki-followups-143: every wk- row of docs/plans/test-depth/followups.tsv (copied to test-depth/followups.tsv, main's
 * copy as of 15 Nov 2026), checked by what Robot does with the question: the article it looks up (WikiFollow.ask, then
 * WikiTurn.follows), the age or span it counts from an article's dates (WikiFollow.dated, here from an article made of the
 * row's dates), "which article?" after a timer or a note, and the timer's and the note's follow-ups left to their routers.
 * What the article says (answer=, the model's can't-tell) is the phone's to prove (WK-1 to WK-6). The rows that don't pass
 * yet are [FAILING], each with its reason: the test fails when one of them passes or another one fails.
 */
class WikiFollowBankTest {
    private val FAILING = mapOf(
        "wk-10" to "\"next\" is FRESH (L2): the copy can't vouch for what comes next, so the model answers alone, not the copy's can't-tell",
        "wk-29" to "how long a group lasted needs its formed and split dates; not counted yet (a lookup of The Beatles instead)",
        "wk-07" to "fr Wikipedia's article gives 1908 alone (« publié en 1908 »): Robot says « 33 ou 34 », the row wants the month's 33",
        "wk-17" to "fr Wikipedia's article gives 1862 alone (« paru en 1862 »): Robot says « 59 ou 60 », the row wants April 1862's 60",
        "wk-cv4.2" to "\"the other one\": no list of the articles a name could mean is kept yet",
        "wk-cv4.3" to "\"the first one\": as cv4.2",
        "wk-cv5.2" to "« l'autre »: as cv4.2",
        // fix-review-143-rc2 (1): the brief has a timer in between end "she" (review-143-rc2's must-fix); these rows want the
        // person kept across a timer's turns. Kept here for the main session to decide which is right.
        "wk-cv6.3" to "\"No, I meant Anne\": a correction to a character of the book is not read yet",
    )

    private data class Row(val id: String, val lang: String, val given: String, val q: String, val expect: String)
    private class State(var said: List<WikiFollow.Said> = emptyList(), var wiki: Boolean = false, var acted: Boolean = false,
        var today: LocalDate = LocalDate.of(2026, 11, 14), var history: List<ChatTurn> = emptyList(),
        var since: MutableList<String>? = null)

    private fun rows(): List<Row> = javaClass.getResourceAsStream("/test-depth/followups.tsv")!!.bufferedReader().readLines()
        .filter { it.startsWith("wk-") }.map { l -> l.split(" | ").let { Row(it[0].trim(), it[1].trim(), it[2].trim(), it[3].trim(), it[5].trim()) } }

    private fun attr(s: String, k: String): String? = Regex("(?<![\\w])$k=(?:\"([^\"]*)\"|(\\S+))").find(s)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

    // fix-wiki-review-143 (review Low 2-3): each row's article as Wikipedia gives it (its lead, and an infobox before it where
    // the copy keeps one; written from en and fr Wikipedia, Nov 2026: check against the copy on the phone), never the
    // parser's own shape, so a row fails when the parser misreads a real page.
    private val ARTICLES = mapOf(
        "en" to mapOf(
            "Lucy Maud Montgomery" to "<table class=\"infobox\"><tr><th>Born</th><td>Lucy Maud Montgomery<br>November 30, 1874<br>Clifton, Prince Edward Island</td></tr><tr><th>Died</th><td>April 24, 1942 (aged 67)<br>Toronto, Ontario</td></tr><tr><th>Spouse</th><td>Ewen Macdonald (m. 1911)</td></tr></table><p><b>Lucy Maud Montgomery</b> <a href=\"OBE\">OBE</a> (November&nbsp;30, 1874&nbsp;&ndash; April&nbsp;24, 1942), published as <b>L. M. Montgomery</b>, was a Canadian author best known for a collection of novels, essays, short stories, and poetry beginning in 1908 with <i>Anne of Green Gables</i>.</p>",
            "Anne of Green Gables" to "<table class=\"infobox\"><tr><th>Author</th><td>Lucy Maud Montgomery</td></tr><tr><th>Publication date</th><td>June 1908</td></tr></table><p><i><b>Anne of Green Gables</b></i> is a 1908 novel by Canadian author Lucy Maud Montgomery (published as L. M. Montgomery).</p>",
            "Leonardo da Vinci" to "<p><b>Leonardo di ser Piero da Vinci</b> (15 April 1452&nbsp;&ndash; 2 May 1519) was an Italian polymath of the High Renaissance who was active as a painter, draughtsman, engineer, scientist, theorist, sculptor, and architect.</p>",
            "Prince Edward Island" to "<table class=\"infobox\"><tr><th>Confederation</th><td>July 1, 1873 (7th)</td></tr></table><p><b>Prince Edward Island</b> (<b>PEI</b>) is an island province of Canada.</p>",
            "Halifax Explosion" to "<p>The <b>Halifax Explosion</b> was a maritime disaster in Halifax, Nova Scotia, Canada, which happened on the morning of 6 December 1917.</p>",
        ),
        "fr" to mapOf(
            "Lucy Maud Montgomery" to "<p><b>Lucy Maud Montgomery</b>, née le <a>30 novembre 1874</a> à Clifton (aujourd'hui New London) et morte le <a>24 avril 1942</a> à Toronto, est une romancière canadienne.</p>",
            "Anne… la maison aux pignons verts" to "<p><i><b>Anne… la maison aux pignons verts</b></i> (<i>Anne of Green Gables</i>) est un roman de Lucy Maud Montgomery publié en 1908.</p>",
            "Victor Hugo" to "<p><b>Victor Hugo</b> est un poète, dramaturge, écrivain, romancier et dessinateur romantique français, né le <a>26 février 1802</a> à Besançon et mort le <a>22 mai 1885</a> à Paris.</p>",
            "Les Misérables" to "<p><i><b>Les Misérables</b></i> est un roman de Victor Hugo paru en 1862.</p>",
            "Île-du-Prince-Édouard" to "<table class=\"infobox\"><tr><th>Entrée dans la Confédération</th><td>1er juillet 1873</td></tr></table><p>L'<b>Île-du-Prince-Édouard</b> est une province du Canada.</p>",
            "Explosion d'Halifax" to "<p>L'<b>explosion d'Halifax</b> a lieu le <a>6 décembre 1917</a> à Halifax, en Nouvelle-Écosse.</p>",
        ),
    )

    private val PEOPLE = setOf("Lucy Maud Montgomery", "Leonardo da Vinci", "Victor Hugo")

    /** The question that gave a row's last answer: "who" when it named a person, else one about the subject. */
    private fun asked(subject: String, answer: String, fr: Boolean) = when {
        answer in PEOPLE -> if (fr) "Qui a écrit $subject ?" else "Who made $subject?"
        else -> if (fr) "C'est quoi $subject ?" else "What about $subject?"
    }

    private fun day(iso: String) = iso.split('-').map(String::toInt).let { WikiDates.Day(it[0], it.getOrNull(1), it.getOrNull(2)) }

    private class Copy(override val lang: String, val pages: Map<String, String>) : WikiCopy {
        override val date: String? = null
        override fun titles(query: String, max: Int) = pages.keys.filter { it.equals(query, true) }.map { WikiCopy.Hit(it, it) }
        override fun search(query: String, max: Int) = titles(query, max)
        override fun article(path: String) = pages[path]?.let { WikiCopy.Page(path, path, it) }
    }

    private fun timerTurns() = listOf(ChatTurn("t1", TurnRole.USER, "Set a timer", 0L),
        ChatTurn("t2", TurnRole.ASSISTANT, "Timer set.", 1L, actions = listOf(ActionRecord(ToolName.SET_TIMER, "Set a timer", ActionStatus.DONE))))
    private fun noteTurns() = listOf(ChatTurn("n1", TurnRole.USER, "Take a note", 0L),
        ChatTurn("n2", TurnRole.ASSISTANT, "Saved your note.", 1L, actions = listOf(ActionRecord(ToolName.ADD_NOTE, "Add a note", ActionStatus.DONE))))

    /** Null when [r] passes from [st]; else why not. The state moves on as the row's turn did. */
    private fun check(r: Row, st: State, n: Int): String? {
        val fr = r.lang == "fr"
        val ask = WikiFollow.ask(r.q, st.said, st.wiki, st.acted, st.since)
        val kind = r.expect.substringBefore(' ')
        val subject = attr(r.expect, "subject")
        fun goes() = if (ask == null) WikiRoute.goes(r.q) else WikiTurn.follows(ask, r.q, false, false, false)
        val why: String? = when (kind) {
            "say:wiki-fact", "say:wiki-cant-tell" -> when {
                !goes() -> "not the copy's: $ask"
                ask == null -> WikiRoute.subject(r.q)?.takeIf { subject!!.contains(it, true) }.let { if (it == null) "subject ${WikiRoute.subject(r.q)}" else null }
                ask is WikiFollow.Ask.Look && ask.subject == subject -> null
                ask is WikiFollow.Ask.Age && ask.at == WikiFollow.At.ALIVE && ask.person == subject -> null
                else -> "asks $ask"
            }
            "say:wiki-age" -> {
                val also = attr(r.expect, "also")
                if (ask !is WikiFollow.Ask.Age || ask.person != subject || also != null && ask.work != also || !goes()) "asks $ask"
                else {
                    val line = WikiFollow.dated(ask, listOf(Copy(r.lang, ARTICLES.getValue(r.lang))), st.today)
                    // The age as said: one number, not "33 or 34", nor a date's day ("24 April").
                    if (line != null && Regex("(?<!\\d)(?<!(?:or|ou) )${attr(r.expect, "age")}(?!\\d)(?! (?:or|ou) )(?! \\p{L}+ \\d{3,4})").containsMatchIn(line)) null.also { st.said += WikiFollow.said("r$n", r.q, subject, line, st.said.lastOrNull(), ask) } else "says $line"
                }
            }
            "say:wiki-span" -> {
                if (ask !is WikiFollow.Ask.Span || ask.subject != subject || !goes()) "asks $ask"
                else WikiFollow.dated(ask, listOf(Copy(r.lang, ARTICLES.getValue(r.lang))), st.today).let { line ->
                    if (line != null && line.contains("${attr(r.expect, "years")} ")) null.also { st.said += WikiFollow.said("r$n", r.q, subject!!, line, st.said.lastOrNull(), ask) } else "says $line" }
            }
            "ask:which-article" -> if (ask is WikiFollow.Ask.Which && !WikiRoute.goes(r.q)) null else "asks $ask"
            // A timer's and a note's own turns: their routers run before the copy (PanelController.send); the copy never takes a command.
            "do:set_timer", "do:add_note" -> if (!WikiRoute.goes(r.q) && ask == null) null else "copy takes it: $ask"
            "say:time-left", "do:cancel_timer" -> if (FollowUps.said(r.q, timerTurns(), FollowUps.To.ROUTINES) != null) null else "timer follow-up missed"
            "do:read_note" -> if (FollowUps.said(r.q, noteTurns(), FollowUps.To.READ) != null) null else "note follow-up missed"
            else -> "unknown outcome $kind"
        }
        // The turn's outcome, as the next turn sees it.
        when {
            kind.startsWith("say:wiki") -> {
                if (kind == "say:wiki-fact" || kind == "say:wiki-cant-tell") {
                    val look = ask as? WikiFollow.Ask.Look
                    st.said += WikiFollow.said("r$n", look?.question ?: r.q, subject!!, attr(r.expect, "answer") ?: "", st.said.lastOrNull(), ask)
                } else if (why != null) st.said += WikiFollow.Said("r$n", subject!!, subject, null, null, null, r.lang)
                st.wiki = true; st.acted = false; st.since = mutableListOf()
            }
            // fix-review-143-rc2-b (2): the turn's words and Robot's reply, as the app's history keeps them.
            else -> { st.wiki = false; st.acted = true; st.since?.addAll(listOf(r.q, if (kind.contains("note")) "Saved your note." else "Timer set.")) }
        }
        return why
    }

    private fun given(r: Row): State {
        val st = State()
        if (r.given == "-") return st
        attr(r.given, "clock")?.let { st.today = LocalDate.parse(it.substring(0, 10)) }
        val last = r.given.substringAfter("last=", "")
        if (last.startsWith("say:wiki-fact")) {
            val s = attr(last, "subject")!!; val a = attr(last, "answer")!!
            st.said = listOf(WikiFollow.said("r0", asked(s, a, r.lang == "fr"), s, a, null, null)); st.wiki = true; st.since = mutableListOf()
        } else if (last.startsWith("do:")) st.acted = true
        return st
    }

    @Test fun `every wk row of followups tsv`() {
        val rows = rows()
        assertEquals(60, rows.size)
        val failed = linkedMapOf<String, String>()
        var conv: State? = null
        for ((n, r) in rows.withIndex()) {
            val st = if (r.given == "+") conv!! else given(r)
            conv = st
            check(r, st, n)?.let { failed[r.id] = it }
        }
        val unexpected = failed.filterKeys { it !in FAILING }
        val fixed = FAILING.keys.filter { it !in failed }
        assertTrue("fail: $unexpected\nnow pass (take them off FAILING): $fixed", unexpected.isEmpty() && fixed.isEmpty())
    }

    @Test fun `ages and spans are counted to the day`() {
        assertEquals(67..67, WikiDates.years(WikiDates.Day(1874, 11, 30), WikiDates.Day(1942, 4, 24)))
        assertEquals(33..33, WikiDates.years(WikiDates.Day(1874, 11, 30), WikiDates.Day(1908, 6)))
        assertEquals(108..108, WikiDates.years(WikiDates.Day(1917, 12, 6), WikiDates.Day(2026, 11, 14)))
        assertEquals(109..109, WikiDates.years(WikiDates.Day(1917, 12, 6), WikiDates.Day(2026, 12, 6)))
        assertEquals(59..60, WikiDates.years(WikiDates.Day(1802, 2, 26), WikiDates.Day(1862)))
        assertEquals("33 or 34", WikiDates.count(33..34, "en"))
        assertEquals(WikiDates.Day(1873, 7, 1), WikiDates.all("le 1er juillet 1873").single())
        assertEquals(WikiDates.Day(1874, 11, 30) to WikiDates.Day(1942, 4, 24),
            WikiDates.lifespan(WikiDates.text("<p><b>Lucy Maud Montgomery</b> (November&nbsp;30, 1874&nbsp;&ndash; April&nbsp;24, 1942) was a Canadian author</p>")))
    }

    @Test fun `no date in the article is said, never a number`() {
        val ask = WikiFollow.Ask.Age("Lucy Maud Montgomery", WikiFollow.At.DEATH, null, "en")
        val line = WikiFollow.dated(ask, listOf(Copy("en", mapOf("Lucy Maud Montgomery" to "<p>A Canadian author.</p>"))), LocalDate.of(2026, 11, 14))!!
        assertTrue(line, line.contains("can't tell") && !line.contains(Regex("\\d")))
    }
}
