// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.bank

import app.heyrobot.core.Action
import app.heyrobot.core.CanDo
import app.heyrobot.core.EventDictation
import app.heyrobot.core.Events
import app.heyrobot.core.NoteDictation
import app.heyrobot.core.OwnTimerPhrases
import app.heyrobot.core.ParsedCall
import app.heyrobot.core.RawToolCall
import app.heyrobot.core.Read
import app.heyrobot.core.RepeatWords
import app.heyrobot.core.TimerCommand
import app.heyrobot.core.ToolCalls
import app.heyrobot.core.WhenParser
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.ToolStrings
import app.heyrobot.core.lists.ItemText
import app.heyrobot.core.lists.ListRef
import app.heyrobot.core.lists.ListRole
import app.heyrobot.core.lists.ListsCommand
import app.heyrobot.core.lists.ListsHeard
import app.heyrobot.core.lists.ListSplit
import app.heyrobot.core.lists.ListsRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * The phrase bank (docs/plans/test-depth.md §3, §6): every row of every file in resources/bank, run with the row's clock
 * and state through Robot's own routers (Robot's timers, lists, a dictated event or note), else the row's `call` through
 * ToolCalls.parse and its resolver (RepeatWords.eventTimes, WhenParser), and its outcome compared with the row's `expect`
 * in the bank's names ([NAMES]). A row no router takes and with no call is the model's alone ("model only", for the
 * nightly run). bank/known-fail.txt lists the rows that failed on the first run, each with why: those don't fail the
 * build; a new failure does, and so does a listed row that passes now (it comes off the list: test-bank-b2).
 */
class BankTest {
    data class Row(val area: String, val id: String, val lang: Lang, val base: String, val given: String, val said: String, val call: String, val expect: String)

    /** One outcome in the bank's names: [kind] do, ask, say, refuse or not; [keys] as the row names them. */
    data class Out(val kind: String, val name: String, val keys: Map<String, String> = emptyMap()) {
        override fun toString() = "$kind:$name" + keys.entries.filter { it.key != "offset" }.joinToString("") { " ${it.key}=${it.value}" }
    }

    class State(var now: ZonedDateTime) {
        val timers = mutableListOf<String>()
        val lists = linkedMapOf<String, MutableList<String>>()
        var defaultList: String? = null
        var light = false
        var notes = 0
        var last: String? = null
    }

    /**
     * The name table: the bank's names (left) for what Robot does (right). The bank's `set_timer` takes `name=`; Robot's
     * set_timer tool has none: Robot names the timer from your words, as the turn does (fix-known-fail-143-b: OwnTimerPhrases.keep).
     */
    private val NAMES = mapOf(
        "do:set_timer" to "Action.SetTimer (call), TimerCommand.Set (router)",
        "do:cancel_timer" to "TimerCommand.Cancel; which=#1 the unnamed one, all for TimerCommand.ALL",
        "say:time-left" to "TimerCommand.Left", "do:stop_timer" to "TimerCommand.Stop",
        "do:list_add" to "ListsCommand.Add, items split by ItemText (model only when ListSplit.wants a piece)", "do:list_read" to "ListsCommand.Read", "do:list_remove" to "ListsCommand.Tick", "do:list_delete" to "ListsCommand.Tick with delete",
        "do:list_create" to "ListsCommand.Make", "do:list_show_all" to "ListsCommand.MyLists",
        "say:on-list" to "ListsCommand.Check, every item on the list", "say:not-on-list" to "ListsCommand.Check, an item not on it",
        "do:add_event" to "Action.AddEvent + RepeatWords.eventTimes (60 minutes default, RRULE without WKST)",
        "ask:past-date" to "eventTimes Unreadable, Events.PASSED", "ask:when" to "add_event Invalid (when) or eventTimes Unreadable",
        "ask:title" to "add_event Invalid (title)", "ask:how-long" to "set_timer Invalid", "ask:text" to "add_note Invalid",
        "do:read_calendar" to "Action.ReadCalendar, its day read by WhenParser", "do:flashlight" to "Action.Flashlight",
        "say:can-do" to "CanDo.asked (the panel's own answer)", "not:can-do" to "anything but CanDo's answer",
        "do:add_note" to "Action.AddNote (notes.tsv: title exactly, case too)", "do:find_notes" to "Action.FindNotes", "do:set_alarm" to "Action.SetAlarm",
    )

