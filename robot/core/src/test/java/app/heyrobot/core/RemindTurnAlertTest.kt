// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * polish-rem-2, R-2.3 (docs/ops/reports/polish-reminders-findings.md; #10's change part 2 and #2's point 5): a "remind me"
 * turn the router leaves to the model, where the model calls add_event (which has no alert of its own), gets its alert
 * from your own words this turn (TurnWords), and only on the event whose start is a day and time you said.
 */
class RemindTurnAlertTest {
    private val zone = ZoneId.of("America/Halifax")
    /** Sunday 15 November 2026, 10:00. */
    private val now = ZonedDateTime.of(2026, 11, 15, 10, 0, 0, 0, zone)

    private class Model(private val calls: List<RawToolCall>, private val view: View) : TurnModel {
        override suspend fun ask(): ModelOutcome = ModelOutcome.Calls(calls)
        override suspend fun answer(results: List<Pair<String, Map<String, Any?>>>): ModelOutcome = ModelOutcome.Done(DoneReason.END)
        override fun close() {}
        override fun abandon(results: List<Pair<String, Map<String, Any?>>>) {}
    }

    /**
     * Records each action as its card shows it. An add_event is carded as ToolExecutor.prepareEvent makes it, with a
     * calendar Robot may write to (RepeatWords.eventTimes, then EventAlert.plan), and Add says what ToolExecutor.addEvent
     * says (EventAlert.confirmed, EventAlert.row, EventText.added: the line shown and spoken).
     */
    private class Actions(private val now: ZonedDateTime, private val lang: Lang) : TurnActions {
        val prepared = mutableListOf<Action>()
        override val locked: Boolean get() = false
        override val settings: RobotSettings = RobotSettings()
        private fun card(a: Action.AddEvent): Action.AddEvent {
            val t = (RepeatWords.eventTimes(a, now, 60, lang) as? Read.Ok)?.value ?: return a
            val alertAt = if (a.alert) EventAlert.plan(t.span, t.repeat, now).at else null
            return a.copy(plan = EventPlan(t.span.start, t.span.end!!, t.span.allDay, 7L, "Personal", now.year, alertAt, t.repeat, alertPassed = a.alert && alertAt == null))
        }
        override suspend fun prepare(action: Action): Prepared {
            val card = if (action is Action.AddEvent) card(action) else action
            prepared += card
            return Prepared.Ready(card, why = if (card is Action.AddEvent && card.alert) setOf(AskWhy.REMINDER) else emptySet())
        }
        override suspend fun run(action: Action): Executed {
            val a = action as? Action.AddEvent
            val p = a?.plan?.let { EventAlert.confirmed(it, now) } ?: return Executed(ActionStatus.DONE, app.heyrobot.core.i18n.ToolStrings.addedToCalendar())
            return Executed(ActionStatus.DONE, app.heyrobot.core.i18n.ToolStrings.addedToCalendar(), spoken = EventText.added(a.title, p, EventAlert.row(p) != null, now))
        }
    }

    private class View : TurnView {
        val pending = Channel<String>(Channel.UNLIMITED)
        override fun phase(p: TurnPhase) {}
        override fun card(c: Card) { if (c.status == ActionStatus.PENDING) pending.trySend(c.id) }
        override var text: String = ""
        override fun replaceText(text: String) { this.text = text }
        override fun paragraphBreak() {}
        override fun say(sentence: String) {}
    }

    private var ids = 0

    private fun event(title: String, whenText: String) = RawToolCall("add_event", mapOf("title" to title, "when" to whenText))

    private fun plain(s: String) = s.replace('\u00A0', ' ').replace('\u202F', ' ')

    /** A turn on [words] where the model makes [calls]; each card that asks first is answered Add. The events as carded. */
    private fun turn(words: String, lang: Lang, vararg calls: RawToolCall): List<Action.AddEvent> = said(words, lang, *calls).first

    /** As [turn]; with what Robot shows after it (the reply, in [lang]). */
    private fun said(words: String, lang: Lang, vararg calls: RawToolCall): Pair<List<Action.AddEvent>, String> = runBlocking {
        val view = View()
        val actions = Actions(now, lang)
        val conf = Confirmations()
        val run = async {
            TurnRunner(Model(calls.toList(), view), actions, view, conf, false, asked = setOf(ToolName.ADD_EVENT), newId = { "r${++ids}" },
                heard = TurnWords.of(words, now, lang), langs = Langs.of(lang)).run()
        }
        withTimeout(10_000) {
            while (!run.isCompleted) {
                val id = select<String?> {
                    view.pending.onReceive { it }
                    run.onAwait { null }
                }
                if (id != null) conf.answer(id, true)
            }
        }
        actions.prepared.filterIsInstance<Action.AddEvent>() to plain(view.text)
    }

