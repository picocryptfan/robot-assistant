// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.heyrobot.core.AlarmClocks
import android.provider.AlarmClock
import app.heyrobot.core.NextFire
import app.heyrobot.core.RLog
import app.heyrobot.core.RoutineSchedule
import app.heyrobot.core.RoutineStore
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import java.time.ZonedDateTime

// Main and voice processes (0.8). Routines' files are core RoutineStore's, in files/robot next to settings.json, changed
// under a lock both processes take: the main app's Settings › Routines and the :voice process (a routine saved or deleted
// by voice, Ready cards, brief reminders, the run ledger). The one exact alarm for the next time routine is set from here
// by whichever process changed something; the receiver it rings is in :voice, named by its class (the main process never
// refers to the assistant's classes).

object RoutineFiles {
    fun store(ctx: Context): RoutineStore = RoutineStore(Paths.dir(ctx))

    /** [MAIN] Settings › Routines changed something: :voice reloads its receivers, and the next alarm is set again. */
    fun changed(ctx: Context) {
        Cmd.send(ctx, Cmd.ROUTINES)
        RoutineAlarms.arm(ctx)
    }
}

/**
 * Idea 33, both processes: the brief's skips (core BriefSkips, brief_skips.json under the routines' lock). :voice counts
 * each brief as it ends, off the main thread; the home page's card answers it; Settings › Routines puts a part back.
 */
object BriefSkipFiles {
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** [VOICE] A run's speech ended: the brief parts it held and the ones you skipped (none: not a brief). */
    fun heard(ctx: Context, items: Set<app.heyrobot.core.BriefItem>, skipped: Set<app.heyrobot.core.BriefItem>,
              resumed: Boolean = false, brief: Boolean = false) {
        if (items.isEmpty() && !brief) return
        worker.execute { try { RoutineFiles.store(ctx).editSkips { it.heard(items, skipped, resumed, brief) } } catch (t: Throwable) { RLog.w("brief_skips", t) } }
    }

    /** The parts left out of the brief (none when the file can't be read). */
    fun leftOut(ctx: Context): Set<app.heyrobot.core.BriefItem> = try { RoutineFiles.store(ctx).settings().briefLeftOut } catch (t: Throwable) { RLog.w("brief_skips", t); emptySet() }

    /** The part the home page's card asks about now, or null. */
    fun offer(ctx: Context): app.heyrobot.core.BriefOffer? = try { RoutineFiles.store(ctx).let { st -> st.skips().offered(System.currentTimeMillis(), st.settings().briefLeftOut) } } catch (t: Throwable) { RLog.w("brief_skips", t); null }

    /** The card's answer: [leaveOut] yes or no, written on the worker, so the card going away can't cancel it (review L1). */
    fun answer(ctx: Context, i: app.heyrobot.core.BriefItem, leaveOut: Boolean) {
        val app = ctx.applicationContext
        worker.execute {
            try {
                val st = RoutineFiles.store(app)
                if (leaveOut) st.editSettings { it.copy(briefLeftOut = it.briefLeftOut + i) }
                st.editSkips { it.answer(i, leaveOut, System.currentTimeMillis()) }
            } catch (t: Throwable) { RLog.w("brief_skips", t) }
        }
    }

    /** Tests: waits for the writes asked so far. */
    internal fun settle() { worker.submit {}.get() }

    fun putBack(ctx: Context, i: app.heyrobot.core.BriefItem) {
        RoutineFiles.store(ctx).let { st -> st.editSettings { it.copy(briefLeftOut = it.briefLeftOut - i) }; st.editSkips { it.putBack(i) } }
    }
}

/**
 * Skills 1.3 (S3.2, design §14.4): your routines become skills on the first start of 1.3, in whichever of main and :voice
 * starts first, off the main thread. Core RoutineSkills holds routines.lock then skills.lock and does it once per process;
 * the other process finds nothing left to do. When it changed something, :voice reads skills and routines again.
 */
object RoutineSkillsStart {
    /** [process] (Application.getProcessName) is one that writes routines and skills: main and :voice. */
    fun runsIn(process: String): Boolean = !process.contains(':') || process.substringAfter(':') == "voice"

