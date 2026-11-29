// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.backup

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import app.heyrobot.core.BriefReminders
import app.heyrobot.core.ConversationCodec
import app.heyrobot.core.LookSettings
import app.heyrobot.core.NoteCodec
import app.heyrobot.core.SealedEnvelope
import app.heyrobot.core.PeopleFile
import app.heyrobot.core.RLog
import app.heyrobot.core.RobotSettings
import app.heyrobot.core.RoutineCodec
import app.heyrobot.core.RoutineFile
import app.heyrobot.core.RoutineSettingsCodec
import app.heyrobot.core.SessionHeartbeat
import app.heyrobot.core.TranscriptFiles
import app.heyrobot.core.TranscriptIds
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.backup.BackupCaps
import app.heyrobot.core.backup.BackupCategory
import app.heyrobot.core.backup.BackupException
import app.heyrobot.core.backup.BackupExport
import app.heyrobot.core.backup.BackupFormat
import app.heyrobot.core.backup.BackupHeader
import app.heyrobot.core.backup.BackupKey
import app.heyrobot.core.backup.CantFinish
import app.heyrobot.core.backup.CategoryOutcome
import app.heyrobot.core.backup.RestoreFinish
import app.heyrobot.core.backup.OpenProblem
import app.heyrobot.core.backup.PhoneHas
import app.heyrobot.core.backup.PlanSkip
import app.heyrobot.core.backup.RestoreMerge
import app.heyrobot.core.backup.RestoreMode
import app.heyrobot.core.backup.RestorePlan
import app.heyrobot.core.backup.RestoreProcess
import app.heyrobot.core.backup.RestoreReader
import app.heyrobot.core.backup.RestoreRefs
import app.heyrobot.core.backup.RestoreResult
import app.heyrobot.core.backup.RestoreSafety
import app.heyrobot.core.backup.RestoreTaint
import app.heyrobot.core.backup.SettingsNow
import app.heyrobot.core.backup.StagedFiles
import app.heyrobot.core.backup.VerifiedBackup
import app.heyrobot.core.feedback.FeedbackPrefs
import app.heyrobot.core.lock.LockCodec
import app.heyrobot.core.lock.LockFileRead
import app.heyrobot.core.memory.MemoryCodec
import app.heyrobot.core.memory.MemoryLoad
import app.heyrobot.core.memory.MemoryRestore
import app.heyrobot.core.memory.MemorySettings
import app.heyrobot.core.messages.MessagesFile
import app.heyrobot.core.output.CarFile
import app.heyrobot.core.output.DeviceFile
import app.heyrobot.core.output.DeviceMemory
import app.heyrobot.core.output.HandsFreeStore
import app.heyrobot.core.output.HeadsetFile
import app.heyrobot.core.output.Places
import app.heyrobot.core.readOrNull
import app.heyrobot.core.writeAtomic
import app.heyrobot.lock.LockStore
import app.heyrobot.sys.AppLanguage
import app.heyrobot.sys.Assistant
import app.heyrobot.sys.RobotTimers
import app.heyrobot.sys.HandsFreeFiles
import app.heyrobot.sys.MemoryFiles
import app.heyrobot.sys.MemorySettingsStore
import app.heyrobot.sys.NotesFiles
import app.heyrobot.sys.Paths
import app.heyrobot.sys.ConversationStore
import app.heyrobot.sys.HistoryFiles
import app.heyrobot.core.HistoryEnvelope
import app.heyrobot.core.writeAtomicBytes
import app.heyrobot.sys.PeopleFiles
import app.heyrobot.sys.RestoreFiles
import app.heyrobot.sys.RoutineFiles
import app.heyrobot.sys.SkillFiles
import app.heyrobot.core.skills.SkillCodec
import app.heyrobot.core.skills.SkillFile
import app.heyrobot.core.skills.SkillIds
import app.heyrobot.core.skills.SkillStore
import app.heyrobot.sys.SettingsStore
import app.heyrobot.sys.TermuxStore
import app.heyrobot.sys.VoiceprintFiles
import app.heyrobot.sys.WebStore
import app.heyrobot.core.backup.FilesBackup
import app.heyrobot.core.backup.FilesHere
import app.heyrobot.core.backup.FilesMerge
import app.heyrobot.core.backup.FilesRestored
import app.heyrobot.core.backup.JournalState
import app.heyrobot.core.backup.NotNow
import app.heyrobot.core.backup.Recovered
import app.heyrobot.core.files.FileException
import app.heyrobot.core.files.FileId
import app.heyrobot.core.files.FileIndex
import app.heyrobot.core.files.FileProblem
import app.heyrobot.core.files.FileStore
import app.heyrobot.core.files.FilesSettingsCodec
import app.heyrobot.core.files.IndexLoad
import app.heyrobot.core.parse.FileType
import app.heyrobot.core.connect.ConnFile
import app.heyrobot.core.connect.ConnectionCodec
import app.heyrobot.sys.ConnFiles
import app.heyrobot.sys.ConnKeyFiles
import app.heyrobot.sys.FilesSettingsStore
import app.heyrobot.sys.FilesVault
import app.heyrobot.sys.RobotFiles
import app.heyrobot.sys.ListsFiles
import app.heyrobot.sys.ListsFollow
import app.heyrobot.sys.ListsRestore
import app.heyrobot.sys.ListsSettingsStore
import app.heyrobot.sys.ListsVault
import app.heyrobot.core.backup.ListsHere
import app.heyrobot.core.i18n.ListsStrings
import app.heyrobot.core.lists.ListRole
import app.heyrobot.core.lists.ListsLoad
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import app.heyrobot.core.everyday.EverydaySettingsCodec
import app.heyrobot.sys.EverydaySettingsStore

// :VOICE PROCESS (docs/plans/backup-1.1-design.md §7). A restore: the picked file copied in (encrypted) to
// files/robot/restore/incoming, its header and passphrase checked, the whole file verified before anything is written,
// the preview's facts about this phone, then each chosen category written whole through the journal (core
// RestoreJournal): People and Memory through their stores' own atomic writes, Headset and car and Routines staged and
// written under their stores' locks, Notes, History and Transcripts staged and moved in, keys and the voiceprint saved
// straight to new Keystore keys (BackupSecrets). The main app's settings files and Phone lock's locks.json are staged here
// and written by the main app at its next start (sys/RestoreApply), which the restart brings. 1.4: Robot Files' files sealed
// again under this phone's robot_files_v1 into restore/files/ during the same pass, then committed through its vault
// (FileStore.restoreIn). C10: Skills connections staged and written under skills.lock (ConnStore), this phone's keys of the
// connections that go deleted first in the same step; connection keys saved as helper keys are, each with a fresh Keystore
// key (BackupSecrets). Nothing of the file's content is logged: the voice log gets codes (events 241, 242).

