// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.routines

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.BriefItem
import app.heyrobot.core.BriefReminders
import app.heyrobot.core.BriefRoutine
import app.heyrobot.core.RoutineCommand
import app.heyrobot.core.RoutineRouter
import app.heyrobot.core.SpokenPart
import app.heyrobot.core.i18n.Lang
import app.heyrobot.sys.BriefSkipFiles
import app.heyrobot.sys.RoutineFiles
import app.heyrobot.sys.SettingsStore
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZonedDateTime

/**
 * fix-cr-14-rem-9 (code-review-14 d01-1): a reminder Robot promised for the brief is said in the next brief, even after the
 * home page's card (or an older version's saved choice) left the Reminders part out. The brief runs as the panel and the
 * routine trigger run it: RoutineRunner.brief on the saved routine settings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BriefRemindersLeftOutTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val store get() = RoutineFiles.store(ctx)
    private val lastEvening get() = ZonedDateTime.now().minusDays(1).withHour(21).withMinute(0)

    @After fun clean() { ctx.filesDir.deleteRecursively() }

    /** A brief of the greeting, the reminders and the closing, in [lang]; [out]: Reminders saved as left out. */
    private fun briefSettings(lang: Lang? = null, out: Boolean = true) {
        store.editSettings { it.copy(briefEnabled = true, briefLang = lang,
            briefItems = listOf(BriefItem.GREETING, BriefItem.REMINDERS, BriefItem.CLOSING),
            briefLeftOut = if (out) it.briefLeftOut + BriefItem.REMINDERS else it.briefLeftOut - BriefItem.REMINDERS) }
    }

    /** [said] heard at [at], stored as PanelRoutines.remind stores it; returns the stored text. */
    private fun remind(said: String, at: ZonedDateTime = lastEvening): String {
        val cmd = RoutineRouter.route(said, at) as? RoutineCommand.Remind
        assertNotNull("routed as a brief reminder: $said", cmd)
        store.editReminders { BriefReminders.add(it, cmd!!.text, BriefReminders.dayFor(at, cmd.tomorrow)) }
        return store.reminders().last().text
    }

    /** The next brief, from the saved settings: what it says now and what waits for the unlock. */
    private fun brief(locked: Boolean = false): Pair<List<SpokenPart>, List<SpokenPart>> {
        val rs = store.settings()
        return RoutineRunner.brief(ctx, SettingsStore.load(ctx), rs, BriefRoutine.of(rs), locked, {})
    }

    /** [text] is in [parts]' Reminders part (so RoutineHub.spoken marks it read). */
    private fun says(parts: List<SpokenPart>, text: String): Boolean = parts.any { p -> p.item == BriefItem.REMINDERS && p.lines.any { text in it } }

    // Control, passes on the base: with nothing left out the harness hears the reminder. If this fails, the tests below say nothing.
    @Test fun withNothingLeftOutTheBriefSaysTheReminder() {
        briefSettings(out = false)
        val t = remind("remind me tomorrow morning to call the school")
        assertTrue(says(brief().first, t))
    }

    // d01-1: fails on the base, where RoutineRunner.brief drops every part in briefLeftOut, REMINDERS included, so the
    // reminder Robot confirmed last evening is never said (and never marked read).
    @Test fun leftOutRemindersAreStillSaidInEnglish() {
        briefSettings()
        val t = remind("remind me tomorrow morning to call the school")
        assertTrue("said in the next brief: $t", says(brief().first, t))
    }

    // d01-1, French: fails on the base for the same reason, with the brief in French.
    @Test fun leftOutRemindersAreStillSaidInFrench() {
        briefSettings(Lang.FR)
        val t = remind("rappelle-moi demain matin d'appeler l'école")
        assertTrue("dit dans le prochain résumé : $t", says(brief().first, t))
    }

    // d01-1, other phrasings ("in the morning", "add to my brief", the time at the end): fails on the base, all dropped.
    @Test fun otherPhrasingsAreSaidToo() {
        briefSettings()
        val ts = listOf("Remind me in the morning to pack the lunches.", "add to my brief: call the garage",
            "remind me to bring the passport tomorrow morning", "ajoute à mon résumé : acheter du lait").map { remind(it) }
        val said = brief().first
        // The brief reads at most three reminders (BriefComposer.MAX_REMINDERS): the first three are said.
        for (t in ts.take(3)) assertTrue("said: $t", says(said, t))
    }

    // d01-1, a follow-up turn and the days: one said last evening in English, one in French, one just now for tomorrow
    // morning. Fails on the base: today's two are dropped. Tomorrow's waits for tomorrow's brief, as before.
    @Test fun aFollowUpAndTomorrowsReminder() {
        briefSettings()
        val first = remind("remind me tomorrow morning to call the school")
        val second = remind("rappelle-moi demain matin d'appeler l'école")
        // Said at noon: before 5:00, "tomorrow morning" is this morning (dayFor), so the test fails in the small hours.
        val tomorrow = remind("remind me tomorrow morning to water the plants", ZonedDateTime.now().withHour(12).withMinute(0))
        val said = brief().first
        assertTrue("said: $first", says(said, first))
        assertTrue("said: $second", says(said, second))
        assertFalse("not before its day: $tomorrow", says(said, tomorrow))
    }

    // d01-1, a locked phone: the reminder is said now or waits for the unlock, never dropped. Fails on the base, where the
    // left-out part is filtered from what waits too.
    @Test fun lockedTheReminderWaitsForTheUnlock() {
        briefSettings()
        val t = remind("remind me tomorrow morning to call the school")
        val (now, held) = brief(locked = true)
        assertTrue("said or held: $t", says(now + held, t))
    }

    // d01-1, a paired Robot's "remind NAME to ..." lands in the same store (BriefReminders.addFromOthers) and is said the
    // same way. Fails on the base: dropped with the part.
    @Test fun aReminderFromAPairedRobotIsSaid() {
        briefSettings()
        store.editReminders { BriefReminders.addFromOthers(it, "From Sam: pick up the cake", ZonedDateTime.now().toLocalDate()) }
        val t = store.reminders().last().text
        assertTrue("said: $t", says(brief().first, t))
    }

    // d01-1, the card's own path: reminders skipped in 5 briefs bring no card, and a "Leave it out" for them (a card shown
    // before the fix) still leaves them said. Fails on the base: the card is offered, and its answer drops the part.
    @Test fun theCardsAnswerDoesntDropReminders() {
        briefSettings(out = false)
        repeat(5) { store.editSkips { it.heard(setOf(BriefItem.GREETING, BriefItem.REMINDERS, BriefItem.CLOSING), setOf(BriefItem.REMINDERS)) } }
        assertNull("no card for Reminders", BriefSkipFiles.offer(ctx))
        BriefSkipFiles.answer(ctx, BriefItem.REMINDERS, true)
        BriefSkipFiles.settle()
        val t = remind("remind me tomorrow morning to call the school")
        assertTrue("said: $t", says(brief().first, t))
    }
}
