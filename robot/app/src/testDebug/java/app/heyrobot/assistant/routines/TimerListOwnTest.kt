// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.routines

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.core.i18n.Lang
import app.heyrobot.sys.OwnTimerStore
import app.heyrobot.sys.RobotTimers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * fix-143-tim (phone-143-rc8, "Reads wrong" 1): TimerLeftTest's rows as on the Pixel 8, where Robot can ring its own timers
 * (notifications allowed), so "Set a timer for 3 hours" is Robot's own timer (OwnTimerStore), not one handed to the clock app.
 * "What timers do I have?" then got "Robot hasn't set a timer": the list asks read only the clock app's record (RobotTimers).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TimerListOwnTest {
    private val ctx: Context get() = VoiceHub.app
    private val none = "Robot hasn't set a timer. It can't see one set in your clock app: check there."
    private val threeHours = Regex("""\b3 hours\b""")
    private val troisHeures = Regex("""\b3 heures\b""")

    @Before fun on() {
        VoiceHub.init(ApplicationProvider.getApplicationContext())
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        RobotTimers.clear(ctx)
        OwnTimerStore.setOn(ctx, true); OwnTimerStore.answered(ctx, true); OwnTimerStore.update(ctx) { emptyList() }
    }

    @After fun off() { OwnTimerStore.update(ctx) { emptyList() }; OwnTimerStore.setOn(ctx, false); RobotTimers.clear(ctx) }

    private fun turn(host: TimerLeftTest.Fake, words: String): String {
        val cmd = requireNotNull(PanelRoutines.route(words, fromContent = false)) { "not routed: $words" }
        runBlocking { PanelRoutines.handle("reply", cmd, host, words) }
        return host.text
    }

    @Test fun ownTimerSetThenTheListAsksNameIt() {
        for (ask in listOf("What timers do I have?", "Do I have any timers?", "List my timers")) {
            OwnTimerStore.update(ctx) { emptyList() }
            val h = TimerLeftTest.Fake()
            val set = turn(h, "Set a timer for 3 hours")
            assertTrue(set, threeHours.containsMatchIn(set))
            assertTrue("$ask: own timer, not the clock's", OwnTimerStore.load(ctx, System.currentTimeMillis()).isNotEmpty())
            val r = turn(h, ask)
            assertNotEquals(ask, none, r)
            assertTrue("$ask: $r", threeHours.containsMatchIn(r))
            assertEquals(ask, emptyList<String>(), h.launched)
        }
    }

    @Test fun afterHowLongIsLeftOnItTheListStillNamesIt() {
        val h = TimerLeftTest.Fake()
        turn(h, "Set a timer for 3 hours")
        val left = turn(h, "how much time is left on my timer")
        assertTrue(left, threeHours.containsMatchIn(left))
        val r = turn(h, "What timers do I have?")
        assertTrue(r, threeHours.containsMatchIn(r))
    }

    @Test fun enFrancaisLaListeNommeLaMinuterie() {
        for (ask in listOf("Quels minuteurs j'ai ?", "J'ai des minuteries ?")) {
            OwnTimerStore.update(ctx) { emptyList() }
            val h = TimerLeftTest.Fake(lang = Lang.FR)
            turn(h, "mets une minuterie de 3 heures")
            val r = turn(h, ask)
            assertTrue("$ask: $r", troisHeures.containsMatchIn(r))
        }
    }

    @Test fun noneSetAndSetThenCancelledSayTodaysNone() {
        assertEquals(none, turn(TimerLeftTest.Fake(), "What timers do I have?"))
        val h = TimerLeftTest.Fake()
        turn(h, "Set a timer for 3 hours")
        turn(h, "cancel the timer")
        assertEquals(none, turn(h, "What timers do I have?"))
        assertEquals(emptyList<String>(), h.launched)
    }
}
