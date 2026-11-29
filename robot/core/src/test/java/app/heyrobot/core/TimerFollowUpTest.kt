// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.guide.GuideStep
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.ToolStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** fix-timers-143: "how long is left on it", "cancel it" and "what timers do I have" after Robot set a timer, EN and FR. */
class TimerFollowUpTest {
    private val en = Langs(Lang.EN, Lang.EN, Lang.EN)
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private val zone = ZoneId.of("America/Halifax")
    private val now = 1_763_100_000_000L
    private fun route(q: String) = RoutineRouter.route(q, ZonedDateTime.now(zone))
    private fun timerTurn(ask: String) = listOf(ChatTurn("1", TurnRole.USER, ask, 0L),
        ChatTurn("2", TurnRole.ASSISTANT, "Timer set for 3 hours.", 1L, actions = listOf(ActionRecord(ToolName.SET_TIMER, "Set a timer", ActionStatus.DONE))))

    @Test fun howLongIsLeftOnItAfterATimerAsksRobotsRecord() {
        val h = timerTurn("set a timer for 3 hours")
        for (q in listOf("how long is left on it", "How much time is left?", "when does it go off")) {
            val said = FollowUps.said(q, h)
            assertEquals(q, "how much time is left on my timer", said)
            assertEquals(q, RoutineCommand.TimerLeft(false), route(said!!))
        }
    }

    @Test fun combienIlResteAfterATimerAsksRobotsRecord() {
        val h = timerTurn("mets une minuterie de 3 heures")
        for (q in listOf("Combien de temps il reste ?", "il reste combien de temps", "combien de temps reste-t-il")) {
            val said = FollowUps.said(q, h)
            assertEquals(q, "combien de temps reste-t-il à ma minuterie", said)
            assertEquals(q, RoutineCommand.TimerLeft(true), route(said!!))
        }
    }

    @Test fun itRightAfterAClockTimerPassesPhoneLockThenReachesTheRoutines() {
        // fix-clock-timer-it-b item 3: the panel's whole route, Phone lock first (PanelController: PanelLock.route, then
        // FollowUps.said to the routines), in the same conversation, whether a lock is on or not.
        val now = ZonedDateTime.now(zone)
        for ((q, set, routed) in listOf(Triple("How long is left on it?", "set a timer for 3 hours", RoutineCommand.TimerLeft(false)),
            Triple("Il reste combien ?", "mets une minuterie de 3 heures", RoutineCommand.TimerLeft(true)))) {
            for (on in listOf(false, true)) assertNull("$q lock $on", app.heyrobot.core.lock.LockRouter.route(q, now, phoneLock = true, lockOn = on))
            assertEquals(q, routed, route(FollowUps.said(q, timerTurn(set))!!))
        }
        for ((q, set) in listOf("Cancel it" to "set a timer for 3 hours", "Annule-le" to "mets une minuterie de 3 heures")) {
            for (on in listOf(false, true)) assertNull("$q lock $on", app.heyrobot.core.lock.LockRouter.route(q, now, phoneLock = true, lockOn = on))
            assertTrue(q, route(FollowUps.said(q, timerTurn(set))!!) is RoutineCommand.CantCancel)
        }
    }

    @Test fun cancelItAfterATimerIsCancelMyTimer() {
        val h = timerTurn("set a timer for 3 hours")
        for (q in listOf("cancel it", "Stop it, please.", "cancel that")) assertEquals(q, "cancel my timer", FollowUps.said(q, h))
        val c = route("cancel my timer") as RoutineCommand.CantCancel
        assertTrue(c.timer); assertFalse(c.french)
    }

    @Test fun annuleLeAfterATimerIsAnnuleLaMinuterie() {
        val h = timerTurn("mets une minuterie de 3 heures")
        for (q in listOf("annule-le", "Annule-la", "arrête-la")) assertEquals(q, "annule la minuterie", FollowUps.said(q, h))
        val c = route("annule la minuterie") as RoutineCommand.CantCancel
        assertTrue(c.timer); assertTrue(c.french)
    }

    @Test fun theChainInOneConversation() {
        val h = timerTurn("set a timer for 3 hours").toMutableList()
        assertEquals("how much time is left on my timer", FollowUps.said("how long is left on it", h))
        h += ChatTurn("3", TurnRole.USER, "how long is left on it", 2L)
        h += ChatTurn("4", TurnRole.ASSISTANT, "Your timer for 3 hours has 3 hours left.", 3L) // Robot's own answer: no action
        assertEquals(RoutineCommand.TimerLeft(false, list = true), route("what timers do I have"))
        h += ChatTurn("5", TurnRole.USER, "what timers do I have", 4L)
        h += ChatTurn("6", TurnRole.ASSISTANT, "Your timer for 3 hours has 3 hours left.", 5L)
        assertEquals("cancel my timer", FollowUps.said("cancel it", h))
    }

