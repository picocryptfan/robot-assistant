// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.InfoStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.ToolStrings
import app.heyrobot.core.i18n.UiLabel
import app.heyrobot.core.i18n.UiStrings
import java.util.Locale

// Pure. Who "Mom" is: the contacts' names (the phone's and Robot's People, PeopleStore.kt) ranked against the name the
// model gave, the numbers and addresses a text or an email can go to (mobile first for texts), phone numbers in E.164
// and the address of a number at the SMS gateway. The app process reads ContactsContract and calls PhoneNumberUtils;
// every choice is made here, so it is tested.

enum class PhoneKind { MOBILE, HOME, WORK, OTHER }

/** [label]: the type as the phone names it ("Mobile", or a custom label). */
data class ContactPhone(val number: String, val kind: PhoneKind, val label: String)

/**
 * Where a contact comes from, in its id: "s:<ContactsContract id>" for the phone's contacts, "r:<id>" for Robot's People,
 * so the two can never be taken for each other.
 */
object ContactIds {
    fun system(id: Long): String = "s:$id"
    fun people(id: String): String = "r:$id"
    /** The phone's contact id, or null for anything else. */
    fun systemId(ref: String?): Long? = ref?.takeIf { it.startsWith("s:") }?.substring(2)?.toLongOrNull()
    /** The People id, or null for anything else. */
    fun peopleId(ref: String?): String? = ref?.takeIf { it.startsWith("r:") }?.substring(2)?.takeIf { it.isNotEmpty() }
}

/**
 * A contact's name and nicknames, enough to rank it. [aliases]: names you told Robot to remember for this person
 * (People): one said exactly beats every other match. [learned]: the name came from a Cheogram notification and you
 * haven't used or edited it yet. [lookupKey]: the phone's lookup key, which a People entry that only adds names or a
 * choice to a phone contact refers to.
 */
data class ContactName(
    val id: String,
    val name: String,
    val nicknames: List<String> = emptyList(),
    val aliases: List<String> = emptyList(),
    val learned: Boolean = false,
    val lookupKey: String? = null,
)

/**
 * An XMPP address, and the Cheogram account it was seen in ([account] null: Cheogram picks the account; kept in lower
 * case, as Cheogram compares it exactly). [picked]: it came from Cheogram's contact list for that account (Pick in
 * Cheogram), so it is a contact there and the chat can be opened in that account directly.
 */
data class XmppAddress(val jid: String, val account: String? = null, val picked: Boolean = false)

/**
 * One contact's ways to reach it. [xmpp]: ContactsContract Im rows with the Jabber protocol, or People's XMPP addresses
 * with their account. [preferredText], [preferredEmail]: the address you chose for this person on a card ("Always use
 * this"), offered alone when it is still among the others.
 */
data class ContactCard(
    val id: String,
    val name: String,
    val phones: List<ContactPhone> = emptyList(),
    val emails: List<String> = emptyList(),
    val xmpp: List<XmppAddress> = emptyList(),
    val preferredText: String? = null,
    val preferredEmail: String? = null,
    val learned: Boolean = false,
    /** Unconfirmed because it came on another Robot's card, not from a notification. */
    val fromRobot: Boolean = false,
)

/** How a contact's name matched, best first. ALIAS: a name you told Robot to remember for that person, said exactly. */
enum class NameMatch { ALIAS, EXACT, PREFIX, WORD, FUZZY }

/** [learned]: the person's name was seen in a Cheogram notification (ContactName.learned). */
data class ContactMatch(val id: String, val name: String, val kind: NameMatch, val learned: Boolean = false)

object ContactMatcher {
    /** Words that say whose, not who ("text my mom"). */
    private val FILLER = setOf("my", "the", "to")
    /** Possessives that start what you call someone, in English and French ("my mom", "ma mère"): left out of aliases. */
    val POSSESSIVE = setOf("my", "mon", "ma", "mes")

