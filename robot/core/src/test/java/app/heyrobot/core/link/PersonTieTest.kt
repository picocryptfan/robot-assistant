// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.files.FileEntry
import app.heyrobot.core.files.FileId
import app.heyrobot.core.files.FileKind
import app.heyrobot.core.files.FilePeer
import app.heyrobot.core.files.FileSource
import app.heyrobot.core.files.FileState
import app.heyrobot.core.files.PeerOrigin
import app.heyrobot.core.files.Provenance
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.link.requests.FileOffer
import app.heyrobot.core.link.requests.OfferKind
import app.heyrobot.core.link.requests.OfferWhy
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonTieTest {
    private val sam = app.heyrobot.core.PeopleStore.newId()
    private val mom = app.heyrobot.core.PeopleStore.newId()

    private fun view(id: String = LinkIds.newId(), person: String?, phase: PairingPhase = PairingPhase.ACTIVE, created: Long = 1) =
        PairingView(id, phase, LinkMode.PRIVATE, created, "", person, Verified.NO, 0, null, LinkCapability.entries.associateWith { LinkPolicy.levels(it).first() }, false, false, 0, "", 0)

    private fun got(pairing: String, name: String, atMs: Long, source: FileSource = FileSource.ROBOT) =
        FileEntry(FileId.new(SecureRandom()), name, FileKind.RECEIPT, FileState.FILED, Provenance(source, atMs, 1),
            extra = FilePeer.extra(PeerOrigin(pairing, 0, "offer")))

    private fun sent(pairing: String, name: String, atS: Long, state: XferState = XferState.OFFERED, out: Boolean = true, offer: String = LinkIds.newId()) =
        TransferView(LinkIds.newId(), pairing, out, state, FileOffer(offer, name, OfferKind.entries.first(), 1, "0".repeat(64), OfferWhy.OFFER),
            0, atS, 0, false)

    @Test fun tieAndUntie() {
        val v = view(person = null)
        assertEquals(listOf(v.id), PersonTie.untied(listOf(v)).map { it.id })
        assertTrue(PersonTie.tied(sam, listOf(v)).isEmpty())
        val tiedV = view(v.id, person = sam) // :link's SET_PERSON, one tap
        assertEquals(listOf(v.id), PersonTie.tied(sam, listOf(tiedV)).map { it.id })
        assertTrue(PersonTie.untied(listOf(tiedV)).isEmpty())
        val untiedV = view(v.id, person = null) // untie: SET_PERSON with no one
        assertTrue(PersonTie.tied(sam, listOf(untiedV)).isEmpty())
        assertEquals(listOf(v.id), PersonTie.untied(listOf(untiedV)).map { it.id })
    }

    @Test fun aSecondTieReplacesTheFirst() {
        val v = view(person = sam)
        val again = view(v.id, person = mom) // the pairing holds one person
        assertTrue(PersonTie.tied(sam, listOf(again)).isEmpty())
        assertEquals(listOf(v.id), PersonTie.tied(mom, listOf(again)).map { it.id })
    }

    @Test fun unpairDropsTheTie() {
        val v = view(person = sam)
        val e = got(v.id, "a.pdf", 5_000)
        // Your unpair removes the record; theirs leaves an ENDED note: neither ties anyone, and no files show.
        assertTrue(PersonTie.tied(sam, emptyList()).isEmpty())
        val ended = view(v.id, person = sam, phase = PairingPhase.ENDED)
        assertTrue(PersonTie.tied(sam, listOf(ended)).isEmpty())
        assertTrue(PersonTie.untied(listOf(ended)).isEmpty())
        assertTrue(PersonTie.files(sam, listOf(ended), listOf(e), listOf(sent(v.id, "b.pdf", 9)), true, true).isEmpty())
    }

    @Test fun untiedNeverPicksByName() {
        val a = view(person = null, created = 20)
        val b = view(person = null, created = 10)
        val other = view(person = mom)
        assertEquals(listOf(b.id, a.id), PersonTie.untied(listOf(a, other, b)).map { it.id })
    }

    @Test fun drawerBothWaysNewestFirstOtherRobotsLeftOut() {
        val v = view(person = sam)
        val w = view(person = mom)
        val entries = listOf(got(v.id, "old.pdf", 1_000), got(v.id, "new.pdf", 30_000), got(w.id, "moms.pdf", 40_000),
            got(v.id, "mine.pdf", 50_000, source = FileSource.SHARE))
        // Sent: the entries Robot Files sent (each send kept on its entry), shown only once the transfer finished (SENT).
        val states = listOf(XferState.SENT, XferState.FAILED, XferState.DECLINED, XferState.EXPIRED, XferState.OFFERED, XferState.SENDING)
        val outs = states.mapIndexed { i, st -> mine("out-$i.pdf") to sent(v.id, "copy-$i.pdf", 20L + i, st) }
        val index = outs.fold(app.heyrobot.core.files.FileIndex(entries + outs.map { it.first })) { x, (e, t) -> FilePeer.recordSent(x, e.id, v.id, t.offer.file) }
        val toMom = sent(w.id, "to-mom.pdf", 35, XferState.SENT)
        val all = FilePeer.recordSent(index, entries[3].id, w.id, toMom.offer.file)
        val xfers = outs.map { it.second } + listOf(toMom, sent(v.id, "offer-in.pdf", 45, XferState.SENT, out = false))
        val list = PersonTie.files(sam, listOf(v, w), all.entries, xfers, filesOn = true, linkOn = true)
        assertEquals(listOf("new.pdf", "out-0.pdf", "old.pdf"), list.map { it.name })
        assertEquals(listOf(false, true, false), list.map { it.out })
        assertEquals(entries[1].id, list[0].entry)
        assertEquals(outs[0].first.id, list[1].entry)
        assertEquals(20_000L, list[1].at)
        // A transfer record with no entry kept for it (a send not from Robot Files) isn't listed: nothing to open.
        assertTrue(PersonTie.files(sam, listOf(v), entries, listOf(sent(v.id, "loose.pdf", 60, XferState.SENT)), true, true).none { it.out })
    }

    private fun mine(name: String) = FileEntry(FileId.new(SecureRandom()), name, FileKind.RECEIPT, FileState.FILED, Provenance(FileSource.SHARE, 1, 1))

    @Test fun aSendIsKeptOnItsEntryThroughTheIndex() {
        val e = mine("rent.pdf")
        var x = app.heyrobot.core.files.FileIndex(listOf(e))
        x = FilePeer.recordSent(x, e.id, "p1", "o1")
        x = FilePeer.recordSent(x, e.id, "p2", null)
        assertEquals(x, FilePeer.recordSent(x, FileId.new(SecureRandom()), "p3", "o3"))
        val back = (app.heyrobot.core.files.FileIndexCodec.decode(app.heyrobot.core.files.FileIndexCodec.encode(x)) as app.heyrobot.core.files.IndexParse.Ok).index
        assertEquals(listOf(FilePeer.Send("p1", "o1"), FilePeer.Send("p2", null)), FilePeer.sends(back.entries[0]))
        repeat(FilePeer.MAX_SENDS + 5) { x = FilePeer.recordSent(x, e.id, "p$it", "o$it") }
        assertEquals(FilePeer.MAX_SENDS, FilePeer.sends(x.entries[0]).size)
        assertEquals("o${FilePeer.MAX_SENDS + 4}", FilePeer.sends(x.entries[0]).last().offer)
    }

    @Test fun nothingTiedNoSection() {
        val v = view(person = null)
        assertTrue(PersonTie.files(sam, listOf(v), listOf(got(v.id, "a.pdf", 1)), emptyList(), true, true).isEmpty())
    }

    @Test fun filesOffOrLinkOffShowsNothing() {
        val v = view(person = sam)
        val e = listOf(got(v.id, "a.pdf", 1))
        assertEquals(1, PersonTie.files(sam, listOf(v), e, emptyList(), filesOn = true, linkOn = true).size)
        assertTrue(PersonTie.files(sam, listOf(v), e, emptyList(), filesOn = false, linkOn = true).isEmpty())
        assertTrue(PersonTie.files(sam, listOf(v), e, emptyList(), filesOn = true, linkOn = false).isEmpty())
        assertTrue(!PersonTie.shown(filesOn = false, linkOn = true))
        assertTrue(!PersonTie.shown(filesOn = true, linkOn = false))
    }

    @Test fun french() {
        val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
        val en = Langs(Lang.EN, Lang.EN, Lang.EN)
        assertEquals("Lier son Robot", LinkStrings.tieTitle().render(fr))
        assertEquals("Tie their Robot", LinkStrings.tieTitle().render(en))
        assertEquals("Délier ce Robot", LinkStrings.untie().render(fr))
        assertEquals("Un Robot sans nom", LinkStrings.tieNoName().render(fr))
        val day = java.time.LocalDate.of(2026, 11, 13)
        assertTrue(LinkStrings.fileSentOn("day" to day).render(fr).startsWith("Envoyé le "))
        assertTrue(LinkStrings.fileGotOn("day" to day).render(fr).startsWith("Reçu le "))
    }

    // lows-sweep-dev14 (review-files-people-drawer): two Robots tied to one person give two rows that say which is which.
    @Test fun eachUntieRowNamesItsRobot() {
        fun v(claim: String) = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE, 1_789_999_200L, claim, "p-1", Verified.NO, 0, null,
            LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)
        val a = PersonTie.untieLabel(v("Sam")).en()
        val b = PersonTie.untieLabel(v("Sam work")).en()
        org.junit.Assert.assertNotEquals(a, b)
        org.junit.Assert.assertEquals("Untie Sam", a)
        org.junit.Assert.assertEquals(app.heyrobot.core.i18n.LinkStrings.untie().en(), PersonTie.untieLabel(v("")).en())
    }

    // lows-sweep-dev14-b (review Low): two Robots that gave themselves one name (or none): the day each was paired tells the rows apart.
    @Test fun twoRobotsWithOneNameSayWhenEachWasPaired() {
        fun v(claim: String, created: Long) = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE, created, claim, "p-1", Verified.NO, 0, null,
            LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)
        val utc = java.time.ZoneOffset.UTC
        val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
        val a = v("Sam", 1_789_999_200L)
        val b = v("sam", 1_789_999_200L + 40 * 86_400L)
        val la = PersonTie.untieLabel(a, listOf(a, b), utc).en()
        val lb = PersonTie.untieLabel(b, listOf(a, b), utc).en()
        org.junit.Assert.assertNotEquals(la, lb)
        assertTrue(la, la.startsWith("Untie Sam, paired "))
        assertTrue(PersonTie.untieLabel(a, listOf(a, b), utc).render(fr).startsWith("D\u00e9lier Sam, jumel\u00e9 le "))
        org.junit.Assert.assertEquals("Untie Sam", PersonTie.untieLabel(a, listOf(a), utc).en())
        val n1 = v("", 1_789_999_200L)
        val n2 = v("", 1_789_999_200L + 40 * 86_400L)
        org.junit.Assert.assertNotEquals(PersonTie.untieLabel(n1, listOf(n1, n2), utc).en(), PersonTie.untieLabel(n2, listOf(n1, n2), utc).en())
        assertTrue(PersonTie.untieLabel(n1, listOf(n1, n2), utc).en().startsWith("Untie this Robot, paired "))
    }
}
