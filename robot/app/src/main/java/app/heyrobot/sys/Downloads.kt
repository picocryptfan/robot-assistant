// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.content.Context
import app.heyrobot.core.BrainModel
import app.heyrobot.core.MtBundle
import app.heyrobot.core.VoiceBundle
import app.heyrobot.core.wiki.WikiFiles

/**
 * What every store's downloads under way will still write (the download manager reserves no space), for each download's
 * and import's space check: Gemma, the voice models, the fast engine, the search model and Wikipedia, one sum (simplify-14
 * m08-4, m09-4: seven hand-built sums had drifted, none but Wikipedia's counted its downloads and none counted the search
 * model's, so two downloads together could overrun the free space). The caller leaves out its own: [model], [voice] or
 * [mt] the one it is about to fetch, [search] true for the search model's own check; Wikipedia passes the [wiki] it
 * loaded under its lock and counts its other sets' downloads.
 */
internal object Downloads {
    fun pending(ctx: Context, model: BrainModel? = null, voice: VoiceBundle? = null, mt: MtBundle? = null,
                search: Boolean = false, wiki: WikiFiles? = null): Long =
        ModelStore.pendingBytes(ctx, except = model) + VoiceModelStore.pendingBytes(ctx, except = voice) +
            MtModelStore.pendingBytes(ctx, except = mt) + (if (search) 0L else SearchModelStore.pendingBytes(ctx)) +
            (try { if (wiki != null) WikiStore.pendingBytes(ctx, wiki) else WikiStore.pendingBytes(ctx) } catch (_: Exception) { 0L })
}
