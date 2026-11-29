package app.heyrobot.core.messages

import app.heyrobot.core.Person
import app.heyrobot.core.PhoneNumbers
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.MessageStrings
import app.heyrobot.core.i18n.Phrase

/**
 * Who a reply card goes to (fix-sec-14-f-b), as its headline, the line above it and its spoken line say it. [sure]: not
 * guessed, and the name "reply to …" said means [thread] by its address ([MessagePeople.sure]); else [who] says who it is.
 */
class CardWho(val thread: MessageThread, val sure: Boolean, val who: Any?)

/** Whom a spoken line read in full named: the conversation and the words that named it. */
data class WhoLine(val key: String, val text: String)

object ReplyWho {
    /**
     * [named]: the name "reply to …" said (null for the conversation read last). Not sure: the sender's number or
     * address; a People person matched by a name alone on an app that gives no address (Signal's); else "not in People".
     */
    fun of(named: String?, guessed: Boolean, t: MessageThread, people: List<Person>, gateway: String = PhoneNumbers.DEFAULT_GATEWAY): CardWho {
        val sure = !guessed && (named == null || MessagePeople.sure(named, t, people, gateway))
        val who: Any? = if (named == null || t.isGroup || sure) null else MessagePeople.shownAddress(t)
            ?: MessagePeople.byNameOnly(t, people)?.let { MessageStrings.inPeopleByName("appName" to t.app.titleText) }
            ?: MessageStrings.notInPeople()
        return CardWho(t, sure, who)
    }

    /** The card's headline: "Reply to **Mom** · Cheogram", or with who it goes to. */
    fun headline(w: CardWho, l: Langs): String {
        val n = "name" to "**${w.thread.name}**"
        val app = "appName" to w.thread.app.titleText
        w.who?.let { return MessageStrings.headlineWho(n, "who" to it, app).render(l) }
        return (if (w.thread.isGroup) MessageStrings.headlineGroup(n, app) else MessageStrings.headline(n, app)).render(l)
    }

    /** The answer above the card: "Reply to Mom · Cheogram." */
    fun said(w: CardWho, l: Langs): String {
        val n = "name" to w.thread.name
        val app = "appName" to w.thread.app.titleText
        w.who?.let { return MessageStrings.headlineWhoSaid(n, "who" to it, app).render(l) }
        return (if (w.thread.isGroup) MessageStrings.headlineGroupSaid(n, app) else MessageStrings.headlineSaid(n, app)).render(l)
    }

    /** The spoken line's start: "Reply to Mom:", or "Reply to Tom's Mom, +15145550199@cheogram.com:". */
    fun head(w: CardWho): Phrase =
        w.who?.let { MessageStrings.replyToHeadWho("name" to w.thread.name, "who" to it) } ?: MessageStrings.replyToHead("name" to w.thread.name)

    /** Whom [head] names, in [l]: kept when the line is read in full. */
    fun line(w: CardWho, l: Langs): WhoLine = WhoLine(w.thread.key, head(w).render(l))

    /**
     * A spoken yes counts only for whom the last line read in full named ([readFor]), checked again now: People changed,
     * another conversation or another language since, and it takes a tap. No line read in full: only a sure card.
     */
    fun voiceYes(now: CardWho, l: Langs, readFor: WhoLine?): Boolean = if (readFor == null) now.sure else readFor == line(now, l)
}
