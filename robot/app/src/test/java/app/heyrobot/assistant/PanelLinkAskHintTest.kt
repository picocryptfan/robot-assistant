package app.heyrobot.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// review-files-link-asks L5: with Files over the link on, an everyday request ("get me the time") must not wake :link's file
// code; a file verb counts only beside a file word or kind.
class PanelLinkAskHintTest {
    @Test fun everydayRequestsNeverReachTheFilePath() {
        for (q in listOf("get me the time", "get me the weather", "ask Sam how the trip went", "have a look at my day",
            "give me a minute", "pass me the remote", "send a text to Sam", "share my location with Sam",
            "demande à Sam comment ça va", "donne-moi l'heure")) {
            assertFalse(q, PanelLinkAsk.hinted(q, files = true))
        }
    }

    @Test fun aFileVerbBesideAFileWordStillDoes() {
        for (q in listOf("ask Sam for the dinner receipt", "have Sam's robot send me the lease", "get the PDF from Sam",
            "give Sam the boarding pass", "send Sam the invoice", "demande la facture à Sam", "envoie le reçu à Sam")) {
            assertTrue(q, PanelLinkAsk.hinted(q, files = true))
        }
    }

    @Test fun offOrNotAFileRequestIsAsBefore() {
        assertFalse(PanelLinkAsk.hinted("ask Sam for the dinner receipt", files = false))
        assertTrue(PanelLinkAsk.hinted("is Sam free tonight", files = true))
        assertTrue(PanelLinkAsk.hinted("ask Sam's robot when he's free", files = false))
    }
}
