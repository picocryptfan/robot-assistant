// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.Read
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.link.requests.EtaTell
import app.heyrobot.core.link.requests.EventFields
import app.heyrobot.core.link.requests.FbAsk
import app.heyrobot.core.link.requests.FbReply
import app.heyrobot.core.link.requests.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

/**
 * robot-to-robot-plan.md §4.3 (job L7): what you ask another Robot, read from words by code, in English and Québec French: a
 * free/busy window (a day, a part of it, a week, one time; never before now, never more than 14 days) and a plan's 1 to 3 times
 * and title. Words it can't place give a question back, never a guess.
 */
class LinkAskTest {
    /** Wednesday 21 Oct 2026, 10:00 in Halifax. */
    private val now = ZonedDateTime.parse("2026-10-21T10:00:00-03:00[America/Halifax]")
    private fun t(s: String) = ZonedDateTime.parse(s).toEpochSecond()

    private fun window(w: String, lang: Lang = Lang.EN): FbAsk = (LinkAsk.window(w, now, lang) as Read.Ok).value
    private fun why(r: Read<*>) = (r as Read.Unreadable).why.en()

    @Test fun windowsInEnglish() {
        assertEquals(FbAsk(t("2026-10-23T17:00:00-03:00"), t("2026-10-23T23:00:00-03:00")), window("Friday evening"))
        assertEquals(FbAsk(t("2026-10-22T00:00:00-03:00"), t("2026-10-23T00:00:00-03:00")), window("tomorrow"))
        assertEquals(FbAsk(t("2026-10-22T06:00:00-03:00"), t("2026-10-22T12:00:00-03:00")), window("tomorrow morning"))
        assertEquals(FbAsk(t("2026-10-21T17:00:00-03:00"), t("2026-10-21T23:00:00-03:00")), window("tonight"))
        assertEquals(FbAsk(t("2026-10-21T12:00:00-03:00"), t("2026-10-21T17:00:00-03:00")), window("this afternoon"))
        // Today: from now, not from midnight.
        assertEquals(FbAsk(t("2026-10-21T10:00:00-03:00"), t("2026-10-22T00:00:00-03:00")), window("today"))
        assertEquals(FbAsk(t("2026-10-26T00:00:00-03:00"), t("2026-11-02T00:00:00-04:00")), window("next week"))
        assertEquals(FbAsk(t("2026-10-24T00:00:00-03:00"), t("2026-10-26T00:00:00-03:00")), window("this weekend"))
        // One time: that hour.
        val one = window("Friday at 7pm")
        assertEquals(t("2026-10-23T19:00:00-03:00"), one.from)
        assertEquals(3_600L, one.to - one.from)
    }

    @Test fun windowsInQuebecFrench() {
        assertEquals(window("Friday evening"), window("vendredi soir", Lang.FR))
        assertEquals(window("tomorrow"), window("demain", Lang.FR))
        assertEquals(window("tonight"), window("ce soir", Lang.FR))
        assertEquals(window("tomorrow morning"), window("demain matin", Lang.FR))
        assertEquals(window("next week"), window("la semaine prochaine", Lang.FR))
    }

    @Test fun windowsNeverGuess() {
        assertEquals(LinkStrings.askWhen().en(), why(LinkAsk.window("", now, Lang.EN)))
        assertEquals(LinkStrings.askWhen().en(), why(LinkAsk.window("whenever it suits", now, Lang.EN)))
        assertEquals(LinkStrings.whenPassed().en(), why(LinkAsk.window("yesterday", now, Lang.EN)))
        assertEquals(LinkStrings.whenPassed().en(), why(LinkAsk.window("this morning", now.withHour(13), Lang.EN)))
        // At most 14 days.
        val far = window("the week after next")
        assertTrue(far.to - far.from <= 14 * 86_400L)
    }