    /** An alias's words: no filler, and no possessive first word when more follow ("ma mère" is "mere"). */
    fun aliasWords(s: String): List<String> = words(s).filter { it !in FILLER }.let { w -> if (w.size > 1 && w[0] in POSSESSIVE) w.drop(1) else w }

    /** Two aliases (or a name asked and an alias) are the same, case, accents and possessives aside. */
    fun sameAlias(a: String, b: String): Boolean = aliasWords(a).let { it.isNotEmpty() && it == aliasWords(b) }

    /** Lower case, accents off, split on anything that isn't a letter or digit. */
    fun words(s: String): List<String> =
        Fold.plain(s)
            .split(NON_WORD).filter { it.isNotEmpty() }

    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

    /**
     * How [query] matches [name], or null. Exact (case and accents aside), then the name starting with it ("Alex" →
     * "Alexandra Roy"), then a word of the name being or starting with each word asked ("Roy" → "Alexandra Roy"), then
     * one or two letters off ("Smyth" → "Smith") for names of 4 letters or more: under that ("Mom"/"Tom", "Dan"/"Don")
     * it would be a guess.
     */
    fun kind(query: String, name: String): NameMatch? = kind(Asked(query), name)

    /** A query's words, worked out once for every name [rank] compares it with. */
    private class Asked(query: String) {
        val q = words(query).filter { it !in FILLER }
        val qs = q.joinToString(" ")
        val qc = qs.replace(" ", "")
    }

    private fun kind(a: Asked, name: String): NameMatch? {
        val q = a.q
        val n = words(name)
        if (q.isEmpty() || n.isEmpty()) return null
        val qs = a.qs
        val ns = n.joinToString(" ")
        val qc = a.qc
        return when {
            qs == ns || qc == ns.replace(" ", "") -> NameMatch.EXACT
            qc.length >= 2 && ns.startsWith(qs) -> NameMatch.PREFIX
            q.all { w -> n.any { it == w || (w.length >= 2 && it.startsWith(w)) } } -> NameMatch.WORD
            fuzzy(qs, ns) || (q.size == 1 && n.any { fuzzy(qs, it) }) -> NameMatch.FUZZY
            else -> null
        }
    }

    private fun fuzzy(q: String, n: String): Boolean {
        val allowed = when {
            q.length < 4 -> 0
            q.length <= 5 -> 1
            else -> 2
        }
        return allowed > 0 && kotlin.math.abs(q.length - n.length) <= allowed && AppMatcher.editDistance(q, n) <= allowed
    }

    /**
     * Every contact that matches by name, nickname or alias, best kind first, then shorter names, then by name. An alias
     * said exactly (a possessive aside: "ma mère" for "mère") is [NameMatch.ALIAS] when [aliasOk] allows it for that
     * contact (someone the asking tool can reach), else EXACT; otherwise an alias counts like a nickname.
     */
    fun rank(query: String, contacts: List<ContactName>, aliasOk: (ContactName) -> Boolean = { true }): List<ContactMatch> {
        val asked = Asked(query)
        val alias = aliasWords(query)
        return contacts
        .mapNotNull { c ->
            val said = alias.isNotEmpty() && c.aliases.any { alias == aliasWords(it) }
            val k = if (said && aliasOk(c)) NameMatch.ALIAS
            else (listOf(c.name) + c.nicknames + c.aliases).mapNotNull { kind(asked, it) }.plus(if (said) listOf(NameMatch.EXACT) else emptyList()).minOrNull()
            k?.let { ContactMatch(c.id, c.name, it, c.learned) }
        }
        .sortedWith(compareBy<ContactMatch> { it.kind.ordinal }.thenBy { it.name.length }.thenBy { it.name.lowercase(Locale.ROOT) })
    }

