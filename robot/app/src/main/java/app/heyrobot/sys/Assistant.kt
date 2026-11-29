// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.speech.RecognitionService
import app.heyrobot.R
import app.heyrobot.boot.BootCheckReceiver
import android.app.Application
import android.os.UserManager
import app.heyrobot.core.AdbFixes
import app.heyrobot.core.BootLogic
import app.heyrobot.core.RLog
import app.heyrobot.core.RecognizerRepair
import app.heyrobot.core.RepairWhen
import app.heyrobot.core.ScreenAccess
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.readOrNull
import app.heyrobot.core.writeAtomic
import java.io.File
import org.json.JSONObject

// Main and voice processes. What the system says about Robot as the assistant, and the restart fallback.

data class AssistantFacts(
    val roleHeld: Boolean,
    /** VoiceInteractionService.isActiveService; null if the system would not say. */
    val active: Boolean?,
    /** Settings.Secure voice_recognition_service: "unset", "unreadable" or the component. */
    val recognizer: String,
    val recognizerIsRobot: Boolean,
    val recognizersFound: Int,
    val micGranted: Boolean,
    val notificationsGranted: Boolean,
    /** From the voice process: listening for "hey robot" right now (null = no report). */
    val listening: Boolean?,
    val listeningNote: String?,
    /** Phase 2: contacts (texts and emails by name, lookups) and the calendar (read and write). */
    val contactsGranted: Boolean = false,
    val calendarGranted: Boolean = false,
    val cheogramInstalled: Boolean = false,
    val protonInstalled: Boolean = false,
    /**
     * Helpers (0.6.0): each one's masked API key by helper id (none saved: not there), the helpers whose saved key
     * couldn't be decrypted and was removed (Settings says so), and what each one's Test connection found.
     */
    val keys: Map<String, String> = emptyMap(),
    val keysUnreadable: Set<String> = emptySet(),
    val helperFacts: Map<String, app.heyrobot.core.helpers.HelperFacts> = emptyMap(),
    /** Today's spend on all helpers and each one's (millionths of a dollar). */
    val spend: app.heyrobot.core.helpers.HelperSpend = app.heyrobot.core.helpers.HelperSpend(""),
    val claudeApp: AppFacts = AppFacts(installed = false, appLink = false, webLink = false, send = false),
    /** 1.0.0: the app of each helper you set up that has one, by package (the Claude app's is [claudeApp]). */
    val helperApps: Map<String, AppFacts> = emptyMap(),
    /** GrapheneOS's per-app Network toggle (INTERNET as a runtime permission). */
    val networkGranted: Boolean = true,
    /** 0.2.3: WRITE_SECURE_SETTINGS was granted with adb, so Robot keeps its recognizer set itself. */
    val secureSettingsGranted: Boolean = false,
    /** 0.3.1: "Use text from screen" and "Use screenshot" for the assistant (null: Android wouldn't say). */
    val screenTextOn: Boolean? = null,
    val screenshotOn: Boolean? = null,
    /** 0.4.0, both optional: approximate location (the weather here) and Usage access (phone_status's largest apps). */
    val locationGranted: Boolean = false,
    val usageAccess: Boolean = false,
    /** 0.4.0, optional: photos and videos (free_storage's largest files); [mediaPartial]: only the ones you picked. */
    val mediaGranted: Boolean = false,
    val mediaPartial: Boolean = false,
    /** 0.4.0: notification access, for "Learn names from Cheogram notifications". */
    val notificationAccess: Boolean = false,
    /** 0.4.0: "Learn names from Cheogram notifications" is on (Settings › People): only then is notification access asked for. */
    val learnFromCheogram: Boolean = false,
    /** 0.8: "Headset button opens Robot", and who answers its three intents now (null: not read). */
    val headsetButtonOn: Boolean = true,
    val headsetButton: Map<String, app.heyrobot.core.headset.ButtonHandler>? = null,
    /** 1.2: [recognizer] names an installed recognition service (RecognizerKeeper's check, the one its repair uses). */
    val recognizerInstalled: Boolean = false,
    /** 1.2: a Clock app is installed (RoutineFacts.clockInstalled), for the guide's morning brief "after your alarm". */
    val clockInstalled: Boolean = true,
) {
    /**
     * 1.2 (every-android-phone, Step 6): what keeps Robot the assistant at the next boot (core RecognizerRepair.kept):
     * another installed recognizer, a stock phone's own, means the guide and Assistant setup don't ask for the ADB fix.
     */
    val restartKept: RecognizerRepair.Kept get() = if (recognizerIsRobot) RecognizerRepair.Kept.ROBOT
        else RecognizerRepair.kept(recognizer.takeUnless { it == "unset" || it == "unreadable" }, AdbFixes.RECOGNIZER, recognizerInstalled)

    /** Claude's masked key (null: none saved). */
    val claudeKey: String? get() = keys[app.heyrobot.core.helpers.HelperConfig.CLAUDE_ID]
    val claudeKeyUnreadable: Boolean get() = app.heyrobot.core.helpers.HelperConfig.CLAUDE_ID in keysUnreadable

    /** What Robot found about the app of package [pkg] (null: not looked at). */
    fun app(pkg: String?): AppFacts? = if (pkg == app.heyrobot.core.ClaudeAppLink.PACKAGE) claudeApp else helperApps[pkg]
}

