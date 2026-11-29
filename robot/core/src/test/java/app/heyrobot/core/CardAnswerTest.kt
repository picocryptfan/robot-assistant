// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Settings › Safety & privacy › "Answer cards by voice": a plain yes or no to the waiting card, and nothing else. */
class CardAnswerTest {
    @Test fun yesInEnglishAndFrench() {
        for (s in listOf("yes", "Yes.", "yeah", "yep, do it", "Do it", "go ahead", "Go ahead please", "send it", "Send it!", "okay, send it", "sure",
                "yes please", "hey robot, yes", "Robot, do it", "oui", "Oui !", "envoie", "envoie-le", "vas-y", "d'accord", "oui, envoie", "fais-le",
                "c'est bon", "go for it", "Yes, thank you")) {
            assertEquals(s, CardAnswer.Kind.YES, CardAnswer.of(s))
        }
    }

    @Test fun noReusesTheCancelWords() {
        for (s in listOf("no", "No.", "nope", "cancel", "Cancel that", "never mind", "nevermind", "no thanks", "non", "non merci", "annule", "annule ça",
                "forget it", "stop", "hey robot, cancel", "wait, cancel")) {
            assertEquals(s, CardAnswer.Kind.NO, CardAnswer.of(s))
        }
    }

    @Test fun anythingMoreIsNeither() {
        for (s in listOf("", "  ", "yes but at 5", "send it to Sam", "do it tomorrow", "no problem see you soon", "what is this", "set a timer",
                "yes yes yes yes yes yes yes yes yes", "go to the store", "okay so what does it say")) {
            assertNull(s, CardAnswer.of(s))
        }
        // A wake phrase of your own in front still counts.
        assertEquals(CardAnswer.Kind.YES, CardAnswer.of("computer, yes", listOf("computer")))
    }

    private fun reply(text: String, card: CardAnswer.Waiting = CardAnswer.Waiting(), voiceCards: Boolean = true, voiceYesPersonal: Boolean = false,
        spoken: Boolean = true) = CardAnswer.reply(text, card, voiceCards, voiceYesPersonal, spoken)

    /** A plain card: yes confirms, no declines, a card with one choice takes it; anything else isn't an answer. */
    @Test fun aPlainCardTakesYesOrNo() {
        assertEquals(CardAnswer.Reply(CardAnswer.Does.CONFIRM), reply("yes"))
        assertEquals(CardAnswer.Reply(CardAnswer.Does.CONFIRM), reply("oui, envoie", spoken = false))
        assertEquals(CardAnswer.Reply(CardAnswer.Does.DECLINE), reply("no"))
        assertEquals(CardAnswer.Reply(CardAnswer.Does.CHOOSE_ONLY), reply("do it", CardAnswer.Waiting(choices = 1)))
        assertEquals(null, reply("send it to Sam"))
        assertEquals(null, reply(""))
        assertEquals(CardAnswer.PROMPT, CardAnswer.prompt(CardAnswer.Waiting()))
    }

