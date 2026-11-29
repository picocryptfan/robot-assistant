// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core

import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.Msg
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.RoutineStrings
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

// Pure. What a routine's step may do without you, before the existing ApprovalGate, and what
// the morning brief may say on the lock screen (§2.4, §2.6). A routine never asks a model which action to take, so the
// rules depend only on the step's class, who started the run, the lock, and settings.

/** A step's class for a run nobody asked for. The editor shows [badge] beside each step. */
enum class StepClass(private val msg: Msg) {
    /** The brief, a fixed sentence: spoken, with the lock filter. */
    SPEAK(RoutineStrings.runsByItself),
    /** The calendar, notes, phone status, brief reminders, unread count (0.7): personal, so locked only at "Everything". */
    READ_LOCAL(RoutineStrings.runsByItself),
    /** The weather: only if routines may go online and the save card listed the service ("goes online: Open-Meteo"). */
    READ_ONLINE(RoutineStrings.runsByItself),
    /** Timers, alarms, the flashlight, a note with fixed text; locked only those that work on the lock screen. */
    LOCAL_ACTION(RoutineStrings.runsByItself),
    /** Opening an app or a draft, maps, a new event: never unattended, a Ready card you tap. */
    NEEDS_YOU(RoutineStrings.waitsForYou),
    /** Freeing memory or storage, deleting, Ask Claude, anything that sends personal content to a helper. */
    NEVER(RoutineStrings.notOffered),
    ;

    /** 1.1: the editor's badge without a language yet; [badge] is its English. */
    val badgeText: Phrase get() = msg()
    val badge: String get() = badgeText.en()
}

/** Who started the run. */
enum class RunOrigin {
    /** A trigger fired. */
    UNATTENDED,
    /** "Run my evening routine", or Run now: exactly what a typed command would get from ApprovalGate. */
    ASKED,
    /** You tapped a Ready card: the same as [ASKED]. */
    READY_TAP,
}

/** What happens to one step. Also a voice log code (144 ROUTINE_STEP, b). */
enum class StepGo(override val id: Int, override val title: String) : LogCode {
    RUN(1, "ran"),
    /** Run, but say only its public part: the weather without the town, the brief at the lock level. */
    RUN_PUBLIC(2, "ran, public part only"),
    /** Held until you unlock ("Unlock to hear your day"). */
    WAIT_UNLOCK(3, "held until unlock"),
    /** A Ready card and a notification; the tap runs it through ApprovalGate. */
    READY(4, "ready card"),
    /** You are there (asked or tapped): ApprovalGate shows its card. */
    CONFIRM(5, "card"),
    /** "Routines may go online by themselves" is off: "Weather skipped: routines may not go online". */
    SKIP_OFFLINE(6, "skipped: may not go online"),
    /** The routine's save card didn't list this online service. */
    SKIP_NO_CONSENT(7, "skipped: online use not agreed"),
    /** Off in Settings › Actions. */
    DISABLED(8, "off in settings"),
    /** Never done by a routine. */
    NEVER(9, "never offered"),
}

/** Why a routine didn't run when its trigger came, for the voice log (142 ROUTINE_SKIPPED, a). */
enum class SkipWhy(override val id: Int, override val title: String) : LogCode {
    LOCKED(1, "locked"), OFFLINE_NOT_ALLOWED(2, "may not go online"), NO_ASSISTANT(3, "Robot isn't the assistant"),
    QUIET_HOURS(4, "outside its hours or days"), ALREADY_RAN(5, "already ran today"), DUPLICATE(6, "same trigger twice"),
    OFF(7, "switched off"), MISSED(8, "missed its time"), OUTSIDE_ALARM_WINDOW(9, "alarm outside its hours"),
    /** 0.8 review: an ALARM_ALERT that wasn't Clock's alarm (AlarmCheck): ignored. */
    NOT_CLOCKS_ALARM(10, "not Clock's own alarm, ignored"),
}

/** Routines › Morning brief › "On the lock screen". */
enum class BriefLock(val id: String, private val msg: Msg) {
    TIME_WEATHER("time_weather", RoutineStrings.lockTimeWeather),
    EVERYTHING("everything", RoutineStrings.lockEverything),
    NOTHING("nothing", RoutineStrings.lockNothing);

