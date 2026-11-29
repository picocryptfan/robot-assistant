// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui

import app.heyrobot.ui.car.CarButton
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import app.heyrobot.ui.common.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.heyrobot.core.NearestAnswer
import app.heyrobot.core.Approval
import app.heyrobot.core.BargeRun
import app.heyrobot.core.BargeTestResult
import app.heyrobot.core.BrainModel
import app.heyrobot.core.CalendarInfo
import app.heyrobot.core.GpuFailure
import app.heyrobot.core.ModelCatalogue
import app.heyrobot.core.ModelFormat
import app.heyrobot.core.ModelProblem
import app.heyrobot.core.Phone
import app.heyrobot.core.ModelStatus
import app.heyrobot.core.RepairWhen
import app.heyrobot.core.Note
import app.heyrobot.core.OwnModel
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.ModelTerms
import app.heyrobot.core.SettingsPage
import app.heyrobot.core.TextApp
import app.heyrobot.core.ToolGroup
import app.heyrobot.core.ToolName
import app.heyrobot.core.StoredConversation
import app.heyrobot.core.VoiceBench
import app.heyrobot.core.VoiceBundle
import app.heyrobot.core.VoiceEngineStatus
import app.heyrobot.core.feedback.FeedbackEntry
import app.heyrobot.core.feedback.FeedbackKind
import app.heyrobot.core.AppCrash
import app.heyrobot.core.AppExit
import app.heyrobot.core.DownloadPolicy
import app.heyrobot.core.readOrNull
import app.heyrobot.sys.HeadsUpAlarms
import app.heyrobot.sys.BackupClipboard
import app.heyrobot.sys.AppPages
import app.heyrobot.sys.ShowNonces
import app.heyrobot.sys.Assistant
import app.heyrobot.sys.AssistantFacts
import app.heyrobot.sys.Calendars
import app.heyrobot.sys.HelperKeyFiles
import app.heyrobot.sys.HelperWindow
import app.heyrobot.sys.Cmd
import app.heyrobot.sys.NearestAnswers
import app.heyrobot.sys.ConversationStore
import app.heyrobot.sys.ModelStore
import app.heyrobot.sys.RecognizerKeeper
import app.heyrobot.sys.RoutineIntents
import app.heyrobot.update.Updater
import app.heyrobot.sys.NotesFiles
import app.heyrobot.sys.Paths
import app.heyrobot.sys.FeedbackClipboard
import app.heyrobot.sys.Problems
import app.heyrobot.sys.SettingsIntents
import app.heyrobot.sys.SettingsStore
import app.heyrobot.sys.Transcripts
import app.heyrobot.sys.VoiceprintFiles
import app.heyrobot.core.ConvEntry
import app.heyrobot.sys.VoiceModelStore
import app.heyrobot.sys.MtModelStore
import app.heyrobot.core.MtBundle
import app.heyrobot.ui.common.RIcons
import app.heyrobot.ui.common.filterObscuredTouches
import app.heyrobot.ui.guide.PhoneGuideStores
import app.heyrobot.ui.guide.SetupGuideScreen
import app.heyrobot.sys.SetupGuideStore
import app.heyrobot.core.guide.SetupGuide
import app.heyrobot.core.guide.GuideStep
import app.heyrobot.ui.settings.AppRoutes
import app.heyrobot.ui.settings.HandsFreeNoticeLine
import app.heyrobot.ui.settings.SettingsNav
import app.heyrobot.ui.settings.SettingsRoot
import app.heyrobot.ui.settings.SettingsRoutes
import app.heyrobot.ui.settings.SetupScreen
import app.heyrobot.ui.settings.rememberPageStack
import app.heyrobot.ui.theme.RobotTheme
import android.content.Context
import app.heyrobot.R
import app.heyrobot.core.i18n.AndroidPath
import app.heyrobot.core.i18n.Msg
import app.heyrobot.core.i18n.UiStrings
import app.heyrobot.sys.AppLanguage
import app.heyrobot.ui.theme.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// MAIN (UI) PROCESS. Must never load sherpa-onnx or LiteRT: no reference to the assistant package, the
// voice or brain engine modules (ProcessIsolationTest). The assistant itself lives in the :voice process;
// this app opens it with Activity.showAssist and talks to it through files and Cmd broadcasts.

class MainActivity : ComponentActivity() {
    /**
     * Where the last intent asked the app to open: Robot Notes (the "Robot Notes" launcher entry, an activity-alias of
     * this activity) or the permission screen (a card's "Allow" in the panel). Read once by the UI, then cleared.
     */
    val route = mutableStateOf<String?>(null)

    /** The page car mode opened, from the intent, so it holds through a rotation; any other way in clears it. */
    val carPage = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // fix-bug-card-14-c Low 2: the bug card's hand, kept only when Robot itself launched this (recreated, the one taken stays).
        app.heyrobot.sys.FeedbackFiles.takeHand(intent, if (savedInstanceState != null) android.os.Process.INVALID_UID
            else try { launchedFromUid } catch (_: Throwable) { android.os.Process.INVALID_UID })
        if (savedInstanceState == null) route.value = routeOf(intent, when {
            android.os.Build.VERSION.SDK_INT >= 35 -> initialCaller.uid
            android.os.Build.VERSION.SDK_INT >= 34 -> launchedFromUid
            else -> null
        })
        if (savedInstanceState == null && CarButton.take(intent)) CarButton.open(this)?.let { route.value = it }
        carPage.value = AppRoutes.fromCar(intent)
        // F115: a tap on Yes, Allow or Delete here must be yours: none goes through while another app's window covers this one.
        window.filterObscuredTouches()
        setContent { RobotTheme { RobotAppUi(this) } }
        // The speech recognizer setting that keeps Robot the assistant at the next restart (only with the adb grant).
        val app = applicationContext
        Thread({
            try {
                RecognizerKeeper.flushPending(app)
                RecognizerKeeper.check(app, RepairWhen.APP)
            } catch (_: Throwable) {}
            // The updater's daily check, scheduled if Settings › Updates has it on.
            try { Updater.onAppOpen(app) } catch (_: Throwable) {}
            // The calendar heads-up, if it is on and calendar access came from Android's settings since.
            HeadsUpAlarms.arm(app)
        }, "robot-recognizer").start()
    }

    /** 0.7: Send feedback's Copy is cleared 60 s on if unchanged; the clipboard can be read only while Robot has the focus. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            FeedbackClipboard.check(this)
            BackupClipboard.check(this)
        }
    }

    /** Phone lock: during a lock, :lock's gate is told Robot's app is in front (ui/settings PhoneLockPages). */
    override fun onResume() {
        super.onResume()
        app.heyrobot.ui.settings.PhoneLockPages.resumed(this)
    }

    override fun onPause() {
        app.heyrobot.ui.settings.PhoneLockPages.paused()
        super.onPause()
    }

    /**
     * FX1 (files-1.4-review.md finding 9): hidden drawers shown with your PIN go out of sight again when Robot leaves the
     * screen, as at screen-off and after 10 minutes (sys/TravelReveal); a rotation isn't leaving. Phone lock's edit session
     * ends then too (§8.2), unless Robot's own code pad is what covers this window.
     */
    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        app.heyrobot.sys.TravelReveal.end()
        app.heyrobot.ui.settings.PhoneLockPages.left(this)
    }

    /** Low 9: the uid that sent the new intent (Android 15 and up), read once by [onNewIntent]. */
    private var newCaller: Int? = null

    override fun onNewIntent(intent: Intent) {
        // Android 14 doesn't say who sent it: a hand that comes this way is dropped (the card says the turn isn't included).
        app.heyrobot.sys.FeedbackFiles.takeHand(intent, android.os.Process.INVALID_UID)
        super.onNewIntent(intent)
        setIntent(intent)
        route.value = routeOf(intent, newCaller)
        newCaller = null
        if (CarButton.take(intent)) CarButton.open(this)?.let { route.value = it }
        carPage.value = AppRoutes.fromCar(intent)
    }

    /** fix-bug-card-14-c Low 2: from Android 15, who sent [intent]: the bug card's hand is kept only from Robot itself. */
    @androidx.annotation.RequiresApi(35)
    override fun onNewIntent(intent: Intent, caller: android.app.ComponentCaller) {
        newCaller = caller.uid
        app.heyrobot.sys.FeedbackFiles.takeHand(intent, try { caller.uid } catch (_: Throwable) { android.os.Process.INVALID_UID })
        super.onNewIntent(intent, caller)
    }

    /** The pages other screens and apps may open (ui/settings AppRoutes). */
    private fun routeOf(i: Intent?, uid: Int?): String? = AppRoutes.of(i, uid?.let { it == android.os.Process.myUid() })

    /**
     * 0.8: opens the panel to run a routine or show a Ready card ([key]: sys RoutineIntents' show argument). 1.0 (ipc-1):
     * through the :voice trampoline, which asks the assistant service to show it: the panel drops these arguments from any
     * app's showAssist.
     */
    fun routine(key: String, value: String): Boolean = panel(key, value)

    /**
     * Opens the assistant panel (Robot must be the digital assistant). [conversation] continues a saved one (through the
     * :voice trampoline, as [routine]); Talk to Robot is a plain showAssist with Robot's single-use nonce (sys ShowNonces).
     */
    fun talk(conversation: String? = null): Boolean = if (conversation != null) panel("robot_conversation", conversation) else try {
        showAssist(Bundle().apply {
            putString("robot_source", "app")
            putString("robot_nonce", ShowNonces.mint(this@MainActivity))
        })
    } catch (_: Throwable) { false }

    /** The :voice process's PanelLaunchActivity (by class name: the main app doesn't load the assistant's code). */
    private fun panel(key: String, value: String): Boolean = try {
        startActivity(Intent().setClassName(packageName, "app.heyrobot.assistant.PanelLaunchActivity").putExtra(key, value))
        true
    } catch (_: Throwable) { false }
}