    /**
     * Names learned from Cheogram, not being sure who (several people, a near match, a number the model wrote), and the
     * nearest place's first-use card need a tap: a yes says why, a no or cancel still declines.
     */
    @Test fun aCardThatNeedsATapTakesOnlyNo() {
        for ((why, words) in listOf(AskWhy.LEARNED to CardAnswer.TAP_LEARNED, AskWhy.WHO to CardAnswer.TAP_UNSURE, AskWhy.ONLINE to CardAnswer.TAP_ONLINE)) {
            for (choices in listOf(0, 1, 3)) {
                val card = CardAnswer.Waiting(choices = choices, tapFor = why)
                assertEquals("$why $choices", CardAnswer.Reply(CardAnswer.Does.TAP, words), reply("yes", card))
                assertEquals("$why $choices", CardAnswer.Reply(CardAnswer.Does.TAP, words), reply("yes", card, spoken = false))
                assertEquals("$why $choices", CardAnswer.Reply(CardAnswer.Does.TAP, words), reply("yes", card, voiceYesPersonal = true))
                for (no in listOf("no", "cancel", "never mind", "annule")) assertEquals(no, CardAnswer.Reply(CardAnswer.Does.DECLINE), reply(no, card))
            }
            assertEquals("$words Or say no.", CardAnswer.prompt(CardAnswer.Waiting(tapFor = why)))
        }
        // Several choices without a reason of their own (which app's cache): tap the one meant.
        assertEquals(CardAnswer.Reply(CardAnswer.Does.TAP, CardAnswer.TAP_ONE), reply("yes", CardAnswer.Waiting(choices = 2)))
        assertEquals("Tap the one you mean on the card, or say no.", CardAnswer.prompt(CardAnswer.Waiting(choices = 2)))
        // The reason a card needs a tap, from why it shows (a learned name first).
        assertEquals(null, CardAnswer.tapFor(emptySet()))
        assertEquals(null, CardAnswer.tapFor(setOf(AskWhy.PICK, AskWhy.DELETE)))
        assertEquals(AskWhy.WHO, CardAnswer.tapFor(setOf(AskWhy.WHO, AskWhy.PICK)))
        assertEquals(AskWhy.LEARNED, CardAnswer.tapFor(setOf(AskWhy.WHO, AskWhy.LEARNED)))
        assertEquals(AskWhy.ONLINE, CardAnswer.tapFor(setOf(AskWhy.ONLINE)))
    }

    /** What a tap would send to a helper: a yes needs "Voice yes can send personal content". */
    @Test fun personalContentNeedsItsOwnSwitch() {
        val card = CardAnswer.Waiting(personal = true, confirm = "Share with Claude")
        assertEquals(CardAnswer.Reply(CardAnswer.Does.TAP, "Tap Share with Claude to share it."), reply("yes", card))
        assertEquals(CardAnswer.Reply(CardAnswer.Does.CONFIRM), reply("yes", card, voiceYesPersonal = true))
        assertEquals(CardAnswer.Reply(CardAnswer.Does.DECLINE), reply("no", card))
    }

    /** "Answer cards by voice" off: nothing spoken answers a card (no included); a typed answer still does. */
    @Test fun voiceOffLeavesTypedAnswers() {
        assertEquals(null, reply("yes", voiceCards = false))
        assertEquals(null, reply("no", voiceCards = false))
        assertEquals(CardAnswer.Reply(CardAnswer.Does.CONFIRM), reply("yes", voiceCards = false, spoken = false))
        assertEquals(CardAnswer.Reply(CardAnswer.Does.DECLINE), reply("no", voiceCards = false, spoken = false))
    }

    // fix-143-tim-c (phone-143-rc9 TIM-3): a card left waiting, then "How long is left?": a new ask (the panel declines the card
    // and asks it right after), answered by Robot's own timers; a yes or a no still answers the card.
    @Test fun aNewAskWhileACardWaitsIsNotItsAnswer() {
        for (q in listOf("How long is left?", "What timers do I have?", "Combien de temps il reste ?", "Set another for 2 hours for the roast"))
            org.junit.Assert.assertTrue(q, CardAnswer.newAsk(q))
        for (q in listOf("yes", "no", "oui", "non", "", "  ")) org.junit.Assert.assertFalse(q, CardAnswer.newAsk(q))
        assertEquals(app.heyrobot.core.TimerCommand.Left("", false), app.heyrobot.core.OwnTimerPhrases.route("How long is left?", listOf(""), emptyList()))
    }

