// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Context
import android.content.Intent
import app.heyrobot.assistant.conversation.FastTranslation
import app.heyrobot.core.BrainMsg
import app.heyrobot.core.CardAnswer
import app.heyrobot.core.ChatTurn
import app.heyrobot.core.GemmaTranslator
import app.heyrobot.core.LangCode
import app.heyrobot.core.LangId
import app.heyrobot.core.LangPair
import app.heyrobot.core.LineTranslator
import app.heyrobot.core.MtGuard
import app.heyrobot.core.OneShotBudget
import app.heyrobot.core.OneShotKind
import app.heyrobot.core.OneShotResult
import app.heyrobot.core.Person
import app.heyrobot.core.Priority
import app.heyrobot.core.RLog
import app.heyrobot.core.SpeechLang
import app.heyrobot.core.SpeechText
import app.heyrobot.assistant.car.CarModeController
import app.heyrobot.core.i18n.TurnStrings
import app.heyrobot.core.TranslatePolicy
import app.heyrobot.core.TranslateUse
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.MessageStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.ReplyLang
import app.heyrobot.core.i18n.UiLabel
import app.heyrobot.core.i18n.UiStrings
import app.heyrobot.core.messages.ActionOrigin
import app.heyrobot.core.messages.AfterReading
import app.heyrobot.core.messages.CardEnd
import app.heyrobot.core.messages.ChatLinks
import app.heyrobot.core.messages.GuardCode
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.messages.LockedMessages
import app.heyrobot.core.messages.MessageAccess
import app.heyrobot.core.messages.MessageApp
import app.heyrobot.core.messages.MessageCommand
import app.heyrobot.core.messages.MessageLanguage
import app.heyrobot.core.messages.CardWho
import app.heyrobot.core.messages.MessagePeople
import app.heyrobot.core.messages.ReplyWho
import app.heyrobot.core.messages.WhoLine
import app.heyrobot.core.messages.MessagePrompts
import app.heyrobot.core.messages.MessageQuarantine
import app.heyrobot.core.messages.MessageReader
import app.heyrobot.core.messages.MessageReading
import app.heyrobot.core.messages.ReplyKept
import app.heyrobot.core.messages.MessageSummaries
import app.heyrobot.core.messages.MessageSummaryText
import app.heyrobot.core.messages.MessageTaint
import app.heyrobot.core.messages.MessageThread
import app.heyrobot.core.messages.MessageTranslation
import app.heyrobot.core.messages.MessageVoices
import app.heyrobot.core.messages.MessagesFile
import app.heyrobot.core.messages.MessagesRouter
import app.heyrobot.core.messages.MessagesStatus
import app.heyrobot.core.messages.MsgAppCode
import app.heyrobot.core.messages.MsgRefusal
import app.heyrobot.core.messages.ReadAloud
import app.heyrobot.core.messages.ReadPage
import app.heyrobot.core.messages.RefuseWhy
import app.heyrobot.core.messages.ReplyOutcome
import app.heyrobot.core.messages.ReplyPlan
import app.heyrobot.core.messages.ReplyPlanner
import app.heyrobot.core.messages.ReplyRequest
import app.heyrobot.core.messages.ReplyRouteCode
import app.heyrobot.core.messages.ReplySource
import app.heyrobot.core.messages.ReplyText
import app.heyrobot.core.messages.Spoken
import app.heyrobot.sys.AppLanguage
import app.heyrobot.sys.Assistant
import app.heyrobot.sys.CheogramIntents
import app.heyrobot.sys.HandOffApps
import app.heyrobot.sys.MessagesStore
import app.heyrobot.sys.PeopleFiles
import app.heyrobot.ui.common.ReplyCardState
import app.heyrobot.ui.common.ReplyCardView
import app.heyrobot.ui.common.ReplyOp
import app.heyrobot.voice.ConversationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

// VOICE PROCESS. 0.7, your messages in the panel: "read my
// messages" reads them conversation by conversation, each in its own language's voice, then listens once for "reply",
// "next" or "stop"; "what did Mom say?" by what you call her in People; a summary and a translation are one-shot
// requests to Robot's model with no tools (a translation between French and English may come from the fast engine);
// a reply goes on a card to the conversation's own notification, and is sent by the main process (MessagesBridge) only
// after your tap (a spoken yes only with "Answer reply cards by voice", never for a group, a draft or a translation),
// or after a 3-second stop for a person you chose. A message's words never become an action: one heard back while Robot
// read it is refused, and once one is in the conversation every action asks (core MessageQuarantine, through
// [taint]). Nothing here writes a message anywhere: History keeps [kept]'s placeholders, the logs codes and counts.
// Nothing here keeps a message's words for long either: when the panel hides, or after 2 minutes without a question,
// they go from this process ([dropText]): the conversation's turns show their placeholders, as History does.

object PanelMessages {
    private val scope = MainScope()
    private val ctx: Context get() = VoiceHub.app

    /** The panel conversation the session below belongs to: a new or loaded one starts it over. */
    private var convId: String? = null
    /** Conversations still to read ("next"), by key, and the one read last ("reply …", "mark it as read"). */
    private val queue = ArrayList<String>()
    private var lastRead: String? = null
    /** That conversation as it was read (RAM): a reply to it after its notification went still gets its card, which then offers the chat. */
    private var lastThread: MessageThread? = null
    /** Robot is reading your messages in this conversation: "next", "stop" and "translate it" count. */
    private var reading = false
    private var taint = MessageTaint.NONE
    /** [taint]'s mark for "What did I miss?" titles (no conversation key: they come from notifications). */
    private const val MISSED = "missed"
    /** What Robot read aloud of your messages, and when ([Heard]): a message heard back is the message, never a request. */
    private class Heard(val text: String, val at: Long)
    private val readAloud = ArrayList<Heard>()
    /** When Robot's voice last went quiet (PanelController.onSpeakingChanged). */
    @Volatile private var quietAt = 0L
    /** What History keeps of a reply instead of its words, by reply id. */
    private val kept = HashMap<String, String>()

    /**
     * For the router (not a turn): People and the conversations, read when the panel opens and after each command. The
     * conversations' names and keys only: their messages' words are left out ([withoutText]).
     */
    @Volatile private var people: List<Person> = emptyList()
    @Volatile private var threads: List<MessageThread> = emptyList()

    /**
     * The SMS gateway Robot texts through (Settings' smsGateway): the one server where a sender's JID is a phone number
     * to match against People (core MessagePeople); anywhere else a JID matches only the address a person has.
     */
    private val gateway: String get() = VoiceHub.settings.smsGateway

    /** Drops what this process holds of your messages' words after [IDLE_DROP_MS] without a question or a tap. */
    private var idle: Job? = null

    /** [t] with its messages' words left out: who, which app, when, never what. */
    private fun withoutText(t: MessageThread): MessageThread = t.copy(messages = t.messages.map { it.copy(text = "") })

    /** Something happened in the panel: the 2 minutes start again. */
    private fun touch() {
        idle?.cancel()
        idle = scope.launch {
            delay(IDLE_DROP_MS)
            // A summary or a draft still being made: wait for it.
            while (PanelController.state.value.busy) delay(1_000)
            dropText()
        }
    }

    /**
     * Every message's words this process holds go now (the panel hid, or 2 minutes passed without a question): the
     * conversation read last as it was read, what was read aloud (the echo check), the words on a reply card's "wrote
     * again" line, and the conversation's turns, which keep their placeholders as History does. A reply card still waits
     * with your words; who it goes to is the notification's conversation, as always.
     */
    internal fun dropText() {
        idle?.cancel()
        idle = null
        lastThread = null
        threads = threads.map(::withoutText)
        readAloud.clear()
        card?.let { p ->
            p.thread = withoutText(p.thread)
            p.choices = p.choices.map(::withoutText)
            // Only while that line still shows (the card waits on it): any later line ("Sending…", "Sent") holds no message.
            if (p.lineHasMessage && p.state == ReplyCardState.WAITING) {
                p.line = waitingLine(p)
                update(p)
            }
            p.lineHasMessage = false
        }
        PanelController.messagesDropText()
    }

    private var link: MessagesLink? = null
    private fun link(): MessagesLink = link ?: MessagesLink(ctx).also { link = it }

    private val langId: LangId by lazy { ConversationEngine.langId(ctx) }

    /** What a question routes to: a command, or a message's own words heard back. */
    sealed class Routed {
        data class Command(val cmd: MessageCommand) : Routed()
        data class Echo(val lang: Lang) : Routed()
    }

    private fun fr(lang: Lang) = lang == Lang.FR

