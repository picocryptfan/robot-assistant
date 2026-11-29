// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-rem-4-b (check-polish-rem-4 finding 1, R-4.3): "Remind me tonight to call Mom" / « Rappelle-moi ce soir d'appeler
 * maman » asks "What time?" and the question stays open: the next words, a time ("8", "at 8 pm", « 20 h »), make the
 * reminder for tonight at that time with its title (FollowUps, as its other follow-ups do). Anything else is a new ask: the
 * question drops and nothing is set from it. Typed and after "hey robot".
 */
class RemindTonightAnswerTest {
    private val zone = ZoneId.of("America/Halifax")
    private val at = ZonedDateTime.of(2026, 11, 15, 15, 0, 0, 0, zone)

    /** Your words, then Robot's question as its reply records it (the add refused with its line), oldest first. */
    private fun asked(words: String, fr: Boolean, more: List<ChatTurn> = emptyList()) = listOf(
        ChatTurn("u1", TurnRole.USER, words, 1L),
        ChatTurn("a1", TurnRole.ASSISTANT, if (fr) "À quelle heure ?" else "What time?", 2L,
            actions = listOf(ActionRecord(ToolName.ADD_EVENT, if (fr) "À quelle heure ?" else "What time?", ActionStatus.INVALID)))) + more

    /** The reminder the answer [words] makes after [history]: its title and start, or what happens instead. */
    private fun answer(words: String, history: List<ChatTurn>): String {
        val full = FollowUps.said(words, history, FollowUps.To.ROUTINES, since = 0L) ?: return "not an answer"
        val r = RoutineRouter.route(full, at) as? RoutineCommand.RemindOn ?: return "not a reminder: $full"
        val lang = RoutineRouter.lang(full, r) ?: Lang.EN
        return when (val t = RepeatWords.eventTimes(Action.AddEvent(r.title, r.whenText, alert = true), at, RobotSettings().eventMinutes, lang)) {
            is Read.Ok -> "${r.title} ${t.value.span.start.toLocalDateTime()}"
            is Read.Unreadable -> "${r.title}: asks again"
        }
    }

    @Test fun aTimeAnswersTheQuestion() {
        val rows = listOf(
            Triple("Remind me tonight to call Mom", "8", "Call Mom 2026-11-15T20:00"),
            Triple("Remind me tonight to call Mom", "at 8 pm", "Call Mom 2026-11-15T20:00"),
            Triple("remind me to call Mom tonight", "8:30", "Call Mom 2026-11-15T20:30"),
            Triple("Hey Robot, remind me tonight to call Mom", "at 8", "Call Mom 2026-11-15T20:00"),
            Triple("Rappelle-moi ce soir d'appeler maman", "20 h", "Appeler maman 2026-11-15T20:00"),
            Triple("Rappelle-moi ce soir d'appeler maman", "à 20 h", "Appeler maman 2026-11-15T20:00"),
            Triple("Hey Robot, rappelle-moi ce soir d'appeler maman", "20 h 30", "Appeler maman 2026-11-15T20:30"))
        assertEquals(rows.map { (s, a, card) -> "$s / $a → $card" },
            rows.map { (s, a, _) -> "$s / $a → " + answer(a, asked(s, s.contains("appel"))) })
    }

    /** Neighbour (holds on the base): a new ask instead of a time is that ask's own; nothing is made from the question. */
    @Test fun aNewAskDropsTheQuestion() {
        val rows = listOf("Remind me tonight to call Mom" to "what's the weather", "Remind me tonight to call Mom" to "set a timer for 5 minutes",
            "Rappelle-moi ce soir d'appeler maman" to "quel temps fait-il", "Remind me tonight to call Mom" to "cancel",
            "Rappelle-moi ce soir d'appeler maman" to "annule")
        assertEquals(rows.map { (s, a) -> "$s / $a → not an answer" }, rows.map { (s, a) -> "$s / $a → " + answer(a, asked(s, s.contains("appel"))) })
    }

