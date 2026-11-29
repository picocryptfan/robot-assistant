// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.people

import android.app.Notification
import android.content.Context
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import app.heyrobot.core.messages.MissedSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** fix-car-text-directions-c (L4): with Real-time allowed for car directions, ongoing notices arrive; What did I miss drops them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MissedTapOngoingTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val chat = "org.example.chat"
    private val s = MissedSettings(on = true, apps = listOf(chat))

    @After fun tearDown() = MissedTap.held.clear()

    @Suppress("DEPRECATION")
    private fun sbn(ongoing: Boolean) = StatusBarNotification(chat, chat, 3, null, Process.myUid(), 0, 0,
        Notification.Builder(ctx, "chats").setSmallIcon(android.R.drawable.sym_def_app_icon).setOngoing(ongoing)
            .setCategory(Notification.CATEGORY_MESSAGE).setContentTitle("Sam").setContentText("On my way").build(),
        Process.myUserHandle(), 1_760_191_320_000L)

    @Test fun anOngoingNoticeIsNeitherHeardNorKept() {
        MissedTap.held.clear()
        MissedTap.posted(ctx, sbn(ongoing = true), null, s)
        assertEquals(0, MissedTap.held.since(s).size)
        assertEquals(listOf(chat), MissedTap.held.unheard(s))
        // The same notice, not ongoing, is kept; ongoing again, it goes.
        MissedTap.posted(ctx, sbn(ongoing = false), null, s)
        assertEquals(1, MissedTap.held.since(s).size)
        MissedTap.posted(ctx, sbn(ongoing = true), null, s)
        assertEquals(0, MissedTap.held.since(s).size)
    }
}
