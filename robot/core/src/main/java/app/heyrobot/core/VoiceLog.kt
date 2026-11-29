// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.feedback.Diagnostic
import app.heyrobot.core.feedback.FeedbackEntry
import app.heyrobot.core.feedback.FeedbackKind
import app.heyrobot.core.car.CallWay
import app.heyrobot.core.car.CarWhy
import app.heyrobot.core.car.NavKind
import app.heyrobot.core.car.ReplyEnd
import app.heyrobot.core.car.TrustEnd
import app.heyrobot.core.headset.AnnounceCode
import app.heyrobot.core.headset.ButtonAction
import app.heyrobot.core.headset.EndWhy
import app.heyrobot.core.headset.EntryKind
import app.heyrobot.core.headset.Gesture
import app.heyrobot.core.headset.MicRoute
import app.heyrobot.core.headset.RobotPhase
import app.heyrobot.core.headset.RouteFail
import app.heyrobot.core.output.AnswerCode
import app.heyrobot.core.output.CardVoiceCode
import app.heyrobot.core.output.HoldWhy
import app.heyrobot.core.output.SessionKind
import app.heyrobot.core.web.PageSumEnd
import app.heyrobot.core.web.PageSummaryRouter
import app.heyrobot.core.web.WebLogNumbers
import app.heyrobot.core.termux.TermuxExitBucket
import app.heyrobot.core.termux.TermuxFailure
import app.heyrobot.core.termux.TermuxRunKind
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

// Pure (java.io and a timer thread). The voice log (0.2.3): what the voice side did, as event codes and a few small
// numbers, so after "she didn't respond" a screenshot of Settings › Voice › Voice log shows
// where it broke (heard? woke? listened? understood? answered? spoke?). Never words, transcripts, audio or names: the
// recording API takes only the fixed enums below and Ints (VoiceLogTest checks its signatures), and the file holds
// only numbers. Kept in memory in the :voice process (the last [VoiceLog.CAPACITY] events) and mirrored to
// filesDir/robot/voice_log.txt (one writer: the :voice process), so it survives a restart; the main app reads it.
// The main process logs its few events (the recognizer repair) to a file of its own; the screen shows both.

/** A reason or kind stored as a stable small number (never renumber an entry: old files keep the old numbers). */
interface LogCode {
    val id: Int
    val title: String
}

