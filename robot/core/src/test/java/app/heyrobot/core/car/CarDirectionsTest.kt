// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** car-directions-1, N1: what Robot takes from a navigation notification, and what it drops before reading a field. */
class CarDirectionsTest {
    private val om = "app.organicmaps"

    private fun take(title: String?, text: String?, pkg: String? = om, maps: String? = om, pinOk: Boolean = true,
                     ongoing: Boolean = true, category: String? = "navigation") =
        NextTurns.take(pkg, maps, pinOk, ongoing, category, title, text)

    /** phone-om-directions-c's two records (Organic Maps, Monaco). */
    @Test fun organicMapsRecordsPass() {
        assertEquals(NextTurn("190 m", "Avenue de la Costa"), take("190 m", "Avenue de la Costa"))
        assertEquals(NextTurn("510 m", "Rond-Point Sainte-Dévote"), take("510 m", "Rond-Point Sainte-Dévote"))
    }

    @Test fun otherDistanceFormsPass() {
        assertEquals(NextTurn("1,2 km", "Boulevard Albert-Ier"), take("1,2 km", "Boulevard Albert-Ier"))
        assertEquals(NextTurn("0.3 mi", "Main Street"), take("0.3 mi", "Main Street"))
        assertEquals("500 ft", take("500 ft", "")?.distance)
        assertEquals("80 yd", take(" 80 yd ", null)?.distance)
        assertEquals("", take("2 km", null)?.street)
    }

    @Test fun anythingElseFails() {
        assertNull(take("190 m", "Avenue", pkg = "org.example.other"))
        assertNull(take("190 m", "Avenue", maps = null))
        assertNull(take("190 m", "Avenue", pkg = null))
        assertNull(take("190 m", "Avenue", category = "transport"))
        assertNull(take("190 m", "Avenue", category = null))
        assertNull(take("190 m", "Avenue", ongoing = false))
        assertNull(take("190 m", "Avenue", pinOk = false))
        for (t in listOf("Mom", "Call me at 190", "190", "m", "190 m left on Avenue", "190 metres", "", null)) assertNull(t, take(t, "Avenue"))
        assertNull(take("190 m", "x".repeat(NextTurns.MAX_TEXT)))
        assertEquals(NextTurn("190 m", "x".repeat(NextTurns.MAX_TEXT - 1)), take("190 m", "x".repeat(NextTurns.MAX_TEXT - 1)))
    }

    @Test fun hiddenCharactersAreCleanedAndNothingShowsInLogs() {
        assertEquals(NextTurn("190 m", "Avenue de la Costa"), take("190\u200B m", "Avenue\n de\u202Ela Costa"))
        assertFalse("Costa" in take("190 m", "Avenue de la Costa").toString())
    }

    @Test fun oursNeedsEveryCheck() {
        assertEquals(true, NextTurns.ours(om, om, true, true, "navigation"))
        assertEquals(false, NextTurns.ours(om, om, true, true, "NAVIGATION"))
    }
}