    /** 1.1: Settings' words without a language yet; [title] is their English. */
    val text: Phrase get() = msg()
    val title: String get() = text.en()

    companion object {
        fun of(id: String?): BriefLock = entries.firstOrNull { it.id == id } ?: TIME_WEATHER
    }
}

/**
 * The routine and brief settings, with their defaults. 0.8 keeps them in their own small file,
 * files/robot/routine_settings.json ([RoutineSettingsCodec], RoutineStore), not in settings.json (whose schema stays as
 * it is). "Personal answers only in private headphones" comes with headset mode (OutputGuard).
 */
data class RoutineSettings(
    /** Safety & privacy › "Routines can run while the phone is locked" (on). Off: a locked phone holds every step. */
    val runLocked: Boolean = true,
    /** Safety & privacy › "Routines may go online by themselves" (on): only the services each routine's card listed. */
    val online: Boolean = true,
    /** `briefEnabled`: off until you set the brief up. */
    val briefEnabled: Boolean = false,
    /** `briefItems`, in the order spoken. */
    val briefItems: List<BriefItem> = BriefItem.DEFAULTS,
    /** Idea 33: the parts you left out from the home page's card (none); Settings › Routines puts them back. */
    val briefLeftOut: Set<BriefItem> = emptySet(),
    /** `briefLock`. */
    val briefLock: BriefLock = BriefLock.TIME_WEATHER,
    /** `briefFinishOnUnlock`: the held part continues when you unlock soon after ([RoutineGate.resumes]). */
    val finishOnUnlock: Boolean = true,
    /** `briefLang`: null follows the phone. */
    val briefLang: Lang? = null,
    /** `briefPrepare`: "Get ready while the alarm rings" (weather and the voice loaded on ALARM_ALERT). */
    val briefPrepare: Boolean = true,
    /** `clockSilenceMinutes`: Clock's auto-silence (not readable from Clock), for telling a missed alarm. */
    val clockSilenceMinutes: Int = 10,
    /** week-fixes: the Clock app chosen in Settings (a package name); null: the phone's default (core AlarmClocks). */
    val clockApp: String? = null,
    /** `alarmWindow`: the default hours of a "when I turn off my alarm" trigger. */
    val alarmWindow: TimeWindow = TimeWindow.ALARM,
    /** `briefTrigger`: when the built-in brief runs once you turn it on (BriefRoutine); its alarm hours are [alarmWindow]. */
    val briefTrigger: RoutineTrigger = RoutineTrigger.AlarmDismissed(),
    /** `briefTriggerBefore`: the trigger "Read my day after my morning alarm" replaced, back when it is turned off (TodayAlarm). */
    val briefTriggerBefore: RoutineTrigger? = null,
    /** `briefOutput`: where the brief speaks. */
    val briefOutput: RoutineOutput = RoutineOutput.HEADSET_OR_SPEAKER,
    /** The brief's card listed Open-Meteo when you turned it on: its weather may go online by itself ([Routine.online]). */
    val briefOnline: Boolean = false,
)

object RoutineGate {
    /** A held part of the brief continues at an unlock within this long ("Finish when I unlock"). */
    val FINISH: Duration = Duration.ofMinutes(15)

    fun classOf(step: RoutineStep): StepClass = when (step) {
        RoutineStep.Brief, is RoutineStep.Say -> StepClass.SPEAK
        RoutineStep.Reminders, RoutineStep.Messages -> StepClass.READ_LOCAL
        is RoutineStep.Tool -> classOf(step.action.tool)
    }

