// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.UiStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Idea 28: Home's low-battery card names Robot's own Settings (glossary: « Réglages », not Android's « Paramètres ») and the charge that ends the pause. */
class BatteryCardTextTest {
    private val root: File = System.getProperty("robot.rootDir")?.let(::File) ?: File(System.getProperty("user.dir") ?: ".").absoluteFile.let { if (File(it, "app").isDirectory) it else it.parentFile }
    private fun string(path: String, name: String): String =
        Regex("""<string name="$name">(.*?)</string>""").find(File(root, "app/src/main/res/$path").readText())!!.groupValues[1]

    @Test fun cardNamesRobotsSettingsAndTheCharge() {
        val en = string("values/strings_voice.xml", "voice_battery_card_detail")
        val fr = string("values-fr-rCA/strings_voice.xml", "voice_battery_card_detail")
        // Resume is on the Wake word screen (its own entry in Settings), not Voice.
        // The screen's name is written out (GlossaryTest reads « Réglages › X » paths) and must equal the screen title's own string,
        // as rendered (UiStrings.wakeWord; FrTypo makes « Mot d'éveil » « Mot d’éveil »), so a rename fails here.
        val wakeEn = Phrase.M(UiStrings.wakeWord).render(Langs.of(Lang.EN))
        val wakeFr = Phrase.M(UiStrings.wakeWord).render(Langs.of(Lang.FR))
        assertEquals("Wake word", wakeEn)
        assertEquals("Mot d’éveil", wakeFr)
        assertTrue(en, en.contains("Robot’s Settings › $wakeEn."))
        assertFalse(en, en.contains("%2"))
        assertTrue(File(root, "app/src/main/java/app/heyrobot/ui/BatteryHoursCard.kt").readText().contains("voice_battery_card_detail, d.second)"))
        assertFalse(en, en.contains("› Voice"))
        assertTrue(en, en.contains("comes back on its own when you charge"))
        assertTrue(fr, fr.contains("Réglages › $wakeFr."))
        assertFalse(fr, fr.contains("%2") || fr.contains("Mot d'éveil"))
        assertFalse(fr, fr.contains("› Voix"))
        assertFalse(fr, fr.contains("Paramètres"))
        assertTrue(fr, fr.contains("Il revient tout seul quand tu recharges"))
    }
}
