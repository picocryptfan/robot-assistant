// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.memory

import app.heyrobot.core.Prompt
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix-124-recall, Test Bench bug-everyday-b-1 and -4 on 1.2.3 (Pixel 8, phone-1.2.3-c): the phone's own words. "where's my
 * car" went to the model with the note and got "I don't have access to your personal location or vehicle information"; the
 * follow-up "How many people live there?" got no figure.
 */
class WhereIsRecallTest {
    private val now = 1_762_300_000_000L
    private var n = 0

    private fun saved(said: String): MemoryItem {
        val c = MemoryCommands.parse(said) as MemoryCommand.Remember
        n++
        return MemoryItem("m_where%04d".format(n), c.text, c.kind, language = c.language, createdAt = now - 60_000 + n)
    }

    private fun answer(question: String, items: List<MemoryItem>, s: MemorySettings = MemorySettings(), locked: Boolean = false): String? {
        val r = MemoryRouting.route(question, s, locked) { MemorySearch.find(it.about, items, now).isNotEmpty() } as? MemoryRoute.Run ?: return null
        val c = r.command as? MemoryCommand.Recall ?: return null
        val found = MemorySearch.find(c.about, items, now)
        val fr = c.language == "fr"
        return MemoryReplies.recallText(c.about, found, 0, fr, c.parking).render(Langs.of(if (fr) Lang.FR else Lang.EN))
    }

    private val items by lazy {
        listOf("remember my favourite food is pad thai", "remember I parked the car on level 3, row B",
            "souviens-toi que j'ai garé la voiture au niveau 3").map(::saved)
    }

    @Test fun wheresMyCarIsAnsweredFromMemoryNotByTheModel() {
        for (q in listOf("where's my car", "Where's my car?", "where’s my car", "where is my car", "where did I park", "where did I park the car"))
            answer(q, items).let { assertTrue("$q -> $it", it != null && it.contains("level 3")) }
        answer("où est ma voiture", items).let { assertTrue("$it", it != null && it.contains("niveau 3")) }
        answer("Où j'ai garé la voiture?", items).let { assertTrue("$it", it != null && it.contains("niveau 3")) }
    }

    /** fix-124-recall-b: nothing saved. "where did I park" keeps Robot's reply and says how to save one; "where's my car" routes as in 1.2.3. */
    @Test fun nothingSavedParkingSaysHowAndWheresMyRoutesAsBefore() {
        val pad = listOf(saved("remember my favourite food is pad thai"))
        for (none in listOf(emptyList(), pad)) {
            assertEquals("I don't remember anything about where you parked. Tell me where you parked and I'll remember it.", answer("where did I park", none))
            assertEquals("I don't remember anything about the car. Tell me where you parked and I'll remember it.", answer("Where did I park the car?", none))
            assertEquals("Je ne me souviens de rien sur l'endroit où tu t'es garé. Dis-moi où tu t'es stationné et je vais m'en souvenir.",
                answer("où j'ai garé", none)?.replace('\u00A0', ' ')?.replace('\u202F', ' ')?.replace('\u2019', '\''))
            for (q in listOf("where's my car", "Where is my car?", "où est ma voiture", "where's my phone", "où est mon téléphone"))
                assertNull("$q with nothing saved", answer(q, none))
        }
        // As 1.2.3 routed them: no router, the model answers.
        for (q in listOf("where's my car", "où est ma voiture", "where's my phone"))
            assertNull(q, MemoryRouting.route(q, MemorySettings(), locked = false))
        assertNull(answer("where's my phone", items))
    }

    /** fix-124-recall-b: "where's my lease" is a Files question (bug: memory took it once "where's my car" was memory's). */
    @Test fun filesClaimFirst() {
        val lease = items + saved("remember my lease ends in June")
        for (q in listOf("where's my lease", "Where is my lease?", "where's my warranty", "où est mon bail"))
            assertNull(q, MemoryRouting.route(q, MemorySettings(), locked = false) { true })
        assertNull(answer("where's my lease", lease))
        assertTrue(app.heyrobot.core.files.FilesRouter.route("where's my lease") != null ||
            app.heyrobot.core.ToolGroup.FILES in app.heyrobot.core.ToolRouter.route("where's my lease"))
    }

    @Test fun otherQuestionsStillGoToTheModel() {
        val s = MemorySettings()
        for (q in listOf("Tell me a joke", "what time is it", "where is the Eiffel Tower", "where's my nearest pharmacy", "where's my phone",
            "what do I like to eat most", "How many people live there?", "quelle heure est-il", "où est la tour Eiffel"))
            assertNull(q, MemoryRouting.route(q, s, locked = false))
        assertNull(MemoryRouting.route("where's my car", s.copy(useInAnswers = false), locked = false))
        assertFalse(MemoryRouting.route("where's my car", s.copy(on = false), locked = false) is MemoryRoute.Run)
        assertFalse(MemoryRouting.route("where's my car", s.copy(onLockScreen = false), locked = true) is MemoryRoute.Run)
    }

