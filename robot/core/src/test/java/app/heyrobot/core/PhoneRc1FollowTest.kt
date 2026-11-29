// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.lists.ListRef
import app.heyrobot.core.lists.ListsCommand
import app.heyrobot.core.lists.ListsHeard
import app.heyrobot.core.lists.ListsRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-phone-143-rc1 (phone-143-rc1, EVD-1, FU-1, EVD-4), in the phone's own words. 1 and 2 hold in one conversation: on the
 * phone each turn started a new one (the runner's openpanel.sh taps New conversation to find the panel), so "it" had
 * nothing before it. 3: texting forms of "what can you do" get Robot's own answer.
 */
class PhoneRc1FollowTest {
    private fun torch(words: String, on: Boolean) = listOf(ChatTurn("1", TurnRole.USER, words, 0L),
        ChatTurn("2", TurnRole.ASSISTANT, "Flashlight on.", 1L, actions = listOf(ActionRecord(ToolName.FLASHLIGHT, if (on) "Turn the flashlight on" else "Turn the flashlight off", ActionStatus.DONE))))

    @Test fun `1 turn it off right after the flashlight went on means the flashlight, EN and FR`() {
        assertEquals("turn off the flashlight", FollowUps.said("Turn it off", torch("Turn on the flashlight", true), FollowUps.To.MODEL))
        assertNull(LightFollowUp.what("Turn it off", torch("Turn on the flashlight", true)))
        assertEquals("éteins la lampe de poche", FollowUps.said("Éteins-la", torch("Allume la lampe de poche", true), FollowUps.To.MODEL))
        assertNull(LightFollowUp.what("Éteins-la", torch("Allume la lampe de poche", true)))
        // A new conversation has nothing for "it": Robot asks what (the phone's EVD-1 reply).
        assertNotNull(LightFollowUp.what("Turn it off", emptyList()))
    }

    @Test fun `2 actually remove it right after an add means the item added, EN and FR`() {
        val en = ListsHeard(focus = true, lastTurn = true, added = listOf("Robot test oat milk"))
        assertEquals(ListsCommand.Tick("Robot test oat milk", ListRef.It, Lang.EN, delete = true), ListsRouter.route("Actually remove it", en))
        val fr = ListsHeard(focus = true, lastTurn = true, added = listOf("lait d'avoine test Robot"))
        assertEquals(ListsCommand.Tick("lait d'avoine test Robot", ListRef.It, Lang.FR, delete = true), ListsRouter.route("Enlève-le", fr))
    }

    @Test fun `3 texting forms of what can you do get Robot's answer, nothing else does`() {
        for (q in listOf("wat can u do", "Wat can u do?", "what cn u do", "wat cn u do 4 me", "what else can u do", "wut can u do", "what r ur features",
            "tu peux faire quoi", "tu sais faire quoi", "tu px faire koi", "tu sais faire koi", "ke peux tu faire", "keske tu peux faire", "kesk tu sais faire"))
            assertTrue(q, CanDo.asked(q))
        for (q in listOf("what can you do about the noise", "wat can u do about the noise", "what can u tell me about Paris", "u up",
            "tu peux faire un minuteur", "tu px faire un minuteur", "what can you do with eggs"))
            assertFalse(q, CanDo.asked(q))
        assertNotNull(CanDo.reply("wat can u do"))
    }
}
