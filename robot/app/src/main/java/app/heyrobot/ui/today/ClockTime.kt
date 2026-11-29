// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.today

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.heyrobot.core.TodayPage
import app.heyrobot.core.i18n.Lang
import java.time.ZoneId

// MAIN PROCESS. m09-1: a time on Today and the Calendar tab as the phone's clock writes it, 12- or 24-hour.

/** [TodayPage.time] with the phone's 24-hour setting (core has no Context to read it). */
@Composable
internal fun clockTime(ms: Long, zone: ZoneId, lang: Lang): String =
    TodayPage.time(ms, zone, lang, DateFormat.is24HourFormat(LocalContext.current))