/**
 * The tabs; [label]: their names, core UiStrings', as replies name them (1.1). 1.4 (files-1.4-plan.md Q1, the user's
 * default): Files takes the Model tab's place, and Model is a page of Settings (SettingsRoutes.MODEL), with nothing lost.
 * Today H3 (the user's answer of 3 Nov 2026): Calendar takes History's place; History is a page behind the clock icon at
 * the top of both homes, "show my history" and Settings › History. A saved HISTORY tab comes back as Home (Saver).
 */
enum class Tab(val label: Msg) {
    HOME(UiStrings.home), CALENDAR(UiStrings.calendar), NOTES(UiStrings.notes), FILES(UiStrings.files), SETTINGS(UiStrings.settings);

    /** The name in English. */
    val title: String get() = label().en()

    companion object {
        /** The open tab survives a recreation by its name; one this version doesn't have (1.3's Model) is Home. */
        val Saver: Saver<Tab, String> = Saver(save = { it.name }, restore = { n -> entries.firstOrNull { it.name == n } ?: HOME })
    }
}

sealed class Page {
    /** [people]: opened for a permission ("People, notes and calendar" first). */
    data class Setup(val people: Boolean = false) : Page()
    data class Conversation(val id: String) : Page()
    /** H3: your conversations, from the clock icon, "show my history" and Settings › History (a tab until H3). */
    data object History : Page()
    /** HS3: Quick access over whichever home you picked, from "show quick access". */
    data object Quick : Page()
    /** [id] null: a new note (until its first save gives it one). */
    data class NoteEdit(val id: String?) : Page()
    /** 1.4 Lists (LS5): a list's page, by the list's id. */
    data class ListPage(val id: String) : Page()
    /** Settings › Voice (0.2.3). */
    data object WakePhrases : Page()
    data object WakeTest : Page()
    data object VoiceLog : Page()
    /** Settings › Advanced › ADB fixes. */
    data object AdbFixes : Page()
    /** Settings › People (0.4.0), and one person ([id] null: a new one). */
    data object People : Page()
    data class PersonEdit(val id: String?) : Page()
    /** Settings › Safety & privacy (0.4.0). */
    data object Safety : Page()
    /** Settings › About › Licences (0.4.5), and one part's licence ([file]: one of its notices instead). */
    data object Licences : Page()
    data class Licence(val id: String, val file: String? = null) : Page()
    /** A Settings page by route (ui/settings/SettingsNav.kt; 0.4.x: "display"). */
    data class Settings(val route: String) : Page()
    /** 0.5.0: the Transcripts library, one transcript (and the line a search found), Settings › Conversation. */
    data object Transcripts : Page()
    data class Transcript(val id: String, val line: Int? = null) : Page()
    data object ConversationSettings : Page()
    /** Settings › Helpers (0.6.0), one helper's page, and "Add a helper". */
    data object Helpers : Page()
    data class Helper(val id: String) : Page()
    data object AddHelper : Page()
    /** 1.0: the setup guide (where it is, in setup_guide.json). */
    data object Guide : Page()
    /** 1.5: the features added after [from] (Settings › About: every version's). */
    data class WhatsNew(val from: String) : Page()

    companion object {
        /** The open page survives a recreation (rotation, dark mode, the process killed): "note:<id>", "setup:1"... */
        val Saver: Saver<Page?, String> = Saver(
            save = { p ->
                when (p) {
                    null -> ""
                    is Setup -> if (p.people) "setup:1" else "setup:0"
                    is Conversation -> "conv:${p.id}" // l10n: not text (saved route)
                    is NoteEdit -> "note:${p.id.orEmpty()}" // l10n: not text (saved route)
                    is ListPage -> "list:${p.id}" // l10n: not text (saved route)
                    WakePhrases -> "wake"
                    WakeTest -> "waketest"
                    VoiceLog -> "voicelog"
                    AdbFixes -> "adbfixes"
                    People -> "people"
                    History -> "history"
                    Quick -> "quick"
                    is PersonEdit -> "person:${p.id.orEmpty()}" // l10n: not text (saved route)
                    Safety -> "safety"
                    Licences -> "licences"
                    is Licence -> "licence:${p.id}|${p.file.orEmpty()}" // l10n: not text (saved route)
                    is Settings -> "settings:${p.route}" // l10n: not text (saved route)
                    Transcripts -> "transcripts"
                    is Transcript -> "transcript:${p.id}:${p.line ?: -1}" // l10n: not text (saved route)
                    ConversationSettings -> "convsettings"
                    Helpers -> "helpers"
                    is Helper -> "helper:${p.id}" // l10n: not text (saved route)
                    AddHelper -> "addhelper"
                    Guide -> "guide"
                    is WhatsNew -> "whatsnew:${p.from}" // l10n: not text (saved route)
                }
            },
            restore = { v ->
                when {
                    v.startsWith("setup:") -> Setup(v == "setup:1")
                    v.startsWith("conv:") -> Conversation(v.removePrefix("conv:"))
                    v.startsWith("note:") -> NoteEdit(v.removePrefix("note:").ifEmpty { null })
                    v.startsWith("list:") -> ListPage(v.removePrefix("list:"))
                    v == "wake" -> WakePhrases
                    v == "waketest" -> WakeTest
                    v == "voicelog" -> VoiceLog
                    v == "adbfixes" -> AdbFixes
                    v == "people" -> People
                    v == "history" -> History
                    v == "quick" -> Quick
                    v.startsWith("person:") -> PersonEdit(v.removePrefix("person:").ifEmpty { null })
                    v == "safety" -> Safety
                    v == "licences" -> Licences
                    v.startsWith("licence:") -> v.removePrefix("licence:").split('|', limit = 2).let { Licence(it[0], it.getOrNull(1)?.ifEmpty { null }) }
                    v.startsWith("settings:") -> Settings(v.removePrefix("settings:"))
                    v == "transcripts" -> Transcripts
                    v.startsWith("transcript:") -> v.split(':').let { Transcript(it[1], it.getOrNull(2)?.toIntOrNull()?.takeIf { n -> n >= 0 }) }
                    v == "convsettings" -> ConversationSettings
                    v == "helpers" -> Helpers
                    v.startsWith("helper:") -> Helper(v.removePrefix("helper:"))
                    v == "addhelper" -> AddHelper
                    v == "guide" -> Guide
                    v.startsWith("whatsnew:") -> WhatsNew(v.removePrefix("whatsnew:"))
                    else -> null
                }
            },
        )
    }
}

