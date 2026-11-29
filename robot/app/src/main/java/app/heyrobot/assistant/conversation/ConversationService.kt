// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.conversation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.service.quicksettings.TileService
import app.heyrobot.R
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.core.ConsentRecord
import app.heyrobot.core.ConvEntry
import app.heyrobot.core.ConvMode
import app.heyrobot.core.ConvPause
import app.heyrobot.core.ConvStop
import app.heyrobot.core.ConversationLock
import app.heyrobot.core.RLog
import app.heyrobot.core.TranscriptDates
import app.heyrobot.core.TranscriptTitles
import app.heyrobot.core.enumOr
import app.heyrobot.sys.AppLanguage
import app.heyrobot.sys.Cmd
import app.heyrobot.sys.Transcripts
import java.time.Instant
import java.time.ZoneId

// VOICE PROCESS. The conversation session's foreground service (docs/conversation-mode.md 1.1, 8): microphone type, not
// exported, in the :voice process where the listener and the speech engines live. Its ongoing notification is the
// recording indicator (Pause, Stop, Open; on the lock screen only "Robot is transcribing" and the time); dismissed, it
// comes straight back. Started only from something you did (the transcript screen, the panel, the tile, a shortcut, a
// notification's Resume), never by Robot on its own: START_NOT_STICKY, so Android doesn't restart it either.

