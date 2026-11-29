package app.heyrobot.core.backup

import app.heyrobot.core.BriefReminder
import app.heyrobot.core.RoutineSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** F1 (check-later-rem-3): a restore (Add) into a full list makes room as an add does and says what didn't fit. */
class RestoreReminderRoomTest {
    private val zone = ZoneId.of("America/Halifax")
    private val today = LocalDate.of(2026, 11, 28)
    private val morning = today.atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
    private fun waiting(t: String) = BriefReminder(t, today)
    private fun read(t: String) = BriefReminder(t, today, morning)
    private fun restore(have: List<BriefReminder>, file: List<BriefReminder>) = RestoreMerge.routines(emptyList(), RoutineSettings(), have,
        emptyList(), null, file, RestoreMode.ADD, mine = true, devices = { it })

    @Test fun readOnesMakeRoomForTheBackupsWaitingOnes() {
        val have = (1..5).map { read("read $it") } + (1..15).map { waiting("mine $it") }
        val r = restore(have, listOf(read("old 1"), read("old 2")) + (1..7).map { waiting("theirs $it") })
        assertEquals((1..5).map { "theirs $it" }, r.reminders.filter { it.text.startsWith("theirs") }.map { it.text })
        assertEquals(20, r.reminders.size)
        assertEquals(15, r.reminders.count { it.text.startsWith("mine") })
        assertTrue(r.reminders.none { it.text.startsWith("read") || it.text.startsWith("old") })
        assertEquals(4, r.remindersLeftOut)
    }

    @Test fun theBackupsWaitingOnesComeBeforeItsReadOnes() {
        val r = restore((1..16).map { waiting("mine $it") }, listOf(read("old 1"), read("old 2")) + (1..4).map { waiting("theirs $it") })
        assertEquals((1..4).map { "theirs $it" }, r.reminders.drop(16).map { it.text })
        assertEquals(2, r.remindersLeftOut)
        val roomy = restore((1..10).map { waiting("mine $it") }, listOf(read("old 1"), waiting("theirs 1")))
        assertEquals(listOf("theirs 1", "old 1"), roomy.reminders.drop(10).map { it.text })
        assertEquals(0, roomy.remindersLeftOut)
    }

    @Test fun theResultKeepsTheCount() {
        val back = RestoreResult.fromJson(RestoreResult(1L, true, emptyMap(), remindersLeftOut = 4).toJson())
        assertEquals(4, back?.remindersLeftOut)
    }
}
