// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** r2r-pair-walkthrough F1: a synchronous call waits for :link's answer to a oneway ping; a frozen :link never answers. */
class ThawGateTest {
    private var now = 1_000L
    private val gate = ThawGate({ now }, waitMs = 50, freshMs = 1_000)
    private val sent = ArrayList<String>()

    @Test fun aLinkThatAnswersOpensTheGate() {
        assertTrue(gate.open { answered -> sent += "ping"; answered(); true })
        assertEquals(listOf("ping"), sent)
    }

    @Test fun aFrozenLinkThatNeverAnswersKeepsItShut() {
        assertFalse(gate.open { _ -> sent += "ping"; true })
        assertFalse(gate.open { _ -> sent += "ping"; true })
        assertEquals(2, sent.size)
    }

    @Test fun aPingThatCantBeSentKeepsItShut() = assertFalse(gate.open { answered -> answered(); false })

    @Test fun anAnswerIsGoodForASecondThenPingsAgain() {
        gate.open { answered -> sent += "ping"; answered(); true }
        now += 999
        assertTrue(gate.open { _ -> sent += "ping"; true })
        assertEquals(1, sent.size)
        now += 1
        assertFalse(gate.open { _ -> sent += "ping"; true })
        assertEquals(2, sent.size)
    }

    @Test fun aCallThatFailedAsDeadPingsAgainAtOnce() {
        gate.open { answered -> answered(); true }
        gate.reset()
        assertFalse(gate.open { _ -> sent += "ping"; true })
        assertEquals(listOf("ping"), sent)
    }

    @Test fun anAnswerFromAnotherThreadCounts() {
        assertTrue(gate.open { answered -> Thread { answered() }.start(); true })
    }
}
