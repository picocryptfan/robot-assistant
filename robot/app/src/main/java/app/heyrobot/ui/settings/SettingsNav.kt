// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.settings

import android.content.Intent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.heyrobot.core.CalendarInfo
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.TranscriptIds
import app.heyrobot.core.feedback.FeedbackEntry
import app.heyrobot.core.feedback.FeedbackKind
import app.heyrobot.sys.AppPages
import app.heyrobot.sys.LookStore
import app.heyrobot.ui.AdbFixScreen
import app.heyrobot.ui.AppActions
import app.heyrobot.ui.BargeTestScreen
import app.heyrobot.ui.NotificationAccessScreen
import app.heyrobot.ui.Page
import app.heyrobot.ui.ROBOT_LICENCE
import app.heyrobot.ui.Snapshot
import app.heyrobot.ui.Tab
import app.heyrobot.ui.WeatherSettingsScreen
import app.heyrobot.ui.model.ModelRoute
import kotlin.reflect.KProperty

// MAIN PROCESS. Settings' sub-pages by route (Page.Settings, which survives a recreation as "settings:<route>"), the
// pages open over the tabs (PageStack: Back goes up one page, as in Android's Settings), and where a link from outside
// the app opens it (AppRoutes; 0.7: Send feedback from the panel). New pages are added here, with what they need already
// passed in, so MainActivity never changes for them.

object SettingsRoutes {
    /** 1.4: Settings › Model, the Model tab until Files took its place (files-1.4-plan.md Q1); its pages are "model/…". */
    const val MODEL = "model"
    const val VOICE = "voice"
    const val BARGE_IN = "voice/barge-in"
    const val ACTIONS = "actions"
    const val PEOPLE_NOTES_CALENDAR = "people-notes-calendar"
    /** Spoken log: Settings › Logbook (its own file, logbook_settings.json). */
    const val LOGBOOK = "logbook"
    const val WEATHER = "weather"
    /** 0.9: Settings › Web search (its own file, web.json). */
    const val WEB_SEARCH = "web-search"
    const val HISTORY = "history"
    const val DISPLAY = "display"
    /** 0.7: Settings › Memory. */
    const val MEMORY = "memory"
    /** 1.4: Settings › Files (Robot Files' own files: sys/FilesVault.kt). */
    const val FILES = "files"
    /** 1.4 Lists: Settings › Lists (sys/ListsVault.kt), beside Settings › Files. */
    const val LISTS = "lists"
    /** Wikipedia P3: Settings › Wikipedia on this phone (sys/WikiStore.kt). */
    const val WIKIPEDIA = "wikipedia"
    /** Settings › Ask about your screenshots (sys/ShotsVault.kt). */
    const val SCREENSHOTS = "screenshots"
    /** 1.4: Settings › Files › Scan a document (F5; the Files screen's Scan button from F7). */
    const val FILES_SCAN = "files/scan"
    const val ADVANCED = "advanced"
    const val ABOUT = "about"
    /** 0.8: Settings › Routines, the morning brief's page and each routine's (routines.json, not settings.json). */
    const val ROUTINES = "routines"
    /** 1.1: Settings › Skills and each skill's page (skills.json, not settings.json). */
    const val SKILLS = "skills"
    /** Settings › About › Updates (the built-in updater); its notifications open it too. */
    const val UPDATES = "updates"
    /** 0.7: Settings › Messages (messages.json). */
    const val MESSAGES = "messages"
    /** 0.8: Settings › Headset and Settings › Car mode (with Add your car), from headset.json, car.json, places.json, devices.json. */
    const val HEADSET = "headset"
    const val CAR = "car"
    /** Settings › Advanced › ADB fixes › one fix, by its id (core AdbFixes). */
    fun adbFix(id: String) = "adb/$id" // l10n: not text (a route)
    /** Settings › People › Notification access: the three steps. */
    const val NOTIFICATION_ACCESS = "people/notification-access"
    /** 0.7: Settings › About › Send feedback ([feedback] gives where it was opened from, the kind and a problem to report). */
    const val FEEDBACK = "about/feedback"
    fun feedback(entry: FeedbackEntry, kind: FeedbackKind? = null, problem: Long? = null): String =
        FEEDBACK + "?e=" + entry.key + (kind?.let { "&k=" + it.name.lowercase() } ?: "") + (problem?.let { "&p=$it" } ?: "")
    /** 1.1: Settings › About › Support Robot (Back goes to About). */
    const val SUPPORT = "about/support"
    /** RP5: Settings › About › Reports you sent (Back goes to About; the card's menu opens it too). */
    const val REPORTS_SENT = "about/reports-sent"
    /** 0.9: Settings › Termux, the Termux agent's set-up and settings. */
    const val TERMUX = "termux"
    /** 1.1: Settings › Language (the menus' language and the one Robot answers in). */
    const val LANGUAGE = "language"
    /** 1.1: Settings › Phone lock and its pages (files/robot/lock, not settings.json). */
    const val PHONE_LOCK = "phone-lock"
    /** App pause (files/robot/app_pause.json, not settings.json). */
    const val APP_PAUSE = "app-pause"
    /** 1.1: Settings › Back up and restore (backup.json and backup_state.json, not settings.json). */
    const val BACKUP = "backup"
    /** The everyday set: Settings › Safety & privacy › What went online (sys/NetLog's record; everyday_settings.json's switch). */
    const val ONLINE = "online"
    /** 1.5: Settings › Robot to Robot and its pages (ui/link LinkRoutes; link_settings.json, not settings.json). */
    const val LINK = "link"
}

