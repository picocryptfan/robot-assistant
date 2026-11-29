// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.ToolName
import app.heyrobot.core.ToolSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * r2r-msg-1 (r2r-messages.md, Flows item 2): the model learns what ask_robot can send from its description and `request`.
 * On d4d809364 they name three of LinkAskKind's seven (Tools.kt:285-288: free_busy, plan, cancel_plan), so the model is never
 * told eta, reminder, question or contact, though the app reads and sends each (LinkAsk.kt:38-50). The fix changes what the
 * model reads, so PromptFrozenTest's record changes with it, with its reason; this test leaves prompts/full.txt alone.
 */
class AskRobotSpecTest {
    private val spec = ToolSpecs.of(ToolName.ASK_ROBOT)
    /**
     * r2r-msg-1-c (the main session's call): 2.0's FILE_SEND and FILE_ASK come only from LinkRouter's parsing, and LinkAskKind.of
     * leaves them out on purpose (LinkAsk.kt: the model never picks them), so the model's words name the other kinds, and only
     * those read back.
     */
    private val files = setOf(LinkAskKind.FILE_SEND, LinkAskKind.FILE_ASK)
    private val modelKinds = LinkAskKind.values().filter { it !in files }

    /** Fails on d4d809364: eta, reminder, question and contact are named nowhere in ask_robot's words (Tools.kt:285-288). */
    @Test fun askRobotNamesEveryKind() {
        val request = spec.params.single { it.name == "request" }
        val words = listOfNotNull(spec.description, request.description, request.brief).joinToString(" ")
        val named = modelKinds.filter { Regex("(?<!\\w)${it.wire}(?!\\w)", RegexOption.IGNORE_CASE).containsMatchIn(words) }
        assertEquals(words, modelKinds.map { it.wire }, named.map { it.wire })
    }

    /** Guard (passes today): each kind's wire word reads back as that kind (LinkAskKind.of). */
    @Test fun eachWireWordReadsBack() {
        for (k in modelKinds) assertEquals(k.wire, k, LinkAskKind.of(k.wire))
        for (k in files) assertNull(k.wire, LinkAskKind.of(k.wire))
    }

    /**
     * Finding 5 of check-r2r-msg-1, fails on 62128db01: `details` tells the model only a time and a plan's title, in full and
     * in brief (Tools.kt:289), so an ask the router doesn't take ("ask Sam to bring chips", "ask Sam's robot, can you
     * bring chips?") reaches the model with nothing telling it a question's words go there.
     */
    @Test fun detailsSayAQuestionsWordsGoThere() {
        val details = checkNotNull(ToolSpecs.of(ToolName.ASK_ROBOT)).params.single { it.name == "details" }
        for (words in listOfNotNull(details.description, details.brief))
            assertTrue(words, Regex("\\bquestion", RegexOption.IGNORE_CASE).containsMatchIn(words))
    }
}
