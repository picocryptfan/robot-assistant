// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.car.NavDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The step parser routines and skills share (1.1, moved out of RoutineRouter; RoutineRouterTest keeps its routines' cases):
 * the route phrases give maps_navigate home or work, never open_app (D4), and texts in Québec French.
 */
class StepPhrasesTest {
    private fun tool(name: String, vararg args: Pair<String, Any?>): RoutineStep =
        RoutineStep.Tool((ToolCalls.parse(RawToolCall(name, args.toMap())) as ParsedCall.Ok).action)

    private fun steps(text: String) = StepPhrases.steps(text).steps

    private val home = tool("maps_navigate", "destination" to "home")
    private val work = tool("maps_navigate", "destination" to "work")

    @Test fun theRouteHomeOrToWork() {
        for (t in listOf("open the route home", "the route home", "route home", "directions home", "navigate home", "take me home", "show me the route home",
                "ouvre l'itinéraire vers la maison", "l'itinéraire vers la maison", "ramène-moi à la maison", "ramène-moi chez nous"))
            assertEquals(t, listOf(home), steps(t))
        for (t in listOf("open the route to work", "directions to work", "take me to work", "navigate to work", "l'itinéraire vers le travail",
                "ouvre l'itinéraire vers le bureau", "amène-moi au travail"))
            assertEquals(t, listOf(work), steps(t))
        // Never an app called "route home".
        assertEquals(listOf(tool("open_app", "name" to "camera")), steps("open the camera"))
        assertEquals(listOf(tool("maps_navigate", "destination" to "the library")), steps("directions to the library"))
    }

    @Test fun theTeachingSentencesOfTheTestBench() {
        // SK1 and SK2.
        assertEquals(listOf(tool("send_text", "to" to "Sam", "message" to "on my way home"), home), steps("text Sam on my way home, then open the route home"))
        assertEquals(listOf(tool("send_text", "to" to "Sam", "message" to "I'm on my way"), home), steps("text Sam I'm on my way, then open the route home"))
        // SK4, with « pis » between two actions.
        assertEquals(listOf(tool("send_text", "to" to "Sam", "message" to "je m'en viens"), home),
            steps("texte à Sam que je m'en viens, pis ouvre l'itinéraire vers la maison"))
        assertEquals(listOf(tool("send_text", "to" to "Marie", "message" to "les pâtes sont prêtes")), steps("écris à Marie pour lui dire que les pâtes sont prêtes"))
        // SK3's first step.
        assertEquals(listOf(tool("set_timer", "seconds" to 720)), steps("set a timer for 12 minutes"))
    }

    @Test fun aPartNotUnderstoodIsNamedNeverGuessed() {
        val a = StepPhrases.steps("turn on the flashlight, then make it cozy")
        assertEquals(listOf(tool("flashlight", "on" to true)), a.steps)
        assertEquals(listOf("make it cozy"), a.unparsed)
        // « texte » without « que » is not a text yet.
        assertEquals(emptyList<RoutineStep>(), steps("texte Sam"))
    }

    @Test fun savedPlaceWordsExactlyInEnglishAndFrench() {
        for (w in listOf("home", "Home", "my home", "My home.", "la maison", "chez nous")) assertEquals(w, NavDestination.Home, SavedPlace.of(w))
        for (w in listOf("work", "my work", "le travail", "le bureau")) assertEquals(w, NavDestination.Work, SavedPlace.of(w))
        for (w in listOf("home depot", "my home town", "maison", "the office", "work out", "homes")) assertNull(w, SavedPlace.of(w))
        // The card says what opens.
        assertEquals("Open the route home in Organic Maps", Action.MapsNavigate("home").describe())
        assertEquals("Search Organic Maps for “home depot”, then tap Route", Action.MapsNavigate("home depot").describe())
    }

    // fix-cr-14-rem-3 (m17-2): an alarm or wake-up step at a bare 1 to 5 rings the next time the clock shows it, as a spoken
    // alarm (05:30, question 2); fails on the base, where resolve()'s trigger rule (1 to 5 is PM) sets 17:30 every run.
    @Test fun anAlarmStepAtABareOneToFiveIsTheMorning() {
        val cases = listOf("set an alarm for 5:30" to (5 to 30), "Set an alarm for 5:30." to (5 to 30), "wake me up at 5" to (5 to 0),
            "wake me at 5:15" to (5 to 15), "wake me up at 4:45" to (4 to 45), "Set my alarm for 3:30" to (3 to 30), "set an alarm for 1:15" to (1 to 15),
            "set an alarm for five" to (5 to 0), "set an alarm for 5 o'clock" to (5 to 0), "règle un réveil à 5:30" to (5 to 30),
            "réveille-moi à 5" to (5 to 0), "reveille moi a 5" to (5 to 0), "mets un cadran à 4:30" to (4 to 30))
        val wrong = cases.mapNotNull { (t, hm) ->
            val got = steps(t)
            if (got == listOf(tool("set_alarm", "hour" to hm.first, "minute" to hm.second))) null else "$t → $got"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    // fix-cr-14-rem-3 (m17-2), guard: a period, am or pm, or « h » you said still wins over the new rule. Passes on the base.
    @Test fun anAlarmStepKeepsThePeriodYouSaid() {
        val cases = listOf("réveille-moi à 5 h 30" to (5 to 30), "wake me up at 5 in the evening" to (17 to 0), "set an alarm for 5:30 pm" to (17 to 30),
            "set an alarm for 5 am" to (5 to 0), "set an alarm for 17:30" to (17 to 30), "réveille-moi à 5 h du soir" to (17 to 0),
            "set an alarm for 7" to (7 to 0), "set an alarm for 12" to (12 to 0))
        val wrong = cases.mapNotNull { (t, hm) ->
            val got = steps(t)
            if (got == listOf(tool("set_alarm", "hour" to hm.first, "minute" to hm.second))) null else "$t → $got"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    // fix-cr-14-rem-3-b break 4 (check-fix-cr-14-rem-3): an alarm step in the vous form is the same alarm as in the tu form. Fails on
    // c3cb44ad9, whose step verbs are tu forms only: « réveillez-moi à 5:30 » and « mettez une alarme à 5 » give no step.
    @Test fun anAlarmStepInTheVousFormIsThatAlarm() {
        val cases = listOf("réveillez-moi à 5:30" to (5 to 30), "Réveillez-moi à 6 h 15" to (6 to 15), "mettez une alarme à 5" to (5 to 0),
            "réglez un réveil à 4:30" to (4 to 30), "mettez un cadran à 6:45" to (6 to 45))
        val wrong = cases.mapNotNull { (t, hm) ->
            val got = steps(t)
            if (got == listOf(tool("set_alarm", "hour" to hm.first, "minute" to hm.second))) null else "$t → $got"
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
