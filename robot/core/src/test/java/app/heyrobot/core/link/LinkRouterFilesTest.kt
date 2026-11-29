// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.ConversationRouter
import app.heyrobot.core.HelperName
import app.heyrobot.core.HelperRouter
import app.heyrobot.core.RoutineRouter
import app.heyrobot.core.feedback.FeedbackRouter
import app.heyrobot.core.files.FilesRouter
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.lock.LockRouter
import app.heyrobot.core.messages.MessagesRouter
import app.heyrobot.core.skills.SkillFixtures
import app.heyrobot.core.skills.SkillRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

/**
 * files-1.5-link.md §3 job 1: "send someone a file" (FILE_SEND) and "ask someone's Robot for a file" (FILE_ASK) read into
 * (person, what) in English and Québec French, only when the words name a kind of file; texting, notes, reminders and a file
 * word inside a longer request stay out. Off by default: until the panel can send a file the words are what they were.
 */
class LinkRouterFilesTest {
    private val now = ZonedDateTime.parse("2026-11-12T10:00:00-04:00[America/Halifax]")
    private val pairedNames = setOf("sam", "mom", "marie-ève", "uncle bob")
    private fun r(t: String, files: Boolean = true) = LinkRouter.route(t, now, files) { it.lowercase() in pairedNames }

    private fun send(who: String, what: String, lang: Lang = Lang.EN) = LinkCommand.Ask(who, LinkAskKind.FILE_SEND, what, lang)
    private fun fetch(who: String, what: String, lang: Lang = Lang.EN) = LinkCommand.Ask(who, LinkAskKind.FILE_ASK, what, lang)

    @Test fun sendingAFileInEnglish() {
        assertEquals(send("Sam", "dinner receipt"), r("send Sam the dinner receipt"))
        assertEquals(send("Sam", "dinner receipt"), r("Hey Robot, please send Sam the dinner receipt."))
        assertEquals(send("Mom", "lease"), r("share the lease with Mom"))
        assertEquals(send("Uncle Bob", "concert tickets"), r("send the concert tickets to Uncle Bob"))
        assertEquals(send("Sam", "hydro bill PDF"), r("forward Sam my hydro bill PDF"))
        // Their Robot named: read even when you aren't paired (the panel says so, as for a question).
        assertEquals(send("Jo", "invoice"), r("send Jo's robot the invoice"))
        assertEquals(send("Jo", "PDF"), r("send the PDF to Jo's robot"))
    }

    @Test fun sendingAFileInQuebecFrench() {
        assertEquals(send("Sam", "reçu du souper", Lang.FR), r("envoie à Sam le reçu du souper"))
        assertEquals(send("Mom", "facture d'Hydro", Lang.FR), r("envoie la facture d'Hydro à Mom"))
        assertEquals(send("Marie-Ève", "bail", Lang.FR), r("partage le bail avec Marie-Ève"))
        assertEquals(send("Jo", "billet", Lang.FR), r("envoie au robot de Jo le billet"))
        assertEquals(send("Jo", "contrat", Lang.FR), r("envoie le contrat au robot de Jo"))
    }

    @Test fun askingForAFileInEnglish() {
        assertEquals(fetch("Mom", "lasagna recipe"), r("ask Mom's robot for the lasagna recipe"))
        assertEquals(fetch("Sam", "hotel receipt"), r("ask Sam to send me the hotel receipt"))
        assertEquals(fetch("Uncle Bob", "warranty"), r("get the warranty from Uncle Bob"))
        assertEquals(fetch("Jo", "itinerary"), r("have Jo's robot send me the itinerary"))
        assertEquals(fetch("Jo", "boarding pass"), r("get the boarding pass from Jo's robot"))
    }

    @Test fun askingForAFileInQuebecFrench() {
        assertEquals(fetch("Mom", "recette de lasagne", Lang.FR), r("demande au robot de Mom la recette de lasagne"))
        assertEquals(fetch("Sam", "reçu", Lang.FR), r("demande à Sam de m'envoyer le reçu"))
        assertEquals(fetch("Jo", "facture", Lang.FR), r("demande la facture au robot de Jo"))
        assertEquals(fetch("Mom", "ordonnance", Lang.FR), r("demande l'ordonnance à Mom"))
    }

