// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.ListenWhy
import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** polish-car-6 (C-6.3): the wake word's pause, said once per drive and cause through the car. */
class CarWakeLineTest {
    @Test fun batterySaverComesOnInCarModeAndRobotSaysItOnce() {
        val line = CarWakeLine.next(true, null, ListenWhy.BATTERY_SAVER, emptySet())
        assertEquals(CarWakeLine.SAVER, line)
        val en = line!!.get(Lang.EN)
        assertTrue(en, en.contains("Battery Saver") && en.contains("Talk"))
        val fr = line.get(Lang.FR)
        assertTrue(fr, fr.contains("économiseur de batterie") && fr.contains("Parler"))
        assertNull("a second change in the same drive says nothing", CarWakeLine.next(true, null, ListenWhy.BATTERY_SAVER, setOf(ListenWhy.BATTERY_SAVER)))
        assertNull("the same pause again says nothing", CarWakeLine.next(true, ListenWhy.BATTERY_SAVER, ListenWhy.BATTERY_SAVER, emptySet()))
    }

    @Test fun theChargerComesOutWithOnlyWhileChargingAndRobotSaysIt() {
        val line = CarWakeLine.next(true, null, ListenWhy.NOT_CHARGING, setOf(ListenWhy.BATTERY_SAVER))
        assertEquals(CarWakeLine.CHARGING, line)
        assertTrue(line!!.get(Lang.EN).contains("charging"))
        assertEquals(CarWakeLine.LOW, CarWakeLine.next(true, null, ListenWhy.PAUSED_LOW, emptySet()))
    }

    @Test fun carModeOffOrAnotherReasonSaysNothing() {
        assertNull(CarWakeLine.next(false, null, ListenWhy.BATTERY_SAVER, emptySet()))
        assertNull(CarWakeLine.next(true, ListenWhy.BATTERY_SAVER, null, emptySet()))
        for (why in listOf(ListenWhy.OFF, ListenWhy.NO_PERMISSION, ListenWhy.NOT_ASSISTANT, ListenWhy.CRASHES)) assertNull(why.name, CarWakeLine.next(true, null, why, emptySet()))
    }
}
