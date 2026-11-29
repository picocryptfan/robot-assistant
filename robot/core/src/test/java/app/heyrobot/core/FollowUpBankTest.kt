// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.lists.ListRef
import app.heyrobot.core.lists.ListsCommand
import app.heyrobot.core.lists.ListsHeard
import app.heyrobot.core.lists.ListsRouter
import app.heyrobot.core.read.ReadCommand
import app.heyrobot.core.read.ReadRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-followups-143: docs/plans/test-depth/followups.tsv's list and note rows (phone-142-everyday-c 1-7): a follow-up about
 * "it" right after the turn it follows, checked by what Robot does with it (the item ticked, the note read from the store,
 * the title kept).
 */
class FollowUpBankTest {
    private fun afterAdd(vararg items: String) = ListsHeard(focus = true, lastTurn = true, added = items.toList())

    private fun noteSaved(ask: String) = listOf(ChatTurn("1", TurnRole.USER, ask, 0L),
        ChatTurn("2", TurnRole.ASSISTANT, "Saved your note.", 1L, actions = listOf(ActionRecord(ToolName.ADD_NOTE, "Add a note", ActionStatus.DONE))))

    @Test fun `fu-12 remove it ticks the item the last turn added`() {
        assertEquals(ListsCommand.Tick("milk", ListRef.It, Lang.EN, delete = true), ListsRouter.route("Remove it", afterAdd("milk")))
        // phone-142-everyday-c 1: the words said on the phone.
        assertEquals(ListsCommand.Tick("oat milk", ListRef.It, Lang.EN, delete = true), ListsRouter.route("Actually remove it.", afterAdd("oat milk")))
    }

    @Test fun `fu-26 enleve-le ticks the item in French`() {
        assertEquals(ListsCommand.Tick("lait", ListRef.It, Lang.FR, delete = true), ListsRouter.route("Enlève-le", afterAdd("lait")))
        assertEquals(ListsCommand.Tick("lait d'avoine", ListRef.It, Lang.FR, delete = true), ListsRouter.route("En fait, enlève-le", afterAdd("lait d'avoine")))
    }

    @Test fun `remove it is no tick without an add just before or with several items`() {
        assertTrue(ListsRouter.route("Remove it", ListsHeard(focus = true, lastTurn = false, added = listOf("milk"))) !is ListsCommand.Tick)
        assertTrue(ListsRouter.route("Remove it", afterAdd("milk", "eggs")) !is ListsCommand.Tick)
    }

    @Test fun `fu-13 and cv-not1_3 read it back reads the last note from the store`() {
        val full = FollowUps.said("Read it back", noteSaved("Take a note: the car is parked on level 3"), FollowUps.To.READ)
        assertEquals("read me my last note", full)
        assertTrue("${ReadRouter.route(full!!)}", ReadRouter.route(full) is ReadCommand.Note)
        assertNull(FollowUps.said("Read it back", listOf(ChatTurn("1", TurnRole.USER, "hi", 0L), ChatTurn("2", TurnRole.ASSISTANT, "Hi.", 1L)), FollowUps.To.READ))
    }

    @Test fun `fu-27 relis-la reads the last note in French`() {
        val full = FollowUps.said("Relis-la", noteSaved("Prends une note : l'auto est stationnée au niveau 3"), FollowUps.To.READ)
        assertEquals("lis-moi ma dernière note", full)
        assertTrue("${ReadRouter.route(full!!)}", ReadRouter.route(full) is ReadCommand.Note)
        assertEquals("lis-moi ma dernière note", FollowUps.said("Relis-la-moi", noteSaved("x"), FollowUps.To.READ))
    }

    @Test fun `a note's title is your words or none, never the model's`() {
        // phone-142-everyday-c 7: "Bank Test Note" was nobody's words.
        assertNull(NoteDictation.keep(Action.AddNote("Call the bank about the test", "Bank Test Note"), "remind me in a note to call the bank about the test").title)
        assertNull(NoteDictation.keep(Action.AddNote("Call the bank about the test", "Bank Test Note"), "Take a note: call the bank about the test").title)
        assertEquals("Bank", NoteDictation.keep(Action.AddNote("Call the bank", "Bank"), "remind me in a note to call the bank").title)
    }
}
