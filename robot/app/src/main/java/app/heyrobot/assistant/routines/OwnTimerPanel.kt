// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant.routines

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.Card
import app.heyrobot.core.OwnTimer
import app.heyrobot.core.OwnTimerPhrases
import app.heyrobot.core.OwnTimers
import app.heyrobot.core.RLog
import app.heyrobot.core.TimerCommand
import app.heyrobot.core.i18n.Arg
import app.heyrobot.core.i18n.Langs
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.core.i18n.TimerStrings
import app.heyrobot.core.i18n.ToolStrings
import app.heyrobot.core.i18n.UiStrings
import app.heyrobot.sys.AppPages
import app.heyrobot.sys.HandOffApps
import app.heyrobot.sys.OwnTimerAlarms
import app.heyrobot.sys.OwnTimerRing
import app.heyrobot.sys.OwnTimerStore
import app.heyrobot.sys.RobotTimers
import app.heyrobot.sys.RoutineFacts
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

// named-timers: Robot's own timers in the panel, before the routines' phrases and the model (PanelRoutines.route). Setting
// is taken only while the switch is on; asking, cancelling and stopping while any own timer is kept, so one set before the
// switch went off can still be stopped. Answers come from the list on disk, never the model.
object OwnTimerPanel {
    fun route(ctx: Context, q: String): TimerCommand? = try {
        val now = System.currentTimeMillis()
        val l = OwnTimerStore.load(ctx, now)
        val on = OwnTimerStore.on(ctx)
        if (!on && l.isEmpty()) null
        else OwnTimerPhrases.route(q, l.map { it.name }, OwnTimers.ringing(l, now).map { it.name })?.takeIf { on || it !is TimerCommand.Set }
    } catch (t: Throwable) {
        RLog.w("own_timer_route", t)
        null
    }

    /**
     * timers-default-143: the first timer while the switch is on and Robot can't ring yet (its notifications are off) asks
     * once, in the panel (PanelRoutines): allow them, or the clock app's timers. The panel never asks Android itself
     * (PanelController.openPermissions); exact alarms are USE_EXACT_ALARM, granted at install.
     */
    fun mustAsk(ctx: Context): Boolean = OwnTimerStore.on(ctx) && !OwnTimerStore.asked(ctx) && !OwnTimerStore.canRing(ctx)

    /**
     * The ask, on a card: Allow keeps the switch on, sets [c] in the clock app this once (Robot can't ring it yet) and opens
     * Robot's permission page (unlocked); the clock app's button turns the switch off and sets [c] there. Either way, one
     * timer, in the clock app, and never asked again.
     */
    // As PanelRoutines' own: the bubble's form, the voice's, and a button's (the menus' language).
    private fun Phrase.shown(l: Langs) = render(l)
    private fun Phrase.said(l: Langs) = RoutineRunner.said(this, l)
    private fun Phrase.button(l: Langs) = render(Langs(l.ui, l.ui, l.system, pseudo = l.pseudo))

    suspend fun firstTimer(ctx: Context, replyId: String, c: TimerCommand.Set, host: PanelRoutines.Host, l: Langs): Phrase {
        val id = UUID.randomUUID().toString()
        val title = TimerStrings.askTitle().shown(l)
        host.text(replyId, TimerStrings.ask().shown(l))
        host.say(TimerStrings.ask().said(l))
        val yes = host.ask(replyId, Card(id, null, title, ActionStatus.PENDING, null, confirm = UiStrings.allow().button(l), cancel = TimerStrings.askClock().button(l)))
        OwnTimerStore.answered(ctx, yes)
        host.show(replyId, Card(id, null, title, if (yes) ActionStatus.DONE else ActionStatus.DECLINED, null))
        val set = if (toClock(ctx, c) { host.launch(RoutineFacts.toChosenClock(ctx, it)) }) ToolStrings.timerSet("duration" to Arg.Seconds(c.seconds)) else ToolStrings.noClockTimers()
        if (!yes) return set
        if (!host.locked) host.launch(HandOffApps.robotPage(ctx, AppPages.PERMISSIONS))
        return Phrase.Join(listOf(TimerStrings.allowFirst(), set))
    }

