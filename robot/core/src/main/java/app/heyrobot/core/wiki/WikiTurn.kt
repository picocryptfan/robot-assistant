// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.wiki

import app.heyrobot.core.PromptTurn
import app.heyrobot.core.web.WebOneShot
import app.heyrobot.core.web.WebPrompt
import java.time.ZonedDateTime

// Pure. The panel's turn with the copy of Wikipedia on this phone (wikipedia-offline-plan.md §6, job P4): asked after
// commands and memory (every router in PanelController.send ran first and took nothing) and before the model alone, only
// for a question WikiRoute sends (FACT: never personal, fresh or a command), your own words, nothing attached, outside a
// helper's conversation, with a copy on the phone. What the model writes from it reaches you only through
// WikiAnswer.reply (the month, "nothing on <subject>") and WikiCard (P4b: the articles, their links, the licence, the copy's month).
object WikiTurn {
    /** The panel asks the copy at all. */
    fun asks(question: String, copies: Int, attached: Boolean, helperMode: Boolean, untrusted: Boolean, own: Own = Own.NONE, follow: WikiFollow.Ask? = null): Boolean =
        refusal(question, copies, attached, helperMode, untrusted, own, follow) == null

    /** fix-wiki-rc1-b: which check keeps the copy out of a turn (logged by the panel, numbers and codes only), or null when it asks. */
    enum class Gate { ROUTE, COPIES, SOMEONE, RECALLS }

    fun refusal(question: String, copies: Int, attached: Boolean, helperMode: Boolean, untrusted: Boolean, own: Own = Own.NONE, follow: WikiFollow.Ask? = null): Gate? = when {
        if (follow != null) !follows(follow, question, attached, helperMode, untrusted) else !routes(question, attached, helperMode, untrusted) -> Gate.ROUTE
        copies <= 0 -> Gate.COPIES
        WikiRoute.someone(question, own.names()) -> Gate.SOMEONE
        own.recalls(question) -> Gate.RECALLS
        else -> null
    }

    /** L5 (review-wikipedia-p4): the copy's kind of question at all, before anything on the phone is read (copies, contacts, memory). */
    fun routes(question: String, attached: Boolean, helperMode: Boolean, untrusted: Boolean): Boolean =
        !attached && !helperMode && !untrusted && WikiRoute.goes(question)

    /**
     * fix-wiki-followups-143: a follow-up on the copy's last answer (WikiFollow.ask) goes to the copy: a lookup when its words
     * in full are no command, nothing of yours and nothing fresh ("next"); an age or a span when [question] is none of yours
     * or a command ("now" and "still" are its point, M2's call: the article's dates answer them, with the copy's month).
     * SOMEONE and RECALLS still read your own words.
     */
    fun follows(follow: WikiFollow.Ask, question: String, attached: Boolean, helperMode: Boolean, untrusted: Boolean): Boolean {
        if (attached || helperMode || untrusted) return false
        val bad = setOf(WikiRoute.Verdict.PERSONAL, WikiRoute.Verdict.COMMAND)
        return when (follow) {
            // fix-review-143-rc2 (1): only a question an article can answer: the copy's kind, or a question word's ("Quand a-t-elle …", « Il est mort où ? »).
            is WikiFollow.Ask.Look -> WikiRoute.check(follow.question).let { v ->
                v == WikiRoute.Verdict.FACT || v == WikiRoute.Verdict.OTHER && ASKS.containsMatchIn(follow.question.trim().lowercase()) }
            is WikiFollow.Ask.Age, is WikiFollow.Ask.Span -> WikiRoute.check(question) !in bad
            is WikiFollow.Ask.Which -> true
        }
    }

    private val ASKS = Regex("(?<![\\p{L}])(?:who|what|when|where|which|why|how|qui|quoi|quand|où|quel(?:le)?s?|comment|combien|pourquoi)(?![\\p{L}])") // l10n: not text (a pattern)

