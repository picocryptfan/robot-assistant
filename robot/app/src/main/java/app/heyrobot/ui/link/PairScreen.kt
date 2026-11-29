// SPDX-License-Identifier: GPL-3.0-only
@file:OptIn(ExperimentalLayoutApi::class)

package app.heyrobot.ui.link

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import app.heyrobot.sys.PairHoldService
import app.heyrobot.R
import app.heyrobot.core.QrCode
import app.heyrobot.core.link.CodeState
import app.heyrobot.core.link.LinkIpcProtocol
import app.heyrobot.core.link.LinkMode
import app.heyrobot.core.link.LinkNames
import app.heyrobot.core.link.MakeCodeResult
import app.heyrobot.core.link.PairCodeForm
import app.heyrobot.core.link.PairingPhase
import app.heyrobot.core.link.PairWalk
import app.heyrobot.core.link.PairingView
import app.heyrobot.core.link.UseCodeResult
import app.heyrobot.core.link.requests.RequestType
import app.heyrobot.core.link.Verified
import app.heyrobot.core.parse.ParseLimits
import app.heyrobot.sys.Clips
import app.heyrobot.sys.MadeCodeReply
import app.heyrobot.sys.ScanFiles
import app.heyrobot.ui.AppActions
import app.heyrobot.ui.Page
import app.heyrobot.ui.common.RIcons
import app.heyrobot.ui.common.SecureWindow
import app.heyrobot.ui.pref.FooterPreference
import app.heyrobot.ui.pref.IntroPreference
import app.heyrobot.ui.pref.PreferenceItem
import app.heyrobot.ui.pref.PreferenceScreen
import app.heyrobot.ui.pref.RadioPreference
import app.heyrobot.ui.pref.preferenceGroup
import app.heyrobot.ui.settings.drawQr
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// MAIN PROCESS. 1.5, pairing (robot-to-robot-plan.md §2.3, §6.2; job L5), one screen in steps:
//   1. The mode: Anonymous or Private, one line each; the pairing uses the stricter of the two people's.
//   2. Meet in person: your code large as a QR code, and "Take a photo of their code" (the system camera, as Files' scan,
//      no camera permission; the photo is read by :files, kept in RAM only and deleted at once). Whichever Robot's key sorts
//      first sends the hello, so either order of photos makes one pairing, Verified in person on both phones.
//      Or At a distance: "Share code" (Android's share sheet: works once, for 24 hours, with Cancel), or "I have a code".
//   3. Who is this: from your People or someone you add. The name their Robot sent is only shown as what it says.
//   4. At a distance, the safety number: "They match", or "Compare later".
//   5. A preset, then the permissions page.
// The in-person code is cancelled when you leave its step; a shared code stays open until it is used, cancelled (here, or
// in Settings › Robot to Robot) or 24 hours pass.

private enum class Step { MODE, IN_PERSON, DISTANCE, SHARING, PASTE, WAITING, WHO, SAFETY, PRESET, DONE, ENDED }

/** r2r-pair-walkthrough: the walk Finish pairing opens (People's row, the person page); else the Pair page resumes the newest. */
internal object PairResume { @Volatile var pairing: String? = null }

/** F4: the page's step for a stored one. */
private fun stepOf(stored: String): Step = when (stored) {
    PairWalk.HELLO -> Step.WAITING
    PairWalk.WHO -> Step.WHO
    PairWalk.COMPARE -> Step.SAFETY
    PairWalk.PERMS -> Step.PRESET
    PairWalk.ENDED -> Step.ENDED
    else -> Step.DONE
}

/** F4: the stored step for the page's, or null for the steps before a pairing. */
private fun storedOf(step: Step): String? = when (step) {
    Step.WAITING -> PairWalk.HELLO
    Step.WHO -> PairWalk.WHO
    Step.SAFETY -> PairWalk.COMPARE
    Step.PRESET -> PairWalk.PERMS
    Step.DONE -> PairWalk.DONE
    else -> null
}

/** F4: the shown code outlives a recreated page (its id and text; a code that shows is always OK). */
private val CodeSaver = androidx.compose.runtime.saveable.Saver<MutableState<MadeCodeReply?>, ArrayList<String?>>(
    save = { s -> s.value?.let { arrayListOf(it.id, it.text) } },
    restore = { l -> mutableStateOf(MadeCodeReply(MakeCodeResult.OK, l[0], l[1])) },
)