    /** 1.1: a turn's languages: [lang] for what Robot says (the router's, as the reply language), the menus' and the phone's for the screens it names. */
    private fun langs(lang: Lang): Langs = AppLanguage.langs(ctx).copy(say = lang)

    /** [p] as the voice says it: English as shown, French without its typography (core VoiceForm), as the turn does. */
    private fun voice(p: Phrase, l: Langs): String = if (l.say == Lang.EN) p.render(l) else p.render(l.voice)

    /**
     * 1.1: the reply language of a messages turn (core ReplyLang): the router's, which is sure (it matched one of its French or
     * English phrases), unless Settings › Language › "Robot answers in" fixes one.
     */
    private fun replyLang(heard: Lang): Lang =
        ReplyLang.decide(heard, true, null, System.currentTimeMillis(), AppLanguage.langs(ctx).ui, VoiceHub.settings.replyLang)

    /** [p] said as one piece in [lang]'s voice. */
    private fun spoken(p: Phrase, lang: Lang): Spoken = Spoken(voice(p, langs(lang)), fr(lang))

    private val send: UiLabel get() = UiLabel(UiStrings.send)

    private fun sync() {
        val id = PanelController.state.value.convId
        if (id == convId) return
        convId = id
        queue.clear()
        lastRead = null
        lastThread = null
        reading = false
        taint = MessageTaint.NONE
        readAloud.clear()
        kept.clear()
        // fix-car-stay-d: a reply in its 3 seconds stays a card that waits for Send, not a window left to hold the turn.
        stopWindow(CardEnd.CLOSED)
        card = null
        window?.cancel()
    }

    // ------------------------------------------------------------------ the panel's hooks

    /** The panel opened: Settings › Messages again (the main app may have changed it), and People and the conversations for the router. */
    fun onShow() {
        hold.shown()?.let { PanelController.notify(it) }
        val f = try { MessagesStore.reload(ctx) } catch (_: Throwable) { MessagesFile() }
        if (!f.settings.on) return
        scope.launch { refresh() }
    }

    /**
     * The panel closed: a reply in its 3 seconds is not sent, your messages' words go from this process, and the bridge is let
     * go. fix-car-stay-f: hidden for an app a tap opened ([forApp]), a reply in its 3 seconds sends when they end, as at a
     * session's end (you've moved on, and the mic is gone), and the rest waits for that ([afterWindow]).
     */
    fun onHide(forApp: Boolean = false) {
        if (!hold.hide(forApp, inWindow(), link?.busy == true || card?.state == ReplyCardState.SENDING)) return
        stopWindow(CardEnd.CLOSED)
        dropText()
        // Not while a reply is on its way: its answer says whether it went.
        if (link?.busy == true) return
        link?.close()
        link = null
    }

    /** fix-car-stay-f: a reply's 3 seconds ended behind a panel hidden for an app: what onHide left, now it has gone or stopped. */
    private fun afterWindow() {
        if (hold.windowEnded()) onHide()
    }

    private fun inWindow() = card?.state == ReplyCardState.STOP_WINDOW && window?.isActive == true

    /** Stop (the button, the word, a tap): a reply in its 3 seconds stays a card, and the reading ends. */
    fun stop(forApp: Boolean = false) {
        // fix-car-stay-g: a tap that opens an app (forApp) leaves a reply in its 3 seconds to onHide(forApp), which sends it.
        if (hold.stopStops(forApp, inWindow())) stopWindow(CardEnd.STOPPED)
        queue.clear()
    }

    /** Robot's voice went quiet: what it read ends now, for the echo check. */
    fun quiet() {
        quietAt = System.currentTimeMillis()
    }

    /**
     * [text], other people's words or Robot's from them (a message, its translation, a summary, a draft), is being said
     * aloud: what the microphone hears back of it in the next 15 seconds is the message's, never a request.
     */
    private fun saidAloud(text: String) {
        if (PanelController.state.value.speak && text.isNotBlank()) readAloud += Heard(text, System.currentTimeMillis())
    }

    /** What History keeps of [replyId] instead of its words; null: it holds no message. */
    fun kept(replyId: String): String? = kept[replyId]

    /**
     * The messages in the conversation [chat] (the panel's): what this panel read, or, continued from History, that it
     * held some (their senders aren't known any more, so every send asks with a tap).
     */
    fun taint(chat: List<ChatTurn>): MessageTaint {
        sync()
        val t = if (taint.active) taint else if (chat.any { it.messages }) MessageTaint(setOf("history"), emptySet()) else MessageTaint.NONE
        // 1.0: turns said while the phone was locked are in it (ChatTurn.locked): an action you didn't ask for asks first.
        return if (chat.any { it.locked }) t.copy(saidLocked = true) else t
    }

    /**
     * 1.5 L6: the conversation shows requests from these pairings' Robots (PanelLink): content from then on, each of those
     * Robots one of its senders (core LinkTaint), so every later action asks first and anything going to anyone else needs
     * a tap (MessageQuarantine), through the real turn runner.
     */
    fun withPairings(ids: Collection<String>) {
        sync()
        for (id in ids) if (app.heyrobot.core.link.LinkIds.isId(id)) taint = with(app.heyrobot.core.link.LinkTaint) { taint.withPairing(id) }
    }

    /** [q] as a messages command, or a message's words heard back; null: not about messages. */
    fun route(q: String, fromVoice: Boolean): Routed? {
        sync()
        touch()
        val now = System.currentTimeMillis()
        if (fromVoice && readAloud.isNotEmpty()) {
            if (MessageQuarantine.originOf(q, heard(now), now) == ActionOrigin.INCOMING_TEXT) return Routed.Echo(if (SpeechLang.french(q)) Lang.FR else Lang.EN)
        }
        // 0.8: an announcement in the headset or the car waits for its answer ("yes", "tell her I'm late", "send"): after the
        // echo check above, the words are its own (assistant/handsfree HandsFreeMessages).
        if (app.heyrobot.assistant.handsfree.HandsFreeMessages.waiting) return null
        val cmd = MessagesRouter.route(q, reading) ?: return null
        // Messages off: "reply in one word: …" or "clear it" is an ordinary question (only "read my messages" hears it's off).
        // On, a reply is about messages only after one was read here, or to someone a conversation or People knows.
        if (!MessagesRouter.applies(cmd, MessagesStore.current(ctx).settings.on, readHere = lastRead != null || reading,
                knows = { MessagePeople.known(it, threads, people) })) return null
        // "What did Einstein say?" stays a question: only someone in People or in a conversation.
        if (cmd is MessageCommand.FromWho && !MessagePeople.known(cmd.who, threads, people)) return null
        return Routed.Command(cmd)
    }

    /**
     * What was read aloud, each ending when Robot's voice last went quiet after it (now, while it still talks); what
     * ended longer ago than core's echo window is forgotten.
     */
    private fun heard(now: Long): List<ReadAloud> {
        val speaking = VoiceHub.tts.isSpeaking
        val out = readAloud.map { h -> ReadAloud(h.text, if (speaking) now else maxOf(h.at, quietAt)) }
        readAloud.removeAll { h -> !speaking && now - maxOf(h.at, quietAt) > MessageQuarantine.ECHO_MS }
        return out
    }

    /** A turn about your messages ([PanelController.send] starts it in the turn slot). */
    suspend fun run(replyId: String, r: Routed) {
        sync()
        when (r) {
            is Routed.Echo -> {
                VoiceLog.add(VoiceEvent.MSG_GUARD, GuardCode.FROM_MESSAGE)
                say(replyId, MessageQuarantine.notFromMessagesText(), replyLang(r.lang))
            }
            is Routed.Command -> try {
                command(replyId, r.cmd)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                RLog.w("messages_turn")
                say(replyId, MessageStrings.couldntRead(), replyLang(r.cmd.lang))
            }
        }
    }

    // ------------------------------------------------------------------ commands

    private suspend fun refresh(): Pair<MessagesStatus, List<MessageThread>>? {
        val p = withContext(Dispatchers.IO) { try { PeopleFiles.store(ctx).list() } catch (_: Throwable) { emptyList() } }
        people = p
        val r = link().list() ?: return null
        val all = r.second.map { MessagePeople.named(it, p, gateway) }
        threads = all.map(::withoutText)
        touch()
        return r.first to all
    }

    private fun refused(why: MsgRefusal) = VoiceLog.add(VoiceEvent.MSG_REFUSED, why)