    fun classOf(tool: ToolName): StepClass = when (tool) {
        ToolName.READ_CALENDAR, ToolName.FIND_NOTES, ToolName.PHONE_STATUS, ToolName.LOOKUP_CONTACT -> StepClass.READ_LOCAL
        ToolName.WEATHER -> StepClass.READ_ONLINE
        ToolName.SET_TIMER, ToolName.SET_ALARM, ToolName.FLASHLIGHT, ToolName.ADD_NOTE -> StepClass.LOCAL_ACTION
        ToolName.OPEN_APP, ToolName.MAPS_SEARCH, ToolName.MAPS_NAVIGATE, ToolName.SEND_TEXT, ToolName.DRAFT_EMAIL, ToolName.ADD_EVENT -> StepClass.NEEDS_YOU
        // 0.8: a routine never phones anyone. 0.9: a web search answers a question you ask; a routine never sends one by itself,
        // and never runs a Termux command or script (nobody is there to check its card).
        ToolName.FREE_MEMORY, ToolName.FREE_STORAGE, ToolName.ASK_HELPER, ToolName.REMEMBER, ToolName.FORGET, ToolName.CALL,
        ToolName.WEB_SEARCH, ToolName.TERMUX_SCRIPT, ToolName.TERMUX_COMMAND, ToolName.BROWSER_SEARCH -> StepClass.NEVER
        // 1.4: a routine never searches or reads Robot Files (it may run on the lock screen, where files never show).
        ToolName.FIND_FILES, ToolName.READ_FILE -> StepClass.NEVER
        // 1.4: a routine never adds to your lists through the model's tool (a routine may run on the lock screen).
        ToolName.ADD_TO_LIST -> StepClass.NEVER
        // Skills connections (C4, D9): a routine never reaches a connection or hands off to an app until 1.3's routines as skills.
        ToolName.CONNECTION, ToolName.HAND_OFF -> StepClass.NEVER
        // The everyday set: a routine has no sum to work out (its words are fixed); "calculate" is the model's, in a turn.
        ToolName.CALCULATE -> StepClass.NEVER
        // 1.5: a routine never asks another Robot (nobody is there to check its card).
        ToolName.ASK_ROBOT -> StepClass.NEVER
    }

    /**
     * auto-open-plan §3: a triggered open step runs without its Ready card only for an app its save card ticked ([Routine.opens],
     * by package), at Just do it, on an unlocked phone with the screen on: nothing opens over the lock screen or in a pocket.
     * The runner checks again that the app it finds is still that package.
     */
    fun opens(step: RoutineStep, locked: Boolean, screenOn: Boolean, routine: Routine, settings: RobotSettings): Boolean {
        val open = (step as? RoutineStep.Tool)?.action as? Action.OpenApp ?: return false
        // routines.json keeps no key: a step as saved goes on with any tick, and the runner opens only a ticked package it finds.
        val pkg = open.key?.substringBefore('/')?.takeIf { it.isNotBlank() }
        val ticked = if (open.key == null) routine.opens.isNotEmpty() else pkg != null && pkg in routine.opens
        return !locked && screenOn && ticked && settings.approval(ToolName.OPEN_APP) == Approval.AUTO
    }

    /** The steps the editor offers ("Do"): everything but [StepClass.NEVER]. */
    fun offered(tool: ToolName): Boolean = classOf(tool) != StepClass.NEVER

