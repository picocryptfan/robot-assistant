// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 1.0 audit ipc-3: the unlock (USER_PRESENT, sent by SystemUI) reaches the receivers registered for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProtectedBroadcastsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun theUnlockReachesItsReceivers() {
        var seen = 0
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { seen++ } }
        ProtectedBroadcasts.register(ctx, r, ProtectedBroadcasts.filter(Intent.ACTION_USER_PRESENT))
        ctx.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, seen)
        // Only protected system broadcasts may be exported this way.
        assertTrue(runCatching { ProtectedBroadcasts.filter("com.android.deskclock.ALARM_ALERT") }.isFailure)
        assertTrue(runCatching { ProtectedBroadcasts.register(ctx, r, IntentFilter("ai.robot_app.X")) }.isFailure)
        // fix-read-aloud-143: the headset going is not a protected broadcast; it stays out of the exported list.
        assertTrue(runCatching { ProtectedBroadcasts.filter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY) }.isFailure)
    }

    /**
     * fix-read-aloud-143: a filter with an action outside [ProtectedBroadcasts.ACTIONS] throws at run time, so its watcher
     * fails (Read it to me stopped before its first piece). Every filter in the app's code names protected actions only.
     */
    @Test fun everyFilterInTheCodeIsMadeOfProtectedActions() {
        val owners = mapOf("Intent" to android.content.Intent::class.java, "AudioManager" to android.media.AudioManager::class.java)
        val calls = File("src/main/java").walkTopDown().filter { it.extension == "kt" && it.name != "ProtectedBroadcasts.kt" }
            .flatMap { f -> Regex("""ProtectedBroadcasts\.filter\(([^)]*)\)""").findAll(f.readText()).map { f.name to it.groupValues[1] } }.toList()
        assertTrue("filters found: ${calls.size}", calls.size >= 15)
        for ((file, args) in calls) {
            val names = Regex("""(\w+)\.(ACTION_\w+)""").findAll(args).toList()
            assertEquals("$file: $args", args.split(',').count { it.isNotBlank() }, names.size)
            for (n in names) {
                val owner = owners[n.groupValues[1]] ?: error("$file: ${n.value}")
                val action = owner.getField(n.groupValues[2]).get(null) as String
                assertTrue("$file: ${n.value} is not a protected system broadcast", action in ProtectedBroadcasts.ACTIONS)
            }
        }
    }
}
