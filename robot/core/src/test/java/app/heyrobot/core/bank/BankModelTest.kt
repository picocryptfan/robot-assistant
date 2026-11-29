// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.bank

import app.heyrobot.core.Attachment
import app.heyrobot.core.Prompt
import app.heyrobot.core.RawToolCall
import app.heyrobot.core.ToolGroup
import app.heyrobot.core.ToolSpecs
import app.heyrobot.core.i18n.InfoStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.SkillStrings
import app.heyrobot.core.i18n.TurnStrings
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Properties

/**
 * The phrase bank on the real model (docs/plans/test-depth.md §3, §8 B3), the JVM half of tools/bank/bank_run.sh:
 * [prompts] writes each row no router takes as the prompt Robot would send, in the phone's form (b4: GemmaEngine's
 * TOOLS_CONSTRAINED, its first level: Prompt.system alone, each core tool's ToolSpecs.json as a declaration, the user
 * turn as Prompt.userText builds it with the clock and figureNote after the question as PanelController puts them, the
 * conversation so far with Robot's replies from the catalogs in the row's language) to build/bank-model/prompts.jsonl;
 * desk_bank.py asks llama-server on the Beelink; [score] reads its replies (named in build/bank-model/run.properties,
 * which only bank_run.sh writes: without it, as in suites.sh, there is nothing to score), reads each one's tool calls
 * ([calls]: words are words, as on the phone outside text-call mode) through BankTest's own resolvers, and compares the outcome, not the words, with the row's expect and
 * then with the last release's verdicts (BankGate). A reply with no call passes an ask:, say:, refuse: or not: row
 * whatever its words. The other tests check the comparison itself.
 */
class BankModelTest {
    private val bank = BankTest()
    private val dir = File("build/bank-model")

    /** Every row in order, with BankTest's state, the routers' outcome (null: the model's) and the turns so far. */
    private fun walk(each: (BankTest.Row, BankTest.State, BankTest.Out?, List<Pair<String, String>>) -> BankTest.Out?) {
        var s = BankTest.State(bank.clock)
        val turns = mutableListOf<Pair<String, String>>()
        for (r in bank.rows()) {
            if (r.given.trim() != "+") { s = BankTest.State(bank.clock); bank.apply(s, r.base); bank.apply(s, r.given); turns.clear() }
            bank.area = r.area
            val routed = bank.routed(r, s)?.takeIf { it.kind != "model" }
            val got = each(r, s, routed, turns.toList())
            val right = bank.expects(r.expect).firstOrNull { it.kind == "do" }
            bank.after(s, right ?: got ?: BankTest.Out("model", "-"))
            turns += r.said to answer(right ?: bank.expects(r.expect).first(), r.lang)
        }
    }

    /**
     * What Robot said back in a conversation's earlier turn, for the next turn's history: its own lines from the catalogs, in
     * the row's language (the timer's ask is Turn's own line; the others stand for the card a call without them gets).
     */
    internal fun answer(o: BankTest.Out, lang: Lang): String = when (o.kind) {
        "ask" -> when (o.name) {
            "how-long" -> TurnStrings.timerHowLong(); "past-date" -> InfoStrings.timePassed()
            "when" -> SkillStrings.askTime(); "text" -> SkillStrings.askText()
            else -> TurnStrings.outcomeNotDone()
        }
        else -> TurnStrings.outcomeDone()
    }.render(Langs.of(lang))

    /** The core tools as the phone declares them (GemmaEngine.providers: ToolSpecs.json), in llama-server's tools form. */
    private val tools = JSONArray(Prompt.CORE_TOOLS.map { JSONObject().put("type", "function").put("function", JSONObject(ToolSpecs.json(it))) })

    internal fun prompt(r: BankTest.Row, s: BankTest.State, turns: List<Pair<String, String>>): String {
        val system = Prompt.system(s.now, locked = false)
        // PanelController: the clock when the question needs it, then figureNote on a follow-up, both after the question.
        val clock = (if (Prompt.needsClock(r.said, setOf(ToolGroup.CORE))) Prompt.clock(s.now) else "") + Prompt.figureNote(r.said, turns.isNotEmpty())
        val msgs = listOf("system" to system) + turns.flatMap { listOf("user" to it.first, "assistant" to it.second) } +
            ("user" to Prompt.userText(r.said, null, Attachment.NONE, clock))
        return JSONObject().put("id", r.id).put("messages", JSONArray(msgs.map { JSONObject().put("role", it.first).put("content", it.second) }))
            .put("tools", tools).toString()
    }

