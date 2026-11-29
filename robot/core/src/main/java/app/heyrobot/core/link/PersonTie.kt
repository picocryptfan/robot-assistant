// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.files.FileEntry
import app.heyrobot.core.files.FileId
import app.heyrobot.core.files.FilePeer

// files-1.5-link job 4 (Q114): one tap ties a paired Robot to a People entry, from the Robot's page or the person's; Robot
// never guesses or suggests it from names. The tie is the pairing's own "person" (kept with the pairing, on this phone
// only): a Robot has one entry at most, a second tie replaces the first, and unpairing drops it (your unpair removes the
// record; the ENDED note their unpair leaves ties nothing here). A tied person's page lists the files that went between
// you, newest first: names and dates only, nothing in a file is run.

/** One file on a person's page: [out], sent to their Robot; [entry], the file in Robot Files it opens (null: none). [at]: ms. */
data class PersonFile(val name: String, val at: Long, val out: Boolean, val entry: FileId?) {
    override fun toString(): String = "PersonFile($out)" // l10n: not text (toString for logs and tests)
}

object PersonTie {
    /** The newest files a person's page lists. */
    const val MAX = 50

    /** The tie row and the files show only while Robot Files and Robot to Robot are both on. */
    fun shown(filesOn: Boolean, linkOn: Boolean): Boolean = filesOn && linkOn

    /** [personId]'s Robots: the pairings tied to them, an ended one left out. */
    fun tied(personId: String, views: List<PairingView>): List<PairingView> =
        views.filter { it.person == personId && it.phase != PairingPhase.ENDED }

    /** The untie row for [v]: named by the name its Robot gave itself, so two Robots tied to one person aren't two identical rows;
     *  when another of [tied] gave itself the same name (or none), the day each was paired says which is which. */
    fun untieLabel(v: PairingView, tied: List<PairingView> = listOf(v), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): app.heyrobot.core.i18n.Phrase {
        val name = LinkNames.claim(v.claimed)
        val twin = tied.any { it.id != v.id && LinkNames.claim(it.claimed).lowercase() == name.lowercase() }
        if (twin) {
            val day = java.time.Instant.ofEpochSecond(v.created).atZone(zone).toLocalDate()
            return if (name.isEmpty()) app.heyrobot.core.i18n.LinkStrings.untieOn("day" to day)
                else app.heyrobot.core.i18n.LinkStrings.untieNamedOn("robot" to name, "day" to day)
        }
        return if (name.isEmpty()) app.heyrobot.core.i18n.LinkStrings.untie() else app.heyrobot.core.i18n.LinkStrings.untieNamed("robot" to name)
    }

    /** What a People entry offers to tie: each paired Robot tied to no one, oldest pairing first (never matched by name). */
    fun untied(views: List<PairingView>): List<PairingView> =
        views.filter { it.phase == PairingPhase.ACTIVE && it.person == null }.sortedBy { it.created }

    /**
     * The files sent to or received from [personId]'s Robots, newest first: received, the entries in Robot Files that came
     * through a tied pairing ([FilePeer.peerOf]), each opening its entry; sent, the entries a send to them is kept on
     * ([FilePeer.sends]), each opening its entry, shown only once its transfer record says SENT (one still offered or
     * sending, declined, expired or failed isn't "Sent" and is left out). Empty with Files or Robot to Robot off, or nothing tied.
     */
    fun files(personId: String, views: List<PairingView>, entries: List<FileEntry>, transfers: List<TransferView>,
        filesOn: Boolean, linkOn: Boolean, max: Int = MAX): List<PersonFile> {
        if (!shown(filesOn, linkOn)) return emptyList()
        val mine = tied(personId, views).map { it.id }.toSet()
        if (mine.isEmpty()) return emptyList()
        val got = entries.filter { FilePeer.peerOf(it) in mine }.map { PersonFile(it.name, it.from.at, out = false, entry = it.id) }
        val done = transfers.filter { it.out && it.pairing in mine && it.state == XferState.SENT }.associateBy { it.pairing to it.offer.file }
        val sent = entries.flatMap { e ->
            FilePeer.sends(e).mapNotNull { s -> done[s.pairing to s.offer]?.let { PersonFile(e.name, it.at * 1000, out = true, entry = e.id) } }
        }
        return (got + sent).sortedByDescending { it.at }.take(max)
    }
}