/** The page for [route]; an unknown one (from a newer version's saved state) goes back to Settings. */
@Composable
fun SettingsNav(
    route: String,
    s: RobotSettings,
    snap: Snapshot,
    calendars: List<CalendarInfo>,
    update: (RobotSettings) -> Unit,
    a: AppActions,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    busy: String? = null,
) {
    // Settings › Model (1.4: a page of Settings, no longer a tab) and its pages.
    if (route == SettingsRoutes.MODEL) return app.heyrobot.ui.model.ModelScreen(s, update, snap, a, onBack = onBack, snackbar = snackbar)
    if (route.startsWith("model/") && ModelRoute(route, s, update, snap, busy, a, snackbar, onBack)) return
    // 0.8: Settings › Routines and its pages.
    if (route == SettingsRoutes.ROUTINES || route.startsWith(SettingsRoutes.ROUTINES + "/")) return RoutinesRoute(route, s, snap, a, snackbar, onBack)
    // 1.1: Settings › Skills and each skill's page.
    if (route == SettingsRoutes.SKILLS || route.startsWith(SettingsRoutes.SKILLS + "/")) return SkillsRoute(route, a, snackbar, onBack)
    // 1.1: Settings › Phone lock and its pages.
    if (route == SettingsRoutes.PHONE_LOCK || route.startsWith(SettingsRoutes.PHONE_LOCK + "/")) return PhoneLockRoute(route, a, snackbar, onBack)
    if (route == SettingsRoutes.APP_PAUSE) return AppPauseScreen(onBack)
    // 0.8: Settings › Headset, Settings › Car mode and Add your car.
    if (route == SettingsRoutes.HEADSET || route == SettingsRoutes.CAR || route.startsWith(SettingsRoutes.CAR + "/")) return HandsFreeRoute(route, a, snackbar, onBack)
    // 1.5: Settings › Robot to Robot, pairing, and each pairing's pages.
    if (route == SettingsRoutes.LINK || route.startsWith(SettingsRoutes.LINK + "/")) return app.heyrobot.ui.link.LinkRoute(route, a, snackbar, onBack)
    when (route) {
        SettingsRoutes.DISPLAY -> {
            val ctx = LocalContext.current
            DisplaySettingsScreen(LookStore.current(ctx), onChange = { LookStore.save(ctx, it) }, onBack = onBack)
        }
        SettingsRoutes.VOICE -> VoiceSettingsScreen(s, snap, update, a, snackbar, onBack)
        SettingsRoutes.BARGE_IN -> BargeTestScreen(s, snap, a, snackbar, onBack)
        SettingsRoutes.ACTIONS -> ActionsSettingsScreen(s, snap, update, a, snackbar, onBack)
        SettingsRoutes.PEOPLE_NOTES_CALENDAR -> PeopleNotesCalendarScreen(s, snap, calendars, update, a, snackbar, onBack)
        SettingsRoutes.WEATHER -> WeatherSettingsScreen(s, snap, update, a, snackbar, onBack)
        SettingsRoutes.WEB_SEARCH -> WebSearchRoute(s, a, snackbar, onBack)
        SettingsRoutes.HISTORY -> HistorySettingsScreen(s, update, a, snackbar, onBack)
        SettingsRoutes.MEMORY -> MemorySettingsRoute(a, snackbar, onBack)
        SettingsRoutes.FILES -> FilesSettingsRoute(a, snackbar, onBack)
        SettingsRoutes.LISTS -> ListsSettingsRoute(a, snackbar, onBack)
        SettingsRoutes.WIKIPEDIA -> WikipediaSettingsRoute(a, snackbar, onBack)
        SettingsRoutes.SCREENSHOTS -> ShotsSettingsRoute(a, snackbar, onBack)
        SettingsRoutes.LOGBOOK -> LogbookSettingsScreen(a, snackbar, onBack)
        SettingsRoutes.FILES_SCAN -> app.heyrobot.ui.files.ScanRoute(snackbar, onBack)
        SettingsRoutes.ADVANCED -> AdvancedSettingsScreen(a, onBack)
        SettingsRoutes.ABOUT -> AboutSettingsScreen(a, onBack)
        SettingsRoutes.SUPPORT -> SupportRoute(snackbar, onBack)
        SettingsRoutes.REPORTS_SENT -> SentReportsRoute(snackbar, onBack)
        SettingsRoutes.BACKUP -> BackupSettingsScreen(onBack)
        SettingsRoutes.UPDATES -> UpdatesRoute(snackbar, onBack,
            onReport = { a.openPage(Page.Settings(SettingsRoutes.feedback(FeedbackEntry.UPDATER, FeedbackKind.BUG))) })
        SettingsRoutes.NOTIFICATION_ACCESS -> NotificationAccessScreen(snap.facts, onBack)
        SettingsRoutes.MESSAGES -> {
            val ctx = LocalContext.current
            MessagesSettingsScreen(messagesFile(), snap.facts, onEdit = { app.heyrobot.sys.MessagesStore.update(ctx, it) }, a, onBack)
        }
        SettingsRoutes.TERMUX -> TermuxRoute(a, snackbar, onBack, snap.facts?.active)
        SettingsRoutes.LANGUAGE -> LanguageSettingsScreen(s, update, snackbar, onBack)
        SettingsRoutes.ONLINE -> OnlineScreen(a, snackbar, onBack)
        else -> when {
            route.startsWith("adb/") -> AdbFixScreen(route.removePrefix("adb/"), snackbar, onBack)
            route.startsWith(SettingsRoutes.FEEDBACK) -> FeedbackRoute(route, snap, snackbar, onBack) { a.openPage(Page.Settings(SettingsRoutes.REPORTS_SENT)) }
            else -> LaunchedEffect(route) { onBack() }
        }
    }
}

