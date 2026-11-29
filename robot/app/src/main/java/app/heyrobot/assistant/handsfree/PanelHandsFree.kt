// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.handsfree

import app.heyrobot.core.car.CarBottomSaid
import app.heyrobot.core.i18n.LockStrings
import app.heyrobot.sys.PeopleFiles
import app.heyrobot.sys.Assistant
import app.heyrobot.lock.PhoneLockNow
import app.heyrobot.core.i18n.HandsFreeStrings
import app.heyrobot.core.i18n.BriefStrings
import app.heyrobot.assistant.PanelPrivateEvents
import app.heyrobot.core.CalendarFormat
import app.heyrobot.sys.TodaySource
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.UiStrings
import app.heyrobot.core.output.spoken
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.messages.MessageCommand
import app.heyrobot.assistant.PanelMessages
import app.heyrobot.core.output.Line
import app.heyrobot.core.car.NavKind
import app.heyrobot.core.car.MapsChoice
import app.heyrobot.core.car.PhoneLabel
import app.heyrobot.sys.Phones
import app.heyrobot.sys.EverydaySettingsStore
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import app.heyrobot.assistant.RobotVoiceService
import app.heyrobot.assistant.PanelController
import app.heyrobot.assistant.VoiceHub
import app.heyrobot.assistant.car.CallPlacer
import app.heyrobot.assistant.car.CarModeController
import app.heyrobot.sys.MapsApps
import app.heyrobot.assistant.headset.HeadsetSession
import app.heyrobot.assistant.routines.PanelRoutines
import app.heyrobot.core.Action
import app.heyrobot.core.RLog
import app.heyrobot.core.RoutineStep
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.WhenParser
import app.heyrobot.core.Read
import app.heyrobot.core.car.CallFlow
import app.heyrobot.core.car.CallFlowState
import app.heyrobot.core.car.CallTarget
import app.heyrobot.core.car.CallWay
import app.heyrobot.core.car.CarGate
import app.heyrobot.core.car.CarNavigate
import app.heyrobot.core.car.CarSpeech
import app.heyrobot.core.car.CarTurn
import app.heyrobot.core.car.FlowEffect
import app.heyrobot.core.car.NavDestination
import app.heyrobot.core.car.NavPlan
import app.heyrobot.core.car.WhatsNext
import app.heyrobot.core.headset.EntryKind
import app.heyrobot.core.output.AnswerCode
import app.heyrobot.core.output.AskWhat
import app.heyrobot.core.output.HandsFreeCommand
import app.heyrobot.core.output.HandsFreeRouter
import app.heyrobot.core.output.MusicAction
import app.heyrobot.core.output.OutputContext
import app.heyrobot.core.output.OutputDecision
import app.heyrobot.core.output.OutputGuard
import app.heyrobot.core.output.OutputLines
import app.heyrobot.core.output.PlaceWord
import app.heyrobot.core.output.SessionKind
import app.heyrobot.core.output.SpeechClass
import app.heyrobot.core.output.SpeechSource
import app.heyrobot.core.output.SpokenCard
import app.heyrobot.core.output.SpokenChoice
import app.heyrobot.core.output.Trust
import app.heyrobot.core.output.Utterance
import app.heyrobot.voice.TurnFocus
import app.heyrobot.sys.HandsFreeFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime

// VOICE PROCESS (0.8). Headset and car mode in the panel, as routines are in
// PanelRoutines: what the panel asks of them when it opens (a headset's button or car mode: a session routes the
// microphone, then listens), their phrases before the model (HandsFreeRouter: car mode on and off, "repeat", "stop
// listening"; in car mode navigate, call, what's next, music; anywhere "call Mom", the call tool's own words), each
// sentence through OutputGuard while a session runs, and what is said once the answer is over: "Is it headphones only
// you can hear?" the first time a personal sentence would play on a Bluetooth headset, and in the car "Want more?" after
// two sentences. Calls in a session are spoken (CallFlow: choices, read-back, yes), or the call tool's card shows when
// they can't be. 0.7's messages: a new one announced in private headphones or the car (HandsFreeMessages, which opens the
// panel for it), "read my messages" through 0.7's reading with each piece through OutputGuard, and in the car a reply
// only a tap may send goes to the screen's reply card. 1.0 (the user, 13 Oct 2026): nothing waits for when you park; new
// texts and everything else go on as outside the car. Main thread, except handle (the panel's turn).

object PanelHandsFree {
    /** What a hands-free show asks of the panel: replies spoken or not. */
    data class Show(val speak: Boolean, val listenNow: Boolean = false)

