// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 1.1 (docs/pm/handoff-dated-reminders.md points 2 and 3): set_alarm runs only for a clock time your own words gave this
 * turn, and never for a day it won't ring on; that is offered as a dated reminder instead (core AlarmWords, TurnRunner).
 */
class AlarmWordsTest {
    private val zone = ZoneId.of("America/Halifax")
    /** Wednesday 21 October 2026, 17:45: Matt's report came 15 minutes before an 18:00 alarm. */
    private val now = ZonedDateTime.of(2026, 10, 21, 17, 45, 0, 0, zone)

    private fun heard(words: String, at: ZonedDateTime = now, lang: Lang = Lang.EN) = TurnWords.of(words, at, lang)

    private fun check(words: String, h: Int, m: Int = 0, at: ZonedDateTime = now, lang: Lang = Lang.EN) =
        AlarmWords.check(Action.SetAlarm(h, m), heard(words, at, lang))

    private val matt = "Remind me to turn off Netflix on the twentieth of November."

    @Test fun aTimeYouSaidRuns() {
        assertEquals(AlarmFit.Ok, check("Set an alarm for 7", 7))
        // "7" is either half of the day: the card says which.
        assertEquals(AlarmFit.Ok, check("Set an alarm for 7", 19))
        assertEquals(AlarmFit.Ok, check("wake me up at 6:30 am", 6, 30))
        assertEquals(AlarmFit.Ok, check("set an alarm for seven thirty", 7, 30))
        assertEquals(AlarmFit.Ok, check("Réveille-moi à 7 h", 7, lang = Lang.FR))
        assertEquals(AlarmFit.Ok, check("mets une alarme à sept heures", 7, lang = Lang.FR))
        assertEquals(AlarmFit.Ok, check("wake me up in 20 minutes", 18, 5))
        // The answer to "What time?".
        assertEquals(AlarmFit.Ok, check("7", 7))
        assertEquals(AlarmFit.Ok, check("7 am", 7))
    }

    @Test fun noTimeInYourWords() {
        assertEquals(AlarmFit.NoTime, check("Remind me about it", 18))
        assertEquals(AlarmFit.NoTime, check("set an alarm", 7))
        assertEquals(AlarmFit.NoTime, check("set an alarm for tomorrow", 7, at = now.withHour(22)))
        assertEquals(AlarmFit.NoTime, check("set a timer for 5 minutes and an alarm", 7))
        // The answer "AM" to a model's "AM or PM?" holds no time by itself: Robot asks again (the strict reading).
        assertEquals(AlarmFit.NoTime, check("AM", 7))
    }

    @Test fun notTheTimeYouSaid() {
        assertTrue(check("Set an alarm for 7", 18) is AlarmFit.OtherTime)
        assertTrue(check("Set an alarm for 7 pm", 7) is AlarmFit.OtherTime)
        assertTrue(check("wake me up in 20 minutes", 18, 30) is AlarmFit.OtherTime)
    }

    @Test fun aDayItWontRingOn() {
        // Matt's words: the 20th of November, no time: the dated reminder all day (its alert at 9:00).
        assertEquals(AlarmFit.OtherDay(LocalDate.of(2026, 11, 20), null), check(matt, 18))
        assertEquals(AlarmFit.OtherDay(LocalDate.of(2026, 11, 20), LocalTime.of(7, 0)), check("set an alarm for 7 on the 20th", 7))
        // "Next Friday" is the one in the following week (WhenParser).
        assertEquals(AlarmFit.OtherDay(LocalDate.of(2026, 10, 30), LocalTime.of(7, 0)), check("set an alarm for 7 am next Friday", 7))
        // "Tomorrow at 7" said at 6 a.m.: the alarm would ring today.
        val six = now.withHour(6).withMinute(0)
        assertEquals(AlarmFit.OtherDay(LocalDate.of(2026, 10, 22), LocalTime.of(7, 0)), check("wake me up tomorrow at 7", 7, at = six))
        // Said at 22:00, tomorrow is the day it rings.
        assertEquals(AlarmFit.Ok, check("wake me up tomorrow at 7", 7, at = now.withHour(22)))
        assertEquals(AlarmFit.Ok, check("set an alarm for 7 pm today", 19))
    }

