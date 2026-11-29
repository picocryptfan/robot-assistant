// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot

import app.heyrobot.core.calls.CallerNameSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// hide-caller-name-1.4 hid caller name behind CallerNameSettings.AVAILABLE; caller-name-seen (1.5, design A) shows it
// again. The row, the role request, the manifest and the saved file all follow that one switch.
class CallerNameHiddenTest {
    private fun code(f: File) = Source.strip(f.readText(), keepStrings = false)
    private val main = File(Repo.root, "app/src/main/java").walk().filter { it.isFile && it.extension == "kt" }.toList()

    /** No Settings row: the switch is off, every place that shows the row is behind it, and the row itself returns early. */
    @Test fun settingsRowStaysHidden() {
        assertTrue("caller name ships in 1.5 (design A)", CallerNameSettings.AVAILABLE)
        val calls = main.filter { it.name != "CallerNameSettings.kt" }.flatMap { f ->
            code(f).lines().filter { "CallerNamePreference(" in it }.map { f.name to it }
        }
        assertTrue("the row is still placed in Settings", calls.isNotEmpty())
        calls.forEach { (f, line) -> assertTrue("$f shows the row without the switch: ${line.trim()}", "if (CallerNameSettings.AVAILABLE)" in line) }
        val row = code(File(Repo.root, "app/src/main/java/app/heyrobot/ui/settings/CallerNameSettings.kt"))
        val body = row.substringAfter("fun CallerNamePreference() {").trimStart()
        assertTrue("CallerNamePreference must return first while hidden", body.startsWith("if (!CallerNameSettings.AVAILABLE) return"))
    }

    /** No role request anywhere but the hidden row. */
    @Test fun noOtherRoleRequest() {
        val askers = main.filter { "ROLE_CALL_SCREENING" in code(it) }.map { it.name }
        assertEquals(listOf("CallerNameSettings.kt"), askers)
    }

    /** The screening service is off in the manifest exactly while the switch is. */
    @Test fun serviceDisabledWithTheSwitch() {
        val manifest = File(Repo.root, "app/src/main/AndroidManifest.xml").readText()
        val service = manifest.substringAfter("android:name=\".calls.CallerNameService\"").substringBefore(">")
        assertTrue(service.contains("android:enabled=\"${CallerNameSettings.AVAILABLE}\""))
    }

    /** The store the service reads goes through [CallerNameSettings.read], which follows the switch: off by default. */
    @Test fun savedFileFollowsTheSwitch() {
        assertEquals(CallerNameSettings.AVAILABLE, CallerNameSettings.read(CallerNameSettings(on = true).toJson()).on)
        assertEquals(CallerNameSettings.AVAILABLE, CallerNameSettings.read("""{"v":1,"on":true}""").on)
        assertFalse(CallerNameSettings.read(null).on)
        val store = code(File(Repo.root, "app/src/main/java/app/heyrobot/calls/CallerNameService.kt")).substringAfter("object CallerNameStore").substringBefore("object CallerLookup")
        assertTrue(store.contains("CallerNameSettings.read("))
        assertFalse(store.contains("fromJson("))
    }
}