    // fix-143-tim-d (check-fix-143-tim-c High 1, the medium): a card waiting, and what a person says to it, typed or after "hey
    // robot". A yes in everyday words answers it or leaves it waiting; a pause or a question about the card leaves it waiting;
    // none declines it (nothing sent, called or written) or goes to the model as a new ask. rc9's fix stays: a clear new ask is one.
    @Test fun aYesInEverydayWordsOrAPauseNeverDeclinesTheCard() {
        val wake = listOf("hey robot")
        for (q in listOf("um", "Wait", "hey robot", "Hey robot.", "who's it to?", "read it again",
            "yeah that's fine", "yes send it to her", "Yeah, that's fine.", "perfect", "hey robot, yeah that's fine", "hey robot yes send it to her",
            "yeah thats fine", "yeh", "yess send it to her", // typos and a half-heard yes
            "oui c'est ça", "Ouais, envoie-lui.", "euh", "attends", "c'est pour qui ?")) {
            org.junit.Assert.assertFalse("$q: declines the card and goes to the model", CardAnswer.newAsk(q, wake))
            org.junit.Assert.assertFalse("$q: read as a no", CardAnswer.of(q, wake)?.name == "NO")
        }
        for (q in listOf("Set another for 2 hours for the roast", "How long is left?", "what time is it", "Quelle heure est-il ?"))
            org.junit.Assert.assertTrue("$q: a new ask, never blocked by the card", CardAnswer.newAsk(q, wake))
        for (q in listOf("no", "non")) assertEquals(q, "NO", CardAnswer.of(q, wake)?.name)
    }

    // fix-143-tim-e (check-fix-143-tim-d 1 and 2): a message card waiting, then what a person says, typed or after "hey robot".
    private val card = CardAnswer.Waiting(say = null, tapFor = null)

    @Test fun aClearNewAskThatStartsWithAYesOrAsksWhoIsANewAsk() {
        val wake = listOf("hey robot")
        for (q in listOf("OK, set another for 2 hours for the roast", "Okay robot, how long is left?", "Right, what time is it?", "Go back",
            "D'accord, quelle heure est-il ?", "Remind me again at 5", "Who's calling?", "Qu'est-ce qui joue ce soir ?",
            "Combien de temps encore ?", "hey robot, okay, how long is left?", "Yeah, what timers do I have?", "Wait, what time is it?")) {
            org.junit.Assert.assertTrue("$q: a new ask (the card is declined, the ask runs)", CardAnswer.newAsk(q, wake))
            org.junit.Assert.assertNull("$q: nothing sent", CardAnswer.of(q, wake))
        }
    }

    @Test fun aNoAfterAPauseDeclinesTheCard() {
        val wake = listOf("hey robot")
        for (q in listOf("Wait, no", "Hold on, no", "Attends, non", "yeah no", "Yeah, no.", "hey robot, wait, no", "Hang on, no thanks")) {
            assertEquals(q, CardAnswer.Kind.NO, CardAnswer.of(q, wake))
            assertEquals(q, CardAnswer.Does.DECLINE, CardAnswer.reply(q, card, voiceCards = true, voiceYesPersonal = false, spoken = true, wakePhrases = wake)?.does)
            org.junit.Assert.assertFalse(q, CardAnswer.newAsk(q, wake))
        }
    }

    @Test fun whatWaitsTodayStillWaitsAndOnlyAPlainYesConfirms() {
        val wake = listOf("hey robot")
        for (q in listOf("yes send it to her", "oui c'est ça", "um", "wait", "hey robot", "Hey robot.", "who's it to?", "c'est pour qui ?", "",
            "Who is it for?", "read it again", "yeah that's fine", "Ouais, envoie-lui.", "yess send it to her", "say that again please")) {
            org.junit.Assert.assertFalse("$q: the card waits", CardAnswer.newAsk(q, wake))
            org.junit.Assert.assertNotEquals("$q: never a no", CardAnswer.Kind.NO, CardAnswer.of(q, wake))
            org.junit.Assert.assertNotEquals("$q: never sent", CardAnswer.Does.CONFIRM,
                CardAnswer.reply(q, card, voiceCards = true, voiceYesPersonal = false, spoken = true, wakePhrases = wake)?.does)
        }
        assertEquals(CardAnswer.Does.CONFIRM, CardAnswer.reply("yes", card, voiceCards = true, voiceYesPersonal = false, spoken = true)?.does)
    }