    private suspend fun command(replyId: String, cmd: MessageCommand) {
        // 1.3: "What did I miss?" has its own switch and apps (missed.json); the main process applies the lock.
        if (cmd is MessageCommand.Missed) {
            val lang = replyLang(cmd.lang)
            val a = link().missed() ?: return say(replyId, MessageStrings.couldntReach(), lang)
            val reply = app.heyrobot.core.messages.MissedSummary.reply(a)
            app.heyrobot.core.messages.MissedCode.of(a).let { (x, n, u) -> VoiceLog.add(VoiceEvent.MISSED_ANSWER, x, n, u) }
            // Titles from other apps (a sender, a group, a subject) take the summary's guards: History and later prompts get
            // the counts only, the conversation holds other people's words, and a title heard back is never a request.
            app.heyrobot.core.messages.MissedSummary.kept(a)?.let { k ->
                kept[replyId] = k.render(langs(lang))
                taint = taint.copy(conversations = taint.conversations + MISSED)
                saidAloud(reply.render(langs(lang)))
            }
            return say(replyId, reply, lang)
        }
        // 1.3: a hold (hold.json); the main process plans it against your picked apps and snoozes.
        if (cmd is MessageCommand.Hold) {
            val lang = replyLang(cmd.lang)
            val r = link().hold(cmd.ask) ?: return say(replyId, MessageStrings.couldntReach(), lang)
            return say(replyId, app.heyrobot.core.messages.HoldLine.reply(r), lang)
        }
        val f = MessagesStore.current(ctx)
        val s = app.heyrobot.core.lock.SomeoneElseLock.messages(f.settings, app.heyrobot.lock.PhoneLockNow.someoneElse(ctx))
        val lang = replyLang(cmd.lang)
        if (!s.on) {
            refused(MsgRefusal.OFF)
            return say(replyId, MessageAccess.offText(), lang)
        }
        if (s.allowlist.apps.isEmpty()) {
            refused(MsgRefusal.NO_APPS)
            return say(replyId, MessageReader.noAppsText(), lang)
        }
        when (cmd) {
            is MessageCommand.Stop -> {
                queue.clear()
                reading = false
                return say(replyId, MessageReader.stoppedText(), lang)
            }
            else -> {}
        }
        val locked = Assistant.locked(ctx)
        val access = MessageAccess.whenLocked(locked, s)
        // Locked with "Who messaged", only "read my messages" says who; the rest needs the phone unlocked.
        if (access == LockedMessages.UNLOCK_FIRST || (access == LockedMessages.NAMES_ONLY && cmd !is MessageCommand.Read && cmd !is MessageCommand.Reply)) {
            refused(if (access == LockedMessages.NAMES_ONLY) MsgRefusal.NAMES_ONLY else MsgRefusal.UNLOCK_FIRST)
            return say(replyId, MessageAccess.unlockFirstText(), lang)
        }
        if (cmd is MessageCommand.Mark) return mark(replyId, cmd)
        val (status, all) = refresh() ?: return say(replyId, MessageStrings.couldntReach(), lang)
        if (!status.access) {
            refused(MsgRefusal.NO_ACCESS)
            return say(replyId, MessageReader.noAccessText(), lang)
        }
        when (cmd) {
            is MessageCommand.Read -> read(replyId, all, lang, access == LockedMessages.NAMES_ONLY, locked, s.translate)
            is MessageCommand.FromWho -> {
                val found = MessagePeople.find(cmd.who, all, people, gateway)
                if (found.isEmpty()) return say(replyId, MessageReader.noneFromText(cmd.who), lang)
                queue.clear()
                queue.addAll(found.drop(1).map { it.key })
                show(replyId, MessageReader.thread(found.first(), lang, more = found.size > 1, translations = others(found.first(), lang, s.translate),
                    french = MessageLanguage.frenchLine(langId), langs = langs(lang)), locked)
            }
            is MessageCommand.Next -> {
                var t: MessageThread? = null
                while (t == null && queue.isNotEmpty()) { val k = queue.removeAt(0); t = all.firstOrNull { it.key == k } }
                if (t == null) {
                    reading = false
                    return say(replyId, MessageReader.doneText(), lang)
                }
                show(replyId, MessageReader.thread(t, lang, more = queue.isNotEmpty(), translations = others(t, lang, s.translate),
                    french = MessageLanguage.frenchLine(langId), langs = langs(lang)), locked)
            }
            is MessageCommand.Summarize -> summarize(replyId, all, lang)
            is MessageCommand.Translate -> translate(replyId, cmd, all, lang)
            is MessageCommand.Reply -> reply(replyId, cmd, all, f, locked)
            else -> {}
        }
    }

    private fun unread(t: MessageThread): Boolean = t.unread.isNotEmpty() || (t.hidden != null && t.incoming.any { !it.readByRobot })

    private suspend fun read(replyId: String, all: List<MessageThread>, lang: Lang, namesOnly: Boolean, locked: Boolean, translate: Boolean) {
        val unread = all.filter(::unread)
        if (unread.isEmpty()) {
            reading = false
            return say(replyId, MessageReader.nothingText(), lang)
        }
        queue.clear()
        if (!namesOnly) queue.addAll(unread.drop(1).map { it.key })
        val hint = if (!namesOnly && MessageSummaries.shouldSummarize(unread)) MessageStrings.hintSummarize() else null
        val tr = if (namesOnly) emptyMap() else others(unread.first(), lang, translate)
        val page = MessageReader.start(unread, lang, namesOnly, tr, null, MessageLanguage.frenchLine(langId), langs(lang), hint)
        if (namesOnly) VoiceLog.add(VoiceEvent.MSG_READ, MsgAppCode.idOf(unread.map { it.app }), 0, 1)
        show(replyId, page, locked)
    }

    /** Shows and says [page]; a conversation read is marked read by Robot (RAM), handled as "After Robot reads" says, and taints the conversation. */
    private suspend fun show(replyId: String, page: ReadPage, locked: Boolean) {
        kept[replyId] = page.kept
        PanelController.messagesReply(replyId, page.shown)
        speak(page.spoken)
        val t = page.thread ?: return
        lastRead = t.key
        lastThread = t
        reading = true
        taint = taint.with(t, gateway)
        // Said aloud, the microphone may hear it back: that is the message, never a request (translated, too).
        saidAloud(page.heard.joinToString(" "))
        VoiceLog.add(VoiceEvent.MSG_READ, MsgAppCode.of(t.app).id, page.ids.size, if (locked) 1 else 0)
        link().markReadByRobot(page.ids)
        when (MessagesStore.current(ctx).settings.afterReading) {
            AfterReading.LEAVE -> {}
            AfterReading.CLEAR -> link().clear(t.key)
            AfterReading.MARK_READ -> link().markRead(t.key)
        }
        if (PanelController.state.value.speak) PanelController.messagesListen(now = false)
    }

    /** "Mark it as read", "clear it": the conversation read last, once. */
    private suspend fun mark(replyId: String, cmd: MessageCommand.Mark) {
        val lang = replyLang(cmd.lang)
        val key = lastRead ?: return say(replyId, MessageReader.noneReadText(), lang)
        val name: Any = threads.firstOrNull { it.key == key }?.name ?: MessageStrings.thatConversation()
        val read = cmd.kind == app.heyrobot.core.messages.MarkKind.READ
        val ok = if (read) link().markRead(key) else link().clear(key)
        say(replyId, when {
            !ok -> MessageStrings.markGone("name" to name)
            read -> MessageStrings.markedRead("name" to name)
            else -> MessageStrings.cleared("name" to name)
        }, lang)
    }

    // ------------------------------------------------------------------ summaries and translations

    private suspend fun oneShot(kind: OneShotKind, priority: Priority, system: String, text: String, maxChunks: Int): String? {
        val r = try {
            BrainOneShots.run(BrainMsg.OneShot(kind, priority, system, text, maxChunks), OneShotBudget(null, ONE_SHOT_MS)) {}
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }
        return (r as? OneShotResult.Done)?.text?.trim()?.takeIf { it.isNotEmpty() }
    }

