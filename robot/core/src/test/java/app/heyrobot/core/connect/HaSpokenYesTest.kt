package app.heyrobot.core.connect

import app.heyrobot.core.AskWhy
import app.heyrobot.core.ConnStepAction
import app.heyrobot.core.ConnStepCall
import app.heyrobot.core.Prepared
import app.heyrobot.core.backup.RestoreSafety
import app.heyrobot.core.skills.HaCall
import app.heyrobot.core.skills.ParamType
import app.heyrobot.core.skills.SkillEffect
import app.heyrobot.core.skills.SkillEffects
import app.heyrobot.core.skills.StepKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ha-spoken-yes: an operation's switch "A spoken yes may approve this", for a lamp on a plug Robot can't tell from a door's relay. */
class HaSpokenYesTest {
    private val now = 1_761_100_000_000L
    private fun op(id: String, domain: String, service: String, entity: String) =
        ConnOp(id, id, OpSpec.HaCall(domain, service), mapOf(ConnOp.ENTITY to OpParam(ParamType.CHOICE, listOf(entity), default = entity)))
    private val lamp = op("lamp_on", "switch", "turn_on", "switch.lamp")
    private val unlock = op("front_unlock", "lock", "unlock", "lock.front")
    private val garage = op("garage", "cover", "open_cover", "cover.garage")
    private val ha = ConnFixtures.homeAssistant("c-ha0001", lamp, unlock, garage, ConnFixtures.lightOff)

    private fun action(c: Connection, opId: String): ConnStepAction {
        val p = ConnStep.prepare(ConnStepAction(ConnStepCall(StepKind.CONN, c.id, opId, emptyMap(), "Lamp", 1, null)),
            StepContext(c, true, null, true, mapOf(SecretPart.TOKEN to "…AB12"), LimitState(), now))
        return (p as? Prepared.Ready ?: throw AssertionError(p.toString())).action as ConnStepAction
    }
    private fun voiced(c: Connection, opId: String) = c.copy(ops = c.ops.map { if (it.id == opId) it.copy(spokenYes = true) else it })

    @Test fun offKeepsTheTap() {
        assertTrue(ha.spokenYes)
        assertFalse(ha.op(lamp.id)!!.spokenYes)
        val a = action(ha, lamp.id)
        assertFalse(a.prepared!!.spokenYes)
        assertEquals(AskWhy.CONNECTION_TAP, a.tapOnly)
        assertTrue(SkillEffect.RUNS_CODE in a.prepared!!.effects)
    }

    @Test fun onTakesASpokenYes() {
        assertTrue(HaPick.voiceable(lamp))
        val on = HaPick.withSpokenYes(ha, lamp.id, true)!!
        val a = action(on, lamp.id)
        assertTrue(a.prepared!!.spokenYes)
        assertNull(a.tapOnly)
        assertEquals(setOf(SkillEffect.CHANGES_HOME), a.prepared!!.effects)
        assertEquals(setOf(SkillEffect.CHANGES_HOME), HaPick.effects(on, on.op(lamp.id)!!))
        // As for a light: the connection's own switch off, every card takes a tap.
        assertFalse(action(on.copy(spokenYes = false), lamp.id).prepared!!.spokenYes)
        // Turned off again, a tap as before.
        assertEquals(AskWhy.CONNECTION_TAP, action(HaPick.withSpokenYes(on, lamp.id, false)!!, lamp.id).tapOnly)
        assertNull(HaPick.withSpokenYes(ha, "gone", true))
    }