    // fix-timers-143-b: a timer's "it" holds while it's in Robot's record, other turns between, and not past a reopen.
    @Test fun aTimersItHoldsWhileKeptOtherTurnsBetween() {
        // fix-143-rc1 (review-143-rc1 M2): the turns between are about the timer; another thing between ends it (below).
        val h = timerTurn("set a timer for 3 hours") + ChatTurn("3", TurnRole.USER, "what timers do I have", 2L) +
            ChatTurn("4", TurnRole.ASSISTANT, "Your timer for 3 hours has 3 hours left.", 3L)
        assertEquals("cancel my timer", FollowUps.said("cancel it", h, FollowUps.To.ROUTINES))
        assertEquals("annule la minuterie", FollowUps.said("annule-le", h, FollowUps.To.ROUTINES))
        assertNull(FollowUps.said("cancel it", h, FollowUps.To.ROUTINES, kept = { it != ToolName.SET_TIMER }))
        assertNull(FollowUps.said("cancel it", h, FollowUps.To.ROUTINES, since = 4L))
        assertNull(FollowUps.said("cancel it", h, FollowUps.To.MODEL))
        assertEquals("set a timer for 3 hours", FollowUps.before("cancel my timer", listOf("set a timer for 3 hours", "cancel it")))
        // Robot's own timers (named-timers) take the same full words: OwnTimerPanel.route cancels them for real, before the clock's path.
        assertEquals(TimerCommand.Cancel("", false), OwnTimerPhrases.route("cancel my timer", listOf(""), emptyList()))
        assertEquals(TimerCommand.Cancel("", true), OwnTimerPhrases.route("annule la minuterie", listOf(""), emptyList()))
    }

    // fix-143-rc1 (review-143-rc1 M2): "delete it" after an event, a list item, a note or the light never touches a timer.
    @Test fun aTimersItEndsWhenRobotDidSomethingElse() {
        fun after(user: String, reply: String, vararg tool: ToolName) = timerTurn("set a timer for 3 hours") + ChatTurn("3", TurnRole.USER, user, 2L) +
            ChatTurn("4", TurnRole.ASSISTANT, reply, 3L, actions = tool.map { ActionRecord(it, reply, ActionStatus.DONE) })
        val others = listOf(after("add a test event tomorrow at 9", "Added.", ToolName.ADD_EVENT), after("turn on the flashlight", "Flashlight on.", ToolName.FLASHLIGHT),
            after("take a note test note", "Noted."), after("tell me a joke", "A joke."))
        for (h in others) for (q in listOf("delete it", "remove that", "cancel it", "annule-le", "supprime-le", "how long is left on it"))
            assertNull("$q after ${h[2].text}", FollowUps.said(q, h, FollowUps.To.ROUTINES))
        assertEquals("turn off the flashlight", FollowUps.said("turn it off", others[1]))
    }

    // fix-143-rc1 (review-143-rc1 M3): one of Robot's own timers, set through its own words, takes "it" from the record it keeps.
    @Test fun anOwnTimersSetRecordCarriesIt() {
        val c = OwnTimerPhrases.route("set a timer for 5 minutes", listOf(""), emptyList())
        assertTrue("$c", c is TimerCommand.Set)
        assertNull(FollowUps.ownTimerSet(c!!, set = false))
        val h = listOf(ChatTurn("1", TurnRole.USER, "set a timer for 5 minutes", 0L),
            ChatTurn("2", TurnRole.ASSISTANT, "Timer set.", 1L, actions = listOfNotNull(FollowUps.ownTimerSet(c, set = true))))
        assertEquals("cancel my timer", FollowUps.said("cancel it", h, FollowUps.To.ROUTINES))
        assertEquals("how much time is left on my timer", FollowUps.said("how long is left on it", h, FollowUps.To.ROUTINES))
        assertEquals(TimerCommand.Cancel("", false), OwnTimerPhrases.route("cancel my timer", listOf(""), emptyList()))
    }

    // fix-143-rc1 (review-143-rc1 L7): the French list words are end-anchored, as the English.
    @Test fun aFrenchQuestionAboutBuyingATimerIsNotTheList() {
        for (q in listOf("quelle minuterie acheter pour la cuisine", "quels minuteurs sont les meilleurs", "est-ce qu'il y a des minuteries au magasin"))
            assertFalse(q, route(q) is RoutineCommand.TimerLeft)
        for (q in listOf("quelles minuteries j'ai", "quelles sont mes minuteries en cours", "est-ce que j'ai des minuteries actives"))
            assertTrue(q, route(q) is RoutineCommand.TimerLeft)
    }

    @Test fun nothingCarriesOverFromAnythingElse() {
        val light = listOf(ChatTurn("1", TurnRole.USER, "turn on the flashlight", 0L),
            ChatTurn("2", TurnRole.ASSISTANT, "Flashlight on.", 1L, actions = listOf(ActionRecord(ToolName.FLASHLIGHT, "Flashlight on", ActionStatus.DONE))))
        assertNull(FollowUps.said("cancel it", light))
        assertNull(FollowUps.said("cancel it", emptyList()))
        assertNull(FollowUps.said("annule-le", light))
        assertNull(FollowUps.said("cancel the meeting", timerTurn("set a timer for 3 hours")))
    }