    /**
     * The contacts a request means: only the best kind of match there is (a remembered alias wins over every name, one
     * exact name over every prefix, and a fuzzy match counts only when nothing better exists), at most [max]. Several
     * left: the card asks which. A name learned from a Cheogram notification was chosen by whoever sent the message, so
     * it never displaces a confirmed person: when anyone confirmed matches at all, the confirmed ones of their best kind
     * come first, and learned ones that match at least as well follow only as more choices on the card. Learned names
     * stand alone only when no one confirmed matches.
     */
    fun best(query: String, contacts: List<ContactName>, max: Int = 5, aliasOk: (ContactName) -> Boolean = { true }): List<ContactMatch> {
        val all = rank(query, contacts, aliasOk)
        val confirmed = all.filter { !it.learned }
        if (confirmed.isEmpty()) {
            val top = all.firstOrNull()?.kind ?: return emptyList()
            return all.filter { it.kind == top }.take(max)
        }
        val top = confirmed.first().kind
        return (confirmed.filter { it.kind == top } + all.filter { it.learned && it.kind <= top }).take(max)
    }

    /**
     * Robot may go ahead without showing who (when texts or emails are set to "Just do it") only when exactly one
     * contact's name, nickname or remembered alias is exactly what was asked and it has exactly one place to send to (a
     * remembered choice counts as one). A prefix, word or fuzzy match, several people, several numbers, a name learned
     * from a notification, or a number or address the model wrote itself (never checked against the contacts) always
     * show the card.
     */
    fun sure(matches: List<ContactMatch>, destinations: Int): Boolean =
        matches.size == 1 && matches[0].kind <= NameMatch.EXACT && !matches[0].learned && destinations == 1
}

/**
 * One place a text or an email can go, as the card lists it ([label]: "Mobile", "Work", "XMPP"). [address]: as stored
 * with the contact. [account]: the Cheogram account to open an XMPP address's chat in, known only for an address picked
 * in Cheogram's contact list (XmppAddress.picked): any other address goes through the plain xmpp: link. [learned]: the
 * contact's name was seen in a Cheogram notification (the card always shows, and says so).
 */
data class Reach(
    val contactId: String,
    val name: String,
    val address: String,
    val label: String?,
    val xmpp: Boolean = false,
    val account: String? = null,
    val learned: Boolean = false,
    val fromRobot: Boolean = false,
)

object Recipients {
    /** At most this many choices on one card. */
    const val MAX_CHOICES = 6

    /**
     * Where a text can go for these contacts, in order: a contact's XMPP addresses first (Cheogram texts them directly;
     * [xmppOk]: the texting app is Cheogram), then its numbers, mobile first, each number once. All of them: the caller
     * shows [MAX_CHOICES] and says how many more there are. A contact with a remembered choice still among them
     * (ContactCard.preferredText) offers that one only.
     */
    fun forText(cards: List<ContactCard>, xmppOk: Boolean, gateway: String = PhoneNumbers.DEFAULT_GATEWAY): List<Reach> = cards.flatMap { c ->
        val jids = if (xmppOk) c.xmpp.filter { Addresses.isJid(it.jid) }.distinctBy { it.jid.lowercase(Locale.ROOT) } else emptyList()
        val all = jids.map { Reach(c.id, c.name, it.jid, "XMPP", xmpp = true, account = it.account?.takeIf { _ -> it.picked }, learned = c.learned, fromRobot = c.fromRobot) } +
            mobileFirst(c.phones).map { Reach(c.id, c.name, it.number, it.label, learned = c.learned, fromRobot = c.fromRobot) }
        Preferred.only(all, c.preferredText, gateway)
    }

    fun forEmail(cards: List<ContactCard>): List<Reach> = cards.flatMap { c ->
        val all = c.emails.filter(Addresses::isAddress).distinctBy { it.lowercase(Locale.ROOT) }.map { Reach(c.id, c.name, it, null, learned = c.learned, fromRobot = c.fromRobot) }
        Preferred.only(all, c.preferredEmail)
    }

    /** At most this many people are looked at for one name; more are counted ("and 3 more"). */
    const val MAX_PEOPLE = 20