    fun start(ctx: Context, process: String) {
        // Not under Robolectric (the JVM tests), whose app starts fresh for each test: they make their own files.
        if (!runsIn(process) || android.os.Build.FINGERPRINT == "robolectric") return
        val app = ctx.applicationContext
        Thread({ run(app) }, "routine-skills").start()
    }

    /** The migration itself (the thread's work; JVM tests call it from each process's side). */
    fun run(ctx: Context): app.heyrobot.core.skills.RoutineMigrated? = try {
        app.heyrobot.core.skills.RoutineSkills.once(Paths.dir(ctx))?.also { if (it.changed) { Cmd.send(ctx, Cmd.SKILLS); Cmd.send(ctx, Cmd.ROUTINES) } }
    } catch (t: Throwable) {
        RLog.w("routine_skills", t)
        null
    }
}

/** Names and extras shared by the two processes (string keys, as MainActivity's showAssist arguments are). */
object RoutineIntents {
    /** :voice's manifest receiver: the exact alarm, boot, time and time zone changes, an update, a Ready notification's tap. */
    const val RECEIVER = "app.heyrobot.assistant.routines.RoutineAlarmReceiver"
    const val ACTION_FIRE = "app.heyrobot.routines.FIRE"
    const val ACTION_READY = "app.heyrobot.routines.READY"
    const val ACTION_MOMENT = "app.heyrobot.routines.MOMENT"
    /** 1.3 notify-hold: people/HoldTap (main process) hands a hold's end line to :voice to say, if RoutineVoice lets it. */
    const val ACTION_HOLD_OVER = "app.heyrobot.routines.HOLD_OVER"
    const val EXTRA_LINE = "line"
    const val EXTRA_SOMEONE_ELSE = "someone_else"
    /** The local date and time the alarm is for ("2026-10-12T07:00"), and when it was set to ring (ms). */
    const val EXTRA_SLOT = "slot"
    const val EXTRA_AT = "at"
    /** The panel's show arguments: run this routine now (Run now), or show these Ready cards ([ALL_READY]: every one). */
    const val ARG_ROUTINE = "robot_routine"
    const val ARG_READY = "robot_ready"
    const val ALL_READY = "*"
}

/**
 * The one exact alarm: AlarmManager.setExactAndAllowWhileIdle for the soonest time over every enabled time
 * routine, the brief included; never setAlarmClock, which would become Android's "next alarm" (the status bar, the lock
 * screen) and confuse "when I turn off my alarm". USE_EXACT_ALARM, declared since 0.2.3 for the restart check, is granted
 * at install and can't be revoked, so it is exact on this phone; if Android ever says otherwise, an inexact
 * allow-while-idle alarm is set instead and Settings › Routines says so.
 */
object RoutineAlarms {
    private const val REQ = 8_401
    private const val MOMENT_REQ = 8_402

    /** Exact alarms are allowed (USE_EXACT_ALARM). */
    fun exact(ctx: Context): Boolean = try { ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() } catch (_: Throwable) { false }

    private fun intent(ctx: Context, next: NextFire?): Intent = Intent(RoutineIntents.ACTION_FIRE).setClassName(ctx.packageName, RoutineIntents.RECEIVER).apply {
        next?.let {
            putExtra(RoutineIntents.EXTRA_SLOT, it.due.first().slot.toString())
            putExtra(RoutineIntents.EXTRA_AT, it.at.toInstant().toEpochMilli())
        }
    }