    /** A phrase for hands-free, decided before the model. */
    sealed class Cmd {
        data class Voice(val c: HandsFreeCommand) : Cmd()
        /** [asked]: the headset the question named and the answer held for it (route() has ended the question). */
        data class Private(val yes: Boolean, val asked: Pair<Int, List<String>>? = null) : Cmd()
        data class More(val yes: Boolean) : Cmd()
        data class CallAnswer(val heard: String) : Cmd()
        /** The answer to an announced message's question ("Read it?", "Reply?", the read-back). */
        data class MessageAnswer(val heard: String) : Cmd()
    }

    private val app get() = VoiceHub.app
    /** 1.1: the turn's languages while [handle] runs (PanelRoutines.Host.langs), else hands-free's own (HandsFreeHub.langs). */
    @Volatile private var turn: Langs? = null
    private val lang get() = (turn ?: HandsFreeHub.langs).say
    private val session: HeadsetSession? get() = HandsFreeHub.session

    /** What this reply said aloud (for "repeat"), the car's sentences so far and what waits for "Want more?". */
    private val spoken = mutableListOf<String>()
    private var carSaid = 0
    private val more = mutableListOf<String>()
    private var awaitingMore = false
    /** fix-wikipedia-l4-b: the copy's month line, said in the car after the facts it heard, not held behind "Want more?". */
    private var creditLine: String? = null

    fun credit(line: String) { creditLine = line.trim() }
    /** Personal sentences held until you say whether the headset is private, and the question's device. */
    private val heldPrivate = mutableListOf<String>()
    private var askPrivate = false
    private var pendingPrivate: Pair<Int, List<String>>? = null
    private var unlockSaid = false
    private var endAfterReply = false
    private var lastPrompt = ""
    /** A spoken call in progress (car or headset): its choices, read-back and yes come with the follow-up. */
    private var callFlow: CallFlowState? = null
    private var callAsked = ""

    // ------------------------------------------------------------------ the panel opens

    /**
     * The panel opened ([source], [args]): a headset's button, "hey robot" with car mode on, or an announcement. Null for
     * anything else (the panel as always).
     */
    fun onShow(source: String?, args: Bundle?, locked: Boolean): Show? {
        // 0.8: a new message to announce (HandsFreeMessages opened the panel for it): a session, then its question.
        args?.getString(HandsFreeMessages.ARG_ANNOUNCE)?.let { key ->
            reset()
            if (!HandsFreeMessages.opened(key)) return null
            val entry = args.getString(HandsFreeHub.ARG_ENTRY)?.let { e -> EntryKind.entries.firstOrNull { it.name == e } } ?: EntryKind.BVRA
            HandsFreeHub.begin(entry, locked || args.getBoolean(HandsFreeHub.ARG_LOCKED), wake = false)
            return Show(speak = true)
        }
        val headset = source == RobotVoiceService.SRC_HEADSET
        val carWake = CarModeController.on && (source == RobotVoiceService.SRC_WAKE || source == RobotVoiceService.SRC_KEYGUARD)
        if (!headset && !carWake) return null
        // polish-car-3 C-3.2: a press during a turn is a new question, as "hey robot": the old answer stops first.
        if (headset) PanelController.stopForPress()
        reset()
        val entry = args?.getString(HandsFreeHub.ARG_ENTRY)?.let { e -> EntryKind.entries.firstOrNull { it.name == e } } ?: EntryKind.BVRA
        if (CarTurn.listensOnPhone(CarModeController.on, true, HandsFreeHub.route(entry, carWake, CarModeController.carSeen()))) {
            HandsFreeHub.session?.cancel()
            // The lock screen's own show listens as it does outside car mode: after a tap on the mic.
            phoneRetry = true // polish-car-3 round b (item 2): one more listen on the phone after a silence
            return Show(speak = true, listenNow = source != RobotVoiceService.SRC_KEYGUARD)
        }
        // The car screen's Call: Robot asks who first, and what you say is who to call.
        if (args?.getBoolean(ARG_CALL) == true) {
            intro = CALL_WHO.get(lang)
            callPrefix = true
        }
        HandsFreeHub.begin(entry, locked || args?.getBoolean(HandsFreeHub.ARG_LOCKED) == true, wake = carWake)
        return Show(speak = HandsFreeHub.headset.settings.speakInHeadset || CarModeController.on)
    }

    /** Said before the session first listens (the car screen's Call), once. */
    private var intro: String? = null
    private var callPrefix = false

    /** polish-car-3 round b (item 2): car mode with no car audio link listens on the phone, with no session: one retry. */
    private var phoneRetry = false

