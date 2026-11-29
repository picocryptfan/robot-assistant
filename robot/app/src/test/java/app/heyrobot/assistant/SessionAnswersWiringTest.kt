package app.heyrobot.assistant

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * fix-voice-log-n6 (review N6): the panel counts only this session's answers for "that didn't work" (core SessionAnswersTest
 * tests the choice). PanelController is an object whose turn needs VoiceHub, the model slot and the voice service, so no
 * small harness runs a spoken turn through it: this checks its hooks are where the choice needs them.
 */
class SessionAnswersWiringTest {
    private val pc = File("src/main/java/app/heyrobot/assistant/PanelController.kt").readText().replace(Regex("\\s+"), " ")
    private fun body(start: String, end: String) = pc.substringAfter(start).substringBefore(end)
    private fun has(text: String, part: String) = assertTrue(part, text.contains(part))

    @Test fun eachShowStartsASessionButTheCamerasReturn() =
        has(body("fun onShow(", "fun onHide("), "val returning = back && (open == PanelContinuity.Open.CONTINUE || " +
            "open == PanelContinuity.Open.CONTINUE_QUOTED) answers.shown(returning)")

    @Test fun aFinishedReplyCountsUnlessItWasNoAnswer() =
        has(body("private fun finishReply(", "chat += "), "val noAnswer = text.isEmpty() && actions.isEmpty() && !stopped " +
            "answers.gave(replyId, noAnswer) if (noAnswer) { text = PanelStrings.noAnswer()")

    @Test fun robotsOwnWordsAndAHelpersReadBackAreMarked() {
        has(body("private fun localReply(", "finishReply(replyId"), "answers.local(replyId)")
        has(body("private fun readBack()", "private fun "), "chat += turn answers.gave(id, noAnswer = false)")
    }

    @Test fun theQuietMarkAsksTheSession() = has(pc, "val quietMark = fbAsk?.mark == true && answers.toAnswer(chat)")

    /**
     * c14c-C1: a reply the routine host finishes as Robot's own words (a sum, a last-time answer, an online or later reply)
     * is marked local, so "that didn't work" said to it gives the mark reply. Fails on 4a1a9d979: routineHost's text and
     * finish never call answers.local, and finishReply's answers.gave counts the reply as the model's.
     */
    @Test fun aRoutineReplyInRobotsOwnWordsIsMarkedLocal() =
        has(body("private val routineHost", "private val skillHost"), "answers.local(")

    /** Guard (passes on 4a1a9d979): the model's answer path stays the model's: finishReply itself never marks a reply local. */
    @Test fun theModelsAnswerIsNeverMarkedLocalByFinishReply() {
        val finish = body("private fun finishReply(", "chat += ")
        assertTrue(finish, finish.contains("answers.gave(replyId, noAnswer)") && !finish.contains("answers.local("))
    }
}
