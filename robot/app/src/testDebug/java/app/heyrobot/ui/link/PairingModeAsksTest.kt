package app.heyrobot.ui.link

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import app.heyrobot.core.Person
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.LinkSettings
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import app.heyrobot.ui.testing.ActionLog
import app.heyrobot.ui.testing.PHONE
import app.heyrobot.ui.testing.scrollToText
import app.heyrobot.ui.testing.show
import app.heyrobot.ui.testing.waitForText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * polish-r2r-2 (docs/ops/reports/polish-r2r-findings.md, P-2.2 to P-2.5 and 2.0-gaps gap 5 as P-2.7): a pairing's Mode
 * rows from your side, English and French (tu). The port stands in for :link as LinkNode acts: lower() with their ask
 * waiting is your agreement (Private on your phone; theirs when it gets it), without one it asks; raise() with your ask out
 * is "Cancel the ask" (the tester's default, as in LinkPairingHarnessTest), with Private it raises. Each test fails on the
 * base for the reason in its comment.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = PHONE)
class PairingModeAsksTest {
    @get:Rule val rule = createComposeRule()
    private val log = ActionLog()
    private val sam = Person(UUID.randomUUID().toString(), "Sam Tremblay")

    private class Words(val ask: String, val waiting: String, val switch: String, val offered: String, val asked: String,
        val both: String, val cancel: String, val raise: String, val declined: String, val block: String) {
        val anon = "anonym"
        val priv = "priv"
    }

    private val en = Words(ask = "Ask to switch to Private", waiting = "You asked to switch to Private", switch = "Switch to Private",
        offered = "asks to switch to Private", asked = "Asked. It stays Anonymous until they agree.", both = "on both phones",
        cancel = "Cancel the ask", raise = "Raise to Anonymous", declined = "They kept Anonymous.", block = "Block")
    private val fr = Words(ask = "Demander de passer au mode privé", waiting = "Tu as demandé de passer au mode privé",
        switch = "Passer au mode privé", offered = "demande de passer au mode privé",
        asked = "Demande envoyée. Le mode anonyme reste jusqu’à ce que l’autre personne accepte.",
        both = "sur les deux téléphones", cancel = "Annuler la demande", raise = "Passer au mode anonyme",
        declined = "L’autre personne a gardé le mode anonyme.", block = "Bloquer")

    private class ModePort(val fake: LinkScreensTest.FakePort) : LinkPort by fake {
        override fun lower(pairing: String): Boolean {
            fake.calls += "lower"
            fake.views = fake.views.map { v ->
                if (v.id != pairing) v else if (v.lowerOffered) modeView(v.id, v.person!!, LinkMode.PRIVATE) else modeView(v.id, v.person!!, v.mode, asked = true)
            }
            return true
        }
        override fun raise(pairing: String): Boolean {
            fake.calls += "raise"
            fake.views = fake.views.map { v -> if (v.id != pairing) v else modeView(v.id, v.person!!, LinkMode.ANONYMOUS) }
            return true
        }
    }

    private fun showPairing(view: (String) -> PairingView): Pair<String, ModePort> {
        val id = LinkIds.newId()
        val port = ModePort(LinkScreensTest.FakePort(LinkSettings(on = true)).apply { people = listOf(sam); views = listOf(view(id)) })
        rule.show { PairingScreen(port, id, log.actions, SnackbarHostState(), {}, pollMs = 0) }
        rule.waitForText("Sam Tremblay", substring = true)
        return id to port
    }

    private fun said(): List<String> = log.filter { it.startsWith("say ") }.map { it.removePrefix("say ") }

    /**
     * P-2.2: Sam's ask waits. No enabled "Ask to switch to Private" row is left on the page (only "Switch to Private"), and the
     * tap's words are an agreement, never "Asked. It stays Anonymous until they agree.", and never "on both phones" (P-2.4:
     * Sam's phone switches only when your answer reaches it). Fails on the base at the Ask row: it stays enabled under the card
     * (PairingScreens' Mode group checks only lowerAsked), and a tap on it agrees while saying it only asked.
     */
    private fun theirAskLeavesOnlySwitch(w: Words) {
        val (_, port) = showPairing { modeView(it, sam.id, LinkMode.ANONYMOUS, offered = true) }
        rule.waitForText(w.offered, substring = true)
        rule.scrollToText(w.block)
        assertTrue("an enabled \"${w.ask}\" row while their ask waits", rule.onAllNodes(hasText(w.ask) and isEnabled()).fetchSemanticsNodes().isEmpty())
        rule.scrollToText(w.switch)
        rule.onAllNodes(hasText(w.switch) and hasClickAction() and isEnabled()).onFirst().performClick()
        rule.waitUntil(5_000) { said().isNotEmpty() }
        val s = said().last()
        assertTrue("lower" in port.fake.calls)
        assertNotEquals(w.asked, s)
        assertFalse("\"$s\" says both phones before theirs has it", s.contains(w.both))
        assertTrue("\"$s\" says it's Private", s.contains(w.priv, ignoreCase = true))
    }

