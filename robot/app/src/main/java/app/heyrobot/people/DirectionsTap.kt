// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.people

import app.heyrobot.core.output.CarFile
import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.heyrobot.core.RLog
import app.heyrobot.core.car.AppPin
import app.heyrobot.core.car.CarInfo
import app.heyrobot.core.car.NextTurn
import app.heyrobot.core.car.NextTurns
import app.heyrobot.sys.EverydaySettingsStore
import app.heyrobot.sys.HandsFreeFiles
import app.heyrobot.sys.MapsApps
import app.heyrobot.sys.NotificationAccess
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

// MAIN PROCESS. car-directions-1 (docs/plans/car-directions-plan.md §3): your maps app's next turn for car mode's
// Directions slot. The listener hands this ongoing notifications only, and nothing else does (CheogramListener's gate).
// Only while the car screen watches (DirectionsBridge, from its start to its stop) and Directions is the slot's choice;
// then only your maps app's own (its signer as pinned), ongoing, in the navigation category (core NextTurns.ours), before
// any other field is read. Of that one it keeps the latest turn's distance and street, its arrow (scaled to at most
// [ARROW_PX]) and whether it may show over the lock screen (PUBLIC), in RAM only: replaced at each update, dropped when the
// notification goes, when the last watcher stops and when the listener loses access. Never logged (RLog codes only),
// never written, never sent; never its actions or other extras.

object DirectionsTap {
    /** The arrow's longest side at most. */
    const val ARROW_PX = 192

    class Held(val key: String, val turn: NextTurn, val arrow: Bitmap?, val public: Boolean) {
        override fun toString(): String = "Held(…)" // l10n: not text (toString, for the logs)
    }

    @Volatile var held: Held? = null
        private set
    /** car-directions-3 (plan N4, N1): the maps app whose navigation notification reached Robot, and the one whose notification read as a turn, as car.json keeps them. */
    @Volatile private var seenFor: String? = null
    @Volatile private var readFor: String? = null
    private val watchers = CopyOnWriteArrayList<(Held?) -> Unit>()
    @Volatile private var maps: String? = null
    @Volatile private var pinOk = false
    @Volatile private var listener: WeakReference<NotificationListenerService>? = null

    /** Directions is the bottom slot's choice (car.json): the listener stays bound for it. */
    fun on(ctx: Context): Boolean = try { HandsFreeFiles.store(ctx).car().settings.layout.info == CarInfo.DIRECTIONS } catch (_: Throwable) { false }

    /** For Settings: (seen, read) for your maps app as it is now, from car.json, so a new process still knows, and a changed maps app starts again. */
    fun seenRead(ctx: Context): Pair<Boolean, Boolean> = seenRead(
        try { HandsFreeFiles.store(ctx).car() } catch (_: Throwable) { null }, try { MapsApps.app(ctx) } catch (_: Throwable) { null })

    internal fun seenRead(c: CarFile?, pkg: String?): Pair<Boolean, Boolean> =
        (pkg != null && c?.directionsSeen == pkg) to (pkg != null && c?.directionsRead == pkg)

    fun connected(l: NotificationListenerService) {
        listener = WeakReference(l)
        if (watchers.isNotEmpty()) catchUp()
    }

    fun disconnected() {
        listener = null
        drop()
    }

    /** [MAIN] onNotificationPosted, for an ongoing notification only (the gate): nothing is read unless the car screen watches. */
    fun posted(ctx: Context, sbn: StatusBarNotification) {
        if (watchers.isEmpty() || !on(ctx)) { drop(); return }
        // The Directions panel's line (DirectionsPanelTap) is read from the same ongoing notifications, only once the gate above
        // lets them through (merge-143-forward-b): nobody watching, or Directions not your choice, and the panel gets nothing.
        DirectionsPanelTap.posted(ctx, sbn)
        val n = sbn.notification ?: return gone(sbn.key)
        if (sbn.user != Process.myUserHandle() || !NextTurns.ours(sbn.packageName, maps, pinOk, sbn.isOngoing, n.category)) return gone(sbn.key)
        if (seenFor != maps) save(ctx, read = false)
        val turn = NextTurns.take(sbn.packageName, maps, pinOk, sbn.isOngoing, n.category,
            n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(), n.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString())
            ?: return gone(sbn.key)
        if (readFor != maps) save(ctx, read = true)
        set(Held(sbn.key, turn, arrow(ctx, n), n.visibility == Notification.VISIBILITY_PUBLIC))
    }