@Composable
fun PairScreen(port: LinkPort, a: AppActions, snackbar: SnackbarHostState, onBack: () -> Unit, pollMs: Long = PAIR_POLL_MS) {
    SecureWindow()
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableStateOf(Step.MODE) }
    var modeCode by rememberSaveable { mutableStateOf(LinkMode.PRIVATE.code) }
    val mode = LinkMode.of(modeCode) ?: LinkMode.PRIVATE
    var pairing by rememberSaveable { mutableStateOf<String?>(null) }
    /** You made the code they used (the "who is this" words differ). */
    var maker by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable(saver = CodeSaver) { mutableStateOf<MadeCodeReply?>(null) }
    var making by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    /** In person: what the photo did (null: none taken yet). */
    var photo by remember { mutableStateOf<UseCodeResult?>(null) }
    var line by remember { mutableStateOf<String?>(null) }
    var view by remember { mutableStateOf<PairingView?>(null) }
    var pasted by rememberSaveable { mutableStateOf("") }
    /** The name step 4 says: your People name for them once picked, else what their Robot says. */
    var whoName by rememberSaveable { mutableStateOf<String?>(null) }
    /** The page resumed the newest open walk on its own (not Finish pairing's): it offers to pair someone else instead. */
    var resumed by rememberSaveable { mutableStateOf(false) }

    /** F148: your code ran out of tries: nothing is coming, so the page says so and offers a new one ([tries] makes it). */
    var spent by remember { mutableStateOf(false) }
    var tries by remember { mutableStateOf(0) }
    /** r2r-pair-walkthrough: your code expired unused (S19, with S20 to make a new one). */
    var expired by rememberSaveable { mutableStateOf(false) }
    var inPerson by rememberSaveable { mutableStateOf(false) }
    /** F6: this phone's own They match on this walk (S9); else S10. */
    var matched by rememberSaveable { mutableStateOf(false) }
    /** The walk ended on this phone's no match (S12) or the other's (S13). */
    var endedHere by rememberSaveable { mutableStateOf(false) }
    /** The stored walk, read while a step waits on the other phone. */
    var walk by remember { mutableStateOf<PairWalk?>(null) }
    // F2: polls run only while the page is started (a stopped page's synchronous calls reach a frozen :link).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val started = lifecycle.currentStateFlow.collectAsState().value.isAtLeast(Lifecycle.State.STARTED)

    fun say(id: Int) = a.say(ctx.getString(id))

    // F118: the code you copied leaves the clipboard once it's used, cancelled or expired, and when you leave this screen. Android
    // lets Robot read the clipboard only with the window focused, so one spent while you were elsewhere goes when you come back.
    var copied by remember { mutableStateOf<String?>(null) }
    var codeClosed by remember { mutableStateOf(false) }
    val focused = LocalWindowInfo.current.isWindowFocused
    val clipSpent = PairClip.spent(copied, code?.text, codeClosed)
    LaunchedEffect(clipSpent, focused) {
        if (clipSpent && focused) {
            copied?.let { clearCopied(ctx, it) }
            copied = null
        }
    }
    DisposableEffect(Unit) { onDispose { copied?.let { clearCopied(app, it) } } }

    fun cancelShown(then: () -> Unit) {
        val c = code
        code = null
        if (c?.id == null) return then()
        scope.launch {
            withContext(Dispatchers.IO) { port.cancelCode(c.id) }
            then()
        }
    }

    fun leave() = if (step == Step.IN_PERSON) cancelShown(onBack) else onBack()
    BackHandler(enabled = step == Step.IN_PERSON) { leave() }

    fun afterPaired(id: String) {
        pairing = id
        val shown = code
        // In person, your own code is no longer needed once the pairing is made either way.
        if (step == Step.IN_PERSON && shown?.id != null) scope.launch { withContext(Dispatchers.IO) { port.cancelCode(shown.id) } }
        code = null
        step = Step.WHO
    }

    // F4: a walk not finished resumes at its stored step (Finish pairing's, else the newest), so a restart loses nothing.
    LaunchedEffect(Unit) {
        if (step != Step.MODE || pairing != null) return@LaunchedEffect
        val asked = PairResume.pairing.also { PairResume.pairing = null }
        val walks = withContext(Dispatchers.IO) { port.walks() }
        val (id, w) = (asked?.let { k -> walks[k]?.let { k to it } } ?: walks.entries.filter { it.value.open && it.value.step != PairWalk.CODE }
            .maxByOrNull { it.value.started }?.toPair()) ?: return@LaunchedEffect
        if (!w.open || w.step == PairWalk.CODE) return@LaunchedEffect
        pairing = id
        resumed = asked == null
        maker = w.role == PairWalk.C
        matched = w.mine == PairWalk.MATCH
        step = stepOf(w.step)
    }
    // F4: each step is stored (and told the other phone) as it shows.
    LaunchedEffect(step, pairing) {
        val id = pairing ?: return@LaunchedEffect
        val s = storedOf(step) ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { port.setWalk(id, s) }
    }
    // F3: from a code showing or a hello going until the next step shows, the hold keeps :link awake (3 minutes at most).
    val holdCode = code?.id?.takeIf { step == Step.SHARING || step == Step.IN_PERSON }
    val holdPairing = pairing?.takeIf { step == Step.WAITING }
    LaunchedEffect(holdCode, holdPairing) {
        if (holdCode != null || holdPairing != null) PairHoldService.start(app, holdCode, holdPairing) else PairHoldService.stop(app)
    }
    // S5, S6 only with no walk page showing; the page that shows Who is this takes the notice away.
    DisposableEffect(started) {
        PairHoldService.pageShown = started
        onDispose { PairHoldService.pageShown = false }
    }
    LaunchedEffect(step) { if (step == Step.WHO) PairHoldService.seen(app) }
    /** S2: a push app is chosen (null until known: never assumed). */
    var pushed by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(step) { if (step == Step.SHARING) pushed = withContext(Dispatchers.IO) { port.pushApps() }?.chosen != null }
    // F5: while a step shows, what the other phone did (its step and compare answer); their no match ends it here too.
    LaunchedEffect(step, pairing, started) {
        val id = pairing ?: return@LaunchedEffect
        while (started && (step == Step.SAFETY || step == Step.PRESET || step == Step.DONE)) {
            val w = withContext(Dispatchers.IO) { port.walk(id) }
            walk = w
            if (w?.theirAnswer == PairWalk.NO_MATCH || w?.theirStep == PairWalk.ENDED) {
                withContext(Dispatchers.IO) { port.setWalk(id, PairWalk.ENDED); port.unpair(id) }
                endedHere = false
                step = Step.ENDED
                return@LaunchedEffect
            }
            delay(pollMs)
        }
    }
    // A walk resumed past Who is this reads its pairing (and the name you gave them) until :link answers.
    LaunchedEffect(pairing, started, step) {
        val id = pairing ?: return@LaunchedEffect
        if (step == Step.WHO || step == Step.WAITING) return@LaunchedEffect
        while (started && view?.id != id) {
            val found = withContext(Dispatchers.IO) { port.pairings() }?.firstOrNull { it.id == id }
            if (found == null) { delay(pollMs); continue }
            if (whoName == null) whoName = withContext(Dispatchers.IO) { port.people() }.firstOrNull { it.id == found.person }?.name ?: LinkNames.claim(found.claimed).ifEmpty { null }
            view = found
        }
    }
    val theirDone = walk?.theirStep == PairWalk.DONE
    /** Their Robot listed its caps without pair.step (1.4.3 or older): it never says its steps, so S7, S14 and S17 give way after the 2 minutes. */
    val older = view?.caps?.let { it.isNotEmpty() && RequestType.PAIR_STEP !in it } == true
    /** S17: the other phone silent for 2 minutes at a step that waits on it. */
    var silent by remember { mutableStateOf(false) }
    val waitingOnThem = (step == Step.DONE && !theirDone) || (step == Step.SAFETY && matched && walk?.theirAnswer == null)
    LaunchedEffect(waitingOnThem) {
        silent = false
        if (waitingOnThem) { delay(SILENT_MS); silent = true }
    }

    // Making a code for the step that shows one.
    LaunchedEffect(step, tries) {
        if (step != Step.IN_PERSON && step != Step.SHARING) return@LaunchedEffect
        if (code != null) return@LaunchedEffect
        making = true
        val made = withContext(Dispatchers.IO) { port.makeCode(mode, step == Step.IN_PERSON) }
        making = false
        if (made?.result == MakeCodeResult.OK) code = made
        else {
            say(when (made?.result) {
                MakeCodeResult.NO_NETWORK -> R.string.link_no_network
                MakeCodeResult.TOO_MANY -> R.string.link_too_many_codes
                MakeCodeResult.NO_ROUTE -> R.string.link_no_route
                MakeCodeResult.LIMIT -> R.string.link_limit
                null -> R.string.link_unavailable
                else -> R.string.link_failed
            })
            step = Step.MODE
        }
    }
    // Watching: your code (used by their hello, or refused as a mismatch), and the pairing until it is answered and verified.
    LaunchedEffect(step, code, pairing, started) {
        while (started && (step == Step.IN_PERSON || step == Step.SHARING || step == Step.WAITING)) {
            val c = code
            val (state, used) = if (c?.id != null) withContext(Dispatchers.IO) { port.codeState(c.id) } ?: (null to null) else (null to null)
            codeClosed = state == CodeState.CLOSED
            if (state == CodeState.CLOSED && step == Step.SHARING && c?.id != null) {
                when (withContext(Dispatchers.IO) { port.codeEnd(c.id) }) {
                    PairWalk.EXPIRED -> { expired = true; code = null; return@LaunchedEffect }
                    PairWalk.CANCELLED -> { say(R.string.link_code_cancelled); code = null; step = Step.MODE; return@LaunchedEffect }
                }
            }
            if (state == CodeState.MISMATCH) { line = ctx.getString(R.string.link_mismatch); code = null; spent = true; return@LaunchedEffect }
            // L5-fix: their hello waits on your Robot for your photo of their code.
            if (state == CodeState.HELD && photo == null) line = ctx.getString(R.string.link_their_hello_first)
            if (state == CodeState.USED && used != null) {
                if (step == Step.SHARING) { maker = true; afterPaired(used); return@LaunchedEffect }
                if (pairing == null) { pairing = used; maker = true }
            }
            val id = pairing
            if (id != null) {
                val v = withContext(Dispatchers.IO) { port.pairings() }?.firstOrNull { it.id == id }
                view = v
                if (v == null && step == Step.WAITING) { line = ctx.getString(R.string.link_failed); return@LaunchedEffect }
                if (v?.phase == PairingPhase.ACTIVE) {
                    if (step == Step.WAITING) { afterPaired(id); return@LaunchedEffect }
                    if (step == Step.IN_PERSON && v.verified != Verified.NO) { say(R.string.link_verified_done); afterPaired(id); return@LaunchedEffect }
                }
            }
            delay(pollMs)
        }
    }

    // In person: the system camera writes into cache/scan (Files' ScanProvider); read into RAM, deleted at once, read by :files.
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = ScanFiles.photo(app)
        val bytes = if (ok && f.isFile && f.length() in 1L..ParseLimits.MAX_INPUT.toLong()) try { f.readBytes() } catch (_: Exception) { null } else null
        ScanFiles.clear(app)
        if (bytes == null) return@rememberLauncherForActivityResult
        reading = true
        scope.launch {
            val text = withContext(Dispatchers.IO) { port.readQr(bytes) }
            if (text == null) { reading = false; return@launch say(R.string.link_no_code_in_photo) }
            val used = withContext(Dispatchers.IO) { port.useCode(text, PairCodeForm.SCANNED, mode) }
            reading = false
            when (used?.result) {
                UseCodeResult.SENT -> { photo = used.result; pairing = used.pairing; maker = false; line = ctx.getString(R.string.link_saying_hello) }
                UseCodeResult.WAITING -> { photo = used.result; line = ctx.getString(R.string.link_waiting_for_them) }
                UseCodeResult.VERIFIED -> { photo = used.result; say(R.string.link_verified_done); afterPaired(used.pairing!!) }
                else -> say(useProblem(used?.result))
            }
        }
    }

    fun paste() {
        val text = pasted
        scope.launch {
            val used = withContext(Dispatchers.IO) { port.useCode(text, PairCodeForm.PASTED, mode) }
            when (used?.result) {
                UseCodeResult.SENT -> { pairing = used.pairing; maker = false; step = Step.WAITING }
                UseCodeResult.ALREADY, UseCodeResult.VERIFIED -> {
                    say(R.string.link_already)
                    onBack()
                    a.openPage(Page.Settings(LinkRoutes.pairing(used.pairing!!)))
                }
                else -> say(useProblem(used?.result))
            }
        }
    }

    @Composable
    fun Spent() {
        line?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        Button(onClick = { spent = false; line = null; photo = null; pairing = null; view = null; tries++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_try_again)) }
    }

    val total = if (inPerson) 5 else 6
    val number = when (step) {
        Step.MODE, Step.DISTANCE -> 1
        Step.IN_PERSON, Step.SHARING, Step.PASTE, Step.WAITING -> 2
        Step.WHO -> 3
        Step.SAFETY -> 4
        Step.PRESET -> if (inPerson) 4 else 5
        Step.DONE, Step.ENDED -> total
    }
    val stepOf = stringResource(R.string.link_walk_step, number, total)
    PreferenceScreen(stringResource(R.string.link_pair_title), ::leave, snackbar = snackbar) {
        if (step != Step.MODE) item(key = "step-of") { Text(stepOf, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        when (step) {
            Step.MODE -> {
                item(key = "q") { IntroPreference(stringResource(R.string.link_mode_question)) }
                preferenceGroup(null, "mode") {
                    for (m in listOf(LinkMode.ANONYMOUS, LinkMode.PRIVATE)) RadioPreference(modeName(m), modeDetail(m), selected = mode == m, onClick = { modeCode = m.code })
                }
                preferenceGroup(null, "how") {
                    PreferenceItem(stringResource(R.string.link_meet), stringResource(R.string.link_meet_detail), RIcons.Camera, onClick = { line = null; photo = null; inPerson = true; step = Step.IN_PERSON })
                    PreferenceItem(stringResource(R.string.link_distance), stringResource(R.string.link_distance_detail), RIcons.Share, onClick = { line = null; inPerson = false; step = Step.DISTANCE })
                }
            }
            Step.IN_PERSON -> item(key = "in-person") {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val c = code
                    val qr = remember(c?.text) { c?.text?.let { QrCode.encode(it) } }
                    if (spent) { Spent(); return@Column }
                    if (making || qr == null) {
                        Text(stringResource(R.string.link_making_code), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.link_making_code_detail), style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        Text(stringResource(R.string.link_your_code), style = MaterialTheme.typography.titleMedium)
                        val description = stringResource(R.string.link_qr_description)
                        Box(Modifier.size(280.dp)) {
                            Canvas(Modifier.size(280.dp).semantics { contentDescription = description; role = Role.Image }) { drawQr(qr) }
                        }
                        Text(stringResource(R.string.link_show_code), style = MaterialTheme.typography.bodyMedium)
                    }
                    line?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                    if (reading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Button(onClick = {
                        try {
                            ScanFiles.clear(app)
                            camera.launch(FileProvider.getUriForFile(app, ScanFiles.AUTHORITY, ScanFiles.photo(app)))
                        } catch (_: ActivityNotFoundException) { say(R.string.link_no_camera) }
                    }, enabled = !reading && photo != UseCodeResult.SENT, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_take_photo)) }
                }
            }
            Step.DISTANCE -> preferenceGroup(null, "distance") {
                PreferenceItem(stringResource(R.string.link_share_code), stringResource(R.string.link_code_works), RIcons.Share, onClick = { step = Step.SHARING })
                PreferenceItem(stringResource(R.string.link_have_code), stringResource(R.string.link_paste_help), RIcons.Copy, onClick = { step = Step.PASTE })
            }
            Step.SHARING -> item(key = "sharing") {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val c = code
                    if (expired) {
                        Text(stringResource(R.string.link_walk_expired), style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { expired = false; tries++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_walk_new_code)) }
                        return@Column
                    }
                    if (spent) { Spent(); return@Column }
                    if (making || c?.text == null) {
                        Text(stringResource(R.string.link_making_code), style = MaterialTheme.typography.titleMedium)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        return@Column
                    }
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        SelectionContainer { Text(c.text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp)) }
                    }
                    Text(stringResource(R.string.link_code_works), style = MaterialTheme.typography.titleSmall)
                    val shareTitle = stringResource(R.string.link_share_chooser)
                    val shareText = stringResource(R.string.link_share_text, c.text)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText) // l10n: not text (a MIME type)
                            try { ctx.startActivity(Intent.createChooser(send, shareTitle)) } catch (_: ActivityNotFoundException) {}
                        }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_share_code)) }
                        OutlinedButton(onClick = { copySensitive(ctx, c.text); copied = c.text; say(R.string.link_copied) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_copy)) }
                    }
                    Text(stringResource(if (pushed == true) R.string.link_waiting_code_used else R.string.link_walk_keep_open), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) Text(stringResource(R.string.link_walk_allow_notices), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { cancelShown { say(R.string.link_code_cancelled); step = Step.MODE } }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.link_cancel_code))
                    }
                }
            }
            Step.PASTE -> item(key = "paste") {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(pasted, { pasted = it.take(LinkIpcProtocol.MAX_CODE_TEXT) }, label = { Text(stringResource(R.string.link_paste_label)) },
                        supportingText = { Text(stringResource(R.string.link_paste_help)) }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    Button(onClick = ::paste, enabled = pasted.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_pair_button)) }
                }
            }
            Step.WAITING -> item(key = "waiting") {
                // One polite live stop: the line's change to its result is heard once. The bar is hidden from TalkBack, as the line
                // says it: Material gives it a merged node of its own (progressSemantics), so it would be a stop with no words.
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(line ?: stringResource(R.string.link_waiting_answer), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.link_waiting_answer_detail), style = MaterialTheme.typography.bodyMedium)
                    if (line == null) LinearProgressIndicator(Modifier.fillMaxWidth().semantics { hideFromAccessibility() })
                }
            }
            Step.WHO -> item(key = "who") {
                val v = view
                val id = pairing
                // Read until :link answers (a client still reconnecting reads nothing), while the page is started.
                LaunchedEffect(id, started) {
                    while (started && id != null && view?.id != id) {
                        val found = withContext(Dispatchers.IO) { port.pairings() }?.firstOrNull { it.id == id }
                        if (found != null) view = found else delay(pollMs)
                    }
                }
                if (v != null && id != null) WhoIsThis(port, v, maker) { person ->
                    whoName = person?.name ?: LinkNames.claim(v.claimed).ifEmpty { null }
                    scope.launch {
                        if (person != null && !withContext(Dispatchers.IO) { port.setPerson(id, person.id) }) say(R.string.link_not_saved)
                        step = if (v.verified == Verified.NO) Step.SAFETY else Step.PRESET
                    }
                }
            }
            Step.SAFETY -> item(key = "safety") {
                val v = view
                val name = whoName ?: stringResource(R.string.link_someone)
                // F6: Verified is this phone's own They match, shown as a state (S9, else S10), never a snackbar.
                if (v != null) Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(if (matched) R.string.link_walk_verified_here else R.string.link_walk_not_verified), style = MaterialTheme.typography.titleMedium)
                    when (walk?.theirAnswer) {
                        PairWalk.MATCH -> Text(stringResource(R.string.link_walk_their_match, name), style = MaterialTheme.typography.bodyMedium)
                        null -> if (!(older && silent)) Text(stringResource(R.string.link_walk_their_compare, name), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (silent) Text(stringResource(if (older) R.string.link_walk_older else R.string.link_walk_silent, name), style = MaterialTheme.typography.bodyMedium)
                    if (matched) Button(onClick = { step = Step.PRESET }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_walk_next)) }
                    else SafetyNumberBlock(port, v, name, stringResource(R.string.link_they_match), stringResource(R.string.link_compare_later), stringResource(R.string.link_walk_no_match),
                        armMs = ARM_MS, onNoMatch = {
                            // Fail closed: the pairing ends here at once, and the other phone is told.
                            scope.launch {
                                // S12 only once :link ended it: an unpair it didn't take (restarting, the gate's 2 s missed) says so, and Compare stays.
                                if (!withContext(Dispatchers.IO) { port.setWalk(v.id, PairWalk.ENDED, PairWalk.NO_MATCH); port.unpair(v.id) }) return@launch say(R.string.link_not_saved)
                                endedHere = true
                                step = Step.ENDED
                            }
                        }) { match ->
                        scope.launch {
                            if (!match) { withContext(Dispatchers.IO) { port.setWalk(v.id, PairWalk.COMPARE, PairWalk.LATER) }; step = Step.PRESET; return@launch }
                            if (!withContext(Dispatchers.IO) { port.verify(v.id) }) return@launch say(R.string.link_not_saved)
                            withContext(Dispatchers.IO) { port.setWalk(v.id, PairWalk.COMPARE, PairWalk.MATCH) }
                            matched = true
                        }
                    }
                }
            }
            Step.PRESET -> {
                item(key = "preset-intro") { IntroPreference(stringResource(R.string.link_preset_title)) }
                preferenceGroup(null, "preset") {
                    PresetRows(null) { p ->
                        val id = pairing ?: return@PresetRows
                        scope.launch {
                            if (!withContext(Dispatchers.IO) { port.setPreset(id, p) }) return@launch say(R.string.link_not_saved)
                            step = Step.DONE
                        }
                    }
                }
                item(key = "preset-note") { FooterPreference(stringResource(R.string.link_preset_note)) }
            }
            Step.DONE -> item(key = "done") {
                val id = pairing
                val name = whoName ?: stringResource(R.string.link_someone)
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val verified = matched || (view?.verified ?: Verified.NO) != Verified.NO
                    Text(stringResource(if (verified) R.string.link_walk_paired_verified else R.string.link_walk_paired_unverified, name), style = MaterialTheme.typography.titleMedium)
                    if (!theirDone && !(older && silent)) Text(stringResource(R.string.link_walk_their_finish, name), style = MaterialTheme.typography.bodyMedium)
                    if (silent) Text(stringResource(if (older) R.string.link_walk_older else R.string.link_walk_silent, name), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { if (id != null) a.replacePage(Page.Settings(LinkRoutes.pairing(id))) else onBack() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_done)) }
                }
            }
            Step.ENDED -> item(key = "ended") {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (endedHere) stringResource(R.string.link_walk_ended_here) else stringResource(R.string.link_walk_ended_there, whoName ?: stringResource(R.string.link_someone)),
                        style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_done)) }
                }
            }
        }
        // Item 5: back to the mode list from a walk Pair resumed on its own; that walk stays open (People's Finish pairing).
        if (resumed && step in RESUMED_STEPS) item(key = "someone-else") {
            TextButton(onClick = { resumed = false; pairing = null; view = null; walk = null; whoName = null; matched = false; maker = false; step = Step.MODE },
                modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.link_walk_someone_else)) }
        }
    }
}

