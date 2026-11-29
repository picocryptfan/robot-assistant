// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.steps

import android.os.Looper
import app.heyrobot.assistant.PanelFileAnswer
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.assistant.ask.SharedItem
import app.heyrobot.assistant.read.PanelRead
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.TurnRole
import app.heyrobot.core.TurnRules
import app.heyrobot.core.ask.SharedKind
import app.heyrobot.core.i18n.FilesStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.read.ReadCommand
import app.heyrobot.core.read.StepSay
import app.heyrobot.core.read.StepsOf
import app.heyrobot.core.steps.StepWord
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * fix-sec-14-e (security-14 round 4, low notes 1 and 2): a step session's lines reach History through the panel's
 * replies ("next", "again", "back", a question). A private Robot File's lines must be kept as FilesStrings.privateAnswer,
 * as its answers are, and every source's lines (a page, a note, a file) are words Robot didn't write, so the turn is
 * content (ChatTurn.page) and a later action asks first, as after a page's summary. The screen and the voice keep the
 * step's own line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StepMarksTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private val steps = listOf("Take 5 mg of the blue pill.", "Check your glucose at noon.", "Call the clinic at 4.")
    private val page = steps.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")

    @Before fun hub() = VoiceHub.init(ctx)

    @After fun clean() {
        StepVoice.panel(StepSay(StepWord.STOP, null))
        idle()
        PanelFileAnswer.forget()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun start(c: ReadCommand, shared: SharedItem? = null) {
        val said = runBlocking { PanelRead.handle(ctx, c, shared) {} }
        idle()
        assertTrue("the steps opened: ${said.en()}", StepVoice.on)
    }

    private fun open(privateFile: Boolean) {
        StepVoice.start(page, PanelRead.stepMarks(privateFile))
        idle()
        assertTrue("the steps opened", StepVoice.on)
    }

    /** One panel reply of the steps', and what History keeps of it, as PanelController's readCmd branch and finishReply do. */
    private fun reply(id: String, c: StepSay, langs: Langs): Pair<String, ChatTurn> {
        var page = false
        val line: Phrase = runBlocking { PanelRead.handle(ctx, c, null) { m -> PanelRead.mark(id, m) { page = true } } }
        idle()
        val shown = line.render(langs)
        return shown to PanelFileAnswer.forHistory(ChatTurn(id, TurnRole.ASSISTANT, shown, 2, page = page), langs)
    }

    private val words = listOf(StepWord.NEXT to 1, StepWord.AGAIN to 1, StepWord.BACK to 0)

    @Test fun aPrivateFilesStepsAreShownButHistoryKeepsThePlaceholder() {
        for (langs in listOf(Langs.EN, fr)) {
            open(privateFile = true)
            for ((w, at) in words) {
                val (shown, kept) = reply("f-${langs.say}-$w", StepSay(w, null), langs)
                assertTrue("$w: the step is shown and said as before", shown.contains(steps[at]))
                assertEquals("$w", FilesStrings.privateAnswer().render(langs), kept.text)
                assertFalse(kept.text.contains("glucose") || kept.text.contains("pill"))
                assertTrue("$w: content", TurnRules.untrusted(listOf(kept)))
            }
            val (_, asked) = reply("f-${langs.say}-q", StepSay(null, "how much of the blue pill"), langs)
            assertEquals("a question to the page", FilesStrings.privateAnswer().render(langs), asked.text)
            clean()
        }
    }

    @Test fun aNewConversationStillClearsTheMarks() {
        open(privateFile = true)
        runBlocking { PanelRead.handle(ctx, StepSay(StepWord.NEXT, null), null) { m -> PanelRead.mark("n1", m) {} } }
        assertTrue(PanelFileAnswer.isPrivate("n1"))
        PanelFileAnswer.forget() // newConversation
        val t = ChatTurn("n1", TurnRole.ASSISTANT, steps[1], 2)
        assertEquals(t, PanelFileAnswer.forHistory(t, Langs.EN))
    }

    @Test fun aSharedPagesStepsAreContentAsItsSummaryIs() {
        for (langs in listOf(Langs.EN, fr)) {
            start(StepsOf(ReadCommand.Shared), SharedItem(SharedKind.TEXT, page))
            assertFalse("a clean conversation: no card", TurnRules.untrusted(listOf(ChatTurn("c", TurnRole.ASSISTANT, "Hi.", 1))))
            val (shown, kept) = reply("p-${langs.say}", StepSay(StepWord.NEXT, null), langs)
            assertEquals("History unchanged", shown, kept.text)
            assertTrue(kept.page)
            assertTrue("a web search after it asks first", TurnRules.untrusted(listOf(kept)))
            clean()
        }
    }

    @Test fun aNoteAndAFileThatIsntPrivateKeepTheirWordsAsContent() {
        // A note's steps start as a file's that isn't private (PanelRead.steps: stepMarks(false)); Notes' sealed store
        // doesn't save under Robolectric here, so both go through that start.
        for (name in listOf("note", "file")) {
            for (langs in listOf(Langs.EN, fr)) {
                open(privateFile = false)
                val (shown, kept) = reply("$name-${langs.say}", StepSay(StepWord.NEXT, null), langs)
                assertTrue(name, shown.contains(steps[1]))
                assertEquals("$name: History unchanged", shown, kept.text)
                assertTrue("$name: content, as its plain path's", TurnRules.untrusted(listOf(kept)))
                clean()
            }
        }
    }
}
