// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.connect

import app.heyrobot.core.StrictJson

/**
 * ha-spoken-yes: your operations' switches "A spoken yes may approve this", in spoken_yes.json beside connections.json
 * (as caller name keeps caller_name.json), so connections.json stays as an older Robot reads it: one that found a switch
 * there would drop the whole connection, and its next edit would write the file without it (review-ha-spoken-yes, Low 3).
 * Each entry names its connection, operation, service and entities, so a switch whose operation changed since (an older
 * Robot's edit) is off, as is one whose address now has another origin (fix-ha-spoken-yes-c: another Home Assistant). A damaged or newer file is every switch off. [ConnStore] deletes it before it writes
 * connections.json and writes it after, so a write cut short leaves the switches off, never on.
 */
object SpokenYesFile {
    const val FILE = "spoken_yes.json" // l10n: not text (a file name)
    const val VERSION = 1
    const val MAX_BYTES = 64 * 1024L

    private data class Entry(val conn: String, val origin: String, val op: String, val call: String, val entities: List<String>)

    private fun entry(c: Connection, op: ConnOp): Entry? {
        val ha = op.spec as? OpSpec.HaCall ?: return null
        return Entry(c.id, ConnConsent.origin(c) ?: return null, op.id, "${ha.domain}.${ha.service}", op.params[ConnOp.ENTITY]?.options.orEmpty().sorted())
    }

    /** [cs] with every switch off: what connections.json holds. */
    fun strip(cs: List<Connection>): List<Connection> =
        cs.map { c -> if (c.ops.none { it.spokenYes }) c else c.copy(ops = c.ops.map { it.copy(spokenYes = false) }) }

    /** The file for [cs]'s switches; null when none is on (no file). */
    fun encode(cs: List<Connection>): String? {
        val on = cs.flatMap { c -> c.ops.filter { it.spokenYes }.mapNotNull { entry(c, it) } }
        if (on.isEmpty()) return null
        return ConnJson.write(linkedMapOf("v" to VERSION.toLong(), "on" to on.map { // l10n: not text (keys in spoken_yes.json)
            linkedMapOf("conn" to it.conn, "origin" to it.origin, "op" to it.op, "call" to it.call, "entities" to it.entities) // l10n: not text (keys in spoken_yes.json)
        }))
    }

    /** [cs], as connections.json has them, with the switches [bytes] holds on where they still match and may be shown. */
    fun apply(cs: List<Connection>, bytes: ByteArray?): List<Connection> {
        val on = bytes?.let(::decode).orEmpty()
        if (on.isEmpty()) return cs
        return cs.map { c -> c.copy(ops = c.ops.map { op -> if (!op.spokenYes && entry(c, op) in on) HaPick.voiced(op, true) else op }) }
    }

    private fun decode(bytes: ByteArray): Set<Entry> {
        val root = StrictJson.parse(bytes)?.value as? Map<*, *> ?: return emptySet()
        if (root["v"] as? Long != VERSION.toLong()) return emptySet()
        val list = root["on"] as? List<*> ?: return emptySet()
        val out = HashSet<Entry>()
        for (e in list) {
            val m = e as? Map<*, *> ?: return emptySet()
            val ents = (m["entities"] as? List<*>)?.map { it as? String ?: return emptySet() } ?: return emptySet()
            out += Entry(m["conn"] as? String ?: return emptySet(), m["origin"] as? String ?: return emptySet(), m["op"] as? String ?: return emptySet(), m["call"] as? String ?: return emptySet(), ents)
        }
        return out
    }
}