    // m25-1 (code-review-14): on the base "where's my <appointment>" is memory's whenever an item shares a word ("3" in "level 3"), so the calendar is never offered.
    @Test fun whereIsMyMeetingAsksTheCalendarNotMemory() {
        val more = items + saved("remember my gym locker is number 15")
        for (q in listOf("Where's my meeting at 3?", "where is my meeting at 3", "Where's my dentist appointment?", "Where is my doctor's appointment tomorrow?",
            "where's my reminder about the pills", "Where's my alarm for tomorrow morning?", "Où est ma réunion de 15 h ?",
            "où est mon rendez-vous chez le dentiste", "Où est mon rendez-vous de jeudi ?")) {
            assertNull("$q with an item that shares a word", answer(q, more))
            assertNull("$q whatever memory holds", MemoryRouting.route(q, MemorySettings(), locked = false) { true })
            assertTrue(q, app.heyrobot.core.ToolGroup.CALENDAR in app.heyrobot.core.ToolRouter.route(q))
        }
        // An alarm: ToolRouter has no alarm group (SET_ALARM is a tool its words ask for), still not memory's.
        for (q in listOf("where's my alarm", "Où est mon alarme ?")) {
            assertNull(q, MemoryRouting.route(q, MemorySettings(), locked = false) { true })
            assertTrue(q, app.heyrobot.core.ToolName.SET_ALARM in app.heyrobot.core.ToolRouter.asked(q))
        }
    }

    // m25-1 guard: parking stays memory's even when the ask names a time of day (CALENDAR has "morning" and « matin »); passes on the base.
    @Test fun parkingStaysMemorysWithATimeOfDay() {
        for ((q, said) in listOf("where did I park?" to "level 3", "Where did I park the car this morning?" to "level 3",
            "Où est-ce que j'ai garé la voiture ce matin ?" to "niveau 3"))
            answer(q, items).let { assertTrue("$q -> $it", it != null && it.contains(said)) }
    }

    // m25-1 round b (check-fix-cr-14-rem-8): null on f6a01e82b, since dated() drops the ask when any word is in CALENDAR (morning,
    // evening, weekend, Sunday, alarm, an ordinal, matin, soir), so Gemma gets a where-question about your things and refuses it
    // (the 1.2.3 bug fix-124-recall fixed). The thing asked about (pills, bag, car, dress, shoes, clock, key) isn't a calendar noun.
    @Test fun thingsNamedWithACalendarWordStayMemorys() {
        for (q in listOf("Where are my morning pills?", "Where's my weekend bag?", "Where's my car this morning?", "Where is my evening dress?",
            "Where are my Sunday shoes?", "Where's my alarm clock?", "Where's my 2nd key?", "Où sont mes pilules du matin ?",
            "Où est ma robe du soir ?", "Où est ma voiture ce soir ?", "Où sont mes souliers du dimanche ?")) {
            assertTrue(q, MemoryWhere.recall(q) != null)
            val r = MemoryRouting.route(q, MemorySettings(), locked = false) { true }
            assertTrue("$q -> $r", (r as? MemoryRoute.Run)?.command is MemoryCommand.Recall)
        }
        val pills = items + listOf("remember my morning pills are in the blue box", "souviens-toi que mes pilules du matin sont dans la boîte bleue").map(::saved)
        for ((q, said) in listOf("Where are my morning pills?" to "blue box", "Où sont mes pilules du matin ?" to "boîte bleue"))
            answer(q, pills).let { assertTrue("$q -> $it", it != null && it.contains(said)) }
    }

    // m25-1 round b guard: the thing asked about is itself a calendar noun (meeting, appointment, réunion, rendez-vous), with or
    // without a time word before it, so still not memory's whatever it holds (null on f6a01e82b; a fix that drops dated() fails it).
    @Test fun calendarNounsStillSkipMemory() {
        for (q in listOf("where's my meeting?", "Where's my morning meeting?", "When is my appointment?", "Where's my 2nd appointment?",
            "où est ma réunion ?", "Où est ma réunion du matin ?", "Où est mon rendez-vous du soir ?")) {
            assertNull(q, MemoryWhere.recall(q))
            assertNull(q, MemoryRouting.route(q, MemorySettings(), locked = false) { true })
        }
    }

    @Test fun aFollowUpAskingForAFigureGetsTheNote() {
        assertEquals(Prompt.FIGURE_NOTE, Prompt.figureNote("How many people live there?", followUp = true))
        assertEquals(Prompt.FIGURE_NOTE, Prompt.figureNote("Combien de gens vivent là?", followUp = true))
        assertEquals("", Prompt.figureNote("How many people live there?", followUp = false))
        for (q in listOf("Tell me a joke", "what time is it", "how many items are on my list", "combien j'ai de rendez-vous"))
            assertEquals(q, "", Prompt.figureNote(q, followUp = true))
    }
}
