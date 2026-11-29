// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.backup

import app.heyrobot.core.ListenPause
import app.heyrobot.core.car.CarHearMe
import app.heyrobot.core.car.CarSettings
import app.heyrobot.core.everyday.EverydaySettings
import app.heyrobot.core.everyday.MusicApp
import app.heyrobot.core.output.CarFile
import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.HandsFreeStore
import app.heyrobot.core.output.HeadsetFile
import app.heyrobot.core.output.Places
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** merge-all-10: listen-wait's car rows and car-drive's podcast app, each as its side meant, through a restore. */
class RestoreCarHearingTest {
    private val backup = CarFile(on = true, settings = CarSettings(hearMe = CarHearMe.NORMAL, waitPause = ListenPause.VERY_LONG))

    private fun restored(mine: Boolean) =
        RestoreMerge.handsfree(DeviceMemory(), HeadsetFile(), CarFile(), Places(), mapOf(HandsFreeStore.CAR to backup.encode()), RestoreMode.REPLACE, mine).car.settings

    @Test fun aBackupBringsBackHowTheCarHearsYou() {
        for (mine in listOf(true, false)) {
            assertEquals(CarHearMe.NORMAL, restored(mine).hearMe)
            assertEquals(ListenPause.VERY_LONG, restored(mine).waitPause)
        }
    }

    @get:Rule val tmp = TemporaryFolder()
    private val there = "com.example.theremaps"
    private val withMaps = backup.copy(directionsSeen = there, directionsRead = there)

    /** car-directions-3-d: the maps app seen and read is this phone's; the rest of car.json comes back as before. */
    @Test fun aBackupDoesNotCarryTheMapsAppSeen() {
        for (mine in listOf(true, false)) {
            val r = RestoreMerge.handsfree(DeviceMemory(), HeadsetFile(), CarFile(), Places(), mapOf(HandsFreeStore.CAR to withMaps.encode()), RestoreMode.REPLACE, mine).car
            assertEquals(null, r.directionsSeen)
            assertEquals(null, r.directionsRead)
            assertEquals(RestoreMerge.handsfree(DeviceMemory(), HeadsetFile(), CarFile(), Places(), mapOf(HandsFreeStore.CAR to backup.encode()), RestoreMode.REPLACE, mine).car, r)
        }
        val here = CarFile(directionsSeen = "com.example.heremaps")
        val kept = RestoreMerge.handsfree(DeviceMemory(), HeadsetFile(), here, Places(), mapOf(HandsFreeStore.CAR to withMaps.encode()), RestoreMode.REPLACE, true).car
        assertEquals("com.example.heremaps" to null, kept.directionsSeen to kept.directionsRead)
    }

    /** The finish step keeps this phone's two fields as they are then, even when the staged file holds others. */
    @Test fun finishingKeepsThisPhonesMapsAppSeen() {
        val dir = tmp.newFolder("hf")
        val staging = tmp.newFolder("staging")
        val hf = HandsFreeStore(dir)
        hf.editCar { it.copy(directionsSeen = "com.example.heremaps", directionsRead = "com.example.heremaps") }
        File(staging, HandsFreeStore.CAR).writeText(withMaps.encode())
        RestoreFinish.handsfree(hf, staging)
        assertEquals(backup.copy(directionsSeen = "com.example.heremaps", directionsRead = "com.example.heremaps"), hf.car())
        File(staging, HandsFreeStore.CAR).writeText(withMaps.encode())
        val fresh = HandsFreeStore(tmp.newFolder("fresh"))
        RestoreFinish.handsfree(fresh, staging)
        assertEquals(backup, fresh.car())
    }

    @Test fun aBackupLeavesThisPhonesPodcastApp() {
        val here = MusicApp("com.example.here", "a".repeat(64), "Here")
        val there = MusicApp("com.example.there", "b".repeat(64), "There")
        val kept = RestoreSafety.everyday(EverydaySettings(podcastApp = here), EverydaySettings(podcastApp = there), mine = true).value
        assertEquals(here, kept.podcastApp)
    }
}