    /**
     * R-2.3: "Remind me about the bank tomorrow at 3 pm", and the model adds "Call the bank" tomorrow at 3 pm, plus a
     * lunch on Friday that you never said. The reminder carries its alert (its card asks as a reminder's does); the lunch
     * gets none. Fails on the base: Turn passes the model's add_event on as it came (AlarmWords.saidEnd only sets its
     * end), so the reminder is a plain event: no alert, and nothing says so.
     */
    @Test fun aRemindTurnTheModelHandlesGetsItsAlert() {
        val added = turn("Remind me about the bank tomorrow at 3 pm", Lang.EN, event("Call the bank", "tomorrow at 3 pm"), event("Lunch with Sam", "Friday at noon"))
        assertEquals(listOf("Call the bank", "Lunch with Sam"), added.map { it.title })
        assertTrue("the reminder you asked for has its alert", added[0].alert)
        assertFalse("an event at a time you never said gets none", added[1].alert)
    }

    /**
     * R-2.3 in French: « Rappelle-moi le rendez-vous à la banque demain à 15 h », and the model adds it demain à 15 h.
     * Fails on the base as in English: the event goes on with no alert.
     */
    @Test fun unRappelQueLeModeleTraiteASonAlerte() {
        val added = turn("Rappelle-moi le rendez-vous à la banque demain à 15 h", Lang.FR, event("Rendez-vous à la banque", "demain à 15 h"))
        assertTrue("le rappel demandé a son alerte", added.single().alert)
    }

    // ------------------------------------------------------------------ polish-rem-2-b: R-2.3 in other words

    /** At [h]:00 tomorrow (Monday 16 November 2026), or today (Sunday 15) with [today]. */
    private fun at(h: Int, today: Boolean = false) = ZonedDateTime.of(2026, 11, if (today) 15 else 16, h, 0, 0, 0, zone)

    /** [a]'s card carries the alert you asked for, and it rings at [time]. */
    private fun assertAlertAt(time: ZonedDateTime, a: Action.AddEvent) {
        assertTrue("${a.title}: the reminder you asked for has its alert", a.alert)
        assertEquals("${a.title}: its alert rings at the time you said", time, a.plan?.alertAt)
    }

    /**
     * Gap R-2.3 (check-polish-rem-2): "Don't let me forget to call the bank tomorrow at 3 pm" asks for a reminder in other
     * words; the model adds it tomorrow at 3 pm, plus a lunch you never said. The reminder rings at 3 pm; the lunch gets
     * none. Fails on the head: AlarmWords.REMIND knows only "remind me", so the event goes in with no alert and no word.
     */
    @Test fun dontLetMeForgetGetsItsAlert() {
        val added = turn("Don't let me forget to call the bank tomorrow at 3 pm", Lang.EN, event("Call the bank", "tomorrow at 3 pm"), event("Lunch with Sam", "Friday at noon"))
        assertEquals(listOf("Call the bank", "Lunch with Sam"), added.map { it.title })
        assertAlertAt(at(15), added[0])
        assertFalse("an event at a time you never said gets none", added[1].alert)
    }

    /** Gap R-2.3 in French, asked: « Peux-tu me rappeler … demain à 15 h ». Fails on the head: REMIND wants « rappelle-moi ». */
    @Test fun peuxTuMeRappelerASonAlerte() {
        assertAlertAt(at(15), turn("Peux-tu me rappeler d'appeler la banque demain à 15 h", Lang.FR, event("Appeler la banque", "demain à 15 h")).single())
    }

    /** Gap R-2.3, asked formally: « Pourriez-vous me rappeler … ? ». Fails on the head as « Peux-tu »: no « rappelez-moi ». */
    @Test fun pourriezVousMeRappelerASonAlerte() {
        assertAlertAt(at(15), turn("Pourriez-vous me rappeler d'appeler la banque demain à 15 h ?", Lang.FR, event("Appeler la banque", "demain à 15 h")).single())
    }