    // fix-143-tim-f (check-fix-143-tim-e 1 and 2): a message card waiting, then a question about it, typed and after "hey robot".
    private fun waits(q: String, wake: List<String>) {
        org.junit.Assert.assertFalse("$q: the card waits (not declined, the text kept)", CardAnswer.newAsk(q, wake))
        org.junit.Assert.assertNotEquals("$q: never a no", CardAnswer.Kind.NO, CardAnswer.of(q, wake))
        org.junit.Assert.assertNotEquals("$q: never sent", CardAnswer.Does.CONFIRM,
            CardAnswer.reply(q, card, voiceCards = true, voiceYesPersonal = false, spoken = true, wakePhrases = wake)?.does)
    }

    @Test fun aQuestionAboutTheCardKeepsItWaiting() {
        val wake = listOf("hey robot")
        for (q in listOf("Can you read that again?", "Could you repeat that?", "Tell me again", "Sorry, who?", "Who are you sending it to?",
            "Who did you say?", "Say it again slowly", "Tu peux relire ?", "Peux-tu répéter ?", "Tu l'envoies à qui ?",
            "Can you say that again?", "Would you read it again, please?", "Who are you texting?", "Vous pouvez répéter ?",
            "Pouvez-vous relire le message ?", "Tu as dit qui ?")) {
            waits(q, wake)
            waits("hey robot, $q", wake)
        }
    }

    @Test fun aYesOrPauseThenALoneQuestionWordKeepsItWaiting() {
        val wake = listOf("hey robot")
        for (q in listOf("Wait, what?", "Okay, what?", "Hold on, how?", "Attends, quoi ?", "Yeah, what?", "Euh, attends, comment ?")) {
            waits(q, wake)
            waits("hey robot, $q", wake)
        }
        // A whole ask after the pause is still one.
        for (q in listOf("Wait, what time is it?", "Okay, how long is left?", "Attends, quelle heure est-il ?"))
            org.junit.Assert.assertTrue("$q: a new ask", CardAnswer.newAsk(q, wake))
    }

    // fix-143-tim-g (check-fix-143-tim-f 1): a message card waiting, a question about it in a person's own words, typed and after
    // "hey robot": the card waits, the text kept, nothing sent.
    @Test fun aQuestionAboutTheCardInYourOwnWordsKeepsItWaiting() {
        val wake = listOf("hey robot")
        for (q in listOf("Who did I send it to?", "Who am I texting?", "Read it back to me", "Come again?", "Who's it to exactly?",
            "Say it again in French", "C'est pour qui déjà ?", "Tu l'envoies à qui déjà ?")) {
            waits(q, wake)
            waits("hey robot, $q", wake)
        }
    }

    // fix-143-tim-g (check-fix-143-tim-f 2): a message card waiting, asking to hear it again: the card waits, nothing sent.
    @Test fun askingToHearTheCardAgainKeepsItWaiting() {
        val wake = listOf("hey robot")
        for (q in listOf("What did you say?", "What was that?", "What?", "Sorry?", "Sorry, what?", "Um, what?", "Pardon?", "Comment ?",
            "Quoi ?", "Tu as dit quoi ?", "Qu'est-ce que tu as dit ?", "Redis-moi ça", "Tu peux redire ?")) {
            waits(q, wake)
            waits("hey robot, $q", wake)
        }
    }

    // fix-143-tim-h (check-fix-143-tim-g 1 and 4, tim-f 3): a message card waiting, then a clear new ask with "who", "again",
    // « qui », « encore » or « dit » and no word about the card, typed and after "hey robot": it runs, the card declined as rc9 did.
    private fun runs(q: String, wake: List<String>) {
        org.junit.Assert.assertTrue("$q: a new ask (the card is declined, the ask runs)", CardAnswer.newAsk(q, wake))
        org.junit.Assert.assertNull("$q: nothing sent", CardAnswer.of(q, wake))
        org.junit.Assert.assertNotEquals("$q: never sent", CardAnswer.Does.CONFIRM,
            CardAnswer.reply(q, card, voiceCards = true, voiceYesPersonal = false, spoken = true, wakePhrases = wake)?.does)
    }

