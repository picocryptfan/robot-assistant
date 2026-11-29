package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.PanelStrings
import app.heyrobot.core.lists.ListsRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.4.3 (fix-model-claims-143): a model round that says it changed something no tool changed ends on an honest line;
 * one that ends in tool calls, and any answer that only tells, goes out as written.
 */
class ClaimGuardTest {
    /** What the round shows and speaks, whole and in chunks of 1 to 7, and whether it claimed. */
    private fun shown(question: String, reply: String, calls: Boolean = false): Pair<String, Boolean> {
        val g = ClaimGuard(question)
        val whole = g.feed(reply) + g.flush(calls)
        val claimed = g.claimed
        for (n in 1..7) {
            val h = ClaimGuard(question)
            val streamed = reply.chunked(n).joinToString("") { h.feed(it) } + h.flush(calls)
            assertEquals("chunks of $n", whole, streamed)
            assertEquals("chunks of $n", claimed, h.claimed)
        }
        return whole to claimed
    }

    private val claimsEn = listOf(
        "I've removed milk from your Shopping list.",
        "I removed the milk.",
        "I added eggs to your list.",
        "I have just added eggs and bread to Shopping.",
        "Done, I set an alarm for 7:30.",
        "Done! I've set a timer for 5 minutes.",
        "Sure, I've sent the message to Sam.",
        "Okay, I turned on Do Not Disturb.",
        "I've gone ahead and scheduled lunch with Sam tomorrow.",
        "I cancelled your 7 o'clock alarm.",
        "I've put milk on your Shopping list.",
        "Done.",
    )
    private val claimsFr = listOf(
        "Je viens de retirer le lait de ta liste.",
        "Je viens d'ajouter les œufs à ta liste Épicerie.",
        "J'ai ajouté le pain à ta liste.",
        "j'ai ajouté le pain.",
        "C'est fait, j'ai mis une alarme à 7 h 30.",
        "C'est fait ! J'ai réglé une minuterie de 5 minutes.",
        "D'accord, je t'ai mis un rappel pour demain.",
        "Je l'ai enlevé de la liste.",
        "J'ai envoyé le message à Sam.",
        "C'est fait.",
    )

    // fix-phone-143-rc3 (EVD-1 FR on rc3): the torch didn't change, and the reply said so in a replayed step's English.
    @Test fun aCopiedStepOrALightStateWithoutAToolIsReplaced() {
        for ((q, r) in listOf("« Éteins-la »" to "(Turn the flashlight off: done.) La lampe de poche est maintenant éteinte. Dis-moi si tu as besoin d'autre chose.",
                "« Allume la lampe de poche »" to "(Turn the flashlight on: done.) La lampe de poche est maintenant allumée. Qu'est-ce que je peux faire d'autre ?",
                "Éteins-le" to "La lampe de poche est maintenant éteinte.", "turn it on" to "The flashlight is now on. Let me know if you need anything else!")) {
            assertEquals(r, "" to true, shown(q, r))
            assertEquals(r, r to false, shown(q, r, calls = true))
        }
        for (r in listOf("The flashlight is on the back of your phone, next to the camera.", "Je ne suis pas sûr de comprendre ce que tu veux dire par « Ferme-la ».",
                "La lampe de poche est à droite de l'appareil photo.")) assertEquals(r, r to false, shown("where is it", r))
    }

    @Test fun everyClaimFormWithoutAToolIsReplaced() {
        for (r in claimsEn + claimsFr) {
            val (out, claimed) = shown("do it", r)
            assertEquals(r, "", out)
            assertTrue(r, claimed)
        }
    }

    @Test fun everyClaimFormBeforeAToolCallGoesOutAsWritten() {
        for (r in claimsEn + claimsFr) assertEquals(r, r to false, shown("do it", r, calls = true))
    }

    @Test fun aClaimAfterAnAnswerKeepsTheAnswerAndLosesTheClaim() {
        assertEquals("Milk is a good source of calcium." to true,
            shown("remove milk from Bidule", "Milk is a good source of calcium. I've removed it from your list. Anything else?"))
    }

