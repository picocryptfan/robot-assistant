// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import java.text.Normalizer

// Pure. named-timers: the phrases for Robot's own timers, English and French, read before the model and only while the
// timers are on (Settings › Routines). Setting needs a timer word and one length; asking, cancelling and stopping need a
// timer word or the name of a timer Robot keeps, so "how long is the drive" or "stop the music" are never taken.

sealed class TimerCommand {
    abstract val french: Boolean
    /** [name] as said, accents kept ("" unnamed). */
    data class Set(val name: String, val seconds: Long, override val french: Boolean) : TimerCommand()
    /** [name]: "" for every timer. */
    data class Left(val name: String, override val french: Boolean) : TimerCommand()
    /** [name]: "" for "the timer", [ALL] for every one. fix-143-tim-c: [nth] 1 the first read, 2 the second, -1 the last (0: none
     *  said); [at] the end time said, minutes past midnight, read on a 12-hour clock too (-1: none said). fix-143-tim-d:
     *  [seconds] the length it was set for (0: none said); [keep] the timer [name] is kept, the one other cancelled. */
    data class Cancel(val name: String, override val french: Boolean, val nth: Int = 0, val at: Int = -1, val seconds: Long = 0,
        val keep: Boolean = false) : TimerCommand()
    /** While one rings: [name] "" for every ringing one. */
    data class Stop(val name: String, override val french: Boolean) : TimerCommand()

    companion object { const val ALL = "*" }
}

object OwnTimerPhrases {
    private class Said(val shown: List<String>, val w: List<String>)