/**
 * Where Back goes from [p] when nothing was open under it (a link from another screen or app opened it, or Android
 * restored it alone): the page it sits under in Settings, or null for the tabs.
 */
fun parentOf(p: Page): Page? = when (p) {
    is Page.Settings -> when {
        p.route == SettingsRoutes.NOTIFICATION_ACCESS -> Page.People
        // Settings › About › Updates, which the updater's notifications open alone.
        p.route == SettingsRoutes.UPDATES -> Page.Settings(SettingsRoutes.ABOUT)
        // Send feedback: About when it was opened there, else the tabs (Settings › Model's problems, the panel).
        p.route.startsWith(SettingsRoutes.FEEDBACK) -> if (FeedbackArgs.of(p.route).entry == FeedbackEntry.ABOUT) Page.Settings(SettingsRoutes.ABOUT) else null
        p.route.startsWith("adb/") -> Page.AdbFixes
        // What went online sits under Settings › Safety & privacy.
        p.route == SettingsRoutes.ONLINE -> Page.Safety
        // 1.4: scanning, opened from the Files tab's Scan button: Back goes to the tab.
        p.route == SettingsRoutes.FILES_SCAN -> null
        // 1.5: a pairing's Robot link sits under Settings › Robot to Robot (its own pages under it).
        p.route.startsWith(SettingsRoutes.LINK + "/p/") && p.route.count { it == '/' } == 2 -> Page.Settings(SettingsRoutes.LINK)
        // A model's page (and a voice bundle's, "model/voice/…") sits under Settings › Model.
        p.route.startsWith(SettingsRoutes.MODEL + "/") -> Page.Settings(SettingsRoutes.MODEL)
        '/' in p.route -> Page.Settings(p.route.substringBeforeLast('/'))
        else -> null
    }
    Page.WakeTest -> Page.WakePhrases
    is Page.PersonEdit -> Page.People
    is Page.Helper, Page.AddHelper -> Page.Helpers
    is Page.Transcript -> Page.Transcripts
    is Page.Licence -> if (p.file != null && p.id != ROBOT_LICENCE) Page.Licence(p.id) else Page.Licences
    else -> null
}