    /**
     * P-2.3: your ask waits; the row still reads "You asked to switch to Private" (P-2.1's words) and offers "Cancel the ask".
     * A tap ends it: the row reads "Ask to switch to Private" again, enabled, and the pairing stays Anonymous. Fails on the
     * base at the Cancel row: there is none, and the greyed-out row has nothing to tap.
     */
    private fun yourAskCanBeCancelled(w: Words) {
        val (_, port) = showPairing { modeView(it, sam.id, LinkMode.ANONYMOUS, asked = true) }
        rule.scrollToText(w.waiting)
        rule.scrollToText(w.cancel)
        rule.onAllNodes(hasText(w.cancel) and hasClickAction() and isEnabled()).onFirst().performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(w.ask) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("\"${w.waiting}\" still shows", rule.onAllNodes(hasText(w.waiting)).fetchSemanticsNodes().isEmpty())
        assertFalse(port.fake.views.single().lowerAsked)
        assertEquals(LinkMode.ANONYMOUS, port.fake.views.single().mode)
    }

    /**
     * P-2.4: "Raise to Anonymous" switches your phone at once and theirs only when it gets it (their phone may be off for the
     * weekend): neither the row's line nor the tap's words say "on both phones". Fails on the base at the row's line ("At
     * once, on both phones"), then the tap's "Anonymous now, on both phones.".
     */
    private fun aRaiseNeverSaysBothBeforeItLands(w: Words) {
        showPairing { modeView(it, sam.id, LinkMode.PRIVATE) }
        rule.scrollToText(w.raise)
        val early = rule.onAllNodes(hasText(w.both, substring = true)).fetchSemanticsNodes()
        assertTrue("the page says \"${w.both}\" before their phone has it", early.isEmpty())
        rule.onAllNodes(hasText(w.raise) and hasClickAction()).onFirst().performClick()
        rule.waitUntil(5_000) { said().isNotEmpty() }
        val s = said().last()
        assertFalse("\"$s\" says both phones before theirs has it", s.contains(w.both))
        assertTrue("\"$s\" says it's Anonymous", s.contains(w.anon, ignoreCase = true))
    }

    /**
     * P-2.5: "They kept Anonymous." under the Mode row stays for good after one decline. A month later the line is gone
     * (the tester's default: any limit up to 30 days passes). Fails on the base: only toPrivate clears lowerDeclinedAt.
     */
    private fun anOldDeclineIsNotShownForGood(w: Words) {
        showPairing { modeView(it, sam.id, LinkMode.ANONYMOUS, declinedAt = System.currentTimeMillis() / 1000 - 31 * 86_400L) }
        rule.scrollToText(w.ask)
        assertTrue("\"${w.declined}\" a month after", rule.onAllNodes(hasText(w.declined)).fetchSemanticsNodes().isEmpty())
    }

    /**
     * P-2.7 (2.0-gaps gap 5): TalkBack on the Mode row you tap reads its state (the mode) and what a tap does (towards
     * Private). Fails on the base: PreferenceItem's clickable has no state description and no click label.
     */
    private fun theModeRowTellsTalkBack(w: Words) {
        showPairing { modeView(it, sam.id, LinkMode.ANONYMOUS) }
        rule.scrollToText(w.ask)
        val cfg = rule.onNode(hasText(w.ask) and hasClickAction()).fetchSemanticsNode().config
        val state = cfg.getOrNull(SemanticsProperties.StateDescription)
        val label = cfg.getOrNull(SemanticsActions.OnClick)?.label
        assertTrue("TalkBack reads the mode: $state", state?.contains(w.anon, ignoreCase = true) == true)
        assertTrue("TalkBack says what a tap does: $label", label?.contains(w.priv, ignoreCase = true) == true)
    }

    @Test fun theirAskWaitingLeavesOnlySwitchToPrivate() = theirAskLeavesOnlySwitch(en)
    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi") fun theirAskWaitingLeavesOnlySwitchToPrivate_fr() = theirAskLeavesOnlySwitch(fr)
    @Test fun yourAskToSwitchCanBeCancelled() = yourAskCanBeCancelled(en)
    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi") fun yourAskToSwitchCanBeCancelled_fr() = yourAskCanBeCancelled(fr)
    @Test fun raiseToAnonymousNeverSaysBothPhonesBeforeItLands() = aRaiseNeverSaysBothBeforeItLands(en)
    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi") fun raiseToAnonymousNeverSaysBothPhonesBeforeItLands_fr() = aRaiseNeverSaysBothBeforeItLands(fr)
    @Test fun theyKeptAnonymousIsGoneAMonthLater() = anOldDeclineIsNotShownForGood(en)
    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi") fun theyKeptAnonymousIsGoneAMonthLater_fr() = anOldDeclineIsNotShownForGood(fr)
    @Test fun theModeRowTellsTalkBackItsStateAndWhatATapDoes() = theModeRowTellsTalkBack(en)
    @Test @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi") fun theModeRowTellsTalkBackItsStateAndWhatATapDoes_fr() = theModeRowTellsTalkBack(fr)
}

/** A pairing as :link lists it, with the mode fields these tests set. */
private fun modeView(id: String, person: String, mode: LinkMode, asked: Boolean = false, offered: Boolean = false, declinedAt: Long = 0) =
    PairingView(id = id, phase = PairingPhase.ACTIVE, mode = mode, created = 1_790_000_000L, claimed = "Sam", person = person,
        verified = Verified.NO, verifiedAt = 0, preset = null, levels = LinkLevels.of(LinkPreset.SOMEONE_ELSE), lowerAsked = asked,
        lowerOffered = offered, lowerDeclinedAt = declinedAt, movedClaimed = "", since = 0)
