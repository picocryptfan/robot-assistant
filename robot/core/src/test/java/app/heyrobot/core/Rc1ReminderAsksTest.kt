package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** fix-20-rc1-rem: rc1's phone run ("Wrong replies" 1 to 3 in phone-2-0-rc1-a2), each sentence as typed there. */
class Rc1ReminderAsksTest {
    private val now = ZonedDateTime.of(2026, 11, 29, 10, 0, 0, 0, ZoneId.of("America/Halifax"))

    /** 1: a typo'd "remind" with a weekly time: the event the model adds gets its alert (no alert was a repeat that never rang). */
    @Test fun typedRemindEveryMondayGetsItsAlert() {
        for (words in listOf("remnd me to Robot test recycling z2 evry monday at 9", "remind me to Robot test recycling z2 every monday at 9")) {
            val heard = TurnWords.of(words, now, Lang.EN)
            assertTrue(words, AlarmWords.reminds(heard))
            for (w in listOf("monday at 9", "2026-11-30T09:00")) {
                val a = AlarmWords.remindAlert(Action.AddEvent("Robot test recycling z2", w), heard)
                assertTrue("$words / $w", a.alert && a.reminder)
            }
        }
    }

    /** 2: a typo'd place reminder gets the clean ask's answer (nothing set, the moments Robot can use), never an alarm with no time. */
    @Test fun typedPlaceReminderIsAPlaceNotAnAlarm() {
        assertEquals(RoutineCommand.RemindWhere(Lang.EN), RoutineRouter.route("remidn me to water the plants when i get hom", now))
        assertEquals(RoutineCommand.RemindWhere(Lang.EN), RoutineRouter.route("remind me to water the plants when I get home", now))
        assertEquals(RoutineCommand.RemindWhere(Lang.FR), RoutineRouter.route("rappelle-moi d'arroser les plantes quand j'arrive à la maison", now))
        for (w in listOf("remind me to call Sam when I get some time", "remind me to call Sam when I get come")) assertFalse(w, RoutineRouter.route(w, now) is RoutineCommand.RemindWhere)
    }

    /** 3: a time right after the place answer is that reminder at that time (a card with its alert), not an alarm. */
    @Test fun aTimeAfterThePlaceAnswerIsTheReminderAtIt() {
        fun h(asked: String, l: Lang) = listOf(ChatTurn("u1", TurnRole.USER, asked, 1L),
            ChatTurn("a1", TurnRole.ASSISTANT, app.heyrobot.core.i18n.RoutineStrings.momentPlace().render(app.heyrobot.core.i18n.Langs.of(l)), 2L))
        val full = FollowUps.said("at 6 pm then", h("remind me to water Robot test plants z2 when I get home", Lang.EN), FollowUps.To.ROUTINES, since = 0L)
        assertEquals("remind me to water Robot test plants z2 at 6 pm", full)
        val r = RoutineRouter.route(full!!, now) as RoutineCommand.RemindOn
        assertTrue(r.whenText, WhenParser.reads(r.whenText, now, Lang.EN)!!.sameTime(18, 0))
        val fr = FollowUps.said("à 18 h alors", h("rappelle-moi d'arroser les plantes quand j'arrive à la maison", Lang.FR), FollowUps.To.ROUTINES, since = 0L)
        assertTrue(fr ?: "null", fr != null && RoutineRouter.route(fr, now) is RoutineCommand.RemindOn)
        // Not after another reply, and not words that are another ask.
        assertEquals(null, FollowUps.said("at 6 pm then", listOf(ChatTurn("u1", TurnRole.USER, "remind me to water the plants when I get home", 1L),
            ChatTurn("a1", TurnRole.ASSISTANT, "Sure.", 2L)), FollowUps.To.ROUTINES, since = 0L))
        assertEquals(null, FollowUps.said("in 5 more minutes", h("remind me to water the plants when I get home", Lang.EN), FollowUps.To.ROUTINES, since = 0L))
    }

    @Test fun onlyRemindOneLetterOffBeforeMeIsRespelled() {
        assertEquals("remind me to call Sam", AlarmWords.respelled("remidn me to call Sam"))
        assertEquals("Remind me to call Sam", AlarmWords.respelled("Remind me to call Sam"))
        for (w in listOf("that reminds me to call Sam", "rewind me the song", "behind me is a car", "remember me")) assertEquals(w, AlarmWords.respelled(w))
        assertFalse(AlarmWords.reminds(TurnWords.of("that reminds me of Sam on monday at 9", now, Lang.EN)))
    }
}
