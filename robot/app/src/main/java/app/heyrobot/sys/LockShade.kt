// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import app.heyrobot.R
import app.heyrobot.core.RLog
import app.heyrobot.lock.PhoneLockNow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * review-lock 10: Robot's own words in the shade, from before a lock for someone else: a routine's results and a skill's next
 * step. VISIBILITY_SECRET helps only on the lock screen, and the shade stays open during a lock, so they go as the lock starts,
 * from :lock so they go even with :voice down, and none is posted during one (RoutineNotices, SkillContinue). Your own lock
 * keeps them: they may be all a routine had to say. What keeps its own place stays there (a routine's cards, in Routines).
 */
object LockShade {
    const val READY = 8_411
    const val SUMMARY = 8_412
    const val PLAY = 8_413
    const val CONTINUE = 8_414
    const val SILENT = 8_416
    const val SKILL_BASE = 8_700
    const val SKILL_SLOTS = 32
    /** fix-126-review 1: a quiet run's words, each run under its own id so the next run's notice doesn't replace them. */
    const val SILENT_BASE = 8_740
    const val SILENT_SLOTS = 16

    /** The id for a quiet run's notice: a free one, else the oldest of [shown] (Robot's quiet notices: id to post time). */
    fun silentId(shown: Map<Int, Long>): Int {
        val ids = (0 until SILENT_SLOTS).map { SILENT_BASE + it }
        return ids.firstOrNull { it !in shown } ?: ids.minBy { shown.getValue(it) }
    }
    /** moment-reminders: a reminder for a moment that went off (RoutineNotices.moment), one per reminder by its tag (8_740 went to SILENT_BASE's slots in the merge). */
    const val MOMENT_ID = 8_770
    /** review-develop-14-b M1: the locked phone's generic "Reminder" for a moment, cancelled at the unlock. */
    const val MOMENT_LOCKED = 8_775
    /** Ready answers (people ReadyAnswerTap): a draft reply's notices, one id per slot. */
    const val READY_ANSWER_BASE = 7_400
    const val READY_ANSWER_SLOTS = 50

    fun hide(ctx: Context) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            // m07-3: a moment reminder that went off has left moments.json, so its notice holds its only words; and a quiet
            // run's notice marked the reminders it showed read (m05-1, fix-cr-14-rem-6-b break 1). Both are kept here, beside
            // moments.json (the app's files, never backed up), until the lock ends ([back]); owed before they're cancelled.
            val owing = nm.activeNotifications.filter { it.id == MOMENT_ID || it.id in SILENT_BASE until SILENT_BASE + SILENT_SLOTS }
            owe(ctx, owing.mapNotNull { n -> Owed.of(n.id, n.tag, n.notification) })
            for (id in listOf(READY, SUMMARY, PLAY, CONTINUE, SILENT, MOMENT_LOCKED)) nm.cancel(id)
            for (slot in 0 until SKILL_SLOTS) nm.cancel(SKILL_BASE + slot)
            for (slot in 0 until SILENT_SLOTS) nm.cancel(SILENT_BASE + slot)
            for (slot in 0 until READY_ANSWER_SLOTS) nm.cancel(READY_ANSWER_BASE + slot)
            for (n in owing) if (n.id == MOMENT_ID) nm.cancel(n.tag, n.id)
        } catch (t: Throwable) {
            RLog.w("lock_shade", t)
        }
        // Low D: what a draft's Send holds goes too, under the gate its post and Send take (people/ReadyAnswerTap.kt).
        app.heyrobot.people.ReadyAnswerTap.clear(ctx)
        // review-develop-14 L1: a ringing timer's name, and the apps the hold-over line names, go too (each catches its own).
        OwnTimerRing.onScreen(ctx, off = true)
        app.heyrobot.people.HoldTap.countsOnly(ctx)
    }

    private fun owedFile(ctx: Context) = File(ctx.noBackupFilesDir, "moments_owed.json")

    /**
     * A notice taken off the shade, as RoutineNotices posted it: a moment's (MOMENT_ID, by its tag) or a quiet run's (a
     * SILENT_BASE slot, no tag). Kept here so :lock posts it again itself.
     */
    private class Owed(val id: Int, val tag: String?, val channel: String, val title: String, val text: String, val public: String) {
        val quiet get() = id != MOMENT_ID
        val key get() = if (quiet) "quiet:$id" else tag!! // l10n: not text (the owed notice's map key)
        fun json(): JSONObject = JSONObject().put("id", id).apply { if (tag != null) put("tag", tag) }
            .put("channel", channel).put("title", title).put("text", text).put("public", public)

        companion object {
            fun of(id: Int, tag: String?, n: Notification): Owed? {
                if (id == MOMENT_ID && tag?.startsWith("moment:") != true) return null
                val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return null
                return Owed(id, if (id == MOMENT_ID) tag else null, n.channelId ?: return null,
                    n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "", text,
                    n.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "")
            }
            fun of(o: JSONObject) = Owed(o.optInt("id", MOMENT_ID), if (o.has("tag")) o.getString("tag") else null, o.getString("channel"),
                o.getString("title"), o.getString("text"), o.getString("public"))
        }
    }

    private fun owed(ctx: Context): List<Owed> = try {
        val f = owedFile(ctx)
        if (!f.exists()) emptyList() else JSONArray(f.readText()).let { a -> (0 until a.length()).map { Owed.of(a.getJSONObject(it)) } }
    } catch (t: Throwable) { RLog.w("lock_shade_owed", t); emptyList() }

    /** Adds [add] to what's owed: a second lock starting during the first finds the shade empty and keeps the first's. */
    private fun owe(ctx: Context, add: List<Owed>) {
        if (add.isEmpty()) return
        val all = (owed(ctx) + add).associateBy { it.key }.values
        try {
            val f = owedFile(ctx)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(JSONArray().apply { all.forEach { put(it.json()) } }.toString())
            if (!tmp.renameTo(f)) { tmp.delete(); RLog.w("lock_shade_owed", IllegalStateException("rename")) }
        } catch (t: Throwable) { RLog.w("lock_shade_owed", t) }
    }

    /**
     * m07-3: once no lock for someone else is on, the notices it took off the shade go back up, each once, built here as
     * RoutineNotices.moment and .silent build them (:lock doesn't load the assistant side). A quiet one takes a free slot
     * then, as [silentId] picks, so a run's notice posted since keeps its own.
     */
    fun back(ctx: Context) {
        if (!owedFile(ctx).exists() || PhoneLockNow.someoneElse(ctx)) return
        val all = owed(ctx)
        try { owedFile(ctx).delete() } catch (t: Throwable) { RLog.w("lock_shade_owed", t) }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val shown = try {
            nm.activeNotifications.filter { it.id in SILENT_BASE until SILENT_BASE + SILENT_SLOTS }.associate { it.id to it.postTime }.toMutableMap()
        } catch (t: Throwable) { RLog.w("lock_shade_owed", t); mutableMapOf<Int, Long>() }
        for (o in all) try {
            val id = if (o.quiet) silentId(shown).also { shown[it] = System.currentTimeMillis() } else MOMENT_ID
            val n = Notification.Builder(ctx, o.channel)
                .setSmallIcon(R.drawable.ic_robot)
                .setContentTitle(o.title)
                .setContentText(o.text)
                .setStyle(Notification.BigTextStyle().bigText(o.text))
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setPublicVersion(Notification.Builder(ctx, o.channel).setSmallIcon(R.drawable.ic_robot).setContentTitle(o.public).build())
                .setAutoCancel(true)
                .build()
            if (o.quiet) nm.notify(id, n) else nm.notify(o.tag, MOMENT_ID, n)
        } catch (t: Throwable) { RLog.w("lock_shade_owed", t) }
    }
}
