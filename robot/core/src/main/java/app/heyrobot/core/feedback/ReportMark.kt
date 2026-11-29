package app.heyrobot.core.feedback

import app.heyrobot.core.VoiceLogCodec
import app.heyrobot.core.VoiceLogEntry
import org.json.JSONObject

/**
 * fix-feedback-voice-log: "that didn't work", kept apart from the turn (review M3): when it was said ([at]), how long it lasts
 * ([until]: 10 minutes, whatever turns come between, a retry included), and the voice log's events from the 10 minutes
 * before it, copied when it's said (review M4: codes and timings only, newest first), so later events can't push them out of
 * the report. [cut]: older events left out of the copy. [car]: said in Car mode, so it lasts until 10 minutes after Car mode
 * ends ([carEnded]), and you can report it once parked. The events go with the mark. Nothing here is sent: the card shows
 * them, and you choose.
 */
data class ReportMark(val at: Long, val until: Long, val events: List<VoiceLogEntry>, val cut: Int = 0, val car: Boolean = false) {
    fun fresh(now: Long): Boolean = now in at..until

    /** Car mode ended at [now]: a mark said while driving lasts 10 minutes from now. */
    fun carEnded(now: Long): ReportMark = if (!car) this else copy(until = maxOf(at, now) + ReportCard.LOG_MS, car = false)

    fun toJson(): String = JSONObject().apply {
        put("v", 1); put("at", at); put("until", until); put("cut", cut); put("car", car)
        put("log", VoiceLogCodec.encode(events.asReversed()))
    }.toString()

    companion object {
        const val FILE = "report_mark.json" // l10n: not text (a file name)

        /** The most events copied (fix-feedback-voice-log-b N2): two-thirds of a report's lines, the rest for events since. */
        const val PIN_MAX = 40

        /** How long a mark said in Car mode lasts should Car mode's end never come (Robot stopped while driving). */
        const val CAR_MAX_MS = 8 * 3_600_000L

        /** The mark at [at], with [newestFirst]'s events from the [ReportCard.LOG_MS] before it. */
        fun of(at: Long, newestFirst: List<VoiceLogEntry>, car: Boolean = false): ReportMark {
            val before = newestFirst.filter { it.time in (at - ReportCard.LOG_MS) until at }.sortedByDescending { it.time }
            return ReportMark(at, at + if (car) CAR_MAX_MS else ReportCard.LOG_MS, before.take(PIN_MAX), maxOf(0, before.size - PIN_MAX), car)
        }

        fun fromJson(s: String?): ReportMark? = try {
            s?.let { JSONObject(it) }?.takeIf { it.optInt("v") == 1 }?.let { o ->
                val at = o.optLong("at", 0).takeIf { it > 0 } ?: return null
                val until = o.optLong("until", 0).takeIf { it >= at } ?: return null
                ReportMark(at, until, VoiceLogCodec.decode(o.optString("log")).asReversed().take(PIN_MAX), o.optInt("cut").coerceAtLeast(0), o.optBoolean("car"))
            }
        } catch (_: Exception) { null }
    }
}
