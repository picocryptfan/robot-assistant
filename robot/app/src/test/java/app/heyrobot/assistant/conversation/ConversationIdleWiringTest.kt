// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.conversation

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-conversation-idle-stop: the idle stop's wiring in ConversationSession, read from the source (L1, L2, M1, M2). */
class ConversationIdleWiringTest {
    private val dir = "src/main/java/app/heyrobot/assistant"
    private val session = File("$dir/conversation/ConversationSession.kt").readText()
    private val service = File("$dir/conversation/ConversationService.kt").readText()
    private val engine = File("../voice/src/main/java/app/heyrobot/voice/ConversationEngine.kt").readText()

    private fun body(src: String, head: String): String {
        val i = src.indexOf(head)
        assertTrue(head, i >= 0)
        val next = src.indexOf("\n    private fun ", i + head.length).let { if (it < 0) src.length else it }
        return src.substring(i, next)
    }

    // L1: the notice "I turned the microphone off" goes when a new session starts.
    @Test fun aNewSessionTakesTheIdleNoticeAway() {
        assertTrue(body(session, "private fun startNow(").contains("ConversationNotices.clearIdle(app)"))
        assertTrue(Regex("""fun clearIdle\(ctx: Context\) \{[^}]*cancel\(RESUME_ID \+ 3\)""").containsMatchIn(service))
        assertTrue(Regex("""fun idleStopped\([^)]*\) \{[\s\S]*?notify\(RESUME_ID \+ 3,""").containsMatchIn(service))
    }

    // L2: the tick hands IdleStop the saved lines, the pause and the engine's open speech.
    @Test fun theTickHandsIdleStopItsInputs() {
        assertTrue(body(session, "private fun onTick(").contains(
            "if (idle.tick(nowE, w.lines, paused = _state.value.status == Status.PAUSED, busy = engine?.busy == true)) return stopNow(ConvStop.FORGOTTEN)"))
        val busy = engine.lines().single { "val busy: Boolean" in it }
        assertTrue(busy, "waiting.get() > 0" in busy && "cutter.open" in busy)
    }

    // M1, M2: the words come from the limit that fired and from your wake settings.
    @Test fun theWordsComeFromTheLimitAndYourSettings() {
        val stop = body(session, "private fun stopNow(")
        assertTrue(stop.contains("ConversationNotices.idleText(app, idle.endedPaused, idle.minutes, inNotice = false)"))
        assertTrue(stop.contains("ConversationNotices.idleStopped(app, idle.endedPaused, idle.minutes)"))
        assertTrue(service.contains("IdleStop.again(VoiceHub.settings, VoiceHub.wakeListens(), locked, secure)"))
        // fix-conversation-idle-stop-c, L9: a secure lock means a later locked start is refused; L8: the spoken minutes are the limit's.
        assertTrue(service.contains("val secure = try { ctx.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure } catch (_: Throwable) { true }"))
        assertTrue(stop.contains("app.getString(spoken, idle.minutes)"))
    }

    // fix-conversation-idle-stop-c, L7: both cards ask ConversationCards, so the screen shows one Start.
    @Test fun theScreenAsksWhichStartShows() {
        val activity = File("$dir/conversation/ConversationActivity.kt").readText()
        assertTrue(activity.contains("else if (ConversationCards.start(ui.active, ui.lines.isNotEmpty(), locked)) StartCard("))
        assertTrue(activity.contains("start = ConversationCards.savedStart(ask != null, ui.active, ui.lines.isNotEmpty(), locked)"))
        assertTrue(activity.contains("if (start) OutlinedButton(onClick = onAgain,"))
    }
}
