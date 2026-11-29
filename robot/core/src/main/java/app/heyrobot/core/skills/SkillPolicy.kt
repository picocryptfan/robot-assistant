// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.skills

import app.heyrobot.core.ToolName
import app.heyrobot.core.i18n.LockStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.SkillStrings
import app.heyrobot.core.i18n.TurnStrings
import app.heyrobot.core.i18n.UiStrings

// Pure. Whether a skill may run, and with what card (plan §7.3, D6). The skill's card only ever adds to the steps' own:
// each step still goes through the approval gate with its own card (SkillRun), so no level here is weaker than a step.
// Off never runs; nothing runs on a locked phone (a phone lock says it closes it); a skill needing attention (a step's
// connection, app or script is gone, connections plan §5.2) doesn't run; Ask first shows the skill's card, which only a
// tap answers when the skill came from content or a message is in the conversation; Just do it shows none.

sealed class SkillGo {
    /** Not run: what Robot says. */
    data class Refused(val why: Phrase) : SkillGo()

    /** The skill's card first ([tapOnly]: a spoken yes doesn't answer it), then the steps. */
    data class Card(val tapOnly: Boolean) : SkillGo()

    /** The steps at once, each with its own gate and card. */
    data object Run : SkillGo()
}

object SkillPolicy {
    /**
     * [locked]: Assistant.locked (a phone lock counts); [phoneLock]: a phone lock is on. [messages]: a message someone
     * sent is in the conversation (MessageTaint.active).
     */
    fun decide(s: Skill, locked: Boolean, phoneLock: Boolean, messages: Boolean, links: SkillLinks = SkillLinks.NONE): SkillGo = when {
        s.level == SkillLevel.OFF -> SkillGo.Refused(SkillStrings.isOff("name" to s.name, "page" to UiStrings.inSettings(UiStrings.skills)))
        locked -> SkillGo.Refused(if (phoneLock) LockStrings.closedNow() else TurnStrings.unlockThenAsk())
        // Connections plan §5.2: a step whose connection, app or script is gone (or not built yet, C1) keeps the whole skill from running.
        SkillCheck.attention(s, links).isNotEmpty() -> SkillGo.Refused(needsAttention(s))
        s.level == SkillLevel.ASK_FIRST || s.provenance.fromContent -> SkillGo.Card(tapOnly = s.provenance.fromContent || messages)
        else -> SkillGo.Run
    }

    /**
     * Skills 1.2: a home-screen shortcut's tap shows the card even at Just do it (design §4.6), and as at Ask first only a
     * tap answers it while a message someone sent is in the conversation ([messages]); a refusal stays one.
     */
    fun shortcut(go: SkillGo, messages: Boolean): SkillGo = if (go == SkillGo.Run) SkillGo.Card(tapOnly = messages) else go

    /** "“Good night” needs attention. Check its steps in Settings › Skills." */
    fun needsAttention(s: Skill): Phrase = SkillStrings.needsAttention("name" to s.name, "page" to UiStrings.inSettings(UiStrings.skills))

    /**
     * What a step's gate is told (D5): the conversation's content ([untrusted]), and that you asked for the step only when
     * your words named the skill ([named]). A skill made from content brings content of its own: its steps' details came
     * from text Robot didn't write.
     */
    fun untrusted(s: Skill, untrusted: Boolean): Boolean = untrusted || s.provenance.fromContent

    /** auto-open-plan §2: the apps a skill's open step may open without asking; none for a skill made from content. */
    fun opens(s: Skill, ticked: Set<String>): Set<String> = if (s.provenance.fromContent) emptySet() else ticked

    fun asked(tool: ToolName?, named: Boolean): Set<ToolName> = if (named && tool != null) setOf(tool) else emptySet()

    /** What a locked phone says to teaching, saving or deleting ([change]), or to listing and asking about skills. */
    fun lockedLine(change: Boolean, phoneLock: Boolean): Phrase = when {
        phoneLock -> LockStrings.closedNow()
        change -> SkillStrings.unlockChange()
        else -> SkillStrings.unlockSee()
    }
}