    /** With the panel not ready, the words are what they were: "not yet" for their Robot, nothing for a paired name. */
    @Test fun offByDefault() {
        assertEquals(LinkCommand.NotYet("Mom", Lang.EN), r("ask Mom's robot for the lasagna recipe", files = false))
        assertEquals(LinkCommand.NotYet("Mom", Lang.FR), r("demande au robot de Mom la recette de lasagne", files = false))
        assertNull(r("send Sam the dinner receipt", files = false))
        assertNull(r("envoie à Sam le reçu du souper", files = false))
    }

    /** Texting, everyday asks, notes and reminders that name a file, and a file word inside a longer request. */
    @Test fun misfires() {
        for (t in listOf(
            "send Sam a text", "send a message to Mom", "ask Sam how she is", "envoie un texto à Sam", "give Sam a call",
            "ask Sam for a ride", "send Sam the photos", "send Sam my love", "send Mom an email", "envoie un courriel à Mom",
            "demande à Sam comment elle va", "remind me to send Sam the receipt", "take a note to send Sam the receipt",
            "note: send Mom the recipe", "add a note send Sam the invoice", "rappelle-moi d'envoyer le reçu à Sam",
            "prends en note d'envoyer la facture à Mom", "file this receipt", "find the receipt from Sam",
            "send Sam a text saying the receipt is in the car", "send Sam a message about the recipe",
            "send Sam the receipt and tell him I'm late", "send Sam a reminder about the invoice",
            "send Sam the link to the recipe", "envoie un texto à Sam pour dire que le reçu est là",
            "envoie à Sam un message à propos de la facture", "demande à Sam s'il a la recette",
        )) assertNull(t, r(t))
        // Another kind keeps its words.
        assertEquals(LinkAskKind.REMINDER, (r("remind Sam to bring the receipt") as LinkCommand.Ask).kind)
        assertEquals(LinkAskKind.CONTACT, (r("send Sam the contact card for Dr Lee") as LinkCommand.Ask).kind)
        assertEquals(LinkAskKind.QUESTION, (r("ask Sam's robot where the receipt is") as LinkCommand.Ask).kind)
        assertEquals(LinkAskKind.REMINDER, (r("rappelle à Mom d'apporter la facture") as LinkCommand.Ask).kind)
    }

    /** The routers before it in the panel's order leave these alone, so they reach it once the panel reads them. */
    @Test fun theRoutersBeforeItLeaveThemAlone() {
        for (t in listOf("send Sam the dinner receipt", "share the lease with Mom", "send the concert tickets to Uncle Bob",
            "ask Mom's robot for the lasagna recipe", "ask Sam to send me the hotel receipt", "get the warranty from Uncle Bob",
            "envoie à Sam le reçu du souper", "envoie la facture d'Hydro à Mom", "demande au robot de Mom la recette de lasagne",
            "demande à Sam de m'envoyer le reçu")) {
            assertTrue(t, r(t) != null)
            assertNull(t, MessagesRouter.route(t))
            assertNull(t, ConversationRouter.route(t, running = false))
            assertNull(t, FeedbackRouter.route(t))
            assertNull(t, LockRouter.route(t, now, listOf("Bedtime")))
            assertNull(t, RoutineRouter.route(t, now, listOf("Evening routine")))
            assertNull(t, SkillRouter.route(t, listOf(SkillFixtures.headingHome(), SkillFixtures.pasta())))
            assertNull(t, FilesRouter.route(t))
            assertNull(t, HelperRouter.route(t, listOf(HelperName.CLAUDE)))
        }
    }

    /** review-files-link-asks L1: splitting the bill, wherever the phrase says it, isn't sending or asking for one. */
    @Test fun sharingTheBillAnywhereIsNotAFile() {
        for (t in listOf("ask Sam to share the bill", "ask Sam's robot to share the bill", "ask Sam to split the check",
            "demande à Sam de partager la facture", "demande à Sam de partager l'addition", "demande au robot de Sam de partager la facture"))
            assertNotAFile(t)
    }