/** The steps of a resumed walk that may leave it for the mode list. */
private val RESUMED_STEPS = setOf(Step.WAITING, Step.WHO, Step.SAFETY, Step.PRESET)

/** What a code you scanned or pasted did, when it didn't pair. */
private fun useProblem(r: UseCodeResult?): Int = when (r) {
    UseCodeResult.EXPIRED -> R.string.link_code_expired
    UseCodeResult.NEWER -> R.string.link_code_newer
    UseCodeResult.BAD -> R.string.link_code_bad
    UseCodeResult.OWN -> R.string.link_code_own
    UseCodeResult.NO_NETWORK -> R.string.link_no_network
    UseCodeResult.BLOCKED -> R.string.link_code_blocked
    UseCodeResult.LIMIT -> R.string.link_limit
    UseCodeResult.NO_ROUTE -> R.string.link_no_route
    UseCodeResult.ALREADY -> R.string.link_already
    null -> R.string.link_unavailable
    else -> R.string.link_failed
}

/** The code on the clipboard, marked sensitive: Android's clipboard preview doesn't show it. */
private fun copySensitive(ctx: Context, text: String) {
    try { Clips.copy(ctx, "", text, sensitive = true) } catch (_: Exception) {} // l10n: not text (an empty clip label)
}

/** Pure. F118: when a copied pairing code has to leave the clipboard. */
internal object PairClip {
    /** [copied] is no longer the code on screen ([shown]: used, cancelled or refused), or it's [closed] (expired). */
    fun spent(copied: String?, shown: String?, closed: Boolean): Boolean = copied != null && (closed || copied != shown)

    /** Only ever the code Robot put there: anything you copied since stays. */
    fun holds(clip: String?, copied: String): Boolean = clip == copied
}

/** Clears the clipboard if it still holds exactly the code [text]. */
private fun clearCopied(ctx: Context, text: String) {
    try {
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
        val clip = cm.primaryClip ?: return
        if (clip.itemCount > 0 && PairClip.holds(clip.getItemAt(0).coerceToText(ctx)?.toString(), text)) cm.clearPrimaryClip()
    } catch (_: Exception) {}
}

private const val PAIR_POLL_MS = 1_500L
/** S17: the other phone silent this long at a step that waits on it. */
private const val SILENT_MS = 120_000L