    @Test fun theReminderOffered() {
        assertEquals(Action.AddEvent("Reminder", "2026-11-20", alert = true, reminder = true), AlarmWords.reminder(AlarmFit.OtherDay(LocalDate.of(2026, 11, 20), null), "Reminder"))
        val at7 = AlarmWords.reminder(AlarmFit.OtherDay(LocalDate.of(2026, 11, 20), LocalTime.of(7, 0)), "Rappel")
        assertEquals("2026-11-20T07:00", at7.whenText)
        // WhenParser reads its words exactly.
        assertEquals(ZonedDateTime.of(2026, 11, 20, 7, 0, 0, 0, zone), (WhenParser.parse(at7.whenText, now) as Read.Ok).value.start)
    }

    // ------------------------------------------------------------------ in a turn

    private class Model(private val calls: List<RawToolCall>, private val view: View, private val reply: String = "") : TurnModel {
        val answers = mutableListOf<List<Pair<String, Map<String, Any?>>>>()
        var abandoned: List<Pair<String, Map<String, Any?>>>? = null
        override suspend fun ask(): ModelOutcome = ModelOutcome.Calls(calls)
        override suspend fun answer(results: List<Pair<String, Map<String, Any?>>>): ModelOutcome {
            answers += results
            view.text += reply
            return ModelOutcome.Done(DoneReason.END)
        }
        override fun close() {}
        override fun abandon(results: List<Pair<String, Map<String, Any?>>>) { abandoned = results }
    }

    private class Actions : TurnActions {
        val ran = mutableListOf<Action>()
        override val locked: Boolean get() = false
        override val settings: RobotSettings = RobotSettings()
        override suspend fun prepare(action: Action): Prepared = Prepared.Ready(action, why = if (action is Action.AddEvent && action.alert) setOf(AskWhy.REMINDER) else emptySet())
        override suspend fun run(action: Action): Executed {
            ran += action
            return when (action) {
                is Action.SetAlarm -> Executed(ActionStatus.DONE, app.heyrobot.core.i18n.ToolStrings.alarmSet("time" to EventText.clock(action.hour, action.minute)))
                else -> Executed(ActionStatus.DONE, app.heyrobot.core.i18n.ToolStrings.addedToCalendar())
            }
        }
    }

    private class View : TurnView {
        val cards = LinkedHashMap<String, Card>()
        val said = mutableListOf<String>()
        val pending = Channel<String>(Channel.UNLIMITED)
        override fun phase(p: TurnPhase) {}
        override fun card(c: Card) { cards[c.id] = c; if (c.status == ActionStatus.PENDING) pending.trySend(c.id) }
        override var text: String = ""
        override fun replaceText(text: String) { this.text = text }
        override fun paragraphBreak() {}
        override fun say(sentence: String) { said += sentence }
    }

    private var ids = 0
    private fun alarm(h: Int) = RawToolCall("set_alarm", mapOf("hour" to h))

    @Test fun noTimeRobotAsksWhatTime() = runBlocking {
        val view = View()
        val model = Model(listOf(alarm(18)), view, "I've set an alarm for 6 PM.")
        val actions = Actions()
        TurnRunner(model, actions, view, Confirmations(), false, asked = setOf(ToolName.SET_ALARM), newId = { "t${++ids}" },
            heard = heard("Remind me about it")).run()
        assertTrue(actions.ran.isEmpty())
        assertEquals(listOf(ActionStatus.INVALID), view.cards.values.map { it.status })
        // The model writes nothing after it: Robot asks.
        assertTrue(model.answers.isEmpty())
        assertEquals(AlarmWords.NO_TIME, model.abandoned!!.single().second["detail"])
        assertEquals("What time should the alarm ring?", view.text)
        assertEquals(listOf("What time should the alarm ring?"), view.said)
    }