    /**
     * What [step] of [routine] does, run from [origin] with the phone [locked] or not.
     *
     * - [StepClass.NEVER]: never, from any origin. Off in Settings › Actions: not done.
     * - [RunOrigin.ASKED] and [RunOrigin.READY_TAP]: the brief and the routine-only reads follow the brief's lock level;
     *   a tool goes through ApprovalGate with `asked = true` and `content = false`, as a typed command would.
     * - [RunOrigin.UNATTENDED]: [StepClass.NEEDS_YOU] becomes a Ready card. Locked with "Routines can run while the phone
     *   is locked" off, or the routine's "Wait for unlock": held. A tool at "Ask first" becomes a Ready card (nobody is
     *   there to answer a card). Then by class: online reads need the online switch and the service on the save card, and
     *   locked say only their public part (the weather without the town); local reads wait for an unlock unless the lock
     *   level is "Everything"; local actions locked run only if they work on the lock screen (timers and alarms by default);
     *   the brief follows the lock level, a fixed sentence counts as personal.
     */
    fun decide(step: RoutineStep, origin: RunOrigin, locked: Boolean, routine: Routine, settings: RobotSettings,
        rs: RoutineSettings = RoutineSettings(), screenOn: Boolean = false): StepGo {
        val cls = classOf(step)
        if (cls == StepClass.NEVER) return StepGo.NEVER
        val tool = step.tool
        if (tool != null && settings.approval(tool) == Approval.OFF) return StepGo.DISABLED
        if (origin != RunOrigin.UNATTENDED) return asked(step, locked, settings, rs)
        if (cls == StepClass.NEEDS_YOU) return if (opens(step, locked, screenOn, routine, settings)) StepGo.RUN else StepGo.READY
        if (locked && (!rs.runLocked || routine.lock == RoutineLock.WAIT_FOR_UNLOCK)) return StepGo.WAIT_UNLOCK
        if (tool != null && settings.approval(tool) == Approval.ASK) return StepGo.READY
        return when (cls) {
            StepClass.READ_ONLINE -> when {
                !rs.online -> StepGo.SKIP_OFFLINE
                step.online !in routine.online -> StepGo.SKIP_NO_CONSENT
                !locked -> StepGo.RUN
                else -> byLevel(rs.briefLock)
            }
            StepClass.READ_LOCAL -> if (!locked || rs.briefLock == BriefLock.EVERYTHING) StepGo.RUN else StepGo.WAIT_UNLOCK
            StepClass.LOCAL_ACTION -> if (locked && tool !in settings.lockedTools) StepGo.WAIT_UNLOCK else StepGo.RUN
            StepClass.SPEAK -> when {
                !locked -> StepGo.RUN
                step == RoutineStep.Brief -> byLevel(rs.briefLock)
                rs.briefLock == BriefLock.EVERYTHING -> StepGo.RUN
                else -> StepGo.WAIT_UNLOCK
            }
            StepClass.NEEDS_YOU, StepClass.NEVER -> error("handled above")
        }
    }

    private fun asked(step: RoutineStep, locked: Boolean, settings: RobotSettings, rs: RoutineSettings): StepGo {
        if (step is RoutineStep.Tool) return when (ApprovalGate.decide(step.action.tool, locked, settings, asked = true, content = false)) {
            GateDecision.RUN -> StepGo.RUN
            GateDecision.CONFIRM -> StepGo.CONFIRM
            GateDecision.NEEDS_UNLOCK -> StepGo.WAIT_UNLOCK
            GateDecision.DISABLED -> StepGo.DISABLED
        }
        return when {
            !locked -> StepGo.RUN
            step == RoutineStep.Brief -> byLevel(rs.briefLock)
            rs.briefLock == BriefLock.EVERYTHING -> StepGo.RUN
            else -> StepGo.WAIT_UNLOCK
        }
    }

    private fun byLevel(level: BriefLock): StepGo = when (level) {
        BriefLock.EVERYTHING -> StepGo.RUN
        BriefLock.TIME_WEATHER -> StepGo.RUN_PUBLIC
        BriefLock.NOTHING -> StepGo.WAIT_UNLOCK
    }

    /**
     * Whether the brief in [routine] may fetch the weather by itself: null when it may, else why not (the brief then says
     * so and goes on). Asked by you, it may (you are there; ApprovalGate's own rules apply to the fetch).
     */
    fun briefWeather(routine: Routine, origin: RunOrigin, rs: RoutineSettings): BriefWeatherMissing? = when {
        origin != RunOrigin.UNATTENDED -> null
        !rs.online -> BriefWeatherMissing.NOT_ONLINE
        OnlineUse.OPEN_METEO !in routine.online -> BriefWeatherMissing.NOT_ONLINE
        else -> null
    }

    /**
     * The held part of a run continues at an unlock at [unlockAt]: with "Finish when I unlock" on, within [FINISH] of
     * [heldAt] for the rest of a brief, or the same day for a whole routine held from the start (a missed alarm: "the
     * first unlock after the alarm time").
     */
    fun resumes(heldAt: ZonedDateTime, unlockAt: ZonedDateTime, finishOnUnlock: Boolean, whole: Boolean = false): Boolean = when {
        !finishOnUnlock || unlockAt.isBefore(heldAt) -> false
        whole -> unlockAt.withZoneSameInstant(heldAt.zone).toLocalDate() == heldAt.toLocalDate()
        else -> Duration.between(heldAt, unlockAt) <= FINISH
    }
}

// ---------------------------------------------------------------------------------------------- the brief on the lock screen

