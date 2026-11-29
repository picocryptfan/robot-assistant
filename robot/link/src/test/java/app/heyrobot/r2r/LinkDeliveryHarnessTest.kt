// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.r2r

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.link.DeskWay
import app.heyrobot.core.link.LinkCapability
import app.heyrobot.core.link.LinkCardText
import app.heyrobot.core.link.LinkEvent
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevel
import app.heyrobot.core.link.LinkLogEntry
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkWay
import app.heyrobot.core.link.PairCodeForm
import app.heyrobot.core.link.UseCodeResult
import app.heyrobot.core.link.requests.FbAsk
import app.heyrobot.core.link.requests.LinkCaps
import app.heyrobot.core.link.requests.LinkRequest
import app.heyrobot.core.link.requests.LinkRequests
import app.heyrobot.core.link.requests.RequestType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/**
 * r2r-msg-2 (docs/plans/r2r-messages.md "Delivery and message states", job 2), written before the fix, from Alex's side:
 * Alex asks Sam's Robot when they're free Friday, and Alex's Requests line says what really became of it. Two Robots in
 * one JVM over the fake push server, each with a real desk; the push server refuses ([FakePushServer.down]) or stalls
 * ([FakePushServer.hold]) as each test says; the clocks stand still unless a test moves them. Alex's words become the same
 * FbAsk on the panel (PanelLinkAsk* tests, r2r-msg-1): here each phrasing is the request it made, in its language.
 * Requests' words are LinkCardText.state's, as RequestsScreen shows them.
 */
class LinkDeliveryHarnessTest {
    private companion object {
        /** The harness's ceiling for one call to a node (one link thread doing real crypto beside other builds). */
        const val HANG_S = 120L
        /** How long a line may take to change once its cause is there. */
        const val STEP_MS = 60_000L
        const val HOUR_MS = 3_600_000L
        val EN: Langs = Langs.EN
        val FR: Langs = Langs.of(Lang.FR)
        val ANSWERED_EN = setOf("Delivered", "Waiting for Sam", "Answered", "Declined")
        val ANSWERED_FR = setOf("Livrée", "En attente de Sam", "Réponse reçue", "Refusée")
        const val ASK_EN = "Ask Sam's Robot when they're free Friday"
        const val ASK_FR = "demande au Robot de Sam quand il est libre vendredi"
    }

    @get:Rule val tmp = TemporaryFolder(File("build/tmp").apply { mkdirs() })
    @get:Rule val timeout: Timeout = Timeout.seconds(240)
    private val t0 = 1_790_000_000_000L
    private val robots = ArrayList<TestRobot>()
    @After fun tearDown() { for (r in robots) r.node?.close() }

    /** The Friday after t0 (UTC), as the panel's "Friday" makes it: the whole day. */
    private val friday: Long = Instant.ofEpochMilli(t0).atZone(ZoneOffset.UTC).toLocalDate().with(TemporalAdjusters.next(DayOfWeek.FRIDAY))
        .atStartOfDay(ZoneOffset.UTC).toEpochSecond()

