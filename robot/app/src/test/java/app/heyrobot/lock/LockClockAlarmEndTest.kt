// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.lock

import app.heyrobot.Repo
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-cr-14-rem-11 round b, break 1: an "After the alarm" lock starts however the alarm ends. :lock steps its own
 * AlarmWatch (LockClock.step) from Clock's ALERT and DONE only, so a snooze turned off from its notice never ends there
 * and the lock never starts. :lock already hears USER_PRESENT (LockAccessibilityService) and NEXT_ALARM_CLOCK_CHANGED
 * (LockClock.sync): both have to reach its AlarmWatch, as :voice's do (AlarmUnlockWiringTest). Read from the source (no
 * device here); AlarmWatchTest checks what the signals do.
 */
class LockClockAlarmEndTest {
    private val lock = Repo.collapsed("lock/LockClock.kt") + " " + Repo.collapsed("lock/LockAccessibilityService.kt")

    // Fails on 936bc2e99: USER_PRESENT in :lock only refreshes the engine; its AlarmWatch never hears of the unlock.
    @Test fun theUnlockReachesTheLocksAlarmWatchWhileASnoozeWaits() {
        assertTrue("the unlock is stepped", lock.contains("AlarmSignal.Unlock("))
        assertTrue("only while a snooze waits", lock.contains("AlarmWatch.awaitsUnlock("))
    }

    // Fails on 936bc2e99: LockClock's NEXT_ALARM_CLOCK_CHANGED receiver only keeps the next alarm (see).
    @Test fun clocksNextAlarmChangingReachesTheLocksAlarmWatch() {
        assertTrue(lock.contains("AlarmSignal.NextChanged("))
    }
}