    private suspend fun summarize(replyId: String, all: List<MessageThread>, lang: Lang) {
        val ts = all.filter(::unread).ifEmpty { all.filter { it.incoming.isNotEmpty() } }
        if (ts.isEmpty()) return say(replyId, MessageReader.nothingText(), lang)
        val zone = ZoneId.systemDefault()
        val reqs = MessageSummaries.requests(ts, lang, zone)
        if (reqs.isEmpty()) return say(replyId, MessageReader.nothingText(), lang)
        val t0 = System.currentTimeMillis()
        val parts = ArrayList<String>()
        for (r in reqs) {
            parts += oneShot(OneShotKind.SUMMARY_MAP, Priority.SUMMARY, r.system, r.user, SUMMARY_CHUNKS) ?: return say(replyId, MessageStrings.summaryFailed(), lang)
        }
        val summary = if (parts.size == 1) parts[0] else {
            val m = MessageSummaries.merge(parts, lang)
            oneShot(OneShotKind.SUMMARY_REDUCE, Priority.SUMMARY, m.system, m.user, SUMMARY_CHUNKS) ?: parts.joinToString("\n")
        }
        // Other people's words went into it: the conversation holds messages from here on.
        for (t in ts) taint = taint.with(t, gateway)
        reading = true
        val misses = MessageSummaryText.misses(summary, ts, zone)
        kept[replyId] = MessageSummaryText.kept(ts.size, lang)
        // Scam texts: a fixed line per conversation before the summary, from code, never from the model, heard first.
        val scams = MessageReader.scamLines(ts)
        PanelController.messagesReply(replyId, scams.joinToString("") { it.render(langs(lang)) + "\n\n" } + MessageSummaryText.shown(summary, misses, lang, langs(lang)))
        val french = MessageLanguage.frenchLine(langId)
        speak(listOf(spoken(MessageSummaries.labelText(), lang)) + scams.map { spoken(it, lang) } + summary.lines().map { it.trim().trimStart('-', '*', '•').trim() }.filter { it.isNotEmpty() }
            .map { Spoken(it, french(it)) })
        saidAloud(summary)
        VoiceLog.add(VoiceEvent.MSG_SUMMARY, ts.size, ts.sumOf { MessageReading.toRead(it).size }, ((System.currentTimeMillis() - t0) / 1000).toInt())
    }

    /** "Translate Pierre's message": each message not in the language you asked in, into it. */
    private suspend fun translate(replyId: String, cmd: MessageCommand.Translate, all: List<MessageThread>, lang: Lang) {
        val t = cmd.who?.let { MessagePeople.find(it, all, people, gateway).firstOrNull() } ?: lastRead?.let { k -> all.firstOrNull { it.key == k } }
            ?: return say(replyId, cmd.who?.let { MessageReader.noneFromText(it) } ?: MessageReader.noneReadText(), lang)
        val to = MessageLanguage.code(lang)
        val tr = HashMap<String, MessageTranslation>()
        for (m in MessageReading.toRead(t).takeLast(MessageReading.MAX_PER_THREAD)) {
            if (m.text.isBlank()) continue
            val from = MessageLanguage.of(m.text, langId)
            if (from == to) continue
            translateOne(m.text, from, lang)?.let { tr[m.id] = it }
        }
        if (tr.isEmpty()) {
            val already = MessageStrings.alreadyYours("name" to t.name)
            return show(replyId, MessageReader.thread(t, lang, more = queue.isNotEmpty(), french = MessageLanguage.frenchLine(langId), langs = langs(lang)).let {
                ReadPage(already.render(langs(lang)) + "\n\n" + it.shown, listOf(spoken(already, lang)) + it.spoken, it.ids, it.thread, it.kept, it.more, it.heard)
            }, Assistant.locked(ctx))
        }
        show(replyId, MessageReader.thread(t, lang, more = queue.isNotEmpty(), translations = tr, french = MessageLanguage.frenchLine(langId), langs = langs(lang)),
            Assistant.locked(ctx))
    }

    /** While reading, with "Translate messages not in my languages" on: the messages in another language, translated. */
    private suspend fun others(t: MessageThread, lang: Lang, on: Boolean): Map<String, MessageTranslation> {
        if (!on) return emptyMap()
        val out = HashMap<String, MessageTranslation>()
        for (m in MessageReading.toRead(t).takeLast(MessageReading.MAX_PER_THREAD)) {
            if (m.text.isBlank() || MessageLanguage.of(m.text, langId) != MessageLanguage.OTHER) continue
            translateOne(m.text, MessageLanguage.OTHER, lang)?.let { out[m.id] = it }
        }
        return out
    }

    /**
     * [text] from [from] ("fr", "en", another, or not sure) into [to]: between French and English the engines as
     * TranslatePolicy orders them (Robot's model, the fast engine standing in), checked by MtGuard; from another language
     * Robot's model alone, asked to name it. Null when nothing usable came back.
     */
    private suspend fun translateOne(text: String, from: String?, to: Lang): MessageTranslation? {
        val target = MessageLanguage.code(to)
        val t0 = System.currentTimeMillis()
        if (from != null && from in MessageLanguage.YOURS && from != target) {
            val r = FastTranslation.borrow(ctx, LangPair.FR_EN) { fast ->
                val backend = BrainKeeper.state.value.backend ?: VoiceHub.settings.brainModelChoice.backend
                val model = GemmaTranslator(BrainOneShots, Priority.INTERPRETER, TranslatePolicy.budget(TranslateUse.INTERPRETER, backend, fast != null))
                val (lead, other) = TranslatePolicy.order(backend, model, fast)
                LineTranslator(langId, System::currentTimeMillis).firstThen(lead, other, text, from, target)
            }
            VoiceLog.add(VoiceEvent.MSG_TRANSLATE, LangCode.of(target).id, r.engine?.id ?: 0, r.ms.toInt())
            return r.text?.let { MessageTranslation(it, langName(from, to)) }
        }
        val out = oneShot(OneShotKind.TRANSLATE, Priority.INTERPRETER, MessagePrompts.translateAny(to), text, GemmaTranslator.maxChunks(text) + 8)
        val tr = out?.let(MessagePrompts::parseAny)
        VoiceLog.add(VoiceEvent.MSG_TRANSLATE, LangCode.of(target).id, if (tr != null) app.heyrobot.core.MtEngine.GEMMA.id else 0,
            (System.currentTimeMillis() - t0).toInt())
        return tr
    }

    private fun langName(code: String, inLang: Lang): String? = when (code) {
        "fr" -> MessageStrings.french().render(langs(inLang))
        "en" -> MessageStrings.english().render(langs(inLang))
        else -> null
    }

    // ------------------------------------------------------------------ replies

    /** The reply card waiting (one at a time), and its 3 seconds. */
    private var card: Pending? = null
    private var window: Job? = null
    /** fix-car-stay-f: the panel hid for an app while [window] ran: onHide's work waits for its end ([afterWindow]); fix-car-132: core ReplyHold. */
    private val hold = app.heyrobot.core.messages.ReplyHold()

    /**
     * A reply on its card. [text]: your words (or Robot's draft, [source]); [translation]: them in [toLang], sent when
     * [translate] is ticked; [plan]: core ReplyPlanner's, made again whenever any of these change.
     */
    private class Pending(
        val replyId: String,
        val lang: Lang,
        var thread: MessageThread,
        var text: String,
        var source: ReplySource,
        var inLang: Lang? = null,
        var choices: List<MessageThread> = emptyList(),
    ) {
        var person: Person? = null
        var translation: String? = null
        var toLang: Lang? = null
        // fix-car-stay-f: its 3 seconds began in a headset or car session.
        var inSession = false
        var translate = false
        var always = false
        var plan: ReplyPlan.Send? = null
        /** Robot took the newest conversation for a "reply …" that named none, with none read here: never sent without a tap or a yes. */
        var guessed = false
        /** The name "reply to …" said (fix-sec-14-f): the card is sure only if it names this conversation by its address. */
        var named: String? = null
        /** [line] quotes a message ("Mom wrote again: «…»"): it goes with the rest of the message's words ([dropText]). */
        var lineHasMessage = false
        /**
         * Its 3 seconds were stopped, or it waits again after a send found newer messages: a card from then on, whatever
         * "without a card" says (core ReplyPlanner.stopped), so only a tap, or a yes where cards take one, sends it.
         */
        var stopped = false
        /** fix-car-long-card-b: the words Robot read out on this card ([speakCard]), cleared when its voice is cut off. */
        var readOut: String? = null
        /** fix-sec-14-f-b: whom that read-out named (core ReplyWho.line): a spoken yes counts only while the card still does. */
        var readFor: WhoLine? = null
        var state = ReplyCardState.WAITING
        var line: String? = null

        val sendText: String get() = if (translate && translation != null) translation!! else text
        val sendSource: ReplySource get() = if (translate && translation != null) ReplySource.TRANSLATION else source
    }

