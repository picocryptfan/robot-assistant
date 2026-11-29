package app.heyrobot.assistant.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import app.heyrobot.people.DirectionsBridge
import app.heyrobot.ui.car.CarNextTurn

/**
 * car-directions-2: the car screen's way to your next turn. Bound from the screen's start to its stop, only while Directions
 * is the slot's choice; people.DirectionsBridge (main process) answers with each change, an empty one meaning nothing to
 * show. The turn stays in RAM here, dropped at the stop and on disconnect; nothing is logged.
 */
class CarTurnLink(private val ctx: Context, private val changed: (CarNextTurn?) -> Unit) {
    private val incoming = Messenger(Handler(Looper.getMainLooper()) { m -> if (m.what == DirectionsBridge.TURN) changed(take(m.data)); true })
    private var service: Messenger? = null
    private var bound = false
    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val s = Messenger(binder ?: return)
            service = s
            try { s.send(Message.obtain(null, DirectionsBridge.REQ_WATCH).apply { replyTo = incoming }) } catch (_: RemoteException) {}
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            changed(null)
        }
    }

    fun start() {
        if (bound) return
        bound = try { ctx.bindService(Intent(ctx, DirectionsBridge::class.java), conn, Context.BIND_AUTO_CREATE) } catch (_: Throwable) { false }
    }

    fun stop() {
        if (!bound) return
        try { service?.send(Message.obtain(null, DirectionsBridge.REQ_STOP).apply { replyTo = incoming }) } catch (_: RemoteException) {}
        try { ctx.unbindService(conn) } catch (_: Throwable) {}
        bound = false
        service = null
        changed(null)
    }

    @Suppress("DEPRECATION")
    private fun take(b: Bundle): CarNextTurn? {
        val distance = b.getString(DirectionsBridge.KEY_DISTANCE) ?: return null
        val arrow = try { b.getParcelable<Bitmap>(DirectionsBridge.KEY_ARROW) } catch (_: Throwable) { null }
        return CarNextTurn(distance, b.getString(DirectionsBridge.KEY_STREET).orEmpty(), b.getBoolean(DirectionsBridge.KEY_PUBLIC), arrow)
    }
}