    private val zone = ZoneId.of("America/Halifax")
    internal val clock = ZonedDateTime.parse("2026-11-14T10:00-04:00[America/Halifax]")
    internal val defaultMinutes = 60
    private val offsetRe = Regex("[+-]\\d\\d:\\d\\d$")

    private fun bankDir(): File = File(javaClass.getResource("/bank")!!.toURI())

    internal fun rows(): List<Row> = bankDir().listFiles { f -> f.name.endsWith(".tsv") }!!.sortedBy { it.name }.flatMap(::read)

    private fun read(f: File): List<Row> {
        val area = f.name.removeSuffix(".tsv")
        var en = "-"
        var fr = "-"
        val out = mutableListOf<Row>()
        for (line in f.readLines()) {
            val t = line.trim()
            if (t.startsWith("# given (default)")) {
                val d = t.removePrefix("# given (default)").trim()
                val m = Regex("""^(.*?)\s*\(fr rows:\s*(.*)\)$""").find(d)
                en = m?.groupValues?.get(1)?.trim() ?: d
                fr = m?.groupValues?.get(2)?.trim() ?: en
                continue
            }
            if (t.isEmpty() || t.startsWith("#")) continue
            val p = t.split('|').map { it.trim() }
            if (p[0] == "id") continue
            assertTrue("${f.name}: a row needs id, lang, given, said, call and expect: $t", p.size >= 6)
            val lang = Lang.values().first { it.id == p[1] }
            out += Row(area, p[0], lang, if (lang.id == "fr") fr else en, p[2], p[3], p[4], p[5])
        }
        return out
    }

    internal fun apply(s: State, given: String) {
        for (item in given.split(" ; ").map { it.trim() }.filter { it.isNotEmpty() && it != "-" && it != "+" }) {
            val k = item.substringBefore('=')
            val v = item.substringAfter('=', "")
            when {
                !item.contains('=') && item.contains(':') -> list(s, item, clear = false)
                k == "clock" -> s.now = OffsetDateTime.parse(v).atZoneSameInstant(zone)
                k == "timers" -> {
                    s.timers.clear()
                    v.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { s.timers += it.substringBefore('@').let { n -> if (n.startsWith("#")) "" else n } }
                }
                k == "lists" -> list(s, v, clear = true)
                k == "light" -> s.light = v == "on"
                k == "notes" -> s.notes = v.toInt()
                k == "last" -> s.last = v
                else -> fail("given: $item")
            }
        }
    }

    private fun list(s: State, spec: String, clear: Boolean) {
        if (clear) { s.lists.clear(); s.defaultList = null }
        val name = spec.substringBefore(':').trim()
        if (name.isEmpty()) return
        s.lists[name.removeSuffix("*")] = spec.substringAfter(':').split('+').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        if (name.endsWith("*")) s.defaultList = name.removeSuffix("*")
    }

    /** Robot's outcome for [r], or null: no router takes it and the row gives no call (the model's alone). */
    private fun run(r: Row, s: State): Out? {
        routed(r, s)?.let { return it }
        if (r.call == "-") return null
        return called(rawCall(r.call), r, s)
    }

    /** What Robot's own routers make of the row, before any model (BankModelTest asks the model for the rest). */
    internal fun routed(r: Row, s: State): Out? {
        if (CanDo.asked(r.said)) return Out("say", "can-do")
        OwnTimerPhrases.route(r.said, s.timers.toList(), emptyList())?.let { return timer(it, s) }
        ListsRouter.route(r.said, ListsHeard(names = s.lists.keys.toList()))?.let { return lists(it, s, r.lang) }
        EventDictation.direct(r.said, s.now, r.lang)?.let { return called(it, r, s) }
        NoteDictation.direct(r.said)?.let { return called(it, r, s) }
        return null
    }

    private fun which(n: String, s: State): String = when {
        n == TimerCommand.ALL -> "all"
        n.isEmpty() && s.timers.size == 1 -> s.timers[0].ifEmpty { "#1" }
        n.isEmpty() && s.timers.isEmpty() -> "none"
        n.isEmpty() -> "?" // no name and several timers: which one is the app's to ask
        else -> n
    }

