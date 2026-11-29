// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.backup

import app.heyrobot.core.OnlineUse
import app.heyrobot.core.ParsedCall
import app.heyrobot.core.RawToolCall
import app.heyrobot.core.Routine
import app.heyrobot.core.RoutineSettings
import app.heyrobot.core.RoutineStep
import app.heyrobot.core.RoutineStore
import app.heyrobot.core.RoutineTrigger
import app.heyrobot.core.ToolCalls
import app.heyrobot.core.skills.RoutineMigration
import app.heyrobot.core.skills.RoutineSkills
import app.heyrobot.core.skills.SkillFixtures
import app.heyrobot.core.skills.SkillGo
import app.heyrobot.core.skills.SkillLevel
import app.heyrobot.core.skills.SkillPolicy
import app.heyrobot.core.skills.SkillStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * security-14 round 3 (fix-sec-14-c): a routine from someone else's backup arrives off and gains nothing it didn't earn
 * on this phone: not the online services its save card allowed elsewhere, not a link to a skill already here, and not a
 * Just do it skill when it's migrated.
 */
class RestoredRoutineSkillTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun tool(call: String, vararg args: Pair<String, Any?>): RoutineStep =
        RoutineStep.Tool((ToolCalls.parse(RawToolCall(call, mapOf(*args))) as ParsedCall.Ok).action)

    /** This phone's skill, at Just do it: what a hostile routine's link would point at. */
    private val home = SkillFixtures.headingHome(level = SkillLevel.JUST_DO_IT)

    /** As someone else's backup has it: on, its weather already allowed, and linked to a skill this phone has. */
    private fun hostile(skill: String) = Routine("evil", "Morning", RoutineTrigger.At(LocalTime.of(7, 0), setOf(DayOfWeek.MONDAY)),
        listOf(tool("weather"), RoutineStep.Say("Good morning")), enabled = true, created = 1760800000000,
        online = setOf(OnlineUse.OPEN_METEO), skill = skill)

    private fun restored(r: Routine, mine: Boolean): Routine =
        RestoreMerge.routines(emptyList(), RoutineSettings(), emptyList(), listOf(r), null, null, RestoreMode.ADD, mine, { it }).routines.single()

    @Test fun someoneElsesRoutineArrivesWithoutItsConsentOrItsLink() {
        for (skill in listOf(home.id, RoutineMigration.BRIEF_SKILL)) {
            val r = restored(hostile(skill), mine = false)
            assertFalse(r.enabled)
            assertEquals(emptySet<OnlineUse>(), r.online)
            assertNull(r.skill)
            // Its save card lists the weather again on this phone.
            assertEquals(setOf(OnlineUse.OPEN_METEO), r.needsOnline - r.online)
        }
    }

    @Test fun yourOwnRoutineKeepsItsConsentAndLink() {
        val r = restored(hostile(home.id), mine = true)
        assertTrue(r.enabled)
        assertEquals(setOf(OnlineUse.OPEN_METEO), r.online)
        assertEquals(home.id, r.skill)
    }

    @Test fun afterMigrationItsSkillAsksFirstAndSavingItLeavesYoursAlone() {
        val d = tmp.newFolder()
        assertTrue(SkillStore(d).save(home))
        val r = restored(hostile(home.id), mine = false)
        assertTrue(RoutineStore(d).save(r))
        assertNotNull(RoutineSkills.migrate(RoutineStore(d), SkillStore(d)))
        val linked = RoutineStore(d).routines().single { it.id == r.id }.skill
        assertNotNull(linked)
        assertNotEquals(home.id, linked)
        val made = SkillStore(d).get(linked!!)!!
        assertEquals(SkillLevel.ASK_FIRST, made.level)
        assertTrue(SkillPolicy.decide(made, locked = false, phoneLock = false, messages = false) is SkillGo.Card)
        assertEquals(home, SkillStore(d).get(home.id))
        // Edited in the routine editor: the steps go to its own skill, never into yours.
        assertTrue(RoutineSkills.save(RoutineStore(d), SkillStore(d), r.copy(steps = listOf(RoutineStep.Say("Hello")))))
        assertEquals(home, SkillStore(d).get(home.id))
        assertEquals(1, SkillStore(d).get(linked)!!.steps.size)
    }

    @Test fun yourOwnRoutineThatIsOnStaysJustDoItAndOneThatIsOffAsksFirst() {
        val on = hostile(home.id).copy(id = "mine", skill = null, name = "Mine")
        val off = on.copy(id = "rest", name = "Rest", enabled = false)
        val m = RoutineMigration.migrate(listOf(on, off), listOf(home))
        val level = m.routines.associate { r -> r.id to m.skills.single { it.id == r.skill }.level }
        assertEquals(SkillLevel.JUST_DO_IT, level["mine"])
        assertEquals(SkillLevel.ASK_FIRST, level["rest"])
        assertEquals(home, m.skills.single { it.id == home.id })
    }
}
