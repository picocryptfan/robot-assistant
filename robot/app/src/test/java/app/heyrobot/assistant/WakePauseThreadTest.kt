// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Idea 28: the voice process reads and deletes wake_pause.json on its worker, never its main thread. */
class WakePauseThreadTest {
    private val lines = File("src/main/java/app/heyrobot/assistant/VoiceHub.kt").readLines()

    @Test fun pauseFileOnlyOnTheWorker() {
        val calls = lines.filter { (it.contains("loadLowPause()") && !it.contains("fun loadLowPause")) || it.contains("WakePause.clear(") }
            .filterNot { it.contains("lowPause = if") } // inside loadLowPause itself
        assertTrue(calls.size >= 3)
        calls.forEach { assertTrue(it.trim(), it.contains("worker.post {")) }
    }
}