    @Test fun mattsWordsNeverSetAnAlarm() = runBlocking {
        val view = View()
        val model = Model(listOf(alarm(18)), view)
        val actions = Actions()
        val conf = Confirmations()
        val turn = async {
            TurnRunner(model, actions, view, conf, false, asked = setOf(ToolName.SET_ALARM), newId = { "m${++ids}" }, heard = heard(matt)).run()
        }
        // The dated reminder's card, which asks first.
        val id = withTimeout(5_000) { view.pending.receive() }
        assertEquals(ToolName.ADD_EVENT, view.cards.getValue(id).tool)
        conf.answer(id, true)
        turn.await()
        assertEquals(listOf<Action>(Action.AddEvent("Reminder", "2026-11-20", alert = true, reminder = true)), actions.ran)
        val told = (model.abandoned ?: model.answers.single()).single()
        assertEquals("set_alarm", told.first)
        assertEquals(AlarmWords.OFFERED, told.second["alarm"])
    }

    @Test fun anAlarmWithATimeStillRunsWithoutACard() = runBlocking {
        val view = View()
        val actions = Actions()
        TurnRunner(Model(listOf(alarm(7)), view), actions, view, Confirmations(), false, asked = setOf(ToolName.SET_ALARM), newId = { "s${++ids}" },
            heard = heard("Set an alarm for 7")).run()
        assertEquals(listOf<Action>(Action.SetAlarm(7, 0)), actions.ran)
        assertEquals(listOf(ActionStatus.DONE), view.cards.values.map { it.status })
    }

    // ------------------------------------------------------------------ code-review-14 (fix-cr-14-rem-1), written before the fix

    private data class Said(val words: String, val h: Int, val m: Int = 0, val at: ZonedDateTime, val lang: Lang = Lang.EN)

    /** Every one of [cases] gives [want]; the misses are listed with what each gave, so one run shows them all. */
    private fun allGive(want: AlarmFit, vararg cases: Said) {
        val wrong = cases.map { c -> c to check(c.words, c.h, c.m, c.at, c.lang) }.filter { it.second != want }
            .map { (c, got) -> "${c.words} (${c.h}:${c.m} at ${c.at.toLocalTime()}): $got" }
        assertEquals("", wrong.joinToString("\n"))
    }

    /**
     * One turn: [words] said at [at], and the model calls set_alarm([h], [m]); a card that asks first (the dated reminder)
     * is declined. What ran, and the cards shown.
     */
    private fun turn(words: String, h: Int, m: Int, at: ZonedDateTime, lang: Lang = Lang.EN): Pair<List<Action>, View> = runBlocking {
        val view = View()
        val actions = Actions()
        val conf = Confirmations()
        val run = async {
            TurnRunner(Model(listOf(RawToolCall("set_alarm", mapOf("hour" to h, "minute" to m))), view), actions, view, conf, false,
                asked = setOf(ToolName.SET_ALARM), newId = { "r${++ids}" }, heard = heard(words, at, lang)).run()
        }
        val decline = async { for (id in view.pending) conf.answer(id, false) }
        withTimeout(5_000) { run.await() }
        decline.cancel()
        actions.ran.toList() to view
    }

    /** Wednesday 21 October 2026 at 00:30: Tuesday's bedtime, run late. */
    private val halfPast12 = now.withHour(0).withMinute(30)

    /** Wednesday 21 October 2026 at 22:00. */
    private val ten = now.withHour(22).withMinute(0)

