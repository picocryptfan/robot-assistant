// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review L8: "Add to home screen" when a home app already holds the skill's shortcut (SkillPins.place). */
class SkillPinsTest {
    private class Calls(val updates: Boolean = true, val requests: Boolean = true) {
        var updated = 0
        var asked = 0
        fun place(pinned: Boolean) = SkillPins.place(pinned, { updated++; updates }, { asked++; requests })
    }

    // Pinned in home app A, then B made the default with A still installed: the pin is asked for again, so B shows its
    // dialog (A, holding it already, would show none), and the shortcut A holds is updated.
    @Test fun aPinHeldByAnotherHomeAppStillAsksTheDefaultOne() {
        val c = Calls()
        assertEquals(SkillPins.Result.UPDATED, c.place(pinned = true))
        assertEquals(1, c.updated)
        assertEquals(1, c.asked)
    }

    @Test fun aNewShortcutIsAskedForAndNothingIsUpdated() {
        val c = Calls()
        assertEquals(SkillPins.Result.ASKED, c.place(pinned = false))
        assertEquals(0, c.updated)
        assertEquals(1, c.asked)
        assertEquals(SkillPins.Result.FAILED, Calls(requests = false).place(pinned = false))
    }

    @Test fun upToDateOnlyWhenTheUpdateTook() {
        val c = Calls(updates = false)
        assertEquals(SkillPins.Result.FAILED, c.place(pinned = true))
        assertTrue(c.asked == 1)
        assertFalse(Calls(requests = false).place(pinned = true) != SkillPins.Result.UPDATED)
    }
}