    /** review-files-link-asks L2: what's asked for must be the file itself, not something written on one. */
    @Test fun somethingOnAFileIsNotAFile() {
        for (t in listOf("ask Sam for the name on the ticket", "ask Sam for the address on the invoice", "ask Sam's robot for the seat on the boarding pass",
            "ask Sam for the code in the manual", "send Sam the name on the receipt",
            "demande à Sam l'adresse sur la facture", "demande à Sam le nom sur le billet", "demande au robot de Sam le siège sur la carte d'embarquement"))
            assertNotAFile(t)
        // Still a file: the file is what's named first, and what follows says which.
        assertEquals(fetch("Sam", "receipt from dinner"), r("ask Sam for the receipt from dinner"))
        assertEquals(fetch("Sam", "lease for the apartment"), r("ask Sam for the lease for the apartment"))
        assertEquals(fetch("Sam", "facture d'hydro", Lang.FR), r("demande à Sam la facture d'hydro"))
        assertEquals(fetch("Sam", "reçu du souper", Lang.FR), r("demande à Sam le reçu du souper"))
        assertEquals(fetch("Sam", "captures d'écran", Lang.FR), r("demande à Sam les captures d'écran"))
    }

    /**
     * review-files-link-fixes M: a copy, a version, a page, a picture or a part of a file is still that file ("a copy of the
     * lease", « le reste des billets »), and « à » splits only French; what L1 and L2 keep out stays out. One table of both.
     */
    @Test fun partsAndCopiesOfAFileAreFiles() {
        val files = listOf(
            "ask Sam for a copy of the lease" to fetch("Sam", "copy of the lease"),
            "send Sam a picture of the receipt" to send("Sam", "picture of the receipt"),
            "ask Sam for the latest version of the contract" to fetch("Sam", "latest version of the contract"),
            "ask Sam for page 2 of the report" to fetch("Sam", "page 2 of the report"),
            "send Sam one of the tickets" to send("Sam", "one of the tickets"),
            "send Sam both of the tickets" to send("Sam", "both of the tickets"),
            "send Sam the rest of the tickets" to send("Sam", "rest of the tickets"),
            "send Sam all of the receipts" to send("Sam", "all of the receipts"),
            "send Sam the photos as a PDF" to send("Sam", "photos as a PDF"),
            "demande à Sam une copie du bail" to fetch("Sam", "copie du bail", Lang.FR),
            "envoie à Sam une photo de la facture" to send("Sam", "photo de la facture", Lang.FR),
            "demande à Sam la dernière version du rapport" to fetch("Sam", "dernière version du rapport", Lang.FR),
            "demande à Sam la page 2 du contrat" to fetch("Sam", "page 2 du contrat", Lang.FR),
            "envoie à Sam une des factures" to send("Sam", "une des factures", Lang.FR),
            "envoie à Sam le reste des billets" to send("Sam", "reste des billets", Lang.FR),
        )
        val notFiles = listOf(
            "ask Sam for the name on the ticket", "ask Sam for the address on the invoice", "ask Sam's robot for the seat on the boarding pass",
            "ask Sam for the code in the manual", "send Sam the name on the receipt", "ask Sam for a copy of the name on the lease",
            "demande à Sam l'adresse sur la facture", "demande à Sam le nom sur le billet", "demande au robot de Sam le siège sur la carte d'embarquement",
            "ask Sam for the ticket price", "ask Sam for the cost of the tickets", "demande à Sam le prix du billet",
            "demande à Sam le montant de la facture", "ask Sam to share the bill", "demande à Sam de partager la facture",
        )
        val wrong = files.filter { (t, c) -> r(t) != c }.map { (t, c) -> "$t: ${r(t)} (${(r(t) as? LinkCommand.Ask)?.details}), not $c" } +
            notFiles.filter { t -> r(t).let { it is LinkCommand.Ask && it.kind in setOf(LinkAskKind.FILE_SEND, LinkAskKind.FILE_ASK) } }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** review-files-link-fixes L: in English a file word before another noun names that noun ("the ticket seat", "the ticket's gate"). */
    @Test fun aFileWordBeforeAnotherNounIsNotAFile() {
        for (t in listOf("ask Sam for the ticket's gate", "ask Sam for the form deadline", "ask Sam for the invoice address",
            "ask Sam for the ticket seat", "ask Sam’s robot for the receipt's store", "get the lease landlord from Sam"))
            assertNotAFile(t)
        // The file word last, or a copy or "please" after it, is still the file.
        assertEquals(send("Sam", "dinner receipt"), r("send Sam the dinner receipt"))
        assertEquals(fetch("Sam", "receipt PDF"), r("ask Sam for the receipt PDF"))
        assertEquals(fetch("Sam", "lease copy"), r("ask Sam for the lease copy"))
        assertEquals(LinkAskKind.FILE_SEND, (r("send Sam the tickets please") as? LinkCommand.Ask)?.kind) // route drops the "please"
        assertEquals(send("Sam", "photos as a PDF"), r("send Sam the photos as a PDF"))
        assertEquals(fetch("Jo", "boarding pass"), r("get the boarding pass from Jo's robot"))
    }

    private fun assertNotAFile(t: String) {
        val c = r(t)
        assertTrue("$t: $c", c !is LinkCommand.Ask || c.kind !in setOf(LinkAskKind.FILE_SEND, LinkAskKind.FILE_ASK))
    }

    /** M1 (review-files-voice-intents): a second request, a comma or a time after the file is a longer request: the model's. */
    @Test fun aLongerRequestIsNotAFile() {
        for (t in listOf(
            "send Sam the receipt then remind me tomorrow", "send Sam the receipt, ask him to pay me back",
            "send Sam the invoice so he can pay", "send Sam the report at 5 pm", "send Sam the invoice but not the receipt",
            "send Sam the receipt when he gets home", "send Sam the receipt; he needs it", "send Sam the lease plus the contract",
            "ask Sam for the receipt if he has it", "ask Mom's robot for the recipe before Friday", "send Sam the invoice tomorrow morning",
            "get the warranty from Sam after lunch", "send Sam the report also the invoice", "forward Sam the receipt on Friday",
            "envoie à Sam le reçu pis dis-lui merci", "envoie à Sam la facture demain matin", "envoie à Sam le reçu puis rappelle-moi demain",
            "envoie à Sam la facture quand il arrive", "envoie à Sam le reçu, demande-lui de me rembourser",
            "envoie à Sam le reçu ensuite appelle Mom", "envoie à Sam la facture mais pas le reçu", "envoie à Sam le reçu vendredi à 17 h",
            "demande au robot de Mom la recette avant vendredi", "demande à Sam la facture si elle l'a",
        )) assertNotAFile(t)
    }

    /** L1: a question about a document isn't a request for it ("the ticket price"); "share the bill with Sam" splits it. */
    @Test fun aQuestionAboutAFileIsNotAFile() {
        for (t in listOf(
            "ask Sam for the ticket price", "ask Sam for the cost of the tickets", "ask Mom for the date on the receipt",
            "ask Sam's robot for the total on the invoice", "ask Sam for the amount on the bill", "ask Sam for the time on the tickets",
            "share the bill with Sam", "share the bill with Sam's robot", "demande à Sam le prix du billet",
            "demande à Sam le montant de la facture", "demande au robot de Sam le coût des billets", "demande à Sam l'heure du billet",
            "partage la facture avec Sam", "partage l'addition avec Sam",
            // Not a file at all: texting and a question stay out too.
            "send Sam a text", "ask Sam for the ticket price please",
        )) assertNotAFile(t)
        // The bill itself still goes.
        assertEquals(send("Sam", "bill"), r("send the bill to Sam"))
        assertEquals(send("Sam", "facture", Lang.FR), r("envoie la facture à Sam"))
    }

    @Test fun commandsSayNothingOfYourWords() {
        val c = r("send Sam the dinner receipt")!!
        assertTrue(c.toString(), !c.toString().contains("Sam") && !c.toString().contains("receipt"))
    }
}
