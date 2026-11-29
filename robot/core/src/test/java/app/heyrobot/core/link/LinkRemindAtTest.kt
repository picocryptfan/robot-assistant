// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.link

import app.heyrobot.core.Read
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.link.requests.LinkRequest
import app.heyrobot.core.link.requests.RemOffer
import app.heyrobot.core.link.requests.RequestType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * polish-r2r-1 (polish-r2r-findings.md P-1.1, audits #20, #12, #31; the user's yes to polish-r2r.md question 1, 21 Nov 2026):
 * what Alex says, the card Alex's phone shows, and Sam's card and Yes button. A time said is named on both cards and on the
 * button, which adds it with an alert; with no time said, neither card shows a clock; an older Robot gets the body it reads.
 */
class LinkRemindAtTest {
    /** Wednesday 21 Oct 2026, 13:00 in Halifax: "at 5" is 17:00 today. */
    private val now = ZonedDateTime.parse("2026-10-21T13:00:00-03:00[America/Halifax]")
    private val zone = ZoneId.of("America/Halifax")
    private val sam = Phrase.plain("Sam")
    private val alex = Phrase.plain("Alex")
    private val all = RequestType.values().toSet()
    private val clock = Regex("""\d{1,2}(:\d{2}|[ \u00A0\u202F]h)|a\.m\.|p\.m\.|midnight|minuit""", RegexOption.IGNORE_CASE)
    private val today = Regex("""today|aujourd['’]hui""", RegexOption.IGNORE_CASE)
    private val brief = Regex("""brief|résumé""", RegexOption.IGNORE_CASE)

    private fun route(t: String) = LinkRouter.route(t, now) { true }
    private fun offer(words: String, lang: Lang, peer: Set<RequestType> = all) = (LinkAsk.reminder(words, now, lang, peer) as Read.Ok).value
    private fun request(o: RemOffer) = LinkRequest.of(o, now.toEpochSecond(), "en", 86_400L)
    private fun at(hour: Int) = now.withHour(hour).toEpochSecond()

    /** Sam's Yes button for [r]. polish-r2r-1 puts its label call here; the base has one label for every reminder ("Add to my brief"). */
    private fun button(r: LinkRequest): Phrase? = LinkCardText.yes(DeskYes.ADD_REMINDER, r, zone)

    /**
     * P-1.1a: the user's words, another phrasing and a typo reach the reminder ask with the time in its words. The typo
     * ("remnd") fails on the base if the router doesn't read it (no typo form found for it in core/link).
     */
    @Test fun theWordsAsSaidAndATypoReachTheReminderAsk() {
        val said = route("remind Sam to pick up the kids at 5")
        assertEquals(LinkCommand.Ask("Sam", LinkAskKind.REMINDER, "pick up the kids at 5", Lang.EN), said)
        assertEquals(LinkCommand.Ask("Mom", LinkAskKind.REMINDER, "take her pills at 8 pm", Lang.EN), route("remind Mom to take her pills at 8 pm"))
        assertNotNull(route("rappelle à Sam d'aller chercher les enfants à 17 h"))
        assertEquals("the typo", said, route("remnd Sam to pick up the kids at 5"))
    }

    /**
     * P-1.1a, EN and FR: a time said is on Alex's card, Sam's card and Sam's Yes button, which says it adds it with an alert (the
     * words the catalog picks), not "to my brief". Fails on the base at Sam's button: it reads "Add to my brief" for every
     * reminder (LinkCardText.kt:166), and Yes keeps only the day (LinkDeskStores.kt:27-33).
     */
    @Test fun aTimeSaidIsNamedOnBothCardsAndOnTheButtonWithAnAlert() {
        val wrong = mutableListOf<String>()
        for ((words, lang, hour) in listOf(Triple("pick up the kids at 5", Lang.EN, 17), Triple("aller chercher les enfants à 17 h", Lang.FR, 17),
                Triple("take her pills at 8 pm", Lang.EN, 20))) {
            val o = offer(words, lang); val langs = Langs.of(lang); val r = request(o)
            if (o.whenAt != at(hour)) wrong += "$words: when ${o.whenAt}, not ${at(hour)}"
            val time = Regex(if (hour == 17) """5:00|17:00|17[ \u00A0\u202F]h""" else """8:00|20:00|20[ \u00A0\u202F]h""")
            for ((what, p) in listOf("Alex's card" to LinkCardText.toReminder(o, sam, zone), "Sam's card" to LinkCardText.summary(r, alex, zone), "Sam's button" to button(r))) {
                val s = p?.render(langs) ?: "nothing"
                if (!time.containsMatchIn(s)) wrong += "$words, $what: $s"
            }
            val b = button(r)?.render(langs) ?: "nothing"
            if (!b.contains(if (lang == Lang.EN) "alert" else "alerte", ignoreCase = true) || brief.containsMatchIn(b)) wrong += "$words, the button: $b"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /**
     * P-1.1b, EN and FR ("remind Sam to bring the tent", « rappelle à Sam d'apporter la tente »), for a peer on this build and
     * an older one: no clock time on Alex's card, Sam's card or what Sam's Robot says it did, and each says today. Fails on the
     * base: with no time said the offer is the minute it was sent (LinkAsk.kt:225), and every card prints it as "at 1:00 p.m.".
     */
    @Test fun noTimeSaidShowsNoClockOnEitherCardAndSaysToday() {
        assertNotNull(route("remind Sam to bring the tent")); assertNotNull(route("rappelle à Sam d'apporter la tente"))
        val wrong = mutableListOf<String>()
        for ((words, lang) in listOf("bring the tent" to Lang.EN, "apporter la tente" to Lang.FR)) for (peer in listOf(all, setOf(RequestType.REM_OFFER))) {
            val o = offer(words, lang, peer); val r = request(o)
            for ((what, p) in listOf("Alex's card" to LinkCardText.toReminder(o, sam, zone), "Sam's card" to LinkCardText.summary(r, alex, zone),
                    "Sam's handled" to LinkCardText.handled(r, alex, zone))) {
                val s = p?.render(Langs.of(lang)) ?: "nothing"
                if (clock.containsMatchIn(s) || !today.containsMatchIn(s)) wrong += "$words (${peer.size} types), $what: $s"
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /**
     * P-1.1c: a peer whose caps don't list the timed form (1.4.3: rem.offer only; a 2.0 before this: rem.offer and rem.day)
     * gets a body of a type it lists, never a new key (LinkSchema.kt:115 refuses the whole request), and Alex's card for it,
     * EN and FR, says it lands in their brief and differs from the card for a peer that rings it. The guard on the body passes
     * on the base; the card fails: both peers get the same offer, so the same card.
     */
    @Test fun anOlderRobotGetsTheBodyItReadsAndYourCardSaysItLandsInTheirBrief() {
        val wrong = mutableListOf<String>()
        val new = offer("pick up the kids at 5", Lang.EN)
        for (peer in listOf(setOf(RequestType.REM_OFFER), setOf(RequestType.REM_OFFER, RequestType.REM_DAY))) {
            val old = offer("pick up the kids at 5", Lang.EN, peer)
            assertTrue("$peer: ${old.type}", old.type in peer)
            assertEquals("$peer: the body 1.4.3 reads", RemOffer(old.text, old.whenAt), old)
            for (lang in listOf(Lang.EN, Lang.FR)) {
                val o = LinkCardText.toReminder(old, sam, zone).render(Langs.of(lang)); val n = LinkCardText.toReminder(new, sam, zone).render(Langs.of(lang))
                if (!brief.containsMatchIn(o) || o == n) wrong += "${peer.size} types, $lang: $o | this build: $n"
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