class ConversationService : Service() {
    private var receiver: BroadcastReceiver? = null
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        ConversationSession.init(this)
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_SCREEN_ON -> ConversationSession.screen(true)
                    Intent.ACTION_SCREEN_OFF -> ConversationSession.screen(false)
                    // The Robot app deleted transcripts or your voiceprint: VoiceHub hears it too while Robot is the assistant; this covers the rest.
                    Cmd.ACTION -> when (i.getStringExtra("op")) {
                        Cmd.TRANSCRIPTS_DELETED -> ConversationSession.transcriptsDeleted(c, i.getStringExtra(Cmd.EXTRA_ID))
                        Cmd.VOICEPRINT_DELETED -> ConversationSession.voiceprintDeleted()
                        Cmd.PHONE_LOCK -> ConversationSession.phoneLockCheck()
                    }
                }
            }
        }
        try {
            registerReceiver(r, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }, null, null, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(r, IntentFilter(Cmd.ACTION), Cmd.PERMISSION, null, Context.RECEIVER_NOT_EXPORTED)
            receiver = r
        } catch (t: Throwable) { RLog.w("conv_receiver", t) }
    }

    override fun onDestroy() {
        receiver?.let { try { unregisterReceiver(it) } catch (_: Throwable) {} }
        receiver = null
        if (instance === this) instance = null
        // Killed or stopped while a session ran (not through Stop): close it properly.
        if (ConversationSession.running) ConversationSession.stop(ConvStop.ERROR)
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START, ACTION_RESUME -> {
                // Foreground first (within Android's few seconds), then the work on the session's own thread.
                if (!goForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val mode = enumOr(intent.getStringExtra(EXTRA_MODE), ConvMode.TRANSCRIBE)
                val entry = enumOr(intent.getStringExtra(Transcripts.EXTRA_ENTRY), ConvEntry.APP)
                val id = if (intent.action == ACTION_RESUME) intent.getStringExtra(Transcripts.EXTRA_ID) else null
                ConversationSession.start(this, mode, if (id != null) ConvEntry.RESUME else entry, id) { done() }
            }
            ACTION_PAUSE -> ConversationSession.userPause()
            ACTION_CONTINUE -> ConversationSession.userResume()
            ACTION_STOP -> ConversationSession.stop(enumOr(intent.getStringExtra(EXTRA_WHY), ConvStop.NOTIFICATION))
            // The notification was swiped away: it is the recording indicator, so it comes back.
            ACTION_REPOST -> if (ConversationSession.running) ConversationNotices.changed(this)
            else -> if (!ConversationSession.running) stopSelf()
        }
        if (!ConversationSession.running && intent?.action !in setOf(ACTION_START, ACTION_RESUME)) {
            if (!foreground) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun goForeground(): Boolean = try {
        startForeground(ConversationNotices.ONGOING_ID, ConversationNotices.ongoing(this, ConversationSession.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        foreground = true
        true
    } catch (t: Throwable) {
        // Android refused a microphone service from here (the app wasn't in front): the transcript screen offers Start.
        RLog.w("conv_foreground", t)
        ConversationNotices.couldNotStart(this)
        false
    }

    /** The session ended: out of the foreground, notification gone, service stopped. */
    fun done() {
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
        foreground = false
        stopSelf()
    }

    fun refresh(n: Notification) {
        if (!foreground) return
        try { getSystemService(NotificationManager::class.java).notify(ConversationNotices.ONGOING_ID, n) } catch (t: Throwable) { RLog.w("conv_notify", t) }
    }

    companion object {
        @Volatile var instance: ConversationService? = null

        const val ACTION_START = "app.heyrobot.conv.START"
        const val ACTION_RESUME = "app.heyrobot.conv.RESUME"
        const val ACTION_PAUSE = "app.heyrobot.conv.PAUSE"
        const val ACTION_CONTINUE = "app.heyrobot.conv.CONTINUE"
        const val ACTION_STOP = "app.heyrobot.conv.STOP"
        const val ACTION_REPOST = "app.heyrobot.conv.REPOST"
        const val EXTRA_MODE = "mode"
        const val EXTRA_WHY = "why"

        /**
         * Starts a session from something on screen (the transcript screen, the panel): Android allows a microphone
         * service then. False if it refused.
         */
        fun start(ctx: Context, entry: ConvEntry, resumeId: String? = null, mode: ConvMode = ConvMode.TRANSCRIBE): Boolean = try {
            val i = Intent(ctx, ConversationService::class.java).setAction(if (resumeId != null) ACTION_RESUME else ACTION_START)
                .putExtra(EXTRA_MODE, mode.name).putExtra(Transcripts.EXTRA_ENTRY, entry.name)
            resumeId?.let { i.putExtra(Transcripts.EXTRA_ID, it) }
            ctx.startForegroundService(i)
            true
        } catch (t: Throwable) {
            RLog.w("conv_start_service", t)
            false
        }

        fun action(ctx: Context, action: String, why: ConvStop? = null) {
            try {
                ctx.startService(Intent(ctx, ConversationService::class.java).setAction(action).apply { why?.let { putExtra(EXTRA_WHY, it.name) } })
            } catch (t: Throwable) { RLog.w("conv_action", t) }
        }
    }
}

/**
 * The session's notifications: the ongoing recording indicator, and "stopped unexpectedly · Resume" after a crash. 1.1:
 * their words, actions and channel names are in the menus' language (strings_conversation.xml; the channels are named
 * again each time they are made).
 */
object ConversationNotices {
    const val ONGOING_ID = 501
    private const val RESUME_ID = 502
    private const val CHANNEL = "conversation"
    private const val CHANNEL_RESUME = "conversation_resume"

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.conv_channel), NotificationManager.IMPORTANCE_HIGH).apply {
            description = ctx.getString(R.string.conv_channel_desc)
            setSound(null, null)
            enableVibration(false)
        })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_RESUME, ctx.getString(R.string.conv_transcription_stopped), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = ctx.getString(R.string.conv_channel_stopped_desc)
        })
    }

    private fun pi(ctx: Context, req: Int, action: String, why: ConvStop? = null): PendingIntent = PendingIntent.getService(ctx, req,
        Intent(ctx, ConversationService::class.java).setAction(action).apply { why?.let { putExtra(ConversationService.EXTRA_WHY, it.name) } },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun openPi(ctx: Context): PendingIntent = PendingIntent.getActivity(ctx, 5_010,
        Intent(Transcripts.ACTION_OPEN).setClassName(ctx.packageName, Transcripts.ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** The recording indicator: no words of the conversation, ever; the lock screen gets only the title and the time. */
    fun ongoing(ctx: Context, ui: ConversationSession.Ui): Notification {
        channels(ctx)
        val paused = ui.status == ConversationSession.Status.PAUSED
        val title = ctx.getString(if (paused) R.string.conv_notif_paused else R.string.conv_notif_running)
        val why = when (ui.pausedFor) {
            ConvPause.MIC_TAKEN -> ctx.getString(R.string.conv_notif_mic)
            ConvPause.CALL -> ctx.getString(R.string.conv_notif_call)
            ConvPause.THERMAL -> ctx.getString(R.string.conv_notif_hot)
            ConvPause.PANEL -> ctx.getString(R.string.conv_paused_panel)
            else -> null
        }
        val lines = ctx.resources.getQuantityString(R.plurals.conv_lines, ui.total, ui.total)
        val consent = ConsentRecord.line.render(AppLanguage.langs(ctx))
        val text = listOfNotNull(why ?: ui.notice, "$lines · $consent").joinToString(" ")
        val start = if (ui.createdAt > 0) ui.createdAt else System.currentTimeMillis()
        val public = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_robot)
            .setContentTitle(title)
            .setWhen(start).setShowWhen(true).setUsesChronometer(true)
            .build()
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_robot)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setWhen(start).setShowWhen(true).setUsesChronometer(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openPi(ctx))
            .setDeleteIntent(pi(ctx, 5_005, ConversationService.ACTION_REPOST))
        if (ui.status == ConversationSession.Status.RUNNING || ui.status == ConversationSession.Status.STARTING) {
            b.addAction(Notification.Action.Builder(null, ctx.getString(R.string.conv_pause), pi(ctx, 5_001, ConversationService.ACTION_PAUSE)).build())
        } else if (paused) {
            // On the lock screen, Resume asks you to unlock first where a new one couldn't start there (ConversationSession checks it again).
            b.addAction(Notification.Action.Builder(null, ctx.getString(R.string.conv_resume), pi(ctx, 5_002, ConversationService.ACTION_CONTINUE))
                .setAuthenticationRequired(!ConversationLock.mayStart(true, VoiceHub.settings)).build())
        }
        b.addAction(Notification.Action.Builder(null, ctx.getString(R.string.conv_stop), pi(ctx, 5_003, ConversationService.ACTION_STOP, ConvStop.NOTIFICATION)).build())
        b.addAction(Notification.Action.Builder(null, ctx.getString(R.string.conv_open), openPi(ctx)).build())
        return b.build()
    }

    /** The session changed: the notification and the tile follow. */
    fun changed(ctx: Context) {
        val ui = ConversationSession.state.value
        if (ui.active) ConversationService.instance?.refresh(ongoing(ctx, ui))
        try { TileService.requestListeningState(ctx, ComponentName(ctx, ConversationTileService::class.java)) } catch (_: Throwable) {}
    }

    /**
     * After a crash (docs/conversation-mode.md 1.6): "Transcription stopped unexpectedly. Saved up to 14:32. Resume". Resume
     * opens the transcript screen, which starts again: a tap, never Robot by itself. No words of the conversation.
     */
    fun offerResume(ctx: Context, id: String, savedUpTo: Long) {
        try {
            channels(ctx)
            val at = TranscriptDates.time(Instant.ofEpochMilli(savedUpTo).atZone(ZoneId.systemDefault()), AppLanguage.langs(ctx).say)
            val resume = PendingIntent.getActivity(ctx, 5_020,
                Intent(Transcripts.ACTION_RESUME).setClassName(ctx.packageName, Transcripts.ACTIVITY).putExtra(Transcripts.EXTRA_ID, id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val text = ctx.getString(R.string.conv_stopped_saved_up_to, at)
            val title = ctx.getString(R.string.conv_transcription_stopped)
            ctx.getSystemService(NotificationManager::class.java).notify(RESUME_ID, Notification.Builder(ctx, CHANNEL_RESUME)
                .setSmallIcon(R.drawable.ic_robot)
                .setContentTitle(title)
                .setContentText(text)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(Notification.Builder(ctx, CHANNEL_RESUME).setSmallIcon(R.drawable.ic_robot).setContentTitle(title).build())
                .setContentIntent(resume)
                .addAction(Notification.Action.Builder(null, ctx.getString(R.string.conv_resume), resume).build())
                .setExtras(android.os.Bundle().apply { putString(EXTRA_RESUME_ID, id) })
                .setAutoCancel(true)
                .build())
            resumeOffered = id
        } catch (t: Throwable) {
            RLog.w("conv_resume_notice", t)
        }
    }

    private const val EXTRA_RESUME_ID = "app.heyrobot.conv.resume_id"
    @Volatile private var resumeOffered: String? = null

    /** Takes the Resume offer down when that transcript was resumed or deleted ([id] null: whatever it was for). */
    fun cancelResume(ctx: Context, id: String?) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val shown = nm.activeNotifications.firstOrNull { it.id == RESUME_ID }?.notification?.extras?.getString(EXTRA_RESUME_ID) ?: resumeOffered
            if (id == null || shown == null || shown == id) {
                nm.cancel(RESUME_ID)
                resumeOffered = null
            }
        } catch (_: Throwable) {}
    }

    /** Android refused to start the microphone service (Robot wasn't in front). */
    fun couldNotStart(ctx: Context) {
        try {
            channels(ctx)
            ctx.getSystemService(NotificationManager::class.java).notify(RESUME_ID + 1, Notification.Builder(ctx, CHANNEL_RESUME)
                .setSmallIcon(R.drawable.ic_robot)
                .setContentTitle(ctx.getString(R.string.conv_not_started))
                .setContentText(ctx.getString(R.string.conv_not_started_text))
                .setContentIntent(openPi(ctx))
                .setAutoCancel(true)
                .build())
        } catch (_: Throwable) {}
    }

    /**
     * 1.1.2, FA8g (phone-lock-design §5.2): a phone lock refused a start ([stopped] false), or stopped the session that
     * ran when it began. One line, no words of the conversation, kept in the shade for after the lock.
     */
    fun phoneLock(ctx: Context, stopped: Boolean) {
        try {
            channels(ctx)
            ctx.getSystemService(NotificationManager::class.java).notify(RESUME_ID + 2, Notification.Builder(ctx, CHANNEL_RESUME)
                .setSmallIcon(R.drawable.ic_robot)
                .setContentTitle(ctx.getString(if (stopped) R.string.conv_transcription_stopped else R.string.conv_not_started))
                .setContentText(ctx.getString(if (stopped) R.string.conv_phone_lock_stopped else R.string.conv_phone_lock_closed))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .build())
        } catch (t: Throwable) { RLog.w("conv_lock_notice", t) }
    }

    /**
     * conversation-idle-stop: nothing heard for ten minutes ended the session. A silent notice, no words of the
     * conversation, naming the one phrase that starts it again (unlock first where it can't start on the lock screen).
     * Silent: conversation mode's own channel has no sound and no vibration.
     */
    fun idleStopped(ctx: Context, paused: Boolean, minutes: Int) {
        try {
            channels(ctx)
            val text = idleText(ctx, paused, minutes, inNotice = true)
            val title = ctx.getString(R.string.conv_transcription_stopped)
            ctx.getSystemService(NotificationManager::class.java).notify(RESUME_ID + 3, Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_robot)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_robot).setContentTitle(title).build())
                .setContentIntent(openPi(ctx))
                .setAutoCancel(true)
                .build())
        } catch (t: Throwable) { RLog.w("conv_idle_notice", t) }
    }

    /** fix-conversation-idle-stop, L1: a new session started, so the idle stop's notice goes. */
    fun clearIdle(ctx: Context) {
        try { ctx.getSystemService(NotificationManager::class.java).cancel(RESUME_ID + 3) } catch (t: Throwable) { RLog.w("conv_idle_clear", t) }
    }

    /**
     * The idle stop's words: which limit ended it ([paused] a paused session's), its [minutes], and a way to start again
     * that works with your settings (fix-conversation-idle-stop, M1, M2); [inNotice] the notice's own words for a tap.
     */
    fun idleText(ctx: Context, paused: Boolean, minutes: Int, inNotice: Boolean): String {
        val locked = try { ctx.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked } catch (_: Throwable) { true }
        // fix-conversation-idle-stop-c, L9: the notice stays, so a secure lock set means it will be locked later.
        val secure = try { ctx.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure } catch (_: Throwable) { true }
        val again = app.heyrobot.core.IdleStop.again(VoiceHub.settings, VoiceHub.wakeListens(), locked, secure)
        val why = ctx.getString(when (app.heyrobot.core.IdleStop.stopped(paused, VoiceHub.wakeListens())) {
            app.heyrobot.core.IdleStop.Stopped.PAUSED -> R.string.conv_paused_notice
            app.heyrobot.core.IdleStop.Stopped.TRANSCRIBING -> R.string.conv_idle_notice_wake
            app.heyrobot.core.IdleStop.Stopped.MICROPHONE -> R.string.conv_idle_notice
        }, minutes)
        val how = when {
            again.phrase == null && again.unlock -> ctx.getString(if (inNotice) R.string.conv_again_unlock_tap_notice else R.string.conv_again_unlock_tap)
            again.phrase == null -> ctx.getString(if (inNotice) R.string.conv_again_tap_notice else R.string.conv_again_tap)
            else -> ctx.getString(if (again.unlock) R.string.conv_again_unlock else R.string.conv_again_say, ctx.getString(R.string.conv_idle_phrase, again.phrase))
        }
        return ctx.getString(R.string.conv_idle_two, why, how)
    }

    /** A conversation screen's line while the phone is locked: Phone lock's own during a phone lock, else [otherwise]. */
    fun lockedLine(ctx: Context, otherwise: Int): Int = if (app.heyrobot.lock.PhoneLockNow.on(ctx)) R.string.conv_phone_lock_closed else otherwise

    /** The title the transcript screen and the library show. */
    fun title(meta: app.heyrobot.core.TranscriptMeta): String = TranscriptTitles.shown(meta)
}