    /**
     * One place a text or an email can go, ready: the person, the kind ("Mobile"), what the card shows, the action.
     * [learned]: the person's name was seen in a Cheogram notification (always a card). [remember]: the same action
     * that also remembers this choice for the name asked ("Always use this for mom"), offered on a card with several.
     */
    data class Option(val name: String, val kind: String?, val shown: String, val action: Action, val learned: Boolean = false, val remember: Action? = null,
        /** 1.1: [kind] in words without a language yet ("Mobile", « Cellulaire »); null: [kind] as it is. */
        val kindText: Phrase? = null) {
        /** The choice's words: the person when [named], the kind, what it shows. */
        fun choice(named: Boolean): Phrase = Phrase.Join(listOfNotNull(if (named) Phrase.plain(name) else null,
            kind?.let { k -> kindText?.takeIf { it.en() == k } ?: Phrase.plain(k) }, Phrase.plain(shown)), " · ")
    }

    /**
     * The places a card may offer: all of them, except that a person learned from a notification is never the only one
     * offered while someone confirmed matched the name (that person just can't be reached this way): then none.
     */
    fun trusted(matches: List<ContactMatch>, options: List<Option>): List<Option> =
        if (matches.any { !it.learned } && options.isNotEmpty() && options.all { it.learned }) emptyList() else options

    /** The card's line when its one choice is someone learned from a notification. */
    val LEARNED_NOTE: String get() = learnedNote.en()

    private val learnedNote: Phrase get() = InfoStrings.learnedNote("keep" to UiLabel(UiStrings.keep), "page" to UiStrings.inSettings(UiStrings.people))

    /**
     * The card for a text or an email to the people [matches] named, given every place they can be reached
     * ([options], in order; never empty). One place: that one, and the card shows it unless the name was surely
     * meant (ContactMatcher.sure) by a person you confirmed; a learned person's one place is a choice to tap, never a
     * button that is already filled in. Several: the card lists them (at most [MAX_CHOICES], [hiddenPeople] and the rest
     * counted as "more"), with [remember] ("Always use this for “mom”") when the options can be remembered; [named]
     * renames the waiting action after the one person they all belong to.
     */
    fun prepare(asked: Action, matches: List<ContactMatch>, options: List<Option>, hiddenPeople: Int, remember: String? = null,
        rememberText: Phrase? = null, named: (String) -> Action): Prepared {
        if (options.size == 1 && !options[0].learned) {
            return Prepared.Ready(options[0].action, why = if (hiddenPeople > 0 || !ContactMatcher.sure(matches, 1)) setOf(AskWhy.WHO) else emptySet())
        }
        if (options.size == 1) {
            val o = options[0]
            // Only "Card for names learned from Cheogram" is about this one; any other match would make it unsure who too.
            val why = if (hiddenPeople > 0 || matches.size > 1) setOf(AskWhy.LEARNED, AskWhy.WHO) else setOf(AskWhy.LEARNED)
            return Prepared.Ready(o.action, why = why, choices = listOf(Choice(o.choice(named = false), o.action, o.remember)),
                more = hiddenPeople, note = LEARNED_NOTE, remember = remember?.takeIf { o.remember != null }, noteText = learnedNote,
                rememberText = rememberText?.takeIf { o.remember != null })
        }
        val oneName = options.map { it.name }.distinct().singleOrNull()
        val choices = options.take(MAX_CHOICES).map { o ->
            Choice(o.choice(named = oneName == null), o.action, o.remember)
        }
        // Without a card the first choice is taken: a name learned from a notification asks under its own switch too.
        val why = if (options[0].learned) setOf(AskWhy.WHO, AskWhy.LEARNED) else setOf(AskWhy.WHO)
        return Prepared.Ready(oneName?.let(named) ?: asked, why = why, choices = choices, more = options.size - choices.size + hiddenPeople,
            remember = remember?.takeIf { choices.any { it.remember != null } }, rememberText = rememberText?.takeIf { choices.any { it.remember != null } })
    }

