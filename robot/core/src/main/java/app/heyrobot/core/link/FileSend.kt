package app.heyrobot.core.link

import app.heyrobot.core.files.Drawers
import app.heyrobot.core.files.FileEntry
import app.heyrobot.core.files.FileFind
import app.heyrobot.core.files.FileId
import app.heyrobot.core.files.FileIndex
import app.heyrobot.core.files.FileKind
import app.heyrobot.core.files.FileOut
import app.heyrobot.core.files.FilePeer
import app.heyrobot.core.files.FilesRouter
import app.heyrobot.core.files.OutPlan
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.link.requests.OfferKind
import app.heyrobot.core.parse.FileType

/**
 * What a send by voice's card showed (review-files-voice-send M1): the copy as it goes ([name], [copy], the [fields] that go
 * with it) and what [FileSend.spokenYes] read ([kind], [drawer], [tags], [type]). The yes sends only this.
 */
data class FileSendShown(val name: String, val copy: app.heyrobot.core.parse.OutgoingCopy, val fields: app.heyrobot.core.link.requests.OfferFields?,
    val kind: FileKind, val drawer: String?, val tags: List<String>, val type: FileType)

/** The one file a send by voice offers ([id]), as its card showed it ([shown]), and whether a spoken yes may send it ([voiceYes], [FileSend.spokenYes]). */
class FileSendReady(val id: FileId, val voiceYes: Boolean, val shown: FileSendShown) {
    override fun toString(): String = "FileSendReady($voiceYes)" // l10n: not text (toString for logs and tests)
}

/**
 * files-1.5-link.md job 2: "send Sam the dinner receipt". Files' search finds the file; one match makes the card (exactly
 * what goes: the stripped copy, the fields Robot read), several or none make Robot ask. The send itself is the Files
 * screen's (FilesToRobot), on the card's Send.
 */
object FileSend {
    /** Q113: the kinds a spoken yes may send. IDs, medical files, tax slips, dangerous types and the rest need a tap. */
    val YES_KINDS: Set<FileKind> = setOf(FileKind.RECEIPT, FileKind.BILL, FileKind.TICKET, FileKind.NOTE, FileKind.PHOTO)

    /** Drawers whose files need a tap whatever their kind (a pharmacy receipt in Medical, a receipt kept for taxes). */
    private val TAP_DRAWERS = setOf(Drawers.MEDICAL, Drawers.TAXES)

    /** Names listed when several files match. */
    private const val NAMES = 3

    /** Q113: a spoken yes sends [e] only with the panel open and the phone unlocked, and only for [YES_KINDS] that aren't dangerous. */
    fun spokenYes(e: FileEntry, type: FileType?, panelOpen: Boolean, locked: Boolean): Boolean =
        panelOpen && !locked && e.kind in YES_KINDS && e.drawer !in TAP_DRAWERS && Drawers.TAX_TAG !in e.tags &&
            FilePeer.kindOf(e, type) != OfferKind.DANGEROUS

    sealed class Planned {
        data class Refused(val why: Phrase) : Planned()
        class Ready(val ready: LinkReady) : Planned()
    }

    /**
     * The card for sending what [what] names to [pairing] ([name]: whose Robot), or what Robot says instead. [hidden]: files
     * waiting for a delete's Undo; [type]: a file's type, as Files reads it.
     */
    fun plan(idx: FileIndex, what: String, hidden: Set<FileId>, type: (FileEntry) -> FileType, pairing: String, name: Phrase,
        panelOpen: Boolean, locked: Boolean): Planned {
        val none = Planned.Refused(LinkStrings.fileSendNone("what" to what))
        val q = FilesRouter.sendQuery(what) ?: return none
        val found = FileFind.find(idx, q, hidden)
        val e = FileFind.one(found, q) ?: return if (found.isEmpty()) none else Planned.Refused(LinkStrings.fileSendWhich(found.size.toLong(),
            "names" to found.mapNotNull { it.name.takeIf(String::isNotBlank) }.take(NAMES).joinToString(", ") { "“$it”" })) // l10n: not text (a list's separator and quotes)
        val t = type(e)
        val go = when (val p = FileOut.plan(e, t, stripLocation = true)) {
            is OutPlan.Go -> p
            is OutPlan.AskFirst -> return Planned.Refused(LinkStrings.fileSendFromFiles())
        }
        val shown = shown(e, t, go)
        val summary = LinkCardText.toFileSend(name, go.name, go.copy == app.heyrobot.core.parse.OutgoingCopy.STRIPPED, shown.fields)
        return Planned.Ready(LinkReady(pairing, name, LinkAskKind.FILE_SEND, summary, file = FileSendReady(e.id, spokenYes(e, t, panelOpen, locked), shown)))
    }

    /**
     * review-files-voice-send M1: [e] as it is now (typed [type]) is still the file [ready]'s card showed: the same name, copy
     * and fields go, and the kind, drawer and tags its yes was given for. False (nothing goes) once filing, a move or an edit changed any,
     * or once it was deleted in the panel ([hidden]: files waiting for a delete's Undo, review-fix-files-voice-send F1).
     */
    fun same(ready: FileSendReady, e: FileEntry, type: FileType, hidden: Set<FileId>): Boolean {
        if (e.id != ready.id || e.id in hidden) return false
        val go = FileOut.plan(e, type, stripLocation = true) as? OutPlan.Go ?: return false
        return shown(e, type, go) == ready.shown
    }

    private fun shown(e: FileEntry, type: FileType, go: OutPlan.Go) = FileSendShown(go.name, go.copy, FilePeer.offerFields(e), e.kind, e.drawer, e.tags, type)
}
