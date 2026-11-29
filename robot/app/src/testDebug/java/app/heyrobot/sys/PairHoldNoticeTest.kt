// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.app.KeyguardManager
import android.app.Notification
import app.heyrobot.R
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.link.CodeState
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkNames
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** r2r-pair-walkthrough-h: the pairing hold's notice S5, S6 and its watch (the check's items 2, 4 and 9). Each fails on 6edde0859 as its comment says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PairHoldNoticeTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private fun lock(on: Boolean) = shadowOf(ctx.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(on)

    /** Item 2: they use your code while the phone is locked: nothing from the hold on the lock screen. Fails on 6edde0859: S5 posted, VISIBILITY_PRIVATE with no public version. */
    @Test fun nothingWhileLockedAndSecretWithAPublicRobotOnly() {
        lock(true)
        assertNull("posted while locked", PairHoldService.movedNotice(ctx, "Sam Tremblay's Robot answered. Finish pairing."))
        lock(false)
        val n = PairHoldService.movedNotice(ctx, "Sam Tremblay's Robot answered. Finish pairing.")!!
        assertEquals(Notification.VISIBILITY_SECRET, n.visibility)
        assertEquals("Robot", n.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    }

    /** Item 4: :link restarts mid-walk, so one read of the code or the pairings gets nothing: the hold keeps watching. Fails on 6edde0859: one null answer ended the hold at once. */
    @Test fun aNullAnswerKeepsTheHold() {
        assertEquals(PairHoldService.Next.WAIT, PairHoldService.codeNext(null))
        assertEquals(PairHoldService.Next.WAIT, PairHoldService.pairingNext(null, "p"))
        assertEquals(PairHoldService.Next.MOVED, PairHoldService.codeNext(CodeState.USED))
        assertEquals(PairHoldService.Next.END, PairHoldService.pairingNext(emptyList(), "p"))
    }

    /** Item 9: their Robot answered with no name to go by: the hold says what LinkNotices says under the same id. Fails on 6edde0859: the hold said "Finish pairing" alone. */
    @Test fun noNameSaysWhatLinkNoticesSays() {
        val v = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE, 1_790_000_000L, "", null, Verified.NO, 0, null, LinkLevels.of(LinkPreset.SOMEONE_ELSE), false, false, 0, "", 0)
        val text = PairHoldService.answeredText(ctx, v, emptyList())
        assertEquals(LinkStrings.walkTheyAnswered("name" to LinkNames.of(v, emptyList())).render(AppLanguage.langs(ctx)), text)
        assertNotEquals(ctx.getString(R.string.link_walk_finish), text)
    }
}
