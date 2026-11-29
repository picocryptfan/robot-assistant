// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val EN = Lang.EN
private val FR = Lang.FR

/**
 * polish-car-8 C-8.1 (docs/ops/reports/polish-car-mode-findings.md): "call Marc" / « appelle Marc » in the car with Marc
 * Tremblay (mobile, home) and Marc Dubois (mobile, work). Robot asks who aloud, then which number, then reads the call
 * back, and only a yes places it. Driven through CallFlow, as car mode is: the words heard in, the words said and the
 * call placed out.
 *
 * Fails on the base: four numbers in all go to CallPlan.OnScreen(TOO_MANY) (CallTarget.kt:153), so Robot says "Several
 * people match. Pick one on the screen." and the driver has to look and tap. CarFlowsTest.kt:77-79 still checks that
 * line for one person with four numbers: the builder changes it.
 */
class CarTwoMarcsTest {
    private val tremblayMobile = PhoneCandidate("Marc Tremblay", "+1 514 555 0111", PhoneLabel.MOBILE)
    private val tremblayHome = PhoneCandidate("Marc Tremblay", "+1 514 555 0112", PhoneLabel.HOME)
    private val duboisMobile = PhoneCandidate("Marc Dubois", "+1 514 555 0121", PhoneLabel.MOBILE)
    private val duboisWork = PhoneCandidate("Marc Dubois", "+1 514 555 0122", PhoneLabel.WORK)
    private val duboisHome = PhoneCandidate("Marc Dubois", "+1 514 555 0123", PhoneLabel.HOME)
    private val twoMarcs = listOf(tremblayMobile, tremblayHome, duboisMobile, duboisWork)
    private val dialer = CallRules()
    private val direct = CallRules(CallSetting.CALL_AFTER_YES, hasCallPermission = true)

    private fun plan(c: List<PhoneCandidate>, lang: Lang, asked: String = "Marc", rules: CallRules = dialer) =
        CallTarget.plan(asked, c, rules, false, false, lang) { EmergencyNumbers.basic(it, "CA") }

    /** What Robot says aloud in one turn. */
    private fun said(fx: List<FlowEffect>): String = fx.filterIsInstance<FlowEffect.Say>().joinToString(" ") { it.text }
    private fun placed(fx: List<FlowEffect>) = fx.filterIsInstance<FlowEffect.Place>()
    private fun cards(fx: List<FlowEffect>) = fx.filterIsInstance<FlowEffect.CallCard>()

    /** The person's exact words. Base: "Several people match. Pick one on the screen." and the call card. */
    @Test fun callMarcAsksWhoThenWhichNumberThenReadsBack() {
        val (s0, fx0) = CallFlow.start(plan(twoMarcs, EN), "Marc", EN)
        val who = said(fx0)
        assertTrue(who, who.contains("Marc Tremblay or Marc Dubois") && who.endsWith("?"))
        assertTrue("it listens for the answer: $fx0", fx0.filterIsInstance<FlowEffect.Say>().all { it.listen })
        assertTrue("no card, no call yet: $fx0", cards(fx0).isEmpty() && placed(fx0).isEmpty())
        val (s1, fx1) = CallFlow.on(s0, "Dubois", EN)
        val which = said(fx1)
        assertTrue(which, which.contains("mobile or work") && which.endsWith("?"))
        assertFalse("only Marc Dubois's numbers: $which", which.contains("Tremblay") || which.contains("home"))
        assertTrue(placed(fx1).isEmpty())
        val (s2, fx2) = CallFlow.on(s1, "work", EN)
        assertTrue(said(fx2), said(fx2).contains("Call Marc Dubois, work, ending 0122"))
        assertTrue("read back, not placed: $fx2", placed(fx2).isEmpty())
        assertEquals(listOf(FlowEffect.Place("+15145550122", CallWay.DIAL)), placed(CallFlow.on(s2, "yes", EN).second))
    }

    /** « appelle Marc », in Robot's French. Base: « Plusieurs personnes correspondent. Choisis à l'écran. » */
    @Test fun appelleMarcDemandeQuiPuisQuelNumero() {
        val (s0, fx0) = CallFlow.start(plan(twoMarcs, FR), "Marc", FR)
        val who = said(fx0)
        assertTrue(who, who.contains("Marc Tremblay ou Marc Dubois") && who.endsWith("?"))
        assertFalse(who, who.contains("Plusieurs personnes"))
        val (s1, fx1) = CallFlow.on(s0, "Dubois", FR)
        assertTrue(said(fx1), said(fx1).contains("cellulaire ou travail"))
        assertFalse(said(fx1), said(fx1).contains("Tremblay") || said(fx1).contains("domicile"))
        val (s2, fx2) = CallFlow.on(s1, "travail", FR)
        assertTrue(said(fx2), said(fx2).contains("Appeler Marc Dubois, travail, qui finit par 0122"))
        assertTrue(placed(fx2).isEmpty())
        assertEquals(listOf(FlowEffect.Place("+15145550122", CallWay.DIAL)), placed(CallFlow.on(s2, "oui", FR).second))
    }