    // m14-1, m18-2, s01-1, s02-2: "tomorrow" said before 05:00 is the coming morning for an alarm (code-review-14 question 1:
    // every answer agrees on alarms). Fails on the base: WhenParser reads "tomorrow" as the date plus one (When.kt:303), so
    // check gives OtherDay(Thursday 22 Oct) for an alarm that rings on Wednesday.
    @Test fun tomorrowSaidAfterMidnightIsTheComingMorning() = allGive(AlarmFit.Ok,
        Said("wake me up tomorrow at 7", 7, at = halfPast12),
        Said("wake me up tomorrow at 7", 7, at = now.withHour(0).withMinute(5)),
        Said("wake me up tomorrow at 7", 7, at = now.withHour(1).withMinute(10)),
        Said("wake me up tomorrow at 7", 7, at = now.withHour(4).withMinute(0)),
        Said("wake me up tomorrow at 6", 6, at = halfPast12),
        Said("set an alarm for 6:30 am tomorrow", 6, 30, at = halfPast12),
        Said("I have to be up at 7 tomorrow, set an alarm", 7, at = now.withHour(2).withMinute(15)),
        Said("alarm for tomorrow morning at 7:15", 7, 15, at = halfPast12),
        // Typos: "tomorow" and "tmrw" are When.kt's typo words for "tomorrow"; "wkae" changes nothing.
        Said("wake me up tomorow at 7", 7, at = halfPast12),
        Said("wkae me up tmrw at 7", 7, at = halfPast12),
    )

    // The same finding in French: « demain » maps to "tomorrow" (When.kt:750). Fails on the base with OtherDay(22 Oct).
    @Test fun demainSaidAfterMidnightIsTheComingMorning() = allGive(AlarmFit.Ok,
        Said("Réveille-moi demain à 7 h", 7, at = halfPast12, lang = Lang.FR),
        Said("Réveille-moi demain à 7 h", 7, at = now.withHour(4).withMinute(0), lang = Lang.FR),
        Said("Mets une alarme pour demain à 6 h 30", 6, 30, at = now.withHour(1).withMinute(10), lang = Lang.FR),
        Said("Peux-tu me réveiller demain matin à 6 h?", 6, at = halfPast12, lang = Lang.FR),
        // No accents, no hyphen, "7h" run together: typed in a hurry.
        Said("reveille moi demain a 7h", 7, at = halfPast12, lang = Lang.FR),
    )

    // Guard (passes on the base and must still pass): from 05:00 "tomorrow" is the next day again, and before midnight too.
    @Test fun tomorrowFromFiveIsTheNextDay() {
        val thursday7 = AlarmFit.OtherDay(LocalDate.of(2026, 10, 22), LocalTime.of(7, 0))
        assertEquals(thursday7, check("wake me up tomorrow at 7", 7, at = now.withHour(5).withMinute(30)))
        assertEquals(thursday7, check("Réveille-moi demain à 7 h", 7, at = now.withHour(5).withMinute(30), lang = Lang.FR))
        assertEquals(AlarmFit.Ok, check("wake me up tomorrow at 7", 7, at = now.withHour(23).withMinute(50)))
    }

    // m14-1, m18-2, s01-1, s02-2 from your side: at 00:30 the alarm is set, and no reminder card comes instead. Fails on the
    // base: nothing is set, and a reminder for Thursday 07:00 is offered (declined here).
    @Test fun wakeMeUpTomorrowAfterMidnightSetsTheAlarm() {
        val (ran, view) = turn("wake me up tomorrow at 7", 7, 0, halfPast12)
        assertEquals(listOf<Action>(Action.SetAlarm(7, 0)), ran)
        assertEquals(listOf(ActionStatus.DONE), view.cards.values.map { it.status })
        assertTrue(view.cards.values.none { it.tool == ToolName.ADD_EVENT })
        val (ranFr, _) = turn("Réveille-moi demain à 7 h", 7, 0, halfPast12, Lang.FR)
        assertEquals(listOf<Action>(Action.SetAlarm(7, 0)), ranFr)
        // The next turn, a minute later: "make it 6:30 tomorrow instead" sets 6:30 for the same morning.
        val (again, _) = turn("no, make it 6:30 tomorrow instead", 6, 30, halfPast12.plusMinutes(1))
        assertEquals(listOf<Action>(Action.SetAlarm(6, 30)), again)
    }

