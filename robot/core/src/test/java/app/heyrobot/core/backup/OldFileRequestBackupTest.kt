// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.backup

import app.heyrobot.core.link.LinkBackupCodec
import app.heyrobot.core.link.LinkBackupRead
import app.heyrobot.core.link.LinkBytes
import app.heyrobot.core.link.LinkCapability
import app.heyrobot.core.link.LinkLevel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * review-f: a links backup made by 1.3.2 or 1.4.0 with file requests at "Answer on its own" (offered then, not now)
 * restores, read as "Ask me first", and is written back that way. Any other level a capability may not have still makes
 * the file Damaged, as before.
 */
class OldFileRequestBackupTest {
    /** 1.3.2's levels hex (LinkLevels.encode then: codes 1 to 12, a pair each, OFF 0, ASK 1, AUTO 2), written by hand. */
    private fun v132(levels: Map<Int, Int>): String =
        LinkBytes.hex(ByteArray(24).also { b -> for (code in 1..12) { b[2 * (code - 1)] = code.toByte(); b[2 * code - 1] = (levels[code] ?: 1).toByte() } })

    /** Free/busy (1) on its own, as the fixture has it; payments (4) off; file requests (6) on their own. */
    private val then = mapOf(1 to 2, 4 to 0, 6 to 2)

    /** The fixture's links.json (LinkBackup.kt is the same code as v1.3.2's) with 1.3.2's levels for Sam. */
    private fun backup(levels: Map<Int, Int>): String =
        JSONObject(LinkBackupCodec.encode(BackupFixtures.linksFile())).also { it.getJSONArray("pairings").getJSONObject(0).put("levels", v132(levels)) }.toString()

    @Test fun aOneThreeTwoBackupWithFileRequestsOnTheirOwnRestoresAsAskMeFirst() {
        val read = LinkBackupCodec.decode(backup(then))
        val p = (read as? LinkBackupRead.Ok ?: throw AssertionError("restore read: $read")).file.pairings.single()
        assertEquals(LinkLevel.ASK, p.levels[LinkCapability.FILE_REQUESTS])
        assertEquals(LinkLevel.AUTO, p.levels[LinkCapability.FREE_BUSY])
        assertEquals(LinkLevel.OFF, p.levels[LinkCapability.PAYMENTS])
        assertEquals(LinkCapability.entries.filter { it != LinkCapability.FREE_BUSY && it != LinkCapability.PAYMENTS && it != LinkCapability.FILE_REQUESTS }.toSet(),
            p.levels.filterValues { it == LinkLevel.ASK }.keys - LinkCapability.FILE_REQUESTS)
        // Written back as Ask me first.
        val again = JSONObject(LinkBackupCodec.encode((read as LinkBackupRead.Ok).file)).getJSONArray("pairings").getJSONObject(0).getString("levels")
        assertEquals(v132(then + (6 to 1)), again)
    }

    @Test fun everyOtherBadLevelStillMakesTheFileDamaged() {
        for (bad in listOf(then + (8 to 2), then + (4 to 2), then + (2 to 3), then + (6 to 3)))
            assertEquals("$bad", LinkBackupRead.Damaged, LinkBackupCodec.decode(backup(bad)))
    }
}
