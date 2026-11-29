// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.routines

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.OwnTimer
import app.heyrobot.core.OwnTimers
import app.heyrobot.core.TimerCommand
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.TimerStrings
import app.heyrobot.sys.OwnTimerRing
import app.heyrobot.sys.OwnTimerStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/**
 * fix-cr-14-rem-2 item 1 (m05-2, m15-3): "cancel all my timers" while one of Robot's own timers rings. On the base the
 * words become Stop(""), so only the ringing eggs timer is silenced ("Timer stopped.") and pasta and rice stay set and
 * ring later. Here eggs really rings (OwnTimerRing.onFire), and the outcome is read from the store, the alarm and the
 * notifications, then from the follow-up "how long is left on my timers".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OwnTimerCancelAllTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val en = Langs.of(Lang.EN)

    @Before fun on() {
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        OwnTimerStore.setOn(ctx, true)
    }

    /** Eggs (1 minute) has just rung; pasta (20 minutes) and rice (25 minutes) still run. */
    private fun eggsRings() {
        val now = System.currentTimeMillis()
        OwnTimerStore.update(ctx, now) { listOf(OwnTimer(1, "eggs", 60, now - 65_000), OwnTimer(2, "pasta", 1200, now), OwnTimer(3, "rice", 1500, now)) }
        OwnTimerRing.onFire(ctx, now)
        val l = OwnTimerStore.load(ctx)
        assertEquals(listOf("eggs"), OwnTimers.ringing(l, now).map { it.name })
        assertEquals(listOf("pasta", "rice"), OwnTimers.running(l, now).map { it.name })
    }

    private fun cancelsEveryOne(said: String) {
        eggsRings()
        val c = requireNotNull(OwnTimerPanel.route(ctx, said)) { said }
        val reply = OwnTimerPanel.answer(ctx, c) { false }
        val now = System.currentTimeMillis()
        val l = OwnTimerStore.load(ctx)
        assertEquals(said, emptyList<String>(), OwnTimers.ringing(l, now).map { it.name })
        assertEquals("$said: still set to ring later", emptyList<String>(), OwnTimers.running(l, now).map { it.name })
        assertTrue("$said: an alarm is still set for a cancelled timer", shadowOf(ctx.getSystemService(AlarmManager::class.java)).scheduledAlarms.isEmpty())
        assertEquals("$said: a ring is still shown", 0, shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications.size)
        assertEquals(said, TimerStrings.cancelledAll().render(en), reply.render(en))
        // The follow-up "how long is left on my timers" finds none.
        assertEquals(said, TimerStrings.none().render(en), OwnTimerPanel.answer(ctx, TimerCommand.Left("", false)) { false }.render(en))
    }

    @Test fun inEnglish() {
        for (s in listOf("cancel all my timers", "Hey Robot, cancel all of my timers please", "stop all timers")) cancelsEveryOne(s)
    }

    @Test fun inFrench() {
        for (s in listOf("annule toutes mes minuteries", "Annule toutes les minuteries.", "arrête toutes les minuteries")) cancelsEveryOne(s)
    }
}