    @Test fun plans() {
        val p = (LinkAsk.plan("dinner Friday at 7pm or Saturday at 6pm", now, Lang.EN, 60) as Read.Ok).value
        assertEquals(EventFields("dinner", listOf(t("2026-10-23T19:00:00-03:00"), t("2026-10-24T18:00:00-03:00")), 60), p)
        val fr = (LinkAsk.plan("un souper vendredi à 19 h ou samedi à 18 h", now, Lang.FR, 90) as Read.Ok).value
        assertEquals(listOf(t("2026-10-23T19:00:00-03:00"), t("2026-10-24T18:00:00-03:00")), fr.times)
        assertEquals("souper", fr.title)
        assertEquals(90L, fr.minutes)
        // A range said sets the length.
        assertEquals(120L, (LinkAsk.plan("hockey Saturday from 7pm to 9pm", now, Lang.EN, 60) as Read.Ok).value.minutes)
        // No title: "Plan".
        assertEquals(LinkStrings.planTitle().en(), (LinkAsk.plan("Friday at 7pm", now, Lang.EN, 60) as Read.Ok).value.title)
    }

    @Test fun plansNeverGuess() {
        assertEquals(LinkStrings.planTimes().en(), why(LinkAsk.plan("dinner on Friday", now, Lang.EN, 60)))
        assertEquals(LinkStrings.planTimes().en(), why(LinkAsk.plan("", now, Lang.EN, 60)))
        assertEquals(LinkStrings.planTooMany().en(), why(LinkAsk.plan("lunch Monday at noon or Tuesday at noon or Wednesday at noon or Thursday at noon", now.plusDays(2), Lang.EN, 60)))
        assertEquals(LinkStrings.whenPassed().en(), why(LinkAsk.plan("coffee today at 8am", now, Lang.EN, 60)))
    }

    /** The window asked at [at] for [w], and the busy blocks Sam's Robot sends back for [busy] (CalendarHandlers.reply). */
    private fun asked(w: String, at: String, busy: List<Span>, lang: Lang = Lang.EN): Pair<FbAsk?, List<Span>?> {
        val ask = (LinkAsk.window(w, ZonedDateTime.parse(at), lang) as? Read.Ok)?.value ?: return null to null
        val blocks = FreeBusy.blocks(ask.from, ask.to, busy)
        assertTrue("blocksOk $w", FbReply.blocksOk(ask.from, ask.to, blocks))
        return ask to blocks
    }

    // m23u-1: LinkAsk.clip starts the window at now's minute, and FreeBusy.blocks steps 30 minutes from the window's start,
    // so at 2:07 a 4:00 to 4:30 meeting is sent as busy 3:37 to 4:37. Fails on the base: from is 14:07, the block 15:37-16:37.
    @Test fun freeTodayAtSevenPastTwoShowsTheMeetingOnTheHalfHour() {
        val at = "2026-10-21T14:07:00-03:00[America/Halifax]"
        val meeting = listOf(Span(t("2026-10-21T16:00:00-03:00"), t("2026-10-21T16:30:00-03:00")))
        val today = FbAsk(t("2026-10-21T14:00:00-03:00"), t("2026-10-22T00:00:00-03:00"))
        assertEquals(today to meeting, asked("today", at, meeting))
        assertEquals(today to meeting, asked("aujourd'hui", at, meeting, Lang.FR))
        val afternoon = FbAsk(t("2026-10-21T14:00:00-03:00"), t("2026-10-21T17:00:00-03:00"))
        assertEquals(afternoon to meeting, asked("this afternoon", at, meeting))
        assertEquals(afternoon to meeting, asked("cet après-midi", at, meeting, Lang.FR))
    }

    // m23u-1, other minutes: seconds before the half hour floor to the half hour past; tonight at 6:45 starts at 6:30. Fails
    // on the base: 14:59 gives busy 2:59 to 3:29 for a 3:00 to 3:10 call, 18:45 gives 6:45 to 8:15 for a 7:00 to 8:00 supper.
    @Test fun freeLaterInTheHourStartsOnTheHalfHourPast() {
        val call = listOf(Span(t("2026-10-21T15:00:00-03:00"), t("2026-10-21T15:10:00-03:00")))
        assertEquals(FbAsk(t("2026-10-21T14:30:00-03:00"), t("2026-10-22T00:00:00-03:00")) to
            listOf(Span(t("2026-10-21T15:00:00-03:00"), t("2026-10-21T15:30:00-03:00"))), asked("today", "2026-10-21T14:59:40-03:00[America/Halifax]", call))
        val supper = listOf(Span(t("2026-10-21T19:00:00-03:00"), t("2026-10-21T20:00:00-03:00")))
        val tonight = FbAsk(t("2026-10-21T18:30:00-03:00"), t("2026-10-21T23:00:00-03:00"))
        assertEquals(tonight to supper, asked("tonight", "2026-10-21T18:45:00-03:00[America/Halifax]", supper))
        assertEquals(tonight to supper, asked("ce soir", "2026-10-21T18:45:00-03:00[America/Halifax]", supper, Lang.FR))
    }

