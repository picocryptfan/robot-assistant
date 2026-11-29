// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.car

import app.heyrobot.core.i18n.HandsFreeStrings
import app.heyrobot.core.i18n.Msg
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.output.spoken
import app.heyrobot.core.AskWhy
import app.heyrobot.core.CardAnswer
import app.heyrobot.core.LogCode
import app.heyrobot.core.PhoneNumbers
import app.heyrobot.core.output.Line
import app.heyrobot.core.output.SpokenAnswer
import app.heyrobot.core.output.SpokenCard
import app.heyrobot.core.output.SpokenCards
import app.heyrobot.core.output.SpokenChoice
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.output.SpokenOption
import app.heyrobot.core.output.SpokenStep
import java.util.Locale

// Pure. "Call Mom" hands-free. Who: the same who-to resolution as send_text
// (People and contacts, numbers only), done by the caller, which passes the candidates here. Robot has no call tool yet
// (ToolName has none); this is what the new `call` tool (group PEOPLE, schema call(to)) and ToolExecutor.call() will run.
// - VERIFIED (Intent javadoc): ACTION_CALL can't call emergency numbers and needs CALL_PHONE (which the assistant role
//   doesn't grant); ACTION_DIAL needs nothing and shows the number for you to tap Call. So: the dialer by default; a
//   direct call only after a spoken yes, with the Phone permission and both switches on; emergency numbers always the
//   dialer, with a sentence saying so.
// - No call is placed without a spoken yes after a read-back of who and which number ("Call Martine Martin, mobile,
//   ending 0101?"). Several matches: up to three spoken choices, then the read-back. A name learned from Cheogram, more
//   than three, or no usable answer twice: the call tool's own card on the screen, as when you type "call Mom" (it shows
//   the choices and the learned name for a tap). A Cheogram-only person has an XMPP address, which tel: can't call.
// - Locked: only in a trusted car session ("Unlock to call").

/** How a call was placed. Also the voice log's CAR_CALL a. */
enum class CallWay(override val id: Int, override val title: String) : LogCode {
    DIAL(1, "the dialer (you tap Call)"), CALL(2, "called after a spoken yes"),
}

/** A number's kind, as read and as a choice's words. */
enum class PhoneLabel(private val msg: Msg, val keys: Set<String>) {
    MOBILE(HandsFreeStrings.mobile, setOf("mobile", "cell", "cellulaire")),
    WORK(HandsFreeStrings.work, setOf("work", "travail", "bureau")),
    HOME(HandsFreeStrings.home, setOf("home", "maison", "domicile")),
    OTHER(HandsFreeStrings.other, emptySet());

    /** 1.1: its word without a language yet (« cellulaire », « domicile »). */
    val text: Phrase get() = msg()

    /** Its English word ("mobile"): what the call tool's argument and the router's label are matched with. */
    val en: String get() = text.en()

    fun word(lang: Lang): String = spoken(text, lang)
}

/**
 * One number someone can be called on. [learned]: the name came from a Cheogram notification (whoever sent it chose it).
 * [xmpp]: a Cheogram-only address, not a phone number. [contact]: the person it belongs to (Reach.contactId; null: the
 * name stands for the person). [toString] leaves the name and number out.
 */
data class PhoneCandidate(val name: String, val number: String, val label: PhoneLabel? = null, val learned: Boolean = false, val xmpp: Boolean = false,
    val contact: String? = null) {
    val digits: String get() = PhoneNumbers.digits(number)

    /**
     * 1.0 audit (physical-call-e164-plus-dropped): what is dialled, with the E.164 "+" kept ("+33612345678"); [digits] alone
     * would call 33612345678, a different or invalid number. [digits] stays for the read-back's last four.
     */
    val dialable: String get() = CallTarget.dialable(number)

    override fun toString(): String = "PhoneCandidate(label=$label, learned=$learned, xmpp=$xmpp)" // l10n: not text (toString, for the logs)
}