    /** Nothing heard after "hey robot" in car mode on the phone: true once, for one more listen (earbuds, sessions: never). */
    fun retryOnPhone(): Boolean = (phoneRetry && session == null && CarModeController.on).also { phoneRetry = false }

    fun takeIntro(): String? = intro.also { intro = null } ?: session?.let(HandsFreeMessages::intro)

    /**
     * Hands-free takes whatever you say next as its answer (a spoken call's choice or yes, an announced message's question,
     * the car screen's "Who should I call?"): the panel's other routers leave your words to it (PanelController.send, hfWaits). The
     * private question and "Want more?" let other words go on, so they don't count.
     */
    val waitsForAnswer: Boolean get() = callFlow != null || HandsFreeMessages.waiting || callPrefix

    /** A headset or car session runs for the car: what the car may hear, and its short answers. */
    val inCar: Boolean get() = session?.kind == SessionKind.CAR

    /** A question of the session's waits for its answer (the private question, "Want more?", a call's choice or read-back). */
    val asking: Boolean get() = pendingPrivate != null || awaitingMore || callFlow != null

    /** "No" to an announcement: nothing more is said, and the session ends once this reply is over. */
    fun endQuietly() {
        endAfterReply = true
    }

    /** A session is at work (the car screen's Talk closes its panel only when there's none). */
    val active: Boolean get() = session != null

    /** The panel closed: the session ends and lets go of the headset. */
    fun onHide() {
        session?.cancel()
    }

    fun sessionEnded(s: HeadsetSession) {
        if (session !== s && session != null) return
        pendingPrivate?.let { VoiceLog.add(VoiceEvent.PRIVATE_ASKED, it.first, -1) }
        reset()
        HandsFreeMessages.sessionEnded()
        // 1.1: the session's question is over: the music comes back unless the panel is still busy (PanelMediaPause).
        PanelController.mediaPause.check()
        CarModeController.turnEnded()
    }

    /** polish-car-3 C-3.1: you stopped the answer: nothing of it is left to say, and the session ends quietly. */
    fun replyStopped() {
        more.clear(); awaitingMore = false; heldPrivate.clear(); askPrivate = false
        session?.stoppedByYou()
    }

    /** polish-car-3 C-3.1: a new question one of the panel's routers took before route(): the last answer's leftovers go. */
    fun newQuestion() {
        carSaid = 0; more.clear(); awaitingMore = false; heldPrivate.clear(); askPrivate = false
    }

    private fun reset() {
        spoken.clear(); carSaid = 0; more.clear(); awaitingMore = false; creditLine = null; heldPrivate.clear(); askPrivate = false; pendingPrivate = null
        unlockSaid = false; endAfterReply = false; callFlow = null; intro = null; callPrefix = false; phoneRetry = false
        lastPrompt = "" // fix-sec-14-g: "repeat" in the next session never says this one's question
    }

    /** The panel heard the question ([empty]: nothing came; [cut]: speech that ran into the cap, never acted on). */
    fun heard(empty: Boolean, cut: Boolean = false) {
        if (!empty) phoneRetry = false
        session?.heard(empty, cut)
    }

    /** The session waits for the end of the reply: true when something more was said first ("Want more?", the private question). */
    fun atReplyEnd(s: HeadsetSession): Boolean {
        if (endAfterReply) {
            endAfterReply = false
            s.cancel()
            return true
        }
        if (askPrivate && heldPrivate.isNotEmpty() && pendingPrivate == null) {
            askPrivate = false
            val n = s.headsetNumber()
            if (n == 0) { heldPrivate.clear(); return false }
            pendingPrivate = n to heldPrivate.toList()
            heldPrivate.clear()
            lastPrompt = OutputLines.privateQuestion(HandsFreeHub.memory.byNumber(n)?.name.orEmpty(), lang)
            VoiceHub.tts.speak(lastPrompt)
            return true
        }
        return atReplyEnd()
    }

    /** C-8.4: the reply's end with no session too (car mode with no car Bluetooth): true when "Want more?" was said. */
    fun atReplyEnd(): Boolean {
        if (more.isEmpty() || awaitingMore) return false
        awaitingMore = true
        lastPrompt = CarSpeech.WANT_MORE.get(lang)
        VoiceHub.tts.speak(lastPrompt)
        return true
    }

    // ------------------------------------------------------------------ each sentence (OutputGuard)

