// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-rem-3 R-3.2 (audit #29): a 21st reminder is refused, never by dropping the oldest. With 20 waiting, the 20 stay as
 * they are (and the reply says the list is full). On the base add() keeps (same + new).takeLast(MAX), so the first waiting
 * reminder is deleted without a word. If add() comes to return a result (Full or the new list), adapt only [added] and
 * [addedBrief].
 */
class ReminderRoomTest {
    private val now = ZonedDateTime.of(2026, 11, 7, 20, 0, 0, 0, ZoneId.of("America/Halifax"))
    private val ms = now.toInstant().toEpochMilli()

    /** What the panel keeps for your words: the routed command as a reminder (PanelRoutines.remindWhen). */
    private fun said(text: String): MomentReminder {
        val c = RoutineRouter.route(text, now, emptyList(), id = "draft-1") as? RoutineCommand.RemindWhen ?: error("not a moment reminder: $text")
        return MomentReminder("new", c.text, c.moment, ms, c.between)
    }

    private fun added(list: List<MomentReminder>, r: MomentReminder): List<MomentReminder> = MomentReminders.add(list, r)
    private fun addedBrief(list: List<BriefReminder>, text: String, day: LocalDate): List<BriefReminder> = BriefReminders.add(list, text, day)

    private fun twenty(m: Moment, words: (Int) -> String) = (1..MomentReminders.MAX).map { MomentReminder("w$it", words(it), m, ms - 100_000L + it) }

    // R-3.2, EN: twenty "when I get in the car" reminders wait (the car hasn't been driven); "Remind me to call the garage
    // when I get in the car" leaves the twenty as they are. Fails on the base: "check the tire pressure 1" is gone.
    @Test fun aTwentyFirstCarReminderKeepsTheTwentyWaiting() {
        val waiting = twenty(Moment.CAR_ON) { "check the tire pressure $it" }
        val r = said("Remind me to call the garage when I get in the car")
        assertEquals(Moment.CAR_ON, r.moment)
        val after = added(waiting, r)
        assertTrue("the oldest waiting reminder was dropped: ${after.map { it.text }}", after.any { it.text == "check the tire pressure 1" })
        assertEquals(waiting, after)
    }

    // R-3.2, FR: « Rappelle-moi de passer au garage quand je sors de l'auto » with twenty waiting. Fails on the base the same
    // way: « rentrer l'épicerie 1 » is gone.
    @Test fun aTwentyFirstCarReminderKeepsTheTwentyWaitingInFrench() {
        val waiting = twenty(Moment.CAR_OFF) { "rentrer l'épicerie $it" }
        val r = said("Rappelle-moi de passer au garage quand je sors de l'auto")
        assertEquals(Moment.CAR_OFF, r.moment)
        val after = added(waiting, r)
        assertTrue("the oldest waiting reminder was dropped: ${after.map { it.text }}", after.any { it.text == "rentrer l'épicerie 1" })
        assertEquals(waiting, after)
    }

    // R-3.2, brief reminders, EN: twenty waiting for the morning, then "remind me in the morning to water the plants".
    // Fails on the base: "bring the passport 1" is gone.
    @Test fun aTwentyFirstBriefReminderKeepsTheTwentyWaiting() = briefCase("bring the passport", "water the plants")

    // R-3.2, brief reminders, FR: « rappelle-moi demain matin d'arroser les plantes » with twenty waiting. Fails on the base:
    // « apporter le passeport 1 » is gone.
    @Test fun aTwentyFirstBriefReminderKeepsTheTwentyWaitingInFrench() = briefCase("apporter le passeport", "arroser les plantes")

    private fun briefCase(waitingWords: String, newWords: String) {
        val day = BriefReminders.dayFor(now, tomorrow = false)
        val waiting = (1..BriefReminders.MAX).fold(emptyList<BriefReminder>()) { l, i -> addedBrief(l, "$waitingWords $i", day) }
        assertEquals(BriefReminders.MAX, waiting.size)
        val after = addedBrief(waiting, newWords, day)
        assertTrue("the oldest waiting reminder was dropped: ${after.map { it.text }}", after.any { it.text == "$waitingWords 1" })
        assertEquals(waiting, after)
    }
}