    /** [c] in the clock app (its SET_TIMER, no screen), kept in Robot's list of the clock's timers; true when it opened. */
    fun toClock(ctx: Context, c: TimerCommand.Set, launch: (Intent) -> Boolean): Boolean {
        val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, c.seconds.toInt().coerceAtMost(86_400))
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true).apply { if (c.name.isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, c.name) }
        return launch(i).also { if (it) RobotTimers.set(ctx, c.seconds) }
    }

    /** The model's set_timer while the switch is on and Robot can ring: done or not, and what to say; null: the clock app's. */
    fun forTool(ctx: Context, seconds: Long, name: String = ""): Pair<Boolean, Phrase>? =
        if (!OwnTimerStore.on(ctx) || !OwnTimerStore.canRing(ctx)) null else set(ctx, name, seconds)

    private fun clock(ms: Long) = Arg.Clock(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().truncatedTo(ChronoUnit.MINUTES))
    private fun name(t: OwnTimer) = "name" to Arg.Plain(t.name)

    /** fix-143-tim-c: [t] ends at [at] (minutes past midnight), said on a 24-hour or a 12-hour clock. */
    private fun endsAt(t: OwnTimer, at: Int): Boolean {
        val e = Instant.ofEpochMilli(t.ends).atZone(ZoneId.systemDefault()).toLocalTime()
        return e.minute == at % 60 && (e.hour == at / 60 || (at / 60 <= 12 && e.hour % 12 == at / 60 % 12))
    }

    /** Whole seconds left; from 10 minutes up, whole minutes (rounded up), as core TimerAsk says it. */
    private fun left(t: OwnTimer, now: Long): Long = ((t.ends - now + 999) / 1000).coerceAtLeast(0).let { if (it >= 600) (it + 59) / 60 * 60 else it }

    private fun line(t: OwnTimer, now: Long, ringing: Boolean): Phrase = when {
        ringing -> if (t.name.isEmpty()) TimerStrings.ringingPlain() else TimerStrings.ringingNamed(name(t))
        t.name.isEmpty() -> TimerStrings.leftPlain("left" to Arg.Seconds(left(t, now)), "time" to clock(t.ends))
        else -> TimerStrings.leftNamed(name(t), "left" to Arg.Seconds(left(t, now)), "time" to clock(t.ends))
    }

    private fun set(ctx: Context, name: String, seconds: Long): Pair<Boolean, Phrase> {
        val now = System.currentTimeMillis()
        var added: OwnTimers.Added? = null
        OwnTimerStore.update(ctx, now) { l -> OwnTimers.add(l, name, seconds, now).also { added = it }.let { (it as? OwnTimers.Added.Ok)?.timers ?: l } }
        return when (val a = added) {
            is OwnTimers.Added.Ok -> {
                OwnTimerAlarms.arm(ctx, now)
                val t = a.timer
                true to (if (t.name.isEmpty()) TimerStrings.setPlain("duration" to Arg.Seconds(seconds), "time" to clock(t.ends))
                    else TimerStrings.setNamed(name(t), "duration" to Arg.Seconds(seconds), "time" to clock(t.ends)))
            }
            OwnTimers.Added.Full -> false to TimerStrings.full()
            OwnTimers.Added.TooLong -> false to TimerStrings.tooLong()
            null -> false to ToolStrings.somethingWrong()
        }
    }

    /** fix-143-tim: Robot's own timers that ring or run at [now], a line each as "how long is left" names them; null with none. */
    fun listed(ctx: Context, now: Long): Phrase? {
        val l = OwnTimerStore.load(ctx, now)
        val ringing = OwnTimers.ringing(l, now)
        val shown = ringing + OwnTimers.running(l, now)
        return if (shown.isEmpty()) null else Phrase.Join(shown.take(4).map { line(it, now, it in ringing) })
    }

    /** What Robot says to [c], having done it; [launch] opens the clock app (a timer Robot can't ring goes there). */
    fun answer(ctx: Context, c: TimerCommand, launch: (Intent) -> Boolean): Phrase {
        val now = System.currentTimeMillis()
        val l = OwnTimerStore.load(ctx, now)
        val ringing = OwnTimers.ringing(l, now)
        val shown = ringing + OwnTimers.running(l, now)
        fun lines(ts: List<OwnTimer>) = Phrase.Join(ts.take(4).map { line(it, now, it in ringing) })
        return when (c) {
            is TimerCommand.Set -> {
                if (!OwnTimerStore.canRing(ctx)) {
                    val ok = toClock(ctx, c, launch)
                    Phrase.Join(listOf(TimerStrings.cantRing(), if (ok) ToolStrings.timerSet("duration" to Arg.Seconds(c.seconds)) else ToolStrings.noClockTimers()))
                } else set(ctx, c.name, c.seconds).second
            }
            is TimerCommand.Left -> {
                val pick = if (c.name.isEmpty()) shown else OwnTimers.find(shown, c.name)
                when {
                    pick.isNotEmpty() -> lines(pick)
                    c.name.isEmpty() -> TimerStrings.none()
                    else -> TimerStrings.noneCalled("name" to Arg.Plain(c.name))
                }
            }
            is TimerCommand.Cancel -> {
                val which = { Phrase.Join(listOf(TimerStrings.which("count" to Arg.Count(shown.size.toLong())), lines(shown))) }
                // fix-143-tim-d (check-fix-143-tim-c High 7): "the first", "the last" in the order Robot read them (lines(shown));
                // "the one ending at 11:48" by its end; "the 10-minute one" by its length; "keep the roast" the one other.
                val order = shown.take(4)
                val pick = when {
                    c.name == TimerCommand.ALL -> shown
                    c.keep -> {
                        val kept = OwnTimers.find(shown, c.name).toSet()
                        val others = if (kept.isEmpty()) emptyList() else shown.filter { it !in kept }
                        when {
                            others.size == 1 -> others
                            shown.size > 1 -> return which()
                            shown.isEmpty() -> return TimerStrings.none()
                            else -> return lines(shown)
                        }
                    }
                    c.name.isNotEmpty() -> OwnTimers.find(shown, c.name)
                    c.nth != 0 -> listOfNotNull(if (c.nth < 0) order.lastOrNull() else order.getOrNull(c.nth - 1))
                    c.at >= 0 -> shown.filter { endsAt(it, c.at) }
                    c.seconds > 0 -> shown.filter { it.seconds == c.seconds }.takeIf { it.size <= 1 || shown.size <= 1 } ?: return which()
                    shown.size > 1 -> return which()
                    else -> shown
                }
                if (pick.isEmpty() && (c.nth != 0 || c.at >= 0 || c.seconds > 0) && shown.size > 1) return which()
                if (pick.isEmpty()) return if (c.name.isEmpty() || c.name == TimerCommand.ALL) TimerStrings.none() else TimerStrings.noneCalled("name" to Arg.Plain(c.name))
                OwnTimerRing.cancel(ctx, pick.map { it.id }.toSet())
                when {
                    pick.size > 1 -> TimerStrings.cancelledAll()
                    pick[0].name.isEmpty() -> TimerStrings.cancelledPlain()
                    else -> TimerStrings.cancelledNamed(name(pick[0]))
                }
            }
            is TimerCommand.Stop -> {
                val pick = (if (c.name.isEmpty()) ringing else OwnTimers.find(ringing, c.name)).ifEmpty { ringing }
                if (pick.isEmpty()) return TimerStrings.none()
                OwnTimerRing.stop(ctx, pick.map { it.id }.toSet())
                TimerStrings.stopped()
            }
        }
    }
}
