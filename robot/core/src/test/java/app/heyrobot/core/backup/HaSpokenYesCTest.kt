// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.backup

import app.heyrobot.core.connect.ConnConsent
import app.heyrobot.core.connect.ConnFixtures
import app.heyrobot.core.connect.ConnOp
import app.heyrobot.core.connect.Connection
import app.heyrobot.core.connect.ConnectionCodec
import app.heyrobot.core.connect.HaPick
import app.heyrobot.core.connect.OpParam
import app.heyrobot.core.connect.OpSpec
import app.heyrobot.core.connect.SpokenYesFile
import app.heyrobot.core.skills.ParamType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-ha-spoken-yes-c: review-ha-spoken-yes-b's three Lows (the backup path, another address, the file's cases). */
class HaSpokenYesCTest {
    private fun op(id: String, domain: String, service: String, vararg entities: String) =
        ConnOp(id, id, OpSpec.HaCall(domain, service), mapOf(ConnOp.ENTITY to OpParam(ParamType.CHOICE, entities.toList(), default = entities.singleOrNull())))
    private val ha = ConnFixtures.homeAssistant("c-ha0001", op("lamp_on", "switch", "turn_on", "switch.lamp"), ConnFixtures.lightOff)
    private val on = ha.copy(ops = ha.ops.map { if (it.id == "lamp_on") HaPick.voiced(it, true) else it })
    private fun lamp(c: Connection?) = c!!.ops.first { it.id == "lamp_on" }.spokenYes
    private fun voice(cs: List<Connection>) = SpokenYesFile.encode(cs)!!.toByteArray(Charsets.UTF_8)
    private fun backup(withSwitches: Boolean) = BackupKit.file {
        entry(BackupCategory.CONNECTIONS, BackupCategory.CONNECTIONS_FILE, ConnectionCodec.encode(SpokenYesFile.strip(listOf(on))).toByteArray(Charsets.UTF_8))
        if (withSwitches) entry(BackupCategory.CONN_VOICE, BackupCategory.CONN_VOICE_FILE, voice(listOf(on)))
    }

    @Test fun theSwitchesTravelApartFromConnectionsJson() {
        assertTrue(lamp(on))
        // What 1.4 reads: connections.json byte for byte as for the same connection with no switch ever on.
        assertEquals(ConnectionCodec.encode(listOf(ha)), ConnectionCodec.encode(SpokenYesFile.strip(listOf(on))))
        assertTrue(BackupCategory.CONN_VOICE.validName(SpokenYesFile.FILE))
        assertFalse(BackupCategory.CONNECTIONS.validName(SpokenYesFile.FILE))
        assertEquals(BackupCategory.CONNECTIONS, BackupCategory.coveredBy(BackupCategory.CONN_VOICE))
    }

    /** fix-ha-spoken-yes-d: with no switch on, a backup is what 1.4 writes: no spoken_yes.json, so no conn_spoken_yes category. */
    @Test fun noSwitchOnWritesNoFileAndNoCategory() {
        assertEquals(null, SpokenYesFile.encode(listOf(ha)))
        // Only the connection's own "spoken_yes", as 1.4 writes it: no operation carries one.
        assertEquals(1, Regex("\"spoken_yes\"").findAll(ConnectionCodec.encode(listOf(ha))).count())
        val v = BackupKit.verify(BackupKit.file {
            entry(BackupCategory.CONNECTIONS, BackupCategory.CONNECTIONS_FILE, ConnectionCodec.encode(SpokenYesFile.strip(listOf(ha))).toByteArray(Charsets.UTF_8))
        })
        assertEquals(setOf(BackupCategory.CONNECTIONS), v.found.keys)
        assertFalse(lamp(v.connections!!.single()))
    }

    @Test fun yourBackupBringsTheSwitchBackSomeoneElsesDoesnt() {
        val v = BackupKit.verify(backup(withSwitches = true))
        assertEquals(emptyList<CategorySkip>(), v.skipped)
        assertTrue(lamp(v.connections!!.single()))
        assertTrue(lamp(RestoreSafety.connection(null, v.connections!!.single(), mine = true).value))
        assertFalse(lamp(RestoreSafety.connection(null, v.connections!!.single(), mine = false).value))
    }

    @Test fun aBackupWithoutTheSwitchesBringsNone() {
        val v = BackupKit.verify(backup(withSwitches = false))
        assertEquals(emptyList<CategorySkip>(), v.skipped)
        assertFalse(lamp(v.connections!!.single()))
        assertFalse(lamp(RestoreSafety.connection(null, v.connections!!.single(), mine = true).value))
    }

    @Test fun aNewerFileIsEverySwitchOff() {
        val text = String(voice(listOf(on)))
        assertTrue(lamp(SpokenYesFile.apply(listOf(ha), text.toByteArray()).single()))
        val v2 = Regex("\"v\"\\s*:\\s*1").replaceFirst(text, "\"v\":2")
        assertTrue(v2 != text)
        assertFalse(lamp(SpokenYesFile.apply(listOf(ha), v2.toByteArray()).single()))
    }

    @Test fun aChangedServiceWithTheSameEntitiesIsOff() {
        val changed = ha.copy(ops = ha.ops.map { if (it.id == "lamp_on") it.copy(spec = OpSpec.HaCall("switch", "turn_off")) else it })
        assertFalse(lamp(SpokenYesFile.apply(listOf(changed), voice(listOf(on))).single()))
    }

    @Test fun anotherHomeAssistantTurnsTheSwitchesOff() {
        val elsewhere = ha.address!!.copy(host = "other-home.example")
        // Changed here: every switch off at once.
        assertFalse(lamp(ConnConsent.withAddress(on, elsewhere)))
        assertTrue(lamp(ConnConsent.withAddress(on, on.address)))
        // Changed by a Robot that doesn't know the switches: the file's entry names the old origin, so it doesn't match.
        assertFalse(lamp(SpokenYesFile.apply(listOf(ha.copy(address = elsewhere)), voice(listOf(on))).single()))
    }
}
