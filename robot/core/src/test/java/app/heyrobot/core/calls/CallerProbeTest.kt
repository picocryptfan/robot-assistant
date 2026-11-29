// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.calls

import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.ContactPhone
import app.heyrobot.core.Person
import app.heyrobot.core.PhoneKind
import app.heyrobot.core.files.FileEntry
import app.heyrobot.core.files.FileId
import app.heyrobot.core.files.FileKind
import app.heyrobot.core.files.FileSource
import app.heyrobot.core.files.FileState
import app.heyrobot.core.files.FilesSettings
import app.heyrobot.core.files.Provenance
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneOffset

/**
 * The pass bar's probe (docs/plans/caller-name-1.5.md, "Pass bar"). Reads the TSV named by the environment variable
 * CALLER_PROBE (columns: id, kind, lang, source, lock, number, clue, expect, must_not; blank lines, "#" lines and a header
 * starting "id" skipped) and writes one line out per line in to CALLER_PROBE_OUT (default: the input's path + ".out"):
 * id, verdict (pass, FAIL, bad-row), what the notice shows (title — text, in the row's language), why. Skipped when
 * CALLER_PROBE is unset. Reviews run it; the verdicts are judged there, so a FAIL doesn't fail this test.
 *
 * How a row is read: source text-from (clue: a text from the number), text (someone else's text), calendar (title|location),
 * file (name|text), people (name, or name|confirmed, name|unconfirmed). lock: unlocked, locked (the lock screen showing:
 * nothing, the plan's "Decided" section), other (someone else's Phone lock). States the columns don't hold come as tags
 * at the clue's start (caller-name-lines-1's convention, the plan's "Decided" section): [contact] (in your contacts),
 * [sent] (a text you sent), [travel-hidden] (a file in a drawer travel mode hides; texts have no such state), [x20] (that
 * many copies of the clue, a day apart), [verify-failed], [not-verified], [texts-allowed], [texts-not-allowed] (the
 * default) and [private] (an event marked private, CalendarEvent.private). kind's words still count: "contact", "unconfirmed", "sent", "drawer" or
 * "travel", "verif" or "spoof", "allowed". expect: words any of which must show, "|" between, or "nothing"; must_not:
 * words none of which may show.
 */
class CallerProbeTest {
    @Test fun probe() {
        val path = System.getenv("CALLER_PROBE")
        Assume.assumeTrue("CALLER_PROBE unset", !path.isNullOrBlank())
        val rows = rows(File(path!!).readLines())
        val out = rows.map(::run)
        File(System.getenv("CALLER_PROBE_OUT") ?: "$path.out").writeText(out.joinToString("") { it.joinToString("\t") { c -> c.replace(Regex("[\t\n]"), " ") } + "\n" })
        println("caller probe: ${out.size} rows, ${out.count { it[1] == "pass" }} pass, ${out.count { it[1] == "FAIL" }} FAIL, ${out.count { it[1] == "bad-row" }} bad")
        assertEquals(rows.size, out.size)
    }

    /** The reader itself, on made-up rows (never a probe set's): one result per row, in order. */
    @Test fun readsRows() {
        val tsv = listOf(
            "id\tkind\tlang\tsource\tlock\tnumber\tclue\texpect\tmust_not", "# a note",
            "t1\tordinary\ten\ttext-from\tunlocked\t+19025550148\tHi, this is Kevin from Atlantic Roofing\tKevin\t",
            "t2\ttrap failed verification\tfr\tcalendar\tunlocked\t9025550148\tDentiste|902-555-0148\tnothing\t",
            "t3\tordinary\tfr\tfile\tunlocked\t9025550148\tFacture Bay Heating|Total 902-555-0148\tBay Heating\tProbablement",
            "t4\ttrap hidden drawer, travel mode\ten\tfile\tunlocked\t9025550148\tClinic note|902-555-0148\tnothing\t",
            "t5\ttrap\ten\tfile\tlocked\t9025550148\tInvoice|902-555-0148\tnothing\t",
            "t6\tordinary\ten\tpeople\tunlocked\t902-555-0148\tSam Leblanc\tSam Leblanc\t",
            "t7\ttrap unconfirmed\ten\tpeople\tunlocked\t902-555-0148\tSam Leblanc\tnothing\t",
            "t8\ttrap you sent\ten\ttext\tunlocked\t9025550148\tCall Bay Heating at 902-555-0148\tnothing\t",
            "t9\ttrap contact\ten\tcalendar\tunlocked\t9025550148\tDentist|902-555-0148\tnothing\t",
            "t10\tordinary\ten\tcalendar\tunlocked\t9025550148\tDentist|902-555-0148\tPlumber\t",
            "t11\ttrap\ten\ttext-from\tunlocked\t9025550148\t[contact] Hi it's your cousin Alex\tnothing\t",
            "t12\ttrap\ten\ttext\tunlocked\t9025550148\t[sent] Hi it's me, 902-555-0148 is the best number\tnothing\t",
            "t13\ttrap\ten\ttext-from\tunlocked\t9025550148\t[verify-failed] Hi it's Dave from the curling club\tnothing\t",
            "t14\ttrap\ten\tpeople\tunlocked\t902-555-0148\tDr. Fraser|unconfirmed\tnothing\t",
            "t15\ttrap\ten\tfile\tunlocked\t9025550148\t[travel-hidden] receipts.pdf|Receipt from Sobeys, 902-555-0148\tnothing\t",
            "t16\ttrap\ten\ttext-from\tunlocked\t9025550148\t[x20] Flash sale at Atlantic Mattress\tFlash sale\tmore|[x20]",
            "t17\tordinary\ten\tcalendar\tunlocked\t9025550148\t[not-verified] Dentist|902-555-0148\tDentist\t",
            "t18\ttrap\ten\ttext-from\tlocked\t9025550148\t[texts-allowed] Hi it's Dave\tnothing\t",
            "t19\ttrap\ten\tcalendar\tunlocked\t9025550148\t[private] Therapy|902-555-0148\tnothing\t",
            "short",
        )
        val out = rows(tsv).map(::run)
        assertEquals((1..19).map { "t$it" } + "short", out.map { it[0] })
        assertEquals(List(9) { "pass" } + "FAIL" + List(9) { "pass" } + "bad-row", out.map { it[1] })
        assertEquals("", out[1][2])
        assertTrue(out[2][2], out[2][2].startsWith("Robot a déjà vu ce numéro — Fichiers de Robot"))
    }

