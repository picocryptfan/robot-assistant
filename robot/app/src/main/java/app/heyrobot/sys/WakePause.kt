// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.content.Context
import app.heyrobot.core.readOrNull
import app.heyrobot.core.writeAtomic
import org.json.JSONObject
import java.io.File

// Idea 28: Home's low-battery card pauses the wake word until the next charge. Its own file (settings stay at schema 13),
// written by the main app, read by the voice process (VoiceHub), removed when the charger is plugged in.
object WakePause {
    private fun file(ctx: Context) = File(ctx.filesDir, "wake_pause.json")

    /** The battery level when the pause was set; null: no pause. One that no longer counts (BatteryHours.pauseLevel) is deleted. */
    fun level(ctx: Context): Int? {
        val text = try { readOrNull(file(ctx)) } catch (_: Exception) { null } ?: return null
        return app.heyrobot.core.BatteryHours.pauseLevel(text, System.currentTimeMillis()).also { if (it == null) clear(ctx) }
    }

    fun set(ctx: Context, percent: Int) {
        try { writeAtomic(file(ctx), JSONObject().put("percent", percent).put("at", System.currentTimeMillis()).toString()) } catch (_: Exception) {}
    }

    fun clear(ctx: Context) { try { file(ctx).delete() } catch (_: Exception) {} }
}
