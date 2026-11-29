// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.wiki

import app.heyrobot.core.lists.ListRef
import app.heyrobot.core.lists.ListsCommand
import app.heyrobot.core.lists.ListsHeard
import app.heyrobot.core.lists.ListsRouter
import app.heyrobot.core.i18n.Lang
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CountDownLatch

/** fix-wiki-review-143: must-fixes 8 (the answer to "which one should I remove?") and 9 (the dated path's deadline). */
class WikiDeadlineTest {
    @Test fun `9 a stalled article read gets a deadline, is closed and says it can't tell`() = runBlocking {
        val stalled = CountDownLatch(1)
        var closed = false
        val r = WikiTurn.run("How old was she when she died?", 1, { stalled.await(); emptyList() },
            ZonedDateTime.of(2026, 11, 14, 10, 0, 0, 0, ZoneId.of("America/Halifax")), emptyList(), false,
            follow = WikiFollow.Ask.Age("Marie Curie", WikiFollow.At.DEATH, null, "en"),
            dated = { f -> WikiGuard.within(100, { closed = true; stalled.countDown() }, f) }) { null }
        assertTrue(closed)
        assertTrue("$r", r is WikiTurn.Result.Dated && r.text.contains("can't tell") && r.text.contains("Marie Curie"))
    }

    @Test fun `8 the answer to which one should I remove ticks that one`() {
        val which = ListsCommand.Which(listOf("milk", "eggs"), Lang.EN)
        val heard = ListsHeard(lastTurn = true, which = which)
        for (a in listOf("eggs", "The eggs.", "remove the eggs please"))
            assertEquals(a, ListsCommand.Tick("eggs", ListRef.It, Lang.EN), ListsRouter.route(a, heard))
        val fr = ListsHeard(lastTurn = true, which = ListsCommand.Which(listOf("lait", "œufs"), Lang.FR))
        assertEquals(ListsCommand.Tick("œufs", ListRef.It, Lang.FR), ListsRouter.route("les œufs", fr))
        // Not one of them, or the question has gone by: never a tick.
        assertTrue(ListsRouter.route("bread", heard) !is ListsCommand.Tick)
        assertTrue(ListsRouter.route("eggs", ListsHeard(lastTurn = false, which = which)) !is ListsCommand.Tick)
        assertNull(ListsRouter.picked("both", which))
    }
}
