// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * polish-r2r-4 P-4.2 (polish-r2r-findings.md): which calendars count for free/busy, one core rule for LinkCalendar.busy and
 * the chooser's ticks. With none chosen, only calendars you own count: CALENDAR_ACCESS_LEVEL 700 (owner) or 800 (root, a
 * phone-only calendar). A share you may change (600), contributor (500), override (400), respond (300), read (200), free/busy
 * only (100) and none (0) don't. A choice wins, a share included, and every box ticked is that set. Pinned as
 * `BusyCalendars.counts(access, id, chosen)` in core link, looked up by name so the class compiles on the base, which has no
 * rule (LinkCalendar.kt:52 counts every visible calendar): every test fails there with "no core rule".
 */
class BusyCalendarsRuleTest {
    private fun counts(access: Int, id: Long, chosen: Set<Long>?): Boolean {
        val c = try { Class.forName("app.heyrobot.core.link.BusyCalendars") } catch (_: ClassNotFoundException) {
            throw AssertionError("no core rule app.heyrobot.core.link.BusyCalendars (P-4.2)")
        }
        val m = c.methods.firstOrNull { it.name == "counts" && it.parameterCount == 3 }
            ?: throw AssertionError("no BusyCalendars.counts(access, id, chosen) (P-4.2)")
        val self = if (java.lang.reflect.Modifier.isStatic(m.modifiers)) null else c.getField("INSTANCE").get(null)
        return m.invoke(self, access, id, chosen) as Boolean
    }

    @Test fun withNoneChosenOnlyCalendarsYouOwnCount() {
        for (a in listOf(700, 800)) assertEquals("access $a counts", true, counts(a, 1L, null))
        for (a in listOf(600, 500, 400, 300, 200, 100, 0)) assertEquals("access $a doesn't count", false, counts(a, 2L, null))
    }

    @Test fun aChoiceWinsEvenAShareAndEveryBoxTickedIsThatSet() {
        assertEquals("a share you ticked counts", true, counts(200, 2L, setOf(2L)))
        assertEquals("your own calendar you unticked doesn't", false, counts(700, 1L, setOf(2L)))
        val every = setOf(1L, 2L, 3L, 4L)
        for ((id, a) in listOf(1L to 700, 2L to 200, 3L to 600, 4L to 100)) assertEquals("every box ticked: $id counts", true, counts(a, id, every))
        assertEquals("an empty choice counts nothing", false, counts(700, 1L, emptySet()))
    }
}
