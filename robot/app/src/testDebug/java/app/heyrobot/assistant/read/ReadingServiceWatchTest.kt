// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.read

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.RLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * fix-read-aloud-143: "Read it to me" stopped before its first piece. ReadingService's watcher list asked ProtectedBroadcasts
 * for the headset going (ACTION_AUDIO_BECOMING_NOISY), which isn't a protected broadcast, so it threw, the watcher counted
 * as failed and the reading was stopped. Robolectric can't play a reading (the voice, the route, the foreground service), so
 * this runs the narrowest seam that still runs the real list: the service coming up, in English and in French.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReadingServiceWatchTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val lines = mutableListOf<String>()

    @Before fun hook() { RLog.sink = { synchronized(lines) { lines += it } } }
    @After fun unhook() { RLog.sink = null }

    private fun serviceUpWatchesAll() {
        Robolectric.buildService(ReadingService::class.java).create()
        shadowOf(Looper.getMainLooper()).idle()
        // A failed watcher logs read_watch and stops the reading before its first piece.
        assertTrue(synchronized(lines) { lines.filter { it.startsWith("read_watch") } }.toString(), synchronized(lines) { lines.none { it.startsWith("read_watch") } })
        val mine = shadowOf(app).registeredReceivers.filter { it.broadcastReceiver.javaClass.name.startsWith(ReadingService::class.java.name) }
        // The headset going still pauses it: heard by a receiver of its own, not exported.
        val noisy = mine.filter { it.intentFilter.hasAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY) }
        assertEquals(1, noisy.size)
        assertEquals(1, noisy[0].intentFilter.countActions())
        assertEquals(Context.RECEIVER_NOT_EXPORTED, noisy[0].flags and Context.RECEIVER_NOT_EXPORTED)
        // The screen going off still ends or pauses it as before (a protected broadcast, through ProtectedBroadcasts).
        val off = mine.filter { it.intentFilter.hasAction(Intent.ACTION_SCREEN_OFF) }
        assertEquals(1, off.size)
        assertEquals(Context.RECEIVER_EXPORTED, off[0].flags and Context.RECEIVER_EXPORTED)
    }

    @Test fun readItToMeGetsPastItsWatchers() = serviceUpWatchesAll()

    @Config(qualifiers = "fr-rCA")
    @Test fun lisLeMoiGetsPastItsWatchers() = serviceUpWatchesAll()
}
