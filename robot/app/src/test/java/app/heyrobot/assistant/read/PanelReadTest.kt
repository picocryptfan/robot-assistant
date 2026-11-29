// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.read

import app.heyrobot.assistant.ask.SharedItem
import app.heyrobot.core.ask.SharedKind
import app.heyrobot.core.i18n.HandsFreeStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.parse.FileType
import app.heyrobot.core.parse.ParseRequest
import app.heyrobot.core.read.MemoryReadPlaces
import app.heyrobot.core.read.ReadAction
import app.heyrobot.core.read.ReadCommand
import app.heyrobot.core.read.ReadCursor
import app.heyrobot.core.read.ReadKind
import app.heyrobot.core.read.ReadSession
import app.heyrobot.core.read.ReadSource
import app.heyrobot.core.read.ReadText
import app.heyrobot.core.read.ReadRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Read it to me's share door and Files' text (read-it-to-me-plan.md §1, step 6).
class PanelReadTest {
    /** AskChip's "Read it to me" says its request for you: ReadRouter hears it in both languages as the shared text's reading. */
    @Test fun theShareDoorsButtonIsHeardAsReadingTheSharedText() {
        for (lang in listOf(Lang.EN, Lang.FR)) {
            val said = HandsFreeStrings.readThisAsk().render(Langs(lang, lang, lang))
            assertEquals(said, ReadCommand.Shared, ReadRouter.route(said))
        }
    }

    /** Only a shared text is read: a photo or a voice message's words are not. */
    @Test fun onlyASharedTextIsRead() {
        val text = "The council voted on Tuesday. The new bridge opens in May."
        assertEquals(text, PanelRead.sharedText(SharedItem(SharedKind.TEXT, text)))
        assertNull(PanelRead.sharedText(SharedItem(SharedKind.VOICE, "call me back", seconds = 3)))
        assertNull(PanelRead.sharedText(SharedItem(SharedKind.PHOTO, jpeg = ByteArray(4))))
        assertNull(PanelRead.sharedText(null))
    }

    /** A PDF's text from :files with PAGE_BREAKS is read by page, losing its headers and page numbers; a text file is read as is. */
    @Test fun aPdfsPagesComeApartAtTheFormFeed() {
        val word = listOf("first", "second", "third")
        val pages = (1..3).map { "Lease agreement 2026\nThe tenant pays rent on the ${word[it - 1]} day of the month.\nKeys are returned at the end.\nPage $it of 3" }
        val pdf = PanelRead.fileText(FileType.PDF, pages.joinToString(ParseRequest.PAGE_BREAK.toString()))
        val said = pdf.pieces.joinToString(" ") { it.text }
        assertFalse(said, said.contains("Lease agreement"))
        assertFalse(said, said.contains("Page"))
        assertEquals(3, pdf.pieces.count { it.text.startsWith("The tenant pays rent") })
        val plain = PanelRead.fileText(FileType.TEXT, "Lease agreement 2026\nThe tenant pays rent.")
        assertTrue(plain.pieces.joinToString(" ") { it.text }.contains("Lease agreement"))
    }

    // m26u-1 (fix-cr-14-g): a file cut at ParseLimits' cap (page 10, 64 KiB) is read to its cut and then "That's the end.",
    // since PanelRead drops ParseReply.TEXT_CUT (PanelRead.kt:107-109). On the base these don't compile: fileText takes no
    // cut flag and ReadText carries none.
    private val cutLine = "That's as far as I can read: the file goes on."
    private val en = Langs(Lang.EN, Lang.EN, Lang.EN)
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    // Each page's second line differs in words, not digits: ReadChunker drops an edge line that repeats once digits are
    // masked, and every line of a 4-line page is an edge (main session, 27 Nov: "day $it" made the PDF all headers).
    private val ordinal = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth")
    private val lease = (1..10).joinToString(ParseRequest.PAGE_BREAK.toString()) { "Lease agreement 2026\nThe tenant pays rent on the ${ordinal[it - 1]} day of the month.\nKeys are returned at the end.\nPage $it of 25" }

    /** Reads [t] as a file to its last piece, each spoken whole, and gives what the last one ended with. */
    private fun readToTheEnd(t: ReadText): List<ReadAction> {
        val s = ReadSession(ReadCursor(ReadSource(ReadKind.FILE, "f1"), t, MemoryReadPlaces()))
        var a = s.start(locked = false)
        while (true) {
            val i = a.filterIsInstance<ReadAction.Speak>().lastOrNull()?.index ?: return a
            a = s.pieceEnded(i, whole = true, lockedNow = false)
        }
    }

    private fun lastSaid(a: List<ReadAction>, l: Langs): String = a.filterIsInstance<ReadAction.Say>().last().line().render(l)

    // m26u-1: a 25-page PDF cut after page 10 ends saying the file goes on, never "That's the end." (base: doesn't compile).
    @Test fun aCutPdfEndsSayingTheFileGoesOn() {
        val pdf = PanelRead.fileText(FileType.PDF, lease, cut = true)
        assertTrue(pdf.cut)
        val end = readToTheEnd(pdf)
        assertTrue(ReadAction.End in end)
        assertFalse(ReadAction.Say(HandsFreeStrings.readEnd) in end)
        assertEquals(cutLine, lastSaid(end, en))
    }

    // m26u-1, in French (« lis-moi mon fichier »): a text file cut at 64 KiB says it in French, not « C'est la fin. »
    // (base: doesn't compile).
    @Test fun aCutTextFileSaysSoInFrench() {
        val txt = PanelRead.fileText(FileType.TEXT, "Contrat de location 2026\nLe locataire paie le loyer le premier du mois.\nLes clés sont rendues à la fin.", cut = true)
        assertTrue(txt.cut)
        val said = lastSaid(readToTheEnd(txt), fr)
        assertTrue(said, said.isNotBlank())
        assertFalse(said, said == HandsFreeStrings.readEnd().render(fr))
        assertFalse(said, said == cutLine)
    }

    // m26u-1, the guard: a whole PDF or text file still ends "That's the end." / « C'est la fin. » (base: doesn't compile,
    // for the cut flag; its endings are the base's).
    @Test fun aWholeFileStillEndsWithThatsTheEnd() {
        val pdf = PanelRead.fileText(FileType.PDF, lease)
        val txt = PanelRead.fileText(FileType.TEXT, "Lease agreement 2026\nThe tenant pays rent.")
        assertFalse(pdf.cut)
        assertFalse(txt.cut)
        assertEquals("That's the end.", lastSaid(readToTheEnd(pdf), en))
        // Robot's French says it with a typographic apostrophe: FrTypo turns ' into U+2019 in every French line (on release/1.4
        // too), so the ASCII one could never be said (main session, 27 Nov; the test couldn't run on its base).
        assertEquals("C’est la fin.", lastSaid(readToTheEnd(txt), fr))
    }
}