/** Every event. [id] is what the file stores; a, b and c are small numbers whose meaning each entry states. */
enum class VoiceEvent(val id: Int) {
    /** a = phrase id, b = score in % (-1: sherpa-onnx 1.13.8 doesn't report one), c = [WakeAction]. */
    WAKE(1),
    /** a = [WakeDrop], b = phrase id, c = [EchoVoice] when Robot was saying the word herself (0: not recorded). */
    WAKE_IGNORED(2),
    /**
     * a = 1 if it stopped Robot's voice; b = 1 if Robot herself said a word like "stop" in the 3 s before (0.3.1: was it
     * her own voice?).
     */
    STOP_HEARD(3),
    /**
     * Robot's own reply said "stop" or a word like it just then (EchoGuard): a = [EchoVoice] that said it (0: not
     * recorded, before 0.3.1), b = ms after Robot started talking.
     */
    STOP_SUPPRESSED(4),
    /** a = [ListenWhy], b = [MicKind], c = [AecState]. */
    LISTEN_START(5),
    /** a = [ListenWhy]. */
    LISTEN_STOP(6),
    /** a = [ListenWhy] (what failed). */
    LISTEN_FAILED(7),
    /** The capture changed: a = [MicKind], b = [AecState], c = 1 with noise suppression. */
    CAPTURE(8),
    /** a = 1: another app took the microphone (Robot hears silence), 0: it is back. */
    MIC_SILENCED(9),
    /**
     * The wake-word model is ready: a = load ms (-1: it failed), b = ms it waited for another model's load first, c = 1
     * for the spotter used while Robot talks (0.3.1, loaded the first time she speaks).
     */
    KWS_READY(10),
    /** The wake word's speech gate heard speech: a = ms of it, b = how many such stretches this line stands for. */
    GATE_SPEECH(11),
    /** The question's voice detector: speech began, a = ms after listening started. */
    VAD_START(12),
    /** ... and ended, a = ms of speech. */
    VAD_END(13),
    /** a = pre-roll ms, b = 1 if the speech model was already loaded, c = 1 if it opened its own microphone. */
    STT_START(14),
    /** a = characters (never the words), b = audio ms, c = decode ms. */
    STT_DONE(15),
    /** Speech to text gave nothing: a = audio ms, b = 1 if speech was heard. */
    STT_EMPTY(16),
    /** Listening for the question ended other than by a pause: a = [SttEnd] (a cut-off question is still decoded). */
    STT_END(17),
    /** a = [ShowSource]. */
    SESSION_SHOWN(18),
    /** a = seconds it was shown. */
    SESSION_HIDDEN(19),
    /** The system didn't show the panel: a = [ShowSource]. */
    SHOW_FAILED(20),
    /** a = round (0: the question, 1+: after actions), b = 1 with a picture or the screen. */
    BRAIN_SENT(21),
    /** a = ms from the request to the first text. */
    BRAIN_FIRST(22),
    /** a = ms in all, b = [DoneCode], c = characters. */
    BRAIN_DONE(23),
    /** a = [BrainFail]. */
    BRAIN_FAILED(24),
    /** The model's process stopped. */
    BRAIN_DIED(25),
    /** a = [PlaybackCode], b = [MicKind] while speaking. */
    TTS_START(26),
    /** a = [TtsStop], b = ms spoken. */
    TTS_STOP(27),
    /** The panel opened but no question came: a = [NoQuestion]. */
    NO_QUESTION(28),
    /** A question was heard but no reply came: a = [NoReply]. */
    NO_REPLY(29),
    /** a = [Cue]. */
    CUE(30),
    /**
     * a = 1 silent run, 2 count run, 3 tricky-words run (0.3.1), 0 a normal run; b = detected (1/0), false detections
     * in a silent run, keywords counted in a count run, or detections of Robot's own words (set aside or not) in a
     * tricky-words run; c = ms from detection to silence (normal run).
     */
    BARGE_TEST(31),
    /** A volume key stopped Robot's voice: a = key code. */
    VOLUME_KEY(32),
    /** a = 1 screen on, 0 off. */
    SCREEN(33),
    /** Robot set voice_recognition_service to its recognizer (it keeps it the assistant at boot): a = [RepairWhen], b = 1 if it worked. */
    RECOGNIZER_SET(34),
    // CLAUDE_*: names kept from 0.3 (Send feedback's diagnostics print them); since 0.6.0 they log every helper.
    /** A request to a helper (0.3.0): a = request number in the turn (0: the question), b = [AnthropicModelCode] (0: other). */
    CLAUDE_SENT(35),
    /** a = ms from the request to the helper's first stream event. */
    CLAUDE_FIRST(36),
    /** a = ms in all, b = [HelperEnd], c = characters shown. */
    CLAUDE_DONE(37),
    /** a = [HelperFail]. */
    CLAUDE_FAILED(38),
    /**
     * The keyword spotter fired (0.3.1), logged before any check: a = phrase id (0: "stop"), b = [KwsSpotterCode] (which
     * spotter, and whether Robot was talking), c = [MicKind] × 10 + [AecState] of the capture. The next "stop", wake or
     * barge-in line says what came of it.
     */
    KWS_HIT(39),
    /** The wake phrases' keyword lines were rebuilt: a = phrases listened for, b = phrases the model can't spell, c = 1 without the spelling files. */
    KWS_SET(40),
    /** The keyword spotter can't take (part of) its keyword set: a = [KwsRefusal], b = wake lines concerned, c = 1 if "stop" was among them. */
    KWS_REFUSED(41),
    /**
     * One stretch of Robot talking, as the microphone heard it: a = ms the speech gate heard speech, b = mean mic level
     * in -dBFS (60: -60 dBFS), c = % of the time the spotter listened for "stop".
     */
    SPEAK_RUN(42),
    /**
     * A capture opened (logged when it differs from the last one in the same mode): a = 1 if Android silences it
     * (another app records), 0 if not, -1 unknown; b = the microphone's own sample rate / 100 (-1 unknown); c = [CaptureFx] flags.
     */
    CAPTURE_INFO(43),
    /** Barge-in test, every keyword heard: a = phrase id (0: "stop"), b = ms after Robot's voice started (-1: before), c = [BargeHitKind]. */
    BARGE_HIT(44),
    /**
     * The keyboard opened over the panel (0.4.2), once it settled: a = the keyboard's height, b = how far Android slid the
     * panel's window up (0 expected: the panel moves itself), c = the panel's bottom padding; all in pixels.
     */
    KEYBOARD(45),
    /**
     * What Android sent of the screen for a panel (0.3.1, once per panel): a = its show flags (ScreenAccess.SHOW_*),
     * b = [ScreenData] for the screen's text, c = [ScreenData] for the screenshot.
     */
    SCREEN_SHARED(60),
    /**
     * ask_claude was left out of a question for the local model although a helper could take it (0.3.1): a =
     * [HelperLeftOut] (you turned the helper down in this conversation, or the question is about the screen or a photo).
     */
    CLAUDE_LEFT_OUT(120),
    /**
     * The local model handed a question to a helper without a word, and the helper wasn't asked right away, so Robot asked
     * the model again without ask_claude for its own answer (0.3.1): a = 1 if that gave an answer, 0 if not.
     */
    OWN_ANSWER(121),
    /**
     * Where a Claude request that ended in "Something went wrong with Claude" broke (0.4.0, after its CLAUDE_FAILED):
     * a = [AnthropicStage], b = the HTTP status (0: none), c = [AnthropicErrorKind] (from the exception's class; 0: none).
     */
    CLAUDE_UNKNOWN(122),
    /**
     * Claude's reply had parts Robot reads with care (0.4.0, logged only when a number isn't 0): a = calls whose input
     * came whole with their block instead of in pieces, b = server tool calls made from Claude's own code (web search's
     * dynamic filtering), c = blocks or events Robot couldn't use and left out.
     */
    CLAUDE_READ(123),
    /**
     * A weather lookup answered (0.4.0): a = [WeatherSource] (how the place was found), b = ms to find it (geocoding or
     * a location fix; 0 when nothing had to be found), c = ms for the forecast. Never the place.
     */
    WEATHER(80),
    /** A weather lookup failed: a = [WeatherFail], b = Open-Meteo's HTTP status (0: none). */
    WEATHER_FAILED(81),
    /** Pick in Cheogram (0.4.0): a = [PickOutcome], b = 1 if Cheogram named the account, c = 1 if you chose to remember them. */
    CHEOGRAM_PICK(61),
    /** A text handed to Cheogram (0.4.0): a = [CheogramRoute], b = 1 if an earlier route didn't open and this one did. */
    CHEOGRAM_HANDOFF(62),
    /**
     * The phone's position for the weather "here": a = [LocationCode], b = the assistant process's importance as Android
     * gave it (100 foreground, 125 foreground service, 200 visible, 300+ background), c = ms spent. Never the position.
     */
    WEATHER_LOCATION(82),
    // 0.7 memory (core memory/, MemoryLog.kt's codes): 180 to 189. Codes and counts only, never an item's words.
    /** An item saved: a = [app.heyrobot.core.memory.MemOrigin], b = [app.heyrobot.core.memory.MemKindCode], c = 1 if it ends ("until tonight"). */
    MEM_SAVE(180),
    /** Items forgotten: a = how many, b = [app.heyrobot.core.memory.MemForget]. */
    MEM_FORGET(181),
    /** Remembered items went with a question: a = items before it, b = 1 words, 2 the search model, 3 both, c = ms to find them. */
    MEM_RECALL(182),
    // 183 (the search model's load, phase 7.4) stays reserved.
    /** Suggestions answered in Settings › Memory: a = made (0 there), b = kept, c = dismissed. */
    MEM_SUGGEST(184),
    /** Memory couldn't be opened: a = [app.heyrobot.core.memory.MemLock]. */
    MEM_LOCKED(185),
    // 186 and 187 (searching transcripts and their index, phase 7.5) stay reserved.
    /** A memory command, before the model: a = [app.heyrobot.core.memory.MemCommandCode], b = [LangCode], c = items it found or changed. */
    MEM_COMMAND(188),
    /** "Use memory on the lock screen" changed memory's key: a = 1 the lock screen's key, 0 the unlock-only one; b = 1 if it worked. */
    MEM_KEY(189),
    /**
     * 1.0, Settings › Memory › Import (main process; 180 to 189 have no free id): a = items added, b =
     * [app.heyrobot.core.memory.MemImportCode], c = items skipped. Counts only, never an item's words or the file's name.
     */
    MEM_IMPORT(230),
    /**
     * 1.1, Back up now (docs/plans/backup-1.1-design.md §8.5): a = [app.heyrobot.core.backup.BackupCode], b = the
     * categories (bit set, BackupExport.bits), c = the size in MB. Never a file name, a place or a word of content.
     */
    BACKUP(240),
    /** 1.1, opening a backup to restore: a = 0 opened, else the [app.heyrobot.core.backup.OpenProblem] id; b = its format. */
    RESTORE_OPEN(241),
    /**
     * 1.1, a restore's end: a = 1 every chosen category restored, 2 some not; b = the categories restored, c = those not
     * (bit sets, BackupExport.bits).
     */
    RESTORE(242),
    // 243 and 244 stay backup's.
    /**
     * 1.1, Skills (docs/plans/skills-1.1-plan.md), before the model: a skill asked for by its name. a =
     * [app.heyrobot.core.skills.SkillRunCode], b = steps that happened, c = steps in all. Never its name, a value or a step's words.
     */
    SKILL_RUN(250),
    /** One step of a skill: a = [StepCode], b = 1 if it happened (done or draft opened), c = 1 if it opened another app. */
    SKILL_STEP(251),
    /**
     * Phase B: a model's skill call that didn't run, or a fill to note: a = [app.heyrobot.core.skills.SkillWarnCode], b = the
     * fill's tier (0 none, 1 Simple, 2 Careful, 3 Risky), c = 0. Never the skill's name, its tool's name or a value.
     */
    SKILL_WARN(252),
    // 253 stays reserved for Run with's SKILL_FALLBACK and 256 to 258 for 1.3 (MCP, plans, drafts; 259 is sharing's): connections
    // plan D21.
    /** Skills connections (C4): a step's check. a = [app.heyrobot.core.connect.SkillCheckCode], b = the step (from 1), c = 0. */
    SKILL_CHECK(254),
    /**
     * Skills connections (C4): one call to a connection. a = its kind (core connect ConnLog.kind), b = how it ended (0 answered
     * 2xx; else the HTTP status's hundreds plus ConnFailure's code), c = its time's bucket × 10 + its size's (ConnLog). Never a
     * host, a path, a value or a reply.
     */
    CONN_CALL(255),
    /**
     * 1.3, S3.6: one MCP request of a step or a list (core connect McpLog). a = the era (0 none found, 1 modern, 2 legacy),
     * b = how it ended (McpLog.result), c = 1 a list, 2 a call. Never a host, a tool, a value or a reply.
     */
    MCP_CALL(351),
    /** 1.3, S3.6: a list changed your tools. a = tools turned off as changed or unusable, b = gone, c = 1 another server. */
    MCP_CHANGED(352),
    /**
     * Skills connections (C7, D21): a hand-off to an app you picked. a = its action (core connect HandOffStep.logAction), b =
     * 0 when the app opened, else ConnFailure's code, c = 1 when the intent named the app's one matching activity. Never the
     * app, its package, an address or a value.
     */
    HAND_OFF(263),
    /** Skills connections (C4, D16): a limit reached. a = [app.heyrobot.core.connect.SkillLimitCode], b = the limit. */
    SKILL_LIMIT(264),
    /**
     * Skills connections (C5, D21): a connection's set-up. a = its kind (ConnLog.kind), b = [app.heyrobot.core.connect.ConnSetupCode],
     * c = 0 when it worked, else ConnFailure's code (99: the answer wasn't the server's). Never a host, a key, an entity or a name.
     */
    CONN_SETUP(262),
    /** A skill taught, saved, changed or deleted: a = [app.heyrobot.core.skills.SkillEditCode], b = its steps, c = its questions. */
    SKILL_EDIT(260),
    /**
     * Phase B: skills and the model. a = [app.heyrobot.core.skills.SkillPickCode], b = how many skills (described) or the
     * fill's tier (a call), c = 1 when your words named the skill. Counts and codes only.
     */
    SKILL_PICK(261),
    /**
     * 1.3, skills sharing (plan S3.4): a = [app.heyrobot.core.skills.SkillShareCode], b = 0 unsigned, 1 signed, 2 signed by
     * this phone or a key you trust, c = 0 done, else the why (ExportProblem or ExportRefusal, from 1). Never a name or a key.
     */
    SKILL_SHARE(259),
    // 1.4, Robot Files (files-1.4-plan.md D16): 270 to 279. Codes and counts only, never a file's name, words or fields.
    /** Files came in: a = [app.heyrobot.core.files.FileInCode], b = files added, c = of them dangerous (held in Inbox). */
    FILE_IN(270),
    /** The model read a file for filing: a = [app.heyrobot.core.files.FileReadCode], b = 1 a picture (0 a text layer), c = seconds. */
    FILE_READ(271),
    /**
     * Filing one file ended: a = [app.heyrobot.core.files.FileFiledCode], b = its kind (FileKind's place, 1 up), c = why it
     * waits or stays (FilingWhy's place, 1 up; 0 none).
     */
    FILE_FILED(272),
    /** :files read a file for filing: a = [app.heyrobot.core.files.FileParseCode], b = 1 a picture's pages, c = model values rejected or trapped. */
    FILE_PARSE(273),
    /** A change you made: a = [app.heyrobot.core.files.FileMoveCode], b = files. */
    FILE_MOVE(274),
    /** A filing rule saved or not (F8): a = [app.heyrobot.core.files.FileRuleCode], b = 1 from your taps (a move, tags), 0 your words. */
    FILE_RULE(275),
    /** Your words looking for files (F8; F9's find_files later): a = [app.heyrobot.core.files.FileFindCode], b = files found. */
    FILE_FIND(276),
    /** A delete you tapped (F7): a = [app.heyrobot.core.files.FileDeleteCode], b = files. */
    FILE_DELETE(277),
    /** Reserved: robot_files_v1's states. */
    FILE_KEY(278),
    /**
     * A file leaving the phone (F7: Share, Open with another app; later an export, a helper's card): a =
     * [app.heyrobot.core.files.FileOutCode], b = 1 a stripped copy, c = 1 a file that could run something.
     */
    FILE_OUT(279),
    // 1.4, Robot Lists (lists-plan.md §8.4, D14): 280 to 289. Codes and counts only, never a list's name or an item's words.
    /** An add: a = [app.heyrobot.core.lists.ListAddCode], b = items in it, c = 1 said while the phone was locked, 2 the model's add_to_list (LS4). */
    LIST_ADD(280),
    /** A list read, an item checked, your lists named: a = [app.heyrobot.core.lists.ListReadCode], b = open items read, or lists. */
    LIST_READ(281),
    /** A tick or a put back by your words: a = [app.heyrobot.core.lists.ListTickCode], b = items. */
    LIST_TICK(282),
    /** A clear, an empty, an Undo: a = [app.heyrobot.core.lists.ListEditCode], b = items. */
    LIST_EDIT(283),
    /** A list made by your words: a = [app.heyrobot.core.lists.ListMakeCode]. */
    LIST_MAKE(284),
    /** What the lock rules answered (§5): a = [app.heyrobot.core.lists.ListLockedCode]. */
    LIST_LOCKED(285),
    /** Reserved: the journal's merge at unlock. */
    LIST_MERGE(286),
    /** Reserved: robot_lists_v1's and robot_lists_lock_v1's states. */
    LIST_KEY(287),
    /** Reserved: the home-screen widget (LS6). */
    LIST_WIDGET(288),
    /** LS4: the model's split of a run of your words: a = core lists ListSplitCode, b = items. */
    LIST_SPLIT(289),
    // 1.5, Robot to Robot (robot-to-robot-plan.md D13; job L7): 300 to 319. Codes and counts only, never a name, a pairing, a
    // request's words or a time (core link LinkLogCodes).
    /** Requests came in, said by :voice: a = [app.heyrobot.core.link.LinkInCode], b = how many. */
    LINK_IN(300),
    /** A request you sent: a = [app.heyrobot.core.link.LinkOutCode]. */
    LINK_OUT(301),
    /** Your answer to a card: a = [app.heyrobot.core.link.LinkCardCode], b = the request's type code. */
    LINK_CARD(302),
    /** Robot answered on its own (announced): b = how many. */
    LINK_AUTO(303),
    /** Your Undo of something Robot did on its own: a = 1 undone, 0 not. */
    LINK_UNDO(304),
    /** A pairing's news: a = [app.heyrobot.core.link.LinkPairCode]. */
    LINK_PAIR(305),
    /** A pairing's mode: a = [app.heyrobot.core.link.LinkModeCode]. */
    LINK_MODE(306),
    /** Reserved: files between Robots (L8). */
    LINK_FILE(307),
    /** Reserved: money (L9, after the full test). */
    LINK_MONEY(308),
    /** A limit: a = [app.heyrobot.core.link.LinkLimitCode]. */
    LINK_LIMIT(309),
    /** Refused while locked: a = [app.heyrobot.core.link.LinkLockedCode]. */
    LINK_LOCKED(310),
    /** Your words tightened a person's levels ("stop answering Sam on your own"): a = 1 done (0 not), b = capabilities. */
    LINK_LEVEL(311),
    // The everyday set (docs/plans/everyday-set-plan.md §2.5, D22): 320 to 339, and 340 to 349 kept for the spoken tests.
    // Codes and counts only: never a song, an artist, a sum's numbers, a server's name, another app's package, text spoken
    // or heard for another app, or anything you shared. E0 reserves 320 to 334 in the plan's order; each job gives its
    // own their codes and words (E1 320 to 323, E2 324 and 325, E3 326 and 327, E5 328 and 329, E6 330 and 331, E7 332 to
    // 334). 335 to 339 stay free for the set's fixes.
    /** A media key sent (E1): a = [app.heyrobot.core.output.MusicAction]'s ordinal + 1, b = 1 if something was playing as you started asking, c = 1 in car mode. */
    MUSIC_KEY(320),
    /**
     * Play by name (E1): a = the door (1 your music app's media service, 2 its play-from-search screen), b =
     * [app.heyrobot.core.music.MusicPlayCode], c = [app.heyrobot.core.music.PlayFocus]'s ordinal + 1.
     */
    MUSIC_PLAY(321),
    /** Your music app (E1): a = [app.heyrobot.core.music.MusicAppCode], b = how many music apps were found, c = 1 from Settings. */
    MUSIC_APP(322),
    /** "What's playing" (E1): a = [app.heyrobot.core.music.MusicNowCode]. */
    MUSIC_NOW(323),
    /** E2: a sum worked out by code from your words. a = [app.heyrobot.core.sums.SumKind], b = [app.heyrobot.core.sums.SumResult]. */
    SUMS(324),
    /** Spoken log: a logbook turn. a = [app.heyrobot.core.logbook.LogbookKind], b = [app.heyrobot.core.logbook.LogbookResult]. */
    LOGBOOK(390),
    /** E2: the model's calculate tool, worked out by code. a = [app.heyrobot.core.sums.SumResult]. */
    CALC_TOOL(325),
    /** E3: Settings › Safety & privacy › What went online opened. a = 1 while its record is on. */
    ONLINE_PAGE(326),
    /** E3: "what went online" asked by voice (the answer is never logged). a = 1 if the phone was locked. */
    ONLINE_ASKED(327),
    /**
     * E5: another app's mic button through Robot's recognizer: a = [app.heyrobot.core.everyday.ListenForAppCode], b = how long
     * it listened, in tenths of a second (0 when refused). Never the words or the app.
     */
    LISTEN_FOR_APP(328),
    /** E5: the listening sheet another app opened (RECOGNIZE_SPEECH): a = [app.heyrobot.core.everyday.ListenSheetCode]. */
    LISTEN_SHEET(329),
    /**
     * E6: Robot's voice for another app. a = [app.heyrobot.core.tts.VoiceForAppResult], b = [app.heyrobot.core.tts.CharsBucket],
     * c = how many requests ended that way since the last such line (one a minute at most, core VoiceForAppPace).
     */
    VOICE_FOR_APP(330),
    /** E6: that voice loaded for another app. a = [app.heyrobot.core.tts.VoiceForAppProcess], b = [app.heyrobot.core.tts.LoadBucket]. */
    VOICE_FOR_APP_LOAD(331),
    /**
     * E7: Ask Robot was handed something and opened the panel with it. a = its kind (core ask SharedKind: text, image,
     * audio), b = core ask AskShown. Never the content, its size or the app it came from.
     */
    ASK_SHARED(332),
    /** E7: a shared voice message turned into text. a = core ask AskShare.secondsBucket, b = core ask AskHeard. */
    ASK_TRANSCRIBE(333),
    /** E7: Ask Robot took nothing. a = core ask AskRefusal, b = its kind (SharedKind; 0 before it was known). */
    ASK_REFUSED(334),
    /**
     * 1.1: the last pass over a question found no words though speech was heard, so the words shown while you spoke were
     * used: a = their characters (never the words), b = audio ms of the last pass, c = audio ms behind the words shown.
     */
    STT_USED_SHOWN(350),
    /**
     * 1.3, point and read: a reading ended. a = [app.heyrobot.core.read.ReadCode], b = pictures sent (1, or 4 tiles),
     * c = seconds. Never a word read, its kind or its language.
     */
    READ_ALOUD(360),
    // Conversation mode (0.5.0, docs/conversation-mode.md 8): 100 to 119. Counts and codes only, never a word said.
    /** A conversation session started: a = [ConvMode], b = [ConvEntry], c = 1 if the phone was locked. */
    CONV_START(100),
    /** It stopped: a = [ConvStop], b = minutes, c = lines ÷ 10. */
    CONV_STOP(101),
    /** a = [ConvPause]. */
    CONV_PAUSE(102),
    /** a = the [ConvPause] that ended, b = seconds paused. */
    CONV_RESUME(103),
    /** Once a minute while it runs: a = segments, b = median decode ms, c = most segments waiting to be decoded. */
    CONV_MINUTE(104),
    /** Once a minute: a = French lines, b = English lines, c = lines whose language was not sure. */
    CONV_LANG(105),
    /** a = speakers told apart, b = merges proposed, c = 1 if "me" was seeded. */
    CONV_SPEAKERS(106),
    /** A line translated: a = [MtEngine], b = ms, c = [MtVerdict]. */
    CONV_TRANSLATE(107),
    /** A translation spoken: a = [LangCode], b = ms to the first audio, c = 1 if a tap stopped it. */
    CONV_TTS(108),
    /** A transcript record couldn't be saved: a = [IoCode]. */
    CONV_SAVE_FAIL(109),
    /** A session that stopped unexpectedly was found and closed: a = lines recovered, b = minutes, c = 1 if you resumed it. */
    CONV_RECOVERED(110),
    /** a = [MicEvent]. */
    CONV_MIC(111),
    /** a = Android's thermal status (0 none to 6 shutdown), b = [ThermalStep] taken. */
    CONV_THERMAL(112),
    /** Robot's own summary: a = parts, b = seconds, c = [DoneCode]. */
    SUMMARY_LOCAL(113),
    /** A summary by a stronger AI: a = [HelperCode], b = words ÷ 100, c = [HelperEnd] (API) or [AppShareCode] (app). */
    SUMMARY_HELPER(114),
    /** a = [ExportKind]. */
    CONV_EXPORT(115),
    /** a = transcripts, b = 1 if only their recordings were deleted. */
    CONV_DELETE(116),
    /** Settings › Voice › Transcription check: a = word error rate in %, b = lines, c = [LangCode]. */
    CONV_CHECK(117),
    /** The fast translation engine loaded: a = ms, b = 1 if it worked, c = directions loaded (or the [MtError] when it didn't). */
    MT_LOAD(118),
    /** A segment was decoded again in two halves (too few words for its speech): a = speech ms, b = words before, c = words after. */
    CONV_REHEARD(119),
    /**
     * 0.7, messages (190 to 199; core messages MessageLog.kt has the codes). Counts and codes only: never a name, an
     * address or a word of a message. Robot read you messages: a = [app.heyrobot.core.messages.MsgAppCode] (0: several
     * apps), b = messages read, c = 1 if the phone was locked.
     */
    MSG_READ(190),
    /** A summary of your messages by Robot's model: a = conversations, b = messages, c = seconds. */
    MSG_SUMMARY(191),
    /** A message translated: a = [LangCode] it went to, b = [MtEngine] (0: none answered), c = ms. */
    MSG_TRANSLATE(192),
    /** A reply: a = [app.heyrobot.core.messages.MsgAppCode], b = [app.heyrobot.core.messages.ReplyRouteCode], c = [app.heyrobot.core.messages.ReplyEnd]. */
    MSG_REPLY(193),
    /** A reply card was answered: a = [app.heyrobot.core.messages.CardEnd], b = 1 if it sent a translation, c = 1 for a group. */
    MSG_REPLY_CARD(194),
    /** After reading: a = [app.heyrobot.core.messages.MarkKind], b = [app.heyrobot.core.messages.MsgAppCode]. */
    MSG_MARK(195),
    /** A message's text was hidden from Robot: a = [app.heyrobot.core.messages.MsgAppCode], b = [app.heyrobot.core.messages.HiddenCode]. */
    MSG_HIDDEN(196),
    /** The notification listener: a = [app.heyrobot.core.messages.ListenerEvent], b = conversations held after it. */
    MSG_LISTENER(197),
    /** The quarantine acted: a = [app.heyrobot.core.messages.GuardCode]. */
    MSG_GUARD(198),
    /** Robot didn't read your messages: a = [app.heyrobot.core.messages.MsgRefusal]. */
    MSG_REFUSED(199),
    /** 1.3, "What did I miss?" answered (190 to 199 are full): a = [app.heyrobot.core.messages.MissedCode], b and c as it says. */
    MISSED_ANSWER(353),
    /** Settings › Model (0.4.1; events 130 to 139): you chose a model. a = [ModelCode] now, b = [ModelCode] before. */
    MODEL_CHOSEN(130),
    /** A model loaded: a = [ModelCode], b = [BackendCode], c = ms the load took. */
    MODEL_LOADED(131),
    /** A model didn't load: a = [ModelCode], b = [LoadFailure]. */
    MODEL_LOAD_FAILED(132),
    /** Robot used Fast instead of the model you chose: a = the [ModelCode] you chose, b = [FallbackWhy], c = [ModelCode] used (0: none). */
    MODEL_FALLBACK(133),
    /** Another model was loaded, so Robot unloaded it first (never two at once): a = [ModelCode] unloaded, b = [ModelCode] to load. */
    MODEL_SWITCH(134),
    /**
     * 0.4.7: the GPU failed, so Robot runs the model on the CPU until you try the GPU again: a = [ModelCode], b =
     * [ProblemStage], c = [LoadFailure] (0: its process stopped).
     */
    GPU_FALLBACK(135),
    /**
     * 0.8: the beta TPU build (the Tensor G6's) didn't load on the TPU, so Fast is the general build on the CPU until you
     * try the TPU again: a = [ModelCode], b = [LoadFailure] (0: its process stopped).
     */
    TPU_FALLBACK(136),
    /**
     * 1.2: Robot's self-test of the GPU or a beta TPU build ran (core GpuCheck, once per Android build): a = [ModelCode], b =
     * [GpuVerdict] (0: passed), c = the turn it failed at (0: none).
     */
    MODEL_CHECK(137),
    // Routines and the morning brief (0.8): 140 to 159. Codes and counts only, never a routine's name, steps or words.
    /** A trigger came: a = [TriggerKind], b = routines it started, c = routines it didn't start (ROUTINE_SKIPPED says why). */
    ROUTINE_TRIGGER(140),
    /** A Clock alarm ended (AlarmWatch): a = [AlarmEnd], b = minutes it rang. */
    ALARM_END(141),
    /** A routine its trigger didn't start: a = [SkipWhy], b = [TriggerKind], c = how many in the minute (1.0: Clock's fake alarms, counted, not one each). */
    ROUTINE_SKIPPED(142),
    /** A run ended: a = steps, b = steps left for you (Ready cards, the unlock), c = ms. */
    ROUTINE_RUN(143),
    /** One step of a run: a = [StepCode], b = [StepGo], c = 1 if it didn't work. */
    ROUTINE_STEP(144),
    /** The brief: a = lines said, b = lines kept for the unlock, c = characters said. */
    BRIEF_SPOKEN(145),
    /** A Ready card was tapped: a = [StepCode] (0: a whole routine that didn't run at its time). */
    READY_TAPPED(146),
    /** How a run was said: a = [SpeechWay], b = 1 if the phone was locked. */
    ROUTINE_SPEECH(147),
    /** The one exact alarm for the next routine: a = minutes until it rings (-1: none to set), b = 1 exact, c = routines due then. */
    ROUTINE_ALARM_SET(148),
    /** A routine's time passed without it (Doze, a reboot): a = [MissedRun], b = minutes late. */
    ROUTINE_MISSED(149),
    /** A routine phrase in the panel, before the model: a = [RoutineCommandCode], b = 1 if it was done (a routine saved, run…). */
    ROUTINE_COMMAND(150),
    /** "Next", "skip", "repeat" or "stop" while a routine spoke: a = 1, 2, 3 or 4. */
    BRIEF_CONTROL(151),
    // Headset mode (0.8): 200 to 209. Codes and numbers only: a device is its number in devices.json ("device #2"), never its
    // name or address.
    /** A headset's button opened Robot: a = headset [EntryKind], b = 1 if locked (or EXTRA_SECURE), c = 1 if car mode was on. */
    HEADSET_ENTRY(200),
    /** The session's microphone route is up: a = headset [MicRoute], b = ms until it was, c = codec (0 while unknown). */
    HEADSET_ROUTE(201),
    /** The headset's route didn't come up: a = headset [RouteFail], b = 1 if it fell back to the phone microphone. */
    HEADSET_ROUTE_FAILED(202),
    /** OutputGuard held a sentence: a = output [HoldWhy], b = output [SessionKind], c = device number (0: none). */
    OUTPUT_HELD(203),
    /** The headset was told Robot listens (BluetoothHeadset.startVoiceRecognition): a = 1 if it was, b = ms after the button. */
    BVRA_ACK(204),
    /** A remembered headset or car came or went: a = 1 connected, 0 gone, b = device number, c = 1 headset, 2 car. */
    DEVICE_PRESENCE(205),
    /** "Is it headphones only you can hear?": a = device number, b = 1 yes, 0 no, -1 no answer. */
    PRIVATE_ASKED(206),
    /** A headset button while Robot held her media session: a = headset [Gesture], b = headset [ButtonAction], c = headset [RobotPhase]. */
    BUTTON(207),
    /** A message announced in the headset (0.7's messages): a = headset [AnnounceCode], b = 1 if its text was read. */
    ANNOUNCE(208),
    /** A card asked by voice in a headset or the car: a = output [CardVoiceCode], b = answers heard, c = output [AnswerCode]. */
    SPOKEN_CARD(209),
    // Car mode (0.8): 210 to 219.
    /** Car mode: a = 1 on, 0 off, b = car [CarWhy]. */
    CAR_MODE(210),
    /** The trusted session (car functions on the lock screen): a = 1 on, 0 off, b = car [TrustEnd]. */
    CAR_TRUSTED(211),
    // 212 was CAR_PARKED, 1.0's test builds' "kept for when you park": gone with that list, never used again.
    /** A call: a = car [CallWay], b = 1 for an emergency number (always the dialer). */
    CAR_CALL(213),
    /** A reply by voice in the car (0.7's messages): a = 1 handed to the app, 0 not, b = car [ReplyEnd]. */
    CAR_REPLY(214),
    /** "Driving (Robot)" Do Not Disturb: a = 1 set, 0 cleared, b = 1 if Android took it. */
    CAR_DND(215),
    /** "Navigate …" in car mode: a = car [NavKind]. */
    CAR_NAV(216),
    /** Music in car mode: a = 1 play, 2 pause, 3 next, 4 previous. */
    CAR_MUSIC(217),
    /** A headset or car session ended: a = headset [EndWhy], b = seconds it lasted, c = output [SessionKind]. */
    HEADSET_END(218),
    /** The microphone in the car, numbers only: a = 0 the wake phrase, 1 a question, b = Android's input type (-1 unknown), c = its peak level in dB. */
    CAR_MIC(219),
    /** 0.7, Settings › About › Send feedback opened: a = [FeedbackEntry] (where from), b = [FeedbackKind]. */
    FEEDBACK_OPENED(220),
    /**
     * Send feedback's Share: Android's share sheet opened with the message (it never says which app gets it): a =
     * [FeedbackKind], b = the message's length in hundreds of characters, c = the diagnostics in it ([Diagnostic] bits).
     */
    FEEDBACK_SHARED(221),
    /** Send feedback's Copy: the message on the clipboard; a, b, c as [FEEDBACK_SHARED]. */
    FEEDBACK_COPIED(222),
    /** "Open a GitHub issue": the browser opened; a = [FeedbackKind], b = hundreds of characters in the link's text, c = 1 when cut to fit. */
    FEEDBACK_GITHUB(223),
    /** "Text it": the SMS app opened with the number you set; a, b, c as [FEEDBACK_SHARED]. */
    FEEDBACK_TEXTED(224),
    /** The panel heard a feedback phrase: a = [FeedbackKind], b = 1 when words came after it, c = 1 when the phone was locked (nothing opened). */
    FEEDBACK_ASKED(225),
    // Web search (0.9): 160 to 169. Never the query, a URL, a domain or a title.
    /** A search answered: a = the service (core web SearchService.code), b = results, c = ms. */
    WEB_SEARCH(160),
    /** Pages read for an answer: a = read, b = skipped (the units; the first skip's PageSkip.code in the tens), c = ms. */
    WEB_PAGES(161),
    /** The answer from the results: a = input tokens ÷ 10, b = output tokens (estimated), c = ms to its first words. */
    WEB_ANSWER(162),
    /** A search failed: a = core web WebFail, b = the service (0: none chosen). */
    WEB_FAILED(163),
    /** 1.0: a search opened in your browser: a = core web BrowserEngine.code, b = 1 your words or 2 the model's, c = 1 when Robot's own was off. */
    BROWSER_SEARCH(164),
    /** "Summarize this page" (W4): a = core web PageSumEnd, b = where the page came from (PageSummaryRouter.From ordinal + 1, 0 none) × 10 + parts summarized, c = seconds. */
    PAGE_SUMMARY(165),
    /** 0.9, the Termux agent (events 170 to 179, core termux TermuxLog): a run sent. a = [TermuxRunKind], b = its time limit in s. */
    TERMUX_SENT(170),
    /** A run ended: a = [TermuxExitBucket], b = ms, c = TermuxLog.doneC (the output's size bucket in KB × 2, + 1 when it was cut). */
    TERMUX_DONE(171),
    /** Termux couldn't run it, or didn't answer: a = [TermuxFailure]. */
    TERMUX_FAILED(172),
    /** A result for a run Robot no longer waited for (its output dropped): a = [TermuxExitBucket]. */
    TERMUX_LATE(173),
    /** 1.0, Termux's weekly update check (main process): a = TermuxUpdateVerdict, b = the installed one's TermuxSource (ordinal + 1). */
    TERMUX_UPDATE_CHECK(174),
    /** 1.0, a Termux call refused by the update lock, another signer or the public test key: a = TermuxLock. */
    TERMUX_LOCKED(175),
    /** 1.0, Settings › Termux (main process): a = TermuxTrustOp, b = TermuxSource (ordinal + 1). */
    TERMUX_TRUST(176),
    /** 1.0, an ADB fix sent through Shizuku in Termux: a = its number, b = ShizukuOutcome, c = ShizukuRefusal or TermuxFailure. */
    TERMUX_ADB_FIX(177),
    ;