/** Live facts the screens show, refreshed every second while the app is in front. */
data class Snapshot(
    val facts: AssistantFacts? = null,
    /** The model Robot answers with: the one you chose when it is ready, else Fast (Home's "Get started"). */
    val model: ModelStatus = ModelStatus.MISSING,
    /** 0.4.7: this phone (core Phone): its chip decides which Fast it gets and whether Robot uses its TPU or its GPU. */
    val phone: Phone = Phone("", ""),
    /** The GPU failure Robot remembers (it runs the general E2B on the CPU until you try the GPU again), or null. */
    val gpuFailure: GpuFailure? = null,
    /** 0.8: the beta TPU build's failure Robot remembers (Fast is the general build until you try the TPU again), or null. */
    val tpuFailure: app.heyrobot.core.TpuFailure? = null,
    /**
     * 1.2: what Robot measured on this phone, each panel reply's numbers (core SpeedLog), and this phone's Android build
     * (Build.FINGERPRINT), which keys them: Settings › Model shows the medians for a model where it runs.
     */
    val speeds: List<Pair<app.heyrobot.core.SpeedKey, app.heyrobot.core.SpeedSample>> = emptyList(),
    val build: String = "",
    /** 1.2: the self-tests of the GPU (or a beta TPU build) run on this phone (core CheckLog), and whether one is awaited now. */
    val checks: List<app.heyrobot.core.CheckRecord> = emptyList(),
    val checking: Boolean = false,
    /** The last model problem you haven't dismissed, with a report to copy or share, or null. */
    val problem: ModelProblem? = null,
    /** 0.7: the last 10 model problems you haven't deleted, newest first (the Model tab's list). */
    val problems: List<ModelProblem> = emptyList(),
    val progress: String? = null,
    val percent: Int = -1,
    val failure: String? = null,
    val freeBytes: Long = -1,
    /** Settings › Model (0.4.1): every model's card, your own file's record, and the model :brain holds now. */
    val models: List<ModelStore.Snap> = emptyList(),
    val own: OwnModel? = null,
    val loaded: BrainModel? = null,
    /** 0.4.5: this build has its llama.cpp library (tools/build_llama.sh), so your own GGUF file can run. */
    val ggufEngine: Boolean = false,
    /** The voice models (speech recognition, voice, fast voice), in VoiceBundle order. */
    val voice: List<VoiceModelStore.Snap> = emptyList(),
    /** What the voice process last reported about its speech engines, and the last voice speed test. */
    val engines: VoiceEngineStatus? = null,
    val bench: VoiceBench? = null,
    /** The last barge-in test (Settings › Voice). */
    val bargeTest: BargeTestResult? = null,
    /** The panel's answer to the nearest place's first-use card (Settings › Actions shows it when newer than its own). */
    val nearestAnswer: NearestAnswer? = null,
    /** 0.5.0: the fast translation engine's files (Settings › Conversation). */
    val mt: MtModelStore.Snap? = null,
    /** 0.5.0: a "me" voiceprint is saved (only that: it is encrypted, and read by the voice process only). */
    val voiceprint: Boolean = false,
    /** 1.2: the phone's text-to-speech engine by its own name (sys PhoneVoice), or null when Android doesn't say. */
    val systemVoice: String? = null,
) {
    fun voice(b: VoiceBundle): VoiceModelStore.Snap? = voice.firstOrNull { it.bundle == b }

    fun model(m: BrainModel): ModelStore.Snap? = models.firstOrNull { it.model == m }

    /** This phone's Fast (0.4.7): its chip's TPU build on a Tensor G5 or (beta) G6, the general build elsewhere or once the beta failed. */
    val fast: BrainModel get() = ModelCatalogue.fast(phone, tpuFailure != null)

    /** The model [stored] (Settings' choice) means here: any build of Fast is this phone's [fast]. */
    fun resolve(stored: BrainModel): BrainModel = ModelCatalogue.resolve(stored, phone, tpuFailure != null)

    /** [m] can be chosen: checked, and (your own file) runnable here, the TPU allowed if it needs it, llama.cpp in this build for a GGUF file. */
    fun ready(m: BrainModel): Boolean = model(m)?.status == ModelStatus.VERIFIED &&
        (m != BrainModel.OWN || own?.backend != null && (own.format != ModelFormat.GGUF || ggufEngine) &&
            // 0.4.7: a TPU build runs only where Robot has the TPU; 0.8: and only on the chip its stamp names.
            (own.backend != app.heyrobot.core.ModelBackend.TPU || own.report.runsOnTpuOf(phone)))

    /**
     * 1.2 (design Step 2): Fast is here, checked, and runs where its self-test is due (the GPU, or a beta TPU build) on this
     * Android build, with no check run yet: the same rule (core GpuCheck.needed, the same key) as the voice process's.
     */
    fun checkDue(gpuOn: Boolean): Boolean {
        val f = fast
        if (model(f)?.status != ModelStatus.VERIFIED) return false
        val backend = ModelCatalogue.backend(f, phone, gpuOn, gpuFailure?.model == f)
        return app.heyrobot.core.GpuCheck.needed(checks, app.heyrobot.core.CheckKey.of(f, backend, f.sha256, build))
    }

    /**
     * 1.2 (design Step 8): the weak-phone warning for this phone's Fast where it runs now ("Use the GPU" [gpuOn], a GPU that
     * failed), from what this phone measured there (core SpeedLog, the same key as Settings › Model's) or Robot's estimate
     * (core PhoneFit); [translate] ("Translate transcripts") and [helperReady] for what it offers to change.
     */
    fun fit(gpuOn: Boolean, translate: Boolean = false, helperReady: Boolean = false): app.heyrobot.core.PhoneFit {
        val f = fast
        return app.heyrobot.core.PhoneFit.of(phone, f, gpuOn, gpuFailure?.model == f,
            { b -> app.heyrobot.core.SpeedLog.measured(speeds, app.heyrobot.core.SpeedKey.of(f, b, f.sha256, build)) }, translate, helperReady)
    }

    /**
     * 1.2: the last self-test on this Android build of this phone's Fast, or of the beta TPU build it fell back from, or null.
     */
    val lastCheck: app.heyrobot.core.CheckRecord? get() {
        val b = app.heyrobot.core.SpeedLog.cleanBuild(build) ?: return null
        val models = setOf(fast, ModelCatalogue.fast(phone, false))
        return checks.filter { it.key.build == b && it.key.engine == app.heyrobot.core.GpuCheck.ENGINE && it.key.model in models }.maxByOrNull { it.time }
    }

    /** Speech recognition and the default voice are installed. */
    val voiceReady: Boolean get() = voice(VoiceBundle.STT)?.status == ModelStatus.VERIFIED && voice(VoiceBundle.KOKORO)?.status == ModelStatus.VERIFIED
}

