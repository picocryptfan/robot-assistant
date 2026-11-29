package app.heyrobot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** F3 (check-later-rem-3): what the brief composed is marked read, not what the file holds when it ends. */
class BriefMarksComposedTest {
    private val zone = ZoneId.of("America/Halifax")
    private val today = LocalDate.of(2026, 11, 28)
    private val nowMs = today.atTime(7, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun oneRemovedMidBriefLeavesTheFourthWaiting() {
        val list = (1..4).map { BriefReminder("call $it", today) }
        val composed = BriefReminders.said(list, today, zone)
        assertEquals(4, BriefReminders.due(list, today, zone).size)
        assertEquals(listOf("call 1", "call 2", "call 3"), composed.map { it.text })
        val after = BriefReminders.prune(BriefReminders.markSaid(list - composed[0], composed, today, nowMs), today, zone)
        assertNull(after.first { it.text == "call 4" }.readAt)
        assertEquals(2, after.count { it.readAt != null })
        val tomorrow = today.plusDays(1)
        assertEquals(listOf("call 4"), BriefReminders.due(BriefReminders.prune(after, tomorrow, zone), tomorrow, zone).map { it.text })
    }
}
