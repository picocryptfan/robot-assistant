// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.heyrobot.R
import app.heyrobot.core.BriefClock
import app.heyrobot.core.HomeTime
import app.heyrobot.core.i18n.Lang
import app.heyrobot.sys.HomeTimeStore
import app.heyrobot.ui.pref.ListPreference
import app.heyrobot.ui.pref.PreferenceItem
import app.heyrobot.ui.theme.LocalLangs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// MAIN PROCESS. feat-home-time (idea 30): away from your home time zone, one quiet card at the top of Home with the time
// there, in the phone's 12- or 24-hour form, and its day (a date line may lie between). No sound, no notification, nothing
// said. Hide keeps it gone on that zone's clock until the phone is back on home time (core HomeTime.hide). Settings › Display
// picks home.

/** The card, read each time Home comes back ([resumed]) and once a minute while it shows; nothing at home. */
@Composable
fun HomeTimeCard(resumed: Boolean) {
    val ctx = LocalContext.current
    val lang = LocalLangs.current.ui
    var home by remember { mutableStateOf<HomeTime?>(null) }
    var phone by remember { mutableStateOf(ZoneId.systemDefault()) }
    var now by remember { mutableStateOf(Instant.now()) }
    // review L6: the card's pick and the guess before it, for Undo until Home is left.
    var undo by remember { mutableStateOf<Pair<HomeTime, HomeTime>?>(null) }
    val saves = rememberCoroutineScope()
    LaunchedEffect(resumed) {
        if (!resumed) { undo = null; return@LaunchedEffect }
        var read: ZoneId? = null
        while (true) {
            // Android moves the process's default zone when the phone's changes (ACTION_TIMEZONE_CHANGED): the file is read
            // again then, and as Home comes back; the clock alone moves each minute.
            val p = ZoneId.systemDefault()
            if (p != read) { home = withContext(Dispatchers.IO) { HomeTimeStore.seen(ctx, p) }; phone = p; read = p }
            now = Instant.now()
            delay(60_000 - now.toEpochMilli() % 60_000)
        }
    }
    val h = home ?: return
    undo?.let { (pick, before) -> return MadeHome(pick.home.orEmpty(), lang) {
        home = before
        undo = null
        saves.launch(Dispatchers.IO) { HomeTimeStore.update(ctx) { it.undone(pick, before) } }
    } }
    val zone = h.zone() ?: return
    if (!h.card(phone, now)) return
    val there = HomeTime.at(now, zone)
    val time = android.text.format.DateFormat.getTimeFormat(ctx).apply { timeZone = TimeZone.getTimeZone(zone) }.format(Date.from(now))
    val day = if (lang == Lang.FR) BriefClock.dateFr(there.toLocalDate()) else BriefClock.dateEn(there.toLocalDate())
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.today_home_time_card_title, cityName(zone.id, locale(lang))), style = MaterialTheme.typography.labelLarge)
                Text(time, style = MaterialTheme.typography.headlineSmall)
                Text(day, style = MaterialTheme.typography.bodyMedium)
                // Home is only the zone Robot first saw: one tap makes the phone's zone home (core HomeTime.offer).
                if (h.offer(phone, now)) TextButton(onClick = {
                    undo = h.picked(phone) to h
                    home = h.picked(phone)
                    saves.launch(Dispatchers.IO) { HomeTimeStore.update(ctx) { it.picked(phone) } }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.today_home_time_make_home, cityName(phone.id, locale(lang)))) }
            }
            TextButton(onClick = {
                home = h.hide(phone)
                saves.launch(Dispatchers.IO) { HomeTimeStore.update(ctx) { it.hide(phone) } }
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.today_home_time_hide)) }
        }
    }
}

/** After "Make {city} home": says so, with an Undo that puts the guess back (review L6). */
@Composable
private fun MadeHome(id: String, lang: Lang, onUndo: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.today_home_time_made_home, cityName(id, locale(lang))), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.today_home_time_undo)) }
        }
    }
}

/** Settings › Display: home's zone, from a short list by city, or this phone's. */
@Composable
fun HomeTimeSetting() {
    val ctx = LocalContext.current
    val locale = locale(LocalLangs.current.ui)
    val phone = remember { ZoneId.systemDefault() }
    // review L5: the file is read on IO, as the card does; a pick made before it arrives is kept. Review L7: no home shows
    // until then (null), rather than the phone's zone for a frame.
    var home by remember { mutableStateOf<HomeTime?>(null) }
    LaunchedEffect(Unit) {
        val read = withContext(Dispatchers.IO) { HomeTimeStore.current(ctx) }.seen(phone)
        if (home == null) home = read
    }
    val saves = rememberCoroutineScope()
    val current = home?.let { it.home ?: phone.id }.orEmpty()
    fun pick(z: ZoneId) {
        home = (home ?: HomeTime()).picked(z)
        saves.launch(Dispatchers.IO) { HomeTimeStore.update(ctx) { it.picked(z) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(app.heyrobot.ui.theme.RobotTokens.groupGap)) {
        ListPreference(stringResource(R.string.today_home_time_zone), current, (HomeTime.CITIES + current).distinct(), label = { cityName(it, locale) },
            summary = if (home == null) "" else stringResource(R.string.today_home_time_zone_detail, cityName(current, locale))) { id -> HomeTime.zoneOf(id)?.let(::pick) }
        PreferenceItem(stringResource(R.string.today_home_time_use_phone), stringResource(R.string.today_home_time_use_phone_detail, cityName(phone.id, locale)),
            onClick = { pick(phone) })
    }
}

private fun locale(lang: Lang): Locale = if (lang == Lang.FR) Locale.CANADA_FRENCH else Locale.CANADA

/** The city in [lang] (for "what time is it at home" while home is a guess, review MF1). */
internal fun cityName(id: String, lang: Lang): String = cityName(id, locale(lang))

/** The city the phone's own time zone names give ("St. John's", « Montréal »), else one from the id. */
internal fun cityName(id: String, locale: Locale): String =
    (try { android.icu.text.TimeZoneNames.getInstance(locale).getExemplarLocationName(id) } catch (_: Throwable) { null })
        ?.takeIf { it.isNotBlank() } ?: HomeTime.city(id)
