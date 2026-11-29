// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.app.Application
import android.content.ComponentName
import android.os.Binder
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import app.heyrobot.core.Action
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.ParsedCall
import app.heyrobot.core.Person
import app.heyrobot.core.Prepared
import app.heyrobot.core.RawToolCall
import app.heyrobot.core.ToolCalls
import app.heyrobot.core.ToolName
import app.heyrobot.core.i18n.Lang
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.link.LinkAskKind
import app.heyrobot.core.link.LinkCommand
import app.heyrobot.core.link.LinkIds
import app.heyrobot.core.link.LinkIpcProtocol
import app.heyrobot.core.link.LinkLevels
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkPreset
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.Verified
import app.heyrobot.core.link.requests.RequestType
import app.heyrobot.sys.LinkSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * review-files-link-asks L6: ask_robot's FILE_ASK send, through LinkClient to a stand-in for :link's LinkService. Turned off
 * between the card and its tap, nothing reaches :link; on, exactly one SEND of a file.ask to that pairing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PanelLinkAskFileSendTest {
    private val ctx: Application get() = RuntimeEnvironment.getApplication()
    /** What reached the stand-in: the call's code, the request's type, the pairing's id (hex). */
    private val sends = java.util.Collections.synchronizedList(mutableListOf<Triple<Int, Int, String>>())

    private val node = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            data.enforceInterface(LinkIpcProtocol.DESCRIPTOR)
            // As LinkService answers the thaw gate's oneway ping (r2r-pair-walkthrough F1).
            if (code == LinkIpcProtocol.PING) {
                val p = Parcel.obtain()
                try { data.readStrongBinder()?.transact(LinkIpcProtocol.PONG, p, null, IBinder.FLAG_ONEWAY) } finally { p.recycle() }
                return true
            }
            val pairing = data.createByteArray()!!.joinToString("") { "%02x".format(it) }
            sends += Triple(code, data.readInt(), pairing)
            reply!!.writeInt(LinkIpcProtocol.REPLY_OK)
            reply.writeInt(0) // queued
            return true
        }
    }

    @After fun off() { LinkSettingsStore.update(ctx) { it.copy(on = false) }; PanelLinkAsk.forget(); PanelLinkAsk.files = false; panel(false) }

    // files-1.5-link.md job 3: a file is asked for only from the open panel (Q113), as the voice turn has it.
    private fun panel(open: Boolean) = PanelController::class.java.getDeclaredField("shown").run { isAccessible = true; setBoolean(null, open) }

    @Test fun aFileAskGoesAsOneFileAskAndNothingGoesWhileFilesIsOff() {
        panel(true)
        LinkSettingsStore.update(ctx) { it.copy(on = true) }
        shadowOf(ctx).setComponentNameAndServiceForBindService(ComponentName(ctx.packageName, LinkIpcProtocol.SERVICE_CLASS), node)
        val v = PairingView(LinkIds.newId(), PairingPhase.ACTIVE, LinkMode.PRIVATE, 1_789_999_200L, "Samuel", "p-sam", Verified.NO, 0, null,
            LinkLevels.of(LinkPreset.FAMILY_OR_FRIEND), false, false, 0, "", 0)
        PanelLinkAsk.known = PanelLinkAsk.Known(System.currentTimeMillis(), listOf(v), listOf(Person("p-sam", "Sam")))
        val c = LinkCommand.Ask("Sam", LinkAskKind.FILE_ASK, "the recipe", Lang.EN)
        val call = (ToolCalls.parse(RawToolCall(ToolName.ASK_ROBOT.id, PanelLinkAsk.args(c), routed = c.kind)) as ParsedCall.Ok).action as Action.AskRobot
        PanelLinkAsk.files = true
        val ready = (PanelLinkAsk.prepare(ctx, call, Lang.EN, 60) as Prepared.Ready).action as Action.AskRobot

        // Files over Robot to Robot turned off between the card and its tap: not yet, and :link never hears of it.
        PanelLinkAsk.files = false
        val off = offMain { PanelLinkAsk.run(ctx, ready, Lang.EN) }
        assertEquals(ActionStatus.FAILED, off.status)
        assertEquals(LinkStrings.notYet().en(), off.detail)
        assertEquals(emptyList<Triple<Int, Int, String>>(), sends.toList())

        PanelLinkAsk.files = true
        val sent = offMain { PanelLinkAsk.run(ctx, ready, Lang.EN) }
        assertEquals(ActionStatus.DONE, sent.status)
        assertEquals(LinkStrings.sentTo("name" to ready.ready!!.name).en(), sent.detail)
        assertEquals(listOf(Triple(LinkIpcProtocol.SEND, RequestType.FILE_ASK.code, v.id.lowercase())), sends.toList())
    }

    /** review-fix-files-voice-send open 2: Robot Files turned off between a send's card and its yes, nothing goes. */
    @Test fun aFileSendWithRobotFilesOffSendsNothing() {
        val shown = app.heyrobot.core.link.FileSendShown("Dinner receipt.jpg", app.heyrobot.core.parse.OutgoingCopy.STRIPPED, null,
            app.heyrobot.core.files.FileKind.RECEIPT, null, emptyList(), app.heyrobot.core.parse.FileType.JPEG)
        val ready = app.heyrobot.core.link.LinkReady("a".repeat(32), app.heyrobot.core.i18n.Phrase.plain("Sam"), LinkAskKind.FILE_SEND,
            app.heyrobot.core.i18n.Phrase.plain("Send"), file = app.heyrobot.core.link.FileSendReady(app.heyrobot.core.files.FileId.new(java.security.SecureRandom()), true, shown))
        org.junit.Assert.assertTrue(app.heyrobot.sys.FilesSettingsStore.update(ctx) { it.copy(on = false) })
        val off = try { PanelFileSend.send(ctx, ready) } finally { app.heyrobot.sys.FilesSettingsStore.update(ctx) { it.copy(on = true) } }
        assertEquals(ActionStatus.FAILED, off.status)
        assertEquals(LinkStrings.notYet().en(), off.detail)
        assertEquals(emptyList<Triple<Int, Int, String>>(), sends.toList())
    }

    /** LinkClient blocks until bound, and Robolectric connects on the main looper: run [f] on another thread and turn the looper. */
    private fun <T> offMain(f: () -> T): T {
        val ex = Executors.newSingleThreadExecutor()
        try {
            val fut = ex.submit(Callable(f))
            val main = shadowOf(Looper.getMainLooper())
            repeat(2_000) {
                try { return fut.get(10, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) { main.idle() }
            }
            throw AssertionError("run() didn't return within 20 seconds")
        } finally {
            ex.shutdownNow()
        }
    }
}
