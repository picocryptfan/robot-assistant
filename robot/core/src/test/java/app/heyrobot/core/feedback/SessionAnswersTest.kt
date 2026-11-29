package app.heyrobot.core.feedback

import app.heyrobot.core.ChatTurn
import app.heyrobot.core.TurnRole
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-voice-log-n6 (review N6): "that didn't work" is a reply to the model only for an answer this panel session gave. */
class SessionAnswersTest {
    private val q = ChatTurn("q0", TurnRole.USER, "name a cat", 1)
    private val a = ChatTurn("a0", TurnRole.ASSISTANT, "Miso.", 2)
    private val chat = listOf(q, a)

    @Test fun anAnswerThisSessionGaveIsTheModels() {
        val s = SessionAnswers()
        s.gave("a0", noAnswer = false)
        assertTrue(s.toAnswer(chat))
        // Back from the camera: the same session.
        s.shown(returning = true)
        assertTrue(s.toAnswer(chat))
    }

    /** A conversation PanelContinuity reopened: its last answer was given before this show. */
    @Test fun aReopenedConversationsAnswerIsNot() {
        val s = SessionAnswers()
        s.gave("a0", noAnswer = false)
        s.shown(returning = false)
        assertFalse(s.toAnswer(chat))
    }

    /** :voice restarted: the turns are restored, but this session gave none of them (and knows no local reply). */
    @Test fun aTurnRestoredAfterARestartIsNot() {
        assertFalse(SessionAnswers().toAnswer(chat))
    }

    /** "No answer" is Robot's own failure, not the model's answer. */
    @Test fun theNoAnswerReplyIsNot() {
        val s = SessionAnswers()
        s.gave("a0", noAnswer = true)
        assertFalse(s.toAnswer(chat))
    }

    @Test fun robotsOwnReplyIsNot() {
        val s = SessionAnswers()
        s.local("a0")
        s.gave("a0", noAnswer = false)
        assertFalse(s.toAnswer(chat))
        assertFalse(s.toAnswer(listOf(q, a.copy(error = true))))
    }
}
