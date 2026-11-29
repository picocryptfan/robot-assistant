// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import app.heyrobot.core.link.LinkRest
import app.heyrobot.core.link.requests.CardOffer
import android.content.Context
import app.heyrobot.core.Action
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.Executed
import app.heyrobot.core.Prepared
import app.heyrobot.core.RLog
import app.heyrobot.core.Read
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.link.LinkAsk
import app.heyrobot.core.link.LinkAskKind
import app.heyrobot.core.link.LinkCapability
import app.heyrobot.core.link.LinkCardText
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkLevel
import app.heyrobot.core.link.LinkLockedCode
import app.heyrobot.core.link.LinkNames
import app.heyrobot.core.link.LinkOutCode
import app.heyrobot.core.link.LinkPeople
import app.heyrobot.core.link.LinkPolicy
import app.heyrobot.core.link.LinkReady
import app.heyrobot.core.link.LinkRouter
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.PlanRules
import app.heyrobot.core.link.requests.LinkRequest
import app.heyrobot.core.link.requests.LinkRequests
import app.heyrobot.lock.PhoneLockNow
import app.heyrobot.sys.Assistant
import app.heyrobot.sys.LinkClient
import app.heyrobot.sys.LinkSettingsStore
import app.heyrobot.sys.PeopleFiles
import java.time.ZoneId
import java.time.ZonedDateTime

// VOICE PROCESS. 1.5, Robot to Robot (robot-to-robot-plan.md §4.3, §4.4, §4.5, D15; job L7): asking another Robot. Your words
// first (core LinkRouter, after Robot Files' router and before hands-free): a request becomes one ask_robot call of your own
// words through the turn runner (PanelController), so it has the same card, the same approval level (Ask first), the same lock
// rule (internal: never on the lock screen) and the same quarantine as the model's call; "stop answering Sam on your own" is
// done at once (tightening never waits for a tap). ask_robot's card is drawn here before it shows: whose Robot (only someone
// you're paired with and said who they are in People), exactly what goes (a window, a plan's title and times, which plan is
// cancelled), read by code (core LinkAsk), never by the model. What comes back is content (PanelLink shows it, framed).
//
// Nothing here opens a socket or reads a request's JSON: requests go to :link through LinkClient (SEND for free/busy, PLAN_SEND
// and PLAN_CANCEL for plans), and LinkService refuses all of them while the phone is locked. Codes and counts only in the logs.

object PanelLinkAsk {
    /** Words that may start a Robot to Robot phrase: anything else never costs a call to :link. */
    private val HINT = Regex("""(?i)\b(robot|free|available|busy|libre|dispo|disponible|propose|suggest|sugg[eè]re|plan|planifie|invite|cancel|annule|answer|answering|r[ée]pondre|r[ée]ponds|question|around|have (?:any |some )?(?:free )?time|du temps)\b|\blà(?!\p{L})|\b(?:set up|book|arrange|organi[sz]e|pr[ée]vois|let['’]?s (?:do|have)) (?:\S+ )?(?:dinner|lunch|breakfast|brunch|supper|coffee|drinks?|movies?|barbecue|bbq|picnic|souper|d[îi]ner|d[ée]jeuner|caf[ée]|verre|ap[ée]ro|film|cin[ée]ma|pique-nique)(?!\p{L})|\bask \S+(?: \S+){0,2} (?:to|for) (?:a |an )?(?:dinner|lunch|breakfast|brunch|supper|coffee|drinks?)\b""") // l10n: not text (words Robot hears)
    /**
     * With Files by voice on, its verbs too (review-files-voice-intents M2), but only beside a file word or kind (review L5:
     * "get me the time" never wakes :link's file code; no file command is read without one). Off, the words are what they were.
     */
    private val FILE_HINT = Regex("""(?i)\b(send|share|give|forward|pass|ask|get|fetch|request|have|envoie|envoy[eé]|partage|donne|transf[eè]re|fais suivre|demande)\b""") // l10n: not text (words Robot hears)
    /**
     * voice-words-paired (Q120): tell, remind and send (« dis », « rappelle », « envoie ») reach LinkRouter's L10 forms only for
     * someone paired, named exactly (LinkPeople.isNamed); anyone else, or "me", keeps the path it had (never "not paired").
     */
    private val PAIRED_HINT = Regex("""(?i)\b(tell|let|remind|send|share|give|dis|dire|dites|pr[eé]viens|pr[eé]venir|pr[eé]venez|avertis|avertir|avertissez|rappelle|rappeler|rappelez|envoie|envoyer|envoyez|partage|partager|partagez|donne|donner|donnez)\b""") // l10n: not text (words Robot hears)
    private val SELF = setOf("me", "myself", "us", "we", "moi", "nous", "on") // l10n: not text (words Robot hears)
    private val L10 = setOf(LinkAskKind.ETA, LinkAskKind.REMINDER, LinkAskKind.CONTACT)
    private const val CACHE_MS = 60_000L

