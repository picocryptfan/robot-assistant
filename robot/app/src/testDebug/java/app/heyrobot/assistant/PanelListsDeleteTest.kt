// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import app.heyrobot.core.Action
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.AskWhy
import app.heyrobot.core.link.ListShare
import app.heyrobot.core.link.requests.ListOp
import app.heyrobot.core.link.requests.LsOffer
import app.heyrobot.core.link.requests.LsOp
import app.heyrobot.core.link.requests.ListItem as WireItem
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.ConversationCodec
import app.heyrobot.core.Executed
import app.heyrobot.core.Prepared
import app.heyrobot.core.StoredConversation
import app.heyrobot.core.RLog
import app.heyrobot.core.TurnRole
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.VoiceLogCodec
import app.heyrobot.core.VoiceLogText
import app.heyrobot.core.toPromptTurns
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.ListsStrings
import app.heyrobot.core.lists.ItemBy
import app.heyrobot.core.lists.ItemHow
import app.heyrobot.core.lists.ListQuote
import app.heyrobot.core.lists.ListRole
import app.heyrobot.core.lists.ListsCommand
import app.heyrobot.core.lists.ListsEdit
import app.heyrobot.core.lists.ListsFile
import app.heyrobot.core.lists.ListsId
import app.heyrobot.core.lists.ListsLoad
import app.heyrobot.core.lists.ListsSettings
import app.heyrobot.sys.ListsVault
import app.heyrobot.sys.SoftListsKeys
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File

/**
 * lists-plan.md §3.6 and §5 (LS3): your list words in the panel, done by code through a vault with software keys. Replies
 * and Undo, the list in focus, a read kept in History as a placeholder (D17), the lock's rules (the journal, "Hear and tick
 * on the lock screen", a phone lock for someone else), secrets refused, Empty only by a tap, and no list's words in a log.
 */
