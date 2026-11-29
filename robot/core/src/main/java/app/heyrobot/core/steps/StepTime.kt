// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.steps

import app.heyrobot.core.Fold


// The first time a step names ("bake 25 minutes", « cuire 1 heure 30 »), in seconds, for the timer offer; a range
// ("20 to 25 minutes") offers its first number. Null when it names none, or more than a day.
object StepTime {
    private const val UNIT = """(hours?|hrs?|heures?|h|minutes?|mins?|min|seconds?|secs?|secondes?)""" // l10n: not text (words on a page)
    // fix-cr-14-rem-3: a fraction before the unit ("1/2 hour", "1 1/2 hours", "1-1/2", "1 and 1/2", « 1 et 1/2 », « 3/4 d'heure »)
    // is its value, never the digit after the slash; "½", "¼" and "¾" are read as "1/2", "1/4" and "3/4", and "⁄" as "/".
    private const val FRACTION = """(?:(\d{1,3})(?:\s*-\s*|\s+(?:and\s+|et\s+)?))?(\d{1,2})\s*/\s*(\d{1,2})""" // l10n: not text (words on a page)
    private val TIME = Regex("""(?<![\d.,/])(?:$FRACTION|(\d{1,3}))(?:\s*(?:-|–|to|a|or|ou)\s*\d{1,3})?\s*(?:d['’]\s*)?$UNIT\b(?:\s*(?:and\s+|et\s+)?(?:(\d{1,2})\s*/\s*(\d{1,2})|(\d{1,2})\s*(minutes?|mins?|min)?\b))?""") // l10n: not text (words on a page)
    private val VULGAR = mapOf('½' to " 1/2", '¼' to " 1/4", '¾' to " 3/4", '⁄' to "/")

    fun seconds(step: String): Long? {
        val t = Fold.plain(step).map { VULGAR[it] ?: it.toString() }.joinToString("")
        val m = TIME.find(t) ?: return null
        val g = m.groupValues
        val unit = g[5]
        val per = when {
            unit.startsWith("h") -> 3600L
            unit.startsWith("min") -> 60L
            else -> 1L
        }
        val s = if (g[2].isNotEmpty()) {
            // A fraction: its whole number, if any, and num/den of the unit, to the nearest second.
            val den = g[3].toLong().takeIf { it > 0 } ?: return null
            (((g[1].toLongOrNull() ?: 0L) * den + g[2].toLong()) * per + den / 2) / den
        } else {
            // "1 hour 30 minutes", « 1 heure 30 », "1 h 15": the minutes after an hour count too, and « 1 h 1/2 » is 1 h 30.
            val den = g[7].toLongOrNull()?.takeIf { it > 0 }
            val extra = when {
                per != 3600L -> 0L
                g[6].isNotEmpty() -> if (den == null) return null else (g[6].toLong() * 3600 + den / 2) / den
                g[8].isNotEmpty() -> g[8].toLong() * 60
                else -> 0L
            }
            g[4].toLong() * per + extra
        }
        return s.takeIf { it in 1..86_400 }
    }
}
