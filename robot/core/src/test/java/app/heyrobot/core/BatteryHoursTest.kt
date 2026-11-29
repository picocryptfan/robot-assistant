// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.BatteryHours.Estimate
import app.heyrobot.core.BatteryHours.Reading
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryHoursTest {
    private val h = 3_600_000L
    private val t0 = 1_800_000_000_000L

    private fun steady(from: Int, to: Int, start: Long, perHour: Int): List<Reading> =
        (0..(from - to)).map { Reading(start + it * h / perHour, from - it, false) }

    @Test fun steadyDrop() {
        // 100% to 80% over 4 hours: 5% an hour, so 16 hours at 80%.
        val hist = steady(100, 80, t0, 5)
        val e = BatteryHours.estimate(hist, 80, false, false, null, t0 + 4 * h)
        assertEquals(Estimate.Left(16 * 60), e)
        assertEquals("It's at 80%. At the rate it's been going down, it has about 16 hours left.", BatteryHours.answer(e, 80, false).en())
    }

    @Test fun recentChargeStartsTheRun() {
        // A fast drop before charging doesn't count: after the charge, 90 to 86 over 2 hours (2% an hour).
        val before = steady(60, 30, t0, 30)
        val charge = listOf(Reading(t0 + 2 * h, 31, true), Reading(t0 + 4 * h, 90, true))
        val after = steady(90, 86, t0 + 5 * h, 2)
        val e = BatteryHours.estimate(before + charge + after, 86, false, false, null, t0 + 7 * h)
        assertEquals(Estimate.Left(43 * 60), e)
        assertEquals(t0 + 5 * h, BatteryHours.dischargeStart(before + charge + after))
    }

    @Test fun tooLittleData() {
        assertEquals(Estimate.TooLittle, BatteryHours.estimate(emptyList(), 70, false, false, null, t0))
        // Off the charger only 20 minutes.
        val short = listOf(Reading(t0, 90, true), Reading(t0 + h, 75, false), Reading(t0 + h + 20 * 60_000, 73, false))
        assertEquals(Estimate.TooLittle, BatteryHours.estimate(short, 73, false, false, null, t0 + h + 20 * 60_000))
        // An hour, but no drop of 2%.
        assertEquals(Estimate.TooLittle, BatteryHours.estimate(listOf(Reading(t0, 50, false)), 49, false, false, null, t0 + h))
        assertTrue(BatteryHours.answer(Estimate.TooLittle, 73, false).en().contains("haven't watched it long enough"))
    }

    @Test fun chargingGivesTimeToFull() {
        assertEquals(Estimate.ToFull(45), BatteryHours.estimate(emptyList(), 60, true, false, 45, t0))
        assertEquals("It's charging, at 60%. Full in about 45 minutes.", BatteryHours.answer(Estimate.ToFull(45), 60, false).en())
        assertTrue(BatteryHours.answer(Estimate.ToFull(null), 60, false).en().contains("doesn't give a time"))
        assertEquals(Estimate.Full, BatteryHours.estimate(emptyList(), 100, true, true, null, t0))
    }

    @Test fun offerOnlyWhenWakeOnAndLow() {
        assertTrue(BatteryHours.offer(wakeOn = true, percent = 20, charging = false))
        assertFalse(BatteryHours.offer(wakeOn = false, percent = 10, charging = false))
        assertFalse(BatteryHours.offer(wakeOn = true, percent = 21, charging = false))
        assertFalse(BatteryHours.offer(wakeOn = true, percent = 10, charging = true))
        val withOffer = BatteryHours.answer(Estimate.Left(120), 15, true).en()
        assertTrue(withOffer, withOffer.contains("pause until you next charge the phone"))
        assertFalse(BatteryHours.answer(Estimate.Left(120), 15, false).en().contains("wake word"))
    }

    @Test fun cardOncePerDischarge() {
        val first = listOf(Reading(t0, 100, true), Reading(t0 + h, 99, false), Reading(t0 + 9 * h, 18, false))
        val start = BatteryHours.dischargeStart(first)!!
        assertTrue(BatteryHours.cardDue(first, true, 18, false, null))
        assertFalse(BatteryHours.cardDue(first, true, 18, false, start))
        assertFalse(BatteryHours.cardDue(first, false, 18, false, null))
        // Charged, then low again: a new discharge, so the card may come once more.
        val second = first + listOf(Reading(t0 + 10 * h, 18, true), Reading(t0 + 12 * h, 60, false), Reading(t0 + 20 * h, 19, false))
        assertTrue(BatteryHours.cardDue(second, true, 19, false, start))
        assertNull(BatteryHours.dischargeStart(second + Reading(t0 + 21 * h, 19, true)))
    }

    @Test fun recordKeepsChangePointsOnly() {
        var hist = BatteryHours.record(emptyList(), Reading(t0, 80, false))
        hist = BatteryHours.record(hist, Reading(t0 + 60_000, 80, false))
        hist = BatteryHours.record(hist, Reading(t0 + 120_000, 79, false))
        assertEquals(listOf(80, 79), hist.map { it.percent })
        assertEquals(1, BatteryHours.record(hist, Reading(t0 + 3 * BatteryHours.KEEP_MS, 50, false)).size)
        assertEquals(hist, BatteryHours.fromJson(BatteryHours.toJson(hist)))
    }

    @Test fun french() {
        val fr = Langs.of(Lang.FR)
        assertEquals("Elle est à 80 %. Au rythme où elle baisse, il lui reste environ 16 heures.",
            BatteryHours.answer(Estimate.Left(16 * 60), 80, false).render(fr).replace('\u00A0', ' ').replace('\u202F', ' '))
        // The main session's decision (13 Nov): the offer pauses the wake word until the next charge, and says it comes back.
        assertTrue(BatteryHours.answer(Estimate.Left(60), 15, true).render(fr).contains("puis il revient tout seul"))
        assertTrue(BatteryHours.answer(Estimate.Left(60), 15, true).en().contains("pause until you next charge the phone, then it comes back on its own"))
        assertTrue(BatteryHours.answer(Estimate.TooLittle, 50, false).render(fr).contains("Redemande-moi dans une heure"))
    }

    @Test fun missedChargeOrJumpStartsTheRun() {
        // The review's case: a charge Robot didn't see between 80 and 95 (it said "about 136 hours"; ~17 is true).
        val missed = listOf(Reading(t0, 90, false), Reading(t0 + 2 * h, 80, false), Reading(t0 + 6 * h, 95, false), Reading(t0 + 8 * h, 85, false))
        assertEquals(Estimate.TooLittle, BatteryHours.estimate(missed, 85, false, false, null, t0 + 8 * h))
        // A calibration drop from 80 to 74: the rate is the one after it, a point each 30 minutes (fall to fall), so 35.5 hours at 71.
        val jump = steady(100, 80, t0, 5) + steady(74, 71, t0 + 5 * h, 2)
        assertEquals(Estimate.Left(71 * 30), BatteryHours.estimate(jump, 71, false, false, null, t0 + 6 * h + h / 2))
        assertEquals(t0 + 5 * h, BatteryHours.dischargeStart(jump))
    }

    @Test fun dockHoldingIsOnTheCharger() {
        // Plugged in, Android not charging (a dock or a charge limit at 80 %): on the charger, never "too little record".
        val held = listOf(Reading(t0, 80, true))
        val e = BatteryHours.estimate(held, 80, true, false, null, t0 + h, filling = false)
        assertEquals(Estimate.OnCharger(false), e)
        assertEquals("It's plugged in at 80% but not charging right now.", BatteryHours.answer(e, 80, false).en())
        assertNull(BatteryHours.dischargeStart(held))
    }

    @Test fun pauseLastsUntilACharge() {
        assertTrue(BatteryHours.pauseHolds(18, 15, false))
        assertTrue(BatteryHours.pauseHolds(18, 22, false))
        assertFalse(BatteryHours.pauseHolds(18, 15, true))
        // A charge Robot didn't see: the level rose 5 or more.
        assertFalse(BatteryHours.pauseHolds(18, 60, false))
    }

    @Test fun pluggedInButDrainingSaysSo() {
        // A weak USB port: plugged in, Android not charging, the level falling. Never "holding there".
        val h = listOf(Reading(t0, 60, false), Reading(t0 + 60_000, 60, true), Reading(t0 + 20 * 60_000, 59, true), Reading(t0 + 40 * 60_000, 58, true))
        val e = BatteryHours.estimate(h, 58, true, false, null, t0 + 41 * 60_000, filling = false)
        assertEquals(Estimate.OnCharger(true), e)
        assertEquals("It's plugged in at 58%, but it isn't charging and the level is still going down.", BatteryHours.answer(e, 58, false).en())
        assertFalse(BatteryHours.answer(e, 58, false).en().contains("isn't running down"))
        // A rise after the drop (a better port): no longer falling.
        assertEquals(Estimate.OnCharger(false), BatteryHours.estimate(h + Reading(t0 + 50 * 60_000, 59, true), 59, true, false, null, t0 + 51 * 60_000, filling = false))
    }

    @Test fun thePhoneByOtherNamesAndOtherBatteriesInEnglish() {
        listOf("Combien de temps va durer la batterie de mon appareil ?", "Combien de temps va durer la batterie de mon Samsung ?",
            "Combien de temps va durer la pile de mon mobile ?", "How long will the battery in my phone last?")
            .forEach { assertTrue(it, BatteryHours.asked(it)) }
        listOf("How long will my car's battery last?", "How long will my laptop's battery last?", "How long will the battery in my laptop last?")
            .forEach { assertFalse(it, BatteryHours.asked(it)) }
    }

    @Test fun otherBatteriesAreNotThePhones() {
        listOf("How long does a car battery last?", "How long do AA batteries last?", "How long does my battery warranty last?",
            "Combien de temps dure la pile de ma lampe de poche ?", "How much time is left on the timer before I charge it?",
            "how long will the timer last", "how long is my battery warranty").forEach { assertFalse(it, BatteryHours.asked(it)) }
        listOf("How long will my battery last if I watch a movie?", "Combien de temps va durer la pile de mon téléphone ?")
            .forEach { assertTrue(it, BatteryHours.asked(it)) }
    }

    @Test fun chargerFallIsRecentAndOfThisPlugIn() {
        // (a) Asked last night charging at 90, today on a PC's port at 30, both plugged: nothing was seen falling while plugged in.
        val today = t0 + 12 * 3_600_000L
        val night = listOf(Reading(t0, 90, true))
        assertEquals(Estimate.OnCharger(false), BatteryHours.estimate(night + Reading(today, 30, true), 30, true, false, null, today + 60_000, filling = false))
        assertEquals(Estimate.OnCharger(false), BatteryHours.estimate(night, 30, true, false, null, today, filling = false))
        // (b) Plugged at 50, a dip to 49 two hours ago, holding since: the plain sentence.
        val dip = listOf(Reading(t0, 60, false), Reading(t0 + 60_000, 50, true), Reading(t0 + 20 * 60_000, 49, true))
        val e = BatteryHours.estimate(dip, 49, true, false, null, t0 + 20 * 60_000 + 2 * 3_600_000L, filling = false)
        assertEquals(Estimate.OnCharger(false), e)
        assertFalse(BatteryHours.answer(e, 49, false).en().contains("going down"))
        // The same dip just now still says so.
        assertEquals(Estimate.OnCharger(true), BatteryHours.estimate(dip, 49, true, false, null, t0 + 25 * 60_000, filling = false))
    }

    @Test fun askedWithTheSaverOnNotAnotherPhone() {
        listOf("how long will my battery last on battery saver", "how long will my battery on battery saver last",
            "how long will the battery in power saving mode last", "how long will the battery on low power mode last").forEach { assertTrue(it, BatteryHours.asked(it)) }
        listOf("how long will the battery in my old phone last", "how long will the battery in my old phone last on battery saver").forEach { assertFalse(it, BatteryHours.asked(it)) }
    }

    @Test fun asked() {
        listOf("How long will my battery last?", "how long does my battery have left", "How many hours of battery do I have left?",
            "when will my phone die", "how much time is left on my battery", "Combien de temps va durer ma pile ?",
            "combien de temps il reste à ma batterie", "Combien d'heures il me reste de pile?").forEach { assertTrue(it, BatteryHours.asked(it)) }
        listOf("what's my battery level", "how much battery do I have", "how long is the drive to Halifax", "set a timer for how long the battery lasts in my car and then remind me tomorrow morning at nine",
            "combien de temps pour aller à Moncton").forEach { assertFalse(it, BatteryHours.asked(it)) }
    }

    // lows-sweep-dev14 (review-fix-battery-hours Low 2): a one-point bounce off the charger keeps the discharge, so "Not now" holds.
    @Test fun aOnePointBounceKeepsTheDischargeAndItsCard() {
        val t0 = 1_800_000_000_000L
        val h = 3_600_000L
        val rows = listOf(Reading(t0, 25, true), Reading(t0 + h, 24, false), Reading(t0 + 2 * h, 23, false), Reading(t0 + 3 * h, 22, false),
            Reading(t0 + 4 * h, 21, false), Reading(t0 + 5 * h, 20, false), Reading(t0 + 5 * h + h / 2, 21, false), Reading(t0 + 6 * h, 20, false))
        assertEquals(t0 + h, BatteryHours.dischargeStart(rows))
        assertFalse(BatteryHours.cardDue(rows, true, 20, false, t0 + h))
        // A rise of two is a charge Robot didn't see: a new run, and the card may come back.
        val charged = rows + Reading(t0 + 7 * h, 22, false)
        assertEquals(t0 + 7 * h, BatteryHours.dischargeStart(charged))
    }

    // lows-sweep-dev14 (review-fix-battery-hours Low 1): a pause the voice side never applied doesn't silence the wake word days later.
    @Test fun aPauseOlderThanTheRecordIsDropped() {
        val now = 1_800_000_000_000L
        assertTrue(BatteryHours.pauseFresh(now - 3_600_000L, now))
        assertFalse(BatteryHours.pauseFresh(now - BatteryHours.KEEP_MS - 1, now))
        assertFalse(BatteryHours.pauseFresh(0L, now))
        assertFalse(BatteryHours.pauseFresh(null, now))
    }

    // lows-sweep-dev14-b (review Low): a pause time in the future (the clock set back) is stale too; the file's reading drops it.
    @Test fun aPauseSetInTheFutureOrUnreadableIsDropped() {
        val now = t0
        assertFalse(BatteryHours.pauseFresh(now + 60_000L, now))
        assertEquals(18, BatteryHours.pauseLevel("""{"percent":18,"at":${now - h}}""", now))
        assertNull(BatteryHours.pauseLevel("""{"percent":18,"at":${now + h}}""", now))
        assertNull(BatteryHours.pauseLevel("""{"percent":18,"at":${now - BatteryHours.KEEP_MS - 1}}""", now))
        assertNull(BatteryHours.pauseLevel("""{"percent":180,"at":${now - h}}""", now))
        assertNull(BatteryHours.pauseLevel("{", now))
        assertNull(BatteryHours.pauseLevel(null, now))
    }

    // review-lows-sweep-dev14 call 1, the feat review's case: unplugged just before a fall, a point each 30 minutes. Timed from
    // unplug it read ~21 h at 77 %; fall to fall it's the true 38.5 h, and the first answer waits for one more point.
    @Test fun theRateRunsFromFallToFallNotFromUnplug() {
        val m = 60_000L
        val rows = listOf(Reading(t0 - h, 80, true), Reading(t0, 80, false), Reading(t0 + 3 * m, 79, false), Reading(t0 + 33 * m, 78, false),
            Reading(t0 + 63 * m, 77, false))
        assertEquals(Estimate.TooLittle, BatteryHours.estimate(rows.take(4), 78, false, false, null, t0 + 40 * m))
        assertEquals(Estimate.Left(77 * 30), BatteryHours.estimate(rows, 77, false, false, null, t0 + 65 * m))
    }

    // review-lows-sweep-dev14 Low: one-point rises in a row off the charger add up to a charge Robot didn't see: a new run.
    @Test fun onePointRisesInARowStartANewRun() {
        val rows = listOf(Reading(t0, 25, true)) + (1..5).map { Reading(t0 + it * h, 25 - it, false) } +
            (1..3).map { Reading(t0 + (5 + it) * h, 20 + it, false) }
        assertEquals(t0 + 7 * h, BatteryHours.dischargeStart(rows))
    }
}