    // m18-1: « mon » (my) in « mon cadran », « mon réveil » is not Monday. Fails on the base: Lexicon.FR keeps the English
    // "mon" → "monday" (When.kt:76), so check gives OtherDay(Monday 26 Oct). Said Wednesday at 22:00, or at 06:00.
    @Test fun monCadranIsMyAlarmNotMonday() = allGive(AlarmFit.Ok,
        Said("Mets mon cadran à 6 h", 6, at = ten, lang = Lang.FR),
        Said("Règle mon réveil pour 7 h", 7, at = ten, lang = Lang.FR),
        Said("Règle mon réveil pour 6 h 30", 6, 30, at = ten, lang = Lang.FR),
        Said("Mets mon alarme à 7 h", 7, at = ten, lang = Lang.FR),
        Said("Mets mon réveil pour demain 7 h", 7, at = ten, lang = Lang.FR),
        Said("Mets mon alarme à 8 h", 8, at = now.withHour(6).withMinute(0), lang = Lang.FR),
        // A typo, and no accents.
        Said("mets mon cadrant a 6h", 6, at = ten, lang = Lang.FR),
        // « tue » (kills) is a French word too.
        Said("Ce bruit me tue, mets une alarme à 7 h", 7, at = ten, lang = Lang.FR),
    )

    // m18-1: a day named beside « mon » still counts. The guards first (pass on the base): « lundi » and English "mon" and
    // "tue" still name the days. The last fails on the base: « mon » comes first and makes it Monday 26 Oct, not 20 Nov.
    @Test fun aDayNamedBesideMonStillCounts() {
        val monday7 = AlarmFit.OtherDay(LocalDate.of(2026, 10, 26), LocalTime.of(7, 0))
        assertEquals(monday7, check("Mets mon réveil lundi à 7 h", 7, at = ten, lang = Lang.FR))
        assertEquals(monday7, check("Mets une alarme lundi à 7 h", 7, at = ten, lang = Lang.FR))
        assertEquals(monday7, check("set an alarm for 7 am on mon", 7, at = ten))
        assertEquals(AlarmFit.OtherDay(LocalDate.of(2026, 10, 27), LocalTime.of(7, 0)), check("alarm at 7 am tue", 7, at = ten))
        assertEquals(AlarmFit.OtherDay(LocalDate.of(2026, 11, 20), LocalTime.of(7, 0)), check("Mets mon réveil le 20 novembre à 7 h", 7, at = ten, lang = Lang.FR))
    }

    // m18-1 from your side: « Mets mon cadran à 6 h » on Wednesday evening sets a 6:00 alarm. Fails on the base: no alarm,
    // and a reminder for Monday is offered or added instead.
    @Test fun metsMonCadranSetsTheAlarm() {
        val (ran, _) = turn("Mets mon cadran à 6 h", 6, 0, ten, Lang.FR)
        assertEquals(listOf<Action>(Action.SetAlarm(6, 0)), ran)
    }

    // m18-3: "ten to seven" after "at", "by" or "around" (and "for") is 6:50. Fails on the base: CLOCK_RANGE (When.kt:150)
    // reads "at ten to seven" as 10:00 to 19:00, so check gives OtherTime(10:00) (or 7:00 where "twenty" isn't an hour).
    @Test fun tenToSevenIsTenMinutesBeforeSeven() = allGive(AlarmFit.Ok,
        Said("set an alarm at ten to seven", 6, 50, at = now),
        Said("wake me up at ten to seven", 6, 50, at = now),
        Said("wake me up at 10 to 7", 6, 50, at = now),
        Said("set an alarm at five to six", 5, 55, at = now),
        Said("wake me up around twenty to eight", 7, 40, at = now),
        Said("I have to be up by twenty-five to seven", 6, 35, at = now),
        Said("wake me up at ten to seven tomorrow", 6, 50, at = ten),
        Said("wkae me up at ten to seven", 6, 50, at = now),
        // Beyond the brief's "at, by, around": the check's own repro, and how most people ask for an alarm.
        Said("set an alarm for ten to seven", 6, 50, at = now),
        Said("set an alarm for 10 to 7", 6, 50, at = now),
    )