/**
 * The pages open over the tabs, the last one shown. A page opens over the one showing; Back closes it and shows the one
 * under it, or [parentOf] for a page that was opened alone. The whole stack survives a recreation (rotation, the process
 * killed), each page as Page.Saver writes it, one per line.
 */
@Stable
class PageStack(initial: List<Page> = emptyList()) {
    var pages by mutableStateOf(initial)
        private set

    val top: Page? get() = pages.lastOrNull()

    /** Opens [p] over the page showing; a page already open below goes back to it; null closes them all (a tab shows). */
    fun open(p: Page?) {
        pages = when {
            p == null -> emptyList()
            p in pages -> pages.subList(0, pages.indexOf(p) + 1).toList()
            else -> pages + p
        }
    }

    /** [p] in place of the page showing (a new note's first save gives it its id; a helper just added opens its page). */
    fun replace(p: Page) {
        pages = pages.dropLast(1) + p
    }

    /** The page that car mode opened, and how to leave for it: Back from that page goes there, never to Robot's home. */
    var leaveAt: Page? = null
    var leave: () -> Unit = {}

    /** Back: the page under the one showing, or its parent when it was alone. */
    fun back() {
        if (top != null && top == leaveAt) return leave()
        pages = if (pages.size > 1) pages.dropLast(1) else listOfNotNull(top?.let(::parentOf))
    }

    /** `var page by stack`: the page showing; setting it opens a page ([open]). */
    operator fun getValue(thisRef: Any?, property: KProperty<*>): Page? = top

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: Page?) = open(value)

    companion object {
        val Saver: Saver<PageStack, String> = Saver(
            save = { st -> val scope = this; st.pages.mapNotNull { p -> with(Page.Saver) { scope.save(p) } }.joinToString("\n") },
            // A single page is what 0.6.0 saved, and reads as a stack of one.
            restore = { v -> PageStack(v.split('\n').mapNotNull { Page.Saver.restore(it) }) },
        )
    }
}

/** The app's open pages, kept across a recreation. */
@Composable
fun rememberPageStack(): PageStack = rememberSaveable(saver = PageStack.Saver) { PageStack() }

/**
 * Where the app opens when another screen or app asks for a page (AppPages): the Robot Notes icon, a card's "Allow"
 * (Assistant setup's permissions), a chat-only model's "Open Model", the transcript screen's links, the tile's long press,
 * the summary screen's "Helpers", the updater's notifications.
 */
object AppRoutes {
    /** The page [i] opens when car mode asked for it: only car mode's own two, whatever else an intent says. */
    fun fromCar(i: Intent?): String? = i?.takeIf { it.getBooleanExtra(AppPages.EXTRA_FROM_CAR, false) }?.getStringExtra(AppPages.EXTRA)
        ?.takeIf { it == AppPages.CAR_SETTINGS || it == AppPages.MESSAGES_SETTINGS }

