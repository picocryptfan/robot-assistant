// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.skills

import app.heyrobot.core.connect.ConnLimits
import app.heyrobot.core.connect.LimitState
import app.heyrobot.core.readTextForUpdate
import app.heyrobot.core.writeAtomic
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Pure (java.io, org.json). Where skills live (plan §3): files/robot/, beside routines.json, written whole and atomically
// under skills.lock, which both app processes take, because two write them: the main app's Settings › Skills and the
// :voice process (a skill taught, saved or deleted by voice). RoutineStore's pattern.
//
//   skills.json        the skills (SkillCodec, v1)
//   skill_settings.json  phase B's setting (SkillSettings): main writes it
//   skills_state.json  :voice's own: each skill's last run, and phase B's fill samples (SkillStats) (counts and times
//                      only; never backed up, logged or sent), and each home-screen shortcut's secret (SkillShortcut)
//
// A skills file that can't be read is never written over: changes are refused and nothing runs until Settings › Skills'
// "Start over" keeps it aside as skills.json.bad. One from a newer Robot is left as it is. A write after a read that
// dropped skills first keeps the file as skills.json.bad.

class SkillStore(private val dir: File) {
    private val skillsFile get() = File(dir, SKILLS)
    private val stateFile get() = File(dir, STATE)
    private val settingsFile get() = File(dir, SETTINGS)

    /** What skills.json holds now: no file is no skills. */
    fun file(): SkillFile {
        val f = skillsFile
        if (!f.exists()) return SkillFile.Ok(emptyList())
        val text = try { f.readText(Charsets.UTF_8) } catch (_: Exception) { return SkillFile.Damaged }
        return SkillCodec.decode(text)
    }

    /** Your skills (none while the file can't be read or is from a newer Robot: nothing runs then). */
    fun skills(): List<Skill> = (file() as? SkillFile.Ok)?.skills.orEmpty()

    fun get(id: String): Skill? = skills().firstOrNull { it.id == id }

    /**
     * Reads, changes and writes skills.json under the lock. Null when it couldn't: the file is damaged or newer (never
     * written over), the result can't be written (a skill [SkillCheck] refuses, over 100 skills or 512 KiB), or the write
     * failed.
     */
    fun edit(change: (List<Skill>) -> List<Skill>): List<Skill>? = try {
        locked {
            when (val now = file()) {
                is SkillFile.Ok -> {
                    val next = change(now.skills)
                    if (next != now.skills) {
                        val text = SkillCodec.encode(next)
                        val back = SkillCodec.decode(text)
                        // Written only when every skill reads back as it is: nothing is saved that the next read would drop.
                        if (next.size > SkillCheck.MAX_SKILLS || back !is SkillFile.Ok || back.dropped > 0 || back.skills.size != next.size ||
                            SkillCodec.encode(back.skills) != text) return@locked null
                        if (now.dropped > 0) keepAside()
                        writeAtomic(skillsFile, text)
                        // L11: a skill this write drops (a restore's REPLACE among them) loses its shortcut's secret now.
                        keepSecrets(next.mapTo(HashSet()) { it.id })
                    }
                    next
                }
                else -> null
            }
        }
    } catch (_: Exception) {
        null
    }

    /** Adds [s], or replaces the skill with its id. False when it can't be saved or written. */
    fun save(s: Skill): Boolean {
        if (!SkillCheck.valid(s)) return false
        val saved = edit { list ->
            if (list.any { it.id == s.id }) list.map { if (it.id == s.id) s else it }
            else if (list.size >= SkillCheck.MAX_SKILLS) list
            else list + s
        } ?: return false
        return s in saved
    }

    /** Deletes the skill with [id], and its home-screen shortcut's secret, so a skill given the same id later gets a new one. */
    fun delete(id: String): Boolean {
        if (edit { list -> list.filter { it.id != id } } == null) return false
        editState { if (id in it.shortcuts) it.copy(shortcuts = it.shortcuts - id) else it }
        return true
    }

    /** Starts over after a damaged file: kept aside as skills.json.bad, and Robot has no skills, so no shortcut secrets (L11). */
    fun reset(): Boolean = try {
        locked {
            if (file() is SkillFile.Damaged) {
                val bad = File(dir, "$SKILLS.bad")
                bad.delete()
                skillsFile.renameTo(bad).also { if (it) keepSecrets(emptySet()) }
            } else true
        }
    } catch (_: Exception) {
        false
    }