    companion object {
        fun of(id: Int): VoiceEvent? = entries.firstOrNull { it.id == id }
    }
}

/** A model of the catalogue (BrainModel), as the voice log stores it. */
enum class ModelCode(override val id: Int, override val title: String) : LogCode {
    FAST(1, "Fast (Gemma 4 E2B, TPU)"), SMARTER(2, "Smarter (Gemma 4 E4B, CPU)"), UNCENSORED(3, "Uncensored (Gemma 4 E4B abliterated, CPU)"),
    OWN(4, "your own model file"), GENERAL(5, "Fast (Gemma 4 E2B, general build)"), FAST_G6(6, "Fast beta (Gemma 4 E2B, Tensor G6 TPU)");

    companion object {
        fun of(m: BrainModel): ModelCode = when (m) {
            BrainModel.FAST -> FAST
            BrainModel.FAST_G6 -> FAST_G6
            BrainModel.GENERAL -> GENERAL
            BrainModel.SMARTER -> SMARTER
            BrainModel.UNCENSORED -> UNCENSORED
            BrainModel.OWN -> OWN
        }
    }
}

enum class BackendCode(override val id: Int, override val title: String) : LogCode {
    TPU(1, "TPU"), CPU(2, "CPU"), GPU(3, "GPU");

    companion object {
        fun of(b: ModelBackend): BackendCode = when (b) {
            ModelBackend.TPU -> TPU
            ModelBackend.CPU -> CPU
            ModelBackend.GPU -> GPU
        }
    }
}

