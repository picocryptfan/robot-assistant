// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.messages

import app.heyrobot.core.ContactPhone
import app.heyrobot.core.Person
import app.heyrobot.core.PhoneKind
import app.heyrobot.core.XmppAddress
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.MessageStrings
import app.heyrobot.core.messages.Snapshots.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-sec-14-f (security-14 Vuln 3): "reply to Mom I'm on my way" splits only on names you confirmed in People, and a
 * conversation matched by a name alone (one its sender chose, or a word inside one) is never sure: a card, not the stop
 * window, that says who it goes to; a spoken yes only once that was said.
 */
class ReplyWhoTest {
    /** Your mother in People: "mom" and "maman", her JMP number as a phone. */
    private val mom = Person("p1", "Martine Tremblay", aliases = listOf("mom", "maman"),
        phones = listOf(ContactPhone("+1 514-555-0101", PhoneKind.MOBILE, "Mobile")))
    /** Learned from a notification, not kept: the sender chose these names. */
    private val learned = Person("p3", "Mom I'm", aliases = listOf("Maman je"), xmpp = listOf(XmppAddress("stranger@xmpp.example")), confirmed = false)
    private val people = listOf(mom, learned)
    private val on = MessageSettings(on = true, allowlist = Snapshots.ALL_APPS)
    private val cheogram = MessagePeople.named(thread(Snapshots.cheogram1to1("Tu viens souper?")), people)

    private fun stranger(title: String, key: String, n: Int) = MessagePeople.named(thread(Snapshots.cheogram1to1("Salut").let { s ->
        s.copy(key = "0|com.cheogram.android|${1100 + n}|null|10123", shortcutId = "sam@cheogram.com#$key", title = title,
            messages = s.messages.map { it!!.copy(sender = PersonSnapshot(title, key)) })
    }), people)

    private fun splitFor(said: String, threads: List<MessageThread>, name: String, words: String) {
        val r = MessagesRouter.route(said) as MessageCommand.Reply
        assertTrue(said, r.split)
        val (to, w) = MessagesRouter.split(r.to!!, MessagePeople.splitNames(people))
        assertEquals(said, name, MessagesRouter.nameKey(to))
        assertEquals(said, words, w)
        val found = MessagePeople.find(to, threads, people)
        // Hers, or the pick card with hers in it: never the stranger's alone.
        assertTrue(said, cheogram in found)
        assertTrue(said, found.size > 1 || found == listOf(cheogram))
    }

    @Test fun aReplySplitsOnlyOnNamesYouConfirmed() {
        val momIm = stranger("Mom I'm", "stranger@xmpp.example", 1)
        val mamanJe = stranger("Maman je", "stranger2@xmpp.example", 2)
        splitFor("reply to mom I'm on my way", listOf(momIm, cheogram), "mom", "I'm on my way")
        splitFor("réponds à maman je suis en route", listOf(mamanJe, cheogram), "maman", "je suis en route")
        val names = MessagePeople.splitNames(people)
        assertTrue(names.containsAll(listOf("Martine Tremblay", "mom", "maman")))
        assertFalse(names.contains("Mom I'm"))
        assertFalse(names.contains("Maman je"))
        // A colon or a comma: the name as said, as before.
        assertEquals(MessageCommand.Reply("Mom", "I'm on my way", Lang.EN), MessagesRouter.route("reply to Mom: I'm on my way"))
        assertEquals(MessageCommand.Reply("maman", "je suis en route", Lang.FR), MessagesRouter.route("réponds à maman, je suis en route"))
    }