    /** [q] as an L10 ask of someone [named] (exactly, never "me"), or null: then your words go where they went before. */
    internal fun pairedWords(q: String, named: (String) -> Boolean): LinkCommand.Ask? {
        if (!PAIRED_HINT.containsMatchIn(q)) return null
        val c = LinkRouter.route(q, ZonedDateTime.now()) { it.trim().lowercase() !in SELF && named(it) } as? LinkCommand.Ask ?: return null
        return c.takeIf { it.kind in L10 }
    }

    /** [pairedWords] over what [refresh] last read; [k] null (Robot to Robot off, or not read yet): nothing. */
    internal fun pairedWords(q: String, k: Known?): LinkCommand.Ask? = k?.let { pairedWords(q) { w -> LinkPeople.isNamed(w, k.views, k.people) } }

    /**
     * Files over Robot to Robot (files-1.5-link.md jobs 2 and 3): the one switch the voice router, ask_robot's card and its send
     * all read (review-files-link-asks M1), so no path leans on a default argument. Off until 1.5 turns it on.
     */
    @Volatile internal var files: Boolean = false

    internal fun hinted(q: String, files: Boolean): Boolean = HINT.containsMatchIn(q) || (files && FILE_HINT.containsMatchIn(q) && LinkRouter.namesFile(q))

    internal class Known(val at: Long, val views: List<PairingView>, val people: List<app.heyrobot.core.Person>)
    @Volatile internal var known: Known? = null

    /** The pairings and People, read at most once a minute (a question never waits on :link twice). */
    private fun known(ctx: Context): Known? {
        val now = System.currentTimeMillis()
        known?.takeIf { now - it.at < CACHE_MS }?.let { return it }
        val c = LinkClient(ctx.applicationContext)
        val views = try { c.pairings() } finally { c.close() } ?: return null
        val people = try { PeopleFiles.store(ctx).list() } catch (_: Throwable) { emptyList() }
        return Known(now, views, people).also { known = it }
    }

    /** A pairing changed (a level, a person): read again next time. */
    fun forget() { known = null }

