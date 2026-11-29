// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.TurnStrings

/**
 * fix-everyday-143 (phone-142-everyday, 14 Nov 2026): "turn on the flashlight", then "turn it off", showed a card while
 * "turn off the flashlight" acted at once, and « éteins-la » wasn't understood. A pronoun switch right after Robot turned
 * the flashlight on or off (the last reply's own action) means the flashlight: the model gets the words in full
 * (FollowUps.said, fix-timers-143-b), so the light counts as asked (ToolRouter.asked) and acts as the full words do. Nothing else carries over. With
 * nothing before it in the conversation, Robot asks what, in its own plain words ([what]).
 */
object LightFollowUp {
    private val EN = Regex("""^(?:please )?(?:can you |could you )?(?:turn|switch|shut|put|flip) (?:it|that) (?:back )?(on|off)(?: again)?(?: please)?$""") // l10n: not text (a pattern)
    private val FR = Regex("""^(?:peux tu |tu peux )?(eteins|eteindre|ferme|fermer|allume|allumer|rallume|rallumer) (?:la|le)(?: stp| svp| s il te plait)?$""") // l10n: not text (a pattern)

    /** On (true) or off (false) when [question] switches "it" with no thing named; [fr] when it's French; else null (FollowUps' table). */
    internal fun switch(question: String): Pair<Boolean, Boolean>? {
        val t = norm(question)
        EN.matchEntire(t)?.let { return (it.groupValues[1] == "on") to false }
        FR.matchEntire(t)?.let { return !(it.groupValues[1].startsWith("etein") || it.groupValues[1].startsWith("ferm")) to true }
        return null
    }

    /** "What do you want me to turn off?" for a switch with no reply before it in the conversation, or null. */
    fun what(question: String, history: List<ChatTurn>): Phrase? {
        val (on, _) = switch(question) ?: return null
        if (history.any { it.role == TurnRole.ASSISTANT }) return null
        return if (on) TurnStrings.whatOn() else TurnStrings.whatOff()
    }

    internal fun norm(s: String): String =
        Fold.plain(s).replace(Regex("[^a-z0-9]+"), " ").trim() // l10n: not text (a pattern)
}

/**
 * fix-everyday-143: "what can you do" / « qu'est-ce que tu peux faire » got the model's generic answer (stories and
 * poems), naming nothing on the phone. Robot's own short answer instead, in the turn's language: what the setup guide's
 * pages cover (GuideStep FILES_LISTS, YOUR_DAY, PEOPLE, MESSAGES, HEADSET_CAR, CAN_DO; CanDoTest checks them), and where the guide is.
 */
object CanDo {
    private val ASKS = setOf("what can you do", "what else can you do", "what can robot do", "what are you able to do", "what can i ask you",
        "what can you help me with", "what can you help with", "what do you do", "what are your features",
        "qu est ce que tu peux faire", "que peux tu faire", "tu peux faire quoi", "qu est ce que tu sais faire", "que sais tu faire",
        "tu sais faire quoi", "qu est ce que robot peut faire") // l10n: not text (patterns)
    private val LEAD = Regex("""^(?:hey robot |robot |so |alors |ok |okay )+""") // l10n: not text (a pattern)
    private val TAIL = Regex(""" (?:for me|pour moi|exactly|exactement|robot)$""") // l10n: not text (a pattern)

    // fix-phone-143-rc1 (EVD-4): texting forms of this question (wat, u, cn; koi, px), word for word, for this question only.
    private val TEXTING = mapOf("u" to "you", "ya" to "you", "ur" to "your", "wat" to "what", "wut" to "what", "wht" to "what", "cn" to "can", // l10n: not text (patterns)
        "r" to "are", "4" to "for", "koi" to "quoi", "px" to "peux", "peu" to "peux", "ke" to "que", "keske" to "qu est ce que", // l10n: not text (patterns)
        "kesk" to "qu est ce que") // l10n: not text (patterns)

    fun asked(question: String): Boolean =
        LightFollowUp.norm(question).split(' ').joinToString(" ") { TEXTING[it] ?: it }.replace(LEAD, "").replace(TAIL, "") in ASKS

    fun reply(question: String): Phrase? = if (asked(question)) TurnStrings.canDo() else null
}
