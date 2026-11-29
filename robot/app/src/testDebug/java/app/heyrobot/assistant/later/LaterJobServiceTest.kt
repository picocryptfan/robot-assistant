// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.later

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.SECONDS

// The job's stop (review-signal-later-b 3): each start has its own flag, so a stop reaches the start it was for, and a
// new start never un-stops an old thread still running.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LaterJobServiceTest {
    private val saved = LaterJobService.runner

    @After fun restore() {
        LaterJobService.runner = saved
        LaterJobService.fresh = savedFresh
        LaterJobService.kept = false
    }

    private val savedFresh = LaterJobService.fresh

    // fix-143-lows (review-fix-142-lows-b L1): a question kept during a run gets a fresh job, not the 10-minute backoff.
    @Test fun aKeptQuestionGetsAFreshJob() {
        val fresh = LinkedBlockingQueue<Unit>()
        LaterJobService.fresh = { fresh.put(Unit); true }
        LaterJobService.runner = { _, _, _, _ -> LaterJobService.kept = true; false }
        val finished = LinkedBlockingQueue<Boolean>()
        assertTrue(Robolectric.setupService(LaterJobService::class.java).start(null) { finished.put(it) })
        assertEquals(false, finished.poll(5, SECONDS))
        assertEquals(Unit, fresh.poll(5, SECONDS))
        assertFalse(LaterJobService.kept)
    }

    // fix-143-lows-b (review-fix-143-lows nit): a run that asks to run again clears kept and leaves it to the backoff job.
    @Test fun aKeptQuestionInARunThatRunsAgainGetsNoFreshJob() {
        val fresh = LinkedBlockingQueue<Unit>()
        LaterJobService.fresh = { fresh.put(Unit); true }
        LaterJobService.runner = { _, _, _, _ -> LaterJobService.kept = true; true }
        val finished = LinkedBlockingQueue<Boolean>()
        assertTrue(Robolectric.setupService(LaterJobService::class.java).start(null) { finished.put(it) })
        assertEquals(true, finished.poll(5, SECONDS))
        synchronized(LaterJobService.ends) {}
        assertFalse(LaterJobService.kept)
        assertTrue(fresh.isEmpty())
    }

    // fix-143-lows: a stopped run clears kept too, and leaves the rest to Android's own reschedule.
    @Test fun aStoppedRunClearsKept() {
        val fresh = LinkedBlockingQueue<Unit>()
        LaterJobService.fresh = { fresh.put(Unit); true }
        val go = CountDownLatch(1)
        val began = CountDownLatch(1)
        LaterJobService.runner = { _, _, _, _ -> LaterJobService.kept = true; began.countDown(); go.await(5, SECONDS); false }
        val finished = LinkedBlockingQueue<Boolean>()
        val s = Robolectric.setupService(LaterJobService::class.java)
        assertTrue(s.start(null) { finished.put(it) })
        assertTrue(began.await(5, SECONDS))
        s.stopNow()
        go.countDown()
        assertEquals(false, finished.poll(5, SECONDS))
        synchronized(LaterJobService.ends) {}
        assertFalse(LaterJobService.kept)
        assertTrue(fresh.isEmpty())
    }

    @Test fun aStopReachesOnlyItsOwnStart() {
        val stops = LinkedBlockingQueue<() -> Boolean>()
        val go = CountDownLatch(1)
        LaterJobService.runner = { _, _, _, stopped -> stops.put(stopped); go.await(5, SECONDS); true }
        val finished = LinkedBlockingQueue<Boolean>()
        val s = Robolectric.setupService(LaterJobService::class.java)
        assertTrue(s.start(null) { finished.put(it) })
        val first = stops.poll(5, SECONDS)!!
        s.stopNow()
        assertTrue(s.start(null) { finished.put(it) })
        val second = stops.poll(5, SECONDS)!!
        assertTrue(first())
        assertFalse(second())
        go.countDown()
        // The stopped one doesn't ask to run again; the running one does.
        assertEquals(setOf(false, true), setOf(finished.poll(5, SECONDS), finished.poll(5, SECONDS)))
    }

    // review-fix-later-job-fire-b M1: after an unlock replace, the run finds only the VPN and sets the retry; Wi-Fi joining
    // within the minute must still replace it, so a start clears the gap.
    @Test fun aStartEndsTheReplaceGap() {
        LaterJobService.runner = { _, _, _, _ -> false }
        SignalLater.lastReplace = System.currentTimeMillis()
        val finished = LinkedBlockingQueue<Boolean>()
        assertTrue(Robolectric.setupService(LaterJobService::class.java).start(null) { finished.put(it) })
        assertEquals(0L, SignalLater.lastReplace)
        assertEquals(false, finished.poll(5, SECONDS))
    }
}
