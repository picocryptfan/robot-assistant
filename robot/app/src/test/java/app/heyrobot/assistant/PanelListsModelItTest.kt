package app.heyrobot.assistant

import app.heyrobot.core.Action
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.lists.ItemBy
import app.heyrobot.core.lists.ListRef
import app.heyrobot.core.lists.ListsCommand
import app.heyrobot.core.lists.ListsRouter
import app.heyrobot.core.lists.ListsSettings
import app.heyrobot.sys.ListsVault
import app.heyrobot.sys.SoftListsKeys
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** fix-followups-143-b: an item the model added (add_to_list) is "it" for the next turn, as Robot's own add makes it. */
class PanelListsModelItTest {
    private val dir: File = Files.createTempDirectory("lists").toFile()
    private val vault = ListsVault(dir, SoftListsKeys(), settings = { ListsSettings() }, someoneElse = { false }, locked = { false }, now = { 1_000_000L })
    private val env = object : PanelLists.Env {
        override fun vault() = vault
        override fun settings() = ListsSettings()
        override fun locked() = false
        override fun someoneElse() = false
    }

    @After fun done() { PanelLists.forget(); dir.deleteRecursively() }

    @Test fun anItemTheModelAddedIsIt() {
        PanelLists.forget()
        assertEquals(ActionStatus.DONE, PanelLists.modelAdd(env, Action.AddToList("oat milk", made = true), ItemBy.YOU).status)
        val cmd = ListsRouter.route("actually remove it", PanelLists.heard()) as ListsCommand.Tick
        assertEquals(ListRef.It, cmd.list)
        assertEquals("oat milk", cmd.words.lowercase())
        assertEquals(Lang.EN, cmd.lang)
    }

    @Test fun severalTheModelAddedAskWhich() {
        PanelLists.forget()
        assertEquals(ActionStatus.DONE, PanelLists.modelAdd(env, Action.AddToList("milk, eggs", made = true), ItemBy.YOU).status)
        assertEquals(2, (ListsRouter.route("enlève-le", PanelLists.heard()) as ListsCommand.Which).items.size)
    }
}
