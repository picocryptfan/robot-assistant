// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.bank

import java.io.File

/**
 * The bank's model half against the last release (docs/plans/test-depth.md §3, §7): each row's verdict (pass, fail or
 * no-answer) compared with the baseline's. The gate passes when nothing that passed at the baseline fails now and the
 * model answered every row it was asked; a row the baseline doesn't have is reported, never blocking. No baseline: the
 * gate fails (nothing to compare is no evidence). Pure, so BankModelTest checks it without a model.
 */
object BankGate {
    const val PASS = "pass"
    const val FAIL = "fail"
    const val NO_ANSWER = "no-answer"

    /** One row's outcome: [how] router or model, [got] what Robot did, [want] the row's expect. */
    data class Verdict(val id: String, val verdict: String, val how: String, val got: String, val want: String)

    data class Result(val now: List<Verdict>, val baseline: Map<String, String>?, val newlyFailing: List<Verdict>, val newRows: List<Verdict>) {
        val unanswered get() = now.count { it.verdict == NO_ANSWER }
        val ok get() = baseline != null && newlyFailing.isEmpty() && unanswered == 0
    }

    /** A reply from desk_bank.py: [ok] false when the server gave an error or nothing. */
    data class Reply(val ok: Boolean, val ms: Long, val text: String)

    fun compare(baseline: Map<String, String>?, now: List<Verdict>): Result = Result(now, baseline,
        newlyFailing = if (baseline == null) emptyList() else now.filter { baseline[it.id] == PASS && it.verdict != PASS },
        newRows = if (baseline == null) emptyList() else now.filter { it.id !in baseline })

    fun read(f: File): Map<String, String>? = if (!f.isFile) null else f.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        .associate { it.split('\t').let { p -> p[0] to p.getOrElse(1) { "" } } }

    fun write(f: File, now: List<Verdict>, head: String) {
        f.parentFile?.mkdirs()
        f.writeText("# $head\n# id\tverdict\thow\tgot\twant\n" + now.joinToString("") { "${it.id}\t${it.verdict}\t${it.how}\t${it.got}\t${it.want}\n" })
    }

    /** desk_bank.py's replies.tsv: id, ok or error, milliseconds, the reply with \\ \n \t escaped; # lines are its notes. */
    fun replies(f: File): Map<String, Reply> = if (!f.isFile) emptyMap() else f.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        .associate { line -> line.split('\t', limit = 4).let { p -> p[0] to Reply(p.getOrNull(1) == "ok", p.getOrNull(2)?.toLongOrNull() ?: -1, unescape(p.getOrElse(3) { "" })) } }

    fun unescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { append(when (s[i + 1]) { 'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; else -> s[i + 1] }); i += 2 } else { append(c); i++ }
        }
    }

    fun counts(now: List<Verdict>): String = "rows ${now.size}, pass ${now.count { it.verdict == PASS }}, fail ${now.count { it.verdict == FAIL }}, " +
        "no-answer ${now.count { it.verdict == NO_ANSWER }} (model ${now.count { it.how == "model" }}, router ${now.count { it.how == "router" }})"

    /** What a run prints: its counts, then one line per row newly failing, never a log. */
    fun report(r: Result, baselinePath: String): String = buildString {
        appendLine("bank-model: " + counts(r.now))
        if (r.baseline == null) { appendLine("bank-model: no baseline at $baselinePath: nothing compared, the gate fails"); return@buildString }
        appendLine("bank-model: baseline ${r.baseline.size} rows (${r.baseline.values.count { it == PASS }} pass), newly failing ${r.newlyFailing.size}, " +
            "new rows ${r.newRows.size} (not blocking: ${r.newRows.count { it.verdict == PASS }} pass)")
        if (r.unanswered > 0) appendLine("bank-model: the model didn't answer ${r.unanswered} rows: the gate fails")
        r.newlyFailing.forEach { appendLine("newly failing: ${it.id} | ${it.verdict} | got ${it.got}; want ${it.want}") }
        appendLine("bank-model: gate " + if (r.ok) "PASS" else "FAIL")
    }
}