    @Test fun aClearNewAskWithWhoOrAgainRuns() {
        val wake = listOf("hey robot")
        for (q in listOf("Who won the Stanley Cup?", "Who is the prime minister of Canada?", "What time is it again?",
            "OK, what's the weather again?", "Qu'est-ce qui se passe ce soir ?", "C'est qui le premier ministre ?",
            "Trouve-moi un resto qui est ouvert", "Comment on dit merci en espagnol ?",
            "Who called?", "Who texted me?", "Qui m'appelle ?", "Who's calling me?", "Who's texting me?")) {
            runs(q, wake)
            runs("hey robot, $q", wake)
        }
    }

    // fix-143-tim-h (check-fix-143-tim-g 2 and 3): asking to hear the card, a lone "who", "again", "how" or "why", and what waited
    // at 814293298: the card waits, the text kept, nothing sent. A lone question word asks about what Robot just showed; asking
    // anew costs a word, a declined card loses its text.
    @Test fun askingToHearTheCardOrALoneWordKeepsItWaiting() {
        val wake = listOf("hey robot")
        for (q in listOf("Read me the message", "Read me what you wrote", "What did I write?", "Lis-moi le message", "Lis-le-moi",
            "How?", "Why?", "Again?", "Sorry, who?", "Encore ?", "Who's it to?", "c'est pour qui ?", "Who did I send it to?", "Come again?",
            "What did you say?", "C'est pour qui déjà ?", "Redis-moi ça", "Tell me again", "Who did you say?", "Tu as dit qui ?")) {
            waits(q, wake)
            waits("hey robot, $q", wake)
        }
    }

    // fix-143-tim-i (check-fix-143-tim-h 1 and 5): a message card waiting, then a question about it, typed and after "hey robot":
    // the card waits, the text kept, nothing sent. These waited at 814293298 and were declined at d264c3426.
    @Test fun aQuestionAboutTheWaitingCardKeepsItWaiting() {
        val wake = listOf("hey robot")
        for (q in listOf("What's that again?", "What's the message again?", "What was it again?", "What number is that again?",
            "Again, please?", "Who's this for?", "À qui ?", "Pour qui ?", "C'est qui ?", "C'était pour qui ?", "C'est qui encore ?",
            "T'as dit quoi ?", "Ça dit quoi ?", "Encore une fois ?", "Qu'est-ce que j'ai écrit ?")) {
            waits(q, wake)
            waits("hey robot, $q", wake)
        }
    }

    // fix-143-tim-i (check-fix-143-tim-h 2, 3 and 4): a message card waiting, then Robot's own read asks and clear new asks whose
    // card words ("that", "said", "write", « le ») aren't what they ask about, typed and after "hey robot": it runs, the card
    // declined as at 814293298.
    @Test fun aReadAskOrANewQuestionWithACardWordRuns() {
        val wake = listOf("hey robot")
        for (q in listOf("Read me the news", "Read me my last note", "Lis-moi ma dernière note", "Lis le journal",
            "Who was the first person to walk on the moon?", "Who sang that song?", "Who's going to win tonight?",
            "Who said 'I think, therefore I am'?", "What should I write in a birthday card?", "What did Shakespeare write?")) {
            runs(q, wake)
            runs("hey robot, $q", wake)
        }
    }

    // fix-143-tim-j (check-fix-143-tim-i 1 to 5): a message card waiting, then a question about it with "just", "going",
    // "being", the name at the end, more words after "read me", or « il », « qu'il », « est-ce », « viens de dire », typed and
    // after "hey robot": the card waits, the text kept, nothing sent. Most waited at d264c3426; all were declined at 59bed4661.
    @Test fun aQuestionAboutTheWaitingCardInMoreWordsKeepsItWaiting() {
        val wake = listOf("hey robot")
        for (q in listOf("What did you just say?", "What was that you just said?",
            "Who's it going to?", "Who's that going to?", "Who is the message going to?", "Who's it being sent to?",
            "Read me the whole message", "Read me that one more time", "Read me what it says", "Lis-moi le message encore une fois",
            "Il dit quoi ?", "Qu'est-ce qu'il dit ?", "Il est pour qui ?", "Qui est-ce ?",
            "What did you say, Robot?", "What was that, Robot?", "Qu'est-ce que tu viens de dire ?")) {
            waits(q, wake)
            waits("hey robot, $q", wake)
        }
    }