    /** fix-moment-reminders: the end of the car's wait at [at] (or none), kept through the phone's sleep and a restart. */
    fun armMoment(ctx: Context, at: Long?) {
        val pi = PendingIntent.getBroadcast(ctx, MOMENT_REQ, Intent(RoutineIntents.ACTION_MOMENT).setClassName(ctx.packageName, RoutineIntents.RECEIVER),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            val am = ctx.getSystemService(AlarmManager::class.java)
            when {
                at == null -> am.cancel(pi)
                exact(ctx) -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (t: Throwable) {
            RLog.w("moment_alarm", t)
        }
    }

    /**
     * Sets (or cancels) the alarm for the soonest routine after [now]. Called after every change, by the receiver after
     * each ring, at boot, and when the time or the time zone changes. [log]: the :voice process writes the voice log.
     */
    fun arm(ctx: Context, now: ZonedDateTime = ZonedDateTime.now(), log: Boolean = false): NextFire? {
        val next = try { RoutineSchedule.soonest(RoutineFiles.store(ctx).all(), now) } catch (t: Throwable) { RLog.w("routine_next", t); null }
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, REQ, intent(ctx, next), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            if (next == null) {
                am.cancel(pi)
                if (log) VoiceLog.add(VoiceEvent.ROUTINE_ALARM_SET, -1)
                return null
            }
            val at = next.at.toInstant().toEpochMilli()
            val exact = exact(ctx)
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            val minutes = ((at - now.toInstant().toEpochMilli()) / 60_000L).coerceIn(0, 99_999).toInt()
            RLog.i("routine_alarm", "minutes" to minutes, "exact" to exact, "due" to next.due.size)
            if (log) VoiceLog.add(VoiceEvent.ROUTINE_ALARM_SET, minutes, if (exact) 1 else 0, next.due.size)
        } catch (t: Throwable) {
            RLog.w("routine_alarm", t)
        }
        return next
    }
}

/** What Settings › Routines' status rows show: the permissions and apps routines rely on, read now. */
data class RoutineFacts(
    val exactAlarms: Boolean,
    val notifications: Boolean,
    /** A Clock app is installed (core AlarmClocks says how Robot hears its alarm end). */
    val clock: Boolean,
    val calendar: Boolean,
    val location: Boolean,
    /** week-fixes: the Clocks installed, for the Clock app setting, and the phone's default among them. */
    val clockApps: List<ClockApp> = emptyList(),
    val phoneClock: String? = null,
) {
    /** The Clock in use with [chosen] set. */
    fun clockNow(chosen: String?): ClockApp? =
        AlarmClocks.effective(chosen, clockApps.map { it.pkg }, phoneClock)?.let { p -> clockApps.firstOrNull { it.pkg == p } }

    data class ClockApp(val pkg: String, val label: String)

    companion object {
        const val CLOCK = AlarmClocks.GRAPHENE

        /**
         * A Clock is installed (seen through the SET_ALARM <queries> entry the alarm tool already has: no new package
         * visibility). 1.2: where a routine is set to start after an alarm (the routine editor, the brief's page, the
         * guide, a routine made by voice), so a phone without one is told plainly.
         */
        fun clockInstalled(ctx: Context): Boolean = clockApps(ctx).isNotEmpty()

        fun clockApps(ctx: Context): List<ClockApp> = try {
            val pm = ctx.packageManager
            pm.queryIntentActivities(Intent(AlarmClock.ACTION_SET_ALARM), 0).distinctBy { it.activityInfo.packageName }
                .map { ClockApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }.sortedBy { it.label }
        } catch (_: Throwable) { emptyList() }

        /** The phone's default Clock; with several and no default, Android answers with its chooser, which is no Clock. */
        fun phoneClock(ctx: Context): String? = try {
            ctx.packageManager.resolveActivity(Intent(AlarmClock.ACTION_SET_ALARM), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        } catch (_: Throwable) { null }

        fun currentClock(ctx: Context, chosen: String?): String? = AlarmClocks.effective(chosen, clockApps(ctx).map { it.pkg }, phoneClock(ctx))

        /** Robot's own alarm and timer requests go to the chosen Clock, if there is one that takes this request; else as they were. */
        fun toChosenClock(ctx: Context, i: Intent): Intent = try {
            val chosen = RoutineFiles.store(ctx).settings().clockApp
            val there = chosen?.let { Intent(i).setPackage(it) }
            if (there != null && ctx.packageManager.queryIntentActivities(there, 0).isNotEmpty()) there else i
        } catch (_: Throwable) { i }

        fun read(ctx: Context): RoutineFacts = RoutineFacts(
            exactAlarms = RoutineAlarms.exact(ctx),
            notifications = Notices.allowed(ctx, Notices.ROUTINES_CHANNEL, "routine_notify") {} && Notices.allowed(ctx, Notices.REMINDERS_CHANNEL, "moment_notice") {}, // R-3.1: a muted channel too; a channel not made yet is on
            clock = clockInstalled(ctx),
            calendar = Calendars.readGranted(ctx),
            location = CoarseLocation.granted(ctx),
            clockApps = clockApps(ctx),
            phoneClock = phoneClock(ctx),
        )
    }
}