internal class RestoreSession(private val ctx: Context,
                              /** 1.4: this process's Robot Lists (a test's own vault with software keys). */
                              private val lists: () -> ListsVault = { ListsFiles.vault(ctx) },
                              /** 1.4: this process's Robot Files (a test's own vault with a software key). */
                              private val files: () -> FilesVault = { RobotFiles.vault(ctx) }) : AutoCloseable {
    init { sessions.incrementAndGet() }
    private var closed = false

    var header: BackupHeader? = null
        private set
    private var key: BackupKey? = null
    var verified: VerifiedBackup? = null
        private set

    private val incoming get() = RestoreFiles.incoming(ctx)
    private fun open(): InputStream = incoming.inputStream().buffered(BackupFormat.CHUNK)

    /** Why the file can't be opened before its passphrase: a problem of the file, too little space, a recording, a lock. */
    sealed class Refused {
        class File(val problem: OpenProblem) : Refused()
        class NoSpace(val bytes: Long) : Refused()
        data object Recording : Refused()
        data object Locked : Refused()
    }

    /** A transcription is running now (its heartbeat is fresh): a restore waits for it to stop. */
    fun recording(now: Long = System.currentTimeMillis()): Boolean =
        SessionHeartbeat.fromJson(readOrNull(File(transcriptsDir(), SessionHeartbeat.FILE)))?.let { now - it.beatAt < HEARTBEAT_MS } == true

    /** Steps 2 and 3: the header read, the free space checked, the encrypted file copied in. Null: copied. */
    fun copyIn(uri: Uri, progress: (Float) -> Unit): Refused? {
        if (Assistant.locked(ctx)) return Refused.Locked
        if (recording()) return Refused.Recording
        // F91: a copy left by a restore cut short doesn't count against this one's space check.
        incoming.delete()
        val cr = ctx.contentResolver
        val size = try {
            cr.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L } ?: -1L
        } catch (_: Throwable) { -1L }
        if (size > BackupCaps.MAX_TOTAL + BackupCaps.MAX_TOTAL / 4000) return refused(OpenProblem.TOO_BIG)
        try {
            val input = cr.openInputStream(uri) ?: return refused(OpenProblem.NOT_A_BACKUP)
            input.use { i ->
                val start = ByteArray(BackupFormat.HEADER_SIZE)
                var n = 0
                while (n < start.size) { val k = i.read(start, n, start.size - n); if (k < 0) return refused(OpenProblem.NOT_A_BACKUP); n += k }
                val h = try { RestoreReader.header(start) } catch (x: BackupException) { return refused(x.problem) }
                // The copy, what it unpacks to, and room to spare (EST).
                if (size > 0) {
                    val need = 2 * size + SPARE
                    val free = StatFs(ctx.filesDir.path).availableBytes
                    if (free < need) return Refused.NoSpace(need - free)
                }
                RestoreFiles.dir(ctx).mkdirs()
                incoming.outputStream().buffered(BackupFormat.CHUNK).use { out ->
                    out.write(start)
                    val buf = ByteArray(BackupFormat.CHUNK)
                    var total = start.size.toLong()
                    while (true) {
                        val k = i.read(buf)
                        if (k < 0) break
                        out.write(buf, 0, k)
                        total += k
                        if (total > BackupCaps.MAX_TOTAL + BackupCaps.MAX_TOTAL / 4000) { incoming.delete(); return refused(OpenProblem.TOO_BIG) }
                        if (size > 0) progress((total.toFloat() / size).coerceAtMost(1f))
                    }
                }
                header = h
            }
        } catch (t: Throwable) {
            RLog.w("restore_copy", t)
            incoming.delete()
            return refused(OpenProblem.NOT_A_BACKUP)
        }
        return null
    }

    private fun refused(p: OpenProblem): Refused {
        VoiceLog.add(VoiceEvent.RESTORE_OPEN, p.id, header?.format ?: 0)
        return Refused.File(p)
    }

    /** Step 4: the passphrase (Argon2id, then chunk 0 decides). Null: opened. */
    fun unlock(passphrase: CharSequence): OpenProblem? = attempt {
        key?.close()
        key = RestoreReader.unlock(::open, header!!, passphrase)
    }

    /** Step 5: the whole file read and checked; nothing of yours is written. Null: verified. */
    fun verify(progress: (Long) -> Unit): OpenProblem? = attempt {
        verified = RestoreReader.verify(::open, header!!, key!!, progress)
        VoiceLog.add(VoiceEvent.RESTORE_OPEN, 0, header!!.format)
    }

    private fun attempt(block: () -> Unit): OpenProblem? = try {
        block()
        null
    } catch (x: BackupException) {
        VoiceLog.add(VoiceEvent.RESTORE_OPEN, x.problem.id, header?.format ?: 0)
        x.problem
    } catch (t: Throwable) {
        RLog.w("restore_open", t)
        VoiceLog.add(VoiceEvent.RESTORE_OPEN, OpenProblem.DAMAGED.id, header?.format ?: 0)
        OpenProblem.DAMAGED
    }

    // ------------------------------------------------------------------------------------------------- this phone now

    private fun transcriptsDir() = File(ctx.filesDir, TranscriptFiles.DIR)
    private fun haveNotes(): Map<String, Long> = BackupSources.notesWhole(ctx).associate { it.id to it.updated }
    private fun haveHistory(): Map<String, Long> = BackupSources.historyWhole(ctx).associate { it.id to it.updated }
    private fun haveTranscripts(): Set<String> = transcriptsDir().listFiles { f -> f.isDirectory && TranscriptIds.valid(f.name) }.orEmpty().map { it.name }.toSet()
    /** fix-seal-transcripts-d, Low 1: a newer Robot's transcripts, which Replace keeps; when that can't be told, every one here (fail closed). */
    private fun newerTranscripts(): Set<String> = try { app.heyrobot.sys.Transcripts.store(ctx).newer() } catch (t: Throwable) { RLog.w("restore_transcripts_newer", t); haveTranscripts() } // l10n: not text (a log code)

    /** What this phone has now, by category, and its History and Memory switches and lock code (the preview's PhoneHas). */
    fun phone(): PhoneHas {
        // seal-people-fix 1: People that can't be opened is something here (1), never "nobody", and takes no restore.
        val peopleLoad = try { PeopleFiles.store(ctx).load() } catch (t: Throwable) { RLog.w("restore_people_here", t); app.heyrobot.core.PeopleLoad.NotNow }
        val peopleCount = (peopleLoad as? app.heyrobot.core.PeopleLoad.Ok)?.file?.people?.size ?: 1
        val s = SettingsStore.load(ctx)
        val memory = BackupSources.memory(ctx)
        val hf = HandsFreeFiles.store(ctx)
        val counts = mapOf(
            BackupCategory.SETTINGS to if (File(Paths.dir(ctx), "settings.json").isFile) 1 else 0, // l10n: not text (a file name)
            BackupCategory.PEOPLE to peopleCount,
            BackupCategory.MEMORY to (memory?.items?.size ?: 1),
            BackupCategory.HANDSFREE to hf.devices().devices.size + listOfNotNull(hf.places().home, hf.places().work).size,
            BackupCategory.ROUTINES to RoutineFiles.store(ctx).routines().size,
            BackupCategory.SKILLS to SkillFiles.store(ctx).skills().size,
            BackupCategory.PHONE_LOCK to (LockStore.read(ctx).ok?.locks?.size ?: 0),
            BackupCategory.NOTES to NotesFiles.store(ctx).list().size,
            BackupCategory.HISTORY to ConversationStore.list(ctx).size,
            BackupCategory.TRANSCRIPTS to haveTranscripts().size,
            BackupCategory.VOICEPRINT to if (VoiceprintFiles.saved(ctx)) 1 else 0,
            BackupCategory.EVERYDAY to if (EverydaySettingsStore.file(ctx).isFile) 1 else 0,
            BackupCategory.LINKS to if (app.heyrobot.sys.LinkSettingsStore.file(ctx).isFile) 1 else 0,
            BackupCategory.CALENDAR to app.heyrobot.sys.PrivateEventsFiles.events(ctx).size,
            BackupCategory.HOME to if (app.heyrobot.sys.HomeSettingsStore.file(ctx).isFile) 1 else 0,
            BackupCategory.HEADSUP to if (app.heyrobot.sys.HeadsUpStore.file(ctx).isFile) 1 else 0,
            BackupCategory.MOMENTS to RoutineFiles.store(ctx).moments().size,
            BackupCategory.OPEN_APPS to if (app.heyrobot.sys.OpenAppsStore.file(ctx).isFile) 1 else 0,
        )
        // 1.4, Robot Files: its files (counted from their sealed sizes when the list can't be read: no key needed), and
        // whether it can take a restore (its key gone: Replace only; its list unreadable: left out until Start over).
        val fv = files()
        val load = fv.load()
        // F12: travel mode on, Files is left out of a restore and its count is what shows (never the hidden drawers' files).
        val travel = app.heyrobot.core.files.TravelMode.active(FilesSettingsStore.current(ctx))
        val filesCount = when {
            travel -> load.current?.let { app.heyrobot.core.files.TravelMode.shown(it, FilesSettingsStore.current(ctx)).entries.size } ?: 0
            load is IndexLoad.Loaded -> load.index.entries.size
            load == IndexLoad.Empty -> 0
            else -> fv.usage().files
        }
        val filesHere = if (travel) FilesHere.TRAVEL else when (load) {
            IndexLoad.KeyGone -> FilesHere.KEY_GONE
            IndexLoad.Unreadable, is IndexLoad.TooNew -> FilesHere.UNREADABLE
            else -> FilesHere.OK
        }
        // 1.4, Lists: how many lists (one when they can't be read: something is here), and whether they can take a restore.
        val listsLoad = try { lists().load(firstUse = false) } catch (t: Throwable) { RLog.w("restore_lists_here", t); ListsLoad.Locked }
        val listsHere = when (listsLoad) {
            ListsLoad.KeyGone -> ListsHere.KEY_GONE
            ListsLoad.Unreadable, is ListsLoad.TooNew -> ListsHere.UNREADABLE
            else -> ListsHere.OK
        }
        val listsCount = when (listsLoad) {
            is ListsLoad.Loaded -> listsLoad.value.lists.size
            ListsLoad.Empty, ListsLoad.Locked -> 0
            else -> 1
        }
        // spoken-log: the Logbook's entries (one when it can't be read: something is here).
        val logbookCount = BackupSources.logbook(ctx)?.size ?: 1
        // C10: your connections (a damaged or newer connections.json takes no restore: it is never written over) and their keys.
        val conn = ConnFiles.store(ctx).file()
        val connCounts = mapOf(BackupCategory.CONNECTIONS to ((conn as? ConnFile.Ok)?.connections?.size ?: 1),
            BackupCategory.CONN_KEYS to BackupSecrets.connectionsWithKeys(ctx).size)
        // Phone lock's code is verified by :lock's code pad only (CategoryChoice.codeOk); this only says whether one is set.
        return PhoneHas(counts + connCounts + (BackupCategory.FILES to filesCount) + (BackupCategory.LISTS to listsCount) + (BackupCategory.LOGBOOK to logbookCount), historyOn = s.saveHistory,
            memoryOn = MemorySettingsStore.current(ctx).on, lockCode = LockStore.readState(ctx).codeSet, files = filesHere, lists = listsHere,
            connections = conn is ConnFile.Ok, people = app.heyrobot.core.backup.PeopleHere.of(peopleLoad))
    }

    private fun settingsNow(): SettingsNow {
        fun text(name: String) = readOrNull(File(Paths.dir(ctx), name))
        return SettingsNow.withoutUpdates(
            settings = SettingsStore.load(ctx),
            look = LookSettings.fromJson(text(LookSettings.FILE)),
            memory = MemorySettings.fromJson(text(MemorySettings.FILE)),
            messages = MessagesFile.fromJson(text(MessagesFile.FILE)),
            web = WebStore.load(ctx),
            termux = TermuxStore.load(ctx),
            feedback = FeedbackPrefs.fromJson(text(FeedbackPrefs.FILE)),
        )
    }

    /**
     * How many guarded settings [plan] keeps at this phone's value (the preview's "Kept safer"), each counted as apply() counts it:
     * only what the plan restores, in the mode you chose. Null when they can't be counted, which isn't the same as none.
     */
    fun keptSafer(plan: RestorePlan): Int? {
        val v = verified ?: return null
        return try {
            val mine = plan.mine
            val restoring = plan.restoring.toSet()
            fun of(c: BackupCategory, n: () -> Int?) = if (c in restoring) n() ?: 0 else 0
            val settings = of(BackupCategory.SETTINGS) { RestoreMerge.settings(settingsNow(), v.settings - BackupCategory.UPDATES_FILE, mine) { it }.kept.size }
            // 1.4: Settings › Files' safer values too.
            val files = of(BackupCategory.FILES) { v.filesSettings?.let { RestoreSafety.filesSettings(FilesSettingsStore.current(ctx), it.read, mine).kept.size } }
            // 1.4: Settings › Lists' too.
            val lists = of(BackupCategory.LISTS) { v.listsSettings?.let { RestoreSafety.listsSettings(ListsSettingsStore.current(ctx), it.read, mine).kept.size } }
            // The everyday set's record of what went online too.
            val everyday = of(BackupCategory.EVERYDAY) { v.everyday?.let { RestoreSafety.everyday(EverydaySettingsStore.current(ctx), it.read, mine).kept.size } }
            // C10: what a connection of the file trusts.
            val conns = of(BackupCategory.CONNECTIONS) {
                val store = ConnFiles.store(ctx)
                if (store.file() !is ConnFile.Ok) 0 else RestoreMerge.connections(store.connections(), v.connections.orEmpty(), plan.of(BackupCategory.CONNECTIONS).mode, mine, ConnKeyFiles.ids(ctx)).kept.size
            }
            // L12: "Answer while locked" comes back off.
            val links = of(BackupCategory.LINKS) { if (mine) v.linkSettings?.let { RestoreSafety.link(app.heyrobot.sys.LinkSettingsStore.current(ctx), it.read).kept.size } else 0 }
            // Today H6: the weather line stays off.
            val home = of(BackupCategory.HOME) { v.home?.let { RestoreSafety.home(app.heyrobot.sys.HomeSettingsStore.current(ctx), it, mine).kept.size } }
            // auto-open-plan §4: someone else's never turns "Open apps you name without a card" on.
            val openApps = of(BackupCategory.OPEN_APPS) { v.openApps?.let { RestoreSafety.openApps(app.heyrobot.sys.OpenAppsStore.current(ctx), it, mine).kept.size } }
            // earbud-headsup-c: the heads-up stays off.
            val headsUp = of(BackupCategory.HEADSUP) { v.headsUp?.let { RestoreSafety.headsUp(app.heyrobot.sys.HeadsUpStore.settings(ctx), it, mine).kept.size } }
            settings + files + lists + everyday + conns + links + home + openApps + headsUp + keptSaferVoice(v, plan, restoring)
        } catch (t: Throwable) {
            RLog.w("restore_kept", t)
            null
        }
    }

    /** Hands-free, routines and skills, as apply() counts them; routines point at the devices as hands-free lands them. */
    private fun keptSaferVoice(v: VerifiedBackup, plan: RestorePlan, restoring: Set<BackupCategory>): Int {
        val mine = plan.mine
        val hf = HandsFreeFiles.store(ctx)
        val hands = if (BackupCategory.HANDSFREE in restoring) RestoreMerge.handsfree(hf.devices(), hf.headset(), hf.car(), hf.places(), v.handsfree, plan.of(BackupCategory.HANDSFREE).mode, mine) else null
        val devicesLanded: (String) -> String? = hands?.let { h -> { id: String -> h.landed[id] } } ?: RestoreRefs.same(hf.devices().devices.map { it.id }.toSet())
        val routines = if (BackupCategory.ROUTINES in restoring) {
            val rs = RoutineFiles.store(ctx)
            val file = (RoutineCodec.decode(v.routines["routines.json"]) as? RoutineFile.Ok)?.routines.orEmpty() // l10n: not text (a file name)
            RestoreMerge.routines(rs.routines(), rs.settings(), rs.reminders(), file,
                v.routines["routine_settings.json"]?.let(RoutineSettingsCodec::decode), // l10n: not text (a file name)
                v.routines["reminders.json"]?.let(BriefReminders::decode), // l10n: not text (a file name)
                plan.of(BackupCategory.ROUTINES).mode, mine, devicesLanded, langs = AppLanguage.langs(ctx)).kept.size
        } else 0
        val skills = if (BackupCategory.SKILLS in restoring) {
            val ss = SkillFiles.store(ctx)
            RestoreMerge.skills(ss.skills(), v.skills.orEmpty(), plan.of(BackupCategory.SKILLS).mode, mine, newId = { SkillIds.make() },
                langs = AppLanguage.langs(ctx), haveSettings = ss.settings(), fileSettings = v.skillSettings).kept.size
        } else 0
        return (hands?.kept?.size ?: 0) + routines + skills
    }

    // ------------------------------------------------------------------------------------------------------ the restore

    /** Step 7: writes [plan]'s categories, each whole or not at all, and says how each ended. [progress]: the category now. */
    fun apply(plan: RestorePlan, progress: (BackupCategory) -> Unit): RestoreResult {
        running = true
        try {
            return write(plan, progress)
        } finally {
            running = false
        }
    }

    private fun write(plan: RestorePlan, progress: (BackupCategory) -> Unit): RestoreResult {
        val v = verified!!
        val k = key!!
        val mine = plan.mine
        val now = System.currentTimeMillis()
        val j = RestoreFiles.journal(ctx)
        val out = LinkedHashMap<BackupCategory, CategoryOutcome>()
        for (line in plan.categories) if (!line.restores && line.skip != PlanSkip.NOT_IN_BACKUP) out[line.category] = CategoryOutcome.Skipped(line.skip!!)
        val restoring = plan.restoring.toSet()
        // R1: what's said if this run never reaches finish(): each category ended so far, the rest Cut.
        val told = RestoreFiles.progress(ctx)
        fun sofar(): RestoreResult {
            val lines = LinkedHashMap(out).apply { for (c in restoring) putIfAbsent(c, CategoryOutcome.Cut) }
            return RestoreResult(now, mine, lines, 0, v.manifest.robot, cut = true, pid = android.os.Process.myPid(), filesLeftOut = filesLeft(lines, v))
        }
        fun mode(c: BackupCategory) = plan.of(c).mode
        // Checked again before the first write.
        if (Assistant.locked(ctx)) {
            for (c in restoring) out[c] = CategoryOutcome.Locked
            return finish(out, v, mine, 0)
        }
        told.begin(sofar())
        // FX1 (files-1.4-review.md finding 10): a Files commit an earlier restore left waiting for an unlock is finished
        // first (never overwritten); still waiting, this restore's Files waits too.
        // FX3: waiting for free space or the storage rather than the unlock, it says so (EarlierWaits), not "the phone locked".
        if (BackupCategory.FILES in restoring && j.state(BackupCategory.FILES) == JournalState.COMMIT) {
            recover(ctx, files)
            if (j.state(BackupCategory.FILES) == JournalState.COMMIT) out[BackupCategory.FILES] = if (waitsForRoom) CategoryOutcome.EarlierWaits else CategoryOutcome.Locked
        }
        /** Runs [write] for [c] and notes how it ended (a throw: nothing of it changed, the journal undoes what was staged). */
        fun step(c: BackupCategory, write: () -> CategoryOutcome) {
            if (c !in restoring || out[c] != null) return
            progress(c)
            out[c] = try { write() } catch (t: Throwable) {
                RLog.w("restore_" + c.id, t)
                if (t is CantFinish) try { j.giveUp(c) } catch (x: Throwable) { RLog.w("restore_giveup", x) }
                CategoryOutcome.Failed
            }
            told.note(sofar())
        }

        // People first in memory: the other categories point at where each person landed.
        val peopleStore = PeopleFiles.store(ctx)
        // seal-people: while People here can't be opened whole, it changes nothing (Locked while the phone is locked; a newer
        // Robot's or damaged file says why), and never plans from "nobody".
        val peopleNow = if (BackupCategory.PEOPLE in restoring) try { peopleStore.whole().people } catch (e: app.heyrobot.core.PeopleNotWhole) {
            out[BackupCategory.PEOPLE] = if (e.load == app.heyrobot.core.PeopleLoad.NotNow) outcome(e) else CategoryOutcome.PeopleTooNew
            null
        } else null
        val people = if (peopleNow != null) RestoreMerge.people(peopleNow, v.people!!.people, mode(BackupCategory.PEOPLE), mine, now, SettingsStore.load(ctx).smsGateway) else null
        val peopleLanded: (String) -> String? = people?.let { p -> { id: String -> p.landed[id] } } ?: RestoreRefs.peopleHere(try { peopleStore.load() } catch (t: Throwable) { RLog.w("restore_people_links", t); app.heyrobot.core.PeopleLoad.NotNow })
        // Settings in memory too: which helpers exist after it (keys), its History switch (decided by the plan).
        // updates.json is the updater's: staged as it is, merged by the main app (sys/RestoreApply), never read here.
        val settings = if (BackupCategory.SETTINGS in restoring) RestoreMerge.settings(settingsNow(), v.settings - BackupCategory.UPDATES_FILE, mine, peopleLanded) else null
        val robot: RobotSettings = settings?.settings ?: SettingsStore.load(ctx)
        var kept = settings?.kept?.size ?: 0
        var remindersLeft = 0

        step(BackupCategory.PEOPLE) {
            j.begin(BackupCategory.PEOPLE, RestoreProcess.VOICE)
            peopleStore.edit { f -> PeopleFile(people!!.people, f.ignored) } ?: throw IOException("people")
            j.done(BackupCategory.PEOPLE)
            CategoryOutcome.Done
        }

        // Memory, encrypted again with this phone's key (§7.7); its codes join as private items, only from your own backup.
        // History's links to memory: where each item landed, or (Memory not restored) only the items this phone has (§7.9).
        var memoryLanded: (String) -> String? = RestoreRefs.same(BackupSources.memory(ctx)?.items?.map { it.id }?.toSet().orEmpty())
        val codes = if (BackupCategory.KEYS in restoring && mine) v.memoryCodes?.items.orEmpty() else emptyList()
        val memoryToo = BackupCategory.MEMORY in restoring
        if (memoryToo || codes.isNotEmpty()) {
            val c = if (memoryToo) BackupCategory.MEMORY else BackupCategory.KEYS
            if (memoryToo) progress(c)
            val r = try {
                j.begin(BackupCategory.MEMORY, RestoreProcess.VOICE)
                val items = if (memoryToo) v.memory?.items.orEmpty() else emptyList()
                var landed: Map<String, String> = emptyMap()
                val load = MemoryFiles.vault(ctx).update { have ->
                    val m = if (memoryToo && mode(BackupCategory.MEMORY) == RestoreMode.REPLACE) MemoryRestore.replace(have, items, codes, mine, peopleLanded)
                    else MemoryRestore.add(have, items, codes, mine, now, peopleLanded)
                    landed = m.landed
                    m.file
                }
                j.done(BackupCategory.MEMORY)
                when (load) {
                    is MemoryLoad.Loaded, MemoryLoad.Empty -> { memoryLanded = { id -> landed[id] }; CategoryOutcome.Done }
                    MemoryLoad.Locked -> CategoryOutcome.Locked
                    else -> CategoryOutcome.Failed
                }
            } catch (t: Throwable) { RLog.w("restore_memory", t); CategoryOutcome.Failed }
            if (memoryToo) out[BackupCategory.MEMORY] = r
            else if (r != CategoryOutcome.Done) out[BackupCategory.KEYS] = r
            told.note(sofar())
        }

        // Headset, car and places: staged, then written under the store's lock (repeatable after a crash).
        val hf = HandsFreeFiles.store(ctx)
        var devicesLanded: (String) -> String? = RestoreRefs.same(hf.devices().devices.map { it.id }.toSet())
        step(BackupCategory.HANDSFREE) {
            val m = RestoreMerge.handsfree(hf.devices(), hf.headset(), hf.car(), hf.places(), v.handsfree, mode(BackupCategory.HANDSFREE), mine)
            kept += m.kept.size
            j.begin(BackupCategory.HANDSFREE, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.HANDSFREE).apply { mkdirs() }
            writeAtomic(File(st, HandsFreeStore.DEVICES), m.devices.encode())
            writeAtomic(File(st, HandsFreeStore.HEADSET), m.headset.encode())
            writeAtomic(File(st, HandsFreeStore.CAR), m.car.encode())
            writeAtomic(File(st, HandsFreeStore.PLACES), m.places.encode())
            j.commit(BackupCategory.HANDSFREE, RestoreProcess.VOICE)
            finishVoice(ctx, BackupCategory.HANDSFREE, st)
            j.done(BackupCategory.HANDSFREE)
            devicesLanded = { id -> m.landed[id] }
            CategoryOutcome.Done
        }

        step(BackupCategory.ROUTINES) {
            val rs = RoutineFiles.store(ctx)
            val file = (RoutineCodec.decode(v.routines["routines.json"]) as? RoutineFile.Ok)?.routines.orEmpty() // l10n: not text (a file name)
            val m = RestoreMerge.routines(rs.routines(), rs.settings(), rs.reminders(), file,
                v.routines["routine_settings.json"]?.let(RoutineSettingsCodec::decode), // l10n: not text (a file name)
                v.routines["reminders.json"]?.let(BriefReminders::decode), // l10n: not text (a file name)
                mode(BackupCategory.ROUTINES), mine, devicesLanded, langs = AppLanguage.langs(ctx))
            kept += m.kept.size
            remindersLeft = m.remindersLeftOut
            j.begin(BackupCategory.ROUTINES, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.ROUTINES).apply { mkdirs() }
            writeAtomic(File(st, "routines.json"), RoutineCodec.encode(m.routines)) // l10n: not text (a file name)
            writeAtomic(File(st, "routine_settings.json"), RoutineSettingsCodec.encode(m.settings)) // l10n: not text (a file name)
            writeAtomic(File(st, "reminders.json"), BriefReminders.encode(m.reminders)) // l10n: not text (a file name)
            j.commit(BackupCategory.ROUTINES, RestoreProcess.VOICE)
            finishVoice(ctx, BackupCategory.ROUTINES, st)
            j.done(BackupCategory.ROUTINES)
            CategoryOutcome.Done
        }

        // moments-backup: reminders for a moment, after routines, merged with this phone's (only from a backup that is yours).
        step(BackupCategory.MOMENTS) {
            // moments-backup-c (L6): only from a backup that is yours, checked again here as links and skills are.
            val file = RestoreTaint.moments(v.moments ?: return@step CategoryOutcome.Failed, mine) ?: return@step CategoryOutcome.Skipped(PlanSkip.NOT_YOURS)
            val rs = RoutineFiles.store(ctx)
            if (rs.momentsNewer()) return@step CategoryOutcome.Failed
            j.begin(BackupCategory.MOMENTS, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.MOMENTS).apply { mkdirs() }
            // moments-backup-c (L5): the backup's own and the mode, merged at the finish inside the store's edit.
            writeAtomic(File(st, BackupCategory.MOMENTS_FILE), app.heyrobot.core.MomentReminders.encode(file))
            writeAtomic(File(st, RestoreFinish.MOMENTS_MODE), mode(BackupCategory.MOMENTS).name)
            j.commit(BackupCategory.MOMENTS, RestoreProcess.VOICE)
            finishVoice(ctx, BackupCategory.MOMENTS, st)
            j.done(BackupCategory.MOMENTS)
            CategoryOutcome.Done
        }

        // 1.1, Skills (plan §4): after routines; someone else's arrive off; :voice reads them again (Cmd.SKILLS).
        step(BackupCategory.SKILLS) {
            val ss = SkillFiles.store(ctx)
            // auto-open-i: the ticks from skill_opens.json put back first (RestoreMerge and RestoreTaint then apply as before).
            val file = app.heyrobot.core.skills.SkillOpensFile.attach(v.skills.orEmpty(), v.skillOpens.takeIf { BackupCategory.SKILL_OPENS in restoring })
            val m = RestoreMerge.skills(ss.skills(), file, mode(BackupCategory.SKILLS), mine, newId = { SkillIds.make() },
                langs = AppLanguage.langs(ctx), haveSettings = ss.settings(), fileSettings = v.skillSettings)
            kept += m.kept.size
            j.begin(BackupCategory.SKILLS, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.SKILLS).apply { mkdirs() }
            writeAtomic(File(st, SkillStore.SKILLS), SkillCodec.encode(m.skills))
            m.settings?.let { writeAtomic(File(st, SkillStore.SETTINGS), app.heyrobot.core.skills.SkillSettingsCodec.encode(it)) }
            j.commit(BackupCategory.SKILLS, RestoreProcess.VOICE)
            finishVoice(ctx, BackupCategory.SKILLS, st)
            j.done(BackupCategory.SKILLS)
            CategoryOutcome.Done
        }
        // auto-open-i: the ticks went back with Skills, above; this line ends as Skills did.
        step(BackupCategory.SKILL_OPENS) { out[BackupCategory.SKILLS] ?: CategoryOutcome.Failed }

        // Phone lock: staged for the main app, which writes locks.json and tells :lock (§12 of the phone lock design).
        step(BackupCategory.PHONE_LOCK) {
            val f = RestoreSafety.phoneLock(LockStore.read(ctx).ok, v.phoneLock!!, mine, LockStore.readState(ctx).codeSet,
                add = mode(BackupCategory.PHONE_LOCK) != RestoreMode.REPLACE)
            j.begin(BackupCategory.PHONE_LOCK, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.PHONE_LOCK).apply { mkdirs() }
            writeAtomic(File(st, LockStore.LOCKS), LockCodec.encode(f))
            j.commit(BackupCategory.PHONE_LOCK, RestoreProcess.MAIN)
            CategoryOutcome.Done
        }

        // C10, Skills connections: after Skills (their steps name its ids, never changed), staged and written under skills.lock;
        // this phone's key of each connection that goes, or now reaches another address, is deleted right after, in the same
        // repeatable step. Someone else's arrive untrusted (RestoreSafety.connection). C12's L1: a key folder without a
        // connection here goes too (read before the connections, so one saved meanwhile is never taken for a stray).
        val connStore = ConnFiles.store(ctx)
        var connsRestored: Set<String> = emptySet()
        step(BackupCategory.CONNECTIONS) {
            if (connStore.file() !is ConnFile.Ok) return@step CategoryOutcome.Skipped(PlanSkip.CONNECTIONS_UNREADABLE)
            val keyIds = ConnKeyFiles.ids(ctx)
            val m = RestoreMerge.connections(connStore.connections(), v.connections.orEmpty(), mode(BackupCategory.CONNECTIONS), mine, keyIds)
            kept += m.kept.size
            connsRestored = m.restored
            j.begin(BackupCategory.CONNECTIONS, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.CONNECTIONS).apply { mkdirs() }
            writeAtomic(File(st, BackupCategory.CONNECTIONS_FILE), ConnectionCodec.encode(m.connections))
            writeAtomic(File(st, DROP_KEYS), JSONArray(m.dropKeys.sorted()).toString())
            j.commit(BackupCategory.CONNECTIONS, RestoreProcess.VOICE)
            finishVoice(ctx, BackupCategory.CONNECTIONS, st)
            j.done(BackupCategory.CONNECTIONS)
            CategoryOutcome.Done
        }
        // fix-ha-spoken-yes-c: the switches went back on the connections, above; this line ends as Connections did.
        step(BackupCategory.CONN_VOICE) { out[BackupCategory.CONNECTIONS] ?: CategoryOutcome.Failed }

        // skills-backup-b: the keys you trust and the MCP tool choices, after Connections and only for a connection it brought,
        // only from your own backup (the plan and RestoreMerge.skillTrust both say so). Each file written whole, as Settings writes it.
        step(BackupCategory.SKILL_TRUST) {
            val m = RestoreMerge.skillTrust(app.heyrobot.sys.SkillShareFiles.trusted(ctx), v.skillKeys, v.mcpTools, connsRestored, mine)
            j.begin(BackupCategory.SKILL_TRUST, RestoreProcess.VOICE)
            m.keys?.let { if (!app.heyrobot.sys.SkillShareFiles.saveTrusted(ctx, it)) return@step CategoryOutcome.Failed }
            val mcp = app.heyrobot.core.connect.McpStore(Paths.dir(ctx))
            for ((id, text) in m.mcp) {
                val f = app.heyrobot.core.connect.McpToolsCodec.decode(text.toByteArray(Charsets.UTF_8)) ?: continue
                mcp.edit(id) { f } ?: return@step CategoryOutcome.Failed
            }
            if (m.mcp.isNotEmpty()) SkillFiles.changed(ctx)
            j.done(BackupCategory.SKILL_TRUST)
            CategoryOutcome.Done
        }

        // Notes, History, Transcripts, keys and the voiceprint come from one more pass over the file (every chunk checked again).
        // seal-notes: while a note here can't be opened, Notes changes nothing (Locked while the phone is locked, else Failed).
        val notes = if (BackupCategory.NOTES in restoring) try {
            RestoreMerge.byUpdated(haveNotes(), v.notes, mode(BackupCategory.NOTES), replaceYours = mine)
        } catch (t: Throwable) {
            RLog.w("restore_notes", t)
            // seal-notes-c: a newer Robot's note says why (update, or Delete these in Notes).
            out[BackupCategory.NOTES] = if ((t as? BackupSources.NotesUnreadable)?.tooNew == true) CategoryOutcome.NotesTooNew else outcome(t)
            null
        } else null
        // seal-history-fix: while a conversation here can't be opened, History changes nothing; fix-c: it says why (Locked only
        // while the phone is locked; a newer Robot's file or one that can't be opened now has the backup's words, 15 and 14).
        val history = if (BackupCategory.HISTORY in restoring) try {
            RestoreMerge.byUpdated(haveHistory(), v.history, mode(BackupCategory.HISTORY))
        } catch (t: Throwable) {
            RLog.w("restore_history", t)
            out[BackupCategory.HISTORY] = (t as? BackupSources.HistoryUnreadable)?.let {
                if (!it.tooNew && Assistant.locked(ctx)) CategoryOutcome.Locked else CategoryOutcome.HistoryUnreadable(it.tooNew)
            } ?: outcome(t)
            null
        } else null
        // F45: the first check was when the file was copied in, minutes ago; again here, before anything is staged, and before the move.
        fun transcriptsWait() = BackupCategory.TRANSCRIPTS in restoring && RestoreMerge.transcriptsWait(mode(BackupCategory.TRANSCRIPTS),
            readOrNull(File(transcriptsDir(), SessionHeartbeat.FILE)), System.currentTimeMillis(), HEARTBEAT_MS)
        if (transcriptsWait()) out[BackupCategory.TRANSCRIPTS] = CategoryOutcome.Skipped(PlanSkip.RECORDING)
        val transcripts = if (BackupCategory.TRANSCRIPTS in restoring) RestoreMerge.transcripts(haveTranscripts(), v.transcripts.keys, mode(BackupCategory.TRANSCRIPTS), newerTranscripts()) else null
        val keys = if (BackupCategory.KEYS in restoring) RestoreMerge.keys(v.keys, robot.helpers.map { it.id }.toSet(), { BackupSecrets.hasKey(ctx, it) }, mine) else null
        // C10: connection keys, for the connections here now (after the Connections step), each to the address it was saved for.
        val connKeys = if (BackupCategory.CONN_KEYS in restoring) RestoreMerge.connectionKeys(v.connKeys, v.connections, connStore.connections(),
            { BackupSecrets.hasConnectionKey(ctx, it) }, mine) else null
        // 1.4, Robot Files: planned now (People landed), its files sealed again under this phone's key in the same pass.
        val filesPlan = if (BackupCategory.FILES in restoring && out[BackupCategory.FILES] == null) try {
            planFiles(v, mode(BackupCategory.FILES), mine, now, peopleLanded)
        } catch (t: Throwable) {
            RLog.w("restore_files", t)
            out[BackupCategory.FILES] = outcome(t)
            null
        } else null
        val filesStaging = j.staging(BackupCategory.FILES)
        val sniffs = HashMap<FileId, FileType>()
        val wanted = filesPlan?.add?.associateBy { it.id }.orEmpty()
        val toSeal = filesPlan?.staged.orEmpty()
        var filesFailed: Throwable? = null
        val streamed = (listOf(BackupCategory.NOTES, BackupCategory.HISTORY, BackupCategory.TRANSCRIPTS, BackupCategory.KEYS, BackupCategory.CONN_KEYS, BackupCategory.VOICEPRINT)
            .filter { it in restoring && out[it] == null } + listOfNotNull(BackupCategory.FILES.takeIf { toSeal.isNotEmpty() })).toSet()
        val keyBytes = LinkedHashMap<String, ByteArray>()
        val connKeyBytes = LinkedHashMap<String, ByteArray>()
        var voiceprint: ByteArray? = null
        if (streamed.isNotEmpty()) {
            for (c in streamed) if (c != BackupCategory.VOICEPRINT) j.begin(c, RestoreProcess.VOICE, undo = undoFor(c))
            streamed.firstOrNull()?.let(progress)
            try {
                RestoreReader.read(::open, v, k, streamed) { c, name, data ->
                    when (c) {
                        // seal-notes: staged sealed, under the name it will have in Notes, never as plain text.
                        BackupCategory.NOTES -> if (BackupCategory.idOf(name) in notes!!.write) {
                            val id = BackupCategory.idOf(name)
                            val n = NoteCodec.fromJson(String(data.readBytes(), Charsets.UTF_8))
                            if (n != null && n.id == id) writeAtomicBytes(File(j.staging(c).apply { mkdirs() }, id + SealedEnvelope.SEALED), NotesFiles.store(ctx).sealForRestore(n))
                        }
                        BackupCategory.HISTORY -> if (BackupCategory.idOf(name) in history!!.write) {
                            val conv = ConversationCodec.fromJson(String(data.readBytes(), Charsets.UTF_8))
                            // From someone else's file, each conversation carries its content mark.
                            // seal-history: staged sealed, under the name it will have in History, never as plain text.
                            val id = BackupCategory.idOf(name)
                            if (conv != null && id != null && ConversationStore.validId(id)) {
                                val staged = RestoreRefs.conversation(RestoreTaint.conversation(conv, mine), memoryLanded).copy(id = id)
                                writeAtomicBytes(File(j.staging(c).apply { mkdirs() }, id + HistoryEnvelope.SEALED), HistoryFiles.vault(ctx).sealForRestore(staged))
                            }
                        }
                        BackupCategory.TRANSCRIPTS -> if (BackupCategory.transcriptOf(name) in transcripts!!.write) copy(data, File(j.staging(c), name))
                        BackupCategory.KEYS -> if (name in keys!!.save) keyBytes[name] = data.readBytes()
                        BackupCategory.CONN_KEYS -> if (name in connKeys!!.save) connKeyBytes[name] = data.readBytes()
                        BackupCategory.VOICEPRINT -> voiceprint = data.readBytes()
                        // Each file sealed again with a fresh key, never on disk in the clear; a problem here is Files' alone
                        // (the backup's own problems still stop the pass).
                        BackupCategory.FILES -> {
                            val id = FilesBackup.blobId(name)
                            if (id != null && filesFailed == null && id in toSeal) try {
                                val r = files().sealRestored(filesStaging, id, data)
                                val want = wanted.getValue(id).from
                                if (r.size != want.size || r.sha256 != want.sha256) throw FileException(FileProblem.DAMAGED)
                                // FX3: by both looks intake takes (Resealed.type), not its first bytes alone.
                                sniffs[id] = r.type
                                r.head.fill(0)
                            } catch (t: Throwable) {
                                if (t is BackupException) throw t
                                filesFailed = t
                            }
                        }
                        else -> {}
                    }
                }
            } catch (t: Throwable) {
                RLog.w("restore_read", t)
                for (c in streamed) out[c] = CategoryOutcome.Failed
            }
        }
        step(BackupCategory.NOTES) { files(j, BackupCategory.NOTES, notes!!.delete.flatMap { NotesFiles.store(ctx).namesOf(it) }, NotesFiles.store(ctx).dir) }
        step(BackupCategory.HISTORY) {
            if (mode(BackupCategory.HISTORY) == RestoreMode.REPLACE) RobotTimers.clear(ctx)
            files(j, BackupCategory.HISTORY, history!!.delete.flatMap { HistoryFiles.vault(ctx).namesOf(it) }, HistoryFiles.vault(ctx).dir)
        }
        step(BackupCategory.TRANSCRIPTS) {
            // Left STAGED: the recovery below undoes it, nothing of yours changed.
            if (transcriptsWait()) CategoryOutcome.Skipped(PlanSkip.RECORDING) else files(j, BackupCategory.TRANSCRIPTS, transcripts!!.delete, transcriptsDir())
        }
        step(BackupCategory.KEYS) {
            // F46: a key that wasn't saved and isn't here counts; one already here is kept on purpose.
            var missed = 0
            try {
                for ((name, bytes) in keyBytes) {
                    j.keySaving(name)
                    if (!BackupSecrets.saveKey(ctx, robot, name, bytes) && !BackupSecrets.hasKey(ctx, name)) missed++
                }
            } finally {
                keyBytes.values.forEach { it.fill(0) }
            }
            j.done(BackupCategory.KEYS)
            CategoryOutcome.keys(missed, keyBytes.size, keys!!.noPlace, alsoCame = codes.isNotEmpty())
        }
        // C10: each connection key noted, then saved with a fresh Keystore key (a cut run deletes those it saved).
        step(BackupCategory.CONN_KEYS) {
            // F88: as Keys (F46): one that wasn't saved and isn't here counts.
            var missed = 0
            try {
                for ((name, bytes) in connKeyBytes) {
                    val id = BackupCategory.connOf(name) ?: continue
                    j.keySaving(name, BackupCategory.CONN_KEYS)
                    if (!BackupSecrets.saveConnectionKey(ctx, id, bytes, v.connKeys[id].orEmpty()) && !BackupSecrets.hasConnectionKey(ctx, id)) missed++
                }
            } finally {
                connKeyBytes.values.forEach { it.fill(0) }
            }
            j.done(BackupCategory.CONN_KEYS)
            CategoryOutcome.keys(missed, connKeyBytes.size, connKeys!!.noPlace)
        }
        // Whatever the steps did, no key's bytes stay in memory.
        keyBytes.values.forEach { it.fill(0) }
        connKeyBytes.values.forEach { it.fill(0) }

        // 1.4, Robot Files: whole or not at all. Everything that can fail for good fails before COMMIT; after it,
        // FileStore.restoreIn (Replace's deletes, the index, the files moved in) is repeated until it is done.
        step(BackupCategory.FILES) {
            val f = filesPlan!!
            try {
                filesFailed?.let { throw it }
                if (BackupCategory.FILES !in streamed) j.begin(BackupCategory.FILES, RestoreProcess.VOICE, undo = undoFor(BackupCategory.FILES))
                if (toSeal.any { !File(filesStaging, it.hex + FileStore.SEALED_EXT).isFile }) throw IOException("files") // l10n: not text (a log code)
                val add = f.add.map { e -> sniffs[e.id]?.let { FilesMerge.sniffed(e, it, mine) } ?: e }
                val extra = (if (mine) v.files!!.extra - FilesBackup.RETHUMB - FilesBackup.LEFT_OUT else emptyMap()) + (FilesBackup.RETHUMB to f.rethumb.map { it.hex })
                files().sealRestoreIndex(File(filesStaging, ENTRIES), FileIndex(add, extra))
                writeAtomic(File(filesStaging, PLAN), JSONObject().put("v", 1).put("mode", mode(BackupCategory.FILES).name).put("mine", mine)
                    .put("delete", JSONArray(f.delete.map { it.hex })).toString())
                // FX1 (finding 2): the backup's own Settings › Files is staged; the finish merges it over the file as it is
                // then (RestoreSafety.filesSettingsFile), which may be after the next unlock. Counted against now for the result.
                v.filesSettings?.let { fs ->
                    kept += RestoreSafety.filesSettings(FilesSettingsStore.current(ctx), fs.read, mine).kept.size
                    writeAtomic(File(filesStaging, FilesBackup.SETTINGS), FilesSettingsCodec.encode(fs.read, fs.extra))
                }
            } catch (t: Throwable) {
                RLog.w("restore_files", t)
                files().discardRestore(filesStaging)
                return@step outcome(t)
            }
            j.commit(BackupCategory.FILES, RestoreProcess.VOICE)
            // Committed: if the phone locked just now, it is finished after the next unlock (FilingWork, :voice's start), and
            // the result says so (FX1, finding 11); given up for good (its key gone), nothing of yours changed: not restored.
            try {
                val went = finishFiles(ctx, filesStaging, files())
                j.done(BackupCategory.FILES)
                if (went) CategoryOutcome.Done else CategoryOutcome.Failed
            } catch (x: NotNow) {
                // FX3: free space or the storage, not the unlock: its own words.
                if (x.room) CategoryOutcome.WaitsForRoom else CategoryOutcome.AfterUnlock
            }
        }

        // 1.4, Lists (lists-plan.md §6): one file under one lock, as Memory: sealed again under this phone's key by the vault's
        // own write, merged by ListsMerge (Add) or taken whole (Replace), someone else's apart. Then Settings › Lists: the
        // restored lock switches followed by the seal and the journal first (follow), then saved, as Settings › Lists does;
        // when they can't be followed now, both stay at this phone's values.
        step(BackupCategory.LISTS) {
            j.begin(BackupCategory.LISTS, RestoreProcess.VOICE)
            val vault = lists()
            val file = v.lists
            if (file != null) {
                val langs = AppLanguage.langs(ctx)
                val roleName = { r: ListRole -> (if (r == ListRole.SHOPPING) ListsStrings.shopping() else ListsStrings.todo()).render(langs) }
                when (val r = vault.restore { have, ids -> RestoreMerge.lists(have, file, mode(BackupCategory.LISTS), mine, ids, roleName) }) {
                    is ListsRestore.Done -> {}
                    ListsRestore.TooBig -> return@step CategoryOutcome.Skipped(PlanSkip.TOO_BIG)
                    is ListsRestore.Problem -> return@step when (r.load) {
                        ListsLoad.Locked -> CategoryOutcome.Locked
                        ListsLoad.Unreadable, is ListsLoad.TooNew -> CategoryOutcome.Skipped(PlanSkip.LISTS_UNREADABLE)
                        else -> CategoryOutcome.Failed
                    }
                }
            }
            v.listsSettings?.let { fs ->
                val here = ListsSettingsStore.current(ctx)
                val g = RestoreSafety.listsSettings(here, fs.read, mine)
                kept += g.kept.size
                val want = g.value
                val followed = if (want.addLocked == here.addLocked && want.lockScreen == here.lockScreen) true
                    else vault.follow(want) is ListsFollow.Done
                ListsSettingsStore.restore(ctx) { raw -> RestoreSafety.listsSettingsFile(raw, fs, mine, want.takeIf { followed }) }
            }
            j.done(BackupCategory.LISTS)
            CategoryOutcome.Done
        }

        // spoken-log: the entries sealed again under this phone's key by the vault's own write (Replace takes them whole, Add
        // puts those not here yet); then Settings › Logbook, where a backup never turns "Add while locked" on.
        step(BackupCategory.LOGBOOK) {
            j.begin(BackupCategory.LOGBOOK, RestoreProcess.VOICE)
            v.logbook?.let { back ->
                val vault = app.heyrobot.sys.LogbookFiles.store(ctx)
                if (!vault.fromBackup(back, replace = mode(BackupCategory.LOGBOOK) == RestoreMode.REPLACE))
                    return@step if (vault.read() == app.heyrobot.sys.LogbookRead.Locked) CategoryOutcome.Locked else CategoryOutcome.Failed
            }
            v.logbookSettings?.let { fs ->
                val here = app.heyrobot.sys.LogbookFiles.settings(ctx)
                if (!app.heyrobot.sys.LogbookFiles.saveSettings(ctx, fs.copy(addLocked = fs.addLocked && here.addLocked))) return@step CategoryOutcome.Failed
            }
            j.done(BackupCategory.LOGBOOK)
            CategoryOutcome.Done
        }

        var voiceprintSaved = false
        step(BackupCategory.VOICEPRINT) {
            val b = voiceprint ?: return@step CategoryOutcome.Failed
            try { voiceprintSaved = BackupSecrets.saveVoiceprint(ctx, b) } finally { b.fill(0) }
            if (voiceprintSaved) CategoryOutcome.Done else CategoryOutcome.Skipped(PlanSkip.VOICEPRINT_HERE)
        }

        // Settings last, staged for the main app (its one writer), with "your voiceprint is enrolled here" if it came back.
        step(BackupCategory.SETTINGS) {
            val files = LinkedHashMap(settings!!.files)
            if (voiceprintSaved) files["settings.json"] = RestoreRefs.voiceprint(settings.settings, true).toJson().toString() // l10n: not text (a file name)
            j.begin(BackupCategory.SETTINGS, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.SETTINGS).apply { mkdirs() }
            for ((name, text) in files) if (name in BackupCategory.SETTINGS_FILES) writeAtomic(File(st, name), text)
            if (voiceprintSaved) writeAtomic(File(st, BackupCategory.VOICEPRINT_STAGED), "1")
            v.settings[BackupCategory.UPDATES_FILE]?.let { writeAtomic(File(st, BackupCategory.UPDATES_STAGED), it) }
            if (mine) writeAtomic(File(st, BackupCategory.MINE_STAGED), "1")
            j.commit(BackupCategory.SETTINGS, RestoreProcess.MAIN)
            CategoryOutcome.Done
        }
        // The everyday set: staged for the main app, which merges it over its own file as it is then (RestoreApply,
        // EverydaySettingsStore.restore); the backup's pin of a music app, if an older file had one, is never taken.
        // H3: private events (yours only, RestorePlan), merged into this phone's vault under its own key: Add keeps both
        // (the newer change wins for the same event), Replace takes the backup's. Can't be opened here: left as they are.
        step(BackupCategory.CALENDAR) {
            j.begin(BackupCategory.CALENDAR, RestoreProcess.VOICE)
            val file = v.privateEvents
            if (file != null) {
                val replace = mode(BackupCategory.CALENDAR) == RestoreMode.REPLACE
                when (app.heyrobot.sys.PrivateEventsFiles.vault(ctx).restore { have -> app.heyrobot.core.calendar.PrivateMerge.merge(have, file, replace) }) {
                    is app.heyrobot.sys.PrivateLoad.Loaded -> {}
                    app.heyrobot.sys.PrivateLoad.Locked -> return@step CategoryOutcome.Locked
                    app.heyrobot.sys.PrivateLoad.Unreadable, is app.heyrobot.sys.PrivateLoad.TooNew -> return@step CategoryOutcome.Skipped(PlanSkip.CALENDAR_UNREADABLE)
                }
            }
            j.done(BackupCategory.CALENDAR)
            CategoryOutcome.Done
        }

        // H5: the Today page's settings, merged over this phone's under the lock both processes share (HomeSettingsStore).
        step(BackupCategory.HOME) {
            val h = v.home ?: return@step CategoryOutcome.Failed
            j.begin(BackupCategory.HOME, RestoreProcess.VOICE)
            var guarded = 0
            app.heyrobot.sys.HomeSettingsStore.update(ctx) { RestoreSafety.home(it, h, mine).also { g -> guarded = g.kept.size }.value } ?: return@step CategoryOutcome.Failed
            kept += guarded
            j.done(BackupCategory.HOME)
            CategoryOutcome.Done
        }

        // earbud-headsup-c: the heads-up's settings (off unless the backup is yours), then its next check set again.
        step(BackupCategory.HEADSUP) {
            val h = v.headsUp ?: return@step CategoryOutcome.Failed
            j.begin(BackupCategory.HEADSUP, RestoreProcess.VOICE)
            val g = RestoreSafety.headsUp(app.heyrobot.sys.HeadsUpStore.settings(ctx), h, mine)
            if (!app.heyrobot.sys.HeadsUpStore.save(ctx, g.value)) return@step CategoryOutcome.Failed
            kept += g.kept.size
            app.heyrobot.sys.HeadsUpAlarms.arm(ctx)
            j.done(BackupCategory.HEADSUP)
            CategoryOutcome.Done
        }

        step(BackupCategory.EVERYDAY) {
            val e = v.everyday ?: return@step CategoryOutcome.Failed
            kept += RestoreSafety.everyday(EverydaySettingsStore.current(ctx), e.read, mine).kept.size
            j.begin(BackupCategory.EVERYDAY, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.EVERYDAY).apply { mkdirs() }
            writeAtomic(File(st, BackupCategory.EVERYDAY_FILE), EverydaySettingsCodec.encode(e.read, e.extra))
            if (mine) writeAtomic(File(st, BackupCategory.MINE_STAGED), "1")
            j.commit(BackupCategory.EVERYDAY, RestoreProcess.MAIN)
            CategoryOutcome.Done
        }
        // auto-open-plan §4: staged here, merged by the main app over this phone's switch (OpenAppsStore.restore).
        step(BackupCategory.OPEN_APPS) {
            val o = v.openApps ?: return@step CategoryOutcome.Failed
            kept += RestoreSafety.openApps(app.heyrobot.sys.OpenAppsStore.current(ctx), o, mine).kept.size
            j.begin(BackupCategory.OPEN_APPS, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.OPEN_APPS).apply { mkdirs() }
            writeAtomic(File(st, BackupCategory.OPEN_APPS_FILE), app.heyrobot.core.OpenAppsFile.write(o))
            if (mine) writeAtomic(File(st, BackupCategory.MINE_STAGED), "1")
            j.commit(BackupCategory.OPEN_APPS, RestoreProcess.MAIN)
            CategoryOutcome.Done
        }
        // L12, D14: staged here, in :voice, and only when the backup is yours. The main app merges the settings (RestoreSafety.link)
        // and leaves links.json for :link, which adds it as paused pairings.
        step(BackupCategory.LINKS) {
            val links = v.links?.let { app.heyrobot.core.backup.RestoreTaint.links(it, mine) }
            val settings = v.linkSettings
            if (!mine || (links == null && settings == null)) return@step CategoryOutcome.Failed
            settings?.let { kept += RestoreSafety.link(app.heyrobot.sys.LinkSettingsStore.current(ctx), it.read).kept.size }
            j.begin(BackupCategory.LINKS, RestoreProcess.VOICE)
            val st = j.staging(BackupCategory.LINKS).apply { mkdirs() }
            links?.let { writeAtomic(File(st, BackupCategory.LINKS_FILE), app.heyrobot.core.link.LinkBackupCodec.encode(it)) }
            settings?.let { writeAtomic(File(st, BackupCategory.LINK_SETTINGS), app.heyrobot.core.link.LinkSettingsCodec.encode(it.read, it.extra)) }
            writeAtomic(File(st, BackupCategory.MINE_STAGED), "1")
            j.commit(BackupCategory.LINKS, RestoreProcess.MAIN)
            CategoryOutcome.Done
        }
        // The voiceprint came back without Settings: the main app still notes that it is enrolled here (a line of its own).
        if (voiceprintSaved && out[BackupCategory.SETTINGS] != CategoryOutcome.Done) try {
            j.begin(BackupCategory.SETTINGS, RestoreProcess.VOICE)
            writeAtomic(File(j.staging(BackupCategory.SETTINGS).apply { mkdirs() }, BackupCategory.VOICEPRINT_STAGED), "1")
            j.commit(BackupCategory.SETTINGS, RestoreProcess.MAIN)
        } catch (t: Throwable) { RLog.w("restore_voiceprint_flag", t) }
        // Anything this process left half done is undone (its staging deleted, a cut run's keys deleted again).
        finished = null
        recover(ctx, files)
        // FX3: that recovery may have finished Robot Files' commit, which waited moments ago (unlocked since, room freed): the
        // line says how it ended, not "finishes after you unlock" (the result is written below, after settled() looked).
        val waited = out[BackupCategory.FILES]
        if ((waited == CategoryOutcome.AfterUnlock || waited == CategoryOutcome.WaitsForRoom) && j.state(BackupCategory.FILES) != JournalState.COMMIT)
            finished?.let { went -> out[BackupCategory.FILES] = if (went) CategoryOutcome.Done else CategoryOutcome.Failed }
        return finish(out, v, mine, kept, remindersLeft)
    }

    /**
     * 1.4: Robot Files' plan on this phone. Its key gone, the files here can never be read again: the preview said how many
     * go, and a new cabinet starts (Delete them all's own step) before anything is sealed.
     */
    private fun planFiles(v: VerifiedBackup, mode: RestoreMode, mine: Boolean, now: Long, people: (String) -> String?): FilesRestored {
        val vault = files()
        if (vault.load() == IndexLoad.KeyGone && !vault.deleteAll()) throw FileException(FileProblem.LOCKED)
        val have = vault.prepareRestore()
        return RestoreMerge.files(have, v.files ?: FileIndex(), mode, mine, now, people)
    }

    /** FX1: what [RestoreJournal.begin] does with [c]'s leftover staging first: Robot Files' sealed copies have their keys destroyed. */
    private fun undoFor(c: BackupCategory): (File) -> Unit = if (c == BackupCategory.FILES) { st -> files().discardRestore(st) } else { _ -> }

    /** How a category ended when [t] stopped it: the phone locked ("Unlock and restore again"), or failed; nothing of it changed. */
    private fun outcome(t: Throwable): CategoryOutcome =
        if ((t as? FileException)?.problem == FileProblem.LOCKED || Assistant.locked(ctx)) CategoryOutcome.Locked else CategoryOutcome.Failed

    /** A many-files category: Replace's deletions staged, COMMIT, moved in, DONE. */
    private fun files(j: app.heyrobot.core.backup.RestoreJournal, c: BackupCategory, delete: Collection<String>, live: File): CategoryOutcome {
        val st = j.staging(c)
        if (delete.isNotEmpty()) StagedFiles.stageDelete(st, delete)
        j.commit(c, RestoreProcess.VOICE)
        finishVoice(ctx, c, st, live)
        j.done(c)
        return CategoryOutcome.Done
    }

    private fun copy(data: InputStream, to: File) = StagedFiles.copy(data, to)

    private fun finish(out: Map<BackupCategory, CategoryOutcome>, v: VerifiedBackup, mine: Boolean, kept: Int, remindersLeft: Int = 0): RestoreResult {
        val r = RestoreResult(System.currentTimeMillis(), mine, out, kept, v.manifest.robot, filesLeftOut = filesLeft(out, v), remindersLeftOut = remindersLeft)
        RestoreFiles.progress(ctx).end(r)
        val notDone = out.filterValues { it != CategoryOutcome.Done && it !is CategoryOutcome.Skipped }.keys
        VoiceLog.add(VoiceEvent.RESTORE, if (notDone.isEmpty()) 1 else 2, BackupExport.bits(r.done), BackupExport.bits(notDone))
        return r
    }

    /** R4: the files this backup itself lacks, for a restore that took (or meant to take) its Robot Files. */
    private fun filesLeft(lines: Map<BackupCategory, CategoryOutcome>, v: VerifiedBackup): Int =
        if (lines[BackupCategory.FILES].let { it == null || it is CategoryOutcome.Skipped }) 0 else FilesBackup.leftOut(v.files)

    override fun close() {
        key?.close()
        key = null
        incoming.delete()
        if (!closed) sessions.decrementAndGet()
        closed = true
    }

    companion object {
        /** A transcription's heartbeat is fresh for this long. */
        const val HEARTBEAT_MS = 2 * 60_000L
        /** 1.4: Robot Files' staging: the entries the restore adds (sealed) and its plan (ids and switches only). */
        const val ENTRIES = "entries.rf"
        const val PLAN = "plan.json"
        /** C10: Connections' staging: the ids whose key on this phone goes before connections.json is written. */
        const val DROP_KEYS = "drop_keys.json"

        /** FX3: why Robot Files' commit last stayed at COMMIT: free space or the storage (true), or the unlock (false). */
        @Volatile private var waitsForRoom = false
        /** FX3: how the last finish of Robot Files' commit ended (true: its files went in), for a restore's trailing recovery. */
        @Volatile private var finished: Boolean? = null

        /** 1.4: a restore is being written in this process now (FilingWork's unlock recovery leaves the journal alone then). */
        @Volatile var running = false
            private set
        /** R10: the sessions open in this process: one of them may be using the copy in restore/incoming. */
        private val sessions = java.util.concurrent.atomic.AtomicInteger()

        /** R11: the window's tap on Restore: from here a window made again shows the restore running, never the picker. */
        fun willRun() { running = true }
        /** Room left free after a restore (EST). */
        const val SPARE = 512L * 1024 * 1024

        /** [c]'s staged files written where they live (repeatable: after a crash, RestoreJournal.recover calls it again). */
        fun finishVoice(ctx: Context, c: BackupCategory, staging: File, live: File? = null, files: () -> FilesVault = { RobotFiles.vault(ctx) }) {
            when (c) {
                BackupCategory.FILES -> finishFiles(ctx, staging, files()).let { went ->
                    finished = went
                    settled(ctx, went)
                }
                BackupCategory.HANDSFREE -> RestoreFinish.handsfree(HandsFreeFiles.store(ctx), staging)
                BackupCategory.ROUTINES -> RestoreFinish.routines(RoutineFiles.store(ctx), staging)
                BackupCategory.MOMENTS -> RestoreFinish.moments(RoutineFiles.store(ctx), staging)
                BackupCategory.SKILLS -> {
                    RestoreFinish.skills(SkillFiles.store(ctx), staging)
                    SkillFiles.changed(ctx)
                }
                // C10: connections.json, then the keys of those that go or now reach another address (a connection that moves
                // never keeps this phone's key), together under skills.lock. Both repeatable. F89: a list that can't be written
                // fails the category (CantFinish) with every key still here.
                BackupCategory.CONNECTIONS -> ConnFiles.store(ctx).let { store ->
                    store.locked {
                        val l = readOrNull(File(staging, BackupCategory.CONNECTIONS_FILE))?.let { t -> (ConnectionCodec.decode(t) as? ConnFile.Ok)?.connections }
                            ?: throw CantFinish(BackupCategory.CONNECTIONS_FILE)
                        store.edit { l } ?: throw CantFinish(BackupCategory.CONNECTIONS_FILE)
                        readOrNull(File(staging, DROP_KEYS))?.let { t -> try { JSONArray(t) } catch (_: Exception) { null } }?.let { a ->
                            for (i in 0 until a.length()) a.optString(i).takeIf { app.heyrobot.core.skills.SkillStep.validConnId(it) }?.let { ConnKeyFiles.removeAll(ctx, it) }
                        }
                    }
                }
                BackupCategory.NOTES -> NotesFiles.store(ctx).moveIn(staging)
                BackupCategory.HISTORY -> HistoryFiles.vault(ctx).moveIn(staging)
                // seal-transcripts: the staged text sealed where it is before it moves in (unlocked; else it can't finish).
                BackupCategory.TRANSCRIPTS -> if (!app.heyrobot.sys.Transcripts.store(ctx).sealStaged(staging)) throw CantFinish(TranscriptFiles.DIR)
                    else StagedFiles.moveIn(staging, live ?: File(ctx.filesDir, TranscriptFiles.DIR))
                else -> {}
            }
        }

        /** At :voice's start (VoiceHub) and after a restore: its COMMIT categories finished, its STAGED ones undone. */
        fun recover(ctx: Context, files: () -> FilesVault = { RobotFiles.vault(ctx) }): List<Recovered> =
            try {
                val j = RestoreFiles.journal(ctx)
                if (j.read().isEmpty()) emptyList()
                else j.recover(RestoreProcess.VOICE, { c, st -> finishVoice(ctx, c, st, files = files) }, { names -> BackupSecrets.deleteKeys(ctx, names) },
                    undo = { c, st -> if (c == BackupCategory.FILES) files().discardRestore(st) })
            } catch (t: Throwable) {
                RLog.w("restore_recover", t)
                emptyList()
            }

        /** F23: [recover] at :voice's start, never over a restore being written in this process: its staged lines aren't leftovers. */
        fun recoverAtStart(ctx: Context) {
            if (running) return
            finished = null
            val lines = recover(ctx).associateTo(LinkedHashMap()) { it.category to (it.state == JournalState.DONE) }
            try {
                // R1: a restore that stopped part way gets its result now, saying which categories it finished.
                if (finished == false) lines[BackupCategory.FILES] = false
                val waits = RestoreFiles.journal(ctx).state(BackupCategory.FILES) == JournalState.COMMIT
                RestoreFiles.progress(ctx).settle(lines, if (!waits) null else if (waitsForRoom) CategoryOutcome.WaitsForRoom else CategoryOutcome.AfterUnlock)?.let { r ->
                    VoiceLog.add(VoiceEvent.RESTORE, 2, BackupExport.bits(r.done), BackupExport.bits(r.outcomes.filterValues { it != CategoryOutcome.Done && it !is CategoryOutcome.Skipped }.keys))
                }
                // R10: a cut restore's copy of the backup doesn't wait for the next restore to go.
                if (sessions.get() == 0 && !running) RestoreFiles.incoming(ctx).delete()
            } catch (t: Throwable) {
                RLog.w("restore_settle", t)
            }
        }

        /**
         * 1.4: after each unlock (FilingWork): a restore's Robot Files part that the phone locking left at COMMIT is finished.
         * Never while a restore is being written in this process: its staged lines aren't leftovers.
         */
        fun afterUnlock(ctx: Context) {
            if (running) return
            try {
                if (RestoreFiles.journal(ctx).state(BackupCategory.FILES) == JournalState.COMMIT) recover(ctx)
            } catch (t: Throwable) {
                RLog.w("restore_unlock", t)
            }
        }

        /**
         * 1.4: Robot Files' commit, repeatable (FileStore.restoreIn: Replace's deletes, the index, the files moved in), then
         * Settings › Files written (as Skills' restore writes skill_settings.json from :voice; the restart re-reads it).
         * The key needed and the phone locked: [NotNow], and the next unlock finishes it. A commit whose sealed entries can't
         * be read for good (their key gone) is given up: its staged files destroyed, nothing of yours changed beyond them.
         * FX1 (files-1.4-review.md finding 2): Settings › Files only once the files went in, and merged over the file as it
         * is now, under its lock (FilesSettingsStore.restore): travel mode turned on, or a drawer hidden, since staging stays.
         * True when Robot Files' part went in.
         */
        private fun finishFiles(ctx: Context, staging: File, vault: FilesVault): Boolean {
            val plan = try { JSONObject(readOrNull(File(staging, PLAN)) ?: "") } catch (_: Exception) { null }
            var went = false
            if (plan != null) {
                val entries = File(staging, ENTRIES)
                val mine = plan.optBoolean("mine", false)
                if (entries.isFile) try {
                    val st = vault.readRestoreIndex(entries)
                    val mode = RestoreMode.entries.firstOrNull { it.name == plan.optString("mode") } ?: RestoreMode.ADD
                    val delete = plan.optJSONArray("delete")?.let { a -> (0 until a.length()).mapNotNull { FileId.of(a.optString(it)) } }.orEmpty().toSet()
                    val rethumb = FilesBackup.ids(st.extra[FilesBackup.RETHUMB])
                    try {
                        vault.restoreIn(staging, st.entries, delete) { here -> FilesMerge.extra(here, st.extra - FilesBackup.RETHUMB, mode, mine, rethumb) }
                    } catch (x: IOException) {
                        // FX3: the commit's write failing (the index, a file moved in) is repeatable: not now, for the storage.
                        // Only here: a damaged entries.rf reads as DAMAGED (FileSeal), never as waiting for room.
                        RLog.w("restore_files_finish", x)
                        waitsForRoom = true
                        throw NotNow(room = true)
                    }
                    went = true
                } catch (x: FileException) {
                    if (x.problem == FileProblem.LOCKED || x.problem == FileProblem.IO || x.problem == FileProblem.LOW_SPACE) {
                        waitsForRoom = x.problem != FileProblem.LOCKED
                        throw NotNow(room = waitsForRoom)
                    }
                    RLog.w("restore_files_finish", x)
                }
                if (went) FilesSettingsStore.restore(ctx, readOrNull(File(staging, FilesBackup.SETTINGS)), mine)
            }
            vault.discardRestore(staging)
            vault.drop()
            return went
        }

        /** FX1 (finding 11): the last restore's Files line said "finishes after you unlock" (FX3: or waits for room): now restored, or not. */
        private fun settled(ctx: Context, went: Boolean) {
            try {
                val f = RestoreFiles.resultFile(ctx)
                val r = RestoreResult.fromJson(readOrNull(f)) ?: return
                val o = r.outcomes[BackupCategory.FILES]
                if (o != CategoryOutcome.AfterUnlock && o != CategoryOutcome.WaitsForRoom) return
                writeAtomic(f, r.copy(outcomes = r.outcomes + (BackupCategory.FILES to if (went) CategoryOutcome.Done else CategoryOutcome.Failed)).toJson())
            } catch (t: Throwable) {
                RLog.w("restore_result_files", t)
            }
        }
    }
}