    // fix-tonight-late: "tonight" said at 23:14 asks for the rest of the night, to midnight. Fails on the base ("That time
    // has passed"); found when PanelLinkAskAnswerTest failed in suites run after 23:00 Atlantic.
    @Test fun tonightAfterElevenIsTheRestOfTheNight() {
        val late = ZonedDateTime.parse("2026-10-21T23:14:00-03:00[America/Halifax]")
        val rest = FbAsk(t("2026-10-21T23:00:00-03:00"), t("2026-10-22T00:00:00-03:00"))
        for ((w, lang) in listOf("tonight" to Lang.EN, "ce soir" to Lang.FR, "cette nuit" to Lang.FR))
            assertEquals(w, rest, (LinkAsk.window(w, late, lang) as? Read.Ok)?.value)
        val before = ZonedDateTime.parse("2026-10-21T22:59:00-03:00[America/Halifax]")
        assertEquals(FbAsk(t("2026-10-21T22:30:00-03:00"), t("2026-10-21T23:00:00-03:00")), (LinkAsk.window("tonight", before, Lang.EN) as? Read.Ok)?.value)
    }

    // m23u-1 in a half-hour zone (Newfoundland, -2:30) and a quarter-hour one (Kathmandu, +5:45): the window starts on the
    // local half hour, as the clock there reads. Fails on the base (from 14:07); Kathmandu also fails a fix that floors
    // epoch seconds to 1800 (13:45 there, busy 3:45 to 4:45).
    @Test fun freeTodayStartsOnTheLocalHalfHourInOtherZones() {
        for (off in listOf("-02:30", "+05:45")) {
            val meeting = listOf(Span(t("2026-10-21T16:00:00$off"), t("2026-10-21T16:30:00$off")))
            assertEquals(off, FbAsk(t("2026-10-21T14:00:00$off"), t("2026-10-22T00:00:00$off")) to meeting,
                asked("today", "2026-10-21T14:07:00$off[${if (off == "-02:30") "America/St_Johns" else "Asia/Kathmandu"}]", meeting))
        }
    }

    // m23u-1 guards (pass on the base; the fix must keep them): on the half hour itself, and a later day from its midnight.
    @Test fun freeOnTheHalfHourOrTomorrowIsUnchanged() {
        val meeting = listOf(Span(t("2026-10-22T16:00:00-03:00"), t("2026-10-22T16:30:00-03:00")))
        assertEquals(FbAsk(t("2026-10-21T14:30:00-03:00"), t("2026-10-22T00:00:00-03:00")) to emptyList<Span>(),
            asked("today", "2026-10-21T14:30:00-03:00[America/Halifax]", meeting))
        assertEquals(FbAsk(t("2026-10-22T00:00:00-03:00"), t("2026-10-23T00:00:00-03:00")) to meeting,
            asked("tomorrow", "2026-10-21T14:07:00-03:00[America/Halifax]", meeting))
    }

    // fix-cr-14-rem-12-b B1: an asked time off :00 or :30 starts the window on its half hour, as now does, so with a 3:00 to
    // 4:00 meeting "Is Sam free at 3:15?" reads busy 3:00 to 4:00, the reply ending when the meeting does. Fails on the base:
    // from is the asked minute (15:15), and the 30-minute blocks from it read busy 3:15 to 4:15.
    @Test fun freeAtAQuarterPastShowsTheMeetingUntilItEnds() {
        val at = "2026-10-21T14:07:00-03:00[America/Halifax]"
        val meeting = listOf(Span(t("2026-10-21T15:00:00-03:00"), t("2026-10-21T16:00:00-03:00")))
        for ((w, lang) in listOf("at 3:15 pm" to Lang.EN, "à 15 h 15" to Lang.FR)) {
            val (ask, busy) = asked(w, at, meeting, lang)
            assertEquals(w, t("2026-10-21T15:00:00-03:00") to meeting, ask?.from to busy)
        }
    }

