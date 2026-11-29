package app.heyrobot.sys

import android.content.Context

/** An app's name as the launcher shows it. */
object AppLabels {
    /** [pkg]'s label, or null when it can't be read (not installed, or hidden from Robot); each caller picks its fallback. */
    fun of(ctx: Context, pkg: String): String? = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { null }
}