    /**
     * May [sentence] be said now? Outside a session always, but in car mode (C-8.4: no car Bluetooth) the car's two. In one: OutputGuard's decision ([personal]: the
     * conversation holds something personal), and in the car at most two sentences, the rest after "Want more?".
     */
    fun allow(sentence: String, personal: () -> Boolean): Boolean {
        // polish-car-6 (C-6.1): no sentence starts during a ring, a screened call or another app's call, with or without a session.
        val s = session ?: return if (HandsFreeHub.callActive(unknownIsCall = true)) false else (!CarModeController.on || car(sentence)).also { TurnFocus.volume(OutputGuard.volume(Utterance(SpeechClass.PUBLIC, SpeechSource.ANSWER, sentence.length),
            OutputContext(SessionKind.PHONE, null, Trust.NOT_PRIVATE, HandsFreeHub.phone()))) }
        val cls = if (personal()) SpeechClass.PERSONAL else SpeechClass.PUBLIC
        val ctx = OutputContext.of(s.kind, s.routed(), HandsFreeHub.memory, HandsFreeHub.phone(), s.device, s.commRoute, CarModeController.trusted)
        val guard = HandsFreeHub.headset.settings.guard(HandsFreeHub.headset.safety, HandsFreeHub.car.settings.readAloud)
        return when (val d = OutputGuard.decide(Utterance(cls, SpeechSource.ANSWER, sentence.length), ctx, guard)) {
            is OutputDecision.Speak -> {
                // 1.1: a long answer pauses other sound, a short line ducks it (voice TurnFocus).
                TurnFocus.volume(d.volume)
                if (s.kind == SessionKind.CAR) car(sentence) else { spoken += sentence; true }
            }
            is OutputDecision.Ask -> {
                if (d.what == AskWhat.PRIVATE_DEVICE) { heldPrivate += sentence; askPrivate = true }
                false
            }
            is OutputDecision.Hold -> {
                VoiceLog.add(VoiceEvent.OUTPUT_HELD, d.why, s.kind.id, s.headsetNumber())
                if (d.sayUnlock && !unlockSaid) {
                    unlockSaid = true
                    VoiceHub.tts.speak(OutputLines.UNLOCK_TO_HEAR.get(lang))
                }
                false
            }
        }
    }

    /** The car's spoken style: two sentences, each cut to the car's length, the rest after "Want more?". */
    private fun car(sentence: String): Boolean {
        creditLine?.takeIf { !awaitingMore && sentence.isNotBlank() && sentence.trim() in it }?.let { line ->
            if (line.endsWith(sentence.trim())) creditLine = null
            spoken += sentence
            return true
        }
        if (awaitingMore || carSaid >= CarSpeech.MAX_SENTENCES) { more += sentence; return false }
        carSaid++
        if (sentence.length <= OutputGuard.DRIVING_MAX_CHARS) { spoken += sentence; return true }
        val short = CarSpeech.shorten(sentence, lang)
        val head = short.spoken.removeSuffix(" " + CarSpeech.WANT_MORE.get(lang))
        spoken += head
        VoiceHub.tts.speak(head)
        short.rest?.let { more += it }
        return false
    }

    /**
     * D19-1: a turn another flow takes (messages, routines, skills, files, links, the everyday set, helper mode) skips
     * [route]: it starts the car's two sentences again and drops a waiting "Want more?", as [route] does for a new question.
     */
    fun notRouted() {
        spoken.clear(); carSaid = 0
        if (awaitingMore) { awaitingMore = false; more.clear() }
    }

    /** "Repeat": what the last reply said aloud. */
    fun repeat() {
        val again = spoken.toList().ifEmpty { listOfNotNull(lastPrompt.ifEmpty { null }) }
        again.forEach { VoiceHub.tts.speak(it) }
    }

    // ------------------------------------------------------------------ phrases before the model

