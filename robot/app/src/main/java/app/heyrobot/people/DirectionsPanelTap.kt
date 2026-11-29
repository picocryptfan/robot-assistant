// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.people

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.annotation.VisibleForTesting
import app.heyrobot.core.car.CarDirectionsHold
import app.heyrobot.core.car.CarDirectionsNow
import app.heyrobot.core.car.CarNotice
import app.heyrobot.core.car.OwnNotice
import app.heyrobot.sys.NotificationAccess

// MAIN PROCESS. 1.4, car mode's Directions panel (DirectionsPanelTap; the slot's turn is DirectionsTap, 1.4.3), its text directions (the user's answer of 12 Nov 2026): the part of the notification listener
// that keeps your maps app's navigation notification, one line in RAM, while Robot's own car-mode notice shows (core
// CarDirectionsHold). Both are ongoing, so nothing arrives unless you allow "Real-time" in Robot's notification access.
// Every other notification is dropped on its package and category; only the maps app's navigation one has its title and
// text read. Nothing is written, logged or sent; the car screen reads the line through MessagesBridge. Turning Real-time off
// sends no removals, so each ask, and a check every CHECK_MS while car mode is on, compares NotificationManager's list of
// Robot's notices with the listener's (CarDirectionsHold.checked): the line goes, and the listener may unbind, once car mode
// has ended or Real-time is off. A work profile's notifications are that profile's: never read here. While the car notice
// shows and the Directions panel has asked since the listener bound, the listener stays bound (allowing Real-time mid-drive
// works at the next look), and when it isn't bound each look asks Android to bind it, with no "allow Real-time" hint
// meanwhile (fix-car-text-directions-c). A drive without the panel, or a new process before its first ask, doesn't keep it
// (fix-d): Robot listens only while a feature that needs it is in use.

object DirectionsPanelTap {
    @Volatile private var hold: CarDirectionsHold? = null
    @Volatile private var listener: CheogramListener? = null
    @Volatile private var ctx: Context? = null
    /** [MAIN] only: a check is pending. */
    private var checking = false
    @Volatile private var reboundAt = -REBIND_MS
    /** The Directions panel asked while the car notice showed, and no look has found it gone since, nor the listener gone. */
    @Volatile private var panel = false
    private const val CHECK_MS = 15_000L
    private const val REBIND_MS = 5_000L
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val check = Runnable {
        checking = false
        val c = ctx
        val h = hold
        if (c != null && h != null) look(c, h) { h.checked(it, ::seen, ::sweep) }
    }

    private fun hold(ctx: Context): CarDirectionsHold = hold ?: synchronized(this) {
        hold ?: CarDirectionsHold(ctx.packageName, CarNotice.CHANNEL).also { hold = it }
    }

    /**
     * Car mode is on and directions may be read: the listener sees the car notice, or NotificationManager shows it in a drive
     * where the Directions panel asked. Keep the listener bound.
     */
    val carOn: Boolean get() = hold?.now()?.realtime == true || panel && ctx?.let { c -> hold(c).car(own(c)) != null } == true

    /** [MAIN] Connected (perhaps after car mode started): the shade's notices, through the same filter as [posted]. */
    fun connected(l: CheogramListener) {
        listener = l
        ctx = l.applicationContext ?: l
        sweep()
    }

    /**
     * The listener's notices through [posted], Robot's own first (its car notice arms the hold). Ongoing ones go by DirectionsTap's
     * gate, as the listener's own posts do (merge-143-forward-b): never a way around it.
     */
    private fun sweep() {
        val l = listener ?: return
        val all = try { l.activeNotifications } catch (_: Throwable) { null } ?: return
        all.sortedBy { it.packageName != l.packageName }.forEach { if (it.isOngoing) DirectionsTap.posted(l.applicationContext, it) else posted(l.applicationContext, it) }
    }

    fun disconnected(l: CheogramListener) {
        if (listener === l) listener = null
        end()
    }

    fun posted(ctx: Context, sbn: StatusBarNotification) {
        // A work profile's copy of your maps app, or of Robot's car notice, is that profile's (as MissedTap, MessageTap).
        if (sbn.user != Process.myUserHandle()) return
        val n = sbn.notification ?: return
        val h = hold(ctx)
        h.posted(sbn.key, sbn.packageName, n.channelId, sbn.isOngoing, n.category,
            { n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() },
            { n.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() })
        if (h.now().realtime) settle(ctx, true)
    }

