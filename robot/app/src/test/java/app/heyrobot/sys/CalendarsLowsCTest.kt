// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

// fix-calendar-lows-c: review-fix-calendar-lows A and E, in Calendars.kt's provider code. Source pins: no calendar test
// here runs a fake provider (CalendarsColumnTest and CalendarsLowsBTest read the source too).
class CalendarsLowsCTest {
    private val src = listOf("src/main/java/app/heyrobot/sys/Calendars.kt", "app/src/main/java/app/heyrobot/sys/Calendars.kt")
        .map(::File).first { it.isFile }.readText()

    private fun body(sig: String): String {
        val i = src.indexOf(sig)
        assertTrue(sig, i >= 0)
        return src.substring(i, src.indexOf("\n    }\n", i))
    }

    // A: an exception on a series with no _SYNC_ID is refused before any write, on save and on delete.
    @Test fun anUnsyncedSeriesExceptionIsRefusedBeforeAnyWrite() {
        val u = body("fun update(")
        assertTrue(u, "if (write == OccurrenceEdit.Write.REFUSE) return PrivateRefusal.SERIES_CHANGED_IN_APP" in u)
        assertTrue(u.indexOf("Write.REFUSE)") < u.indexOf("contentResolver.update("))
        assertTrue("OccurrenceEdit.Write.REFUSE -> return PrivateRefusal.SERIES_CHANGED_IN_APP" in body("fun delete("))
        // An exception's synced is its series' _SYNC_ID (ORIGINAL_ID's row), one level only.
        val s = body("private fun synced(")
        assertTrue(s, "Events.ORIGINAL_ID" in s && "synced(ctx, c.getLong(1), row = true)" in s)
    }

    // E: each batch opens with the assert that the series has no exception, expecting none.
    @Test fun eachBatchAssertsNoExceptionFirst() {
        val n = body("private fun noException(")
        assertTrue(n, "newAssertQuery(Events.CONTENT_URI)" in n && "\${Events.ORIGINAL_ID} = ? AND \${Events.DELETED} = 0" in n && "withExpectedCount(0)" in n)
        assertTrue("SplitBatch.Step.NoException -> noException(id)" in body("private fun splitOff("))
        assertTrue("getOrNull(steps.indexOf(SplitBatch.Step.AddEvent))" in body("private fun splitOff("))
        assertTrue("else noException(id)" in body("fun delete("))
    }
}
