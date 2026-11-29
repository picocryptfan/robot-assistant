// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot

import android.media.AudioManager
import android.telecom.Connection
import app.heyrobot.calls.CallerLookup
import app.heyrobot.core.calls.CallerCallEnd
import app.heyrobot.core.calls.CallerVerification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Caller name (review-caller-name): what the service and its switch must keep, read from their sources.
class CallerNameServiceTest {
    private val service = File(Repo.root, "app/src/main/java/app/heyrobot/calls/CallerNameService.kt").readText()
    private val switch = File(Repo.root, "app/src/main/java/app/heyrobot/ui/settings/CallerNameSettings.kt").readText()
    private fun res(dir: String) = File(Repo.root, "app/src/main/res/$dir/strings_people.xml").readText()
    private fun string(dir: String, name: String) = Regex("""<string name="$name">([^<]*)</string>""").find(res(dir))!!.groupValues[1]

    /** Medium 3: Telecom gets its answer before any search, and the search runs on one bounded thread that skips while busy. */
    @Test fun respondsBeforeSearching() {
        val screen = service.substringAfter("override fun onScreenCall").substringBefore("\n    }\n")
        assertTrue(screen.indexOf("respondToCall") in 0 until screen.indexOf("CallerLookup."))
        assertFalse(service.contains("newCachedThreadPool"))
        assertFalse(Regex("""\.get\(""").containsMatchIn(service.substringAfter("object CallerLookup").substringBefore("object CallerNotice")))
    }

    /** review-caller-name-b, Low 3: the 1.5 s clock starts when the call comes in, not after the contacts check. */
    @Test fun clockStartsWithTheCall() {
        val screen = service.substringAfter("override fun onScreenCall").substringBefore("\n    }\n")
        assertTrue(screen.indexOf("elapsedRealtime()") in 0 until screen.indexOf("respondToCall"))
        assertTrue(Regex("""CallerName\.find\([^\n]*\n[^\n]*start = at""").containsMatchIn(service))
    }

    /** review-caller-name-b, Low 4: the role is read again each time the screen comes back (from Default apps). */
    @Test fun roleReadAgainOnResume() {
        assertTrue(switch.contains("Lifecycle.Event.ON_RESUME"))
        assertFalse(Regex("""val still = [^\n]*held\(\)""").containsMatchIn(switch))
    }

    /** Medium 4: the notice stays on this phone (no paired watch). */
    @Test fun noticeIsLocalOnly() {
        assertTrue(service.substringAfter("object CallerNotice").contains(".setLocalOnly(true)"))
    }

    /** High 2: turning it off says the role is still Robot's and opens Default apps; the line says so before it's on. */
    @Test fun offGivesTheRoleBack() {
        assertTrue(switch.contains("ACTION_MANAGE_DEFAULT_APPS_SETTINGS"))
        assertTrue(string("values", "people_caller_name_detail").contains("Default apps"))
        assertTrue(string("values-fr-rCA", "people_caller_name_detail").contains("Applications par défaut"))
        assertTrue(string("values", "people_caller_name_still").contains("Default apps"))
        assertTrue(string("values-fr-rCA", "people_caller_name_still").contains("Applications par défaut"))
    }

    /** review-caller-name-c, Low 4: the file turns off with the switch when another app took the role, read from the file. */
    @Test fun fileOffWhenRoleGone() {
        assertTrue(Regex("""if \(CallerNameStore\.current\(ctx\)\.on && !holds\)""").containsMatchIn(switch))
        assertFalse(switch.contains("if (on && !holds)"))
    }

    /** caller-name-seen: only a number that passed verification shows anything (Call.Details, API 30, found in the SDK). */
    @Test fun onlyAVerifiedNumber() {
        val screen = service.substringAfter("override fun onScreenCall").substringBefore("\n    }\n")
        // fix-caller-name-seen-b: failed shows nothing, not verified shows (0dbb917a6 showed only on PASSED).
        assertTrue(screen.contains("CallerLookup.verification(details.callerNumberVerificationStatus)"))
        assertFalse(service.contains("== Connection.VERIFICATION_STATUS_PASSED"))
        assertEquals(CallerVerification.PASSED, CallerLookup.verification(Connection.VERIFICATION_STATUS_PASSED))
        assertEquals(CallerVerification.NOT_VERIFIED, CallerLookup.verification(Connection.VERIFICATION_STATUS_NOT_VERIFIED))
        assertEquals(CallerVerification.FAILED, CallerLookup.verification(Connection.VERIFICATION_STATUS_FAILED))
        assertEquals(CallerVerification.FAILED, CallerLookup.verification(99))
        assertTrue(service.contains("CallerName.find(number, verified,"))
    }

