// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import app.heyrobot.core.BatteryHours
import app.heyrobot.core.withFileLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch

/** Idea 28: both processes write battery_hours.json through one temp file, so a write waits for the other's lock. */
class BatteryLogLockTest {
    @Test fun aWriteWaitsForTheOtherWritersLock() {
        val dir = Files.createTempDirectory("battery-hours").toFile()
        try {
            val held = CountDownLatch(1)
            val release = CountDownLatch(1)
            val holder = Thread { withFileLock(File(dir, "battery_hours.lock")) { held.countDown(); release.await() } }.apply { start() }
            held.await()
            val w = Thread { BatteryLog.write(dir, BatteryHours.Reading(1_000L, 50, false)) }.apply { start() }
            w.join(300) // with the lock it can't finish, however long this waits: never flaky the passing way
            assertTrue("wrote while the other writer held the lock", w.isAlive)
            assertFalse(File(dir, "battery_hours.json").exists())
            release.countDown()
            w.join(10_000); holder.join(10_000)
            assertEquals(listOf(BatteryHours.Reading(1_000L, 50, false)), BatteryHours.fromJson(File(dir, "battery_hours.json").readText()))
        } finally { dir.deleteRecursively() }
    }

    @Test fun aFailedReadNeverWipesTheRecord() {
        val dir = Files.createTempDirectory("battery-hours").toFile()
        try {
            val f = File(dir, "battery_hours.json")
            val kept = listOf(BatteryHours.Reading(1_000L, 60, false), BatteryHours.Reading(2_000L, 59, false))
            f.writeText(BatteryHours.toJson(kept))
            val before = f.readText()
            val failed = runCatching { BatteryLog.write(dir, BatteryHours.Reading(3_000L, 58, false)) { throw java.io.IOException("read failed") } }
            assertTrue(failed.isFailure)
            assertEquals(before, f.readText())
            // No file yet is not a failure: the first row is written.
            f.delete()
            BatteryLog.write(dir, BatteryHours.Reading(4_000L, 57, false)) { throw java.io.IOException("not called") }
            assertEquals(listOf(BatteryHours.Reading(4_000L, 57, false)), BatteryHours.fromJson(f.readText()))
        } finally { dir.deleteRecursively() }
    }
}