    private suspend fun reply(replyId: String, cmd: MessageCommand.Reply, all: List<MessageThread>, f: MessagesFile, locked: Boolean) {
        val lang = replyLang(cmd.lang)
        var to = cmd.to
        var words = cmd.words
        if (cmd.split && to != null) {
            val (n, w) = MessagesRouter.split(to, MessagePeople.splitNames(people))
            to = n
            words = w.ifBlank { null }
        }
        val found = when {
            to != null -> MessagePeople.find(to, all, people, gateway)
            // The conversation read last, never another one in its place: gone from the shade meanwhile, its card finds out on
            // Send and offers the chat instead.
            lastRead != null -> all.filter { it.key == lastRead }.ifEmpty { listOfNotNull(lastThread?.takeIf { it.key == lastRead }) }
            else -> listOfNotNull(all.firstOrNull { it.incoming.any { m -> !m.historic } })
        }
        if (found.isEmpty()) {
            return say(replyId, if (to != null) MessageStrings.noMessageTo("name" to to) else MessageReader.nothingText(), lang)
        }
        card?.let { old -> if (old.state == ReplyCardState.WAITING || old.state == ReplyCardState.PICK) cancel(old, quiet = true) }
        val p = Pending(replyId, lang, found.first(), words?.let(ReplyText::of).orEmpty(), if (words == null) ReplySource.MODEL_DRAFT else ReplySource.DICTATED,
            cmd.inLang, if (found.size > 1) found else emptyList())
        p.guessed = to == null && lastRead == null
        p.named = to
        card = p
        kept[replyId] = MessageReading.replyKeptText(ReplyKept.CARD, p.thread.name, p.thread.app).render(langs(lang))
        if (p.choices.isNotEmpty()) {
            p.state = ReplyCardState.PICK
            p.line = MessageStrings.severalFit().render(langs(lang))
            PanelController.messagesReply(replyId, MessageStrings.replyToWhom().render(langs(lang)))
            PanelController.messagesCard(replyId, view(p))
            speak(listOf(spoken(MessageStrings.severalFit(), lang)))
            return
        }
        prepare(p, f, locked, first = true)
    }

    /** Words (or a draft), the translation, the plan, then the card: shown, said, and listened for or timed as the plan says. */
    private suspend fun prepare(p: Pending, f: MessagesFile, locked: Boolean, first: Boolean) {
        val lang = p.lang
        val t = p.thread
        p.person = MessagePeople.personOf(t, people, gateway)
        val theirs = Lang.ofId(MessageLanguage.ofThread(t, langId))
        if (p.text.isEmpty()) {
            // "Answer her for me": a draft by Robot's model, from the chat's last messages only (no memory, no tools); a tap sends it.
            taint = taint.with(t, gateway)
            val draft = oneShot(OneShotKind.SUMMARY_MAP, Priority.INTERPRETER, MessagePrompts.draft(theirs ?: lang), MessagePrompts.draftInput(t, ZoneId.systemDefault()), 160)
                ?.let(MtGuard::clean)?.take(ReplyPlanner.MAX_CHARS)
            if (draft.isNullOrBlank()) {
                card = null
                return say(p.replyId, MessageStrings.draftFailed(), lang)
            }
            p.text = draft
            p.source = ReplySource.MODEL_DRAFT
        }
        // "Reply in French: …", or her messages are in the other of your languages: the card offers them translated.
        val words = Lang.ofId(MessageLanguage.of(p.text, langId)) ?: lang
        val target = p.inLang ?: theirs?.takeIf { f.settings.offerTheirLanguage && it != words && p.source == ReplySource.DICTATED }
        if (target != null && target != words) {
            p.toLang = target
            p.translation = translateOne(p.text, MessageLanguage.code(words), target)?.text
            val remembered = p.person?.id?.let { f.replyLang[it] }
            p.translate = p.translation != null && (p.inLang != null || remembered == target)
            p.always = remembered == target
        }
        if (!plan(p, f, locked)) return
        val plan = p.plan!!
        if (first) PanelController.messagesReply(p.replyId, said(p))
        lastRead = t.key
        lastThread = t
        when (plan.confirm) {
            app.heyrobot.core.messages.Confirm.STOP_WINDOW -> startWindow(p)
            else -> {
                p.state = ReplyCardState.WAITING
                p.line = waitingLine(p)
                update(p)
                speakCard(p)
                if (plan.voiceYesCounts && PanelController.state.value.speak && VoiceHub.settings.voiceCards) PanelController.messagesListen(now = false)
            }
        }
    }

    /** core ReplyPlanner's plan for the card as it is; false (and the reason said) when it can't be sent this way. */
    private suspend fun plan(p: Pending, f: MessagesFile = MessagesStore.current(ctx), locked: Boolean = Assistant.locked(ctx)): Boolean {
        val lang = p.lang
        // Only to the person's own address: a name the sender chose never sends without a card (core MessagePeople).
        val noCard = MessagePeople.withoutCard(p.thread, people, f.noCard, gateway)
        when (val r = ReplyPlanner.plan(p.thread, p.sendText, p.sendSource, app.heyrobot.core.lock.SomeoneElseLock.messages(f.settings, app.heyrobot.lock.PhoneLockNow.someoneElse(ctx)), locked, noCard, sure = sure(p))) {
            is ReplyPlan.Send -> { p.plan = if (p.stopped) ReplyPlanner.stopped(r, f.settings) else r; return true }
            is ReplyPlan.HandOff -> {
                // "Open the chat; I press Send", or no reply action: the chat opens with your words. Nothing is sent by Robot.
                p.plan = null
                if (p.state != ReplyCardState.OPENED) PanelController.messagesReply(p.replyId, said(p))
                openChat(p)
                return false
            }
            is ReplyPlan.Refused -> {
                card = null
                say(p.replyId, when (r.why) {
                    RefuseWhy.OFF -> MessageAccess.offText()
                    RefuseWhy.EMPTY -> MessageStrings.replyEmpty()
                    RefuseWhy.TOO_LONG -> MessageStrings.replyTooLong("max" to ReplyPlanner.MAX_CHARS)
                    RefuseWhy.LOCKED -> MessageAccess.unlockFirstText()
                    RefuseWhy.AUTH_REQUIRED -> MessageStrings.authRequired()
                }, lang)
                return false
            }
        }
    }

    /** Not guessed, and a name said means this conversation by its address (core MessagePeople.sure): else a card, never the 3 seconds. */
    private fun sure(p: Pending): Boolean = cardWho(p).sure

    /** Who the card goes to as People and the conversation are now (core ReplyWho): asked again at each use. */
    private fun cardWho(p: Pending): CardWho = ReplyWho.of(p.named, p.guessed, p.thread, people, gateway)

    /** Who a card matched by a name alone goes to: the sender's number or address, or "not in People"; null when [sure]. */
    private fun who(p: Pending): Any? = cardWho(p).who

    /** The card's headline: "Reply to **Mom** · Cheogram". */
    private fun headline(p: Pending): String = ReplyWho.headline(cardWho(p), langs(p.lang))

    /** The answer above the card: "Reply to Mom · Cheogram." */
    private fun said(p: Pending): String = ReplyWho.said(cardWho(p), langs(p.lang))

    private fun waitingLine(p: Pending): String {
        val yes = p.plan?.voiceYesCounts == true && VoiceHub.settings.voiceCards
        return when {
            p.source == ReplySource.MODEL_DRAFT -> MessageStrings.drafted("send" to send)
            yes -> MessageStrings.tapOrYes("send" to send)
            else -> MessageStrings.tapSend("send" to send)
        }.render(langs(p.lang))
    }

    private fun view(p: Pending): ReplyCardView {
        val l = langs(p.lang)
        val toLangName = p.toLang?.let { (if (it == Lang.FR) MessageStrings.french() else MessageStrings.english()) }
        return ReplyCardView(
            headline = if (p.state == ReplyCardState.PICK) MessageStrings.replyToWhom().render(l) else headline(p),
            state = p.state,
            line = p.line,
            text = p.text,
            translation = p.translation,
            translateLabel = toLangName?.let { MessageStrings.sendIn("lang" to it).render(l) },
            translate = p.translate,
            alwaysLabel = p.person?.let { MessageStrings.alwaysFor("name" to MessagePeople.callName(it)).render(l) },
            always = p.always,
            notes = p.plan?.notes.orEmpty().mapNotNull { ReplyPlanner.noteText(it)?.render(l) },
            choices = p.choices.map { "${it.name} · ${it.app.titleText.render(l)}" },
            openChat = chatIntent(p.thread, p.sendText) != null,
        )
    }

    private fun update(p: Pending) {
        hold.card(p.replyId, p.state)
        PanelController.messagesCard(p.replyId, view(p))
    }