    /** "Always use this for “mom”": the line next to a card's choices (the name as asked, as it would be kept). */
    fun rememberLabel(asked: String): String = rememberLabelText(asked).en()

    /** [rememberLabel] in words without a language yet (a tick box: the menus' language). */
    fun rememberLabelText(asked: String): Phrase = InfoStrings.alwaysUseFor("name" to People.aliasName(asked))

    /** The card's line under "Pick in Cheogram" and "Choose in Cheogram". */
    val PICK_NOTE: String get() = pickNote.en()

    private val pickNote: Phrase get() = InfoStrings.pickNoteCheogram("pick" to UiLabel(ToolStrings.pickInCheogram), "choose" to UiLabel(ToolStrings.chooseInCheogram))

    /** Added to the card's line when Robot may not read the phone's contacts (its "Allow contacts" button). */
    val ALLOW_NOTE: String get() = InfoStrings.allowNote().en()

    /**
     * send_text found no one in the contacts to text ([reason] says why, as the card and the model are told). With
     * Cheogram as the texting app (installed) the card offers Cheogram's own list instead: Cheogram keeps its own roster
     * and only reads the phone's contacts, so the person may be there. [pick]: Cheogram's contact list can be opened for
     * a result ("Pick in Cheogram": Robot learns who was picked and opens their chat), offered first with the share screen
     * ("Choose in Cheogram") as the fallback; otherwise only the share screen. It always asks. The SMS app has no such
     * list: not found. [allowContacts]: Robot may not read the phone's contacts (the person may be there), so the card
     * also offers to allow it; neither Cheogram's list nor its share screen needs that permission.
     */
    fun notFound(asked: Action.SendText, reason: String, via: TextVia, pick: Boolean = false, allowContacts: Boolean = false): Prepared =
        notFound(asked, reason, null, via, pick, allowContacts)

    /** [notFound] with [reasonText], [reason] in words without a language yet (1.1: the card's words in the reply language). */
    fun notFound(asked: Action.SendText, reason: String, reasonText: Phrase?, via: TextVia, pick: Boolean = false, allowContacts: Boolean = false): Prepared {
        if (via != TextVia.CHEOGRAM) return Prepared.Refused(if (allowContacts) ActionStatus.NEEDS_PERMISSION else ActionStatus.NOT_FOUND, reason, reasonText)
        val share = asked.copy(target = TextTarget(null, "", reason, "Cheogram", TextVia.CHEOGRAM_PICK, displayText = reasonText))
        val allow = if (allowContacts) InfoStrings.allowNote() else null
        if (!pick) return Prepared.Ready(share, why = setOf(AskWhy.WHO), note = allow?.en(), allowContacts = allowContacts, noteText = allow)
        val list = asked.copy(target = TextTarget(null, "", reason, "Cheogram", TextVia.CHEOGRAM_LIST, displayText = reasonText))
        val note = Phrase.Join(listOfNotNull(pickNote, allow))
        return Prepared.Ready(list, why = setOf(AskWhy.WHO), choices = listOf(Choice(ToolStrings.pickInCheogram(), list), Choice(ToolStrings.chooseInCheogram(), share)),
            note = note.en(), allowContacts = allowContacts, noteText = note)
    }

    /** Mobile numbers first (texts), then the rest in the contact's order; the same digits only once. */
    fun mobileFirst(phones: List<ContactPhone>): List<ContactPhone> =
        phones.distinctBy { PhoneNumbers.digits(it.number).takeLast(10) }.sortedBy { if (it.kind == PhoneKind.MOBILE) 0 else 1 }

