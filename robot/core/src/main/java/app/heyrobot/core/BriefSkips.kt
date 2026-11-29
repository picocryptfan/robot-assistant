// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.json.JSONArray
import org.json.JSONObject

// Pure (org.json). Idea 33, the brief drops what you skip: when you skip the same part of a brief ("next" or "skip", in
// English or French, or the earbuds' double tap) in 4 of the last 5 briefs, the home page shows one card: "Leave it out
// of the brief?" Yes leaves it out until Settings › Routines puts it back; no keeps it, and that part isn't offered again
// for [QUIET_DAYS]. Either answer starts its count again. Nothing changes by itself. Kept in brief_skips.json next to
// routine_settings.json (RoutineStore), its own file; parts by id only, never words. The parts you left out are
// RoutineSettings.briefLeftOut, in routine_settings.json, so a backup keeps them (review L5).

/** One brief as heard: the parts it held ([items]) and the ones you skipped ([skipped]). */
data class BriefHeard(val items: Set<BriefItem>, val skipped: Set<BriefItem>)

/** The card's question: [item], skipped in [skips] of the last [of] briefs (review L4: the real count). */
data class BriefOffer(val item: BriefItem, val skips: Int, val of: Int)

data class BriefSkips(
    /** The last [KEEP] briefs, oldest first. */
    val briefs: List<BriefHeard> = emptyList(),
    /** The card's no: when, by part (epoch ms); no card for that part for [QUIET_DAYS]. */
    val kept: Map<BriefItem, Long> = emptyMap(),
) {
    /**
     * A run's speech ended: [items] were in it, [skipped] were skipped. A run with no brief parts changes nothing, unless it
     * is the brief itself ([brief]: a locked brief may say nothing before the unlock). [resumed]: the parts said after the
     * unlock belong to the same brief, so they join the last entry (review M1: one brief, one entry).
     */
    fun heard(items: Set<BriefItem>, skipped: Set<BriefItem>, resumed: Boolean = false, brief: Boolean = false): BriefSkips {
        val last = briefs.lastOrNull()
        return when {
            resumed && last != null -> if (items.isEmpty()) this
                else copy(briefs = briefs.dropLast(1) + BriefHeard(last.items + items, last.skipped + (skipped intersect items)))
            items.isEmpty() && !brief -> this
            else -> copy(briefs = (briefs.filter { it.items.isNotEmpty() } + BriefHeard(items, skipped intersect items)).takeLast(KEEP))
        }
    }

    /** How many of the last [KEEP] briefs skipped [i]. */
    fun skips(i: BriefItem): Int = briefs.count { i in it.skipped }

    /** The one part the card asks about now, or null: skipped in [NEEDED] of the last [KEEP], not left out, not kept lately. */
    fun offer(nowMs: Long, leftOut: Set<BriefItem> = emptySet()): BriefItem? = BriefItem.entries.firstOrNull { i ->
        // Review M2: only a part the latest brief held, so one turned off since isn't asked about.
        i !in NEVER_LEFT_OUT && i in briefs.lastOrNull()?.items.orEmpty() && i !in leftOut && skips(i) >= NEEDED && kept[i]?.let { nowMs - it < QUIET_DAYS * DAY_MS && nowMs >= it } != true
    }

    /** [offer] with its count. */
    fun offered(nowMs: Long, leftOut: Set<BriefItem> = emptySet()): BriefOffer? = offer(nowMs, leftOut)?.let { BriefOffer(it, skips(it), briefs.size) }

    /** The card's answer for [i]: yes leaves it out, no keeps it quiet for a while; its count starts again either way. */
    fun answer(i: BriefItem, leaveOut: Boolean, nowMs: Long): BriefSkips {
        val reset = reset(i)
        return if (leaveOut) reset.copy(kept = kept - i) else reset.copy(kept = kept + (i to nowMs))
    }

    /** Settings › Routines' "Put back": [i] is in the brief again, its count from nothing. */
    fun putBack(i: BriefItem): BriefSkips = reset(i)

    private fun reset(i: BriefItem) = copy(briefs = briefs.map { it.copy(skipped = it.skipped - i) })

    companion object {
        const val KEEP = 5
        const val NEEDED = 4
        const val QUIET_DAYS = 60L
        private const val DAY_MS = 86_400_000L
        const val VERSION = 1

        /** Code review 14 d01-1: parts never offered or left out; a reminder Robot promised for the brief is always said. */
        val NEVER_LEFT_OUT: Set<BriefItem> = setOf(BriefItem.REMINDERS)

        /** "next" and "skip" ("suivant", "passe") skip a part; "repeat" and "stop" don't. */
        fun isSkip(c: BriefControl): Boolean = c == BriefControl.NEXT || c == BriefControl.SKIP

        fun encode(s: BriefSkips): String = JSONObject().apply {
            put("v", VERSION)
            put("briefs", JSONArray().apply {
                for (b in s.briefs) put(JSONObject().put("items", ids(b.items)).put("skipped", ids(b.skipped)))
            })
            put("kept", JSONObject().apply { for ((i, at) in s.kept) put(i.id, at) })
        }.toString()

        /** A missing or unreadable file is nothing counted; a part an older Robot doesn't know is dropped. */
        fun decode(json: String?): BriefSkips {
            val o = try { JSONObject(json ?: return BriefSkips()) } catch (_: Exception) { return BriefSkips() }
            val briefs = o.optJSONArray("briefs")?.let { a ->
                (0 until a.length()).mapNotNull { n ->
                    val b = a.optJSONObject(n) ?: return@mapNotNull null
                    val items = items(b.optJSONArray("items"))
                    BriefHeard(items, items(b.optJSONArray("skipped")) intersect items).takeIf { items.isNotEmpty() || b.optJSONArray("items")?.length() == 0 }
                }
            }.orEmpty().takeLast(KEEP)
            val kept = o.optJSONObject("kept")?.let { k ->
                k.keys().asSequence().mapNotNull { id -> BriefItem.of(id)?.let { i -> (k.opt(id) as? Number)?.toLong()?.let { i to it } } }.toMap()
            }.orEmpty()
            return BriefSkips(briefs, kept)
        }

        private fun ids(items: Set<BriefItem>) = JSONArray().apply { for (i in BriefItem.entries) if (i in items) put(i.id) }

        private fun items(a: JSONArray?): Set<BriefItem> =
            if (a == null) emptySet() else (0 until a.length()).mapNotNull { BriefItem.of(a.opt(it) as? String) }.toSet()
    }
}
