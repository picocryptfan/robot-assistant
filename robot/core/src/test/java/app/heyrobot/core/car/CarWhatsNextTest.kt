// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.i18n.Lang
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * polish-car-8 C-8.2 (docs/ops/reports/polish-car-mode-findings.md): "what's next?" / « c'est quoi la suite ? » in the
 * car at 4:40 PM, during a 9-to-5 "Shift", with "Dentist" at 5:30 PM at a place. Robot names the dentist, its time and
 * its place; a whole hour in French is « 17 h ». The line is what car mode says aloud (WhatsNext.line).
 *
 * Fails on the base: WhatsNext.lineText (CarSetup.kt:69-77) takes the earliest event not yet over, so the shift under
 * way wins ("Now: Shift." / « En ce moment : Shift. »), the place is never said, and French reads « 17 h 00 ».
 */
class CarWhatsNextTest {
    private val zone = ZoneId.of("America/Halifax")
    private fun at(h: Int, m: Int): ZonedDateTime = ZonedDateTime.of(2026, 11, 27, h, m, 0, 0, zone)
    private fun ms(h: Int, m: Int) = at(h, m).toInstant().toEpochMilli()
    private fun event(title: String, from: Pair<Int, Int>, to: Pair<Int, Int>, place: String? = null) =
        CalendarEvent(ms(from.first, from.second), ms(to.first, to.second), false, title, place)

    private val now = at(16, 40)
    private val standup = event("Standup", 8 to 0, 8 to 15) // over this morning
    private val shift = event("Shift", 9 to 0, 17 to 0) // under way
    private val dentist = event("Dentist", 17 to 30, 18 to 15, "Smile Dental, 12 King Street")
    private val dentiste = event("Dentiste", 17 to 30, 18 to 15, "Clinique Sourire, 12 rue King")

    /** The person's words, in English. Base: "Now: Shift." */
    @Test fun whatsNextDuringAShiftNamesTheDentistItsTimeAndItsPlace() {
        val line = WhatsNext.line(listOf(standup, shift, dentist), now, Lang.EN)
        assertTrue(line, line.contains("Dentist") && line.contains("5:30 PM") && line.contains("Smile Dental, 12 King Street"))
        assertFalse(line, line.contains("Shift") || line.contains("Now:") || line.contains("Standup"))
        // The order the calendar gives them in doesn't matter.
        val other = WhatsNext.line(listOf(dentist, shift, standup), now, Lang.EN)
        assertTrue(other, other == line)
    }

    /** « c'est quoi la suite ? », in Robot's French. Base: « En ce moment : Shift. » */
    @Test fun cEstQuoiLaSuitePendantUnShiftNommeLeDentisteSonHeureEtSonLieu() {
        val line = WhatsNext.line(listOf(standup, shift, dentiste), now, Lang.FR)
        assertTrue(line, line.contains("Dentiste") && line.contains("17 h 30") && line.contains("Clinique Sourire, 12 rue King"))
        assertFalse(line, line.contains("Shift") || line.contains("En ce moment") || line.contains("Standup"))
    }

    /** A whole hour in French is « 17 h », never « 17 h 00 ». Base: « 17 h 00 ». Minutes and English stay as they are. */
    @Test fun aWholeHourInFrenchIsSaidWithoutZeros() {
        val five = WhatsNext.line(listOf(event("Dentiste", 17 to 0, 17 to 45)), now, Lang.FR)
        assertTrue(five, five.contains("Dentiste") && five.contains("17 h") && !five.contains("17 h 00"))
        val nine = WhatsNext.line(listOf(event("Dentiste", 9 to 5, 9 to 30)), at(8, 30), Lang.FR)
        assertTrue(nine, nine.contains("9 h 05"))
        val en = WhatsNext.line(listOf(event("Dentist", 17 to 0, 17 to 45)), now, Lang.EN)
        assertTrue(en, en.contains("Dentist at 5:00 PM"))
    }

    /** An event with no place (none, empty, blanks) says no place: nothing dangling after the time. Base: "Now: Shift." */
    @Test fun anEventWithNoPlaceSaysNoPlace() {
        for (place in listOf(null, "", "   ")) {
            val line = WhatsNext.line(listOf(shift, event("Dentist", 17 to 30, 18 to 15, place)), now, Lang.EN)
            assertTrue("[$place] $line", line.contains("Dentist at 5:30 PM."))
            val fr = WhatsNext.line(listOf(shift, event("Dentiste", 17 to 30, 18 to 15, place)), now, Lang.FR)
            assertTrue("[$place] $fr", fr.contains("Dentiste à 17 h 30."))
        }
    }

    /**
     * Guards, passing on the base by design: with nothing else coming, the event under way is still named; an all-day
     * event is never "next"; of two later events the first is named; nothing left says so.
     */
    @Test fun underWayWithNothingAfterAndOtherDaysStayAsTheyAre() {
        val en = WhatsNext.line(listOf(standup, shift), now, Lang.EN)
        assertTrue(en, en.contains("Now: Shift"))
        val fr = WhatsNext.line(listOf(standup, shift), now, Lang.FR)
        assertTrue(fr, fr.contains("En ce moment") && fr.contains("Shift"))
        val holiday = CalendarEvent(ms(0, 0), ms(23, 59), true, "Holiday", null)
        val dinner = event("Dinner", 19 to 0, 20 to 0, "Chez Marc")
        val next = WhatsNext.line(listOf(holiday, dinner, dentist), now, Lang.EN)
        assertTrue(next, next.contains("Dentist") && !next.contains("Dinner") && !next.contains("Holiday"))
        val none = WhatsNext.line(listOf(standup, holiday), now, Lang.EN)
        assertTrue(none, none.contains("Nothing else on your calendar today"))
    }
}