    /**
     * fix-caller-name-seen-c (review-caller-name-seen-b, Medium 2): each incoming call clears the last caller's notice before
     * its search, and each notice alerts. Read from the source like the rest: onScreenCall needs a Telecom Call.Details,
     * which a unit test can't build.
     */
    @Test fun eachCallClearsTheLastNotice() {
        val screen = service.substringAfter("override fun onScreenCall").substringBefore("\n    }\n")
        // The ring cancels before it returns (CallerCallEndTest); here, that it's this cancel and runs before the search.
        assertTrue(screen.indexOf("CallerLookup.ring(applicationContext, on)") in 0 until screen.indexOf("CallerLookup.start"))
        assertTrue(service.substringAfter("object CallerLookup").contains("CallerCallEnd(AudioModes(app), SystemClock::elapsedRealtime) { CallerNotice.cancel(app) }"))
        assertTrue(service.substringAfter("object CallerNotice").substringAfter("fun cancel(").substringBefore("\n    }\n").contains(".cancel(ID)"))
        assertFalse(service.contains("setOnlyAlertOnce"))
    }

    /**
     * fix-caller-name-seen-d (review-c, Low 1): a second call ringing while the first one's search runs bumps a counter
     * before its clear, under the same lock as the post; the first search posts only if no call came since. No seam for
     * onScreenCall (Telecom's Call.Details), so read from the source like the rest.
     */
    @Test fun aLaterCallStopsAnEarlierNotice() {
        val screen = service.substringAfter("override fun onScreenCall").substringBefore("\n    }\n")
        assertTrue(screen.indexOf("CallerLookup.ring(applicationContext, on)") in 0 until screen.indexOf("CallerLookup.start"))
        val lookup = service.substringAfter("object CallerLookup").substringBefore("object CallerNotice")
        assertEquals(1, Regex("""CallerNotice\.show\(""").findAll(lookup).count()) // in CallerCallEnd.post: CallerCallEndTest
    }

    /**
     * fix-caller-name-contact-call, -silent-ring (review M2): each screened call is watched through the audio mode (no
     * permission; CallerCallEndTest has the rules). Android's own mode values, through the table: ringing and phone
     * calls count, normal and VoIP don't.
     */
    @Test fun theCallModesAreAndroids() {
        listOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_CALL_SCREENING, AudioManager.MODE_CALL_REDIRECT,
            AudioManager.MODE_COMMUNICATION_REDIRECT)
            .forEach { assertTrue("mode $it", CallerCallEnd.phoneCall(it)) }
        listOf(AudioManager.MODE_NORMAL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_CURRENT, AudioManager.MODE_INVALID)
            .forEach { assertFalse("mode $it", CallerCallEnd.phoneCall(it)) }
    }

    /** fix-caller-name-seen-b: no contacts permission and a lock screen showing (search and notice) give nothing. */
    @Test fun noContactsNoKeyguard() {
        assertTrue(service.contains("CallerName.inContacts(Assistant.granted(ctx, Manifest.permission.READ_CONTACTS))"))
        assertTrue(service.substringAfter("CallerName.scope(").substringBefore("val sources").contains("keyguard = Assistant.keyguard(ctx)"))
        assertTrue(service.substringAfter("object CallerNotice").contains("if (Assistant.keyguard(ctx)) return"))
    }

    /** caller-name-seen: nothing on the lock screen; the channel and the notice are secret, with no public version. */
    @Test fun nothingOnTheLockScreen() {
        val notice = service.substringAfter("object CallerNotice")
        assertTrue(notice.contains("lockscreenVisibility = Notification.VISIBILITY_SECRET"))
        assertTrue(notice.contains(".setVisibility(Notification.VISIBILITY_SECRET)"))
        assertFalse(notice.contains("setPublicVersion"))
    }
}