    /** Drops the shortcut secret of every skill not in [ids], under the lock (reentrant), in skills_state.json. */
    private fun keepSecrets(ids: Set<String>) {
        editState { s -> if (s.shortcuts.keys.all { it in ids }) s else s.copy(shortcuts = s.shortcuts.filterKeys { it in ids }) }
    }

    private fun keepAside() {
        val bad = File(dir, "$SKILLS.bad")
        if (!bad.exists()) skillsFile.copyTo(bad)
    }

    // ------------------------------------------------------------------ skill_settings.json (phase B, main)

    fun settingsFile(): SkillSettingsFile = SkillSettingsCodec.decode(read(settingsFile))

    /** What applies now: the defaults while the file can't be read. */
    fun settings(): SkillSettings = settingsFile().settings

    /** Writes [s] under the lock; never over a file from a newer Robot. False when it couldn't. */
    fun saveSettings(s: SkillSettings): Boolean = try {
        locked {
            if (SkillSettingsCodec.decode(readTextForUpdate(settingsFile)) is SkillSettingsFile.TooNew) false
            else { writeAtomic(settingsFile, SkillSettingsCodec.encode(s)); true }
        }
    } catch (_: Exception) {
        false
    }

    // ------------------------------------------------------------------ the last runs (:voice)

    fun state(): SkillState = SkillStateFile.decode(read(stateFile))

    fun editState(change: (SkillState) -> SkillState): SkillState? = try {
        locked {
            val now = SkillStateFile.decode(readTextForUpdate(stateFile))
            val next = change(now)
            if (next != now) writeAtomic(stateFile, SkillStateFile.encode(next))
            next
        }
    } catch (_: Exception) {
        null
    }

    private fun read(f: File): String? = try { if (f.isFile) f.readText(Charsets.UTF_8) else null } catch (_: Exception) { null }

    // Shared with ConnStore (connections.json): one monitor and one file lock for both (SkillsLock).
    private fun <T> locked(block: () -> T): T = SkillsLock.locked(dir, block)

    /** [block] under skills.lock (RoutineSkills, inside routines.lock). */
    internal fun <T> underLock(block: () -> T): T = locked(block)

    /** skills.json's text now, or null when there is none (RoutineSkills puts it back when its routines can't be written). */
    internal fun text(): String? = read(skillsFile)

    /** skills.json back as [text] was ([text] null: no file), inside [underLock]. */
    internal fun restore(text: String?) { if (text == null) skillsFile.delete() else writeAtomic(skillsFile, text) }

    companion object {
        const val SKILLS = "skills.json"
        const val STATE = "skills_state.json"
        const val SETTINGS = "skill_settings.json"
        const val LOCK_FILE = SkillsLock.FILE
    }
}

/** A skill's last run: when ([at], wall clock ms), how many steps happened, out of how many. */
data class SkillRunRecord(val at: Long, val done: Int, val total: Int)

/**
 * skills_state.json: the last run of each skill, and its fill samples (phase B, SkillStats), by id; and the rate limits'
 * recent times (connections plan D16: [limits], ConnLimits). Counts and times only, and (Skills 1.2) each home-screen
 * shortcut's secret by skill id ([shortcuts], SkillShortcut), kept only here and in the shortcut.
 */
data class SkillState(val lastRun: Map<String, SkillRunRecord> = emptyMap(), val fills: Map<String, FillSamples> = emptyMap(),
    val limits: LimitState = LimitState(), val shortcuts: Map<String, String> = emptyMap())

/** skills_state.json, v1. Lenient: what can't be read is left out (it is only what Settings shows). */
object SkillStateFile {
    const val VERSION = 1

    fun encode(s: SkillState): String = JSONObject().put("v", VERSION).put("runs", JSONObject().apply {
        for ((id, r) in s.lastRun) put(id, JSONObject().put("at", r.at).put("done", r.done).put("total", r.total))
    }).apply {
        // Phase B: "1101…" per model, oldest first (1: right).
        if (s.fills.isNotEmpty()) put("fills", JSONObject().apply {
            for ((id, f) in s.fills) put(id, JSONObject().put("rev", f.rev).put("models", JSONObject().apply {
                for ((m, ring) in f.byModel) put(m.id, ring.joinToString("") { if (it) "1" else "0" })
            }))
        })
        // Connections plan D16: each connection's recent calls and each skill's recent runs (wall-clock ms).
        if (!s.limits.isEmpty) put("limits", JSONObject().put("calls", times(s.limits.calls)).put("runs", times(s.limits.runs)))
        // Skills 1.2: each home-screen shortcut's secret.
        if (s.shortcuts.isNotEmpty()) put("shortcuts", JSONObject().apply { for ((id, k) in s.shortcuts) put(id, k) })
    }.toString()

