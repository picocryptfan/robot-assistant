// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * polish-car-8 C-8.1, the row polish-car-8-test left out for want of the contact id (PhoneCandidate.contact, from
 * CallPlacer's Reach.contactId): two different people both named Marc Dubois, and a Marc Tremblay, four numbers in all.
 * A voice can't tell the two Marc Dubois apart, so the call tool's card goes on the screen with the several-people line,
 * in English and French. A guard: the base sends any four numbers there too, and so does the fix for this case.
 */
class CarSameNameTest {
    private val duboisA = PhoneCandidate("Marc Dubois", "+1 514 555 0151", PhoneLabel.MOBILE, contact = "11")
    private val duboisB = PhoneCandidate("Marc Dubois", "+1 514 555 0152", PhoneLabel.MOBILE, contact = "12")
    private val tremblay = listOf(PhoneCandidate("Marc Tremblay", "+1 514 555 0153", PhoneLabel.MOBILE, contact = "13"),
        PhoneCandidate("Marc Tremblay", "+1 514 555 0154", PhoneLabel.HOME, contact = "13"))

    @Test fun twoPeopleWithTheSameFullNameGoToTheScreen() {
        for ((lang, line) in listOf(Lang.EN to "Several people match. Pick one on the screen.", Lang.FR to "Plusieurs personnes correspondent. Choisis à l’écran.")) {
            val p = CallTarget.plan("Marc", listOf(duboisA, duboisB) + tremblay, CallRules(), false, false, lang) { EmergencyNumbers.basic(it, "CA") }
            assertTrue("$lang: $p", p is CallPlan.OnScreen && p.why == CallOnScreen.TOO_MANY)
            val fx = CallFlow.start(p, "Marc", lang).second
            assertEquals(listOf(FlowEffect.Say(line, false), FlowEffect.CallCard(CallOnScreen.TOO_MANY)), fx)
        }
    }
}
