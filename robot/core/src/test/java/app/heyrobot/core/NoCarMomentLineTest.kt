// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.DeviceRole
import app.heyrobot.core.output.RouteType
import app.heyrobot.core.output.SeenDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-mkt-6's later part M-6.3 (docs/plans/2.0-later.md §6; docs/plans/2.0-marketable.md:87 and :34, low, wording): a
 * reminder for getting in or out of the car, with no car added yet, says where you add one: Car mode / le mode Auto
 * (RoutineStrings.quickCar's name for it), never headset mode. Said as the person says it (RoutineRouter's moment
 * reminder) and the card's line (MomentReminders.cantFire) in the language said. Fails on the base at the first
 * assertEquals: RoutineStrings.momentNoCar says "until headset mode remembers yours" / « tant que le mode écouteurs n'a
 * pas retenu la tienne ».
 */
class NoCarMomentLineTest {
    private val now = ZonedDateTime.of(2026, 11, 15, 14, 0, 0, 0, ZoneId.of("America/Halifax"))
    private val car = DeviceMemory().remember(SeenDevice(RouteType.BT_SCO, "MyCar", "XX:XX:XX:XX:12:34"), DeviceRole.CAR, 0)!!.first

    private fun plain(s: String) = s.replace('\u00A0', ' ').replace('\u202F', ' ')

    /** The card's line for [words] with [memory] (null: nothing remembered); "no line" when the reminder can go off. */
    private fun line(words: String, memory: DeviceMemory?): String {
        val r = RoutineRouter.route(words, now) as? RoutineCommand.RemindWhen ?: return "not a moment reminder: ${RoutineRouter.route(words, now)}"
        return MomentReminders.cantFire(r.moment, memory)?.let { plain(it.render(Langs.of(r.lang))) } ?: "no line"
    }

    private fun carMode(l: String, fr: Boolean) =
        if (fr) l.contains("mode auto", ignoreCase = true) && !l.contains("écouteurs") else l.contains("Car mode", ignoreCase = true) && !l.contains("headset", ignoreCase = true)

    @Test fun withNoCarTheLinePointsToCarMode() {
        val said = listOf("remind me to call mom when I get in the car", "Remind me to take the groceries in when I get out of the car",
            "remind me to grab my sunglases when I get in the car")
        assertEquals(said.map { "$it → Car mode" }, said.map { s -> line(s, null).let { l -> "$s → " + if (carMode(l, false)) "Car mode" else l } })
        // An empty memory is no car either, and the card in French (« Rappelle-moi de rentrer l'épicerie quand je sors de l'auto »).
        val lines = listOf(Moment.CAR_ON, Moment.CAR_OFF).flatMap { m -> listOf(Lang.EN, Lang.FR).map { lang ->
            val l = plain(MomentReminders.cantFire(m, DeviceMemory())?.render(Langs.of(lang)) ?: "no line")
            "$m $lang → " + if (carMode(l, lang == Lang.FR)) "Car mode" else l
        } }
        assertEquals(listOf("CAR_ON EN", "CAR_ON FR", "CAR_OFF EN", "CAR_OFF FR").map { "$it → Car mode" }, lines)
    }

    /** Neighbours (hold on the base): headphones keep headset mode's line, and with your car added there's no line at all. */
    @Test fun headphonesKeepTheirLineAndAnAddedCarHasNone() {
        assertEquals("no line", line("remind me to call mom when I get in the car", car))
        val en = plain(MomentReminders.cantFire(Moment.HEADSET_OFF, null)!!.render(Langs.of(Lang.EN)))
        val fr = plain(MomentReminders.cantFire(Moment.HEADSET_OFF, null)!!.render(Langs.of(Lang.FR)))
        assertTrue(en, en.contains("headset mode"))
        assertTrue(fr, fr.contains("mode écouteurs"))
    }
}