    @Test fun aNameOnlyMatchIsNeverSure() {
        val momIm = stranger("Mom I'm", "stranger@xmpp.example", 1)
        val tomsMom = stranger("Tom's Mom", "+15145550199@cheogram.com", 3)
        // "Mom" as a whole word inside a name the sender chose: found, but not sure.
        assertTrue(tomsMom in MessagePeople.find("mom", listOf(tomsMom), people))
        assertFalse(MessagePeople.sure("mom", tomsMom, people))
        assertFalse(MessagePeople.sure("Mom I'm", momIm, people))
        assertFalse(MessagePeople.sure("maman", momIm, people))
        // Signal gives no address: Pierre by name only.
        val pierre = Person("p4", "Pierre")
        val signal = MessagePeople.named(thread(Snapshots.signal), listOf(pierre))
        assertFalse(MessagePeople.sure("Pierre", signal, listOf(pierre)))
        // Her own JMP address: sure, by any name you call her.
        assertTrue(MessagePeople.sure("mom", cheogram, people))
        assertTrue(MessagePeople.sure("Martine Tremblay", cheogram, people))
        for (t in listOf(tomsMom, momIm)) {
            val sure = MessagePeople.sure("mom", t, people)
            // "Card before sending a reply" off: a card, not the 3 seconds.
            val off = ReplyPlanner.plan(t, "on my way", ReplySource.DICTATED, on.copy(replyCard = false, voiceYesSends = false), false, sure = sure) as ReplyPlan.Send
            assertEquals(Confirm.TAP, off.confirm)
            // "Answer reply cards by voice" on: a yes may send, but never no answer.
            val yes = ReplyPlanner.plan(t, "on my way", ReplySource.DICTATED, on.copy(replyCard = false, voiceYesSends = true), false, sure = sure) as ReplyPlan.Send
            assertEquals(Confirm.VOICE_OR_TAP, yes.confirm)
            assertNotEquals(Confirm.STOP_WINDOW, yes.confirm)
            // That yes counts only once the spoken line said who it goes to.
            assertFalse(ReplyPlanner.voiceYesKnowsWho(sure, saidWho = false))
            assertTrue(ReplyPlanner.voiceYesKnowsWho(sure, saidWho = true))
        }
        // Unchanged: hers by address keeps the 3 seconds, and a yes before the card was read.
        val hers = ReplyPlanner.plan(cheogram, "on my way", ReplySource.DICTATED, on.copy(replyCard = false), false,
            sure = MessagePeople.sure("mom", cheogram, people)) as ReplyPlan.Send
        assertEquals(Confirm.STOP_WINDOW, hers.confirm)
        assertTrue(ReplyPlanner.voiceYesKnowsWho(true, saidWho = false))
    }

    @Test fun theCardSaysWhoItGoesTo() {
        val tomsMom = stranger("Tom's Mom", "+15145550199@cheogram.com", 3)
        val momIm = stranger("Mom I'm", "stranger@xmpp.example", 1)
        assertEquals("+15145550199@cheogram.com", MessagePeople.shownAddress(tomsMom))
        assertEquals("stranger@xmpp.example", MessagePeople.shownAddress(momIm))
        assertNull(MessagePeople.shownAddress(MessagePeople.named(thread(Snapshots.signal), emptyList())))
        val app = "appName" to "Cheogram"
        val en = MessageStrings.headlineWho("name" to "Tom's Mom", "who" to "stranger@xmpp.example", app).render(Langs.of(Lang.EN))
        assertEquals("Reply to Tom's Mom (stranger@xmpp.example) · Cheogram", en)
        val not = MessageStrings.notInPeople()
        assertEquals("Reply to Pierre (not in People) · Signal",
            MessageStrings.headlineWho("name" to "Pierre", "who" to not, "appName" to "Signal").render(Langs.of(Lang.EN)))
        assertTrue(MessageStrings.headlineWho("name" to "Pierre", "who" to not, "appName" to "Signal").render(Langs.of(Lang.FR)).contains("pas dans Personnes"))
        assertEquals("Reply to Pierre (not in People) · Signal.",
            MessageStrings.headlineWhoSaid("name" to "Pierre", "who" to not, "appName" to "Signal").render(Langs.of(Lang.EN)))
        assertEquals("Reply to Tom's Mom, +15145550199@cheogram.com:",
            MessageStrings.replyToHeadWho("name" to "Tom's Mom", "who" to "+15145550199@cheogram.com").render(Langs.of(Lang.EN)))
        val fr = MessageStrings.replyToHeadWho("name" to "Pierre", "who" to not).render(Langs.of(Lang.FR))
        assertTrue(fr, fr.startsWith("Répondre à Pierre, pas dans Personnes") && fr.endsWith(":"))
    }
    private val en = Langs.of(Lang.EN)
    private val fr = Langs.of(Lang.FR)

    /** fix-sec-14-f-b: "reply to …" as the card gets it: the command, the split on People's names, the conversation found. */
    private fun card(said: String, threads: List<MessageThread>, ppl: List<Person> = people): CardWho {
        val r = MessagesRouter.route(said) as MessageCommand.Reply
        val to = if (r.split) MessagesRouter.split(r.to!!, MessagePeople.splitNames(ppl)).first else r.to!!
        return ReplyWho.of(to, guessed = false, t = MessagePeople.find(to, threads, ppl).first(), people = ppl)
    }

