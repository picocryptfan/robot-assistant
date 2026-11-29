// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.assistant.routines.RoutineNotices
import app.heyrobot.assistant.routines.RoutineRunner
import app.heyrobot.core.BriefReminder
import app.heyrobot.core.BriefReminders
import app.heyrobot.core.Moment
import app.heyrobot.core.MomentReminder
import app.heyrobot.core.MomentReminders
import app.heyrobot.core.Routine
import app.heyrobot.core.RoutineOutput
import app.heyrobot.core.RoutineStep
import app.heyrobot.core.RoutineTrigger
import app.heyrobot.core.TriggerKind
import app.heyrobot.core.lock.LockFor
import app.heyrobot.lock.LockEngine
import app.heyrobot.lock.LockStore
import app.heyrobot.lock.PhoneLockNow
import app.heyrobot.lock.clearLocks
import app.heyrobot.lock.writeLockOnNow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * fix-cr-14-rem-6 m07-3: a moment reminder that went off and is still in the shade leaves it while someone else's lock runs
 * (review-lock 10) and is back when the lock ends. The lock starts and ends through LockEngine.refresh, as in :lock.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MomentAfterLockTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val none = emptyMap<String?, String>()

    @After fun lockOff() = ctx.clearLocks()

    /** Robot's moment notices in the shade: tag to words. */
    private fun moments(): Map<String?, String> = nm.activeNotifications.filter { it.id == LockShade.MOMENT_ID }
        .associate { it.tag to it.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString() }

    /** As RoutineHub.momentsStep does it: the reminder leaves moments.json as it goes off, then its notice is posted once. */
    private fun fired(id: String, text: String, moment: Moment = Moment.UNLOCK): MomentReminder {
        val r = MomentReminder(id, text, moment, System.currentTimeMillis())
        val store = RoutineFiles.store(ctx)
        assertNotNull(store.editMoments { MomentReminders.add(it, r) })
        assertNotNull(store.editMoments { l -> MomentReminders.apply(l, MomentReminders.Step(listOf(r), emptyMap())) })
        assertTrue(store.moments().none { it.id == id })
        RoutineNotices.moment(ctx, r)
        assertEquals(text, moments()[MomentReminders.noticeTag(r)])
        return r
    }

    private fun lockStarts(who: LockFor = LockFor.SOMEONE_ELSE, id: String = "lk_moment0") {
        ctx.writeLockOnNow(id, who = who)
        LockEngine.refresh(ctx)
        assertTrue("the lock is on", PhoneLockNow.on(ctx))
    }

    /** The lock's switch turned off: the engine ends it. */
    private fun lockEnds() {
        assertNotNull(LockStore.editLocks(ctx) { f -> f.copy(settings = f.settings.copy(on = false)) })
        LockEngine.refresh(ctx)
        assertFalse("the lock is off", PhoneLockNow.on(ctx))
    }

    /** m07-3: fails on the base: LockShade.hide cancels it as the lock starts, and nothing posts it again when the lock ends. */
    @Test fun aFiredUnlockReminderIsBackAfterSomeoneElsesLock() {
        val r = fired("m-sam01", "call Sam")
        lockStarts()
        assertEquals("off the shade for the other person", none, moments())
        LockEngine.refresh(ctx)
        assertEquals("still off while the lock runs", none, moments())
        lockEnds()
        assertEquals(mapOf<String?, String>(MomentReminders.noticeTag(r) to "call Sam"), moments())
    }

    /** m07-3: fails on the base: two that went off (one in French, at the plug-in) both come back, each under its own tag. */
    @Test fun twoFiredRemindersBothComeBack() {
        val a = fired("m-sam02", "call Sam")
        val b = fired("m-chg03", "apporter le chargeur à l'école", Moment.CHARGING)
        lockStarts()
        assertEquals(none, moments())
        lockEnds()
        assertEquals(mapOf<String?, String>(MomentReminders.noticeTag(a) to "call Sam", MomentReminders.noticeTag(b) to "apporter le chargeur à l'école"), moments())
    }

    /** m07-3, a follow-up: fails on the base: the next lock for someone else takes it off and gives it back again. */
    @Test fun aSecondLockTakesItAndGivesItBackAgain() {
        val r = fired("m-sam04", "call Sam")
        lockStarts(); lockEnds()
        lockStarts(id = "lk_moment1")
        assertEquals(none, moments())
        lockEnds()
        assertEquals(mapOf<String?, String>(MomentReminders.noticeTag(r) to "call Sam"), moments())
    }

    /** m07-3 guard, passes on the base: one you'd already swiped away or opened isn't brought back by the lock's end. */
    @Test fun oneYouAlreadyDismissedStaysGone() {
        val r = fired("m-sam05", "call Sam")
        nm.cancel(MomentReminders.noticeTag(r), LockShade.MOMENT_ID)
        lockStarts(); lockEnds()
        assertEquals(none, moments())
    }

    /** m07-3 guard, passes on the base: your own lock leaves it in the shade, during and after. */
    @Test fun yourOwnLockLeavesItUp() {
        val r = fired("m-sam06", "call Sam")
        lockStarts(LockFor.ME)
        assertEquals(mapOf<String?, String>(MomentReminders.noticeTag(r) to "call Sam"), moments())
        lockEnds()
        assertEquals(mapOf<String?, String>(MomentReminders.noticeTag(r) to "call Sam"), moments())
    }

    /**
     * fix-cr-14-rem-6-b break 1 beside a moment: fails on ff3624465 for the quiet run's reminder only (its notice is cancelled
     * and not owed); the moment notice coming back is the guard and passes there.
     */
    @Test fun aMomentAndAQuietRunsReminderBothOutlastTheLock() {
        val r = fired("m-sam07", "call Sam")
        val store = RoutineFiles.store(ctx)
        assertTrue(store.editReminders { it + BriefReminder("bring the charger", LocalDate.now()) } != null)
        RoutineRunner.run(ctx, Routine("r-quiet7", "Morning", RoutineTrigger.Asked, listOf(RoutineStep.Reminders), created = 1L, output = RoutineOutput.SILENT), TriggerKind.TIME, null)
        lockStarts()
        assertEquals(none, moments())
        lockEnds()
        assertEquals("moment notices still come back", mapOf<String?, String>(MomentReminders.noticeTag(r) to "call Sam"), moments())
        val back = nm.activeNotifications.any { it.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.contains("bring the charger") == true }
        val tomorrow = BriefReminders.due(store.reminders(), LocalDate.now().plusDays(1), ZoneId.systemDefault()).any { it.text == "bring the charger" }
        assertTrue("break 1: neither back ($back) nor due tomorrow ($tomorrow)", back || tomorrow)
    }
}
