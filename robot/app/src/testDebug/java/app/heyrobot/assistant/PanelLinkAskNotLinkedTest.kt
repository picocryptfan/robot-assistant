// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.app.KeyguardManager
import android.content.Context
import app.heyrobot.core.Person
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import app.heyrobot.sys.LinkSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * polish-r2r-3 P-3.2 (polish-r2r-findings.md): Alex paired with Sam's Robot but skipped "Who is this" (or later deleted Sam
 * from People). Asking by voice must say their Robot calls itself "Sam" but isn't linked to anyone in People, pointing to
 * Settings › Robot to Robot, never "You're not paired": Settings shows it paired. On the base every row below except the
 * guards gets LinkStrings.notPaired, because LinkPeople.all drops a pairing with no person in People.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class PanelLinkAskNotLinkedTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private val bob = Person("p-bob", "Bob")

    private val enQ = "ask Sam's robot when Sam is free Friday"
    private val frQ = "demande au robot de Sam s'il est libre vendredi"

    // The words the fix adds (EN from the findings' Change 3; FR in tu). Quotes as Settings › Robot to Robot shows the claim.
    private val enClaim = "A Robot you paired with says they're “Sam”, but it isn't linked to anyone in People yet. " +
        "Open it in Settings › Robot to Robot and choose who it is."
    private val frClaim = "Un Robot jumelé se présente comme « Sam », mais il n’est encore lié à personne " +
        "dans Personnes. Ouvre-le dans Réglages › Robot à Robot et choisis qui c’est."
    private val enAny = "A Robot you paired with isn't linked to anyone in People yet. Open it in Settings › Robot to Robot and choose who it is."
    private val frAny = "Un Robot jumelé n’est encore lié à personne dans Personnes. " +
        "Ouvre-le dans Réglages › Robot à Robot et choisis qui c’est."

    private fun pairing(claimed: String, person: String?) = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE,
        1_789_999_200L, claimed, person, Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)

    private fun known(views: List<PairingView>, people: List<Person>): PanelLinkAsk.Known {
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        return PanelLinkAsk.Known(System.currentTimeMillis(), views, people).also { PanelLinkAsk.known = it }
    }

    /** Alex's words through the panel's route, then what the panel says to them. */
    private fun said(q: String, lang: Lang): Phrase {
        val c = PanelLinkAsk.route(ctx, q)
        assertEquals(q, LinkCommand.NotPaired("Sam", lang), c)
        return PanelLinkAsk.notPaired(ctx, c as LinkCommand.NotPaired)
    }

    @Before fun clean() { PanelLinkAsk.forget() }

    @After fun off() {
        shadowOf(ctx.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
        LinkSettingsStore.update(ctx) { it.copy(on = false) }
        PanelLinkAsk.forget()
    }

    /** Path 1, nobody linked, "Who is this" skipped. Base: "You're not paired with Sam's Robot. Pair in Settings › Robot to Robot." */
    @Test fun aSkippedWhoSaysTheirRobotIsSamNotLinked() {
        known(listOf(pairing("Sam", null)), emptyList())
        assertEquals(enClaim, said(enQ, Lang.EN).en())
        assertEquals(frClaim, said(frQ, Lang.FR).render(fr))
    }

    /** Sam's People entry deleted after the pairing: the same line. Base: notPaired (personOf finds nobody). */
    @Test fun aDeletedPeopleEntrySaysTheSame() {
        known(listOf(pairing("Sam", "p-sam")), emptyList())
        assertEquals(enClaim, said(enQ, Lang.EN).en())
        assertEquals(frClaim, said(frQ, Lang.FR).render(fr))
    }

    /** Path 2, Bob linked: the ask reaches ask_robot's card, whose refusal is nobody(). Base: notPaired, so the reply changed with Bob. */
    @Test fun withSomeoneElseLinkedTheReplyIsTheSame() {
        val k = known(listOf(pairing("Bob", bob.id), pairing("Sam", null)), listOf(bob))
        assertEquals(enClaim, PanelLinkAsk.nobody("Sam", k).en())
        assertEquals(frClaim, PanelLinkAsk.nobody("Sam", k).render(fr))
        val gone = known(listOf(pairing("Bob", bob.id), pairing("Sam", "p-sam")), listOf(bob))
        assertEquals(enClaim, PanelLinkAsk.nobody("Sam", gone).en())
        assertEquals(frClaim, PanelLinkAsk.nobody("Sam", gone).render(fr))
    }

    /** No claim matches "Sam" but a pairing is unlinked: a line naming no one. Base: notPaired. */
    @Test fun anUnlinkedPairingByAnotherNameNamesNoOne() {
        known(listOf(pairing("Bob", null)), emptyList())
        assertEquals(enAny, said(enQ, Lang.EN).en())
        assertEquals(frAny, said(frQ, Lang.FR).render(fr))
    }

    /** A claim in look-alike letters (Cyrillic "Ѕam") is not Sam: the line naming no one, never the claim. Base: notPaired. */
    @Test fun aLookAlikeClaimMatchesNothing() {
        known(listOf(pairing("Ѕam", null)), emptyList())
        assertEquals(enAny, said(enQ, Lang.EN).en())
        assertEquals(frAny, said(frQ, Lang.FR).render(fr))
    }

    /** Guard (passes on the base): nothing unlinked keeps today's line. */
    @Test fun noUnlinkedPairingKeepsNotPaired() {
        known(emptyList(), emptyList())
        assertEquals(LinkStrings.notPaired("name" to "Sam").en(), said(enQ, Lang.EN).en())
        assertEquals(LinkStrings.notPaired("name" to "Sam").render(fr), said(frQ, Lang.FR).render(fr))
    }

    /** Guard (passes on the base): Robot to Robot off keeps notPairedOff; the new lines never stand in for it. */
    @Test fun offKeepsNotPairedOff() {
        known(listOf(pairing("Sam", null)), emptyList())
        LinkSettingsStore.update(ctx) { it.copy(on = false) }
        assertEquals(LinkStrings.notPairedOff("name" to "Sam").en(), said(enQ, Lang.EN).en())
    }

    /** Guard (passes on the base): locked, the words are ordinary talk; nothing says a Robot calls itself Sam, nothing goes. */
    @Test fun lockedSaysNothingAboutTheClaim() {
        known(listOf(pairing("Sam", null)), emptyList())
        shadowOf(ctx.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        assertNull(PanelLinkAsk.route(ctx, enQ))
        assertNull(PanelLinkAsk.route(ctx, frQ))
    }
}
