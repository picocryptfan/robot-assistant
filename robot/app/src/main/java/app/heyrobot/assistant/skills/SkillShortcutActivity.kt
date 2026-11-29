// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.skills

import android.app.Activity
import android.os.Bundle
import app.heyrobot.assistant.RobotVoiceService
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.core.skills.SkillShortcut
import app.heyrobot.sys.SkillFiles
import app.heyrobot.sys.SkillIntents
import java.security.SecureRandom

/**
 * VOICE PROCESS, not exported (Skills 1.2, skills-design §4.6, C10). A skill's home-screen shortcut ("Add to home screen" on
 * its page in Settings, sys SkillPins) opens this window: a pinned shortcut is started by Android as Robot itself, so no
 * other app can start it, and its intent carries the skill's id, its name and a secret kept only in the shortcut and in
 * skills_state.json. Shows nothing: core SkillShortcut checks the secret, then this asks the assistant service to show the
 * panel with a one-time token for what it found, the skill's card (never its steps, even at Just do it) or only a line.
 * PanelSkills.onShow uses the token up; a locked phone gets the panel's locked line, as a skill said by name does.
 */
class SkillShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent?.action == SkillIntents.ACTION_SHORTCUT) {
            VoiceHub.init(this)
            val open = try {
                val store = SkillFiles.store(applicationContext)
                SkillShortcut.open(store.file(), store.state(), intent.getStringExtra(SkillIntents.EXTRA_SKILL),
                    intent.getStringExtra(SkillIntents.EXTRA_NAME), intent.getStringExtra(SkillIntents.EXTRA_SECRET))
            } catch (_: Throwable) {
                SkillShortcut.unreadable()
            }
            val token = put(open)
            val shown = RobotVoiceService.instance?.show(RobotVoiceService.SRC_APP, Bundle().apply { putString(SkillIntents.ARG_SHORTCUT, token) }) == true
            if (!shown) {
                take(token)
                app.heyrobot.ui.common.RobotToast.show(this, getString(app.heyrobot.R.string.panel_couldnt_open_assistant))
            }
        }
        finish()
    }

    companion object {
        /** What a tap found, by one-time token (128 bits), kept only in :voice's memory for a minute. */
        private val pending = HashMap<String, Pair<Long, SkillShortcut.Open>>()
        private const val TTL_MS = 60_000L
        private val random = SecureRandom()

        private fun put(o: SkillShortcut.Open): String = SkillShortcut.newSecret(random).also { t ->
            synchronized(pending) {
                val now = System.currentTimeMillis()
                pending.entries.removeAll { it.value.first <= now }
                pending[t] = (now + TTL_MS) to o
            }
        }

        /** What [token] found, used up; null when it is unknown, used or past its minute. */
        fun take(token: String): SkillShortcut.Open? = synchronized(pending) { pending.remove(token) }?.takeIf { it.first > System.currentTimeMillis() }?.second
    }
}