    /** H1 (review-wikipedia-p4): what on this phone a question may be about, read only for the copy's question. */
    interface Own {
        /** People's and the phone's contacts' names. */
        fun names(): List<app.heyrobot.core.ContactName>
        /** Memory has an item for [question]. */
        fun recalls(question: String): Boolean

        companion object {
            val NONE = object : Own {
                override fun names() = emptyList<app.heyrobot.core.ContactName>()
                override fun recalls(question: String) = false
            }
        }
    }

    /**
     * M2 (review-wikipedia-p4): the one-shot's words when it finished, else null (the turn is Stopped): a timed-out one-shot's
     * partial words are never given as the copy's answer.
     */
    fun said(o: app.heyrobot.core.OneShotResult): String? = (o as? app.heyrobot.core.OneShotResult.Done)?.text

    /** A reply from the copy: [shown] on screen with [card] under it (P4b: the articles, their links and the licence), [spoken] aloud, [articles] read. */
    /**
     * review-wikipedia-p4-b (Low, PanelWiki): what a stopped turn keeps of the words streamed so far: its whole sentences the
     * passages hold (WikiAnswer.checked), up to the first they don't; unchecked words never stay under the copy's name.
     * L4: so it keeps what a car or a headset heard (WikiSpeech).
     */
    fun kept(found: WikiAnswer.Found?, partial: String): String = found?.let { WikiSpeech.kept(it, partial) } ?: ""

    data class Reply(val shown: String, val spoken: String, val articles: List<String>, val card: WikiCard)

    /** The reply from the model's [text] for what the copy [found]. */
    fun reply(found: WikiAnswer.Found, text: String): Reply {
        val said = WikiAnswer.reply(found, text)
        return Reply(said, said, found.articles.map { it.title }, WikiCard.of(found))
    }

    sealed class Result {
        /** Not the copy's question, or nothing found in it: the model answers alone, as before. */
        object NotAsked : Result()
        /** The model stopped or failed on the copy's one-shot: so does the reply. */
        object Stopped : Result()
        data class Answered(val reply: Reply) : Result()
        /** fix-wiki-followups-143: an age or a span counted from the article's dates (WikiFollow.dated), its month line after it. */
        data class Dated(val text: String) : Result()
    }

    /** The whole turn: [copies] opened only once the question is the copy's ([open]); the copy's one-shot goes to [model]. */
    suspend fun run(question: String, copies: Int, open: (lang: String) -> List<WikiCopy>, now: ZonedDateTime, recent: List<PromptTurn>,
        spoken: Boolean, budget: Int = WebPrompt.INPUT_TOKENS, attached: Boolean = false, helperMode: Boolean = false,
        untrusted: Boolean = false, own: Own = Own.NONE, follow: WikiFollow.Ask? = null,
        // M4 (review-wikipedia-p4): the copy's open and search, under the panel's deadline (WikiGuard.within).
        find: suspend (() -> WikiAnswer.Found?) -> WikiAnswer.Found? = { it() },
        // fix-wiki-review-143 (9): an age's or a span's article read under the same deadline; past it, Robot can't tell.
        dated: suspend (() -> String?) -> String? = { it() }, model: suspend (WebOneShot) -> String?): Result {
        if (!asks(question, copies, attached, helperMode, untrusted, own, follow)) return Result.NotAsked
        if (follow is WikiFollow.Ask.Age || follow is WikiFollow.Ask.Span)
            return (dated { WikiFollow.dated(follow, open(WikiRoute.lang(question)), now.toLocalDate()) } ?: WikiFollow.cantTell(follow))?.let { Result.Dated(it) } ?: Result.NotAsked
        val look = follow as? WikiFollow.Ask.Look
        val found = find { WikiAnswer.answer(look?.question ?: question, open(WikiRoute.lang(question)), now, recent, spoken, budget, look?.subject) } ?: return Result.NotAsked
        return model(found.shot)?.let { Result.Answered(reply(found, it)) } ?: Result.Stopped
    }
}
