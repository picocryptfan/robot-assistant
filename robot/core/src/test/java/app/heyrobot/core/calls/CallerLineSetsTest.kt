// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.calls

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The caller name line sets as must-pass tests (fix-caller-name-seen-d, review-caller-name-seen-c's "Next"): every line of
 * test resources caller/lines.tsv, old1.tsv and old2.tsv runs through [CallerProbeTest]'s reader, and any FAIL or bad row
 * fails the build. The lines are made up (555 numbers, invented names); amended lines say why in their note column.
 */
class CallerLineSetsTest {
    private val sets = mapOf("lines" to 60, "old1" to 59, "old2" to 60)

    @Test fun everyLinePasses() {
        val probe = CallerProbeTest()
        val misses = mutableListOf<String>()
        val counts = sets.keys.associateWith { name ->
            val text = javaClass.getResource("/caller/$name.tsv")!!.readText()
            val rows = probe.rows(text.lines())
            rows.map(probe::run).filter { it[1] != "pass" }.forEach { misses += "$name ${it[0]} ${it[1]}: ${it.getOrElse(3) { "" }} [${it.getOrElse(2) { "" }}]" }
            rows.size
        }
        assertEquals(misses.joinToString("\n"), emptyList<String>(), misses)
        assertEquals("lines per set (a set that shrinks fails)", sets, counts)
    }
}
