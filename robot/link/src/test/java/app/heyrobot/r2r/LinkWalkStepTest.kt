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
import app.heyrobot.core.link.requests.LinkCaps
import app.heyrobot.core.link.requests.RequestType

/** r2r-pair-walkthrough F5 (the builder's): pair.step tells the other phone each step; an older Robot is never sent one. */
class LinkWalkStepTest {
    @get:Rule val tmp = TemporaryFolder(File("build/tmp").apply { mkdirs() })
    private val t0 = 1_790_000_000_000L
    private val robots = ArrayList<TestRobot>()
    @After fun tearDown() { for (r in robots) r.node?.close() }
    private fun robot(name: String, n: Int, push: FakePushServer): TestRobot =
        TestRobot(tmp.newFolder(), FakeEnv(t0), null, n, null, push, name).also { robots += it; it.n().start(); it.n().wake() }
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

    @Test fun eachPhoneSeesTheOthersStepAndAnswer() {
        val push = FakePushServer()
        val c = robot("Matt", 1, push)
        val u = robot("Sam", 2, push)
        val (onC, onU) = paired(c, u)
        assertTrue(c.n().setWalk(onC, PairWalk.COMPARE, PairWalk.MATCH).get(10, TimeUnit.SECONDS))
        until("Sam's phone has Matt's match") { u.n().walks().get(10, TimeUnit.SECONDS)[onU]!!.let { it.theirStep == PairWalk.COMPARE && it.theirAnswer == PairWalk.MATCH } }
        assertTrue(u.n().setWalk(onU, PairWalk.PERMS, PairWalk.MATCH).get(10, TimeUnit.SECONDS))
        until("Matt's phone has Sam's step") { c.n().walks().get(10, TimeUnit.SECONDS)[onC]!!.theirStep == PairWalk.PERMS }
        val w = c.n().walks().get(10, TimeUnit.SECONDS)[onC]!!
        assertEquals(PairWalk.MATCH to PairWalk.MATCH, w.mine to w.theirAnswer)
    }

    @Test fun theirNoMatchEndsThePairingHereToo() {
        val push = FakePushServer()
        val c = robot("Matt", 1, push)
        val u = robot("Sam", 2, push)
        val (onC, onU) = paired(c, u)
        assertTrue(u.n().setWalk(onU, PairWalk.ENDED, PairWalk.NO_MATCH).get(10, TimeUnit.SECONDS))
        assertTrue(u.n().unpair(onU).get(10, TimeUnit.SECONDS))
        until("Matt's pairing ended") { c.n().pairings().get(10, TimeUnit.SECONDS)[onC] == PairingState.ENDED }
        assertEquals(PairWalk.NO_MATCH, c.n().walks().get(10, TimeUnit.SECONDS)[onC]?.theirAnswer)
    }

    @Test fun anOlderRobotIsNeverSentOneAndStillPairs() {
        val push = FakePushServer()
        val c = robot("Matt", 1, push)
        val u = robot("Sam", 2, push)
        val (onC, _) = paired(c, u)
        // Matt's Robot as an older one sees Sam's: its hello's caps without pair.step.
        c.n().settle().get(10, TimeUnit.SECONDS)
        c.state.pairings[onC]!!.caps = LinkCaps.bitmap(LinkCaps.SUPPORTED - RequestType.PAIR_STEP)
        assertTrue(c.n().setWalk(onC, PairWalk.COMPARE, PairWalk.MATCH).get(10, TimeUnit.SECONDS))
        c.n().settle().get(10, TimeUnit.SECONDS)
        assertTrue(c.state.outbox.values.none { it.type == RequestType.PAIR_STEP.code })
        assertEquals(PairingState.ACTIVE, c.n().pairings().get(10, TimeUnit.SECONDS)[onC])
        assertEquals(PairWalk.COMPARE, c.n().walks().get(10, TimeUnit.SECONDS)[onC]!!.step)
    }
}