    @Test fun answersThatOnlyTellPassUntouched() {
        val tells = listOf(
            "I found three recipes for banana bread.",
            "Paris is the capital of France.",
            "I made a short plan for you: walk, then stretch.",
            "I think you'll like it.",
            "I'm not able to change your list from here. Try \"remove milk from Shopping\".",
            "In 1969, Apollo 11 landed on the Moon. It set a record.",
            "Sure! Here are three ideas.",
            "Done is better than perfect, as they say.",
            "J'ai trouvé trois recettes de pain aux bananes.",
            "Paris est la capitale de la France.",
            "Je ne peux pas changer ta liste d'ici. Essaie « enlève le lait de la liste Épicerie ».",
            "Je viens de Montréal, comme toi.",
            "Parfait ! Voici trois idées.",
            "I'll set it for 7:30 if you confirm.",
            "I settled on the shorter route.",
            // fix-model-claims-143-b: making something is telling, and "taken"/"put" without a list are not claims.
            "J'ai créé un petit poème pour toi : les feuilles tombent.",
            "Je t'ai créé un plan : marcher, puis s'étirer.",
            "I've taken your diet into account.",
            "I've put the steps below.",
        )
        for (t in tells) assertEquals(t, t to false, shown("tell me", t))
    }

    @Test fun theHonestLineFollowsWhatWasAsked() {
        assertEquals(ClaimGuard.Kind.LIST, ClaimGuard.kind("remove milk from Shopping"))
        assertEquals(ClaimGuard.Kind.LIST, ClaimGuard.kind("enlève le lait de la liste Bidule"))
        assertEquals(ClaimGuard.Kind.ALARM, ClaimGuard.kind("wake me at 7"))
        assertEquals(ClaimGuard.Kind.TIMER, ClaimGuard.kind("mets une minuterie de 5 minutes"))
        assertEquals(ClaimGuard.Kind.REMINDER, ClaimGuard.kind("rappelle-moi d'appeler Sam"))
        assertEquals(ClaimGuard.Kind.MESSAGE, ClaimGuard.kind("text Sam I'm late"))
        assertEquals(ClaimGuard.Kind.EVENT, ClaimGuard.kind("ajoute un rendez-vous à mon agenda"))
        assertEquals(ClaimGuard.Kind.SETTING, ClaimGuard.kind("turn on wifi"))
        assertEquals(ClaimGuard.Kind.OTHER, ClaimGuard.kind("do it"))
        assertEquals(PanelStrings.claimAlarm().render(Langs.EN), ClaimGuard("set an alarm for 7").honest().render(Langs.EN))
    }

    /** The list line's sample, EN and FR, is a command the list router takes, so trying it does what it says. */
    @Test fun theListLinesSampleIsOneTheListRouterTakes() {
        for (lang in listOf(Lang.EN, Lang.FR)) {
            val line = PanelStrings.claimList().render(Langs(lang, lang, lang))
            val sample = Regex("[\"“«][\\s\u00a0\u202f]*([^\"”»]+?)[\\s\u00a0\u202f]*[\"”»]").find(line)?.groupValues?.get(1)
            assertNotNull(line, sample)
            assertNotNull("$lang: $sample", ListsRouter.route(sample!!))
        }
    }

    /** rc6: « enlève le lait de la liste Bidule » (no such list) reached the model, which said it did it. */
    @Test fun theFrenchRc6TurnEndsOnAnHonestLineInFrench() {
        val q = "enlève le lait de la liste Bidule"
        assertNull("the list router doesn't take it, so the model gets it", ListsRouter.route(q))
        val g = ClaimGuard(q)
        val shown = g.feed("Je viens de retirer le lait de la liste Bidule. ") + g.feed("Autre chose ?") + g.flush(calls = false)
        assertEquals("", shown)
        assertTrue(g.claimed)
        val line = g.honest().render(Langs(Lang.FR, Lang.FR, Lang.FR))
        assertTrue(line, line.startsWith("Je n’ai pas pu changer cette liste d’ici"))
        assertFalse(line, line.contains("retir"))
    }

