// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.Action
import app.heyrobot.core.ParsedCall
import app.heyrobot.core.RawToolCall
import app.heyrobot.core.ToolCalls
import app.heyrobot.core.ToolName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * M3 (review-files-voice-intents): the kind LinkRouter read from your words rides beside ask_robot's arguments, typed, so a
 * file send or ask reaches its own checks ("not paired" before "not yet"); a model's call can't name a file kind, by any word.
 */
class LinkRoutedKindTest {
    private fun parsed(raw: RawToolCall) = (ToolCalls.parse(raw) as ParsedCall.Ok).action as Action.AskRobot
    private fun args(request: String) = mapOf("person" to "Sam", "request" to request, "details" to "the invoice") // l10n: not text (a tool's arguments)

    @Test fun theRoutersKindIsCarried() {
        for (k in listOf(LinkAskKind.FILE_SEND, LinkAskKind.FILE_ASK, LinkAskKind.FREE_BUSY)) {
            val a = parsed(RawToolCall(ToolName.ASK_ROBOT.id, args(k.wire), routed = k))
            assertEquals(k, a.routed)
            assertEquals(k, a.askKind)
        }
    }

    @Test fun aModelCallNeverNamesAFileKind() {
        for (w in listOf("file_send", "file_ask", "FILE-SEND", "file send")) {
            val a = parsed(RawToolCall(ToolName.ASK_ROBOT.id, args(w) + mapOf("routed" to "file_send", "kind" to "file_send")))
            assertNull(w, a.routed)
            assertNull(w, a.askKind)
        }
        assertEquals(LinkAskKind.FREE_BUSY, parsed(RawToolCall(ToolName.ASK_ROBOT.id, args("free_busy"))).askKind)
    }

    @Test fun wordsNeverShowTheKindsReading() {
        val a = parsed(RawToolCall(ToolName.ASK_ROBOT.id, args("file_send"), routed = LinkAskKind.FILE_SEND))
        assertEquals("AskRobot(ready=null)", a.toString())
    }
}