    /** [q] (said or typed) is a hands-free phrase or an answer Robot waits for; null: the panel goes on as always. */
    fun route(q: String): Cmd? = try {
        // fix-cr-14-car-1: "repeat that" says the last answer again, so it keeps what it said.
        val last = spoken.toList()
        spoken.clear()
        carSaid = 0
        val wake = VoiceHub.settings.wakePhrases.map { it.text }
        pendingPrivate?.let { p ->
            pendingPrivate = null
            val a = SpokenChoice.answer(q, SpokenCard(lastPrompt.removeSuffix("?")), lastPrompt, wake)
            if (a.sure && (a.kind == AnswerCode.YES || a.kind == AnswerCode.NO)) return Cmd.Private(a.kind == AnswerCode.YES, p)
            VoiceLog.add(VoiceEvent.PRIVATE_ASKED, p.first, -1)
        }
        if (callFlow != null) return Cmd.CallAnswer(q)
        if (HandsFreeMessages.waiting) return Cmd.MessageAnswer(q)
        if (callPrefix) {
            callPrefix = false
            val c = HandsFreeRouter.route(q, carMode = true, wakePhrases = wake)
            if (c !is HandsFreeCommand.Call && q.isNotBlank()) return Cmd.Voice(HandsFreeCommand.Call(q.trim().trimEnd('.', '?', '!')))
        }
        if (awaitingMore) {
            awaitingMore = false
            val a = SpokenChoice.answer(q, SpokenCard(lastPrompt.removeSuffix("?")), lastPrompt, wake)
            if (a.sure && (a.kind == AnswerCode.YES || a.kind == AnswerCode.NO)) return Cmd.More(a.kind == AnswerCode.YES)
        }
        // polish-car-3 C-3.1: anything but a sure yes or no to "Want more?" drops the last answer's leftovers.
        more.clear()
        val car = CarModeController.on
        // The everyday set: car mode's music phrases are MusicRouter's while Music by voice is on (PanelMusic, earlier in the
        // panel); with it off they keep 0.8's handling here (everyday-set-plan.md §3.6).
        val carMusic = car && !EverydaySettingsStore.current(app).music
        val c = HandsFreeRouter.route(q, car, wake, carMusic)
        when {
            c == HandsFreeCommand.Repeat || c == HandsFreeCommand.StopListening -> if (session != null) {
                if (c == HandsFreeCommand.Repeat) spoken += last
                Cmd.Voice(c)
            } else null
            c != null -> Cmd.Voice(c)
            // New texts ("text Bob I'm late") go on as outside the car, in car mode too (1.0): the panel's own text flow.
            // The call tool's own words, outside car mode too ("call Mom", "appelle maman"): never the model's.
            else -> (HandsFreeRouter.route(q, carMode = true, wakePhrases = wake) as? HandsFreeCommand.Call)?.let { Cmd.Voice(it) }
        }
    } catch (t: Throwable) {
        RLog.w("handsfree_route", t)
        null
    }

    // ------------------------------------------------------------------ doing it

    suspend fun handle(replyId: String, cmd: Cmd, host: PanelRoutines.Host) {
        // Nothing heard is passed here yet: the setting's language, else the menus', unless the panel gives its own turn's.
        turn = host.langs(null, null)
        try {
            when (cmd) {
                is Cmd.Voice -> voice(replyId, cmd.c, host)
                is Cmd.Private -> private(replyId, cmd.yes, host, cmd.asked)
                is Cmd.More -> more(replyId, cmd.yes, host)
                is Cmd.CallAnswer -> callAnswer(replyId, cmd.heard, host)
                is Cmd.MessageAnswer -> HandsFreeMessages.answer(replyId, cmd.heard, host)
            }
        } finally {
            turn = null
            host.finish(replyId)
        }
    }

    /** 1.1: [p] as hands-free says it in the turn's language (French without its typography, core VoiceForm). */
    private fun said(p: Phrase): String = spoken(p, turn ?: HandsFreeHub.langs)

    private fun reply(replyId: String, host: PanelRoutines.Host, text: String) {
        host.text(replyId, text)
        host.say(text)
    }

    private suspend fun voice(replyId: String, c: HandsFreeCommand, host: PanelRoutines.Host) {
        val fr = lang == Lang.FR
        when (c) {
            HandsFreeCommand.CarModeOn -> when {
                !HandsFreeHub.car.on -> reply(replyId, host, said(HandsFreeStrings.carOffInSettings("page" to UiStrings.inSettings(UiStrings.carMode))))
                CarModeController.on -> reply(replyId, host, said(HandsFreeStrings.carAlreadyOn()))
                Assistant.keyguard(app) -> reply(replyId, host, CarGate.UNLOCK_ONCE.get(lang))
                else -> {
                    host.text(replyId, said(HandsFreeStrings.startingCar()))
                    CarModeController.start()
                }
            }
            HandsFreeCommand.CarModeOff -> if (!CarModeController.on) reply(replyId, host, said(HandsFreeStrings.carNotOn()))
                else { host.text(replyId, CarModeController.END_TEXT.get(lang)); CarModeController.end() }
            HandsFreeCommand.Repeat -> { host.text(replyId, spoken.joinToString(" ").ifEmpty { "…" }); repeat() }
            HandsFreeCommand.StopListening -> { endAfterReply = true; reply(replyId, host, said(HandsFreeStrings.okay())) }
            is HandsFreeCommand.Navigate -> navigate(replyId, c, host)
            is HandsFreeCommand.Call -> call(replyId, c, host)
            HandsFreeCommand.WhatsNext -> whatsNext(replyId, host)
            // 0.7's messages, when their own router let these words go (Settings › Messages off, or nothing read here yet).
            HandsFreeCommand.ReadMessages -> PanelMessages.handsFreeCommand(replyId,
                MessageCommand.Read(if (fr) Lang.FR else Lang.EN))
            is HandsFreeCommand.Reply -> if (!HandsFreeMessages.reply(replyId, c.text, host)) PanelMessages.handsFreeCommand(replyId,
                MessageCommand.Reply(null, c.text, if (fr) Lang.FR else Lang.EN))
            is HandsFreeCommand.Music -> music(replyId, c.action, host)
            is HandsFreeCommand.Bottom -> reply(replyId, host, said(when (CarModeController.bottom(c.phrase)) {
                CarBottomSaid.DONE -> HandsFreeStrings.okay()
                CarBottomSaid.SET_UP -> HandsFreeStrings.widgetSetUpOnce()
                CarBottomSaid.LOCKED -> HandsFreeStrings.unlockOnce()
                CarBottomSaid.CLOSED -> LockStrings.appClosed()
                CarBottomSaid.NOT_SHOWN -> HandsFreeStrings.carScreenHidden()
            }))
        }
    }

