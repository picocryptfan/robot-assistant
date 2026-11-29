package app.heyrobot.assistant.routines

import app.heyrobot.Repo
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * l25-1 (code-review-14b, question 4): a snoozed alarm turned off from its notice sends nothing, so "when I turn off my
 * alarm" starts at the first unlock after the snooze time. :voice registers USER_PRESENT only for "when I unlock" routines
 * and held parts (RoutineHub.register, TriggerNeeds.of): it has to listen while a snooze waits (AlarmWatch.awaitsUnlock)
 * and hand the unlock to AlarmWatch, whose end then fires the routine as a DONE's does (step). Read from the source, as
 * TodayRedrawTest does (no device here); AlarmWatchTest checks what the unlock does.
 */
class AlarmUnlockWiringTest {
    private val hub = Repo.collapsed("assistant/routines/RoutineHub.kt")

    // Fails on the base: onUnlock runs held parts and "when I unlock" only; AlarmWatch never hears of the unlock.
    @Test fun theUnlockReachesAlarmWatch() {
        val unlock = hub.substringAfter("private fun onUnlock()").substringBefore("private fun ")
        assertTrue(unlock, unlock.contains("AlarmSignal.Unlock("))
    }

    // Fails on the base: with only a "when I turn off my alarm" routine, nothing listens for the unlock during a snooze.
    @Test fun aSnoozedAlarmKeepsTheUnlockListenedFor() {
        assertTrue(hub.contains("AlarmWatch.awaitsUnlock("))
    }

    // Round b, break 2: Clock's next alarm changing (NEXT_ALARM_CLOCK_CHANGED, which RoutineHub already hears to vouch for an
    // ALERT) has to reach AlarmWatch, so a snooze turned off from its notice ends then. Fails on 936bc2e99: the receiver only
    // remembers the next alarm.
    @Test fun clocksNextAlarmChangingReachesAlarmWatch() {
        assertTrue(hub.contains("AlarmSignal.NextChanged("))
    }
}