/** What the call setting and permission allow. */
data class CallRules(val setting: CallSetting = CallSetting.OPEN_DIALER, val hasCallPermission: Boolean = false, val callAfterSpokenYes: Boolean = true) {
    /** A direct call (ACTION_CALL) after the spoken yes, or the dialer. */
    val way: CallWay get() = if (setting == CallSetting.CALL_AFTER_YES && hasCallPermission && callAfterSpokenYes) CallWay.CALL else CallWay.DIAL

    /**
     * What a session's spoken call may do: "Call directly after a spoken yes" is car mode's (Settings › Car mode › Calls);
     * a headset session reads the call back too, then opens the dialer for you to tap Call.
     */
    fun forSession(car: Boolean): CallRules = if (car) this else copy(setting = CallSetting.OPEN_DIALER)
}

enum class CallRefuse { NOT_FOUND, XMPP_ONLY, LOCKED }
/** Why a call goes to the screen's card: a name learned from a notification, more than three numbers, no usable answer, or a phone lock's cover over the dialer. */
enum class CallOnScreen { LEARNED, TOO_MANY, NO_ANSWER, LOCK }

sealed class CallPlan {
    /** Read back [target] and wait for a yes; then call it [way]. */
    data class Confirm(val target: PhoneCandidate, val card: SpokenCard, val way: CallWay) : CallPlan()

    /** Up to three choices of who, spoken; a choice is then read back ([CallTarget.chosen]). */
    data class Choose(val options: List<PhoneCandidate>, val card: SpokenCard, val way: CallWay) : CallPlan()

    /**
     * polish-car-8 C-8.1: more than three numbers among two or three people: who first ("Marc Tremblay or Marc Dubois?"),
     * then that person's numbers ([CallNext.AskWhich]) or straight to the read-back when they have one.
     */
    data class ChooseWho(val people: List<List<PhoneCandidate>>, val card: SpokenCard, val way: CallWay) : CallPlan()

    /** An emergency number: the dialer with it (never ACTION_CALL), and [say]. */
    data class Emergency(val number: String, val say: String) : CallPlan()

    /** Not by voice: say [say], and the call tool's card shows on the screen (choices, the learned name), as outside a session. */
    data class OnScreen(val say: String, val why: CallOnScreen) : CallPlan()

    data class Refuse(val say: String, val why: CallRefuse) : CallPlan()
}

/** After an answer to a call card. */
sealed class CallNext {
    /** Place it: ACTION_CALL for [CallWay.CALL], ACTION_DIAL for [CallWay.DIAL] (you tap Call). */
    data class Place(val number: String, val way: CallWay) : CallNext()
    data class Ask(val plan: CallPlan.Confirm) : CallNext()
    /** The person picked at a who question has two or three numbers: which one. */
    data class AskWhich(val plan: CallPlan.Choose) : CallNext()
    data class Cancelled(val say: String) : CallNext()
    data object Reread : CallNext()
    data class AskAgain(val say: String) : CallNext()
    /** No usable answer twice ([why] NO_ANSWER), or a person picked with more than three numbers: say [say], and the call tool's card shows on the screen. */
    data class OnScreen(val say: String, val why: CallOnScreen = CallOnScreen.NO_ANSWER) : CallNext()
}

object CallTarget {
    /** What confirms a call besides yes (plain words: no accents or apostrophes, as SpokenChoice reads them). */
    val CALL_WORDS = listOf("call", "call her", "call him", "call them", "call it", "dial", "dial it", "place the call", "appelle", "appelle la", "appelle le",
        "appelle les", "compose", "lance lappel", "fais lappel")

    val UNLOCK_TO_CALL = Line(HandsFreeStrings.unlockToCall())
    val NO_XMPP = Line(HandsFreeStrings.noXmpp())
    val NO_CALL = Line(HandsFreeStrings.noCall())
    val TOO_MANY = Line(HandsFreeStrings.tooMany())
    val CHECK_ON_SCREEN = Line(HandsFreeStrings.checkOnScreen())
    val ON_SCREEN = Line(HandsFreeStrings.onScreen())