    // ------------------------------------------------------------------ calls

    private suspend fun call(replyId: String, c: HandsFreeCommand.Call, host: PanelRoutines.Host) {
        val asked = listOfNotNull(c.who, c.label).joinToString(" ")
        // Outside a hands-free session: the call tool's card, as typed (the dialer opens, you tap Call). So too in a headset
        // session where a personal sentence may not play (the read-back names who and their number): headphones Robot doesn't
        // know are private, or the lock screen; the card shows it instead.
        val s0 = session
        // 1.1.1 (a Pixel 8, 23 Oct: the panel stayed over the emergency dialer): it steps aside when the card opens a dialer.
        if (s0 == null || (!inCar && !personalPlays(s0))) {
            host.tool(replyId, RoutineStep.Tool(Action.Call(asked)))?.let { if (it.launchedApp && it.status.succeeded) host.leave() }
            return
        }
        val s = VoiceHub.settings
        val region = s.regionFor(Phones.deviceRegion(app))
        // 1.1, Phone lock (§6): during a lock, only the People the locks let you call, and emergency numbers, whether or not
        // the lock screen is up (car mode's trusted session calls from there too). The keyguard decides only [lockOn] below.
        val phoneLock = PhoneLockNow.on(app)
        val lockOn = phoneLock && !Assistant.keyguard(app)
        // seal-people-fix 4: People is decrypted (and may wait on :voice's merge) off the panel's main thread.
        val allowed = if (phoneLock) withContext(Dispatchers.IO) { PhoneLockNow.calls(app) } else null
        val found = withContext(Dispatchers.IO) { CallPlacer.candidates(app, c.who, s) }
        val candidates = found.let { all ->
            // "on her cell", "au bureau": the numbers of that kind first, when there are some.
            val label = c.label?.let { l -> PhoneLabel.entries.firstOrNull { it.en == l || it.name.lowercase() == l } }
            all.filter { label == null || it.label == label }.ifEmpty { all }
        }.filter { allowed == null || allowed(it.number) || CallPlacer.isEmergency(app, it.number, region) }
        // A number said aloud is called as said (core CallTarget.plan): during a lock, only one of those People's or an
        // emergency number, which the plan sends to the dialer first.
        val spoken = c.who.takeIf { w -> w.none { it.isLetter() } }?.let(CallTarget::dialable)?.takeIf { it.count(Char::isDigit) >= 2 }
        // seal-people-fix-b 3: a name only People knows while People can't be opened (over the lock screen): it opens once you unlock.
        if (spoken == null && found.isEmpty() && withContext(Dispatchers.IO) { PeopleFiles.store(app).notNow() })
            return reply(replyId, host, said(PeopleFiles.noContact(app, c.who)))
        if (allowed != null && (if (spoken != null) !allowed(spoken) && !CallPlacer.isEmergency(app, spoken, region) else candidates.isEmpty()))
            return reply(replyId, host, said(LockStrings.callClosed()))
        // The screen is unlocked during a phone lock: the call's own rules, not the lock screen's.
        val phone = HandsFreeHub.phone().let { if (lockOn) it.copy(locked = false) else it }
        // A direct call after the spoken yes is car mode's alone: a headset session's call opens the dialer.
        val rules = CallPlacer.rules(app).forSession(car = inCar)
        val plan = CallTarget.duringLock(CallTarget.plan(c.who, candidates, rules, phone.locked, inCar && CarModeController.trusted, lang) { CallPlacer.isEmergency(app, it, region) }, lockOn, lang)
        callAsked = c.who
        val (st, fx) = CallFlow.start(plan, c.who, lang)
        callFlow = st.takeUnless { it.done }
        flow(replyId, fx, host)
    }

