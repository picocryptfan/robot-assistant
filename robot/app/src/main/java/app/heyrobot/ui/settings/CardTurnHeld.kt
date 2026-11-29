// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.settings

import app.heyrobot.core.feedback.ReportCard
import app.heyrobot.core.feedback.ReportMark
import app.heyrobot.core.feedback.ReportTurn

/**
 * fix-bugcard-drop (Pixel 8 bc7): the turn the open bug card shows. The page keeps it in memory after a send, but never past
 * its 10 minutes: once stale, the card forgets it, with the screenshot, whether or not a report went. The card checks with
 * [stale] when its timer ends and again each time it starts or resumes, since the timer's clock stops while the phone sleeps.
 */
class CardTurnHeld {
    private var held: ReportTurn? = null

    /** The turn shown for [json] (null after a send) at [now]: its own while fresh, else the one held, only while fresh too. */
    fun show(json: String?, now: Long): ReportTurn? =
        (ReportTurn.fromJson(ReportCard.saved(json, now)) ?: held?.takeIf { it.fresh(now) }).also { held = it }

    /**
     * Whether [json] or the turn held has gone stale at [now]: the card then forgets both ([forget]) and the screenshot.
     * fix-feedback-voice-log-d 4: a turn kept with a mark (kept longer than 10 minutes) also ends when the mark ends now,
     * [mark] as it is now (Car mode's end moves it), and with no mark left or another one (fix-feedback-voice-log-e 3: a newer
     * mark never keeps it), 10 minutes after it was said.
     */
    fun stale(json: String?, now: Long, mark: ReportMark? = null): Boolean =
        (json != null && ReportTurn.fromJson(json)?.let { live(it, now, mark) } != true) || held?.let { live(it, now, mark) } == false

    private fun live(t: ReportTurn, now: Long, mark: ReportMark?): Boolean = ReportTurn.live(t.at, t.until, t.mark, now, mark)

    fun forget() { held = null }
}
