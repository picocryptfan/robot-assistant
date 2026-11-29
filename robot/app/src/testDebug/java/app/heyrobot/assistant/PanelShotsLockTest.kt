// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.app.KeyguardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.DoneReason
import app.heyrobot.core.ReplyVoice
import app.heyrobot.core.TurnRole
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.LockStrings
import app.heyrobot.core.i18n.ShotStrings
import app.heyrobot.core.lock.LockFor
import app.heyrobot.core.shots.ShotStore
import app.heyrobot.lock.LockEngine
import app.heyrobot.lock.PhoneLockNow
import app.heyrobot.lock.clearLocks
import app.heyrobot.lock.writeLockOnNow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// fix-screenshots-d item 5, review-screenshots-c: once the phone locks mid-answer, what streamed goes and nothing
// more shows, even after it unlocks again. fix-sec-14-i (security-14 Vuln 5): a Phone lock keeps your screenshots
// to you as the lock screen does, whoever holds the phone.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PanelShotsLockTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(60)

    /** The one VoiceHub reads from: it keeps the first test's for the whole run (AskedRoutineSomeoneElseTest). */
    private val ctx: Context by lazy { VoiceHub.init(ApplicationProvider.getApplicationContext()); VoiceHub.app }
    private val kg get() = shadowOf(ctx.getSystemService(KeyguardManager::class.java))
    private val en = Langs(Lang.EN, Lang.EN, Lang.EN)
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)

    @Before fun open() {
        kg.setIsDeviceLocked(false)
        kg.setKeyguardLocked(false)
    }

    @After fun lockOff() = ctx.clearLocks()

    private fun lockOn(who: LockFor) {
        ctx.writeLockOnNow("lk_shots0", who = who)
        LockEngine.refresh(ctx)
        assertTrue(PhoneLockNow.on(ctx))
    }

    private class Asked(val text: String?, val said: List<String>, val reached: Boolean, val done: DoneReason?)

    /** A screenshot question asked for real through PanelShots, with the index replaced by one that records a read. */
    private fun ask(question: String, langs: Langs): Asked {
        val replies = PanelReplies(MutableStateFlow(PanelState(convId = "c", turns = listOf(UiTurn("r", TurnRole.ASSISTANT, "")))))
        val voice = ReplyVoice().also { it.start("r") }
        val said = ArrayList<String>()
        var reached = false
        var done: DoneReason? = null
        val shots = PanelShots(replies, voice, speak = { true }, say = { said += it }, finish = { _, d -> done = d },
            load = { reached = true; ShotStore.Load.Ready(emptyMap()) })
        assertTrue(runBlocking { shots.run("r", question, langs, attached = false, helperMode = false, untrusted = false) })
        voice.feed("r", " ", true).forEach { said += it }
        return Asked(replies.text("r"), said, reached, done)
    }

    private fun closedUnderLock(question: String, langs: Langs) {
        lockOn(LockFor.SOMEONE_ELSE)
        val a = ask(question, langs)
        val line = LockStrings.closedNow().render(langs)
        assertEquals(line, a.text)
        assertFalse("the index was read under a Phone lock", a.reached)
        assertTrue(a.said.joinToString(" "), a.said.all { line.contains(it.trim()) })
        assertEquals(DoneReason.END, a.done)
    }

    @Test fun aPhoneLockForSomeoneElseKeepsTheScreenshotsClosed() =
        closedUnderLock("What does my screenshot of the bank page say?", en)

    @Test fun aPhoneLockForSomeoneElseKeepsTheScreenshotsClosedInFrench() =
        closedUnderLock("Que dit ma capture d'écran de la page de la banque ?", fr)

    @Test fun withNoLockTheIndexAnswers() {
        val a = ask("What does my screenshot of the bank page say?", en)
        assertTrue(a.reached)
        assertNotEquals(LockStrings.closedNow().render(en), a.text)
        assertNotEquals(ShotStrings.unlockFirst().render(en), a.text)
    }

    @Test fun theLockScreenStillSaysUnlockFirst() {
        kg.setIsDeviceLocked(true)
        val a = ask("Que dit ma capture d'écran de la page de la banque ?", fr)
        assertEquals(ShotStrings.unlockFirst().render(fr), a.text)
        assertFalse(a.reached)
    }

    @Test fun nothingStreamsOnceThePhoneLocks() {
        val replies = PanelReplies(MutableStateFlow(PanelState(convId = "c", turns = listOf(UiTurn("r", TurnRole.ASSISTANT, "")))))
        val s = ShotStream(replies, "r") { PanelShots.locked(ctx) }
        s.onText("Your Wi-Fi")
        assertEquals("Your Wi-Fi", replies.text("r"))
        kg.setIsDeviceLocked(true)
        s.onText("Your Wi-Fi screenshot")
        assertEquals("", replies.text("r"))
        kg.setIsDeviceLocked(false)
        s.onText("Your Wi-Fi screenshot is from 3 November")
        assertEquals("", replies.text("r"))
    }

    @Test fun nothingStreamsOnceAPhoneLockStarts() {
        val replies = PanelReplies(MutableStateFlow(PanelState(convId = "c", turns = listOf(UiTurn("r", TurnRole.ASSISTANT, "")))))
        val s = ShotStream(replies, "r") { PanelShots.locked(ctx) }
        s.onText("Your bank balance")
        assertEquals("Your bank balance", replies.text("r"))
        lockOn(LockFor.SOMEONE_ELSE)
        s.onText("Your bank balance is 4,210")
        assertEquals("", replies.text("r"))
        ctx.clearLocks()
        LockEngine.refresh(ctx)
        s.onText("Your bank balance is 4,210 dollars")
        assertEquals("", replies.text("r"))
    }
}
