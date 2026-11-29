// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.InfoStrings
import app.heyrobot.core.i18n.Phrase
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.roundToInt

/**
 * Idea 28, "How long will my battery last?" Pure. Answered from Robot's own record of the battery level (the app's
 * BatteryLog, a change point each time the level or charging changes), never from a Google estimate, which some phones
 * lack. While charging: Android's time to full, when it gives one. Too little record off the charger: said plainly.
 * Low, off the charger, with the wake word on: the answer, and once per discharge a card on Home, offer to pause the
 * wake word until the next charge (the app's WakePause). Robot asks, never announces.
 */
object BatteryHours {
    /** At or under this, the wake word's pause is offered. */
    const val LOW = 20
    /** The least record off the charger an estimate stands on. */
    const val MIN_SPAN_MS = 30 * 60_000L
    const val MIN_DROP = 2
    /** The rate is the recent one: readings older than this in the discharge don't count. */
    const val WINDOW_MS = 12 * 3_600_000L
    const val KEEP_MS = 48 * 3_600_000L
    const val MAX_READINGS = 300
    /** A step down this big between two readings off the charger means a gap (a reboot, a calibration drop): the run starts after it. */
    const val JUMP = 3
    /** The wake word's pause ends when the level has risen this much since it was set (a charge Robot didn't see). */
    const val PAUSE_RISE = 5
    /** A rise this small off the charger is the level settling, not a charge: the run (and the card's once per discharge) goes on. */
    const val BOUNCE = 1
    /** Two plugged-in rows further apart than this may be two plug-ins (or a night Robot didn't record): no fall between them is claimed. */
    const val PLUG_GAP_MS = 60 * 60_000L
    /** "Still going down" only when the fall on the charger is this recent. */
    const val FALL_FRESH_MS = 30 * 60_000L

    data class Reading(val at: Long, val percent: Int, val charging: Boolean)

    sealed interface Estimate {
        data class Left(val minutes: Int) : Estimate
        data class ToFull(val minutes: Int?) : Estimate
        data object Full : Estimate
        /** Plugged in but not filling (a dock or a charge limit holding it, at 80 % say); [falling]: the level's last move while
         *  plugged in was down (a weak USB port). */
        data class OnCharger(val falling: Boolean) : Estimate
        data object TooLittle : Estimate
    }

    private val SUBJECT = Regex("""\b(battery|batteries|charge|phone (die|dies|dead)|pile|batterie)\b""")
    private val QUESTION = Regex("""\b(how long|how many hours|how much time|how much longer|when will|combien de temps|combien d heures?|jusqu a quand|quand est ce que)\b""")
    // Another battery, or not how long it lasts: a car battery, AA, the flashlight's « pile de ma lampe », a warranty, a timer.
    /** The phone by other names (« mon appareil », « mon Samsung », "the battery in my phone"). */
    private const val PHONE = "phone|cell|cellphone|mobile|smartphone|android|appareil|samsung|galaxy|google|pixel|iphone"
    private val OTHER = Regex("""\b(aa|aaa|9v|warranty|warranties|guarantee|garantie|timer|timers|minuteur|minuterie|power bank|(car|truck|flashlight|torch|laptop|tablet|watch|headphones?|earbuds?|remote|drone|e?bike|scooter|camera|mouse|keyboard|controller|lithium|alkaline|ups)( s)? batter(y|ies)|batter(y|ies) (in|on|of) (?!(my |the |this |your |a |one )?($PHONE|full|single|charge|standby|average|idle|battery saver|power saving|power saver|low power|saver)\b)[a-z]+|(pile|piles|batterie|batteries) (de|d|du|des) (?!(ma |mon |la |le |l |mes |les |un |une |ce |cet )?(telephone|tel|cell|cellulaire|portable|iphone|pixel|$PHONE)\b)[a-z]+)\b""")
    private val END = Regex("""\b(last|left|die|dies|dead|run out|runs out|durer|dure|tenir|reste|mourir|meurt|a plat|vide)\b""")