    // B1 at 3:40: the window starts at 3:30, and the meeting reads busy 3:30 to 4:00, ending when it does. Fails on the base:
    // from is 15:40, and the blocks read busy 3:40 to 4:10.
    @Test fun freeAtTwentyToFourShowsTheMeetingUntilItEnds() {
        val at = "2026-10-21T14:07:00-03:00[America/Halifax]"
        val meeting = listOf(Span(t("2026-10-21T15:00:00-03:00"), t("2026-10-21T16:00:00-03:00")))
        for ((w, lang) in listOf("at 3:40 pm" to Lang.EN, "à 15 h 40" to Lang.FR)) {
            val (ask, busy) = asked(w, at, meeting, lang)
            assertEquals(w, t("2026-10-21T15:30:00-03:00") to listOf(Span(t("2026-10-21T15:30:00-03:00"), t("2026-10-21T16:00:00-03:00"))), ask?.from to busy)
        }
    }

    // B1 guards (pass on the base; the fix must keep them): "Is Sam free today?" at 2:07 still reads the 4:00 to 4:30 meeting
    // as it is, and an asked time on :00 or :30 reads as now, its hour from that time.
    @Test fun freeAtTheHourOrHalfHourIsUnchanged() {
        val at = "2026-10-21T14:07:00-03:00[America/Halifax]"
        val later = listOf(Span(t("2026-10-21T16:00:00-03:00"), t("2026-10-21T16:30:00-03:00")))
        assertEquals(FbAsk(t("2026-10-21T14:00:00-03:00"), t("2026-10-22T00:00:00-03:00")) to later, asked("today", at, later))
        assertEquals(FbAsk(t("2026-10-21T14:00:00-03:00"), t("2026-10-22T00:00:00-03:00")) to later, asked("aujourd'hui", at, later, Lang.FR))
        val meeting = listOf(Span(t("2026-10-21T15:00:00-03:00"), t("2026-10-21T16:00:00-03:00")))
        for ((w, lang) in listOf("at 3 pm" to Lang.EN, "à 15 h" to Lang.FR))
            assertEquals(w, FbAsk(t("2026-10-21T15:00:00-03:00"), t("2026-10-21T16:00:00-03:00")) to meeting, asked(w, at, meeting, lang))
        for ((w, lang) in listOf("at 3:30 pm" to Lang.EN, "à 15 h 30" to Lang.FR))
            assertEquals(w, FbAsk(t("2026-10-21T15:30:00-03:00"), t("2026-10-21T16:30:00-03:00")) to
                listOf(Span(t("2026-10-21T15:30:00-03:00"), t("2026-10-21T16:00:00-03:00"))), asked(w, at, meeting, lang))
    }

    @Test fun askKindsAreReadLeniently() {
        assertEquals(LinkAskKind.FREE_BUSY, LinkAskKind.of("free_busy"))
        assertEquals(LinkAskKind.FREE_BUSY, LinkAskKind.of("Availability"))
        assertEquals(LinkAskKind.PLAN, LinkAskKind.of("event"))
        assertEquals(LinkAskKind.CANCEL_PLAN, LinkAskKind.of("cancel"))
        assertEquals(null, LinkAskKind.of("lasagna recipe"))
    }

