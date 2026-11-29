package app.heyrobot.sys

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import app.heyrobot.core.RLog

/** Small pieces Robot's notices share. */
object Notices {
    /** Routine notices' and moment reminders' channels: RoutineSpeakingService posts on them, Settings › Routines (the main process) reads them. */
    const val ROUTINES_CHANNEL = "routines" // l10n: not text (a channel id)
    const val REMINDERS_CHANNEL = "reminders" // l10n: not text (a channel id)

    /**
     * Robot may post on [channelId]: the permission, the app's notifications and that channel are on. [ensure] creates
     * the channel first when it's missing (each caller keeps its own). False on any error, logged under [logTag].
     */
    fun allowed(ctx: Context, channelId: String, logTag: String, ensure: (Context) -> Unit): Boolean = try {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        ensure(ctx)
        Assistant.granted(ctx, Manifest.permission.POST_NOTIFICATIONS) && nm.areNotificationsEnabled() &&
            nm.getNotificationChannel(channelId)?.importance != NotificationManager.IMPORTANCE_NONE
    } catch (t: Throwable) {
        RLog.w(logTag, t)
        false
    }

    /**
     * polish-rem-3-c L4: Robot paused by Focus mode or an app timer, so a notice posts hidden. Only moment reminders read it
     * (a reminder posted hidden is spent unseen); true on any error, so a reminder waits rather than going off into nothing.
     */
    fun paused(ctx: Context, logTag: String): Boolean = try {
        ctx.getSystemService(NotificationManager::class.java).areNotificationsPaused()
    } catch (t: Throwable) {
        RLog.w(logTag, t)
        true
    }
}
