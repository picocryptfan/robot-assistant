// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.BatteryManager
import android.os.Looper
import android.os.PowerManager
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.assistant.car.CarModeActivity
import app.heyrobot.assistant.car.CarModeController
import app.heyrobot.assistant.handsfree.HandsFreeHub
import app.heyrobot.core.output.CarFile
import app.heyrobot.sys.HandsFreeFiles
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.internal.TimeLimitedStatement
import java.time.Duration

/** polish-car-1 (the car screen is there when you look): the phone, car mode and the car screen as a driver meets them. */
internal object CarDrive {
    val app: Context get() = VoiceHub.app

    /** Outermost: a hang fails after a minute, on Robolectric's own thread (FeedbackScreenTest). */
    fun timeLimit(): TestRule = TestRule { base, _ -> TimeLimitedStatement(60_000, base) }

    /** car.json as saved: car mode on in Settings, [car] its rows; car mode itself off. */
    fun saved(car: String) {
        VoiceHub.init(RuntimeEnvironment.getApplication())
        CarModeController.stop()
        HandsFreeFiles.store(app).editCar { CarFile.decode("""{"v":1,"on":true,"car":$car}""") }
        HandsFreeHub.reload()
        CarModeController.reload()
        idle()
    }

    fun screen(on: Boolean) = shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(on)

    /** "Car mode", then the speaking service in the foreground: the drive is on. */
    fun start() { CarModeController.start(); CarModeController.serviceStarted(); idle() }

    fun end() { CarModeController.end(); CarModeController.stop(); idle(); screen(true) }

    fun send(action: String) { app.sendBroadcast(Intent(action)); idle() }

    /** The phone plugged in or not: the battery's sticky state, then Android's broadcast. */
    fun power(plugged: Boolean) {
        shadowOf(app.getSystemService(BatteryManager::class.java)).setIsCharging(plugged)
        val battery = Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_PLUGGED, if (plugged) BatteryManager.BATTERY_PLUGGED_AC else 0)
            .putExtra(BatteryManager.EXTRA_STATUS, if (plugged) BatteryManager.BATTERY_STATUS_CHARGING else BatteryManager.BATTERY_STATUS_DISCHARGING)
        @Suppress("DEPRECATION") app.sendStickyBroadcast(battery)
        send(if (plugged) Intent.ACTION_POWER_CONNECTED else Intent.ACTION_POWER_DISCONNECTED)
    }

    /** How many times Robot opened the car screen since the last call. */
    fun carScreensStarted(): Int {
        val s = shadowOf(app as Application)
        var n = 0
        while (true) {
            val i = s.nextStartedActivity ?: break
            if (i.component?.className == CarModeActivity::class.java.name) n++
        }
        return n
    }

    fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The car screen as a driver sees it: its window drawn into a bitmap after a few frames. A window left blank reads white, not dark. */
    fun drawn(a: Activity): Bitmap {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        val v = a.window.decorView
        if (v.width == 0 || v.height == 0) {
            val d = a.resources.displayMetrics
            v.measure(View.MeasureSpec.makeMeasureSpec(d.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(d.heightPixels, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, d.widthPixels, d.heightPixels)
        }
        return Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); v.draw(Canvas(it)) }
    }

    /** Car mode on before the test opens the car screen, off after. */
    fun on(car: String = "{}"): TestRule = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() { saved(car); screen(true); start(); try { base.evaluate() } finally { end() } }
        }
    }
}

/** The relative luminance of the colour that covers most of [b]: the car screen's background, as a driver sees it. */
internal fun mostlyLuminance(b: Bitmap): Float {
    val counts = HashMap<Int, Int>()
    for (y in 0 until b.height step 6) for (x in 0 until b.width step 6) { val p = b.getPixel(x, y); counts[p] = (counts[p] ?: 0) + 1 }
    return Color(counts.maxBy { it.value }.key).luminance()
}