    /** "How long will my battery last?", « Combien de temps va durer ma pile ? » and plain variants. */
    fun asked(q: String): Boolean {
        val s = Normalizer.normalize(q.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ").trim()
        if (s.split(' ').size > 14) return false
        return SUBJECT.containsMatchIn(s) && QUESTION.containsMatchIn(s) && END.containsMatchIn(s) && !OTHER.containsMatchIn(s)
    }

    /** [h] with [r] added when the level or charging changed; older than [KEEP_MS] dropped. */
    fun record(h: List<Reading>, r: Reading): List<Reading> {
        val kept = h.filter { it.at >= r.at - KEEP_MS && it.at <= r.at }
        val last = kept.lastOrNull()
        val out = if (last != null && last.percent == r.percent && last.charging == r.charging) kept else kept + r
        return out.takeLast(MAX_READINGS)
    }

    /**
     * Where this run off the charger begins: after the last reading on it, and after the last rise or [JUMP]-point step
     * between readings off it (normally 1 apart), since either means a charge or a gap Robot didn't see.
     */
    private fun runFrom(h: List<Reading>): Int {
        var from = h.indexOfLast { it.charging } + 1
        // A rise is measured from the run's lowest reading, so one-point rises in a row (20, 21, 22) add up to a charge.
        var low = h.getOrNull(from)?.percent ?: return from
        for (i in from + 1 until h.size) {
            if (h[i].percent - low > BOUNCE || h[i - 1].percent - h[i].percent >= JUMP) { from = i; low = h[i].percent } else low = minOf(low, h[i].percent)
        }
        return from
    }

    /** When this time off the charger began (null: no record, or on the charger now). */
    fun dischargeStart(h: List<Reading>): Long? {
        if (h.isEmpty() || h.last().charging) return null
        return h[runFrom(h)].at
    }

    /** [charging]: plugged in (the one rule, sys/BatteryLog.plugged); [filling]: Android says it's charging or full. */
    fun estimate(h: List<Reading>, percent: Int, charging: Boolean, full: Boolean, minutesToFull: Int?, now: Long, filling: Boolean = charging): Estimate {
        if (full) return Estimate.Full
        if (charging && !filling) return Estimate.OnCharger(fallingOnCharger(h, percent, now))
        if (charging) return Estimate.ToFull(minutesToFull)
        val run = h.drop(runFrom(h)).filter { it.at <= now }
        // Edge to edge (review-lows-sweep-dev14, call 1): timed from one fall of a point to another, never from the unplug, which
        // may come just before a fall or just after one (at 1 % each 30 min, ~21 h at 77 % against a true 38.5 h).
        val falls = run.filterIndexed { i, r -> i > 0 && r.percent < run[i - 1].percent }
        // The fall in effect when the window began, else the run's first; to the latest.
        val first = falls.lastOrNull { it.at <= now - WINDOW_MS } ?: falls.firstOrNull() ?: return Estimate.TooLittle
        val last = falls.last()
        val span = last.at - first.at
        val drop = first.percent - last.percent
        if (span < MIN_SPAN_MS || drop < MIN_DROP) return Estimate.TooLittle
        return Estimate.Left((percent.toDouble() * span / drop / 60_000).roundToInt())
    }

    /**
     * Whether the level is falling on the charger, as far as the record shows: the last move between two plugged-in rows
     * (then [percent] now) was down, the two at most [PLUG_GAP_MS] apart (the same plug-in), the later one under
     * [FALL_FRESH_MS] old. Anything else (last night's 90 then today's 30, a dip two hours ago) claims nothing.
     */
    private fun fallingOnCharger(h: List<Reading>, percent: Int, now: Long): Boolean {
        val rows = h.takeLastWhile { it.charging }.filter { it.at <= now }
        val last = rows.lastOrNull() ?: return false
        val pts = if (last.percent != percent) rows + Reading(now, percent, true) else rows
        if (pts.size < 2) return false
        val a = pts[pts.size - 2]
        val b = pts.last()
        return b.percent < a.percent && b.at - a.at <= PLUG_GAP_MS && now - b.at <= FALL_FRESH_MS
    }

    /** The pause is offered only with the wake word listening all day, off the charger, at [LOW] or under. */
    fun offer(wakeOn: Boolean, percent: Int, charging: Boolean): Boolean = wakeOn && !charging && percent <= LOW

    /** The wake word's pause (set at [pausedAt] %) holds off the charger until the level rises [PAUSE_RISE] points. */
    fun pauseHolds(pausedAt: Int, percent: Int, plugged: Boolean): Boolean = !plugged && percent < pausedAt + PAUSE_RISE

    /** A wake word pause set at [at] still counts at [now]: one older than the record ([KEEP_MS]) or with no time is dropped. */
    fun pauseFresh(at: Long?, now: Long): Boolean = at != null && at > 0 && now - at in 0..KEEP_MS

    /** The level wake_pause.json ([text]) paused the wake word at, if the pause still counts at [now] ([pauseFresh]); null: none,
     *  or one to delete (stale, set in the future, unreadable). */
    fun pauseLevel(text: String?, now: Long): Int? = try {
        text?.let { JSONObject(it) }?.takeIf { pauseFresh(it.optLong("at", 0L), now) }?.optInt("percent", -1)?.takeIf { it in 0..100 }
    } catch (_: Exception) { null }

    /** Home's card: when [offer] holds, once per discharge ([shownFor]: the discharge it was last shown or answered for). */
    fun cardDue(h: List<Reading>, wakeOn: Boolean, percent: Int, charging: Boolean, shownFor: Long?): Boolean {
        val start = dischargeStart(h) ?: return false
        return offer(wakeOn, percent, charging) && shownFor != start
    }

    private fun time(minutes: Int): Phrase =
        if (minutes >= 90) InfoStrings.batteryHours((minutes / 60.0).roundToInt())
        else InfoStrings.batteryMinutes(maxOf(5, (minutes / 5.0).roundToInt() * 5))

    fun answer(e: Estimate, percent: Int, offer: Boolean): Phrase {
        val p = InfoStrings.percent("n" to percent)
        val main = when (e) {
            is Estimate.Full -> InfoStrings.batteryHoursFull()
            is Estimate.OnCharger -> if (e.falling) InfoStrings.batteryHoursOnChargerFalling("percent" to p) else InfoStrings.batteryHoursOnCharger("percent" to p)
            is Estimate.ToFull -> e.minutes?.let { InfoStrings.batteryHoursToFull("percent" to p, "time" to time(it)) }
                ?: InfoStrings.batteryHoursChargingNoTime("percent" to p)
            is Estimate.Left -> InfoStrings.batteryHoursLeft("percent" to p, "time" to time(e.minutes))
            is Estimate.TooLittle -> InfoStrings.batteryHoursTooLittle("percent" to p)
        }
        return if (offer) Phrase.Join(listOf(main, InfoStrings.batteryHoursOffer()), " ") else main
    }

    fun toJson(h: List<Reading>): String = JSONObject().put("readings", JSONArray().apply {
        h.forEach { put(JSONObject().put("at", it.at).put("percent", it.percent).put("charging", it.charging)) }
    }).toString()

    fun fromJson(s: String?): List<Reading> = try {
        val a = JSONObject(s ?: return emptyList()).optJSONArray("readings") ?: return emptyList()
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Reading(it.getLong("at"), it.getInt("percent"), it.optBoolean("charging")) } }
            .filter { it.percent in 0..100 }
    } catch (_: Exception) { emptyList() }
}