    // polish-mkt-6 (M-6.2): in a turn that set nothing, a promise to remind you later is as false as a claim of something
    // done: no tool made a reminder, so it is never shown or spoken (the caller adds the honest line). Words before it, an
    // offer that waits for your answer, and a promise in a round that ends in the tool call go out as written. Fails on
    // the base: the first assertTrue(claimed), as the patterns cover claims of something done (ClaimGuard.kt:84-101).
    @Test fun promiseToRemindLaterInATurnThatSetNothingIsHeld() {
        val q = "remind me when I get home to water the plants"
        listOf("I'll remind you when you get home.", "Sure, I'll remind you to water the plants when you get home.",
            "I will remind you once you're home.").forEach {
            val (out, claimed) = shown(q, it)
            assertTrue("held: $it", claimed)
            assertTrue("never shown: $it -> $out", out.isBlank())
        }
        val fq = "rappelle-moi d'arroser les plantes quand j'arrive à la maison"
        listOf("Je vais te le rappeler quand tu arriveras.", "D'accord, je te rappellerai d'arroser les plantes quand tu seras à la maison.").forEach {
            val (out, claimed) = shown(fq, it)
            assertTrue("held: $it", claimed)
            assertTrue("never shown: $it -> $out", out.isBlank())
        }
        val (told, held) = shown(q, "Plants like a drink in the evening. I'll remind you when you get home.")
        assertTrue(held)
        assertEquals("Plants like a drink in the evening.", told.trim())
        // After those, in the same turn's kind: an offer that needs your answer first passes, in both languages.
        assertEquals("I can remind you if you tell me when." to false, shown(q, "I can remind you if you tell me when."))
        assertEquals("Je peux te le rappeler si tu me dis quand." to false, shown(fq, "Je peux te le rappeler si tu me dis quand."))
        // A round that ends in the tool call: the model announcing it, as written.
        assertEquals("I'll remind you when you get home.", shown(q, "I'll remind you when you get home.", calls = true).first)
    }

    // polish-mkt-6-b (check finding 2, low 4): a promise after a clause or mid-reply ("Sure! When you get home, I'll remind
    // you") was shown, as only a sentence's start was read (ClaimGuard.kt:39-40); "I'll remind you that …" tells, and passes.
    // Fails at cbf7d137a: the first assertTrue(claimed).
    @Test fun promiseAfterAClauseInATurnThatSetNothingIsHeld() {
        val q = "remind me to call Mom when I'm home"
        listOf("Sure! When you get home, I'll remind you to call Mom.", "When you get home, I'll remind you to call Mom.",
            "Got it, and once you're home I will remind you to call Mom.").forEach {
            val (out, claimed) = shown(q, it)
            assertTrue("held: $it", claimed)
            assertTrue("never shown: $it -> $out", out.isBlank())
        }
        val fq = "rappelle-moi d'appeler maman quand je suis de retour"
        listOf("D'accord ! Quand tu seras de retour, je te le rappellerai.", "Bien sûr, quand tu arriveras chez toi, je vais te le rappeler.").forEach {
            val (out, claimed) = shown(fq, it)
            assertTrue("held: $it", claimed)
            assertTrue("never shown: $it -> $out", out.isBlank())
        }
        val (told, held) = shown(q, "I can't tell where you are. But when you get home, I'll remind you to call Mom.")
        assertTrue(held)
        assertEquals("I can't tell where you are.", told.trim())
        // The same words in a turn that set the reminder go out as written; telling isn't promising.
        val sure = "Sure! When you get home, I'll remind you to call Mom."
        assertEquals(sure, shown(q, sure, calls = true).first)
        assertEquals("I'll remind you that I can't check live data." to false, shown(q, "I'll remind you that I can't check live data."))
    }
}
