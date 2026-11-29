// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.calls

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.media.AudioManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.calls.CallerFound
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * fix-caller-name-silent-ring-b (review M2): the posted notice's own timeout, read from the notification CallerNotice
 * posts. A heard ring shows its end, so a minute; a silent one (vibrate, silent, ring volume 0, Do Not Disturb, or no
 * ringtone, review L1) shows none, so a ring's length.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CallerNoticeLifeTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val am = app.getSystemService(AudioManager::class.java)
    private val nm = app.getSystemService(NotificationManager::class.java)

    @Before fun heard() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        am.ringerMode = AudioManager.RINGER_MODE_NORMAL
        am.setStreamVolume(AudioManager.STREAM_RING, 5, 0)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        Settings.System.putString(app.contentResolver, Settings.System.RINGTONE, "content://media/internal/audio/media/7")
    }

    private fun life(): Long {
        CallerNotice.show(app, CallerFound.Person("Sam"))
        return shadowOf(nm).allNotifications.single().timeoutAfter
    }

    @Test fun aHeardRingLastsAMinute() = assertEquals(60_000L, life())

    @Test fun onVibrateARingsLength() {
        am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        assertEquals(30_000L, life())
    }

    @Test fun onSilentARingsLength() {
        am.ringerMode = AudioManager.RINGER_MODE_SILENT
        assertEquals(30_000L, life())
    }

    @Test fun ringVolumeZeroARingsLength() {
        am.setStreamVolume(AudioManager.STREAM_RING, 0, 0)
        assertEquals(30_000L, life())
    }

    @Test fun doNotDisturbARingsLength() {
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        assertEquals(30_000L, life())
    }

    /** Review L1: a ringtone set to None rings silently (Telecom plays nothing), so it gets a ring's length too. */
    @Test fun noRingtoneARingsLength() {
        Settings.System.putString(app.contentResolver, Settings.System.RINGTONE, null)
        assertEquals(30_000L, life())
    }
}
