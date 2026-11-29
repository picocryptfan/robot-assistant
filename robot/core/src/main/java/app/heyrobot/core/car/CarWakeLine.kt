// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.ListenWhy
import app.heyrobot.core.i18n.HandsFreeStrings
import app.heyrobot.core.output.Line

/**
 * polish-car-6 (C-6.3): "hey robot" paused while car mode is on (Battery Saver, the phone not charging with "only while
 * charging", Home's pause until the next charge) is said once through the car per drive and per cause: at the start,
 * after "Car mode on.", if already paused, and when the pause begins mid-drive. Other reasons (the wake word off, no
 * microphone, Robot not the assistant) say nothing here. Battery Saver itself is never overridden in the car.
 */
object CarWakeLine {
    val SAVER = Line(HandsFreeStrings.wakePausedSaver())
    val CHARGING = Line(HandsFreeStrings.wakePausedCharging())
    val LOW = Line(HandsFreeStrings.wakePausedLow())

    fun line(why: ListenWhy): Line? = when (why) {
        ListenWhy.BATTERY_SAVER -> SAVER
        ListenWhy.NOT_CHARGING -> CHARGING
        ListenWhy.PAUSED_LOW -> LOW
        else -> null
    }

    /**
     * The line to say now, or null. [before]: the pause before this change (null at car mode's start or while listening);
     * [now]: the pause now (null: listening); [said]: the causes already said this drive.
     */
    fun next(carOn: Boolean, before: ListenWhy?, now: ListenWhy?, said: Set<ListenWhy>): Line? =
        if (!carOn || now == null || now == before || now in said) null else line(now)
}