enum class WakeAction(override val id: Int, override val title: String) : LogCode {
    OPENED(0, "opened the panel"), NEW_QUESTION(1, "panel open: new question"), TEST(2, "test, nothing opened"), STOPPED_TALKING(3, "stopped Robot talking"),
}

enum class WakeDrop(override val id: Int, override val title: String) : LogCode {
    DEBOUNCE(1, "within 2 s of the last one"), NO_ASSISTANT(2, "Robot isn't the running assistant"), ECHO(3, "Robot was saying it herself"),
    SHOW_FAILED(4, "the panel couldn't open"),
}

/** Which keyword spotter fired: the one for when Robot is quiet, or the one for while she talks (WakeWord). */
enum class KwsSpotterCode(override val id: Int, override val title: String) : LogCode {
    IDLE(1, "Robot quiet"), IDLE_WHILE_TALKING(2, "while Robot talked, by the idle spotter (the other one wasn't loaded yet)"),
    TALK(3, "while Robot talked"),
}

/** Which voice said the word a "stop" or wake was taken for (EchoGuard). */
enum class EchoVoice(override val id: Int, override val title: String) : LogCode {
    MODEL(1, "Kokoro or Kitten"), PHONE(2, "the phone's voice"),
}

enum class KwsRefusal(override val id: Int, override val title: String) : LogCode {
    SET(1, "the keyword model refused the whole set, nothing is heard until it changes"),
    LINES(2, "lines with sounds the model doesn't know were left out"),
    STOP(3, "the keyword model refused “stop”, stop by voice is off"),
}

/** What came of a keyword during the barge-in test. */
enum class BargeHitKind(override val id: Int, override val title: String) : LogCode {
    STOPPED_HER(1, "stopped Robot"), COUNTED(2, "counted"), SET_ASIDE(3, "set aside: Robot was saying a word like it"),
    FALSE(4, "silent run: nobody spoke"), LATE(5, "after the first one, while she went quiet"), EARLY(6, "before her voice started"),
}

/** CAPTURE_INFO's flags: the effects on the capture Robot opened, and what Android reports for it. */
object CaptureFx {
    /** Robot's echo canceller and noise suppressor are on (AcousticEchoCanceler, NoiseSuppressor). */
    const val AEC = 1
    const val NS = 2
    /** Android reports an echo canceller or a noise suppressor on the capture (AudioRecordingConfiguration effects). */
    const val SYSTEM_AEC = 4
    const val SYSTEM_NS = 8
    /** Android gave no recording configuration for it. */
    const val NO_CONFIG = 16

    fun words(c: Int): String {
        val out = mutableListOf<String>()
        out += if (c and AEC != 0) "echo cancellation on" else "no echo cancellation"
        if (c and NS != 0) out += "noise suppression on"
        if (c and NO_CONFIG != 0) out += "Android reported nothing"
        else out += "Android reports " + listOfNotNull(if (c and SYSTEM_AEC != 0) "echo cancellation" else null, if (c and SYSTEM_NS != 0) "noise suppression" else null)
            .joinToString(" and ").ifEmpty { "no effects" }
        return out.joinToString(" · ")
    }
}

/** What came of "Pick in Cheogram" (never who). */
enum class PickOutcome(override val id: Int, override val title: String) : LogCode {
    // A cancel and an answer lost on the way (too large to deliver) both arrive as a cancel with nothing: CANCELLED says either.
    PICKED(1, "someone picked"), CANCELLED(2, "nobody picked, or Cheogram's answer didn't arrive"),
    NO_ADDRESS(3, "Cheogram's answer had no address Robot can use"), NO_LIST(4, "Cheogram's list didn't open"),
    UNREADABLE(5, "Cheogram's answer couldn't be read"),
}

/** How a text was handed to Cheogram. */
enum class CheogramRoute(override val id: Int, override val title: String) : LogCode {
    ACCOUNT(1, "the chat in its account"), LINK(2, "the xmpp: link"), SHARE(3, "the share screen"), LIST(4, "the contact list, to pick"),
}

enum class ListenWhy(override val id: Int, override val title: String) : LogCode {
    READY(1, "assistant ready"), SETTINGS(2, "settings changed"), POWER(3, "charger plugged or unplugged"), RETRY(4, "retry"),
    NOT_CHARGING(5, "not charging"), MIC_BUSY(6, "microphone busy"), NO_PERMISSION(7, "no microphone permission"), SHUTDOWN(8, "assistant stopped"),
    OFF(9, "wake word off"), DEAD(10, "the microphone stopped"), STALLED(11, "no audio for a while"), NOT_ASSISTANT(12, "not the running assistant"),
    CRASHES(13, "off after repeated crashes"), MODEL(14, "wake-word model failed"), RESTART(15, "restarted"), BATTERY_SAVER(16, "Battery Saver is on"),
    PAUSED_LOW(17, "paused until the next charge"),
}

enum class MicKind(override val id: Int, override val title: String) : LogCode {
    RECOGNITION(1, "speech recognition"), COMMUNICATION(2, "call (echo cancellation)"), MIC(3, "plain microphone"),
}

enum class AecState(override val id: Int, override val title: String) : LogCode {
    OFF(1, "off"), ON(2, "on"), UNAVAILABLE(3, "not on this phone"), FAILED(4, "couldn't start"),
}

enum class SttEnd(override val id: Int, override val title: String) : LogCode {
    NO_SPEECH(1, "nothing said"), TIMEOUT(2, "timed out (watchdog)"), MIC_STOPPED(3, "the microphone stopped"), ERROR(4, "error"),
    UNAVAILABLE(5, "speech model not ready"), CANCELLED(6, "cancelled"), MIC_BUSY(7, "microphone busy"),
}

enum class ShowSource(override val id: Int, override val title: String) : LogCode {
    WAKE(1, "wake word"), SWIPE(2, "corner swipe"), KEYGUARD(3, "lock screen"), APP(4, "button in the app"), CAPTURE(5, "back from the camera"), TEST(6, "test"),
    /** 0.8: a headset's or car's button. */
    HEADSET(7, "headset button"),
    /** 1.0 (ipc-1): another app's showAssist, opened as the plain panel (its arguments dropped). */
    OTHER_APP(8, "another app"),
    /** The everyday set (everyday-set-plan.md §7, E7): Ask Robot, opened with what another app shared (text, a photo, a voice message). */
    SHARE(9, "shared from another app"),
}

enum class BrainFail(override val id: Int, override val title: String) : LogCode {
    NO_MODEL(1, "no model"), LOAD_FAILED(2, "the model didn't load"), NOT_CONNECTED(3, "model process unreachable"), NOT_LOADED(4, "model not loaded"),
    NO_VISION(5, "no vision"), BAD_REQUEST(6, "bad request"), ENGINE(7, "engine error"), BUSY(8, "busy"), TOO_LONG(9, "too long"),
    TIMEOUT(10, "no answer in time"), CRASHES(11, "stopped too often"), OTHER(12, "other error"), STOPPED(13, "model process stopped");

    companion object {
        /** BrainError by name (an unknown one is OTHER). */
        fun of(error: BrainError): BrainFail = entries.firstOrNull { it.name == error.name } ?: OTHER
    }
}

enum class DoneCode(override val id: Int, override val title: String) : LogCode {
    END(1, "finished"), TOOL_CALLS(2, "actions"), CANCELLED(3, "stopped"), LENGTH(4, "too long"), GARBAGE(5, "went wrong"), NO_ROOM(6, "no room"), OTHER(7, "other");

    companion object {
        fun of(r: DoneReason): DoneCode = entries.firstOrNull { it.name == r.name } ?: if (r.name.startsWith("CONTEXT")) NO_ROOM else OTHER
    }
}

enum class PlaybackCode(override val id: Int, override val title: String) : LogCode {
    ASSISTANT(1, "assistant audio"), CALL(2, "call audio"), PHONE_VOICE(3, "phone's voice"),
}

enum class TtsStop(override val id: Int, override val title: String) : LogCode {
    DONE(1, "done"), STOP_WORD(2, "“stop”"), TAP(3, "tap"), VOLUME_KEY(4, "volume key"), NEW_QUESTION(5, "new question"),
    BUTTON(6, "stop button"), CLOSED(7, "panel closed"), WAKE(8, "wake word"), TEST(9, "test"), OTHER(10, "other"), MUTED(11, "spoken replies turned off"),
    EARBUD(12, "earbud button"), COPY(13, "copy's answer cut short"),
}

enum class NoQuestion(override val id: Int, override val title: String) : LogCode {
    NO_SPEECH(1, "nothing heard"), EMPTY(2, "speech, but no words"), CLOSED(3, "closed while listening"), ERROR(4, "voice input error"),
    UNAVAILABLE(5, "voice input not ready"),
}

enum class NoReply(override val id: Int, override val title: String) : LogCode {
    BUSY(1, "still on the last question"), FAILED(2, "the model failed"), EMPTY(3, "empty answer"), STOPPED(4, "stopped"),
    HANDED_OVER(5, "handed over with no helper to answer"),
}

enum class RepairWhen(override val id: Int, override val title: String) : LogCode {
    LOCKED_BOOT(1, "at boot, before unlock"), BOOT(2, "at boot"), APP(3, "app opened"), SETUP(4, "Assistant setup"), ASSISTANT_READY(5, "assistant started"),
    UPDATE(6, "after an update"),
}

enum class Cue(override val id: Int, override val title: String) : LogCode {
    CHIME(1, "chime"), SORRY(2, "“Sorry, I didn't catch that.”"), SORRY_NO_ANSWER(3, "“Sorry, I couldn't answer that.”"),
}

enum class AnthropicModelCode(override val id: Int, override val title: String) : LogCode {
    OPUS(1, "Claude Opus"), SONNET(2, "Claude Sonnet"), HAIKU(3, "Claude Haiku"), FABLE(4, "Claude Fable");

    companion object {
        fun of(m: AnthropicModel): AnthropicModelCode = when (m) {
            AnthropicModel.OPUS -> OPUS
            AnthropicModel.SONNET -> SONNET
            AnthropicModel.HAIKU -> HAIKU
            AnthropicModel.FABLE -> FABLE
        }
    }
}

enum class HelperEnd(override val id: Int, override val title: String) : LogCode {
    END(1, "finished"), TOOL_USE(2, "actions"), PAUSED(3, "search continues"), CUT(4, "too long"), DECLINED(5, "declined"), STOPPED(6, "stopped"),
    OTHER(7, "other");

    companion object {
        fun of(stop: String?): HelperEnd = when (stop) {
            "end_turn", "stop_sequence" -> END
            "tool_use" -> TOOL_USE
            "pause_turn" -> PAUSED
            "max_tokens", "model_context_window_exceeded" -> CUT
            "refusal" -> DECLINED
            else -> OTHER
        }
    }
}

enum class HelperFail(override val id: Int, override val title: String) : LogCode {
    KEY_REFUSED(1, "key refused"), NO_CREDITS(2, "no API credits"), NOT_ALLOWED(3, "not allowed"), MODEL_UNAVAILABLE(4, "model unavailable"),
    RATE_LIMITED(5, "rate limited"), OVERLOADED(6, "overloaded"), SERVER(7, "server error"), BAD_REQUEST(8, "bad request"), TOO_LONG(9, "too long"),
    NO_INTERNET(10, "no internet"), NO_NETWORK_PERMISSION(11, "no network permission"), TIMEOUT(12, "no answer in time"), NO_KEY(13, "no key"),
    UNKNOWN(14, "other error"), RESET(15, "conversation reset"),
    // 0.6.0: helpers on your network and other companies.
    UNREACHABLE(16, "server not answering"), NOT_LOCAL(17, "address not on your network"), CERTIFICATE(18, "certificate not trusted"),
    NO_ADDRESS(19, "server's port not found yet"),
    // 1.0.1.
    KEY_OVER_HTTP(20, "key not sent over http"),
    // 1.3.2 (review-link-net M1).
    OFF_NETWORK(21, "not on that network now");

    companion object {
        fun of(f: HelperFailure): HelperFail = entries.firstOrNull { it.name == f.name } ?: UNKNOWN

        /** 1.0.2: the ids of refusals made before anything was sent (no session could be made: PanelController.noKey). */
        val NOT_ASKED: Set<Int> = setOf(NO_KEY.id, NOT_LOCAL.id, NO_ADDRESS.id, KEY_OVER_HTTP.id, OFF_NETWORK.id)
    }
}

/** How a conversation session started (0.5.0). */
enum class ConvEntry(override val id: Int, override val title: String) : LogCode {
    VOICE(1, "by voice"), APP(2, "in the app"), TILE(3, "the Quick Settings tile"), SHORTCUT(4, "a launcher shortcut"),
    NOTIFICATION(5, "the notification"), RESUME(6, "resumed after it stopped unexpectedly"),
}

/** Why a conversation session stopped. */
enum class ConvStop(override val id: Int, override val title: String) : LogCode {
    USER(1, "you stopped it"), TILE(2, "the tile"), NOTIFICATION(3, "the notification"), DISK(4, "storage nearly full"),
    THERMAL(5, "the phone was too hot"), ERROR(6, "an error"), VOICE(7, "by voice"),
    /** 1.1.2, FA8g: a phone lock started while it ran (phone-lock-design §5.2). */
    PHONE_LOCK(8, "a phone lock started"),
    /** week-fixes: nothing heard for [ConversationRules.FORGOTTEN_MS]. */
    FORGOTTEN(9, "nothing heard for a long time"),
}

