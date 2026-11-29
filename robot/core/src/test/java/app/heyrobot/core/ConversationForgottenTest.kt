// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationForgottenTest {
    // review-week: a forgotten conversation held its wake lock with no end but the battery. fix-conversation-idle-stop,
    // L3: the rule is IdleStop's now (ConversationRules.forgotten went), paused or not.
    @Test fun aSessionWithNothingHeardEndsAndTheWakeLockCantOutliveIt() {
        val running = IdleStop(1_000)
        assertFalse(running.ends(1_000 + ConversationRules.FORGOTTEN_MS - 1, paused = false, busy = false))
        assertTrue(running.ends(1_000 + ConversationRules.FORGOTTEN_MS, paused = false, busy = false))
        val paused = IdleStop(1_000)
        assertFalse(paused.ends(1_000 + ConversationRules.PAUSED_FORGOTTEN_MS - 1, paused = true, busy = false))
        assertTrue(paused.ends(1_000 + ConversationRules.PAUSED_FORGOTTEN_MS, paused = true, busy = false))
        // Renewed each minute: a stuck session lets go on its own, a running one never gaps.
        assertTrue(ConversationRules.WAKE_HOLD_MS in 120_000..ConversationRules.FORGOTTEN_MS)
    }

    @Test fun itsStopReasonHasACode() {
        assertEquals(ConvStop.FORGOTTEN, ConvStop.entries.single { it.id == 9 })
    }
}
