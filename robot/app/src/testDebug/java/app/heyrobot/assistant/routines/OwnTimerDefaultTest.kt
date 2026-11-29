// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.routines

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.core.Card
import app.heyrobot.core.Executed
import app.heyrobot.core.RoutineCommand
import app.heyrobot.core.RoutineStep
import app.heyrobot.core.TimerCommand
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.lock.LockSignals
import app.heyrobot.sys.AppPages
import app.heyrobot.sys.OwnTimerRing
import app.heyrobot.sys.OwnTimerStore
import app.heyrobot.sys.RobotTimers
import app.heyrobot.sys.TodaySource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZonedDateTime

/**
 * timers-default-143 (question 129): Robot's own timers on by default, from your side. A fresh install sets Robot's own timer
 * (asking once first while Robot's notifications are off); a no gives the clock app's timer then and after; a switch set off
 * by hand stays off after the update; one timer each time, never Robot's and the clock's both.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OwnTimerDefaultTest {
    // The panel's routines read VoiceHub.app, set once for the whole run: the test uses the same one.
    private val ctx: Context get() = VoiceHub.app

    private class Fake(val lang: Lang, val taps: Boolean = true, override val locked: Boolean = false) : PanelRoutines.Host {
        override val speak = true
        override val handsFree = false
        var text = ""
        var asked = 0
        val sent = ArrayList<Intent>()
        override fun text(replyId: String, text: String) { this.text = text }
        override fun append(replyId: String, text: String) = Unit
        override fun say(sentence: String, personal: Boolean) = Unit
        override suspend fun ask(replyId: String, card: Card, tapOnly: String?): Boolean { asked++; return taps }
        override fun show(replyId: String, card: Card) = Unit
        override suspend fun tool(replyId: String, step: RoutineStep.Tool): Executed? = null
        override fun finish(replyId: String) = Unit
        override fun quoted(replyId: String) = Unit
        override suspend fun leave() = Unit
        override fun launch(intent: Intent): Boolean { sent += intent; return true }
        override fun langs(said: String?, router: Lang?): Langs = Langs.of(lang)
        fun clockTimers() = sent.count { it.action == AlarmClock.ACTION_SET_TIMER }
        fun permissionPages() = sent.count { it.getStringExtra(AppPages.EXTRA) == AppPages.PERMISSIONS }
    }

    private class Words(val lang: Lang, val set10: String, val set5: String, val left: String, val cancel: String)
    private val words = listOf(
        Words(Lang.EN, "set a timer for 10 minutes", "set a timer for 5 minutes", "how long is left?", "cancel the timer"),
        Words(Lang.FR, "mets une minuterie de 10 minutes", "mets une minuterie de 5 minutes", "il reste combien de temps ?", "annule la minuterie"),
    )

    @Before fun fresh() {
        VoiceHub.init(ApplicationProvider.getApplicationContext())
        val app = ApplicationInfo().apply { packageName = "com.example.clock" }
        val info = ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = app.packageName; name = "SetTimer"; applicationInfo = app } }
        shadowOf(ctx.packageManager).addResolveInfoForIntent(Intent(AlarmClock.ACTION_SET_TIMER), info)
    }

    private fun reset(notifications: Boolean) {
        File(ctx.filesDir, "own_timers_settings.json").delete()
        OwnTimerStore.update(ctx) { emptyList() }
        RobotTimers.clear(ctx)
        if (notifications) shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        else shadowOf(ctx as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** [q] as the panel takes it: routed, then handled; null when routines don't take it (the model's turn: the clock app's). */
    private fun say(q: String, host: Fake): RoutineCommand? {
        val c = PanelRoutines.route(q, fromContent = false) ?: return null
        runBlocking { PanelRoutines.handle("reply", c, host, q) }
        return c
    }

    @Test fun aFreshInstallSetsRobotsOwnTimerAndItCanBeAskedAboutAndCancelled() = words.forEach { w ->
        reset(notifications = true)
        val host = Fake(w.lang)
        val c = say(w.set10, host)
        assertTrue("${w.set10}: $c", (c as? RoutineCommand.Timer)?.ask is TimerCommand.Set)
        assertEquals(w.set10, 0, host.asked)
        assertEquals(w.set10, listOf(600L), OwnTimerStore.load(ctx).map { it.seconds })
        assertEquals("never twice: ${w.set10}", 0, host.clockTimers())
        val left = say(w.left, host)
        assertTrue("${w.left}: $left", (left as? RoutineCommand.Timer)?.ask is TimerCommand.Left)
        assertTrue("${w.left}: ${host.text}", host.text.contains("10"))
        val cancel = say(w.cancel, host)
        assertTrue("${w.cancel}: $cancel", (cancel as? RoutineCommand.Timer)?.ask is TimerCommand.Cancel)
        assertTrue(w.cancel, OwnTimerStore.load(ctx).isEmpty())
        assertEquals(0, host.clockTimers())
    }

    // timers-default-143-c: Allow with no grant yet: the clock app's timer at once, while Robot is in front, then Robot's
    // permission page; once they're allowed the next timer is Robot's own (the expectation 700ce448b had, put back).
    @Test fun notificationsOffItAsksOnceThenTheNextTimerIsRobotsOwn() = words.forEach { w ->
        reset(notifications = false)
        val host = Fake(w.lang, taps = true)
        say(w.set10, host)
        assertEquals(w.set10, 1, host.asked)
        assertEquals("never twice: ${w.set10}", 1, host.clockTimers())
        assertEquals(w.set10, 600, host.sent.first { it.action == AlarmClock.ACTION_SET_TIMER }.getIntExtra(AlarmClock.EXTRA_LENGTH, 0))
        assertTrue(OwnTimerStore.load(ctx).isEmpty())
        assertEquals(1, host.permissionPages())
        val clockAt = host.sent.indexOfFirst { it.action == AlarmClock.ACTION_SET_TIMER }
        val pageAt = host.sent.indexOfFirst { it.getStringExtra(AppPages.EXTRA) == AppPages.PERMISSIONS }
        assertTrue("the clock app's timer before the page: $clockAt, $pageAt", clockAt < pageAt)
        assertTrue(OwnTimerStore.on(ctx))
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        say(w.set5, host)
        assertEquals("asked once: ${w.set5}", 1, host.asked)
        assertEquals(w.set5, listOf(300L), OwnTimerStore.load(ctx).map { it.seconds })
        assertEquals("never twice: ${w.set5}", 1, host.clockTimers())
        val left = say(w.left, host)
        assertTrue("${w.left}: $left", (left as? RoutineCommand.Timer)?.ask is TimerCommand.Left)
        assertTrue("${w.left}: ${host.text}", host.text.contains("5"))
        assertEquals(w.left, 1, host.clockTimers())
    }

    // timers-default-143-c: nothing is left to hand to the clock app later (a start from the background, MainActivity.onStop,
    // that Android blocks): the clock app's timer is set during the ask, once, with nothing of Robot's own and no mark.
    @Test fun allowWithoutAGrantSetsTheClocksTimerOnceAndLeavesNothingForLater() = words.forEach { w ->
        reset(notifications = false)
        val host = Fake(w.lang, taps = true)
        say(w.set10, host)
        assertEquals("once, during the ask: ${w.set10}", 1, host.clockTimers())
        assertTrue(OwnTimerStore.load(ctx).isEmpty())
        val settings = File(ctx.filesDir, "own_timers_settings.json").readText()
        assertFalse("nothing pending: $settings", settings.contains("pending"))
        say(w.left, host)
        say(w.left, host)
        assertEquals("once: ${w.left}", 1, host.clockTimers())
        assertEquals(1, host.permissionPages())
        // Locked: no page to allow them on, so the clock app's, once, with nothing of Robot's own.
        reset(notifications = false)
        val locked = Fake(w.lang, taps = true, locked = true)
        say(w.set10, locked)
        assertEquals(1, locked.asked)
        assertEquals(0, locked.permissionPages())
        assertEquals("never twice: ${w.set10}", 1, locked.clockTimers())
        assertTrue(OwnTimerStore.load(ctx).isEmpty())
    }

    @Test fun aNoGivesTheClocksTimerThenAndAfterAndNeverAsksAgain() = words.forEach { w ->
        reset(notifications = false)
        val host = Fake(w.lang, taps = false)
        say(w.set10, host)
        assertEquals(w.set10, 1, host.asked)
        assertEquals("never twice: ${w.set10}", 1, host.clockTimers())
        assertTrue(OwnTimerStore.load(ctx).isEmpty())
        assertEquals(0, host.permissionPages())
        assertFalse(OwnTimerStore.on(ctx))
        // Even once notifications are allowed: the clock app's (routines don't take it; the model's set_timer goes there).
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertNull(w.set5, say(w.set5, host))
        assertEquals(1, host.asked)
        assertNull(OwnTimerPanel.forTool(ctx, 300))
        assertTrue(OwnTimerStore.load(ctx).isEmpty())
    }

    @Test fun theUpdateKeepsASwitchSetOffByHandAndTurnsTheOldDefaultOn() = words.forEach { w ->
        reset(notifications = true)
        // 1.4.2's file, written only by the switch: {"on":false} is a hand-set off.
        File(ctx.filesDir, "own_timers_settings.json").writeText("""{"on":false}""")
        assertFalse(OwnTimerStore.on(ctx))
        val host = Fake(w.lang)
        assertNull(w.set10, say(w.set10, host))
        assertNull(OwnTimerPanel.forTool(ctx, 600))
        assertTrue(OwnTimerStore.load(ctx).isEmpty())
        // No file: never set by hand, so the new default.
        File(ctx.filesDir, "own_timers_settings.json").delete()
        assertTrue(OwnTimerStore.on(ctx))
        assertNotNull(w.set10, say(w.set10, host))
        assertEquals(listOf(600L), OwnTimerStore.load(ctx).map { it.seconds })
        assertEquals("never twice", 0, host.clockTimers())
    }

    private fun today() = TodaySource.input(ctx, ZonedDateTime.now()).timers
    private fun redraws() = shadowOf(ctx as Application).broadcastIntents.count { it.component?.className == LockSignals.TODAY_REFRESH }

    /** Today's timer ends are [ends], to 2 s (a read works an end out again from the elapsed clock). */
    private fun assertToday(msg: String, ends: List<Long>) {
        val got = today().sorted()
        assertEquals("$msg: $got", ends.size, got.size)
        ends.sorted().zip(got).forEach { (e, g) -> assertTrue("$msg: $e, $g", kotlin.math.abs(e - g) <= 2_000) }
    }

    // l09-1: "set a timer for 10 minutes" with Robot's own timers (the default): Today and the widget list its end, and the
    // widget redraws at once; cancelled, it's gone. Fails on the base: Today reads only the clock-timer record
    // (today_timers.json), which Robot's own timers never write, and nothing redraws.
    @Test fun anOwnTimerShowsOnTodayUntilItIsCancelled() = words.forEach { w ->
        reset(notifications = true)
        val host = Fake(w.lang)
        val before = redraws()
        say(w.set10, host)
        assertToday(w.set10, OwnTimerStore.load(ctx).map { it.ends })
        assertEquals(w.set10, 1, today().size)
        assertTrue("the widget redraws: ${w.set10}", redraws() > before)
        val set = redraws()
        say(w.cancel, host)
        assertTrue(w.cancel, OwnTimerStore.load(ctx).isEmpty())
        assertToday(w.cancel, emptyList())
        assertTrue("the widget redraws: ${w.cancel}", redraws() > set)
    }

    // l09-1: two timers, 10 and 5 minutes, both on Today; the 5-minute one rings: Today keeps only the 10-minute one, and
    // the widget redraws when it ends. Fails on the base: Today lists neither, and an own timer's end redraws nothing.
    @Test fun twoOwnTimersShowAndOneThatRangIsGone() = words.forEach { w ->
        reset(notifications = true)
        val host = Fake(w.lang)
        say(w.set10, host)
        say(w.set5, host)
        val timers = OwnTimerStore.load(ctx).sortedBy { it.ends }
        assertEquals(w.set5, listOf(300L, 600L), timers.map { it.seconds })
        assertToday(w.set5, timers.map { it.ends })
        val before = redraws()
        OwnTimerRing.onFire(ctx, timers[0].ends + 500)
        assertToday("the 5-minute one rang: ${w.lang}", listOf(timers[1].ends))
        assertTrue("the widget redraws when one ends: ${w.lang}", redraws() > before)
        OwnTimerRing.stop(ctx, setOf(timers[0].id))
    }

    // l09-1: notifications off and Allow tapped: the clock app's timer (OwnTimerPanel.toClock). Today lists it once, never
    // twice. Fails on the base: toClock records it only for "cancel the timer" (RobotTimers.set), never for Today.
    @Test fun aClockAppTimerFromTheAskShowsOnTodayOnce() = words.forEach { w ->
        reset(notifications = false)
        val host = Fake(w.lang, taps = true)
        val at = System.currentTimeMillis()
        say(w.set10, host)
        assertEquals(w.set10, 1, host.clockTimers())
        assertToday(w.set10, listOf(at + 600_000))
    }

    // l09-1: the model's timer tool and a routine's "set a timer" step (StepVoice.timer) take Robot's own timer through
    // forTool: Today lists it too, and the widget redraws. Fails on the base: OwnTimerPanel.set never tells Today.
    @Test fun aTimerFromTheModelOrARoutineStepShowsOnToday() {
        reset(notifications = true)
        val before = redraws()
        assertEquals(true, OwnTimerPanel.forTool(ctx, 300, "pasta")?.first)
        assertToday("forTool", OwnTimerStore.load(ctx).map { it.ends })
        assertEquals(1, today().size)
        assertTrue("the widget redraws", redraws() > before)
    }

    // l09-1: an open Today page reloads when an own timer is set or cancelled (its stamp changes). Fails on the base:
    // stamp() leaves out own_timers.json, so the page keeps its old line (passing here means another file in the stamp moved).
    @Test fun todaysPageSeesAnOwnTimerSetAndCancelled() {
        reset(notifications = true)
        val now = ZonedDateTime.now()
        val before = TodaySource.stamp(ctx, now)
        OwnTimerPanel.forTool(ctx, 600)
        val set = TodaySource.stamp(ctx, now)
        assertNotEquals("set", before, set)
        OwnTimerRing.cancel(ctx, OwnTimerStore.load(ctx).map { it.id }.toSet())
        assertNotEquals("cancelled", set, TodaySource.stamp(ctx, now))
    }
}
