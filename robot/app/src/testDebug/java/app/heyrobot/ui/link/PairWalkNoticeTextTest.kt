// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.link

import android.content.Context
import android.content.res.Configuration
import app.heyrobot.R
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LinkStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.Locale

/**
 * r2r-pair-walkthrough-test round b, brief item 4: the "Finish pairing" notice that :voice posts after the 3-minute hold
 * (LinkStrings, rendered by LinkNotices) says, word for word, what the walk page and the hold's own notice say
 * (strings_link.xml), in English and Québec French: S5 on the phone that showed the code, S6 with the other's name on
 * the phone that used it. The notice's own behaviour (one notice, one alert, its tap, none with the walk in front) has
 * no seam a unit test can reach: those rows are phone rows (docs/ops/reports/r2r-pair-walkthrough-test.md, Round b).
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class PairWalkNoticeTextTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val en = Langs.of(Lang.EN)
    private val fr = Langs.of(Lang.FR)

    private fun page(locale: Locale): Context =
        app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(locale) })
    private val enPage: Context get() = page(Locale.CANADA)
    private val frPage: Context get() = page(Locale.CANADA_FRENCH)

    /** What the person reads: direction marks around a name don't show, so they don't count. */
    private fun read(s: String): String = s.replace(Regex("[⁦-⁩‎‏]"), "")

    @Test fun s5OnTheCodesPhoneInEnglishSaysWhatTheWalkSays() {
        val walk = enPage.getString(R.string.link_walk_someone_used)
        assertEquals("Someone used your code. Finish pairing.", walk)
        assertEquals(walk, read(LinkStrings.walkSomeoneUsed().render(en)))
    }

    @Test fun s5OnTheCodesPhoneInFrenchSaysWhatTheWalkSays() {
        val walk = frPage.getString(R.string.link_walk_someone_used)
        assertEquals("Quelqu’un a utilisé ton code. Termine le jumelage.", walk)
        assertEquals(walk, read(LinkStrings.walkSomeoneUsed().render(fr)))
    }

    @Test fun s6OnTheCodeUsersPhoneInEnglishNamesThemAsTheWalkDoes() {
        for (name in listOf("Sam", "Zoé", "Mary-Jane O'Neil")) {
            val walk = enPage.getString(R.string.link_walk_they_answered, name)
            assertEquals("$name's Robot answered. Finish pairing.", walk)
            assertEquals(name, walk, read(LinkStrings.walkTheyAnswered("name" to name).render(en)))
        }
    }

    @Test fun s6OnTheCodeUsersPhoneInFrenchNamesThemAsTheWalkDoes() {
        for (name in listOf("Sam", "Zoé", "Jean-François")) {
            val walk = frPage.getString(R.string.link_walk_they_answered, name)
            assertEquals("Le Robot de $name a répondu. Termine le jumelage.", walk)
            assertEquals(name, walk, read(LinkStrings.walkTheyAnswered("name" to name).render(fr)))
        }
    }

    @Test fun theFrenchNoticeKeepsTheTypographyRules() {
        for (t in listOf(LinkStrings.walkSomeoneUsed().render(fr), LinkStrings.walkTheyAnswered("name" to "Sam").render(fr))) {
            val s = read(t)
            assertFalse("straight apostrophe: $s", s.contains('\''))
            assertFalse("doubled or edge space: $s", s.contains("  ") || s != s.trim())
            assertFalse("space before a period or comma: $s", Regex("\\s[.,]").containsMatchIn(s))
            assertTrue("ends on the walk's own words: $s", s.endsWith("Termine le jumelage."))
        }
    }

    @Test fun aFrenchPhoneNeverGetsTheEnglish() {
        for (t in listOf(LinkStrings.walkSomeoneUsed().render(fr), LinkStrings.walkTheyAnswered("name" to "Sam").render(fr))) {
            val s = read(t)
            assertFalse(s, s.contains("Finish pairing") || s.contains("Someone") || s.contains("answered"))
        }
    }
}