    private fun timer(c: TimerCommand, s: State): Out = when (c) {
        is TimerCommand.Set -> Out("do", "set_timer", mapOf("seconds" to c.seconds.toString(), "name" to c.name.ifEmpty { "none" }))
        is TimerCommand.Left -> if (s.timers.isEmpty()) Out("say", "no-timer") else Out("say", "time-left", mapOf("which" to which(c.name, s)))
        is TimerCommand.Cancel -> Out("do", "cancel_timer", mapOf("which" to which(c.name, s)))
        is TimerCommand.Stop -> Out("do", "stop_timer", mapOf("which" to which(c.name, s)))
    }

    private fun listName(ref: ListRef, s: State, lang: Lang): String = when (ref) {
        is ListRef.Role -> if (ref.role == ListRole.SHOPPING) {
            s.lists.keys.firstOrNull { fold(it) in setOf("shopping", "épicerie", "groceries") } ?: if (lang.id == "fr") "épicerie" else "shopping"
        } else "to-do"
        is ListRef.Named -> ref.name.lowercase()
        else -> s.defaultList ?: "none"
    }

    private fun lists(c: ListsCommand, s: State, lang: Lang): Out = when (c) {
        is ListsCommand.Add -> if (ItemText.split(c.words).any(ListSplit::wants)) Out("model", "split") else Out("do", "list_add", mapOf("list" to listName(c.list, s, lang), "items" to items(c.words)))
        is ListsCommand.Read -> Out("do", "list_read", mapOf("list" to listName(c.list, s, lang)))
        is ListsCommand.Tick -> Out("do", if (c.delete) "list_delete" else "list_remove", mapOf("list" to listName(c.list, s, lang), "items" to items(c.words)))
        is ListsCommand.Check -> {
            val on = s.lists[listName(c.list, s, lang)].orEmpty().map(::fold)
            Out("say", if (items(c.words).split('+').all { it in on }) "on-list" else "not-on-list", mapOf("item" to items(c.words)))
        }
        is ListsCommand.Make -> Out("do", "list_create", mapOf("list" to (c.name?.lowercase() ?: c.role?.name?.lowercase() ?: "none")))
        is ListsCommand.MyLists -> Out("do", "list_show_all")
        else -> Out("do", "lists_" + c.javaClass.simpleName.lowercase())
    }

    private val articles = Regex("""^(?:the|some|a|an|du|de la|de l'|des|le|la|les|l'|un|une)\s+|^l'""")
    private fun fold(x: String) = x.trim().lowercase().replace('’', '\'').let { articles.replace(it, "") }.trim()
    /** Robot's own split (ItemText), compared as the list shows them. */
    private fun items(words: String) = ItemText.split(words).map { fold(ItemText.shown(it)) }.filter { it.isNotEmpty() }.joinToString("+")

    private fun rawCall(text: String): RawToolCall {
        val m = Regex("""^([a-z_]+)\((.*)\)$""").find(text.trim()) ?: error("call: $text")
        val args = linkedMapOf<String, Any?>()
        Regex("""(\w+)\s*=\s*("(?:[^"\\]|\\.)*"|[^,]+)""").findAll(m.groupValues[2]).forEach { a ->
            val v = a.groupValues[2].trim()
            args[a.groupValues[1]] = when {
                v.startsWith("\"") -> v.substring(1, v.length - 1)
                v == "true" || v == "false" -> v.toBoolean()
                v.toLongOrNull() != null -> v.toLong()
                v.toDoubleOrNull() != null -> v.toDouble()
                else -> v
            }
        }
        return RawToolCall(m.groupValues[1], args)
    }

    internal fun called(call: RawToolCall, r: Row, s: State): Out = when (val p = ToolCalls.parse(call)) {
        is ParsedCall.Invalid -> when {
            p.tool == "add_event" && Regex("\\bwhen\\b").containsMatchIn(p.reason) -> Out("ask", "when")
            p.tool == "add_event" && Regex("\\btitle\\b").containsMatchIn(p.reason) -> Out("ask", "title")
            p.tool == "set_timer" -> Out("ask", "how-long")
            p.tool == "add_note" -> Out("ask", "text")
            else -> Out("refuse", p.tool, mapOf("why" to p.reason))
        }
        is ParsedCall.Ok -> action(p.action.let { if (it is Action.SetTimer) OwnTimerPhrases.keep(it, r.said) else it }, r, s)
    }

    private fun snake(n: String) = n.replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase()