/** The brief's parts, as spoken and as held for an unlock. [placeName]: the weather may name the town. */
data class BriefPlan(val spoken: List<BriefItem>, val held: List<BriefItem>, val placeName: Boolean) {
    /** "Unlock to hear your day" ends the spoken part when something personal waits. */
    val unlockLine: Boolean get() = held.any { it != BriefItem.CLOSING }
}

object BriefPrivacy {
    /** Said on the lock screen at "Time and weather": the greeting with the time and date, the weather without the town. */
    val PUBLIC: Set<BriefItem> = setOf(BriefItem.GREETING, BriefItem.WEATHER)

    /**
     * Which of [items] are spoken now and which wait for an unlock. Unlocked, or at "Everything": all of them, the town
     * included. Locked at "Time and weather": the greeting and the weather without the town; the calendar, reminders and
     * messages wait (the design allows the bare unread count once 0.7 exists; until then it waits too), and the closing
     * goes with the held part. Locked at "Nothing until I unlock": all of it waits.
     */
    fun plan(all: List<BriefItem>, locked: Boolean, level: BriefLock): BriefPlan {
        // 1.4: Robot Files' part is never said on a locked phone, whatever the level (files-1.4-plan.md §5.3), nor held for the
        // unlock here: its key needs the phone unlocked, so the routine reads it again then (RoutineRunner).
        // 1.5 L6: nor Robot to Robot's (its view needs the phone unlocked, §4.4).
        // Today H5: nor the page's lists and note, which the page itself shows only unlocked. today-h7-fix 5: the news follows
        // the level as the day line does (said at "Everything", else held for the unlock); under someone else's phone lock
        // RoutineRunner never reads it.
        val items = if (locked) all.filter { it != BriefItem.FILES && it != BriefItem.LINK && it != BriefItem.LISTS && it != BriefItem.NOTE } else all
        return planOf(items, locked, level)
    }

    private fun planOf(items: List<BriefItem>, locked: Boolean, level: BriefLock): BriefPlan = when {
        !locked || level == BriefLock.EVERYTHING -> BriefPlan(items, emptyList(), placeName = true)
        level == BriefLock.NOTHING -> BriefPlan(emptyList(), items, placeName = false)
        else -> {
            val now = items.filter { it in PUBLIC }
            val later = items.filter { it !in PUBLIC && it != BriefItem.CLOSING }
            val closing = items.filter { it == BriefItem.CLOSING }
            if (later.isEmpty()) BriefPlan(now + closing, emptyList(), placeName = false)
            else BriefPlan(now, later + closing, placeName = false)
        }
    }
}

// ---------------------------------------------------------------------------------------------- Ready cards

/**
 * A step that waited for you ([StepGo.READY]): `routines/ready.json`. Personal: never shown on the lock screen with
 * details ([ReadyCards.publicLine]); it expires at the end of [day]. [missed]: instead of one step, the whole routine
 * didn't run at that time (MissedRun.OFFER, after Doze or a reboot): the tap runs it ([step] is then its first step).
 */
data class ReadyCard(val routineId: String, val routineName: String, val step: RoutineStep, val created: Long, val day: LocalDate,
    val missed: java.time.LocalTime? = null) {
    /**
     * "Your “Leaving work” routine is ready to: Search Organic Maps for “home”. Tap to do it." / "Your “Morning” routine
     * didn't run at 07:00. Tap to run it now."
     */
    fun text(): String = phrase().en()

    /** 1.1: [text] without a language yet (the built-in brief's name in it too: « Résumé du matin »). */
    fun phrase(): Phrase = Phrase.join(line(), if (missed != null) RoutineStrings.tapToRunNow() else RoutineStrings.tapToDoIt())

    /** [phrase] without "Tap to …": Settings' Ready list, whose rows say it under the line. */
    fun line(): Phrase {
        val name = RoutineTexts.name(routineId, routineName)
        return if (missed != null) RoutineStrings.readyMissed("name" to name, "time" to EventText.clock(missed.hour, missed.minute))
        else RoutineStrings.readyStep("name" to name, "step" to step.summary())
    }


    /** Names this card in a tap (a notification's, Settings' Ready list): stable for as long as it waits. */
    val key: String get() = "$routineId|$created|" + (missed?.toString() ?: step.code.id.toString())
}

