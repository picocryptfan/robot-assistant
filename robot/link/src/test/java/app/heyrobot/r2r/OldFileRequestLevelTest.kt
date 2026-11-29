// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.r2r

import app.heyrobot.core.link.LinkCapability
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevel
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.LinkPurpose
import app.heyrobot.core.link.LinkRecords
import app.heyrobot.core.link.LinkStateException
import app.heyrobot.core.link.LinkStateProblem
import app.heyrobot.core.link.RecordKey
import app.heyrobot.core.link.Verified
import app.heyrobot.core.link.requests.LinkCaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

/**
 * review-f: 1.3.2 and 1.4.0 offered "Answer on its own" for file requests; 2636953d5 stopped offering it. A pairing saved
 * at that level still loads after the update, read as "Ask me first", and the next save writes that. Nothing else loosens:
 * any other level a capability may not have, or a level code that isn't one, still refuses the store (DAMAGED).
 */
class OldFileRequestLevelTest {
    @get:Rule val tmp = TemporaryFolder(File("build/tmp").apply { mkdirs() })

    /**
     * The levels blob as 1.3.2's LinkLevels.encode wrote it: one (capability code, level code) pair per capability, codes
     * 1 to 12 in order, OFF 0, ASK 1, AUTO 2. Written by hand so today's writer can't decide what an old phone holds.
     */
    private fun v132(levels: Map<Int, Int>): ByteArray = ByteArray(24).also { b -> for (code in 1..12) { b[2 * (code - 1)] = code.toByte(); b[2 * code - 1] = (levels[code] ?: 1).toByte() } }

    /** Family or friend with events on their own (allowed then and now), file requests at [fileRequests] (code 6). */
    private val then = mapOf(1 to 1, 2 to 2, 4 to 0, 6 to 2)

    /**
     * A pairing record as 1.3.2 wrote it. PairingRecord.encode is the same code as v1.3.2's (git diff v1.3.2 is empty for
     * LinkStateStore.kt and LinkPairing.kt), so its bytes are 1.3.2's once the levels blob is 1.3.2's hand-written one.
     */
    private fun saved(id: String, levels: ByteArray): ByteArray {
        val p = PairingRecord(id, PairingState.ACTIVE, LinkMode.PRIVATE, 1_790_000_000L, "Sam", ByteArray(LinkCaps.BITMAP) { 3 }).apply {
            verified = Verified.COMPARED; verifiedAt = 1_790_000_100L
            person = UUID.randomUUID().toString(); preset = LinkPreset.FAMILY_OR_FRIEND
            this.levels = LinkLevels.decode(v132(then + (6 to 1)))!!
        }
        val b = PairingRecord.encode(p)
        val asked = v132(then + (6 to 1))
        val at = (0..b.size - asked.size).single { i -> asked.indices.all { b[i + it] == asked[it] } }
        return b.copyOf().also { levels.copyInto(it, at) }
    }

    private fun store(id: String, bytes: ByteArray): LinkRecords =
        LinkRecords(tmp.newFolder(), SoftLinkKey()).also { it.write(RecordKey(LinkPurpose.PAIRING, id), bytes) }

    @Test fun aStateSavedByOneThreeTwoWithFileRequestsOnTheirOwnLoadsAsAskMeFirst() {
        val id = LinkIds.newId()
        val records = store(id, saved(id, v132(then)))
        val st = LinkStateStore(records).also { it.load() }
        val p = st.pairings.getValue(id)
        assertEquals(LinkLevel.ASK, p.levels[LinkCapability.FILE_REQUESTS])
        // No other level changes: events stay on their own, the rest as saved.
        assertEquals(LinkLevel.AUTO, p.levels[LinkCapability.EVENTS])
        assertEquals(LinkLevel.OFF, p.levels[LinkCapability.PAYMENTS])
        assertEquals(LinkLevels.decode(v132(then + (6 to 1))), p.levels)
        // The next save writes Ask me first, and that reads back.
        st.put(p)
        val again = LinkStateStore(records).also { it.load() }.pairings.getValue(id)
        assertEquals(LinkLevel.ASK, again.levels[LinkCapability.FILE_REQUESTS])
        val written = records.readAll().getValue(RecordKey(LinkPurpose.PAIRING, id))
        val asked = v132(then + (6 to 1))
        assertTrue((0..written.size - asked.size).any { i -> asked.indices.all { written[i + it] == asked[it] } })
    }

    @Test fun everyOtherBadLevelStillRefusesTheStore() {
        // Contact cards (8) and payments (4) were never on their own; 3 is no level; file requests at 3 isn't the old AUTO.
        for (bad in listOf(then + (8 to 2), then + (4 to 2), then + (2 to 3), then + (6 to 3))) {
            val id = LinkIds.newId()
            try {
                LinkStateStore(store(id, saved(id, v132(bad)))).load()
                fail("loaded $bad")
            } catch (e: LinkStateException) {
                assertEquals("$bad", LinkStateProblem.DAMAGED, e.problem)
            }
        }
    }
}