    private fun action(a: Action, r: Row, s: State): Out = when (a) {
        is Action.SetTimer -> Out("do", "set_timer", mapOf("seconds" to a.seconds.toString(), "name" to a.name.ifEmpty { "none" }))
        is Action.SetAlarm -> Out("do", "set_alarm", mapOf("hour" to a.hour.toString(), "minute" to a.minute.toString()))
        is Action.Flashlight -> Out("do", "flashlight", mapOf("on" to a.on.toString()))
        is Action.AddNote -> Out("do", "add_note", mapOf("text" to a.text, "title" to (a.title ?: "none")))
        is Action.FindNotes -> Out("do", "find_notes", mapOf("query" to a.query))
        is Action.ReadCalendar -> Out("do", "read_calendar", mapOf("day" to (a.range?.from?.toLocalDate()?.toString()
            ?: when (val w = WhenParser.parse(a.day, s.now, r.lang)) { is Read.Ok -> w.value.start.toLocalDate().toString(); is Read.Unreadable -> "unreadable" })))
        is Action.AddEvent -> event(a, r, s)
        else -> Out("do", snake(a.javaClass.simpleName))
    }

    private fun stamp(t: ZonedDateTime, allDay: Boolean) = if (allDay) t.toLocalDate().toString() else t.toLocalDateTime().withSecond(0).withNano(0).toString()

    private fun event(a: Action.AddEvent, r: Row, s: State): Out = when (val t = RepeatWords.eventTimes(a, s.now, defaultMinutes, r.lang)) {
        is Read.Unreadable -> when (t.detail) {
            Events.PASSED -> Out("ask", "past-date")
            ToolStrings.repeatUnsupported().en() -> Out("refuse", "add_event", mapOf("why" to t.detail))
            else -> Out("ask", "when", mapOf("why" to t.detail))
        }
        is Read.Ok -> {
            val (sp, rep) = t.value
            Out("do", "add_event", linkedMapOf("title" to a.title, "start" to stamp(sp.start, sp.allDay), "end" to stamp(sp.end!!, sp.allDay),
                "allday" to sp.allDay.toString(), "rrule" to (rep?.rrule()?.replace(";WKST=MO", "") ?: "none"), "offset" to sp.start.offset.toString()))
        }
    }

    internal fun expects(e: String): List<Out> = e.split("&&").map { it.trim() }.map { x ->
        val rest = x.substringAfter(':')
        val keys = linkedMapOf<String, String>()
        Regex("""(\w+)=("[^"]*"|\S+)""").findAll(rest.substringAfter(' ', "")).forEach { keys[it.groupValues[1]] = it.groupValues[2].removeSurrounding("\"") }
        Out(x.substringBefore(':'), rest.substringBefore(' '), keys)
    }

    private fun rule(x: String, start: String): Map<String, String> {
        if (x == "none") return emptyMap()
        val m = x.split(';').associate { it.substringBefore('=') to it.substringAfter('=') }.toMutableMap()
        m.remove("WKST")
        if (m["FREQ"] == "YEARLY" && start.length >= 10) {
            val d = LocalDate.parse(start.take(10))
            if (m["BYMONTH"] == d.monthValue.toString()) m.remove("BYMONTH")
            if (m["BYMONTHDAY"] == d.dayOfMonth.toString()) m.remove("BYMONTHDAY")
        }
        return m
    }

    /**
     * cal-15 (polish-rem-4-d): "for 10 weeks" as COUNT=10 or as an UNTIL on its last day gives the same lessons. Equal
     * rules match; else a COUNT=N and an UNTIL match when, expanded from [start] (capped at N+1), the Nth date falls on
     * or before the UNTIL and the next after it. Any other difference, or a rule this can't expand, stays a failure.
     */
    private fun sameRule(a: Map<String, String>, b: Map<String, String>, start: String): Boolean {
        if (a == b) return true
        val (c, u) = if ("COUNT" in a) a to b else b to a
        val n = c["COUNT"]?.toIntOrNull()?.takeIf { it in 1..500 } ?: return false
        val until = u["UNTIL"]?.let(::untilOf) ?: return false
        if ("UNTIL" in c || "COUNT" in u || c - "COUNT" != u - "UNTIL" || start.length < 10) return false
        val t0 = if (start.length >= 16) LocalDateTime.parse(start.take(16)) else LocalDate.parse(start.take(10)).atStartOfDay()
        val dates = expand(c - "COUNT", t0.atZone(zone), n + 1) ?: return false
        return dates.size == n + 1 && !dates[n - 1].toInstant().isAfter(until) && dates[n].toInstant().isAfter(until)
    }

