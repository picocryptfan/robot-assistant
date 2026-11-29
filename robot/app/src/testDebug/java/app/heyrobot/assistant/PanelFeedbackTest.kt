// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Intent
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.StoredConversation
import app.heyrobot.core.TurnRole
import app.heyrobot.core.feedback.FeedbackCommand
import app.heyrobot.core.feedback.FeedbackKind
import app.heyrobot.core.feedback.ReportTurn
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.sys.AppPages
import app.heyrobot.sys.ConversationStore
import app.heyrobot.sys.FeedbackFiles
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A feedback phrase in the panel (PanelFeedback, from PanelController in 1.1): on the lock screen Robot only says to unlock
 * (through Phone lock's own sentence when it is on) and neither keeps your words nor opens anything; unlocked, your words
 * go into Robot's own prefill file before Send feedback opens with the kind, and the panel leaves only when the page
 * really opened. No test covered the panel's side before the move.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PanelFeedbackTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private var locked = false
    private var driving = false
    private var lastTurn: app.heyrobot.core.feedback.ReportTurn? = null
    private var opens = true
    private var attached = true
    private var useShot: Boolean? = null
    private var held: android.graphics.Bitmap? = null
    private val launched = mutableListOf<Intent>()
    /** What the port was asked, in order: "reply <text> | <spoken>", "leave". */
    private val calls = java.util.concurrent.CopyOnWriteArrayList<String>() // written from coroutines while the test waits on it

    private val host = object : PanelHost {
        override fun hidePanel() { calls += "hide" }
        override fun launch(intent: Intent): Boolean { launched += intent; return opens }
        override fun startCapture(intent: Intent) = false
    }

    private val feedback = PanelFeedback(object : PanelFeedback.Port {
        override val ctx get() = this@PanelFeedbackTest.ctx
        override val host get() = if (attached) this@PanelFeedbackTest.host else null
        override fun locked() = locked
        override fun lastTurn(replyId: String) = lastTurn
        override fun driving() = this@PanelFeedbackTest.driving
        override fun unlockFirst(p: Phrase) = Phrase.plain("[lock] " + p.render(Langs.EN))
        override fun localReply(replyId: String, text: Phrase, spoken: Phrase) { calls += "reply ${text.render(Langs.EN)} | ${spoken.render(Langs.EN)}" }
        override fun notify(p: Phrase) { calls += "notify ${p.render(Langs.EN)}" }
        override suspend fun leaveForApp() { calls += "leave" }
        override fun useScreenshot() = useShot
        override fun heldShot() = held?.let { it to "com.example.app" }
    })

    @Test fun aStaleTurnIsDeletedThoughThePageNeverOpens() {
        val f = java.io.File(app.heyrobot.sys.Paths.dir(ctx), ReportTurn.FILE)
        val at = 1_000_000L
        FeedbackFiles.keepTurn(ctx, ReportTurn("set a timer", "Timer set.", at = at))
        FeedbackFiles.dropStaleTurn(ctx, now = at + ReportTurn.FRESH_MS)
        assertTrue(f.exists())
        FeedbackFiles.dropStaleTurn(ctx, now = at + ReportTurn.FRESH_MS + 1)
        assertFalse(f.exists())
        // A file that isn't a turn, or one dated ahead (the clock set back), goes too.
        f.writeText("not json")
        FeedbackFiles.dropStaleTurn(ctx, now = at)
        assertFalse(f.exists())
        FeedbackFiles.keepTurn(ctx, ReportTurn("x", "y", at = at + 60_000))
        FeedbackFiles.dropStaleTurn(ctx, now = at)
        assertFalse(f.exists())
    }

    /** fix-seal-14 M1: the card's kept turn leaves no copy of your words or my answer outside History's vault. */
    @Test fun theKeptTurnHoldsNoWordsOutsideTheVault() {
        val t = inHistory("remind me about the pelican", "Pelican reminder set.")
        FeedbackFiles.keepTurn(ctx, t)
        val vault = app.heyrobot.sys.Paths.conversations(ctx).canonicalPath
        val plain = ctx.filesDir.walkTopDown().filter { f -> f.isFile && !f.canonicalPath.startsWith(vault) && String(f.readBytes()).contains("elican") }.toList()
        assertTrue(plain.toString(), plain.isEmpty())
        // The card reads the words back through History's vault.
        assertEquals(t, FeedbackFiles.takeTurn(ctx)?.turn)
    }

    /** fix-seal-14 M1: History can't give the turn (deleted, locked): kept, but none, so the report says so; a v1 file goes unread. */
    @Test fun aTurnHistoryCantGiveIsKeptAsMissingAndAnOldFileIsDeleted() {
        val t = inHistory("what's the pelican's name", "Percy.")
        FeedbackFiles.keepTurn(ctx, t)
        ConversationStore.delete(ctx, t.conv!!)
        assertEquals(app.heyrobot.core.feedback.KeptTurn(null), FeedbackFiles.takeTurn(ctx))
        val f = java.io.File(app.heyrobot.sys.Paths.dir(ctx), ReportTurn.FILE)
        f.writeText(ReportTurn("old words", "old answer", at = System.currentTimeMillis()).toJson())
        assertNull(FeedbackFiles.takeTurn(ctx))
        assertFalse(f.exists())
    }

    /** fix-bug-card-14 M2: the card's saved state keeps only where the turn is; recreated, it reads the words from History again. */
    @Test fun theTurnIsReadAgainFromHistoryAfterTheCardIsRecreated() {
        val t = inHistory("what's the heron's name", "Hal.")
        FeedbackFiles.keepTurn(ctx, t)
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        assertNull(FeedbackFiles.takeTurnRef(ctx))
        assertFalse(r.toJson().contains("heron"))
        assertEquals(t, FeedbackFiles.turnFrom(ctx, app.heyrobot.core.feedback.ReportTurnRef.fromJson(r.toJson())!!))
    }

    /** fix-bug-card-14 M3: a turn History hasn't got (Save conversations off) still reaches the card, in memory only. */
    @Test fun anUnsavedTurnReachesTheCardInMemoryOnly() {
        val t = ReportTurn("what's the egret's name", "Eve.", at = System.currentTimeMillis())
        FeedbackFiles.keepTurn(ctx, t)
        val i = FeedbackFiles.openIntent(ctx, FeedbackKind.BUG, t)
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        assertNull(FeedbackFiles.turnFrom(ctx, r))
        assertEquals(t, FeedbackFiles.cardTurn(ctx, r, i))
        assertFalse(app.heyrobot.sys.Paths.dir(ctx).walk().any { it.isFile && String(it.readBytes(), Charsets.ISO_8859_1).contains("egret") })
        // Another turn's ref doesn't take it; once the report goes it's forgotten; a stale one is never given.
        assertNull(FeedbackFiles.cardTurn(ctx, r.copy(at = r.at - 1), i))
        FeedbackFiles.dropHanded(i)
        assertNull(FeedbackFiles.cardTurn(ctx, r, i))
        val stale = t.copy(at = System.currentTimeMillis() - ReportTurn.FRESH_MS - 1)
        FeedbackFiles.keepTurn(ctx, stale)
        val si = FeedbackFiles.openIntent(ctx, FeedbackKind.BUG, stale)
        assertNull(FeedbackFiles.cardTurn(ctx, FeedbackFiles.takeTurnRef(ctx, stale.at)!!, si))
        assertNull(FeedbackFiles.cardTurn(ctx, r, FeedbackFiles.openIntent(ctx, FeedbackKind.BUG)))
    }

    /** fix-bug-card-14-b: the panel's screenshot reaches the card in memory (TurnHand), never as a file outside a vault. */
    @Test fun theScreenshotReachesTheCardInMemoryOnly() = runBlocking {
        useShot = true
        held = android.graphics.Bitmap.createBitmap(40, 30, android.graphics.Bitmap.Config.ARGB_8888)
        val t = ReportTurn("what's the ibis's name", "Ike.", at = System.currentTimeMillis())
        feedback.report(t)
        assertEquals(1, launched.size)
        assertEquals(emptyList<String>(), ctx.filesDir.parentFile!!.walk().filter { it.isFile && it.name.startsWith("report_shot") }.map { it.name }.toList())
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        val got = FeedbackFiles.cardShot(r, launched[0])
        assertEquals("com.example.app", got?.second)
        assertTrue(got!!.first.isNotEmpty())
        assertNull(FeedbackFiles.cardShot(r.copy(token = "0".repeat(32)), launched[0]))
        FeedbackFiles.dropHanded(launched[0])
        assertNull(FeedbackFiles.cardShot(r, launched[0]))
    }

    /** fix-bug-card-14-b L-a: another app's Binder under the hand's key gives no turn (no token), and can't stall the card. */
    @Test fun anotherAppsHandIsNeverTaken() {
        val t = ReportTurn("what's the stork's name", "Sam.", at = System.currentTimeMillis())
        FeedbackFiles.keepTurn(ctx, t)
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        fun foreign(b: android.os.IBinder) = Intent().putExtras(android.os.Bundle().apply { putBinder("app.heyrobot.feedback.TURN_HAND", b) })
        val made = t.copy(answer = "Made up.")
        val old = object : android.os.Binder() {
            override fun onTransact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int): Boolean { reply?.writeString(made.toJson()); return true }
        }
        val guess = object : android.os.Binder() {
            override fun onTransact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int): Boolean {
                reply?.writeString("0".repeat(32)); reply?.writeString(made.toJson()); reply?.writeString(made.toJson()); return true
            }
        }
        assertNull(FeedbackFiles.cardTurn(ctx, r, foreign(old)))
        assertNull(FeedbackFiles.cardTurn(ctx, r, foreign(guess)))
        val gate = java.util.concurrent.CountDownLatch(1)
        val stall = object : android.os.Binder() {
            override fun onTransact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int): Boolean { gate.await(10, java.util.concurrent.TimeUnit.SECONDS); return true }
        }
        val start = System.nanoTime()
        assertNull(FeedbackFiles.cardTurn(ctx, r, foreign(stall)))
        gate.countDown()
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000)
    }

    /** fix-bug-card-14-b L-b: the hand forgets 10 minutes on by the clock that counts sleep, though the posted forget never ran. */
    @Test fun theHandForgetsByTheClockThatCountsSleep() {
        val t = ReportTurn("what's the crane's name", "Cy.", at = System.currentTimeMillis())
        FeedbackFiles.keepTurn(ctx, t)
        val i = FeedbackFiles.openIntent(ctx, FeedbackKind.BUG, t)
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        assertEquals(t, FeedbackFiles.cardTurn(ctx, r, i))
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(ReportTurn.FRESH_MS + 1))
        assertNull(FeedbackFiles.cardTurn(ctx, r, i))
    }

    /** fix-bug-card-14-b L-c: a card recreated after the panel's process died finds no turn, and says it isn't included. */
    @Test fun aCardRecreatedAfterThePanelDiedHasTheTurnMissing() {
        val t = ReportTurn("what's the rail's name", "Ray.", at = System.currentTimeMillis())
        FeedbackFiles.keepTurn(ctx, t)
        val i = FeedbackFiles.openIntent(ctx, FeedbackKind.BUG, t)
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        assertEquals(app.heyrobot.core.feedback.KeptTurn(t), FeedbackFiles.restoredTurn(ctx, r.toJson(), i))
        FeedbackFiles.dropHanded(i)
        assertEquals(app.heyrobot.core.feedback.KeptTurn(null), FeedbackFiles.restoredTurn(ctx, r.toJson(), i))
        assertNull(FeedbackFiles.restoredTurn(ctx, r.toJson(), i, r.at + ReportTurn.FRESH_MS + 1))
    }

    /** fix-bug-card-14-c Low 1: the card left without sending forgets the turn at once; a rotation keeps it. */
    @Test fun leavingTheCardForgetsTheTurnAtOnce() {
        val t = ReportTurn("what's the plover's name", "Pip.", at = System.currentTimeMillis())
        FeedbackFiles.keepTurn(ctx, t)
        val i = FeedbackFiles.openIntent(ctx, FeedbackKind.BUG, t)
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        FeedbackFiles.leftCard(i, recreating = true)
        assertEquals(t, FeedbackFiles.cardTurn(ctx, r, i))
        FeedbackFiles.leftCard(i, recreating = false)
        assertNull(FeedbackFiles.cardTurn(ctx, r, i))
    }

    /** fix-bug-card-14-c Low 2: the hand is taken out of the intent, kept only when Robot launched the card; another app's can't swap it. */
    @Test fun onlyRobotsOwnLaunchHandsTheCardItsTurn() {
        val t = ReportTurn("what's the tern's name", "Tia.", at = System.currentTimeMillis())
        FeedbackFiles.keepTurn(ctx, t)
        val i = FeedbackFiles.openIntent(ctx, FeedbackKind.BUG, t)
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        FeedbackFiles.takeHand(i, android.os.Process.myUid())
        assertNull(i.extras?.getBinder("app.heyrobot.feedback.TURN_HAND"))
        assertEquals(t, FeedbackFiles.cardTurn(ctx, r, FeedbackFiles.cardHand()))
        val asked = java.util.concurrent.atomic.AtomicInteger()
        val other = object : android.os.Binder() {
            override fun onTransact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int): Boolean { asked.incrementAndGet(); return true }
        }
        val foreign = Intent().putExtras(android.os.Bundle().apply { putBinder("app.heyrobot.feedback.TURN_HAND", other) })
        FeedbackFiles.takeHand(foreign, android.os.Process.myUid() + 1)
        assertNull(foreign.extras?.getBinder("app.heyrobot.feedback.TURN_HAND"))
        val hand = FeedbackFiles.cardHand()
        assertEquals(t, FeedbackFiles.cardTurn(ctx, r, hand))
        FeedbackFiles.leftCard(hand, recreating = false)
        assertEquals(0, asked.get())
        assertNull(FeedbackFiles.cardTurn(ctx, r, hand))
        assertNull(FeedbackFiles.cardHand())
    }

    /** fix-bug-card-14-c Low 3: a Binder that never answers holds at most two of the card's threads, not one per open. */
    @Test fun aHandThatNeverAnswersHoldsAtMostTwoThreads() {
        val t = ReportTurn("what's the avocet's name", "Al.", at = System.currentTimeMillis())
        FeedbackFiles.keepTurn(ctx, t)
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        val gate = java.util.concurrent.CountDownLatch(1)
        val stall = object : android.os.Binder() {
            override fun onTransact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int): Boolean {
                // As a real Binder call: an interrupt doesn't end it.
                val end = System.nanoTime() + 30_000_000_000L
                while (gate.count > 0 && System.nanoTime() < end) try { gate.await(50, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
                return true
            }
        }
        val i = Intent().putExtras(android.os.Bundle().apply { putBinder("app.heyrobot.feedback.TURN_HAND", stall) })
        fun waiting() = Thread.getAllStackTraces().keys.filter { it.name == "report-hand" && it.isAlive }
        try {
            repeat(4) { assertNull(FeedbackFiles.cardTurn(ctx, r, i)) }
            assertTrue(waiting().size <= 2)
        } finally { gate.countDown(); waiting().forEach { it.join(5_000) } }
    }

    /** fix-bug-card-14-c: each screenshot region is closed once: the card's copy once read, the hand's when it forgets. */
    @Test fun eachScreenshotRegionIsClosedOnce() = runBlocking {
        useShot = true
        held = android.graphics.Bitmap.createBitmap(40, 30, android.graphics.Bitmap.Config.ARGB_8888)
        feedback.report(ReportTurn("what's the snipe's name", "Sid.", at = System.currentTimeMillis()))
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        val base = closed.size
        assertTrue(FeedbackFiles.cardShot(r, launched[0]) != null)
        assertEquals(base + 1, closed.size)
        FeedbackFiles.dropHanded(launched[0])
        FeedbackFiles.dropHanded(launched[0])
        assertEquals(base + 2, closed.size)
        assertEquals(2, closed.drop(base).toSet().size)
    }

    /** fix-bug-card-14-c Low 4: a region whose setup fails is closed at once, not left to the collector. */
    @Test fun aRegionWhoseSetupFailsIsClosedAtOnce() {
        val base = closed.size
        assertNull(app.heyrobot.sys.TurnHand.share(byteArrayOf(1, 2, 3)) { throw IllegalStateException("seal") })
        assertEquals(base + 1, closed.size)
    }

    private fun inHistory(said: String, answer: String, conv: String = "c-report"): ReportTurn {
        val at = System.currentTimeMillis()
        assertTrue(ConversationStore.save(ctx, StoredConversation(conv, at, at, listOf(ChatTurn("u1", TurnRole.USER, said, at), ChatTurn("a1", TurnRole.ASSISTANT, answer, at)))))
        return ReportTurn.of(ConversationStore.load(ctx, conv)!!.turns, "a1", null, null, at)!!.copy(conv = conv)
    }

    init { app.heyrobot.sys.HistoryFiles.testKeys(app.heyrobot.sys.SoftHistoryKeys()) }

    // fix-bug-card-14-c: each region's close counted (left in place after: a JVM's SharedMemory.close() throws).
    private val closed = java.util.Collections.synchronizedList(ArrayList<android.os.SharedMemory>())
    @Before fun countCloses() { closed.clear(); FeedbackFiles.shotCloser = { closed += it } }

    @Before fun clean() { FeedbackFiles.takePrefill(ctx); FeedbackFiles.takeTurn(ctx) }
    @After fun cleanAfter() { FeedbackFiles.takePrefill(ctx); FeedbackFiles.takeTurn(ctx) }

    /** 1.4: locked, a bug keeps the turn before it 10 minutes and the card waits under the lock screen; your words don't. */
    /** fix-bug-card-14-b: an earlier build's screenshot files are deleted unread, at each start. */
    @Test fun anEarlierBuildsScreenshotFilesAreDeleted() {
        val names = listOf("report_shot.png", "report_shot.app", "report_shot.tmp")
        names.forEach { java.io.File(app.heyrobot.sys.Paths.dir(ctx), it).writeBytes(byteArrayOf(1, 2)) }
        FeedbackFiles.dropStaleTurn(ctx)
        assertTrue(names.none { java.io.File(app.heyrobot.sys.Paths.dir(ctx), it).exists() })
    }

    @Test fun lockedTheTurnWaitsForTheCard() = runBlocking {
        locked = true
        val t = inHistory("what's 2 plus 2", "5")
        lastTurn = t
        feedback.run("r1", FeedbackCommand(FeedbackKind.BUG, "it said 5"))
        assertTrue(calls[0], calls[0].startsWith("reply [lock] "))
        assertEquals(1, launched.size)
        assertTrue(calls.toString(), "leave" !in calls)
        assertNull(FeedbackFiles.takePrefill(ctx))
        assertEquals(t, FeedbackFiles.takeTurn(ctx)?.turn)
        assertNull(FeedbackFiles.takeTurn(ctx))
    }

    @Test fun anIdeaKeepsNoTurn() = runBlocking {
        lastTurn = app.heyrobot.core.feedback.ReportTurn("hi", "Hello.", at = System.currentTimeMillis())
        feedback.run("r1", FeedbackCommand(FeedbackKind.IDEA, "more voices"))
        assertNull(FeedbackFiles.takeTurn(ctx))
    }

    @Test fun onTheLockScreenItOnlySaysToUnlock() = runBlocking {
        locked = true
        feedback.run("r1", FeedbackCommand(FeedbackKind.BUG, "the timer card is cut off"))
        assertEquals(1, calls.size)
        assertTrue(calls[0], calls[0].startsWith("reply [lock] ") && calls[0].contains(" | [lock] "))
        assertTrue(launched.isEmpty())
        assertNull(FeedbackFiles.takePrefill(ctx))
    }

    @Test fun unlockedYourWordsAreKeptAndThePageOpensWithItsKind() = runBlocking {
        feedback.run("r1", FeedbackCommand(FeedbackKind.IDEA, "a darker theme"))
        assertEquals(2, calls.size)
        assertTrue(calls[0], calls[0].startsWith("reply ") && !calls[0].contains("[lock]"))
        assertEquals("leave", calls[1])
        assertEquals(FeedbackKind.IDEA.name, launched.single().getStringExtra(AppPages.EXTRA_FEEDBACK_KIND))
        val kept = FeedbackFiles.takePrefill(ctx)!!
        assertEquals(FeedbackKind.IDEA, kept.kind)
        assertEquals("a darker theme", kept.text)
    }

    @Test fun thePanelStaysWhenThePageDidntOpen() = runBlocking {
        opens = false
        feedback.run("r1", FeedbackCommand(FeedbackKind.BUG, null))
        assertEquals(1, launched.size)
        assertEquals(1, calls.size)
        attached = false
        feedback.run("r2", FeedbackCommand(FeedbackKind.BUG, null))
        assertEquals(1, launched.size)
        assertEquals(listOf("reply", "reply"), calls.map { it.substringBefore(' ') })
    }

    /** Item 4: locked, "unlock and the report opens" only once the card launched; else the sentence that names the page. */
    @Test fun lockedTheReportOpensOnUnlockOnlyOnceTheCardLaunched() = runBlocking {
        locked = true
        lastTurn = inHistory("what's 2 plus 2", "5")
        feedback.run("r1", FeedbackCommand(FeedbackKind.BUG, null))
        val launchedOk = calls.last()
        opens = false
        feedback.run("r2", FeedbackCommand(FeedbackKind.BUG, null))
        val failed = calls.last()
        assertEquals(2, launched.size)
        assertTrue(launchedOk, launchedOk.startsWith("reply [lock] ") && !launchedOk.contains("Report a problem or send an idea"))
        assertTrue(failed, failed.startsWith("reply [lock] ") && failed.contains("Report a problem or send an idea"))
        FeedbackFiles.takeTurn(ctx)
        Unit
    }

    /** RP3: the bug button or a reply pressed and held: unlocked, the card opens with that turn and the panel goes. */
    @Test fun aTapOpensTheCardWithTheTurn() = runBlocking {
        val t = inHistory("what's 2 plus 2", "5")
        feedback.report(t)
        assertEquals(listOf("leave"), calls.toList())
        assertEquals(FeedbackKind.BUG.name, launched.single().getStringExtra(AppPages.EXTRA_FEEDBACK_KIND))
        assertEquals(t, FeedbackFiles.takeTurn(ctx)?.turn)
    }

    /** RP3: locked, a tap says Phone lock's sentence once, in a notice; the turn waits and the card opens on unlock. */
    @Test fun lockedATapSaysItOnceAndTheCardWaits() = runBlocking {
        locked = true
        val t = inHistory("what's 2 plus 2", "5")
        feedback.report(t)
        assertEquals(1, calls.size)
        assertTrue(calls[0], calls[0].startsWith("notify [lock] ") && !calls[0].contains("Report a problem or send an idea"))
        assertEquals(1, launched.size)
        assertNull(FeedbackFiles.takePrefill(ctx))
        assertEquals(t, FeedbackFiles.takeTurn(ctx)?.turn)
        opens = false
        feedback.report(t)
        assertEquals(2, calls.size)
        assertTrue(calls[1], calls[1].startsWith("notify [lock] ") && calls[1].contains("Report a problem or send an idea"))
        FeedbackFiles.takeTurn(ctx)
        Unit
    }

    private val markCmd = FeedbackCommand(FeedbackKind.BUG, null, mark = true)
    private val LOG_MS = app.heyrobot.core.feedback.ReportCard.LOG_MS

    /** feedback-voice-log: "that didn't work" keeps the turn and marks the moment, says how to send, opens nothing and keeps no words. */
    @Test fun thatDidntWorkKeepsTheMomentForTheNextReport() = runBlocking {
        app.heyrobot.core.VoiceLog.resetForTests()
        val now = System.currentTimeMillis()
        app.heyrobot.core.VoiceLog.addAt(now - 60_000, app.heyrobot.core.VoiceEvent.WAKE, 1)
        lastTurn = ReportTurn("set a timer", "Timer set.", at = now, id = "a1", conv = "c1")
        feedback.run("r1", markCmd)
        assertTrue(calls.toString(), calls.single().startsWith("reply I kept the last 10 minutes for a report."))
        assertTrue(launched.isEmpty())
        assertNull(FeedbackFiles.takePrefill(ctx))
        val m = FeedbackFiles.mark(ctx)!!
        assertTrue(m.at in now..System.currentTimeMillis())
        // fix-feedback-voice-log M4: the 10 minutes before it are copied, without the mark's own event.
        assertEquals(listOf(app.heyrobot.core.VoiceEvent.WAKE), m.events.map { it.event })
        assertEquals(m.at + LOG_MS, m.until)
        // M3 (this test asserted the opposite before: another turn kept dropped the mark): a turn kept between, the retry's
        // report, leaves the mark as it was.
        FeedbackFiles.keepTurn(ctx, lastTurn!!.copy(id = "a2"))
        assertEquals("a2", FeedbackFiles.takeTurnRef(ctx)!!.id)
        assertEquals(m, FeedbackFiles.mark(ctx, m.at + 1))
        // Low 5: 10 minutes from the mark, never renewed by what comes after; deleted once stale.
        assertEquals(m, FeedbackFiles.mark(ctx, m.until))
        assertNull(FeedbackFiles.mark(ctx, m.until + 1))
        assertNull(FeedbackFiles.mark(ctx, m.at + 1))
    }

    @Test fun lockedThatDidntWorkStillKeepsItAndSaysPhoneLocksSentence() = runBlocking {
        app.heyrobot.core.VoiceLog.resetForTests()
        locked = true
        lastTurn = ReportTurn("set a timer", "Timer set.", at = System.currentTimeMillis(), id = "a1", conv = "c1")
        feedback.run("r1", markCmd)
        assertTrue(calls.toString(), calls.single().startsWith("reply [lock] I kept the last 10 minutes"))
        assertTrue(launched.isEmpty())
        assertNotNull(FeedbackFiles.mark(ctx))
        // No turn yet: a turn kept before stays as it was.
        FeedbackFiles.keepTurn(ctx, lastTurn)
        lastTurn = null
        calls.clear()
        feedback.run("r2", markCmd)
        assertEquals("a1", FeedbackFiles.takeTurnRef(ctx)?.id)
    }

    /** fix-feedback-voice-log M2: no turn and nothing in the voice log: nothing is kept, and Robot says so. */
    @Test fun thatDidntWorkWithNothingToKeepSaysSo() = runBlocking {
        app.heyrobot.core.VoiceLog.resetForTests()
        lastTurn = null
        feedback.run("r1", markCmd)
        assertTrue(calls.toString(), calls.single().startsWith("reply There's nothing from the last 10 minutes to keep."))
        assertNull(FeedbackFiles.mark(ctx))
        assertNull(FeedbackFiles.takeTurnRef(ctx))
        // No turn but events (a wake word that opened nothing, say): those are kept, and the reply says so.
        calls.clear()
        app.heyrobot.core.VoiceLog.addAt(System.currentTimeMillis() - 1_000, app.heyrobot.core.VoiceEvent.WAKE, 1)
        feedback.run("r2", markCmd)
        assertTrue(calls.toString(), calls.single().startsWith("reply I kept the last 10 minutes"))
        assertNotNull(FeedbackFiles.mark(ctx))
    }

    /** M1: said to the model's answer, the mark is kept without a word. Low 8: in Car mode it lasts until 10 minutes after the drive. */
    @Test fun aQuietMarkSaysNothingAndADrivingMarkOutlastsTheDrive() {
        app.heyrobot.core.VoiceLog.resetForTests()
        val now = System.currentTimeMillis()
        app.heyrobot.core.VoiceLog.addAt(now - 1_000, app.heyrobot.core.VoiceEvent.WAKE, 1)
        lastTurn = ReportTurn("how do I reset my router", "Hold the button 10 seconds.", at = now, id = "a1", conv = "c1")
        driving = true
        feedback.markQuietly("r1").join()
        assertTrue(calls.toString(), calls.isEmpty())
        val m = FeedbackFiles.mark(ctx)!!
        assertTrue(m.car)
        assertEquals("a1", FeedbackFiles.takeTurnRef(ctx)?.id)
        val end = m.at + 3 * LOG_MS
        assertNotNull(FeedbackFiles.mark(ctx, end))
        FeedbackFiles.carEnded(ctx, end)
        assertEquals(end + LOG_MS, FeedbackFiles.mark(ctx, end)!!.until)
        assertNull(FeedbackFiles.mark(ctx, end + LOG_MS + 1))
    }

    /** fix-feedback-voice-log-b N1: a quiet mark never replaces a spoken one while it lasts, nor the turn it kept. */
    @Test fun aQuietMarkNeverReplacesASpokenOne() = runBlocking {
        app.heyrobot.core.VoiceLog.resetForTests()
        val now = System.currentTimeMillis()
        app.heyrobot.core.VoiceLog.addAt(now - 60_000, app.heyrobot.core.VoiceEvent.WAKE, 1)
        lastTurn = ReportTurn("set an alarm for 7", "Alarm set for 7:00.", at = now, id = "a1", conv = "c1")
        feedback.run("r1", markCmd)
        val first = FeedbackFiles.mark(ctx)!!
        // Then a question to the model, and the phrase said to its answer.
        app.heyrobot.core.VoiceLog.addAt(System.currentTimeMillis(), app.heyrobot.core.VoiceEvent.WAKE, 2)
        lastTurn = ReportTurn("why didn't it ring", "Alarms ring at full volume.", at = now + 1, id = "a2", conv = "c2")
        feedback.markQuietly("r2").join()
        assertEquals(first, FeedbackFiles.mark(ctx))
        assertEquals("a1", FeedbackFiles.takeTurnRef(ctx)?.id)
    }

    /** N3: in Car mode Robot says the moment is kept and there's nothing to do now: never a deadline, never "unlock". */
    @Test fun aDrivingMarkSaysThereIsNothingToDoNow() = runBlocking {
        app.heyrobot.core.VoiceLog.resetForTests()
        app.heyrobot.core.VoiceLog.addAt(System.currentTimeMillis() - 1_000, app.heyrobot.core.VoiceEvent.WAKE, 1)
        driving = true
        locked = true
        feedback.run("r1", markCmd)
        val said = calls.single()
        assertTrue(said, said.startsWith("reply [lock] I kept the last 10 minutes for a report. Nothing to do now"))
        assertFalse(said, "next 10 minutes" in said)
        // fix-feedback-voice-log-c N9: the limit, from Car mode's end.
        assertTrue(said, "“report a bug” within 10 minutes of leaving Car mode" in said)
        // fix-feedback-voice-log-d 5: a drive over 8 hours outlasts the mark, and the sentence says so.
        assertTrue(said, "8 hours" in said)
        val fr = app.heyrobot.core.i18n.PanelStrings.feedbackMarkedDriving().render(Langs.of(app.heyrobot.core.i18n.Lang.FR))
        assertTrue(fr, "instant\u00a0:" in fr)
        assertNotNull(FeedbackFiles.mark(ctx))
    }

    /** fix-feedback-voice-log-c N7: "report a bug" after a mark and another turn reports the marked turn, not the newer one. */
    @Test fun aBugAfterAMarkReportsTheMarkedTurn() = runBlocking {
        app.heyrobot.core.VoiceLog.resetForTests()
        lastTurn = ReportTurn("set an alarm for 7", "Alarm set for 7:00.", at = System.currentTimeMillis(), id = "a1", conv = "c1")
        feedback.run("r1", markCmd)
        // Then a question to the model, and "report a bug" said after its answer.
        lastTurn = ReportTurn("why didn't it ring", "Alarms ring at full volume.", at = System.currentTimeMillis(), id = "a2", conv = "c1")
        feedback.run("r2", FeedbackCommand(FeedbackKind.BUG, null))
        assertEquals(1, launched.size)
        assertEquals("a1", FeedbackFiles.takeTurnRef(ctx)?.id)
        // Once the card has taken it, the newest turn goes, as before.
        feedback.run("r3", FeedbackCommand(FeedbackKind.BUG, null))
        assertEquals("a2", FeedbackFiles.takeTurnRef(ctx)?.id)
    }

    /** fix-feedback-voice-log-c N8: the mark's turn lasts as long as the mark: 10 minutes, or until 10 minutes after Car mode ends. */
    @Test fun theMarksTurnLastsAsLongAsTheMark() = runBlocking {
        val f = java.io.File(app.heyrobot.sys.Paths.dir(ctx), ReportTurn.FILE)
        fun ref() = app.heyrobot.core.feedback.ReportTurnRef.fromJson(f.takeIf { it.exists() }?.readText())
        app.heyrobot.core.VoiceLog.resetForTests()
        lastTurn = ReportTurn("set an alarm for 7", "Alarm set for 7:00.", at = System.currentTimeMillis(), id = "a1", conv = "c1")
        feedback.run("r1", markCmd)
        val m = FeedbackFiles.mark(ctx)!!
        assertEquals(m.until, ref()!!.until)
        FeedbackFiles.dropStaleTurn(ctx, now = m.until)
        assertNotNull(ref())
        FeedbackFiles.dropStaleTurn(ctx, now = m.until + 1)
        assertNull(ref())
        // In Car mode: kept through the drive, then until 10 minutes after it ends, and dropped with the mark.
        driving = true
        feedback.run("r2", markCmd)
        val d = FeedbackFiles.mark(ctx)!!
        val end = d.at + 3 * LOG_MS
        FeedbackFiles.dropStaleTurn(ctx, now = end)
        assertEquals("a1", ref()?.id)
        FeedbackFiles.carEnded(ctx, end)
        assertEquals(end + LOG_MS, ref()!!.until)
        FeedbackFiles.dropStaleTurn(ctx, now = end + LOG_MS)
        assertNotNull(ref())
        FeedbackFiles.dropStaleTurn(ctx, now = end + LOG_MS + 1)
        assertNull(ref())
        assertNull(FeedbackFiles.mark(ctx, end + LOG_MS + 1))
    }

    /** fix-feedback-voice-log-d 1: a mark keeps where its turn is, never its words: History gives them, and with none the card says it's gone. */
    @Test fun aMarkedTurnIsReadFromHistoryOnly() = runBlocking {
        app.heyrobot.core.VoiceLog.resetForTests()
        lastTurn = inHistory("set an alarm for 7", "Alarm set for 7:00.")
        feedback.run("r1", markCmd)
        val newer = ReportTurn("why didn't it ring", "Alarms ring at full volume.", at = System.currentTimeMillis(), id = "a2", conv = "c1")
        lastTurn = newer
        feedback.run("r2", FeedbackCommand(FeedbackKind.BUG, null))
        assertEquals("Alarm set for 7:00.", FeedbackFiles.cardTurn(ctx, FeedbackFiles.takeTurnRef(ctx)!!, launched.last())?.answer)
        // Not in History (Save conversations off, or deleted since): the card gets no words from anywhere.
        lastTurn = ReportTurn("set an alarm for 8", "Alarm set for 8:00.", at = System.currentTimeMillis(), id = "a1", conv = "c-never-saved")
        feedback.run("r3", markCmd)
        lastTurn = newer
        feedback.run("r4", FeedbackCommand(FeedbackKind.BUG, null))
        val r = FeedbackFiles.takeTurnRef(ctx)!!
        assertEquals("c-never-saved", r.conv)
        assertNull(FeedbackFiles.cardTurn(ctx, r, launched.last()))
    }

    /** fix-feedback-voice-log-d 2: a second Car mode mark with no turn: the first one's turn still ends 10 minutes after the drive. */
    @Test fun carEndedEndsAnEarlierMarksTurnToo() = runBlocking {
        val f = java.io.File(app.heyrobot.sys.Paths.dir(ctx), ReportTurn.FILE)
        app.heyrobot.core.VoiceLog.resetForTests()
        driving = true
        lastTurn = ReportTurn("set an alarm for 7", "Alarm set for 7:00.", at = System.currentTimeMillis(), id = "a1", conv = "c1")
        feedback.run("r1", markCmd)
        val first = FeedbackFiles.mark(ctx)!!
        // A new conversation: no turn, only events.
        lastTurn = null
        app.heyrobot.core.VoiceLog.addAt(first.at + 5, app.heyrobot.core.VoiceEvent.WAKE, 1)
        FeedbackFiles.keepMark(ctx, app.heyrobot.core.feedback.ReportMark.of(first.at + 5, FeedbackFiles.voiceLogNow(ctx), car = true))
        val second = FeedbackFiles.mark(ctx, first.at + 5)!!
        assertTrue(second.until > first.until)
        val end = second.at + 3 * LOG_MS
        FeedbackFiles.carEnded(ctx, end)
        assertEquals(end + LOG_MS, app.heyrobot.core.feedback.ReportTurnRef.fromJson(f.readText())!!.until)
        assertEquals(end + LOG_MS, FeedbackFiles.mark(ctx, end)!!.until)
    }

    /** fix-feedback-voice-log-d 3: :voice started again mid-drive (it died, or the phone restarted): Car mode is off, so the mark ends 10 minutes on. */
    @Test fun aRestartedVoiceEndsACarModeMark() = runBlocking {
        val f = java.io.File(app.heyrobot.sys.Paths.dir(ctx), ReportTurn.FILE)
        app.heyrobot.core.VoiceLog.resetForTests()
        driving = true
        lastTurn = ReportTurn("set an alarm for 7", "Alarm set for 7:00.", at = System.currentTimeMillis(), id = "a1", conv = "c1")
        feedback.run("r1", markCmd)
        val m = FeedbackFiles.mark(ctx)!!
        val start = m.at + 3 * LOG_MS
        FeedbackFiles.voiceStarted(ctx, start)
        assertEquals(start + LOG_MS, FeedbackFiles.mark(ctx, start)!!.until)
        assertFalse(FeedbackFiles.mark(ctx, start)!!.car)
        assertEquals(start + LOG_MS, app.heyrobot.core.feedback.ReportTurnRef.fromJson(f.readText())!!.until)
    }

    /** fix-feedback-voice-log-e 2: a card Android recreates has no marked turn once its mark ended, though its ref says 8 hours. */
    @Test fun aRecreatedCardDropsAMarksTurnOnceTheMarkEnded() = runBlocking {
        val f = java.io.File(app.heyrobot.sys.Paths.dir(ctx), ReportTurn.FILE)
        app.heyrobot.core.VoiceLog.resetForTests()
        driving = true
        lastTurn = ReportTurn("set an alarm for 7", "Alarm set for 7:00.", at = System.currentTimeMillis(), id = "a1", conv = "c1")
        feedback.run("r1", markCmd)
        val m = FeedbackFiles.mark(ctx)!!
        val saved = f.readText()
        assertEquals(m.at, app.heyrobot.core.feedback.ReportTurnRef.fromJson(saved)!!.mark)
        assertNotNull(FeedbackFiles.restoredTurn(ctx, saved, null, m.at + LOG_MS))
        // Car mode ends; 11 minutes on, Android recreates the card with the ref it saved while driving.
        val end = m.at + 2 * LOG_MS
        FeedbackFiles.carEnded(ctx, end)
        assertNull(FeedbackFiles.restoredTurn(ctx, saved, null, end + LOG_MS + 60_000))
    }

    /** fix-feedback-voice-log-f 1: a second Car mode mark with no turn, then park: the first mark's turn isn't the second's. */
    @Test fun anEarlierMarksTurnIsNotTheMarkedTurnOnceParked() = runBlocking {
        app.heyrobot.core.VoiceLog.resetForTests()
        driving = true
        val t1 = System.currentTimeMillis()
        lastTurn = ReportTurn("set an alarm for 7", "Alarm set for 7:00.", at = t1, id = "a1", conv = "c1")
        feedback.run("r1", markCmd)
        val first = FeedbackFiles.mark(ctx)!!
        lastTurn = null
        app.heyrobot.core.VoiceLog.addAt(first.at + 5, app.heyrobot.core.VoiceEvent.WAKE, 1)
        FeedbackFiles.keepMark(ctx, app.heyrobot.core.feedback.ReportMark.of(first.at + 5, FeedbackFiles.voiceLogNow(ctx), car = true))
        val end = first.at + 5 + LOG_MS / 2
        FeedbackFiles.carEnded(ctx, end)
        // Same end, other mark: "report a bug" keeps the newest turn instead, and the card's file gives no turn 11 minutes on.
        assertNull(FeedbackFiles.markedTurn(ctx, end + 1))
        assertNull(FeedbackFiles.takeTurnRef(ctx, t1 + LOG_MS + 60_000))
    }

    /** fix-feedback-voice-log-e 5: a failed turn write deletes the turn kept before, so no older turn stands in for it. */
    @Test fun aFailedTurnWriteDeletesTheOldTurn() {
        val f = java.io.File(app.heyrobot.sys.Paths.dir(ctx), ReportTurn.FILE)
        val now = System.currentTimeMillis()
        FeedbackFiles.keepTurn(ctx, ReportTurn(null, null, at = now, id = "a1", conv = "c1"))
        assertTrue(f.exists())
        val block = java.io.File(f.parentFile, ".${f.name}.tmp")
        java.io.File(block, "x").apply { parentFile!!.mkdirs(); writeText("x") }
        try {
            FeedbackFiles.keepTurn(ctx, ReportTurn(null, null, at = now + 1, id = "a2", conv = "c1"))
            assertFalse(f.exists())
        } finally { block.deleteRecursively() }
    }

    // ------------------------------------------------------------------ c14c-C1: after Robot's own text-only reply

    private val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())

    /** The main looper run, and the background threads given time, until [done] or [timeoutMs]: false if it never came. */
    private fun idle(timeoutMs: Long = 20_000, done: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            looper.idle()
            if (done()) return true
            if (System.currentTimeMillis() >= end) return false
            Thread.sleep(20)
        }
    }

    /** [q] typed in the panel (PanelController.send), to the end of its turn: the reply's text. */
    private fun ask(q: String): String {
        val before = PanelController.state.value.turns.size
        idle { PanelController.send(q) }
        idle { PanelController.state.value.let { s -> !s.busy && s.turns.size == before + 2 && !s.turns.last().streaming } }
        return PanelController.state.value.turns.last().text
    }

    /** [question] answered by Robot itself, then [phrase]: the mark reply in [langs], the moment kept, never a model turn. */
    private fun robotsOwn(question: String, phrase: String, langs: Langs) {
        VoiceHub.init(ctx)
        PanelController.newConversation(locked = false)
        idle { !PanelController.state.value.busy }
        app.heyrobot.core.VoiceLog.resetForTests()
        app.heyrobot.core.VoiceLog.addAt(System.currentTimeMillis() - 60_000, app.heyrobot.core.VoiceEvent.WAKE, 1)
        try {
            val answer = ask(question)
            assertTrue("Robot answered \"$question\" itself: $answer", answer.isNotBlank())
            val reply = ask(phrase)
            val marked = app.heyrobot.core.i18n.PanelStrings.feedbackMarked().render(langs)
            assertTrue("the mark reply, not a turn for the model: $reply", reply.startsWith(marked.take(24)))
            assertNotNull("the moment is kept", FeedbackFiles.mark(VoiceHub.app))
        } finally {
            PanelController.newConversation(locked = false)
            FeedbackFiles.mark(VoiceHub.app, Long.MAX_VALUE) // a stale mark is deleted: none is left for the next test
        }
    }

    /**
     * c14c-C1: "that didn't work" after a sum Robot worked out itself (PanelSums, text-only through the routine host) gives
     * the mark reply. Fails on 4a1a9d979: routineHost.finish marks the sum's reply as the model's (finishReply's
     * answers.gave, never answers.local), so the phrase goes to the model as a reply to an answer it never gave.
     */
    @Test fun thatDidntWorkAfterASumGivesTheMarkReply() = robotsOwn("what's 15 percent of 80", "that didn't work", Langs.EN)

    /** c14c-C1 in French: the router is language-blind, and so is the gap. Fails on 4a1a9d979 for the same reason. */
    @Test fun caAPasMarcheAfterAFrenchSumGivesTheMarkReply() =
        robotsOwn("combien font 15 pour cent de 80", "ça a pas marché", Langs.of(app.heyrobot.core.i18n.Lang.FR))

    /** c14c-C1: a last-time answer (PanelLastTime, text-only) the same. Fails on 4a1a9d979 for the same reason. */
    @Test fun thatDidntWorkAfterALastTimeAnswerGivesTheMarkReply() =
        robotsOwn("when did I last water the plants?", "that didn't work", Langs.EN)
}