    /** What [i] asks for, as a route [target] understands, or null. */
    fun of(i: Intent?, own: Boolean? = null): String? = when {
        i == null -> null
        i.component?.className == AppPages.NOTES_ALIAS -> AppPages.NOTES
        // 1.4: the "Robot Files" icon.
        i.component?.className == AppPages.FILES_ALIAS -> AppPages.FILES_ICON
        // 0.5.0: a long press on the "Transcribe" tile.
        i.action == "android.service.quicksettings.action.QS_TILE_PREFERENCES" -> AppPages.CONVERSATION_SETTINGS
        // 0.5.0: the Transcripts library, or one transcript (the transcript screen's "Open", the "Transcripts" shortcut).
        i.getStringExtra(AppPages.EXTRA) == AppPages.TRANSCRIPTS ->
            i.getStringExtra(AppPages.EXTRA_TRANSCRIPT)?.takeIf { TranscriptIds.valid(it) }?.let { id ->
                // A summary's [14:03] link: that line in view (phase 5.6).
                val line = i.getIntExtra(AppPages.EXTRA_LINE, -1)
                "${AppPages.TRANSCRIPTS}:$id" + if (line >= 0) ":$line" else ""
            } ?: AppPages.TRANSCRIPTS
        // Settings › Conversation also from the transcript screen's speaker-model offer (it only opens the page); Settings ›
        // Model from a chat-only model's answer to an action (0.4.3); Settings › About › Updates from the updater's notifications;
        // Settings › Memory from a memory card's "Open Memory" (0.7).
        // 1.4 F12: a tax pack's or an expense report's page in Files (the panel's card).
        i.getStringExtra(AppPages.EXTRA)?.let(AppPages::filesPack) != null -> i.getStringExtra(AppPages.EXTRA)
        // 1.4 Lists (LS5): a list's page, from a list card's "Open Shopping" (an id only).
        i.getStringExtra(AppPages.EXTRA)?.let(AppPages::listPage) != null -> i.getStringExtra(AppPages.EXTRA)
        // 1.4: one skill's page, from a lock, door or alarm step refused by voice (an id only).
        skillFrom(i.getStringExtra(AppPages.EXTRA), own) != null -> i.getStringExtra(AppPages.EXTRA)
        // 0.7: Send feedback from a feedback phrase in the panel, with its kind only (the words come in a file of Robot's own).
        i.getStringExtra(AppPages.EXTRA) == AppPages.FEEDBACK ->
            AppPages.FEEDBACK + (FeedbackKind.of(i.getStringExtra(AppPages.EXTRA_FEEDBACK_KIND))?.let { ":" + it.name.lowercase() } ?: "")
        else -> byExtra(i.getStringExtra(AppPages.EXTRA))
    }

    /**
     * The plain pages an intent's [AppPages.EXTRA] may open: [r] if it's one, else null. today-fix-d: with History and the
     * Calendar tab ("show my history", "show my calendar"), which were missing, so the panel's hand-off opened nothing.
     */
    /**
     * Low 9: a skill's page route [r], only when the launch came from Robot itself ([own]); null, when Android can't say
     * (below 14, or a new intent below 15), is taken as for a list's page, never weaker.
     */
    fun skillFrom(r: String?, own: Boolean?): String? = r?.takeIf { own != false && AppPages.skillPage(it) != null }

    fun byExtra(r: String?): String? = r?.takeIf { it in BY_EXTRA }

    private val BY_EXTRA = setOf(AppPages.NOTES, AppPages.PERMISSIONS, AppPages.CONVERSATION_SETTINGS, AppPages.MODEL, AppPages.HELPERS,
        AppPages.ROUTINES, AppPages.CAR_SETTINGS, AppPages.MESSAGES_SETTINGS, AppPages.UPDATES, AppPages.MEMORY, AppPages.SETTINGS,
        AppPages.PHONE_LOCK, AppPages.BACKUP, AppPages.FILES, AppPages.VOICE, AppPages.SETUP, AppPages.LINK_REQUESTS, AppPages.LINK_PAIR,
        AppPages.HISTORY, AppPages.CALENDAR, AppPages.SKILL_IMPORT, AppPages.QUICK, AppPages.WHATS_NEW)