/** Why a conversation session paused. */
enum class ConvPause(override val id: Int, override val title: String) : LogCode {
    USER(1, "you paused it"), MIC_TAKEN(2, "another app took the microphone"), CALL(3, "a phone call"), THERMAL(4, "the phone was too hot"),
    PANEL(5, "the panel opened"),
}

/** Which engine translated a line. */
enum class MtEngine(override val id: Int, override val title: String) : LogCode {
    GEMMA(1, "Gemma"), BERGAMOT(2, "the fast engine"),
}

/** A language in the log: the two Robot labels, another one, or not sure. */
enum class LangCode(override val id: Int, override val title: String) : LogCode {
    FR(1, "French"), EN(2, "English"), OTHER(3, "another language"), UNSURE(4, "not sure");

    companion object {
        fun of(lang: String?): LangCode = when (lang) {
            null -> UNSURE
            "fr" -> FR
            "en" -> EN
            else -> OTHER
        }
    }
}

/** Why a transcript record couldn't be saved. */
enum class IoCode(override val id: Int, override val title: String) : LogCode {
    NO_SPACE(1, "storage full"), WRITE(2, "the write failed"), MISSING(3, "the folder was missing"), OTHER(4, "another error"),
    KEY(5, "the transcripts' key couldn't be used"),
}

/** The microphone during a conversation. */
enum class MicEvent(override val id: Int, override val title: String) : LogCode {
    SILENCED(1, "another app took the microphone"), BACK(2, "the microphone is back"), SOURCE(3, "the microphone source changed"),
}

/** What a conversation does as the phone heats up (docs/conversation-mode.md 1.4). */
enum class ThermalStep(override val id: Int, override val title: String) : LogCode {
    PARTIALS_OFF(1, "live words off"), FAST_ONLY(2, "fast translation only"), PAUSED(3, "paused"), NORMAL(4, "back to normal"),
}

/** The stronger AI a summary went to. */
enum class HelperCode(override val id: Int, override val title: String) : LogCode {
    CLAUDE_API(1, "Claude API"), CLAUDE_APP(2, "the Claude app"),
    /** 1.0.0: another helper's API, or another helper's app. */
    HELPER_API(3, "another helper's API"), HELPER_APP(4, "another helper's app"),
}

/** How a transcript went to the Claude app (SUMMARY_HELPER's third number for the app). */
enum class AppShareCode(override val id: Int, override val title: String) : LogCode {
    SHARED(1, "shared to the app"), CLIPBOARD(2, "copied for you to paste"), TOO_LONG(3, "too long for the app"),
}

enum class ExportKind(override val id: Int, override val title: String) : LogCode {
    MARKDOWN(1, "Markdown file"), TEXT(2, "text file"), SHARE(3, "shared"), COPY(4, "copied"),
}

/** Where a Claude request that failed with "Something went wrong" broke (CLAUDE_UNKNOWN). */
enum class AnthropicStage(override val id: Int, override val title: String) : LogCode {
    REQUEST(1, "building the request"), HTTP(2, "the API's answer"), OPENING(3, "opening the connection"), SDK(4, "the SDK reading the stream"),
    ROBOT(5, "Robot reading the reply"), CLOSED(6, "a stream that ended before Claude finished"), WORKER(7, "Robot's request thread stopping"),
}

/** What kind of error it was (CLAUDE_UNKNOWN), from the exception's class only. */
enum class AnthropicErrorKind(override val id: Int, override val title: String) : LogCode {
    INVALID_DATA(1, "data the SDK couldn't read"), API_ERROR(2, "an error from the API"), SDK_OTHER(3, "another SDK error"), JSON(4, "malformed JSON"),
    IO(5, "the connection"), ILLEGAL_ARGUMENT(6, "an illegal argument"), ILLEGAL_STATE(7, "an illegal state"), NULL(8, "a missing value"),
    MISSING_CODE(9, "code missing on this phone"), OTHER(10, "another error"),
}

/** One event: when (wall clock, ms), what, and up to three small numbers. */
data class VoiceLogEntry(val time: Long, val event: VoiceEvent, val a: Int = 0, val b: Int = 0, val c: Int = 0)

/**
 * The newest [capacity] events, oldest dropped first; a failure ([VoiceLog.KEPT_EVENTS]) falling off the end stays a while
 * longer, at most [VoiceLog.KEPT_EACH] of one event and [VoiceLog.KEPT] in all, so a report made later in the day still has
 * it. Numbers only, as every event. Thread-safe.
 */
class VoiceLogRing(val capacity: Int = VoiceLog.CAPACITY) {
    private val items = ArrayDeque<VoiceLogEntry>()
    private val kept = ArrayDeque<VoiceLogEntry>()

    @Synchronized
    fun add(time: Long, event: VoiceEvent, a: Int = 0, b: Int = 0, c: Int = 0) = push(VoiceLogEntry(time, event, a, b, c))

    @Synchronized
    internal fun push(e: VoiceLogEntry) {
        items.addLast(e)
        while (items.size > capacity) keep(items.removeFirst())
    }

    private fun keep(e: VoiceLogEntry) {
        if (e.event !in VoiceLog.KEPT_EVENTS) return
        kept.addLast(e)
        if (kept.count { it.event == e.event } > VoiceLog.KEPT_EACH) kept.remove(kept.first { it.event == e.event })
        while (kept.size > VoiceLog.KEPT) kept.removeFirst()
    }

    @Synchronized
    fun addAll(list: List<VoiceLogEntry>) = list.forEach(::push)

    /** Replaces the contents with the newest [capacity] of [list]. */
    @Synchronized
    fun replace(list: List<VoiceLogEntry>) {
        items.clear()
        kept.clear()
        addAll(list)
    }

    /** Oldest first. */
    @Synchronized
    fun snapshot(): List<VoiceLogEntry> = kept + items

    @Synchronized
    fun size(): Int = kept.size + items.size
}

/** voice_log.txt: a header line, then "time event a b c" per event, oldest first; numbers only. */
object VoiceLogCodec {
    const val HEADER = "robot-voice-log 1"

    fun encode(list: List<VoiceLogEntry>): String = buildString {
        append(HEADER).append('\n')
        for (e in list) append(e.time).append(' ').append(e.event.id).append(' ').append(e.a).append(' ').append(e.b).append(' ').append(e.c).append('\n')
    }

    /** Oldest first; a damaged line or an event this version doesn't know is skipped, never fatal. */
    fun decode(text: String?, capacity: Int = VoiceLog.CAPACITY + VoiceLog.KEPT): List<VoiceLogEntry> {
        if (text == null) return emptyList()
        val lines = text.lineSequence().toList()
        if (lines.firstOrNull()?.trim() != HEADER) return emptyList()
        val out = ArrayList<VoiceLogEntry>()
        for (l in lines.drop(1)) {
            val p = l.trim().split(' ')
            if (p.size != 5) continue
            val t = p[0].toLongOrNull() ?: continue
            val e = p[1].toIntOrNull()?.let(VoiceEvent::of) ?: continue
            val (a, b, c) = Triple(p[2].toIntOrNull() ?: continue, p[3].toIntOrNull() ?: continue, p[4].toIntOrNull() ?: continue)
            out += VoiceLogEntry(t, e, a, b, c)
        }
        return out.takeLast(capacity)
    }
}

/**
 * The :voice process's log. [init] once with its file (loads what an earlier process left); then [add] from any
 * thread. Without [init] (the main app, unit tests) events stay in memory only.
 */
object VoiceLog {
    const val CAPACITY = 300
    /** Failures kept past [CAPACITY] ([VoiceLogRing]): in all, and of one event (a microphone refused every minute can't push out the rest). */
    const val KEPT = 100
    const val KEPT_EACH = 20
    /** What a report made hours later must still show: something failed, in numbers. */
    val KEPT_EVENTS: Set<VoiceEvent> = setOf(VoiceEvent.LISTEN_FAILED, VoiceEvent.SHOW_FAILED, VoiceEvent.BRAIN_FAILED, VoiceEvent.BRAIN_DIED,
        VoiceEvent.NO_REPLY, VoiceEvent.CLAUDE_FAILED, VoiceEvent.WEATHER_FAILED, VoiceEvent.WEB_FAILED, VoiceEvent.TERMUX_FAILED,
        VoiceEvent.CONV_SAVE_FAIL, VoiceEvent.MODEL_LOAD_FAILED, VoiceEvent.MODEL_FALLBACK, VoiceEvent.GPU_FALLBACK, VoiceEvent.TPU_FALLBACK,
        VoiceEvent.HEADSET_ROUTE_FAILED, VoiceEvent.ROUTINE_MISSED)
    /** Writes are batched: the file follows the memory within this. */
    const val FLUSH_MS = 400L

    @Volatile private var ring = VoiceLogRing(CAPACITY)
    @Volatile private var file: File? = null
    private var timer: ScheduledExecutorService? = null
    private var pending = false
    private val lock = Any()
    /** For tests and the barge-in test: the clock (wall time, ms). */
    @Volatile var clock: () -> Long = System::currentTimeMillis

    fun init(f: File) {
        synchronized(lock) {
            if (file != null) return
            // What an earlier process left comes first; anything this one logged before init stays after it.
            ring.replace(VoiceLogCodec.decode(readOrNull(f)) + ring.snapshot())
            file = f
            timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "robot-voicelog").apply { isDaemon = true } }
        }
    }

    private val counter = java.util.concurrent.atomic.AtomicLong()

    /** Events recorded since the process started (the ring keeps only the last [CAPACITY]): tests take what came after a point. */
    val total: Long get() = counter.get()

    /** Records an event: [a], [b], [c] as that [VoiceEvent] documents them. */
    fun add(event: VoiceEvent, a: Int = 0, b: Int = 0, c: Int = 0) {
        ring.add(clock(), event, a, b, c)
        counter.incrementAndGet()
        scheduleFlush()
    }

    /** Records an event that happened at [time] (wall clock, ms), noted elsewhere first (before the first unlock). */
    fun addAt(time: Long, event: VoiceEvent, a: Int = 0, b: Int = 0, c: Int = 0) {
        ring.add(time, event, a, b, c)
        counter.incrementAndGet()
        scheduleFlush()
    }

    /** Records an event whose first number is a reason or kind. */
    fun <E> add(event: VoiceEvent, code: E, b: Int = 0, c: Int = 0) where E : Enum<E>, E : LogCode = add(event, code.id, b, c)

    /** Records an event whose first two numbers are reasons or kinds. */
    fun <E, F> add(event: VoiceEvent, code: E, code2: F, c: Int = 0) where E : Enum<E>, E : LogCode, F : Enum<F>, F : LogCode =
        add(event, code.id, code2.id, c)

    /** Newest first. */
    fun entries(): List<VoiceLogEntry> = ring.snapshot().asReversed()

    private fun scheduleFlush() {
        val t = synchronized(lock) {
            if (file == null || pending) return
            pending = true
            timer
        } ?: return
        try {
            t.schedule({ flush() }, FLUSH_MS, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            synchronized(lock) { pending = false }
        }
    }

    /**
     * Tests only: a new, empty log from here on (no file, no timer, the system clock), so no test sees another's events.
     * Called before a test that reads or writes the log, and after one that gave it a file. [total] keeps counting.
     */
    fun resetForTests() {
        val t = synchronized(lock) {
            ring = VoiceLogRing(CAPACITY)
            file = null
            pending = false
            timer.also { timer = null }
        }
        t?.shutdownNow()
        clock = System::currentTimeMillis
    }

    /** Writes the file now (the timer thread, or a test). */
    fun flush() {
        val f = synchronized(lock) {
            pending = false
            file
        } ?: return
        try { writeAtomic(f, VoiceLogCodec.encode(ring.snapshot())) } catch (t: Throwable) { RLog.w("voice_log_save", t) }
    }
}

/** Plain words for the Voice log screen and its Copy button (pure). */
object VoiceLogText {
    private fun <E> code(entries: List<E>, id: Int): String where E : Enum<E>, E : LogCode = entries.firstOrNull { it.id == id }?.title ?: "#$id"

    private fun secs(ms: Int): String = String.format(Locale.US, "%.1f s", ms / 1000.0)

    /** 1.0: " · from F-Droid" for a TermuxSource by ordinal + 1 (0: none). */
    private fun termuxSource(n: Int): String = app.heyrobot.core.termux.TermuxSource.entries.getOrNull(n - 1)?.let { " · " + it.en.substringBefore(" (") } ?: ""

    /** "1 call", "2 calls". */
    /** Backup categories from their bit set (BackupExport.bits). */
    private fun cats(bits: Int): String =
        app.heyrobot.core.backup.BackupCategory.entries.filter { bits and (1 shl it.ordinal) != 0 }.joinToString(",") { it.id }.ifEmpty { "nothing" }

    private fun count(n: Int, what: String): String = "$n $what" + if (n == 1) "" else "s"

    /** ASK_TRANSCRIBE's bucket of seconds (core ask AskShare.secondsBucket), by its number. */
    private val ASK_SECONDS = listOf("?", "up to 10 s", "up to 30 s", "up to a minute", "up to 2 minutes", "up to 3 minutes", "over 3 minutes (cut)")

    /** An everyday set event that has no words yet (E0 reserved it): its name and numbers only. */
    private fun everyday(what: String, e: VoiceLogEntry): String = what + ": " + e.event.name.lowercase(Locale.ROOT) + " ${e.a} · ${e.b} · ${e.c}"

