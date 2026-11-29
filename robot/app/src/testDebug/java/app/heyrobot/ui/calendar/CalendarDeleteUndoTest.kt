// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.calendar

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.heyrobot.core.CalendarEvent
import app.heyrobot.core.calendar.CalendarAgenda
import app.heyrobot.core.calendar.PrivateEvent
import app.heyrobot.core.i18n.Lang
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.show
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-rem-6 R-6.4 (audit #28 R4): a delete in the Calendar tab's form can be taken back. A private event is deleted at
 * once and the Calendar screen offers Undo, as Lists does (ListsScreen.kt:478-483), never a delayed delete that a lock
 * drops; an event Robot added can't be undone in one step (a cancelled status, a day left out, split rows), so the form
 * asks first, as "Delete the series" does. Each test fails on the base: one tap deletes and the form closes, with no
 * question and no Undo. Undo writing the same event back (same id, same time) needs the action the builder adds.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class CalendarDeleteUndoTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("America/Halifax")
    private val now = ZonedDateTime.of(2026, 11, 3, 9, 15, 0, 0, zone)
    private fun ms(h: Int) = ZonedDateTime.of(2026, 11, 3, h, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val added = CalendarEvent(ms(17), ms(18), false, "Pick up the car", null, id = 12, calendar = "Family")
    private val private = PrivateEvent("a".repeat(32), "Surprise party planning", ms(19), ms(20), false, null, 1)
    private val taps = mutableListOf<String>()

    private fun view(): CalendarView {
        val events = CalendarAgenda.join(listOf(added), listOf(private))
        return CalendarView(now, now.toLocalDate(), CalendarAgenda.days(events, now.toLocalDate(), zone), true, PrivateState.OK, setOf(12L),
            events.filter { it.end > now.toInstant().toEpochMilli() }.minByOrNull { it.begin })
    }

    private fun actions() = CalendarActions(history = { taps += "history" }, allow = { taps += "allow" }, jump = { taps += "jump:$it" },
        openInApp = { taps += "app:${it.title}"; true }, deleteSeries = { taps += "series:${it.title}"; null }, series = { null },
        addInApp = { taps += "addapp" }, directions = { taps += "maps:$it" },
        save = { taps += "save:${it.title}"; null }, delete = { taps += "delete:${it.title}" }, startOver = { taps += "startOver" })

    private fun page(lang: Lang) = rule.show { CalendarScreen(view(), lang, actions()) }

    private fun tap(text: String) {
        rule.onNode(hasText(text, substring = true) and hasClickAction()).performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1_000)
    }

    private fun deletes() = taps.filter { it.startsWith("delete:") || it.startsWith("series:") }

    // EN: "Delete this event" on the private "Surprise party planning". Fails on the base: no Undo anywhere.
    @Test fun aDeletedPrivateEventOffersUndo() {
        page(Lang.EN)
        tap("Surprise party planning")
        tap("Delete this event")
        assertEquals(listOf("delete:Surprise party planning"), deletes())
        rule.onNode(hasText("Delete this event")).assertDoesNotExist()
        rule.onNode(hasText("Undo") and hasClickAction()).assertExists()
    }

    // FR, at twice the text size: « Supprimer cet événement », then « Annuler » offered. Fails on the base: no Annuler.
    @Test @Config(qualifiers = "fr-rCA-w360dp-h740dp-xhdpi", fontScale = 2f)
    fun inFrenchADeletedPrivateEventOffersAnnuler() {
        page(Lang.FR)
        tap("Surprise party planning")
        tap("Supprimer cet événement")
        assertEquals(listOf("delete:Surprise party planning"), deletes())
        rule.onNode(hasText("Supprimer cet événement")).assertDoesNotExist()
        rule.onNode(hasText("Annuler") and hasClickAction()).assertExists()
    }

    // EN: "Delete this event" on "Pick up the car", which Robot added. Fails on the base: deleted on the first tap.
    @Test fun oneTapNeverDeletesAnEventRobotAdded() {
        page(Lang.EN)
        tap("Pick up the car")
        tap("Delete this event")
        assertEquals(emptyList<String>(), deletes())
        rule.onNode(hasText("Change the event")).assertExists()
    }

    // FR: « Supprimer cet événement » on « Pick up the car ». Fails on the base: deleted on the first tap.
    @Test @Config(qualifiers = "fr-rCA-w360dp-h740dp-xhdpi")
    fun inFrenchOneTapNeverDeletesAnEventRobotAdded() {
        page(Lang.FR)
        tap("Pick up the car")
        tap("Supprimer cet événement")
        assertEquals(emptyList<String>(), deletes())
    }

    // polish-rem-6 (R-6.4), the builder's: Undo writes the private event back (save, same key), and the offer goes.
    @Test fun undoWritesThePrivateEventBack() {
        page(Lang.EN)
        tap("Surprise party planning")
        tap("Delete this event")
        // The offer sits over the list, outside it, so it stays in view: a click, not tap()'s scroll.
        rule.onNode(hasText("Undo") and hasClickAction()).performClick()
        rule.waitUntil(5_000) { "save:Surprise party planning" in taps }
        rule.waitForIdle()
        rule.onNode(hasText("Undo") and hasClickAction()).assertDoesNotExist()
    }

    // polish-rem-6 (R-6.4), the builder's: an event Robot added goes once you say so; "Keep it" keeps it.
    @Test fun anEventRobotAddedGoesOnceYouSaySo() {
        page(Lang.EN)
        tap("Pick up the car")
        tap("Delete this event")
        tap("Keep it")
        assertEquals(emptyList<String>(), deletes())
        tap("Delete this event")
        tap("Delete it")
        assertEquals(listOf("delete:Pick up the car"), deletes())
        rule.onNode(hasText("Undo") and hasClickAction()).assertDoesNotExist()
    }

    // Finding 2 (check-polish-rem-6): TalkBack hears "Event deleted" and Undo when the bar comes up: the bar is a polite live
    // region holding both. Fails on the base at assertExists: the bar was a plain Surface, so nothing was announced.
    private fun announced(lang: Lang, delete: String, deleted: String, undo: String) {
        page(lang)
        tap("Surprise party planning")
        tap(delete)
        rule.onNode(androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.LiveRegion,
            androidx.compose.ui.semantics.LiveRegionMode.Polite) and androidx.compose.ui.test.hasAnyDescendant(hasText(deleted)) and
            androidx.compose.ui.test.hasAnyDescendant(hasText(undo)), useUnmergedTree = true).assertExists()
    }

    @Test fun theUndoBarIsAnnounced() = announced(Lang.EN, "Delete this event", "Event deleted", "Undo")

    // FR, at twice the text size: « Événement supprimé » et « Annuler » annoncés.
    @Test @Config(qualifiers = "fr-rCA-w360dp-h740dp-xhdpi", fontScale = 2f)
    fun inFrenchTheUndoBarIsAnnounced() = announced(Lang.FR, "Supprimer cet événement", "Événement supprimé", "Annuler")
}
