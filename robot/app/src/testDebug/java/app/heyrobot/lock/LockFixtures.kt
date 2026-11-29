package app.heyrobot.lock

import android.app.Application
import android.content.Context
import android.os.Looper
import app.heyrobot.core.TimeWindow
import app.heyrobot.core.lock.LockExtras
import app.heyrobot.core.lock.LockFile
import app.heyrobot.core.lock.LockFor
import app.heyrobot.core.lock.LockRule
import app.heyrobot.core.lock.LockSettings
import app.heyrobot.core.lock.PhoneLock
import org.junit.Assert.assertNotNull
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * Phone lock on, with one Time of day lock open now (an hour either side, every day). Only the lock file is written:
 * each caller refreshes the engine, connects the service or settles in its own order.
 */
internal fun Context.writeLockOnNow(id: String, name: String = "Homework", who: LockFor = LockFor.ME, extras: LockExtras = LockExtras.NONE) {
    val now = LocalTime.now().truncatedTo(ChronoUnit.MINUTES)
    val lock = PhoneLock(id, name, LockRule.Time(TimeWindow(now.minusHours(1), now.plusHours(1)), DayOfWeek.entries.toSet()), extras = extras)
    assertNotNull(LockStore.editLocks(this) { LockFile(LockSettings(on = true, forWho = who), listOf(lock)) })
}

/** The lock's state and locks files gone, and the engine worked out again without them. */
internal fun Context.clearLocks() {
    File(LockStore.dir(this), LockStore.STATE).delete()
    File(LockStore.dir(this), LockStore.LOCKS).delete()
    LockEngine.refresh(this)
}

/** The lock's own worker threads. */
internal val LOCK_THREADS = setOf("robot-lock", "robot-lock-front")

/** What is posted to the main looper, run. */
internal fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

/** Up to 5 seconds for the named lock threads to end. */
internal fun waitForLockThreads(names: Set<String> = LOCK_THREADS) {
    val until = System.currentTimeMillis() + 5_000
    while (Thread.getAllStackTraces().keys.any { it.name in names && it.isAlive } && System.currentTimeMillis() < until) Thread.sleep(20)
}

/** Broadcasts delivered, the lock threads done, and what they posted run: three rounds, then the main looper once more. */
internal fun settleLock(names: Set<String> = LOCK_THREADS) {
    repeat(3) {
        idleMain()
        waitForLockThreads(names)
    }
    idleMain()
}

/** The cover was started since the last look (the started activities are drained). */
internal fun Application.coverStarted(): Boolean {
    var cover = false
    while (true) {
        val i = shadowOf(this).nextStartedActivity ?: break
        if (i.component?.className == LockSignals.COVER) cover = true
    }
    return cover
}