    /**
     * One event in words. [phrase] names a wake phrase by id for display only (the log itself keeps the number);
     * null shows the number alone.
     */
    fun describe(e: VoiceLogEntry, phrase: (Int) -> String? = { null }): String {
        val (a, b, c) = Triple(e.a, e.b, e.c)
        fun wake(id: Int) = "Wake word #$id" + (phrase(id)?.let { " (“$it”)" } ?: "")
        // 0 is "stop" in the keyword events.
        fun keyword(id: Int) = if (id == 0) "“stop”" else "wake word #$id" + (phrase(id)?.let { " (“$it”)" } ?: "")
        return when (e.event) {
            VoiceEvent.WAKE -> wake(a) + ": " + code(WakeAction.entries, c) + (if (b >= 0) " · score $b%" else "")
            VoiceEvent.WAKE_IGNORED -> wake(b) + " ignored: " + code(WakeDrop.entries, a) + (if (c > 0) " (" + code(EchoVoice.entries, c) + ")" else "")
            VoiceEvent.STOP_HEARD -> (if (a == 1) "“Stop” heard: Robot stopped talking" else "“Stop” heard, nothing was playing") +
                (if (b == 1) " (she said a word like it in the 3 s before)" else "")
            VoiceEvent.STOP_SUPPRESSED -> "“Stop” ignored: Robot was saying a word like it herself" +
                (if (a > 0) " (" + code(EchoVoice.entries, a) + ", " + secs(b) + " into her talking)" else "")
            VoiceEvent.LISTEN_START -> "Listening for wake words (" + code(ListenWhy.entries, a) + ") · mic: " + code(MicKind.entries, b) +
                " · echo cancellation " + code(AecState.entries, c)
            VoiceEvent.LISTEN_STOP -> "Stopped listening: " + code(ListenWhy.entries, a)
            VoiceEvent.LISTEN_FAILED -> "Couldn't listen: " + code(ListenWhy.entries, a)
            VoiceEvent.CAPTURE -> "Mic now: " + code(MicKind.entries, a) + " · echo cancellation " + code(AecState.entries, b) +
                (if (c == 1) " · noise suppression on" else "")
            VoiceEvent.MIC_SILENCED -> if (a == 1) "Another app took the microphone: Robot hears silence" else "Microphone back"
            VoiceEvent.KWS_READY -> (if (c == 1) "Spotter for while Robot talks" else "Wake-word model") +
                (if (a < 0) " couldn't load" + (if (c == 1) ": the other one listens while she talks" else "") else " ready in $a ms") +
                (if (b > 0) " (waited $b ms for another model to load)" else "")
            VoiceEvent.GATE_SPEECH -> "Speech heard while waiting for a wake word (" + secs(a) + ")" + (if (b > 1) " · $b times" else "")
            VoiceEvent.VAD_START -> "You started speaking (" + secs(a) + " after listening began)"
            VoiceEvent.VAD_END -> "You stopped speaking (" + secs(a) + " of speech)"
            VoiceEvent.STT_START -> "Listening for the question · " + secs(a) + " from before · speech model " + (if (b == 1) "loaded" else "loading") +
                (if (c == 1) " · own microphone" else "")
            VoiceEvent.STT_DONE -> "Question written down: $a characters from " + secs(b) + " of audio in $c ms"
            VoiceEvent.STT_EMPTY -> "No words found in " + secs(a) + " of audio" + (if (b == 1) " (speech was heard)" else "")
            VoiceEvent.STT_USED_SHOWN -> "Used the words shown: the last pass found none in " + secs(b) + " of audio · $a characters from " +
                secs(c)
            VoiceEvent.STT_END -> "Listening for the question ended: " + code(SttEnd.entries, a)
            VoiceEvent.SESSION_SHOWN -> "Panel opened (" + code(ShowSource.entries, a) + ")"
            VoiceEvent.SESSION_HIDDEN -> "Panel closed after $a s"
            VoiceEvent.SHOW_FAILED -> "Android didn't open the panel (" + code(ShowSource.entries, a) + ")"
            VoiceEvent.SCREEN_SHARED -> "Screen from Android: text " + code(ScreenData.entries, b) + " · screenshot " + code(ScreenData.entries, c) +
                " (asked with: " + ScreenAccess.flagWords(a) + ")"
            VoiceEvent.BRAIN_SENT -> (if (a == 0) "Question sent to the model" else "Action results sent to the model (round $a)") + (if (b == 1) " with a picture or the screen" else "")
            VoiceEvent.BRAIN_FIRST -> "First words after $a ms"
            VoiceEvent.BRAIN_DONE -> "Answer ended after " + secs(a) + " (" + code(DoneCode.entries, b) + ") · $c characters"
            VoiceEvent.BRAIN_FAILED -> "Model failed: " + code(BrainFail.entries, a)
            VoiceEvent.BRAIN_DIED -> "The model's process stopped"
            VoiceEvent.TTS_START -> "Robot started talking (" + code(PlaybackCode.entries, a) + " · mic: " + code(MicKind.entries, b) + ")"
            VoiceEvent.TTS_STOP -> "Robot stopped talking: " + code(TtsStop.entries, a) + " · after " + secs(b)
            VoiceEvent.NO_QUESTION -> "Panel opened but no question heard: " + code(NoQuestion.entries, a)
            VoiceEvent.NO_REPLY -> "Question heard but no reply: " + code(NoReply.entries, a)
            VoiceEvent.CUE -> "Played " + code(Cue.entries, a)
            VoiceEvent.BARGE_TEST -> when {
                a == 1 -> "Barge-in test, silent run: $b false “stop” or wake detections"
                a == 2 -> "Barge-in test, count run: $b “stop” or wake words heard"
                a == 3 -> "Barge-in test, tricky words: $b “stop” or wake detections from Robot's own words"
                b == 1 -> "Barge-in test: heard you, silent $c ms later"
                else -> "Barge-in test: didn't hear you"
            }
            VoiceEvent.VOLUME_KEY -> (if (a == VolumeKeyStop.KEY_VOLUME_UP) "Volume up" else "Volume down") + " stopped Robot talking"
            VoiceEvent.SCREEN -> if (a == 1) "Screen on" else "Screen off"
            VoiceEvent.CLAUDE_SENT -> (if (a == 0) "Question sent to the helper" else "More sent to the helper (request ${a + 1})") + " (" + code(AnthropicModelCode.entries, b) + ")"
            VoiceEvent.CLAUDE_FIRST -> "The helper's first event after $a ms"
            VoiceEvent.CLAUDE_DONE -> "The helper's answer ended after " + secs(a) + " (" + code(HelperEnd.entries, b) + ") · $c characters"
            // 1.0.2: refused before anything was sent (a key over http, no key, an address Robot won't use): not asked at all.
            VoiceEvent.CLAUDE_FAILED -> (if (a in HelperFail.NOT_ASKED) "The helper wasn't asked: " else "The helper failed: ") + code(HelperFail.entries, a)
            VoiceEvent.KWS_HIT -> "Spotter: " + keyword(a) + (if (b == KwsSpotterCode.IDLE.id) "" else " " + code(KwsSpotterCode.entries, b)) +
                " · mic: " + code(MicKind.entries, c / 10) + " · echo cancellation " + code(AecState.entries, c % 10)
            VoiceEvent.KWS_SET -> "Wake phrases set: $a listened for" + (if (b > 0) " · $b the model can't spell" else "") +
                (if (c == 1) " · spelling files missing: “hey robot” only" else "")
            VoiceEvent.KWS_REFUSED -> "Keyword set refused: " + code(KwsRefusal.entries, a) +
                " (" + listOfNotNull(if (b > 0) "$b wake phrases" else null, if (c == 1) "“stop”" else null).joinToString(" and ").ifEmpty { "nothing" } + ")"
            VoiceEvent.SPEAK_RUN -> "While Robot talked: speech gate open " + secs(a) + " · mic level -$b dBFS · listened for “stop” $c% of the time"
            VoiceEvent.CAPTURE_INFO -> "Capture opened: " + (when (a) { 1 -> "silenced by Android"; 0 -> "not silenced"; else -> "silencing unknown" }) +
                (if (b > 0) " · microphone at " + String.format(Locale.US, "%.1f kHz", b / 10.0) else "") + " · " + CaptureFx.words(c)
            VoiceEvent.BARGE_HIT -> "Barge-in test heard " + keyword(a) + (if (b >= 0) " " + secs(b) + " in" else "") + ": " + code(BargeHitKind.entries, c)
            VoiceEvent.KEYBOARD -> "Keyboard over the panel: $a px high, window slid up $b px, panel padded $c px"
            VoiceEvent.CLAUDE_LEFT_OUT -> "No helper offered to the model: " + code(HelperLeftOut.entries, a)
            VoiceEvent.OWN_ANSWER -> "The model handed over to a helper without a word; asked again, " + (if (a == 1) "it answered itself" else "it still gave no answer")
            VoiceEvent.CLAUDE_UNKNOWN -> "Claude's error came from " + code(AnthropicStage.entries, a) + (if (b > 0) " · HTTP $b" else "") +
                (if (c > 0) " · " + code(AnthropicErrorKind.entries, c) else "")
            VoiceEvent.CLAUDE_READ -> "Claude's reply: " + listOfNotNull(if (a > 0) count(a, "call") + " with input in one piece" else null,
                if (b > 0) count(b, "server call") + " from Claude's code" else null, if (c > 0) count(c, "part") + " left out" else null)
                .joinToString(" · ").ifEmpty { "nothing unusual" }
            VoiceEvent.WEATHER -> "Weather from Open-Meteo for " + code(WeatherSource.entries, a) + (if (b > 0) " · place found in $b ms" else "") +
                " · forecast in $c ms"
            VoiceEvent.WEATHER_FAILED -> "Weather lookup failed: " + code(WeatherFail.entries, a) + (if (b > 0) " (HTTP $b)" else "")
            VoiceEvent.CHEOGRAM_PICK -> "Pick in Cheogram: " + code(PickOutcome.entries, a) + (if (b == 1) " · with its account" else "") +
                (if (c == 1) " · remembered" else "")
            VoiceEvent.CHEOGRAM_HANDOFF -> "Text handed to Cheogram: " + code(CheogramRoute.entries, a) + (if (b == 1) " (the first way didn't open)" else "")
            VoiceEvent.WEATHER_LOCATION -> "Position for the weather: " + code(LocationCode.entries, a) + " · process importance $b · $c ms"
            VoiceEvent.MEM_SAVE -> "Memory: saved " + code(app.heyrobot.core.memory.MemKindCode.entries, b) + " (" +
                code(app.heyrobot.core.memory.MemOrigin.entries, a) + ")" + (if (c == 1) ", until a set time" else "")
            VoiceEvent.MEM_FORGET -> "Memory: forgot " + count(a, "item") + " (" + code(app.heyrobot.core.memory.MemForget.entries, b) + ")"
            VoiceEvent.MEM_RECALL -> "Memory: " + count(a, "item") + " went with a question (" + (when (b) { 2 -> "search model"; 3 -> "words and search model"; else -> "words" }) + ", $c ms)"
            VoiceEvent.MEM_SUGGEST -> "Memory suggestions: $a made, $b kept, $c dismissed"
            VoiceEvent.MEM_LOCKED -> "Memory couldn't be opened: " + code(app.heyrobot.core.memory.MemLock.entries, a)
            VoiceEvent.MEM_COMMAND -> "Memory command: " + code(app.heyrobot.core.memory.MemCommandCode.entries, a) + " (" + code(LangCode.entries, b) + ")" +
                (if (c > 0) " · " + count(c, "item") else "")
            VoiceEvent.MEM_KEY -> (if (b == 1) "Memory now uses " else "Memory couldn't switch to ") + (if (a == 1) "the lock screen's key" else "the key that needs unlocking")
            VoiceEvent.BACKUP -> "Backup: " + code(app.heyrobot.core.backup.BackupCode.entries, a) + " · " + cats(b) + " · $c MB"
            VoiceEvent.RESTORE_OPEN -> "Restore: " + (if (a == 0) "opened" else code(app.heyrobot.core.backup.OpenProblem.entries, a)) + " · format $b"
            VoiceEvent.SKILL_RUN -> "Skill: " + code(app.heyrobot.core.skills.SkillRunCode.entries, a) + " · $b of " + count(c, "step") + " done"
            VoiceEvent.SKILL_STEP -> "Skill step: " + code(StepCode.entries, a) + (if (b == 1) " · done" else " · didn't happen") + (if (c == 1) " · an app opened" else "")
            VoiceEvent.SKILL_WARN -> "Skill call: " + code(app.heyrobot.core.skills.SkillWarnCode.entries, a) + (if (b > 0) " · tier $b" else "")
            VoiceEvent.SKILL_CHECK -> "Skill step $b's check: " + code(app.heyrobot.core.connect.SkillCheckCode.entries, a)
            VoiceEvent.MCP_CALL -> "MCP " + (if (c == app.heyrobot.core.connect.McpLog.LIST) "list" else "call") + ": " +
                (when (a) { 1 -> "modern"; 2 -> "legacy"; else -> "no era" }) + " · " + when {
                    b == 0 -> "done"; b == 1 -> "the tool failed"; b == 300 -> "stopped"
                    b > 200 -> "failure #${b - 200}"; b > 100 -> "refused #${b - 100}"; else -> "#$b"
                }
            VoiceEvent.MCP_CHANGED -> "MCP list: $a turned off as changed, $b gone" + if (c == 1) ", another server" else ""
            VoiceEvent.CONN_CALL -> "Connection call: " + (app.heyrobot.core.connect.ConnKind.entries.getOrNull(a - 1)?.id ?: "kind $a") + " · " +
                (if (b == 0) "answered" else (if (b >= 100) "HTTP ${b / 100}xx · " else "") + (app.heyrobot.core.connect.ConnFailure.of(b % 100)?.name?.lowercase(Locale.ROOT)
                    ?.replace('_', ' ') ?: "code ${b % 100}")) + " · time bucket ${c / 10} · size bucket ${c % 10}"
            VoiceEvent.HAND_OFF -> "App hand-off: " + (app.heyrobot.core.connect.HandOffAction.entries.getOrNull(a - 1)?.name ?: "action $a") + " · " +
                (if (b == 0) "opened" else app.heyrobot.core.connect.ConnFailure.of(b)?.name?.lowercase(Locale.ROOT)?.replace('_', ' ') ?: "code $b") +
                (if (c == 1) " · its one matching activity" else "")
            VoiceEvent.SKILL_LIMIT -> "Limit reached: " + code(app.heyrobot.core.connect.SkillLimitCode.entries, a) + " ($b)"
            VoiceEvent.CONN_SETUP -> "Connection set-up: " + (app.heyrobot.core.connect.ConnKind.entries.getOrNull(a - 1)?.id ?: "kind $a") + " · " +
                code(app.heyrobot.core.connect.ConnSetupCode.entries, b) + " · " + (if (c == 0) "worked" else if (c == app.heyrobot.core.connect.ConnSetupCode.UNEXPECTED) "not the server's answer"
                    else app.heyrobot.core.connect.ConnFailure.of(c)?.name?.lowercase(Locale.ROOT)?.replace('_', ' ') ?: "code $c")
            VoiceEvent.FILE_IN -> "Robot Files: " + count(b, "file") + " " + code(app.heyrobot.core.files.FileInCode.entries, a) + (if (c > 0) " · $c dangerous" else "")
            VoiceEvent.FILE_READ -> "Robot Files, the model's reading: " + code(app.heyrobot.core.files.FileReadCode.entries, a) + (if (b == 1) " · a picture" else " · text") + " · " + secs(c * 1000)
            VoiceEvent.FILE_FILED -> "Robot Files, filing: " + code(app.heyrobot.core.files.FileFiledCode.entries, a) +
                (app.heyrobot.core.files.FileKind.entries.getOrNull(b - 1)?.let { " · " + it.name.lowercase(Locale.ROOT).replace('_', ' ') } ?: "") +
                (app.heyrobot.core.files.FilingWhy.entries.getOrNull(c - 1)?.let { " · " + it.name.lowercase(Locale.ROOT).replace('_', ' ') } ?: "")
            VoiceEvent.FILE_PARSE -> "Robot Files' reader: " + code(app.heyrobot.core.files.FileParseCode.entries, a) + (if (b == 1) " · pages" else "") +
                (if (c > 0) " · $c of the model's values not kept" else "")
            VoiceEvent.FILE_MOVE -> "Robot Files: " + code(app.heyrobot.core.files.FileMoveCode.entries, a) + " · " + count(b, "file")
            VoiceEvent.FILE_DELETE -> "Robot Files: " + code(app.heyrobot.core.files.FileDeleteCode.entries, a) + " · " + count(b, "file")
            VoiceEvent.FILE_OUT -> "Robot Files: " + code(app.heyrobot.core.files.FileOutCode.entries, a) + (if (a == app.heyrobot.core.files.FileOutCode.EXPORTED.id)
                " · " + count(b, "file") + " copied · $c left out" else (if (b == 1) " · without its metadata" else "") + (if (c == 1) " · could run something" else ""))
            VoiceEvent.FILE_RULE -> "Robot Files: " + code(app.heyrobot.core.files.FileRuleCode.entries, a) + (if (b == 1) " · from your taps" else " · from your words")
            VoiceEvent.FILE_FIND -> "Robot Files: " + code(app.heyrobot.core.files.FileFindCode.entries, a) + " · " + count(b, "file")
            VoiceEvent.FILE_KEY -> "Robot Files: " + e.event.name.lowercase(Locale.ROOT) + " $a · $b · $c"
            VoiceEvent.LIST_ADD -> "Lists, an add: " + code(app.heyrobot.core.lists.ListAddCode.entries, a) + " · " + count(b, "item") + (if (c == 1) " · while locked" else if (c == 2) " · the model's" else "")
            VoiceEvent.LIST_READ -> "Lists: " + code(app.heyrobot.core.lists.ListReadCode.entries, a) + " · $b"
            VoiceEvent.LIST_TICK -> "Lists: " + code(app.heyrobot.core.lists.ListTickCode.entries, a) + " · " + count(b, "item")
            VoiceEvent.LIST_EDIT -> "Lists: " + code(app.heyrobot.core.lists.ListEditCode.entries, a) + " · " + count(b, "item")
            VoiceEvent.LIST_MAKE -> "Lists: a list " + code(app.heyrobot.core.lists.ListMakeCode.entries, a)
            VoiceEvent.LIST_LOCKED -> "Lists, locked: " + code(app.heyrobot.core.lists.ListLockedCode.entries, a)
            VoiceEvent.LIST_SPLIT -> "Lists, the model's split: " + code(app.heyrobot.core.lists.ListSplitCode.entries, a) + " · " + count(b, "item")
            VoiceEvent.LIST_MERGE, VoiceEvent.LIST_KEY, VoiceEvent.LIST_WIDGET -> "Lists: " + e.event.name.lowercase(Locale.ROOT) + " $a · $b · $c"
            VoiceEvent.LINK_IN -> "Robot to Robot: $b " + code(app.heyrobot.core.link.LinkInCode.entries, a)
            VoiceEvent.LINK_OUT -> "Robot to Robot, sent: " + code(app.heyrobot.core.link.LinkOutCode.entries, a)
            VoiceEvent.LINK_CARD -> "Robot to Robot, a card: " + code(app.heyrobot.core.link.LinkCardCode.entries, a) + " · type $b"
            VoiceEvent.LINK_AUTO -> "Robot to Robot: handled on its own · $b"
            VoiceEvent.LINK_UNDO -> "Robot to Robot: " + (if (a == 1) "undone" else "couldn't undo")
            VoiceEvent.LINK_PAIR -> "Robot to Robot: " + code(app.heyrobot.core.link.LinkPairCode.entries, a)
            VoiceEvent.LINK_MODE -> "Robot to Robot: " + code(app.heyrobot.core.link.LinkModeCode.entries, a)
            VoiceEvent.LINK_FILE, VoiceEvent.LINK_MONEY -> "Robot to Robot: " + e.event.name.lowercase(Locale.ROOT) + " $a · $b · $c"
            VoiceEvent.LINK_LIMIT -> "Robot to Robot: " + code(app.heyrobot.core.link.LinkLimitCode.entries, a)
            VoiceEvent.LINK_LOCKED -> "Robot to Robot, locked: " + code(app.heyrobot.core.link.LinkLockedCode.entries, a)
            VoiceEvent.LINK_LEVEL -> "Robot to Robot: " + (if (a == 1) "answers on its own turned off by your words" else "levels not changed") + " · " + count(b, "capability").replace("capabilitys", "capabilities")
            // The everyday set's reserved events (E0): their numbers until each job gives them words.
            VoiceEvent.MUSIC_KEY -> "Music: " + (listOf("play", "pause", "next", "previous").getOrNull(a - 1) ?: "#$a") + (if (b == 1) " · something was playing" else "") +
                (if (c == 1) " · car mode" else "")
            VoiceEvent.MUSIC_PLAY -> "Music by name: " + (if (a == 2) "the play-from-search screen" else "the music app's media service") + " · " +
                code(app.heyrobot.core.music.MusicPlayCode.entries, b)
            VoiceEvent.MUSIC_APP -> "Your music app: " + code(app.heyrobot.core.music.MusicAppCode.entries, a) + " · " + count(b, "app") + " found" +
                (if (c == 1) " · in Settings" else "")
            VoiceEvent.MUSIC_NOW -> "What's playing: " + code(app.heyrobot.core.music.MusicNowCode.entries, a)
            VoiceEvent.SUMS -> "Sums: " + code(app.heyrobot.core.sums.SumKind.entries, a) + " · " + code(app.heyrobot.core.sums.SumResult.entries, b)
            VoiceEvent.LOGBOOK -> "Logbook: " + code(app.heyrobot.core.logbook.LogbookKind.entries, a) + " · " + code(app.heyrobot.core.logbook.LogbookResult.entries, b)
            VoiceEvent.CALC_TOOL -> "Sums, the model's calculate: " + code(app.heyrobot.core.sums.SumResult.entries, a)
            VoiceEvent.ONLINE_PAGE -> "What went online: the page opened" + (if (a == 1) "" else " · record off")
            VoiceEvent.ONLINE_ASKED -> "What went online: asked by voice" + (if (a == 1) " · locked" else "")
            VoiceEvent.LISTEN_FOR_APP -> "Listening for another app: " + code(app.heyrobot.core.everyday.ListenForAppCode.entries, a) + (if (b > 0) " · " + secs(b * 100) else "")
            VoiceEvent.LISTEN_SHEET -> "Listening sheet for another app: " + code(app.heyrobot.core.everyday.ListenSheetCode.entries, a)
            VoiceEvent.VOICE_FOR_APP -> "Robot's voice for another app: " + code(app.heyrobot.core.tts.VoiceForAppResult.entries, a) + " · " +
                code(app.heyrobot.core.tts.CharsBucket.entries, b) + (if (c > 1) " · $c requests" else "")
            VoiceEvent.VOICE_FOR_APP_LOAD -> "Robot's voice for another app loaded in " + code(app.heyrobot.core.tts.VoiceForAppProcess.entries, a) + " · " +
                code(app.heyrobot.core.tts.LoadBucket.entries, b)
            VoiceEvent.ASK_SHARED -> "Ask Robot: " + code(app.heyrobot.core.ask.SharedKind.entries, a) + " · " + code(app.heyrobot.core.ask.AskShown.entries, b)
            VoiceEvent.ASK_TRANSCRIBE -> "Ask Robot: a voice message " + ASK_SECONDS.getOrElse(a) { "?" } + " · " + code(app.heyrobot.core.ask.AskHeard.entries, b)
            VoiceEvent.READ_ALOUD -> "Point and read: " + code(app.heyrobot.core.read.ReadCode.entries, a) + " · " + count(b, "picture") + " · " + secs(c * 1000)
            VoiceEvent.ASK_REFUSED -> "Ask Robot took nothing: " + code(app.heyrobot.core.ask.AskRefusal.entries, a) +
                (if (b > 0) " · " + code(app.heyrobot.core.ask.SharedKind.entries, b) else "")
            VoiceEvent.SKILL_PICK -> "Skills and the model: " + code(app.heyrobot.core.skills.SkillPickCode.entries, a) + " · $b" + (if (c == 1) " · named" else "")
            VoiceEvent.SKILL_SHARE -> "Skill file " + code(app.heyrobot.core.skills.SkillShareCode.entries, a) + " · " +
                (if (b == 0) "not signed" else if (b == 1) "signed" else "signed, trusted") + (if (c != 0) " · why $c" else "")
            VoiceEvent.SKILL_EDIT -> "Skill " + code(app.heyrobot.core.skills.SkillEditCode.entries, a) + ": " + count(b, "step") + ", " + count(c, "question")
            VoiceEvent.RESTORE -> "Restore: " + (if (a == 1) "done" else "partly") + " · " + cats(b) + (if (c != 0) " · not " + cats(c) else "")
            VoiceEvent.MEM_IMPORT -> "Memory import: " + (if (b <= 2) count(a, "item") + " " + code(app.heyrobot.core.memory.MemImportCode.entries, b) +
                " · $c skipped" else code(app.heyrobot.core.memory.MemImportCode.entries, b))
            VoiceEvent.MODEL_CHOSEN -> "Model chosen: " + code(ModelCode.entries, a) + (if (b > 0 && b != a) " (was " + code(ModelCode.entries, b) + ")" else "")
            VoiceEvent.MODEL_LOADED -> "Model loaded: " + code(ModelCode.entries, a) + " on the " + code(BackendCode.entries, b) + " in " + secs(c)
            VoiceEvent.MODEL_LOAD_FAILED -> "Model didn't load: " + code(ModelCode.entries, a) + " (" + code(LoadFailure.entries, b) + ")"
            VoiceEvent.MODEL_FALLBACK -> "Used " + (if (c > 0) code(ModelCode.entries, c) else "no model") + " instead of " + code(ModelCode.entries, a) +
                ": " + code(FallbackWhy.entries, b)
            VoiceEvent.MODEL_SWITCH -> "Unloaded " + code(ModelCode.entries, a) + " to load " + code(ModelCode.entries, b)
            VoiceEvent.GPU_FALLBACK -> "The GPU failed for " + code(ModelCode.entries, a) + " while " + code(ProblemStage.entries, b) +
                (if (c > 0) " (" + code(LoadFailure.entries, c) + ")" else " (its process stopped)") + ": the CPU from now on"
            VoiceEvent.TPU_FALLBACK -> "The TPU didn't load " + code(ModelCode.entries, a) +
                (if (b > 0) " (" + code(LoadFailure.entries, b) + ")" else " (its process stopped)") + ": the general build from now on"
            VoiceEvent.MODEL_CHECK -> "Self-test of " + code(ModelCode.entries, a) + ": " + code(GpuVerdict.entries, b) + (if (c > 0) " at turn $c" else "")
            VoiceEvent.TERMUX_SENT -> "Termux run sent: " + code(TermuxRunKind.entries, a) + " · limit $b s"
            VoiceEvent.TERMUX_DONE -> "Termux run ended: " + code(TermuxExitBucket.entries, a) + " in " + secs(b) +
                " · output " + (if (c / 2 == 0) "empty" else "up to ${c / 2} KB") + (if (c % 2 == 1) " (cut)" else "")
            VoiceEvent.TERMUX_FAILED -> "Termux run failed: " + code(TermuxFailure.entries, a)
            VoiceEvent.TERMUX_LATE -> "Termux answered after Robot stopped waiting (" + code(TermuxExitBucket.entries, a) + "): dropped"
            VoiceEvent.TERMUX_UPDATE_CHECK -> "Termux update check: " + code(app.heyrobot.core.termux.TermuxUpdateVerdict.entries, a) + termuxSource(b)
            VoiceEvent.TERMUX_LOCKED -> "Termux call refused: " + code(app.heyrobot.core.termux.TermuxLock.entries, a)
            VoiceEvent.TERMUX_TRUST -> "Termux: " + code(app.heyrobot.core.termux.TermuxTrustOp.entries, a) + termuxSource(b)
            VoiceEvent.TERMUX_ADB_FIX -> "ADB fix $a through Shizuku: " + code(ShizukuOutcome.entries, b) + when {
                c == 0 -> ""
                b == ShizukuOutcome.REFUSED.id -> " (" + code(ShizukuRefusal.entries, c) + ")"
                else -> " (" + code(app.heyrobot.core.termux.TermuxFailure.entries, c) + ")"
            }
            VoiceEvent.RECOGNIZER_SET -> (if (b == 1) "Set Robot as the speech recognizer, so she stays the assistant after a restart ("
                else "Couldn't set Robot as the speech recognizer (") + code(RepairWhen.entries, a) + ")"
            VoiceEvent.CONV_START -> "Conversation started: " + code(ConvMode.entries, a) + " (" + code(ConvEntry.entries, b) + ")" +
                (if (c == 1) " · phone locked" else "")
            VoiceEvent.CONV_STOP -> "Conversation stopped: " + code(ConvStop.entries, a) + " · $b min · " + (if (c > 0) "about ${c * 10} lines" else "under 10 lines")
            VoiceEvent.CONV_PAUSE -> "Conversation paused: " + code(ConvPause.entries, a)
            VoiceEvent.CONV_RESUME -> "Conversation resumed after " + code(ConvPause.entries, a) + " ($b s)"
            VoiceEvent.CONV_MINUTE -> "Conversation minute: $a segments · median decode $b ms · up to $c waiting"
            VoiceEvent.CONV_LANG -> "Languages this minute: $a French · $b English · $c not sure"
            VoiceEvent.CONV_SPEAKERS -> "Speakers: $a" + (if (b > 0) " · $b merges proposed" else "") + (if (c == 1) " · started from your voice" else "")
            VoiceEvent.CONV_TRANSLATE -> "Line translated by " + code(MtEngine.entries, a) + " in $b ms: " + code(MtVerdict.entries, c)
            VoiceEvent.CONV_TTS -> "Translation spoken (" + code(LangCode.entries, a) + "): first audio after $b ms" + (if (c == 1) " · stopped by a tap" else "")
            VoiceEvent.CONV_SAVE_FAIL -> "Couldn't save a transcript line: " + code(IoCode.entries, a)
            VoiceEvent.CONV_RECOVERED -> "Transcript closed after it stopped unexpectedly: $a lines, $b min" + (if (c == 1) " · you resumed it" else "")
            VoiceEvent.CONV_MIC -> "Conversation microphone: " + code(MicEvent.entries, a)
            VoiceEvent.CONV_THERMAL -> "Phone heat " + thermal(a) + ": " + code(ThermalStep.entries, b)
            VoiceEvent.SUMMARY_LOCAL -> "Robot's summary: $a parts in $b s (" + code(DoneCode.entries, c) + ")"
            VoiceEvent.SUMMARY_HELPER -> "Summary with " + code(HelperCode.entries, a) + ": about ${b * 100} words · " +
                (if (a == HelperCode.CLAUDE_APP.id) code(AppShareCode.entries, c) else code(HelperEnd.entries, c))
            VoiceEvent.CONV_EXPORT -> "Transcript exported: " + code(ExportKind.entries, a)
            VoiceEvent.CONV_DELETE -> (if (b == 1) "Recordings deleted, transcripts kept: " else "Transcripts deleted: ") + a
            VoiceEvent.CONV_CHECK -> "Transcription check (" + code(LangCode.entries, c) + "): $a% of words wrong over $b lines"
            VoiceEvent.MT_LOAD -> if (b == 1) "Fast translation loaded in $a ms ($c directions)" else "Fast translation didn't load ($a ms): " + code(MtError.entries, c)
            VoiceEvent.CONV_REHEARD -> "Segment heard again in two halves (" + secs(a) + " of speech): $b words, then $c"
            VoiceEvent.MSG_READ, VoiceEvent.MSG_SUMMARY, VoiceEvent.MSG_TRANSLATE, VoiceEvent.MSG_REPLY, VoiceEvent.MSG_REPLY_CARD, VoiceEvent.MSG_MARK,
            VoiceEvent.MSG_HIDDEN, VoiceEvent.MSG_LISTENER, VoiceEvent.MSG_GUARD, VoiceEvent.MSG_REFUSED, VoiceEvent.MISSED_ANSWER -> app.heyrobot.core.messages.MessageLog.describe(e)
            VoiceEvent.FEEDBACK_OPENED -> "Send feedback opened from " + code(FeedbackEntry.entries, a) + ": " + code(FeedbackKind.entries, b)
            VoiceEvent.FEEDBACK_SHARED -> "Feedback (" + code(FeedbackKind.entries, a) + ") handed to the share sheet: " + sent(b, c)
            VoiceEvent.FEEDBACK_COPIED -> "Feedback (" + code(FeedbackKind.entries, a) + ") copied: " + sent(b, c)
            VoiceEvent.FEEDBACK_GITHUB -> "Feedback (" + code(FeedbackKind.entries, a) + ") opened as a GitHub issue in the browser: about ${b * 100} characters" +
                (if (c == 1) " (cut to fit the link)" else "")
            VoiceEvent.FEEDBACK_TEXTED -> "Feedback (" + code(FeedbackKind.entries, a) + ") opened in the SMS app with your number: " + sent(b, c)
            VoiceEvent.FEEDBACK_ASKED -> "Feedback asked for by voice: " + code(FeedbackKind.entries, a) + (if (b == 1) " · with words after the phrase" else if (b == 2) " · \"that didn't work\": kept for a report" else if (b == 3) " · \"that didn't work\" to an answer: kept, and the model answered" else "") +
                (if (c == 1) " · phone locked: nothing opened" else "")
            VoiceEvent.ROUTINE_TRIGGER -> "Routine trigger: " + code(TriggerKind.entries, a) + " · " + count(b, "routine") + " started" +
                (if (c > 0) " · $c not started" else "")
            VoiceEvent.ALARM_END -> "Clock alarm ended: " + code(AlarmEnd.entries, a) + (if (b > 0) " after $b min" else "")
            VoiceEvent.ROUTINE_SKIPPED -> "Routine not run after " + code(TriggerKind.entries, b) + ": " + code(SkipWhy.entries, a) + (if (c > 1) " ($c times in a minute)" else "")
            VoiceEvent.ROUTINE_RUN -> "Routine ran: " + count(a, "step") + (if (b > 0) " · $b left for you" else "") + " · " + secs(c)
            VoiceEvent.ROUTINE_STEP -> "Routine step: " + code(StepCode.entries, a) + " · " + code(StepGo.entries, b) + (if (c == 1) " · didn't work" else "")
            VoiceEvent.BRIEF_SPOKEN -> "Morning brief: " + count(a, "line") + " said" + (if (b > 0) " · $b kept for the unlock" else "") + " · $c characters"
            VoiceEvent.READY_TAPPED -> "Ready card tapped: " + (if (a == 0) "a routine that didn't run at its time" else code(StepCode.entries, a))
            VoiceEvent.ROUTINE_SPEECH -> "Routine speech: " + code(SpeechWay.entries, a) + (if (b == 1) " · phone locked" else "")
            VoiceEvent.ROUTINE_ALARM_SET -> if (a < 0) "Routine alarm: none to set" else
                "Routine alarm set for $a min from now (" + (if (b == 1) "exact" else "inexact") + ") · " + count(c, "routine")
            VoiceEvent.ROUTINE_MISSED -> "Routine time missed by $b min: " + code(MissedRun.entries, a)
            VoiceEvent.ROUTINE_COMMAND -> "Routine command: " + code(RoutineCommandCode.entries, a) + (if (b == 1) " · done" else "")
            VoiceEvent.BRIEF_CONTROL -> "While a routine spoke: " + (listOf("next", "skip", "repeat", "stop").getOrNull(a - 1) ?: "#$a")
            VoiceEvent.HEADSET_ENTRY -> "Headset button: " + code(EntryKind.entries, a) + (if (b == 1) " · locked" else "") + (if (c == 1) " · car mode" else "")
            VoiceEvent.HEADSET_ROUTE -> "Headset route up: " + code(MicRoute.entries, a) + " in $b ms"
            VoiceEvent.HEADSET_ROUTE_FAILED -> "Headset route failed: " + code(RouteFail.entries, a) + if (b == 1) " · listening on the phone" else " · session ended"
            VoiceEvent.OUTPUT_HELD -> "Sentence held (" + code(SessionKind.entries, b) + "): " + code(HoldWhy.entries, a) + (if (c > 0) " · device #$c" else "")
            VoiceEvent.BVRA_ACK -> (if (a == 1) "Headset told Robot listens" else "Headset not told (no Nearby devices permission)") + " · $b ms"
            VoiceEvent.DEVICE_PRESENCE -> (if (c == 2) "Car" else "Headset") + " device #$b " + if (a == 1) "connected" else "gone"
            VoiceEvent.PRIVATE_ASKED -> "Private headphones? device #$a: " + when (b) { 1 -> "yes"; 0 -> "no"; else -> "no answer" }
            VoiceEvent.BUTTON -> "Headset button: " + code(Gesture.entries, a) + " · " + code(ButtonAction.entries, b) + " while " + code(RobotPhase.entries, c)
            VoiceEvent.ANNOUNCE -> "Message in the headset: " + code(AnnounceCode.entries, a) + if (b == 1) " · read" else ""
            VoiceEvent.SPOKEN_CARD -> "Card by voice: " + code(CardVoiceCode.entries, a) + (if (b > 0) " · " + count(b, "answer") + " · " + code(AnswerCode.entries, c) else "")
            VoiceEvent.CAR_MODE -> "Car mode " + (if (a == 1) "on: " else "off: ") + code(CarWhy.entries, b)
            VoiceEvent.CAR_TRUSTED -> "Car mode's unlocked features " + (if (a == 1) "on: " else "off: ") + code(TrustEnd.entries, b)
            VoiceEvent.CAR_MIC -> "Microphone in the car: " + (if (a == 1) "question" else "wake phrase") + " · input type $b · peak $c dB"
            VoiceEvent.CAR_CALL -> "Call: " + code(CallWay.entries, a) + if (b == 1) " · emergency number" else ""
            VoiceEvent.CAR_REPLY -> (if (a == 1) "Reply handed to the app" else "Reply not sent: " + code(ReplyEnd.entries, b))
            VoiceEvent.CAR_DND -> "Driving Do Not Disturb " + (if (a == 1) "set" else "cleared") + if (b == 1) "" else " (Android didn't take it)"
            VoiceEvent.CAR_NAV -> "Car navigation: " + code(NavKind.entries, a)
            VoiceEvent.CAR_MUSIC -> "Car music: " + (listOf("play", "pause", "next", "previous").getOrNull(a - 1) ?: "#$a")
            VoiceEvent.HEADSET_END -> code(SessionKind.entries, c).replaceFirstChar { it.uppercase() } + " session ended: " + code(EndWhy.entries, a) + " after $b s"
            VoiceEvent.WEB_SEARCH -> "Web search with " + WebLogNumbers.service(a) + ": $b results in $c ms"
            VoiceEvent.WEB_PAGES -> "Pages read for the answer: $a" + (if (b % 10 > 0) " · ${b % 10} skipped (" + WebLogNumbers.skip(b / 10) + ")" else "") + " · $c ms"
            VoiceEvent.WEB_ANSWER -> "Answer from the web: about ${a * 10} tokens in, $b out · first words after $c ms"
            VoiceEvent.WEB_FAILED -> "Web search failed: " + WebLogNumbers.fail(a) + (if (b > 0) " (" + WebLogNumbers.service(b) + ")" else "")
            VoiceEvent.BROWSER_SEARCH -> "Search opened in your browser: " + WebLogNumbers.engine(a) + (if (b == 2) " · the model's words" else " · your words") +
                if (c == 1) " · web search off" else ""
            VoiceEvent.PAGE_SUMMARY -> "Page summary: " + (PageSumEnd.entries.firstOrNull { it.code == a }?.name?.lowercase()?.replace('_', ' ') ?: "code $a") +
                (if (b / 10 > 0) " · from " + (PageSummaryRouter.From.entries.getOrNull(b / 10 - 1)?.name?.lowercase()?.replace('_', ' ') ?: "?") else "") +
                " · ${b % 10} parts · $c s"
        }
    }