    fun decode(json: String?): SkillState {
        val o = try { JSONObject(json ?: return SkillState()) } catch (_: Exception) { return SkillState() }
        val l = o.optJSONObject("limits")
        val limits = LimitState(times(l?.optJSONObject("calls"), { SkillStep.validConnId(it) }, ConnLimits.PER_DAY),
            times(l?.optJSONObject("runs"), SkillCheck::validId, ConnLimits.MAX_PER_HOUR))
        return SkillState(runs(o.optJSONObject("runs")), fills(o.optJSONObject("fills")), limits, shortcuts(o.optJSONObject("shortcuts")))
    }

    private fun times(m: Map<String, List<Long>>): JSONObject = JSONObject().apply { for ((id, t) in m) put(id, JSONArray(t)) }

    /** Recent times by id: ids of [valid]'s shape, at most [ConnLimits.MAX_IDS] of them, at most [max] whole numbers each. */
    private fun times(o: JSONObject?, valid: (String) -> Boolean, max: Int): Map<String, List<Long>> {
        o ?: return emptyMap()
        val out = LinkedHashMap<String, List<Long>>()
        for (id in o.keys()) {
            if (!valid(id) || out.size >= ConnLimits.MAX_IDS) continue
            val a = o.optJSONArray(id) ?: continue
            if (a.length() > max) continue
            val t = (0 until a.length()).map { i -> (a.opt(i) as? Number)?.takeIf { it is Int || it is Long }?.toLong() ?: return@map null }
            if (t.any { it == null }) continue
            out[id] = t.filterNotNull()
        }
        return out
    }

    /** Shortcut secrets by skill id: valid ids and secrets only, at most [ConnLimits.MAX_IDS]. */
    private fun shortcuts(o: JSONObject?): Map<String, String> {
        o ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (id in o.keys()) {
            val k = o.opt(id) as? String
            if (SkillCheck.validId(id) && SkillShortcut.validSecret(k) && out.size < ConnLimits.MAX_IDS) out[id] = k!!
        }
        return out
    }

    private fun fills(o: JSONObject?): Map<String, FillSamples> {
        o ?: return emptyMap()
        val out = LinkedHashMap<String, FillSamples>()
        for (id in o.keys()) {
            if (!SkillCheck.validId(id)) continue
            val f = o.optJSONObject(id) ?: continue
            val rev = (f.opt("rev") as? Number)?.toInt()?.takeIf { it >= 1 } ?: continue
            val models = f.optJSONObject("models") ?: continue
            val by = LinkedHashMap<FillModel, List<Boolean>>()
            for (m in models.keys()) {
                val model = FillModel.of(m) ?: continue
                val ring = models.opt(m) as? String ?: continue
                if (ring.isEmpty() || ring.length > SkillStats.RING || ring.any { it != '0' && it != '1' }) continue
                by[model] = ring.map { it == '1' }
            }
            out[id] = FillSamples(rev, by)
        }
        return out
    }

    private fun runs(runs: JSONObject?): Map<String, SkillRunRecord> {
        runs ?: return emptyMap()
        val out = LinkedHashMap<String, SkillRunRecord>()
        for (id in runs.keys()) {
            if (!SkillCheck.validId(id)) continue
            val r = runs.optJSONObject(id) ?: continue
            val at = (r.opt("at") as? Number)?.toLong() ?: continue
            val done = (r.opt("done") as? Number)?.toInt() ?: continue
            val total = (r.opt("total") as? Number)?.toInt() ?: continue
            if (done in 0..total && total in 1..SkillCheck.MAX_STEPS) out[id] = SkillRunRecord(at, done, total)
        }
        return out
    }

    /** [s] with [id]'s run recorded, and only the runs of [keep] (a deleted skill's run goes). */
    fun record(s: SkillState, id: String, r: SkillRunRecord, keep: Set<String>): SkillState =
        s.copy(lastRun = (s.lastRun + (id to r)).filterKeys { it in keep || it == id }, fills = s.fills.filterKeys { it in keep || it == id },
            limits = s.limits.copy(runs = s.limits.runs.filterKeys { it in keep || it == id }), shortcuts = s.shortcuts.filterKeys { it in keep || it == id })
}
