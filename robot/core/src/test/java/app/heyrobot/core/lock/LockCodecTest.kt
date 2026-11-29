// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.lock

import app.heyrobot.core.AlarmEnd
import app.heyrobot.core.AlarmPhase
import app.heyrobot.core.AlarmSignal
import app.heyrobot.core.AlarmStep
import app.heyrobot.core.AlarmWatch
import app.heyrobot.core.AlarmWatchState
import app.heyrobot.core.NextAlarm
import app.heyrobot.core.TimeWindow
import app.heyrobot.core.backup.BackupCategory
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class LockCodecTest {
    // ---- Round d (check-fix-cr-14-rem-11-c), through :lock's file: when Robot doesn't know the snooze has ended, no "After the
    // alarm" lock starts. ----
    private val snoozeT0 = java.time.ZonedDateTime.of(2026, 10, 12, 6, 45, 0, 0, java.time.ZoneId.of("America/Toronto")).toInstant().toEpochMilli()
    private val snoozeSec = 1_000L
    private val snoozeMin = 60_000L
    private val snoozeDay = 24 * 60 * snoozeMin

    /**
     * USER_PRESENT with Clock's next alarm read then: `AlarmSignal.Unlock(at: Long, next: NextAlarm?)`. Made by name so this
     * class compiles before the fix; before it, the plain unlock (the break tests then fail for their own reasons).
     */
    private fun snoozeUnlock(at: Long, next: NextAlarm): AlarmSignal = try {
        AlarmSignal.Unlock::class.java.getConstructor(java.lang.Long.TYPE, NextAlarm::class.java).newInstance(at, next)
    } catch (e: NoSuchMethodException) {
        AlarmSignal.Unlock(at)
    }
    private fun snoozeClock(at: Long) = NextAlarm(at, fromClock = true)
    private fun snoozeLockSaved(st: AlarmWatchState): AlarmWatchState = LockCodec.decodeState(LockCodec.encodeState(LockState().copy(alarm = st)))!!.alarm
    /** :lock's file as rc6 (1.4.3) wrote it: no snooze time ("until") and no ended mark. */
    private fun snoozeLockRc6(st: AlarmWatchState): AlarmWatchState {
        val o = JSONObject(LockCodec.encodeState(LockState().copy(alarm = st)))
        o.getJSONObject("alarm").apply { remove("until"); remove("ended") }
        return LockCodec.decodeState(o.toString())!!.alarm
    }
    /** The ends of [signals] from [from], each step's state through :lock's file. */
    private fun snoozeRunLock(from: AlarmWatchState, vararg signals: AlarmSignal): List<AlarmEnd?> {
        var state = from
        return signals.map { sig -> AlarmWatch.on(state, sig).also { state = snoozeLockSaved(it.state) }.end }
    }

    // Low 1: snoozed for 15 or 30 minutes under rc6, then updated: an unlock at minute 11, Clock's next alarm still the snooze,
    // starts no lock; the snooze rings and is turned off: one end. Fails on 8ca46a981: AlarmWatch.kt:174 guesses Clock's
    // 10 minutes and ends it DISMISSED at minute 11, so the lock starts early and the routine runs twice.
    @Test fun anRc6LockFileSnoozeLongerThanTenMinutesStartsNoLockAtMinuteEleven() {
        for (length in listOf(15, 30)) {
            val sn = snoozeT0 + 20 * snoozeSec + length * snoozeMin
            val ends = snoozeRunLock(snoozeLockRc6(AlarmWatchState(AlarmPhase.SNOOZED, snoozeT0, snoozeT0, snoozeT0 + 20 * snoozeSec, sn)),
                snoozeUnlock(snoozeT0 + 20 * snoozeSec + 11 * snoozeMin, snoozeClock(sn)), AlarmSignal.Alert(sn),
                AlarmSignal.Done(sn + 30 * snoozeSec, snoozeClock(snoozeT0 + snoozeDay)))
            assertEquals("$length min: $ends", listOf(null, null, AlarmEnd.DISMISSED), ends)
        }
    }

    // Low 2: Robot down as the snooze rang and was snoozed again, back during the second snooze: the unlock then, Clock's next
    // alarm the second snooze, starts no lock early. Fails on 8ca46a981: AlarmWatch.kt:174 ends it DISMISSED at the first
    // unlock after the first snooze's time.
    @Test fun aRestartThatMissedTheSnoozesRingStartsNoLockEarly() {
        val first = snoozeT0 + 20 * snoozeSec + 10 * snoozeMin
        val second = first + 30 * snoozeSec + 10 * snoozeMin
        val ends = snoozeRunLock(AlarmWatchState(), AlarmSignal.Alert(snoozeT0), AlarmSignal.Done(snoozeT0 + 20 * snoozeSec, snoozeClock(first)),
            snoozeUnlock(first + 4 * snoozeMin, snoozeClock(second)), AlarmSignal.Alert(second),
            AlarmSignal.Done(second + 40 * snoozeSec, snoozeClock(snoozeT0 + snoozeDay)))
        assertEquals("$ends", listOf(null, AlarmEnd.SNOOZED, null, null, AlarmEnd.DISMISSED), ends)
    }

    // Guard, holds on 8ca46a981: an rc6 lock file's 15-minute snooze turned off from its notice: the unlock at minute 11, Clock's
    // next alarm tomorrow's, ends it then, once.
    @Test fun anRc6LockFileSnoozeTurnedOffEndsAtTheUnlockOnce() {
        val sn = snoozeT0 + 20 * snoozeSec + 15 * snoozeMin
        val ends = snoozeRunLock(snoozeLockRc6(AlarmWatchState(AlarmPhase.SNOOZED, snoozeT0, snoozeT0, snoozeT0 + 20 * snoozeSec, sn)),
            snoozeUnlock(snoozeT0 + 20 * snoozeSec + 11 * snoozeMin, snoozeClock(snoozeT0 + snoozeDay)),
            snoozeUnlock(sn + snoozeMin, snoozeClock(snoozeT0 + snoozeDay)))
        assertEquals("$ends", listOf(AlarmEnd.DISMISSED, null), ends)
    }

    private val bedtime = PhoneLock("lk_9f2c", "Bedtime", LockRule.Time(TimeWindow(LocalTime.of(22, 0), LocalTime.of(7, 0)),
        setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY)),
        extras = LockExtras(apps = listOf("org.example.reader")))
    private val wake = PhoneLock("lk_31ab", "Wake up", LockRule.Alarm(minutes = 60, days = LockRule.WEEKDAYS), extras = LockExtras(people = listOf("p_mom")))
    private val reading = PhoneLock("lk_77d0", "Reading first", LockRule.App(AppMode.FIRST, "org.example.reader"))
    private val limit = PhoneLock("lk_aa01", "Evenings", LockRule.App(AppMode.LIMIT, "org.example.reader", limitMin = 90, until = LocalTime.of(6, 0)))
    private val alarmStart = PhoneLock("lk_aa02", "After the alarm", LockRule.App(AppMode.FIRST, "org.example.reader", AppStart.Alarm), on = false,
        extras = LockExtras(maps = true, music = "org.example.music"))
    private val file = LockFile(LockSettings(on = true, forWho = LockFor.SOMEONE_ELSE, endEarly = EndEarly.WAIT, waitMin = 15, warnMin = 10, showLeft = false),
        listOf(bedtime, wake, reading, limit, alarmStart))

    @Test fun theCodesWaitKeepsBothClocks() {
        val s = LockState(code = CodeTries(5, 31_000, 30_500, 7))
        assertEquals(s, LockCodec.decodeState(LockCodec.encodeState(s)))
        // A state written before 1.1.1 has the wall clock only.
        val old = org.json.JSONObject(LockCodec.encodeState(s)).apply { getJSONObject("code").apply { remove("nextElapsed"); remove("boot") } }.toString()
        assertEquals(CodeTries(5, 31_000), LockCodec.decodeState(old)?.code)
    }

    @Test fun roundTrip() {
        assertEquals(LockFileRead.Ok(file), LockCodec.decode(LockCodec.encode(file)))
        assertEquals(LockFileRead.Ok(LockFile()), LockCodec.decode(LockCodec.encode(LockFile())))
    }

    @Test fun theDesignsExampleReads() {
        val text = """{ "v": 1, "on": true, "for": "me", "endEarly": "off", "waitMin": 10, "warnMin": 5, "showLeft": true,
          "locks": [ { "id": "lk_9f2c", "name": "Bedtime", "on": true, "kind": "time", "from": "22:00", "to": "07:00",
              "days": ["SUN","MON","TUE","WED","THU"], "extras": { "people": [], "maps": false, "music": null, "apps": [] } } ] }"""
        val f = LockCodec.decode(text).ok!!
        assertEquals(LockSettings(on = true), f.settings)
        assertEquals(bedtime.copy(extras = LockExtras.NONE), f.locks.single())
    }

    private fun mutate(change: (String) -> String) = LockCodec.decode(change(LockCodec.encode(file)))

    @Test fun strictParsingAndUnknownFieldsAreRefused() {
        assertEquals(LockFileRead.Damaged, mutate { it.replaceFirst("{", "{\"extra\":1,") })
        assertEquals(LockFileRead.Damaged, mutate { it.replace("\"maps\":false", "\"maps\":false,\"web\":true") })
        assertEquals(LockFileRead.Damaged, mutate { it.replace("\"waitMin\":15", "\"waitMin\":7") })
        assertEquals(LockFileRead.Damaged, mutate { it.replace("\"22:00\"", "\"22:00:30\"") })
        assertEquals(LockFileRead.Damaged, mutate { it.replace("\"SUN\"", "\"SUNDAY\"") })
        assertEquals(LockFileRead.Damaged, mutate { it.replace("\"lk_9f2c\"", "\"bedtime\"") })
        assertEquals(LockFileRead.Damaged, mutate { it.replace("\"limitMin\":90", "\"limitMin\":90,\"minutes\":20") })
        // A single quote, a comment, a key twice: org.json would read them, strict JSON doesn't.
        assertEquals(LockFileRead.Damaged, mutate { it.replace("\"Bedtime\"", "'Bedtime'") })
        assertEquals(LockFileRead.Damaged, mutate { it.replaceFirst("{", "{\"on\":false,") })
        assertEquals(LockFileRead.Damaged, LockCodec.decode("{\"v\":1} // x"))
        assertEquals(LockFileRead.Damaged, LockCodec.decode(null))
        assertEquals(LockFileRead.Damaged, LockCodec.decode("not json"))
        assertEquals(LockFileRead.TooNew(2), mutate { it.replace("\"v\":1", "\"v\":2") })
    }

    @Test fun capsAndChecks() {
        val many = LockFile(LockSettings(), (1..11).map { bedtime.copy(id = "lk_%04d".format(it)) })
        assertEquals(LockFileRead.Damaged, LockCodec.decode(LockCodec.encode(many)))
        assertEquals(LockFileRead.Damaged, LockCodec.decode(LockCodec.encode(LockFile(LockSettings(), listOf(bedtime, bedtime)))))
        assertEquals(LockFileRead.Damaged, LockCodec.decode(" ".repeat(LockCodec.MAX_BYTES + 1)))
        assertEquals(LockProblem.SAME_TIMES, LockLimits.problem(bedtime.copy(rule = LockRule.Time(TimeWindow(LocalTime.NOON, LocalTime.NOON)))))
        assertEquals(LockProblem.NO_DAYS, LockLimits.problem(bedtime.copy(rule = LockRule.Time(TimeWindow(LocalTime.NOON, LocalTime.MIDNIGHT), emptySet()))))
        assertEquals(LockProblem.NAME, LockLimits.problem(bedtime.copy(name = "x".repeat(41))))
        assertEquals(LockProblem.NAME, LockLimits.problem(bedtime.copy(name = "two\nlines")))
        assertEquals(LockProblem.APPS, LockLimits.problem(bedtime.copy(extras = LockExtras(apps = (1..6).map { "org.example.a$it" }))))
        assertEquals(LockProblem.APPS, LockLimits.problem(bedtime.copy(extras = LockExtras(apps = listOf("not a package")))))
        assertEquals(LockProblem.LENGTH, LockLimits.problem(wake.copy(rule = LockRule.Alarm(minutes = 61))))
        assertNull(LockLimits.problem(bedtime))
        assertEquals("Bedtime", LockLimits.name("  Bedtime "))
        assertNull(LockLimits.name("   "))
    }

    @Test fun stateRoundTripAndAVoiceLock() {
        val s = LockState(
            active = listOf(ActiveLock("lk_31ab", 1_792_134_000_000, 1_792_137_600_000, 98_000_000, 41), ActiveLock(ActiveLock.VOICE, 1_792_140_000_000,
                1_792_161_600_000, 104_000_000, 41, waitFrom = 1_792_140_100_000)),
            skip = mapOf("lk_9f2c" to setOf(LocalDate.of(2026, 10, 17))), edit = 5, codeSet = true, code = CodeTries(2, 3),
            alarm = AlarmWatchState(AlarmPhase.SNOOZED, 1, 2, 3), last = LastSeen(4, 5),
            record = listOf(RecordLine(1, RecordEvent.STARTED, "lk_31ab"), RecordLine(2, RecordEvent.GAP, null, 12)),
        )
        assertEquals(s, LockCodec.decodeState(LockCodec.encodeState(s)))
        assertEquals(LockState(), LockCodec.decodeState(LockCodec.encodeState(LockState())))
        assertNull(LockCodec.decodeState("{}"))
        assertNull(LockCodec.decodeState(LockCodec.encodeState(s).replace("\"codeSet\":true", "\"codeSet\":true,\"x\":1")))
        // A record line from a newer Robot is left out, not the whole state.
        val newer = LockCodec.encodeState(s).replace("\"e\":\"gap\"", "\"e\":\"later\"")
        assertEquals(1, LockCodec.decodeState(newer)!!.record.size)
    }

    @Test fun theRecordKeepsThirtyDaysAndTwoHundredLines() {
        var s = LockState()
        for (i in 0 until 250) s = s.recording(RecordLine(i.toLong(), RecordEvent.STARTED))
        assertEquals(LockState.RECORD_MAX, s.record.size)
        assertEquals(50L, s.record.first().t)
        s = s.recording(RecordLine(LockState.RECORD_DAYS_MS + 100, RecordEvent.ENDED))
        assertTrue(s.record.all { it.t > 100 })
    }

    /**
     * §7, §12: files/robot/lock/'s state.json and code.json are in no backup category; phase B puts locks.json in its own,
     * Phone lock, on purpose, and nothing else of that folder.
     */
    @Test fun noBackupCategoryTakesLockFiles() {
        for (c in BackupCategory.entries) for (n in listOf("lock/code.json", "lock/state.json", "lock/lock.lock", "lock/locks.json.bad"))
            assertTrue("$c takes $n", !c.validName(n))
        assertEquals(listOf(BackupCategory.PHONE_LOCK), BackupCategory.entries.filter { it.validName("lock/locks.json") })
        assertEquals(LockCodec.MAX_BYTES.toLong(), BackupCategory.PHONE_LOCK.maxBytes("lock/locks.json"))
        // In restore order right after Routines, on by default, written by the main app.
        assertEquals(BackupCategory.ROUTINES.ordinal + 1, BackupCategory.PHONE_LOCK.ordinal)
        assertTrue(BackupCategory.PHONE_LOCK.defaultOn)
    }

    // Round c (check-fix-cr-14-rem-11-b). :lock steps AlarmWatch inside LockStore.editState and LockStateFile decodes the file
    // at every step, so each step's state goes through LockCodec. A: it must keep the snooze time and the ended mark; on
    // 33469766e it keeps only phase, ringing, first and snoozed (LockCodec.kt:160-161, :224).
    private val zone = ZoneId.of("America/Toronto")
    private val t0 = ZonedDateTime.of(2026, 10, 12, 6, 45, 0, 0, zone).toInstant().toEpochMilli()
    private val sec = 1_000L
    private val min = 60_000L
    private val day = 24 * 60 * min
    private fun saved(st: AlarmWatchState): AlarmWatchState = LockCodec.decodeState(LockCodec.encodeState(LockState().copy(alarm = st)))!!.alarm
    private fun lockRun(vararg signals: AlarmSignal): List<AlarmStep> {
        var state = AlarmWatchState()
        return signals.map { sig -> AlarmWatch.on(state, sig).also { state = saved(it.state) } }
    }
    private fun ends(steps: List<AlarmStep>) = steps.filter { it.end != null && it.end != AlarmEnd.UNKNOWN && it.end != AlarmEnd.SNOOZED }
    private fun clock(at: Long) = NextAlarm(at, fromClock = true)

    // A. Fails on 33469766e: the saved snooze time comes back 0.
    @Test fun theLockKeepsTheSnoozeTime() {
        val st = AlarmWatchState(AlarmPhase.SNOOZED, t0, t0, t0 + 20 * sec, t0 + 20 * sec + 15 * min)
        assertEquals(st, saved(st))
    }

    // A. Fails on 33469766e: the saved snooze time comes back 0 and the ended mark false.
    @Test fun theLockKeepsTheEndedMark() {
        val st = AlarmWatchState(firstAlert = t0, snoozeUntil = t0 + 20 * sec + 10 * min, ended = true)
        assertEquals(st, saved(st))
    }

    // A as a person meets it: Clock's snooze at 15 minutes, an "After the alarm" lock: the unlock at minute 11, the snooze still
    // waiting, starts no lock. Fails on 33469766e: the lock forgot the snooze time, so the unlock ends the alarm (DISMISSED).
    @Test fun aFifteenMinuteSnoozeStartsNoLockAtMinuteEleven() {
        val steps = lockRun(AlarmSignal.Alert(t0), AlarmSignal.Done(t0 + 20 * sec, clock(t0 + 20 * sec + 15 * min)), AlarmSignal.Unlock(t0 + 20 * sec + 11 * min))
        assertTrue("ends: " + steps.map { it.end }, ends(steps).isEmpty())
    }

    // A: Clock's snooze at 5 minutes: Clock's next alarm moving on as the snooze rings starts no lock. Fails on 33469766e: the
    // lock forgot the snooze time, so that change reads as the snooze turned off (DISMISSED).
    @Test fun aFiveMinuteSnoozeRingingStartsNoLock() {
        val ring = t0 + 20 * sec + 5 * min
        val steps = lockRun(AlarmSignal.Alert(t0), AlarmSignal.Done(t0 + 20 * sec, clock(ring)), AlarmSignal.NextChanged(ring, clock(t0 + day)))
        assertTrue("ends: " + steps.map { it.end }, ends(steps).isEmpty())
    }

    // Guard, holds on 33469766e: Clock's default 10 minutes: held by the snooze, then the unlock after its time starts the lock
    // once, for this alarm.
    @Test fun aTenMinuteSnoozeEndsAtTheUnlockAfterIt() {
        val steps = lockRun(AlarmSignal.Alert(t0), AlarmSignal.Done(t0 + 20 * sec, clock(t0 + 20 * sec + 10 * min)),
            AlarmSignal.NextChanged(t0 + 3 * min, clock(t0 + 20 * sec + 10 * min)), AlarmSignal.Unlock(t0 + 20 * sec + 11 * min))
        assertEquals(listOf(AlarmEnd.DISMISSED), ends(steps).map { it.end })
        assertEquals(t0, ends(steps).single().alarmAt)
    }

    // C: a state saved in round b's form (no snooze time, no ended mark) still reads, as 0 and false; with no snooze time known,
    // Clock's next alarm moving on ends nothing, and the unlock after the snooze decides, once. Fails on 33469766e: NextChanged
    // acts on a guessed snooze time and ends the alarm at the change (AlarmWatch.kt:182).
    @Test fun aStateSavedInRoundBsFormReadsAndTheUnlockDecides() {
        val o = JSONObject(LockCodec.encodeState(LockState())).put("alarm", JSONObject().put("phase", "snoozed").put("ringing", t0)
            .put("first", t0).put("snoozed", t0 + 20 * sec).put("seen", JSONArray()).put("missed", JSONObject.NULL))
        val st = LockCodec.decodeState(o.toString())!!.alarm
        assertEquals(AlarmWatchState(AlarmPhase.SNOOZED, t0, t0, t0 + 20 * sec), st)
        assertEquals(0L, st.snoozeUntil)
        assertFalse(st.ended)
        val held = AlarmWatch.on(st, AlarmSignal.NextChanged(t0 + 20 * sec + 5 * min, clock(t0 + day)))
        assertNull("no snooze time known: Clock's next alarm moving on ends nothing", held.end)
        val after = AlarmWatch.on(saved(held.state), AlarmSignal.Unlock(t0 + 20 * sec + 11 * min))
        assertEquals(AlarmEnd.DISMISSED, after.end)
        assertEquals(t0, after.alarmAt)
    }

    // fix-cr-14-rem-11 round e, from check-fix-cr-14-rem-11-d's probes. Past the snooze time Robot knows, an unlock holds a
    // snooze only for one of Clock's alarms that can be it (due no later than Clock's longest snooze after that time);
    // anything else ends the first alarm at the unlock, and a later alarm keeps its own end. Each step goes through
    // :lock's file (LockCodec), gated as on the phone; the snooze's own SNOOZED record at the Done is not an end here.
    private val reT0 = ZonedDateTime.of(2026, 10, 12, 6, 45, 0, 0, ZoneId.of("America/Toronto")).toInstant().toEpochMilli()
    private val reS = 1_000L
    private val reMin = 60_000L
    private val reVariants: List<Triple<String, (AlarmWatchState) -> AlarmWatchState, (AlarmWatchState) -> AlarmWatchState>> = listOf(
        Triple("lock", { st: AlarmWatchState -> snoozeLockSaved(st) }, { st: AlarmWatchState -> snoozeLockRc6(st) }),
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
