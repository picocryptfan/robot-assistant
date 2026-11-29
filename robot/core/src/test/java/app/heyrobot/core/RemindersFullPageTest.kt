package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.RoutineStrings
import org.junit.Assert.assertTrue
import org.junit.Test

/** F2 (check-later-rem-3): the full reply (both PanelRoutines branches) names Settings › Routines › Morning brief. */
class RemindersFullPageTest {
    private fun shown(lang: Lang) = RoutineStrings.remindersFullReply(20).render(Langs.of(lang))
    private fun said(lang: Lang) = RoutineStrings.remindersFullReply(20).render(Langs.of(lang).voice)

    @Test fun typedNamesMorningBrief() {
        assertTrue(shown(Lang.EN), shown(Lang.EN).contains("Settings › Routines › Morning brief"))
        assertTrue(shown(Lang.FR), shown(Lang.FR).contains("Réglages › Routines › Résumé du matin"))
    }

    @Test fun saidNamesMorningBrief() {
        assertTrue(said(Lang.EN), said(Lang.EN).contains("morning brief", ignoreCase = true))
        assertTrue(said(Lang.FR), said(Lang.FR).contains("résumé du matin", ignoreCase = true))
    }
}
