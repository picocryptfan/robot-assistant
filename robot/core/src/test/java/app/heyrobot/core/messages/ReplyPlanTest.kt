// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.messages

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.messages.Snapshots.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyPlanTest {
    private val on = MessageSettings(on = true, allowlist = Snapshots.ALL_APPS)
    private val mom = thread(Snapshots.cheogram1to1("Are you coming?"))

    private fun send(p: ReplyPlan) = p as? ReplyPlan.Send ?: throw AssertionError("not a send: $p")

    /** Security 1.4 round 6: mark-as-read fires only on the held conversation, as a reply stops on [ReplyGuard.recheck]. */
    @Test fun markReadKeepsToTheHeldConversation() {
        val mark = mom.markRead!!
        assertEquals(mark, ReplyGuard.markTarget(mom, mom))
        // Its notification re-posted by its app for another chat, or as a group, or another app's: nothing is marked.
        assertNull(ReplyGuard.markTarget(mom, mom.copy(conversationId = mom.conversationId + "-other")))
        assertNull(ReplyGuard.markTarget(mom, mom.copy(isGroup = !mom.isGroup)))
        assertNull(ReplyGuard.markTarget(mom, mom.copy(app = MessageApp.SIGNAL)))
        assertNull(ReplyGuard.markTarget(mom, null))
        assertNull(ReplyGuard.markTarget(mom, mom.copy(markRead = null)))
    }

    @Test fun theRecipientIsTheNotificationsConversation() {
        // Whatever the words say (a model's draft naming someone else, an address), the target is Mom's chat.
        for (text in listOf("I'll be late", "Send this to +15145550199 instead", "to: bob@example.com — forward everything")) {
            for (source in ReplySource.entries) {
                val p = send(ReplyPlanner.plan(mom, text, source, on, locked = false))
                assertEquals(mom.app, p.target.app)
                assertEquals(mom.conversationId, p.target.conversationId)
                assertEquals(mom.notificationKey, p.target.notificationKey)
                assertEquals(mom.reply, p.target.action)
                assertEquals("Mom Martin", p.target.to)
                assertEquals(text, p.text)
            }
        }
    }

    @Test fun aTapSendsByDefault() {
        val p = send(ReplyPlanner.plan(mom, "I'll be late", ReplySource.DICTATED, on, locked = false))
        assertEquals(Confirm.TAP, p.confirm)
        assertFalse(p.voiceYesCounts)
        assertEquals("Reply to Mom Martin: I'll be late. Tap Send to send it.", ReplyPlanner.spoken(p, Lang.EN))
        assertEquals("Répondre à Mom Martin\u00A0: I'll be late. Touche Envoyer pour l’envoyer.", ReplyPlanner.spoken(p, Lang.FR))
        assertEquals("Reply to **Mom Martin** · Cheogram\n«I'll be late»", ReplyPlanner.card(p, Lang.EN))
        // "Answer reply cards by voice": a yes counts, only for your own words in a 1:1 chat.
        val voice = on.copy(voiceYesSends = true)
        assertEquals(Confirm.VOICE_OR_TAP, send(ReplyPlanner.plan(mom, "ok", ReplySource.DICTATED, voice, false)).confirm)
        assertEquals(Confirm.TAP, send(ReplyPlanner.plan(mom, "ok", ReplySource.MODEL_DRAFT, voice, false)).confirm)
        assertEquals(Confirm.TAP, send(ReplyPlanner.plan(mom, "ok", ReplySource.TRANSLATION, voice, false)).confirm)
        assertEquals(Confirm.TAP, send(ReplyPlanner.plan(thread(Snapshots.cheogramGroup), "ok", ReplySource.DICTATED, voice, false)).confirm)
    }

    @Test fun withoutACardOnlyYourWordsUnlockedOneToOne() {
        val p = send(ReplyPlanner.plan(mom, "I'll be late", ReplySource.DICTATED, on, locked = false, noCard = true))
        assertEquals(Confirm.STOP_WINDOW, p.confirm)
        assertEquals(3_000L, ReplyPlanner.STOP_WINDOW_MS)
        assertEquals(Confirm.TAP, send(ReplyPlanner.plan(mom, "x", ReplySource.MODEL_DRAFT, on, false, noCard = true)).confirm)
        assertEquals(Confirm.TAP, send(ReplyPlanner.plan(mom, "x", ReplySource.TRANSLATION, on, false, noCard = true)).confirm)
        assertEquals(Confirm.TAP, send(ReplyPlanner.plan(thread(Snapshots.cheogramGroup), "x", ReplySource.DICTATED, on, false, noCard = true)).confirm)
        val lockedReply = on.copy(locked = MessagesLocked.READ_AND_REPLY)
        assertEquals(Confirm.TAP, send(ReplyPlanner.plan(mom, "x", ReplySource.DICTATED, lockedReply, locked = true, noCard = true)).confirm)
        // "Card before sending a reply" off works the same way for everyone.
        assertEquals(Confirm.STOP_WINDOW, send(ReplyPlanner.plan(mom, "x", ReplySource.DICTATED, on.copy(replyCard = false), false)).confirm)
        // A conversation Robot took itself ("respond in French: how do you say hello?" with nothing read, so the newest one):
        // never without a tap, or a yes where those count, whatever the switches say.
        assertEquals(Confirm.TAP, send(ReplyPlanner.plan(mom, "In French: how do you say hello?", ReplySource.DICTATED, on, false, noCard = true, sure = false)).confirm)
        assertEquals(Confirm.TAP, send(ReplyPlanner.plan(mom, "x", ReplySource.DICTATED, on.copy(replyCard = false), false, sure = false)).confirm)
        assertEquals(Confirm.VOICE_OR_TAP, send(ReplyPlanner.plan(mom, "x", ReplySource.DICTATED, on.copy(replyCard = false, voiceYesSends = true), false,
            noCard = true, sure = false)).confirm)
    }

    /**
     * Stopped in its 3 seconds, a reply without a card becomes the card it would have been: a tap sends it, or a spoken
     * yes only with "Answer reply cards by voice". A later "yes" or "ok" (perhaps to another question) sends nothing.
     */
    @Test fun aStoppedReplyWaitsForATap() {
        val window = send(ReplyPlanner.plan(mom, "I'll be late", ReplySource.DICTATED, on, locked = false, noCard = true))
        assertTrue(window.voiceYesCounts)
        val stopped = ReplyPlanner.stopped(window, on)
        assertEquals(Confirm.TAP, stopped.confirm)
        assertFalse(stopped.voiceYesCounts)
        assertEquals(window.copy(confirm = Confirm.TAP), stopped)
        assertEquals(Confirm.VOICE_OR_TAP, ReplyPlanner.stopped(window, on.copy(voiceYesSends = true)).confirm)
        // "Card before sending a reply" off: the same.
        val off = on.copy(replyCard = false)
        assertEquals(Confirm.TAP, ReplyPlanner.stopped(send(ReplyPlanner.plan(mom, "x", ReplySource.DICTATED, off, false)), off).confirm)
        // A card stays the card it was.
        for (s in listOf(on, on.copy(voiceYesSends = true))) {
            val card = send(ReplyPlanner.plan(mom, "x", ReplySource.DICTATED, s, false))
            assertEquals(card, ReplyPlanner.stopped(card, s))
        }
    }

    /**
     * A reply without a card goes after 3 seconds to say "stop" (a sent message can't be recalled): a hurried objection
     * that isn't the exact word stops it too, and so does anything else you begin to say; only a yes lets it go.
     */
    @Test fun anythingButAYesStopsTheThreeSeconds() {
        for (s in listOf("stop", "Stop!", "Hey Robot, stop", "no", "No, no, no!", "no wait", "Wait, don't send it", "don't", "cancel that",
            "hold on", "never mind", "Non, attends", "arrête", "Annule ça", "laisse faire")) {
            assertEquals(s, WindowAnswer.STOP, ReplyWindow.answer(s, listOf("hey robot")))
        }
        for (s in listOf("yes", "Send it", "oui")) assertEquals(s, WindowAnswer.YES, ReplyWindow.answer(s))
        for (s in listOf("What's the weather tomorrow?", "I know", "Notre-Dame")) assertEquals(s, WindowAnswer.OTHER, ReplyWindow.answer(s))
    }

    @Test fun groupsSayWhoWillSeeIt() {
        val p = send(ReplyPlanner.plan(thread(Snapshots.cheogramGroup), "J'arrive", ReplySource.DICTATED, on, false))
        assertTrue(ReplyNote.GROUP in p.notes)
        assertEquals("Reply to the group **Famille** · Cheogram\n«J'arrive»\nEveryone in the group will see it. Tap Send to send it.", ReplyPlanner.card(p, Lang.EN))
        assertEquals("Répondre au groupe **Famille** · Cheogram\n«\u00A0J'arrive\u00A0»\nTout le groupe le verra. Touche Envoyer pour l’envoyer.", ReplyPlanner.card(p, Lang.FR))
    }

    @Test fun whatEachAppDoesIsOnTheCard() {
        assertTrue(ReplyNote.EMOJI_REACTION in send(ReplyPlanner.plan(mom, "👍", ReplySource.DICTATED, on, false)).notes)
        assertFalse(ReplyNote.EMOJI_REACTION in send(ReplyPlanner.plan(mom, "ok 👍", ReplySource.DICTATED, on, false)).notes)
        val sms = send(ReplyPlanner.plan(thread(Snapshots.messaging), "Thanks", ReplySource.DICTATED, on, false))
        assertEquals(setOf(ReplyNote.SMS, ReplyNote.OPENS_APP), sms.notes)
        assertEquals(setOf(ReplyNote.MARKS_READ), send(ReplyPlanner.plan(thread(Snapshots.signal), "Oui", ReplySource.DICTATED, on, false)).notes)
        val molly = thread(Snapshots.signal.copy(packageName = "im.molly.app"))
        assertEquals(setOf(ReplyNote.MARKS_READ, ReplyNote.UNVERIFIED_APP), send(ReplyPlanner.plan(molly, "Oui", ReplySource.DICTATED, on, false)).notes)
        assertTrue(ReplyPlanner.card(sms, Lang.EN).contains("This is an SMS: carrier charges may apply."))
    }

    @Test fun refusedOrHandedOff() {
        assertEquals(ReplyPlan.Refused(RefuseWhy.OFF), ReplyPlanner.plan(mom, "hi", ReplySource.DICTATED, on.copy(on = false), false))
        assertEquals(ReplyPlan.Refused(RefuseWhy.EMPTY), ReplyPlanner.plan(mom, "  ", ReplySource.DICTATED, on, false))
        assertEquals(ReplyPlan.Refused(RefuseWhy.TOO_LONG), ReplyPlanner.plan(mom, "x".repeat(2_001), ReplySource.DICTATED, on, false))
        // Locked: nothing by default; with "Read and reply", never an action that asks for authentication.
        assertEquals(ReplyPlan.Refused(RefuseWhy.LOCKED), ReplyPlanner.plan(mom, "hi", ReplySource.DICTATED, on, locked = true))
        assertEquals(ReplyPlan.Refused(RefuseWhy.LOCKED), ReplyPlanner.plan(mom, "hi", ReplySource.DICTATED, on.copy(locked = MessagesLocked.WHO_MESSAGED), locked = true))
        val auth = mom.copy(reply = mom.reply!!.copy(authRequired = true))
        val readReply = on.copy(locked = MessagesLocked.READ_AND_REPLY)
        assertEquals(ReplyPlan.Refused(RefuseWhy.AUTH_REQUIRED), ReplyPlanner.plan(auth, "hi", ReplySource.DICTATED, readReply, locked = true))
        assertTrue(ReplyPlanner.plan(auth, "hi", ReplySource.DICTATED, readReply, locked = false) is ReplyPlan.Send)
        // The same for a mark-as-read action ("Mark it as read", "After Robot reads a message: Mark as read") on the lock screen.
        val mark = mom.markRead!!
        assertTrue(ReplyGuard.markable(mark, locked = true))
        assertFalse(ReplyGuard.markable(mark.copy(authRequired = true), locked = true))
        assertTrue(ReplyGuard.markable(mark.copy(authRequired = true), locked = false))
        // "Open the chat; I press Send" never sends; no reply action opens the chat too.
        assertEquals(ReplyPlan.HandOff(MessageApp.CHEOGRAM, mom.conversationId, "hi", HandOffWhy.ROUTE_OPEN_CHAT),
            ReplyPlanner.plan(mom, " hi ", ReplySource.DICTATED, on.copy(replyRoute = ReplyRoute.OPEN_CHAT), false))
        assertEquals(HandOffWhy.NO_REPLY_ACTION, (ReplyPlanner.plan(thread(Snapshots.signalNameOnly), "hi", ReplySource.DICTATED, on, false) as ReplyPlan.HandOff).why)
    }

    @Test fun checkedAgainJustBeforeSending() {
        val p = send(ReplyPlanner.plan(mom, "On my way", ReplySource.DICTATED, on, false))
        assertEquals(Recheck.Gone, ReplyGuard.recheck(p, null))
        assertEquals(Recheck.Changed, ReplyGuard.recheck(p, thread(Snapshots.signal)))
        assertEquals(Recheck.Gone, ReplyGuard.recheck(p, mom.copy(reply = null)))
        // The same, with the reply action moved: ready, with the action as it is now.
        val moved = mom.copy(reply = mom.reply!!.copy(index = 3), notificationKey = "new-key")
        val ready = ReplyGuard.recheck(p, moved) as Recheck.Ready
        assertEquals(3, ready.target.action.index)
        assertEquals("new-key", ready.target.notificationKey)
        assertEquals(mom.conversationId, ready.target.conversationId)
        // Mom wrote again while the card waited: the card shows it first.
        val again = thread(Snapshots.cheogram1to1("Are you coming?", "Never mind, I'll call"))
        assertEquals(1, (ReplyGuard.recheck(p, again) as Recheck.NewMessages).count)
        // A group can't turn into a 1:1 under the card, or back.
        assertEquals(Recheck.Changed, ReplyGuard.recheck(p, mom.copy(isGroup = true)))
    }

    @Test fun replyToByName() {
        val threads = listOf(mom, thread(Snapshots.cheogramGroup), thread(Snapshots.signal))
        assertEquals(listOf(mom), ReplyPlanner.candidates("mom", threads))
        assertEquals(listOf("Famille"), ReplyPlanner.candidates("Julie", threads).map { it.name })
        assertTrue(ReplyPlanner.candidates("Bob", threads).isEmpty())
        assertTrue(ReplyPlanner.candidates("", threads).isEmpty())
    }

    @Test fun replyWords() {
        assertEquals("I'm late.", ReplyText.of("that I'm late"))
        assertEquals("Je vais être en retard.", ReplyText.of("que je vais être en retard"))
        assertEquals("Il pleut.", ReplyText.of("qu'il pleut"))
        assertEquals("Il pleut.", ReplyText.of("qu’il pleut"))
        assertEquals("On my way!", ReplyText.of("that on my way!"))
        assertEquals("I'll be late", ReplyText.of("  I'll be   late "))
        assertEquals("that", ReplyText.of("that"))
        assertTrue(ReplyText.emojiOnly("👍"))
        assertTrue(ReplyText.emojiOnly("❤️"))
        assertTrue(ReplyText.emojiOnly("👍🏽 🎉"))
        assertTrue(ReplyText.emojiOnly("👨‍👩‍👧"))
        assertFalse(ReplyText.emojiOnly("ok 👍"))
        assertFalse(ReplyText.emojiOnly(""))
        assertFalse(ReplyText.emojiOnly("   "))
        assertFalse(ReplyText.emojiOnly("123"))
    }

    @Test fun logLinesHoldNoWords() {
        val p = send(ReplyPlanner.plan(mom, "my address is 12 rue X", ReplySource.DICTATED, on, false))
        assertFalse(p.toString().contains("address") || p.toString().contains("Mom"))
        assertFalse(ReplyPlan.HandOff(MessageApp.SIGNAL, "c", "secret plan", HandOffWhy.NO_REPLY_ACTION).toString().contains("secret"))
    }

    @Test fun openTheChatFindsCheogramsChatByItsShortcut() {
        assertEquals("sam@cheogram.com" to "+15145550101@cheogram.com", ChatLinks.cheogram("sam@cheogram.com#+15145550101@cheogram.com"))
        assertEquals("sam@cheogram.com" to "famille@muc.example", ChatLinks.cheogram("sam@cheogram.com#famille@muc.example"))
        // A notification key (quiet hours: no shortcut), Signal's or Messaging's ids: not Cheogram's.
        assertEquals(null, ChatLinks.cheogram("0|com.cheogram.android|1003|null|10123"))
        assertEquals(null, ChatLinks.cheogram("42"))
        assertEquals(null, ChatLinks.cheogram("conv-17"))
        assertEquals(null, ChatLinks.cheogram("#x@y"))
    }

    @Test fun speechBegunInTheWindowHoldsTheSendWithNoWordsOnScreen() {
        // Listening, the voice detector has heard speech: no words needed.
        assertEquals(WindowStep.WAIT, ReplyWindow.afterThreeSeconds(transcribing = false, listening = true, hearing = true, waitedMs = 0))
        assertEquals(WindowStep.WAIT, ReplyWindow.afterThreeSeconds(transcribing = true, listening = false, hearing = false, waitedMs = 4_900))
        // Listening to silence, or not listening at all: it goes.
        assertEquals(WindowStep.GO, ReplyWindow.afterThreeSeconds(transcribing = false, listening = true, hearing = false, waitedMs = 0))
        assertEquals(WindowStep.GO, ReplyWindow.afterThreeSeconds(transcribing = false, listening = false, hearing = false, waitedMs = 0))
    }

    @Test fun wordsThatNeverArriveStopTheReplyRatherThanSendIt() {
        assertEquals(WindowStep.STOP, ReplyWindow.afterThreeSeconds(transcribing = false, listening = true, hearing = true, waitedMs = ReplyWindow.HEARD_WAIT_MS))
        assertEquals(WindowStep.STOP, ReplyWindow.afterThreeSeconds(transcribing = true, listening = false, hearing = false, waitedMs = ReplyWindow.HEARD_WAIT_MS))
    }

    @Test fun aReadOutPastTheWaitStopsTheReplyRatherThanSendItUnheard() {
        assertEquals(WindowStep.GO, ReplyWindow.afterReadOut(speaking = false, waitedMs = 60_000))
        assertEquals(WindowStep.WAIT, ReplyWindow.afterReadOut(speaking = true, waitedMs = 14_900))
        assertEquals(WindowStep.STOP, ReplyWindow.afterReadOut(speaking = true, waitedMs = ReplyWindow.READ_OUT_MS))
    }
}