    /** "about 3400 characters · with the problem report, the voice log". */
    private fun sent(hundreds: Int, bits: Int): String = "about ${hundreds * 100} characters · with " + Diagnostic.words(bits)

    private val THERMAL = listOf("none", "light", "moderate", "severe", "critical", "emergency", "shutdown")

    /** Android's PowerManager thermal status in words. */
    fun thermal(status: Int): String = THERMAL.getOrNull(status) ?: "#$status"

    /** "now", "12 s ago", "3 min ago", "2 h ago", "4 d ago". */
    fun ago(ms: Long): String = when {
        ms < 5_000 -> "now"
        ms < 60_000 -> "${ms / 1000} s ago"
        ms < 3_600_000 -> "${ms / 60_000} min ago"
        ms < 86_400_000 -> "${ms / 3_600_000} h ago"
        else -> "${ms / 86_400_000} d ago"
    }

    fun clock(time: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
        CLOCK_FORMAT.format(java.time.Instant.ofEpochMilli(time).atZone(zone))

    private val CLOCK_FORMAT = java.time.format.DateTimeFormatter.ofPattern("MMM d HH:mm:ss", Locale.US)

    /**
     * The Copy button's text: newest first, plain, with clock and relative times. Wake phrases by number only (0.7): what
     * leaves the screen never holds a phrase's words, which the screen alone shows beside its number.
     */
    fun plain(newestFirst: List<VoiceLogEntry>, now: Long, title: String, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
        buildString {
            append(title).append(" · ").append(newestFirst.size).append(" events, newest first · copied ").append(clock(now, zone)).append('\n')
            for (e in newestFirst) append(clock(e.time, zone)).append("  (").append(ago(now - e.time)).append(")  ").append(describe(e)).append('\n')
        }
}