    /** Neighbour: after another reply, "8" isn't the question's answer; and a reminder with a time never asked keeps nothing open. */
    @Test fun theQuestionHoldsOnlyForTheNextWords() {
        val later = asked("Remind me tonight to call Mom", false, listOf(ChatTurn("u2", TurnRole.USER, "what's the weather", 3L),
            ChatTurn("a2", TurnRole.ASSISTANT, "Sunny, 12 degrees.", 4L)))
        val timed = listOf(ChatTurn("u1", TurnRole.USER, "Remind me tonight at 8 to call Mom", 1L), ChatTurn("a1", TurnRole.ASSISTANT, "Added.", 2L,
            actions = listOf(ActionRecord(ToolName.ADD_EVENT, "Added.", ActionStatus.DONE))))
        assertEquals(listOf("not an answer", "not an answer"), listOf(answer("8", later), answer("9", timed)))
    }

    /** Your words that end the question ("cancel", « annule »), as FollowUps.dropped reads them, or "no line" (looked up by name: the step is new in polish-rem-4-c). */
    private fun dropped(words: String, history: List<ChatTurn>): String =
        FollowUps::class.java.methods.firstOrNull { it.name == "dropped" }?.invoke(FollowUps, words, history, 0L)?.toString() ?: "no line"

    /** polish-rem-4-c (check-polish-rem-4-b 1): a time in words, as the speech model may write it, answers the question too; the title is said once. */
    @Test fun aTimeInWordsAnswersTheQuestion() {
        val rows = listOf(
            Triple("Remind me tonight to call Mom", "eight", "Call Mom 2026-11-15T20:00"),
            Triple("Remind me tonight to call Mom", "eight thirty", "Call Mom 2026-11-15T20:30"),
            Triple("Remind me tonight to call Mom", "8 30", "Call Mom 2026-11-15T20:30"),
            Triple("Hey Robot, remind me tonight to call Mom", "at eight", "Call Mom 2026-11-15T20:00"),
            Triple("Rappelle-moi ce soir d'appeler maman", "huit heures", "Appeler maman 2026-11-15T20:00"),
            Triple("Rappelle-moi ce soir d'appeler maman", "à huit heures", "Appeler maman 2026-11-15T20:00"))
        assertEquals(rows.map { (s, a, card) -> "$s / $a → $card" },
            rows.map { (s, a, _) -> "$s / $a → " + answer(a, asked(s, s.contains("appel"))) })
        assertEquals(listOf("Remind me tonight at eight to call Mom", "Rappelle-moi ce soir à huit heures d'appeler maman"),
            listOf(FollowUps.said("eight", asked("Remind me tonight to call Mom", false), FollowUps.To.ROUTINES, since = 0L),
                FollowUps.said("huit heures", asked("Rappelle-moi ce soir d'appeler maman", true), FollowUps.To.ROUTINES, since = 0L)))
    }

    /** polish-rem-4-c (check-polish-rem-4-b 2): "cancel" / « annule » ends the question with Robot's own line (nothing added) and sets nothing. */
    @Test fun cancelEndsTheQuestionWithNothingSet() {
        val rows = listOf(Triple("Remind me tonight to call Mom", "cancel", false), Triple("Remind me tonight to call Mom", "cancel it", false),
            Triple("Hey Robot, remind me tonight to call Mom", "Hey Robot, cancel.", false), Triple("Rappelle-moi ce soir d'appeler maman", "annule", true),
            Triple("Rappelle-moi ce soir d'appeler maman", "Annule ça", true))
        assertEquals(rows.map { (s, a, fr) -> "$s / $a → RemindDropped(french=$fr), not an answer" },
            rows.map { (s, a, _) -> "$s / $a → ${dropped(a, asked(s, s.contains("appel")))}, ${answer(a, asked(s, s.contains("appel")))}" })
        // Neighbour: after another reply, "cancel" is its own ask.
        val later = asked("Remind me tonight to call Mom", false, listOf(ChatTurn("u2", TurnRole.USER, "what's the weather", 3L),
            ChatTurn("a2", TurnRole.ASSISTANT, "Sunny, 12 degrees.", 4L)))
        assertEquals("no line", dropped("cancel", later).takeUnless { it.startsWith("RemindDropped") } ?: "a line")
    }

    /** Neighbour (holds on the base): words with a time in them that ask something else stay their own asks. */
    @Test fun otherAsksStayTheirOwn() {
        val rows = listOf("8 more minutes", "eight more minutes", "text Sam I'll be there at 8", "set a timer for 8 minutes")
        assertEquals(rows.map { "$it → not an answer" }, rows.map { "$it → " + answer(it, asked("Remind me tonight to call Mom", false)) })
    }
}