    fun notFound(name: String, lang: Lang): String = spoken(HandsFreeStrings.noNumber("name" to name), lang)

    /** "I can't place emergency calls. The dialer is open with 911; tap Call." */
    fun emergency(number: String, lang: Lang): String = spoken(HandsFreeStrings.emergency("number" to number), lang)

    /**
     * The plan for "call [asked]" with [candidates] found for it (People and contacts; empty when [asked] is a number).
     * [isEmergency]: PhoneNumberUtils.isEmergencyNumber in the app, [EmergencyNumbers.basic] where that isn't available.
     */
    fun plan(asked: String, candidates: List<PhoneCandidate>, rules: CallRules, locked: Boolean, trusted: Boolean, lang: Lang,
        isEmergency: (String) -> Boolean): CallPlan {
        val spoken = dialable(asked).takeIf { PhoneNumbers.digits(it).length >= 2 && asked.none { c -> c.isLetter() } }
        val all = if (spoken != null) listOf(PhoneCandidate(spoken, spoken)) else candidates
        // Emergency first, locked or not: the dialer with the number, never a direct call.
        all.firstOrNull { !it.xmpp && it.digits.isNotEmpty() && isEmergency(it.digits) }?.let { return CallPlan.Emergency(it.digits, emergency(it.digits, lang)) }
        if (locked && !trusted) return CallPlan.Refuse(UNLOCK_TO_CALL.get(lang), CallRefuse.LOCKED)
        // 1.0 audit (physical-car-trusted-any-number): the trusted car session calls People and contacts only; a number
        // said aloud (a premium-rate one, abroad) needs the phone unlocked.
        if (locked && spoken != null) return CallPlan.Refuse(UNLOCK_TO_CALL.get(lang), CallRefuse.LOCKED)
        val phones = all.filter { !it.xmpp && it.digits.length >= 3 }
        if (phones.isEmpty()) {
            return if (all.any { it.xmpp }) CallPlan.Refuse(NO_XMPP.get(lang), CallRefuse.XMPP_ONLY)
            else CallPlan.Refuse(notFound(asked.trim(), lang), CallRefuse.NOT_FOUND)
        }
        if (phones.any { it.learned }) return CallPlan.OnScreen(CHECK_ON_SCREEN.get(lang), CallOnScreen.LEARNED)
        if (phones.size > SpokenCards.MAX_SPOKEN) return byPerson(asked, phones, rules.way, lang)
        if (phones.size == 1) return confirm(phones[0], rules.way, lang)
        val labels = phones.map { label(it, lang) }
        val options = phones.mapIndexed { i, p ->
            // Two choices that read the same say their last digits.
            val l = if (labels.count { it == labels[i] } > 1) "${labels[i]}, ${ending(p, lang)}" else labels[i]
            SpokenOption(l, p.label?.keys ?: emptySet())
        }
        val action = spoken(HandsFreeStrings.callWho("who" to asked.trim()), lang)
        val card = SpokenCard(action, options, CardAnswer.Waiting(options.size, AskWhy.WHO), spokenWho = true, confirmWords = CALL_WORDS, personal = true, carFunction = true)
        return CallPlan.Choose(phones, card, rules.way)
    }

    /**
     * More than three numbers: by person (the contact, else the name). One person: its own line and the screen. Two or
     * three people: who, aloud. More than three, or two with the same name (a voice can't tell them apart): the screen.
     */
    private fun byPerson(asked: String, phones: List<PhoneCandidate>, way: CallWay, lang: Lang): CallPlan {
        val people = phones.groupBy { it.contact ?: it.name.trim().lowercase(Locale.ROOT) }.values.toList()
        val names = people.map { it[0].name.trim() }
        if (people.size == 1) return CallPlan.OnScreen(tooManyNumbers(names[0].ifEmpty { asked.trim() }, lang), CallOnScreen.TOO_MANY)
        if (people.size > SpokenCards.MAX_SPOKEN || names.any { it.isEmpty() } || names.map { it.lowercase(Locale.ROOT) }.distinct().size < names.size) {
            return CallPlan.OnScreen(TOO_MANY.get(lang), CallOnScreen.TOO_MANY)
        }
        val options = names.map { SpokenOption(it, emptySet()) }
        val action = spoken(HandsFreeStrings.callWho("who" to asked.trim()), lang)
        val card = SpokenCard(action, options, CardAnswer.Waiting(options.size, AskWhy.WHO), spokenWho = true, confirmWords = CALL_WORDS, personal = true, carFunction = true)
        return CallPlan.ChooseWho(people, card, way)
    }

