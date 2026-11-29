package app.heyrobot.sys

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle

/** Robot's copies to the clipboard. */
object Clips {
    /**
     * Puts [text] on the clipboard under [label]. [sensitive] true or false marks it so (true: Android hides its
     * preview); null leaves the mark off. Errors reach the caller, which keeps its own catch.
     */
    fun copy(ctx: Context, label: CharSequence, text: CharSequence, sensitive: Boolean? = null) {
        val clip = ClipData.newPlainText(label, text)
        if (sensitive != null) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, sensitive) }
        ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
    }
}