    @Test
    fun prompts() {
        val lines = mutableListOf<String>()
        walk { r, s, routed, turns -> if (routed == null) lines += prompt(r, s, turns); routed }
        assertTrue("the model has rows to answer", lines.size >= 50)
        dir.mkdirs()
        File(dir, "prompts.jsonl").writeText(lines.joinToString("\n", postfix = "\n"))
    }

    /** The model's first tool call as desk_bank.py wrote it ([TOOL_CALLS] and llama-server's calls); anything else is words. */
    internal fun calls(reply: String): RawToolCall? {
        if (!reply.startsWith(TOOL_CALLS)) return null
        val o = JSONArray(reply.removePrefix(TOOL_CALLS)).optJSONObject(0) ?: return null
        return RawToolCall(o.getString("name"), o.optJSONObject("arguments")?.let { m -> m.keys().asSequence().associateWith { k -> m.get(k).takeIf { it != JSONObject.NULL } } } ?: emptyMap())
    }

    /** The model's reply as Robot reads it: its first call through BankTest's resolvers, else a reply in words. */
    internal fun read(reply: String, r: BankTest.Row, s: BankTest.State): BankTest.Out {
        val call = calls(reply) ?: return BankTest.Out("words", "-")
        return runCatching { bank.called(call, r, s) }.getOrElse { BankTest.Out("error", call.name) }
    }

    private fun passes(r: BankTest.Row, got: BankTest.Out) = bank.expects(r.expect).all { w ->
        if (got.kind == "words") w.kind in setOf("ask", "say", "refuse", "not") else bank.matches(w, got)
    }

    @Test
    fun score() {
        val props = File(dir, "run.properties").takeIf { it.isFile } ?: return
        val p = Properties().apply { props.reader().use { load(it) } }
        val replies = BankGate.replies(File(p.getProperty("replies")))
        val now = mutableListOf<BankGate.Verdict>()
        walk { r, s, routed, _ ->
            val got = routed ?: replies[r.id]?.takeIf { it.ok }?.let { read(it.text, r, s) }
            val v = when { got == null -> BankGate.NO_ANSWER; passes(r, got) -> BankGate.PASS; else -> BankGate.FAIL }
            now += BankGate.Verdict(r.id, v, if (routed != null) "router" else "model", got?.toString() ?: "-", r.expect)
            got
        }
        val out = File("build/test-results/bank-model").apply { mkdirs() }
        val head = p.getProperty("commit", "?")
        BankGate.write(File(out, "verdicts.tsv"), now, head)
        val base = p.getProperty("baseline")
        val text = if (p.getProperty("make-baseline") == "true") {
            BankGate.write(File(base), now, head)
            "bank-model: baseline written to $base for $head: " + BankGate.counts(now) + "\n"
        } else BankGate.report(BankGate.compare(BankGate.read(File(base)), now), base)
        File(out, "summary.txt").writeText(text)
        print(text)
        if (p.getProperty("make-baseline") != "true") assertTrue(text, BankGate.compare(BankGate.read(File(base)), now).ok)
    }

    private fun row(said: String, lang: Lang = Lang.EN, expect: String = "do:set_timer") = BankTest.Row("t", "t-1", lang, "", "", said, "", expect)

    @Test
    fun aToolCallIsReadAsACall() {
        val s = BankTest.State(bank.clock)
        val reply = TOOL_CALLS + "[{\"name\":\"set_timer\",\"arguments\":{\"minutes\":5}}]"
        assertEquals(RawToolCall("set_timer", mapOf("minutes" to 5)), calls(reply))
        val got = read(reply, row("set a timer for 5 minutes"), s)
        assertEquals("do", got.kind)
        assertEquals("300", got.keys["seconds"])
    }

    @Test
    fun aReplyInWordsHasNoCall() {
        // Outside text-call mode the phone never reads calls out of the words (Turn: ToolCalls.wholeReplyCalls only when textCalls).
        for (w in listOf("Sure, five minutes.", "call:set_timer{minutes:5}", "")) {
            assertEquals(w, null, calls(w))
            assertEquals(w, "words", read(w, row("set a timer"), BankTest.State(bank.clock)).kind)
        }
    }