    /** A notification by [key] went, or stopped being a turn: the held turn goes with it. Only the key is compared. */
    fun gone(key: String?) { if (key != null && held?.key == key) set(null) }

    fun removed(sbn: StatusBarNotification) {
        DirectionsPanelTap.removed(sbn)
        gone(sbn.key)
    }

    /**
     * [MAIN] The car screen starts watching ([w] gets the turn now and at each change; null: none to show). Refused
     * (false) unless Directions is the slot's choice and Robot has notification access.
     */
    fun watch(ctx: Context, w: (Held?) -> Unit): Boolean {
        if (!on(ctx) || !NotificationAccess.granted(ctx)) { drop(); return false }
        mapsNow(ctx)
        watchers.add(w)
        // car-directions-3: an idle listener (nothing else needs it) is bound again for Directions, as Messages and Missed do.
        if (listener?.get() == null) NotificationAccess.rebind(ctx)
        catchUp()
        w(held)
        return true
    }

    /** The last watcher gone (the car screen stopped): nothing stays. */
    fun unwatch(w: (Held?) -> Unit) {
        watchers.remove(w)
        if (watchers.isEmpty()) drop()
    }

    fun drop() = set(null)

    @Synchronized private fun set(h: Held?) {
        if (h == null && held == null) return
        held = h
        for (w in watchers) try { w(h) } catch (_: Throwable) { RLog.w("directions_watch") }
    }

    /** Your maps app as Robot opens it (fails closed when your pick was replaced), and whether its signer is the one pinned. */
    private fun mapsNow(ctx: Context) {
        val pick = try { EverydaySettingsStore.current(ctx).mapsApp } catch (_: Throwable) { null }
        val pkg = try { MapsApps.app(ctx) } catch (_: Throwable) { null }
        if (pkg != maps) (try { HandsFreeFiles.store(ctx).car() } catch (_: Throwable) { null }).let { c -> seenFor = c?.directionsSeen; readFor = c?.directionsRead }
        maps = pkg
        pinOk = pkg != null && (pick == null || pick.pkg != pkg || MapsApps.check(ctx, pick) == AppPin.OK)
    }

    /** [MAIN] Once per maps app: car.json keeps that its notification reached Robot, and with [read], that one read as a turn. */
    private fun save(ctx: Context, read: Boolean) {
        val pkg = maps ?: return
        seenFor = pkg
        if (read) readFor = pkg
        try { HandsFreeFiles.store(ctx).editCar { it.copy(directionsSeen = pkg, directionsRead = if (read) pkg else it.directionsRead?.takeIf { r -> r == pkg }) } } catch (_: Throwable) { }
    }

    /** A navigation already running when the car screen starts or the listener binds. */
    private fun catchUp() {
        val l = listener?.get() ?: return
        val active = try { l.activeNotifications.orEmpty() } catch (_: Throwable) { emptyArray() }
        for (sbn in active) if (sbn.isOngoing && sbn.packageName == maps) posted(l.applicationContext, sbn)
    }

    private fun arrow(ctx: Context, n: Notification): Bitmap? = try {
        n.getLargeIcon()?.loadDrawable(ctx)?.let { d ->
            val w = d.intrinsicWidth.coerceAtLeast(1)
            val h = d.intrinsicHeight.coerceAtLeast(1)
            val k = minOf(1f, ARROW_PX.toFloat() / maxOf(w, h))
            Bitmap.createBitmap((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b ->
                d.setBounds(0, 0, b.width, b.height)
                d.draw(Canvas(b))
            }
        }
    } catch (_: Throwable) { RLog.w("directions_arrow"); null }
}
