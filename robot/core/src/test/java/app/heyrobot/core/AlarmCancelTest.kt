package app.heyrobot.core

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix-everyday-c: the Pixel 8 row's "cancel my alarm" showed "Open your clock app" and cancelled nothing (phone-1.2.3-b). */
class AlarmCancelTest {
    private val now = ZonedDateTime.of(2026, 11, 5, 11, 17, 0, 0, ZoneId.of("America/Halifax"))
    private fun cmd(t: String) = RoutineRouter.route(t, now) as RoutineCommand.CantCancel
    private val next = LocalTime.of(11, 26)

    @Test fun cancelMyAlarmAsksAboutTheNextOne() {
        assertEquals(AlarmCancel.Plan.Ask(next), AlarmCancel.plan(cmd("cancel my alarm"), next))
        assertEquals(AlarmCancel.Plan.Open(none = true), AlarmCancel.plan(cmd("cancel my alarm"), null))
        assertEquals(AlarmCancel.Plan.Ask(next), AlarmCancel.plan(cmd("annule mon alarme"), next))
    }

    @Test fun aTimeYouSaidGoesAsIsAndIsCheckedWhenItIsTheNext() {
        assertEquals(AlarmCancel.Plan.Dismiss(next, true), AlarmCancel.plan(cmd("cancel my 11:26 alarm"), next))
        val evening = LocalTime.of(18, 30)
        // review-1.2.4 finding 2: no a.m. or p.m., and the next is the other half of the day: the card asks.
        assertEquals(AlarmCancel.Plan.Ask(evening), AlarmCancel.plan(cmd("cancel my 6:30 alarm"), evening))
        assertEquals(AlarmCancel.Plan.Ask(LocalTime.of(19, 0)), AlarmCancel.plan(cmd("cancel my 7 alarm"), LocalTime.of(19, 0)))
        assertEquals(AlarmCancel.Plan.Dismiss(LocalTime.of(7, 0), true), AlarmCancel.plan(cmd("cancel my 7 alarm"), LocalTime.of(7, 0)))
        assertEquals(AlarmCancel.Plan.Dismiss(evening, true), AlarmCancel.plan(cmd("cancel my 6:30 pm alarm"), evening))
        assertEquals(AlarmCancel.Plan.Dismiss(LocalTime.of(6, 30), false), AlarmCancel.plan(cmd("cancel my 6:30 am alarm"), evening))
        assertEquals(AlarmCancel.Plan.Dismiss(LocalTime.of(7, 0), false), AlarmCancel.plan(cmd("annule mon alarme de 7 h"), next))
        assertEquals(AlarmCancel.Plan.Open(none = false), AlarmCancel.plan(cmd("cancel all my alarms"), next))
    }

    @Test fun theNextAlarmMovingOnMeansItWent() {
        assertFalse(AlarmCancel.gone(1000L, 1000L))
        assertTrue(AlarmCancel.gone(1000L, 87_400_000L))
        assertTrue(AlarmCancel.gone(1000L, null))
    }

    /**
     * fix-cancel-alarm (phone-1.2.4 step 5): "what alarms do I have" was the model's, an "Open Clock" card that stayed
     * waiting, so the "cancel my alarm" after it got "A card is waiting" and the yes opened the clock instead.
     */
    @Test fun whatAlarmsIsRobotsOwnAnswer() {
        for (t in listOf("what alarms do I have", "What alarms do I have?", "do I have any alarms set", "when is my next alarm",
            "what time is my alarm set for", "is my alarm set", "what's my next alarm"))
            assertEquals(t, RoutineCommand.NextAlarm(french = false), RoutineRouter.route(t, now))
        for (t in listOf("quelles alarmes j'ai", "est-ce que j'ai une alarme", "c'est quand ma prochaine alarme", "à quelle heure sonne mon réveil"))
            assertEquals(t, RoutineCommand.NextAlarm(french = true), RoutineRouter.route(t, now))
        for (t in listOf("set an alarm for 7", "what alarm app do you use", "what is an alarm clock", "cancel my alarm"))
            assertFalse(t, RoutineRouter.route(t, now) is RoutineCommand.NextAlarm)
        assertEquals(RoutineCommand.CantCancel(timer = false, french = false), RoutineRouter.route("cancel my alarm", now))
    }