    // Guard (passes on the base): French already says it with « moins », and 6:50 in digits.
    @Test fun moinsDixAndDigitsStaySixFifty() = allGive(AlarmFit.Ok,
        Said("Réveille-moi à sept heures moins dix", 6, 50, at = now, lang = Lang.FR),
        Said("wake me up at 6:50", 6, 50, at = now),
    )

    // m18-3 from your side: "wake me up at ten to seven" sets a 6:50 alarm. Fails on the base: the call is refused as
    // "not the time you said" and nothing is set.
    @Test fun wakeMeUpAtTenToSevenSetsTheAlarm() {
        val (ran, view) = turn("wake me up at ten to seven", 6, 50, now)
        assertEquals(listOf<Action>(Action.SetAlarm(6, 50)), ran)
        assertEquals(listOf(ActionStatus.DONE), view.cards.values.map { it.status })
    }

    // ------------------------------------------------------------------ fix-cr-14-rem-1-c, written before the fix

    /** Wednesday 21 October 2026 at 04:30, and at 09:00. */
    private val halfPast4 = now.withHour(4).withMinute(30)
    private val nine = now.withHour(9).withMinute(0)

    // Break 1: said at 00:30 on Wed 21 Oct, "the day after tomorrow" is Thu 22 (tomorrow is the coming Wed 21), so the alarm
    // can't ring then and the reminder is offered for Thu 22. The guards first (pass on the base): at 05:30 and 22:00 it is
    // Fri 23. Then fails on the base: When.kt:255 counts from the calendar date, Fri 23 (and "a week from tomorrow" Thu 29).
    @Test fun dayAfterTomorrowSaidAfterMidnightIsTheDayAfterTheComingOne() {
        val fri = AlarmFit.OtherDay(LocalDate.of(2026, 10, 23), LocalTime.of(7, 0))
        assertEquals(fri, check("wake me up the day after tomorrow at 7", 7, at = now.withHour(5).withMinute(30)))
        assertEquals(fri, check("wake me up the day after tomorrow at 7", 7, at = ten))
        val thu = AlarmFit.OtherDay(LocalDate.of(2026, 10, 22), LocalTime.of(7, 0))
        val nov2 = AlarmFit.OtherDay(LocalDate.of(2026, 11, 2), LocalTime.of(7, 0))
        val dst = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, zone)
        val got = listOf(
            "the day after tomorrow at 7 @00:30" to (thu to check("wake me up the day after tomorrow at 7", 7, at = halfPast12)),
            "après-demain à 7 h @00:30" to (thu to check("réveille-moi après-demain à 7 h", 7, at = halfPast12, lang = Lang.FR)),
            "a week from tomorrow at 7 @00:30" to (AlarmFit.OtherDay(LocalDate.of(2026, 10, 28), LocalTime.of(7, 0)) to
                check("wake me up a week from tomorrow at 7", 7, at = halfPast12)),
            "1 Nov 01:30, first" to (nov2 to check("wake me up the day after tomorrow at 7", 7, at = dst)),
            "1 Nov 01:30, again" to (nov2 to check("wake me up the day after tomorrow at 7", 7, at = dst.withLaterOffsetAtOverlap())),
        ).filter { (_, p) -> p.first != p.second }.map { (k, p) -> "$k: ${p.second}" }
        assertEquals("", got.joinToString("\n"))
    }

    // Guards for break 2 (pass on the base): "tomorrow at 7" at 00:30 is the coming morning, "today at 4:15" at 04:30 stays
    // past (today, not a day on), and a plain "7" at 22:00 is 7 the next morning.
    @Test fun whatBreakTwoMustKeep() {
        assertEquals(AlarmFit.Ok, check("wake me up tomorrow at 7", 7, at = halfPast12))
        assertEquals(AlarmFit.Ok, check("wake me up tomorrow at 4:45", 4, 45, at = halfPast4))
        assertEquals(AlarmFit.OtherDay(LocalDate.of(2026, 10, 21), LocalTime.of(4, 15)), check("wake me up today at 4:15", 4, 15, at = halfPast4))
        assertEquals(AlarmFit.Ok, check("wake me up at 7", 7, at = ten))
        assertEquals(AlarmFit.Ok, check("set an alarm for 7", 7, at = ten))
    }

    // Break 2, a regression rem-1 made: before 05:00 "tomorrow" at a time already past is the next day, so the alarm is
    // set. Fails on the base: When.kt:310 makes "tomorrow" today whatever the time, so AlarmWords.check gives
    // OtherDay(today 04:15): no alarm, and a reminder 15 minutes in the past.
    @Test fun tomorrowAtATimeAlreadyPastBeforeFiveSetsTheAlarm() = allGive(AlarmFit.Ok,
        Said("wake me up tomorrow at 4:15", 4, 15, at = halfPast4),
        Said("wake me up tomorrow at 4", 4, at = halfPast4),
        Said("set an alarm for tomorrow at 4:15 am", 4, 15, at = halfPast4),
        Said("Wake Me Up Tomorrow At 4:15", 4, 15, at = halfPast4),
        Said("wake me up tomorrow at 4:30", 4, 30, at = now.withHour(4).withMinute(31)),
        Said("réveille-moi demain à 4 h 15", 4, 15, at = halfPast4, lang = Lang.FR),
        Said("Réveillez-moi demain à 4 h", 4, at = halfPast4, lang = Lang.FR),
    )

    // Break 2 end to end: the alarm runs, no reminder card. Fails on the base: the turn offers the reminder (declined here).
    @Test fun wakeMeUpTomorrowAtATimeJustPastSetsTheAlarm() {
        val (ran, _) = turn("wake me up tomorrow at 4:15", 4, 15, halfPast4)
        assertEquals(listOf<Action>(Action.SetAlarm(4, 15)), ran)
    }

    // Break 3: "make it" followed by a time leads it, as "at" does; « plutôt » in French (the main session's call, 21 Nov).
    // Fails on the base: the lone number is bare (When.kt:383) and "it" / « plutôt » aren't in LEADS (:552), so the words
    // hold no time (NoTime, "What time?"); "ten to seven" needs "at" (TO_HOUR) and reads 10:00 to 19:00 (OtherTime).
    @Test fun makeItMovesTheAlarm() = allGive(AlarmFit.Ok,
        Said("no, make it 7", 7, at = ten),
        Said("make it seven", 7, at = ten),
        Said("no, make it 7 tomorrow instead", 7, at = ten),
        Said("no, make it 7 tomorrow instead", 7, at = halfPast12.plusMinutes(1)),
        Said("make it 6.30 tomorrow", 6, 30, at = halfPast12.plusMinutes(1)),
        Said("no, make it ten to seven", 6, 50, at = ten),
        Said("non, plutôt 7", 7, at = ten, lang = Lang.FR),
        Said("plutôt 7 demain", 7, at = halfPast12.plusMinutes(1), lang = Lang.FR),
    )

    // Guards for break 3 (pass on the base): with am, a colon, an h or « à », the correction already works.
    @Test fun makeItWithAMarkedTimeStillWorks() = allGive(AlarmFit.Ok,
        Said("make it 7 am tomorrow", 7, at = halfPast12.plusMinutes(1)),
        Said("no, make it 6:30", 6, 30, at = ten),
        Said("wake me up at 6.30 tomorrow", 6, 30, at = halfPast12.plusMinutes(1)),
        Said("non, plutôt 6 h 30 demain", 6, 30, at = halfPast12.plusMinutes(1), lang = Lang.FR),
        Said("non, mets-le à 7 h demain", 7, at = halfPast12.plusMinutes(1), lang = Lang.FR),
    )

    // Break 3 end to end: "no, make it 7" after an alarm sets 7:00. Fails on the base: NoTime, so Robot asks "What time?".
    @Test fun noMakeItSevenSetsTheAlarm() {
        val (ran, _) = turn("no, make it 7", 7, 0, ten)
        assertEquals(listOf<Action>(Action.SetAlarm(7, 0)), ran)
    }

    // Break 4: "five to twelve pm" is 11:55 am (at 12 the am/pm flips), "five to twelve am" 23:55. Fails on the base:
    // TO_HOUR (When.kt:365) keeps the meridiem on the hour before, so the alarm is refused as OtherTime.
    @Test fun toTwelveFlipsTheHalfOfTheDay() = allGive(AlarmFit.Ok,
        Said("set an alarm for five to twelve pm", 11, 55, at = nine),
        Said("wake me up at 10 to 12 pm", 11, 50, at = nine),
        Said("set an alarm for five to twelve am", 23, 55, at = nine),
    )

    // ------------------------------------------------------------------ fix-cr-14-rem-1-d, written before the fix

    private val nov1First = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, zone)
    private val nov1Second = nov1First.withLaterOffsetAtOverlap()

    // Guards for break 2 (pass on the base): in the first 01:30 of 1 Nov "tomorrow at 1:45" is this morning and "at 1:15"
    // the next, and in the second 01:30 1:15 has gone, so the alarm rings on 2 Nov, as the words say.
    @Test fun theHourThatComesTwiceKeepsItsAlarms() = allGive(AlarmFit.Ok,
        Said("wake me up tomorrow at 1:45", 1, 45, at = nov1First),
        Said("wake me up tomorrow at 1:15", 1, 15, at = nov1First),
        Said("wake me up tomorrow at 1:15", 1, 15, at = nov1Second),
        Said("réveille-moi demain à 1 h 15", 1, 15, at = nov1Second, lang = Lang.FR),
    )

    // Break 2, a regression from round c (When.kt:429): in the second 01:30 of 1 Nov 2026 (UTC-4) 01:45 is 15 minutes away,
    // so "tomorrow at 1:45" is this morning and the alarm is set. Fails on the base: the past check builds 01:45 at the first
    // pass's offset (UTC-3), 45 minutes ago, so the words read as 2 Nov and the check gives OtherDay: no alarm.
    @Test fun inTheSecondPassOfTheHourChangeAnAlarmStillToComeIsSet() = allGive(AlarmFit.Ok,
        Said("wake me up tomorrow at 1:45", 1, 45, at = nov1Second),
        Said("Wake Me Up Tomorrow At 1:45 AM", 1, 45, at = nov1Second),
        Said("réveille-moi demain à 1 h 45", 1, 45, at = nov1Second, lang = Lang.FR),
        Said("Réveillez-moi demain à 1 h 45 du matin", 1, 45, at = nov1Second, lang = Lang.FR),
    )

    // Guards (pass on the base): the check's kept probes from earlier rounds that set an alarm still do.
    @Test fun theKeptAlarmProbesStillSetTheAlarm() {
        val n0030 = now.withHour(0).withMinute(30); val n2200 = now.withHour(22).withMinute(0)
        allGive(AlarmFit.Ok,
            Said("wake me up tomorrow at 7", 7, at = n0030),
            Said("Réveillez-moi demain à 7 h", 7, at = n0030, lang = Lang.FR),
            Said("wake me up tomorow at 7", 7, at = n0030),
            Said("set an alarm for tomorrow at 7", 7, at = now.withHour(4).withMinute(59)),
            Said("wake me up at 10 to 7 tomorrow", 6, 50, at = n0030),
            Said("Mets mon cadran à 6 h", 6, at = n2200, lang = Lang.FR),
            Said("Mets mon réveil demain à 6 h 30", 6, 30, at = n0030, lang = Lang.FR),
            Said("wake me up tomorrow at 7", 7, at = nov1First),
            Said("wake me up tomorrow at 7", 7, at = nov1Second),
            Said("wake me up at ten to seven", 6, 50, at = n2200),
            Said("wake me up at 7", 7, at = n2200),
            Said("réveille-moi à sept heures moins dix", 6, 50, at = n2200, lang = Lang.FR),
        )
    }
}
