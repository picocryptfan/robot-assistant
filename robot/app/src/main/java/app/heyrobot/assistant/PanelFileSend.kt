// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Context
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.Executed
import app.heyrobot.core.VoiceEvent
import app.heyrobot.core.VoiceLog
import app.heyrobot.core.files.IndexLoad
import app.heyrobot.core.files.PeerSent
import app.heyrobot.core.i18n.FilesStrings
import app.heyrobot.core.i18n.LinkStrings
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.link.FileSend
import app.heyrobot.core.link.LinkOutCode
import app.heyrobot.core.link.LinkReady
import app.heyrobot.lock.PhoneLockNow
import app.heyrobot.sys.Assistant
import app.heyrobot.sys.FileDeletes
import app.heyrobot.sys.FilesSettingsStore
import app.heyrobot.sys.RobotFiles
import app.heyrobot.ui.files.PhoneFilesPort

// VOICE PROCESS. files-1.5-link.md job 2 (review-files-voice-send answer 3): "send Sam the dinner receipt", the one place
// ask_robot reaches Robot Files. The file is found as travel mode shows it (RobotFiles.shown) and offered as the Files screen
// offers it (FilesToRobot): the stripped copy, never the original, only unlocked. PanelLinkAsk names no Robot Files code.

object PanelFileSend {
    sealed class Card {
        data class Refused(val why: Phrase) : Card()
        class Ready(val ready: LinkReady) : Card()
    }

    /** The card for sending what [what] names to [pairing] ([name]: whose Robot), or what Robot says instead. */
    fun prepare(ctx: Context, what: String, pairing: String, name: Phrase): Card {
        // review M3: never with Robot Files off.
        if (!FilesSettingsStore.current(ctx).on) return Card.Refused(LinkStrings.notYet())
        // review L1: never set up is "nothing found", locked is "unlock", anything else is "couldn't".
        val (load, idx) = RobotFiles.shownLoad(ctx)
        if (idx == null) return Card.Refused(when (load) {
            IndexLoad.Empty -> LinkStrings.fileSendNone("what" to what)
            IndexLoad.Locked -> FilesStrings.locked()
            else -> LinkStrings.fileOfferFailed()
        })
        val port = PhoneFilesPort(ctx)
        return when (val r = FileSend.plan(idx, what, FileDeletes.here.hidden(), port::type, pairing, name,
            panelOpen = PanelController.shown, locked = Assistant.locked(ctx) || PhoneLockNow.on(ctx))) {
            is FileSend.Planned.Refused -> Card.Refused(r.why)
            is FileSend.Planned.Ready -> Card.Ready(r.ready)
        }
    }

    /** Robot Files on: a file asked for by voice is filed there (PanelLinkAsk names no Robot Files code). */
    fun on(ctx: Context): Boolean = FilesSettingsStore.current(ctx).on

    /** The card's file offered (FilesToRobot), only as the card showed it (review M1): changed since, nothing goes. */
    fun send(ctx: Context, r: LinkReady): Executed {
        val f = r.file ?: return Executed(ActionStatus.FAILED, LinkStrings.fileOfferFailed())
        // review-fix-files-voice-send open 2: Robot Files turned off between the card and the yes, nothing goes.
        if (!FilesSettingsStore.current(ctx).on) return Executed(ActionStatus.FAILED, LinkStrings.notYet())
        val port = PhoneFilesPort(ctx)
        val sent = try {
            val e = RobotFiles.shown(ctx)?.entry(f.id) ?: return Executed(ActionStatus.FAILED, LinkStrings.fileOfferFailed())
            if (!FileSend.same(f, e, port.type(e), FileDeletes.here.hidden())) return Executed(ActionStatus.FAILED, LinkStrings.fileSendChanged())
            port.sendToRobot(e, r.pairing, allowOriginal = false, ask = null)
        } finally {
            port.endReader()
        }
        VoiceLog.add(VoiceEvent.LINK_OUT, (if (sent == PeerSent.OFFERED) LinkOutCode.FILE_SEND else LinkOutCode.FAILED).id, 0)
        return when (sent) {
            PeerSent.OFFERED -> Executed(ActionStatus.DONE, LinkStrings.fileOffered("name" to r.name))
            PeerSent.LOCKED -> Executed(ActionStatus.NEEDS_UNLOCK, FilesStrings.locked())
            PeerSent.TOO_BIG -> Executed(ActionStatus.FAILED, LinkStrings.fileTooBig())
            PeerSent.ASK_FIRST -> Executed(ActionStatus.FAILED, LinkStrings.fileSendFromFiles())
            PeerSent.NO_COPY, PeerSent.FAILED -> Executed(ActionStatus.FAILED, LinkStrings.fileOfferFailed())
        }
    }
}
