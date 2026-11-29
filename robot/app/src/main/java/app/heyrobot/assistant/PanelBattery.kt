// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.assistant

import android.content.Context
import app.heyrobot.core.BatteryHours
import app.heyrobot.core.i18n.Phrase
import app.heyrobot.sys.BatteryLog
import app.heyrobot.sys.PhoneInfo
import app.heyrobot.sys.WakePause

// Idea 28: "How long will my battery last?" without the model (core BatteryHours), from Robot's own level record.
object PanelBattery {
    /** The answer; low with the wake word on, it points to Home's card (pause until the next charge) unless that was answered this discharge. */
    fun answer(ctx: Context): Phrase {
        val b = PhoneInfo.battery(ctx)
        BatteryLog.record(ctx, b.percent, b.plugged)
        val h = BatteryLog.readings(ctx)
        val s = VoiceHub.settings
        val offer = BatteryHours.cardDue(h, s.wakeWord && !s.wakeOnlyWhileCharging && WakePause.level(ctx) == null, b.percent, b.plugged, BatteryLog.cardShownFor(ctx))
        val e = BatteryHours.estimate(h, b.percent, b.plugged, b.full && b.plugged, b.minutesToFull, System.currentTimeMillis(), filling = b.charging)
        return BatteryHours.answer(e, b.percent, offer)
    }
}
