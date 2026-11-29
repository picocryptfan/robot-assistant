// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmWatchTest {
    private val zone = ZoneId.of("America/Toronto")
    /** Monday 12 October 2026, 06:45: the alarm rings. */
    private val t0 = ZonedDateTime.of(2026, 10, 12, 6, 45, 0, 0, zone).toInstant().toEpochMilli()
    private val s = 1_000L
    private val min = 60_000L

    /** Runs [signals] from idle; the endings in order (null where none). */
    private fun run(vararg signals: AlarmSignal, from: AlarmWatchState = AlarmWatchState()): Pair<AlarmWatchState, List<AlarmStep>> {
        var state = from
        val steps = signals.map { sig -> AlarmWatch.on(state, sig).also { state = it.state } }
        return state to steps
    }

    private fun alert(at: Long) = AlarmSignal.Alert(at)
    private fun done(at: Long, next: NextAlarm? = null) = AlarmSignal.Done(at, next)
    private fun clockNext(at: Long) = NextAlarm(at, fromClock = true)
    private fun unlock(at: Long) = AlarmSignal.Unlock(at)

    @Test fun dismissed() {
        val (state, steps) = run(alert(t0), done(t0 + 40 * s))
        assertTrue(steps[0].prepare)
        assertNull(steps[0].end)
        assertEquals(AlarmEnd.DISMISSED, steps[1].end)
        assertEquals(t0, steps[1].alarmAt)
        assertEquals(AlarmPhase.IDLE, state.phase)
        // Tomorrow's alarm being the next one changes nothing.
        assertEquals(AlarmEnd.DISMISSED, run(alert(t0), done(t0 + 40 * s, clockNext(t0 + 24 * 60 * min))).second[1].end)
    }

    @Test fun snoozedThenDismissedKeepsTheFirstAlarmTime() {
        val snooze = t0 + 30 * s
        val (state, steps) = run(alert(t0), done(snooze, clockNext(snooze + 10 * min)), alert(snooze + 10 * min), done(snooze + 10 * min + 20 * s))
        assertEquals(AlarmEnd.SNOOZED, steps[1].end)
        assertTrue(steps[2].prepare)
        assertNull(steps[2].end)
        assertEquals(AlarmEnd.DISMISSED, steps[3].end)
        assertEquals(t0, steps[3].alarmAt)
        assertEquals(AlarmWatchState(), state)
        // Snoozed four times, then dismissed: one dismissal.
        var st = AlarmWatchState()
        var at = t0
        val ends = mutableListOf<AlarmEnd?>()
        repeat(4) {
            ends += AlarmWatch.on(st, alert(at)).also { st = it.state }.end
            ends += AlarmWatch.on(st, done(at + 20 * s, clockNext(at + 20 * s + 10 * min))).also { st = it.state }.end
            at += 20 * s + 10 * min
        }
        ends += AlarmWatch.on(st, alert(at)).also { st = it.state }.end
        val last = AlarmWatch.on(st, done(at + 5 * s))
        assertEquals(List(4) { listOf(null, AlarmEnd.SNOOZED) }.flatten() + null, ends)
        assertEquals(AlarmEnd.DISMISSED, last.end)
        assertEquals(t0, last.alarmAt)
    }

    /** Clock silences an alarm after 10 minutes (its default): rang to the end, it was missed, whatever the next alarm is. */
    @Test fun autoSilenceIsMissed() {
        assertEquals(AlarmEnd.MISSED, run(alert(t0), done(t0 + 10 * min)).second[1].end)
        assertEquals(AlarmEnd.MISSED, run(alert(t0), done(t0 + 10 * min - 30 * s, clockNext(t0 + 20 * min))).second[1].end)
        assertEquals(AlarmEnd.DISMISSED, run(alert(t0), done(t0 + 10 * min - 31 * s)).second[1].end)
        // Robot's setting "Clock silences after" when Clock's was changed.
        assertEquals(AlarmEnd.DISMISSED, AlarmWatch.on(AlarmWatch.on(AlarmWatchState(), alert(t0), 15).state, done(t0 + 12 * min), 15).end)
        assertEquals(AlarmEnd.MISSED, AlarmWatch.classify(t0, t0 + 5 * min, null, silenceMinutes = 5))
    }

    /** Another app can send ALARM_DONE: without an ALERT first it starts nothing. */
    @Test fun doneWithoutAlertIsIgnored() {
        val (state, steps) = run(done(t0))
        assertEquals(AlarmEnd.UNKNOWN, steps[0].end)
        assertNull(steps[0].alarmAt)
        assertEquals(AlarmWatchState(), state)
        // While snoozed, too: the snooze stands.
        val (st2, steps2) = run(alert(t0), done(t0 + 20 * s, clockNext(t0 + 20 * s + 10 * min)), done(t0 + 2 * min))
        assertEquals(AlarmEnd.UNKNOWN, steps2[2].end)
        assertEquals(AlarmPhase.SNOOZED, st2.phase)
    }

    /** A new alarm replaces a ringing one: Clock marks the first missed. */
    @Test fun twoAlertsMeanTheFirstWasMissed() {
        val (state, steps) = run(alert(t0), alert(t0 + 2 * min), done(t0 + 3 * min))
        assertEquals(AlarmEnd.MISSED, steps[1].end)
        assertEquals(t0, steps[1].alarmAt)
        assertTrue(steps[1].prepare)
        assertEquals(AlarmEnd.DISMISSED, steps[2].end)
        assertEquals(t0 + 2 * min, steps[2].alarmAt)
        assertEquals(AlarmPhase.IDLE, state.phase)
    }

    /**
     * Documented misclassification: a real alarm within the hour after a dismissed one reads as a
     * snooze, so the brief waits for that second alarm. An alarm another app set doesn't count.
     */
    @Test fun aRealAlarmWithinTheHourReadsAsASnooze() {
        assertEquals(AlarmEnd.SNOOZED, run(alert(t0), done(t0 + 30 * s, clockNext(t0 + 15 * min))).second[1].end)
        assertEquals(AlarmEnd.DISMISSED, run(alert(t0), done(t0 + 30 * s, NextAlarm(t0 + 15 * min, fromClock = false))).second[1].end)
        assertEquals(AlarmEnd.DISMISSED, run(alert(t0), done(t0 + 30 * s, clockNext(t0 + 30 * s + 61 * min))).second[1].end)
        // A "next alarm" already in the past isn't the snoozed one.
        assertEquals(AlarmEnd.DISMISSED, run(alert(t0), done(t0 + 30 * s, clockNext(t0))).second[1].end)
    }

    /** :voice restarts between ALERT and DONE: the state comes back from state.json. */
    @Test fun aRestartBetweenAlertAndDoneKeepsTheState() {
        val ringing = AlarmWatch.on(AlarmWatchState(), alert(t0)).state
        val restored = AlarmWatch.decode(JSONObject(AlarmWatch.encode(ringing).toString()))
        assertEquals(ringing, restored)
        val step = AlarmWatch.on(restored, done(t0 + 50 * s))
        assertEquals(AlarmEnd.DISMISSED, step.end)
        assertEquals(t0, step.alarmAt)
        // Unreadable: idle.
        assertEquals(AlarmWatchState(), AlarmWatch.decode(JSONObject().put("phase", "dancing")))
        assertEquals(AlarmWatchState(), AlarmWatch.decode(null))
    }

    @Test fun staleStatesExpire() {
        // Snoozed, then dismissed from the notification (no broadcast): over an hour later a new alarm is a new one.
        val snoozed = run(alert(t0), done(t0 + 20 * s, clockNext(t0 + 20 * s + 10 * min))).first
        val later = AlarmWatch.on(snoozed, alert(t0 + 3 * 60 * min))
        assertNull(later.end)
        assertEquals(t0 + 3 * 60 * min, later.state.firstAlert)
        // Ringing with no DONE for far too long (a lost broadcast): a DONE much later is ignored.
        val ringing = AlarmWatch.on(AlarmWatchState(), alert(t0)).state
        assertEquals(AlarmEnd.UNKNOWN, AlarmWatch.on(ringing, done(t0 + 3 * 60 * min)).end)
        // The clock set back before the alert.
        assertEquals(AlarmWatchState(), AlarmWatch.expire(ringing, t0 - min))
    }

    // l25-1 (question 4): ring, Snooze, then Dismiss from the notice, which sends nothing. The first unlock after the
    // snooze time ends the alarm as dismissed, once, with the first ring's time; an unlock during the snooze ends nothing
    // (it rings again). Fails on the base: AlarmWatch has no unlock signal, and the snooze only expires to a blank state.
    @Test fun aSnoozeDismissedFromItsNoticeEndsAtTheFirstUnlockAfterTheSnoozeTime() {
        val snoozeAt = t0 + 20 * s + 10 * min
        val (snoozed, steps) = run(alert(t0), done(t0 + 20 * s, clockNext(snoozeAt)))
        assertEquals(AlarmEnd.SNOOZED, steps.last().end)
        val during = AlarmWatch.on(snoozed, unlock(snoozeAt - 5 * min))
        assertNull(during.end)
        assertEquals(AlarmPhase.SNOOZED, during.state.phase)
        val first = AlarmWatch.on(during.state, unlock(snoozeAt + 2 * min))
        assertEquals(AlarmEnd.DISMISSED, first.end)
        assertEquals(t0, first.alarmAt)
        // Once: the next unlocks end nothing (no UNKNOWN logged for every unlock), and tomorrow's alarm is a new one.
        val second = AlarmWatch.on(first.state, unlock(snoozeAt + 3 * min))
        assertNull(second.end)
        assertEquals(AlarmPhase.IDLE, second.state.phase)
        val tomorrow = AlarmWatch.on(second.state, alert(t0 + 24 * 60 * min))
        assertNull(tomorrow.end)
        assertEquals(t0 + 24 * 60 * min, tomorrow.state.firstAlert)
    }

    // l25-1: Clock's snooze set to 30 minutes: an unlock 15 minutes in is still during the snooze. The snooze time is the
    // snoozed alarm's own (Clock's next alarm read after DONE), not a fixed 10 minutes. Fails on the base: no unlock signal.
    @Test fun theSnoozeTimeIsTheSnoozedAlarmsOwn() {
        val snoozeAt = t0 + 30 * s + 30 * min
        val snoozed = run(alert(t0), done(t0 + 30 * s, clockNext(snoozeAt))).first
        val during = AlarmWatch.on(snoozed, unlock(t0 + 15 * min))
        assertNull(during.end)
        val after = AlarmWatch.on(during.state, unlock(snoozeAt + 2 * min))
        assertEquals(AlarmEnd.DISMISSED, after.end)
        assertEquals(t0, after.alarmAt)
    }

    // l25-1: the phone left on the table: the first unlock comes 75 minutes after the snooze time, past the hour a snooze
    // is kept, with a :voice restart in between. It still ends the alarm (the first unlock after the snooze time). Fails on
    // the base: no unlock signal, and expire() drops the snooze with no end.
    @Test fun aLateFirstUnlockStillEndsTheSnoozedAlarm() {
        val snoozeAt = t0 + 20 * s + 10 * min
        val snoozed = run(alert(t0), done(t0 + 20 * s, clockNext(snoozeAt))).first
        val restored = AlarmWatch.decode(JSONObject(AlarmWatch.encode(snoozed).toString()))
        assertEquals(snoozed, restored)
        val late = AlarmWatch.on(restored, unlock(snoozeAt + 75 * min))
        assertEquals(AlarmEnd.DISMISSED, late.end)
        assertEquals(t0, late.alarmAt)
    }

    // l25-1: the snooze rang again (a new ALERT) and was turned off as usual: its DONE ends it, once; an unlock while it
    // rings, or after, ends nothing more. Fails on the base: no unlock signal.
    @Test fun aSnoozeThatRangAgainEndsOnItsDoneNotOnAnUnlock() {
        val snoozeAt = t0 + 20 * s + 10 * min
        val snoozed = run(alert(t0), done(t0 + 20 * s, clockNext(snoozeAt))).first
        val ringing = AlarmWatch.on(snoozed, alert(snoozeAt)).state
        val unlocked = AlarmWatch.on(ringing, unlock(snoozeAt + 10 * s))
        assertNull(unlocked.end)
        assertEquals(AlarmPhase.RINGING, unlocked.state.phase)
        val off = AlarmWatch.on(unlocked.state, done(snoozeAt + 40 * s))
        assertEquals(AlarmEnd.DISMISSED, off.end)
        assertEquals(t0, off.alarmAt)
        assertNull(AlarmWatch.on(off.state, unlock(snoozeAt + 2 * min)).end)
    }

    // l25-1: an unlock with no alarm snoozed (none rang, or one dismissed as usual) ends nothing, and :voice listens for the
    // unlock only while a snooze waits for it (awaitsUnlock, as awaitsDone for DONE). Fails on the base: neither exists.
    @Test fun onlyASnoozeWaitsForTheUnlock() {
        assertNull(AlarmWatch.on(AlarmWatchState(), unlock(t0)).end)
        val dismissed = run(alert(t0), done(t0 + 50 * s)).first
        assertNull(AlarmWatch.on(dismissed, unlock(t0 + min)).end)
        assertFalse(AlarmWatch.awaitsUnlock(AlarmWatchState(), t0))
        assertFalse("ringing: its DONE ends it", AlarmWatch.awaitsUnlock(AlarmWatch.on(AlarmWatchState(), alert(t0)).state, t0 + 10 * s))
        val snoozeAt = t0 + 20 * s + 10 * min
        val snoozed = run(alert(t0), done(t0 + 20 * s, clockNext(snoozeAt))).first
        assertTrue("from the snooze on", AlarmWatch.awaitsUnlock(snoozed, t0 + 30 * s))
        assertTrue("past the hour", AlarmWatch.awaitsUnlock(snoozed, snoozeAt + 75 * min))
        val ended = AlarmWatch.on(snoozed, unlock(snoozeAt + 2 * min)).state
        assertFalse("once ended", AlarmWatch.awaitsUnlock(ended, snoozeAt + 3 * min))
    }

    // ---- Round b (fix-cr-14-rem-11-b): what ends a snoozed alarm. Snoozed at t0 + 20 s, to ring again at snoozeTime. ----
    private val hour = 60 * min
    private val day = 24 * hour
    private val snoozeTime = t0 + 20 * s + 10 * min
    private fun snoozed() = run(alert(t0), done(t0 + 20 * s, clockNext(snoozeTime))).first

    /**
     * NEXT_ALARM_CLOCK_CHANGED, with the next alarm read then: `AlarmSignal.NextChanged(at: Long, next: NextAlarm?)`. Made
     * by name so this class compiles before the fix (the break 3 and 4 tests then fail for their own reasons).
     */
    private fun nextChanged(at: Long, next: NextAlarm?): AlarmSignal = try {
        Class.forName("app.heyrobot.core.AlarmSignal\$NextChanged").getConstructor(java.lang.Long.TYPE, NextAlarm::class.java)
            .newInstance(at, next) as AlarmSignal
    } catch (e: ReflectiveOperationException) {
        throw AssertionError("no AlarmSignal.NextChanged(at, next): Clock's next alarm changing reaches nothing", e)
    }

    // Round b, break 2: snoozed, then turned off from its notice two minutes in while the phone is in use, so no unlock
    // comes. The alarm ends then, when Clock's next alarm no longer holds the snooze (tomorrow's alarm, or none), not at the
    // first unlock after the snooze time. Fails on 936bc2e99: there is no signal for Clock's next alarm changing.
    @Test fun aSnoozeTurnedOffFromItsNoticeEndsWhenClocksNextAlarmLetsItGo() {
        val off = AlarmWatch.on(snoozed(), nextChanged(t0 + 2 * min, clockNext(t0 + day)))
        assertEquals(AlarmEnd.DISMISSED, off.end)
        assertEquals(t0, off.alarmAt)
        assertEquals(AlarmPhase.IDLE, off.state.phase)
        assertFalse("ended: no unlock is waited for", AlarmWatch.awaitsUnlock(off.state, t0 + 3 * min))
        assertNull("the unlock after the snooze time ends nothing more", AlarmWatch.on(off.state, unlock(snoozeTime + 2 * min)).end)
        val none = AlarmWatch.on(snoozed(), nextChanged(t0 + 2 * min, null))
        assertEquals("no alarm left at all", AlarmEnd.DISMISSED, none.end)
        assertEquals(t0, none.alarmAt)
    }

    // Round b, break 2 guard: during the snooze Clock's next alarm changes but still holds it (a timer, which is no alarm
    // clock, or an alarm set for later): nothing ends, and the unlock after the snooze time still does. An alarm clock from
    // another app due before the snooze hides it, so Robot can't tell and keeps waiting. Fails on 936bc2e99: no NextChanged.
    @Test fun aNextAlarmThatStillHoldsTheSnoozeEndsNothing() {
        val held = AlarmWatch.on(snoozed(), nextChanged(t0 + 2 * min, clockNext(snoozeTime)))
        assertNull(held.end)
        assertEquals(AlarmPhase.SNOOZED, held.state.phase)
        assertEquals(snoozeTime, held.state.snoozeUntil)
        assertEquals(AlarmEnd.DISMISSED, AlarmWatch.on(held.state, unlock(snoozeTime + 2 * min)).end)
        val hidden = AlarmWatch.on(snoozed(), nextChanged(t0 + 2 * min, NextAlarm(snoozeTime - 3 * min, fromClock = false)))
        assertNull(hidden.end)
        assertEquals(AlarmPhase.SNOOZED, hidden.state.phase)
    }

    // Round b, break 2 guard: the snooze rings again on time. Clock's next alarm moves on as it fires (to tomorrow's), just
    // before its ALERT and again while it rings: that is not the snooze turned off, and the alarm ends once, at its DONE,
    // with its first ALERT's time. Fails on 936bc2e99: no NextChanged.
    @Test fun theSnoozeRingingAgainIsNotItsEnd() {
        val steps = run(nextChanged(snoozeTime, clockNext(t0 + day)), alert(snoozeTime + s), nextChanged(snoozeTime + 30 * s, clockNext(t0 + day)),
            done(snoozeTime + 40 * s), from = snoozed()).second
        assertEquals(listOf(null, null, null, AlarmEnd.DISMISSED), steps.map { it.end })
        assertEquals(t0, steps.last().alarmAt)
    }

    // Round b guard: a plain alarm (never snoozed) turned off ends once, at its DONE; Clock's next alarm changing as it
    // fires, while it rings and after it ends nothing. Fails on 936bc2e99: no NextChanged.
    @Test fun aPlainAlarmEndsOnceWhateverClocksNextAlarmDoes() {
        val steps = run(nextChanged(t0, clockNext(t0 + day)), alert(t0 + s), nextChanged(t0 + 30 * s, clockNext(t0 + day)), done(t0 + 50 * s),
            nextChanged(t0 + 51 * s, null)).second
        assertEquals(listOf(null, null, null, AlarmEnd.DISMISSED, null), steps.map { it.end })
        assertEquals(t0 + s, steps[3].alarmAt)
        assertEquals(AlarmPhase.IDLE, steps.last().state.phase)
    }

    // Round b, break 3: Robot was off from the snooze until three days later. That first unlock ends nothing (the alarm is
    // long over), and past three hours after the snooze time (the lock's own limit for a missed alarm) no unlock is waited
    // for. The round's 75-minute unlock still ends it (aLateFirstUnlockStillEndsTheSnoozedAlarm). Fails on 936bc2e99: a
    // snooze is kept however late, so the unlock ends it as dismissed.
    @Test fun anOldSnoozeEndsNothingAtTheUnlock() {
        assertNull("three days", AlarmWatch.on(snoozed(), unlock(snoozeTime + 3 * day)).end)
        assertNull("three hours and a minute", AlarmWatch.on(snoozed(), unlock(snoozeTime + 3 * hour + min)).end)
        assertFalse(AlarmWatch.awaitsUnlock(snoozed(), snoozeTime + 3 * hour + min))
        assertFalse(AlarmWatch.awaitsUnlock(snoozed(), snoozeTime + 3 * day))
    }

    // Round b, break 4: you unlock in the second the snooze rings again, just before its ALERT lands, then turn it off. One
    // alarm ends once (one routine run, one ledger key), with its first ALERT's time. Fails on 936bc2e99: the unlock ends it,
    // then the snooze's ALERT starts a new alarm whose DONE ends it again, keyed by the snooze time.
    @Test fun anUnlockAsTheSnoozeRingsEndsTheAlarmOnce() {
        val steps = run(unlock(snoozeTime + s), alert(snoozeTime + 2 * s), done(snoozeTime + 40 * s), from = snoozed()).second
        val ends = steps.mapNotNull { it.end }.filter { it != AlarmEnd.UNKNOWN }
        assertEquals("ends: " + steps.map { it.end }, listOf(AlarmEnd.DISMISSED), ends)
        assertEquals(listOf(t0), steps.filter { it.end == AlarmEnd.DISMISSED }.map { it.alarmAt })
    }

    @Test fun theTriggersHours() {
        assertTrue(AlarmWatch.inWindow(t0, zone, TimeWindow.ALARM))
        assertFalse(AlarmWatch.inWindow(t0 + 7 * 60 * min, zone, TimeWindow.ALARM))
        assertFalse(AlarmWatch.inWindow(t0 - 3 * 60 * min, zone, TimeWindow.ALARM))
    }

    /**
     * 0.8 review: Clock's broadcasts come with no permission. An ALERT counts only when Clock's own next alarm, read before
     * it, was due within 2 minutes; anything else is ignored before AlarmWatch sees it, so a forged ALERT then DONE never
     * starts a routine, never fetches the weather and never uses up the once-a-day run the real alarm needs.
     */
    @Test fun onlyClocksOwnAlarmCounts() {
        // The night before: Clock's 06:45 alarm read as the next one.
        val night = t0 - 9 * 60 * min
        var seen = AlarmCheck.remember(emptyList(), clockNext(t0), night)
        assertTrue(AlarmCheck.verified(seen, t0 + 3 * s))
        assertTrue(AlarmCheck.verified(seen, t0 - min))
        assertFalse(AlarmCheck.verified(seen, t0 + 3 * min))
        // A forged ALERT then DONE at 05:00, inside the alarm hours: ignored, nothing ends, nothing to run.
        val forged = listOf(alert(t0 - 105 * min), done(t0 - 104 * min))
        var st = AlarmWatchState()
        val ends = forged.filter { AlarmCheck.admits(seen, it) }.map { sig -> AlarmWatch.on(st, sig).also { st = it.state } }
        assertEquals(listOf(AlarmEnd.UNKNOWN), ends.map { it.end })
        assertTrue(ends.none { it.prepare })
        assertEquals(AlarmWatchState(), st)
        // The real alarm afterwards still counts (its DONE dismisses it: the routine's run is still there to use).
        val real = listOf(alert(t0 + 2 * s), done(t0 + 40 * s))
        val realEnds = real.filter { AlarmCheck.admits(seen, it) }.map { sig -> AlarmWatch.on(st, sig).also { st = it.state } }
        assertEquals(listOf(null, AlarmEnd.DISMISSED), realEnds.map { it.end })
        // An alarm another app set (not Clock's), or one read only after the ALERT came, doesn't vouch for it.
        assertFalse(AlarmCheck.verified(AlarmCheck.remember(emptyList(), NextAlarm(t0, fromClock = false), night), t0))
        assertFalse(AlarmCheck.verified(AlarmCheck.remember(emptyList(), clockNext(t0), t0 + 5 * s), t0 + 2 * s))
        // A snooze: Clock's snoozed instance, read after the DONE, vouches for the next ALERT; the old ones are let go.
        seen = AlarmCheck.remember(seen, clockNext(t0 + 10 * min), t0 + 42 * s)
        assertTrue(AlarmCheck.verified(seen, t0 + 10 * min + s))
        assertTrue(AlarmCheck.remember(seen, null, t0 + 2 * 24 * 60 * min).isEmpty())
        // The same alarm read twice is kept once.
        assertEquals(seen, AlarmCheck.remember(seen, clockNext(t0), t0 + 50 * s))
    }

    // Round c (check-fix-cr-14-rem-11-b). Steps that end the alarm; a snooze or an unknown end is no end.
    private fun roundCEnds(steps: List<AlarmStep>) = steps.filter { it.end != null && it.end != AlarmEnd.UNKNOWN && it.end != AlarmEnd.SNOOZED }

    // B: an unlock ended the alarm, it was snoozed again, and an unlock as the second snooze rings: one alarm ends once.
    // Fails on 33469766e: AlarmWatch.kt:177 drops the ended mark at the second snooze, so that ring ends it again (two DISMISSED).
    @Test fun aSecondSnoozeUnlockedAsItRingsEndsNothingMore() {
        val second = snoozeTime + 60 * s + 10 * min
        val steps = run(
            AlarmSignal.Unlock(snoozeTime + s), AlarmSignal.Alert(snoozeTime + 2 * s), AlarmSignal.Done(snoozeTime + 60 * s, clockNext(second)),
            AlarmSignal.Unlock(second + s), AlarmSignal.Alert(second + 2 * s), AlarmSignal.Done(second + 40 * s, clockNext(t0 + day)),
            from = snoozed()).second
        assertEquals("ends: " + steps.map { it.end }, listOf(AlarmEnd.DISMISSED), roundCEnds(steps).map { it.end })
    }

    // C: a snooze with no snooze time known (saved before 1.4.4, or by :lock before round c): Clock's 5-minute snooze ringing
    // moves its next alarm on, which is no turning off; the unlock decides. Fails on 33469766e: AlarmWatch.kt:182 acts on a
    // guessed snooze time and ends it DISMISSED.
    @Test fun aSnoozeWithoutItsTimeEndsNothingWhenAShortSnoozeRings() {
        val old = AlarmWatchState(AlarmPhase.SNOOZED, t0, t0, t0 + 20 * s, 0)
        assertNull("the snooze ringing is no turning off", AlarmWatch.on(old, AlarmSignal.NextChanged(t0 + 20 * s + 5 * min, clockNext(t0 + day))).end)
    }

    // Guard, holds on 33469766e: a second alarm set in Clock during the snooze, earlier than it: nothing ends early; it continues
    // the alarm and ends it once.
    @Test fun anEarlierAlarmSetDuringTheSnooze() {
        val (st, steps) = run(AlarmSignal.NextChanged(t0 + 3 * min, clockNext(t0 + 5 * min)), AlarmSignal.Unlock(t0 + 4 * min),
            AlarmSignal.Alert(t0 + 5 * min), AlarmSignal.Done(t0 + 6 * min, clockNext(t0 + day)), from = snoozed())
        assertEquals("ends: " + steps.map { it.end }, listOf(AlarmEnd.DISMISSED), roundCEnds(steps).map { it.end })
        assertEquals(t0, roundCEnds(steps).single().alarmAt)
        assertEquals(AlarmPhase.IDLE, st.phase)
    }

    // Guard, holds on 33469766e: an alarm at the snooze's minute, then the snooze turned off: Clock's next alarm still says the
    // snooze time, so nothing ends early.
    @Test fun anAlarmAtTheSnoozeMinuteHoldsIt() {
        val (st, steps) = run(AlarmSignal.NextChanged(t0 + 3 * min, clockNext(snoozeTime)), AlarmSignal.NextChanged(t0 + 4 * min, clockNext(snoozeTime)),
            AlarmSignal.Unlock(t0 + 5 * min), from = snoozed())
        assertTrue(roundCEnds(steps).isEmpty())
        assertEquals(AlarmPhase.SNOOZED, st.phase)
    }

    // Guard, holds on 33469766e: a later alarm, then the snooze turned off: the alarm ends then, once; the later one is an
    // alarm of its own.
    @Test fun aLaterAlarmThenTheSnoozeOff() {
        val later = snoozeTime + 20 * min
        val (st, steps) = run(AlarmSignal.NextChanged(t0 + 3 * min, clockNext(snoozeTime)), AlarmSignal.NextChanged(t0 + 4 * min, clockNext(later)),
            AlarmSignal.Unlock(snoozeTime + min), from = snoozed())
        assertEquals(listOf(AlarmEnd.DISMISSED), roundCEnds(steps).map { it.end })
        assertEquals(t0, roundCEnds(steps).single().alarmAt)
        val b = AlarmWatch.on(st, AlarmSignal.Alert(later))
        assertTrue("a new alarm", b.prepare)
        assertEquals(later, b.state.firstAlert)
    }

    // Guard, holds on 33469766e: the snooze turned off, then the alarm turned off in Clock, then the unlock: one end.
    @Test fun theSnoozeOffThenTheAlarmOff() {
        val steps = run(AlarmSignal.NextChanged(t0 + 3 * min, clockNext(t0 + day)), AlarmSignal.NextChanged(t0 + 4 * min, null),
            AlarmSignal.Unlock(snoozeTime + min), from = snoozed()).second
        assertEquals(listOf(AlarmEnd.DISMISSED), roundCEnds(steps).map { it.end })
    }

    // Guard, holds on 33469766e: Robot restarted with a snooze saved before round b (no "ended"): it still ends at Clock's next
    // alarm changing; "ended" survives a save.
    @Test fun aSnoozeSavedBeforeRoundB() {
        val o = JSONObject().put("phase", "snoozed").put("ringing", t0).put("first", t0).put("snoozed", t0 + 20 * s).put("until", snoozeTime)
        val st = AlarmWatch.decode(o)
        assertEquals(snoozeTime, st.snoozeUntil)
        assertFalse(st.ended)
        assertTrue(AlarmWatch.awaitsUnlock(st, t0 + 3 * min))
        assertEquals(AlarmEnd.DISMISSED, AlarmWatch.on(st, AlarmSignal.NextChanged(t0 + 3 * min, null)).end)
        val ended = AlarmWatchState(snoozeUntil = snoozeTime, firstAlert = t0, ended = true)
        assertEquals(ended, AlarmWatch.decode(AlarmWatch.encode(ended)))
    }

    // Guard, holds on 33469766e: the clock set back an hour during the snooze: nothing is stepped while it's back; once past the
    // snooze time the unlock still ends it.
    @Test fun theClockSetBackDuringTheSnooze() {
        val st = snoozed()
        assertFalse(AlarmWatch.awaitsUnlock(st, t0 - 30 * min))
        assertTrue(AlarmWatch.awaitsUnlock(st, snoozeTime + min))
        assertEquals(AlarmEnd.DISMISSED, AlarmWatch.on(st, AlarmSignal.Unlock(snoozeTime + min)).end)
    }

    // ---- Round d (check-fix-cr-14-rem-11-c): when Robot doesn't know the snooze has ended, nothing ends. Each step's state
    // goes through voice's file, as on the phone. ----

    /**
     * USER_PRESENT with Clock's next alarm read then: `AlarmSignal.Unlock(at: Long, next: NextAlarm?)`. Made by name so this
     * class compiles before the fix; before it, the plain unlock (the break tests then fail for their own reasons).
     */
    private fun unlockReading(at: Long, next: NextAlarm): AlarmSignal = try {
        AlarmSignal.Unlock::class.java.getConstructor(java.lang.Long.TYPE, NextAlarm::class.java).newInstance(at, next)
    } catch (e: NoSuchMethodException) {
        AlarmSignal.Unlock(at)
    }
    private fun voiceSaved(st: AlarmWatchState): AlarmWatchState = RoutineStateCodec.decode(RoutineStateCodec.encode(RunLedger(), st)).second
    /** Voice's file as rc6 (1.4.3) wrote it: no snooze time ("until") and no ended mark. */
    private fun voiceRc6(st: AlarmWatchState): AlarmWatchState {
        val o = JSONObject(RoutineStateCodec.encode(RunLedger(), st))
        o.getJSONObject("alarm").apply { remove("until"); remove("ended") }
        return RoutineStateCodec.decode(o.toString()).second
    }
    private fun runSaved(from: AlarmWatchState, vararg signals: AlarmSignal): List<AlarmStep> {
        var state = from
        return signals.map { sig -> AlarmWatch.on(state, sig).also { state = voiceSaved(it.state) } }
    }

    // Low 1: snoozed for 15 or 30 minutes under rc6, whose file keeps no snooze time, then updated. An unlock at minute 11, Clock's
    // next alarm still the snooze, ends nothing; the snooze rings and is turned off: one end. Fails on 8ca46a981: AlarmWatch.kt:174
    // guesses Clock's 10 minutes (DEFAULT_SNOOZE_MS) and ends it DISMISSED at minute 11, so the alarm ends twice.
    @Test fun anRc6SnoozeLongerThanTenMinutesEndsNothingAtMinuteEleven() {
        for (length in listOf(15, 30)) {
            val sn = t0 + 20 * s + length * min
            val steps = runSaved(voiceRc6(AlarmWatchState(AlarmPhase.SNOOZED, t0, t0, t0 + 20 * s, sn)),
                unlockReading(t0 + 20 * s + 11 * min, clockNext(sn)), alert(sn), done(sn + 30 * s, clockNext(t0 + day)))
            assertEquals("$length min: " + steps.map { it.end }, listOf(null, null, AlarmEnd.DISMISSED), steps.map { it.end })
            assertEquals(t0, steps[2].alarmAt)
        }
    }

    // Low 2: Robot down as the snooze rang and was snoozed again (that ALERT and DONE missed), back during the second snooze. The
    // unlock then, Clock's next alarm the second snooze, ends nothing; the second snooze rings and is turned off: one end. Fails
    // on 8ca46a981: AlarmWatch.kt:174 ends it DISMISSED at the first unlock after the first snooze's time.
    @Test fun aRestartThatMissedTheSnoozesRingEndsNothingEarly() {
        val second = snoozeTime + 30 * s + 10 * min
        val steps = runSaved(AlarmWatchState(), alert(t0), done(t0 + 20 * s, clockNext(snoozeTime)),
            unlockReading(snoozeTime + 4 * min, clockNext(second)), alert(second), done(second + 40 * s, clockNext(t0 + day)))
        assertEquals("ends: " + steps.map { it.end }, listOf(null, AlarmEnd.SNOOZED, null, null, AlarmEnd.DISMISSED), steps.map { it.end })
        assertEquals(t0, steps[4].alarmAt)
    }

    // Guard, holds on 8ca46a981: an rc6 snooze of 15 minutes turned off from its notice: the unlock at minute 11, Clock's next
    // alarm tomorrow's, ends it then, once.
    @Test fun anRc6SnoozeTurnedOffEndsAtTheUnlockOnce() {
        val sn = t0 + 20 * s + 15 * min
        val steps = runSaved(voiceRc6(AlarmWatchState(AlarmPhase.SNOOZED, t0, t0, t0 + 20 * s, sn)),
            unlockReading(t0 + 20 * s + 11 * min, clockNext(t0 + day)), unlockReading(sn + min, clockNext(t0 + day)))
        assertEquals("ends: " + steps.map { it.end }, listOf(AlarmEnd.DISMISSED, null), steps.map { it.end })
    }

    // Guard, holds on 8ca46a981: a plain alarm turned off ends once, at its DONE; unlocks after it end nothing, whatever Clock's
    // next alarm.
    @Test fun aPlainAlarmTurnedOffEndsOnceAtItsDone() {
        val steps = runSaved(AlarmWatchState(), alert(t0), done(t0 + 30 * s, clockNext(t0 + day)),
            unlockReading(t0 + min, clockNext(t0 + day)), unlockReading(t0 + 20 * min, clockNext(t0 + 40 * min)))
        assertEquals("ends: " + steps.map { it.end }, listOf(null, AlarmEnd.DISMISSED, null, null), steps.map { it.end })
        assertEquals(t0, steps[1].alarmAt)
    }

    // Guard, holds on 8ca46a981: Robot down as the snooze rang, was snoozed again and turned off; back, the unlock, Clock's next
    // alarm tomorrow's, ends it then, once, and tomorrow's alarm is an alarm of its own.
    @Test fun aRestartThatMissedTheSnoozeTurnedOffEndsAtTheUnlockOnce() {
        val steps = runSaved(AlarmWatchState(), alert(t0), done(t0 + 20 * s, clockNext(snoozeTime)),
            unlockReading(snoozeTime + 4 * min, clockNext(t0 + day)), alert(t0 + day), done(t0 + day + 30 * s, clockNext(t0 + 2 * day)))
        assertEquals("ends: " + steps.map { it.end }, listOf(null, AlarmEnd.SNOOZED, AlarmEnd.DISMISSED, null, AlarmEnd.DISMISSED), steps.map { it.end })
        assertTrue(steps[3].prepare)
        assertEquals(t0 + day, steps[4].alarmAt)
    }

    // fix-cr-14-rem-11 round e, from check-fix-cr-14-rem-11-d's probes. Past the snooze time Robot knows, an unlock holds a
    // snooze only for one of Clock's alarms that can be it (due no later than Clock's longest snooze after that time);
    // anything else ends the first alarm at the unlock, and a later alarm keeps its own end. Each step goes through
    // memory and :voice's file (RoutineStateCodec), gated as on the phone; the snooze's own SNOOZED record at the Done is not an end here.
    private val reT0 = ZonedDateTime.of(2026, 10, 12, 6, 45, 0, 0, ZoneId.of("America/Toronto")).toInstant().toEpochMilli()
    private val reS = 1_000L
    private val reMin = 60_000L
    private val reVariants: List<Triple<String, (AlarmWatchState) -> AlarmWatchState, (AlarmWatchState) -> AlarmWatchState>> = listOf(
        Triple("memory", { st: AlarmWatchState -> st }, { st: AlarmWatchState -> st.copy(snoozeUntil = 0L, ended = false) }),
        Triple("voice", { st: AlarmWatchState -> voiceSaved(st) }, { st: AlarmWatchState -> voiceRc6(st) }),
    )

    private class RoundEPhone(val save: (AlarmWatchState) -> AlarmWatchState) {
        var st = AlarmWatchState()
        val ends = mutableListOf<Triple<Long, AlarmEnd, Long?>>()
        fun send(sig: AlarmSignal) {
            val gated = when (sig) {
                is AlarmSignal.Unlock -> AlarmWatch.awaitsUnlock(st, sig.at)
                is AlarmSignal.NextChanged -> AlarmWatch.awaitsUnlock(st, sig.at)
                is AlarmSignal.Done -> AlarmWatch.awaitsDone(st, sig.at)
                else -> true
            }
            if (!gated) return
            val step = AlarmWatch.on(st, sig)
            st = save(step.state)
            val e = step.end
            if (e != null && e != AlarmEnd.SNOOZED) ends += Triple(sig.at, e, step.alarmAt)
        }
    }

    private fun reNext(at: Long, clock: Boolean = true) = NextAlarm(at, clock)
    private fun reAt(minutes: Int): Long = reT0 + minutes * reMin
    /** Clock's alarm rings at 6:45 and is snoozed for [length] minutes 30 s later. */
    private fun reSnoozed(p: RoundEPhone, length: Int) {
        p.send(AlarmSignal.Alert(reT0))
        p.send(AlarmSignal.Done(reT0 + 30 * reS, reNext(reT0 + 30 * reS + length * reMin)))
    }
    private fun reEnd(at: Long, alarmAt: Long): Triple<Long, AlarmEnd, Long?> = Triple(at, AlarmEnd.DISMISSED, alarmAt)

    /**
     * Break, fails on c4bd45c79: 6:45 snoozed 10 minutes, the snooze turned off while Robot was down, Clock's next alarm at
     * 7:50, the unlock at 6:58. 7:50 is within the hour of the unlock, so the unlock holds the snooze for it, and at 7:50's
     * ring the hold, over an hour from snoozedAt, is dropped: 6:45 never ends. 7:50 is 54.5 minutes past the snooze time,
     * more than Clock's longest snooze: 6:45 ends at the unlock, and 7:50 keeps its own end.
     */
    @Test fun roundE_aMissedSnoozeWithClocksNextAlarmPastItsLongestSnoozeEndsAtTheUnlock() {
        for ((name, save, _) in reVariants) {
            val p = RoundEPhone(save); reSnoozed(p, 10)
            p.send(AlarmSignal.Unlock(reAt(13), reNext(reAt(65))))
            p.send(AlarmSignal.Unlock(reAt(40), reNext(reAt(65))))
            p.send(AlarmSignal.Alert(reAt(65))); p.send(AlarmSignal.Done(reAt(66), null))
            assertEquals(name, listOf(reEnd(reAt(13), reT0), reEnd(reAt(66), reAt(65))), p.ends)
        }
    }

    /**
     * Break, fails on c4bd45c79 (a regression from 8ca46a981): the same with Clock's next alarm at 7:30, within the hour of
     * snoozedAt and 34.5 minutes past the snooze time. The unlock holds the snooze for it: the routine and the lock wait for
     * 7:30's turn-off, run once with 6:45's time, and 7:30 gets no end of its own. Also with a 5-minute snooze saved by rc6
     * (its time lost, so 10 minutes is guessed). Each ends at the unlock, and 7:30 keeps its own end.
     */
    @Test fun roundE_aMissedSnoozeWithClocksNextAlarmWithinTheHourButPastItsLongestSnoozeEndsAtTheUnlock() {
        for ((name, save, rc6) in reVariants) {
            val p = RoundEPhone(save); reSnoozed(p, 10)
            p.send(AlarmSignal.Unlock(reAt(13), reNext(reAt(45))))
            p.send(AlarmSignal.Unlock(reAt(25), reNext(reAt(45))))
            p.send(AlarmSignal.Alert(reAt(45))); p.send(AlarmSignal.Done(reAt(46), null))
            assertEquals(name, listOf(reEnd(reAt(13), reT0), reEnd(reAt(46), reAt(45))), p.ends)
            val q = RoundEPhone(save); reSnoozed(q, 5); q.st = rc6(q.st)
            q.send(AlarmSignal.Unlock(reAt(12), reNext(reAt(45))))
            q.send(AlarmSignal.Unlock(reAt(25), reNext(reAt(45))))
            q.send(AlarmSignal.Alert(reAt(45))); q.send(AlarmSignal.Done(reAt(46), null))
            assertEquals("$name rc6", listOf(reEnd(reAt(12), reT0), reEnd(reAt(46), reAt(45))), q.ends)
        }
    }

    /**
     * Break, fails on c4bd45c79: another app's alarm within the hour holds the snooze too (the unlock ignores fromClock,
     * which classify requires). An rc6 5-minute snooze and a known 10-minute one, each past its time, end at the unlock.
     */
    @Test fun roundE_anotherAppsAlarmWithinTheHourHoldsNoSnooze() {
        for ((name, save, rc6) in reVariants) {
            val p = RoundEPhone(save); reSnoozed(p, 5); p.st = rc6(p.st)
            p.send(AlarmSignal.NextChanged(reAt(2), reNext(reAt(45), clock = false)))
            p.send(AlarmSignal.Unlock(reAt(12), reNext(reAt(45), clock = false)))
            assertEquals("$name rc6", listOf(reEnd(reAt(12), reT0)), p.ends)
            val q = RoundEPhone(save); reSnoozed(q, 10)
            q.send(AlarmSignal.Unlock(reAt(13), reNext(reAt(20), clock = false)))
            assertEquals(name, listOf(reEnd(reAt(13), reT0)), q.ends)
        }
    }

    /** Guard (round d's low): an rc6 15-minute snooze, its time lost, still holds at minute 11 and ends once, at its ring. */
    @Test fun roundE_guardAnRc6FifteenMinuteSnoozeStillHolds() {
        for ((name, save, rc6) in reVariants) {
            val p = RoundEPhone(save); reSnoozed(p, 15); p.st = rc6(p.st)
            p.send(AlarmSignal.Unlock(reAt(11), reNext(reAt(15) + 30 * reS)))
            assertEquals(name, AlarmPhase.SNOOZED, p.st.phase)
            p.send(AlarmSignal.Alert(reAt(15) + 30 * reS)); p.send(AlarmSignal.Done(reAt(16), null))
            assertEquals(name, listOf(reEnd(reAt(16), reT0)), p.ends)
        }
    }

    /** Guard (round d's low): the snooze rang while Robot was down and was snoozed again; the unlock holds it until then. */
    @Test fun roundE_guardASnoozeSnoozedAgainUnseenStillHolds() {
        for ((name, save, _) in reVariants) {
            val p = RoundEPhone(save); reSnoozed(p, 10)
            p.send(AlarmSignal.Unlock(reAt(13), reNext(reAt(20) + 30 * reS)))
            p.send(AlarmSignal.Alert(reAt(20) + 30 * reS)); p.send(AlarmSignal.Done(reAt(21), null))
            assertEquals(name, listOf(reEnd(reAt(21), reT0)), p.ends)
        }
    }

    /** Guard: a known snooze turned off from its notice ends then, with another alarm within the hour keeping its own end. */
    @Test fun roundE_guardAKnownSnoozeTurnedOffFromItsNoticeEndsThen() {
        for ((name, save, _) in reVariants) {
            val p = RoundEPhone(save); reSnoozed(p, 10)
            p.send(AlarmSignal.NextChanged(reAt(3), reNext(reAt(40))))
            p.send(AlarmSignal.Unlock(reAt(12), reNext(reAt(40))))
            p.send(AlarmSignal.Alert(reAt(40))); p.send(AlarmSignal.Done(reAt(41), null))
            assertEquals(name, listOf(reEnd(reAt(3), reT0), reEnd(reAt(41), reAt(40))), p.ends)
        }
    }

    /** Guard: with no next alarm, the first unlock past the snooze time ends it, once (rc6 and a known snooze). */
    @Test fun roundE_guardNoNextAlarmEndsAtTheUnlock() {
        for ((name, save, rc6) in reVariants) {
            val a = RoundEPhone(save); reSnoozed(a, 5); a.st = rc6(a.st)
            a.send(AlarmSignal.NextChanged(reAt(2), null))
            a.send(AlarmSignal.Unlock(reAt(11), null)); a.send(AlarmSignal.Unlock(reAt(20), null))
            assertEquals("$name rc6", listOf(reEnd(reAt(11), reT0)), a.ends)
            val b = RoundEPhone(save); reSnoozed(b, 10)
            b.send(AlarmSignal.Unlock(reAt(13), null)); b.send(AlarmSignal.Unlock(reAt(20), null))
            assertEquals(name, listOf(reEnd(reAt(13), reT0)), b.ends)
        }
    }

    /** Guard: Clock's next alarm due at or before the unlock holds nothing: the unlock ends the snooze. */
    @Test fun roundE_guardANextAlarmAtOrBeforeTheUnlockEnds() {
        for ((name, save, rc6) in reVariants) {
            for (next in listOf(reAt(11) - 6 * reS, reAt(11))) {
                val p = RoundEPhone(save); reSnoozed(p, 5); p.st = rc6(p.st)
                p.send(AlarmSignal.Unlock(reAt(11), reNext(next)))
                assertEquals("$name $next", listOf(reEnd(reAt(11), reT0)), p.ends)
            }
        }
    }
}
