// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

/**
 * polish-r2r-4 P-4.2: which calendars count for free/busy, one rule for :link's LinkCalendar.busy and the chooser's ticks
 * (Settings › Robot to Robot). With none chosen (link_settings.json without busyFrom), only calendars you own: access level
 * CAL_ACCESS_OWNER (700) or above, so your primary, your other own calendars and a phone-only one, never another person's
 * share (600 and below) or a subscription. A choice wins, a share included; an empty one counts nothing.
 */
object BusyCalendars {
    /** CalendarContract.Calendars.CAL_ACCESS_OWNER. */
    const val OWNER = 700

    fun counts(access: Int, id: Long, chosen: Set<Long>?): Boolean = if (chosen != null) id in chosen else access >= OWNER

    /** polish-r2r-4-c: Robot's own clash checks, never sent: every visible calendar, or the choice when there is one. */
    fun clashes(id: Long, chosen: Set<Long>?): Boolean = chosen == null || id in chosen
}
