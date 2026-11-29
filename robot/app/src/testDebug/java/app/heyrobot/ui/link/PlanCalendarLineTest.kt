package app.heyrobot.ui.link

import android.Manifest
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.heyrobot.core.Person
import app.heyrobot.core.link.DeskCard
import app.heyrobot.core.link.DeskView
import app.heyrobot.core.link.DeskYes
import app.heyrobot.core.link.LinkSettings
import app.heyrobot.core.link.requests.EvPropose
import app.heyrobot.core.link.requests.EventFields
import app.heyrobot.core.link.requests.LinkRequest
import app.heyrobot.ui.testing.ActionLog
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.waitForText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * polish-r2r-4-e (check-polish-r2r-4 finding 1): Sam proposes dinner and Robot can't add it. The line under the card says
 * why: calendar access off offers Allow (Android's permission prompt); access on with no calendar Robot may write says so,
 * with no Allow. A plan Robot can add has no line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlanCalendarLineTest {
    @get:Rule val rule = createComposeRule()
    private val log = ActionLog()
    private val sam = Person(UUID.randomUUID().toString(), "Sam Tremblay")
    private val at = 1_792_000_800L

    private fun show(yes: DeskYes, lang: String = "en") {
        val v = LinkScreensTest.view(person = sam.id)
        val base = LinkScreensTest.FakePort(LinkSettings(on = true, name = "Matt")).apply { ready = true; people = listOf(sam); views = listOf(v) }
        val plan = LinkRequest.of(EvPropose("a".repeat(32), 1, EventFields("Dinner", listOf(at + 86_400), 60)), at, lang)
        val port = object : LinkPort by base { override fun desk() = DeskView(listOf(DeskCard("c1", v.id, at, yes, plan)), emptyList(), emptyList(), emptyMap()) }
        rule.show { RequestsScreen(port, log.actions, SnackbarHostState()) {} }
    }

    private fun grant() = Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    @Test fun calendarAccessOffTheLineOffersAllow() {
        show(DeskYes.ACCEPT)
        rule.waitForText("until you allow calendar access", substring = true)
        rule.onNodeWithText("Allow").performClick()
        assertTrue("Allow asks for calendar access", "askCalendar" in log)
    }

    @Test fun noCalendarRobotCanWriteSaysSoWithNoAllow() {
        grant()
        show(DeskYes.ACCEPT)
        rule.waitForText("no calendar it can add this to", substring = true)
        rule.onNodeWithText("Allow").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "fr-rCA") fun enFrancaisLaLigneOffreAutoriser() {
        show(DeskYes.ACCEPT, "fr")
        rule.waitForText("tant que tu n’autorises pas l’accès à l’agenda", substring = true)
        rule.onNodeWithText("Autoriser").performClick()
        assertTrue("Autoriser demande l’accès à l’agenda", "askCalendar" in log)
    }

    // The permission result (MainActivity's peoplePermissions): calendar access given back-fills once; refused, nothing.
    @Test fun thePermissionResultBackfillsOnlyWhenCalendarAccessIsGiven() {
        var n = 0
        app.heyrobot.link.LinkCalendar.allowed(mapOf(Manifest.permission.READ_CALENDAR to true, Manifest.permission.WRITE_CALENDAR to true)) { n++ }
        app.heyrobot.link.LinkCalendar.allowed(mapOf(Manifest.permission.READ_CALENDAR to false, Manifest.permission.WRITE_CALENDAR to false)) { n++ }
        app.heyrobot.link.LinkCalendar.allowed(mapOf(Manifest.permission.READ_CONTACTS to true)) { n++ }
        org.junit.Assert.assertEquals("back-filled once", 1, n)
    }

    // Neighbour: with calendar access and a calendar, the card says Add to my calendar and has no line (passes on the base).
    @Test fun aPlanRobotCanAddHasNoLine() {
        grant()
        show(DeskYes.ADD_EVENT)
        rule.waitForText("Add to my calendar", substring = true)
        rule.onNodeWithText("calendar access", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Allow").assertDoesNotExist()
    }
}
