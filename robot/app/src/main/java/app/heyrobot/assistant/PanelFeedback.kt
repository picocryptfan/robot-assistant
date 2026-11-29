// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Context
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.feedback.FeedbackCommand
import app.heyrobot.core.feedback.FeedbackKind
import app.heyrobot.core.feedback.ReportTurn
import app.heyrobot.core.feedback.ReportMark
import app.heyrobot.core.RLog
import app.heyrobot.ui.settings.toReportShot
import app.heyrobot.core.i18n.PanelStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.UiLabel
import app.heyrobot.core.i18n.UiStrings
import app.heyrobot.sys.FeedbackFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// VOICE PROCESS. "Report a bug", "I have an idea" (0.7, core FeedbackRouter) in the panel: Settings › About › Send feedback
// opens in the app with its kind, and what you said after the phrase starts your text. The panel never sends anything.
// Robot's own reply, the lock, the host and leaving the panel stay in PanelController, through [PanelFeedback.Port]. Its
// caller runs on the main thread, as before.

/** A feedback phrase's turn; [port]: what it needs of PanelController. */
internal class PanelFeedback(private val port: Port) {
    /** What feedback needs of PanelController. */
    interface Port {
        /** The voice process's context (VoiceHub.app). */
        val ctx: Context
        /** The panel's window, or null when none is attached. */
        val host: PanelHost?
        /** The phone is locked now (Assistant.locked), read at each call. */
        fun locked(): Boolean
        /** [p], or Phone lock's own sentence while Phone lock is on. */
        fun unlockFirst(p: Phrase): Phrase
        /** Robot's own words as the reply, in its bubble and voice ([spoken]: as the voice says it), and the reply ends. */
        fun localReply(replyId: String, text: Phrase, spoken: Phrase)
        /** 1.4: the newest finished turn, not [replyId] (the one being answered now), for the report card. */
        fun lastTurn(replyId: String): ReportTurn?
        /** Car mode is on: a mark lasts until 10 minutes after it ends. */
        fun driving(): Boolean = false
        /** RP4: "Use screenshot", read now (null: Android wouldn't say). */
        fun useScreenshot(): Boolean? = null
        /** RP4: the assist screenshot held while the panel is open, and the app it shows; never a new one. */
        fun heldShot(): Pair<android.graphics.Bitmap, String?>? = null
        /** RP3: a notice in the panel (a tap has no reply to answer in). */
        fun notify(p: Phrase)
        /** The turn opened an app: the panel goes. */
        suspend fun leaveForApp()
    }

    private val host: PanelHost? get() = port.host

    private fun localReply(replyId: String, text: Phrase, spoken: Phrase = text) = port.localReply(replyId, text, spoken)

    /**
     * 0.7: a feedback phrase opens Settings › About › Send feedback in the app with its kind, and what you said after it
     * starts your text (handed over in a file of Robot's own). The panel never sends anything: the page opens, you choose.
     */
    suspend fun run(replyId: String, c: FeedbackCommand) {
        val ctx = port.ctx
        val locked = port.locked()
        // fix-feedback-voice-log M4: the events before a mark are copied first, without its own.
        if (c.mark) { mark(replyId, locked); return }
        VoiceLog.add(VoiceEvent.FEEDBACK_ASKED, c.kind, if (c.text != null) 1 else 0, if (locked) 1 else 0)
        // 1.4: a bug keeps the turn before it for the card, 10 minutes (where to find it in History, fix-seal-14). Locked, Phone lock's sentence, and
        // the card waits under the lock screen (Robot's page never shows over it): it opens once you unlock.
        // fix-feedback-voice-log-c N7: the turn kept with a mark stays while both last (what failed, not what came after).
        val marked = if (c.kind == FeedbackKind.BUG) withContext(Dispatchers.IO) { FeedbackFiles.markedTurn(ctx) } else null
        val turn = marked ?: if (c.kind == FeedbackKind.BUG) port.lastTurn(replyId) else null
        // Your words after the phrase stay unkept while locked, as before.
        withContext(Dispatchers.IO) { if (marked == null) FeedbackFiles.keepTurn(ctx, turn); if (!locked) FeedbackFiles.prefill(ctx, c.kind, c.text) }
        // fix-feedback-voice-log-d 1: a marked turn goes to the card as where it is in History only, never handed with words.
        val hand = if (marked == null) turn else null
        if (locked) {
            // With a turn kept, the card waits under the lock screen once it's launched: unlocking opens it, so nothing to say again.
            val waits = turn != null && host?.launch(FeedbackFiles.openIntent(ctx, c.kind, hand)) == true
            if (waits) localReply(replyId, port.unlockFirst(PanelStrings.feedbackUnlockOpens()))
            else localReply(replyId, port.unlockFirst(PanelStrings.feedbackUnlock("page" to UiStrings.inSettings(UiStrings.about, UiStrings.sendFeedback))),
                port.unlockFirst(PanelStrings.feedbackUnlockSpoken()))
            return
        }
        localReply(replyId, PanelStrings.openingFeedback("page" to UiLabel(UiStrings.sendFeedback)))
        if (host?.launch(FeedbackFiles.openIntent(ctx, c.kind, hand)) == true) port.leaveForApp()
    }

