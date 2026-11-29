// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.EventKind
import app.heyrobot.core.TurnRole
import app.heyrobot.core.i18n.BriefStrings
import app.heyrobot.core.i18n.FilesStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * fix-sec-14-a (security-14 vuln 1): a private file's answer, or a reply saying a private event's title, is still streaming
 * when the panel hides (closed: the turn is stopped and ends later as CANCELLED; hidden for an app: it goes on and ends as
 * DONE). Either way the reply reaches finishReply after onHide's PanelFiles.forget, and History (and the live chat) must
 * still keep only the placeholder. Only a new conversation, whose stopped reply is never saved (finishReply's current()),
 * clears the marks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PanelHideKeepsPrivateTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val secret = "Your glucose was 5.2."
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)

    @After fun clean() {
        PanelFiles.forget(ctx) {}
        PanelFileAnswer.forget()
        PanelPrivateEvents.forget()
    }

    private fun reply(id: String, text: String) = ChatTurn(id, TurnRole.ASSISTANT, text, 2)

    @Test fun aPrivateFilesAnswerThatEndsAfterTheHideKeepsItsPlaceholder() {
        for ((id, langs) in listOf("p-en" to Langs.EN, "p-fr" to fr)) {
            PanelFileAnswer.markPrivate(id)
            PanelFileAnswer.markFiles(id)
            PanelFiles.forget(ctx) {} // onHide, the answer still streaming
            assertTrue("still never said aloud", PanelFileAnswer.isPrivate(id))
            assertTrue(PanelFileAnswer.isFiles(id))
            val kept = PanelFileAnswer.forHistory(reply(id, secret), langs) // finishReply, CANCELLED or DONE
            assertEquals(FilesStrings.privateAnswer().render(langs), kept.text)
            assertFalse(kept.text.contains("5.2"))
            assertTrue(kept.files)
        }
        assertNotEquals(FilesStrings.privateAnswer().en(), FilesStrings.privateAnswer().render(fr))
    }

    @Test fun aPrivateEventsTitleSaidAfterTheHideStaysAPrivateEvent() {
        for ((id, langs) in listOf("e-en" to Langs.EN, "e-fr" to fr)) {
            PanelPrivateEvents.read(id, listOf(CalendarEvent(0, 1, false, "Counsellor", null, kind = EventKind.PRIVATE)))
            PanelFiles.forget(ctx) {}
            val kept = PanelPrivateEvents.forHistory(reply(id, "Next: Counsellor at 2."), langs)
            assertFalse(kept.text.contains("Counsellor"))
            assertTrue(kept.text.contains(BriefStrings.privateEvent().render(langs)))
        }
    }

    @Test fun aNewConversationClearsEveryMark() {
        PanelFileAnswer.markPrivate("n1")
        PanelFileAnswer.markFiles("n1")
        PanelPrivateEvents.read("n1", listOf(CalendarEvent(0, 1, false, "Counsellor", null, kind = EventKind.PRIVATE)))
        // newConversation: PanelFiles.forget, then the conversation's marks (PanelPrivacyPinsTest pins the order).
        PanelFiles.forget(ctx) {}
        PanelFileAnswer.forget()
        PanelPrivateEvents.forget()
        assertFalse(PanelFileAnswer.isPrivate("n1"))
        assertFalse(PanelFileAnswer.isFiles("n1"))
        assertEquals(0, PanelPrivateEvents.waiting())
        val t = reply("n1", "Next: Counsellor. $secret")
        assertEquals(t, PanelPrivateEvents.forHistory(PanelFileAnswer.forHistory(t, Langs.EN), Langs.EN))
    }
}
