// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** feat-home-time: home's time zone, its card on Home and "what time is it at home" (core HomeTime, ClockAsk.home). */
class HomeTimeTest {
    private val halifax = ZoneId.of("America/Halifax")
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val paris = ZoneId.of("Europe/Paris")
    private val fr = Langs(Lang.FR, Lang.FR, Lang.FR)

    @Test fun theTimeAtHomeCrossesTheDateLine() {
        // Friday 13 November 2026, 20:30 in Halifax (UTC-4) is Saturday 14 November, 9:30 in Tokyo (UTC+9).
        val now = ZonedDateTime.of(2026, 11, 13, 20, 30, 0, 0, halifax).toInstant()
        val inTokyo = HomeTime.at(now, tokyo)
        assertEquals(LocalDate.of(2026, 11, 14), inTokyo.toLocalDate())
        assertEquals(9, inTokyo.hour)
        // Back the other way: Auckland's Saturday morning is still Friday afternoon at home in Honolulu.
        val auckland = ZonedDateTime.of(2026, 11, 14, 9, 0, 0, 0, ZoneId.of("Pacific/Auckland")).toInstant()
        val honolulu = HomeTime.at(auckland, ZoneId.of("Pacific/Honolulu"))
        assertEquals(LocalDate.of(2026, 11, 13), honolulu.toLocalDate())
        assertEquals(10, honolulu.hour)
    }

    @Test fun theTimeAtHomeFollowsItsOwnDaylightSavingTime() {
        // Europe changed back on 25 October 2026, Canada on 1 November: between them Paris is 4 hours ahead of Halifax, then 5.
        val before = ZonedDateTime.of(2026, 10, 28, 12, 0, 0, 0, halifax).toInstant()
        assertEquals(16, HomeTime.at(before, paris).hour)
        val after = ZonedDateTime.of(2026, 11, 4, 12, 0, 0, 0, halifax).toInstant()
        assertEquals(17, HomeTime.at(after, paris).hour)
        // The hour the clocks go back at home (1:30 twice in Halifax on 1 November): each instant gets its own offset.
        val first = Instant.parse("2026-11-01T04:30:00Z")
        val second = Instant.parse("2026-11-01T05:30:00Z")
        assertEquals(HomeTime.at(first, halifax).toLocalTime(), HomeTime.at(second, halifax).toLocalTime())
        assertEquals(-3 * 3600, HomeTime.at(first, halifax).offset.totalSeconds)
        assertEquals(-4 * 3600, HomeTime.at(second, halifax).offset.totalSeconds)
    }

    @Test fun theFirstZoneSeenIsHomeAndNoCardShowsThere() {
        val t = HomeTime().seen(halifax)
        assertEquals("America/Halifax", t.home)
        assertFalse(t.card(halifax))
        assertSame(t, t.seen(halifax))
        // Another name for the same clock is home too.
        val toronto = HomeTime("America/Toronto")
        assertFalse(toronto.card(ZoneId.of("America/Montreal")))
        assertFalse(toronto.card(ZoneId.of("America/Toronto")))
    }

    @Test fun aHomeRobotGuessedCanBeMadeThePhonesAndAPickedOneIsNeverQuestioned() {
        // review M1: installed in Paris, home in Halifax. Back home the card offers "Make Halifax home".
        val guess = HomeTime().seen(paris)
        assertTrue(guess.guessed)
        assertFalse(guess.offer(paris))
        assertTrue(guess.card(halifax))
        assertTrue(guess.offer(halifax))
        assertTrue(guess.hide(tokyo).seen(paris).guessed)
        assertEquals(guess, HomeTime.fromJson(guess.toJson()))
        val made = guess.picked(halifax)
        assertEquals(HomeTime("America/Halifax"), made)
        assertFalse(made.card(halifax))
        assertFalse(made.offer(paris))
        assertTrue(made.card(paris))
        assertFalse(HomeTime.fromJson(made.toJson()).guessed)
    }

    // review L6: a stray tap on "Make {city} home" can be undone, the guess back as it was; a later pick in Settings stays.
    @Test fun theCardsPickCanBeUndone() {
        val paris = ZoneId.of("Europe/Paris")
        val halifax = ZoneId.of("America/Halifax")
        val now = Instant.parse("2026-11-13T21:30:00Z")
        val before = HomeTime().seen(paris).hide(ZoneId.of("Europe/London"))
        assertTrue(before.offer(halifax, now))
        val pick = before.picked(halifax)
        assertFalse(pick.card(halifax, now))
        val back = pick.undone(pick, before)
        assertEquals(before, back)
        assertTrue(back.guessed)
        assertTrue(back.offer(halifax, now))
        assertEquals(before, HomeTime.fromJson(back.toJson()))
        val tokyo = pick.picked(ZoneId.of("Asia/Tokyo"))
        assertSame(tokyo, tokyo.undone(pick, before))
    }