    /** "Martine Martin has more than three numbers. Pick one on the screen, or say which kind, like mobile or work." */
    private fun tooManyNumbers(who: String, lang: Lang): String = spoken(HandsFreeStrings.tooManyNumbers("who" to who), lang)

    /** The person picked at a who question ([numbers], all theirs): the read-back, which of two or three, or the screen. */
    private fun picked(numbers: List<PhoneCandidate>, way: CallWay, lang: Lang): CallNext = when {
        numbers.size == 1 -> CallNext.Ask(confirm(numbers[0], way, lang))
        numbers.size <= SpokenCards.MAX_SPOKEN -> CallNext.AskWhich(whichNumber(numbers, way, lang))
        else -> CallNext.OnScreen(tooManyNumbers(numbers[0].name.trim(), lang), CallOnScreen.TOO_MANY)
    }

    /** "Call Marc Dubois: mobile or work?": one person's numbers by kind; two of a kind say their last digits. */
    private fun whichNumber(numbers: List<PhoneCandidate>, way: CallWay, lang: Lang): CallPlan.Choose {
        val words = numbers.map { p -> p.label?.word(lang) ?: ending(p, lang) }
        val options = numbers.mapIndexed { i, p ->
            val l = if (words.count { it == words[i] } > 1 && p.label != null) "${words[i]}, ${ending(p, lang)}" else words[i]
            SpokenOption(l, p.label?.keys ?: emptySet())
        }
        val action = spoken(HandsFreeStrings.callWho("who" to numbers[0].name.trim()), lang)
        val card = SpokenCard(action, options, CardAnswer.Waiting(options.size, AskWhy.WHO), spokenWho = true, confirmWords = CALL_WORDS, personal = true, carFunction = true)
        return CallPlan.Choose(numbers, card, way)
    }

    /**
     * A session's call during a phone lock with the screen unlocked ([lockOn]). The dialer you'd tap Call in is covered, so
     * a plan that would open it goes to the call tool's card, whose Call places it (CallPlacer.lockDirect); the tap is the
     * same one. Car mode's direct call after a yes and an emergency number (the phone's own emergency dialer) stay as planned.
     */
    fun duringLock(plan: CallPlan, lockOn: Boolean, lang: Lang): CallPlan {
        // Every plan type named, so a new one can't skip the lock card (fail closed).
        val way = when (plan) {
            is CallPlan.Confirm -> plan.way
            is CallPlan.Choose -> plan.way
            is CallPlan.ChooseWho -> plan.way
            is CallPlan.Emergency, is CallPlan.OnScreen, is CallPlan.Refuse -> null
        }
        return if (lockOn && way == CallWay.DIAL) CallPlan.OnScreen(ON_SCREEN.get(lang), CallOnScreen.LOCK) else plan
    }

    /** The read-back card for [target]. */
    fun confirm(target: PhoneCandidate, way: CallWay, lang: Lang): CallPlan.Confirm =
        CallPlan.Confirm(target, SpokenCard(readBack(target, lang), confirmWords = CALL_WORDS, personal = true, carFunction = true), way)

