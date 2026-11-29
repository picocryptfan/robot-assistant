// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

// Pure. feat-home-time (idea 30): home is a time zone Robot keeps on the phone, in its own file (files/robot/home_time.json,
// never settings.json, schema 13 stays): the zone it first saw, changeable in Settings › Display (a short list by city, or
// this phone's zone). Away from it, after the phone's zone changed, Home shows one quiet card with the time there until you
// hide it (no sound, no notification, nothing said); "what time is it at home" answers it (ClockAsk). No location: only
// the phone's own time zone setting.

/** [guessed]: home is only the first zone Robot saw (review M1: installed while away); it stays a guess until you pick one. */
data class HomeTime(val home: String? = null, val hidden: String? = null, val guessed: Boolean = false) {
    /** The home zone, or null before Robot first saw one (or when the file's is unknown to this phone). */
    fun zone(): ZoneId? = home?.let(::zoneOf)

    /**
     * The card, with the phone on [phone] at [now]: only on another clock than home's, and not on the clock where you hid it
     * (review M2: Paris, Brussels, Amsterdam by train keep it hidden).
     */
    fun card(phone: ZoneId, now: Instant = Instant.now()): Boolean {
        val h = zone() ?: return false
        if (sameClock(h, phone, now)) return false
        val gone = hidden ?: return true
        return gone != phone.id && zoneOf(gone)?.let { sameClock(it, phone, now) } != true
    }

    /** The card also offers "Make {city} home" (the phone's zone): only while home is a guess, never once you picked one. */
    fun offer(phone: ZoneId, now: Instant = Instant.now()): Boolean = guessed && card(phone, now)

    /**
     * The file as [phone] leaves it: the first zone seen becomes home, marked as a guess; back on home time the hide is forgotten, so the next
     * trip's card shows. The same object when nothing changes (no write).
     */
    fun seen(phone: ZoneId, now: Instant = Instant.now()): HomeTime {
        val h = zone() ?: return HomeTime(phone.id, guessed = true)
        return if (hidden != null && sameClock(h, phone, now)) copy(hidden = null) else this
    }

    /** Hide pressed with the phone on [phone]: gone on [phone]'s clock until the phone is back on home time (review L7). */
    fun hide(phone: ZoneId): HomeTime = copy(hidden = phone.id)

    /** A zone picked in Settings (a city, or this phone's) or on the card: no longer a guess, and the card follows at once. */
    fun picked(zone: ZoneId): HomeTime = HomeTime(zone.id, null)

    /**
     * Undo of the card's "Make {city} home" (review L6): [before], the guess as it was, back in place of [pick]; a file that
     * moved on since (a pick in Settings) is left alone.
     */
    fun undone(pick: HomeTime, before: HomeTime): HomeTime = if (this == pick) before else this

    fun toJson(): String = JSONObject().put("v", VERSION).apply { home?.let { put("home", it) }; hidden?.let { put("hidden", it) }; if (guessed) put("guessed", true) }.toString()

    companion object {
        const val FILE = "home_time.json" // l10n: not text (a file name)
        private const val VERSION = 1

        /** Settings' short list, west to east; your home stays on it when it isn't one of these. Ids, not text. */
        val CITIES: List<String> = listOf("Pacific/Honolulu", "America/Anchorage", "America/Vancouver", "America/Edmonton",
            "America/Regina", "America/Winnipeg", "America/Mexico_City", "America/Toronto", "America/Halifax", "America/St_Johns",
            "America/Sao_Paulo", "Europe/London", "Europe/Paris", "Africa/Lagos", "Africa/Johannesburg", "Europe/Istanbul",
            "Asia/Dubai", "Asia/Kolkata", "Asia/Bangkok", "Asia/Shanghai", "Asia/Manila", "Asia/Tokyo", "Australia/Sydney",
            "Pacific/Auckland")

        fun fromJson(text: String?): HomeTime = try {
            if (text.isNullOrBlank()) HomeTime() else JSONObject(text).let { o ->
                if (o.optInt("v", 0) != VERSION) HomeTime()
                else HomeTime(o.optString("home").takeIf { o.has("home") && zoneOf(it) != null },
                    o.optString("hidden").takeIf { o.has("hidden") && it.isNotBlank() && it.length <= 64 }, o.optBoolean("guessed", false))
            }
        } catch (_: Exception) { HomeTime() }

        fun zoneOf(id: String): ZoneId? = try { if (id.isBlank() || id.length > 64) null else ZoneId.of(id) } catch (_: Exception) { null }

        /**
         * The same clock from [now] on: the same offset now and after each change of either zone in the next year (review
         * M2: Toronto and New York, Paris and Berlin; their whole rules differ only in the past).
         */
        fun sameClock(a: ZoneId, b: ZoneId, now: Instant): Boolean {
            if (a.id == b.id || a.normalized() == b.normalized()) return true
            val ra = a.rules
            val rb = b.rules
            val end = now.plus(Duration.ofDays(366))
            fun changes(r: java.time.zone.ZoneRules) = generateSequence(r.nextTransition(now)) { r.nextTransition(it.instant) }
                .map { it.instant }.takeWhile { it < end }
            return (sequenceOf(now) + changes(ra) + changes(rb)).all { ra.getOffset(it) == rb.getOffset(it) }
        }

        /** The time at home at [now]: its own date and daylight saving time, whatever the phone's zone. */
        fun at(now: Instant, home: ZoneId): ZonedDateTime = now.atZone(home)

        /** A city's name from its zone id, when the phone has none to give: "America/St_Johns" is "St Johns". */
        fun city(id: String): String = id.substringAfterLast('/').replace('_', ' ')
    }
}
