// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.routines

import app.heyrobot.Repo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * polish-rem-3 R-3.1 (audit #12, high): "Remind me to take the bins out when I unlock" / « Rappelle-moi de sortir les
 * poubelles quand je déverrouille ». When the moment comes its notice is noticed (sound, vibration, heads-up, a reminder's
 * category, a channel of its own), and while Robot can't post it the reminder isn't spent: it stays listed for the next
 * time. The app's unit tests have no Robolectric (junit and org.json only), so these read the code the notice and the
 * step are built from, as TodayCarBesideTest does; the channel's id and names are the builder's to choose.
 */
class MomentNoticeReachesYouTest {
    private fun read(path: String) = File(Repo.root, path).readText()
    private val notices = read("app/src/main/java/app/heyrobot/assistant/routines/RoutineSpeakingService.kt")
    private val hub = read("app/src/main/java/app/heyrobot/assistant/routines/RoutineHub.kt")
    private val sysNotices = read("app/src/main/java/app/heyrobot/sys/Notices.kt")

    /** The block of the first function declared as [head]: its first "{" to the matching "}"; null when there's none. */
    private fun body(src: String, head: String): String? {
        val at = src.indexOf(head)
        if (at < 0) return null
        val open = src.indexOf('{', at)
        var depth = 0
        for (i in open until src.length) when (src[i]) {
            '{' -> depth++
            '}' -> if (--depth == 0) return src.substring(open, i + 1)
        }
        return src.substring(open)
    }

    private fun need(src: String, head: String): String = body(src, head) ?: error("no $head")

    /** A string's text in res/[dir] (any strings_*.xml catalog), or null. */
    private fun string(dir: String, name: String): String? = File(Repo.root, "app/src/main/res/$dir").listFiles().orEmpty()
        .filter { it.name.startsWith("strings") }
        .firstNotNullOfOrNull { f -> Regex("<string name=\"$name\">([^<]*)</string>").find(f.readText())?.groupValues?.get(1) }

    /** The channel the moment notice is posted on: its id, and the code that makes it (to the end of its `apply { }`). */
    private fun momentChannel(): Pair<String, String> {
        val ch = Regex("Notification\\.Builder\\(\\s*ctx\\s*,\\s*([\\w.]+)\\s*\\)").find(need(notices, "fun moment("))?.groupValues?.get(1)
        assertNotNull("the moment notice names no channel", ch)
        // polish-rem-3-c L1: a const set to sys/Notices.kt's (CHANNEL_REMINDERS = Notices.REMINDERS_CHANNEL) resolves there,
        // and an id this can't read fails, so the "not routines" check below never compares a name.
        fun constIn(src: String, name: String) = Regex("const val ${Regex.escape(name)}\\s*=\\s*(\"[^\"]+\"|Notices\\.\\w+)").find(src)?.groupValues?.get(1)
        val value = if (ch!!.startsWith("Notices.")) ch else constIn(notices, ch)
        val id = when {
            value == null -> null
            value.startsWith("\"") -> value.trim('"')
            else -> constIn(sysNotices, value.removePrefix("Notices."))?.takeIf { it.startsWith("\"") }?.trim('"')
        }
        assertNotNull("the moment notice's channel $ch has no id this test can read (a literal, or a sys/Notices.kt const)", id)
        val made = Regex("NotificationChannel\\(\\s*${Regex.escape(ch)}\\s*,").find(notices)
        assertNotNull("no NotificationChannel($ch, …)", made)
        val from = made!!.range.first
        val end = notices.indexOf("})", from).let { if (it < 0) minOf(notices.length, from + 600) else it + 2 }
        return id!! to notices.substring(from, end)
    }

    // R-3.1: the moment's notice is heard and felt. Fails on the base: it goes on "routines", the brief's channel, made
    // IMPORTANCE_DEFAULT with setSound(null, null) and no vibration, and neither notice sets CATEGORY_REMINDER.
    @Test fun aMomentReminderComesWithSoundVibrationAndItsOwnChannel() {
        val (id, made) = momentChannel()
        assertFalse("reminders share the \"$id\" channel: Android keeps an existing channel's sound and importance, and muting it mutes them",
            id == "routines" || id == "routine_speaking")
        assertTrue("the reminders channel isn't IMPORTANCE_HIGH: $made", made.contains("IMPORTANCE_HIGH"))
        assertFalse("the reminders channel has no sound: $made", made.contains("setSound(null, null)"))
        assertTrue("the reminders channel doesn't vibrate: $made", made.contains("enableVibration(true)"))
        for (fn in listOf("fun moment(", "fun lockedMoment(")) assertTrue("$fn sets no CATEGORY_REMINDER", need(notices, fn).contains("CATEGORY_REMINDER"))
    }

    // R-3.1, EN and FR: in Android's settings the channel says it is for reminders. Fails on the base: "Routines" / « Routines »
    // and "Things a routine left for you to tap, and routines that couldn't speak.", no word of reminders.
    @Test fun theRemindersChannelSaysSoInEnglishAndFrench() {
        val keys = Regex("R\\.string\\.(\\w+)").findAll(momentChannel().second).map { it.groupValues[1] }.toList()
        assertTrue("the channel has no name in the catalogs", keys.isNotEmpty())
        val en = keys.mapNotNull { string("values", it) }.joinToString(" / ")
        val fr = keys.mapNotNull { string("values-fr-rCA", it) }.joinToString(" / ")
        assertTrue("EN: $en", en.contains("remind", ignoreCase = true))
        assertTrue("FR: $fr", fr.contains("rappel", ignoreCase = true))
    }

    // R-3.1: with Robot's notifications off or the channel muted, "when I unlock" passes and the reminder waits for the next
    // time, still listed. Fails on the base: momentsStep holds reminders back only for PhoneLockNow.someoneElse, writes the
    // ones that went off out of moments.json, then RoutineNotices.notify swallows the failure: spent unseen.
    @Test fun aReminderRobotCannotPostIsKeptForTheNextTime() {
        val step = need(hub, "fun momentsStep(")
        val helpers = Regex("RoutineNotices\\.(\\w+)\\(").findAll(step).map { it.groupValues[1] }.toSet() - "moment"
        val asks = step.contains("Notices.allowed(") || helpers.any { body(notices, "fun $it(")?.contains("Notices.allowed(") == true }
        assertTrue("momentsStep spends reminders without asking sys/Notices.allowed whether their notice can be posted", asks)
        // polish-rem-3-c L2: the answer holds them: it feeds `blocked`, and only `gone`, empty while blocked, leaves the file
        // and is posted. A step that asks and ignores the answer fails here.
        val askers = helpers.filter { body(notices, "fun $it(")?.contains("Notices.allowed(") == true }.map { "RoutineNotices.$it(" } + "Notices.allowed("
        val blocked = Regex("val blocked\\s*=([^\\n]*)").find(step)?.groupValues?.get(1).orEmpty()
        assertTrue("momentsStep's `blocked` doesn't take the answer: $blocked", askers.any { Regex("!\\s*${Regex.escape(it)}").containsMatchIn(blocked) })
        assertTrue("a blocked step still spends what went off", Regex("gone\\s*=\\s*if\\s*\\(\\s*blocked\\s*\\)\\s*emptyList\\(\\)").containsMatchIn(step))
        assertTrue("the file isn't written with `gone` as what went off", step.contains("s.copy(now = gone)"))
        assertTrue("notices go out for more than `gone`", Regex("for\\s*\\(\\s*r\\s+in\\s+gone\\s*\\)\\s*RoutineNotices\\.moment\\(").containsMatchIn(step))
    }

    // polish-rem-3-c L4: Robot paused by Focus mode or an app timer posts the notice hidden; that counts as blocked, as a muted
    // channel does, so the reminder waits. Fails on a0d6fb81a: nothing reads areNotificationsPaused(). (Robolectric 4.17 has
    // no shadow for it, so this reads the code too.)
    @Test fun aReminderWhileRobotIsPausedIsKeptToo() {
        val asks = need(notices, "fun momentsAllowed(")
        assertTrue("momentsAllowed doesn't count Robot paused as blocked: $asks", Regex("!\\s*Notices\\.paused\\(").containsMatchIn(asks))
        val paused = need(sysNotices, "fun paused(")
        assertTrue("Notices.paused doesn't ask Android: $paused", paused.contains("areNotificationsPaused()"))
        val failed = sysNotices.substring(sysNotices.indexOf("fun paused(")).let { it.substring(it.indexOf("catch")).take(80) }
        assertTrue("Notices.paused spends the reminder on an error: $failed", Regex("\\btrue\\s*\\}").containsMatchIn(failed))
    }
}
