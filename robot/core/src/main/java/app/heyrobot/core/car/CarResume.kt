// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.DeviceRole
import org.json.JSONArray
import org.json.JSONObject

/**
 * feat-car-resume-143: what one drive had, kept per car (its number) so car mode picks up where you left it after a stop.
 * [last]: what was last beside the car screen (your map or an app's package); [beside]: the apps Robot put beside it,
 * oldest first (the Maps button's swap); [played]: apps seen playing; [route]: a route was opened; [music]: the music app
 * on the tile and whether it was [playing]; [at]: when it was saved. Package names, flags and a time only: never a title,
 * an artist, a destination, a position or a notification's text. feat-car-pair-143 extends what's beside here.
 */
data class CarSession(
    val car: Int,
    val last: CarBeside.Last? = null,
    val beside: List<String> = emptyList(),
    val played: Set<String> = emptySet(),
    val route: Boolean = false,
    val music: String? = null,
    val playing: Boolean = false,
    val at: Long = 0,
    /** car-directions-2: the bottom swap showed the other side (the media player, or Directions). */
    val swapped: Boolean = false,
)

/** What comes back as car mode starts again: [play] sends play to [music] once the car is there. */
data class CarBack(
    val last: CarBeside.Last?,
    val beside: List<String>,
    val played: Set<String>,
    val route: Boolean,
    val music: String?,
    val play: Boolean,
    val swapped: Boolean = false,
)

object CarResume {
    /** Back within this long: everything, and your music if it was playing. After it: the apps only. */
    const val FRESH_MS = 30 * 60_000L
    /** Changes are written this long after the last one (a :voice restart mid-drive keeps them). */
    const val SAVE_AFTER_MS = 2_000L
    /** At most this many apps in each list. */
    const val MAX_APPS = 16

    private val PKG = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+""")

    /** Only an Android package name is ever kept. */
    fun isPkg(s: String?): Boolean = s != null && s.length <= 255 && PKG.matches(s)

    /**
     * Whether what this drive had is kept as car mode ends for [why]: when the car went away, or Robot's voice stopped
     * ([shutdown]). Ended by you (the End button, "End car mode", the notification's End) or timed out: cleared.
     */
    fun keeps(why: CarWhy?, shutdown: Boolean = false): Boolean = shutdown || why == CarWhy.CAR_GONE

    /**
     * What comes back as car mode starts in [car] at [now]: nothing with the switch off ([on]), nothing kept, or another
     * car. Within [FRESH_MS] of the save everything, and play if the music was playing; after it the last app beside the car
     * screen, the swap order and the music app on the tile, but no play and no route.
     */
    fun back(saved: CarSession?, car: Int?, now: Long, on: Boolean = true): CarBack? {
        if (!on || saved == null || car == null || saved.car != car) return null
        val age = now - saved.at
        val fresh = age in 0..FRESH_MS
        val music = saved.music
        return if (fresh) CarBack(saved.last, saved.beside, saved.played + setOfNotNull(music), saved.route, music, saved.playing && music != null, saved.swapped)
        else CarBack(saved.last, saved.beside, setOfNotNull(music), route = false, music = music, play = false, swapped = saved.swapped)
    }

    /** The kept form: a car number, package names, flags and a time. */
    fun encode(s: CarSession): String = JSONObject().apply {
        put("v", 1)
        put("car", s.car)
        when (val l = s.last) {
            CarBeside.Last.Map -> put("map", true)
            is CarBeside.Last.App -> if (isPkg(l.pkg)) put("last", l.pkg)
            else -> {}
        }
        put("beside", JSONArray(s.beside.filter { isPkg(it) }.takeLast(MAX_APPS)))
        put("played", JSONArray(s.played.filter { isPkg(it) }.sorted().take(MAX_APPS)))
        put("route", s.route)
        s.music?.takeIf { isPkg(it) }?.let { put("music", it) }
        put("playing", s.playing && isPkg(s.music))
        put("at", s.at)
        if (s.swapped) put("swapped", true)
    }.toString()

    fun decode(text: String?): CarSession? = try {
        val o = JSONObject(text ?: return null)
        if (o.optInt("v") != 1 || !o.has("car")) null else CarSession(
            car = o.getInt("car"),
            last = if (o.optBoolean("map")) CarBeside.Last.Map else o.optString("last").takeIf { isPkg(it) }?.let { CarBeside.Last.App(it) },
            beside = pkgs(o.optJSONArray("beside")).distinct().takeLast(MAX_APPS),
            played = pkgs(o.optJSONArray("played")).take(MAX_APPS).toSet(),
            route = o.optBoolean("route"),
            music = o.optString("music").takeIf { isPkg(it) },
            playing = o.optBoolean("playing") && isPkg(o.optString("music")),
            at = o.optLong("at"),
            swapped = o.optBoolean("swapped"),
        )
    } catch (_: Exception) { null }

    /** What the machine's step from one state to the next does to the kept drive (fix-car-resume-143-b). */
    data class Step(val ends: Boolean, val why: CarWhy?, val starts: Boolean)

    /**
     * A drive ends when car mode goes off ([logged] says why), or stays on for another car: then the first car's drive is
     * kept, as the car going keeps it. One starts when car mode is ACTIVE from off, or for another car. Car mode for no car
     * picking up the car that connects is the same drive.
     */
    fun step(was: CarState, next: CarState, logged: CarWhy?): Step {
        val other = was.on && next.on && was.car != null && next.car != was.car
        return Step(ends = was.on && (!next.on || other), why = if (other) CarWhy.CAR_GONE else logged, starts = next.phase == CarPhase.ACTIVE && (!was.on || other))
    }

    /** The cars of [kept] you forgot (or that are no longer a car): their kept drive goes, so a reused number gets nothing. */
    fun forgotten(kept: Collection<Int>, memory: DeviceMemory): List<Int> =
        kept.filter { n -> memory.byNumber(n).let { it == null || it.role != DeviceRole.CAR } }

    /** What waits for your unlock goes back just after it, within this long, or not at all. EST. */
    const val UNLOCK_REOPEN_MS = 10_000L

    enum class Reopen { WAIT, OPEN, DROP }

    /** A reopen kept while the phone was locked: [unlockedAt] is your unlock since then (null: none yet), [now] the same clock. */
    fun afterUnlock(unlockedAt: Long?, now: Long): Reopen = when {
        unlockedAt == null -> Reopen.WAIT
        now - unlockedAt in 0..UNLOCK_REOPEN_MS -> Reopen.OPEN
        else -> Reopen.DROP
    }

    private fun pkgs(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).takeIf { p -> isPkg(p) } }
}
