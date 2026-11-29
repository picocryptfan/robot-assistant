// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Context
import app.heyrobot.core.Action
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.Prepared
import app.heyrobot.core.RawToolCall
import app.heyrobot.core.ToolCalls
import app.heyrobot.core.ToolName
import app.heyrobot.core.ParsedCall
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.sys.LinkSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * review-files-voice-intents M2 and M3: with Files by voice on, the plan's phrases get past the panel's hint words to LinkRouter
 * (and their Robot named with nobody paired is "not paired", as rc4 did for "ask"); a routed file ask reaches its own checks,
 * so it's "not paired" before "not yet". With it off (as shipped), nothing changes.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class PanelLinkAskFilesTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val plan = listOf("send Sam the dinner receipt", "share the lease with Mom", "ask Sam to send me the receipt", "get the warranty from Sam",
        "forward Sam my hydro bill PDF", "pass Sam the lease", "give Mom the recipe", "have Sam's robot send me the receipt",
        "envoie à Sam le reçu du souper", "demande la facture à Sam", "partage le bail avec Mom", "donne à Sam la recette",
        "transfère à Sam la facture", "fais suivre la facture à Sam")

    @Before fun clean() { PanelLinkAsk.forget() }
    @After fun off() { LinkSettingsStore.update(ctx) { it.copy(on = false) }; PanelLinkAsk.forget(); PanelLinkAsk.files = false }

    /** review-files-link-asks M1: one stored switch, off as shipped: a file ask is "not yet" at its card and at its send, whatever routed it. */
    @Test fun filesOffIsNotYetAtTheCardTheSendAndTheRouter() {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        PanelLinkAsk.known = PanelLinkAsk.Known(System.currentTimeMillis(), listOf(paired(app.heyrobot.core.link.PairingPhase.ACTIVE)), listOf(app.heyrobot.core.Person("p-sam", "Sam")))
        val ask = routed(LinkCommand.Ask("Sam", app.heyrobot.core.link.LinkAskKind.FILE_ASK, "the recipe", Lang.EN))
        PanelLinkAsk.files = true
        val ready = (PanelLinkAsk.prepare(ctx, ask, Lang.EN, 60) as Prepared.Ready).action as Action.AskRobot
        PanelLinkAsk.files = false
        assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.notYet()), PanelLinkAsk.prepare(ctx, ask, Lang.EN, 60))
        // Turned off between the card and its tap: nothing goes.
        val sent = PanelLinkAsk.run(ctx, ready, Lang.EN)
        assertEquals(ActionStatus.FAILED, sent.status)
        assertEquals(LinkStrings.notYet().en(), sent.detail)
        // The voice router reads the same switch: no file ask while it's off.
        assertNull(PanelLinkAsk.route(ctx, "ask Sam for the recipe"))
        PanelLinkAsk.files = true
        assertEquals(LinkCommand.Ask("Sam", app.heyrobot.core.link.LinkAskKind.FILE_ASK, "recipe", Lang.EN), PanelLinkAsk.route(ctx, "ask Sam for the recipe"))
    }

    @Test fun thePlansPhrasesReachTheRouter() {
        for (q in plan) assertTrue(q, PanelLinkAsk.hinted(q, files = true))
        // Off: the words are what they were.
        for (q in listOf("send Sam the dinner receipt", "demande la facture à Sam", "get the warranty from Sam")) assertFalse(q, PanelLinkAsk.hinted(q, files = false))
    }

    @Test fun theirRobotNamedWithNobodyPairedIsNotPaired() {
        for (on in listOf(false, true)) {
            LinkSettingsStore.update(ctx) { it.copy(on = on) }
            PanelLinkAsk.files = true
            assertEquals(LinkCommand.NotPaired("Jo", Lang.EN), PanelLinkAsk.route(ctx, "send Jo's robot the invoice"))
            assertEquals(LinkCommand.NotPaired("Jo", Lang.FR), PanelLinkAsk.route(ctx, "envoie au robot de Jo la facture"))
            for (q in listOf("send Sam a text", "ask Sam for the ticket price", "demande à Sam le prix du billet", "share the bill with Sam"))
                assertNull(q, PanelLinkAsk.route(ctx, q))
            PanelLinkAsk.files = false
            assertNull(PanelLinkAsk.route(ctx, "send Jo's robot the invoice"))
        }
    }

    @Test fun aRoutedFileAskIsNotPairedBeforeNotYet() {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        PanelLinkAsk.files = true
        PanelLinkAsk.known = PanelLinkAsk.Known(System.currentTimeMillis(), emptyList(), emptyList())
        val c = LinkCommand.Ask("Jo", app.heyrobot.core.link.LinkAskKind.FILE_SEND, "invoice", Lang.EN)
        val routed = (ToolCalls.parse(RawToolCall(ToolName.ASK_ROBOT.id, PanelLinkAsk.args(c), routed = c.kind)) as ParsedCall.Ok).action as Action.AskRobot
        assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.notPaired("name" to "Jo")), PanelLinkAsk.prepare(ctx, routed, Lang.EN, 60))
        // The model's own call with the same words: not a kind it can ask for.
        val model = (ToolCalls.parse(RawToolCall(ToolName.ASK_ROBOT.id, PanelLinkAsk.args(c))) as ParsedCall.Ok).action as Action.AskRobot
        assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.notYet()), PanelLinkAsk.prepare(ctx, model, Lang.EN, 60))
    }

    private fun routed(c: LinkCommand.Ask) =
        (ToolCalls.parse(RawToolCall(ToolName.ASK_ROBOT.id, PanelLinkAsk.args(c), routed = c.kind)) as ParsedCall.Ok).action as Action.AskRobot

    private fun paired(phase: app.heyrobot.core.link.PairingPhase) = app.heyrobot.core.link.PairingView(app.heyrobot.core.link.LinkIds.newId(), phase,
        app.heyrobot.core.link.LinkMode.PRIVATE, 1_789_999_200L, "Samuel", "p-sam", app.heyrobot.core.link.Verified.NO, 0, null,
        app.heyrobot.core.link.LinkLevels.of(app.heyrobot.core.link.LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)

    /** files-1.5-link.md job 3: a routed file ask to someone you're paired with is ask_robot's card with exactly what goes (file.ask, as the page's button sends). */
    @Test fun aRoutedFileAskToSomeonePairedIsReadyWithWhatGoes() {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        PanelLinkAsk.files = true
        val v = paired(app.heyrobot.core.link.PairingPhase.ACTIVE)
        PanelLinkAsk.known = PanelLinkAsk.Known(System.currentTimeMillis(), listOf(v), listOf(app.heyrobot.core.Person("p-sam", "Sam")))
        val ask = app.heyrobot.core.link.LinkAskKind.FILE_ASK
        val p = PanelLinkAsk.prepare(ctx, routed(LinkCommand.Ask("Sam", ask, "the lasagna   recipe", Lang.EN)), Lang.EN, 60)
        assertTrue("$p", p is Prepared.Ready)
        val r = ((p as Prepared.Ready).action as Action.AskRobot).ready!!
        assertEquals(v.id, r.pairing)
        assertEquals(ask, r.kind)
        assertEquals(app.heyrobot.core.link.requests.FileAsk("the lasagna recipe"), r.body)
        // Nothing named: a question back, nothing ready to send.
        val empty = PanelLinkAsk.prepare(ctx, routed(LinkCommand.Ask("Sam", ask, "  ", Lang.EN)), Lang.EN, 60)
        assertEquals(ActionStatus.INVALID, (empty as Prepared.Refused).status)
        // Sending a file by voice (job 2), with Robot Files never set up (no index here): nothing found, not "locked" (review L1).
        val send = PanelLinkAsk.prepare(ctx, routed(LinkCommand.Ask("Sam", app.heyrobot.core.link.LinkAskKind.FILE_SEND, "the receipt", Lang.EN)), Lang.EN, 60)
        assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.fileSendNone("what" to "the receipt")), send)
        // A pairing that isn't active is nobody to ask, as on the person's page (its button shows only for an active one).
        PanelLinkAsk.known = PanelLinkAsk.Known(System.currentTimeMillis(), listOf(paired(app.heyrobot.core.link.PairingPhase.SENT)), listOf(app.heyrobot.core.Person("p-sam", "Sam")))
        assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.notPaired("name" to "Sam")),
            PanelLinkAsk.prepare(ctx, routed(LinkCommand.Ask("Sam", ask, "the recipe", Lang.EN)), Lang.EN, 60))
        // Off: Robot to Robot is off, whatever was read.
        LinkSettingsStore.update(ctx) { it.copy(on = false) }
        assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.linkOff()), PanelLinkAsk.prepare(ctx, routed(LinkCommand.Ask("Sam", ask, "the recipe", Lang.EN)), Lang.EN, 60))
    }

    /** review-files-voice-send M3: a file send needs the switch and Robot Files on; with the switch off the router gives none. */
    @Test fun aFileSendNeedsTheSwitchAndRobotFilesOn() {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        PanelLinkAsk.known = PanelLinkAsk.Known(System.currentTimeMillis(), listOf(paired(app.heyrobot.core.link.PairingPhase.ACTIVE)), listOf(app.heyrobot.core.Person("p-sam", "Sam")))
        val ask = routed(LinkCommand.Ask("Sam", app.heyrobot.core.link.LinkAskKind.FILE_SEND, "the receipt", Lang.EN))
        PanelLinkAsk.files = true
        assertTrue(app.heyrobot.sys.FilesSettingsStore.update(ctx) { it.copy(on = false) })
        try {
            assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.notYet()), PanelLinkAsk.prepare(ctx, ask, Lang.EN, 60))
        } finally {
            app.heyrobot.sys.FilesSettingsStore.update(ctx) { it.copy(on = true) }
        }
        PanelLinkAsk.files = false
        assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.notYet()), PanelLinkAsk.prepare(ctx, ask, Lang.EN, 60))
        assertNull(PanelLinkAsk.route(ctx, "send Sam the dinner receipt"))
        PanelLinkAsk.files = true
        assertEquals(app.heyrobot.core.link.LinkAskKind.FILE_SEND, (PanelLinkAsk.route(ctx, "send Sam the dinner receipt") as LinkCommand.Ask).kind)
    }

    /** review-files-voice-send M2: a card's file goes only while the panel is open; closed since, nothing is offered. */
    private fun panel(open: Boolean) = PanelController::class.java.getDeclaredField("shown").run { isAccessible = true; setBoolean(null, open) }

    /** files-1.5-link.md job 3 (Q113): a file asked for by voice needs Robot Files on, an unlocked phone and the open panel, at its card and its yes. */
    @Test fun aFileAskByVoiceNeedsRobotFilesTheOpenPanelAndAnUnlockedPhone() {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        PanelLinkAsk.files = true
        PanelLinkAsk.known = PanelLinkAsk.Known(System.currentTimeMillis(), listOf(paired(app.heyrobot.core.link.PairingPhase.ACTIVE)), listOf(app.heyrobot.core.Person("p-sam", "Sam")))
        val ask = app.heyrobot.core.link.LinkAskKind.FILE_ASK
        fun prep(who: String = "Sam") = PanelLinkAsk.prepare(ctx, routed(LinkCommand.Ask(who, ask, "the lasagna recipe", Lang.EN)), Lang.EN, 60)
        // Someone not paired: a plain answer, nothing to send.
        assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.notPaired("name" to "Jo")), prep("Jo"))
        // A ride is no file; the French reaches the same ask.
        assertTrue((PanelLinkAsk.route(ctx, "ask Sam for a ride") as? LinkCommand.Ask)?.kind != ask)
        assertEquals(LinkCommand.Ask("Sam", ask, "recette", Lang.FR), PanelLinkAsk.route(ctx, "demande la recette à Sam"))
        // The panel closed at the card: a tap only; at the yes, nothing goes.
        assertFalse(PanelController.shown)
        val closed = (prep() as Prepared.Ready).action as Action.AskRobot
        assertEquals(app.heyrobot.core.AskWhy.FILES, closed.tapOnly)
        val sent = PanelLinkAsk.run(ctx, closed, Lang.EN)
        assertEquals(ActionStatus.FAILED, sent.status)
        assertEquals(LinkStrings.fileAskPanel().en(), sent.detail)
        panel(true)
        try {
            val open = (prep() as Prepared.Ready).action as Action.AskRobot
            assertEquals(null, open.tapOnly)
            // Robot Files off: not yet, at the card and at the yes.
            assertTrue(app.heyrobot.sys.FilesSettingsStore.update(ctx) { it.copy(on = false) })
            try {
                assertEquals(Prepared.Refused(ActionStatus.FAILED, LinkStrings.notYet()), prep())
                assertEquals(LinkStrings.notYet().en(), PanelLinkAsk.run(ctx, open, Lang.EN).detail)
            } finally { app.heyrobot.sys.FilesSettingsStore.update(ctx) { it.copy(on = true) } }
            // Locked: unlock first, at the card and at the yes.
            val kg = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.app.KeyguardManager::class.java))
            kg.setKeyguardLocked(true)
            kg.setIsDeviceLocked(true)
            try {
                assertEquals(ActionStatus.NEEDS_UNLOCK, (prep() as Prepared.Refused).status)
                assertEquals(ActionStatus.NEEDS_UNLOCK, PanelLinkAsk.run(ctx, open, Lang.EN).status)
            } finally { kg.setKeyguardLocked(false); kg.setIsDeviceLocked(false) }
        } finally { panel(false) }
    }

    @Test fun aFileSendWithThePanelClosedSendsNothing() {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        PanelLinkAsk.files = true
        assertFalse(PanelController.shown)
        val shown = app.heyrobot.core.link.FileSendShown("Dinner receipt.jpg", app.heyrobot.core.parse.OutgoingCopy.STRIPPED, null,
            app.heyrobot.core.files.FileKind.RECEIPT, null, emptyList(), app.heyrobot.core.parse.FileType.JPEG)
        val file = app.heyrobot.core.link.FileSendReady(app.heyrobot.core.files.FileId.new(java.security.SecureRandom()), voiceYes = true, shown)
        val card = routed(LinkCommand.Ask("Sam", app.heyrobot.core.link.LinkAskKind.FILE_SEND, "the receipt", Lang.EN)).copy(ready =
            app.heyrobot.core.link.LinkReady("a".repeat(32), app.heyrobot.core.i18n.Phrase.plain("Sam"), app.heyrobot.core.link.LinkAskKind.FILE_SEND,
                app.heyrobot.core.i18n.Phrase.plain("card"), file = file))
        val sent = PanelLinkAsk.run(ctx, card, Lang.EN)
        assertEquals(ActionStatus.FAILED, sent.status)
        assertEquals(LinkStrings.fileSendPanel().en(), sent.detail)
    }
}
