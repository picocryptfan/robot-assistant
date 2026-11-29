// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.r2r

import app.heyrobot.core.link.CodeState
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.PairCodeForm
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/** r2r-pair-walkthrough-i, item 7 (F7): Sam's Robot keeps when Matt's switched their pairing to Anonymous, so Requests shows S21. Fails on 0c5b73e05: :link kept no such time (no switched()). */
class LinkSwitchedTest {
    @get:Rule val tmp = TemporaryFolder(File("build/tmp").apply { mkdirs() })
    private val t0 = 1_790_000_000_000L
    private val robots = ArrayList<TestRobot>()
    /** An Anonymous pairing's requests go over Tor: without one, Matt's `mode.raise` never leaves his phone. */
    private val tor = FakeTorNetwork()
    @After fun tearDown() { for (r in robots) r.node?.close() }
    private fun robot(name: String, n: Int, push: FakePushServer): TestRobot =
        TestRobot(tmp.newFolder(), FakeEnv(t0), null, n, tor, push, name).also { robots += it; it.n().start(); it.n().wake() }
    private fun until(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end) { if (check()) return; Thread.sleep(20) }
        throw AssertionError("timed out: $what")
    }

    /** Both phones paired by a code: Matt's pairing id, Sam's. */
    private fun paired(c: TestRobot, u: TestRobot): Pair<String, String> {
        val made = c.n().makeCode(LinkMode.PRIVATE, false).get(20, TimeUnit.SECONDS)
        val onU = u.n().useCode(made.code!!.text(), PairCodeForm.PASTED, LinkMode.PRIVATE).get(30, TimeUnit.SECONDS).pairing!!
        until("Matt's Robot took the hello") { c.n().codeState(made.id!!).get(10, TimeUnit.SECONDS).first == CodeState.USED }
        val onC = c.n().codeState(made.id!!).get(10, TimeUnit.SECONDS).second!!
        until("Sam's pairing answered") { u.n().pairings().get(10, TimeUnit.SECONDS)[onU] == PairingState.ACTIVE }
        return onC to onU
    }

    @Test fun theirSwitchToAnonymousIsKeptForRequests() {
        val push = FakePushServer()
        val c = robot("Matt", 1, push)
        val u = robot("Sam", 2, push)
        val (onC, onU) = paired(c, u)
        assertTrue(u.n().switched().get(10, TimeUnit.SECONDS).isEmpty())
        assertTrue(c.n().raise(onC).get(10, TimeUnit.SECONDS))
        until("Sam's Robot has Matt's switch") { u.n().switched().get(10, TimeUnit.SECONDS).containsKey(onU) }
        assertTrue(u.n().switched().get(10, TimeUnit.SECONDS)[onU]!! >= t0 / 1000)
        // Your own switch isn't theirs: nothing on Matt's side.
        assertFalse(c.n().switched().get(10, TimeUnit.SECONDS).containsKey(onC))
    }
}
