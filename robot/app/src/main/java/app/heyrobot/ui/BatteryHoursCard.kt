// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.heyrobot.ui.theme.str
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.heyrobot.R
import app.heyrobot.core.BatteryHours
import app.heyrobot.sys.BatteryLog
import app.heyrobot.sys.Cmd
import app.heyrobot.sys.PhoneInfo
import app.heyrobot.sys.SettingsStore
import app.heyrobot.sys.WakePause
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Idea 28: one quiet card, once per discharge, when the battery is low off the charger and the wake word listens all day. */
@Composable
fun BatteryHoursCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // The discharge it is for and the level; null: no card.
    var due by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    LaunchedEffect(Unit) {
        due = withContext(Dispatchers.IO) {
            try {
                val s = SettingsStore.load(ctx)
                val b = PhoneInfo.battery(ctx)
                BatteryLog.record(ctx, b.percent, b.plugged)
                val h = BatteryLog.readings(ctx)
                val start = BatteryHours.dischargeStart(h)
                val wakeOn = s.wakeWord && !s.wakeOnlyWhileCharging && WakePause.level(ctx) == null
                if (start != null && BatteryHours.cardDue(h, wakeOn, b.percent, b.plugged, BatteryLog.cardShownFor(ctx)))
                    start to b.percent else null
            } catch (_: Exception) { null }
        }
    }
    val d = due ?: return
    // Either button answers the card for this discharge ("Not now" holds until the next one); the files off the main thread.
    val done = { pause: Boolean ->
        due = null
        scope.launch(Dispatchers.IO) {
            if (pause) { WakePause.set(ctx, d.second); Cmd.send(ctx, Cmd.SETTINGS) }
            BatteryLog.markCard(ctx, d.first)
        }
        Unit
    }
    SectionCard(stringResource(R.string.voice_battery_card_title)) {
        Text(stringResource(R.string.voice_battery_card_detail, d.second), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { done(true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.voice_battery_pause)) }
            TextButton(onClick = { done(false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.voice_battery_card_later)) }
        }
    }
}