    private val worker by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "robot-link-ask").apply { isDaemon = true } } } // l10n: not text (a thread's name)

    /** Who you're paired with, read again in the background (the panel showed): LinkRouter then uses it without waiting. */
    fun refresh(ctx: Context) {
        if (!LinkSettingsStore.current(ctx).on) { known = null; return }
        if (known?.let { System.currentTimeMillis() - it.at < CACHE_MS } == true) return
        // polish-r2r-3 P-3.3: read beside the old copy, never empty it first: an ask while :link starts (up to 10 s) or after a
        // failed read still knows who you're paired with ([known] replaces it only when a read works). One read at a time.
        if (!reading.compareAndSet(false, true)) return
        worker.execute { try { known(ctx) } catch (t: Throwable) { RLog.w("link_refresh", t) } finally { reading.set(false) } }
    }
    private val reading = java.util.concurrent.atomic.AtomicBoolean(false)

    /** ask_robot may be described to the model: Robot to Robot on and someone paired (as last read; never waits on :link). */
    fun described(ctx: Context): Boolean = LinkSettingsStore.current(ctx).on && known?.let { LinkPeople.all(it.views, it.people).isNotEmpty() } == true

    /**
     * Your words as a Robot to Robot command, or null: on the panel's thread, so it reads only what [refresh] last read (no call
     * to :link). No hint word: null at once. Off, nobody paired or not read yet: only a Robot you named counts, and it isn't paired (rc4).
     * Null while locked or under a phone lock: whoever holds the phone learns nothing about who's paired and changes no level.
     */
    fun route(ctx: Context, q: String): LinkCommand? {
        // polish-r2r-3 P-3.4: the answer to what the card asked last turn, before the hint gate (an answer has no hint word).
        kept?.let { w -> kept = null; if (!Assistant.locked(ctx)) finish(ctx, w, q)?.let { return it } }
        val files = files
        val hinted = hinted(q, files)
        if ((!hinted && !PAIRED_HINT.containsMatchIn(q)) || Assistant.locked(ctx)) return null
        val k = if (LinkSettingsStore.current(ctx).on) known else null
        if (k != null && System.currentTimeMillis() - k.at >= CACHE_MS) refresh(ctx)
        if (!hinted) return pairedWords(q, k)
        if (k == null || LinkPeople.all(k.views, k.people).isEmpty()) return LinkRouter.named(q, ZonedDateTime.now(), files)
        return hintedRoute(q, files, k)
    }

    /**
     * Hinted words: an ETA, reminder or contact ask stands only as [pairedWords] gives it (review-voice-words-paired M2), and every
     * other ask (free/busy, plans, questions, files) only for someone named exactly too (fix-link-card-names): "me", "we", « moi »,
     * a prefix or a near spelling never puts a paired person on the card ("send me the receipt" isn't Melissa). Not an ask (stop
     * answering on your own, not yet, not paired): read as before.
     */
    internal fun hintedRoute(q: String, files: Boolean, k: Known): LinkCommand? {
        // r2r-msg-1-g: anyone in your People named beside the Robot asked sends nobody, paired or not.
        fun known(w: String) = LinkPeople.named(w, k.people) || LinkPeople.firstNamed(w, k.people) != null
        val c = LinkRouter.route(q, ZonedDateTime.now(), files, ::known) { LinkPeople.isPaired(it, k.views, k.people) }
        if (c !is LinkCommand.Ask) return c
        if (c.kind in L10) return pairedWords(q, k)
        fun named(w: String) = !self(w) && LinkPeople.isNamed(w, k.views, k.people)
        val exact = LinkRouter.route(q, ZonedDateTime.now(), files, ::known) { named(it) } as? LinkCommand.Ask ?: return null
        // A Robot named by words nobody is paired under ("ask Bob's robot …") stays as it was; one the loose read would give to someone paired, nothing.
        if (named(exact.who) || LinkPeople.find(exact.who, k.views, k.people).isEmpty()) return exact
        // polish-r2r-3 P-3.5: unless the words name their Robot ("ask Sam's robot …" with only Samuel paired): the card refuses
        // with noSuchName (exactly finds nobody), never the model's guess and never a card for Samuel.
        return exact.takeIf { !self(it.who) && robotOf(q, it.who) }
    }

    /** [q] names [who]'s Robot as said: "Sam's robot", "Sams robot", « robot de Sam », « robot d'Ève ». */
    private fun robotOf(q: String, who: String): Boolean {
        val w = Regex.escape(who.trim())
        return Regex("""(?i)\b$w(?:'s|’s|s)?\s+robot\b|\brobot\s+(?:de\s+|d['’]\s*)$w\b""").containsMatchIn(q) // l10n: not text (words Robot hears)
    }

    /**
     * Q120 (review-fix-link-card-names L1, L2): who an ask_robot card or a stop picks, whichever path brought the words (the
     * model's ask_robot too): the paired people [who] names exactly (name, alias or nickname, ranked as LinkPeople.find ranks
     * them), never a prefix, a near spelling or a word for yourself ("me", "we", « moi », « on »).
     */
    internal fun exactly(who: String, k: Known): List<LinkPeople.Paired> = if (self(who)) emptyList()
        else LinkPeople.find(who, k.views, k.people).filter { LinkPeople.named(who, listOf(it.person)) }.ifEmpty {
            // r2r-msg-1-c: or the one paired person whose whole first name it is ("Sam" for Sam Roy), as LinkPeople.isNamed reads it.
            val all = LinkPeople.all(k.views, k.people)
            LinkPeople.firstNamed(who, all.map { it.person })?.let { p -> all.filter { it.person.id == p.id } }.orEmpty()
        }

    /**
     * polish-r2r-3 P-3.4: an ask the card refused for one missing piece ("When?" for free/busy; which of several paired people),
     * so the next turn's answer alone finishes it. One turn only ([route] takes it first; the panel drops it on a lock, a hide or
     * another conversation); set only past prepare's lock checks. [among]: the people the answer must pick one of; null: a time.
     */
    internal class Kept(val who: String, val kind: LinkAskKind, val details: String, val lang: Lang, val among: Set<String>?)
    @Volatile internal var kept: Kept? = null

    /** The kept ask is gone: a lock, a hide, another conversation, or a turn that went elsewhere. */
    fun drop() { kept = null }

    /**
     * [q] as the missing piece of [w], rebuilt as a full ask (so prepare repeats every check), or null: then it's a new question.
     * A time only when it reads whole as a window; a person only when the answer names exactly one of [Kept.among] (full name,
     * or a surname alone). Words with a hint word are a question of their own.
     */
    private fun finish(ctx: Context, w: Kept, q: String): LinkCommand.Ask? {
        if (!LinkSettingsStore.current(ctx).on || PhoneLockNow.on(ctx)) return null
        if (hinted(q, files) || PAIRED_HINT.containsMatchIn(q)) return null
        val k = known ?: return null
        val among = w.among ?: return if (LinkAsk.window(q, ZonedDateTime.now(), w.lang, whole = true) is Read.Ok) LinkCommand.Ask(w.who, w.kind, q, w.lang) else null
        val found = exactly(q, k).ifEmpty { if (self(q)) emptyList() else LinkPeople.find(q, k.views, k.people) }.filter { it.person.id in among }
        return found.singleOrNull()?.let { LinkCommand.Ask(it.person.name, w.kind, w.details, w.lang) }
    }

    private fun keep(a: Action.AskRobot, kind: LinkAskKind, lang: Lang, among: List<LinkPeople.Paired>?) {
        kept = Kept(a.person, kind, a.details, lang, among?.map { it.person.id }?.toSet())
    }

    /** polish-r2r-3 P-3.2: an active pairing no one in People is linked to ("Who is this" skipped, or the entry deleted since). */
    internal fun unlinked(k: Known): List<PairingView> = k.views.filter { it.phase == app.heyrobot.core.link.PairingPhase.ACTIVE && LinkNames.person(it, k.people) == null }

    /**
     * polish-r2r-3 P-3.2: every "not paired" answer (the router's NotPaired, and [nobody] for the card and the stop). With a pairing
     * Settings shows unlinked it is never "not paired": its claim when [who] names it as said (their Robot's word only), else a
     * line naming no one. A claim mixing look-alike scripts is no name (LinkNames.claim).
     */
    internal fun unpaired(who: String, k: Known): Phrase {
        val loose = unlinked(k)
        if (loose.isEmpty()) return LinkStrings.notPaired("name" to who)
        val claim = loose.map { LinkNames.claim(it.claimed) }.firstOrNull {
            it.isNotEmpty() && (app.heyrobot.core.ContactMatcher.sameAlias(who, it) || app.heyrobot.core.ContactMatcher.kind(who, it) == app.heyrobot.core.NameMatch.EXACT)
        }
        return if (claim != null) LinkStrings.notLinkedSays("name" to claim) else LinkStrings.notLinkedAny()
    }

    /** What Robot says when [exactly] finds nobody: not paired under any name ("Bob"), or no paired Robot by that exact name. */
    internal fun nobody(who: String, k: Known): Phrase =
        if (self(who)) LinkStrings.thatsYou()
        else if (LinkPeople.find(who, k.views, k.people).isEmpty()) unpaired(who, k) else LinkStrings.noSuchName()

    /** lows-sweep-dev14 (review-fix-link-card-names-b L2): folded as [LinkPeople.named] folds, so "Me." or « On ! » is still you. */
    private fun self(w: String) = app.heyrobot.core.ContactMatcher.words(w).joinToString(" ") in SELF

    /** What Robot says to [c], reading the pairings if it may (not on the panel's thread). */
    fun notPaired(ctx: Context, c: LinkCommand.NotPaired): Phrase {
        val on = LinkSettingsStore.current(ctx).on
        val k = if (on) try { known(ctx) } catch (_: Throwable) { null } else null
        val paired = k?.let { LinkPeople.isPaired(c.who, it.views, it.people) != false }
        return if (on && k != null && paired == false) unpaired(c.who, k) else LinkRouter.notPairedWords(c.who, on, paired)
    }

    /** [c] as ask_robot's arguments (an Ask), for the turn runner. */
    fun args(c: LinkCommand.Ask): Map<String, Any?> = linkedMapOf("person" to c.who, "request" to c.kind.wire, "details" to c.details) // l10n: not text (a tool's argument names)

    /**
     * "Stop answering Sam on your own": each capability Robot answers on its own for them back to Ask me first, at once (a
     * tightening, so a spoken word is enough; [route] only brings it here unlocked). Read fresh: a level set in the last minute
     * counts. What Robot says.
     */
    fun stopAlone(ctx: Context, c: LinkCommand.StopAlone): Phrase {
        forget()
        val k = try { known(ctx) } catch (_: Throwable) { null } ?: return LinkStrings.linkOff()
        val found = exactly(c.who, k)
        if (found.isEmpty()) return nobody(c.who, k)
        if (found.size > 1) return LinkStrings.whichOne("name" to c.who)
        val p = found.single()
        val name = LinkNames.of(p.pairing, k.people)
        // polish-r2r-3 P-3.1: every pairing of theirs (a re-pair leaves the old one active), not only the newest LinkPeople keeps.
        val theirs = k.views.filter { it.phase == app.heyrobot.core.link.PairingPhase.ACTIVE && it.person == p.person.id }.ifEmpty { listOf(p.pairing) }
        val alone = theirs.flatMap { v -> v.levels.filterValues { it == LinkLevel.AUTO }.keys.map { cap: LinkCapability -> v.id to cap } }
        if (alone.isEmpty()) return LinkStrings.noneAlone("name" to name)
        val client = LinkClient(ctx.applicationContext)
        val ok = try { alone.all { (id, cap) -> client.setLevel(id, cap, LinkLevel.ASK) } } finally { client.close() }
        forget()
        VoiceLog.add(VoiceEvent.LINK_LEVEL, if (ok) 1 else 0, alone.size)
        return if (ok) LinkStrings.stoppedAlone("name" to name) else LinkStrings.couldntSend("name" to name)
    }

    // ask_robot's card and run (ToolExecutor) ---------------------------------------------------------------------------------

    /** Before the card: who, and exactly what goes. Refused (with why) when it can't go now. */
    fun prepare(ctx: Context, a: Action.AskRobot, lang: Lang, eventMinutes: Int): Prepared {
        if (!LinkSettingsStore.current(ctx).on) return refused(LinkStrings.linkOff())
        if (Assistant.locked(ctx)) {
            VoiceLog.add(VoiceEvent.LINK_LOCKED, LinkLockedCode.ASK.id, 0)
            return Prepared.Refused(ActionStatus.NEEDS_UNLOCK, LinkStrings.unlockToAsk("name" to a.person))
        }
        if (PhoneLockNow.on(ctx)) return Prepared.Refused(ActionStatus.NEEDS_UNLOCK, LinkStrings.phoneLocked())
        val kind = a.askKind ?: return refused(LinkStrings.notYet())
        if (kind.file && !files) return refused(LinkStrings.notYet())
        val k = known(ctx) ?: return refused(LinkStrings.linkOff())
        val found = exactly(a.person, k)
        if (found.isEmpty()) {
            // A whole first name two paired people share ("Sam" for Sam Lee and Sam Roy): the answer may pick one (P-3.4).
            // check-polish-r2r-3 2: so Robot asks which one, the question the kept ask waits for ("Sam Lee"), never noSuchName.
            if (LinkPeople.isPaired(a.person, k.views, k.people) == null) {
                keep(a, kind, lang, LinkPeople.find(a.person, k.views, k.people)); return refused(LinkStrings.whichOne("name" to a.person))
            }
            return refused(nobody(a.person, k))
        }
        if (found.size > 1) { keep(a, kind, lang, found); return refused(LinkStrings.whichOne("name" to a.person)) }
        val p = found.single()
        val name = LinkNames.of(p.pairing, k.people)
        val now = ZonedDateTime.now()
        val zone = ZoneId.systemDefault()
        val ready = when (kind) {
            LinkAskKind.FREE_BUSY -> when (val r = LinkAsk.window(a.details, now, lang)) {
                is Read.Unreadable -> { keep(a, kind, lang, null); return Prepared.Refused(ActionStatus.INVALID, r.why) }
                is Read.Ok -> LinkReady(p.pairing.id, name, kind, LinkCardText.toFreeBusy(r.value, name, zone), fb = r.value)
            }
            LinkAskKind.PLAN -> when (val r = LinkAsk.plan(a.details, now, lang, eventMinutes.toLong())) {
                is Read.Unreadable -> return Prepared.Refused(ActionStatus.INVALID, r.why)
                is Read.Ok -> LinkReady(p.pairing.id, name, kind, LinkCardText.toPlan(r.value, name, zone), plan = r.value)
            }
            LinkAskKind.CANCEL_PLAN -> {
                val c = LinkClient(ctx.applicationContext)
                val plans = try { c.plans() } finally { c.close() } ?: return refused(LinkStrings.couldntSend("name" to name))
                val ahead = PlanRules.ahead(plans, p.pairing.id, now.toEpochSecond())
                // The plan your words name; the next one only when they name none (L16).
                val plan = PlanRules.named(ahead, a.details, a.person, now, lang)
                    ?: return refused(if (ahead.isEmpty()) LinkStrings.noPlan("name" to name) else LinkStrings.noSuchPlan("name" to name))
                LinkReady(p.pairing.id, name, kind, LinkCardText.toCancel(plan, name, zone), cancel = plan)
            }
            // L10: what goes is built by code from your words; the model only picked the kind.
            LinkAskKind.ETA -> when (val r = LinkAsk.eta(a.details)) {
                is Read.Unreadable -> return Prepared.Refused(ActionStatus.INVALID, r.why)
                is Read.Ok -> LinkReady(p.pairing.id, name, kind, LinkCardText.toEta(r.value, name), body = r.value)
            }
            LinkAskKind.REMINDER -> when (val r = LinkAsk.reminder(a.details, now, lang, p.pairing.caps)) {
                is Read.Unreadable -> return Prepared.Refused(ActionStatus.INVALID, r.why)
                is Read.Ok -> LinkReady(p.pairing.id, name, kind, LinkCardText.toReminder(r.value, name, zone), body = r.value)
            }
            LinkAskKind.QUESTION -> when (val r = LinkAsk.question(a.details)) {
                is Read.Unreadable -> return Prepared.Refused(ActionStatus.INVALID, r.why)
                is Read.Ok -> LinkReady(p.pairing.id, name, kind, LinkCardText.toQuestion(r.value, name), body = r.value)
            }
            LinkAskKind.CONTACT -> {
                // The one person of your People your words name; their card without Robot links (LinkRest.card).
                val card = k.people.filter { app.heyrobot.core.People.matches(it, a.details) }.singleOrNull()?.let(LinkRest::card)
                    ?: return refused(LinkStrings.whichContact())
                LinkReady(p.pairing.id, name, kind, LinkCardText.toContact(card, name), body = CardOffer.of(card))
            }
            // files-1.5-link.md job 3: file.ask, as the person's page sends it (LinkPort.askFile); what comes back is an offer.
            // Its answer is filed in Robot Files: with them off, nothing is asked (Q113 as a send: a spoken yes only from the open panel).
            LinkAskKind.FILE_ASK -> if (!PanelFileSend.on(ctx)) return refused(LinkStrings.notYet()) else when (val r = LinkAsk.fileAsk(a.details)) {
                is Read.Unreadable -> return Prepared.Refused(ActionStatus.INVALID, r.why)
                is Read.Ok -> LinkReady(p.pairing.id, name, kind, LinkCardText.toFileAsk(r.value, name), body = r.value, askYes = PanelController.shown)
            }
            // files-1.5-link.md job 2: Files' search finds it; the card says exactly what goes ([LinkAskKind.of] never gives this kind).
            // Its Robot Files reads are PanelFileSend's alone (review-files-voice-send answer 3); review M3: only with the switch on.
            LinkAskKind.FILE_SEND -> {
                if (!files) return refused(LinkStrings.notYet())
                when (val r = PanelFileSend.prepare(ctx, a.details, p.pairing.id, name)) {
                    is PanelFileSend.Card.Refused -> return refused(r.why)
                    is PanelFileSend.Card.Ready -> r.ready
                }
            }
        }
        return Prepared.Ready(a.copy(ready = ready))
    }

    private fun refused(why: Phrase) = Prepared.Refused(ActionStatus.FAILED, why)

    private val LinkAskKind.file get() = this == LinkAskKind.FILE_ASK || this == LinkAskKind.FILE_SEND

    /** The card's Send (or the level's "just do it"): to :link, which queues it for their Robot. */
    fun run(ctx: Context, a: Action.AskRobot, lang: Lang): Executed {
        val r = a.ready ?: return Executed(ActionStatus.FAILED, LinkStrings.couldntSend("name" to a.person))
        // M1: turned off between the card and its tap, nothing goes.
        if (r.kind.file && !files) return Executed(ActionStatus.FAILED, LinkStrings.notYet())
        if (Assistant.locked(ctx) || !LinkPolicy.canSend(locked = false, phoneLock = PhoneLockNow.on(ctx))) {
            VoiceLog.add(VoiceEvent.LINK_LOCKED, LinkLockedCode.SEND.id, 0)
            return Executed(ActionStatus.NEEDS_UNLOCK, LinkStrings.unlockToAsk("name" to r.name))
        }
        // files-1.5-link.md job 3 (Q113, as a send): a file is asked for only with Robot Files on and from the open panel.
        if (r.kind == LinkAskKind.FILE_ASK) {
            if (!PanelFileSend.on(ctx)) return Executed(ActionStatus.FAILED, LinkStrings.notYet())
            if (!PanelController.shown) return Executed(ActionStatus.FAILED, LinkStrings.fileAskPanel())
        }
        // review-files-voice-send M2: a file goes only from the open panel, where its card was heard (a tap comes from it too).
        if (r.kind == LinkAskKind.FILE_SEND) return if (PanelController.shown) PanelFileSend.send(ctx, r) else Executed(ActionStatus.FAILED, LinkStrings.fileSendPanel())
        val c = LinkClient(ctx.applicationContext)
        try {
            val code: LinkOutCode = when (r.kind) {
                LinkAskKind.FREE_BUSY, LinkAskKind.ETA, LinkAskKind.REMINDER, LinkAskKind.QUESTION, LinkAskKind.CONTACT, LinkAskKind.FILE_ASK -> {
                    val req = LinkRequest.of(r.fb ?: r.body!!, System.currentTimeMillis() / 1000, lang.id)
                    val bytes = LinkRequests.encode(req) ?: return Executed(ActionStatus.FAILED, LinkStrings.couldntSend("name" to r.name))
                    when (c.send(r.pairing, req, bytes)) {
                        0 -> when (r.kind) {
                            LinkAskKind.ETA -> LinkOutCode.ETA; LinkAskKind.REMINDER -> LinkOutCode.REMINDER
                            LinkAskKind.QUESTION -> LinkOutCode.QUESTION; LinkAskKind.CONTACT -> LinkOutCode.CONTACT
                            LinkAskKind.FILE_ASK -> LinkOutCode.FILE_ASK
                            else -> LinkOutCode.FREE_BUSY
                        }
                        null -> LinkOutCode.REFUSED
                        NOT_READ -> LinkOutCode.NOT_READ
                        else -> LinkOutCode.FAILED
                    }
                }
                LinkAskKind.PLAN -> if (c.propose(r.pairing, r.plan!!) != null) LinkOutCode.PLAN else LinkOutCode.FAILED
                LinkAskKind.CANCEL_PLAN -> if (c.cancelPlan(r.pairing, r.cancel!!.id)) LinkOutCode.CANCEL else LinkOutCode.FAILED
                LinkAskKind.FILE_SEND -> LinkOutCode.FAILED // sent by PanelFileSend (above)
            }
            VoiceLog.add(VoiceEvent.LINK_OUT, code.id, 0)
            return when (code) {
                LinkOutCode.FREE_BUSY, LinkOutCode.PLAN, LinkOutCode.ETA, LinkOutCode.REMINDER, LinkOutCode.QUESTION, LinkOutCode.CONTACT, LinkOutCode.FILE_ASK -> Executed(ActionStatus.DONE, LinkStrings.sentTo("name" to r.name))
                LinkOutCode.CANCEL -> Executed(ActionStatus.DONE, LinkStrings.cancelledPlan("name" to r.name))
                LinkOutCode.NOT_READ -> Executed(ActionStatus.FAILED, LinkStrings.theyCantRead("name" to r.name))
                else -> Executed(ActionStatus.FAILED, LinkStrings.couldntSend("name" to r.name))
            }
        } finally {
            c.close()
        }
    }

    /** The node's QueueProblem.NOT_READ: their Robot didn't list this type (an older Robot). */
    private const val NOT_READ = 3
}