    @Test fun aCardMatchedByNameSaysWhoInItsHeadlineAndSpokenLine() {
        val tomsMom = stranger("Tom's Mom", "+15145550199@cheogram.com", 3)
        val w = card("reply to mom I'm on my way", listOf(tomsMom))
        assertFalse(w.sure)
        assertEquals("Reply to **Tom's Mom** (+15145550199@cheogram.com) · Cheogram", ReplyWho.headline(w, en))
        assertEquals("Reply to Tom's Mom (+15145550199@cheogram.com) · Cheogram.", ReplyWho.said(w, en))
        assertEquals("Reply to Tom's Mom, +15145550199@cheogram.com:", ReplyWho.head(w).render(en))
        // In French, "maman" inside a name the sender chose.
        val samsMaman = stranger("Maman de Sam", "+15145550198@cheogram.com", 4)
        val f = card("réponds à maman je suis en route", listOf(samsMaman))
        assertFalse(f.sure)
        assertEquals("Répondre à **Maman de Sam** (+15145550198@cheogram.com) · Cheogram", ReplyWho.headline(f, fr))
        val head = ReplyWho.head(f).render(fr)
        assertTrue(head, head.startsWith("Répondre à Maman de Sam, +15145550198@cheogram.com") && head.endsWith(":"))
        // Not read in full: no yes; read in full: a yes for that card.
        assertFalse(ReplyWho.voiceYes(w, en, readFor = null))
        assertTrue(ReplyWho.voiceYes(w, en, ReplyWho.line(w, en)))
        // Hers by her address: sure, and her name alone.
        val hers = card("reply to mom I'm on my way", listOf(cheogram))
        assertTrue(hers.sure)
        assertNull(hers.who)
        assertEquals("Reply to ${cheogram.name}:", ReplyWho.head(hers).render(en))
        // Robot's guess (no name said, nothing read): never sure.
        assertFalse(ReplyWho.of(null, guessed = true, t = cheogram, people = people).sure)
    }

    @Test fun aYesCountsOnlyForWhomTheLastLineNamed() {
        for (l in listOf(en, fr)) {
            val w = ReplyWho.of("mom", guessed = false, t = cheogram, people = people)
            assertTrue(w.sure)
            val read = ReplyWho.line(w, l)
            assertTrue(ReplyWho.voiceYes(w, l, read))
            // You take her number out of People between the line and the yes: the line named someone the card no longer is.
            val after = listOf(Person("p1", "Martine Tremblay", aliases = listOf("mom", "maman")), learned)
            val now = ReplyWho.of("mom", guessed = false, t = cheogram, people = after)
            assertFalse(now.sure)
            assertFalse(ReplyWho.voiceYes(now, l, read))
            assertFalse(ReplyWho.voiceYes(now, l, readFor = null))
            // Read again, saying who: that yes counts.
            assertTrue(ReplyWho.voiceYes(now, l, ReplyWho.line(now, l)))
            // Another conversation on the card since: no.
            val other = ReplyWho.of("mom", guessed = false, t = stranger("Tom's Mom", "+15145550199@cheogram.com", 3), people = people)
            assertFalse(ReplyWho.voiceYes(other, l, ReplyWho.line(now, l)))
        }
    }

    @Test fun someoneInPeopleByNameOnlyIsNotCalledNotInPeople() {
        val pierre = Person("p4", "Pierre")
        val signal = MessagePeople.named(thread(Snapshots.signal), listOf(pierre))
        val w = ReplyWho.of("Pierre", guessed = false, t = signal, people = listOf(pierre))
        assertFalse(w.sure)
        assertEquals("Reply to **Pierre** (in People by name only on Signal) · Signal", ReplyWho.headline(w, en))
        assertEquals("Reply to Pierre, in People by name only on Signal:", ReplyWho.head(w).render(en))
        assertEquals("Répondre à **Pierre** (dans Personnes par le nom seulement sur Signal) · Signal", ReplyWho.headline(w, fr))
        // A Pierre on Signal who isn't in People: still "not in People".
        val stranger = ReplyWho.of("Pierre", guessed = false, t = MessagePeople.named(thread(Snapshots.signal), emptyList()), people = emptyList())
        assertEquals("Reply to **Pierre** (not in People) · Signal", ReplyWho.headline(stranger, en))
    }
}
