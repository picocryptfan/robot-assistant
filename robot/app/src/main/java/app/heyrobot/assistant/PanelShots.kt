// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Context
import app.heyrobot.assistant.shots.ShotsWork
import app.heyrobot.core.ReplyVoice
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.DoneReason
import app.heyrobot.core.OneShotBudget
import app.heyrobot.core.OneShotResult
import app.heyrobot.core.BrainError
import app.heyrobot.core.OneShotTransport
import app.heyrobot.core.RLog
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LockStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.ShotStrings
import app.heyrobot.core.shots.ShotAsk
import app.heyrobot.core.shots.ShotIndex
import app.heyrobot.core.shots.ShotStore
import app.heyrobot.lock.PhoneLockNow
import app.heyrobot.sys.Assistant
import app.heyrobot.sys.ShotsVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId

// PANEL. Ask about your screenshots (screenshots-plan.md, "What's new" 4; Privacy): a question that names a screenshot,
// after every command and memory and before Wikipedia and the model alone. Off: false, and the model answers as before.
// Locked (the lock screen or a Phone lock): "unlock first" or the Phone lock's line, nothing shown or spoken (the index's key needs the phone unlocked: fail closed). Each hit is
// checked against MediaStore first, so a deleted screenshot is never answered from. The answer is kept in History and on
// the bug card only as its placeholder (ShotAsk.forHistory), and never goes to a helper. Logs counts only.
internal class PanelShots(
    private val replies: PanelReplies,
    private val voice: ReplyVoice,
    private val speak: () -> Boolean,
    private val say: (String) -> Unit,
    private val finish: (String, DoneReason) -> Unit,
    /** The index, read only once the phone is open (PanelShotsLockTest checks a lock never reaches it). */
    private val load: (Context) -> ShotStore.Load = { ShotsVault.store(it).load() },
    /** The model (PanelShotsOutcomeTest gives its own). */
    private val oneShots: OneShotTransport = BrainOneShots,
) {
    /** True when the index answered (or said to unlock): the turn is done. */
    suspend fun run(replyId: String, question: String, langs: Langs, attached: Boolean, helperMode: Boolean, untrusted: Boolean): Boolean {
        if (attached || helperMode || untrusted || !ShotAsk.asks(question)) return false
        val ctx = VoiceHub.app
        val shut = locked(ctx)
        val load = withContext(Dispatchers.IO) {
            if (shut) ShotStore.Load.Locked else try { load(ctx) } catch (t: Throwable) { RLog.w("shots_load", t); ShotStore.Load.Locked }
        }
        if (load is ShotStore.Load.Off) return false
        mark(replyId)
        var hits = 0
        var reason = DoneReason.END
        val answer = when (load) {
            is ShotStore.Load.Ready -> {
                val found = ShotIndex.search(load.entries.values, question, 6)
                val still = withContext(Dispatchers.IO) {
                    try { ShotsWork.rows(ctx, found.map { it.id }).map { it.id }.toSet() } catch (t: Throwable) { RLog.w("shots_check", t); emptySet() }
                }
                val use = found.filter { it.id in still }.take(3)
                hits = use.size
                if (use.isEmpty()) ShotAsk.none(load.entries.values, load.unreadable).render(langs) else {
                    val stream = ShotStream(replies, replyId) { locked(ctx) }
                    val o = ShotAsk.request(question, use, ZoneId.systemDefault(), speak())?.let { req -> oneShots.run(req, OneShotBudget(startWithinMs = null, totalMs = ANSWER_MS)) { soFar -> stream.onText(soFar) } }
                    // m02u-1: only an empty answer (or nothing left to ask) says the screenshots hold nothing; a failure,
                    // an empty time-out or a cancel says what happened.
                    val nothing = { ShotStrings.nothing().render(langs) }
                    when (o) {
                        null -> nothing()
                        is OneShotResult.Done -> o.text.trim().ifBlank(nothing)
                        is OneShotResult.TimedOut -> o.partial.trim().ifBlank { ShotStrings.tooSlow().render(langs) }
                        is OneShotResult.Failed -> (o.code ?: if (o.unavailable) BrainError.NOT_LOADED else BrainError.ENGINE).textPhrase().render(langs)
                        OneShotResult.NotStarted -> BrainError.BUSY.textPhrase().render(langs)
                        OneShotResult.Cancelled -> { reason = DoneReason.CANCELLED; stream.text }
                    }
                }
            }
            else -> lockLine(ctx).render(langs)
        }
        // Locked while it answered (up to two minutes): nothing from the index is shown or spoken.
        val text = if (load is ShotStore.Load.Ready && locked(ctx)) lockLine(ctx).render(langs) else answer
        RLog.i("shots_answer", "hits" to hits, "locked" to (load !is ShotStore.Load.Ready))
        replies.setText(replyId, text)
        voice.feed(replyId, text, speak()).forEach(say)
        finish(replyId, reason)
        return true
    }

    companion object {
        private const val ANSWER_MS = 120_000L
        private val answered = HashSet<String>()

        /** The phone is locked for the index: the lock screen or a Phone lock (fix-sec-14-i); unreadable counts as locked. */
        internal fun locked(ctx: Context): Boolean = Assistant.deviceLocked(ctx) || Assistant.locked(ctx)

        /** Under a Phone lock the line the panel's other personal routes give (PanelController.unlockFirst). */
        private fun lockLine(ctx: Context): Phrase = if (PhoneLockNow.on(ctx)) LockStrings.closedNow() else ShotStrings.unlockFirst()

        private fun mark(id: String) = synchronized(answered) { answered += id }

        /** [t] as History, the bug card and the live chat keep it: an answer from the index only as its placeholder. */
        fun forHistory(t: ChatTurn, langs: Langs): ChatTurn = if (synchronized(answered) { answered.remove(t.id) }) ShotAsk.forHistory(t, langs) else t
    }
}

/** An answer from the index streaming into reply [replyId]. Locked mid-answer (the panel can show over the lock screen):
 *  what streamed goes, and nothing more shows, even once it unlocks (PanelShotsLockTest). */
internal class ShotStream(private val replies: PanelReplies, private val replyId: String, private val locked: () -> Boolean) {
    private var streamed = 0
    private var hidden = false
    private var shown = ""

    /** What streamed and is shown ("" once hidden by a lock). */
    val text: String get() = if (hidden) "" else shown

    fun onText(soFar: String) {
        if (hidden || locked()) {
            if (!hidden) replies.setText(replyId, "")
            hidden = true
            return
        }
        shown = soFar
        if (soFar.length < streamed) { replies.setText(replyId, ""); streamed = 0 }
        if (soFar.length > streamed) { replies.appendText(replyId, soFar.substring(streamed)); streamed = soFar.length }
    }
}
