// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.common

import android.app.Activity
import android.view.Window
import android.view.WindowManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * fix-sec-14-k-b (check-fix-sec-14-k low 2): a second steps window opened over the first (whose screen never left the
 * composition) is kept off screenshots and casting too, and closing either leaves the other secure.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecureWindowTest {
    private fun window(): Window = Robolectric.buildActivity(Activity::class.java).setup().get().window
    private fun Window.secure() = attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test fun aSecondWindowOverTheFirstIsSecureToo() {
        val first = window()
        val second = window()
        secureOn(first)
        secureOn(second)
        assertTrue("the first steps window", first.secure())
        assertTrue("the second, opened while the first is still composed", second.secure())
    }

    @Test fun closingEitherKeepsTheOtherSecure() {
        val first = window()
        val second = window()
        secureOn(first); secureOn(second)
        secureOff(first)
        assertFalse(first.secure())
        assertTrue("the second stays secure when the first closes", second.secure())
        secureOn(first)
        secureOff(second)
        assertTrue("the first stays secure when the second closes", first.secure())
        assertFalse(second.secure())
        secureOff(first)
        assertFalse(first.secure())
    }

    @Test fun nestedScreensInOneWindowStillCount() {
        val w = window()
        secureOn(w); secureOn(w)
        secureOff(w)
        assertTrue("a nested screen's end doesn't clear its window's flag", w.secure())
        secureOff(w)
        assertFalse(w.secure())
        secureOff(w) // one too many: nothing to clear, nothing set
        assertFalse(w.secure())
    }
}