object Assistant {
    /** By name: the main process never refers to the assistant classes. */
    const val VIS_CLASS = "app.heyrobot.assistant.RobotVoiceService"
    const val RECOGNIZER_CLASS = "app.heyrobot.assistant.RobotRecognitionService"

    fun roleHeld(ctx: Context): Boolean = try {
        val rm = ctx.getSystemService(RoleManager::class.java)
        rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
    } catch (_: Exception) { false }

    fun facts(ctx: Context): AssistantFacts {
        val roleHeld = roleHeld(ctx)
        val (screenText, screenshot) = screenSharing(ctx)
        val active = try { VoiceInteractionService.isActiveService(ctx, ComponentName(ctx.packageName, VIS_CLASS)) } catch (_: Throwable) { null }
        val rec = try { Settings.Secure.getString(ctx.contentResolver, "voice_recognition_service") ?: "unset" } catch (_: Throwable) { "unreadable" }
        val found = try { ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).size } catch (_: Throwable) { 0 }
        val status = readOrNull(Paths.voiceStatus(ctx))?.let { try { JSONObject(it) } catch (_: Exception) { null } }
        val helpers = try { SettingsStore.load(ctx).helpers } catch (_: Exception) { emptyList() }
        return AssistantFacts(
            roleHeld = roleHeld,
            active = active,
            recognizer = rec.ifEmpty { "unset" },
            recognizerIsRobot = ComponentName.unflattenFromString(rec)?.let { it.packageName == ctx.packageName && it.className == RECOGNIZER_CLASS } == true,
            recognizersFound = found,
            recognizerInstalled = RecognizerKeeper.installed(ctx, rec),
            clockInstalled = RoutineFacts.clockInstalled(ctx),
            micGranted = granted(ctx, Manifest.permission.RECORD_AUDIO),
            notificationsGranted = granted(ctx, Manifest.permission.POST_NOTIFICATIONS),
            listening = status?.optBoolean("listening"),
            // 1.1 (WP7): the voice process's note without a language, in the menus' (its English one from an older Robot).
            listeningNote = app.heyrobot.core.i18n.PhraseWire.fromJson(status?.optJSONObject("notePhrase"))?.render(AppLanguage.langs(ctx))
                ?: status?.optString("note")?.takeIf { it.isNotEmpty() },
            contactsGranted = granted(ctx, Manifest.permission.READ_CONTACTS),
            calendarGranted = granted(ctx, Manifest.permission.READ_CALENDAR) && granted(ctx, Manifest.permission.WRITE_CALENDAR),
            cheogramInstalled = HandOffApps.cheogram(ctx) != null,
            protonInstalled = HandOffApps.proton(ctx),
            keys = helpers.mapNotNull { h -> HelperKeyFiles.masked(ctx, h.id)?.let { h.id to it } }.toMap(),
            keysUnreadable = helpers.filter { HelperKeyFiles.unreadable(ctx, it.id) }.map { it.id }.toSet(),
            helperFacts = helpers.filter { it.presetOf.protocol != app.heyrobot.core.helpers.Protocol.ANTHROPIC }.associate { it.id to HelperFactsStore.load(ctx, it.id) },
            spend = HelperSpendStore.today(ctx),
            claudeApp = ClaudeAppIntents.facts(ctx),
            helperApps = helpers.mapNotNull { it.presetOf.app }.distinct().filter { it != app.heyrobot.core.ClaudeAppLink.PACKAGE }
                .associateWith { HandOffIntents.facts(ctx, it) },
            networkGranted = granted(ctx, Manifest.permission.INTERNET),
            secureSettingsGranted = RecognizerKeeper.canWrite(ctx),
            screenTextOn = screenText,
            screenshotOn = screenshot,
            locationGranted = CoarseLocation.granted(ctx),
            usageAccess = PhoneInfo.usageAccess(ctx),
            mediaGranted = PhoneInfo.mediaGranted(ctx),
            mediaPartial = PhoneInfo.mediaPartial(ctx),
            notificationAccess = NotificationAccess.granted(ctx),
            learnFromCheogram = try { SettingsStore.load(ctx).learnFromCheogram } catch (_: Exception) { false },
            headsetButtonOn = HandsFreeFiles.store(ctx).headset().settings.buttonOpensRobot,
            headsetButton = HeadsetButton.handlers(ctx),
        )
    }

    /**
     * "Use text from screen" and "Use screenshot" in the Digital assistant app settings (hidden Secure keys, on unless
     * turned off); null for one Android won't let Robot read.
     */
    fun screenSharing(ctx: Context): Pair<Boolean?, Boolean?> {
        fun on(key: String): Boolean? = try { Settings.Secure.getInt(ctx.contentResolver, key, 1) != 0 } catch (_: Throwable) { null }
        return on(ScreenAccess.TEXT_SETTING) to on(ScreenAccess.SHOT_SETTING)
    }

    fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /**
     * The phone is locked: the lock screen is up, or (1.1) a phone lock is on, during which the panel keeps to the lock
     * screen's rules (docs/plans/phone-lock-design.md §6). [keyguard] is the lock screen alone.
     */
    fun locked(ctx: Context): Boolean = keyguard(ctx) || app.heyrobot.lock.PhoneLockNow.on(ctx)

    fun keyguard(ctx: Context): Boolean = failClosed { ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked }

    /** The device is locked (KeyguardManager.isDeviceLocked); one Robot can't read counts as locked (fail closed). */
    fun deviceLocked(ctx: Context): Boolean = failClosed { ctx.getSystemService(KeyguardManager::class.java)?.isDeviceLocked ?: true }

    /** review-d Low: a lock screen Robot can't read counts as up (fail closed, as Assistant.locked's other half). */
    internal fun failClosed(read: () -> Boolean): Boolean = try { read() } catch (_: Exception) { true }

    /** Settings > Apps > Default apps > Digital assistant app (voice input settings first, as in the probe). */
    fun settingsIntent(ctx: Context): Intent? =
        listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            .map { Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            .firstOrNull { it.resolveActivity(ctx.packageManager) != null }

    fun openSettings(ctx: Context): Boolean = try {
        settingsIntent(ctx)?.let { ctx.startActivity(it); true } ?: false
    } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
}

