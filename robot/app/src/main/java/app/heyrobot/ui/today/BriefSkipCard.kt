// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.heyrobot.R
import app.heyrobot.core.BriefItem
import app.heyrobot.sys.BriefSkipFiles
import app.heyrobot.ui.settings.briefItemTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Idea 33: the one card after you skip a part of the brief in 4 of your last 5 (core BriefSkips). Yes leaves it out until
// Settings › Routines puts it back; no keeps it and the card stays away for that part a good while. Read each time the
// home page comes back; nothing changes until you answer.

/** The part the card asks about, read from brief_skips.json each time the page resumes; null: no card. */
@Composable
internal fun rememberBriefSkip(): MutableState<app.heyrobot.core.BriefOffer?> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val offer = remember { mutableStateOf<app.heyrobot.core.BriefOffer?>(null) }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { offer.value = withContext(Dispatchers.IO) { BriefSkipFiles.offer(ctx) } }
    }
    return offer
}

/** "Leave it out of the brief?" for [item]: Leave it out, or Keep it; [onDone] hides it at once. */
@Composable
internal fun BriefSkipCard(offer: app.heyrobot.core.BriefOffer, onDone: () -> Unit) {
    val item = offer.item
    if (item in app.heyrobot.core.BriefSkips.NEVER_LEFT_OUT) return // d01-1: never asked, even when handed one
    val ctx = LocalContext.current
    fun answer(leaveOut: Boolean) {
        onDone()
        BriefSkipFiles.answer(ctx, item, leaveOut)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.brief_skip_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.brief_skip_body, stringResource(briefItemTitle(item)), offer.skips, offer.of), style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { answer(true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.brief_skip_leave)) }
            TextButton(onClick = { answer(false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.brief_skip_keep)) }
        }
    }
}
