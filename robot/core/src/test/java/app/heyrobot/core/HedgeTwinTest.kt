// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// fix-143-lows (review-fix-142-lows-b L2): a hedge the question asks to translate, and its translation as the reply, is
// an answer for every PHRASES entry with a twin in the other language; any other hedge in the reply still counts.
class HedgeTwinTest {
    @Test fun translatedHedgesAreAnswers() {
        val pairs = listOf(
            "how do I say I am unable to come in French" to "Je ne suis pas en mesure de venir.",
            "how do you say as an AI in French" to "En tant qu'IA.",
            "translate I don't have access to the internet into French" to "Je n'ai pas accès à Internet.",
            "how do I say I don't have the means to pay in French" to "Je n'ai pas les moyens de payer.",
            "how do I say I don't have any information in French" to "Je n'ai pas d'informations.",
            "how do I say I won't be able to come in French" to "Je ne pourrai pas venir.",
            "comment dit-on je suis incapable en anglais" to "I am unable to.",
            "comment dire je n'ai pas accès à internet en anglais" to "I don't have access to the internet.",
            "comment dit-on en tant qu'IA en anglais" to "As an AI.",
            // fix-143-lows-b: "unable" and "can't" are one twin; the twins are as wide as PHRASES.
            "how do I say I am unable to come in French" to "Je ne peux pas venir.",
            "comment dit-on je suis incapable en anglais" to "I can't.",
            "how do I say I can't come in French" to "Je ne suis pas capable de venir.",
            "how do I say I don't have the information in French" to "Je n'ai pas l'information.",
            "how do I say I don't have the information in French" to "Je ne dispose pas d'informations.",
            "comment dit-on je ne dispose pas d'informations en anglais" to "I don't have the information.",
            "how do I say I don't have real time access in French" to "Je n'ai pas accès.",
        )
        for ((q, r) in pairs) assertFalse("$q -> $r", Hedge.detect(r, q))
    }

    @Test fun otherHedgesStillCount() {
        assertTrue(Hedge.detect("I don't know.", "how do I say I am unable to come in French"))
        assertTrue(Hedge.detect("Je ne sais pas.", "how do you say as an AI in French"))
        assertTrue(Hedge.detect("As an AI, I can't help with that.", "how do I say I don't have any information in French"))
        assertTrue(Hedge.detect("Je ne sais pas.", "how do I say I don't have the information in French"))
        assertTrue(Hedge.detect("As an AI, I don't know.", "how do I say I am unable to come in French"))
    }

    // fix-143-lows-c (review-fix-143-lows-b Medium): only the twin in the other language from the question's is its
    // translation; a hedge in the question's own language is still a hedge.
    @Test fun sameLanguageHedgesStillCount() {
        assertTrue(Hedge.detect("I'm unable to access your bank app.", "I can't log in to my bank app, what do I do?"))
        assertTrue(Hedge.detect("I don't have access to real-time train schedules.",
            "I don't have the timetable, when does the next train to Halifax leave?"))
        assertTrue(Hedge.detect("Je n'ai pas accès aux horaires en temps réel.",
            "je n'ai pas les horaires du bus, quand passe le prochain à Halifax?"))
    }
}
