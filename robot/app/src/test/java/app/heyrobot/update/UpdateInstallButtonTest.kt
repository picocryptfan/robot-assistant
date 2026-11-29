package app.heyrobot.update

import app.heyrobot.R
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.update.InstallOutcome
import app.heyrobot.ui.settings.BusyButton
import app.heyrobot.ui.settings.busyButton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// 1.4.3: from the tap on Install until Android's installer shows, the button says what's happening and takes no tap.
class UpdateInstallButtonTest {
    @After fun reset() {
        InstallHandoff.answered()
        Updater.work.value = null
        Updater.installFailed.value = null
        Updater.message.value = null
    }

    @Test fun eachStepSaysWhatItIs() {
        assertEquals(BusyButton(R.string.update_checking, R.string.update_verifying), busyButton(Updater.Work.Verifying))
        assertEquals(BusyButton(R.string.update_install_busy, R.string.update_installing), busyButton(Updater.Work.Installing))
        assertNull(busyButton(null))
        assertNull(busyButton(Updater.Work.Downloading(10, 100)))
    }

    @Test fun afterTheCommitItStillSaysInstallingUntilAndroidAnswers() {
        assertNull(Updater.afterJob(1_000))
        InstallHandoff.start(1_000)
        // The job's thread ended; the page (opened again too: it reads Updater.work) still shows Installing….
        assertEquals(Updater.Work.Installing, Updater.afterJob(6_000))
        Updater.work.value = Updater.afterJob(6_000)
        Updater.settle(7_000)
        assertEquals(Updater.Work.Installing, Updater.work.value)
        Updater.installAnswered(InstallOutcome.CANCELLED, Phrase.plain("cancelled"))
        assertNull(Updater.work.value)
        assertNull(Updater.installFailed.value)
    }

    @Test fun aLostAnswerGivesTheButtonBack() {
        InstallHandoff.start(0)
        Updater.work.value = Updater.Work.Installing
        Updater.settle(InstallHandoff.HANDOFF_MS - 1)
        assertEquals(Updater.Work.Installing, Updater.work.value)
        Updater.settle(InstallHandoff.HANDOFF_MS)
        assertNull(Updater.work.value)
    }

    @Test fun aFailureBringsTheButtonBackWithItsReason() {
        InstallHandoff.start(0)
        Updater.work.value = Updater.Work.Installing
        val why = Phrase.plain("Android refused the update.")
        Updater.installAnswered(InstallOutcome.FAILED, why)
        assertNull(Updater.work.value)
        assertEquals(why, Updater.installFailed.value)
    }

    @Test fun aSecondTapStartsNothing() {
        val inJob = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = Updater.startInstall { inJob.countDown(); release.await(5, TimeUnit.SECONDS); Phrase.plain("no space") }
        assertTrue(first)
        assertTrue(inJob.await(5, TimeUnit.SECONDS))
        assertFalse(Updater.startInstall { throw AssertionError("a second install ran") })
        release.countDown()
        val until = System.nanoTime() + 5_000_000_000
        while (Updater.work.value != null && System.nanoTime() < until) Thread.sleep(5)
        assertNull(Updater.work.value)
        assertEquals(Phrase.plain("no space"), Updater.installFailed.value)
        // Handed to Android and not answered yet: a tap starts nothing either.
        InstallHandoff.start(System.nanoTime() / 1_000_000)
        assertFalse(Updater.startInstall { throw AssertionError("an install ran during the hand-off") })
    }

    // fix-143-rc1 (review-143-rc1 L8): Android's answer that lands during the commit isn't overwritten by the hand-off's start.
    @Test fun anAnswerDuringTheCommitEndsTheHandoff() {
        val t = 1_000_000L
        assertNull(InstallHandoff.around(t) { InstallHandoff.answered(); null as String? })
        assertFalse(InstallHandoff.waiting(t + 1))
        assertEquals("refused", InstallHandoff.around(t) { "refused" })
        assertFalse(InstallHandoff.waiting(t + 1))
        assertNull(InstallHandoff.around(t) { null as String? })
        assertTrue(InstallHandoff.waiting(t + 1))
        InstallHandoff.answered()
    }
}