    private suspend fun callAnswer(replyId: String, heard: String, host: PanelRoutines.Host) {
        val st = callFlow ?: return
        val (next, fx) = CallFlow.on(st, heard, lang, VoiceHub.settings.wakePhrases.map { it.text })
        callFlow = next.takeUnless { it.done }
        flow(replyId, fx, host)
    }

    private suspend fun flow(replyId: String, fx: List<FlowEffect>, host: PanelRoutines.Host) {
        val text = StringBuilder()
        for (e in fx) when (e) {
            is FlowEffect.Say -> {
                text.append(if (text.isEmpty()) "" else " ").append(e.text)
                lastPrompt = e.text
                // The card's question is Robot's own line: it plays through the call route as a card (never held as an answer).
                VoiceHub.tts.speak(e.text)
            }
            is FlowEffect.Place -> {
                CarModeController.callPlaced()
                val direct = e.way == CallWay.CALL
                val region = VoiceHub.settings.regionFor(Phones.deviceRegion(app))
                val r = withContext(Dispatchers.IO) {
                    CallPlacer.run(app, Action.Call(callAsked, e.number, emergency = CallPlacer.isEmergency(app, e.number, region), direct = direct)) { i ->
                        try { app.startActivity(i); true } catch (_: Throwable) { false }
                    }
                }
                text.append(if (text.isEmpty()) "" else " ").append(r.detail)
                if (!direct) host.leave()
            }
            // Not by voice (a name learned from a notification, more than three numbers, no answer): the call tool's own card,
            // as when you type "call Mom", with its choices, its learned-name check and the lock screen's rules.
            is FlowEffect.CallCard -> {
                if (text.isNotEmpty()) host.text(replyId, text.toString().also { text.clear() })
                host.tool(replyId, RoutineStep.Tool(Action.Call(callAsked)))?.let { if (it.launchedApp && it.status.succeeded) host.leave() }
            }
            is FlowEffect.Send, is FlowEffect.OnScreen -> Unit // 0.7's replies: HandsFreeMessages.
        }
        if (text.isNotEmpty()) host.text(replyId, text.toString())
    }

    // ------------------------------------------------------------------ navigation, what's next, music

    private suspend fun navigate(replyId: String, c: HandsFreeCommand.Navigate, host: PanelRoutines.Host) {
        when (c.place) {
            // The nearest place: the 0.4.0 flow (online, its first-use card), as typed.
            PlaceWord.NEAREST -> host.tool(replyId, RoutineStep.Tool(Action.MapsNavigate(c.what, nearest = true)))
            PlaceWord.OTHER -> {
                VoiceLog.add(VoiceEvent.CAR_NAV, NavKind.SEARCH)
                // C-8.3: a drive, so Google Maps picked starts the route to its first match; any other app shows its search.
                val r = host.tool(replyId, RoutineStep.Tool(Action.MapsNavigate(c.what, drive = true)))
                val google = r?.status?.succeeded == true && MapsApps.app(app) == MapsChoice.GOOGLE_MAPS
                host.say(if (google) said(HandsFreeStrings.directionsTo("place" to c.what)) else CarNavigate.PICK_IN_MAPS.get(lang))
            }
            PlaceWord.HOME, PlaceWord.WORK -> {
                val phone = HandsFreeHub.phone()
                // 1.1, Phone lock: a route opens the maps app, open only when every active lock has Maps on.
                val lockOn = PhoneLockNow.on(app) && !Assistant.keyguard(app)
                if (lockOn && !PhoneLockNow.mapsInCar(app)) return reply(replyId, host, said(LockStrings.appClosed()))
                val dest = if (c.place == PlaceWord.HOME) NavDestination.Home else NavDestination.Work
                val car = HandsFreeFiles.store(app).carSettings()
                val plan = CarNavigate.plan(dest, car, phone.locked && !lockOn, CarModeController.trusted, lang)
                VoiceLog.add(VoiceEvent.CAR_NAV, plan.kind)
                val to = if (dest == NavDestination.Home) car.home else car.work
                if (plan is NavPlan.Route && to != null) {
                    // Your maps app (Settings › Actions › Maps): Google Maps' directions, else the place (M-3.1).
                    val opened = withContext(Dispatchers.IO) { MapsApps.open(app, MapsApps.route(app, to.lat to to.lon, to.label),
                        launch = { i -> CarModeController.openBeside(i) ?: run { app.startActivity(i); true } }) }
                    if (opened is MapsApps.Opened.Repick) return reply(replyId, host, said(MapsApps.replacedText()))
                    if (opened != MapsApps.Opened.Done) return reply(replyId, host, said(HandsFreeStrings.noOrganicMaps()))
                    CarModeController.routeOpened()
                    reply(replyId, host, plan.say)
                    host.leave()
                } else {
                    reply(replyId, host, plan.say)
                }
            }
        }
    }