    @Test fun nextLineSaysTheOneRobotSees() {
        val tomorrow = now.plusDays(1).withHour(9).withMinute(7)
        assertTrue(AlarmCancel.nextLine(tomorrow, now).en(), AlarmCancel.nextLine(tomorrow, now).en().let { it.startsWith("Your next alarm is at ") && it.contains("tomorrow. Android shows Robot only that one") })
        assertTrue(AlarmCancel.nextLine(now.withHour(19).withMinute(0), now).en().contains("today"))
        assertTrue(AlarmCancel.nextLine(now.plusDays(3), now).en().contains(" on "))
        assertEquals("Robot doesn't see an alarm set.", AlarmCancel.nextLine(null, now).en())
        assertTrue(AlarmCancel.nextLine(tomorrow, now).render(app.heyrobot.core.i18n.Langs(app.heyrobot.core.i18n.Lang.FR, app.heyrobot.core.i18n.Lang.FR, app.heyrobot.core.i18n.Lang.FR)).startsWith("Ta prochaine alarme sonne demain"))
    }

    // fix-alarm-moved (phone-train-14-b): Turn off tapped, the clock left the 18:45 alarm on; the card mustn't read done.
    @Test fun theCardReadsDoneOnlyOnceTheAlarmWent() {
        assertEquals(ActionStatus.DONE, AlarmCancel.cardStatus(gone = true))
        assertEquals(ActionStatus.FAILED, AlarmCancel.cardStatus(gone = false))
    }

    @Test fun anAlarmLeftOnSaysToFinishInTheClock() {
        val en = app.heyrobot.core.i18n.Langs(app.heyrobot.core.i18n.Lang.EN, app.heyrobot.core.i18n.Lang.EN, app.heyrobot.core.i18n.Lang.EN)
        val fr = app.heyrobot.core.i18n.Langs(app.heyrobot.core.i18n.Lang.FR, app.heyrobot.core.i18n.Lang.FR, app.heyrobot.core.i18n.Lang.FR)
        val why = app.heyrobot.core.i18n.ToolStrings.alarmStillOn("time" to "6:45 p.m.")
        val still = LocalTime.of(18, 45)
        val open = AlarmCancel.openLines(why, opened = true, still = still).map { it.render(en) }
        assertEquals(2, open.size)
        assertTrue(open[1], open[1].startsWith("Your clock's alarms are open. Turn off the ") && open[1].endsWith(" alarm there."))
        assertEquals("Turn it off in your clock app's alarms.", AlarmCancel.openLines(why, opened = false, still = still)[1].render(en))
        assertTrue(AlarmCancel.openLines(why, opened = true, still = still)[1].render(fr).startsWith("Les alarmes de ton horloge sont ouvertes. Désactive"))
        // Nothing left on (another time, or none seen): as before.
        assertEquals("Your clock's alarms are open.", AlarmCancel.openLines(why, opened = true)[1].render(en))
        assertEquals("Check in your clock app.", AlarmCancel.openLines(why, opened = false)[1].render(en))
    }

    // fix-batch-15 M1: a move's new alarm read back: seen, hidden behind an earlier one, or missing.
    @Test fun aMovedAlarmIsSeenHiddenOrMissing() {
        val z = ZoneId.of("America/Halifax")
        val ms = { d: Int, h: Int, m: Int -> ZonedDateTime.of(2026, 11, d, h, m, 0, 0, z).toInstant().toEpochMilli() }
        val at = ms(5, 11, 17)
        assertEquals(CorrectRouter.Landed.SEEN, CorrectRouter.landed(11, 45, ms(5, 11, 45), at, z))
        assertEquals(CorrectRouter.Landed.HIDDEN, CorrectRouter.landed(11, 45, ms(5, 11, 30), at, z))
        assertEquals(CorrectRouter.Landed.MISSING, CorrectRouter.landed(11, 45, null, at, z))
        assertEquals(CorrectRouter.Landed.MISSING, CorrectRouter.landed(11, 45, ms(6, 7, 0), at, z)) // tomorrow's 7:00 rings after
        assertEquals(CorrectRouter.Landed.HIDDEN, CorrectRouter.landed(9, 0, ms(6, 7, 0), at, z)) // 9:00 is tomorrow's; 7:00 is first
        // fix-batch-15-lows a: a weekly 11:45 a week out is another alarm, not the moved one.
        assertEquals(CorrectRouter.Landed.MISSING, CorrectRouter.landed(11, 45, ms(12, 11, 45), at, z))
        assertEquals(CorrectRouter.Landed.MISSING, CorrectRouter.landed(11, 45, ms(6, 11, 45), at, z)) // tomorrow's, today's not kept
    }