    @Test fun zonesOnTheSameClockShowNothingAndKeepAHide() {
        // review M2: whole rules differ (their past), offsets don't, in January and in July.
        for (at in listOf("2027-01-15T12:00:00Z", "2027-07-15T12:00:00Z").map(Instant::parse)) {
            for ((a, b) in listOf("America/Toronto" to "America/New_York", "America/Toronto" to "America/Detroit",
                    "America/Halifax" to "America/Moncton", "Europe/Paris" to "Europe/Berlin", "Europe/Paris" to "Europe/Brussels")) {
                assertTrue("$a $b", HomeTime.sameClock(ZoneId.of(a), ZoneId.of(b), at))
                assertFalse("$a $b", HomeTime(a).card(ZoneId.of(b), at))
            }
            // Hidden in Paris: Brussels and Amsterdam keep it hidden, Tokyo shows it.
            val hid = HomeTime().seen(halifax, at).hide(paris)
            assertFalse(hid.card(ZoneId.of("Europe/Brussels"), at))
            assertFalse(hid.card(ZoneId.of("Europe/Amsterdam"), at))
            assertTrue(hid.card(tokyo, at))
        }
        // The same offset today, not in March: Halifax and Puerto Rico in January aren't the same clock.
        val jan = Instant.parse("2027-01-15T12:00:00Z")
        assertFalse(HomeTime.sameClock(halifax, ZoneId.of("America/Puerto_Rico"), jan))
        assertTrue(HomeTime("America/Halifax").card(ZoneId.of("America/Puerto_Rico"), jan))
    }

    @Test fun theCardShowsOncePerChange() {
        val home = HomeTime().seen(halifax)
        assertTrue(home.card(paris))
        assertSame(home, home.seen(paris))
        val hidden = home.hide(paris)
        assertFalse(hidden.card(paris))
        assertSame(hidden, hidden.seen(paris))
        // The next change (Paris to Tokyo) shows it again.
        assertTrue(hidden.seen(tokyo).card(tokyo))
        // Home again: nothing shows, the hide is forgotten, and the next trip to Paris shows the card.
        val back = hidden.seen(halifax)
        assertNull(back.hidden)
        assertFalse(back.card(halifax))
        assertTrue(back.seen(paris).card(paris))
    }

    @Test fun theSettingKeepsAPickedZoneAndTheFileRoundTrips() {
        val picked = HomeTime().seen(halifax).hide(paris).picked(tokyo)
        assertEquals(HomeTime("Asia/Tokyo"), picked)
        assertFalse(picked.card(tokyo))
        assertTrue(picked.card(halifax))
        val t = HomeTime("America/Halifax", "Europe/Paris")
        assertEquals(t, HomeTime.fromJson(t.toJson()))
        assertEquals(HomeTime(), HomeTime.fromJson(null))
        assertEquals(HomeTime(), HomeTime.fromJson("not json"))
        assertEquals(HomeTime(), HomeTime.fromJson("""{"v":99,"home":"America/Halifax"}"""))
        assertNull(HomeTime.fromJson("""{"v":1,"home":"Mars/Olympus"}""").home)
        for (id in HomeTime.CITIES) assertNotNull(id, HomeTime.zoneOf(id))
        assertEquals("St Johns", HomeTime.city("America/St_Johns"))
    }

    @Test fun whatTimeIsItAtHomeIsAnsweredInEnglishAndFrench() {
        val now = ZonedDateTime.of(2026, 11, 13, 20, 30, 0, 0, halifax).withZoneSameInstant(tokyo)
        val en = ClockAsk.home("What time is it at home?", now, halifax)!!
        assertEquals(Lang.EN, en.lang)
        assertEquals("At home it's 8:30 p.m., Friday November 13.", en.text.en())
        // review M3: Tokyo at home, the phone in Halifax: morning there, evening here.
        assertEquals("At home it's 9:30 a.m., Saturday November 14.", ClockAsk.home("what time is it at home", now.withZoneSameInstant(halifax), tokyo)!!.text.en())
        assertEquals("At home it's noon, Saturday November 14.", ClockAsk.home("what time is it at home", now.withZoneSameInstant(halifax).plusMinutes(150), tokyo)!!.text.en())
        assertEquals("At home it's 7 a.m., Saturday November 14.", ClockAsk.home("what time is it at home", now.withZoneSameInstant(halifax).minusMinutes(150), tokyo)!!.text.en())
        for (q in listOf("Quelle heure est-il à la maison ?", "Il est quelle heure chez moi?", "Robot, quelle heure est-il à la maison")) {
            val a = ClockAsk.home(q, now, halifax)!!
            assertEquals(q, Lang.FR, a.lang)
            assertEquals(q, "À la maison, il est ${BriefClock.fr(java.time.LocalTime.of(20, 30))}, vendredi 13 novembre.", a.text.render(fr))
        }
        assertTrue(ClockAsk.asksHome("what's the time back home"))
        assertFalse(ClockAsk.asksHome("what time is it"))
        assertNull(ClockAsk.home("what time is it", now, halifax))
        // On home time, it says so.
        val same = ClockAsk.home("what time is it at home", now.withZoneSameInstant(halifax), halifax)!!
        assertEquals("Your phone is on home time. It's 8:30.", same.text.en())
        val sameFr = ClockAsk.home("Quelle heure est-il à la maison ?", now.withZoneSameInstant(halifax), halifax)!!
        assertEquals(Lang.FR, sameFr.lang)
        assertEquals("Ton téléphone est à l’heure de la maison. Il est ${BriefClock.fr(java.time.LocalTime.of(20, 30))}.", sameFr.text.render(fr))
        // "What time is it" stays the phone's own time.
        assertEquals("It's 9:30, Saturday November 14.", (ClockAsk.route("what time is it", now) as ClockAsk.Answer.Say).text.en())
        // review L1: route doesn't know home, so it leaves the question to home's reader (PanelController) or the model.
        assertNull(ClockAsk.route("what time is it at home", now))
        assertNull(ClockAsk.route("Quelle heure est-il à la maison ?", now))
    }
}