@Composable
fun RobotAppUi(activity: MainActivity) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable(stateSaver = Tab.Saver) { mutableStateOf(Tab.HOME) }
    // The open pages, the last one shown: Back goes up one page (ui/settings PageStack).
    val nav = rememberPageStack()
    var page by nav
    /** Opened from the "Robot Notes" icon and still on Notes: Back leaves the app, as from any app's first screen. */
    var fromNotesIcon by rememberSaveable { mutableStateOf(false) }
    // 1.4 Lists (Q1): the Notes tab's section, Lists first; the Robot Notes icon opens Notes.
    var notesSection by rememberSaveable { mutableStateOf(app.heyrobot.ui.lists.NotesSection.LISTS) }
    /** 1.4: the same for the "Robot Files" icon and the Files tab. */
    var fromFilesIcon by rememberSaveable { mutableStateOf(false) }
    var settings by remember { mutableStateOf(SettingsStore.load(ctx)) }
    var snap by remember { mutableStateOf(Snapshot()) }
    var historyTick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    /** 1.0.1: models whose one-time move into internal storage was tried since the app opened (ModelStore.moveIn). */
    val moveTried = remember { mutableSetOf<BrainModel>() }
    var voiceInstalling by remember { mutableStateOf<VoiceBundle?>(null) }
    var mtInstalling by remember { mutableStateOf(false) }
    /** The model the file picker is choosing a file for. */
    var importTarget by rememberSaveable { mutableStateOf(BrainModel.FAST.id) }
    var notes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var notesTick by remember { mutableIntStateOf(0) }
    var notesAside by remember { mutableStateOf(app.heyrobot.sys.NotesRead(emptyList())) }
    var calendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }
    var permissionTick by remember { mutableIntStateOf(0) }

    // 1.0: the setup guide, its state (Home's "Continue the setup guide") and the stores its pages write through.
    val guideStores = remember { PhoneGuideStores(ctx) }
    val guideState by remember { SetupGuideStore.current(ctx); SetupGuideStore.state }
    /** Opens the guide where Finish later left it, or from Welcome. */
    fun openGuide() {
        SetupGuideStore.save(ctx, SetupGuide.open(SetupGuideStore.current(ctx)))
        page = Page.Guide
    }
    /** 1.5, from What's new: the guide on [step] (null: where it was left, or from Welcome). */
    fun openGuideAt(step: GuideStep?) {
        val now = SetupGuideStore.current(ctx)
        SetupGuideStore.save(ctx, if (step == null) SetupGuide.open(now) else SetupGuide.openAt(now, step))
        page = Page.Guide
    }
    /** 1.5, from What's new's notice: the list a launch would have shown, recorded as shown; nothing once it was. */
    fun openWhatsNewNotice() {
        val now = SetupGuideStore.current(ctx)
        val v = app.heyrobot.BuildConfig.VERSION_NAME
        if (app.heyrobot.core.guide.WhatsNew.atLaunch(now, v) != app.heyrobot.core.guide.GuideLaunch.WHATS_NEW) return
        SetupGuideStore.save(ctx, app.heyrobot.core.guide.WhatsNew.launched(now, v, app.heyrobot.core.guide.GuideLaunch.WHATS_NEW))
        page = Page.WhatsNew(app.heyrobot.core.guide.WhatsNew.from(now) ?: app.heyrobot.core.guide.WhatsNew.FIRST)
    }
    // Once per guide version, by itself: at a launch that no link opened a page for (a new install, or an update with a new guide).
    val launchRoute = remember { activity.route.value }
    LaunchedEffect(Unit) {
        // 1.5: after an update that added features, What's new instead, once (core WhatsNew).
        if (launchRoute == null && page == null) {
            val now = SetupGuideStore.current(ctx)
            val shown = app.heyrobot.core.guide.WhatsNew.atLaunch(now, app.heyrobot.BuildConfig.VERSION_NAME)
            val next = app.heyrobot.core.guide.WhatsNew.launched(now, app.heyrobot.BuildConfig.VERSION_NAME, shown)
            if (next != now) SetupGuideStore.save(ctx, next) // written only when something changed
            when (shown) {
                app.heyrobot.core.guide.GuideLaunch.GUIDE -> openGuide()
                app.heyrobot.core.guide.GuideLaunch.WHATS_NEW -> {
                    page = Page.WhatsNew(app.heyrobot.core.guide.WhatsNew.from(now) ?: app.heyrobot.core.guide.WhatsNew.FIRST)
                    app.heyrobot.update.UpdateNotices.cancelWhatsNew(ctx) // its notice, if one was posted, has done its job
                }
                app.heyrobot.core.guide.GuideLaunch.NOTHING -> Unit
            }
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lstate by lifecycle.currentStateFlow.collectAsState()
    val resumed = lstate.isAtLeast(Lifecycle.State.RESUMED)
    val started = lstate.isAtLeast(Lifecycle.State.STARTED)

    fun say(msg: String) { scope.launch { snackbar.showSnackbar(msg) } }
    LaunchedEffect(Unit) { for (x in SettingsStore.saveFailed) say(ctx.getString(R.string.settings_save_failed)) }
    /** 1.1: a message from strings_home.xml, in the menus' language; an Android screen in the phone's. */
    fun tell(id: Int, vararg args: Any) = say(ctx.getString(id, *args))
    fun android(p: AndroidPath): String = p.render(AppLanguage.langs(ctx).system)

    // 1.0: a download over 200 MB asks first whether to wait for Wi-Fi (core DownloadPolicy).
    var bigDownload by remember { mutableStateOf<Pair<Long, (Boolean) -> Unit>?>(null) }
    fun askNetwork(bytes: Long, start: (anyNetwork: Boolean) -> Unit) {
        if (DownloadPolicy.asksFirst(bytes)) bigDownload = bytes to start else start(true)
    }
    // 1.0: "Robot closed unexpectedly", once, after the app or the assistant crashed (core AppCrash), with Send feedback.
    var crash by remember { mutableStateOf<AppExit?>(null) }
    LaunchedEffect(Unit) { crash = withContext(Dispatchers.IO) { Problems.newCrash(ctx) } }
    fun crashTold(e: AppExit) {
        crash = null
        scope.launch(Dispatchers.IO) { Problems.crashTold(ctx, e) }
    }

    // 1.2: the setup guide's wait for the GPU self-test (sys GpuCheckLink): it binds the voice process while the app is in
    // front, and lets go when the app goes to the background (a check still running stops, and runs at the next load).
    val gpuCheck = remember { app.heyrobot.sys.GpuCheckLink(ctx.applicationContext) }
    DisposableEffect(lifecycle) {
        val stop = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) gpuCheck.stop() }
        lifecycle.addObserver(stop)
        onDispose {
            lifecycle.removeObserver(stop)
            gpuCheck.stop()
        }
    }

    LaunchedEffect(resumed) {
        while (resumed) {
            snap = withContext(Dispatchers.IO) {
                val phone = ModelStore.phone(ctx)
                val tpuFailure = Problems.tpuFailure(ctx)
                val models = ModelCatalogue.models(phone, tpuFailure != null).map { ModelStore.snapshot(ctx, it) }
                val chosen = models.first { it.model == ModelCatalogue.resolve(settings.brainModelChoice, phone, tpuFailure != null) }
                val use = chosen.takeIf { it.status == ModelStatus.VERIFIED } ?: models.first { it.model == ModelCatalogue.fast(phone, tpuFailure != null) }
                Snapshot(
                    facts = Assistant.facts(ctx),
                    model = use.status,
                    phone = phone,
                    gpuFailure = Problems.gpuFailure(ctx),
                    tpuFailure = tpuFailure,
                    speeds = app.heyrobot.core.SpeedLog.decode(app.heyrobot.sys.SpeedFiles.read(ctx)),
                    build = android.os.Build.FINGERPRINT.orEmpty(),
                    checks = Problems.checks(ctx),
                    checking = gpuCheck.bound,
                    problem = Problems.open(ctx),
                    problems = Problems.list(ctx),
                    progress = use.progress,
                    percent = use.percent,
                    failure = use.failure,
                    freeBytes = ModelStore.freeBytes(ctx),
                    models = models,
                    own = ModelStore.own(ctx),
                    loaded = ModelStore.loadedNow(ctx),
                    ggufEngine = ModelStore.ggufEngine(ctx),
                    voice = VoiceBundle.entries.map { VoiceModelStore.snapshot(ctx, it) },
                    engines = VoiceEngineStatus.fromJson(readOrNull(Paths.voiceEngines(ctx))),
                    bench = VoiceBench.fromJson(readOrNull(Paths.voiceBench(ctx))),
                    bargeTest = readBargeTest(ctx),
                    nearestAnswer = NearestAnswers.load(ctx),
                    mt = MtModelStore.snapshot(ctx, MtBundle.FR_EN),
                    voiceprint = VoiceprintFiles.saved(ctx),
                    systemVoice = app.heyrobot.sys.PhoneVoice.label(ctx),
                )
            }
            // 1.2: the guide's wait for the self-test ends with its record (or when no check is due any more, or it takes too long).
            if (gpuCheck.bound && (!snap.checkDue(settings.modelGpu) || gpuCheck.overdue())) gpuCheck.stop()
            // The meVoiceprint setting is only a flag, kept in step with the file (made or deleted in the voice process).
            if (snap.voiceprint != settings.meVoiceprint) {
                settings = settings.copy(meVoiceprint = snap.voiceprint)
                SettingsStore.save(ctx, settings)
            }
            // A finished voice download is checked and installed right away, one bundle at a time.
            snap.voice.firstOrNull { it.status == ModelStatus.UNVERIFIED }?.let { v ->
                if (voiceInstalling == null) {
                    voiceInstalling = v.bundle
                    val app = ctx.applicationContext
                    Thread({
                        val ok = VoiceModelStore.install(app, v.bundle)
                        scope.launch {
                            voiceInstalling = null
                            tell(if (ok) R.string.home_bundle_ready else R.string.home_bundle_failed, v.bundle.titleText.render(AppLanguage.langs(ctx)))
                        }
                    }, "robot-voice-install").start()
                }
            }
            // The fast translation engine's files too, the same way.
            if (snap.mt?.status == ModelStatus.UNVERIFIED && !mtInstalling) {
                mtInstalling = true
                val app = ctx.applicationContext
                Thread({
                    val ok = MtModelStore.install(app, MtBundle.FR_EN)
                    scope.launch {
                        mtInstalling = false
                        tell(if (ok) R.string.home_mt_ready else R.string.home_mt_failed)
                    }
                }, "robot-mt-install").start()
            }
            // A finished download (or import) is checked right away: a model is never loaded unchecked.
            snap.models.firstOrNull { it.status == ModelStatus.UNVERIFIED }?.let { u ->
                if (busy == null) {
                    busy = "verify"
                    scope.launch(Dispatchers.IO) {
                        val ok = ModelStore.verify(ctx, u.model)
                        withContext(Dispatchers.Main) {
                            busy = null
                            say(checkedText(ctx, u.model, ok))
                        }
                    }
                }
            }
            // 1.0.1: a checked model still outside internal storage (1.0's place) moves in once, hashed as it is copied,
            // when there's room (ModelStore.moveIn); tried once each time the app opens, and as soon as there's room for it
            // (it can't load until then).
            if (busy == null) snap.models.firstOrNull { it.status == ModelStatus.VERIFIED && it.outside && it.moveNeed == 0L && it.model !in moveTried }?.let { o ->
                moveTried += o.model
                busy = "move"
                scope.launch(Dispatchers.IO) {
                    ModelStore.moveIn(ctx, o.model)
                    withContext(Dispatchers.Main) { busy = null }
                }
            }
            delay(1_000)
        }
    }
    // History follows the folder (0.7.0): the panel's saves while the app stays open behind it, a delete here, any page.
    // FX1: with travel mode's state in the stamp, and its placeholders in place of Robot Files' answers (TravelHistory).
    val historyChanges = remember { stampChanges({ TravelHistory.stamp(ctx, ConversationStore.stamp(ctx)) }) }
    // seal-history-fix-c 2: kept while the window is started (drawn behind the panel too), dropped when it stops.
    val historyNow = rememberHistory(started, historyTick, historyChanges) { withContext(Dispatchers.IO) { TravelHistory.shown(ctx, ConversationStore.list(ctx)) } }
    val history = historyNow.orEmpty()
    // The assistant adds (and undoes) notes from the panel, which opens over this window without pausing it: read the
    // folder again when the app comes back and whenever the window gets the focus back from the panel.
    LaunchedEffect(resumed, notesTick) {
        if (resumed) withContext(Dispatchers.IO) { NotesFiles.store(ctx).read() }.let { notes = it.notes; notesAside = it.copy(notes = emptyList()) }
    }
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(windowInfo) {
        snapshotFlow { windowInfo.isWindowFocused }.collect { focused -> if (focused) notesTick++ }
    }
    LaunchedEffect(resumed, permissionTick) {
        if (resumed) calendars = withContext(Dispatchers.IO) { Calendars.writable(ctx) }
    }
    val route by activity.route
    // An open note editor saves when it closes (its onDispose), so switching pages here never loses text.
    LaunchedEffect(route) {
        if (route == AppPages.WHATS_NEW) openWhatsNewNotice()
        route?.let(AppRoutes::target)?.let { t ->
            if (t.tab != null) { tab = t.tab; page = null }
            if (t.page != null) page = t.page
            if (t.notesIcon) { fromNotesIcon = true; notesSection = app.heyrobot.ui.lists.NotesSection.NOTES }
            if (t.lists) notesSection = app.heyrobot.ui.lists.NotesSection.LISTS
            if (t.filesIcon) fromFilesIcon = true
            t.filesPack?.let(app.heyrobot.ui.files.FilesRequests::open)
        }
        activity.route.value = null
    }
    // Once after an update, when no notification could say it: "Robot updated to …".
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { Updater.takeUpdatedNotice(ctx) }?.let(::say)
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // The voice process starts listening once it may.
        Cmd.send(ctx, Cmd.SETTINGS)
    }
    // Contacts and calendar: asked for here only, when you tap Allow or turn a feature on (never at first launch).
    val peoplePermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionTick++
        // Idea 5: a heads-up turned on before the calendar was allowed is scheduled now, not at the next change.
        if (HeadsUpAlarms.calendarGranted(result)) HeadsUpAlarms.armSoon(activity)
        // polish-r2r-4-e: a plan you accepted that Robot couldn't add lands in your calendar now, not at the next desk view.
        Calendars.Plan.allowed(result) {
            val c = app.heyrobot.sys.LinkClient(activity.applicationContext)
            kotlin.concurrent.thread(name = "robot-backfill") { try { c.backfill() } finally { c.close() } } // l10n: not text (a thread's name)
        }
        if (result.values.any { !it }) tell(R.string.home_not_allowed, android(AndroidPath.APP_PERMISSIONS))
    }
    // Photos and videos (0.4.0): "Select photos" grants only READ_MEDIA_VISUAL_USER_SELECTED, which is allowed too.
    val mediaPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionTick++
        when {
            result[Manifest.permission.READ_MEDIA_IMAGES] == true || result[Manifest.permission.READ_MEDIA_VIDEO] == true -> {}
            result[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true -> tell(R.string.home_media_picked)
            else -> tell(R.string.home_not_allowed, android(AndroidPath.APP_PERMISSIONS))
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val target = BrainModel.of(importTarget)
        val why = ModelStore.refuseImport(ctx, target, uri)
        if (why != null) return@rememberLauncherForActivityResult say(why)
        busy = "import"
        // Not tied to this screen: the copy (minutes) and the check go on if it is left.
        Thread({
            val err = ModelStore.import(ctx.applicationContext, target, uri)
            val ok = err == null && ModelStore.verify(ctx.applicationContext, target)
            scope.launch {
                busy = null
                say(err ?: if (target == BrainModel.OWN) checkedText(ctx, target, ok)
                    else if (ok) ctx.getString(R.string.home_model_ready, target.titleText.render(AppLanguage.langs(ctx))) else ctx.getString(R.string.home_copy_damaged))
            }
        }, "robot-import").start()
    }

    fun update(s: RobotSettings) {
        settings = s
        // Off the main thread, one save at a time in order (SettingsStore).
        SettingsStore.save(ctx, s)
    }

    /** A helper's connection window, once the settings that added or changed the helper are on disk (it reads them in the assistant's process). */
    fun openHelperWindow(id: String, mode: String) {
        SettingsStore.afterSaves {
            scope.launch(Dispatchers.Main) {
                // By name: the main process never refers to the assistant's classes.
                try {
                    ctx.startActivity(Intent().setClassName(ctx.packageName, HelperWindow.CLASS).putExtra(HelperWindow.EXTRA_HELPER, id)
                        .putExtra(HelperWindow.EXTRA_MODE, mode))
                } catch (_: Exception) { tell(R.string.home_no_connection_window) }
            }
        }
    }

    val actions = AppActions(
        talk = { id ->
            val f = snap.facts
            if (f?.active != true) { page = Page.Setup(); tell(R.string.home_make_assistant_first) }
            else if (!activity.talk(id)) tell(R.string.home_couldnt_open_assistant)
        },
        openSetup = { page = Page.Setup() },
        openGuide = ::openGuide,
        reportTurn = { turns, id, conv ->
            app.heyrobot.core.feedback.ReportTurn.of(turns, id, null, null, System.currentTimeMillis())?.copy(conv = conv)?.let { t ->
                scope.launch {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.heyrobot.sys.FeedbackFiles.keepTurn(activity, t) }
                    page = Page.Settings(SettingsRoutes.feedback(FeedbackEntry.TURN, FeedbackKind.BUG))
                }
            }
        },
        openTab = { tab = it; page = null },
        openNotes = { l -> notesSection = if (l) app.heyrobot.ui.lists.NotesSection.LISTS else app.heyrobot.ui.lists.NotesSection.NOTES; tab = Tab.NOTES; page = null },
        openConversation = { page = Page.Conversation(it) },
        askPermissions = { permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)) },
        openAssistantSettings = { if (!Assistant.openSettings(ctx)) tell(R.string.home_open_assistant_settings) },
        // A model whose publisher asks for conditions (core ModelTerms) downloads or imports only once you ticked them.
        download = { m ->
            if (ModelTerms.missing(settings, m) != null) say(ModelTerms.refusedText.render(AppLanguage.langs(ctx)))
            else askNetwork(m.bytes) { any -> ModelStore.startDownload(ctx, m, any)?.let(::say) }
        },
        cancelDownload = { m -> ModelStore.cancelDownload(ctx, m) },
        // Storage Access Framework: no storage permission; a .litertlm or .gguf has no type of its own, so any file.
        import = { m -> if (ModelTerms.missing(settings, m) != null) say(ModelTerms.refusedText.render(AppLanguage.langs(ctx))) else { importTarget = m.id; importer.launch(arrayOf("*/*")) } },
        verify = { m ->
            if (busy == null) {
                busy = "verify"
                scope.launch(Dispatchers.IO) {
                    val ok = ModelStore.verify(ctx, m)
                    withContext(Dispatchers.Main) {
                        busy = null
                        say(if (m == BrainModel.OWN) checkedText(ctx, m, ok) else ctx.getString(if (ok) R.string.home_file_ok else R.string.home_file_damaged))
                    }
                }
            }
        },
        deleteModel = { m ->
            scope.launch {
                val why = withContext(Dispatchers.IO) { ModelStore.delete(ctx, m) }
                if (why != null) return@launch say(why)
                // The choice goes back to Fast with its model.
                val fast = snap.fast
                val chosen = snap.resolve(settings.brainModelChoice) == m && m != fast
                if (chosen) update(settings.copy(brainModel = fast.id))
                tell(if (chosen) R.string.home_model_deleted_fast else R.string.home_model_deleted, m.titleText.render(AppLanguage.langs(ctx)))
            }
        },
        allowOwnTpu = { allow, sha256 ->
            scope.launch {
                val ok = withContext(Dispatchers.IO) { ModelStore.allowOwnTpu(ctx, allow, sha256) }
                tell(if (!ok && allow) R.string.home_tpu_file_changed
                    else if (!ok) R.string.home_couldnt_change else if (allow) R.string.home_tpu_may else R.string.home_tpu_wont)
            }
        },
        // The panel's live conversation too, or its next save would write a deleted one back.
        // seal-history-fix: off the UI thread, since History's lock may be held by a whole pass (a first open, an unlock).
        deleteConversation = { id ->
            scope.launch {
                deleteAndTell({ ConversationStore.delete(ctx, id) }) { Cmd.send(ctx, Cmd.CONVERSATIONS_DELETED, Bundle().apply { putString(Cmd.EXTRA_ID, id) }) }
                historyTick++; page = null
            }
        },
        deleteAllConversations = {
            scope.launch {
                deleteAndTell({ ConversationStore.deleteAll(ctx) }) { Cmd.send(ctx, Cmd.CONVERSATIONS_DELETED) }
                historyTick++; tell(R.string.home_history_deleted)
            }
        },
        deleteUnopenable = {
            scope.launch { withContext(Dispatchers.IO) { ConversationStore.deleteAside(ctx) }; historyTick++ }
        },
        removeSavedMedia = {
            scope.launch {
                val n = withContext(Dispatchers.IO) { ConversationStore.removeMedia(ctx) }
                // The panel's live conversation too, or its next save would write them back.
                Cmd.send(ctx, Cmd.MEDIA_REMOVED)
                historyTick++
                say(if (n == 0) ctx.getString(R.string.home_no_saved_media) else ctx.resources.getQuantityString(R.plurals.home_media_removed, n, n))
            }
        },
        speakTest = { Cmd.send(ctx, Cmd.SPEAK_TEST) },
        say = ::say,
        voiceDownload = { b -> askNetwork(VoiceModelStore.bytesToFetch(ctx, b)) { any -> VoiceModelStore.startDownload(ctx, b, any)?.let(::say) } },
        voiceCancel = { b -> VoiceModelStore.cancelDownload(ctx, b) },
        voiceDelete = { b -> VoiceModelStore.delete(ctx, b); tell(R.string.home_was_deleted, b.titleText.render(AppLanguage.langs(ctx))) },
        voiceBench = {
            if (snap.facts?.active != true) tell(R.string.home_make_assistant_test)
            else Cmd.send(ctx, Cmd.VOICE_BENCH)
        },
        voiceReset = { Cmd.send(ctx, Cmd.VOICE_RESET); tell(R.string.home_voice_retry) },
        askContacts = { peoplePermissions.launch(arrayOf(Manifest.permission.READ_CONTACTS)) },
        askCalendar = { peoplePermissions.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) },
        openAppSettings = {
            try {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
            } catch (_: Exception) { tell(R.string.home_open_path, android(AndroidPath.APP_PERMISSIONS)) }
        },
        openNote = { id -> page = Page.NoteEdit(id) },
        helperWindow = ::openHelperWindow,
        helperMoved = { id, dropKey ->
            // The address now names another host: the key saved for the old one goes first (files and the Keystore; the
            // assistant drops its client), so Test connection, which opens after, can't send it to the new address.
            scope.launch(Dispatchers.IO) {
                if (dropKey) {
                    HelperKeyFiles.delete(ctx, id)
                    Cmd.send(ctx, Cmd.HELPER_KEY, Bundle().apply { putString(Cmd.EXTRA_ID, id) })
                }
                withContext(Dispatchers.Main) { openHelperWindow(id, HelperWindow.MODE_TEST) }
            }
        },
        deleteHelperKey = { id ->
            val name = settings.helper(id)?.name
            // Off the main thread (files and the Keystore); then the assistant drops its client at once.
            scope.launch(Dispatchers.IO) {
                HelperKeyFiles.delete(ctx, id)
                Cmd.send(ctx, Cmd.HELPER_KEY, Bundle().apply { putString(Cmd.EXTRA_ID, id) })
                withContext(Dispatchers.Main) { if (name != null) tell(R.string.home_key_deleted, name) else tell(R.string.home_helper_key_deleted) }
            }
        },
        removeHelper = { id ->
            settings.helper(id)?.let { h ->
                update(settings.copy(helpers = settings.helpers.filter { it.id != id }, helpDefault = settings.helpDefault.takeIf { it != id }))
                page = Page.Helpers
                // Its key (crypto-shredded), what Test connection found and its folder; the assistant ends its conversation.
                scope.launch(Dispatchers.IO) {
                    HelperKeyFiles.removeAll(ctx, id)
                    Cmd.send(ctx, Cmd.HELPER_KEY, Bundle().apply { putString(Cmd.EXTRA_ID, id) })
                    withContext(Dispatchers.Main) { tell(R.string.home_helper_removed, h.name) }
                }
            }
        },
        openPage = { page = it },
        replacePage = { nav.replace(it) },
        bargeTest = { run ->
            if (snap.facts?.active != true) tell(R.string.home_make_assistant_test)
            else Cmd.send(ctx, Cmd.BARGE_TEST, Bundle().apply { putString(Cmd.EXTRA_RUN, run.name) })
        },
        askLocation = { peoplePermissions.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)) },
        // 0.8: Nearby devices and the Phone permission, from their own rows in Settings › Headset and Car mode.
        askPermission = { p -> peoplePermissions.launch(arrayOf(p)) },
        askTermux = { peoplePermissions.launch(arrayOf(app.heyrobot.core.termux.TermuxIntents.PERMISSION_RUN_COMMAND)) },
        // 0.4.7: the GPU again after it failed (the voice process reads the file at the next load), and the problem report.
        // 1.2: the setup guide's self-test of the GPU (or a beta TPU build), right after Fast's download is checked.
        checkModel = {
            if (gpuCheck.start()) snap = snap.copy(checking = true)
        },
        tryGpuAgain = {
            scope.launch {
                withContext(Dispatchers.IO) { Problems.forgetGpuFailure(ctx) }
                update(settings)
                tell(R.string.home_try_gpu)
            }
        },
        // 0.8: the beta TPU build again after it failed (the voice process reads the file at the next load).
        tryTpuAgain = {
            scope.launch {
                withContext(Dispatchers.IO) { Problems.forgetTpuFailure(ctx) }
                update(settings)
                tell(R.string.home_try_tpu)
            }
        },
        reportText = { p -> Problems.report(ctx, p) },
        copyReport = { text -> Problems.copy(ctx, text); tell(R.string.home_report_copied) },
        shareReport = { text -> try { Problems.share(ctx, text) } catch (_: Exception) { tell(R.string.home_no_share_sheet) } },
        dismissProblem = { p -> Problems.dismiss(ctx, p) },
        deleteProblem = { p -> Problems.delete(ctx, p) },
        askMedia = {
            mediaPermissions.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        },
        transcribe = {
            // By name: the screen runs in the voice process, which starts the session.
            try { ctx.startActivity(Transcripts.startIntent(ctx, ConvEntry.APP.name)) } catch (_: Exception) { tell(R.string.home_no_transcript_screen) }
        },
        carMode = { CarButton.open(ctx)?.let { page = Page.Settings(SettingsRoutes.CAR) } },
        interpret = {
            try { ctx.startActivity(Transcripts.startIntent(ctx, ConvEntry.APP.name, app.heyrobot.core.ConvMode.INTERPRET.name)) } catch (_: Exception) {
                tell(R.string.home_no_interpreter)
            }
        },
        openTranscriptionCheck = {
            try { ctx.startActivity(Transcripts.checkIntent(ctx)) } catch (_: Exception) { tell(R.string.home_no_transcription_check) }
        },
        mtDownload = { askNetwork(MtModelStore.bytesToFetch(ctx, MtBundle.FR_EN)) { any -> MtModelStore.startDownload(ctx, MtBundle.FR_EN, any)?.let(::say) } },
        mtCancel = { MtModelStore.cancelDownload(ctx, MtBundle.FR_EN) },
        mtDelete = { MtModelStore.delete(ctx, MtBundle.FR_EN); tell(R.string.home_mt_deleted) },
        openVoiceprint = {
            // By name: the screen runs in the voice process, which alone holds the speaker model and the voiceprint's key.
            try {
                ctx.startActivity(Intent().setClassName(ctx.packageName, "app.heyrobot.assistant.conversation.VoiceprintActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) { tell(R.string.home_no_your_voice) }
        },
        deleteVoiceprint = {
            // Off the main thread (the file and the Keystore); a running session stops comparing with it at once.
            scope.launch(Dispatchers.IO) {
                VoiceprintFiles.delete(ctx)
                Cmd.send(ctx, Cmd.VOICEPRINT_DELETED)
                withContext(Dispatchers.Main) { update(settings.copy(meVoiceprint = false)); tell(R.string.home_voiceprint_deleted) }
            }
        },
        openUsageAccess = {
            val opened = SettingsIntents.of(ctx, SettingsPage.USAGE_ACCESS).any { i -> try { ctx.startActivity(i); true } catch (_: Exception) { false } }
            if (!opened) tell(R.string.home_open_usage_access, android(AndroidPath.USAGE_ACCESS))
        },
        runRoutine = { id ->
            if (snap.facts?.active != true) { page = Page.Setup(); tell(R.string.home_make_assistant_routines) }
            else if (!activity.routine(RoutineIntents.ARG_ROUTINE, id)) tell(R.string.home_couldnt_open_assistant)
        },
        openReady = { key ->
            if (snap.facts?.active != true) { page = Page.Setup(); tell(R.string.home_make_assistant_first) }
            else if (!activity.routine(RoutineIntents.ARG_READY, key)) tell(R.string.home_couldnt_open_assistant)
        },
    )

    /** Turning a people or calendar feature on (from Off) asks for what it needs, if it isn't allowed yet. */
    fun updateSettings(s: RobotSettings) {
        val f = snap.facts
        val turnedOn = ToolName.entries.filter { settings.approval(it) == Approval.OFF && s.approval(it) != Approval.OFF }
        // Texting turned back on (from Off) needs the contacts as much as the send_text level does.
        val textingOn = settings.textApp == TextApp.OFF && s.textApp != TextApp.OFF
        update(s)
        if (f != null && turnedOn.any { it.group == ToolGroup.CALENDAR } && !f.calendarGranted) actions.askCalendar()
        else if (f != null && (textingOn || turnedOn.any { it.group == ToolGroup.PEOPLE }) && !f.contactsGranted) actions.askContacts()
    }

    bigDownload?.let { (bytes, start) ->
        AlertDialog(
            onDismissRequest = { bigDownload = null },
            title = { Text(DownloadPolicy.titleText(bytes).str()) },
            text = { Text(DownloadPolicy.textPhrase(bytes).str()) },
            confirmButton = {
                Row {
                    TextButton(onClick = { bigDownload = null; start(false) }) { Text(DownloadPolicy.waitText.str()) }
                    TextButton(onClick = { bigDownload = null; start(true) }) { Text(DownloadPolicy.anywayText.str()) }
                }
            },
            dismissButton = { TextButton(onClick = { bigDownload = null }) { Text(androidx.compose.ui.res.stringResource(R.string.home_cancel)) } },
        )
    }
    crash?.let { e ->
        AlertDialog(
            onDismissRequest = { crashTold(e) },
            title = { Text(AppCrash.TITLE) },
            text = { Text(AppCrash.text(e)) },
            confirmButton = {
                TextButton(onClick = {
                    crashTold(e)
                    page = Page.Settings(SettingsRoutes.feedback(FeedbackEntry.CRASH, FeedbackKind.BUG, e.facts.time))
                }) { Text(androidx.compose.ui.res.stringResource(R.string.home_send_feedback)) }
            },
            dismissButton = { TextButton(onClick = { crashTold(e) }) { Text(androidx.compose.ui.res.stringResource(R.string.home_not_now)) } },
        )
    }

    // Opened from car mode: this screen closes, and car mode, under it in the same half of the screen, is back.
    nav.leaveAt = activity.carPage.value?.let(AppRoutes::target)?.page
    nav.leave = activity::finish

    BackHandler(enabled = page != null || (tab != Tab.HOME && !(tab == Tab.NOTES && fromNotesIcon) && !(tab == Tab.FILES && fromFilesIcon))) {
        if (page != null) nav.back() else tab = Tab.HOME
    }

    when (val p = page) {
        // Back goes up one page: to the one under it, or its parent in Settings (ui/settings PageStack).
        is Page.Setup -> SetupScreen(snap.facts, actions, snackbar, onBack = nav::back, peopleFirst = p.people, helpers = settings.helpers)
        is Page.Conversation -> if (historyNow != null) ConversationScreen(history.firstOrNull { it.id == p.id }, actions, snackbar, settings.helperShowCost, onBack = nav::back)
        // A new note keeps the id its first save gave it; a save as the editor closes (Back, a route) never reopens it.
        is Page.NoteEdit -> NoteScreen(p.id, notesTick, actions, snackbar,
            onCreated = { id -> if (page == Page.NoteEdit(null)) nav.replace(Page.NoteEdit(id)) }, onSaved = { notesTick++ }, onBack = { nav.back(); notesTick++ })
        is Page.ListPage -> app.heyrobot.ui.lists.ListRoute(p.id, actions, snackbar, onBack = nav::back)
        Page.WakePhrases -> WakePhrasesScreen(settings, ::updateSettings, actions, snackbar, onBack = nav::back)
        Page.WakeTest -> WakeTestScreen(settings, snap, onBack = nav::back)
        Page.VoiceLog -> VoiceLogScreen(settings, snackbar, onBack = nav::back, onReport = { page = Page.Settings(SettingsRoutes.feedback(FeedbackEntry.VOICE_LOG)) })
        Page.AdbFixes -> AdbFixesScreen(actions, snackbar, onBack = nav::back)
        Page.People -> PeopleScreen(settings, ::updateSettings, snap.facts, actions, snackbar, onOpen = { page = Page.PersonEdit(it) }, onBack = nav::back)
        is Page.PersonEdit -> PersonScreen(p.id, settings.smsGateway, actions, snackbar, onBack = nav::back)
        Page.Safety -> SafetyScreen(settings, ::updateSettings, actions, snackbar, onBack = nav::back)
        Page.Licences -> LicencesScreen(onOpen = { page = it }, onBack = nav::back)
        // Back from a notice goes to its part's licence, from a licence to the list.
        is Page.Licence -> LicenceScreen(p.id, p.file, onOpen = { page = it }, onBack = nav::back)
        is Page.Settings -> SettingsNav(p.route, settings, snap, calendars, ::updateSettings, actions, snackbar, onBack = nav::back, busy = busy)
        Page.Quick -> app.heyrobot.ui.today.QuickPage(actions, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), onBack = nav::back)
        Page.History -> HistoryScreen(history, actions, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), loading = historyNow == null, onBack = nav::back)
        Page.Transcripts -> TranscriptsScreen(snackbar, onOpen = { id, line -> page = Page.Transcript(id, line) }, onBack = nav::back)
        is Page.Transcript -> TranscriptScreen(p.id, p.line, snackbar, onBack = nav::back)
        Page.ConversationSettings -> ConversationSettingsScreen(settings, snap, ::updateSettings, actions, snackbar, onBack = nav::back)
        Page.Helpers -> HelpersScreen(settings, snap, ::updateSettings, actions, snackbar, onBack = nav::back)
        is Page.Helper -> HelperScreen(p.id, settings, snap, ::updateSettings, actions, snackbar, onBack = nav::back)
        is Page.WhatsNew -> app.heyrobot.ui.guide.WhatsNewScreen(p.from, actions, ::openGuideAt, onClose = nav::back)
        Page.Guide -> SetupGuideScreen(settings, snap, ::updateSettings, actions, guideStores, snackbar, onClose = nav::back)
        Page.AddHelper -> AddHelperScreen(settings, ::updateSettings, actions, snackbar, onAdded = { nav.replace(Page.Helper(it)) }, onBack = nav::back)
        null -> Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                NavigationBar {
                    for (t in Tab.entries) {
                        NavigationBarItem(
                            selected = tab == t, onClick = { tab = t; fromNotesIcon = false; fromFilesIcon = false },
                            icon = { Icon(when (t) { Tab.HOME -> RIcons.Home; Tab.CALENDAR -> RIcons.Event; Tab.NOTES -> RIcons.Note; Tab.FILES -> RIcons.Folder; Tab.SETTINGS -> RIcons.Settings }, null) },
                            label = { Text(t.label().str()) },
                        )
                    }
                }
            },
        ) { pad ->
            Column(Modifier.padding(pad).consumeWindowInsets(pad)) {
                // Once, after updating to 0.4.0: what changed about cards, and where to choose (core SafetyNotice).
                if (settings.safetyNotice && (tab == Tab.HOME || tab == Tab.SETTINGS)) {
                    SafetyNoticeLine(
                        onOpen = { updateSettings(settings.copy(safetyNotice = false)); page = Page.Safety },
                        onDismiss = { updateSettings(settings.copy(safetyNotice = false)) },
                    )
                }
                // Once, after updating to 0.8: routines, the headset button and car mode (core HandsFreeNotice).
                if (tab == Tab.HOME || tab == Tab.SETTINGS) HandsFreeNoticeLine(onOpen = { page = Page.Settings(SettingsRoutes.HEADSET) })
                val m = Modifier.weight(1f)
                when (tab) {
                    Tab.HOME -> app.heyrobot.ui.today.HomeTab(snap, history.take(3), actions, m, guide = guideState)
                    Tab.NOTES -> app.heyrobot.ui.lists.NotesTab(notesSection, { notesSection = it }, actions, snackbar, m,
                        port = { app.heyrobot.ui.lists.PhoneListsPort(ctx) }) { mod ->
                            NotesScreen(notes, actions, mod, notesAside) { scope.launch { withContext(Dispatchers.IO) { NotesFiles.store(ctx).deleteAside() }; notesTick++ } }
                        }
                    Tab.CALENDAR -> app.heyrobot.ui.calendar.CalendarTab(actions, m)
                    // 1.4: Robot Files (ui/files), its index read off the main thread only once this tab shows.
                    Tab.FILES -> app.heyrobot.ui.files.FilesRoute(actions, snackbar, m)
                    Tab.SETTINGS -> SettingsRoot(settings, snap, actions, m)
                }
            }
        }
    }
}

