// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.calls

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.SystemClock
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.Connection
import android.telecom.PhoneAccount
import app.heyrobot.R
import app.heyrobot.core.DayRange
import app.heyrobot.core.RLog
import app.heyrobot.core.calls.CallerCallEnd
import app.heyrobot.core.calls.CallerClues
import app.heyrobot.core.calls.CallerFound
import app.heyrobot.core.calls.CallerName
import app.heyrobot.core.calls.CallerNameSettings
import app.heyrobot.core.calls.CallerShow
import app.heyrobot.core.calls.CallerSource
import app.heyrobot.core.calls.CallerVerification
import app.heyrobot.core.files.IndexLoad
import app.heyrobot.core.i18n.CallerStrings
import app.heyrobot.core.lock.SomeoneElseLock
import app.heyrobot.core.messages.MessagesLocked
import app.heyrobot.core.readOrNull
import app.heyrobot.core.writeAtomic
import app.heyrobot.lock.PhoneLockNow
import app.heyrobot.people.MessageTap
import app.heyrobot.sys.AppLanguage
import app.heyrobot.sys.Assistant
import app.heyrobot.sys.Calendars
import app.heyrobot.sys.FilesSettingsStore
import app.heyrobot.sys.MessagesStore
import app.heyrobot.sys.NotificationAccess
import app.heyrobot.sys.Paths
import app.heyrobot.sys.PeopleFiles
import app.heyrobot.sys.RobotFiles
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

// MAIN PROCESS. Caller name for 1.5 (docs/plans/caller-name-1.5.md, design A). Android binds this only while Robot holds
// the call screening role (Caller ID & spam), and only for calls from numbers not in your contacts. It always lets the
// call ring as usual (an empty CallResponse: never answers, rejects, silences, blocks or keeps a call out of the log) and,
// with Caller name on, shows where and when your texts, calendar or Robot Files hold the number, with a short quote; a
// confirmed People entry shows its name. Nothing is logged: no number, name, quote or match.

class CallerNameService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val at = SystemClock.elapsedRealtime() // the 1.5 s budget starts here, with the call
        // Telecom gets its answer first, so the call rings on time; the search runs after, off this (main) thread.
        try { respondToCall(details, CallResponse.Builder().build()) } catch (t: Throwable) { RLog.w("caller_name_respond", t) }
        try {
            // fix-caller-name-seen-c: the last caller's notice never stays into this call, whatever this one finds.
            // fix-caller-name-seen-d: and an earlier call's search still running can't post over this one's ring.
            // fix-caller-name-contact-call: and it comes down when this call is over (a contact's call next isn't screened).
            val incoming = details.callDirection == Call.Details.DIRECTION_INCOMING
            val on = incoming && CallerNameStore.current(applicationContext).on
            val call = if (incoming) CallerLookup.ring(applicationContext, on) else 0L
            if (on) {
                val number = details.handle?.takeIf { it.scheme == PhoneAccount.SCHEME_TEL }?.schemeSpecificPart
                // STIR/SHAKEN: a number that failed shows nothing (a spoof would borrow its history); not verified still shows.
                CallerLookup.start(applicationContext, number, CallerLookup.verification(details.callerNumberVerificationStatus), at, call)
            }
        } catch (t: Throwable) {
            RLog.w("caller_name", t)
        }
    }
}

/** caller_name.json in files/robot (not settings.json): only the switch. */
object CallerNameStore {
    fun file(ctx: Context): File = File(Paths.dir(ctx), CallerNameSettings.FILE)
    fun current(ctx: Context): CallerNameSettings = CallerNameSettings.read(readOrNull(file(ctx)))
    fun save(ctx: Context, s: CallerNameSettings): Boolean =
        try { writeAtomic(file(ctx), s.toJson()); true } catch (t: Throwable) { RLog.w("caller_name_save", t); false }
}