    /** The card read aloud: who, your words in their own language's voice, and how to send it. */
    private fun speakCard(p: Pending) {
        val lang = p.lang
        // fix-car-133: a car quiet turn on a screen that isn't trusted, in a session or not: the tap line only (PanelCardVoice.carWaiting).
        if (CarModeController.quietTurn && !CarModeController.trusted) return run { p.readOut = null; speak(listOf(spoken(TurnStrings.carTap(), lang))) }
        // fix-car-133: words a voice can't say (emoji only) aren't heard, so their yes takes a tap: no "Send it?".
        val yes = p.plan?.voiceYesCounts == true && VoiceHub.settings.voiceCards && SpeechText.heardWhole(p.sendText)
        val w = cardWho(p)
        val head = ReplyWho.head(w)
        val tail = if (yes) MessageStrings.sendIt() else MessageStrings.tapSend("send" to send)
        val words = p.sendText
        p.readOut = if (speak(listOf(spoken(head, lang), Spoken(words, MessageLanguage.frenchLine(langId)(words)), spoken(tail, lang)))) words else null
        p.readFor = p.readOut?.let { ReplyWho.line(w, langs(lang)) }
        // A draft is Robot's model's words from the chat's messages: heard back, it is theirs too.
        if (p.sendSource == ReplySource.MODEL_DRAFT) saidAloud(p.sendText)
    }

    /** "Send my replies to Mom without a card": said, then 3 seconds to stop it (a word, the Stop button, closing the panel). */
    private fun startWindow(p: Pending) {
        val lang = p.lang
        p.state = ReplyCardState.STOP_WINDOW
        p.inSession = app.heyrobot.assistant.handsfree.PanelHandsFree.active
        p.line = MessageStrings.sendingIn("stop" to UiLabel(UiStrings.stop)).render(langs(lang))
        update(p)
        speak(listOf(spoken(MessageStrings.sendingTo("name" to p.thread.name), lang),
            Spoken(p.sendText, MessageLanguage.frenchLine(langId)(p.sendText))))
        window?.cancel()
        window = scope.launch {
            try {
                // A read-out too long to wait for leaves no microphone for "stop": the reply waits for Send.
                if (windowWait { app.heyrobot.core.messages.ReplyWindow.afterReadOut(VoiceHub.tts.isSpeaking, it) } == app.heyrobot.core.messages.WindowStep.STOP) {
                    if (card === p) stopWindow(CardEnd.STOPPED)
                    return@launch
                }
                if (PanelController.state.value.speak) PanelController.messagesListen(now = true)
                delay(ReplyPlanner.STOP_WINDOW_MS)
                // You began saying something ("stop"): wait for its words, even before any is on screen.
                val end = windowWait { waited ->
                    val phase = PanelController.state.value.phase
                    app.heyrobot.core.messages.ReplyWindow.afterThreeSeconds(phase == Phase.TRANSCRIBING, phase == Phase.LISTENING, VoiceHub.stt.hearing, waited)
                }
                if (card === p && p.state == ReplyCardState.STOP_WINDOW) {
                    if (end == app.heyrobot.core.messages.WindowStep.STOP) stopWindow(CardEnd.STOPPED) else fire(p, CardEnd.NO_CARD)
                }
            } finally { afterWindow() }
        }
    }

    private suspend fun windowWait(step: (Long) -> app.heyrobot.core.messages.WindowStep): app.heyrobot.core.messages.WindowStep {
        val t0 = System.currentTimeMillis()
        while (true) {
            val s = step(System.currentTimeMillis() - t0)
            if (s != app.heyrobot.core.messages.WindowStep.WAIT) return s
            delay(100)
        }
    }

    /**
     * A reply in its 3 seconds becomes a card that waits for Send ([why]: the stop, or the panel closing): planned again as
     * a card ([Pending.stopped]), so a later yes or ok, perhaps to another question, doesn't send it.
     */
    private fun stopWindow(why: CardEnd, aloud: Boolean = false) {
        val p = card ?: return
        if (p.state != ReplyCardState.STOP_WINDOW) return
        window?.cancel()
        window = null
        p.stopped = true
        p.plan = p.plan?.let { ReplyPlanner.stopped(it, MessagesStore.current(ctx).settings) }
        p.state = ReplyCardState.WAITING
        p.line = MessageStrings.stoppedNothingSent("send" to send).render(langs(p.lang))
        update(p)
        VoiceLog.add(VoiceEvent.MSG_REPLY_CARD, why, if (p.translate) 1 else 0, if (p.thread.isGroup) 1 else 0)
        // fix-car-stay-d: a stop said out loud is answered out loud, so a driver knows nothing went.
        if (aloud) speak(listOf(spoken(MessageStrings.stoppedSaid(), p.lang)))
    }

    private fun cancel(p: Pending, quiet: Boolean = false) {
        window?.cancel()
        p.state = ReplyCardState.CANCELLED
        p.line = MessageStrings.cancelledNothingSent().render(langs(p.lang))
        update(p)
        if (card === p) card = null
        VoiceLog.add(VoiceEvent.MSG_REPLY_CARD, CardEnd.CANCELLED, if (p.translate) 1 else 0, if (p.thread.isGroup) 1 else 0)
        if (!quiet) PanelController.messagesKept(p.replyId, MessageReading.replyKeptText(ReplyKept.CANCELLED, p.thread.name, p.thread.app).render(langs(p.lang)))
    }

    /** Sends the card's reply through the main process, which reads the notification again first (core ReplySend). */
    private suspend fun fire(p: Pending, how: CardEnd) {
        val plan = p.plan ?: return
        // Once per card: a tap and a spoken yes (or two taps) both launched before it left send it once (this runs on the
        // main thread up to the bridge, so the first one here marks it SENDING before any other can look).
        if (p.state != ReplyCardState.WAITING && p.state != ReplyCardState.STOP_WINDOW) return
        // fix-car-stay-g: sent by a tap or a spoken yes in a session, its result after the headset went names no one aloud.
        p.inSession = p.inSession || app.heyrobot.assistant.handsfree.PanelHandsFree.active
        val lang = p.lang
        val name = p.thread.name
        p.state = ReplyCardState.SENDING
        p.line = MessageStrings.sending().render(langs(lang))
        update(p)
        val a = link().reply(ReplyRequest(p.thread.key, plan.text, plan.newestSeen)) ?: run {
            // No answer from the main process: it may have gone. Never sent again by itself.
            failed(p, MessageStrings.unknownSent())
            return
        }
        when (a.outcome) {
            ReplyOutcome.SENT -> {
                p.state = ReplyCardState.SENT
                p.line = MessageStrings.sentIn("appName" to p.thread.app.titleText).render(langs(lang))
                update(p)
                speak(listOf(spoken(MessageStrings.sentShort(), lang)))
                VoiceLog.add(VoiceEvent.MSG_REPLY_CARD, how, if (p.translate) 1 else 0, if (p.thread.isGroup) 1 else 0)
                PanelController.messagesKept(p.replyId, MessageReading.replyKeptText(ReplyKept.SENT, name, p.thread.app).render(langs(lang)))
                if (card === p) card = null
            }
            ReplyOutcome.NEW_MESSAGES -> {
                val fresh = a.thread?.let { MessagePeople.named(it, people, gateway) } ?: p.thread
                val seen = plan.newestSeen ?: Long.MIN_VALUE
                val newest = fresh.incoming.filter { !it.historic && it.time > seen }.lastOrNull()
                p.thread = fresh
                taint = taint.with(fresh, gateway)
                // It waits for Send now: a card, even when it was going without one.
                p.stopped = true
                if (!plan(p)) return
                p.state = ReplyCardState.WAITING
                val said = newest?.let { MessageReading.line(it, fresh, lang) } ?: ""
                p.line = MessageStrings.wroteAgainLine("name" to name, "said" to said).render(langs(lang))
                p.lineHasMessage = true
                update(p)
                if (aloud(p)) speak(listOf(spoken(MessageStrings.wroteAgain("name" to name), lang),
                    Spoken(said, MessageLanguage.frenchLine(langId)(said)), spoken(MessageStrings.tapSendAnyway("send" to send), lang))) else notSentNoName(p)
                if (aloud(p)) saidAloud(said)
            }
            ReplyOutcome.GONE, ReplyOutcome.CANCELED_PI, ReplyOutcome.CHANGED -> {
                if (a.outcome == ReplyOutcome.CHANGED) VoiceLog.add(VoiceEvent.MSG_GUARD, GuardCode.RECIPIENT_MISMATCH)
                p.state = ReplyCardState.GONE
                p.line = MessageStrings.goneOpenChat("name" to name).render(langs(lang))
                update(p)
                if (aloud(p)) speak(listOf(spoken(MessageStrings.goneOpenChat("name" to name), lang))) else notSentNoName(p)
            }
            ReplyOutcome.LOCKED, ReplyOutcome.AUTH_REQUIRED -> {
                p.state = ReplyCardState.WAITING
                p.line = MessageStrings.unlockThenSend("send" to send).render(langs(lang))
                update(p)
                // fix-car-132: behind an app you opened, said and shown as a notice: nobody sees the card waiting.
                if (hold.away) {
                    notice(p, MessageStrings.unlockThenSend("send" to send).render(langs(lang)))
                    speak(listOf(spoken(MessageStrings.unlockThenSend("send" to send), lang)))
                }
            }
            ReplyOutcome.OPEN_CHAT -> openChat(p)
            ReplyOutcome.OFF -> {
                p.state = ReplyCardState.CANCELLED
                p.line = MessageAccess.offText().render(langs(lang))
                update(p)
            }
            ReplyOutcome.FAILED -> failed(p, MessageStrings.notSentOpenChat())
        }
    }