    /** The first [cap] dates of a plain rule from [start] (its first date when it fits the rule), or null for keys it doesn't know. */
    private fun expand(m: Map<String, String>, start: ZonedDateTime, cap: Int): List<ZonedDateTime>? {
        val keys = mapOf("DAILY" to setOf("FREQ", "INTERVAL"), "WEEKLY" to setOf("FREQ", "INTERVAL", "BYDAY"),
            "MONTHLY" to setOf("FREQ", "INTERVAL", "BYMONTHDAY"), "YEARLY" to setOf("FREQ", "INTERVAL", "BYMONTH", "BYMONTHDAY"))
        val freq = m["FREQ"]?.takeIf { it in keys } ?: return null
        if (!keys.getValue(freq).containsAll(m.keys)) return null
        val every = (m["INTERVAL"] ?: "1").toIntOrNull()?.takeIf { it > 0 } ?: return null
        val d0 = start.toLocalDate()
        val days = m["BYDAY"]?.split(',')?.map { code -> DayOfWeek.values().firstOrNull { it.name.take(2) == code } ?: return null }?.toSet() ?: setOf(d0.dayOfWeek)
        val monthDay = m["BYMONTHDAY"]?.let { it.toIntOrNull() ?: return null } ?: d0.dayOfMonth
        val month = m["BYMONTH"]?.let { it.toIntOrNull() ?: return null } ?: d0.monthValue
        val out = mutableListOf<ZonedDateTime>()
        var d = d0
        var steps = 0
        while (out.size < cap && steps++ < 40_000) {
            val hit = when (freq) {
                "DAILY" -> ChronoUnit.DAYS.between(d0, d) % every == 0L
                "WEEKLY" -> d.dayOfWeek in days && ChronoUnit.WEEKS.between(d0.with(DayOfWeek.MONDAY), d.with(DayOfWeek.MONDAY)) % every == 0L
                "MONTHLY" -> d.dayOfMonth == monthDay && ChronoUnit.MONTHS.between(d0.withDayOfMonth(1), d.withDayOfMonth(1)) % every == 0L
                else -> d.monthValue == month && d.dayOfMonth == monthDay && (d.year - d0.year) % every == 0
            }
            if (hit) out += d.atTime(start.toLocalTime()).atZone(start.zone)
            d = d.plusDays(1)
        }
        return out
    }

    /** An UNTIL as an instant: UTC with Z, else the row's zone; a bare date is its last second. */
    private fun untilOf(x: String): Instant? = runCatching {
        val f = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
        when {
            x.endsWith("Z") -> LocalDateTime.parse(x.dropLast(1), f).toInstant(ZoneOffset.UTC)
            x.length == 8 -> LocalDate.parse(x, DateTimeFormatter.BASIC_ISO_DATE).atTime(23, 59, 59).atZone(zone).toInstant()
            else -> LocalDateTime.parse(x, f).atZone(zone).toInstant()
        }
    }.getOrNull()

    private fun text(x: String) = x.trim().lowercase().replace('’', '\'').removeSuffix(".")

    private fun same(k: String, v: String, got: Out): Boolean {
        val g = got.keys[k] ?: return v == "none"
        return when (k) {
            "start", "end" -> if (offsetRe.containsMatchIn(v)) g + got.keys["offset"] == v else g == v
            "rrule" -> got.keys["start"].orEmpty().let { s -> sameRule(rule(v, s), rule(g, s), s) }
            // test-bank-b2: notes.tsv's titles exactly, case too (1.4.2 wrote them in title case).
            "title" -> if (area == "notes") g.trim() == v.trim() else text(g) == text(v)
            "text", "query" -> text(g) == text(v)
            "items", "item" -> v.split('+').map(::fold).sorted() == g.split('+').filter { it.isNotEmpty() }.sorted()
            "list" -> fold(g) == fold(v)
            else -> g.equals(v, ignoreCase = true)
        }
    }

