// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * r2r-pair-walkthrough F1, the thaw gate (docs/plans/r2r-pair-walkthrough.md): a synchronous binder call to a frozen :link
 * kills it as it thaws (rc4, 16 Nov 2026), while a oneway call queued for it kills nothing. So [LinkClient] makes a
 * synchronous call only once :link has answered a oneway ping within [waitMs]: a frozen process can't answer. An answer
 * stays good for [freshMs]; [reset] after a call failed as dead or frozen. Pure but for the latch.
 */
internal class ThawGate(private val clock: () -> Long, private val waitMs: Long = WAIT_MS, private val freshMs: Long = FRESH_MS) {
    @Volatile private var answeredAt: Long? = null

    /** True once :link answered: [ping] sends a oneway ping whose answer runs the callback it's given (false: not sent). */
    fun open(ping: (answered: () -> Unit) -> Boolean): Boolean {
        val last = answeredAt
        if (last != null && clock() - last in 0 until freshMs) return true
        val latch = CountDownLatch(1)
        if (!ping { latch.countDown() }) return false
        val ok = try { latch.await(waitMs, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { false }
        if (ok) answeredAt = clock()
        return ok
    }

    fun reset() { answeredAt = null }

    companion object {
        const val WAIT_MS = 2_000L
        /** Android freezes a cached process about 10 s after it goes cached; an answer a second old is still a live process. */
        const val FRESH_MS = 1_000L
    }
}
