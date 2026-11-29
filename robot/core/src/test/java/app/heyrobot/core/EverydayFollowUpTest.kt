// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-everyday-143: the flashlight follow-up, "what can you do" and a note's title as typed. */
class EverydayFollowUpTest {
    private val en = Langs(Lang.EN, Lang.EN, Lang.EN)
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private fun lightTurn(ask: String) = listOf(ChatTurn("1", TurnRole.USER, ask, 0L),
        ChatTurn("2", TurnRole.ASSISTANT, "Flashlight on.", 1L, actions = listOf(ActionRecord(ToolName.FLASHLIGHT, "Turn the flashlight on", ActionStatus.DONE))))

    @Test fun turnItOffRightAfterTheFlashlightMeansIt() {
        val h = lightTurn("turn on the flashlight")
        val said = FollowUps.said("turn it off", h)
        assertEquals("turn off the flashlight", said)
        // The chain: the light counts as asked, so it acts like "turn off the flashlight" (no card: ApprovalGate.ASKS_WHEN_UNSAID).
        assertTrue(ToolName.FLASHLIGHT in ToolRouter.asked(said!!, h.first().text))
        assertEquals("turn on the flashlight", FollowUps.said("Turn it back on, please.", h))
        assertNull(LightFollowUp.what("turn it off", h))
    }

    @Test fun eteinsLaRightAfterTheFlashlightMeansIt() {
        val h = lightTurn("allume la lampe de poche")
        for (q in listOf("Éteins-la", "éteins-le", "ferme-la")) {
            val said = FollowUps.said(q, h)
            assertEquals(q, "éteins la lampe de poche", said)
            assertTrue(q, ToolName.FLASHLIGHT in ToolRouter.asked(said!!))
        }
        assertEquals("allume la lampe de poche", FollowUps.said("rallume-la", h))
    }

    @Test fun onlyRightAfterRobotTurnedTheFlashlight() {
        val h = lightTurn("turn on the flashlight")
        val later = h + ChatTurn("3", TurnRole.USER, "what time is it", 2L) + ChatTurn("4", TurnRole.ASSISTANT, "It's 3:00.", 3L)
        assertNull(FollowUps.said("turn it off", later))
        val declined = listOf(h[0], h[1].copy(actions = listOf(ActionRecord(ToolName.FLASHLIGHT, "x", ActionStatus.DECLINED))))
        assertNull(FollowUps.said("turn it off", declined))
        assertNull(FollowUps.said("turn off the radio", h))
        assertNull(LightFollowUp.what("turn it off", later))
    }

    @Test fun turnItOffWithNothingBeforeAsksWhatPlainly() {
        assertEquals("What do you want me to turn off?", LightFollowUp.what("turn it off", emptyList())!!.render(en))
        assertEquals("Qu’est-ce que tu veux que j’éteigne\u202f?", LightFollowUp.what("éteins-la", emptyList())!!.render(fr))
        assertNull(FollowUps.said("turn it off", emptyList()))
    }

    @Test fun whatCanYouDoIsRobotsOwnShortAnswer() {
        for (q in listOf("what can you do", "What can you do for me?", "so what can you do", "qu'est-ce que tu peux faire", "Qu’est-ce que tu peux faire ?", "que peux-tu faire")) assertTrue(q, CanDo.asked(q))
        for (q in listOf("what can you do about the noise", "what can you tell me about Paris", "tu peux faire un minuteur")) assertFalse(q, CanDo.asked(q))
        val e = CanDo.reply("what can you do")!!.render(en)
        val f = CanDo.reply("qu'est-ce que tu peux faire")!!.render(fr)
        for (t in listOf(e, f)) assertTrue(t, t.split(Regex("[.!?](\\s|$)")).filter { it.isNotBlank() }.size in 3..4)
        for (w in listOf("lists", "notes", "calendar", "timers", "alarms", "flashlight", "call", "Car mode", "offline", "Setup guide")) assertTrue(w, w in e)
        for (w in listOf("tes listes", "notes", "agenda", "minuteries", "lampe de poche", "appeler", "hors ligne", "Guide de configuration")) assertTrue(w, w in f)
        // What it names, the setup guide has a page for.
        // fix-timers-143-b (review finding 5): memory and weather too, in the reply's own words; "what are you doing" isn't asking.
        for (w in listOf("remember things for you", "tell you the weather")) assertTrue(w, w in e)
        for (w in listOf("je retiens des choses pour toi", "te donner la météo")) assertTrue(w, w in f)
        assertFalse(CanDo.asked("qu'est-ce que tu fais"))
        assertNull(CanDo.reply("Qu'est-ce que tu fais ?"))
    }

    // fix-timers-143-b (review finding 8): on, off, on in one conversation, as the panel calls it (FollowUps.To.MODEL).
    @Test fun onOffOnInOneConversation() {
        fun reply(id: String, said: String, t: Long) = ChatTurn(id, TurnRole.ASSISTANT, said, t, actions = listOf(ActionRecord(ToolName.FLASHLIGHT, said, ActionStatus.DONE)))
        val h = mutableListOf(ChatTurn("1", TurnRole.USER, "turn on the flashlight", 0L), reply("2", "Flashlight on.", 1L))
        assertEquals("turn off the flashlight", FollowUps.said("turn it off", h, FollowUps.To.MODEL))
        h += ChatTurn("3", TurnRole.USER, "turn it off", 2L); h += reply("4", "Flashlight off.", 3L)
        assertEquals("turn on the flashlight", FollowUps.said("turn it back on", h, FollowUps.To.MODEL))
        h += ChatTurn("5", TurnRole.USER, "turn it back on", 4L); h += reply("6", "Flashlight on.", 5L)
        assertEquals("éteins la lampe de poche", FollowUps.said("éteins-la", h, FollowUps.To.MODEL))
        // Not on a photo, screen or helper turn (finding 1), nor in a conversation reopened from History, nor for the routines.
        assertNull(FollowUps.said("turn it off", h, FollowUps.To.MODEL, plain = false))
        assertNull(FollowUps.said("turn it off", h, FollowUps.To.MODEL, since = 6L))
        assertNull(FollowUps.said("turn it off", h, FollowUps.To.ROUTINES))
        // Finding 3: the read tools carry over from the turn before, also when this turn's words were rewritten.
        val asked = h.filter { it.role == TurnRole.USER }.map { it.text }
        assertEquals("turn it off", FollowUps.before("turn on the flashlight", asked))
        assertEquals("turn it off", FollowUps.before("turn it back on", asked))
        assertEquals("turn it back on", FollowUps.before("what time is it", asked))
    }

    @Test fun noteTitleKeepsTheWordsAsTyped() {
        assertEquals("Robot test", NoteDictation.keep(Action.AddNote("Robot test buy stamps", "Robot Test"), "note: Robot test buy stamps").title)
        assertEquals("Robot test", NoteDictation.keep(Action.AddNote("Robot test acheter des timbres", "Robot Test"), "note: Robot test acheter des timbres").title)
        assertEquals("Plumber", NoteDictation.keep(Action.AddNote("Plumber Tuesday at 9", "plumber"), "note: Plumber Tuesday at 9").title)
    }
}
