// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.skills

import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.SkillStrings
import app.heyrobot.core.i18n.UiStrings
import java.security.MessageDigest
import java.security.SecureRandom

// Pure. Skills 1.2, "Add to home screen" (skills-design §4.6, C10). A skill's home-screen shortcut carries the skill's id,
// its name when it was added and a random secret (128 bits, hex) kept only in the shortcut and in skills_state.json. Its
// tap opens the panel with the skill's card, never its steps, even at Just do it: [open] decides what the panel shows,
// SkillPolicy.shortcut keeps the card. No secret, a wrong one, a deleted skill or a renamed one opens only a line.

object SkillShortcut {
    /** The secret's length in hex digits (16 random bytes). */
    const val SECRET_LENGTH = 32
    private val SECRET = Regex("[0-9a-f]{$SECRET_LENGTH}")

    /** The shortcut's id for Android (one per skill: adding it again updates the same shortcut). */
    fun shortcutId(skillId: String): String = "skill_$skillId" // l10n: not text (a shortcut id)

    fun newSecret(random: SecureRandom = SecureRandom()): String =
        ByteArray(SECRET_LENGTH / 2).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) } // l10n: not text (a random secret)

    fun validSecret(s: String?): Boolean = s != null && SECRET.matches(s)

    /** [state] with [skillId]'s secret: the one it has (a shortcut already added keeps working), or a new one. */
    fun withSecret(state: SkillState, skillId: String, random: SecureRandom = SecureRandom()): SkillState =
        if (validSecret(state.shortcuts[skillId])) state else state.copy(shortcuts = state.shortcuts + (skillId to newSecret(random)))

    /** What a shortcut's tap opens. */
    sealed class Open {
        /** The skill's card (never its steps). */
        data class Card(val skill: Skill) : Open()
        /** Only a line: the skill is gone, was renamed, or the shortcut's secret doesn't match. */
        data class Line(val why: Phrase, val code: SkillRunCode) : Open()
    }

    /**
     * What the shortcut with [skillId], [name] and [secret] opens, with [skills] (your own, from skills.json) and [state]
     * (skills_state.json) as they are now.
     */
    fun open(skills: List<Skill>, state: SkillState, skillId: String?, name: String?, secret: String?): Open {
        val s = skills.firstOrNull { it.id == skillId } ?: return Open.Line(gone(), SkillRunCode.SHORTCUT_GONE)
        val kept = state.shortcuts[s.id]
        if (!validSecret(secret) || kept == null || !MessageDigest.isEqual(kept.toByteArray(), secret!!.toByteArray()))
            return Open.Line(SkillStrings.shortcutWrong("page" to UiStrings.inSettings(UiStrings.skills)), SkillRunCode.SHORTCUT_WRONG)
        if (name != s.name) return Open.Line(SkillStrings.shortcutRenamed("name" to s.name, "page" to UiStrings.inSettings(UiStrings.skills)),
            SkillRunCode.SHORTCUT_RENAMED)
        return Open.Card(s)
    }

    /** [open] on skills.json as read: one Robot can't read (damaged, or from a newer Robot) is not a deleted skill. */
    fun open(file: SkillFile, state: SkillState, skillId: String?, name: String?, secret: String?): Open {
        if (file !is SkillFile.Ok) return unreadable()
        // A skill entry left out as unreadable (damaged, or a step from a newer Robot) may be this one: not "deleted".
        if (file.dropped > 0 && file.skills.none { it.id == skillId }) return skipped()
        return open(file.skills, state, skillId, name, secret)
    }

    /** The shortcut's skill isn't among those Robot could read, and some couldn't be read. */
    fun skipped(): Open.Line = Open.Line(SkillStrings.shortcutSkipped("page" to UiStrings.inSettings(UiStrings.skills)), SkillRunCode.SHORTCUT_SKIPPED)

    fun gone(): Phrase = SkillStrings.shortcutGone()

    /** The skills or their state couldn't be read for a tap. */
    fun unreadable(): Open.Line = Open.Line(SkillStrings.shortcutUnreadable("page" to UiStrings.inSettings(UiStrings.skills)), SkillRunCode.SHORTCUT_UNREADABLE)

    /** The panel got a tap's token that was used or past its minute. */
    fun expired(): Open.Line = Open.Line(SkillStrings.shortcutExpired(), SkillRunCode.SHORTCUT_EXPIRED)
}
