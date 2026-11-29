// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.core.calls

/**
 * fix-caller-name-contact-call: when a screened call is over. Android screens only numbers not in your contacts, so a
 * contact who calls within an unknown caller's notice minute gets no onScreenCall to clear that notice. The phone's audio
 * mode ([Modes], AudioManager, no permission) tells: it rings or holds a call ([phoneCall]), then goes back to normal.
 * The notice comes down then ([cancel]). Not seen: a contact's call waiting while the unknown call is still on (the mode
 * stays). fix-caller-name-silent-ring (review M2): the counter lives here too, under the one lock the mode listener (a
 * binder thread), onScreenCall and the search's post all take.
 */
class CallerCallEnd(private val modes: Modes, private val clock: () -> Long, private val cancel: () -> Unit) {
    /** The phone's audio mode. */
    interface Modes {
        fun now(): Int
        /** Calls [changed] with each new mode from now on; false when it can't. */
        fun listen(changed: (Int) -> Unit): Boolean
        fun stop()
    }

    /** Bumped by each incoming call and each screened call's end; a search posts only if neither came after its own. */
    private var calls = 0L
    private var call = 0L // the screened call watched, 0 for none
    private var rang = false
    private var listening = false
    private var at = 0L // when [call] was screened, by [clock]

    /**
     * An incoming call was screened: counts it, takes the last caller's notice down and watches this call until it's
     * over. [on] is Caller name's switch: off, nothing is watched or listened to (review L2). The number it returns is
     * the one [post] takes.
     */
    @Synchronized fun ring(on: Boolean): Long {
        val n = ++calls
        cancel()
        if (!on) { stop(); return n }
        if (!listening) listening = modes.listen(::changed)
        call = n
        at = clock()
        rang = phoneCall(modes.now()) // after the listener: a change from here on is seen (true: a call was on, this one waits)
        return n
    }

    /**
     * The audio mode changed: when the watched call is over, its notice comes down and its search, if running, can't post.
     * fix-caller-name-silent-ring-b (review M1): a ring first seen more than [RING_SEEN_MS] after screening is another
     * call's (a starred contact Do Not Disturb lets through, say, while this one rang silently): the same end.
     */
    @Synchronized fun changed(mode: Int) {
        when {
            call == 0L -> {}
            mode == RINGTONE && !rang && clock() - at > RING_SEEN_MS -> end()
            phoneCall(mode) -> rang = true
            !rang -> {} // its ring hasn't started yet
            else -> end()
        }
    }

    private fun end() { if (calls == call) { calls++; cancel() }; stop() }

    /**
     * Nothing watched: the listener goes too. fix-caller-name-silent-ring-b (review L3): a silent ring shows no end, so its
     * watch and listener stay until a later ring is heard ([RING_SEEN_MS]), the next screened call or one with Caller name
     * off. Harmless: nothing is kept, and the cancel then finds the notice gone or another call's.
     */
    private fun stop() {
        call = 0L
        rang = false
        if (listening) { modes.stop(); listening = false }
    }

    /** Call [n]'s search found something: [show] runs only if no call came and the call didn't end since. */
    @Synchronized fun post(n: Long, show: () -> Unit) { if (calls == n) show() }

    companion object {
        private const val RINGTONE = 1

        /**
         * Review M1: the watched call's own ring starts within this of screening (Telecom waits about 5 s for a screening
         * answer, and Robot gives its answer first). Cost: turning the ringer up during a silent ring drops the notice.
         */
        const val RING_SEEN_MS = 5_000L

        /** The notice's life when the ring is heard, so the mode moves and its end is seen: a minute, the fallback. */
        const val NOTICE_MS = 60_000L

        /**
         * Its life when the ring is silent (review H1): Telecom sets RINGTONE only for a ring it plays, so on vibrate,
         * silent or Do Not Disturb a declined or missed call shows no end, and nothing without a new permission does.
         * 30 s is the longest most networks let a call ring before they forward it on no reply, to voicemail (3GPP TS
         * 22.082's no-reply timer: 5 to 30 s, 20 by default; it limits forwarded rings, not every ring), so the notice
         * lasts most silent rings and no more than about one ring past them. Review L2, not covered: a line with no
         * voicemail or a longer no-reply timer keeps ringing after the notice ends, and a call Do Not Disturb lets through
         * is heard but still gets 30 s.
         */
        const val SILENT_RING_MS = 30_000L

        /**
         * How long the notice stays: [SILENT_RING_MS] unless the ringer is normal, the ring volume above 0, Do Not Disturb
         * off and a ringtone set (fix-caller-name-silent-ring-b, review L1: a ringtone set to None rings silently).
         */
        fun noticeMs(ringerNormal: Boolean, ringVolume: Int, filterAll: Boolean, ringtoneSet: Boolean): Long =
            if (ringerNormal && ringVolume > 0 && filterAll && ringtoneSet) NOTICE_MS else SILENT_RING_MS

        /**
         * AudioManager's mode is ringing or a phone call: RINGTONE 1, IN_CALL 2, CALL_SCREENING 4, CALL_REDIRECT 5, and
         * COMMUNICATION_REDIRECT 6, a call streamed to another device (review L1; API 33, under Robot's minSdk 34, as are
         * the others). Normal (0) and VoIP (IN_COMMUNICATION 3) aren't one.
         */
        fun phoneCall(mode: Int): Boolean = mode == 1 || mode == 2 || mode in 4..6
    }
}
