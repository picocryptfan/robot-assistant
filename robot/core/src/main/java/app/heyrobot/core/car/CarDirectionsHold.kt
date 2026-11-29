// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import org.json.JSONObject

/**
 * What the car screen's Directions panel gets from the main process: [realtime] false when Robot's own car-mode notification
 * shows but the listener can't see it (it's ongoing, so Android shows it to the listener only with "Real-time" allowed in
 * Robot's notification access), so the panel says how to allow it; and your maps app's next turn when it has one.
 */
data class CarDirectionsNow(val realtime: Boolean = false, val line: String? = null) {
    fun toJson(): String = JSONObject().put("realtime", realtime).apply { line?.let { put("line", it) } }.toString()

    companion object {
        fun fromJson(s: String?): CarDirectionsNow? = try {
            JSONObject(s ?: return null).let { o -> CarDirectionsNow(o.optBoolean("realtime"), o.optString("line").takeIf { o.has("line") && it.isNotBlank() }?.take(CarDirectionText.MAX)) }
        } catch (_: Exception) { null }

        /** The car screen's ask: the maps app it opens (MapsApps.app), the only app whose notification is read. */
        fun ask(maps: String?): String = JSONObject().apply { maps?.let { put("maps", it) } }.toString()
        fun mapsOf(s: String?): String? = try { JSONObject(s ?: return null).optString("maps").takeIf { it.isNotBlank() } } catch (_: Exception) { null }
    }
}

/** Robot's own notification as NotificationManager lists it (unfiltered by Real-time): its key, channel and whether it's ongoing. */
data class OwnNotice(val key: String, val channel: String?, val ongoing: Boolean)

/**
 * [MAIN] The one line of directions, in RAM, only while car mode is on. Car mode on means Robot's own ongoing notification on
 * its car channel is showing, and the listener sees it; when it goes (car mode ended), Real-time is turned off, or the
 * listener disconnects, the line goes ([checked] finds the first two without a removal from Android). Every other
 * notification is dropped on its package and category alone: [posted]'s title and text are read only for your maps app's
 * navigation notification. Nothing here is written, logged or sent; the bridge answers Robot's own uid only.
 */
class CarDirectionsHold(private val own: String, private val carChannel: String) {
    private var carOn = false
    private var carKey: String? = null
    private var maps: String? = null
    private var line: String? = null
    private var lineKey: String? = null

    /** The car screen asked (every few seconds while it shows Directions): your maps app now, and what to show. */
    @Synchronized fun asked(mapsApp: String?, own: List<OwnNotice>, seen: (String) -> Boolean, sweep: () -> Unit): CarDirectionsNow {
        if (mapsApp != maps) { maps = mapsApp; line = null; lineKey = null }
        return checked(own, seen, sweep)
    }

    /**
     * On each ask, and every so often while car mode is on. Android sends the listener no removal when Real-time is turned off
     * and no posts when it's allowed, so what the listener was told isn't enough. [own] is Robot's notifications as
     * NotificationManager lists them, which Real-time doesn't filter; [seen], whether the listener has one of them too.
     * No car notice there (car mode ended, the notice swiped away, Robot's notifications off): nothing kept, and nothing to
     * allow. Shown but not seen: Real-time is off, so nothing is kept and the panel says how. Both, with car mode only just
     * found (Real-time allowed mid-drive): [sweep] passes the listener's notices through [posted] again.
     */
    @Synchronized fun checked(own: List<OwnNotice>, seen: (String) -> Boolean, sweep: () -> Unit): CarDirectionsNow {
        val car = car(own)
        if (car == null) { end(); return CarDirectionsNow(realtime = true) }
        if (!seen(car.key)) { end(); return CarDirectionsNow(realtime = false) }
        if (!carOn || carKey != car.key) { end(); carOn = true; carKey = car.key; sweep() }
        // Real-time off then on between two looks: your maps app's notification may have gone with no removal sent.
        lineKey?.let { if (!seen(it)) { line = null; lineKey = null } }
        return now()
    }

    /** Robot's car notice among [own], if it shows. A routine speaking keeps the notice's key on its own channel: the car notice still, once car mode was seen. */
    @Synchronized fun car(own: List<OwnNotice>): OwnNotice? = own.firstOrNull { it.ongoing && ((carOn && it.key == carKey) || it.channel == carChannel) }

    @Synchronized fun now(): CarDirectionsNow = CarDirectionsNow(carOn, line.takeIf { carOn })

    @Synchronized fun posted(key: String, pkg: String?, channel: String?, ongoing: Boolean, category: String?, title: () -> String?, text: () -> String?) {
        if (pkg == own) {
            if (channel == carChannel && ongoing) { carOn = true; carKey = key }
            return
        }
        if (!carOn || pkg == null || pkg != maps || category != NAVIGATION) return
        val l = CarDirectionText.of(pkg, maps, category, title(), text()) ?: return
        line = l
        lineKey = key
    }

    /** A routine speaking in the car swaps the notice's channel for a while; car mode ends when the notice itself goes. */
    @Synchronized fun removed(key: String) {
        if (key == carKey) return end()
        if (key == lineKey) { line = null; lineKey = null }
    }

    /** Car mode ended or the listener went: nothing kept. */
    @Synchronized fun end() {
        carOn = false
        carKey = null
        line = null
        lineKey = null
    }

    private companion object {
        const val NAVIGATION = "navigation" // Notification.CATEGORY_NAVIGATION; l10n: not text
    }

    /**
     * [VOICE] polish-car-5 (C-5.1): your maps app's turn instruction playing, while car mode is on (the app's guidance watch
     * reads Android's playback list, as the alarm watch reads alarms). Robot's voice waits while it plays (TurnFocus), and an
     * announcement counts it as busy (HandsFreeMessages), each for at most [CAP_MS] from its start: a maps app's player can
     * stay listed between instructions. Only whether one such player is listed is kept, nothing about it.
     */
    object Guidance {
        /** About 10 s: an instruction is a few seconds; past this Robot goes on. */
        const val CAP_MS = 10_000L
        /** AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE (core reads no android.media). */
        const val USAGE = 12

        @Volatile var playing = false; private set
        @Volatile private var since = 0L
        private val watchers = java.util.concurrent.CopyOnWriteArrayList<(Boolean) -> Unit>()

        fun watch(w: (Boolean) -> Unit) { watchers += w }

        /** Pure: one of Android's players ([usages]) is a navigation-guidance player. */
        fun guiding(usages: Collection<Int>): Boolean = USAGE in usages

        /** The watch's view ([now]: elapsedRealtime): guidance plays or not; the watchers hear each change. */
        fun seen(on: Boolean, now: Long) {
            synchronized(this) {
                if (on == playing) return
                playing = on
                if (on) since = now
            }
            for (w in watchers) try { w(on) } catch (_: Throwable) {}
        }

        /** Counted as busy: playing, up to [CAP_MS] after it started. */
        fun waits(now: Long): Boolean = playing && now - since < CAP_MS
    }
}