    // fix-cr-14c-link (c14c-A1): an ETA's cue sits next to its amount ("10 minutes away", "be home in 20 minutes"); a cue read
    // anywhere ("back in", "away", "from", « je suis à », « j'arrive ») beside the first amount anywhere made plain words an ETA.
    @Test fun aCueAndAnAmountApartAreNoEta() {
        // Each is Ok on 4a1a9d979: the cue and the amount are apart, or the cue belongs to another verb ("call her back in").
        val apart = listOf("I'll call her back in 10 minutes", "I'm going away for 2 hours", "I'm leaving from work in 10 minutes",
            "I'll be away from my phone for 20 minutes", "I'm back from the gym, I'll call in 10 minutes",
            "je suis à l'épicerie pour 20 minutes", "j'arrive pas à trouver mes clés depuis 10 minutes")
        assertEquals(emptyList<String>(), apart.filter { LinkAsk.eta(it) is Read.Ok })
        for (w in apart) assertEquals(w, LinkStrings.etaHow().en(), why(LinkAsk.eta(w)))
        // No cue at all: Unreadable on 4a1a9d979 too; « dans N minutes » or "in N minutes" alone must not make one.
        for (w in listOf("je te rappelle dans 10 minutes", "je pars de la maison dans 10 minutes", "I'll call her in 10 minutes"))
            assertEquals(w, LinkStrings.etaHow().en(), why(LinkAsk.eta(w)))
    }

    // fix-cr-14c-link: the forms an ETA is said in stay ETAs, cue first ("on my way, 10 minutes") or after ("10 minutes away").
    @Test fun aCueBesideItsAmountStaysAnEta() {
        val etas = linkedMapOf("I'm 10 minutes away" to EtaTell(10), "I'll be home in 20 minutes" to EtaTell(20),
            "I'll be back in 10 minutes" to EtaTell(10), "we'll be there in half an hour" to EtaTell(30),
            "I'm 5 minutes from work" to EtaTell(5, "work"), "I'm about 20 minutes from home" to EtaTell(20, "home"),
            "I'm on my way, 10 minutes" to EtaTell(10), "j'arrive dans 10 minutes" to EtaTell(10), "je suis à 5 minutes" to EtaTell(5),
            "on arrive dans cinq minutes" to EtaTell(5), "je serai là dans 10 minutes" to EtaTell(10))
        for ((w, e) in etas) assertEquals(w, e, (LinkAsk.eta(w) as? Read.Ok)?.value)
    }

    // polish-r2r-6 (P-6.2): the amounts people say most read as the minutes said. Fails on the base: amount() (LinkAsk.kt:189)
    // needs a minutes or hours word (no bare 10 after "there in" or « là dans »); "out", « vais être là » and « j'suis » are no
    // cues (CUE_BEFORE :173, CUE_AFTER :174); HOURS (:164) finds "an hour" inside "a quarter of an hour" (60), reads "and a" as
    // +1 (61) and « et quart » not at all; « quart d'heure » has no amount.
    @Test fun theEtasPeopleSayMostReadTheMinutesSaid() {
        val etas = linkedMapOf("I'll be there in 10" to 10L, "I'm 10 minutes out" to 10L, "im 10 min out" to 10L,
            "I'm about a quarter of an hour away" to 15L, "I'm three quarters of an hour away" to 45L, "I'm an hour and a quarter away" to 75L,
            "je vais être là dans 10 minutes" to 10L, "je vais être là dans un quart d'heure" to 15L, "j'suis là dans 10" to 10L,
            "je suis à un quart d'heure" to 15L, "j'suis à 10 minutes" to 10L, "je suis à une heure et quart" to 75L,
            "je suis à trois quarts d'heure" to 45L)
        assertEquals(etas.map { "${it.key} -> ${it.value}" }, etas.keys.map { "$it -> ${(LinkAsk.eta(it) as? Read.Ok)?.value?.minutes}" })
    }

    // polish-r2r-6 (P-6.2), what stays: a clock time, an absence, a call back or no amount is no ETA. Passes on the base; a fix
    // that reads any bare number or "out" alone fails it.
    @Test fun aClockTimeAnAbsenceOrACallBackIsNoEta() {
        for (w in listOf("I'll be there at 10", "I'm out for 20 minutes", "I'm out", "I'm late", "I'll call you in 10", "je te rappelle dans 10",
            "on se voit à 10", "je vais être là à 10 h")) assertEquals(w, LinkStrings.etaHow().en(), why(LinkAsk.eta(w)))
    }
}
