// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.r2r

import app.heyrobot.core.link.CodeState
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.MakeCodeResult
import app.heyrobot.core.link.PairCodeForm
import app.heyrobot.core.link.UseCodeResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/** r2r-pair-walkthrough's link test (docs/plans/r2r-pair-walkthrough.md, T1): what became of a code outlives :link's process. */
class LinkPairWalkTest {
    @get:Rule val tmp = TemporaryFolder(File("build/tmp").apply { mkdirs() })
    private val t0 = 1_790_000_000_000L
    private val robots = ArrayList<TestRobot>()
    @After fun tearDown() {
        for (r in robots) r.node?.close()
    }
    /** A Robot on [dir], [env] and [key]: a second one on the same three, with [restart], is the first one restarted. */
    private fun robot(name: String, n: Int, push: FakePushServer, dir: File = tmp.newFolder(), env: FakeEnv = FakeEnv(t0), key: SoftLinkKey = SoftLinkKey(), restart: Boolean = false): TestRobot =
        TestRobot(dir, env, null, n, null, push, name, key = key, restart = restart).also { robots += it; it.n().start(); it.n().wake() }
    private fun until(what: String, timeoutMs: Long = 15_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (check()) return
            Thread.sleep(20)
        }
        throw AssertionError("timed out: $what")
    }

    /** T1: C's :link restarted after it accepted the hello (on rc4 Android killed it as it thawed): the code still says USED, with its pairing. Fails on the base: the outcome lived only in memory, so the restarted node says CLOSED. */
    @Test fun t1TheCodesNodeRestartedAfterTheHelloSaysUsedWithThePairing() {
        val push = FakePushServer()
        val c = robot("Matt", 1, push)
        val u = robot("Sam", 2, push)
        val made = c.n().makeCode(LinkMode.PRIVATE, false).get(20, TimeUnit.SECONDS)
        assertEquals(MakeCodeResult.OK, made.result)
        val code = made.id!!
        assertEquals(UseCodeResult.SENT, u.n().useCode("Here's my code: ${made.code!!.text()}", PairCodeForm.PASTED, LinkMode.PRIVATE).get(30, TimeUnit.SECONDS).result)
        until("Matt's Robot took the hello") { c.n().codeState(code).get(10, TimeUnit.SECONDS).first == CodeState.USED }
        val pairing = c.n().codeState(code).get(10, TimeUnit.SECONDS).second
        assertNotNull(pairing)
        c.node?.close()
        robots -= c
        val again = robot("Matt", 1, push, c.dir, c.env, c.key, restart = true)
        assertEquals(CodeState.USED to pairing, again.n().codeState(code).get(10, TimeUnit.SECONDS))
    }
}
