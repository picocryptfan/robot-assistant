// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.people

import app.heyrobot.Repo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * car-directions-1, the listener's gate, read from the code (it needs a phone to run): an ongoing notification reaches
 * none of the four readers (HoldTap, MessageTap, MissedTap, Cheogram's name learning), and DirectionsTap keeps nothing
 * unless core NextTurns takes it.
 */
class CheogramListenerGateTest {
    private fun src(path: String) = File(Repo.root, "app/src/main/java/app/heyrobot/$path").readText()
    private val listener by lazy { src("people/CheogramListener.kt") }
    private val tap by lazy { src("people/DirectionsTap.kt") }
    /** The lines of the function [head] opens, after its signature's line. */
    private fun body(s: String, head: String) = s.substringAfter(head).substringAfter("\n").substringBefore("\n    }\n")
    /** The code lines of [s], comments dropped. */
    private fun code(s: String) = s.lines().map { it.substringBefore("//").trim() }.filter { it.isNotEmpty() && !it.startsWith("*") && !it.startsWith("/*") }

    @Test fun anOngoingNotificationReachesNoReaderWhenPosted() {
        val lines = code(body(listener, "override fun onNotificationPosted("))
        assertEquals("val n = sbn ?: return", lines[0])
        assertEquals("if (n.isOngoing) return DirectionsTap.posted(applicationContext, n)", lines[1])
        // Nothing before the gate touches the notification, and every reader comes after it.
        val gate = lines.indexOf(lines[1])
        for (reader in listOf("HoldTap.posted(", "MessageTap.posted(", "MissedTap.posted(", "learnsFrom(n)")) {
            val at = lines.indexOfFirst { reader in it }
            assertTrue(reader, at > gate)
        }
        assertEquals(1, lines.count { "DirectionsTap.posted(" in it })
    }

    @Test fun anOngoingNotificationReachesNoReaderWhenRemoved() {
        val lines = code(body(listener, "override fun onNotificationRemoved("))
        val gate = lines.indexOf("if (n.isOngoing) return")
        assertTrue(lines.toString(), gate in 0..2)
        for (reader in listOf("MessageTap.removed(", "MissedTap.removed(")) assertTrue(reader, lines.indexOfFirst { reader in it } > gate)
    }

    /** The catch-ups over what's already in the shade follow the same rule. */
    @Test fun theCatchUpsSkipOngoingNotifications() {
        assertTrue("for (sbn in active) if (!sbn.isOngoing) posted(l, sbn, ranking)" in src("people/HoldTap.kt"))
        assertTrue("for (sbn in active) if (!sbn.isOngoing) posted(ctx, sbn, ranking, s)" in src("people/MissedTap.kt"))
        assertTrue("active.filter { !it.isOngoing && allow.allows(it.packageName) != null }" in src("people/MessageTap.kt"))
        // Every catch-up in the readers is one of these three.
        for (f in listOf("HoldTap", "MissedTap", "MessageTap")) assertEquals(f, 1, Regex("""l\.activeNotifications""").findAll(src("people/$f.kt")).count())
    }

    // car-directions-3 (review 2, 3, 5, 6): a changed choice stops the reading; watching binds an idle listener again; the
    // bridge sends the turn again at the unlock; split screen starts or stops the link.
    @Test fun directionsRechecksTheChoiceAndRebinds() {
        assertEquals("if (watchers.isEmpty() || !on(ctx)) { drop(); return }", code(body(tap, "fun posted("))[0])
        assertTrue(code(body(tap, "fun watch(")).contains("if (listener?.get() == null) NotificationAccess.rebind(ctx)"))
    }

    @Test fun theBridgeResendsAtTheUnlock() {
        val b = src("people/DirectionsBridge.kt")
        assertTrue("ProtectedBroadcasts.filter(Intent.ACTION_USER_PRESENT)" in b)
        assertTrue("if (i.action == Intent.ACTION_USER_PRESENT) handler.post { resend() }" in b)
        assertTrue("unregisterReceiver(unlocked)" in b)
        // What goes again still passes the lock screen check.
        assertTrue(code(body(b, "private fun send(")).contains("val shown = h?.takeIf { it.public || !Assistant.locked(applicationContext) }"))
    }

    @Test fun splitScreenStartsOrStopsTheTurnLink() {
        val a = src("assistant/car/CarModeActivity.kt")
        assertTrue(code(body(a, "private fun refresh(")).contains(
            "if (started) { if (layout().infoNow(isInMultiWindowMode) == CarInfo.DIRECTIONS) turns.start() else turns.stop() }"))
    }

    @Test fun directionsReadsNothingUnlessWatchedAndOurs() {
        val posted = code(body(tap, "fun posted("))
        assertEquals("if (watchers.isEmpty() || !on(ctx)) { drop(); return }", posted[0])
        // The package, ongoing and category are checked (core NextTurns.ours) before the title or the text is read.
        val ours = posted.indexOfFirst { "NextTurns.ours(" in it }
        val extras = posted.indexOfFirst { "extras" in it }
        assertTrue(ours in 1 until extras)
        assertTrue(posted.joinToString("\n").contains("NextTurns.take("))
        // Only the title, the text, the large icon and the visibility; never the actions or any other extra.
        assertEquals(setOf("EXTRA_TITLE", "EXTRA_TEXT"), Regex("""Notification\.(EXTRA_\w+)""").findAll(tap).map { it.groupValues[1] }.toSet())
        for (never in listOf(".actions", "contentIntent", "EXTRA_MESSAGES", "tickerText")) assertFalse(never, never in tap)
    }

    /** Held in RAM only: no file, no VoiceLog, RLog with codes only; dropped when the last watcher goes and on disconnect. */
    @Test fun directionsKeepsTheTurnInRamOnly() {
        for (f in listOf("people/DirectionsTap.kt", "people/DirectionsBridge.kt")) {
            val s = src(f)
            for (never in listOf("File(", "writeAtomic", "VoiceLog", "SharedPreferences", "openFileOutput", "Log.")) assertFalse("$f: $never", never in s.replace("RLog.", ""))
            Regex("""RLog\.\w\(([^)]*)\)""").findAll(s).forEach { assertTrue("$f: ${it.value}", Regex("\"[a-z_]+\"").matches(it.groupValues[1])) }
        }
        assertTrue("if (watchers.isEmpty()) drop()" in body(tap, "fun unwatch("))
        assertTrue("drop()" in body(tap, "fun disconnected("))
        assertTrue("DirectionsTap.disconnected()" in body(listener, "override fun onListenerDisconnected("))
        assertTrue("DirectionsTap.on(applicationContext)" in body(listener, "private fun unbindIfIdle("))
    }

    /** Over the lock screen only a PUBLIC turn crosses to the car screen; the bridge answers Robot's own uid only. */
    @Test fun theBridgeGuardsTheLockScreenAndItsCallers() {
        val bridge = src("people/DirectionsBridge.kt")
        assertTrue("if (m.sendingUid != Process.myUid()) return" in body(bridge, "private fun handle("))
        assertTrue("h?.takeIf { it.public || !Assistant.locked(applicationContext) }" in body(bridge, "private fun send("))
        assertTrue("watching.values.forEach(DirectionsTap::unwatch)" in body(bridge, "private fun stopAll("))
    }
}
