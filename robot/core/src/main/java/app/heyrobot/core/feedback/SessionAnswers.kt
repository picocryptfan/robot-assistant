package app.heyrobot.core.feedback

import app.heyrobot.core.ChatTurn

/**
 * fix-voice-log-n6 (review N6): the answers this panel session gave, so "that didn't work" is a reply to the model only when
 * the answer you just heard was the model's (or a helper's).
 */
class SessionAnswers {
    @Volatile private var local: String? = null
    private val ours = java.util.Collections.synchronizedSet(HashSet<String>())

    /** The panel showed; [returning] from the camera is the same session. */
    fun shown(returning: Boolean) { if (!returning) ours.clear() }

    /** Robot's own words were reply [replyId] (a command's). */
    fun local(replyId: String) { local = replyId }

    /** Reply [replyId] finished; [noAnswer]: it was "no answer", Robot's word for an empty one. */
    fun gave(replyId: String, noAnswer: Boolean) { if (!noAnswer && replyId != local) ours += replyId }

    /** The last answer in [chat] was one this session gave, the model's or a helper's (FeedbackRouter.toAnswer). */
    fun toAnswer(chat: List<ChatTurn>): Boolean =
        FeedbackRouter.toAnswer(chat, local) && chat.last { it.role == app.heyrobot.core.TurnRole.ASSISTANT }.id in ours
}