    // fix-143-tim-j: their neighbours, clear new asks, still run, the card declined as at 59bed4661.
    @Test fun aNewAskNextToTheLongerCardQuestionsRuns() {
        val wake = listOf("hey robot")
        for (q in listOf("Who's going to win tonight?", "Read me the news", "Qui est-ce qui a gagné ?")) {
            runs(q, wake)
            runs("hey robot, $q", wake)
        }
    }

    // fix-143-tim-k (check-fix-143-tim-j 1, 2 and 4): a message card to Sam or Mom waiting, then a question about it that names
    // the contact, ends in "now", asks to read the draft or has the name in the middle, typed and after "hey robot": the card
    // waits, the text kept, nothing sent. These waited at d264c3426 and were declined from 59bed4661 to 2dca9f0ae.
    private fun waitsFor(q: String, wake: List<String>, to: String) {
        org.junit.Assert.assertFalse("$q (card to $to): the card waits (not declined, the text kept)", CardAnswer.newAsk(q, wake, listOf(to)))
        org.junit.Assert.assertNotEquals("$q: never a no", CardAnswer.Kind.NO, CardAnswer.of(q, wake))
        org.junit.Assert.assertNotEquals("$q: never sent", CardAnswer.Does.CONFIRM,
            CardAnswer.reply(q, card, voiceCards = true, voiceYesPersonal = false, spoken = true, wakePhrases = wake)?.does)
    }

    private fun runsFor(q: String, wake: List<String>, to: String) {
        org.junit.Assert.assertTrue("$q (card to $to): a new ask (the card is declined, the ask runs)", CardAnswer.newAsk(q, wake, listOf(to)))
        org.junit.Assert.assertNull("$q: nothing sent", CardAnswer.of(q, wake))
    }

    @Test fun aQuestionThatNamesTheContactOrAsksForTheDraftKeepsItWaiting() {
        val wake = listOf("hey robot")
        val rows = listOf("Sam" to listOf("What did you write to Sam?", "Who's that message for, Sam?", "Qu'est-ce que tu as écrit à Sam ?",
            "What was that just now?", "Read me the draft", "Read me back the draft", "Read me the reply", "Read me what you're sending",
            "Read me what I'm sending", "Read me what you've written", "Lis-moi le brouillon", "Lis-moi ma réponse",
            "Lis-moi ce que tu vas envoyer", "What did you say, Robot, please?"),
            "Mom" to listOf("What did you say to Mom?", "What was that just now?", "Read me the draft", "What did you say, Robot, please?"))
        for ((to, qs) in rows) for (q in qs) {
            waitsFor(q, wake, to)
            waitsFor("hey robot, $q", wake, to)
        }
    }

    // fix-143-tim-k: their neighbours and every new ask of the tim-h to tim-j rows still run with the card's name passed in.
    @Test fun aNewAskNextToTheDraftAndNameQuestionsRuns() {
        val wake = listOf("hey robot")
        for (q in listOf("Read me a story", "Read me the weather for tomorrow", "Read me the news", "Who's going to win tonight?",
            "Lis le journal", "Qui est-ce qui a gagné ?", "Qui est là ?",
            "Who won the Stanley Cup?", "Who is the prime minister of Canada?", "What time is it again?",
            "OK, what's the weather again?", "Qu'est-ce qui se passe ce soir ?", "C'est qui le premier ministre ?",
            "Trouve-moi un resto qui est ouvert", "Comment on dit merci en espagnol ?",
            "Who called?", "Who texted me?", "Qui m'appelle ?", "Who's calling me?", "Who's texting me?",
            "Read me my last note", "Lis-moi ma dernière note", "Who was the first person to walk on the moon?", "Who sang that song?",
            "Who said 'I think, therefore I am'?", "What should I write in a birthday card?", "What did Shakespeare write?")) {
            for (to in listOf("Sam", "Mom")) {
                runsFor(q, wake, to)
                runsFor("hey robot, $q", wake, to)
            }
        }
    }
}