    /**
     * lookup_contact's answer for the model: up to 3 contacts, each with its name, up to 3 numbers (with their type),
     * up to 2 email addresses and an XMPP address.
     */
    fun lookup(cards: List<ContactCard>, display: (String) -> String = { it }): List<Map<String, Any?>> = cards.take(3).map { c ->
        buildMap {
            put("name", c.name)
            val phones = mobileFirst(c.phones).take(3)
            if (phones.isNotEmpty()) put("numbers", phones.map { "${it.label.lowercase(Locale.ROOT)}: ${display(it.number)}" })
            val emails = c.emails.distinct().take(2)
            if (emails.isNotEmpty()) put("emails", emails)
            c.xmpp.firstOrNull()?.let { put("xmpp", it.jid) }
            if (c.learned) put("note", if (c.fromRobot) "name from another Robot's card, not confirmed" else "name seen in a notification, not confirmed") // l10n: not text (model prompt)
        }
    }
}

/**
 * A remembered choice ("Always use this for mom"): which of a contact's places it names. An XMPP address names itself
 * (case aside); a number names the same number (its last 10 digits), and a number's address at the SMS gateway
 * ("+15145550101@cheogram.com") names that number too.
 */
object Preferred {
    private fun key(s: String, gateway: String): String? {
        val t = s.trim()
        if (t.isEmpty()) return null
        if (t.contains('@')) return PhoneNumbers.atGateway(t, gateway)?.let { "n:" + it.takeLast(10) } ?: ("x:" + t.lowercase(Locale.ROOT))
        return PhoneNumbers.digits(PhoneNumbers.normalize(t)).takeIf { it.length >= 3 }?.let { "n:" + it.takeLast(10) }
    }

    /**
     * The same place: the same address, or a number and its address at the SMS gateway [gateway] (Settings' smsGateway; on
     * any other server a JID is only itself, F6). With another gateway than the one given, a choice at worst isn't
     * recognised, and every place is offered again.
     */
    fun same(address: String, pref: String, gateway: String = PhoneNumbers.DEFAULT_GATEWAY): Boolean = key(address, gateway)?.let { it == key(pref, gateway) } == true

    /** Only the place [pref] names, if it is among [all]; otherwise all of them (the remembered one is gone). */
    fun only(all: List<Reach>, pref: String?, gateway: String = PhoneNumbers.DEFAULT_GATEWAY): List<Reach> {
        if (pref.isNullOrBlank()) return all
        return all.firstOrNull { same(it.address, pref, gateway) }?.let { listOf(it) } ?: all
    }
}

object Addresses {
    private val ADDRESS = Regex("""^[^\s@<>()",;:\[\]]+@[\p{L}\p{N}](?:[\p{L}\p{N}-]*[\p{L}\p{N}])?(?:\.[\p{L}\p{N}](?:[\p{L}\p{N}-]*[\p{L}\p{N}])?)+$""")

    private val PHONE_LIKE = Regex("""^\+?[\d\s().\-]+$""")

    /** user@domain.tld: an email address. */
    fun isAddress(s: String): Boolean = ADDRESS.matches(s.trim())

    /**
     * user@domain.tld for Cheogram: also none of the characters RFC 7622 forbids in the local part (" & ' / : < > @),
     * nor '?' or '#', which would cut the address short in Cheogram's xmpp: link ("a?b@x.org" opens "a").
     */
    fun isJid(s: String): Boolean = isAddress(s) && s.trim().substringBeforeLast('@').none { it in "\"&'/:<>?#%" }

    /** Only digits and the usual separators, with 3 to 15 digits: a number to text, not a name. */
    fun isPhone(s: String): Boolean {
        val t = PhoneNumbers.normalize(s)
        return t.isNotEmpty() && PHONE_LIKE.matches(t) && PhoneNumbers.digits(t).length in 3..15
    }
}

object PhoneNumbers {
    const val DEFAULT_GATEWAY = "cheogram.com"
    private val GATEWAY_LOCAL = Regex("""^\+\d{7,15}$""")