    private fun said(text: String): Said {
        // review-143-rc2-d: "1.5", « 1,5 » stay one word, so a decimal length is read whole.
        val shown = Regex("""\p{N}+[.,]\p{N}+|[\p{L}\p{N}]+""").findAll(text.lowercase()).map { it.value }.toList()
        return Said(shown, shown.map { spell(Normalizer.normalize(it, Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")) })
    }

    private val NOUNS_EN = setOf("timer", "timers") // l10n: not text (the words these phrases are found by, to the end of the file)
    private val NOUNS_FR = setOf("minuterie", "minuteries", "minuteur", "minuteurs")
    private val FR_WORDS = NOUNS_FR + setOf("arrete", "annule", "combien", "reste", "ca", "suffit", "pour", "les", "des", "mets", "regle", "secondes", "heure", "heures")

    private val NUM = mapOf("a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15,
        "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90, "un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "sept" to 7, "huit" to 8,
        "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12, "treize" to 13, "quatorze" to 14, "quinze" to 15, "seize" to 16, "vingt" to 20,
        "trente" to 30, "quarante" to 40, "cinquante" to 50, "soixante" to 60)
    private val TENS = setOf(20, 30, 40, 50, 60, 70, 80, 90, 10)
    // fix-cr-14-rem-2 (m15-1): number words the lengths don't read; one left over means a length read in part, the model's.
    private val NUMBER_WORDS = setOf("zero", "hundred", "hundreds", "thousand", "dozen", "cent", "cents", "mille", "vingts", "septante",
        "huitante", "octante", "nonante", "douzaine")
    private val UNIT = mapOf("second" to 1, "seconds" to 1, "sec" to 1, "secs" to 1, "seconde" to 1, "secondes" to 1, "minute" to 60,
        "minutes" to 60, "min" to 60, "mins" to 60, "mn" to 60, "hour" to 3600, "hours" to 3600, "hr" to 3600, "hrs" to 3600, "heure" to 3600,
        "heures" to 3600, "h" to 3600)

    /** A number at [i] ("9", "nine", "twenty five", « vingt et un », « dix sept »), and the index after it. */
    private fun number(w: List<String>, i: Int): Pair<Int, Int>? {
        val a = w.getOrNull(i) ?: return null
        val n = a.toIntOrNull()?.takeIf { it in 0..999 } ?: NUM[a] ?: return null
        if (n in TENS) {
            val j = if (w.getOrNull(i + 1) == "et" || w.getOrNull(i + 1) == "and") i + 2 else i + 1
            val u = NUM[w.getOrNull(j)]
            if (u != null && u in 1..9 && w.getOrNull(j + 1) in UNIT) return n + u to j + 1
        }
        return n to i + 1
    }

    /** A length at [i] ("9 minutes", "an hour and a half", "1 h 30", « une demi-heure »), in seconds, and the index after it. */
    fun duration(w: List<String>, i: Int): Pair<Long, Int>? {
        if (w.getOrNull(i) == "half" && w.getOrNull(i + 1) in setOf("an", "a") && w.getOrNull(i + 2) == "hour") return 1800L to i + 3
        val demi = if (w.getOrNull(i) in setOf("une", "un")) i + 1 else i
        if (w.getOrNull(demi) == "demi" && w.getOrNull(demi + 1) == "heure") return 1800L to demi + 2
        var total = 0L
        var at = i
        var last = 0
        while (true) {
            val dec = w.getOrNull(at)?.takeIf { it.contains('.') || it.contains(',') }?.replace(',', '.')?.toDoubleOrNull()
            val decUnit = UNIT[w.getOrNull(at + 1)]
            if (dec != null && decUnit != null) { total += Math.round(dec * decUnit); last = decUnit; at += 2; continue }
            val (n, j) = number(w, at) ?: break
            val unit = UNIT[w.getOrNull(j)] ?: run {
                // "1 hour 20", "2 minutes 30": the number after a unit is the next smaller one.
                if (last == 3600 && w.getOrNull(at)?.toIntOrNull() != null) { total += n * 60L; at = j }
                if (last == 60 && n in 1..59 && w.getOrNull(at)?.toIntOrNull() != null) { total += n; at = j }
                null
            } ?: break
            total += n.toLong() * unit
            last = unit
            at = j + 1
            if (w.getOrNull(at) in setOf("and", "et") && w.getOrNull(at + 1) in setOf("a", "une", "demie", "demi") && w.getOrNull(at + 2) in setOf("half", "demie", "demi", null)) {
                total += unit / 2
                at += if (w.getOrNull(at + 1) in setOf("demie", "demi")) 2 else 3
                break
            }
            if (w.getOrNull(at) in setOf("and", "et") && number(w, at + 1)?.let { (_, k) -> w.getOrNull(k) in UNIT } == true) at += 1
        }
        return if (total > 0 && at > i) total to at else null
    }

    private val LEAD = setOf("set", "start", "make", "put", "create", "give", "me", "please", "robot", "hey", "can", "could", "would", "you",
        "mets", "met", "regle", "lance", "part", "demarre", "programme", "fais", "moi", "peux", "pourrais", "tu", "s", "il", "te", "plait", "new", "nouvelle")
    private val CONNECT = setOf("a", "an", "the", "my", "for", "called", "named", "of", "on", "in", "une", "un", "la", "le", "les", "l", "de",
        "des", "du", "d", "pour", "appelee", "appele", "nommee", "nomme", "dans", "ma", "mon", "to")
    private val DENY = setOf("and", "then", "et", "puis", "remind", "reminder", "rappel", "rappelle", "alarm", "alarme", "wake", "reveille", "cancel",
        "annule", "how", "combien", "left", "reste", "every", "chaque", "tomorrow", "demain", "at", "jusqu", "text", "call", "message", "if", "when", "quand", "si")

    /** fix-known-fail-143-b: [a] the model set, read again from your words as the phrases read a timer: the name you gave it ("set
     *  another for 4 minutes for the eggs": eggs) and the length you said (phone-143-rc1 item 3: "23 hours" came as minutes=23).
     *  As called when your words give no timer length, or one past the longest timer. */
    fun keep(a: Action.SetTimer, heard: String): Action.SetTimer {
        val s = said(heard)
        if (s.w.isEmpty() || s.w.size > 20) return a
        val yours = (set(s) ?: set(s, STAND_IN))?.takeIf { it.seconds in 1..Durations.MAX_TIMER_S } ?: return a
        return a.copy(seconds = yours.seconds, name = a.name.ifEmpty { yours.name })
    }

    private val CORRECT = listOf(listOf("no"), listOf("non"), listOf("sorry"), listOf("actually"), listOf("wait"), listOf("i", "mean"),
        listOf("make", "it"), listOf("plutot"), listOf("pardon"), listOf("en", "fait"), listOf("oups"), listOf("oops"))

    private val CLOCK_BEFORE = setOf("à", "jusqu", "vers")

    // Only once the model has set a timer: "another", « une autre » stand for the timer word.
    private val STAND_IN = setOf("another", "one", "autre", "en")

    private fun set(s: Said, stand: Set<String> = emptySet()): TimerCommand.Set? {
        val w = s.w
        // fix-143-tim-c (TIM-3): "start another 2 hour timer for the roast": the timer word beside the stand-in is used too.
        val nouns = w.indices.filter { w[it] in NOUNS_EN || w[it] in NOUNS_FR || w[it] in stand }
        if (if (stand.isEmpty()) nouns.size != 1 else nouns.none { w[it] in stand }) return null
        val starts = w.indices.mapNotNull { i -> duration(w, i)?.let { i to it } }
        if (starts.isEmpty()) return null
        val (d0, d) = starts.first()
        var (seconds, d1) = d
        // A stand-in outside the length ("give me one minute" isn't one); the name comes after it ("wait another 5 minutes" isn't).
        val firstStand = nouns.firstOrNull { w[it] in stand && it !in d0 until d1 }
        if (stand.isNotEmpty() && firstStand == null) return null
        // fix-cr-14-rem-2 (s01-3): « à 15 h 30 », « vers 16 h » is a time of day, the model's (s.shown keeps the accent, so
        // English "a" isn't caught; « jusqu'a » typed without it is in DENY).
        if (d0 > 0 && s.shown[d0 - 1] in CLOCK_BEFORE && (d0 until d1).any { UNIT[w[it]] == 3600 }) return null
        // "10 minutes, no, 15": a correction's length, a bare number in the unit you said last.
        var c = d1
        while (CORRECT.any { k -> w.drop(c).take(k.size) == k }) c += CORRECT.first { k -> w.drop(c).take(k.size) == k }.size
        val fix = if (c == d1) null else duration(w, c) ?: number(w, c)?.takeIf { (_, k) -> k == w.size && w[c].toIntOrNull() != null }?.let { (n, k) ->
            // fix-review-143-rc2-e (3): "2 minutes 30, no, 45": the correction takes the last number's place (2 minutes 45), never
            // the unit's (45 minutes); a length it can't make whole goes to the model.
            if (d1 - d0 >= 3 && w[d1 - 1].toIntOrNull() != null && w[d1 - 2] in UNIT) {
                val again = w.subList(d0, d1 - 1) + w[c]
                return@let duration(again, 0)?.takeIf { it.second == again.size }?.let { it.first to k } ?: return null
            }
            val unit = (d0 until d1).lastOrNull { w[it] in UNIT }?.let { UNIT[w[it]] } ?: return null
            n.toLong() * unit to k
        }
        val corrected = if (fix != null) (d1 until c).toSet() else emptySet()
        if (fix != null) { seconds = fix.first; d1 = fix.second }
        if (starts.any { it.first >= d1 }) return null
        val used = (d0 until d1).toSet() + nouns + corrected
        var lead = 0
        while (lead < w.size && lead !in used && w[lead] in LEAD + CONNECT) lead++
        val rest = w.indices.filter { it >= lead && it !in used && w[it] !in CONNECT && !(w[it] in LEAD && it < nouns[0] && it < d0) }
        // "5 minute timer": the unit as an adjective is the length's.
        if (rest.any { w[it] in DENY || w[it] in UNIT }) return null
        // A number left over is a length Robot didn't read whole: the model's, never a name ("no 15", "30").
        if (rest.any { r -> w[r] in NUM || w[r] in NUMBER_WORDS || w[r].any { it.isDigit() } }) return null
        if (rest.size > 4 || (rest.isNotEmpty() && rest.last() - rest.first() + 1 != rest.size)) return null
        if (firstStand != null && rest.any { it < firstStand }) return null
        val french = nouns.any { w[it] in NOUNS_FR || w[it] == "autre" }
        return TimerCommand.Set(rest.joinToString(" ") { s.shown[it] }, seconds, french)
    }

    private val LEFT_LEADS = listOf(listOf("how", "long"), listOf("how", "much", "time"), listOf("how", "much", "longer"), listOf("how", "many", "minutes"),
        listOf("time", "left"), listOf("il", "reste", "combien"), listOf("combien", "de", "temps"), listOf("combien", "reste"), listOf("combien", "il", "reste"),
        listOf("combien", "de", "minutes"), listOf("reste", "combien"))
    private val LEFT_FILL = setOf("is", "are", "left", "on", "the", "my", "for", "until", "till", "there", "remaining", "still", "to", "go", "done", "ready",
        "be", "will", "it", "of", "before", "with", "s", "t", "il", "reste", "a", "au", "aux", "pour", "sur", "la", "le", "les", "l", "de", "des", "du",
        "d", "ma", "mon", "mes", "temps", "encore", "avant", "que", "qu", "soit", "soient", "pret", "prete", "prets", "pretes", "est", "sont", "y", "en",
        "ce", "minutes", "please", "robot", "time", "longer", "much", "long", "how", "combien", "my", "your", "what", "s")
    private val CANCEL_LEADS = listOf(listOf("cancel"), listOf("delete"), listOf("remove"), listOf("clear"), listOf("stop"), listOf("turn", "off"),
        listOf("switch", "off"), listOf("end"), listOf("annule"), listOf("annuler"), listOf("arrete"), listOf("arreter"), listOf("supprime"),
        listOf("enleve"), listOf("efface"), listOf("eteins"), listOf("stoppe"))
    private val CANCEL_FILL = setOf("the", "my", "a", "for", "on", "of", "it", "please", "robot", "le", "la", "les", "l", "de", "des", "du", "d", "ma", "mon",
        "mes", "pour", "sur", "ca", "off", "now", "maintenant", "tes", "your")
    private val ALL = setOf("all", "every", "toutes", "tous", "tout")
    private val EXCEPT = setOf("except", "but", "besides", "sauf", "excepte", "hormis")
    private val NEG = setOf("not", "dont", "never", "pas", "jamais", "ne", "n")

    // fix-143-tim-c (two timers): which one ("cancel the first timer", "the one ending at 11:48", « la deuxième »).
    private val NTH = mapOf("first" to 1, "1st" to 1, "premiere" to 1, "premier" to 1, "second" to 2, "2nd" to 2, "seconde" to 2,
        "deuxieme" to 2, "third" to 3, "3rd" to 3, "troisieme" to 3, "last" to -1, "derniere" to -1, "dernier" to -1)
    private val AT_FILL = setOf("that", "which", "ends", "ending", "end", "finishes", "finishing", "rings", "ringing", "goes", "off", "at",
        "qui", "sonne", "finit", "termine", "se", "a", "vers", "one", "h", "am", "pm")

    /** The end time in [rest] ("ends at 11:48", « qui sonne à 14 h 05 »), minutes past midnight, or null. */
    private fun clock(s: Said, rest: List<Int>): Int? {
        val n = rest.filter { s.w[it] !in AT_FILL }
        if (n.isEmpty() || n.size > 2 || n.any { s.w[it].toIntOrNull() == null }) return null
        if (n.size == 1 && rest.none { s.w[it] in setOf("at", "a", "h", "am", "pm", "vers") }) return null
        var h = s.w[n[0]].toInt()
        val m = n.getOrNull(1)?.let { s.w[it].toInt() } ?: 0
        if (h !in 0..23 || m !in 0..59) return null
        if (rest.any { s.w[it] == "pm" } && h < 12) h += 12
        return h * 60 + m
    }

    // fix-143-tim-c: one letter off ("anothr", "cancle", "frist") is the word these phrases read, for a word they don't know.
    private val SPELL = listOf("another", "cancel", "first", "second", "premiere", "deuxieme", "derniere")
    private val KNOWN by lazy { NUM.keys + UNIT.keys + NUMBER_WORDS + NOUNS_EN + NOUNS_FR + LEAD + CONNECT + DENY + LEFT_FILL + CANCEL_FILL + NTH.keys + AT_FILL }
    private fun spell(w: String): String =
        if (w.length < 5 || w in SPELL || w in KNOWN || w.any { it.isDigit() }) w else SPELL.firstOrNull { near(w, it) } ?: w

    /** [t]'s words (as LightFollowUp.norm leaves them, a space between), a word one letter off read as the word. */
    fun spelled(t: String): String = t.split(' ').joinToString(" ") { spell(it) }

    /** One letter added, dropped, changed, or two side by side swapped. */
    private fun near(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length == b.length) {
            val d = a.indices.filter { a[it] != b[it] }
            return d.size == 1 || (d.size == 2 && d[1] == d[0] + 1 && a[d[0]] == b[d[1]] && a[d[1]] == b[d[0]])
        }
        val (s, l) = if (a.length < b.length) a to b else b to a
        if (l.length - s.length != 1) return false
        val i = s.indices.firstOrNull { s[it] != l[it] } ?: s.length
        return s.substring(i) == l.substring(i + 1)
    }

    private fun after(w: List<String>, leads: List<List<String>>): Int {
        var i = 0
        while (i < w.size && w[i] in setOf("hey", "robot", "please", "ok", "okay", "can", "could", "you", "tu", "peux")) i++
        return leads.firstOrNull { l -> w.drop(i).take(l.size) == l }?.let { i + it.size } ?: -1
    }

    private fun matches(name: String, names: List<String>): Boolean {
        val k = OwnTimers.key(name)
        return k.isNotEmpty() && names.any { n -> OwnTimers.key(n).let { it.isNotEmpty() && (it == k || it.split(' ').containsAll(k.split(' ')) || k.split(' ').containsAll(it.split(' '))) } }
    }

    private fun french(s: Said): Boolean = s.w.any { it in FR_WORDS }

    private fun left(s: Said, names: List<String>): TimerCommand.Left? {
        val a = after(s.w, LEFT_LEADS).takeIf { it >= 0 } ?: return null
        val noun = s.w.any { it in NOUNS_EN || it in NOUNS_FR }
        val rest = (a until s.w.size).filter { s.w[it] !in LEFT_FILL && s.w[it] !in NOUNS_EN && s.w[it] !in NOUNS_FR }
        val name = rest.joinToString(" ") { s.shown[it] }
        return when {
            name.isEmpty() -> if (noun || s.w.any { it == "left" || it == "reste" || it == "remaining" }) TimerCommand.Left("", french(s)) else null
            matches(name, names) -> TimerCommand.Left(name, french(s))
            else -> null
        }
    }

    private fun cancel(s: Said, names: List<String>): TimerCommand.Cancel? {
        val a = after(s.w, CANCEL_LEADS).takeIf { it >= 0 } ?: return null
        val noun = s.w.any { it in NOUNS_EN || it in NOUNS_FR }
        val rest = (a until s.w.size).filter { s.w[it] !in CANCEL_FILL && s.w[it] !in NOUNS_EN && s.w[it] !in NOUNS_FR }
        if (rest.isNotEmpty() && rest.all { s.w[it] in ALL }) return if (noun) TimerCommand.Cancel(TimerCommand.ALL, french(s)) else null
        if (noun) rest.filter { s.w[it] != "one" }.singleOrNull()?.let { NTH[s.w[it]] }?.let { return TimerCommand.Cancel("", french(s), nth = it) }
        if (noun) clock(s, rest)?.let { return TimerCommand.Cancel("", french(s), at = it) }
        // fix-143-tim-d (check-fix-143-tim-c High 8): "not the roast", "don't…" is never the roast's name: the model's; "except the
        // roast" keeps it. "the 10-minute one" by its length.
        if (rest.any { s.w[it] in NEG }) return null
        val but = rest.indexOfFirst { s.w[it] in EXCEPT }
        if (but >= 0) return if (noun && but == 0 && rest.size > 1)
            TimerCommand.Cancel(rest.drop(1).joinToString(" ") { s.shown[it] }, french(s), keep = true) else null
        if (noun) rest.filter { s.w[it] != "one" && s.w[it] != "long" }.takeIf { it.isNotEmpty() && it.last() - it.first() + 1 == it.size }
            ?.let { r -> duration(s.w, r.first())?.takeIf { it.second == r.last() + 1 } }?.let { return TimerCommand.Cancel("", french(s), seconds = it.first) }
        val name = rest.joinToString(" ") { s.shown[it] }
        return when {
            name.isEmpty() -> if (noun) TimerCommand.Cancel("", french(s)) else null
            matches(name, names) || (noun && rest.size <= 4) -> TimerCommand.Cancel(name, french(s))
            else -> null
        }
    }

    private val STOP = setOf("stop", "stop it", "stop that", "stop the timer", "stop timer", "stop the alarm", "stop ringing", "stop the ringing",
        "dismiss", "dismiss it", "ok stop", "okay stop", "ok", "okay", "enough", "quiet", "silence", "shut up", "turn it off", "that s enough",
        "arrete", "arrete ca", "arrete la", "arrete de sonner", "arrete l alarme", "stop ca", "c est bon", "ca suffit", "tais toi", "ok arrete")
    private val STOP_FR = setOf("arrete", "ca", "c", "suffit", "tais", "sonner", "alarme")

    private fun stop(s: Said, ringing: List<String>): TimerCommand.Stop? {
        val w = s.w.dropWhile { it == "hey" || it == "robot" }.filter { it != "please" && it != "robot" }
        val fr = french(s) || w.any { it in STOP_FR }
        if (w.joinToString(" ") in STOP) return TimerCommand.Stop("", fr)
        val c = cancel(Said(s.shown, s.w), ringing) ?: return null
        return when {
            // fix-cr-14-rem-2 (m05-2): "all" is every timer, ringing or running: route() goes on to cancel().
            c.name == TimerCommand.ALL || c.nth != 0 || c.at >= 0 || c.seconds > 0 || c.keep -> null
            c.name == "" -> TimerCommand.Stop("", fr)
            matches(c.name, ringing) -> TimerCommand.Stop(c.name, fr)
            else -> null
        }
    }

    /**
     * What [text] asks of Robot's own timers, or null. [names]: the timers Robot keeps (running or ringing; "" unnamed),
     * [ringing]: those ringing now.
     */
    fun route(text: String, names: List<String>, ringing: List<String>): TimerCommand? {
        val s = said(text)
        if (s.w.isEmpty() || s.w.size > 20) return null
        if (ringing.isNotEmpty()) stop(s, ringing)?.let { return it }
        set(s)?.let { return it }
        if (names.isEmpty()) return null
        // fix-143-tim-c (TIM-3): while one of Robot's own timers is kept, "set another for 2 hours for the roast" is a second one.
        return left(s, names) ?: cancel(s, names) ?: set(s, STAND_IN)
    }
}
