// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import android.app.Activity
import android.content.res.Configuration
import android.os.Looper
import android.view.WindowInsetsController
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.core.view.WindowCompat
import app.heyrobot.assistant.car.CarModeActivity
import app.heyrobot.assistant.handsfree.HandsFreeHub
import app.heyrobot.core.output.CarFile
import app.heyrobot.sys.HandsFreeFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * polish-car-5-test, F6 (check-polish-car-1 round b): on a light-theme phone the car screen is open, you change "Car
 * screen" between Dark and Follow the phone in Settings and come back to it: its status and navigation bars match the
 * screen you come back to, and the screen is the look you chose. Fails on 9a5901c1b: CarModeActivity sets the bars once,
 * in onCreate, from the look it opened with.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CarLookSwitchBarsTest {
    @get:Rule(order = -2) val timeout = CarDrive.timeLimit()
    @get:Rule(order = -1) val drive = CarDrive.on()
    // merge-car-5-bars-c: the car screen's compositions run on this rule's recomposer and frame clock, which the test drives,
    // not on Compose's main dispatcher and Choreographer, which an earlier test in the same sandbox can leave stuck.
    @get:Rule(order = 0) val compose = createEmptyComposeRule()

    private val dark = "{}"
    private val follow = """{"look":"FOLLOW_PHONE"}"""

    /** Settings' "Car screen" row as :voice gets it: car.json saved and the hub reloaded; car mode stays on. */
    private fun lookSaved(car: String) {
        HandsFreeFiles.store(CarDrive.app).editCar { CarFile.decode("""{"v":1,"on":true,"car":$car}""") }
        HandsFreeHub.reload()
        CarDrive.idle()
    }

    private fun barsAre(where: String, a: Activity, light: Boolean) {
        val w = a.window
        val raw = w.insetsController!!.systemBarsAppearance
        val style = if (light) "light style (dark icons)" else "dark style (light icons)"
        assertEquals("$where: status bar is $style", light, raw and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS != 0)
        assertEquals("$where: navigation bar is $style", light, raw and WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS != 0)
        val c = WindowCompat.getInsetsController(w, w.decorView)
        assertEquals("$where: status bar is $style (insets controller)", light, c.isAppearanceLightStatusBars)
        assertEquals("$where: navigation bar is $style (insets controller)", light, c.isAppearanceLightNavigationBars)
    }

    private fun switched(where: String, from: String, to: String, lightAfter: Boolean) {
        val night = CarDrive.app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        assertNotEquals("$where: the phone is in light theme", Configuration.UI_MODE_NIGHT_YES, night)
        if (from != dark) { CarDrive.saved(from); CarDrive.start() }
        val car = Robolectric.buildActivity(CarModeActivity::class.java).setup()
        try {
            compose.waitForIdle()
            barsAre("$where, as the car screen opens", car.get(), light = !lightAfter)
            car.pause().stop() // Settings opens over the car screen
            lookSaved(to) // "Car screen": the other look
            car.restart().resume() // back to the car screen
            // onStart's look write is outside any composition. On a phone Compose's global snapshot manager sends its apply
            // notification on the main thread at once; in Robolectric that manager is started once per JVM on a dispatcher an
            // earlier test can leave stuck (a dispatch pending when its looper was reset), so the recomposition that sets the
            // bars came by chance. Send it here, as the phone does (merge-car-5-bars-b; TodayHeldRetryTest does the same), and
            // run the recomposition and its frame on the compose rule's clock (merge-car-5-bars-c): the Choreographer frame
            // Compose's main dispatcher waits for may never come in a long run, which kept the bars and the screen as they were.
            Snapshot.sendApplyNotifications()
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            barsAre("$where, back from Settings", car.get(), light = lightAfter)
            val l = mostlyLuminance(CarDrive.drawn(car.get()))
            if (lightAfter) assertTrue("$where: the screen behind them is light too: luminance $l, over 0.5", l > 0.5f)
            else assertTrue("$where: the screen behind them is dark again: luminance $l, under 0.05", l < 0.05f)
        } finally { runCatching { car.pause().stop().destroy() } }
    }

    // F6: fails on 9a5901c1b at "back from Settings: status bar is light style": the bars stay as onCreate set them (dark).
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    @Test fun followThePhoneMidDriveGivesLightBarsOnTheLightScreen() = switched("Dark to Follow the phone", dark, follow, lightAfter = true)

    // F6: as above, in French.
    @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    @Test fun followThePhoneMidDriveGivesLightBarsOnTheLightScreenInFrench() = switched("Dark to Follow the phone, French", dark, follow, lightAfter = true)

    // F6: fails on 9a5901c1b at "back from Settings: status bar is dark style": the bars stay as onCreate set them (light).
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    @Test fun backToDarkMidDriveGivesDarkBarsAgain() = switched("Follow the phone to Dark", follow, dark, lightAfter = false)

    // F6: as above, in French.
    @Config(qualifiers = "fr-rCA-w411dp-h891dp-xhdpi")
    @Test fun backToDarkMidDriveGivesDarkBarsAgainInFrench() = switched("Follow the phone to Dark, French", follow, dark, lightAfter = false)
}
