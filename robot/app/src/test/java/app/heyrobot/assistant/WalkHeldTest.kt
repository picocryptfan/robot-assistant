// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** r2r-pair-walkthrough-h item 3: Sam uses your code while you're on Robot's Home, past the hold. Fails on 6edde0859: the walk's news was dropped while any page of Robot's was in front, so it never posted. */
class WalkHeldTest {
    @Test fun newsWhileAPageIsInFrontWaitsAndPostsWhenItLeaves() {
        assertFalse("posted with a page in front", LinkNotices.WalkHeld.offer("sam", front = true))
        assertTrue(LinkNotices.WalkHeld.any())
        val due = LinkNotices.WalkHeld.due()
        assertEquals(listOf("sam"), due)
        assertTrue("not posted once the page left", LinkNotices.WalkHeld.offer(due.single(), front = false))
        assertFalse(LinkNotices.WalkHeld.any())
    }
}