    /** Gap R-2.3: « N'oublie pas de me rappeler … demain à 15 h ». Fails on the head: REMIND has no « me rappeler ». */
    @Test fun nOubliePasDeMeRappelerASonAlerte() {
        assertAlertAt(at(15), turn("N'oublie pas de me rappeler d'appeler la banque demain à 15 h", Lang.FR, event("Appeler la banque", "demain à 15 h")).single())
    }

    /**
     * R-2.3, formal and for today: « Rappelez-moi d'appeler la banque aujourd'hui à 16 h » at 10 h, a turn the router leaves
     * to the model: its alert rings today at 16 h. A guard: REMIND has « rappelez-moi », so it should pass on the head.
     */
    @Test fun rappelezMoiAujourdhuiASonAlerte() {
        assertAlertAt(at(16, today = true), turn("Rappelez-moi d'appeler la banque aujourd'hui à 16 h", Lang.FR, event("Appeler la banque", "aujourd'hui à 16 h")).single())
    }

    /** Gap R-2.3, typed with a typo: « Rapelle-moi … demain à 15 h ». Fails on the head: REMIND wants « rappel » with two p. */
    @Test fun rapelleMoiTapeAvecUneFauteASonAlerte() {
        assertAlertAt(at(15), turn("Rapelle-moi d'appeler la banque demain à 15 h", Lang.FR, event("Appeler la banque", "demain à 15 h")).single())
    }

    /**
     * Gap R-2.3, a time you didn't say: "Remind me tomorrow afternoon to call the bank", and the model picks 2 pm. No alert
     * is set at a time you never said, and Robot's line says so and how to get one (a time), never the plain "Added" line.
     * Fails on the head: the line is the plain "Added to Personal: “Call the bank”, …", with no word of the alert.
     */
    @Test fun aRemindTurnWithNoTimeSaidSaysNoAlertIsSet() {
        val (added, reply) = said("Remind me tomorrow afternoon to call the bank", Lang.EN, event("Call the bank", "tomorrow at 2 pm"))
        assertFalse("no alert at a time you never said", added.single().alert)
        assertTrue("names what was added: $reply", reply.contains("Call the bank"))
        assertTrue("says no alert is set: $reply", Regex("\\bno alert\\b|\\bnone is set\\b|\\balert (?:isn't|is not|wasn't) set\\b", RegexOption.IGNORE_CASE).containsMatchIn(reply))
        assertTrue("says how to get one (a time): $reply", reply.contains("time", ignoreCase = true))
    }

    /**
     * Gap R-2.3 in French: « Rappelle-moi cet après-midi d'appeler la banque », the model picks 14 h. Robot's line says no
     * alert is set and to say a time (« une heure »). Fails on the head: the plain « Ajouté à Personal : … ».
     */
    @Test fun unRappelSansHeureDitQuAucuneAlerteNEstReglee() {
        val (added, reply) = said("Rappelle-moi cet après-midi d'appeler la banque", Lang.FR, event("Appeler la banque", "aujourd'hui à 14 h"))
        assertFalse("aucune alerte à une heure jamais dite", added.single().alert)
        assertTrue("nomme ce qui est ajouté : $reply", reply.contains("Appeler la banque"))
        assertTrue("dit qu'aucune alerte n'est réglée : $reply", reply.contains("alerte", ignoreCase = true) &&
            Regex("aucune|pas d.alerte|sans alerte", RegexOption.IGNORE_CASE).containsMatchIn(reply))
        assertTrue("dit comment en avoir une (une heure) : $reply", reply.contains("heure", ignoreCase = true))
    }

    /**
     * Guard: "Add lunch with Sam tomorrow at noon" has no remind words: no alert, and Robot's line says nothing of one, as
     * now. Passes on the head; it stops a fix that alerts, or warns, on every add.
     */
    @Test fun aPlainAddGetsNoAlertAndNoWordOfOne() {
        val (added, reply) = said("Add lunch with Sam tomorrow at noon", Lang.EN, event("Lunch with Sam", "tomorrow at noon"))
        assertFalse("no alert you never asked for", added.single().alert)
        assertTrue("the Added line: $reply", reply.contains("Added") && reply.contains("Lunch with Sam"))
        assertFalse("no word of an alert: $reply", reply.contains("alert", ignoreCase = true))
    }
}
