// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.car

import app.heyrobot.Repo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** feat-car-resume-143: the controller keeps the drive when the car goes, clears it when you end car mode. */
class CarResumeWiringTest {
    private fun code(path: String) = Repo.collapsed(path)
    private val controller = code("assistant/car/CarModeController.kt")
    private fun has(text: String, part: String) = assertTrue(part, text.contains(part))

    @Test fun theCarGoingKeepsItYouEndingItClearsIt() {
        val input = controller.substringAfter("fun input(i: CarInput)").substringBefore("private fun apply(")
        has(input, "val step = CarResume.step(was, next, fx.filterIsInstance<CarEffect.Logged>().firstOrNull { !it.on }?.why)")
        has(input, "if (step.ends) ended(step.why, was)")
        has(input, "if (!next.on || step.ends) {")
        // Ended is decided before the drive's memory is cleared, and what comes back after the machine says ACTIVE.
        assertTrue(input.indexOf("ended(") < input.indexOf("playedThisDrive.clear()"))
        has(input, "if (step.starts) resume()")
        has(input, "if (was.phase == CarPhase.ACTIVE && next.phase == CarPhase.ENDING) saveNow()")
        val ended = controller.substringAfter("private fun ended(").substringBefore("private fun resume(")
        has(ended, "if (!CarResume.keeps(why, shutdown)) clearKept(car)")
        val stop = controller.substringAfter("fun stop()").substringBefore("fun start()")
        assertTrue(stop.indexOf("shutdown = true") < stop.indexOf("input(CarInput.End"))
        // The switch off clears what's kept and writes nothing.
        has(controller.substringAfter("fun reload()").substringBefore("fun stop()"), "if (!settings.resume) clearKept(null)")
        has(controller.substringAfter("private fun write(").substringBefore("private fun clearKept("), "if (!settings.resume) return")
    }

    /** fix-car-resume-143-b: the review's Lows and the delayed play's nit. */
    @Test fun keptPlayLockedReopenAndForgottenCarsAreWired() {
        val input = controller.substringAfter("fun input(i: CarInput)").substringBefore("private fun apply(")
        has(input, "if (i is CarInput.Unlocked) unlockedAt = i.at")
        assertTrue(input.indexOf("unlockedAt = i.at") < input.indexOf("watchers.toList()"))
        val take = controller.substringAfter("fun takeReopen()").substringBefore("fun tileNow(")
        has(take, "CarResume.afterUnlock(unlockedAt, now())")
        has(take, "if (on) { reopenLocked = last; unlockedAt = null }")
        val resume = controller.substringAfter("private fun resume()").substringBefore("fun takeReopen()")
        has(resume, "if (on && state.since == since) scope.launch { try { PanelMusic.carKey(MusicAction.PLAY, play) }")
        assertFalse(resume.contains("carKey(MusicAction.PLAY)"))
        has(controller.substringAfter("fun reload()").substringBefore("fun stop()"), "else dropForgotten()")
        has(controller.substringAfter("private fun dropForgotten()").substringBefore("private fun ended("), "CarResume.forgotten(kept, HandsFreeHub.memory).forEach { clearKept(it) }")
        val music = code("assistant/music/PanelMusic.kt")
        val key = music.substringAfter("suspend fun carKey(").substringBefore("fun carPlaying(")
        assertTrue(key.indexOf("if (a == MusicAction.PLAY && app != null) return carPlayIn(app)") in 0 until key.indexOf("port.key(a)"))
        val aimed = music.substringAfter("private suspend fun carPlayIn(").substringBefore("fun carPlaying(")
        assertTrue(aimed.indexOf("if (port.phoneLockOn && !port.lockAllows(pkg)) return false") in 0 until aimed.indexOf("port.playIn(pkg)"))
        assertFalse(aimed.contains("playPinned") || aimed.contains("port.key("))
    }

    @Test fun onlyKeptAppsAreWrittenAndNothingIsLogged() {
        val tile = controller.substringAfter("fun tileNow(").substringBefore("// ----")
        has(tile, "pkg?.takeIf { it in playedThisDrive || it == pinned }")
        val session = controller.substringAfter("the drive's session").substringBefore("// ------------------------------------------------------------------ the machine")
        assertFalse(Regex("""VoiceLog|CarSessions|\.title|\.artist""").containsMatchIn(session))
    }

    @Test fun theAppComesBackBesideTheCarScreenThroughItsLocks() {
        val a = code("assistant/car/CarModeActivity.kt")
        val reopen = a.substringAfter("private fun reopenIfDue()").substringBefore("/** The tile's app name")
        has(reopen, "CarModeController.takeReopen()")
        assertTrue(reopen.indexOf("CarOpen.app(") < reopen.indexOf("CarSplitOpen.start("))
        has(reopen, "if (gate != CarOpen.Gate.OPEN) return")
        assertFalse(reopen.contains("startActivity("))
    }
}