    /** "Call Martine Martin, mobile, ending 0101" / "Appeler Martine Martin, cellulaire, qui finit par 0101". */
    fun readBack(c: PhoneCandidate, lang: Lang): String {
        val who = c.name.trim().ifEmpty { c.digits }
        val ending = HandsFreeStrings.ending("digits" to c.digits.takeLast(4))
        val p = c.label?.takeIf { it != PhoneLabel.OTHER }?.let { HandsFreeStrings.readBackLabel("who" to who, "label" to it.text, "ending" to ending) }
            ?: HandsFreeStrings.readBack("who" to who, "ending" to ending)
        return spoken(p, lang)
    }

    private fun label(c: PhoneCandidate, lang: Lang): String =
        c.label?.takeIf { it != PhoneLabel.OTHER }?.let { spoken(HandsFreeStrings.whoLabel("who" to c.name.trim(), "label" to it.text), lang) } ?: c.name.trim()

    private fun ending(c: PhoneCandidate, lang: Lang): String = spoken(HandsFreeStrings.ending("digits" to c.digits.takeLast(4)), lang)

    /** [a], the answer to [plan] (Confirm or Choose), after [tries] unusable answers and [rereads] re-reads. */
    fun answer(plan: CallPlan, a: SpokenAnswer, tries: Int, rereads: Int, lang: Lang): CallNext {
        val choices = when (plan) {
            is CallPlan.Choose -> plan.options.size
            is CallPlan.ChooseWho -> plan.people.size
            else -> 0
        }
        return when (val step = SpokenChoice.next(a, tries, rereads, choices, lang)) {
            SpokenStep.Confirm -> when (plan) {
                is CallPlan.Confirm -> CallNext.Place(plan.target.dialable, plan.way)
                else -> CallNext.AskAgain(SpokenCards.hint(choices, lang))
            }
            is SpokenStep.Choose -> when (plan) {
                is CallPlan.Choose -> plan.options.getOrNull(step.index)?.let { CallNext.Ask(confirm(it, plan.way, lang)) }
                    ?: CallNext.AskAgain(SpokenCards.hint(choices, lang))
                is CallPlan.ChooseWho -> plan.people.getOrNull(step.index)?.let { picked(it, plan.way, lang) }
                    ?: CallNext.AskAgain(SpokenCards.hint(choices, lang))
                else -> CallNext.AskAgain(SpokenCards.hint(0, lang))
            }
            SpokenStep.Decline -> CallNext.Cancelled(NO_CALL.get(lang))
            SpokenStep.Reread -> CallNext.Reread
            is SpokenStep.AskAgain -> CallNext.AskAgain(step.say)
            is SpokenStep.Hold -> CallNext.OnScreen(ON_SCREEN.get(lang))
        }
    }

    /** A tel: link's number part (digits, with a leading + kept). */
    fun dialable(number: String): String {
        val t = number.trim()
        return (if (t.startsWith("+")) "+" else "") + PhoneNumbers.digits(t)
    }
}

/**
 * A fallback list of emergency numbers by region, for where PhoneNumberUtils.isEmergencyNumber can't be asked (tests, a
 * seam). The platform's answer is the one that counts; this only errs towards the dialer (a number listed here is never
 * called directly).
 */
object EmergencyNumbers {
    private val EVERYWHERE = setOf("112", "911")
    private val BY_REGION: Map<String, Set<String>> = mapOf(
        "CA" to setOf("911"), "US" to setOf("911"),
        "FR" to setOf("15", "17", "18", "112", "114", "115", "119", "191", "196", "197"),
        "GB" to setOf("999", "112"), "AU" to setOf("000", "112"), "NZ" to setOf("111"), "MX" to setOf("911", "065", "066", "060"),
        "DE" to setOf("110", "112"), "BE" to setOf("100", "101", "112"), "CH" to setOf("117", "118", "144", "112"),
    )

    fun basic(number: String, region: String?): Boolean {
        val d = PhoneNumbers.digits(number)
        if (d.isEmpty()) return false
        val list = EVERYWHERE + (BY_REGION[region?.uppercase(Locale.ROOT)] ?: emptySet())
        return d in list
    }
}