object ReadyCards {
    const val MAX = 20
    const val VERSION = 1

    /** The notification's public version (and its text on the lock screen). */
    fun publicLine(n: Int): String = publicText(n).en()

    /** 1.1: [publicLine] without a language yet. */
    fun publicText(n: Int): Phrase = RoutineStrings.readyCount(n)

    /** The cards still due on [today]. */
    fun live(cards: List<ReadyCard>, today: LocalDate): List<ReadyCard> = cards.filter { it.day == today }

    /**
     * A tap on [card] whose step the gate answers [go] (RoutineGate.decide with [RunOrigin.READY_TAP]) leaves the card
     * waiting: its step needs the unlock (a tap on the lock screen, where the notification's tap needs none), so it stays
     * for after the unlock instead of being used up by a tap that can't do it.
     */
    fun keptOnTap(card: ReadyCard, go: StepGo): Boolean = card.missed == null && go == StepGo.WAIT_UNLOCK

    /** [cards] with [card] added (expired ones gone, the same step of the same routine once, at most [MAX]). */
    fun add(cards: List<ReadyCard>, card: ReadyCard, today: LocalDate): List<ReadyCard> =
        (live(cards, today).filterNot { it.routineId == card.routineId && it.step == card.step && it.missed == card.missed } + card).takeLast(MAX)

    /**
     * The silent notification after a run, only when a step was held or failed ("Ran “Leaving work” · 2 done, 1 ready");
     * null when everything ran.
     */
    fun runSummary(name: String, done: Int, ready: Int, held: Int, failed: Int): String? = runSummaryText(Phrase.plain(name), done, ready, held, failed)?.en()

    /** 1.1: [runSummary] without a language yet ([name]: the routine's, the built-in brief's in the reader's language). */
    fun runSummaryText(name: Phrase, done: Int, ready: Int, held: Int, failed: Int): Phrase? {
        if (ready == 0 && held == 0 && failed == 0) return null
        val parts = listOfNotNull(RoutineStrings.nDone(done), ready.takeIf { it > 0 }?.let { RoutineStrings.nReady(it) },
            held.takeIf { it > 0 }?.let { RoutineStrings.nWaitingUnlock(it) }, failed.takeIf { it > 0 }?.let { RoutineStrings.nFailed(it) })
        return RoutineStrings.ranSummary("name" to name, "counts" to Phrase.Join(parts, ", "))
    }

    fun encode(cards: List<ReadyCard>): String = JSONObject().put("v", VERSION).put("cards", JSONArray().apply {
        for (c in cards) put(JSONObject().put("routine", c.routineId).put("name", c.routineName).put("step", RoutineCodec.step(c.step))
            .put("created", c.created).put("day", c.day.toString()).apply { c.missed?.let { put("missed", it.toString()) } })
    }).toString()

    /** The cards that can be read (a damaged one is left out; a damaged or newer file gives none). */
    fun decode(json: String?): List<ReadyCard> = try {
        val o = JSONObject(json ?: return emptyList())
        if ((o.opt("v") as? Number)?.toInt() != VERSION) return emptyList()
        val a = o.getJSONArray("cards")
        (0 until a.length()).mapNotNull { i ->
            val c = a.optJSONObject(i) ?: return@mapNotNull null
            val step = c.optJSONObject("step")?.let(RoutineCodec::step) ?: return@mapNotNull null
            if (RoutineGate.classOf(step) == StepClass.NEVER) return@mapNotNull null
            ReadyCard(RoutineCodec.str(c, "routine")?.takeIf(RoutineCheck::validId) ?: return@mapNotNull null,
                RoutineCodec.str(c, "name") ?: return@mapNotNull null, step, RoutineCodec.long(c, "created") ?: return@mapNotNull null,
                RoutineCodec.date(RoutineCodec.str(c, "day")) ?: return@mapNotNull null,
                if (c.has("missed")) RoutineCodec.time(RoutineCodec.str(c, "missed")) ?: return@mapNotNull null else null)
        }
    } catch (_: Exception) { emptyList() }
}
