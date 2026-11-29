package app.heyrobot.core.link

import app.heyrobot.core.Action
import app.heyrobot.core.AskWhy
import app.heyrobot.core.files.Drawers
import app.heyrobot.core.files.FieldBy
import app.heyrobot.core.files.FileEntry
import app.heyrobot.core.files.FileField
import app.heyrobot.core.files.FileId
import app.heyrobot.core.files.FileIndex
import app.heyrobot.core.files.FileKind
import app.heyrobot.core.files.FileSource
import app.heyrobot.core.files.FileState
import app.heyrobot.core.files.Provenance
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.parse.FileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.SecureRandom
import java.time.ZoneId
import java.time.ZonedDateTime

/** files-1.5-link.md job 2: "send Sam the dinner receipt" by voice, its card and when a spoken yes may send it (Q113). */
class FileSendTest {
    private val pairing = "a".repeat(32)
    private val sam = Phrase.plain("Sam")
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)

    private fun entry(name: String, kind: FileKind, drawer: String? = null, tags: List<String> = emptyList(), vararg f: Pair<String, String>) =
        FileEntry(FileId.new(SecureRandom()), name, kind, FileState.FILED, Provenance(FileSource.SHARE, 1, 1), drawer = drawer, tags = tags,
            fields = f.associate { (k, v) -> k to FileField(v, FieldBy.READ) })

    private fun type(e: FileEntry) = if (e.name.endsWith(".pdf")) FileType.PDF else FileType.JPEG

    private fun plan(idx: FileIndex, what: String, panelOpen: Boolean = true, locked: Boolean = false) =
        FileSend.plan(idx, what, emptySet(), ::type, pairing, sam, panelOpen, locked)

    @Test fun aSpokenYesSendsOnlyReceiptsBillsTicketsNotesAndPhotos() {
        for (k in listOf(FileKind.RECEIPT, FileKind.BILL, FileKind.TICKET, FileKind.NOTE, FileKind.PHOTO))
            assertTrue("$k", FileSend.spokenYes(entry("a.jpg", k), FileType.JPEG, panelOpen = true, locked = false))
        for (k in FileKind.entries - FileSend.YES_KINDS)
            assertFalse("$k", FileSend.spokenYes(entry("a.jpg", k), FileType.JPEG, panelOpen = true, locked = false))
        // A receipt kept in Medical or for taxes, and a "receipt" that is an app or a script, need a tap.
        assertFalse(FileSend.spokenYes(entry("a.jpg", FileKind.RECEIPT, drawer = Drawers.MEDICAL), FileType.JPEG, true, false))
        assertFalse(FileSend.spokenYes(entry("a.jpg", FileKind.RECEIPT, drawer = Drawers.TAXES), FileType.JPEG, true, false))
        assertFalse(FileSend.spokenYes(entry("a.jpg", FileKind.RECEIPT, tags = listOf(Drawers.TAX_TAG)), FileType.JPEG, true, false))
        val dangerous = FileType.entries.first { it.group == app.heyrobot.core.parse.FileGroup.DANGEROUS }
        assertFalse(FileSend.spokenYes(entry("a.apk", FileKind.RECEIPT), dangerous, true, false))
    }

    @Test fun lockedOrPanelClosedATapIsNeeded() {
        val receipt = entry("a.jpg", FileKind.RECEIPT)
        assertFalse(FileSend.spokenYes(receipt, FileType.JPEG, panelOpen = true, locked = true))
        assertFalse(FileSend.spokenYes(receipt, FileType.JPEG, panelOpen = false, locked = false))
        val idx = FileIndex(listOf(entry("Dinner receipt.jpg", FileKind.RECEIPT, f = arrayOf("merchant" to "Bella's Bistro"))))
        for ((open, locked) in listOf(false to false, true to true)) {
            val r = (plan(idx, "dinner receipt", open, locked) as FileSend.Planned.Ready).ready
            assertFalse(r.file!!.voiceYes)
            assertEquals(AskWhy.FILES, Action.AskRobot("Sam", "", "dinner receipt", ready = r, routed = LinkAskKind.FILE_SEND).tapOnly)
        }
    }

    @Test fun oneMatchMakesTheCardWithExactlyWhatGoes() {
        val e = entry("Dinner receipt.jpg", FileKind.RECEIPT, f = arrayOf("merchant" to "Bella's Bistro", "date" to "2026-11-02", "total" to "54.20", "currency" to "CAD"))
        val idx = FileIndex(listOf(e, entry("Lease.pdf", FileKind.DOCUMENT)))
        val r = (plan(idx, "dinner receipt") as FileSend.Planned.Ready).ready
        assertEquals(LinkAskKind.FILE_SEND, r.kind)
        assertEquals(e.id, r.file!!.id)
        assertTrue(r.file!!.voiceYes)
        assertNull(Action.AskRobot("Sam", "", "dinner receipt", ready = r, routed = LinkAskKind.FILE_SEND).tapOnly)
        val card = r.summary.en()
        assertTrue(card, card.startsWith("To Sam's Robot: “Dinner receipt.jpg”, a copy without its location. What Robot read goes with it: Bella's Bistro, 2026-11-02, 54.20 CAD"))
        // A document goes as it is, and its card says so; a document's yes is a tap.
        val doc = (plan(idx, "lease") as FileSend.Planned.Ready).ready
        assertTrue(doc.summary.en(), doc.summary.en().contains("the file as it is. Nothing Robot read goes with it."))
        assertEquals(AskWhy.FILES, Action.AskRobot("Sam", "", "lease", ready = doc, routed = LinkAskKind.FILE_SEND).tapOnly)
    }

    @Test fun twoMatchesAskWhichAndNoneSaysSo() {
        val idx = FileIndex(listOf(entry("Dinner receipt Bella.jpg", FileKind.RECEIPT), entry("Dinner receipt Luigi.jpg", FileKind.RECEIPT)))
        val two = plan(idx, "dinner receipt") as FileSend.Planned.Refused
        assertTrue(two.why.en(), two.why.en().startsWith("2 files match: “Dinner receipt"))
        assertTrue(two.why.en(), two.why.en().endsWith("Which one? Say it again with its name, or send it from Files."))
        assertEquals(FileSend.Planned.Refused(LinkStrings.fileSendNone("what" to "warranty")), plan(idx, "warranty"))
        assertEquals(FileSend.Planned.Refused(LinkStrings.fileSendNone("what" to "lease")), plan(FileIndex(), "lease"))
    }

    @Test fun inFrench() {
        val idx = FileIndex(listOf(entry("Reçu du souper.jpg", FileKind.RECEIPT, f = arrayOf("merchant" to "Chez Bella")),
            entry("Reçu Luigi.jpg", FileKind.RECEIPT), entry("Reçu Mario.jpg", FileKind.RECEIPT)))
        val card = (plan(idx, "reçu du souper") as FileSend.Planned.Ready).ready.summary.render(fr)
        assertTrue(card, card.contains("Sam") && card.contains("une copie sans son emplacement. Ce que Robot a lu part avec") && card.contains("Chez Bella"))
        val which = (plan(idx, "reçu") as FileSend.Planned.Refused).why.render(fr)
        assertTrue(which, which.startsWith("3 fichiers correspondent") && which.contains("Lequel") && which.contains("les Fichiers"))
        assertTrue(LinkStrings.fileSendNone("what" to "bail").render(fr).contains("tes fichiers"))
    }

    @Test fun aFileSendIsNeverReadyWithoutItsFileAndAnyOtherAskKeepsItsYes() {
        assertThrows(IllegalArgumentException::class.java) { LinkReady(pairing, sam, LinkAskKind.FILE_SEND, sam) }
        // Routed with no card yet, or picked some other way: a tap.
        assertEquals(AskWhy.FILES, Action.AskRobot("Sam", "", "receipt", routed = LinkAskKind.FILE_SEND).tapOnly)
        assertNull(Action.AskRobot("Sam", "question", "how are you").tapOnly)
    }

    @Test fun anUnpairedNameSendsNothing() {
        val now = ZonedDateTime.of(2026, 11, 13, 12, 0, 0, 0, ZoneId.of("America/Halifax"))
        // Their Robot named and not paired: Robot says so (LinkRouter.notPairedWords), nothing goes. A name alone that isn't
        // paired isn't a Robot send at all (job 1's rule): the words go on to the other routers, and no file kind is reachable there.
        assertTrue(LinkRouter.named("send Jo's robot the invoice", now, files = true) is LinkCommand.NotPaired)
        assertNull(LinkRouter.route("send Sam the dinner receipt", now, files = true) { false })
        assertNull(LinkAskKind.of(LinkAskKind.FILE_SEND.wire))
        assertTrue(LinkRouter.route("send Sam the dinner receipt", now, files = true) { true }.let { it is LinkCommand.Ask && it.kind == LinkAskKind.FILE_SEND })
    }

    /** review-files-voice-send M1: the yes sends only what the card showed; filed, moved or edited since, nothing goes. */
    @Test fun aFileChangedSinceItsCardIsNotTheOneTheYesSends() {
        val e = entry("Dinner receipt.jpg", FileKind.RECEIPT, f = arrayOf("merchant" to "Bella's Bistro"))
        val ready = (plan(FileIndex(listOf(e)), "dinner receipt") as FileSend.Planned.Ready).ready.file!!
        assertTrue(FileSend.same(ready, e, type(e), emptySet()))
        for (now in listOf(e.copy(kind = FileKind.MEDICAL), e.copy(drawer = Drawers.TAXES), e.copy(tags = listOf(Drawers.TAX_TAG)),
            e.copy(fields = e.fields + ("total" to FileField("42.50", FieldBy.READ)) + ("currency" to FileField("CAD", FieldBy.READ))), e.copy(fields = mapOf("merchant" to FileField("Luigi's", FieldBy.READ))),
            e.copy(name = "Dinner receipt Bella.jpg"))) assertFalse("$now", FileSend.same(ready, now, type(now), emptySet()))
        assertFalse(FileSend.same(ready, e, FileType.PDF, emptySet()))
        assertFalse(FileSend.same(ready, entry("Dinner receipt.jpg", FileKind.RECEIPT, f = arrayOf("merchant" to "Bella's Bistro")), FileType.JPEG, emptySet()))
        // review-fix-files-voice-send F1: deleted in the panel since its card (waiting for its Undo), nothing goes.
        assertFalse(FileSend.same(ready, e, type(e), setOf(e.id)))
    }
}
