package app.heyrobot.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalTime

/**
 * fix-routine-opens (simplify-14 m17-5): a routine opened in Settings and saved keeps the apps it opens. The editor
 * (RoutinesSettings' RoutineEditScreen) keeps its draft as RoutineDraftCodec JSON and saves what it decodes.
 */
class RoutineEditOpensTest {
    private val dir: File = Files.createTempDirectory("routine-opens").toFile()
    private val store = RoutineStore(dir)

    @After fun clean() { dir.deleteRecursively() }

    private val maps = RoutineStep.Tool(Action.OpenApp("Organic Maps"))
    private val stored = Routine("r-maps", "Drive", RoutineTrigger.AlarmDismissed(), listOf(maps), created = 5, edited = 5,
        opens = setOf("app.organicmaps"), skill = "s-abc123")

    private fun seed() {
        assertEquals(emptyList<String>(), RoutineCheck.problems(stored))
        assertEquals(true, store.save(stored))
        assertEquals(stored, store.get(stored.id))
    }

    /** The editor's steps: its draft starts from the stored routine, takes one edit, and saves what it shows. */
    private fun editAndSave(change: (Routine) -> Routine): Routine? {
        val initial = store.get(stored.id)!!
        var json = RoutineDraftCodec.encode(initial)
        var r = RoutineDraftCodec.decode(json) ?: initial
        json = RoutineDraftCodec.encode(change(r))
        r = RoutineDraftCodec.decode(json) ?: initial
        val toSave = r.copy(online = r.needsOnline, created = if (r.created == 0L) 9 else r.created, edited = 9)
        assertEquals(true, store.save(toSave))
        return store.get(stored.id)
    }

    @Test fun aRoutineRenamedInSettingsStillOpensItsApp() {
        seed()
        val saved = editAndSave { it.copy(name = "Morning drive") }!!
        assertEquals("Morning drive", saved.name)
        assertEquals(setOf("app.organicmaps"), saved.opens)
        assertEquals("s-abc123", saved.skill)
    }

    @Test fun aRoutineGivenANewTimeInSettingsStillOpensItsApp() {
        seed()
        val saved = editAndSave { it.copy(conditions = RoutineConditions(TimeWindow(LocalTime.of(6, 0), LocalTime.of(9, 0)))) }!!
        assertEquals(TimeWindow(LocalTime.of(6, 0), LocalTime.of(9, 0)), saved.conditions.between)
        assertEquals(setOf("app.organicmaps"), saved.opens)
    }

    @Test fun anAppUntickedInSettingsNoLongerOpens() {
        seed()
        val saved = editAndSave { it.copy(opens = it.opens - "app.organicmaps") }!!
        assertEquals(emptySet<String>(), saved.opens)
    }

    /** The draft keeps what it can: a bad skill link or package drops only itself, the routine stays in the editor. */
    @Test fun aDraftDropsABadSkillLinkInsteadOfTheRoutine() {
        val json = org.json.JSONObject(RoutineDraftCodec.encode(stored.copy(name = "")))
            .put("skill", "not a skill").put("opens", org.json.JSONArray(listOf("app.organicmaps", "bad package!")))
        val draft = RoutineDraftCodec.decode(json.toString())!!
        assertEquals(null, draft.skill)
        assertEquals(setOf("app.organicmaps"), draft.opens)
        assertEquals(null, RoutineCodec.fromJson(json.put("name", "Drive")))
    }
}
