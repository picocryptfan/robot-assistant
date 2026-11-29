// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** 1.1.2: without the model, the time and a timer are still answered from your words (ClockAsk); nothing else is. */
class ClockAskTest {
    private val now = ZonedDateTime.of(2026, 10, 29, 19, 2, 0, 0, ZoneId.of("America/Halifax"))
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)

    @Test fun theTimeIsSaidFromThePhonesClock() {
        for (q in listOf("What time is it?", "what's the time", "Hey Robot, what time is it", "what time is it now please", "Tell me the time.")) {
            val a = ClockAsk.route(q, now) as ClockAsk.Answer.Say
            assertEquals(q, Lang.EN, a.lang)
            assertEquals(q, "It's 7:02, Thursday October 29.", a.text.en())
        }
        for (q in listOf("Quelle heure est-il ?", "quelle heure il est", "Il est quelle heure?", "Robot, c'est quelle heure", "Dis-moi l'heure s'il te plaît")) {
            val a = ClockAsk.route(q, now) as ClockAsk.Answer.Say
            assertEquals(q, Lang.FR, a.lang)
            assertEquals(q, "Il est ${BriefClock.fr(now.toLocalTime())}, jeudi 29 octobre.", a.text.render(fr))
        }
    }

    // review MF1: installed in Paris, so Paris is only Robot's guess at home; back in Halifax, the answer says so.
    @Test fun aGuessedHomeIsNamedAndSaysWhereToSetHome() {
        val paris = ZoneId.of("Europe/Paris")
        val halifax = ZoneId.of("America/Halifax")
        val guess = HomeTime().seen(paris)
        assertEquals(true, guess.guessed)
        val here = ZonedDateTime.of(2026, 11, 13, 17, 30, 0, 0, halifax)
        val there = java.time.LocalTime.of(22, 30)
        val en = ClockAsk.home("What time is it at home?", here, guess.zone(), guess.guessed)!!
        assertEquals(Lang.EN, en.lang)
        assertEquals("In Paris it's 10:30 p.m., Friday November 13. I guessed Paris is home. You can set your home in Settings, under Display.", en.text.en())
        val fr = ClockAsk.home("Quelle heure est-il à la maison ?", here, guess.zone(), guess.guessed)!!
        assertEquals(Lang.FR, fr.lang)
        assertEquals("À Paris, il est ${BriefClock.fr(there)}, vendredi 13 novembre. J’ai supposé que ta maison est à Paris. Tu peux la choisir dans Réglages, sous Affichage.",
            fr.text.render(this.fr))
        // In Paris, on the guessed home's clock: named too.
        val inParis = here.withZoneSameInstant(paris)
        assertEquals("Your phone is on Paris time. It's ${BriefClock.nowEn(there)}. I guessed Paris is home. You can set your home in Settings, under Display.",
            ClockAsk.home("what time is it at home", inParis, guess.zone(), guess.guessed)!!.text.en())
        assertEquals("Ton téléphone est à l’heure de Paris. Il est ${BriefClock.fr(there)}. J’ai supposé que ta maison est à Paris. Tu peux la choisir dans Réglages, sous Affichage.",
            ClockAsk.home("Il est quelle heure chez moi?", inParis, guess.zone(), guess.guessed)!!.text.render(this.fr))
        // The city comes in the answer's language from the caller (the phone's own names in the app).
        assertEquals(true, ClockAsk.home("quelle heure est-il à la maison", here, guess.zone(), true) { _, l -> if (l == Lang.FR) "Paris (FR)" else "?" }!!
            .text.render(this.fr).startsWith("À Paris (FR), il est"))
        // Once picked, home is yours: no guess said.
        val picked = guess.picked(paris)
        assertEquals("At home it's 10:30 p.m., Friday November 13.", ClockAsk.home("what time is it at home", here, picked.zone(), picked.guessed)!!.text.en())
    }

    @Test fun aTimerIsSetForTheLengthYouSaid() {
        val timers = mapOf("Set a timer for 10 minutes" to 600L, "hey robot set a timer for five minutes please" to 300L,
            "start a 20 minute timer" to 1200L, "timer for 30 seconds" to 30L, "Mets une minuterie de 10 minutes" to 600L,
            "mets une minuterie de dix minutes s'il te plaît" to 600L, "set a timer for 1 hour" to 3600L)
        val got = timers.keys.associateWith { q -> (ClockAsk.route(q, now) as? ClockAsk.Answer.Call)?.call }
        assertEquals(timers.mapValues { (_, s) -> RawToolCall(ToolName.SET_TIMER.id, mapOf("seconds" to s)) }, got)
    }

    @Test fun anythingElseIsLeftAlone() {
        for (q in listOf("", "set a timer", "set a timer for 10 minutes and text Sam", "what time does the store close", "time to go",
            "how long is left on my timer", "quelle heure ferme l'épicerie", "set an alarm for 7", "what's the weather", "timer")) {
            assertNull(q, ClockAsk.route(q, now))
        }
    }

    /** fix-cr-14c-steps (code-review-14c D3): the Quebec forms TIME_FR takes, and "back at home"; on 4a1a9d979 HOME_FR and
     *  HOME_EN lack them, so asksHome is false and home() is null. */
    @Test fun quebecAndBackAtHomeFormsAskTheHomeTime() {
        val paris = ZoneId.of("Europe/Paris")
        for (q in listOf("Quelle heure qu'il est à la maison ?", "Y est quelle heure à la maison ?", "C'est quelle heure chez nous ?",
                "T'as l'heure à la maison ?", "What time is it back at home?")) {
            assertEquals(q, true, ClockAsk.asksHome(q))
            assertEquals(q, true, ClockAsk.home(q, now, paris) != null)
        }
    }
}
