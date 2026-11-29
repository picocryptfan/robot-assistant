// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.wiki

import java.time.LocalDate

// Pure. fix-wiki-followups-143 (tester-wiki-143, WK-1 and WK-3): ages and spans counted in code from the dates an article
// gives, never the model's number. A date may have its year alone, or its year and month; with a part missing on either
// side the count gives both values it could be ("33 or 34"), never one alone.
object WikiDates {
    data class Day(val year: Int, val month: Int? = null, val day: Int? = null) {
        override fun toString() = listOfNotNull(year.toString(), month?.let { "%02d".format(it) }, day?.let { "%02d".format(it) }).joinToString("-")
    }

    private val MONTHS_EN = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december") // l10n: not text (words matched)
    private val MONTHS_FR = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre") // l10n: not text (words matched)
    private val M = (MONTHS_EN + MONTHS_FR + "fevrier" + "aout" + "decembre").joinToString("|")
    // fix-wiki-review-143 (5, 6): a year alone has 4 digits and is no part of a measure ("553.3 m", "1,815 ft"); a date
    // followed by an era (BC, av. J.-C.) is none.
    private const val ERA = "\\s*(?:BCE?|B\\.\\s?C\\.(?:E\\.)?|av(?:\\.|ant) J\\.?-?C\\.?)" // l10n: not text (a pattern)
    private val ERA_IN = Regex("(?i)(?<![\\p{L}])$ERA(?![\\p{L}])")
    private val DATE = Regex("(?i)(?<![\\p{L}\\d])(?<!\\d[.,])(?:(\\d{1,2})(?:er)? ($M) (\\d{3,4})|($M) (\\d{1,2}), (\\d{3,4})|($M) (\\d{3,4})|(\\d{4}))(?![\\p{L}\\d])(?![.,]\\d)(?!$ERA(?![\\p{L}]))(?!\\s?(?:m|km|ft|feet|metres?|meters?|mètres?|kg|%)(?![\\p{L}]))")

    private fun month(name: String): Int {
        val n = name.lowercase()
        return when (n) { "fevrier" -> 2; "aout" -> 8; "decembre" -> 12; else -> (MONTHS_EN.indexOf(n).takeIf { it >= 0 } ?: MONTHS_FR.indexOf(n)) + 1 }
    }

    private fun of(m: MatchResult): Day? {
        val g = m.groupValues
        val d = when {
            g[1].isNotEmpty() -> Day(g[3].toInt(), month(g[2]), g[1].toInt())
            g[4].isNotEmpty() -> Day(g[6].toInt(), month(g[4]), g[5].toInt())
            g[7].isNotEmpty() -> Day(g[8].toInt(), month(g[7]))
            else -> Day(g[9].toInt())
        }
        return d.takeIf { it.year in 100..2999 && (it.day == null || it.day in 1..31) }
    }

    /** Every date in [text], in order: "30 November 1874", "November 30, 1874", "1er juillet 1873", "June 1908", "1908". */
    fun all(text: String): List<Day> = DATE.findAll(text).mapNotNull(::of).toList()

    fun today(d: LocalDate) = Day(d.year, d.monthValue, d.dayOfMonth)

    /** Whole years from [from] to [to], the anniversary checked to the day: one value, or two when a part is missing. */
    fun years(from: Day, to: Day): IntRange {
        val y = to.year - from.year
        val passed: Boolean? = when {
            from.month == null || to.month == null -> null
            from.month != to.month -> to.month > from.month
            from.day == null || to.day == null -> null
            else -> to.day >= from.day
        }
        return when (passed) { true -> y..y; false -> (y - 1)..(y - 1); null -> (y - 1)..y }
    }

    /** "24 April 1942", « 24 avril 1942 », "June 1908", "1908". */
    fun said(d: Day, lang: String): String {
        val names = if (lang == "fr") MONTHS_FR else MONTHS_EN
        val m = d.month?.let { names[it - 1].let { n -> if (lang == "fr") n else n.replaceFirstChar(Char::uppercase) } }
        val day = d.day?.let { if (lang == "fr" && it == 1) "1er" else "$it" } // l10n: not text (a date's form)
        return listOfNotNull(day, m, d.year.toString()).joinToString(" ")
    }

    /** "67", "33 or 34", « 33 ou 34 ». */
    fun count(r: IntRange, lang: String): String = if (r.first == r.last) "${r.first}" else "${r.first} ${if (lang == "fr") "ou" else "or"} ${r.last}" // l10n: not text (a number's form)