    /**
     * What a route opens: a [tab] (every page closed), or a [page] over the one showing; [notesIcon]: from Robot Notes'
     * icon, [filesIcon] from Robot Files' (Back then leaves the app).
     */
    data class Target(val tab: Tab? = null, val page: Page? = null, val notesIcon: Boolean = false, val filesIcon: Boolean = false,
        /** 1.4 F12: a pack's page to open in the Files tab (AppPages.filesPack). */
        val filesPack: String? = null,
        /** 1.4 Lists (LS5): the Notes tab shows its Lists section. */
        val lists: Boolean = false)

    fun target(r: String): Target? = when {
        r == AppPages.NOTES -> Target(tab = Tab.NOTES, notesIcon = true)
        r == AppPages.PERMISSIONS -> Target(page = Page.Setup(people = true))
        r == AppPages.SETUP -> Target(page = Page.Setup())
        r == AppPages.TRANSCRIPTS -> Target(page = Page.Transcripts)
        r.startsWith(AppPages.TRANSCRIPTS + ":") -> r.split(':').let { p -> Target(page = Page.Transcript(p[1], p.getOrNull(2)?.toIntOrNull())) }
        r == AppPages.CONVERSATION_SETTINGS -> Target(page = Page.ConversationSettings)
        r == AppPages.HELPERS -> Target(page = Page.Helpers)
        // 1.4: Settings › Model, over the Settings tab (Back goes there).
        r == AppPages.MODEL -> Target(tab = Tab.SETTINGS, page = Page.Settings(SettingsRoutes.MODEL))
        r == AppPages.ROUTINES -> Target(page = Page.Settings(SettingsRoutes.ROUTINES))
        r == AppPages.CAR_SETTINGS -> Target(page = Page.Settings(SettingsRoutes.CAR))
        r == AppPages.MESSAGES_SETTINGS -> Target(page = Page.Settings(SettingsRoutes.MESSAGES))
        r == AppPages.UPDATES -> Target(page = Page.Settings(SettingsRoutes.UPDATES))
        r == AppPages.SETTINGS -> Target(tab = Tab.SETTINGS)
        r == AppPages.HISTORY -> Target(page = Page.History)
        r == AppPages.QUICK -> Target(tab = Tab.HOME, page = Page.Quick)
        r == AppPages.CALENDAR -> Target(tab = Tab.CALENDAR)
        r == AppPages.MEMORY -> Target(page = Page.Settings(SettingsRoutes.MEMORY))
        r == AppPages.PHONE_LOCK -> Target(page = Page.Settings(SettingsRoutes.PHONE_LOCK))
        r == AppPages.BACKUP -> Target(page = Page.Settings(SettingsRoutes.BACKUP))
        // Everyday set, E6: from Android's text-to-speech settings (Robot's engine's settings, its voice download).
        r == AppPages.VOICE -> Target(tab = Tab.SETTINGS, page = Page.Settings(SettingsRoutes.VOICE))
        // 1.5 L6: Requests, from a Robot to Robot notification or the panel's Open Requests.
        r == AppPages.SKILL_IMPORT -> Target(page = Page.Settings(SkillShareRoutes.IMPORT))
        r == AppPages.LINK_REQUESTS -> Target(page = Page.Settings(app.heyrobot.ui.link.LinkRoutes.REQUESTS))
        r == AppPages.LINK_PAIR -> Target(page = Page.Settings(app.heyrobot.ui.link.LinkRoutes.PAIR))
        // 1.4: the Files tab (a filing notification's tap opens your Inbox there), and from the "Robot Files" icon.
        r == AppPages.FILES -> Target(tab = Tab.FILES)
        r == AppPages.FILES_ICON -> Target(tab = Tab.FILES, filesIcon = true)
        AppPages.filesPack(r) != null -> Target(tab = Tab.FILES, filesPack = r)
        AppPages.listPage(r) != null -> Target(tab = Tab.NOTES, page = Page.ListPage(AppPages.listPage(r)!!), lists = true)
        AppPages.skillPage(r) != null -> Target(tab = Tab.SETTINGS, page = Page.Settings(SkillRoutes.skill(AppPages.skillPage(r)!!)))
        r == AppPages.FEEDBACK || r.startsWith(AppPages.FEEDBACK + ":") ->
            Target(page = Page.Settings(SettingsRoutes.feedback(FeedbackEntry.VOICE, FeedbackKind.of(r.substringAfter(':', "")))))
        else -> null
    }
}
