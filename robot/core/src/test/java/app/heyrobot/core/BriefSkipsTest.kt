// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Idea 33: the brief offers to drop a part you skip in 4 of your last 5 briefs; yes or no starts its count again. */
class BriefSkipsTest {
    private val all = setOf(BriefItem.GREETING, BriefItem.WEATHER, BriefItem.NEWS, BriefItem.CLOSING)
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun briefs(vararg newsSkipped: Boolean) =
        newsSkipped.fold(BriefSkips()) { s, skip -> s.heard(all, if (skip) setOf(BriefItem.NEWS) else emptySet()) }

    @Test fun fourOfTheLastFiveBriefsOffersThePart() {
        assertNull(briefs(true, true, true).offer(now))
        assertNull(briefs(true, true, true, false, false).offer(now))
        assertEquals(BriefItem.NEWS, briefs(true, true, false, true, true).offer(now))
        assertEquals(BriefItem.NEWS, briefs(true, true, true, true).offer(now))
        // Only the last five count: the two old skips fell off.
        assertNull(briefs(true, true, false, false, true, true, false).offer(now))
        assertEquals(5, briefs(true, true, true, true, true, true).briefs.size)
    }

    // fix-cr-14-rem-9 (d01-1): Reminders hold what you asked to hear, so they are never offered to leave out, however often
    // skipped; fails on the base, where offer checks every part and returns REMINDERS.
    @Test fun remindersAreNeverOfferedToLeaveOut() {
        val withReminders = setOf(BriefItem.GREETING, BriefItem.REMINDERS, BriefItem.CLOSING)
        val skipped = (1..5).fold(BriefSkips()) { s, _ -> s.heard(withReminders, setOf(BriefItem.REMINDERS)) }
        assertEquals(5, skipped.skips(BriefItem.REMINDERS))
        assertNull(skipped.offer(now))
        assertNull(skipped.offered(now))
        // Not later either: a week, a month, a year on.
        for (later in listOf(7, 30, 365)) assertNull(skipped.offer(now + later * day))
        // Another part skipped as often, after Reminders in the brief's order, is still offered: only Reminders is kept.
        val both = setOf(BriefItem.GREETING, BriefItem.REMINDERS, BriefItem.MESSAGES, BriefItem.CLOSING)
        val two = (1..4).fold(BriefSkips()) { s, _ -> s.heard(both, setOf(BriefItem.REMINDERS, BriefItem.MESSAGES)) }
        assertEquals(BriefItem.MESSAGES, two.offer(now))
        assertEquals(BriefOffer(BriefItem.MESSAGES, 4, 4), two.offered(now))
        // Once Messages is answered, Reminders doesn't take its place.
        assertNull(two.answer(BriefItem.MESSAGES, true, now).offer(now, setOf(BriefItem.MESSAGES)))
        assertNull(two.answer(BriefItem.MESSAGES, false, now).offer(now))
    }

    @Test fun aRunWithoutBriefPartsCountsNothing() {
        val s = briefs(true, true, true)
        assertEquals(s, s.heard(emptySet(), emptySet()))
        // A skip of a part that wasn't in the brief isn't counted.
        assertEquals(0, BriefSkips().heard(setOf(BriefItem.WEATHER), setOf(BriefItem.NEWS)).skips(BriefItem.NEWS))
    }

    @Test fun yesLeavesItOutAndResetsTheCount() {
        val s = briefs(true, true, true, true).answer(BriefItem.NEWS, leaveOut = true, now)
        assertEquals(0, s.skips(BriefItem.NEWS))
        assertNull(s.offer(now, leftOut = setOf(BriefItem.NEWS)))
        // Left out, it isn't offered again even if counts came back; Settings' put back starts from nothing.
        val back = s.putBack(BriefItem.NEWS)
        assertEquals(0, back.skips(BriefItem.NEWS))
        assertNull(back.offer(now))
    }

    @Test fun noKeepsItAndTheCardStaysAwayAWhile() {
        val s = briefs(true, true, true, true, true).answer(BriefItem.NEWS, leaveOut = false, now)
        assertTrue(BriefItem.NEWS in s.kept)
        assertEquals(0, s.skips(BriefItem.NEWS))
        val again = (1..4).fold(s) { x, _ -> x.heard(all, setOf(BriefItem.NEWS)) }
        assertNull(again.offer(now + 30 * day))
        assertEquals(BriefItem.NEWS, again.offer(now + BriefSkips.QUIET_DAYS * day))
    }

    @Test fun nothingChangesByItself() {
        val s = briefs(true, true, true, true, true)
        assertEquals(BriefItem.NEWS, s.offer(now))
        assertTrue(s.kept.isEmpty())
    }