    @Test
    fun earlierTurnsAreInTheRowsLanguage() {
        assertEquals(TurnStrings.timerHowLong().render(Langs.of(Lang.FR)), answer(BankTest.Out("ask", "how-long"), Lang.FR))
        assertEquals("Fait.", answer(BankTest.Out("do", "set_timer"), Lang.FR))
        assertEquals("Done.", answer(BankTest.Out("do", "set_timer"), Lang.EN))
        val s = BankTest.State(bank.clock)
        val o = JSONObject(prompt(row("How many people live there?"), s, listOf("What's the capital of Portugal?" to "Lisbon.")))
        val msgs = o.getJSONArray("messages")
        assertEquals(4, msgs.length())
        assertTrue("figureNote after a follow-up's question", msgs.getJSONObject(3).getString("content").endsWith(Prompt.FIGURE_NOTE))
        assertFalse("no text-call hint", msgs.getJSONObject(0).getString("content").contains(Prompt.textCallHint(Prompt.CORE_TOOLS).trim().take(40)))
        val t = o.getJSONArray("tools")
        assertEquals(Prompt.CORE_TOOLS.size, t.length())
        assertEquals(Prompt.CORE_TOOLS.first().id, t.getJSONObject(0).getJSONObject("function").getString("name"))
    }

    private fun v(id: String, verdict: String) = BankGate.Verdict(id, verdict, "model", "-", "do:x")

    @Test
    fun aRowThatPassedAndFailsNowFailsTheGate() {
        val r = BankGate.compare(mapOf("a" to "pass", "b" to "fail", "c" to "pass"), listOf(v("a", "fail"), v("b", "pass"), v("c", "pass"), v("d", "fail")))
        assertEquals(listOf("a"), r.newlyFailing.map { it.id })
        assertEquals(listOf("d"), r.newRows.map { it.id })
        assertFalse(r.ok)
        val text = BankGate.report(r, "base.tsv")
        assertTrue(text, text.lines().count { it.startsWith("newly failing: ") } == 1 && text.contains("newly failing: a | fail"))
        assertTrue(text, text.contains("gate FAIL"))
    }

    @Test
    fun aNewRowAndAFixedRowDontBlock() {
        val r = BankGate.compare(mapOf("a" to "pass", "b" to "fail"), listOf(v("a", "pass"), v("b", "pass"), v("n", "fail")))
        assertTrue(r.ok)
        assertTrue(BankGate.report(r, "base.tsv").contains("new rows 1 (not blocking"))
    }

    @Test
    fun noBaselineFailsTheGate() {
        val missing = File("build/bank-model-test/none.tsv").apply { delete() }
        val r = BankGate.compare(BankGate.read(missing), listOf(v("a", "pass")))
        assertFalse(r.ok)
        assertTrue(BankGate.report(r, missing.path).contains("no baseline at ${missing.path}"))
    }

    @Test
    fun aModelThatDoesntAnswerFailsTheGate() {
        val f = File("build/bank-model-test/replies.tsv").apply { parentFile.mkdirs() }
        f.writeText("# server down\na\terror\t-1\t\nb\tok\t812\tcall:set_timer{minutes:5}\\nthen \\\\ done\n")
        val rs = BankGate.replies(f)
        assertFalse(rs.getValue("a").ok)
        assertEquals("call:set_timer{minutes:5}\nthen \\ done", rs.getValue("b").text)
        val now = listOf("a", "b", "c").map { id -> v(id, if (rs[id]?.ok == true) "pass" else BankGate.NO_ANSWER) }
        val r = BankGate.compare(mapOf("a" to "fail", "b" to "pass", "c" to "fail"), now)
        assertTrue("no row newly fails", r.newlyFailing.isEmpty())
        assertEquals(2, r.unanswered)
        assertFalse(r.ok)
        assertTrue(BankGate.report(r, "base.tsv").contains("didn't answer 2 rows"))
    }

    @Test
    fun theBaselineReadsBackAsWritten() {
        val f = File("build/bank-model-test/base.tsv")
        BankGate.write(f, listOf(v("a", "pass"), v("b", BankGate.NO_ANSWER)), "v1.4.2")
        assertEquals(mapOf("a" to "pass", "b" to "no-answer"), BankGate.read(f))
    }

    companion object {
        /** How desk_bank.py writes a reply that called tools: this, then the calls as JSON (name, arguments). */
        const val TOOL_CALLS = "tool_calls:"
    }
}