/** What a finished check of [m] means, in a line (the menus' language). */
private fun checkedText(ctx: Context, m: BrainModel, ok: Boolean): String = when {
    m != BrainModel.OWN -> if (ok) ctx.getString(R.string.home_model_ready, m.titleText.render(AppLanguage.langs(ctx))) else ctx.getString(R.string.home_file_damaged)
    ok -> ctx.getString(R.string.home_own_checked)
    else -> ctx.getString(R.string.home_own_unusable)
}

/** What the screens can ask for. */
class AppActions(
    val talk: (String?) -> Unit,
    val openSetup: () -> Unit,
    val openTab: (Tab) -> Unit,
    val openConversation: (String) -> Unit,
    val askPermissions: () -> Unit,
    val openAssistantSettings: () -> Unit,
    /** Settings › Model (0.4.1): each model's download, import, check and delete. */
    val download: (BrainModel) -> Unit,
    val cancelDownload: (BrainModel) -> Unit,
    val import: (BrainModel) -> Unit,
    val verify: (BrainModel) -> Unit,
    val deleteModel: (BrainModel) -> Unit,
    /** Your own file is a Tensor G5 build: run it on the TPU (after its warning card), or stop. */
    val allowOwnTpu: (allow: Boolean, sha256: String?) -> Unit = { _, _ -> },
    val deleteConversation: (String) -> Unit,
    val deleteAllConversations: () -> Unit,
    /** seal-history-fix: History's card, the conversations that can't be opened only. */
    val deleteUnopenable: () -> Unit = {},
    /** Settings › Safety & privacy: every kept thumbnail and screen text out of the saved conversations. */
    val removeSavedMedia: () -> Unit = {},
    val speakTest: () -> Unit,
    val say: (String) -> Unit,
    val voiceDownload: (VoiceBundle) -> Unit,
    val voiceCancel: (VoiceBundle) -> Unit,
    val voiceDelete: (VoiceBundle) -> Unit,
    val voiceBench: () -> Unit,
    val voiceReset: () -> Unit,
    val askContacts: () -> Unit,
    val askCalendar: () -> Unit,
    val openAppSettings: () -> Unit,
    val openNote: (String?) -> Unit,
    /**
     * Helpers (0.6.0): a helper's connection window, in the assistant's process (its key is pasted and Test connection
     * runs there, never through this one; [HelperWindow] modes); its key deleted here; the helper removed with its files.
     */
    val helperWindow: (id: String, mode: String) -> Unit = { _, _ -> },
    /** A helper's address changed (already saved): its key goes first when [dropKey] (another host), then Test connection opens. */
    val helperMoved: (id: String, dropKey: Boolean) -> Unit = { _, _ -> },
    val deleteHelperKey: (String) -> Unit = {},
    val removeHelper: (String) -> Unit = {},
    val openPage: (Page) -> Unit,
    /** [Page] in place of the one showing ([app.heyrobot.ui.settings.PageStack.replace]). */
    val replacePage: (Page) -> Unit = openPage,
    val bargeTest: (BargeRun) -> Unit,
    /** 0.4.0: approximate location for the weather (asked here only), and Android's Usage access page for Robot. */
    val askLocation: () -> Unit = {},
    val openUsageAccess: () -> Unit = {},
    /** 0.4.0: photos and videos (Android offers all of them or the ones you pick). */
    val askMedia: () -> Unit = {},
    /** 0.5.0: the transcript screen (voice process), to start transcribing; Settings › Voice › Transcription check. */
    val transcribe: () -> Unit = {},
    /** 1.2.4: car mode by hand, for no car (ui/car/CarButton). */
    val carMode: () -> Unit = {},
    /** 0.5.0: the interpreter (face to face, spoken translations). */
    val interpret: () -> Unit = {},
    val openTranscriptionCheck: () -> Unit = {},
    /** 0.5.0: the fast translation engine's files (Settings › Conversation › Fast translation). */
    val mtDownload: () -> Unit = {},
    val mtCancel: () -> Unit = {},
    val mtDelete: () -> Unit = {},
    /** 0.5.0, phase 5.3: "Your voice" (voice process), and deleting the voiceprint (file and key). */
    val openVoiceprint: () -> Unit = {},
    val deleteVoiceprint: () -> Unit = {},
    /** 0.8: a runtime permission asked from its own settings row (Nearby devices, Phone). */
    val askPermission: (String) -> Unit = {},
    /** 0.8: the panel opens to run a routine (Run now), or with a Ready card (its key). */
    val runRoutine: (String) -> Unit = {},
    val openReady: (String) -> Unit = {},
    /** 1.2: the setup guide asks for the self-test of the GPU (or a beta TPU build), when one is due. */
    val checkModel: () -> Unit = {},
    /** 0.4.7: Settings › Model › "Try the GPU again" after it failed. */
    val tryGpuAgain: () -> Unit = {},
    /** 0.8: Settings › Model › "Try the TPU again" after the beta TPU build failed. */
    val tryTpuAgain: () -> Unit = {},
    /** 0.4.7: a model problem's report, as you see it before you copy or share it (blocking: call it off the main thread). */
    val reportText: (ModelProblem) -> String = { "" },
    val copyReport: (String) -> Unit = {},
    val shareReport: (String) -> Unit = {},
    val dismissProblem: (ModelProblem) -> Unit = {},
    /** 0.7: "Delete" on a problem in the Model tab's list. */
    val deleteProblem: (ModelProblem) -> Unit = {},
    /** 0.9: Termux's RUN_COMMAND permission (Settings › Termux), asked for here only, as every permission is. */
    val askTermux: () -> Unit = {},
    /** 1.0: the setup guide, where Finish later left it or from Welcome (Home, Settings › About). */
    val openGuide: () -> Unit = {},
    /** HS3: the Notes tab at its Lists section ([lists]) or its notes, from Quick access. */
    val openNotes: (lists: Boolean) -> Unit = {},
    /** RP3: a reply pressed and held in History: the card for that turn ([app.heyrobot.core.feedback.ReportTurn.of]). */
    val reportTurn: (List<app.heyrobot.core.ChatTurn>, String, String) -> Unit = { _, _, _ -> },
)