    @Test fun theSkipWordsCountInEnglishAndFrench() {
        for (w in listOf("next", "skip", "skip it", "suivant", "passe", "hey robot, passe")) {
            assertTrue(w, BriefSkips.isSkip(BriefControl.of(w)!!))
        }
        for (w in listOf("repeat", "répète", "stop")) assertFalse(w, BriefSkips.isSkip(BriefControl.of(w)!!))
    }

    @Test fun theFileKeepsCountsAndChoicesAndDropsWhatItCantRead() {
        val s = briefs(true, false, true).answer(BriefItem.WEATHER, leaveOut = true, now).answer(BriefItem.GREETING, leaveOut = false, now)
        assertEquals(s, BriefSkips.decode(BriefSkips.encode(s)))
        assertEquals(BriefSkips(), BriefSkips.decode("not json"))
        assertEquals(BriefSkips(), BriefSkips.decode(null))
        val odd = BriefSkips.decode("""{"v":1,"briefs":[{"items":["news","later"],"skipped":["news","weather"]}],"left_out":["x"],"kept":{"y":1}}""")
        assertEquals(listOf(BriefHeard(setOf(BriefItem.NEWS), setOf(BriefItem.NEWS))), odd.briefs)
        assertTrue(odd.kept.isEmpty())
    }

    @Test fun theStoreKeepsThemNextToTheBriefsSettings() {
        val dir = Files.createTempDirectory("skips").toFile()
        try {
            val store = RoutineStore(dir)
            repeat(4) { store.editSkips { it.heard(all, setOf(BriefItem.NEWS)) } }
            assertEquals(BriefItem.NEWS, store.skips().offer(now))
            store.editSettings { it.copy(briefLeftOut = it.briefLeftOut + BriefItem.NEWS) }
            store.editSkips { it.answer(BriefItem.NEWS, true, now) }
            assertEquals(setOf(BriefItem.NEWS), RoutineStore(dir).settings().briefLeftOut)
            assertNull(RoutineStore(dir).skips().offer(now, RoutineStore(dir).settings().briefLeftOut))
            assertTrue(java.io.File(dir, RoutineStore.SKIPS).exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aLockedBriefIsOneBrief() {
        // Review M1: the greeting before the unlock and the rest after it are one entry; news skipped after the unlock counts.
        val greeting = setOf(BriefItem.GREETING)
        val rest = setOf(BriefItem.WEATHER, BriefItem.NEWS, BriefItem.CLOSING)
        val s = (1..5).fold(BriefSkips()) { x, _ ->
            x.heard(greeting, emptySet(), brief = true).heard(rest, setOf(BriefItem.NEWS), resumed = true, brief = true)
        }
        assertEquals(5, s.briefs.size)
        assertEquals(5, s.skips(BriefItem.NEWS))
        assertEquals(BriefItem.NEWS, s.offer(now))
        // At "Nothing" the brief says nothing before the unlock: still one entry, kept through the file.
        val quiet = BriefSkips.decode(BriefSkips.encode(BriefSkips().heard(emptySet(), emptySet(), brief = true)))
        assertEquals(listOf(BriefHeard(rest, setOf(BriefItem.NEWS))), quiet.heard(rest, setOf(BriefItem.NEWS), resumed = true, brief = true).briefs)
    }

    @Test fun aPartTheLatestBriefDidntHoldIsntOffered() {
        // Review M2: skipped in 4 briefs, then turned off: the next brief doesn't hold it, so no card.
        val s = briefs(true, true, true, true).heard(all - BriefItem.NEWS, emptySet())
        assertEquals(4, s.skips(BriefItem.NEWS))
        assertNull(s.offer(now))
    }

    @Test fun theOfferCarriesTheRealCount() {
        assertEquals(BriefOffer(BriefItem.NEWS, 5, 5), briefs(true, true, true, true, true).offered(now))
        assertEquals(BriefOffer(BriefItem.NEWS, 4, 4), briefs(true, true, true, true).offered(now))
    }

    @Test fun whatYouLeftOutIsInTheBriefsSettingsAndTheBackup() {
        // Review L5: left_out lives in routine_settings.json, so a backup carries it and a restore brings it back.
        val rs = RoutineSettings(briefEnabled = true, briefLeftOut = setOf(BriefItem.NEWS, BriefItem.FILES))
        val back = RoutineSettingsCodec.decode(RoutineSettingsCodec.encode(rs))
        assertEquals(rs.briefLeftOut, back.briefLeftOut)
        val restored = app.heyrobot.core.backup.RestoreMerge.routines(emptyList(), RoutineSettings(), emptyList(), emptyList(), back, null,
            app.heyrobot.core.backup.RestoreMode.REPLACE, mine = true, devices = { it })
        assertEquals(rs.briefLeftOut, restored.settings.briefLeftOut)
    }
}
