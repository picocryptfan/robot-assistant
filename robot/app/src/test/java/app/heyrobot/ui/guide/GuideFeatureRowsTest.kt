// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.guide

import app.heyrobot.R
import app.heyrobot.core.guide.GuideFeature
import app.heyrobot.core.guide.GuideStep
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkRouter
import app.heyrobot.ui.settings.SettingsRoutes
import java.lang.reflect.Modifier
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.5: each feature's row opens a Settings page that exists, and every row and page has its own words. */
class GuideFeatureRowsTest {
    private val routes = SettingsRoutes::class.java.declaredFields
        .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
        .map { it.isAccessible = true; it.get(null) as String }.toSet()

    @Test fun everyRouteIsASettingsPage() {
        assertTrue(routes.contains(SettingsRoutes.CAR))
        for (f in GuideFeature.entries) f.route?.let { assertTrue("${f.id}: $it", it in routes) }
    }

    @Test fun everyFeatureHasItsOwnWords() {
        val ids = GuideFeature.entries.flatMap { featureText(it).toList() }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { it != 0 })
    }

    @Test fun theNewPagesHaveWordsAndRows() {
        assertEquals(setOf(GuideStep.FILES_LISTS, GuideStep.YOUR_DAY, GuideStep.SKILLS, GuideStep.LINK), FEATURE_PAGES.keys)
        for (s in FEATURE_PAGES.keys) assertTrue(s.id, GuideFeature.on(s).size >= 3)
    }

    // polish-mkt-1 M-1.2 (docs/plans/2.0-marketable.md): the Robot to Robot page (GuideStep.LINK) as featurePage draws it, its
    // title and intro, its rows' words and its privacy line, in English and in French.
    private val now = ZonedDateTime.parse("2026-10-21T10:00:00-03:00[America/Halifax]")
    private fun linkRows() = GuideFeature.on(GuideStep.LINK).flatMap { featureText(it).toList() }
    private fun linkPage(dir: String): List<String> {
        val (title, intro) = FEATURE_PAGES.getValue(GuideStep.LINK)
        return (listOf(title, intro) + linkRows() + R.string.guide_link_privacy).map { GuideWords.text(dir, it) }
    }

    // M-1.2, something to try saying: words in quotes, as page 2 writes them, that LinkRouter sends to a paired Robot. Fails on
    // the base: the page is a title, an intro, its rows, a privacy line and where to find it, with nothing to say.
    @Test fun theRobotToRobotPageHasWordsToTryInEnglish() = wordsToTry("values")
    @Test fun theRobotToRobotPageHasWordsToTryInFrench() = wordsToTry("values-fr-rCA")

    private fun wordsToTry(dir: String) {
        val said = linkPage(dir).flatMap { GuideWords.quoted(it) }
        assertTrue("$dir: nothing on the Robot to Robot page to try saying to a paired Robot: $said",
            said.any { LinkRouter.route(it, now, paired = GuideWords.paired) is LinkCommand.Ask })
    }

    // M-1.2, how to pair: a row names Settings › Robot to Robot › Pair with someone in the app's own labels. Fails on the base:
    // the rows say it's off until you pair, never where you pair.
    @Test fun theRobotToRobotPageSaysWhereToPairInEnglish() = whereToPair("values")
    @Test fun theRobotToRobotPageSaysWhereToPairInFrench() = whereToPair("values-fr-rCA")

    private fun whereToPair(dir: String) {
        val path = listOf(R.string.panel_settings, R.string.link_title, R.string.link_pair).joinToString(" › ") { GuideWords.text(dir, it) }
        val rows = linkRows().map { GuideWords.text(dir, it) }
        assertTrue("$dir: no row on the Robot to Robot page names $path: $rows", rows.any { path in it })
    }

    // M-1.2, they need Robot too: a sentence on the page says the other person needs Robot as well. Fails on the base: the page
    // says Robot talks to the Robot of someone you trust, never that they need it.
    @Test fun theRobotToRobotPageSaysTheyNeedRobotTooInEnglish() = needsRobotToo("values", EN_TOO)
    @Test fun theRobotToRobotPageSaysTheyNeedRobotTooInFrench() = needsRobotToo("values-fr-rCA", FR_TOO)

    private fun needsRobotToo(dir: String, too: List<Regex>) {
        val sentences = linkPage(dir).flatMap { it.split(Regex("[.;:!?]")) }
        assertTrue("$dir: nothing on the Robot to Robot page says the other person needs Robot too: $sentences",
            sentences.any { s -> too.all { it.containsMatchIn(s) } })
    }

    private companion object {
        val EN_TOO = listOf(Regex("\\bRobot\\b"), Regex("(?i)\\b(needs?|has|have|installs?|gets?|uses?)\\b"), Regex("(?i)\\b(too|also|as well|both|each)\\b"))
        val FR_TOO = listOf(Regex("\\bRobot\\b"), Regex("(?i)\\b(doi[st]|doivent|devez|faut|besoin|avoir|ait|aient|installe\\w*|utilise\\w*)\\b"),
            Regex("(?i)(\\baussi\\b|également|tous les deux|toutes les deux|\\bchacun|l’autre|l'autre)"))
    }
}
