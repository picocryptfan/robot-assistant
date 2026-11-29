package app.heyrobot.core.feedback

import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLogEntry
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-feedback-voice-log: "that didn't work"'s mark, apart from the turn, with the voice log's 10 minutes before it. */
class ReportMarkTest {
    private val at = 50_000_000L
    private val ten = ReportCard.LOG_MS
    private fun e(t: Long) = VoiceLogEntry(t, VoiceEvent.WAKE, 1)

    /** M4 and Low 5: the 10 minutes before the mark are copied, and the mark lasts 10 minutes from when it's said. */
    @Test fun theMarkCopiesTheTenMinutesBeforeItAndLastsTen() {
        val m = ReportMark.of(at, listOf(e(at + 5), e(at), e(at - 1), e(at - ten), e(at - ten - 1)))
        assertEquals(listOf(at - 1, at - ten), m.events.map { it.time })
        assertEquals(at + ten, m.until)
        assertEquals(0, m.cut)
        assertFalse(m.car)
        assertEquals(m, ReportMark.fromJson(m.toJson()))
        assertTrue(m.fresh(at) && m.fresh(at + ten))
        assertFalse(m.fresh(at + ten + 1) || m.fresh(at - 1))
        assertEquals(m, m.carEnded(at + 5))
        assertNull(ReportMark.fromJson("{}"))
        assertNull(ReportMark.fromJson("not json"))
        assertNull(ReportMark.fromJson(null))
    }

    /** Low 8: said in Car mode, the mark lasts until 10 minutes after Car mode ends (at most [ReportMark.CAR_MAX_MS] without an end). */
    @Test fun aDrivingMarkLastsUntilTenMinutesAfterTheDrive() {
        val m = ReportMark.of(at, emptyList(), car = true)
        assertEquals(at + ReportMark.CAR_MAX_MS, m.until)
        assertEquals(m, ReportMark.fromJson(m.toJson()))
        val ended = m.carEnded(at + 3_600_000)
        assertEquals(at + 3_600_000 + ten, ended.until)
        assertFalse(ended.car)
    }

    /** M4: later events can't push the minutes before the mark off the card, and its header says how many were left out. */
    @Test fun laterEventsCantPushTheMarksMinutesOut() {
        val before = (1..70).map { e(at - it * 1_000L) }
        val m = ReportMark.of(at, before)
        assertEquals(ReportMark.PIN_MAX, m.events.size)
        assertEquals(30, m.cut)
        // fix-feedback-voice-log-c N10: the newest 40 before the mark, not the oldest.
        assertEquals(at - 1_000, m.events.first().time)
        assertEquals(at - 40_000, m.events.last().time)
        val after = (1..80).map { e(at + 1_000_000 - it) }
        val b = FeedbackDiagnostics.voiceLog(after + before, ZoneOffset.UTC, since = at, mark = m)
        // fix-feedback-voice-log-b N2: at most 60 lines, the copy first (a report's cut takes lines from the end), then the
        // newest later events; N5: the header counts each part and what was left out of both.
        assertEquals(FeedbackDiagnostics.LOG_EVENTS, b.lines.size)
        assertEquals(m.events.map { FeedbackDiagnostics.logLine(it, ZoneOffset.UTC) }, b.lines.take(ReportMark.PIN_MAX))
        assertEquals(after.take(20).map { FeedbackDiagnostics.logLine(it, ZoneOffset.UTC) }, b.lines.drop(ReportMark.PIN_MAX))
        assertTrue(b.title, b.title.startsWith("Voice log, 40 events from the 10 minutes before \u201cthat didn't work\u201d, then 20 since,"))
        assertTrue(b.title, b.title.endsWith(", 90 left out:"))
        // Without a mark the same log shows its last 60, under the report's fixed header (FeedbackReportTest).
        val plain = FeedbackDiagnostics.voiceLog(after + before, ZoneOffset.UTC)
        assertEquals("Voice log, last 60 events, newest first (codes and numbers only):", plain.title)
        assertEquals(after.take(60).map { FeedbackDiagnostics.logLine(it, ZoneOffset.UTC) }, plain.lines)
    }

    /** N2: a report cut to its limit drops the later events and the problem report's tail, never the mark's copy. */
    @Test fun aCutReportKeepsTheMarksCopy() {
        val before = (1..70).map { e(at - it * 1_000L) }
        val m = ReportMark.of(at, before)
        val after = (1..300).map { e(at + 1_000_000 - it) }
        val log = FeedbackDiagnostics.voiceLog(after + before, ZoneOffset.UTC, since = at, mark = m)
        val problem = FeedbackDiagnostics.problem((1..400).joinToString("\n") { "line $it " + "x".repeat(60) })
        val draft = FeedbackDraft(FeedbackKind.BUG, "The alarm didn't ring.", ticked = setOf(Diagnostic.VOICE_LOG, Diagnostic.PROBLEM))
        val c = FeedbackReport.compose(draft, "RFB-AAAAAAAA", FeedbackFacts("r", "p", "m", "l", "en"), listOf(log, problem))
        assertTrue(c.text.length <= FeedbackReport.MAX_CHARS)
        for (ev in m.events) assertTrue(ev.time.toString(), FeedbackDiagnostics.logLine(ev, ZoneOffset.UTC) in c.text)
        assertFalse(FeedbackDiagnostics.logLine(after.first(), ZoneOffset.UTC) in c.text)
    }
}
