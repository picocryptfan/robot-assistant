// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import app.heyrobot.core.RLog
import app.heyrobot.core.skills.Skill
import app.heyrobot.core.skills.SkillShortcut

/**
 * MAIN PROCESS (Skills 1.2, skills-design §4.6). "Add to home screen" on a skill's page: Android's pin request for a
 * shortcut to :voice's SkillShortcutActivity (named by class, not exported), carrying the skill's id, its name and its
 * secret. The secret is written to skills_state.json under skills.lock first (core SkillShortcut.withSecret: a skill that
 * has one keeps it, so a shortcut already on the home screen goes on working). A shortcut already pinned is updated in place
 * (UPDATED): a pin request for an id that exists keeps its old intent (ShortcutManager.requestPinShortcut: an existing
 * shortcut "only needs to have an ID"), so a renamed skill's shortcut would go on saying it was renamed. Blocking file
 * work: call it off the main thread.
 */
object SkillPins {
    enum class Result { ASKED, UPDATED, UNSUPPORTED, FAILED }

    fun pin(ctx: Context, s: Skill): Result {
        val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return Result.UNSUPPORTED
        if (!sm.isRequestPinShortcutSupported) return Result.UNSUPPORTED
        return try {
            val secret = SkillFiles.store(ctx).editState { SkillShortcut.withSecret(it, s.id) }?.shortcuts?.get(s.id) ?: return Result.FAILED
            val intent = Intent(SkillIntents.ACTION_SHORTCUT).setClassName(ctx.packageName, SkillIntents.SHORTCUT_ACTIVITY)
                .putExtra(SkillIntents.EXTRA_SKILL, s.id).putExtra(SkillIntents.EXTRA_NAME, s.name).putExtra(SkillIntents.EXTRA_SECRET, secret)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val info = ShortcutInfo.Builder(ctx, SkillShortcut.shortcutId(s.id)).setShortLabel(s.name).setLongLabel(s.name)
                .setIcon(Icon.createWithResource(ctx, app.heyrobot.R.drawable.ic_robot)).setIntent(intent).build()
            place(sm.pinnedShortcuts.any { it.id == info.id }, { sm.updateShortcuts(listOf(info)) }, { sm.requestPinShortcut(info, null) })
        } catch (t: Throwable) {
            RLog.w("skill_pin", t)
            Result.FAILED
        }
    }

    /**
     * Review L8: ShortcutManager says only that some home app holds the pin ([pinned]: pinnedShortcuts, any home app), not
     * which; only the default home app may ask LauncherApps. So a pinned shortcut is updated in place, then the pin is asked
     * for anyway: a home app that holds it already shows no dialog (AOSP's pin request), and one that doesn't (you switched
     * home apps) shows its dialog as before. UPDATED ("up to date") only when it was pinned and the update took.
     */
    internal fun place(pinned: Boolean, update: () -> Boolean, request: () -> Boolean): Result {
        val updated = pinned && update()
        val asked = request()
        return when { pinned -> if (updated) Result.UPDATED else Result.FAILED; asked -> Result.ASKED; else -> Result.FAILED }
    }
}
