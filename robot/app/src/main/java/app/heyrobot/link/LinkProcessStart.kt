package app.heyrobot.link

import android.content.Context
import android.os.UserManager
import app.heyrobot.core.link.LinkRecords
import app.heyrobot.core.link.SpoolStore
import app.heyrobot.sys.LinkSettingsStore

/**
 * r2r-msg-2-d F2: :link's process start, the one thing of Robot to Robot's that RobotApp.onCreate names (ProcessIsolationTest).
 * In any other process it does nothing; in :link it gives the push receiver the encrypted state store while the node isn't open.
 */
object LinkProcessStart {
    fun start(process: String) {
        if (!process.endsWith(":link")) return // l10n: not text (a process name)
        SpoolStore.records = { ctx -> records(ctx) }
    }

    /** The state store's records; null when Robot to Robot is off, before the first unlock, or while the vault isn't ready. */
    private fun records(ctx: Context): LinkRecords? {
        if (ctx.getSystemService(UserManager::class.java)?.isUserUnlocked != true || !LinkSettingsStore.current(ctx).on) return null
        val v = LinkVault(LinkVault.dir(ctx.filesDir))
        if (v.state() != VaultState.Ready || !v.inboxReady()) return null
        return v.records
    }
}
