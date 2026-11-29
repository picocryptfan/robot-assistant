// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLClassLoader

/**
 * Files over Robot to Robot stays off in 1.4 (files-1.5-link.md; review-files-link-asks M1): PanelLinkAsk.files is the one
 * switch the voice router, ask_robot's card and its send read. This proves it starts false and that no code that ships sets
 * it; tests set it themselves and put it back. Turning it on in 1.5 is meant to fail here, on purpose.
 */
class PanelLinkAskFilesOffTest {
    /**
     * Read from a fresh copy of the class in a class loader of its own, so another test that set it (and failed before
     * putting it back) can't make this pass or fail: the value is the one Robot starts with.
     */
    @Test fun theSwitchStartsOff() {
        val ours = PanelLinkAsk::class.java
        val urls = (System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotEmpty() }.map { File(it).toURI().toURL() } +
            listOf(ours, Regex::class.java).map { it.protectionDomain.codeSource.location }).distinct()
        URLClassLoader(urls.toTypedArray(), null).use { l ->
            val fresh = Class.forName(ours.name, true, l)
            assertNotSame(ours, fresh)
            val f = fresh.getDeclaredField("files").apply { isAccessible = true }
            assertEquals(Boolean::class.javaPrimitiveType, f.type)
            assertFalse("PanelLinkAsk.files must start false in 1.4", f.getBoolean(null))
        }
    }

    /**
     * PanelLinkAsk is internal to :app, so only :app's own code can set it: every source set that ships (main and the
     * variants'), never the tests'. In PanelLinkAsk.kt the declaration and run's local copy are the only "files =".
     */
    @Test fun noShippedCodeSetsIt() {
        val src = File("src")
        val shipped = src.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith("test") && !it.name.startsWith("androidTest") }
        assertTrue(shipped.map { it.name }.toString(), shipped.any { it.name == "main" })
        val outside = Regex("""\bPanelLinkAsk\s*(\.\s*files\s*=(?![=>])|::\s*files\b)|import\s+app\.heyrobot\.assistant\.PanelLinkAsk\.files\b""")
        var read = 0
        for (f in shipped.flatMap { d -> d.walk().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.toList() }) {
            val code = f.readText().replace(Regex("\\s+"), " ")
            read++
            assertFalse("$f sets PanelLinkAsk.files", outside.containsMatchIn(code))
            if (f.name == "PanelLinkAsk.kt") {
                // Each "files =" there is the field's declaration ("internal var") or a local copy ("val"), never an assignment.
                val sets = Regex("""(?<![\w.])(?:this\s*\.\s*)?files\s*(?::\s*Boolean\s*)?=(?![=>])""").findAll(code)
                    .map { code.substring(maxOf(0, it.range.first - 13), it.range.first) }.toList()
                assertTrue(f.toString(), sets.isNotEmpty())
                for (before in sets) assertTrue("$f: \"${before}files =\" sets it", before.endsWith("internal var ") || before.endsWith("val "))
            }
        }
        assertTrue("read $read files", read > 100)
    }
}
