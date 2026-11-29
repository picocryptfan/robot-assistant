// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.files

import app.heyrobot.core.files.FileEntry
import app.heyrobot.core.files.FileId
import app.heyrobot.core.files.FileIndex
import app.heyrobot.core.files.FileKind
import app.heyrobot.core.files.FilePeer
import app.heyrobot.core.files.FileSource
import app.heyrobot.core.files.FileState
import app.heyrobot.core.files.IndexLoad
import app.heyrobot.core.files.Provenance
import app.heyrobot.core.link.LinkCapability
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPolicy
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.TransferView
import app.heyrobot.core.link.Verified
import app.heyrobot.core.link.XferState
import app.heyrobot.core.link.requests.FileOffer
import app.heyrobot.core.link.requests.OfferKind
import app.heyrobot.core.link.requests.OfferWhy
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A person's page reads Robot Files behind the Files tab's gate: locked, no file names (review-files-people-drawer 1). */
class PersonFilesPartTest {
    private val sam = app.heyrobot.core.PeopleStore.newId()
    private val v = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE, 1, "", sam, Verified.NO, 0, null,
        LinkCapability.entries.associateWith { LinkPolicy.levels(it).first() }, false, false, 0, "", 0)
    private val e = FileEntry(FileId.new(SecureRandom()), "rent.pdf", FileKind.RECEIPT, FileState.FILED, Provenance(FileSource.SHARE, 1, 1))
    private val index = FilePeer.recordSent(FileIndex(listOf(e)), e.id, v.id, "o1")
    private val xfers = listOf(TransferView(LinkIds.newId(), v.id, true, XferState.SENT,
        FileOffer("o1", "rent.pdf", OfferKind.entries.first(), 1, "0".repeat(64), OfferWhy.OFFER), 0, 50, 0, false))

    @Test fun lockedShowsNoFileNames() {
        var loads = 0
        val load = { loads++; IndexLoad.Loaded(index) }
        val open = PersonFilesPart.files({ false }, load, true, sam, listOf(v)) { xfers }
        assertEquals(listOf("rent.pdf"), open.map { it.name })
        assertEquals(e.id, open[0].entry)
        assertTrue(PersonFilesPart.files({ true }, load, true, sam, listOf(v)) { xfers }.isEmpty())
        assertEquals(1, loads)
        assertTrue(PersonFilesPart.files({ false }, { IndexLoad.Locked }, true, sam, listOf(v)) { xfers }.isEmpty())
    }

    @Test fun filesOffOrNothingTiedReadsNothing() {
        var loads = 0
        val load = { loads++; IndexLoad.Loaded(index) }
        assertTrue(PersonFilesPart.files({ false }, load, false, sam, listOf(v)) { xfers }.isEmpty())
        assertTrue(PersonFilesPart.files({ false }, load, true, app.heyrobot.core.PeopleStore.newId(), listOf(v)) { xfers }.isEmpty())
        assertEquals(0, loads)
    }
}