    /** fix-car-stay-c: a reply that didn't go (or may not have) says so on its card, on the car screen and out loud. */
    private fun failed(p: Pending, why: Phrase) {
        p.state = ReplyCardState.FAILED
        val line = why.render(langs(p.lang))
        p.line = line
        update(p)
        notice(p, line)
        speak(listOf(spoken(why, p.lang)))
    }

    /**
     * fix-car-stay-f: a reply whose 3 seconds began in a headset or car session that has ended since (the headset went): a
     * result that names someone or holds a message shows on its card and the car screen only; "Sent" and a failure are said.
     * fix-car-134: so does one on a car quiet turn with a screen that isn't trusted, session or not (PanelHandsFree.allow lets
     * every line through with no session): "wrote again" and "gone" fall back to notSentNoName.
     */
    private fun aloud(p: Pending): Boolean = hold.aloud(p.inSession, app.heyrobot.assistant.handsfree.PanelHandsFree.active) && !(CarModeController.quietTurn && !CarModeController.trusted)

    /** fix-car-132: a notice made behind an app a tap opened is shown again when the panel opens (its show clears the last one); fix-car-133: while its card stays so. */
    private fun notice(p: Pending, text: String) {
        PanelController.notify(text)
        hold.notice(p.replyId, p.state, text)
    }

    /** fix-car-stay-g: the headset gone, a reply that didn't go says so, aloud and as a notice, naming no one. */
    private fun notSentNoName(p: Pending) {
        notice(p, MessageStrings.notSentOpenChat().render(langs(p.lang)))
        speak(listOf(spoken(MessageStrings.notSentOpenChat(), p.lang)))
    }

