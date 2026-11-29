// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-conversation-idle-stop-c: one Start button on the screen (L7); the notice says to unlock when a locked start would be refused (L9). */
class ConversationIdleScreenTest {
    @Test fun theScreenShowsOneStartButton() {
        // After an idle stop that saved no lines: the start card's Start only.
        assertTrue(ConversationCards.start(active = false, hasLines = false, locked = false))
        assertFalse(ConversationCards.savedStart(asking = false, active = false, hasLines = false, locked = false))
        // On the lock screen: the start card's only.
        assertTrue(ConversationCards.start(active = false, hasLines = true, locked = true))
        assertFalse(ConversationCards.savedStart(asking = false, active = false, hasLines = true, locked = true))
        // Unlocked with lines: the saved card's only.
        assertFalse(ConversationCards.start(active = false, hasLines = true, locked = false))
        assertTrue(ConversationCards.savedStart(asking = false, active = false, hasLines = true, locked = false))
        // The reminder up: its own button only.
        assertFalse(ConversationCards.savedStart(asking = true, active = false, hasLines = true, locked = false))
    }

    @Test fun aStopWhileUnlockedSaysToUnlockWhenALockedStartWouldBeRefused() {
        val notAllowed = RobotSettings(convStartLocked = false)
        val allowed = RobotSettings(convStartLocked = true)
        // The review's case: "start while locked" off, a secure lock set, the stop came while unlocked.
        assertTrue(IdleStop.unlockFirst(false, notAllowed, secure = true))
        assertTrue(IdleStop.again(notAllowed, wakeListens = true, locked = false, secure = true).unlock)
        assertTrue(IdleStop.again(notAllowed, wakeListens = false, locked = false, secure = true).unlock)
        // Allowed on the lock screen, or no lock at all: never.
        assertFalse(IdleStop.unlockFirst(false, allowed, secure = true))
        assertFalse(IdleStop.again(allowed, wakeListens = true, locked = true, secure = true).unlock)
        assertFalse(IdleStop.unlockFirst(false, notAllowed, secure = false))
    }
}