/**
 * The restart fallback (spec item 9): Android 17 may drop a third-party assistant at boot (see the
 * manifest's recognizer note). 3 minutes after BOOT_COMPLETED, if Robot was the assistant before and has
 * not started in this boot, a high-importance notification takes the person to the assistant setting.
 * It never binds or starts the assistant itself. 1.2.1: the same notice when the assistant stops between restarts
 * ([onVisShutdown]).
 */
object BootCheck {
    const val DELAY_MS = 180_000L
    /** After onShutdown: long enough for Android to bind the assistant again when it only meant to restart it. */
    const val DROP_DELAY_MS = 60_000L
    private const val CHANNEL = "assistant_restart"
    private const val NOTICE_ID = 77
    private const val REQ_ALARM = 7_701
    private const val REQ_OPEN = 7_702
    private const val REQ_DROP = 7_703

    /** [VOICE] onReady: the assistant runs in this boot; a notice saying otherwise is out of date. */
    fun onVisReady(ctx: Context) {
        try {
            Paths.marker(ctx, "vis_ready_boot").writeText("${Paths.bootCount(ctx)}")
            Paths.marker(ctx, "vis_ever_ready").writeText("1")
        } catch (_: Exception) {}
        try { ctx.getSystemService(NotificationManager::class.java).cancel(NOTICE_ID) } catch (_: Exception) {}
    }