    fun removed(sbn: StatusBarNotification) {
        val h = hold ?: return
        val was = h.now().realtime
        h.removed(sbn.key)
        // Car mode ended: the next drive starts unasked, and the listener may unbind if nothing else needs it.
        if (was && !h.now().realtime) { panel = false; ctx?.let { settle(it, false) } }
    }

    /** [BRIDGE] The car screen's ask: your maps app now; the answer is the line, or that Real-time is off. */
    fun asked(ctx: Context, maps: String?): CarDirectionsNow {
        // Directions only standing in for Media (c14c-B1): DirectionsTap's gate drops every notice, so no line, no Real-time
        // hint, no bind kept for it.
        if (!DirectionsTap.on(ctx)) { panel = false; return CarDirectionsNow(realtime = true) }
        val h = hold(ctx)
        return look(ctx, h, ask = true) { h.asked(maps, it, ::seen, ::sweep) }
    }

    /**
     * An ask or a check. The car notice shows, notification access is on, and the listener isn't bound (car mode just started,
     * or Real-time just allowed with nothing else using the listener): Android is asked to bind it, at most every [REBIND_MS],
     * and the panel waits rather than saying "allow Real-time". The hint then means a bound listener that can't see the notice.
     */
    private fun look(c: Context, h: CarDirectionsHold, ask: Boolean = false, how: (List<OwnNotice>) -> CarDirectionsNow): CarDirectionsNow {
        val own = own(c)
        val now = how(own)
        val car = h.car(own) != null
        panel = car && (ask || panel) && DirectionsTap.on(c)
        val binding = car && listener == null && NotificationAccess.granted(c)
        if (binding) rebind(c)
        settle(c, car)
        return if (binding) CarDirectionsNow(realtime = true) else now
    }

    private fun rebind(c: Context) {
        val t = SystemClock.elapsedRealtime()
        if (t - reboundAt < REBIND_MS) return
        reboundAt = t
        NotificationAccess.rebind(c)
    }

    /** [MAIN] Car mode ended or the listener went: nothing kept, no check pending, and the panel must ask again. */
    @VisibleForTesting internal fun end() {
        panel = false
        hold?.end()
        stop()
    }

    /** Tests: as a new process (the rebind's floor too, which Robolectric's clock would otherwise meet test after test). */
    @VisibleForTesting internal fun reset() {
        end()
        reboundAt = -REBIND_MS
    }

    /** [MAIN] No check pending. */
    private fun stop() {
        checking = false
        try { main.removeCallbacks(check) } catch (_: Throwable) {}
    }

    @VisibleForTesting internal fun heldNow(): CarDirectionsNow? = hold?.now()

    /**
     * Car notice showing: a check every [CHECK_MS] (one pending at most). Gone: none, and the listener may unbind. On main only
     * (the bridge's asks are moved there), so an end can't fall between the test of [checking] and its post and stop the checks.
     */
    private fun settle(c: Context, on: Boolean) {
        ctx = c.applicationContext ?: c
        if (Looper.myLooper() !== Looper.getMainLooper()) { main.post { settle(c, on) }; return }
        if (on) {
            if (!checking) { checking = true; main.postDelayed(check, CHECK_MS) }
        } else {
            stop()
            listener?.checkIdle()
        }
    }

    /** Robot's own notices as NotificationManager lists them: not filtered by Real-time. None when it can't say (fail closed). */
    private fun own(c: Context): List<OwnNotice> = try {
        c.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.user == Process.myUserHandle() }
            .map { OwnNotice(it.key, it.notification?.channelId, it.isOngoing) }
    } catch (_: Throwable) { emptyList() }

    /**
     * Whether the listener has [key] among its notices: with Real-time off it doesn't have Robot's ongoing car notice. Only that
     * key is looked up: Android filters a lookup by key as it does the whole list (Real-time, the profile).
     */
    private fun seen(key: String): Boolean = try {
        listener?.getActiveNotifications(arrayOf(key))?.any { it.key == key && it.user == Process.myUserHandle() } == true
    } catch (_: Throwable) { false }
}