    @Test fun aLockACoverOrAMarkedOperationNeverShowsOrHonoursIt() {
        for (o in listOf(unlock, garage)) {
            assertFalse(o.id, HaPick.voiceable(o))
            assertFalse(o.id, HaPick.withSpokenYes(ha, o.id, true)!!.op(o.id)!!.spokenYes)
            // Even set by hand (a file edited outside Robot), it isn't honoured.
            val a = action(voiced(ha, o.id), o.id)
            assertFalse(o.id, a.prepared!!.spokenYes)
            assertEquals(o.id, AskWhy.CONNECTION_TAP, a.tapOnly)
            assertTrue(o.id, SkillEffect.SECURITY in a.prepared!!.effects)
        }
        val marked = HaPick.withMarks(ha, lamp.id, setOf(SkillEffect.SECURITY))!!
        assertFalse(HaPick.voiceable(marked.op(lamp.id)!!))
        assertFalse(HaPick.withSpokenYes(marked, lamp.id, true)!!.op(lamp.id)!!.spokenYes)
        assertFalse(action(voiced(marked, lamp.id), lamp.id).prepared!!.spokenYes)
        // Marking an operation whose switch is on turns the switch off; unmarking doesn't bring it back.
        val on = HaPick.withSpokenYes(ha, lamp.id, true)!!
        val remarked = HaPick.withMarks(HaPick.withMarks(on, lamp.id, setOf(SkillEffect.DELETES))!!, lamp.id, emptySet())!!
        assertFalse(remarked.op(lamp.id)!!.spokenYes)
        // A switch's service sent to a lock, to every switch, a raw command or a delete: never plain.
        assertTrue(SkillEffect.SECURITY in SkillEffects.homeAssistant(HaCall("switch", "turn_on", ConnOp.ENTITY), listOf("lock.front"), true))
        assertTrue(SkillEffect.RUNS_CODE in SkillEffects.homeAssistant(HaCall("switch", "turn_on", ConnOp.ENTITY), listOf("all"), true))
        for (h in listOf(HaCall("remote", "send_command", ConnOp.ENTITY), HaCall("todo", "remove_item", ConnOp.ENTITY), HaCall("script", "turn_on", ConnOp.ENTITY),
            HaCall("scene", "turn_on", ConnOp.ENTITY), HaCall("alarm_control_panel", "alarm_disarm", ConnOp.ENTITY), HaCall("notify", "send", ConnOp.ENTITY))) {
            assertFalse(h.domain, SkillEffects.haVoiceable(h))
        }
    }

    @Test fun itSurvivesABackupRoundTrip() {
        val on = HaPick.withSpokenYes(ha, lamp.id, true)!!
        val text = ConnectionCodec.encode(listOf(on))
        val read = (ConnectionCodec.decode(text) as ConnFile.Ok).connections.single()
        assertEquals(on, read)
        assertEquals(on, RestoreSafety.connection(null, read, mine = true).value)
        assertEquals(on, RestoreSafety.connection(ha, read, mine = true).value)
        // Someone else's backup never turns it on: a new connection comes with it off, one here keeps its own.
        assertFalse(RestoreSafety.connection(null, read, mine = false).value.op(lamp.id)!!.spokenYes)
        assertFalse(RestoreSafety.connection(ha, read, mine = false).value.op(lamp.id)!!.spokenYes)
        // Written only when on, so a file with every switch off is the same as before.
        assertEquals(Regex("\"spoken_yes\"").findAll(ConnectionCodec.encode(listOf(ha))).count() + 1, Regex("\"spoken_yes\"").findAll(text).count())
        // A hand-edited file can't turn it on where it isn't shown.
        val forced = ConnectionCodec.encode(listOf(voiced(ha, unlock.id)))
        assertFalse((ConnectionCodec.decode(forced) as ConnFile.Ok).connections.single().op(unlock.id)!!.spokenYes)
    }

    @Test fun anOlderBackupWithoutItRestoresAsOff() {
        val read = (ConnectionCodec.decode(OldConnectionCodec.encode(listOf(ha))) as ConnFile.Ok).connections.single()
        assertEquals(ha, read)
        val restored = RestoreSafety.connection(null, read, mine = true).value
        assertTrue(restored.ops.none { it.spokenYes })
        assertEquals(AskWhy.CONNECTION_TAP, action(restored, lamp.id).tapOnly)
    }
}
