// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.skills

import app.heyrobot.core.Action
import app.heyrobot.core.EventAlert
import app.heyrobot.core.ParsedCall
import app.heyrobot.core.RawToolCall
import app.heyrobot.core.Read
import app.heyrobot.core.RepeatWords
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.RoutineCommand
import app.heyrobot.core.RoutineRouter
import app.heyrobot.core.ToolCalls
import app.heyrobot.core.ToolName
import app.heyrobot.core.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class MultiAskTest {
    private val now = MultiBaselineTest.NOW

    private fun kinds(s: String, lists: Boolean = true): String =
        MultiAsk.split(s, now, lists)?.joinToString(",") { it.kind.name.lowercase() } ?: "-"

    @Test fun corpusSplitsAsWritten() {
        val rows = MultiBaselineTest.corpus()
        assertEquals(rows.map { it.said + " -> " + it.expect }, rows.map { it.said + " -> " + kinds(it.said) })
    }

    @Test fun theExampleIsThreeCallsInYourWords() {
        val p = MultiAsk.split("Add eggs and butter to the shopping list, set a 20-minute timer, and remind me at 6 to call Mom", now)!!
        assertEquals(mapOf("items" to "eggs and butter"), p[0].call.args)
        assertEquals("add_to_list", p[0].call.name)
        assertEquals(1200L, (p[1].call.args["seconds"] as Number).toLong())
        assertEquals("add_event", p[2].call.name)
        assertEquals(true, p[2].call.args["alert"])
        assertEquals("Call Mom", p[2].call.args["title"])
        assertEquals(listOf("Add eggs and butter to the shopping list", "set a 20-minute timer", "remind me at 6 to call Mom"), p.map { it.said })
    }

    @Test fun messagesCallsMoneyAndSecurityNeverSplit() {
        for (s in listOf("text Sam and Kim", "call Sam and set a timer for 5 minutes", "send Kim a message and set a timer for 5 minutes",
            "transfer 20 dollars to Sam and set a timer for 5 minutes", "add my bank PIN to the shopping list and set a timer for 5 minutes",
            "texte Sam et Kim", "virement à Sam et mets une minuterie de 5 minutes")) assertNull(s, MultiAsk.split(s, now))
    }

    @Test fun listsOffKeepsListsOnTheirPath() {
        assertEquals("-", kinds("set a timer for 10 minutes and add milk to the shopping list", lists = false))
    }

    @Test fun aBareHourIsTheNextTimeTheClockShowsIt() {
        assertEquals(LocalTime.of(18, 0), MultiAsk.clock("6", "", "", now))
        assertEquals(LocalTime.of(1, 0), MultiAsk.clock("1", "", "", now))
        assertEquals(LocalTime.of(18, 30), MultiAsk.clock("18", "30", "", now))
        assertEquals(LocalTime.of(7, 0), MultiAsk.clock("7", "", "a.m.", now))
        assertNull(MultiAsk.clock("25", "", "", now))
    }

    @Test fun languageOfTheCard() {
        assertEquals(Lang.FR, MultiAsk.lang("mets une minuterie de 10 minutes et ajoute du lait à la liste d'épicerie"))
        assertEquals(Lang.EN, MultiAsk.lang("set a timer for 10 minutes and add milk to the shopping list"))
    }

    // ------------------------------------------------------------------ polish-rem-1: remind me the way people say it

    private val sunday = ZonedDateTime.of(2026, 11, 15, 14, 0, 0, 0, ZoneId.of("America/Halifax"))

    /** A request's card in short, its call read as the executor reads it: a reminder's title, start and alert. */
    private fun card(kind: MultiAsk.Kind, call: RawToolCall, lang: Lang): String {
        val a = (ToolCalls.parse(call) as? ParsedCall.Ok)?.action as? Action.AddEvent ?: return "${kind.name.lowercase()} ${call.args}"
        val span = when (val r = RepeatWords.eventTimes(a, sunday, RobotSettings().eventMinutes, lang)) {
            is Read.Ok -> r.value.span
            else -> return "unreadable ${call.args}"
        }
        val alert = if (call.args["alert"] == true) EventAlert.at(span, sunday)?.toLocalDateTime() else null
        return "${kind.name.lowercase()} ${call.args["title"]} ${span.start.toLocalDateTime()}${if (span.allDay) " all day" else ""}, alert $alert"
    }

    private fun cards(s: String): List<String>? = MultiAsk.split(s, sunday)?.map { card(it.kind, it.call, MultiAsk.lang(s)) }

    /** The card for [s] said alone: the router's reminder as PanelRoutines hands it on, an event with its alert. */
    private fun aloneCard(s: String): String? = (RoutineRouter.route(s, sunday) as? RoutineCommand.RemindOn)?.let {
        card(MultiAsk.Kind.REMINDER, RawToolCall(ToolName.ADD_EVENT.id, mapOf("title" to it.title, "when" to it.whenText, "alert" to true)), MultiAsk.lang(s))
    }

    // R-1.2 (audit #3 R1): two reminders in one sentence make two cards, each with its title, day and alert, with or without
    // the second "to". Fails on the base: the sentence reads whole as one Friday reminder titled "Call Mom tomorrow at 5 and
    // (to) water the plants" (RoutineRouter.kt:584), so split gives null (MultiAsk.kt:62-63).
    @Test fun twoRemindersInOneSentenceAreTwoCards() {
        val two = listOf("reminder Call Mom 2026-11-16T17:00, alert 2026-11-16T17:00", "reminder Water the plants 2026-11-20T00:00 all day, alert 2026-11-20T09:00")
        // Each said alone makes its card, on the base too.
        assertEquals(two, listOf("remind me to call Mom tomorrow at 5", "remind me to water the plants on Friday").map { aloneCard(it) })
        val said = listOf("remind me to call Mom tomorrow at 5 and to water the plants on Friday", "remind me to call Mom tomorrow at 5 and water the plants on Friday")
        assertEquals(said.map { "$it → $two" }, said.map { "$it → ${cards(it)}" })
    }

    // R-1.2, in French, with and without the second « d' ». Fails on the base: as above, one Friday reminder, so no split.
    @Test fun deuxRappelsDansUnePhraseFontDeuxCartes() {
        val two = listOf("reminder Appeler maman 2026-11-16T17:00, alert 2026-11-16T17:00", "reminder Arroser les plantes 2026-11-20T00:00 all day, alert 2026-11-20T09:00")
        // Each said alone makes its card, on the base too.
        assertEquals(two, listOf("Rappelle-moi d'appeler maman demain à 17 h", "Rappelle-moi d'arroser les plantes vendredi").map { aloneCard(it) })
        val said = listOf("Rappelle-moi d'appeler maman demain à 17 h et d'arroser les plantes vendredi", "Rappelle-moi d'appeler maman demain à 17 h et arroser les plantes vendredi")
        assertEquals(said.map { "$it → $two" }, said.map { "$it → ${cards(it)}" })
    }

    // R-1.2: a reminder in a split never keeps another time in its title. Fails on the base: bare() keeps "call Mom tomorrow"
    // as the title for 18:00 today (MultiAsk.kt:127-131); in French the lead's « à » is read as « de » and « 18 h d'appeler
    // maman » becomes the title of an all-day reminder tomorrow (RoutineRouter.kt:582-585).
    @Test fun aSplitReminderNeverKeepsAnotherTimeInItsTitle() {
        val said = listOf("set a 20-minute timer and remind me at 6 to call Mom tomorrow", "mets une minuterie de 20 minutes et rappelle-moi à 18 h d'appeler maman demain")
        val time = Regex("""\d|tomorrow|demain""", RegexOption.IGNORE_CASE)
        assertEquals(emptyList<String>(), said.mapNotNull { s ->
            MultiAsk.split(s, sunday)?.filter { it.kind == MultiAsk.Kind.REMINDER && time.containsMatchIn(it.call.args["title"].toString()) }
                ?.takeIf { it.isNotEmpty() }?.let { "$s → ${it.map { p -> p.call.args }}" } })
    }

    // R-1.1 (audit #1 R1): "remind me at 6 to call Mom" is the same reminder alone as inside a split. Fails on the base: only
    // MultiAsk reads a time with no day (MultiAsk.kt:127-135); alone, RoutineRouter.route gives null.
    @Test fun aBareHourIsTheSameReminderAloneAndInASplit() {
        val forms = listOf("set a 20-minute timer and remind me at 6 to call Mom" to "remind me at 6 to call Mom",
            "mets une minuterie de 20 minutes et rappelle-moi à 18 h d'appeler maman" to "rappelle-moi à 18 h d'appeler maman")
        // In a split, on the base too: 18:00 today, the next time the clock shows 6.
        assertEquals(listOf("reminder Call Mom 2026-11-15T18:00, alert 2026-11-15T18:00", "reminder Appeler maman 2026-11-15T18:00, alert 2026-11-15T18:00"),
            forms.map { cards(it.first)?.last() })
        assertEquals(forms.map { (split, said) -> "$said → ${cards(split)?.last()}" }, forms.map { (_, said) -> "$said → ${aloneCard(said)}" })
    }

    // ------------------------------------------------------------------ polish-rem-1-b: the gaps check-polish-rem-1 found

    /** The first card's kind, then the rest in full: a list or timer card's own words aren't these tests'. */
    private fun kindThenCards(s: String): String = "$s → ${cards(s)?.let { listOf(it.first().substringBefore(' ')) + it.drop(1) }}"

    // polish-rem-1-b (check 11m, 12j): "set a reminder for 6 to call Mom" is a reminder at 18:00, the next time the clock
    // shows 6, alone and after another ask (before polish-rem-1 it split). Fails on the head: no reminder lead reads "set a
    // reminder for 6 to", so route and split give null.
    @Test fun setAReminderForSixIsAReminder() {
        val six = "reminder Call Mom 2026-11-15T18:00, alert 2026-11-15T18:00"
        val said = listOf("set a reminder for 6 to call Mom", "set a reminder at 6 to call Mom", "set a reminder to call Mom at 6")
        assertEquals(said.map { "$it → $six" }, said.map { "$it → ${aloneCard(it)}" })
        val tomorrow = "set a reminder for tomorrow at 6 to call Mom"
        assertEquals("$tomorrow → reminder Call Mom 2026-11-16T18:00, alert 2026-11-16T18:00", "$tomorrow → ${aloneCard(tomorrow)}")
        val fr = "mets un rappel à 18 h pour appeler maman"
        assertEquals("$fr → reminder Appeler maman 2026-11-15T18:00, alert 2026-11-15T18:00", "$fr → ${aloneCard(fr)}")
        val after = "set a timer for 10 minutes and set a reminder for 6 to call Mom"
        assertEquals("$after → [timer, $six]", kindThenCards(after))
    }

    // polish-rem-1-b (check 11i): "please" after the time is a courtesy, so the reminder is the one made without it. Fails
    // on the head: "please" after "at 5" leaves the time unread, so route gives null.
    @Test fun pleaseAfterTheTimeIsTheSameReminder() {
        val bob = "reminder Call Bob 2026-11-15T17:00, alert 2026-11-15T17:00"
        // Without it, and with it in front, on the head too.
        assertEquals(listOf(bob, bob), listOf("remind me to call Bob at 5", "please remind me to call Bob at 5").map { aloneCard(it) })
        val said = listOf("remind me to call Bob at 5 please", "remind me to call Bob at 5, please", "remind me at 5 to call Bob please",
            "remind me to call Bob at 5 pls")
        assertEquals(said.map { "$it → $bob" }, said.map { "$it → ${aloneCard(it)}" })
        val fr = "rappelle-moi d'appeler Bob à 17 h s'il te plaît"
        assertEquals("$fr → reminder Appeler Bob 2026-11-15T17:00, alert 2026-11-15T17:00", "$fr → ${aloneCard(fr)}")
    }

    // polish-rem-1-b: a follow-up turn after a reminder, "and … please", is its own reminder at its own time. Fails on the
    // head for "please", as above.
    @Test fun aFollowUpTurnIsItsOwnReminder() {
        assertEquals(listOf("reminder Call Bob 2026-11-15T17:00, alert 2026-11-15T17:00", "reminder Feed the cat 2026-11-15T18:00, alert 2026-11-15T18:00"),
            listOf("remind me to call Bob at 5 please", "and remind me to feed the cat at 6 please").map { aloneCard(it) })
    }

    // polish-rem-1-b (check 12g): "remind me to call Mom at 5 and Dad at 6" is two reminders, "Call Mom" at 17:00 and "Call
    // Dad" at 18:00: the second takes the first's verb. Fails on the head: the second piece is read with the lead only, so
    // its card is titled "Dad" (MultiAsk.kt:67-70).
    @Test fun callMomAtFiveAndDadAtSixIsTwoCalls() {
        val two = listOf("reminder Call Mom 2026-11-15T17:00, alert 2026-11-15T17:00", "reminder Call Dad 2026-11-15T18:00, alert 2026-11-15T18:00")
        val said = listOf("remind me to call Mom at 5 and Dad at 6", "remind me to call Mom at 5 and call Dad at 6")
        assertEquals(said.map { "$it → $two" }, said.map { "$it → ${cards(it)}" })
        val fr = "rappelle-moi d'appeler maman à 17 h et papa à 18 h"
        assertEquals("$fr → [reminder Appeler maman 2026-11-15T17:00, alert 2026-11-15T17:00, reminder Appeler papa 2026-11-15T18:00, alert 2026-11-15T18:00]",
            "$fr → ${cards(fr)}")
    }

    // polish-rem-1-b (check 12f): a reminder's opening words carry to the next piece wherever they stand, not only in the
    // first piece. Fails on the head: MultiAsk.kt:67 takes the lead from the first piece only ("add milk …"), so "to feed
    // the cat at 6" reads as nothing and split gives null.
    @Test fun aReminderLeadAfterAnotherAskStillCarries() {
        // Two pieces split, on the head too.
        val two = "add milk to the shopping list and remind me to call Bob at 5"
        assertEquals("$two → [list, reminder Call Bob 2026-11-15T17:00, alert 2026-11-15T17:00]", kindThenCards(two))
        val en = "add milk to the shopping list and remind me to call Bob at 5 and to feed the cat at 6"
        assertEquals("$en → [list, reminder Call Bob 2026-11-15T17:00, alert 2026-11-15T17:00, reminder Feed the cat 2026-11-15T18:00, alert 2026-11-15T18:00]",
            kindThenCards(en))
        val fr = "ajoute du lait à la liste de courses et rappelle-moi d'appeler Bob à 17 h et de nourrir le chat à 18 h"
        assertEquals("$fr → [list, reminder Appeler Bob 2026-11-15T17:00, alert 2026-11-15T17:00, reminder Nourrir le chat 2026-11-15T18:00, alert 2026-11-15T18:00]",
            kindThenCards(fr))
    }
}