    // fix-batch-15 L2 (review-batch-15): a clock slower than 2 s is read once more before the card says it failed.
    @Test fun theReadBackReadsOnceMoreAfterItsSteps() {
        var reads = 0
        val waits = mutableListOf<Long>()
        assertTrue(AlarmCancel.readBack(100L, pause = { waits += it }, read = { reads++; if (reads == 9) null else 100L }))
        assertEquals(9, reads)
        assertEquals(1000L, waits.last())
        reads = 0
        assertFalse(AlarmCancel.readBack(100L, pause = {}, read = { reads++; 100L }))
        assertEquals(9, reads)
    }

    // fix-cr-14-rem-3-b break 1 (check-fix-cr-14-rem-3): « 7h 30 », « h » joined and the minutes their own word, is 07:30, as
    // « 7h30 » and « 7 h 30 » are. Fails on c3cb44ad9, which reads hour 7, no minute, exact: a 07:00 or 06:00 next alarm goes
    // off unasked and the one said still rings. Guards in the list (pass on the base): « 7h30 », « 7 h 30 », « 7h » alone 07:00 exact.
    @Test fun aJoinedHourThenItsMinutesIsThatAlarm() {
        val early = LocalTime.of(5, 45)
        val seven = LocalTime.of(7, 0)
        fun off(h: Int, m: Int, isNext: Boolean = false) = AlarmCancel.Plan.Dismiss(LocalTime.of(h, m), isNext)
        val cases = listOf(
            Triple("annule mon alarme de 7h 30", early, off(7, 30)),
            Triple("annule mon alarme de 7h 30", seven, off(7, 30)),
            Triple("annule mon alarme de 7h 30", LocalTime.of(7, 30), off(7, 30, true)),
            Triple("Annule mon alarme de 7H 30", early, off(7, 30)),
            Triple("annule l'alarme de 7h 05", early, off(7, 5)),
            Triple("supprime mon réveil de 18h 45", early, off(18, 45)),
            Triple("désactive mon cadran de 6h 15", LocalTime.of(6, 0), off(6, 15)),
            Triple("cancel my 7h 30 alarm", seven, off(7, 30)),
            Triple("cancel my alarm at 7h 30", early, off(7, 30)),
            // Guards.
            Triple("annule mon alarme de 7h30", seven, off(7, 30)),
            Triple("annule mon alarme de 7 h 30", seven, off(7, 30)),
            Triple("annule mon alarme de 7h", early, off(7, 0)),
            Triple("annule mon alarme de 7h", LocalTime.of(19, 0), off(7, 0)),
            Triple("annule mon alarme de 7h", seven, off(7, 0, true)))
        val wrong = cases.mapNotNull { (t, seen, want) ->
            val got = (RoutineRouter.route(t, now) as? RoutineCommand.CantCancel)?.let { AlarmCancel.plan(it, seen) }
            if (got == want) null else "$t (next $seen) → $got"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    // fix-cr-14-rem-3-b break 4 (check-fix-cr-14-rem-3): a cancel in the vous form is the same cancel as in the tu form. Fails on
    // c3cb44ad9, whose cancel verbs are tu forms and infinitives only: « annulez mon alarme de 6h30 » is no cancel at all.
    @Test fun aCancelInTheVousFormIsACancel() {
        val early = LocalTime.of(5, 45)
        val cases = listOf(
            Triple("annulez mon alarme de 6h30", early, AlarmCancel.Plan.Dismiss(LocalTime.of(6, 30), false)),
            Triple("Annulez mon alarme de 6 h 30", early, AlarmCancel.Plan.Dismiss(LocalTime.of(6, 30), false)),
            Triple("supprimez mon réveil de 7h", LocalTime.of(19, 0), AlarmCancel.Plan.Dismiss(LocalTime.of(7, 0), false)),
            Triple("désactivez mon cadran de 6h15", LocalTime.of(6, 15), AlarmCancel.Plan.Dismiss(LocalTime.of(6, 15), true)),
            Triple("annulez mon alarme", early, AlarmCancel.Plan.Ask(early)),
            Triple("arrêtez toutes mes alarmes", early, AlarmCancel.Plan.Open(none = false)))
        val wrong = cases.mapNotNull { (t, seen, want) ->
            val got = (RoutineRouter.route(t, now) as? RoutineCommand.CantCancel)?.let { AlarmCancel.plan(it, seen) }
            if (got == want) null else "$t (next $seen) → $got"
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
