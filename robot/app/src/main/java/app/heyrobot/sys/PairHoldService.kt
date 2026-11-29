package app.heyrobot.sys

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import app.heyrobot.R
import app.heyrobot.core.Person
import app.heyrobot.core.RLog
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.link.CodeState
import app.heyrobot.core.link.LinkNames
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView

/**
 * r2r-pair-walkthrough F3: the pairing hold. From when a code shows or a hello goes until the next step shows, this short
 * foreground service (main process, no new permission) binds LinkService, so Android's freezer leaves :link able to take
 * the other phone's answer. 3 minutes at most (shortService's own limit), with notification S4 and Cancel; then the walk
 * waits for push or the next open. While it holds and no walk page shows, a step that moves posts S5 or S6, which opens the
 * walk there.
 */
class PairHoldService : Service() {
    /** What the watch does after one answer. WAIT polls again: a null answer is :link restarting (the gate's), never an end. */
    internal enum class Next { WAIT, MOVED, END }

    private var holder: LinkClient? = null
    @Volatile private var watcher: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL || intent == null) { stopSelf(); return START_NOT_STICKY }
        val cancel = PendingIntent.getService(this, HOLD_ID, Intent(this, PairHoldService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            holdChannel(this)
            val n = Notification.Builder(this, HOLD_CHANNEL).setSmallIcon(R.drawable.ic_robot).setContentTitle(getString(R.string.link_walk_hold))
                .setOnlyAlertOnce(true).setOngoing(true)
                // Silent as NotificationCompat.setSilent: a group whose summary alone may alert, and none is posted.
                .setGroup(SILENT_GROUP).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                .addAction(Notification.Action.Builder(null, getString(R.string.link_cancel), cancel).build()).build()
            startForeground(HOLD_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } catch (t: Exception) { RLog.w("pair_hold_start", t); stopSelf(); return START_NOT_STICKY } // l10n: not text (a log tag)
        // The bind that keeps :link awake goes through LinkClient, main's one way to :link; connect waits, so off this thread.
        if (holder == null) holder = LinkClient(applicationContext).also { c -> Thread({ c.connect() }, "pair_hold_bind").start() } // l10n: not text (a thread name)
        watch(intent.getStringExtra(EXTRA_CODE), intent.getStringExtra(EXTRA_PAIRING))
        return START_NOT_STICKY
    }

    /** The other phone's step, watched while the hold lasts; the hold ends when the step moves, ends, or 3 minutes pass. */
    private fun watch(code: String?, pairing: String?) {
        watcher?.interrupt()
        val until = SystemClock.elapsedRealtime() + HOLD_MS
        watcher = Thread({
            val client = LinkClient(applicationContext)
            try {
                while (!Thread.currentThread().isInterrupted && SystemClock.elapsedRealtime() < until) {
                    if (code != null) {
                        val next = codeNext(client.codeState(code)?.first)
                        if (next == Next.MOVED) { notice(LinkStrings.walkSomeoneUsed().render(AppLanguage.langs(applicationContext))); break }
                        if (next == Next.END) break
                    } else if (pairing != null) {
                        val views = client.pairings()
                        val next = pairingNext(views, pairing)
                        if (next == Next.MOVED) {
                            val people = try { PeopleFiles.store(applicationContext).list() } catch (_: Throwable) { emptyList() }
                            notice(answeredText(applicationContext, views!!.first { it.id == pairing }, people))
                            break
                        }
                        if (next == Next.END) break
                    } else break
                    Thread.sleep(POLL_MS)
                }
            } catch (_: InterruptedException) {
            } catch (t: Throwable) { RLog.w("pair_hold_watch", t) // l10n: not text (a log tag)
            } finally {
                client.close()
                if (watcher === Thread.currentThread()) stopSelf()
            }
        }, "robot-pair-hold").apply { isDaemon = true; start() } // l10n: not text (a thread's name)
    }

    /** S5 or S6, only when no walk page shows; its tap opens the walk at its stored step. */
    private fun notice(title: String) {
        if (pageShown) return
        try {
            val n = movedNotice(this, title) ?: return
            getSystemService(NotificationManager::class.java).notify(MOVED_ID, n)
        } catch (t: Throwable) { RLog.w("pair_hold_notice", t) } // l10n: not text (a log tag)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onTimeout(startId: Int) { stopSelf() }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() {
        watcher?.interrupt()
        watcher = null
        holder?.close()
        holder = null
        super.onDestroy()
    }

    companion object {
        private const val ACTION_CANCEL = "app.heyrobot.sys.PAIR_HOLD_CANCEL" // l10n: not text (an action)
        private const val EXTRA_CODE = "code" // l10n: not text (an extra's key)
        private const val EXTRA_PAIRING = "pairing" // l10n: not text (an extra's key)
        private const val HOLD_CHANNEL = "link_hold" // l10n: not text (a channel id)
        /** Notification ids, after LinkNotices' (8,781 to 8,819). The hold's own is silent; S5 and S6 alert. */
        private const val HOLD_ID = 8_830
        const val MOVED_ID = 8_831
        const val HOLD_MS = 3 * 60_000L
        private const val POLL_MS = 2_000L

        /** S6 as LinkNotices posts it under the same id: LinkStrings with LinkNames' fallback, so one moment has one text. */
        internal fun answeredText(ctx: Context, v: PairingView, people: List<Person>): String =
            LinkStrings.walkTheyAnswered("name" to LinkNames.of(v, people)).render(AppLanguage.langs(ctx))

        internal fun codeNext(state: CodeState?): Next = when (state) {
            CodeState.USED -> Next.MOVED
            null, CodeState.OPEN, CodeState.HELD -> Next.WAIT
            else -> Next.END
        }
        internal fun pairingNext(views: List<PairingView>?, pairing: String): Next {
            val v = (views ?: return Next.WAIT).firstOrNull { it.id == pairing } ?: return Next.END
            return when (v.phase) { PairingPhase.ACTIVE -> Next.MOVED; PairingPhase.SENT -> Next.WAIT; else -> Next.END }
        }

        /** A walk page is started (PairScreen): the step shows there, so no notice. */
        @Volatile var pageShown = false

        /** Holds while [code] is open (the code's maker) or [pairing] waits for its answer (the code's user). */
        private const val SILENT_GROUP = "pair_hold_silent" // l10n: not text (a group key)
        fun start(ctx: Context, code: String?, pairing: String?) {
            val i = Intent(ctx, PairHoldService::class.java).putExtra(EXTRA_CODE, code).putExtra(EXTRA_PAIRING, pairing)
            try { ctx.startForegroundService(i) } catch (t: Exception) { RLog.w("pair_hold_start", t) } // l10n: not text (a log tag)
        }

        /** The next step shows: the hold ends. */
        fun stop(ctx: Context) { try { ctx.stopService(Intent(ctx, PairHoldService::class.java)) } catch (_: Exception) {} }

        /** The walk page reached the step the notice told of. */
        fun seen(ctx: Context) { try { ctx.getSystemService(NotificationManager::class.java).cancel(MOVED_ID) } catch (_: Exception) {} }

        /**
         * S5 or S6 as Robot to Robot's other notices are (LinkNotices): none while the phone is locked or a phone lock is on
         * (LinkNotices posts the same id at the unlock), and secret on the lock screen with a public version that says "Robot"
         * only. Null: none now.
         */
        internal fun movedNotice(ctx: Context, title: String): Notification? {
            if (Assistant.locked(ctx)) return null
            holdChannel(ctx)
            val open = PendingIntent.getActivity(ctx, MOVED_ID, Intent().setClassName(ctx.packageName, "app.heyrobot.ui.MainActivity") // l10n: not text (a class name)
                .putExtra(AppPages.EXTRA, AppPages.LINK_PAIR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val public = Notification.Builder(ctx, HOLD_CHANNEL).setSmallIcon(R.drawable.ic_robot)
                .setContentTitle(LinkStrings.notePublic().render(AppLanguage.langs(ctx))).build()
            return Notification.Builder(ctx, HOLD_CHANNEL).setSmallIcon(R.drawable.ic_robot).setContentTitle(title)
                .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_SECRET).setPublicVersion(public).build()
        }

        private fun holdChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(HOLD_CHANNEL) != null) return
            nm.createNotificationChannel(NotificationChannel(HOLD_CHANNEL, ctx.getString(R.string.link_walk_hold_channel), NotificationManager.IMPORTANCE_DEFAULT))
        }
    }
}