    /**
     * [VOICE] onShutdown: Android let the assistant go, with the system up, so nothing else would say that the wake word has
     * stopped. A minute later [run] looks again, in the main process: this process may be gone by then.
     */
    fun onVisShutdown(ctx: Context) = arm(ctx, REQ_DROP, DROP_DELAY_MS, Intent(ctx, BootCheckReceiver::class.java).putExtra(EXTRA_DROPPED, true))

    /** The assistant started in this boot, and since Robot was last installed or updated. */
    fun readyThisBoot(ctx: Context): Boolean {
        val marker = Paths.marker(ctx, "vis_ready_boot")
        if (readOrNull(marker)?.trim()?.toIntOrNull() != Paths.bootCount(ctx)) return false
        val updated = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime } catch (_: Throwable) { 0L }
        return marker.lastModified() >= updated
    }

    /** The alarm's extra: the check follows an update rather than a restart. */
    const val EXTRA_UPDATE = "robot_after_update"

    /** The alarm's extra: the check follows the assistant's onShutdown ([onVisShutdown]). */
    const val EXTRA_DROPPED = "robot_assistant_dropped"

    /**
     * [MAIN] From BOOT_COMPLETED (and MY_PACKAGE_REPLACED, [afterUpdate]): an exact alarm (USE_EXACT_ALARM), inexact if the
     * system refuses.
     */
    fun schedule(ctx: Context, afterUpdate: Boolean = false) =
        arm(ctx, REQ_ALARM, DELAY_MS, Intent(ctx, BootCheckReceiver::class.java).putExtra(EXTRA_UPDATE, afterUpdate))

    private fun arm(ctx: Context, request: Int, delayMs: Long, intent: Intent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val at = SystemClock.elapsedRealtime() + delayMs
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        } catch (t: Throwable) {
            RLog.w("boot_check_alarm", t)
        }
    }

    /** [MAIN] The alarm. After a drop this boot's start proves nothing: only being the assistant now counts. */
    fun run(ctx: Context, alarm: Intent) {
        val afterUpdate = alarm.getBooleanExtra(EXTRA_UPDATE, false)
        val dropped = alarm.getBooleanExtra(EXTRA_DROPPED, false)
        val ever = Paths.marker(ctx, "vis_ever_ready").isFile
        val ready = (!dropped && readyThisBoot(ctx)) || Assistant.facts(ctx).active == true
        val notify = BootLogic.shouldNotify(ever, ready)
        RLog.i("boot_check", "everReady" to ever, "ready" to ready, "notify" to notify, "afterUpdate" to afterUpdate, "dropped" to dropped)
        if (notify) notifyMissing(ctx, when {
            dropped -> R.string.settings_dropped_text
            afterUpdate -> R.string.settings_restart_text_update
            else -> R.string.settings_restart_text_restart
        })
    }

    private fun notifyMissing(ctx: Context, textId: Int) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.settings_restart_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = ctx.getString(R.string.settings_restart_channel_detail)
            })
            val target = Assistant.settingsIntent(ctx)
                ?: Intent().setClassName(ctx.packageName, "app.heyrobot.ui.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val open = PendingIntent.getActivity(ctx, REQ_OPEN, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val text = ctx.getString(textId)
            nm.notify(NOTICE_ID, Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_robot)
                .setContentTitle(ctx.getString(R.string.settings_restart_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build())
        } catch (t: Throwable) {
            RLog.w("boot_check_notify", t)
        }
    }
}

/**
 * Main and voice processes (0.2.3). Keeps Settings.Secure voice_recognition_service set to Robot's recognizer, which
 * is what keeps Robot the assistant at boot (core RecognizerRepair), when the user granted WRITE_SECURE_SETTINGS with
 * adb and Robot is the chosen assistant. Writes that one key and nothing else, and never replaces another installed
 * recognizer. Checked at boot (also before the first unlock), when the app opens, on Assistant setup and when the
 * assistant starts. Each write goes to the voice log.
 */