    private val DASH = Regex("[–—]|(?<![\\p{L}])-(?![\\p{L}])")
    private val DEATH = Regex("(?i)(?<![\\p{L}])(?:died|d\\.|deceased|passed away|passed on|mort|morte|d[ée]c[ée]d[ée]e?|d[ée]c[èe]s|disparue?)(?![\\p{L}])|†") // l10n: not text (a pattern)
    // fix-review-143-rc2-d (3): a dash with words after it is a death, read or not.
    private val DASH_ON = Regex("(?:[–—]|(?<![\\p{L}])-(?![\\p{L}]))\\s*[\\p{L}\\d]")
    private val TAG = Regex("<[^>]*>")
    private val SPACE = Regex("[\\s\\u00A0\\u202F]+")
    private val PAREN = Regex("\\(([^()]{0,160})\\)")
    private val BORN_FR = Regex("(?i)n[ée]e? le ((?:1er|\\d{1,2}) \\p{L}+ \\d{3,4})")
    private val DIED_FR = Regex("(?i)(?:mort|morte|d[ée]c[ée]d[ée]e?) le ((?:1er|\\d{1,2}) \\p{L}+ \\d{3,4})")
    private val BORN_EN = Regex("(?i)\\bborn (?:on )?((?:\\d{1,2} \\p{L}+ \\d{3,4})|(?:\\p{L}+ \\d{1,2}, \\d{3,4}))")
    private val DIED_EN = Regex("(?i)\\bdied (?:on )?((?:\\d{1,2} \\p{L}+ \\d{3,4})|(?:\\p{L}+ \\d{1,2}, \\d{3,4}))")
    private val PUBLISHED = Regex("(?i)\\b(?:publication date|first published|published|released|came out|publi[ée]e?s?|paru(?:e|s)?|parution)(?: (?:in|on|en|le|au|à|by [^.]{0,60}? in))? ((?:(?:1er|\\d{1,2}) )?(?:\\p{L}+ )?\\d{3,4})")

    /** An article's text, tags dropped, spaces made plain. */
    fun text(html: String): String = SPACE.replace(TAG.replace(html, " ").replace("&nbsp;", " ").replace("&#160;", " ").replace("&ndash;", "–").replace("&amp;", "&"), " ")

    /** A person's birth and death in [text] (an article's lead): its first bracket with a full date, or « née le … morte le … ». */
    fun lifespan(text: String): Pair<Day, Day?>? {
        val head = text.take(3000)
        PAREN.findAll(head).forEach { p ->
            if (ERA_IN.containsMatchIn(p.groupValues[1])) return null
            val b = p.groupValues[1]
            val ms = DATE.findAll(b).filter { of(it) != null }.toList()
            val ds = ms.map { of(it)!! }
            if (ds.isNotEmpty() && ds[0].day != null) {
                // fix-review-143-rc2 (3): the second date is the death with a dash between the two, or a death's word before
                // it ("born …; died …", « mort le … »); a death named whose date can't be read: can't tell (null).
                val after = b.substring(ms[0].range.last + 1)
                val between = ms.getOrNull(1)?.let { b.substring(ms[0].range.last + 1, it.range.first) }
                return when {
                    between != null && (DASH.containsMatchIn(between) || DEATH.containsMatchIn(between)) -> ds[0] to ds[1]
                    DEATH.containsMatchIn(between ?: after) || DASH_ON.containsMatchIn(between ?: after) -> null
                    else -> ds[0] to null
                }
            }
        }
        val bornAt = BORN_FR.find(head) ?: BORN_EN.find(head) ?: return null
        if (ERA_IN.containsMatchIn(head.substring(bornAt.range.first, minOf(head.length, bornAt.range.last + 200)))) return null
        val born = all(bornAt.groupValues[1]).firstOrNull() ?: return null
        return born to (DIED_FR.find(head) ?: DIED_EN.find(head))?.let { all(it.groupValues[1]).firstOrNull() }
    }

    /** When a book or a work first came out, from [text] (its article): "published in June 1908", « publié en 1862 ». */
    fun published(text: String): Day? = (PUBLISHED.findAll(text.take(6000)) + YEAR_WORK.findAll(text.take(6000))).sortedBy { it.range.first }
        .firstNotNullOfOrNull { m -> all(m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: "").firstOrNull() }

    // fix-wiki-review-143: a lead says "is a 1908 novel" (Anne of Green Gables), « est un roman de 1862 ».
    private val YEAR_WORK = Regex("(?i)\\b(?:is|was) an? (\\d{4}) (?:novel|book|poem|play|painting|film|album|song|short story|collection)|\\best une? (?:roman|livre|poème|pièce|tableau|film|album) de (\\d{4})") // l10n: not text (a pattern)
}
