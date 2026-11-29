// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-rem-3 R-3.4 (a side finding of audit #30's check): the brief says at most BriefComposer.MAX_REMINDERS (3)
 * reminders, then "and 1 more", but BriefReminders.markRead marks every due one read, so the one it never said is pruned
 * before the next brief and gone from the list too. Only the reminders the brief said are marked read.
 */
class BriefMarksWhatItSaidTest {
    private val zone = ZoneId.of("America/Halifax")
    private val today = LocalDate.of(2026, 11, 17)
    private val briefAt = ZonedDateTime.of(today, LocalTime.of(7, 0), zone).toInstant().toEpochMilli()

    private fun brief(list: List<BriefReminder>, day: LocalDate, lang: Lang): String? =
        BriefComposer.reminders(BriefReminders.due(list, day, zone).map { it.text }, lang)

    /** Reminders for this morning: what the brief says, then (marked read and pruned, as after a brief) tomorrow's. */
    private fun thisMorningThenTomorrow(words: List<String>, lang: Lang): Pair<String?, String?> {
        val list = words.fold(emptyList<BriefReminder>()) { l, w -> BriefReminders.add(l, w, today) }
        val said = brief(list, today, lang)
        val after = BriefReminders.prune(BriefReminders.markRead(list, today, zone, briefAt), today, zone)
        val tomorrow = today.plusDays(1)
        return said to brief(BriefReminders.prune(after, tomorrow, zone), tomorrow, lang)
    }

    // R-3.4, EN: "bring the passport", "call the vet", "water the plants" and "pay the hydro bill" for this morning. The brief
    // says three and "1 more"; tomorrow's brief says the fourth. Fails on the base: all four were marked read, so tomorrow's
    // brief has no reminders (null).
    @Test fun theReminderTheBriefDidNotSayIsSaidTomorrow() {
        val (said, tomorrow) = thisMorningThenTomorrow(listOf("bring the passport", "call the vet", "water the plants", "pay the hydro bill"), Lang.EN)
        assertTrue("this morning: $said", said!!.contains("water the plants"))
        assertFalse("this morning: $said", said.contains("pay the hydro bill"))
        assertTrue("tomorrow's brief doesn't say the reminder it skipped: $tomorrow", tomorrow?.contains("pay the hydro bill") == true)
    }

    // R-3.4, FR: « apporter le passeport », « appeler la vétérinaire », « arroser les plantes » and « payer la facture ».
    // Fails on the base the same way.
    @Test fun theReminderTheBriefDidNotSayIsSaidTomorrowInFrench() {
        val (said, tomorrow) = thisMorningThenTomorrow(listOf("apporter le passeport", "appeler la vétérinaire", "arroser les plantes", "payer la facture"), Lang.FR)
        assertTrue("this morning: $said", said!!.contains("arroser les plantes"))
        assertFalse("this morning: $said", said.contains("payer la facture"))
        assertTrue("tomorrow's brief doesn't say the reminder it skipped: $tomorrow", tomorrow?.contains("payer la facture") == true)
    }
}
