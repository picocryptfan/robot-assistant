// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.Action
import app.heyrobot.core.EventDictation
import app.heyrobot.core.EventPlan
import app.heyrobot.core.ParsedCall
import app.heyrobot.core.RawToolCall
import app.heyrobot.core.Read
import app.heyrobot.core.RepeatWords
import app.heyrobot.core.ToolCalls
import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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
 * test-bank-b2 (docs/plans/test-depth.md §3): every bank row that expects `do:add_event` and that Robot resolves on the
 * JVM (a dictated event or the row's call, as core's BankTest runs it) is written both ways the app writes an event: the
 * calendar app's editor ([Calendars.insertIntent]'s extras) and the provider ([Calendars.insert]'s values, caught by a
 * stand-in provider). Each is read back in the row's zone and checked against the row's start, end, all-day and RRULE,
 * so "a day early, no repeat" fails here even when core's times were right. A failure is listed in bank/known-fail.txt
 * as `editor:<id> | why`; a failure not listed, or a listed row that passes, fails the run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BankEditorTest {
    class Caught : ContentProvider() {
        override fun onCreate() = true
        override fun insert(uri: Uri, values: ContentValues?): Uri? {
            if (uri.toString().startsWith(Events.CONTENT_URI.toString())) events += ContentValues(values)
            return ContentUris.withAppendedId(uri, events.size.toLong())
        }
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun getType(uri: Uri): String? = null
        companion object { val events = mutableListOf<ContentValues>() }
    }

    private val zone = ZoneId.of("America/Halifax")
    private val clock = ZonedDateTime.parse("2026-11-14T10:00-04:00[America/Halifax]")
    private val offsetRe = Regex("[+-]\\d\\d:\\d\\d$")

    private fun bankDir() = File(System.getProperty("robot.rootDir") ?: "..", "core/src/test/resources/bank")

    private fun rawCall(text: String): RawToolCall {
        val m = Regex("""^([a-z_]+)\((.*)\)$""").find(text.trim()) ?: error("call: $text")
        val args = linkedMapOf<String, Any?>()
        Regex("""(\w+)\s*=\s*("(?:[^"\\]|\\.)*"|[^,]+)""").findAll(m.groupValues[2]).forEach { a ->
            val v = a.groupValues[2].trim()
            args[a.groupValues[1]] = when {
                v.startsWith("\"") -> v.substring(1, v.length - 1)
                v == "true" || v == "false" -> v.toBoolean()
                v.toLongOrNull() != null -> v.toLong()
                else -> v
            }
        }
        return RawToolCall(m.groupValues[1], args)
    }

    /** The row's first `do:add_event`, its keys. */
    private fun wanted(expect: String): Map<String, String>? = expect.split("&&").map { it.trim() }.firstOrNull { it.startsWith("do:add_event") }?.let { x ->
        Regex("""(\w+)=("[^"]*"|\S+)""").findAll(x.substringAfter(' ', "")).associate { it.groupValues[1] to it.groupValues[2].removeSurrounding("\"") }
    }

    private fun rule(x: String?, start: LocalDate): Map<String, String> {
        if (x == null || x == "none") return emptyMap()
        val m = x.split(';').associate { it.substringBefore('=') to it.substringAfter('=') }.toMutableMap()
        m.remove("WKST")
        if (m["FREQ"] == "YEARLY") {
            if (m["BYMONTH"] == start.monthValue.toString()) m.remove("BYMONTH")
            if (m["BYMONTHDAY"] == start.dayOfMonth.toString()) m.remove("BYMONTHDAY")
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

    /** A moment as the row writes it: minutes in the row's zone, with the offset when the row gives one. */
    private fun moment(ms: Long, want: String): String {
        val z = Instant.ofEpochMilli(ms).atZone(zone)
        val local = z.toLocalDateTime().withSecond(0).withNano(0).toString()
        return if (offsetRe.containsMatchIn(want)) local + z.offset.toString() else local
    }

    private fun durationMs(d: String): Long? {
        val m = Regex("""^P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$""").find(d) ?: return null
        val n = m.groupValues.drop(1).map { it.toLongOrNull() ?: 0 }
        return (((n[0] * 7 + n[1]) * 24 + n[2]) * 60 + n[3]) * 60_000 + n[4] * 1000
    }

    /** What's wrong with the event written both ways, or empty. */
    private fun check(want: Map<String, String>, title: String, plan: EventPlan): List<String> {
        val bad = mutableListOf<String>()
        val start = want["start"] ?: return listOf("the row names no start")
        val allDay = want["allday"]?.toBoolean() ?: !start.contains('T')
        val first = LocalDate.parse(start.take(10))
        val rr = rule(want["rrule"], first)
        // The editor.
        val i = Calendars.insertIntent(title, plan)
        val b = i.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, -1)
        val e = i.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, -1)
        val iAll = i.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)
        if (iAll != allDay) bad += "editor all-day $iAll"
        if (allDay) {
            val days = listOf(ZoneOffset.UTC, zone).map { Instant.ofEpochMilli(b).atZone(it).toLocalDate() }
            if (days.any { it != first }) bad += "editor begin ${days.joinToString("/")} (UTC/local)"
            want["end"]?.let { w ->
                val last = LocalDate.parse(w.take(10)).minusDays(1).let { if (it.isBefore(first)) first else it }
                val ends = listOf(ZoneOffset.UTC, zone).map { Instant.ofEpochMilli(e).atZone(it).toLocalDate() }
                if (ends.any { it != last }) bad += "editor end ${ends.joinToString("/")}, want last day $last"
            }
        } else {
            moment(b, start).let { if (it != start) bad += "editor begin $it" }
            want["end"]?.let { w -> moment(e, w).let { if (it != w) bad += "editor end $it" } }
        }
        if (!sameRule(rule(i.getStringExtra(Events.RRULE), first), rr, start)) bad += "editor rrule ${i.getStringExtra(Events.RRULE) ?: "none"}"
        // The provider.
        Caught.events.clear()
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        if (Calendars.insert(ctx, title, plan.copy(calendarId = 1L, calendarName = "Bank")) == null || Caught.events.size != 1) return bad + "provider: no insert"
        val v = Caught.events.single()
        val dt = v.getAsLong(Events.DTSTART)
        val vAll = v.getAsInteger(Events.ALL_DAY) == 1
        if (vAll != allDay) bad += "provider all-day $vAll"
        val tz = v.getAsString(Events.EVENT_TIMEZONE)
        val rrule = v.getAsString(Events.RRULE)
        if (!sameRule(rule(rrule, first), rr, start)) bad += "provider rrule ${rrule ?: "none"}"
        if (rrule != null && (v.containsKey(Events.DTEND) || v.getAsString(Events.DURATION) == null)) bad += "provider series needs DURATION and no DTEND"
        if (rrule == null && v.getAsLong(Events.DTEND) == null) bad += "provider once needs DTEND"
        val endMs = v.getAsLong(Events.DTEND) ?: v.getAsString(Events.DURATION)?.let(::durationMs)?.let { dt + it }
        if (allDay) {
            if (tz != "UTC") bad += "provider all-day zone $tz"
            val d = Instant.ofEpochMilli(dt).atOffset(ZoneOffset.UTC)
            if (d.toLocalDate() != first || d.toLocalTime().toSecondOfDay() != 0) bad += "provider DTSTART $d"
            want["end"]?.let { w -> endMs?.let { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate().toString() }.let { if (it != w.take(10)) bad += "provider end $it" } }
        } else {
            if (tz != zone.id) bad += "provider zone $tz"
            moment(dt, start).let { if (it != start) bad += "provider DTSTART $it" }
            want["end"]?.let { w -> endMs?.let { moment(it, w) }.let { if (it != w) bad += "provider end $it" } }
        }
        return bad
    }

    @Test
    fun bankEventsReachTheEditorAndTheProvider() {
        Robolectric.setupContentProvider(Caught::class.java, CalendarContract.AUTHORITY)
        val known = File(bankDir(), "known-fail.txt").readLines().map { it.trim() }.filter { it.startsWith("editor:") }
            .associate { it.removePrefix("editor:").substringBefore('|').trim() to it.substringAfter('|', "").trim() }
        var now = clock
        val status = linkedMapOf<String, String>()
        val lines = mutableListOf<String>()
        val files = bankDir().listFiles { f -> f.name.endsWith(".tsv") }!!.sortedBy { it.name }
        for (f in files) for (line in f.readLines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val p = t.split('|').map { it.trim() }
            if (p[0] == "id" || p.size < 6) continue
            if (p[2] != "+") now = clock
            p[2].split(" ; ").map { it.trim() }.firstOrNull { it.startsWith("clock=") }?.let { now = OffsetDateTime.parse(it.removePrefix("clock=")).atZoneSameInstant(zone) }
            val want = wanted(p[5]) ?: continue
            val lang = Lang.values().first { it.id == p[1] }
            val call = EventDictation.direct(p[3], now, lang) ?: p[4].takeIf { it != "-" }?.let(::rawCall)
            val a = (call?.let { ToolCalls.parse(it) } as? ParsedCall.Ok)?.action as? Action.AddEvent
            // Core's BankTest owns a row Robot can't resolve to an event (model only, or its own known failure).
            val times = a?.let { RepeatWords.eventTimes(it, now, 60, lang) }
            if (a == null || times !is Read.Ok) { status[p[0]] = "unbuilt"; continue }
            val (span, repeat) = times.value
            val plan = EventPlan(span.start, span.end!!, span.allDay, null, null, now.year, null, repeat)
            val bad = check(want, a.title, plan)
            status[p[0]] = when {
                bad.isEmpty() -> if (p[0] in known) "now-pass" else "pass"
                p[0] in known -> "known"
                else -> "new"
            }
            if (bad.isNotEmpty()) lines += "${p[0]} | ${bad.joinToString("; ")}"
        }
        assertTrue("known-fail.txt's editor: rows are rows this test builds: ${known.keys - status.keys}", status.keys.containsAll(known.keys))
        fun n(s: String) = status.values.count { it == s }
        val summary = "bank editor: rows ${status.size}, passed ${n("pass")}, known-fail ${n("known")}, new-fail ${n("new")}, now-pass ${n("now-pass")}, not built ${n("unbuilt")}\n"
        File("build/bank").mkdirs()
        File("build/bank/editor.txt").writeText(summary + lines.joinToString("\n", postfix = "\n"))
        print(summary)
        assertTrue("the bank has events to write", n("pass") + n("known") + n("new") + n("now-pass") >= 40)
        val new = status.filterValues { it == "new" }.keys.map { id -> lines.first { it.startsWith("$id |") } }
        val now2 = status.filterValues { it == "now-pass" }.keys
        if (new.isNotEmpty() || now2.isNotEmpty()) fail("${new.size} new editor failures (not in bank/known-fail.txt):\n" + new.joinToString("\n") +
            (if (now2.isEmpty()) "" else "\npass now, take them off known-fail.txt: " + now2.joinToString(" ") { "editor:$it" }))
    }
}
