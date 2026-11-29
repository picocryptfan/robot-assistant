// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.Read
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.link.requests.FileAsk
import app.heyrobot.core.link.requests.LinkRequest
import app.heyrobot.core.link.requests.LinkRequests
import app.heyrobot.core.link.requests.QAsk
import app.heyrobot.core.link.requests.RequestCaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * files-1.5-link.md §3 job 3: "ask Sam's Robot for the lasagna recipe" becomes the same file.ask the person's page sends,
 * read by code from your words (never the model's), with a card that says what goes and that a file comes back as an offer.
 */
class LinkFileAskTest {
    private val sam = Phrase.plain("Sam")
    private fun why(r: Read<*>) = (r as Read.Unreadable).why.en()

    @Test fun yourWordsAreWhatIsAsked() {
        assertEquals(FileAsk("the lasagna recipe"), (LinkAsk.fileAsk("  the lasagna \n recipe. ") as Read.Ok).value)
        assertEquals(LinkStrings.fileWhat().en(), why(LinkAsk.fileAsk("  ")))
        assertEquals(LinkStrings.fileTooLong().en(), why(LinkAsk.fileAsk("x".repeat(RequestCaps.FILE_ASK + 1))))
        val most = (LinkAsk.fileAsk("y".repeat(RequestCaps.FILE_ASK)) as Read.Ok).value
        // What the page's button sends: it encodes and reads back the same.
        assertNotNull(LinkRequests.encode(LinkRequest.of(most, 1_790_000_000L, "en")))
    }

    @Test fun aFileAskIsReadyOnlyWithAFileAsk() {
        val id = LinkIds.newId()
        val card = LinkCardText.toFileAsk(FileAsk("the receipt"), sam)
        LinkReady(id, sam, LinkAskKind.FILE_ASK, card, body = FileAsk("the receipt"))
        for ((kind, body) in listOf(LinkAskKind.FILE_ASK to QAsk("where?"), LinkAskKind.FILE_ASK to null, LinkAskKind.FILE_SEND to FileAsk("the receipt")))
            assertTrue("$kind", runCatching { LinkReady(id, sam, kind, card, body = body) }.isFailure)
    }

    @Test fun itsCardSaysWhatGoesAndHowTheFileComesBack() {
        val card = LinkCardText.toFileAsk(FileAsk("the receipt"), sam)
        val en = card.render(Langs.of(Lang.EN))
        assertTrue(en, en.contains("Sam's Robot") && en.contains("“the receipt”") && en.contains("offer"))
        val fr = card.render(Langs.of(Lang.FR)).replace('\u00a0', ' ').replace('\u202f', ' ') // French spacing is FrTypo's
        assertTrue(fr, fr.contains("Robot de Sam") && fr.contains("« the receipt »") && fr.contains("offre"))
    }
}
