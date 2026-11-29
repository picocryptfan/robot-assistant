// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.content.Context
import app.heyrobot.core.HomeTime
import app.heyrobot.core.RLog
import app.heyrobot.core.writeAtomic
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.time.ZoneId

// Main and :voice. feat-home-time: your home time zone (core HomeTime), files/robot/home_time.json, never settings.json.
// Home's card reads it as the page comes back (Android moves the process's default zone on ACTION_TIMEZONE_CHANGED, so
// ZoneId.systemDefault() is the phone's zone now); "what time is it at home" reads it in :voice. Either may write the first
// zone seen, so each write is a read, change and write under a file lock, as HomeSettingsStore's. Not in the backup: on a
// new phone home is the zone it first sees, changeable in Settings › Display.
object HomeTimeStore {
    fun file(ctx: Context): File = File(Paths.dir(ctx), HomeTime.FILE)

    fun current(ctx: Context): HomeTime = try {
        val f = file(ctx)
        HomeTime.fromJson(if (f.isFile) f.readText() else null)
    } catch (t: Throwable) {
        RLog.w("home_time_read", t)
        HomeTime()
    }

    /** The file with the phone on [phone]: the first zone seen kept as home, a hide forgotten back home (written only when it changes). */
    fun seen(ctx: Context, phone: ZoneId = ZoneId.systemDefault()): HomeTime =
        current(ctx).let { now -> if (now.seen(phone) == now) now else update(ctx) { it.seen(phone) } ?: now.seen(phone) }

    private const val LOCK = "home_time.lock" // l10n: not text (a file name)

    @Synchronized
    fun update(ctx: Context, change: (HomeTime) -> HomeTime): HomeTime? = try {
        val f = file(ctx).apply { parentFile?.mkdirs() }
        FileChannel.open(File(f.parentFile, LOCK).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { ch ->
            ch.lock().use { change(current(ctx)).also { writeAtomic(f, it.toJson()) } }
        }
    } catch (t: Throwable) {
        RLog.w("home_time_write", t)
        null
    }
}
