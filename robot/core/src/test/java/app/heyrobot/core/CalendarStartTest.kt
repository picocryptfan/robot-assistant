package app.heyrobot.core

import app.heyrobot.core.i18n.InfoStrings
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.ToolStrings
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

// fix-calendar-start-143 (1.4.2, 14 Nov 2026): "every second Friday starting yesterday" was refused as "Couldn't understand the
// request. that time has passed", and "starting the thirteenth" became Fri Nov 19 2027. Neutral titles only.
class CalendarStartTest {
    private val zone = ZoneId.of("America/Halifax")
    private val now = ZonedDateTime.of(2026, 11, 14, 18, 26, 0, 0, zone) // Saturday
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)
    private val nov13 = LocalDate.of(2026, 11, 13)
    private val fortnightly = "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=FR"

    private fun ok(text: String, lang: Lang = Lang.EN): Repeating {
        val r = RepeatWords.plan(text, null, now, 60, lang)
        assertTrue("$text: $r", r is Read.Ok)
        return (r as Read.Ok).value
    }

    private fun refused(text: String, lang: Lang = Lang.EN): Read.Unreadable {
        val r = RepeatWords.eventTimes(Action.AddEvent("Test report", text), now, 60, lang)
        assertTrue("$text: $r", r is Read.Unreadable)
        return r as Read.Unreadable
    }

    private fun at9(lang: Lang) = if (lang == Lang.FR) " à 9 h" else " at 9"

    // fix-calendar-143-rc2 (CAL-1, the main session's default, 14 Nov): with no time said it asks for one; with one, the 13th at it.
    private fun startsNov13(text: String, lang: Lang = Lang.EN) {
        val asked = refused(text, lang)
        assertEquals(text, ToolStrings.repeatAskTime().en(), asked.detail)
        assertEquals(text, ActionStatus.INVALID, RepeatWords.status(asked))
        val r = ok(text + at9(lang), lang)
        assertEquals(text, nov13.atTime(9, 0).atZone(zone), r.span.start)
        assertEquals(text, fortnightly, r.repeat.rrule())
        assertTrue(text, !r.span.allDay)
    }

    @Test fun aSeriesWithNoTimeAsksUnlessAllDayOrMonthly() {
        assertEquals(ToolStrings.repeatAskTime().en(), refused("every Friday").detail)
        assertEquals(ToolStrings.repeatAskTime().en(), refused("tous les jours", Lang.FR).detail)
        assertTrue(ok("every second Friday starting the 13th all day").span.allDay)
        assertTrue(ok("un vendredi sur deux à partir du 13, toute la journée", Lang.FR).span.allDay)
        assertTrue(ok("the 1st of every month").span.allDay) // rent, a birthday: a whole day
        assertTrue(ok("every year on March 8").span.allDay)
    }

    // fix-calendar-143-rc2 (cal-143-09): a start said as today keeps today even when its time has gone.
    @Test fun aStartSaidTodayAtAGoneTimeIsToday() {
        assertEquals(now.toLocalDate().atTime(9, 0).atZone(zone), ok("every other Saturday starting today at 9").span.start)
        assertEquals(LocalDate.of(2026, 11, 21), ok("every Saturday at 9").span.start.toLocalDate()) // no start said: the next one
    }

    @Test fun theUsersFirstTurnStartsYesterday() {
        startsNov13("every second Friday starting yesterday")
        startsNov13("every second Friday starting last Friday")
        startsNov13("un vendredi sur deux à partir de vendredi dernier", Lang.FR)
        startsNov13("un vendredi sur deux à partir d'hier", Lang.FR)
    }

    @Test fun theUsersSecondTurnStartsThisMonthsThirteenth() {
        startsNov13("starting the thirteenth, then every second Friday after that")
        startsNov13("every second Friday starting the 13th")
        startsNov13("every second Friday starting November 13") // the model's words: never Nov 2027
        startsNov13("à partir du treize, puis un vendredi sur deux", Lang.FR)
        startsNov13("un vendredi sur deux à partir du 13", Lang.FR)
        startsNov13("un vendredi sur deux commençant le 13", Lang.FR)
    }

    @Test fun todayIsTheFirstDayOnIt() {
        assertEquals(LocalDate.of(2026, 11, 20), ok("every other Friday starting today at 9").span.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 4), ok("every other Friday starting the 4th at 9").span.start.toLocalDate()) // Nov 4 is a Wednesday
    }

    // fix-143-rc1 (review-143-rc1 M1), fix-calendar-143-rc2-b (call 1): a past start goes back at most one repeat; beyond, the next such date.
    @Test fun aStartTwoWeeksOrMonthsBackIsTheNextOne() {
        fun start(text: String, lang: Lang = Lang.EN) = ok(text + at9(lang), lang).span.start.toLocalDate()
        assertEquals(LocalDate.of(2026, 12, 1), start("every Tuesday starting the 1st"))
        assertEquals(LocalDate.of(2026, 12, 4), start("every Friday starting the 1st")) // never Fri Nov 6
        assertEquals(LocalDate.of(2026, 12, 6), start("every Sunday starting the 1st")) // Sun Nov 1 is 13 days back
        assertEquals(LocalDate.of(2026, 11, 6), start("un vendredi sur deux à partir du 1", Lang.FR)) // call 1: Nov 1 is within 14 days back
        assertEquals(LocalDate.of(2027, 6, 7), start("every Monday starting June 1")) // never Jun 2026
        assertEquals(LocalDate.of(2027, 6, 1), start("every Tuesday starting June 1"))
        assertEquals(LocalDate.of(2027, 6, 1), start("tous les mardis à partir du 1 juin", Lang.FR))
        assertEquals(LocalDate.of(2026, 11, 9), start("every Monday starting November 9")) // 5 days back still holds
        assertEquals(LocalDate.of(2026, 11, 9), start("every Monday starting the 9th"))
    }

    // fix-calendar-143-rc2-b (the main session's calls 1 and 2): cal-143-10 starts Nov 1; a day this month lacks is asked, never moved a month on.
    @Test fun aStartOneRepeatBackIsKeptAndAMissingDayIsAsked() {
        assertEquals(LocalDate.of(2026, 11, 1), ok("every second Sunday starting the first at 7 pm").span.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 6), ok("every Sunday starting the first at 7 pm").span.start.toLocalDate())
        assertEquals(ToolStrings.repeatNoSuchDay("day" to "31").en(), refused("every Monday starting the thirty-first at 9").detail)
        assertEquals(ToolStrings.repeatNoSuchDay("day" to "31").en(), refused("tous les lundis à partir du trente et un à 9 h", Lang.FR).detail)
    }

    // review-143-rc2 Low 5: "every day starting the 29th" said on 31 Jan 2027 was "This month has no day 29", which is false
    // (February has none, January has). This month's 29th has passed, so the reply names the next one.
    @Test fun aDayThisMonthHasIsNeverSaidMissing() {
        val jan31 = ZonedDateTime.of(2027, 1, 31, 18, 26, 0, 0, zone) // Sunday
        for ((heard, lang) in listOf("Add every day starting the 29th at 9: Robot test" to Lang.EN, "Ajoute tous les jours à partir du 29 à 9 h : Robot test" to Lang.FR)) {
            val c = EventDictation.direct(heard, jan31, lang)
            assertEquals(heard, ToolName.ADD_EVENT.id, c?.name)
            val r = RepeatWords.eventTimes(Action.AddEvent("Robot test", c!!.args["when"] as String), jan31, 60, lang)
            assertTrue("$heard: $r", r is Read.Ok)
            val t = (r as Read.Ok).value
            assertEquals(heard, LocalDate.of(2027, 1, 29).atTime(9, 0).atZone(zone), t.span.start)
            if (lang == Lang.EN) assertEquals("Fri Jan 29 has passed; the next is Mon Feb 1.", t.moved!!.en())
            else assertTrue(t.moved!!.render(fr), t.moved!!.render(fr).startsWith("Le vendredi 29 janvier est passé\u202F; le prochain est le lundi 1"))
        }
        // A day this month doesn't have is still asked, as before.
        val feb15 = ZonedDateTime.of(2027, 2, 15, 10, 0, 0, 0, zone)
        val asked = RepeatWords.eventTimes(Action.AddEvent("Robot test", "every Monday starting the 30th at 9"), feb15, 60, Lang.EN)
        assertEquals(ToolStrings.repeatNoSuchDay("day" to "30").en(), (asked as Read.Unreadable).detail)
    }

    @Test fun aStartOffTheRepeatsDaysIsSaidNotMoved() {
        val r = ok("every Friday starting the 14th at 9")
        assertEquals(LocalDate.of(2026, 11, 20), r.span.start.toLocalDate())
        assertEquals("Sat Nov 14 isn't one of its days, so it starts on Fri Nov 20.", r.moved!!.en())
        assertEquals("Le samedi 14 novembre n’est pas un de ses jours, alors il commence le vendredi 20 novembre.", ok("chaque vendredi à partir du 14 à 9 h", Lang.FR).moved!!.render(fr))
        // fix-calendar-143-rc2-c (call 5): Fri Nov 13 at 9 has passed, so the note now names the next one (was null: no move).
        assertEquals("Fri Nov 13 has passed; the next is Fri Nov 27.", ok("every second Friday starting the 13th at 9").moved!!.en())
    }

    // fix-calendar-143-rc2-c (the main session's call 5): a first date already passed names the next one; one still to come doesn't.
    @Test fun aFirstDateGoneNamesTheNextOne() {
        assertEquals("Thu Nov 12 has passed; the next is Thu Nov 19.", ok("every Thursday starting the 12th at 9").moved!!.en())
        assertEquals("Sun Nov 1 has passed; the next is Sun Nov 15.", ok("every second Sunday starting the first at 7 pm").moved!!.en())
        assertEquals("Tue Nov 10 has passed; the next is Thu Dec 10.", ok("every month on the 10th starting the 10th at 9").moved!!.en())
        assertEquals("Sat Nov 14 has passed; the next is Sun Nov 15.", ok("every day starting today at 9").moved!!.en())
        assertEquals(null, ok("every Saturday starting today at 8 pm").moved)
        assertEquals(null, ok("every Friday at 9").moved)
        assertEquals("Le jeudi 12 novembre est passé\u202F; le prochain est le jeudi 19 novembre.", ok("chaque jeudi à partir du 12 à 9 h", Lang.FR).moved!!.render(fr))
        assertEquals("Le samedi 14 novembre est passé\u202F; le prochain est le dimanche 15 novembre.", ok("tous les jours à partir du 14 à 9 h", Lang.FR).moved!!.render(fr))
        assertEquals(null, ok("tous les samedis à partir du 14 à 20 h", Lang.FR).moved)
        // Robot's reply names it too, from the clock when the event is added.
        val r = ok("every second Sunday starting the first at 7 pm")
        val plan = EventPlan(start = r.span.start, end = r.span.end!!, allDay = false, calendarId = 1L, calendarName = "Home",
            currentYear = 2026, alertAt = null, repeat = r.repeat)
        val said = EventText.added("Book club", plan, false, now).en()
        assertTrue(said, said.endsWith(" Sun Nov 1 has passed; the next is Sun Nov 15."))
        assertTrue(!EventText.added("Book club", plan, false, now.minusDays(14)).en().contains("has passed"))
    }

    // fix-calendar-fr-start (1.4.3 rc2, fix-calendar-143-rc2-c's finding): « tous les jours à partir d'aujourd'hui à 9 h » was
    // "Say the date like…": a start said in words reads in French as in English. It's 18:26, so 9 h today has passed.
    @Test fun aStartSaidInWordsReadsInFrench() {
        val today9 = now.toLocalDate().atTime(9, 0).atZone(zone)
        val tomorrow9 = today9.plusDays(1)
        val monday9 = LocalDate.of(2026, 11, 16).atTime(9, 0).atZone(zone)
        val gone = "Le samedi 14 novembre est passé\u202F; le prochain est le dimanche 15 novembre."
        for ((w, start) in listOf(
            "tous les jours à partir d'aujourd'hui à 9 h" to today9, "tous les jours à partir d’aujourd’hui à 9 h" to today9,
            "tous les jours dès aujourd'hui à 9 h" to today9, "tous les jours à compter d'aujourd'hui à 9 h" to today9,
            "tous les jours à 9 h à partir d'aujourd'hui" to today9,
            "tous les jours à partir de demain à 9 h" to tomorrow9, "tous les jours dès demain à 9 h" to tomorrow9,
            "tous les jours à compter de demain à 9 h" to tomorrow9,
            "tous les jours à partir de lundi à 9 h" to monday9, "chaque lundi à partir de lundi à 9 h" to monday9,
            "tous les jours dès lundi à 9 h" to monday9)) {
            val r = ok(w, Lang.FR)
            assertEquals(w, start, r.span.start)
            assertEquals(w, if (start == today9) gone else null, r.moved?.render(fr))
        }
        // The English side reads the same.
        for ((w, start) in listOf("every day starting today at 9" to today9, "every day from today at 9" to today9,
            "every day starting tomorrow at 9" to tomorrow9, "every day from tomorrow at 9" to tomorrow9,
            "every day starting Monday at 9" to monday9, "every day from Monday at 9" to monday9, "every Monday starting Monday at 9" to monday9)) {
            assertEquals(w, start, ok(w).span.start)
        }
        // A one-off said with a start reads as its day.
        for ((w, lang) in listOf("à partir de demain à 9 h" to Lang.FR, "dès demain à 9 h" to Lang.FR, "starting tomorrow at 9" to Lang.EN)) {
            val r = RepeatWords.eventTimes(Action.AddEvent("Test report", w), now, 60, lang)
            assertTrue("$w: $r", r is Read.Ok)
            assertEquals(w, tomorrow9, (r as Read.Ok).value.span.start)
            assertEquals(w, null, r.value.repeat)
        }
    }

    // The same from your side: what you say, then the card's start and Robot's reply.
    @Test fun youAskForADailySeriesFromTodayInFrench() {
        for (heard in listOf("Ajoute tous les jours à partir d'aujourd'hui à 9 h : Robot test", "tous les jours dès aujourd'hui à 9 h : Robot test")) {
            val c = EventDictation.direct(heard, now, Lang.FR)
            assertEquals(heard, ToolName.ADD_EVENT.id, c?.name)
            assertEquals(heard, "Robot test", c!!.args["title"])
            val r = RepeatWords.eventTimes(Action.AddEvent("Robot test", c.args["when"] as String), now, 60, Lang.FR)
            assertTrue("$heard: $r", r is Read.Ok)
            val t = (r as Read.Ok).value
            assertEquals(heard, now.toLocalDate().atTime(9, 0).atZone(zone), t.span.start)
            assertEquals(heard, Repeat.Freq.DAILY, t.repeat!!.freq)
            assertEquals(heard, "Le samedi 14 novembre est passé\u202F; le prochain est le dimanche 15 novembre.", t.moved!!.render(fr))
            val plan = EventPlan(start = t.span.start, end = t.span.end!!, allDay = false, calendarId = 1L, calendarName = "Maison",
                currentYear = 2026, alertAt = null, repeat = t.repeat)
            val said = EventText.added("Robot test", plan, false, now).render(fr)
            assertTrue(said, said.endsWith(" Le samedi 14 novembre est passé\u202F; le prochain est le dimanche 15 novembre."))
        }
    }

    @Test fun aOneOffYesterdayIsRobotsOwnSentence() {
        val r = refused("yesterday")
        assertEquals("That time has passed.", r.detail)
        assertEquals("Ce moment est déjà passé.", r.why.render(fr))
        assertEquals(ActionStatus.FAILED, RepeatWords.status(r))
        val o = Outcome(ToolName.ADD_EVENT, RepeatWords.status(r), r.detail, asked = true)
        assertTrue(ActionOutcome.settles(listOf(o)))
        assertEquals("That time has passed.", ActionOutcome.line(o))
        // fix-calendar-143-rc2 (review-143-rc1 item 6): the app offers the next such day on a card instead (ToolExecutor.prepareEvent);
        // the line above stays for a day Robot doesn't move.
        val a = Action.AddEvent("Test report", "yesterday")
        val y = EventOffer.next(a, now, 60)!!
        assertEquals(now.toLocalDate(), y.start.toLocalDate())
        assertTrue(y.allDay)
        val t = EventOffer.next(Action.AddEvent("Lunch", "today at 9"), now, 60)!!
        assertEquals(now.toLocalDate().plusDays(1).atTime(9, 0).atZone(zone), t.start)
        assertEquals(t.start.plusMinutes(60), t.end)
        val f = EventOffer.next(Action.AddEvent("Lunch", "Friday this week at 9"), now, 60)!!
        assertEquals(LocalDate.of(2026, 11, 20), f.start.toLocalDate()) // a weekday gone: next week's
        assertEquals(null, EventOffer.next(Action.AddEvent("Lunch", "tomorrow at 9"), now, 60)) // not passed: nothing to offer
        val line = InfoStrings.timePassedOffer("when" to EventText.spanText(t.start, t.end!!, false, 2026))
        assertTrue(line.en(), line.en().startsWith("That time has passed. Add it for Sun Nov 15") && line.en().endsWith("?"))
        assertTrue(line.render(fr), line.render(fr).startsWith("Ce moment est déjà passé. L’ajouter pour dimanche 15 novembre") && line.render(fr).endsWith("\u202F?"))
    }

    @Test fun theCalendarAppCardSaysToSetTheRepeatThere() {
        val r = ok("every second Friday starting yesterday all day")
        val p = EventPlan(r.span.start, r.span.end!!, true, null, null, 2026, repeat = r.repeat)
        val card = Action.AddEvent("Test report", "every second Friday starting yesterday all day", plan = p).summary()
        assertEquals("Add **Test report** on Fri Nov 13 (all day) in your calendar app, then set it to repeat there (Every 2 weeks on Friday)", card.en())
        assertEquals("Ajouter **Test report** le vendredi 13 novembre (toute la journée) dans ton appli d’agenda, puis y régler la répétition (Toutes les 2 semaines le vendredi)",
            card.render(fr))
    }
}