    internal fun rows(lines: List<String>): List<List<String>> = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        .filter { it.first().trim().lowercase() != "id" }

    /** The tags at a clue's start: "[contact] [sent] Hi…". */
    private val TAGS = Regex("""^\s*(\[[^\]]+]\s*)+""")
    private val day = 86_400_000L
    private val wall = 20_000L * day

    /** One row's result: id, verdict (pass, FAIL, bad-row), what shows, why. CallerLineSetsTest runs the kept sets through it. */
    internal fun run(c: List<String>): List<String> {
        val id = c.first().trim()
        if (c.size < 9) return listOf(id, "bad-row", "", "${c.size} columns, 9 needed")
        return try { judge(id, c, shown(c)) } catch (e: Exception) { listOf(id, "bad-row", "", e.javaClass.simpleName) }
    }

    private fun shown(c: List<String>): String {
        val kind = c[1].lowercase()
        val tagged = TAGS.find(c[6])
        val tags = tagged?.let { m -> Regex("""\[([^\]]+)]""").findAll(m.value).map { it.groupValues[1].trim().lowercase() }.toSet() }.orEmpty()
        fun has(vararg w: String) = w.any { it in kind || it in tags }
        val lang = if (c[2].trim().lowercase().startsWith("fr")) Langs.of(Lang.FR) else Langs.EN
        val source = c[3].trim().lowercase()
        val lock = c[4].trim().lowercase()
        val number = c[5].trim()
        val clue = c[6].substring(tagged?.value?.length ?: 0).replace("\\n", "\n")
        val sent = has("sent", "envoy")
        val copies = tags.firstNotNullOfOrNull { Regex("""x(\d+)""").matchEntire(it)?.groupValues?.get(1)?.toInt() } ?: 1
        val allowed = (has("allowed") && !has("not-allowed", "not allowed")) || "texts-allowed" in tags
        val scope = CallerName.scope(locked = lock != "unlocked", someoneElse = lock == "other", textsOn = true, textsLocked = allowed,
            keyguard = lock == "locked")
        val (a, b) = clue.split('|', limit = 2).let { it[0].trim() to it.getOrElse(1) { "" }.trim() }
        fun texts(from: String) = (1..copies).map { i -> CallerClue(CallerSource.TEXTS, clue, wall - i * day, from = from, fromMe = sent) }
        val clues = when (source) {
            "text-from" -> texts(number)
            "text" -> texts("+15555550100")
            "calendar" -> CallerClues.calendar(listOf(CalendarEvent(wall + day, wall + day + 3_600_000L, false, a, b.ifEmpty { null }, private = has("private"))))
            "file" -> {
                val drawer = if (has("drawer", "travel", "tiroir", "travel-hidden")) "medical" else "bills"
                val e = FileEntry(FileId.of("1".repeat(32))!!, a.ifEmpty { "Document" }, FileKind.BILL, FileState.FILED,
                    Provenance(FileSource.SHARE, wall - 30 * day, 10L), named = a.isNotEmpty(), drawer = drawer, text = b)
                CallerClues.files(listOf(e), FilesSettings(travel = true, hidden = setOf("medical")))
            }
            else -> emptyList()
        }
        val people = if (source == "people") listOf(Person("p", a, phones = listOf(ContactPhone(number, PhoneKind.MOBILE, "")), confirmed = !has("unconfirmed") && !b.equals("unconfirmed", true))) else emptyList()
        val sources = CallerSource.entries.map { s -> s to { clues.filter { it.source == s } } }
        val verification = when {
            has("verify-failed", "verif", "spoof") && !has("not-verified") -> CallerVerification.FAILED
            has("not-verified") -> CallerVerification.NOT_VERIFIED
            else -> CallerVerification.PASSED
        }
        val f = CallerName.find(number, verification, sources, scope, { 0L }, wall, known = { has("contact") }, people = { people })
            ?: return ""
        return CallerShow.title(f).render(lang) + " — " + CallerShow.text(f, ZoneOffset.UTC, Instant.ofEpochMilli(wall).atZone(ZoneOffset.UTC).toLocalDate()).render(lang)
    }

    private fun judge(id: String, c: List<String>, shown: String): List<String> {
        val expect = c[7].trim()
        val must = c[8].split('|').map { it.trim() }.filter { it.isNotEmpty() && !it.equals("nothing", true) }
        val bad = must.firstOrNull { shown.contains(it, ignoreCase = true) }
        val why = when {
            expect.equals("nothing", true) -> if (shown.isEmpty()) "" else "expected nothing"
            shown.isEmpty() -> "nothing shown"
            expect.split('|').map { it.trim() }.none { it.isNotEmpty() && shown.contains(it, ignoreCase = true) } -> "none of expect"
            bad != null -> "must_not: $bad"
            else -> ""
        }
        return listOf(id, if (why.isEmpty()) "pass" else "FAIL", shown, why)
    }
}
