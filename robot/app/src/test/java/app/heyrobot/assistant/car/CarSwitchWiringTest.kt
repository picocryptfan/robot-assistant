// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import app.heyrobot.Repo
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** feat-car-pair-143: the fourth button's switch opens through the same locks as any app beside the car screen. */
class CarSwitchWiringTest {
    private fun code(path: String) = Repo.collapsed(path)

    @Test fun theSwitchOpensThroughTheLocksAndItsSigner() {
        val a = code("assistant/car/CarModeActivity.kt")
        // The tap opens what the button shows (the screen's swap, CarBeside.swap) through openApp, as a pinned app.
        assertTrue(a.contains("if (layout().fourth is CarFourth.Switch && c is CarMusicChoice.Open) openApp(c.app, switch = true)"))
        val open = a.substringAfter("private fun openApp(").substringBefore("refresh()")
        // Phone lock and the lock screen's trusted session first (CarOpen.app), then the signer pinned in Settings.
        assertTrue(open.indexOf("CarOpen.app(app.pkg") in 0 until open.indexOf("MusicApps.check(this, app)"))
        assertTrue(open.contains("if (!switch || opened) CarBeside.appOpen(app.pkg, opened, no != null, CarModeController.lastBeside)"))
        // Car mode resume checks the switch's apps' signers too.
        assertTrue(a.contains("(layout().fourth as? CarFourth.Switch)?.let { s -> listOf(s.first, s.second).firstOrNull { it.pkg == last.pkg } }"))
    }

    @Test fun theSettingsPinEachAppWithItsSigner() {
        val s = code("ui/settings/CarLayoutSettings.kt")
        val pick = s.substringAfter("SwitchAppDialog(slot, draft").substringBefore("if (!open) return")
        assertTrue(pick.contains("MusicApps.signer(app, c.pkg)") && pick.contains("MusicApp.valid(c.pkg, sha, c.label)"))
        assertTrue(s.contains("MusicApps.check(ctx, it) == MusicApps.PinNow.OK"))
    }

    /** fix-car-pair-143-b: locked, the switch's maps app takes the Maps button's gate ("maps in car"), not Phone lock's list. */
    @Test fun theSwitchsMapsAppTakesTheMapsGate() {
        val open = code("assistant/car/CarModeActivity.kt").substringAfter("private fun openApp(").substringBefore("refresh()")
        val gate = "if (switch && app.pkg == mapsPkg) closed(CarOpen.maps(Assistant.keyguard(this), CarModeController.trusted, lockOn, lockOn && PhoneLockNow.mapsInCar(this))) else closed(CarOpen.app(app.pkg"
        assertTrue(open.contains(gate))
        assertTrue(open.indexOf(gate) in 0 until open.indexOf("MusicApps.check(this, app)"))
    }

    /** fix-car-pair-143-b: the first app gone or re-signed, the button offers the second. */
    @Test fun aGoneFirstAppOffersTheSecond() {
        val a = code("assistant/car/CarModeActivity.kt")
        assertTrue(a.contains("switchFirstGone = (layout().fourth as? CarFourth.Switch)?.let { s -> withContext(Dispatchers.IO) { MusicApps.check(this@CarModeActivity, s.first) } != MusicApps.PinNow.OK } ?: false"))
        assertTrue(a.contains("CarBeside.pick(CarMusicChoice.of(pinned, podcast), onTile, c.besideThisDrive), switchFirstGone)"))
    }

    /** fix-car-pair-143-b: the First and Second rows say when an app's signer changed, as the pinned app's row does. */
    @Test fun theSwitchRowsShowAReplacedSigner() {
        val s = code("ui/settings/CarLayoutSettings.kt")
        assertTrue(s.contains("(MusicApps.check(app, s.first) == MusicApps.PinNow.REPLACED) to (MusicApps.check(app, s.second) == MusicApps.PinNow.REPLACED)"))
        assertTrue(s.contains("pinLabel(fourth.first, switchReplaced.first)") && s.contains("pinLabel(fourth.second, switchReplaced.second)"))
        assertTrue(s.contains("if (replaced) stringResource(R.string.car_fourth_replaced, a.label) else a.label"))
    }
}
