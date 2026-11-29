// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import app.heyrobot.core.BatteryHours
import app.heyrobot.core.readOrNull
import app.heyrobot.core.readTextForUpdate
import app.heyrobot.core.withFileLock
import app.heyrobot.core.writeAtomic
import java.io.File

// Idea 28: the battery level's change points (core BatteryHours), kept 48 hours in battery_hours.json, written by the voice
// process from the sticky ACTION_BATTERY_CHANGED it already gets while it runs, and when you ask. No permission, no
// wake-up of its own. Home's card keeps which discharge it was shown for in battery_card.json.
object BatteryLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "battery_hours.json")
    private fun cardFile(ctx: Context) = File(ctx.filesDir, "battery_card.json")
    @Volatile private var last: BatteryHours.Reading? = null

    fun readings(ctx: Context): List<BatteryHours.Reading> = BatteryHours.fromJson(readOrNull(file(ctx)))

    /** From a battery broadcast: nothing written unless the level or charging changed. */
    fun record(ctx: Context, i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (level < 0) return
        record(ctx, level * 100 / scale, plugged(i))
    }

    /** The one rule for "on the charger" here, in PhoneInfo and in VoiceHub: plugged in, filling or not (a dock holding 80 %). */
    fun plugged(i: Intent?): Boolean = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    @Synchronized
    fun record(ctx: Context, percent: Int, charging: Boolean) {
        val prev = last
        if (prev != null && prev.percent == percent && prev.charging == charging) return
        val r = BatteryHours.Reading(System.currentTimeMillis(), percent, charging)
        last = r
        try { write(ctx.filesDir, r) } catch (_: Exception) {}
    }

    /**
     * Both processes write the record (the voice process, and the main app when you ask), each through the one temp file
     * writeAtomic uses: under one file lock, so two writes never mix in it and neither loses the other's row.
     */
    internal fun write(dir: File, r: BatteryHours.Reading, read: (File) -> ByteArray = File::readBytes) = withFileLock(File(dir, "battery_hours.lock")) {
        val f = File(dir, "battery_hours.json")
        // A read that fails (anything but "no file yet") throws, and the row is skipped: never a write over the 48 hours.
        val h = BatteryHours.fromJson(readTextForUpdate(f, read))
        val next = BatteryHours.record(h, r)
        if (next != h) writeAtomic(f, BatteryHours.toJson(next))
    }

    fun cardShownFor(ctx: Context): Long? = readOrNull(cardFile(ctx))?.trim()?.toLongOrNull()

    fun markCard(ctx: Context, discharge: Long?) {
        try { if (discharge == null) cardFile(ctx).delete() else writeAtomic(cardFile(ctx), discharge.toString()) } catch (_: Exception) {}
    }
}