object CallerLookup {
    // One thread, one search at a time: a content query or the vault load can't be cancelled, so a call that comes in
    // while a search still runs is skipped rather than given another thread.
    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "robot-caller").apply { isDaemon = true } }
    private val busy = AtomicBoolean(false)
    private var end: CallerCallEnd? = null // made on the first screened call, with the app's context

    private fun end(ctx: Context): CallerCallEnd = synchronized(this) {
        end ?: ctx.applicationContext.let { app -> CallerCallEnd(AudioModes(app), SystemClock::elapsedRealtime) { CallerNotice.cancel(app) } }.also { end = it }
    }

    /** A screened incoming call ([CallerCallEnd.ring]): the last notice comes down and this call is watched to its end. */
    fun ring(ctx: Context, on: Boolean): Long = end(ctx).ring(on)

    /** Searches on [pool] and shows what it found; a result past [CallerName.BUDGET_MS] is dropped ([CallerName.find]). */
    /** Telecom's status as [CallerVerification]; anything unknown counts as failed (fail closed). */
    fun verification(status: Int): CallerVerification = when (status) {
        Connection.VERIFICATION_STATUS_PASSED -> CallerVerification.PASSED
        Connection.VERIFICATION_STATUS_NOT_VERIFIED -> CallerVerification.NOT_VERIFIED
        else -> CallerVerification.FAILED
    }

    fun start(ctx: Context, number: String?, verified: CallerVerification, at: Long = SystemClock.elapsedRealtime(), n: Long) {
        if (!busy.compareAndSet(false, true)) return
        try {
            pool.execute {
                try { find(ctx, number, verified, at)?.let { end(ctx).post(n) { CallerNotice.show(ctx, it) } } } catch (t: Throwable) { RLog.w("caller_name", t) } finally { busy.set(false) }
            }
        } catch (t: Throwable) { busy.set(false); throw t }
    }

    private fun find(ctx: Context, number: String?, verified: CallerVerification, at: Long): CallerFound? {
        val someoneElse = PhoneLockNow.someoneElse(ctx)
        val m = SomeoneElseLock.messages(MessagesStore.current(ctx).settings, someoneElse)
        val scope = CallerName.scope(locked = Assistant.locked(ctx) || RobotFiles.locked(ctx), someoneElse = someoneElse,
            textsOn = m.on && NotificationAccess.granted(ctx), textsLocked = m.locked == MessagesLocked.READ_AND_REPLY,
            keyguard = Assistant.keyguard(ctx))
        val sources = listOf(
            CallerSource.TEXTS to { CallerClues.texts(MessageTap.buffer.threads(System.currentTimeMillis())) },
            CallerSource.CALENDAR to { calendar(ctx) },
            CallerSource.FILES to { files(ctx) },
        )
        return CallerName.find(number, verified, sources, scope, SystemClock::elapsedRealtime, wall = System.currentTimeMillis(),
            known = { inContacts(ctx, number.orEmpty()) }, people = { PeopleFiles.book(ctx).people }, start = at)
    }

    private fun calendar(ctx: Context) = if (!Calendars.readGranted(ctx)) emptyList() else ZonedDateTime.now().let { now ->
        CallerClues.calendar(Calendars.events(ctx, DayRange(now.minusDays(180), now.plusDays(90))))
    }

    private fun files(ctx: Context) = FilesSettingsStore.current(ctx).let { fs ->
        val index = if (fs.on) (RobotFiles.vault(ctx).load() as? IndexLoad.Loaded)?.index else null
        // Drawers travel mode hides stay out of sight here too (CallerClues.files).
        index?.let { CallerClues.files(it.entries, fs) }.orEmpty()
    }

    /** In the phone's contacts; true when Robot can't tell, no contacts permission included (fail closed: nothing shown). */
    private fun inContacts(ctx: Context, number: String): Boolean = CallerName.inContacts(Assistant.granted(ctx, Manifest.permission.READ_CONTACTS)) {
        ctx.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
            arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { it.count > 0 }
    }
}

/**
 * The notice: silent, gone after a minute (a ring's length when the ring is silent), local only, never on the lock screen (VISIBILITY_SECRET, and no public
 * version). Its layout over a ringing call waits for the phone probe (the plan's job 1).
 */
object CallerNotice {
    private const val CHANNEL = "caller"
    /** Away from a pairing's RAISED (8,790) and HoldTap's 8,771. */
    private const val ID = 8_773

    fun cancel(ctx: Context) {
        try { ctx.getSystemService(NotificationManager::class.java)?.cancel(ID) } catch (t: Throwable) { RLog.w("caller_notice_cancel", t) }
    }

    fun show(ctx: Context, found: CallerFound) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val l = AppLanguage.langs(ctx)
        if (!Assistant.granted(ctx, Manifest.permission.POST_NOTIFICATIONS) || !nm.areNotificationsEnabled()) return
        if (Assistant.keyguard(ctx)) return // a lock screen came up during the search: nothing, secure or swipe
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, CallerStrings.channel().render(l), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            })
        }
        val text = CallerShow.text(found, ZoneId.systemDefault()).render(l)
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_robot)
            .setContentTitle(CallerShow.title(found).render(l))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_STATUS)
            .setLocalOnly(true) // never on a paired watch: nothing leaves the phone
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setTimeoutAfter(life(ctx, nm))
            .build()
        try { nm.notify(ID, n) } catch (t: Throwable) { RLog.w("caller_notice_post", t) }
    }

    /** A minute when the ring is heard, a ring's length when it's silent, None for a ringtone included ([CallerCallEnd.noticeMs]; no permission). */
    private fun life(ctx: Context, nm: NotificationManager): Long = try {
        val am = ctx.getSystemService(AudioManager::class.java)
        CallerCallEnd.noticeMs(am.ringerMode == AudioManager.RINGER_MODE_NORMAL, am.getStreamVolume(AudioManager.STREAM_RING),
            nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL,
            RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_RINGTONE) != null) // a Settings.System read, no permission
    } catch (t: Throwable) { RLog.w("caller_notice_ring", t); CallerCallEnd.SILENT_RING_MS }
}

/** The audio mode for [CallerCallEnd]: AudioManager's mode and its listener, no permission. Used under its lock only. */
private class AudioModes(private val ctx: Context) : CallerCallEnd.Modes {
    private var listener: AudioManager.OnModeChangedListener? = null

    private fun am() = ctx.getSystemService(AudioManager::class.java)

    override fun now(): Int = am()?.mode ?: AudioManager.MODE_NORMAL

    override fun listen(changed: (Int) -> Unit): Boolean = try {
        am()?.let { am -> AudioManager.OnModeChangedListener { changed(it) }.also { am.addOnModeChangedListener(Executor { it.run() }, it); listener = it } } != null
    } catch (t: Throwable) { RLog.w("caller_mode", t); false }

    override fun stop() {
        val l = listener ?: return
        listener = null
        try { am()?.removeOnModeChangedListener(l) } catch (t: Throwable) { RLog.w("caller_mode", t) }
    }
}
