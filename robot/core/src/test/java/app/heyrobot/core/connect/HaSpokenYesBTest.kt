// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.connect

import app.heyrobot.core.AskWhy
import app.heyrobot.core.backup.RestoreSafety
import app.heyrobot.core.connect.StepByVoice.OnYes
import app.heyrobot.core.connect.StepByVoice.ScreenOnly
import app.heyrobot.core.ConnStepAction
import app.heyrobot.core.ConnStepCall
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.SkillStrings
import app.heyrobot.core.Prepared
import app.heyrobot.core.skills.HaCall
import app.heyrobot.core.skills.ParamType
import app.heyrobot.core.skills.Skill
import app.heyrobot.core.skills.SkillCheck
import app.heyrobot.core.skills.SkillEffect
import app.heyrobot.core.skills.SkillEffects
import app.heyrobot.core.skills.SkillRisk
import app.heyrobot.core.skills.StepKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test

/** fix-ha-spoken-yes-b: review-ha-spoken-yes's Medium and Lows. */
class HaSpokenYesBTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun op(id: String, domain: String, service: String, vararg entities: String) =
        ConnOp(id, id, OpSpec.HaCall(domain, service), mapOf(ConnOp.ENTITY to OpParam(ParamType.CHOICE, entities.toList(), default = entities.singleOrNull())))
    private val lamp = op("lamp_on", "switch", "turn_on", "switch.lamp")
    private val relock = op("relock", "number", "set_value", "number.front_door_autolock")
    private val ha = ConnFixtures.homeAssistant("c-ha0001", lamp, relock, ConnFixtures.lightOff)
    private fun forced(c: Connection, opId: String) = c.copy(ops = c.ops.map { if (it.id == opId) it.copy(spokenYes = true) else it })
    private fun allowed(c: Connection) = c.copy(spokenYes = true, answers = mapOf(ConnConsent.origin(c)!! to ConsentAnswer.ALLOW))
    private val home: Skill = SkillEditor.newSkill("s-abc123", "Heading home", SkillEditor.step(StepOffer.Say, "On my way."), 1000L, Lang.EN)

    @Test fun onlyAPlugKindShowsOrHonoursTheSwitch() {
        for ((d, s) in listOf("switch" to "turn_on", "switch" to "turn_off", "switch" to "toggle", "input_boolean" to "turn_on",
            "input_boolean" to "toggle", "button" to "press", "input_button" to "press")) assertTrue("$d.$s", SkillEffects.haVoiceable(HaCall(d, s)))
        for ((d, s) in listOf("number" to "set_value", "update" to "install", "select" to "select_option", "text" to "set_value",
            "input_text" to "set_value", "tts" to "speak", "assist_satellite" to "announce", "input_number" to "set_value",
            "switch" to "press", "button" to "turn_on", "remote" to "send_command", "siren" to "turn_on")) assertFalse("$d.$s", SkillEffects.haVoiceable(HaCall(d, s)))
        // The review's failing case: number.set_value on a lock's relock delay never shows it, and a saved one is ignored.
        assertFalse(HaPick.voiceable(relock))
        assertFalse(HaPick.voiced(relock, true).spokenYes)
        val saved = forced(ha, relock.id)
        assertFalse((ConnectionCodec.decode(ConnectionCodec.encode(listOf(saved))) as ConnFile.Ok).connections.single().op(relock.id)!!.spokenYes)
        assertTrue(SkillEffect.RUNS_CODE in HaPick.effects(saved, saved.op(relock.id)!!))
        assertTrue(SkillEffect.RUNS_CODE in SkillEffects.homeAssistant(HaCall("number", "set_value"), listOf("number.front_door_autolock"), spokenYes = true))
    }

    @Test fun aSwitchSentToAnotherDomainStaysCode() {
        val call = HaCall("switch", "turn_on")
        assertTrue(SkillEffect.RUNS_CODE in SkillEffects.homeAssistant(call, listOf("switch.a", "input_boolean.b"), spokenYes = true))
        assertEquals(setOf(SkillEffect.CHANGES_HOME), SkillEffects.homeAssistant(call, listOf("switch.a"), spokenYes = true))
    }

    @Test fun someoneElsesConnectionComesWithEverySwitchOff() {
        val on = HaPick.withSpokenYes(ha, lamp.id, true)!!
        assertTrue(on.op(lamp.id)!!.spokenYes)
        assertTrue(ConnConsent.fromSomeoneElse(on).ops.none { it.spokenYes })
    }

    @Test fun aSkillStepWithTheSwitchOnTakesASpokenYes() {
        val off = allowed(ha)
        val on = HaPick.withSpokenYes(off, lamp.id, true)!!
        fun step(c: Connection) = SkillEditor.step(StepOffer.Operation(c, c.op(lamp.id)!!))
        assertEquals(StepByVoice.ScreenOnly.CODE, StepByVoice.screenOnly(home, step(off), listOf(off)))
        assertNull(StepByVoice.screenOnly(home, step(on), listOf(on)))
        val skillOn = home.copy(steps = listOf(step(on)))
        val e = SkillEffects.of(skillOn, ConnLinks(listOf(on)))
        assertTrue(SkillEffect.CHANGES_HOME in e)
        assertFalse(SkillEffect.RUNS_CODE in e)
        assertTrue(SkillRisk.points(skillOn, setOf("filled"), ConnLinks(listOf(on))) < SkillRisk.points(skillOn, setOf("filled"), ConnLinks(listOf(off))))
        // A switch forced on where it isn't shown changes nothing on the skill path either.
        val relocked = forced(off, relock.id)
        assertEquals(StepByVoice.ScreenOnly.CODE, StepByVoice.screenOnly(home, SkillEditor.step(StepOffer.Operation(relocked, relocked.op(relock.id)!!)), listOf(relocked)))
    }

    @Test fun theSwitchesLiveOutsideConnectionsJsonSoAnOlderRobotKeepsTheConnection() {
        val dir = tmp.newFolder()
        val store = ConnStore(dir)
        fun read() = (store.file() as ConnFile.Ok).connections.single()
        val on = HaPick.withSpokenYes(ha, lamp.id, true)!!
        assertTrue(store.save(on))
        val raw = File(dir, ConnStore.FILE).readText()
        // The connection's own "spoken_yes" only, as with every switch off.
        assertEquals(Regex("\"spoken_yes\"").findAll(ConnectionCodec.encode(listOf(ha))).count(), Regex("\"spoken_yes\"").findAll(raw).count())
        assertEquals(ConnFile.Ok(listOf(ha)), OldConnectionCodec.decode(raw))
        assertEquals(on, read())
        // An older Robot's edit leaves the switches' file: the switch holds while its operation is the same...
        File(dir, ConnStore.FILE).writeText(OldConnectionCodec.encode(listOf(ha.copy(name = "Home"))))
        assertTrue(read().op(lamp.id)!!.spokenYes)
        // ...and is off once that operation drives another plug.
        File(dir, ConnStore.FILE).writeText(OldConnectionCodec.encode(listOf(ha.copy(ops = ha.ops.map { if (it.id == lamp.id) op(lamp.id, "switch", "turn_on", "switch.heater") else it }))))
        assertFalse(read().op(lamp.id)!!.spokenYes)
        // Turned off, the file goes; a damaged one is every switch off.
        assertTrue(store.save(on))
        assertTrue(File(dir, SpokenYesFile.FILE).exists())
        assertTrue(store.save(ha))
        assertFalse(File(dir, SpokenYesFile.FILE).exists())
        assertTrue(store.save(on))
        File(dir, SpokenYesFile.FILE).writeText("{")
        assertFalse(read().op(lamp.id)!!.spokenYes)
    }
}
