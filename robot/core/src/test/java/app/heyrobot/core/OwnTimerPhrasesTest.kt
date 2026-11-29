// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnTimerPhrasesTest {
    private fun r(s: String, names: List<String> = emptyList(), ringing: List<String> = emptyList()) = OwnTimerPhrases.route(s, names, ringing)

    @Test fun setsNamedAndUnnamedInEnglish() {
        assertEquals(TimerCommand.Set("pasta", 540, false), r("Pasta timer nine minutes"))
        assertEquals(TimerCommand.Set("pasta", 540, false), r("set a pasta timer for 9 minutes"))
        assertEquals(TimerCommand.Set("eggs", 300, false), r("set a timer for 5 minutes for the eggs"))
        assertEquals(TimerCommand.Set("pasta", 540, false), r("set a 9 minute pasta timer"))
        assertEquals(TimerCommand.Set("bread", 5400, false), r("start a timer called bread for an hour and a half"))
        assertEquals(TimerCommand.Set("", 1500, false), r("set a timer for twenty five minutes"))
        assertEquals(TimerCommand.Set("", 5400, false), r("timer 1 hour 30 minutes"))
        assertEquals(TimerCommand.Set("", 300, false), r("set the timer to 5 minutes"))
    }

    @Test fun setsInFrench() {
        assertEquals(TimerCommand.Set("pâtes", 540, true), r("Minuterie pâtes neuf minutes"))
        assertEquals(TimerCommand.Set("pâtes", 540, true), r("mets une minuterie de 9 minutes pour les pâtes"))
        assertEquals(TimerCommand.Set("riz", 1800, true), r("lance une minuterie riz d'une demi-heure"))
        assertEquals(TimerCommand.Set("", 5400, true), r("minuterie de 1 h 30"))
        assertEquals(TimerCommand.Set("", 1260, true), r("mets une minuterie de vingt et une minutes"))
    }

    @Test fun setsTheWholeLengthYouSaid() {
        // review-143-rc2-d item 2: a correction, minutes and seconds, a decimal: the whole length, and no number in the name.
        assertEquals(TimerCommand.Set("", 900, false), r("Set a timer for 10 minutes, no, 15"))
        assertEquals(TimerCommand.Set("", 900, false), r("Set a timer for 10 minutes, no, 15 minutes"))
        assertEquals(TimerCommand.Set("", 150, false), r("Set a timer for 2 minutes 30"))
        assertEquals(TimerCommand.Set("", 4800, false), r("Set a timer for 1 hour 20"))
        assertEquals(TimerCommand.Set("", 5400, false), r("Set a timer for 1.5 hours"))
        assertEquals(TimerCommand.Set("", 5400, false), r("Set a timer for an hour and a half"))
        assertEquals(TimerCommand.Set("", 900, true), r("Mets une minuterie de 10 minutes, non, 15"))
        assertEquals(TimerCommand.Set("", 150, true), r("Mets une minuterie de 2 minutes 30"))
        assertEquals(TimerCommand.Set("", 4800, true), r("Mets une minuterie de 1 heure 20"))
        assertEquals(TimerCommand.Set("", 5400, true), r("Mets une minuterie de 1,5 heure"))
        assertEquals(TimerCommand.Set("", 5400, true), r("Mets une minuterie d'une heure et demie"))
        // Words Robot can't read whole go to the model.
        assertEquals(null, r("Set a timer for 1 hour twenty"))
        assertEquals(null, r("Set a timer for 5 minutes for 2"))
    }

    @Test fun leavesOtherRequestsToTheRest() {
        assertNull(r("set a timer for 5 minutes and turn on the flashlight"))
        assertNull(r("remind me in 5 minutes to check the timer"))
        assertNull(r("how long is the drive to Halifax", listOf("pasta")))
        assertNull(r("stop the music", listOf("pasta")))
        assertNull(r("cancel my alarm", listOf("pasta")))
        assertNull(r("stop", listOf("pasta")))
        assertNull(r("how much time is left on my timer"))
        assertNull(r("set an alarm for 7"))
    }

    @Test fun asksHowLong() {
        val n = listOf("pasta", "pâtes", "")
        assertEquals(TimerCommand.Left("pasta", false), r("How long on the pasta?", n))
        assertEquals(TimerCommand.Left("pasta", false), r("how long until the pasta is done", n))
        assertEquals(TimerCommand.Left("", false), r("how much time is left on my timer", n))
        assertEquals(TimerCommand.Left("pâtes", true), r("il reste combien de temps pour les pâtes ?", n))
        assertEquals(TimerCommand.Left("", true), r("combien de temps reste-t-il à ma minuterie", n))
    }

    @Test fun cancels() {
        val n = listOf("pasta", "rice")
        assertEquals(TimerCommand.Cancel("pasta", false), r("cancel the pasta timer", n))
        assertEquals(TimerCommand.Cancel("rice", false), r("stop the rice", n))
        assertEquals(TimerCommand.Cancel("", false), r("cancel the timer", n))
        assertEquals(TimerCommand.Cancel(TimerCommand.ALL, false), r("cancel all my timers", n))
        assertEquals(TimerCommand.Cancel("bread", false), r("cancel the bread timer", n))
        assertEquals(TimerCommand.Cancel("pâtes", true), r("annule la minuterie des pâtes", listOf("pâtes")))
    }

    @Test fun stopsOnlyWhileOneRings() {
        val n = listOf("pasta", "rice")
        assertEquals(TimerCommand.Stop("", false), r("stop", n, listOf("pasta")))
        assertEquals(TimerCommand.Stop("", false), r("Stop the timer.", n, listOf("pasta")))
        assertEquals(TimerCommand.Stop("pasta", false), r("stop the pasta timer", n, listOf("pasta")))
        assertEquals(TimerCommand.Cancel("rice", false), r("cancel the rice timer", n, listOf("pasta")))
        assertEquals(TimerCommand.Stop("", true), r("Arrête !", n, listOf("pasta")))
        assertEquals(TimerCommand.Stop("", true), r("c'est bon", n, listOf("pasta")))
    }

    // fix-cr-14-rem-2 item 1 (m05-2, m15-3): "all" while one rings is every timer. On the base stop() turns Cancel(ALL) into
    // Stop(""), so only the ringing one is silenced and the running ones ring later.
    @Test fun cancelsAllWhileOneRings() {
        val n = listOf("eggs", "pasta", "rice")
        for (s in listOf("cancel all my timers", "cancel all timers", "Hey Robot, cancel all of my timers please", "stop all timers",
            "delete all the timers", "cancel all my timer"))
            assertEquals(s, TimerCommand.Cancel(TimerCommand.ALL, false), r(s, n, listOf("eggs")))
        for (s in listOf("annule toutes mes minuteries", "Annule toutes les minuteries.", "arrête toutes les minuteries", "annule tous les minuteurs"))
            assertEquals(s, TimerCommand.Cancel(TimerCommand.ALL, true), r(s, n, listOf("eggs")))
        // Two ringing at once: still all of them.
        assertEquals(TimerCommand.Cancel(TimerCommand.ALL, false), r("cancel all my timers", n, listOf("eggs", "pasta")))
    }

    // Guard for item 1 (passes on the base): "the timer", or the ringing one by name, still only stops the ring.
    @Test fun stopStaysForTheRingingOne() {
        val n = listOf("eggs", "pasta")
        assertEquals(TimerCommand.Stop("", false), r("stop the timer", n, listOf("eggs")))
        assertEquals(TimerCommand.Stop("", false), r("cancel the timer", n, listOf("eggs")))
        assertEquals(TimerCommand.Stop("eggs", false), r("cancel the eggs timer", n, listOf("eggs")))
        assertEquals(TimerCommand.Stop("", true), r("arrête la minuterie", n, listOf("eggs")))
        assertEquals(TimerCommand.Cancel(TimerCommand.ALL, false), r("cancel all my timers", n))
    }

    /** Read whole, or left to the model: never part of the number as the length and the rest as a name. */
    private fun wholeOrModel(s: String, seconds: Long, french: Boolean) {
        val c = r(s)
        assertTrue("$s: $c", c == null || c == TimerCommand.Set("", seconds, french))
    }

    // fix-cr-14-rem-2 item 2 (m15-1): seventy and eighty are numbers. On the base NUM has neither, so "seventy five minutes"
    // reads "five minutes" and names the timer "seventy" (it rings 70 minutes early); TENS lacks 90, so "ninety five" goes nowhere.
    @Test fun readsSeventyEightyAndNinetySomething() {
        assertEquals(TimerCommand.Set("", 4500, false), r("set a timer for seventy five minutes"))
        assertEquals(TimerCommand.Set("", 4500, false), r("set a timer for seventy-five minutes"))
        assertEquals(TimerCommand.Set("", 4200, false), r("set a timer for seventy minutes"))
        assertEquals(TimerCommand.Set("", 85, false), r("set a timer for eighty five seconds"))
        assertEquals(TimerCommand.Set("", 4800, false), r("timer eighty minutes"))
        assertEquals(TimerCommand.Set("", 5700, false), r("set a timer for ninety five minutes"))
        assertEquals(TimerCommand.Set("roast", 4500, false), r("set a roast timer for seventy five minutes"))
    }

    // fix-cr-14-rem-2 item 2 (m15-1): a number word Robot can't read is the model's, never a name. On the base "hundred" and
    // « cent » aren't number words, so these set 20 minutes (or seconds) named "hundred" and « cent ».
    @Test fun numberWordsItCantReadAreNeverAName() {
        wholeOrModel("set a timer for a hundred twenty minutes", 7200, false)
        wholeOrModel("set a timer for hundred twenty seconds", 120, false)
        wholeOrModel("minuterie de cent vingt minutes", 7200, true)
    }

    // fix-cr-14-rem-2 item 2 (m15-1), the model's path (own timers off): keep() put set()'s reading over the model's right
    // length. On the base it gives 300 s named "seventy", 5 s named "eighty", 1200 s named "hundred" and « cent ».
    @Test fun keepsTheModelsLengthForNumberWords() {
        assertEquals(Action.SetTimer(4500), OwnTimerPhrases.keep(Action.SetTimer(4500), "set a timer for seventy five minutes"))
        assertEquals(Action.SetTimer(85), OwnTimerPhrases.keep(Action.SetTimer(85), "set a timer for eighty five seconds"))
        assertEquals(Action.SetTimer(7200), OwnTimerPhrases.keep(Action.SetTimer(7200), "set a timer for a hundred twenty minutes"))
        assertEquals(Action.SetTimer(7200), OwnTimerPhrases.keep(Action.SetTimer(7200), "mets une minuterie de cent vingt minutes"))
    }

    // Guard for item 2 (passes on the base): French 70 to 99 read whole or go to the model, never as their last part (15).
    @Test fun frenchSeventyToNinetyNeverReadInPart() {
        wholeOrModel("mets une minuterie de soixante-quinze minutes", 4500, true)
        wholeOrModel("minuterie de soixante-dix minutes", 4200, true)
        wholeOrModel("mets une minuterie de quatre-vingt-cinq minutes", 5100, true)
        wholeOrModel("minuterie de quatre-vingts minutes", 4800, true)
        wholeOrModel("minuterie de quatre-vingt-dix secondes", 90, true)
    }

    // fix-cr-14-rem-2 item 3 (s01-3): « jusqu'à 15 h 30 » is a time of day, the model's. On the base « à » loses its accent and
    // joins the connecting words, so each sets a timer of that many hours (15 h 30: 15.5 hours), named "jusqu" or « vers ».
    // The last is typed without the accent.
    @Test fun aClockTimeInFrenchGoesToTheModel() {
        for (s in listOf("Mets une minuterie jusqu'à 15 h 30", "mets une minuterie à 15 h 30", "Mets une minuterie jusqu'à quinze heures",
            "minuterie jusqu'à 16 h", "mets une minuterie vers 16 h", "mets une minuterie jusqu'à 9 h", "mets une minuterie jusqu'à 15 heures 30",
            "Mets une minuterie jusqu'a 15 h 30"))
            assertNull(s, r(s, listOf("pâtes")))
    }

    // fix-cr-14-rem-2 item 3 (s01-3), the model's path: the model's 2 hours (13:30 to 15:30) stay. On the base keep() puts
    // 15.5 hours named "jusqu" in their place.
    @Test fun keepsTheModelsLengthForAClockTime() {
        assertEquals(Action.SetTimer(7200), OwnTimerPhrases.keep(Action.SetTimer(7200), "Mets une minuterie jusqu'à 15 h 30"))
    }

    // Guard for item 3 (passes on the base): a length after « de », « pour », "for" or English "a" is still a length.
    @Test fun lengthsBesideTheClockTimeRuleStay() {
        assertEquals(TimerCommand.Set("", 900, true), r("mets une minuterie de 15 minutes"))
        assertEquals(TimerCommand.Set("", 900, false), r("set a timer for 15 minutes"))
        assertEquals(TimerCommand.Set("", 900, false), r("a timer for 15 minutes"))
        assertEquals(TimerCommand.Set("", 7200, false), r("set a 2 hour timer"))
        assertEquals(TimerCommand.Set("", 3600, false), r("set a 1 h timer"))
        assertEquals(TimerCommand.Set("", 7200, true), r("mets une minuterie de 2 h"))
        assertEquals(TimerCommand.Set("", 5400, true), r("minuterie pour 1 h 30"))
    }

    // fix-143-tim-c (phone-143-rc9 TIM-3): one of Robot's own timers running, "Set another for 2 hours for the roast" got the
    // model's card, nothing set, the name dropped. "Another" with a length and a name is a second timer by Robot's own words.
    @Test fun anotherWithALengthAndANameWhileATimerRunsIsASecondNamedTimer() {
        val running = listOf("")
        for (q in listOf("Set another for 2 hours for the roast", "set another timer for 2 hours for the roast",
            "Another one for two hours for the roast", "start another 2 hour timer for the roast"))
            org.junit.Assert.assertEquals(q, TimerCommand.Set("roast", 7200, false), OwnTimerPhrases.route(q, running, emptyList()))
        for (q in listOf("Mets-en une autre de 2 heures pour le rôti", "une autre minuterie de deux heures pour le rôti",
            "Lance une autre minuterie de 2 h pour le rôti"))
            org.junit.Assert.assertEquals(q, TimerCommand.Set("rôti", 7200, true), OwnTimerPhrases.route(q, running, emptyList()))
    }

    @Test fun aTypoInAnotherStillSetsTheSecondTimer() {
        org.junit.Assert.assertEquals(TimerCommand.Set("roast", 7200, false), OwnTimerPhrases.route("Set anothr for 2 hours for the roast", listOf(""), emptyList()))
    }
}