    private suspend fun whatsNext(replyId: String, host: PanelRoutines.Host) {
        val phone = HandsFreeHub.phone()
        // A car function: on the lock screen only in the trusted session (CarGate), else "Unlock once to use car features".
        if (phone.locked && !CarModeController.trusted) return reply(replyId, host, CarGate.UNLOCK_ONCE.get(lang))
        val now = ZonedDateTime.now()
        val range = (WhenParser.range("today", now) as? Read.Ok)?.value ?: return reply(replyId, host, "…")
        // polish-rem-5 R-5.3: your private events with the phone's (TodaySource.day); locked, they wait for the unlock.
        val day = withContext(Dispatchers.IO) { TodaySource.day(app, now, range) }
        val events = day.events?.let { e -> CalendarFormat.inRange(e, range).sortedBy { it.begin } }
            ?: return reply(replyId, host, said(HandsFreeStrings.allowCalendar()))
        PanelPrivateEvents.read(replyId, events)
        // Your calendar: personal, so OutputGuard holds it where a personal sentence may not play.
        // An event's title, as whoever made the event wrote it: content, and personal (core Quoted).
        val line = WhatsNext.line(events, now, lang).let { if (day.privateLocked) it + " " + said(BriefStrings.privateLocked()) else it }
        host.quoted(replyId)
        host.text(replyId, line)
        host.say(WhatsNext.said(events, now, lang).let { if (day.privateLocked) it + " " + said(BriefStrings.privateLocked()) else it }, personal = true)
    }

    /** A personal answer may play in [s] now (OutputGuard): private headphones or the car, and not held by the lock screen. */
    private fun personalPlays(s: HeadsetSession): Boolean {
        val ctx = OutputContext.of(s.kind, s.routed(), HandsFreeHub.memory, HandsFreeHub.phone(), s.device, s.commRoute, CarModeController.trusted)
        val guard = HandsFreeHub.headset.settings.guard(HandsFreeHub.headset.safety, HandsFreeHub.car.settings.readAloud)
        return OutputGuard.decide(Utterance(SpeechClass.PERSONAL, SpeechSource.ANSWER, 1), ctx, guard) is OutputDecision.Speak
    }

    private fun music(replyId: String, a: MusicAction, host: PanelRoutines.Host) {
        val am = app.getSystemService(android.media.AudioManager::class.java)
        try {
            am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, a.keyCode))
            am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, a.keyCode))
        } catch (t: Throwable) { RLog.w("car_music", t) }
        VoiceLog.add(VoiceEvent.CAR_MUSIC, a.ordinal + 1)
        host.text(replyId, "♪")
    }

    // ------------------------------------------------------------------ the private question, "Want more?"

    private fun private(replyId: String, yes: Boolean, host: PanelRoutines.Host, asked: Pair<Int, List<String>>? = null) {
        val p = asked ?: pendingPrivate ?: (session?.headsetNumber() ?: 0).let { it to emptyList<String>() }
        pendingPrivate = null
        if (p.first > 0) HandsFreeHub.editDevices { it.answerPrivate(p.first, yes) }
        VoiceLog.add(VoiceEvent.PRIVATE_ASKED, p.first, if (yes) 1 else 0)
        if (yes) {
            host.text(replyId, said(HandsFreeStrings.onlyYouHear()))
            // fix-sec-14-g: OutputGuard again, as the lock may have come on since the question.
            if (session?.let { personalPlays(it) } == true) p.second.forEach { VoiceHub.tts.speak(it) }
        } else {
            reply(replyId, host, said(HandsFreeStrings.stayOnScreen()))
        }
    }

    private fun more(replyId: String, yes: Boolean, host: PanelRoutines.Host) {
        val rest = more.toList()
        more.clear()
        if (!yes) return reply(replyId, host, said(HandsFreeStrings.okay()))
        host.text(replyId, rest.joinToString(" "))
        // Two more at a time, the rest after "Want more?" again.
        rest.forEachIndexed { i, s -> if (i < CarSpeech.MAX_SENTENCES) { spoken += s; VoiceHub.tts.speak(s) } else more += s }
    }

    /** The car screen's Call: "Who should I call?", then who you say. */
    const val ARG_CALL = "robot_handsfree_call"
    private val CALL_WHO = Line(HandsFreeStrings.whoToCall())
}
