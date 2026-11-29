// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.files

import android.app.Application
import android.app.KeyguardManager
import app.heyrobot.core.Person
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import app.heyrobot.sys.LinkSettingsStore
import app.heyrobot.ui.link.LinkPort
import app.heyrobot.ui.link.LinkPorts
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * review-files-link-asks L6 (fix-files-link-review-b's L3): the Files screen's list of paired Robots (and the Anonymous line it
 * feeds) is nobody, with no bind to :link, while the phone is locked or Robot to Robot is off; else one bind, closed, active
 * pairings only, each with its mode.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneFilesPortRobotsTest {
    private val ctx: Application get() = RuntimeEnvironment.getApplication()
    private val active = view(PairingPhase.ACTIVE, LinkMode.ANONYMOUS)
    private val pending = view(PairingPhase.SENT, LinkMode.PRIVATE)
    private var made = 0
    private val calls = mutableListOf<String>()

    @Before fun standIn() {
        LinkPorts.factory = { made++; port() }
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        keyguard(false)
    }

    @After fun back() {
        LinkPorts.factory = null
        LinkSettingsStore.update(ctx) { it.copy(on = false) }
        keyguard(false)
    }

    @Test fun whileThePhoneIsLockedItIsNobodyAndNothingBinds() {
        val files = PhoneFilesPort(ctx)
        val shown = listOf(active.id to LinkMode.ANONYMOUS)
        assertEquals(shown, files.pairedRobots().map { it.id to it.mode })
        assertEquals(1, made)
        assertEquals(listOf("people", "pairings", "close"), calls)
        keyguard(true)
        assertEquals(emptyList<PairedRobot>(), files.pairedRobots())
        assertEquals(1, made)
        keyguard(false)
        assertEquals(shown, files.pairedRobots().map { it.id to it.mode })
        assertEquals(2, made)
    }

    @Test fun withRobotToRobotOffItIsNobodyAndNothingBinds() {
        val files = PhoneFilesPort(ctx)
        assertEquals(listOf(active.id to LinkMode.ANONYMOUS), files.pairedRobots().map { it.id to it.mode })
        assertEquals(1, made)
        LinkSettingsStore.update(ctx) { it.copy(on = false) }
        assertEquals(emptyList<PairedRobot>(), files.pairedRobots())
        assertEquals(1, made)
    }

    private fun keyguard(locked: Boolean) = shadowOf(ctx.getSystemService(KeyguardManager::class.java)).setIsDeviceLocked(locked)

    private fun port(): LinkPort = Proxy.newProxyInstance(LinkPort::class.java.classLoader, arrayOf(LinkPort::class.java)) { _, m, _ ->
        calls += m.name
        when (m.name) {
            "pairings" -> listOf(active, pending)
            "people" -> listOf(Person("p-sam", "Sam"))
            "close" -> null
            else -> throw AssertionError("pairedRobots() asked :link for ${m.name}")
        }
    } as LinkPort

    private fun view(phase: PairingPhase, mode: LinkMode) = PairingView(LinkIds.newId(), phase, mode, 1_789_999_200L, "Samuel", "p-sam",
        Verified.NO, 0, null, LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)
}
