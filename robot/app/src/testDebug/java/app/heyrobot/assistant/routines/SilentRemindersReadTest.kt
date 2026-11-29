// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.routines

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.BriefItem
import app.heyrobot.core.BriefReminder
import app.heyrobot.core.BriefReminders
import app.heyrobot.core.BriefRoutine
import app.heyrobot.core.Routine
import app.heyrobot.core.RoutineOutput
import app.heyrobot.core.RoutineStep
import app.heyrobot.core.RoutineTrigger
import app.heyrobot.core.TriggerKind
import app.heyrobot.core.lock.LockFile
import app.heyrobot.core.lock.LockFor
import app.heyrobot.core.lock.LockSettings
import app.heyrobot.lock.LockEngine
import app.heyrobot.lock.LockStore
import app.heyrobot.lock.PhoneLockNow
import app.heyrobot.lock.clearLocks
import app.heyrobot.lock.writeLockOnNow
import app.heyrobot.sys.LockShade
import app.heyrobot.sys.RoutineFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * fix-cr-14-rem-6 m05-1: a routine set to "Don't speak (notification only)" shows its reminders in its notice, and that
 * counts as read, as the panel's shown brief does: the next morning's brief doesn't bring them back. Run for real through
 * RoutineRunner.run; the outcome read is the reminders file (what tomorrow's brief reads) and the notice itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SilentRemindersReadTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val store get() = RoutineFiles.store(ctx)
    private val zone = ZoneId.systemDefault()
    private val today get() = LocalDate.now(zone)

    /** Every word of Robot's notices in the shade. */
    private fun shown(): String = shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications.joinToString(" | ") { n ->
        listOfNotNull(n.extras.getCharSequence(Notification.EXTRA_TEXT), n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)).joinToString(" ")
    }
    private fun remind(text: String, day: LocalDate = today) = assertTrue(store.editReminders { it + BriefReminder(text, day) } != null)
    /** What the brief of [day] would read. */
    private fun waiting(day: LocalDate): List<String> = BriefReminders.due(store.reminders(), day, zone).map { it.text }
    private fun quiet(vararg steps: RoutineStep) = Routine("r-quiet1", "Morning", RoutineTrigger.Asked, steps.toList(), created = 1L, output = RoutineOutput.SILENT)

    /** m05-1: fails on the base: a run without a session ends with RoutineNotices.silent only, and nothing marks the reminder read. */
    @Test fun aNotificationOnlyRemindersStepIsntRepeatedTomorrow() {
        remind("bring the charger")
        RoutineRunner.run(ctx, quiet(RoutineStep.Reminders), TriggerKind.TIME, null)
        assertTrue(shown(), shown().contains("bring the charger"))
        assertEquals("tomorrow", emptyList<String>(), waiting(today.plusDays(1)))
        assertEquals("the day after", emptyList<String>(), waiting(today.plusDays(2)))
    }

    /** m05-1: fails on the base: the brief step's reminders part goes into the same notice through say(), and stays unread. */
    @Test fun aNotificationOnlyBriefDoesntRepeatItsRemindersTomorrow() {
        store.editSettings { s -> s.copy(briefItems = s.briefItems.filter { it == BriefItem.GREETING } + BriefItem.REMINDERS) }
        remind("rapporter les livres à la bibliothèque")
        RoutineRunner.run(ctx, BriefRoutine.of(store.settings()).copy(output = RoutineOutput.SILENT), TriggerKind.TIME, null)
        assertTrue(shown(), shown().contains("bibliothèque"))
        assertEquals(emptyList<String>(), waiting(today.plusDays(1)))
    }

    /** m05-1: fails on the base: one from three days ago that no brief ever said is shown, and still comes back tomorrow. */
    @Test fun anOldUnreadReminderShownInTheNoticeIsDoneWith() {
        remind("call the garage", today.minusDays(3))
        RoutineRunner.run(ctx, quiet(RoutineStep.Reminders), TriggerKind.TIME, null)
        assertTrue(shown(), shown().contains("call the garage"))
        assertEquals(emptyList<String>(), waiting(today.plusDays(1)))
    }

    /** m05-1: next week's reminder isn't shown today, so it waits for its day; fails on the base only because today's, shown, waits with it. */
    @Test fun aReminderForNextWeekStillWaitsForItsDay() {
        remind("bring the charger")
        remind("renew the passport", today.plusDays(7))
        RoutineRunner.run(ctx, quiet(RoutineStep.Reminders), TriggerKind.TIME, null)
        assertFalse(shown(), shown().contains("passport"))
        assertEquals(listOf("renew the passport"), waiting(today.plusDays(7)))
    }

    /** m05-1 guard, passes on the base: a quiet routine that shows no reminders marks none read. */
    @Test fun aQuietRoutineWithoutRemindersLeavesThemWaiting() {
        remind("bring the charger")
        RoutineRunner.run(ctx, quiet(RoutineStep.Say("Good morning")), TriggerKind.TIME, null)
        assertTrue(shown(), shown().contains("Good morning"))
        assertEquals(listOf("bring the charger"), waiting(today.plusDays(1)))
    }

    /**
     * m05-1: locked, the step waits for the unlock and shows nothing, so nothing is read yet (passes on the base); after the
     * unlock the resumed run shows it in a notice, and only then is it read (fails on the base: run(resumed) takes the same path).
     */
    @Test fun heldForTheUnlockItsReadOnlyOnceShown() {
        remind("bring the charger")
        val r = quiet(RoutineStep.Reminders)
        val keyguard = shadowOf(ctx.getSystemService(KeyguardManager::class.java))
        keyguard.setKeyguardLocked(true)
        keyguard.setIsDeviceLocked(true)
        RoutineRunner.run(ctx, r, TriggerKind.TIME, null)
        assertFalse(shown(), shown().contains("bring the charger"))
        assertEquals(listOf("bring the charger"), waiting(today.plusDays(1)))
        keyguard.setKeyguardLocked(false)
        keyguard.setIsDeviceLocked(false)
        RoutineRunner.run(ctx, r, TriggerKind.TIME, null, steps = listOf(RoutineStep.Reminders), resumed = true)
        assertTrue(shown(), shown().contains("bring the charger"))
        assertEquals(emptyList<String>(), waiting(today.plusDays(1)))
    }

    // fix-cr-14-rem-6-b: a reminder the quiet notice showed (so read) and a lock for someone else then took off the shade.
    @After fun lockOff() = ctx.clearLocks()

    /** Robot's notices in the shade now: one cancelled is gone. */
    private fun inShade(): String = ctx.getSystemService(NotificationManager::class.java).activeNotifications.joinToString(" | ") { n ->
        listOfNotNull(n.notification.extras.getCharSequence(Notification.EXTRA_TEXT), n.notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)).joinToString(" ")
    }

    /** A quiet run shows [text] in its notice, which marks it read (m05-1): the Reminders step, or in French the brief's part. */
    private fun shownAndRead(text: String, french: Boolean) {
        remind(text)
        if (french) {
            store.editSettings { s -> s.copy(briefItems = s.briefItems.filter { it == BriefItem.GREETING } + BriefItem.REMINDERS) }
            RoutineRunner.run(ctx, BriefRoutine.of(store.settings()).copy(output = RoutineOutput.SILENT), TriggerKind.TIME, null)
        } else RoutineRunner.run(ctx, quiet(RoutineStep.Reminders), TriggerKind.TIME, null)
        assertTrue("setup: shown first: ${inShade()}", inShade().contains(text))
        assertEquals("setup: read once shown (m05-1)", emptyList<String>(), waiting(today.plusDays(1)))
    }

    private fun lockByScheduleStarts(who: LockFor = LockFor.SOMEONE_ELSE) {
        ctx.writeLockOnNow("lk_quiet0", who = who)
        LockEngine.refresh(ctx)
        assertTrue("setup: the lock is on", PhoneLockNow.on(ctx))
    }

    /** As LockAlarmReceiver's ACTION_START_VOICE: a lock by voice for an hour, no lock of its own in the file. */
    private fun lockByVoiceStarts() {
        assertNotNull(LockStore.editLocks(ctx) { LockFile(LockSettings(on = true, forWho = LockFor.SOMEONE_ELSE)) })
        LockEngine.refresh(ctx, voiceEnd = System.currentTimeMillis() + 3_600_000)
        assertTrue("setup: the lock by voice is on", PhoneLockNow.on(ctx))
    }

    /** The lock's switch turned off. */
    private fun lockEndsByHand() {
        assertNotNull(LockStore.editLocks(ctx) { f -> f.copy(settings = f.settings.copy(on = false)) })
        LockEngine.refresh(ctx)
        assertFalse("setup: the lock is off", PhoneLockNow.on(ctx))
    }

    /** Its end comes: the active lock's end moved into the past, then the refresh its end alarm brings. */
    private fun lockEndsBySchedule() {
        val past = System.currentTimeMillis() - 1_000
        LockStore.editState(ctx) { st -> st.copy(active = st.active.map { it.copy(end = past, endElapsed = null) }) }
        LockEngine.refresh(ctx)
        assertFalse("setup: the lock ended at its time", PhoneLockNow.on(ctx))
    }

    /** Break 1's outcome: back in the shade, or still waiting for tomorrow's brief; never neither. */
    private fun notLost(text: String) {
        val back = inShade().contains(text)
        val tomorrow = waiting(today.plusDays(1)).contains(text)
        assertTrue("break 1: off the shade by the lock and read, yet neither back ($back) nor due tomorrow ($tomorrow)", back || tomorrow)
    }

    /** Break 1: fails on ff3624465: LockShade.hide cancels the quiet notice (SILENT_BASE slots) and owes only moment notices. */
    @Test fun aShownReminderTakenOffByALockByScheduleIsntLost() {
        shownAndRead("bring the charger", french = false)
        lockByScheduleStarts()
        assertFalse("off the shade for the other person", inShade().contains("bring the charger"))
        lockEndsByHand()
        notLost("bring the charger")
    }

    /** Break 1, French: fails on ff3624465 as above; the brief's reminders part in the notice. */
    @Test fun unRappelMontreEtRetireParUnVerrouillageNestPasPerdu() {
        shownAndRead("apporter le chargeur à l'école", french = true)
        lockByScheduleStarts()
        assertFalse(inShade().contains("chargeur"))
        lockEndsByHand()
        notLost("apporter le chargeur à l'école")
    }

    /** Break 1, a lock by voice that ends at its time: fails on ff3624465 as above. */
    @Test fun aShownReminderTakenOffByALockByVoiceIsntLostWhenItEnds() {
        shownAndRead("bring the charger", french = false)
        lockByVoiceStarts()
        assertFalse(inShade().contains("bring the charger"))
        lockEndsBySchedule()
        notLost("bring the charger")
    }

    /** Break 1, French, a lock by voice turned off by hand: fails on ff3624465 as above. */
    @Test fun unRappelRetireParUnVerrouillageVocalNestPasPerdu() {
        shownAndRead("rapporter les livres à la bibliothèque", french = true)
        lockByVoiceStarts()
        assertFalse(inShade().contains("bibliothèque"))
        lockEndsByHand()
        notLost("rapporter les livres à la bibliothèque")
    }

    /** Break 1 guard, passes on ff3624465: your own lock leaves the notice up, and what it showed stays read. */
    @Test fun yourOwnLockLeavesAShownReminderUpAndRead() {
        shownAndRead("bring the charger", french = false)
        lockByScheduleStarts(LockFor.ME)
        assertTrue(inShade().contains("bring the charger"))
        lockEndsByHand()
        assertTrue(inShade().contains("bring the charger"))
        assertEquals(emptyList<String>(), waiting(today.plusDays(1)))
    }

    /** Break 1 guard, passes on ff3624465: a notice you swiped away before the lock was seen: it stays read and gone. */
    @Test fun aNoticeYouSwipedBeforeTheLockStaysReadAndGone() {
        shownAndRead("bring the charger", french = false)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        for (id in LockShade.SILENT_BASE until LockShade.SILENT_BASE + LockShade.SILENT_SLOTS) nm.cancel(id)
        lockByScheduleStarts()
        lockEndsByHand()
        assertFalse(inShade().contains("bring the charger"))
        assertEquals(emptyList<String>(), waiting(today.plusDays(1)))
    }

    /**
     * Break 3: fails on ff3624465: someone else's lock starts while the brief reads the calendar ([MidRunLock]), so
     * RoutineNotices.notify drops the notice, and remindersSaid marks the reminder read anyway. A "setup:" failure means the
     * hook didn't fire, not the break.
     */
    @Test fun aLockStartingMidRunLeavesTheReminderUnread() {
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.READ_CALENDAR)
        Robolectric.buildContentProvider(MidRunLock::class.java).create(CalendarContract.AUTHORITY)
        MidRunLock.queried = false
        store.editSettings { s -> s.copy(briefItems = s.briefItems.filter { it == BriefItem.GREETING } + BriefItem.CALENDAR + BriefItem.REMINDERS) }
        remind("bring the charger")
        RoutineRunner.run(ctx, BriefRoutine.of(store.settings()).copy(output = RoutineOutput.SILENT), TriggerKind.TIME, null)
        assertTrue("setup: the brief read the calendar (${MidRunLock.queried}) and the lock started then", MidRunLock.queried && PhoneLockNow.someoneElse(ctx))
        assertFalse("nothing in the shade for the other person", inShade().contains("bring the charger"))
        assertEquals("break 3: no notice posted, yet marked read", listOf("bring the charger"), waiting(today.plusDays(1)))
        lockEndsByHand()
        notLost("bring the charger")
    }
}

/** Break 3's moment: the brief's calendar read, where a lock for someone else starts, mid-run. */
class MidRunLock : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        if (!queried) {
            queried = true
            ctx.writeLockOnNow("lk_midrun", who = LockFor.SOMEONE_ELSE)
            LockEngine.refresh(ctx)
        }
        return MatrixCursor(projection?.let { p -> Array(p.size) { p[it] } } ?: arrayOf("_id"))
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object { @Volatile var queried = false }
}