    internal fun matches(want: Out, got: Out): Boolean {
        if (want.kind == "not") return !(got.kind in setOf("do", "say") && got.name == want.name)
        if (want.kind != got.kind || want.name != got.name) return false
        return want.keys.all { (k, v) -> same(k, v, got) }
    }

    /** What a turn leaves for the next one of a conversation (`+`). */
    internal fun after(s: State, got: Out) {
        if (got.kind == "do") when (got.name) {
            "set_timer" -> s.timers += got.keys["name"].orEmpty().let { if (it == "none") "" else it }
            "cancel_timer" -> if (got.keys["which"] == "all") s.timers.clear() else s.timers.remove(got.keys["which"].orEmpty().let { if (it == "#1") "" else it })
            "flashlight" -> s.light = got.keys["on"] == "true"
            "list_add" -> s.lists.getOrPut(got.keys["list"].orEmpty()) { mutableListOf() } += got.keys["items"].orEmpty().split('+')
            "add_note" -> s.notes++
        }
        s.last = got.toString()
    }

    /** The area of the row being compared ([same]). */
    internal var area = ""

    // app's BankEditorTest keeps its own rows in the same file, as editor:<id>.
    private fun known(): Map<String, String> = File(bankDir(), "known-fail.txt").takeIf { it.exists() }?.readLines().orEmpty()
        .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("editor:") }.associate { it.substringBefore('|').trim() to it.substringAfter('|', "").trim() }

    @Test
    fun bank() {
        val rows = rows()
        assertEquals("row ids are unique", rows.size, rows.map { it.id }.toSet().size)
        assertTrue("the bank has its rows", rows.size >= 250)
        val known = known()
        assertTrue("known-fail.txt names only bank rows: ${known.keys - rows.map { it.id }.toSet()}", rows.map { it.id }.containsAll(known.keys))
        var s = State(clock)
        val status = linkedMapOf<Row, String>()
        val lines = mutableListOf<String>()
        for (r in rows) {
            if (r.given.trim() != "+") { s = State(clock); apply(s, r.base); apply(s, r.given) }
            area = r.area
            val got = run(r, s)
            // A list's words only the model can split (ListSplit.wants) are the model's too.
            val ok = got?.takeIf { it.kind != "model" }?.let { g -> expects(r.expect).all { matches(it, g) } }
            status[r] = when {
                ok == null -> "model"
                ok -> if (r.id in known) "now-pass" else "pass"
                r.id in known -> "known"
                else -> "new"
            }
            if (ok == false) lines += "${r.id} | got $got; want ${r.expect}"
            // The next turn of a conversation starts from what a right turn did (the row's own do:), so one fault isn't counted again.
            after(s, expects(r.expect).firstOrNull { it.kind == "do" } ?: got ?: Out("model", "-"))
        }
        fun count(rs: Collection<Row>, st: String) = rs.count { status[it] == st }
        val summary = buildString {
            for ((area, rs) in rows.groupBy { it.area }) {
                appendLine("$area: rows ${rs.size}, passed ${count(rs, "pass")}, model-only ${count(rs, "model")}, known-fail ${count(rs, "known")}, new-fail ${count(rs, "new")}, now-pass ${count(rs, "now-pass")}")
            }
            val all = status.keys
            appendLine("bank: rows ${all.size}, passed ${count(all, "pass")}, model-only ${count(all, "model")}, known-fail ${count(all, "known")}, new-fail ${count(all, "new")}, now-pass ${count(all, "now-pass")}")
            status.filterValues { it == "now-pass" }.keys.forEach { appendLine("now passes, take it off known-fail.txt: ${it.id}") }
        }
        File("build/bank").mkdirs()
        File("build/bank/summary.txt").writeText(summary)
        File("build/bank/failures.txt").writeText(lines.joinToString("\n", postfix = "\n"))
        print(summary)
        val new = status.filterValues { it == "new" }.keys.map { r -> lines.first { it.startsWith(r.id + " |") } }
        // test-bank-b2 (the plan §3): a listed row that passes fails the run too, so the list only shrinks.
        val passing = status.filterValues { it == "now-pass" }.keys.map { it.id }
        if (new.isNotEmpty() || passing.isNotEmpty()) fail("${new.size} new bank failures (not in bank/known-fail.txt):\n" + new.joinToString("\n") +
            (if (passing.isEmpty()) "" else "\npass now, take them off bank/known-fail.txt: " + passing.joinToString(" ")))
    }
}
