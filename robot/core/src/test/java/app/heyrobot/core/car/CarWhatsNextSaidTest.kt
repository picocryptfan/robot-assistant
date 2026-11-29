// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.i18n.Lang
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * polish-car-8 round c: "what's next" in the car shows the written line (WhatsNext.line, « 15 h ») and says the voice's
 * form (WhatsNext.said, « 15 heures »), which PanelHandsFree passes to host.say (ProcessIsolationTest pins that call).
 */
class CarWhatsNextSaidTest {
    private val zone = ZoneId.of("America/Halifax")
    private fun at(h: Int, m: Int): ZonedDateTime = ZonedDateTime.of(2026, 11, 27, h, m, 0, 0, zone)
    private fun ms(h: Int, m: Int) = at(h, m).toInstant().toEpochMilli()
    private val shift = CalendarEvent(ms(9, 0), ms(17, 0), false, "Shift", null)

    @Test fun theDriverHearsHeuresAndThePaneShowsH() {
        val three = listOf(CalendarEvent(ms(15, 0), ms(16, 0), false, "Dentist", null))
        assertEquals("Prochain: Dentist à 15 heures.", WhatsNext.said(three, at(9, 0), Lang.FR))
        assertEquals("Prochain : Dentist à 15 h.", WhatsNext.line(three, at(9, 0), Lang.FR))
        val dentiste = listOf(shift, CalendarEvent(ms(17, 30), ms(18, 15), false, "Dentiste", "Clinique Sourire, 12 rue King"))
        val said = WhatsNext.said(dentiste, at(16, 40), Lang.FR)
        assertTrue(said, said.contains("Dentiste à 17 heures 30") && said.contains("Clinique Sourire") && !said.contains(" h "))
        assertTrue(WhatsNext.line(dentiste, at(16, 40), Lang.FR).contains("Dentiste à 17 h 30"))
        // English is said as written.
        assertEquals(WhatsNext.line(dentiste, at(16, 40), Lang.EN), WhatsNext.said(dentiste, at(16, 40), Lang.EN))
    }
}
