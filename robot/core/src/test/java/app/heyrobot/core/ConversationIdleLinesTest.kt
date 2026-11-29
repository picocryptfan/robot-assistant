// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * fix-conversation-idle-stop-b: the idle stop reads the writer's [TranscriptWriter.lines] each tick, so a session where
 * people keep talking must see that count go up with each saved line, or it would end at ten minutes.
 */
class ConversationIdleLinesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val t0 = 1_760_191_320_000L
    private fun min(m: Int) = t0 + m * 60_000L

    @Test fun aSessionWherePeopleKeepTalkingDoesntEndAtTenMinutes() {
        val w = TranscriptWriter.start(TranscriptStore(File(tmp.root, "transcripts")), "20261112-1402-1d1e", t0, ConvMode.TRANSCRIBE, LangPair.FR_EN)!!
        val idle = IdleStop(t0)
        var said = 0
        for (m in 1..40) {
            // A line every three minutes for 40 minutes.
            if (m % 3 == 0) {
                assertTrue(w.line(min(m)) { i -> TranscriptEvent.Line(i, m * 60.0, m * 60.0 + 2, "S1", "fr", "line $i") } != null)
                said++
            }
            assertEquals(said, w.lines)
            assertFalse("minute $m", idle.tick(min(m), w.lines, paused = false, busy = false))
        }
        // The last line was at minute 39: quiet from then, it ends ten minutes later.
        assertFalse(idle.tick(min(48), w.lines, paused = false, busy = false))
        assertTrue(idle.tick(min(49), w.lines, paused = false, busy = false))
        w.close(min(49))
    }
}
