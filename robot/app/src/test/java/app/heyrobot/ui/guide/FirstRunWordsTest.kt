package app.heyrobot.ui.guide

import app.heyrobot.core.update.UpdateSettings
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * polish-mkt-1 M-1.3 and M-1.4 (docs/plans/2.0-marketable.md): the first words you read, as the app shows them, in English and
 * in French: the welcome page, and why Robot asks to send notifications.
 */
class FirstRunWordsTest {
    private fun welcome(dir: String) = listOf("guide_welcome_2", "guide_welcome_privacy").joinToString(" ") { GuideWords.text(dir, it) }

    // M-1.3: the daily update check is on from the start (UpdateSettings.autoCheck, UpdateFiles.kt), so the welcome names it
    // before anything else that goes online. Fails on the base: guide_welcome_2 says Robot goes online only when you ask, and
    // neither line names updates (« mise à jour »).
    @Test fun theWelcomeNamesTheUpdateCheckFirstInEnglish() = updateFirst("values", Regex("(?i)update"), listOf("when you ask", "weather"))
    @Test fun theWelcomeNamesTheUpdateCheckFirstInFrench() =
        updateFirst("values-fr-rCA", Regex("(?i)mises? à jour"), listOf("quand tu demandes", "météo"))

    private fun updateFirst(dir: String, update: Regex, others: List<String>) {
        assertTrue("the daily update check is on by default", UpdateSettings().autoCheck)
        val w = welcome(dir)
        val at = update.find(w)?.range?.first ?: -1
        assertTrue("$dir: the welcome doesn't name the daily update check: $w", at >= 0)
        for (o in others) w.indexOf(o, ignoreCase = true).takeIf { it >= 0 }?.let { assertTrue("$dir: “$o” comes before the update check: $w", at < it) }
    }

    // M-1.4: why Robot asks to send notifications, on Home (home_allow_mic_why) and in Settings' setup list
    // (settings_setup_notifications_todo), names your reminders, which post as notifications. Fails on the base: both name only
    // the restart warning, whose own words ("the restart reminder", « le rappel après un redémarrage ») don't count.
    @Test fun homeSaysNotificationsAreForRemindersInEnglish() = remindersNamed("values", "home_allow_mic_why", EN_REMINDERS)
    @Test fun homeSaysNotificationsAreForRemindersInFrench() = remindersNamed("values-fr-rCA", "home_allow_mic_why", FR_REMINDERS)
    @Test fun setupSaysNotificationsAreForRemindersInEnglish() = remindersNamed("values", "settings_setup_notifications_todo", EN_REMINDERS)
    @Test fun setupSaysNotificationsAreForRemindersInFrench() = remindersNamed("values-fr-rCA", "settings_setup_notifications_todo", FR_REMINDERS)

    private fun remindersNamed(dir: String, name: String, reminders: Regex) {
        val reason = GuideWords.text(dir, name)
        assertTrue("$dir: $name doesn't name reminders: $reason", reminders.containsMatchIn(reason))
    }

    private companion object {
        // Reminders other than the restart warning's own words, "restart reminder" and « rappel après un redémarrage ».
        val EN_REMINDERS = Regex("(?i)(?<!restart )\\bremind")
        val FR_REMINDERS = Regex("(?i)\\brappel\\w*+(?!\\s+après un redémarrage)")
    }
}