    private fun robot(name: String, push: FakePushServer, desk: TestDeskEnv = TestDeskEnv()): TestRobot =
        TestRobot(tmp.newFolder(), FakeEnv(t0), null, 0, null, push, name, deskEnv = desk).also { robots += it; it.n().start(); it.n().wake() }
    private fun until(what: String, timeoutMs: Long = STEP_MS, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (check()) return; Thread.sleep(20) }
        throw AssertionError("timed out: $what")
    }
    private fun idle(vararg rs: TestRobot) {
        repeat(3) { for (r in rs) { r.n().pump().get(HANG_S, TimeUnit.SECONDS); r.n().settle().get(HANG_S, TimeUnit.SECONDS) }; Thread.sleep(50) }
    }
    private fun active(r: TestRobot): String {
        until("an active pairing", HANG_S * 1000) { r.n().pairings().get().values.any { it == PairingState.ACTIVE } }
        return r.n().pairings().get().entries.first { it.value == PairingState.ACTIVE }.key
    }
    /** Alex and Sam paired; Sam's Robot asks first for free/busy asks where that level exists (a card, answered "waiting"). */
    private fun pair(alex: TestRobot, sam: TestRobot): String {
        val code = alex.n().makeCode(LinkMode.PRIVATE, false).get(HANG_S, TimeUnit.SECONDS).code!!
        assertEquals(UseCodeResult.SENT, sam.n().useCode(code.text(), PairCodeForm.PASTED, LinkMode.PRIVATE).get(HANG_S, TimeUnit.SECONDS).result)
        val samOnAlex = active(alex)
        sam.n().setLevel(active(sam), LinkCapability.FREE_BUSY, LinkLevel.ASK).get(HANG_S, TimeUnit.SECONDS)
        idle(alex, sam)
        return samOnAlex
    }
    private fun ask(from: TestRobot, lang: String): Pair<LinkRequest, ByteArray> {
        val r = LinkRequest.of(FbAsk(friday, friday + 86_400), from.env.now() / 1000, lang, LinkRequests.DEFAULT_TTL)
        return r to LinkRequests.encode(r)!!
    }
    private fun queue(from: TestRobot, pairing: String, r: LinkRequest, bytes: ByteArray): QueueProblem? =
        from.n().queue(pairing, RequestType.FB_ASK.code, r.id, r.at, r.ttl, bytes).get(HANG_S, TimeUnit.SECONDS)
    private fun outLines(r: TestRobot, id: String) =
        r.n().onLinkThread { r.desk!!.view()?.lines.orEmpty().filter { it.entry.id == id && it.entry.way == DeskWay.OUT }.map { it.entry.state } }.get(HANG_S, TimeUnit.SECONDS)
    /** What [r]'s Requests says of [id] (its line's state, in [l]), or null when Requests has no line for it. */
    private fun shown(r: TestRobot, id: String, l: Langs): String? = outLines(r, id).firstOrNull()?.let { LinkCardText.state(it, Phrase.plain("Sam")).render(l) }
    /** Sam's Robot as Alex last heard it reads [types] (its caps): an older Robot's list, or the one after its update. */
    private fun theyRead(r: TestRobot, pairing: String, types: Set<RequestType>) =
        r.n().onLinkThread { val p = r.state.pairings.getValue(pairing); p.caps = LinkCaps.bitmap(types); r.state.put(p) }.get(HANG_S, TimeUnit.SECONDS)

    /**
     * M2-1. Fails on the base at "nothing has carried it": the desk writes Sent when the request is queued (LinkDesk.queued,
     * link LinkDesk.kt:290), so Requests reads "Sent" while every post is refused; deliver()'s "the push server took it"
     * (LinkNode.kt:464) never reaches the desk.
     */
    private fun askFreeFriday(said: String, lang: String, l: Langs, waiting: String, sent: String, answered: Set<String>) {
        val push = FakePushServer()
        val alex = robot("Alex", push)
        val sam = robot("Sam", push)
        val samOnAlex = pair(alex, sam)
        push.down = true // nothing carries it: the push server refuses every post
        val (r, bytes) = ask(alex, lang)
        assertNull(said, queue(alex, samOnAlex, r, bytes))
        idle(alex)
        assertEquals("$said: in Alex's outbox, nothing has carried it", waiting, shown(alex, r.id, l))
        val posted = push.posts.size
        push.hold = true // the push server takes it (201) and hands it on only at release: carried, not yet received
        push.down = false
        alex.env.clock.addAndGet(HOUR_MS) // past the failed tries' backoff
        until("$said: the push server took it") { alex.n().pump().get(HANG_S, TimeUnit.SECONDS); push.posts.size > posted && shown(alex, r.id, l) != waiting }
        assertEquals("$said: the push server took it, Sam's Robot hasn't answered", sent, shown(alex, r.id, l))
        push.hold = false
        push.release() // Sam's Robot gets it and answers
        until("$said: Sam's Robot answered") { idle(alex, sam); shown(alex, r.id, l) in answered }
        assertEquals("$said: one line", 1, outLines(alex, r.id).size)
    }

    @Test fun m2_1_askSamsRobotWhenTheyreFreeFriday_waitingToSendThenSentThenDelivered() =
        askFreeFriday(ASK_EN, "en", EN, "Waiting to send", "Sent", ANSWERED_EN)

    @Test fun m2_1_typo_askSamsRobotWhenTheyreFreeFriday_sameStates() =
        askFreeFriday("ask Sams robot when theyre free friday", "en", EN, "Waiting to send", "Sent", ANSWERED_EN)

    /** French, une demande: the feminine forms (un message's come with r2r-msg-3's messages). */
    @Test fun m2_1_french_uneDemande_enAttenteDenvoiPuisEnvoyeePuisLivree() =
        askFreeFriday(ASK_FR, "fr", FR, "En attente d’envoi", "Envoyée", ANSWERED_FR)

    /**
     * M2-4. Fails on the base at "written first": LinkNode.queue answers NOT_READ before the desk hears of the request
     * (LinkNode.kt:279), so Alex's ask vanishes from Requests instead of staying with its reason.
     */
    private fun refusedThenTryAgain(said: String, lang: String, l: Langs, refused: String, answered: Set<String>) {
        val push = FakePushServer()
        val alex = robot("Alex", push)
        val sam = robot("Sam", push)
        val samOnAlex = pair(alex, sam)
        theyRead(alex, samOnAlex, LinkCaps.SUPPORTED - RequestType.FB_ASK) // Sam's Robot can't read this ask yet
        val (r, bytes) = ask(alex, lang)
        assertEquals(said, QueueProblem.NOT_READ, queue(alex, samOnAlex, r, bytes))
        assertEquals("$said: the line is written first and keeps its reason", refused, shown(alex, r.id, l))
        // Sam's Robot updates; Alex taps Try again (the follow-up): the same ask is queued once more, on the same line.
        theyRead(alex, samOnAlex, LinkCaps.SUPPORTED)
        assertNull("$said: Try again", queue(alex, samOnAlex, r, bytes))
        until("$said: tried again, it went") { idle(alex, sam); shown(alex, r.id, l) in answered }
        assertEquals("$said: one line, not two", 1, outLines(alex, r.id).size)
    }

    @Test fun m2_4_refusedSend_notDeliveredTryAgain_thenTryAgainSendsIt() =
        refusedThenTryAgain(ASK_EN, "en", EN, "Not delivered · Ask Robot again", ANSWERED_EN)

    @Test fun m2_4_french_pasLivreeReessaie_thenTryAgainSendsIt() =
        refusedThenTryAgain(ASK_FR, "fr", FR, "Pas livrée · Redemande à Robot", ANSWERED_FR)

    /**
     * M2-3. Fails on the base at "Sam's Robot read the spooled push": nothing reads SPOOL (LinkStateStore.kt:46; LinkNode.start's
     * "what waits in the push spool" is only its comment), so a push that came while :link was stopped is lost. The receiver's
     * own write (SPOOL before the job) is the app's and isn't here: this test spools as it must, then starts :link again.
     */
    @Test fun m2_3_aPushSpooledWhileLinkWasStopped_isReadAtTheNextStart_evenWithTheJobQueueFull() {
        val push = FakePushServer()
        val samDesk = TestDeskEnv()
        val alex = robot("Alex", push)
        val sam = robot("Sam", push, samDesk)
        val samOnAlex = pair(alex, sam)
        sam.n().close(); sam.node = null // Android stopped Sam's :link: a push that comes now reaches no node
        val seen = push.plains.size
        val (r, bytes) = ask(alex, "en")
        assertNull(queue(alex, samOnAlex, r, bytes))
        until("Alex's ask reached the push server") { alex.n().pump().get(HANG_S, TimeUnit.SECONDS); push.plains.size > seen }
        val full = object : JobSlots {
            override fun pending(): List<Int> = List(PushJobs.MAX_PENDING) { PushJobs.FIRST_ID + it }
            override fun schedule(id: Int, e: PushEvent): Boolean = true
        }
        // r2r-msg-2-b: through the receiver's own path (LinkPushReceiver.onMessage's) with :link's node not open: SPOOL first.
        for ((instance, plain) in push.plains.drop(seen)) {
            val asked = ArrayList<PushEvent>()
            assertTrue("the receiver wrote the push to SPOOL", PushSpool.received(instance, plain, { sam.records }, sam.env.now() / 1000) { e -> asked += e; PushJobs.schedule(full, e) })
            assertFalse("JobScheduler already holds 50 of Robot's jobs", PushJobs.schedule(full, asked.single()))
        }
        assertEquals("in Sam's encrypted state store", push.plains.size - seen, sam.records.keys().count { it.purpose == app.heyrobot.core.link.LinkPurpose.SPOOL })
        // :link starts again on the same state (a later job, or Robot opened), as the job does.
        val again = TestRobot(sam.dir, sam.env, null, 0, null, push, "Sam", deskEnv = samDesk, key = sam.key, restart = true)
            .also { robots += it; it.n().start(); it.n().wake(quiet = true) }
        until("Sam's Robot read the spooled push and answered Alex") { idle(alex, again); shown(alex, r.id, EN) in ANSWERED_EN }
        assertTrue("the job emptied the spool", again.n().onLinkThread { again.state.spool.isEmpty() }.get(HANG_S, TimeUnit.SECONDS))
        idle(alex, again)
        assertEquals("read once: one line", 1, outLines(alex, r.id).size)
        assertEquals("read once: gone from the store", 0, again.records.keys().count { it.purpose == app.heyrobot.core.link.LinkPurpose.SPOOL })
    }

    /**
     * r2r-msg-2-b F2: Alex removes Sam (UNPAIR, answeredByAck false: it leaves Alex's outbox once carried, LinkNode.kt:452)
     * while Sam's :link is stopped. The push reaches Sam's receiver, which writes it to SPOOL; :link starts and reads it once.
     */
    @Test fun m2_3_anUnpairThatComesWhileLinkIsStopped_landsInSpool_andIsReadOnceAtTheNextStart() {
        val push = FakePushServer()
        val samDesk = TestDeskEnv()
        val alex = robot("Alex", push)
        val sam = robot("Sam", push, samDesk)
        val samOnAlex = pair(alex, sam)
        val alexOnSam = active(sam)
        sam.n().close(); sam.node = null // Android stopped Sam's :link
        val seen = push.plains.size
        assertTrue("Alex removed Sam", alex.n().unpair(samOnAlex).get(HANG_S, TimeUnit.SECONDS))
        until("Alex's unpair reached the push server") { alex.n().pump().get(HANG_S, TimeUnit.SECONDS); push.plains.size > seen }
        for ((instance, plain) in push.plains.drop(seen))
            assertTrue("the receiver wrote the push to SPOOL", PushSpool.received(instance, plain, { sam.records }, sam.env.now() / 1000) { true })
        assertTrue("in Sam's encrypted state store", sam.records.keys().any { it.purpose == app.heyrobot.core.link.LinkPurpose.SPOOL })
        val again = TestRobot(sam.dir, sam.env, null, 0, null, push, "Sam", deskEnv = samDesk, key = sam.key, restart = true)
            .also { robots += it; it.n().start(); it.n().wake(quiet = true) }
        until("Sam's Robot read Alex's unpair") { again.n().pump().get(HANG_S, TimeUnit.SECONDS); again.n().pairings().get()[alexOnSam] != PairingState.ACTIVE }
        assertEquals("read once: gone from the store", 0, again.records.keys().count { it.purpose == app.heyrobot.core.link.LinkPurpose.SPOOL })
    }

    /** Codes whose `a` is a way, a step or a state, never a request's type. */
    private val notTyped = setOf(LinkEvent.START, LinkEvent.CONNECT, LinkEvent.DISCONNECT, LinkEvent.DROPPED, LinkEvent.UNDECRYPTED,
        LinkEvent.SEND_FAILED, LinkEvent.ACK_IN, LinkEvent.TOR, LinkEvent.PUSH, LinkEvent.HELLO, LinkEvent.PAIR, LinkEvent.NO_NETWORK,
        LinkEvent.LISTEN, LinkEvent.REQUEST_OUT)
    /**
     * r2r-msg-2-b F1 (check-r2r-msg-2): with Robot's Network off, "ask Sam's Robot if they're free Friday" waits in Alex's
     * outbox. Fails at 05f0b06ac at "asked once": each pump asks for the job again at the item's due time, already past
     * (LinkNode.kt:208), and JobScheduler stops a running job it's asked for again.
     */
    @Test fun m2_2_pushDown_aWaitingAskAsksForTheOutboxJobOnce_neverInThePast() {
        val push = FakePushServer()
        val alex = robot("Alex", push)
        val sam = robot("Sam", push)
        val samOnAlex = pair(alex, sam)
        push.down = true // the push server refuses every post, so the ask waits (Network off asks for no job at all: r2r-msg-2-e B1)
        val before = alex.env.outboxAsked.size
        val (r, bytes) = ask(alex, "en")
        assertNull("queued", queue(alex, samOnAlex, r, bytes))
        repeat(5) { alex.n().pump().get(HANG_S, TimeUnit.SECONDS) }
        val now = alex.env.now() / 1000
        val got = alex.env.outboxAsked.drop(before)
        assertEquals("asked once for the outbox job: $got (now $now)", 1, got.size)
        assertTrue("never in the past: at now + PUMP_SECONDS or later: $got (now $now)", (got.single() ?: 0) >= now + LinkNode.PUMP_SECONDS)
    }

    /**
     * r2r-msg-2-b F1: the outbox job's own run (LinkJobService's OUTBOX_ID) never asks for OUTBOX_ID, which would stop it;
     * once it has ended the next job is asked for once. Uses outboxJobRun, which 05f0b06ac hasn't (written with the fix).
     */
    @Test fun m2_2_theOutboxJobsOwnRunNeverAsksForItself_thenOnceItEnds() {
        val push = FakePushServer()
        val alex = robot("Alex", push)
        val sam = robot("Sam", push)
        val samOnAlex = pair(alex, sam)
        push.down = true // the ask waits with Network on (r2r-msg-2-e B1)
        val (r, bytes) = ask(alex, "en")
        assertNull("queued", queue(alex, samOnAlex, r, bytes))
        alex.n().pump().get(HANG_S, TimeUnit.SECONDS)
        alex.env.clock.addAndGet(HOUR_MS) // the job's time came: it runs
        alex.n().outboxJobRun(true).get(HANG_S, TimeUnit.SECONDS)
        val inRun = alex.env.outboxAsked.size
        repeat(3) { alex.n().pump().get(HANG_S, TimeUnit.SECONDS) }
        assertEquals("nothing asked from inside the job's run: ${alex.env.outboxAsked.drop(inRun)}", inRun, alex.env.outboxAsked.size)
        alex.n().outboxJobRun(false).get(HANG_S, TimeUnit.SECONDS)
        val now = alex.env.now() / 1000
        val after = alex.env.outboxAsked.drop(inRun)
        assertEquals("asked once its run ended: $after (now $now)", 1, after.size)
        assertTrue("never in the past: $after (now $now)", (after.single() ?: 0) >= now + LinkNode.PUMP_SECONDS)
    }

    /**
     * r2r-msg-2-e B1 (check-r2r-msg-2-b): with Robot's Network off nothing can be tried, so no outbox job is asked for; Network
     * on asks for one and the ask goes out. Fails at 83e0e129b at "at most one job after the first": each job's end asks for
     * the next 30 s on (LinkNode.kt:207), a 60 s job every 90 s for as long as Network stays off.
     */
    @Test fun m2_2_networkOff_noOutboxJobsForAnHour_networkOnAsksForOneAndItGoesOut() {
        val push = FakePushServer()
        val alex = robot("Alex", push)
        val sam = robot("Sam", push)
        val samOnAlex = pair(alex, sam)
        alex.env.network.set(false) // Robot's Network off on Alex's phone
        val (r, bytes) = ask(alex, "en")
        assertNull("queued", queue(alex, samOnAlex, r, bytes))
        alex.n().pump().get(HANG_S, TimeUnit.SECONDS)
        val first = alex.env.outboxAsked.size
        var mid = first
        for (i in 1..6) { // an hour of the test's clock, a job every 10 minutes, as JobScheduler runs one asked for
            alex.env.clock.addAndGet(10 * 60_000L)
            alex.n().outboxJobRun(true).get(HANG_S, TimeUnit.SECONDS)
            alex.n().pump().get(HANG_S, TimeUnit.SECONDS)
            alex.n().outboxJobRun(false).get(HANG_S, TimeUnit.SECONDS)
            if (i == 3) mid = alex.env.outboxAsked.size
        }
        val off = alex.env.outboxAsked.drop(first).filterNotNull()
        assertTrue("at most one job after the first: $off", off.size <= 1)
        assertTrue("none at all once nothing can be tried: ${alex.env.outboxAsked.drop(mid)}", alex.env.outboxAsked.drop(mid).filterNotNull().isEmpty())
        val on = alex.env.outboxAsked.size
        val posted = push.posts.size
        push.hold = true // the push server takes it and holds it: out, not yet answered
        alex.env.network.set(true)
        until("Network on: the ask went out") { alex.n().pump().get(HANG_S, TimeUnit.SECONDS); push.posts.size > posted }
        idle(alex)
        val now = alex.env.now() / 1000
        val asked = alex.env.outboxAsked.drop(on).filterNotNull()
        assertEquals("Network on asks for one job: $asked (now $now)", 1, asked.size)
        assertTrue("never in the past: $asked (now $now)", asked.single() >= now + LinkNode.PUMP_SECONDS)
        push.hold = false
        push.release()
    }

    /**
     * r2r-msg-2-e B3 (check-r2r-msg-2-b): a push while :link's node is slow. Fails at 83e0e129b at "the receiver returns at
     * once": keep() waits up to 10 s on the receiver's main thread for the node's spool (LinkPush.kt:317), then hands the job
     * the push's bytes too, so the spool and the job each read it.
     */
    @Test fun m2_3_aPushWhileTheNodeIsSlow_theReceiverReturnsAtOnce_andItIsReadOnce() {
        val alex = robot("Alex", FakePushServer())
        val n = alex.n()
        val gate = java.util.concurrent.CountDownLatch(1)
        val busy = n.onLinkThread { gate.await(HANG_S, TimeUnit.SECONDS) } // the node's thread busy (a long send, a slow disk)
        val asked = java.util.concurrent.CopyOnWriteArrayList<PushEvent>()
        PushSpool.node = n
        val ms = try {
            val t = System.nanoTime()
            PushSpool.received(java.util.UUID.randomUUID().toString(), byteArrayOf(1, 2, 3), { alex.records }, alex.env.now() / 1000) { e -> asked += e; true }
            (System.nanoTime() - t) / 1_000_000
        } finally { gate.countDown(); PushSpool.node = null }
        assertTrue("the receiver returns at once: $ms ms", ms < 2_000)
        busy.get(HANG_S, TimeUnit.SECONDS)
        until("the push kept or handed on") { asked.isNotEmpty() }
        val spooled = n.onLinkThread { alex.state.spool.size }.get(HANG_S, TimeUnit.SECONDS)
        val carried = asked.count { it.bytes != null }
        assertEquals("read once: in the spool ($spooled) or carried by a job ($carried), not both", 1, spooled + carried)
    }

    private fun logSince(r: TestRobot, from: Int): List<LinkLogEntry> = r.log.snapshot().drop(from)
    private fun typed(got: List<LinkLogEntry>) = got.any { it.event !in notTyped && it.a == RequestType.FB_ASK.code }

    /** M2-7. Fails on the base: queue() writes no code (LinkNode.kt:273-289), so an ask nothing could carry leaves no trace. */
    @Test fun m2_7_queuedWritesItsCode_beforeAnyCarrierTookIt() {
        val push = FakePushServer()
        val alex = robot("Alex", push)
        val samOnAlex = pair(alex, robot("Sam", push))
        push.down = true
        val from = alex.log.snapshot().size
        val (r, bytes) = ask(alex, "en")
        assertNull(queue(alex, samOnAlex, r, bytes))
        idle(alex)
        val got = logSince(alex, from)
        assertTrue("queued: a code with its type, got ${got.map { it.event }}", typed(got))
    }

    /** M2-7. Fails on the base: a refused send writes nothing to the log either (LinkNode.kt:279). */
    @Test fun m2_7_refusedSendWritesItsCode() {
        val push = FakePushServer()
        val alex = robot("Alex", push)
        val samOnAlex = pair(alex, robot("Sam", push))
        theyRead(alex, samOnAlex, LinkCaps.SUPPORTED - RequestType.FB_ASK)
        val from = alex.log.snapshot().size
        val (r, bytes) = ask(alex, "en")
        assertEquals(QueueProblem.NOT_READ, queue(alex, samOnAlex, r, bytes))
        val got = logSince(alex, from)
        assertTrue("refused: a code with its type, got ${got.map { it.event }}", typed(got))
    }

    /** M2-7, a guard (REQUEST_OUT, REQUEST_IN and ACK_IN exist today, so this may pass on the base): carried and which way, in, answered. */
    @Test fun m2_7_carriedInAndAnsweredWriteTheirCodes() {
        val push = FakePushServer()
        val alex = robot("Alex", push)
        val sam = robot("Sam", push)
        val samOnAlex = pair(alex, sam)
        val a0 = alex.log.snapshot().size
        val s0 = sam.log.snapshot().size
        val (r, bytes) = ask(alex, "en")
        assertNull(queue(alex, samOnAlex, r, bytes))
        until("Sam's Robot answered") { idle(alex, sam); shown(alex, r.id, EN) in ANSWERED_EN }
        assertTrue("carried by push", logSince(alex, a0).any { it.event == LinkEvent.REQUEST_OUT && it.a == RequestType.FB_ASK.code && it.b == LinkWay.PUSH.code })
        assertTrue("in by push", logSince(sam, s0).any { it.event == LinkEvent.REQUEST_IN && it.a == RequestType.FB_ASK.code && it.b == LinkWay.PUSH.code })
        assertTrue("answered", logSince(alex, a0).any { it.event == LinkEvent.ACK_IN })
    }
}
