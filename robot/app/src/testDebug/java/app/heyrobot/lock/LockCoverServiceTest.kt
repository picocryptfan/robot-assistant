// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.lock

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Phone lock's service, run for real as a lock starts: when the cover goes up, and how. The events of a real phone stay in LockCoverWatchTest's source checks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LockCoverServiceTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val service by lazy { Robolectric.buildService(LockAccessibilityService::class.java).create().get() }

    private fun lockOn(): LockEngine.Snapshot {
        ctx.writeLockOnNow("lk_cover")
        return LockEngine.refresh(ctx).also { assertTrue(it.active) }
    }

    @After fun lockOff() {
        ctx.clearLocks()
    }

    private fun started(): Intent? {
        shadowOf(Looper.getMainLooper()).idle()
        return shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
    }

    /** F94: the app under the cover isn't told you left it, so a video doesn't float over in picture-in-picture. */
    @Test fun aLockStartingBringsUpTheCoverAndTheAppBelowIsNotToldYouLeft() {
        service.onEngine(lockOn(), startedNow = true)
        val cover = started()!!
        assertEquals(LockSignals.COVER, cover.component!!.className)
        assertTrue(cover.flags and Intent.FLAG_ACTIVITY_NO_USER_ACTION != 0)
    }

    @Test fun carModeYourCarStartedDuringYourOwnLockBringsUpNoCover() {
        val s = lockOn()
        LockStore.editState(ctx) { it.copy(car = System.currentTimeMillis() - 1000) }
        service.onEngine(LockEngine.refresh(ctx).also { assertTrue(it.active && s.active) }, startedNow = true)
        assertNull(started())
    }

    @Test fun aLockAlreadyOnBringsUpNoCoverOnARefresh() {
        service.onEngine(lockOn(), startedNow = false)
        assertNull(started())
    }
}