object RecognizerKeeper {
    private const val PENDING = "recognizer_set_pending.txt"

    fun current(ctx: Context): String? = try { Settings.Secure.getString(ctx.contentResolver, RecognizerRepair.KEY) } catch (_: Throwable) { null }

    fun canWrite(ctx: Context): Boolean = Assistant.granted(ctx, Manifest.permission.WRITE_SECURE_SETTINGS)

    fun isRobot(ctx: Context): Boolean = RecognizerRepair.same(current(ctx), AdbFixes.RECOGNIZER)

    /**
     * 1.2: what keeps Robot the assistant at the next boot, read now (core RecognizerRepair.kept): another installed
     * recognizer (OTHER) means Settings › Advanced › ADB fixes shows the recognizer fix as not needed and :voice never runs it.
     */
    fun kept(ctx: Context): RecognizerRepair.Kept = current(ctx).let { RecognizerRepair.kept(it, AdbFixes.RECOGNIZER, installed(ctx, it)) }

    /** [flattened] names an installed recognition service (direct-boot unaware ones too: this may run before unlock). */
    fun installed(ctx: Context, flattened: String?): Boolean {
        val cn = flattened?.let { ComponentName.unflattenFromString(it) } ?: return false
        return try {
            ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE),
                PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE)
                .any { it.serviceInfo.packageName == cn.packageName && it.serviceInfo.name == cn.className }
        } catch (_: Throwable) { false }
    }

    fun check(ctx: Context, why: RepairWhen): RecognizerRepair.Decision {
        val cur = current(ctx)
        val d = RecognizerRepair.decide(Assistant.roleHeld(ctx), canWrite(ctx), cur, AdbFixes.RECOGNIZER, installed(ctx, cur))
        RLog.i("recognizer_check", "why" to why, "decision" to d)
        if (d != RecognizerRepair.Decision.WRITE) return d
        val ok = try {
            Settings.Secure.putString(ctx.contentResolver, RecognizerRepair.KEY, AdbFixes.RECOGNIZER)
        } catch (t: Throwable) {
            RLog.w("recognizer_set", t)
            false
        }
        log(ctx, why, ok)
        return d
    }

    private fun unlocked(ctx: Context): Boolean = try { ctx.getSystemService(UserManager::class.java).isUserUnlocked } catch (_: Throwable) { true }

    private fun pendingFile(ctx: Context) = File(ctx.createDeviceProtectedStorageContext().filesDir, PENDING)

    private fun log(ctx: Context, why: RepairWhen, ok: Boolean) {
        // Before the first unlock the log's file can't be written: a note in device-protected storage, logged later.
        if (!unlocked(ctx)) {
            try { writeAtomic(pendingFile(ctx), "${System.currentTimeMillis()} ${why.id} ${if (ok) 1 else 0}") } catch (_: Throwable) {}
            return
        }
        ensureLog(ctx)
        VoiceLog.add(VoiceEvent.RECOGNIZER_SET, why, if (ok) 1 else 0)
        VoiceLog.flush()
    }

    /** After the unlock: a write made before it goes to the log now, with its time. */
    fun flushPending(ctx: Context) {
        if (!unlocked(ctx)) return
        val f = pendingFile(ctx)
        val p = readOrNull(f)?.trim()?.split(' ') ?: return
        f.delete()
        val t = p.getOrNull(0)?.toLongOrNull() ?: return
        ensureLog(ctx)
        VoiceLog.addAt(t, VoiceEvent.RECOGNIZER_SET, p.getOrNull(1)?.toIntOrNull() ?: 0, p.getOrNull(2)?.toIntOrNull() ?: 0)
        VoiceLog.flush()
    }

    /** Each process logs to its own file: the voice process to the voice log, the main app to a small one of its own. */
    private fun ensureLog(ctx: Context) {
        val voice = Application.getProcessName().contains(':')
        VoiceLog.init(if (voice) Paths.voiceLog(ctx) else Paths.voiceLogMain(ctx))
    }
}
