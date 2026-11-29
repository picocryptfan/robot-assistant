// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.r2r

import app.heyrobot.core.link.CodeState
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.PairCodeForm
import app.heyrobot.core.link.PairWalk
import app.heyrobot.core.link.UseCodeResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/** r2r-pair-walkthrough F4 (the builder's): the walk record and a code's outcome outlive :link's process. */
class LinkWalkStoreTest {
    @get:Rule val tmp = TemporaryFolder(File("build/tmp").apply { mkdirs() })
    private val t0 = 1_790_000_000_000L
    private val robots = ArrayList<TestRobot>()
    @After fun tearDown() { for (r in robots) r.node?.close() }
    private fun robot(name: String, n: Int, push: FakePushServer, dir: File = tmp.newFolder(), env: FakeEnv = FakeEnv(t0), key: SoftLinkKey = SoftLinkKey(), restart: Boolean = false): TestRobot =
        TestRobot(dir, env, null, n, null, push, name, key = key, restart = restart).also { robots += it; it.n().start(); it.n().wake() }
    private fun again(r: TestRobot, name: String, n: Int, push: FakePushServer): TestRobot { r.node?.close(); robots -= r; return robot(name, n, push, r.dir, r.env, r.key, restart = true) }
    private fun until(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end) { if (check()) return; Thread.sleep(20) }
        throw AssertionError("timed out: $what")
    }

    @Test fun bothWalksAreStoredAndTheirStepsOutliveARestart() {
        val push = FakePushServer()
        var c = robot("Matt", 1, push)
        var u = robot("Sam", 2, push)
        val made = c.n().makeCode(LinkMode.PRIVATE, false).get(20, TimeUnit.SECONDS)
        val sent = u.n().useCode(made.code!!.text(), PairCodeForm.PASTED, LinkMode.PRIVATE).get(30, TimeUnit.SECONDS)
        assertEquals(UseCodeResult.SENT, sent.result)
        val onU = sent.pairing!!
        assertEquals(PairWalk.U to PairWalk.HELLO, u.n().walks().get(10, TimeUnit.SECONDS)[onU]!!.let { it.role to it.step })
        until("Matt's Robot took the hello") { c.n().codeState(made.id!!).get(10, TimeUnit.SECONDS).first == CodeState.USED }
        val onC = c.n().codeState(made.id!!).get(10, TimeUnit.SECONDS).second!!
        assertEquals(PairWalk.C to PairWalk.WHO, c.n().walks().get(10, TimeUnit.SECONDS)[onC]!!.let { it.role to it.step })
        assertTrue(c.n().setWalk(onC, PairWalk.COMPARE, PairWalk.MATCH).get(10, TimeUnit.SECONDS))
        assertFalse("a step never goes back", c.n().setWalk(onC, "BACK", null).get(10, TimeUnit.SECONDS))
        c = again(c, "Matt", 1, push)
        val w = c.n().walks().get(10, TimeUnit.SECONDS)[onC]!!
        assertEquals(listOf(PairWalk.C, PairWalk.COMPARE, PairWalk.MATCH), listOf(w.role, w.step, w.mine))
        assertTrue(c.n().setWalk(onC, PairWalk.WHO, null).get(10, TimeUnit.SECONDS))
        assertEquals("a step never goes back", PairWalk.COMPARE, c.n().walks().get(10, TimeUnit.SECONDS)[onC]!!.step)
        u = again(u, "Sam", 2, push)
        assertEquals(PairWalk.U, u.n().walks().get(10, TimeUnit.SECONDS)[onU]!!.role)
    }

    @Test fun aCancelledCodeSaysSoAfterARestart() {
        val push = FakePushServer()
        var c = robot("Matt", 1, push)
        val made = c.n().makeCode(LinkMode.PRIVATE, false).get(20, TimeUnit.SECONDS)
        assertNull(c.n().codeEnd(made.id!!).get(10, TimeUnit.SECONDS))
        assertTrue(c.n().cancelCode(made.id!!).get(10, TimeUnit.SECONDS))
        c = again(c, "Matt", 1, push)
        assertEquals(CodeState.CLOSED to null, c.n().codeState(made.id!!).get(10, TimeUnit.SECONDS))
        assertEquals(PairWalk.CANCELLED, c.n().codeEnd(made.id!!).get(10, TimeUnit.SECONDS))
    }
}
