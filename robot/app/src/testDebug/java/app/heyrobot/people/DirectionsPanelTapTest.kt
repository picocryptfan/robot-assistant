// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.people

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.car.CarDirectionsNow
import app.heyrobot.core.car.CarInfo
import app.heyrobot.core.car.CarNotice
import app.heyrobot.sys.HandsFreeFiles
import app.heyrobot.sys.NotificationAccess
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNotificationListenerService

/**
 * fix-car-text-directions: a work profile's notifications are that profile's (M3), and the car screen's ask goes by what
 * NotificationManager shows of Robot's car notice, not by what the listener was told (H1, M1). fix-c: no hint while the
 * listener binds, which is asked at each look; it stays bound while car mode is on; the 15-second check runs on (M1, M2).
 * fix-d: the car notice keeps it bound only in a drive where the Directions panel asked (M1). merge-143-forward-b: the
 * listener's ongoing notices reach the panel only through DirectionsTap's gate, open here as in a drive with the panel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DirectionsPanelTapTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val maps = "org.example.maps"
    private val workUid = 10 * 100_000 + Process.myUid() % 100_000
    private val work: UserHandle = UserHandle.getUserHandleForUid(workUid)

    private val nm: NotificationManager get() = ctx.getSystemService(NotificationManager::class.java)
    private var bound: CheogramListener? = null

    private val watcher: (DirectionsTap.Held?) -> Unit = {}

    /** The gate open as in a drive with the Directions panel: Directions your choice, the car screen watching. */
    @Before fun gateOpen() {
        HandsFreeFiles.store(ctx).editCar { it.copy(settings = it.settings.copy(layout = it.settings.layout.copy(info = CarInfo.DIRECTIONS))) }
        shadowOf(nm).setNotificationListenerAccessGranted(NotificationAccess.component(ctx), true)
        assertTrue(DirectionsTap.watch(ctx, watcher))
        // Each test starts as it did before the gate: access as the test sets it, no rebind asked yet.
        shadowOf(nm).setNotificationListenerAccessGranted(NotificationAccess.component(ctx), false)
        ShadowNotificationListenerService.reset()
    }

    @After fun tearDown() {
        DirectionsTap.unwatch(watcher)
        bound?.let(DirectionsPanelTap::disconnected)
        bound = null
        DirectionsPanelTap.reset()
        nm.cancelAll()
        ShadowNotificationListenerService.reset()
    }

    private fun shadow(l: CheogramListener): ShadowNotificationListenerService = Shadow.extract(l)

    /** The listener bound with [shown] among its notices (Robot's car notice there: Real-time allowed). */
    private fun listener(vararg shown: StatusBarNotification): CheogramListener =
        Robolectric.setupService(CheogramListener::class.java).also { l ->
            shown.forEach { shadow(l).addActiveNotification(it) }
            bound = l
            DirectionsPanelTap.connected(l)
        }

    /** Car mode on: Robot's car notice in NotificationManager; returns it as the listener would get it. */
    private fun carShows(): StatusBarNotification {
        nm.notify(8_410, note(CarNotice.CHANNEL, true, Notification.CATEGORY_SERVICE))
        return nm.activeNotifications.single()
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun note(channel: String, ongoing: Boolean, category: String?, title: String? = null): Notification =
        Notification.Builder(ctx, channel).setSmallIcon(android.R.drawable.sym_def_app_icon).setOngoing(ongoing)
            .setCategory(category).apply { title?.let { setContentTitle(it); setContentText("200 m") } }.build()

    @Suppress("DEPRECATION")
    private fun sbn(pkg: String, id: Int, n: Notification, user: UserHandle = Process.myUserHandle()) =
        StatusBarNotification(pkg, pkg, id, null, if (user == work) workUid else Process.myUid(), 0, 0, n, user, 1_760_191_320_000L)

    private fun carNotice(user: UserHandle = Process.myUserHandle()) =
        sbn(ctx.packageName, 8_410, note(CarNotice.CHANNEL, true, Notification.CATEGORY_SERVICE), user)

    private fun turn(user: UserHandle = Process.myUserHandle()) =
        sbn(maps, 7, note("nav", true, Notification.CATEGORY_NAVIGATION, "Turn left"), user)

    @Test fun aWorkProfilesCarNoticeDoesntStartCarMode() {
        DirectionsPanelTap.posted(ctx, carNotice(work))
        assertFalse(DirectionsPanelTap.heldNow()?.realtime == true)
        DirectionsPanelTap.posted(ctx, carNotice())
        assertTrue(DirectionsPanelTap.heldNow()!!.realtime)
    }

    @Test fun aWorkProfilesMapsAppIsntRead() {
        DirectionsPanelTap.asked(ctx, maps)
        DirectionsPanelTap.posted(ctx, carNotice())
        DirectionsPanelTap.posted(ctx, turn(work))
        assertNull(DirectionsPanelTap.heldNow()!!.line)
        DirectionsPanelTap.posted(ctx, turn())
        assertEquals("Turn left · 200 m", DirectionsPanelTap.heldNow()!!.line)
    }

    @Test fun theAskGoesByNotificationManager() {
        // The listener was told car mode started, but NotificationManager has no car notice (car mode ended with Real-time
        // off, or the notice swiped away): nothing kept, and no "allow Real-time".
        DirectionsPanelTap.asked(ctx, maps)
        DirectionsPanelTap.posted(ctx, carNotice())
        DirectionsPanelTap.posted(ctx, turn())
        assertEquals(CarDirectionsNow(realtime = true, line = null), DirectionsPanelTap.asked(ctx, maps))
        assertEquals(CarDirectionsNow(), DirectionsPanelTap.heldNow())
        // The car notice shows, and the listener can't see it (none bound here, as with Real-time off): the panel says how.
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.notify(8_410, note(CarNotice.CHANNEL, true, Notification.CATEGORY_SERVICE))
        assertEquals(CarDirectionsNow(realtime = false, line = null), DirectionsPanelTap.asked(ctx, maps))
        nm.cancelAll()
    }

    /** merge-143-forward-b: nobody watching, so neither the listener's posts nor the panel's own look hand it a notice. */
    @Test fun withTheGateShutThePanelGetsNothing() {
        DirectionsTap.unwatch(watcher)
        val car = carShows()
        val l = listener(car, turn())
        l.onNotificationPosted(car)
        l.onNotificationPosted(turn())
        assertNull(DirectionsPanelTap.asked(ctx, maps).line)
        assertNull(DirectionsPanelTap.heldNow()?.line)
    }

    @Test fun whileTheListenerBindsThePanelWaitsAndAndroidIsAskedEachCheck() {
        shadowOf(nm).setNotificationListenerAccessGranted(NotificationAccess.component(ctx), true)
        val car = carShows()
        // Car mode just started, the listener unbound since the last drive: no "allow Real-time" while it binds.
        assertEquals(CarDirectionsNow(realtime = true, line = null), DirectionsPanelTap.asked(ctx, maps))
        assertEquals(1, ShadowNotificationListenerService.getRebindRequestCount())
        DirectionsPanelTap.asked(ctx, maps)
        assertEquals(1, ShadowNotificationListenerService.getRebindRequestCount())
        // Still not bound at the next check: asked again (each check, not once a screen).
        idle(15_000)
        assertEquals(2, ShadowNotificationListenerService.getRebindRequestCount())
        // Bound, Real-time allowed: the turn shows.
        listener(car, turn())
        assertEquals(CarDirectionsNow(realtime = true, line = "Turn left · 200 m"), DirectionsPanelTap.asked(ctx, maps))
    }

    @Test fun allowingRealtimeMidDriveWorksWithoutARestart() {
        val car = carShows()
        // Bound, Real-time off: it can't see the car notice, so the panel says how, and the listener stays bound.
        val l = listener()
        assertEquals(CarDirectionsNow(realtime = false, line = null), DirectionsPanelTap.asked(ctx, maps))
        assertTrue(DirectionsPanelTap.carOn)
        // Real-time allowed mid-drive: Android sends no posts; the next look finds the notice and the turn.
        shadow(l).addActiveNotification(car)
        shadow(l).addActiveNotification(turn())
        assertEquals(CarDirectionsNow(realtime = true, line = "Turn left · 200 m"), DirectionsPanelTap.asked(ctx, maps))
    }

    @Test fun theCheckRunsEvery15SecondsUntilCarModeEnds() {
        val car = carShows()
        val nav = turn()
        val l = listener(car, nav)
        assertEquals("Turn left · 200 m", DirectionsPanelTap.asked(ctx, maps).line)
        idle(15_000)
        assertEquals("Turn left · 200 m", DirectionsPanelTap.heldNow()!!.line)
        // Real-time turned off with Directions off screen (no asks): no removal arrives; the next check drops the turn.
        l.cancelNotification(car.key)
        l.cancelNotification(nav.key)
        idle(15_000)
        assertEquals(CarDirectionsNow(), DirectionsPanelTap.heldNow())
        // Car mode ended: no check left pending.
        nm.cancelAll()
        idle(15_000)
        assertEquals(Duration.ZERO, shadowOf(Looper.getMainLooper()).nextScheduledTaskTime)
    }

    /**
     * fix-cr-14c-car (c14c-B1): large panel on the media player, bottom panel left on Media, so the bottom slot reads as
     * Directions (CarLayout.infoNow) while the gate's test (DirectionsTap.on, car.json's stored info) says no and refuses the
     * watch. The stand-in shows your places only: the panel's ask gets no Real-time hint and keeps no bind. Fails on
     * 4a1a9d979: the ask answers realtime = false (the hint, a promise nothing keeps) and carOn holds the listener.
     */
    @Test fun directionsStandingInForMediaNeitherHintsNorKeepsTheListener() {
        val stand = app.heyrobot.core.car.CarLayout(large = app.heyrobot.core.car.CarLarge.MEDIA, info = CarInfo.MEDIA)
        HandsFreeFiles.store(ctx).editCar { it.copy(settings = it.settings.copy(layout = stand)) }
        assertEquals(CarInfo.DIRECTIONS, stand.slotNow(false, false, false))
        assertFalse(DirectionsTap.on(ctx))
        DirectionsTap.unwatch(watcher)
        assertFalse("the gate refuses the watch", DirectionsTap.watch(ctx, watcher))
        carShows()
        // Bound, Real-time off (it can't see the car notice): with Directions your choice, this is when the panel says how.
        listener()
        val now = DirectionsPanelTap.asked(ctx, maps)
        assertTrue("no Real-time hint for a stand-in", now.realtime)
        assertNull(now.line)
        assertFalse("no bind kept for a stand-in", DirectionsPanelTap.carOn)
    }

    /** Guard for the above: with Directions your own choice, the same steps still give the hint and keep the bind. */
    @Test fun directionsYourChoiceStillHintsAndKeepsTheListener() {
        carShows()
        listener()
        assertFalse("the Real-time hint", DirectionsPanelTap.asked(ctx, maps).realtime)
        assertTrue(DirectionsPanelTap.carOn)
    }

    @Test fun withoutTheDirectionsPanelTheCarNoticeDoesntKeepTheListener() {
        carShows()
        // Bound for Messages, Real-time off (it can't see the car notice). Messages turned off mid-drive: nothing in this
        // drive asked for directions, so the listener may go.
        listener()
        assertFalse(DirectionsPanelTap.carOn)
        // The panel asked: kept while the car notice shows.
        DirectionsPanelTap.asked(ctx, maps)
        assertTrue(DirectionsPanelTap.carOn)
        // Car mode ended with Real-time off (no removal sent): the next check lets it go, and the next drive starts unasked.
        nm.cancelAll()
        idle(15_000)
        assertFalse(DirectionsPanelTap.carOn)
        carShows()
        assertFalse(DirectionsPanelTap.carOn)
    }

    @Test fun aDriveEndedByARemovalLeavesTheNextDriveUnasked() {
        // Real-time on, Directions shown: the panel asked in this drive.
        val car = carShows()
        val l = listener(car)
        DirectionsPanelTap.asked(ctx, maps)
        // Car mode ends: the listener sees the removal (and stays bound for Messages).
        nm.cancelAll()
        l.cancelNotification(car.key)
        DirectionsPanelTap.removed(car)
        // Real-time turned off later; the next drive never opens Directions: nothing keeps the listener for it.
        carShows()
        assertFalse(DirectionsPanelTap.carOn)
    }

    @Test fun aNewProcessMidDriveDoesntKeepTheListenerUntilThePanelAsks() {
        carShows()
        listener()
        DirectionsPanelTap.asked(ctx, maps)
        assertTrue(DirectionsPanelTap.carOn)
        // The main process dies mid-drive: the listener goes with it, and binds again in the new one with nothing asked.
        DirectionsPanelTap.disconnected(bound!!)
        bound = null
        listener()
        assertFalse(DirectionsPanelTap.carOn)
        DirectionsPanelTap.asked(ctx, maps)
        assertTrue(DirectionsPanelTap.carOn)
    }
}
