// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.today

import app.heyrobot.Repo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * polish-rem-3 R-3.3 (audit #30): in the morning Today shows "Reminder: bring the passport" / « Rappel : apporter le
 * passeport ». A tap opens the list that holds it, and after the brief said it that list still shows it, as Today does
 * until midnight. The tap is wired in TodayHome, a private composable, and the list's filter sits inside
 * BriefSettingsScreen; the app's unit tests have no Robolectric or Compose rule, so these read the code, as
 * TodayCarBesideTest does.
 */
class TodayReminderRowTest {
    private fun read(path: String) = File(Repo.root, path).readText()
    private val today = read("app/src/main/java/app/heyrobot/ui/today/TodayScreen.kt")
    private val routines = read("app/src/main/java/app/heyrobot/ui/settings/RoutinesSettings.kt")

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

    // R-3.3, EN and FR: the row's tap. Fails on the base: openReminders opens Page.Settings(SettingsRoutes.ROUTINES), a page
    // with only the Morning brief row on it; the list is on RoutineRoutes.BRIEF.
    @Test fun todaysReminderRowOpensTheBriefRemindersList() {
        assertTrue(string("values", "today_reminder").orEmpty().startsWith("Reminder"))
        assertTrue(string("values-fr-rCA", "today_reminder").orEmpty().startsWith("Rappel"))
        val at = today.indexOf("openReminders = {")
        assertTrue("no openReminders = { … } in TodayScreen.kt", at >= 0)
        val tap = today.substring(at, today.indexOf('}', at) + 1)
        assertTrue("Today's reminder row opens $tap, not the reminders list (RoutineRoutes.BRIEF)", tap.contains("RoutineRoutes.BRIEF"))
    }

    // R-3.3: after "brief me" said it, the list still shows it rather than "None waiting" / « Aucun en attente ». Fails on the
    // base: the list keeps only readAt == null while Today shows due(), which keeps the ones read today.
    @Test fun theBriefListStillShowsAReminderSaidToday() {
        val screen = need(routines, "fun BriefSettingsScreen(")
        assertFalse("the reminders list hides the ones the brief said today (readAt == null)", screen.contains("readAt == null"))
    }
}