    /**
     * feedback-voice-log: "that didn't work" keeps the turn before it, as a bug phrase does, and marks the moment apart from it
     * (ReportMark, fix-feedback-voice-log M3, M4): the voice log's events from the 10 minutes before it are copied now (codes and
     * timings only), so the next report has them whatever comes between, a retry included. The mark lasts 10 minutes from when
     * it's said (in Car mode, until 10 minutes after Car mode ends). Nothing opens and nothing is sent; Robot says how to see it,
     * through Phone lock's sentence while locked. M2: with no turn and no events nothing is kept, and Robot says so.
     */
    private suspend fun mark(replyId: String, locked: Boolean) {
        val at = System.currentTimeMillis()
        val turn = port.lastTurn(replyId)
        val car = port.driving()
        val kept = withContext(Dispatchers.IO) { keepMark(turn, at, car) }
        VoiceLog.add(VoiceEvent.FEEDBACK_ASKED, FeedbackKind.BUG, 2, if (locked) 1 else 0)
        val p = if (!kept) PanelStrings.feedbackNothingToMark() else if (car) PanelStrings.feedbackMarkedDriving() else PanelStrings.feedbackMarked()
        localReply(replyId, if (locked) port.unlockFirst(p) else p)
    }

    /**
     * fix-feedback-voice-log M1: "that didn't work" said to the model's answer (a conversation, a helper) is a reply, so the model
     * answers it; the mark is kept the same way, without a word. Returns the thread keeping it (tests wait for it).
     */
    fun markQuietly(replyId: String): Thread {
        val at = System.currentTimeMillis()
        val turn = port.lastTurn(replyId)
        val car = port.driving()
        VoiceLog.add(VoiceEvent.FEEDBACK_ASKED, FeedbackKind.BUG, 3, if (port.locked()) 1 else 0)
        return Thread { try { keepMark(turn, at, car, quiet = true) } catch (t: Throwable) { RLog.w("report_mark", t) } }.also { it.start() }
    }

    /**
     * [IO] Keeps [turn] (when there is one) and the mark at [at]; false when there was nothing to keep. fix-feedback-voice-log-b
     * N1: a [quiet] mark keeps nothing while another mark lasts, so a spoken one and its turn are never replaced unheard.
     */
    private fun keepMark(turn: ReportTurn?, at: Long, car: Boolean, quiet: Boolean = false): Boolean {
        if (quiet && FeedbackFiles.mark(port.ctx, at) != null) return false
        val m = ReportMark.of(at, FeedbackFiles.voiceLogNow(port.ctx), car)
        if (turn == null && m.events.isEmpty()) return false
        // No turn: a turn kept before stays as it was.
        // fix-feedback-voice-log-c N8: the turn lasts as long as the mark.
        if (turn != null) FeedbackFiles.keepTurn(port.ctx, turn.copy(keep = m.until - turn.at, mark = m.at))
        FeedbackFiles.keepMark(port.ctx, m)
        return true
    }

    /**
     * RP3: the bug button or "Report a problem with this answer": the card opens with [turn]. Locked, as the phrases: the
     * turn waits 10 minutes, the card under the lock screen, and Phone lock's sentence is said once, in a notice.
     */
    suspend fun report(turn: ReportTurn) {
        val ctx = port.ctx
        val locked = port.locked()
        VoiceLog.add(VoiceEvent.FEEDBACK_ASKED, FeedbackKind.BUG, 0, if (locked) 1 else 0)
        // RP4: the screenshot already held waits for the card beside the turn, only with "Use screenshot" on and unlocked.
        val shot = if (app.heyrobot.core.feedback.ReportShot.mayKeep(port.useScreenshot(), locked)) port.heldShot() else null
        // fix-bug-card-14-b: it goes with the turn's hand, in memory only (never a file).
        val png = withContext(Dispatchers.IO) {
            FeedbackFiles.keepTurn(ctx, turn)
            if (!locked) FeedbackFiles.prefill(ctx, FeedbackKind.BUG, null)
            shot?.first?.toReportShot()?.png()
        }
        val opened = host?.launch(FeedbackFiles.openIntent(ctx, FeedbackKind.BUG, turn, png, shot?.second)) == true
        if (locked) port.notify(port.unlockFirst(if (opened) PanelStrings.feedbackUnlockOpens()
            else PanelStrings.feedbackUnlock("page" to UiStrings.inSettings(UiStrings.about, UiStrings.sendFeedback))))
        else if (opened) port.leaveForApp()
    }
}