    /** The app's chat with your words as a draft: Cheogram's own chat by its shortcut; another app gets them shared. */
    private fun chatIntent(t: MessageThread, text: String): Intent? {
        if (t.app == MessageApp.CHEOGRAM) {
            val pkg = HandOffApps.cheogram(ctx) ?: return null
            return ChatLinks.cheogram(t.conversationId)?.let { (account, jid) -> CheogramIntents.chat(pkg, jid, account, text) } ?: CheogramIntents.share(pkg, text)
        }
        val pkg = t.app.packages.firstOrNull { HandOffApps.installed(ctx, it) } ?: return null
        return Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** "Open chat" (or "How replies go: Open the chat; I press Send"): nothing is sent until you press Send there. */
    private fun openChat(p: Pending) {
        val lang = p.lang
        window?.cancel()
        if (Assistant.locked(ctx)) {
            p.line = MessageStrings.unlockThenOpen("open" to UiLabel(MessageStrings.openChatButton)).render(langs(lang))
            if (p.state != ReplyCardState.GONE && p.state != ReplyCardState.FAILED) p.state = ReplyCardState.WAITING
            return update(p)
        }
        val i = chatIntent(p.thread, p.sendText)
        if (i == null || !PanelController.messagesLaunch(i)) {
            p.state = ReplyCardState.FAILED
            p.line = MessageStrings.chatDidntOpen("appName" to p.thread.app.titleText).render(langs(lang))
            return update(p)
        }
        p.state = ReplyCardState.OPENED
        p.line = MessageStrings.draftOpened("send" to send).render(langs(lang))
        update(p)
        VoiceLog.add(VoiceEvent.MSG_REPLY, MsgAppCode.of(p.thread.app).id, ReplyRouteCode.HAND_OFF.id, app.heyrobot.core.messages.ReplyEnd.OPENED.id)
        VoiceLog.add(VoiceEvent.MSG_REPLY_CARD, CardEnd.OPEN_CHAT, if (p.translate) 1 else 0, if (p.thread.isGroup) 1 else 0)
        PanelController.messagesKept(p.replyId, MessageReading.replyKeptText(ReplyKept.OPENED, p.thread.name, p.thread.app).render(langs(lang)))
        if (card === p) card = null
    }

    /** A tap on the card under [replyId]. Only the card waiting answers; an old one does nothing. */
    fun onCard(replyId: String, op: ReplyOp) {
        val p = card?.takeIf { it.replyId == replyId } ?: return
        touch()
        when (op) {
            ReplyOp.Send -> if (p.state == ReplyCardState.WAITING) scope.launch { fire(p, CardEnd.TAP) }
            ReplyOp.Cancel -> cancel(p)
            ReplyOp.OpenChat -> openChat(p)
            ReplyOp.Stop -> stopWindow(CardEnd.STOPPED)
            is ReplyOp.Edit -> if (p.state == ReplyCardState.WAITING) scope.launch {
                p.text = op.text.trim()
                // Typed by you: your words. A translation shown was of the old words: offered again.
                p.source = ReplySource.DICTATED
                p.translation = null
                p.translate = false
                p.toLang = null
                prepare(p, MessagesStore.current(ctx), Assistant.locked(ctx), first = false)
            }
            is ReplyOp.Translate -> if (p.state == ReplyCardState.WAITING) scope.launch {
                p.translate = op.on && p.translation != null
                if (plan(p)) { p.line = waitingLine(p); update(p) }
            }
            is ReplyOp.Always -> {
                p.always = op.on
                update(p)
                val id = p.person?.id ?: return
                scope.launch { link().replyLang(id, if (op.on) p.toLang else null) }
            }
            is ReplyOp.Pick -> if (p.state == ReplyCardState.PICK) {
                val t = p.choices.getOrNull(op.index) ?: return
                p.thread = t
                p.choices = emptyList()
                p.state = ReplyCardState.WAITING
                scope.launch { prepare(p, MessagesStore.current(ctx), Assistant.locked(ctx), first = false) }
            }
        }
    }

    /**
     * A spoken or typed answer while a reply card waits: "no" cancels it; "yes" sends it only where the card allows a
     * spoken yes ("Answer reply cards by voice", 1:1, your own words), otherwise Robot says to tap Send; in its 3 seconds,
     * anything but a yes stops it. False: not an answer (the question goes on as usual).
     */
    fun answerCard(q: String, fromVoice: Boolean): Boolean {
        sync()
        val p = card ?: return false
        val wakes = VoiceHub.settings.wakeTexts
        if (p.state == ReplyCardState.STOP_WINDOW) {
            // Anything said in its 3 seconds but a yes stops it (core ReplyWindow): "no, no, don't send it" as well as "stop".
            return when (app.heyrobot.core.messages.ReplyWindow.answer(q, wakes)) {
                app.heyrobot.core.messages.WindowAnswer.YES -> true
                app.heyrobot.core.messages.WindowAnswer.STOP -> { stopWindow(CardEnd.STOPPED, aloud = true); true }
                app.heyrobot.core.messages.WindowAnswer.OTHER -> { stopWindow(CardEnd.STOPPED, aloud = true); false }
            }
        }
        if (p.state != ReplyCardState.WAITING || p.plan == null) return false
        // Only while the card is the last thing Robot asked about: a yes or a no after a later question (an offer under a
        // later reply, an announcement's "Read it?", "Want more?") is that question's. The card's Send still works.
        if (!lastAsked(p)) return false
        val kind = CardAnswer.of(q, wakes) ?: return false
        if (kind == CardAnswer.Kind.NO) {
            cancel(p)
            return true
        }
        val yesCounts = p.plan!!.voiceYesCounts && (!fromVoice || VoiceHub.settings.voiceCards)
        if (!yesCounts) {
            val words = MessageStrings.tapSendOnCard("send" to send)
            PanelController.notify(words.render(langs(p.lang)))
            speak(listOf(spoken(words, p.lang)))
            return true
        }
        // fix-sec-14-f(-b): a spoken yes counts only for whom the line read in full named, checked again now (core ReplyWho).
        if (fromVoice && !ReplyWho.voiceYes(cardWho(p), langs(p.lang), p.readFor.takeIf { p.readOut != null })) {
            val words = MessageStrings.tapSendOnCard("send" to send)
            PanelController.notify(words.render(langs(p.lang)))
            speak(listOf(spoken(words, p.lang)))
            return true
        }
        // fix-car-long-card-b: with the car screen up and no panel, a voice yes sends only words Robot read out in full
        // (CarCardVoice.replyYes): Speak replies off, cut off, changed since, untrusted or over about a minute aloud take a tap.
        if (fromVoice && app.heyrobot.assistant.car.CarModeController.quietTurn &&
            !app.heyrobot.assistant.car.CarCardVoice.replyYes(app.heyrobot.assistant.car.CarModeController.trusted, p.readOut, p.sendText)) {
            val words = app.heyrobot.core.i18n.TurnStrings.carTap()
            PanelController.notify(words.render(langs(p.lang)))
            speak(listOf(spoken(words, p.lang)))
            return true
        }
        // A yes heard within 3 seconds of Robot saying a message's words may be Robot's own voice: only after that (a tap always works).
        if (fromVoice && !MessageQuarantine.voiceYesNow(heard(System.currentTimeMillis()), System.currentTimeMillis())) {
            val words = MessageQuarantine.sayYesAgainText()
            PanelController.notify(words.render(langs(p.lang)))
            speak(listOf(spoken(words, p.lang)))
            if (PanelController.state.value.speak) PanelController.messagesListen(now = false)
            return true
        }
        scope.launch { fire(p, if (fromVoice) CardEnd.VOICE_YES else CardEnd.TAP) }
        return true
    }

    /**
     * [p] is the panel's newest question: its reply is the conversation's last, and no hands-free question came since (an
     * announcement waiting for its answer, or PanelHandsFree's own: the private question, "Want more?", a call's).
     */
    private fun lastAsked(p: Pending): Boolean =
        PanelController.state.value.turns.lastOrNull { it.role == app.heyrobot.core.TurnRole.ASSISTANT }?.id == p.replyId &&
            !app.heyrobot.assistant.handsfree.HandsFreeMessages.waiting && !app.heyrobot.assistant.handsfree.PanelHandsFree.asking

    /**
     * fix-covered-partial-b M1: car mode's Yes on reply [replyId] was refused for another app's window. Its line follows
     * [answerCard]'s own spoken-yes gate with the car screen up (the plan's voiceYesCounts, "Answer cards by voice",
     * CarCardVoice.replyYes); [hears]: a listen follows the line.
     */
    fun coveredVoice(replyId: String, hears: Boolean): app.heyrobot.assistant.car.CoveredLine {
        sync()
        val p = card?.takeIf { it.replyId == replyId && it.state == ReplyCardState.WAITING }
        return app.heyrobot.assistant.car.CoveredLine.reply(hears, app.heyrobot.assistant.car.CarModeController.trusted,
            VoiceHub.settings.voiceCards, p?.plan?.voiceYesCounts == true, p?.readOut, p?.sendText ?: "")
    }

    // ------------------------------------------------------------------ saying

    /** A reply in Robot's own words (no message in it), in [lang] (its screens named in the menus' language). */
    private fun say(replyId: String, text: Phrase, lang: Lang) {
        PanelController.messagesReply(replyId, text.render(langs(lang)))
        speak(listOf(spoken(text, lang)))
    }

    /**
     * Each piece in its voice (Kokoro's French voice for French), when replies are spoken. 0.8: in a headset or car session
     * each piece passes OutputGuard first as personal (PanelHandsFree.allow: private headphones only, the car's two
     * sentences), unless [guarded] says the caller already asked it (HandsFreeMessages).
     */
    /** True when every piece with words was said (Speak replies on, none held back by the hands-free guard). */
    private fun speak(pieces: List<Spoken>, guarded: Boolean = false): Boolean {
        if (!PanelController.state.value.speak) return false
        VoiceHub.tts.prewarm()
        val frVoice = MessageVoices.french(VoiceHub.settings.voiceChoice)
        var all = true
        for (p in pieces) {
            val clean = SpeechText.clean(p.text)
            // fix-car-132: words that clean to nothing (emoji only) weren't heard, so a voice yes can't send them.
            if (clean.isEmpty()) { if (!SpeechText.heardWhole(p.text)) all = false; continue }
            if (!guarded && !app.heyrobot.assistant.handsfree.PanelHandsFree.allow(clean) { true }) { all = false; continue }
            if (p.french && frVoice != null) VoiceHub.tts.speakOther(clean, frVoice.first, frVoice.second) else VoiceHub.tts.speak(clean)
        }
        return all
    }

    /** VoiceHub.stopVoice while Robot talks: a reply card's read-out under way is cut off, so not read out in full. */
    internal fun voiceStopped() {
        card?.readOut = null
    }

    // ------------------------------------------------------------------ 0.8: headset and car (assistant/handsfree HandsFreeMessages)

    /**
     * [t], announced in the headset or the car, read after your yes (or at once, as Settings › Headset or Car mode say):
     * read as "read my messages" reads a conversation, with its translations, and handled the same way: History keeps
     * [replyId]'s placeholder (null: read at once, before any turn), the conversation is the one "reply …" means, it carries
     * the quarantine, what is said counts for the echo check, Robot marks it read (RAM) and "After Robot reads" applies.
     * The caller speaks [ReadPage.spoken] once OutputGuard allows it ([speakHandsFree]).
     */
    internal suspend fun handsFreeRead(replyId: String?, t: MessageThread, lang: Lang, locked: Boolean): ReadPage {
        sync()
        touch()
        val s = MessagesStore.current(ctx).settings
        val page = MessageReader.thread(t, lang, more = false, translations = others(t, lang, s.translate), french = MessageLanguage.frenchLine(langId), langs = langs(lang))
        replyId?.let { kept[it] = page.kept }
        lastRead = t.key
        lastThread = t
        reading = false
        taint = taint.with(t, gateway)
        saidAloud(page.heard.joinToString(" "))
        VoiceLog.add(VoiceEvent.MSG_READ, MsgAppCode.of(t.app).id, page.ids.size, if (locked) 1 else 0)
        link().markReadByRobot(page.ids)
        when (s.afterReading) {
            AfterReading.LEAVE -> {}
            AfterReading.CLEAR -> link().clear(t.key)
            AfterReading.MARK_READ -> link().markRead(t.key)
        }
        return page
    }

    /**
     * A reply the car didn't read back and send by voice (core CarMessages.startReply), or one the Reply action didn't
     * take: 0.7's own reply to [t], the conversation the car announced or read, with exactly your [words] ("": a draft, as
     * a "reply" without words): its card, its tap, its chat or its refusal, by its own rules, as outside the car.
     */
    internal suspend fun handsFreeOnScreen(replyId: String, t: MessageThread, words: String, lang: Lang) {
        sync()
        lastRead = t.key
        lastThread = t
        run(replyId, Routed.Command(MessageCommand.Reply(null, words, lang)))
    }

    /** A messages phrase the hands-free router heard after 0.7's router let it go ("any messages?"), run as 0.7's own command. */
    internal suspend fun handsFreeCommand(replyId: String, cmd: MessageCommand) = run(replyId, Routed.Command(cmd))

    /** [pieces] in their voices, already allowed by OutputGuard (HandsFreeMessages). */
    internal fun speakHandsFree(pieces: List<Spoken>) = speak(pieces, guarded = true)

    /** A spoken yes counts now: Robot said none of a message's words in the last 3 seconds (core MessageQuarantine). */
    internal fun voiceYesNow(): Boolean = System.currentTimeMillis().let { now -> MessageQuarantine.voiceYesNow(heard(now), now) }

    /** A reply the car read back and you confirmed, sent by the main process to the conversation's own Reply action. */
    internal suspend fun handsFreeReply(r: ReplyRequest): app.heyrobot.core.messages.ReplyAnswer? = link().reply(r)

    /** Your messages' words leave this process after this long without a question or a tap (and when the panel hides). */
    const val IDLE_DROP_MS = 120_000L

    /** A summary's or a draft's one-shot may wait for the model to load. */
    private const val ONE_SHOT_MS = 120_000L
    private const val SUMMARY_CHUNKS = 400
}