    @Test fun whatTimersDoIHaveIsRobotsOwnAnswer() {
        for (q in listOf("what timers do I have", "do I have any timers", "are there any timers running", "what timers are running"))
            assertEquals(q, RoutineCommand.TimerLeft(false, list = true), route(q))
        for (q in listOf("quelles minuteries j'ai", "est-ce que j'ai des minuteries", "quelles sont mes minuteries"))
            assertEquals(q, RoutineCommand.TimerLeft(true, list = true), route(q))
        val t = listOf(RobotTimer(now - 60_000, 3 * 3_600))
        val e = TimerAsk.answer(t, now, zone, onlyMine = true).render(en)
        assertTrue(e, e.startsWith("Your timer for 3 hours has") && e.endsWith("Robot knows only the timers it set, not ones set in your clock app."))
        val f = TimerAsk.answer(t, now, zone, onlyMine = true).render(fr)
        assertTrue(f, f.endsWith(ToolStrings.timerOnlyMine().render(fr)) && f.contains("Robot ne connaît que les minuteries"))
        assertFalse(TimerAsk.answer(t, now, zone).render(en).contains("knows only"))
    }

    @Test fun aRunOutTimerLeavesTheRecord() {
        val t = listOf(RobotTimer(now - 3 * 3_600_000L - 60_000, 3 * 3_600))
        assertTrue(TimerAsk.running(t, now).isEmpty())
        for (l in listOf(en, fr)) {
            val a = TimerAsk.answer(t, now, zone, onlyMine = true).render(l)
            assertFalse(a, a.contains("left") || a.contains("Il reste") || a.contains("knows only"))
        }
        assertTrue(TimerAsk.answer(t, now, zone).render(en).startsWith("Your timer for 3 hours ran out at"))
        assertTrue(TimerAsk.kept(t, now + TimerAsk.KEEP_MS).isEmpty())
    }

    // fix-143-tim-c (phone-143-rc9 TIM-8): a timer, the light on and off, "How long is left on it?" (right), then "Cancel it"
    // got the model's "I don't have the ability", the timer still set. A question about the timer since the light makes "it"
    // the timer again. Each "Cancel it" goes the panel's way: FollowUps.said to the routines, then Robot's own timers' words.
    private fun tim8(set: String, on: String, off: String, left: String, leftReply: String): List<ChatTurn> {
        val c = OwnTimerPhrases.route(set, emptyList(), emptyList())!!
        fun light(id: String, u: String, r: String, at: Long) = listOf(ChatTurn("u$id", TurnRole.USER, u, at),
            ChatTurn("r$id", TurnRole.ASSISTANT, r, at + 1, actions = listOf(ActionRecord(ToolName.FLASHLIGHT, r, ActionStatus.DONE))))
        return listOf(ChatTurn("1", TurnRole.USER, set, 0L), ChatTurn("2", TurnRole.ASSISTANT, "Timer set.", 1L, actions = listOfNotNull(FollowUps.ownTimerSet(c, set = true)))) +
            light("3", on, "Flashlight on.", 2L) + light("5", off, "Flashlight off.", 4L) +
            listOf(ChatTurn("7", TurnRole.USER, left, 6L), ChatTurn("8", TurnRole.ASSISTANT, leftReply, 7L))
    }
    private fun panelSaid(q: String, h: List<ChatTurn>) = OwnTimerPhrases.route(FollowUps.said(q, h, FollowUps.To.ROUTINES) ?: q, listOf(""), emptyList())

    @Test fun cancelItAfterTheLightAndATimerQuestionCancelsTheTimer() {
        val h = tim8("Set a timer for 10 minutes", "Turn on the flashlight", "Turn it off", "How long is left on it?", "Your timer has 9 minutes left.")
        for (q in listOf("Cancel it", "cancel that", "Stop it, please.")) assertEquals(q, TimerCommand.Cancel("", false), panelSaid(q, h))
        val f = tim8("Mets une minuterie de 10 minutes", "Allume la lampe de poche", "Éteins-la", "Combien de temps il reste ?", "Il reste 9 minutes à ta minuterie.")
        for (q in listOf("Annule-la", "annule-le", "Arrête-la")) assertEquals(q, TimerCommand.Cancel("", true), panelSaid(q, f))
    }

    @Test fun aTypoInCancelItAfterTheLightStillCancelsTheTimer() {
        val h = tim8("Set a timer for 10 minutes", "Turn on the flashlight", "Turn it off", "How long is left on it?", "Your timer has 9 minutes left.")
        assertEquals(TimerCommand.Cancel("", false), panelSaid("Cancle it", h))
    }
}
