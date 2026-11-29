// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.app.KeyguardManager
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.assistant.routines.OwnTimerPanel
import app.heyrobot.core.OwnTimers
import app.heyrobot.core.TimerCommand
import app.heyrobot.core.ActionRecord
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.FollowUps
import app.heyrobot.core.ToolName
import app.heyrobot.core.TurnRole
import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertNotNull
import java.time.Instant
import java.time.ZoneId
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** named-timers: the ring path on Android's own services: the alarm, the notification, boot, a killed process. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OwnTimerRingTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val am get() = ctx.getSystemService(AlarmManager::class.java)
    private fun say(c: TimerCommand) = OwnTimerPanel.answer(ctx, c) { true }.render(Langs.EN)
    private fun alarmAt(): Long? = shadowOf(am).scheduledAlarms.lastOrNull { it.operation == OwnTimerAlarms.intent(ctx) }?.triggerAtTime
    private fun ringNote(id: Int): Notification? = shadowOf(nm).getNotification(OwnTimerIntents.NOTE_BASE + id)

    @Before fun on() {
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        OwnTimerStore.setOn(ctx, true)
        // The ring's screen hook lives in the object for the process, as on a phone, but each test gets a new Application:
        // one left from an earlier test's named ring would be registered on that test's app, so this one's unlock never reached it.
        OwnTimerRing::class.java.getDeclaredField("screenHook").apply { isAccessible = true }.set(null, null)
    }

    @Test fun aNamedTimerIsKeptOnDiskAndArmsTheExactAlarm() {
        assertTrue(say(TimerCommand.Set("pasta", 540, false)).startsWith("The pasta timer is set for 9"))
        val t = OwnTimerStore.load(ctx).single()
        assertEquals(t.ends, alarmAt())
    }

    @Test fun bootSetsTheAlarmAgainAndAKilledProcessLosesNothing() {
        say(TimerCommand.Set("eggs", 120, false))
        am.cancel(OwnTimerAlarms.intent(ctx))
        assertNull(alarmAt())
        // Nothing is held in memory: the receiver reads the file, as a new process would.
        assertFalse(OwnTimerRing.receive(ctx, Intent(Intent.ACTION_BOOT_COMPLETED)))
        assertEquals(OwnTimerStore.load(ctx).single().ends, alarmAt())
    }

    @Test fun itRingsInsistentlyAsAnAlarmAndStopStopsIt() {
        say(TimerCommand.Set("pasta", 60, false))
        val t = OwnTimerStore.load(ctx).single()
        OwnTimerRing.onFire(ctx, t.ends + 500)
        val n = ringNote(t.id)!!
        assertTrue(n.flags and Notification.FLAG_INSISTENT != 0)
        assertEquals(Notification.CATEGORY_ALARM, n.category)
        assertEquals(AudioAttributes.USAGE_ALARM, nm.getNotificationChannel(OwnTimerIntents.CHANNEL).audioAttributes.usage)
        assertEquals(1, OwnTimers.ringing(OwnTimerStore.load(ctx, t.ends + 600), t.ends + 600).size)
        assertTrue(OwnTimerRing.receive(ctx, Intent(OwnTimerIntents.ACTION_STOP).putExtra(OwnTimerIntents.EXTRA_ID, t.id)))
        assertNull(ringNote(t.id))
        assertTrue(OwnTimerStore.load(ctx).isEmpty())
    }

    @Test fun aTimerThatEndedWhileThePhoneWasOffRingsLateOrIsToldMissed() {
        val now = System.currentTimeMillis()
        OwnTimerStore.update(ctx, now) { (OwnTimers.add(it, "bread", 60, now - 20 * 60_000) as OwnTimers.Added.Ok).timers }
        OwnTimerStore.update(ctx, now) { (OwnTimers.add(it, "rice", 60, now - 3 * 3_600_000) as OwnTimers.Added.Ok).timers }
        OwnTimerRing.receive(ctx, Intent(Intent.ACTION_BOOT_COMPLETED))
        val late = ringNote(1)!!
        assertTrue(late.flags and Notification.FLAG_INSISTENT != 0)
        assertTrue(late.extras.getString(Notification.EXTRA_TEXT)!!.startsWith("Late"))
        val missed = ringNote(2)!!
        assertEquals(0, missed.flags and Notification.FLAG_INSISTENT)
        assertEquals("Timer missed", missed.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(listOf("bread"), OwnTimerStore.load(ctx).map { it.name })
        assertNull(alarmAt())
    }

    @Test fun howLongCancelAndStopByVoice() {
        say(TimerCommand.Set("pasta", 540, false))
        say(TimerCommand.Set("eggs", 120, false))
        assertTrue(say(TimerCommand.Left("pasta", false)).startsWith("The pasta timer has 9 minutes left"))
        assertTrue(say(TimerCommand.Cancel("", false)).startsWith("You have 2 timers. Say which one to cancel."))
        assertEquals("The eggs timer is cancelled.", say(TimerCommand.Cancel("eggs", false)))
        val t = OwnTimerStore.load(ctx).single()
        assertEquals(t.ends, alarmAt())
        OwnTimerRing.onFire(ctx, t.ends + 1)
        // The ring ended at t.ends + 1; the list is read at the real time here, so it is marked rung as below.
        OwnTimerStore.update(ctx) { OwnTimers.rang(it, setOf(t.id), System.currentTimeMillis()) }
        assertEquals("Timer stopped.", say(TimerCommand.Stop("", false)))
        assertNull(ringNote(t.id))
    }

    @Test fun withNotificationsOffTheTimerGoesToTheClockAndRobotSaysWhy() {
        shadowOf(ctx as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertNull(OwnTimerPanel.forTool(ctx, 300))
        assertTrue(say(TimerCommand.Set("pasta", 300, false)).startsWith("Robot can't ring because its notifications are off"))
        assertTrue(OwnTimerStore.load(ctx).isEmpty())
    }

    @Test fun offTheModelsTimerStaysTheClocks() {
        OwnTimerStore.setOn(ctx, false)
        assertNull(OwnTimerPanel.forTool(ctx, 300))
        assertNull(OwnTimerPanel.route(ctx, "pasta timer nine minutes"))
    }

    @Test fun anHourOnTheClockLeavesTheTimerEndingOnTime() {
        Settings.Global.putInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 4)
        val wall = System.currentTimeMillis()
        val el = 50_000L
        OwnTimerStore.update(ctx, wall, el) { (OwnTimers.add(it, "pasta", 600, wall) as OwnTimers.Added.Ok).timers }
        val moved = wall + 3_600_000 + 10_000
        val l = OwnTimerStore.load(ctx, moved, el + 10_000)
        assertEquals(moved + 590_000, l.single().ends)
        assertTrue(OwnTimers.due(l, moved).isEmpty())
    }

    @Test fun aCancelLandingAsTheRingReadsTheListNeverLeavesARingWithoutItsTimer() {
        say(TimerCommand.Set("pasta", 60, false))
        val t = OwnTimerStore.load(ctx).single()
        OwnTimerStore.afterRead = { OwnTimerStore.afterRead = null; OwnTimerRing.cancel(ctx, setOf(t.id)) }
        try { OwnTimerRing.onFire(ctx, t.ends + 1_000) } finally { OwnTimerStore.afterRead = null }
        val kept = OwnTimerStore.load(ctx, t.ends + 1_000).singleOrNull { it.id == t.id }
        assertEquals(kept != null && kept.rang > 0, ringNote(t.id) != null)
    }

    @Test fun theNameStaysOffALockedScreenAndComesBackAtTheUnlock() {
        val km = shadowOf(ctx.getSystemService(KeyguardManager::class.java))
        say(TimerCommand.Set("pasta", 60, false))
        val t = OwnTimerStore.load(ctx).single()
        fun title() = ringNote(t.id)!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        km.setKeyguardLocked(true)
        OwnTimerRing.onFire(ctx, t.ends + 1_000)
        assertEquals("Timer", title())
        assertEquals("Timer", ringNote(t.id)!!.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        km.setKeyguardLocked(false)
        ctx.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("pasta timer", title())
        assertTrue(ringNote(t.id)!!.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        // The screen going off takes the name down again, before the lock screen shows.
        ctx.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Timer", title())
    }

    // fix-143-tim-c (phone-143-rc9 reads wrong 1 to 3), each row as it was said, the outcome read from Robot's list on disk.
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private fun sayIn(c: TimerCommand, l: Langs) = OwnTimerPanel.answer(ctx, c) { true }.render(l)
    /** The panel's way to Robot's own timers (PanelController: FollowUps.said to the routines, then OwnTimerPanel.route); null
     *  when the words go elsewhere (the clock's card, the model). */
    private fun panel(q: String, h: List<ChatTurn>, l: Langs = Langs.EN): String? =
        OwnTimerPanel.route(ctx, FollowUps.said(q, h, FollowUps.To.ROUTINES) ?: q)?.let { sayIn(it, l) }
    private fun turns(vararg t: Pair<String, String>): List<ChatTurn> = t.toList().flatMapIndexed { i, (u, r) ->
        listOf(ChatTurn("u$i", TurnRole.USER, u, 2L * i), ChatTurn("r$i", TurnRole.ASSISTANT, r, 2L * i + 1)) }
    private fun clear() = OwnTimerStore.update(ctx) { emptyList() }
    /** Two unnamed timers, 10 and 30 minutes, set in that order: their ends, first then second. */
    private fun twoTimers(): Pair<Long, Long> {
        clear()
        say(TimerCommand.Set("", 600, false)); say(TimerCommand.Set("", 1800, false))
        val l = OwnTimerStore.load(ctx).sortedBy { it.ends }
        assertEquals("two timers set", 2, l.size)
        return l[0].ends to l[1].ends
    }
    private fun ends() = OwnTimerStore.load(ctx).map { it.ends }

    // TIM-3: a 3-hour timer running, "Set another for 2 hours for the roast" got a confirm card and nothing was set.
    @Test fun setAnotherForTheRoastWhileATimerRunsSetsASecondNamedTimer() {
        for ((q, name, l) in listOf(Triple("Set another for 2 hours for the roast", "roast", Langs.EN), Triple("Mets-en une autre de 2 heures pour le rôti", "rôti", fr))) {
            clear()
            say(TimerCommand.Set("", 3 * 3600L, false))
            val before = System.currentTimeMillis()
            val c = OwnTimerPanel.route(ctx, q)
            assertTrue("$q: $c (Robot's own words, so no model and no card)", c is TimerCommand.Set)
            sayIn(c!!, l)
            val kept = OwnTimerStore.load(ctx)
            assertEquals(q, listOf("", name), kept.map { it.name }.sorted())
            assertTrue(q, kept.single { it.name == name }.ends - before in 7_190_000L..7_201_000L)
            assertEquals(q, kept.minOf { it.ends }, alarmAt())
            // Asked while the roast timer runs: the loop's French round clears it first.
            // Just set, so a 2-hour timer reads as 2 hours left (Robot rounds up), as on the phone.
            if (l == Langs.EN) panel("How long is left on the roast?", emptyList()).let { assertTrue("$q: $it", it!!.startsWith("The roast timer has 2 hours left")) }
        }
    }

    // TIM-8: a timer, the light on and off, "How long is left on it?", then "Cancel it": the model said it couldn't.
    @Test fun cancelItAfterTheLightAndATimerQuestionCancelsTheTimer() {
        for ((w, l) in listOf(listOf("Set a timer for 10 minutes", "Turn on the flashlight", "Turn it off", "How long is left on it?", "Cancel it", "Your timer is cancelled.") to Langs.EN,
            listOf("Mets une minuterie de 10 minutes", "Allume la lampe de poche", "Éteins-la", "Combien de temps il reste ?", "Annule-la", "Ta minuterie est annulée.") to fr)) {
            clear()
            val set = OwnTimerPanel.route(ctx, w[0])!!
            fun light(id: String, u: String, r: String, at: Long) = listOf(ChatTurn("u$id", TurnRole.USER, u, at),
                ChatTurn("r$id", TurnRole.ASSISTANT, r, at + 1, actions = listOf(ActionRecord(ToolName.FLASHLIGHT, r, ActionStatus.DONE))))
            val h = listOf(ChatTurn("1", TurnRole.USER, w[0], 0L), ChatTurn("2", TurnRole.ASSISTANT, sayIn(set, l), 1L, actions = listOfNotNull(FollowUps.ownTimerSet(set, set = true)))) +
                light("3", w[1], "Flashlight on.", 2L) + light("5", w[2], "Flashlight off.", 4L) +
                listOf(ChatTurn("7", TurnRole.USER, w[3], 6L), ChatTurn("8", TurnRole.ASSISTANT, "Your timer has 9 minutes left.", 7L))
            assertEquals(w[4], w[5], panel(w[4], h, l))
            assertTrue(w[4], OwnTimerStore.load(ctx).isEmpty())
        }
    }

    // Two timers: "Cancel my timer" -> "Say which one to cancel."; "The first one" got "How long should the timer run?".
    @Test fun whichOneAnsweredByTheFirstOrTheSecondCancelsThatOne() {
        for ((answer, keepFirst) in listOf("The first one" to false, "first one" to false, "The first" to false,
            "The second one" to true, "the second timer" to true, "The last one" to true)) {
            val (a, b) = twoTimers()
            val which = panel("Cancel my timer", emptyList())!!
            assertTrue(which, which.startsWith("You have 2 timers. Say which one to cancel."))
            assertNotNull(answer, panel(answer, turns("Cancel my timer" to which)))
            assertEquals(answer, listOf(if (keepFirst) a else b), ends())
        }
    }

    // "Cancel the first timer" got "You have no first timer."; "Cancel the timer that ends at 11:48" got the clock's card.
    @Test fun cancelTheFirstOrTheSecondTimerOrTheOneEndingAtATime() {
        twoTimers().let { (_, b) -> assertNotNull(panel("Cancel the first timer", emptyList())); assertEquals(listOf(b), ends()) }
        twoTimers().let { (a, _) -> assertNotNull(panel("Cancel the second timer", emptyList())); assertEquals(listOf(a), ends()) }
        for (form in listOf("Cancel the timer that ends at %d:%02d", "Cancel the %d:%02d timer")) twoTimers().let { (a, b) ->
            val at = Instant.ofEpochMilli(b).atZone(ZoneId.systemDefault())
            val q = form.format(if (at.hour % 12 == 0) 12 else at.hour % 12, at.minute)
            assertNotNull(q, panel(q, emptyList()))
            assertEquals(q, listOf(a), ends())
        }
        val (a, b) = twoTimers()
        val at = Instant.ofEpochMilli(a).atZone(ZoneId.systemDefault())
        val which = panel("Cancel my timer", emptyList())!!
        val q = "The one ending at %d:%02d".format(if (at.hour % 12 == 0) 12 else at.hour % 12, at.minute)
        assertNotNull(q, panel(q, turns("Cancel my timer" to which)))
        assertEquals(q, listOf(b), ends())
    }

    @Test fun whichOneAnsweredByItsNameCancelsThatOne() {
        for (answer in listOf("The roast", "the roast one", "Roast")) {
            clear()
            say(TimerCommand.Set("", 600, false)); say(TimerCommand.Set("roast", 7200, false))
            val which = panel("Cancel my timer", emptyList())!!
            assertNotNull(answer, panel(answer, turns("Cancel my timer" to which)))
            assertEquals(answer, listOf(""), OwnTimerStore.load(ctx).map { it.name })
        }
    }

    @Test fun laquelleAnsweredInFrenchCancelsThatOne() {
        for ((answer, keepFirst) in listOf("La première" to false, "la deuxième" to true, "La dernière" to true)) {
            val (a, b) = twoTimers()
            val which = panel("Annule ma minuterie", emptyList(), fr)!!
            assertTrue(which, which.startsWith("Tu as 2 minuteries. Dis laquelle annuler."))
            assertNotNull(answer, panel(answer, turns("Annule ma minuterie" to which), fr))
            assertEquals(answer, listOf(if (keepFirst) a else b), ends())
        }
        twoTimers().let { (_, b) -> assertNotNull(panel("Annule la première minuterie", emptyList(), fr)); assertEquals(listOf(b), ends()) }
        twoTimers().let { (a, b) ->
            val at = Instant.ofEpochMilli(b).atZone(ZoneId.systemDefault())
            val q = "Annule la minuterie qui sonne à %d h %02d".format(at.hour, at.minute)
            assertNotNull(q, panel(q, emptyList(), fr))
            assertEquals(q, listOf(a), ends())
        }
    }

    @Test fun aTypoInTheFirstOneStillCancelsThatOne() {
        val (_, b) = twoTimers()
        val which = panel("Cancel my timer", emptyList())!!
        assertNotNull(panel("The frist one", turns("Cancel my timer" to which)))
        assertEquals(listOf(b), ends())
    }

    /** fix-143-tim-d: a roast for 2 hours, then eggs for 4 minutes, then "Cancel my timer": the names in the order Robot read them,
     *  and the conversation so far. English as said; French set by Robot's own command (its set phrases are other rows). */
    private fun roastThenEggs(l: Langs): Pair<List<String>, List<ChatTurn>> {
        clear()
        val en = l == Langs.EN
        val h = mutableListOf<Pair<String, String>>()
        if (en) for (q in listOf("Set a timer for 2 hours for the roast", "Set another for 4 minutes for the eggs"))
            h += q to (panel(q, turns(*h.toTypedArray())) ?: "")
        else { say(TimerCommand.Set("rôti", 7200, false)); say(TimerCommand.Set("œufs", 240, false)) }
        val names = OwnTimerStore.load(ctx).map { it.name }
        assertEquals("$l: two timers set: $names", 2, names.size)
        val cancel = if (en) "Cancel my timer" else "Annule ma minuterie"
        val which = panel(cancel, turns(*h.toTypedArray()), l)
        assertNotNull(cancel, which)
        val at = names.associateWith { which!!.indexOf(it, ignoreCase = true) }
        assertTrue("$which: Robot reads both timers", at.values.all { it >= 0 })
        h += cancel to which!!
        return names.sortedBy { at[it] } to turns(*h.toTypedArray())
    }

    // fix-143-tim-d (check-fix-143-tim-c High 7): Robot reads the eggs (ending soonest) first; "the first one" cancelled the roast
    // (set first). The rows above set the shorter timer first, so both orders agreed. "The first one" is the first one read.
    @Test fun roastThenEggsTheFirstOneCancelsTheFirstOneRobotRead() {
        for ((answer, l, nth) in listOf(Triple("The first one", Langs.EN, 0), Triple("the first", Langs.EN, 0), Triple("The frist one", Langs.EN, 0),
            Triple("The second one", Langs.EN, 1), Triple("the last one", Langs.EN, 1), Triple("La première", fr, 0), Triple("la deuxième", fr, 1))) {
            val (read, h) = roastThenEggs(l)
            assertNotNull(answer, panel(answer, h, l))
            assertEquals("$answer, Robot read $read", listOf(read[1 - nth]), OwnTimerStore.load(ctx).map { it.name })
        }
        val (read, h) = roastThenEggs(Langs.EN)
        panel("The first one", h)
        panel("How long is left?", emptyList()).let { assertTrue("after the first one: $it", it!!.contains(read[1], ignoreCase = true)) }
    }

    // fix-143-tim-d (check-fix-143-tim-c High 8): after "Say which one", "keep the roast" cancelled the roast. It cancels the other
    // one (the eggs), or asks again when more than one other runs; never the roast.
    @Test fun keepTheRoastCancelsTheEggsNeverTheRoast() {
        for ((answer, l) in listOf("keep the roast" to Langs.EN, "Not the roast." to Langs.EN, "Keep the roast one" to Langs.EN,
            "garde le rôti" to fr, "Pas celle du rôti" to fr)) {
            val (read, h) = roastThenEggs(l)
            val roast = read.single { it.contains("roast") || it.contains("rôti") }
            panel(answer, h, l)
            assertEquals("$answer: the eggs cancelled, the roast kept", listOf(roast), OwnTimerStore.load(ctx).map { it.name })
        }
        for ((answer, named) in listOf("keep teh roast" to "roast", "leave the eggs" to "egg")) { // a typo; "leave" is keep
            val (_, h) = roastThenEggs(Langs.EN)
            panel(answer, h)
            OwnTimerStore.load(ctx).map { it.name }.let { assertTrue("$answer: $it", it.any { n -> n.contains(named) }) }
        }
        roastThenEggs(Langs.EN)
        say(TimerCommand.Set("rice", 1200, false))
        val which = panel("Cancel my timer", emptyList())!!
        assertNotNull("keep the roast, two others running: Robot asks again", panel("keep the roast", turns("Cancel my timer" to which)))
        assertEquals("nothing cancelled", 3, OwnTimerStore.load(ctx).size)
    }

    @Test fun whichOneAnsweredByItsLengthCancelsThatOne() {
        for (answer in listOf("the 10 minute one", "The 10-minute one", "the ten minute timer")) {
            val (_, b) = twoTimers()
            val which = panel("Cancel my timer", emptyList())!!
            assertNotNull(answer, panel(answer, turns("Cancel my timer" to which)))
            assertEquals(answer, listOf(b), ends())
        }
    }
}
