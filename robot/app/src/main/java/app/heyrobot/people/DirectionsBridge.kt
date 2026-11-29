// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.people

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import app.heyrobot.core.RLog
import app.heyrobot.sys.Assistant
import app.heyrobot.sys.ProtectedBroadcasts

// MAIN PROCESS. car-directions-1: how the car screen (the :voice process) gets your next turn from DirectionsTap, as
// MessagesBridge gives the panel your messages: a bound service, not exported, guarded by Robot's signature permission,
// answering only Robot's own uid. The car screen binds it from its start to its stop and sends [REQ_WATCH]; each change
// comes back as [TURN] (an empty one: nothing to show). Over the lock screen only a PUBLIC turn goes out. The turn
// crosses Binder in RAM; nothing here writes or logs it.

class DirectionsBridge : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var messenger: Messenger
    /** The watchers, by the car screen's Messenger (bridge thread only). */
    private val watching = HashMap<IBinder, (DirectionsTap.Held?) -> Unit>()
    /** car-directions-3: at the unlock, a PRIVATE turn sent empty over the lock screen goes again, to every watcher. */
    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_USER_PRESENT) handler.post { resend() } }
    }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("robot-directions-bridge").apply { start() }
        handler = Handler(thread.looper)
        messenger = Messenger(Handler(thread.looper) { m -> handle(m); true })
        try { ProtectedBroadcasts.register(this, unlocked, ProtectedBroadcasts.filter(Intent.ACTION_USER_PRESENT)) } catch (_: Throwable) { RLog.w("directions_unlock") }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    /** The car screen unbound (it stopped, or its process went): nothing stays. */
    override fun onUnbind(intent: Intent?): Boolean {
        handler.post { stopAll() }
        return false
    }

    override fun onDestroy() {
        try { unregisterReceiver(unlocked) } catch (_: Throwable) {}
        handler.post { stopAll() }
        thread.quitSafely()
        super.onDestroy()
    }

    private fun resend() {
        val now = DirectionsTap.held
        watching.values.forEach { it(now) }
    }

    private fun stopAll() {
        watching.values.forEach(DirectionsTap::unwatch)
        watching.clear()
    }

    private fun handle(m: Message) {
        val to = m.replyTo ?: return
        if (m.sendingUid != Process.myUid()) return
        try {
            when (m.what) {
                REQ_WATCH -> {
                    if (watching.containsKey(to.binder)) return
                    val w: (DirectionsTap.Held?) -> Unit = { h -> handler.post { send(to, h) } }
                    if (DirectionsTap.watch(applicationContext, w)) watching[to.binder] = w else send(to, null)
                }
                REQ_STOP -> watching.remove(to.binder)?.let(DirectionsTap::unwatch)
            }
        } catch (_: Throwable) {
            RLog.w("directions_bridge")
        }
    }

    /** [h] as the car screen may show it now: nothing over the lock screen unless the notification is PUBLIC. */
    private fun send(to: Messenger, h: DirectionsTap.Held?) {
        val shown = h?.takeIf { it.public || !Assistant.locked(applicationContext) }
        val data = Bundle().apply {
            if (shown != null) {
                putString(KEY_DISTANCE, shown.turn.distance)
                putString(KEY_STREET, shown.turn.street)
                putBoolean(KEY_PUBLIC, shown.public)
                shown.arrow?.let { putParcelable(KEY_ARROW, it) }
            }
        }
        try { to.send(Message.obtain(null, TURN).apply { this.data = data }) } catch (_: RemoteException) { handler.post { watching.remove(to.binder)?.let(DirectionsTap::unwatch) } }
    }

    companion object {
        const val REQ_WATCH = 1
        const val REQ_STOP = 2
        /** The turn now; a bundle without [KEY_DISTANCE]: none to show (not navigating, locked, refused or dropped). */
        const val TURN = 3
        const val KEY_DISTANCE = "distance" // l10n: not text (bundle keys)
        const val KEY_STREET = "street" // l10n: not text
        const val KEY_PUBLIC = "public" // l10n: not text
        const val KEY_ARROW = "arrow" // l10n: not text
    }
}