    private val BIDI = Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069]")
    private val ODD_SPACE = Regex("[\u00A0\u2007\u202F]")
    private val EXTENSION = Regex("""(?i)\s*(?:ext\.?|x|#|;|,|/|p|w).*$""")
    private val E164 = Regex("""^\+[1-9]\d{6,14}$""")
    private val REGION = Regex("^[A-Z]{2}$")
    private val GATEWAY_HOST = Regex("""^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+$""")
    /** The North American Numbering Plan's regions: their 10-digit numbers are +1 numbers. */
    private val NANP = setOf("US", "CA", "AG", "AI", "AS", "BB", "BM", "BS", "DM", "DO", "GD", "GU", "JM", "KN", "KY", "LC",
        "MP", "MS", "PR", "SX", "TC", "TT", "VC", "VG", "VI")

    fun digits(s: String): String = s.filter(Char::isDigit)

    /**
     * A number as dialled: bidi marks and odd spaces out, and no extension or second number ("x23", "ext. 23", ";23",
     * ",23", "/ 0102"): only the number itself is texted.
     */
    fun normalize(raw: String): String = raw.replace(BIDI, "")
        .replace(ODD_SPACE, " ")
        .replace(EXTENSION, "").trim()

    fun isE164(s: String): Boolean = E164.matches(s)

    /** A two-letter region (ISO 3166), upper case, or null. */
    fun region(s: String?): String? = s?.trim()?.uppercase(Locale.ROOT)?.takeIf { REGION.matches(it) }

    /**
     * The phone's own region, for numbers written without a country code when none is set: the SIM's country, else
     * the mobile network's, else the language setting's; null if none says.
     */
    fun deviceRegion(sim: String?, network: String?, locale: String?): String? = region(sim) ?: region(network) ?: region(locale)

    /** A plain domain name ("cheogram.com"), lower case; anything else is [DEFAULT_GATEWAY]. */
    fun gateway(s: String?): String = s?.trim()?.lowercase(Locale.ROOT)
        ?.takeIf { GATEWAY_HOST.matches(it) } ?: DEFAULT_GATEWAY

    /** The "+digits" a number's address at the SMS gateway [gateway] stands for ("+15145550101@cheogram.com"); null for any other address (F6). */
    fun atGateway(jid: String, gateway: String): String? {
        val t = jid.trim()
        val local = t.substringBeforeLast('@', "")
        // The domain without a resource ("/phone").
        val domain = t.substringAfterLast('@').substringBefore('/').lowercase(Locale.ROOT)
        return if (domain == gateway(gateway) && GATEWAY_LOCAL.matches(local)) digits(local) else null
    }

    /**
     * [raw] in E.164 ("+15145550101"). [platform] is PhoneNumberUtils.formatNumberToE164(number, region) in the app;
     * its answer is used only if it really is E.164. When it has none (it refuses numbers its tables call invalid), a
     * number written with its country code, or a 10-digit number in a North American region, is still read; anything
     * else is null (the card says the number couldn't be read rather than guess).
     */
    fun e164(raw: String, region: String, platform: (String, String) -> String?): String? {
        // No region known: only numbers written with their country code are read.
        val r = region(region) ?: ""
        val t = normalize(raw)
        if (!Addresses.isPhone(t)) return null
        val plain = if (t.startsWith("00")) "+" + t.substring(2) else t
        platform(plain, r)?.takeIf(::isE164)?.let { return it }
        val d = digits(plain)
        return when {
            // +1 is North America: exactly 10 digits after it ("+1 514 555 0101 22" is not a number).
            plain.startsWith("+1") -> "+$d".takeIf { d.length == 11 && d[1] in '2'..'9' }
            plain.startsWith("+") -> "+$d".takeIf(::isE164)
            r in NANP && d.length == 10 && d[0] in '2'..'9' -> "+1$d"
            r in NANP && d.length == 11 && d[0] == '1' && d[1] in '2'..'9' -> "+$d"
            else -> null
        }
    }

    /** A number's address at the SMS gateway, as Cheogram texts it: "+15145550101@cheogram.com" (JMP's gateway). */
    fun jid(e164: String, gateway: String): String? = if (isE164(e164)) "$e164@${gateway(gateway)}" else null
}