/** lists-delete-143 (question 127): "remove", "take … off", "delete" delete an item, with Undo; "tick off", "cross off", "got", "bought" tick. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PanelListsDeleteTest {
    @get:Rule val tmp = TemporaryFolder(File("build/tmp").apply { mkdirs() })

    private val ctx = RuntimeEnvironment.getApplication()
    private var settings = ListsSettings()
    private var lockedNow = false
    private var someoneElse = false
    private val keys = SoftListsKeys()
    private val vault by lazy { ListsVault(File(tmp.root, "lists"), keys, settings = { settings }, someoneElse = { someoneElse }, locked = { lockedNow }) }
    private var n = 0
    /** LS4: what the model's LIST_SPLIT answers for a piece (null: no model), and the pieces it was asked. */
    private var splitAnswer: (String) -> String? = { null }
    private val splitAsked = ArrayList<String>()
    private val heard = HashSet<String>()

    @Before fun phone() {
        PanelLists.env = object : PanelLists.Env {
            override fun vault(): ListsVault = this@PanelListsDeleteTest.vault
            override fun settings(): ListsSettings = this@PanelListsDeleteTest.settings
            override fun locked(): Boolean = lockedNow
            override fun someoneElse(): Boolean = this@PanelListsDeleteTest.someoneElse
            override fun split(piece: String): String? = splitAnswer(piece).also { splitAsked += piece }
            override fun heardPeers(ids: Set<String>) { heard += ids }
        }
        PanelLists.forget()
    }

    @After fun clean() {
        PanelLists.forget()
        PanelLists.env = null
    }

    private fun lock(on: Boolean) {
        lockedNow = on
        keys.locked = on
    }

    /** [t] through the router and the panel's lists, as the panel would; null when Lists doesn't take it. */
    private fun say(t: String, langs: Langs = Langs.EN): PanelLists.Reply? {
        val c = PanelLists.route(ctx, t) ?: return null
        return PanelLists.handle(ctx, "reply${n++}", c, langs, spoken = true)
    }

    private fun PanelLists.Reply.en(): String = text.render(Langs.EN)
    private fun plain(s: String) = s.replace(' ', ' ').replace(' ', ' ')

    private fun file(): ListsFile = (vault.load() as ListsLoad.Loaded).value
    private fun shopping() = file().withRole(ListRole.SHOPPING)!!

    private val fr = Langs.of(Lang.FR)
    private fun live() = shopping().items.filter { it.live }.map { it.text }

    /** [t] deletes eggs with a card whose Undo puts them back where they were, ticked or not. */
    private fun deletes(t: String, langs: Langs, line: String) {
        val before = live()
        val r = say(t, langs)!!
        assertEquals(t, line, plain(r.text.render(langs)))
        assertFalse(t, live().any { it.contains("ufs") || it == "eggs" })
        assertNull(t, PanelLists.undo(ctx, r.card!!.undo!!, langs))
        assertEquals(t, before, live())
        assertEquals(t, before, shopping().open.map { it.text })
    }

    private fun ticks(t: String, langs: Langs, line: String, item: String) {
        val r = say(t, langs)!!
        assertEquals(t, line, plain(r.text.render(langs)))
        assertEquals(t, listOf(item), shopping().done.map { it.text })
        assertNull(t, PanelLists.undo(ctx, r.card!!.undo!!, langs))
        assertTrue(t, shopping().done.isEmpty())
    }

    @Test fun removeTakeOffAndDeleteDeleteWithUndoInPlace() {
        say("add milk, eggs and bread to the shopping list")
        for (t in listOf("remove eggs from my shopping list", "take eggs off", "take eggs off my list", "delete eggs", "remove eggs"))
            deletes(t, Langs.EN, "Removed eggs from Shopping.")
    }

    @Test fun tickOffCrossOffGotAndBoughtTick() {
        say("add milk, eggs and bread to the shopping list")
        for (t in listOf("tick off eggs", "cross off eggs", "got eggs", "bought eggs", "I got eggs", "cross eggs off my list"))
            ticks(t, Langs.EN, "Ticked off eggs.", "eggs")
    }

    @Test fun aNameOnTwoItemsAsksWhichAndDeletesNothing() {
        say("add oat milk and almond milk to the shopping list")
        assertEquals("Oat milk or Almond milk?", say("remove milk from the shopping list")!!.en())
        assertEquals("Oat milk or Almond milk?", say("take milk off the shopping list")!!.en())
        assertEquals(2, live().size)
        assertTrue(shopping().done.isEmpty())
    }

    @Test fun aTickedItemIsDeletedTooAndUndoKeepsItTicked() {
        say("add milk and eggs to the shopping list")
        say("cross off eggs")
        val r = say("remove eggs from the shopping list")!!
        assertEquals("Removed eggs from Shopping.", r.en())
        assertEquals(listOf("milk"), live())
        assertNull(PanelLists.undo(ctx, r.card!!.undo!!, Langs.EN))
        assertEquals(listOf("eggs"), shopping().done.map { it.text })
    }

    @Test fun removeItAfterAnAddDeletesAndCrossItOffTicks() {
        say("add eggs to the shopping list")
        assertEquals("Removed eggs from Shopping.", say("actually remove it")!!.en())
        assertTrue(live().isEmpty())
        say("add eggs to the shopping list")
        assertEquals("Ticked off eggs.", say("cross it off")!!.en())
        assertEquals(listOf("eggs"), shopping().done.map { it.text })
        say("add milk and bread to the shopping list")
        say("remove it")
        assertEquals("Removed bread from Shopping.", say("bread")!!.en())
        assertFalse(live().contains("bread"))
    }

    @Test fun inFrenchEnleveRetireOteSupprimeDeleteAndRayeCocheTick() {
        say("ajoute du lait, des œufs et du pain à ma liste d'épicerie", fr)
        for (t in listOf("enlève les œufs de ma liste d'épicerie", "retire les œufs de la liste d'épicerie", "ôte les œufs", "supprime les œufs", "efface les œufs de ma liste d'épicerie"))
            deletes(t, fr, "Enlevé de la liste Épicerie : œufs.")
        for (t in listOf("raye les œufs", "coche les œufs", "j'ai acheté les œufs"))
            ticks(t, fr, "Coché : œufs.", "œufs")
    }

    @Test fun aDeleteWhileLockedChangesNothing() {
        say("add milk and eggs to the shopping list")
        settings = settings.copy(lockScreen = true)
        lock(true)
        val r = say("remove eggs from the shopping list")
        lock(false)
        assertEquals(listOf("milk", "eggs"), live())
        assertNull(r?.card)
    }
}