    /** Other ways to answer, and a Marc with one number. Base: the first state is already done, so nothing is said. */
    @Test fun otherWaysToSayWhoAndAMarcWithOneNumber() {
        for ((heard, lang) in listOf("Marc Dubois" to EN, "the second one" to EN, "Marc Dubois" to FR, "la deuxième" to FR)) {
            val (s0, _) = CallFlow.start(plan(twoMarcs, lang), "Marc", lang)
            val which = said(CallFlow.on(s0, heard, lang).second)
            assertTrue("$heard: $which", which.contains(if (lang == FR) "cellulaire ou travail" else "mobile or work"))
        }
        for ((heard, i) in listOf("the work one" to 1, "the first" to 0, "her cell" to 0)) {
            val s1 = CallFlow.on(CallFlow.start(plan(twoMarcs, EN), "Marc", EN).first, "Dubois", EN).first
            val back = said(CallFlow.on(s1, heard, EN).second)
            assertTrue("$heard: $back", back.contains(if (i == 1) "Call Marc Dubois, work, ending 0122" else "Call Marc Dubois, mobile, ending 0121"))
        }
        // Marc Tremblay with one number, Marc Dubois with three: picking Tremblay goes straight to the read-back.
        val (s0, fx0) = CallFlow.start(plan(listOf(tremblayMobile, duboisMobile, duboisWork, duboisHome), EN), "Marc", EN)
        assertTrue(said(fx0), said(fx0).contains("Marc Tremblay or Marc Dubois"))
        val fx1 = CallFlow.on(s0, "Tremblay", EN).second
        assertTrue(said(fx1), said(fx1).contains("Call Marc Tremblay, mobile, ending 0111"))
        assertTrue(placed(fx1).isEmpty())
    }

    /** The follow-up "no", at the who question or at the read-back: nothing is placed. Base: nothing is said at all. */
    @Test fun noAtWhoOrAtTheReadBackPlacesNothing() {
        val s0 = CallFlow.start(plan(twoMarcs, EN), "Marc", EN).first
        val no0 = CallFlow.on(s0, "no", EN).second
        assertEquals("Okay, no call.", said(no0))
        assertTrue(placed(no0).isEmpty())
        val s2 = CallFlow.on(CallFlow.on(s0, "Dubois", EN).first, "work", EN).first
        val no2 = CallFlow.on(s2, "no", EN).second
        assertEquals("Okay, no call.", said(no2))
        assertTrue(placed(no2).isEmpty())
        val f0 = CallFlow.start(plan(twoMarcs, FR), "Marc", FR).first
        val non = CallFlow.on(f0, "non", FR).second
        assertEquals("D’accord, pas d’appel.", said(non))
        assertTrue(placed(non).isEmpty())
    }

    /** One person with four numbers: still the screen, but its own line, never "Several people match" (CarFlowsTest.kt:77-79 today). */
    @Test fun onePersonWithFourNumbersGetsItsOwnLine() {
        val martine = listOf(PhoneCandidate("Martine Martin", "+1 514 555 0131", PhoneLabel.MOBILE),
            PhoneCandidate("Martine Martin", "+1 514 555 0132", PhoneLabel.WORK), PhoneCandidate("Martine Martin", "+1 514 555 0133", PhoneLabel.HOME),
            PhoneCandidate("Martine Martin", "+1 514 555 0134"))
        for (lang in listOf(EN, FR)) {
            val fx = CallFlow.start(plan(martine, lang, asked = "Martine"), "Martine", lang).second
            val line = said(fx)
            assertTrue("$lang: $line", line.contains("Martine Martin"))
            assertFalse("$lang: $line", line.contains("Several people") || line.contains("Plusieurs personnes"))
            assertEquals("$lang: the call card stays: $fx", 1, cards(fx).size)
            assertTrue(placed(fx).isEmpty())
        }
    }

    /** Four people: more than three to read aloud, so the screen as today. Passes on the base by design (a guard). */
    @Test fun fourPeopleStillGoToTheScreen() {
        val four = listOf("Marc Tremblay", "Marc Dubois", "Marc Roy", "Marc Gagnon").mapIndexed { i, n -> PhoneCandidate(n, "+1 514 555 014$i", PhoneLabel.MOBILE) }
        val p = plan(four, EN)
        assertTrue("$p", p is CallPlan.OnScreen && p.why == CallOnScreen.TOO_MANY)
        val fx = CallFlow.start(p, "Marc", EN).second
        assertEquals(listOf(FlowEffect.CallCard(CallOnScreen.TOO_MANY)), cards(fx))
        assertTrue(placed(fx).isEmpty())
    }

    /**
     * Checker's point 2: a who question during a phone lock with the screen unlocked fails closed to the LOCK card, as a
     * Choose does (CallTarget.duringLock); car mode's direct call after a yes stays spoken. Base: TOO_MANY, not LOCK.
     */
    @Test fun theWhoQuestionDuringAPhoneLockGoesToTheLockCard() {
        val p = CallTarget.duringLock(plan(twoMarcs, EN), true, EN)
        assertTrue("$p", p is CallPlan.OnScreen && p.why == CallOnScreen.LOCK)
        val d = CallTarget.duringLock(plan(twoMarcs, EN, rules = direct), true, EN)
        val fx = CallFlow.start(d, "Marc", EN).second
        assertTrue(said(fx), said(fx).contains("Marc Tremblay or Marc Dubois"))
        assertTrue(cards(fx).isEmpty() && placed(fx).isEmpty())
    }
}
