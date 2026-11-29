// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.classic

import android.graphics.Bitmap
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.heyrobot.core.ActionStatus
import app.heyrobot.core.Attachment
import app.heyrobot.core.LockScreen
import app.heyrobot.core.Markdown
import app.heyrobot.core.ScreenAccess
import app.heyrobot.core.ScreenChip
import app.heyrobot.core.Tip
import app.heyrobot.core.ToolName
import app.heyrobot.R
import androidx.compose.ui.res.stringResource
import app.heyrobot.core.i18n.PanelStrings
import app.heyrobot.core.i18n.TurnStrings
import app.heyrobot.ui.common.cardStatusLine
import app.heyrobot.ui.common.bubbleText
import app.heyrobot.ui.theme.LocalLangs
import app.heyrobot.ui.theme.str
import app.heyrobot.ui.common.ActionView
import app.heyrobot.ui.common.CardActions
import app.heyrobot.ui.common.MarkdownText
import app.heyrobot.ui.common.OfferView
import app.heyrobot.ui.common.RIcons
import app.heyrobot.ui.common.RobotFace
import app.heyrobot.ui.common.RobotFaceIcon
import app.heyrobot.ui.common.TermuxCard
import app.heyrobot.ui.common.TurnActions
import app.heyrobot.ui.common.TurnUi
import app.heyrobot.ui.common.answerSemantics
import app.heyrobot.ui.common.spans
import app.heyrobot.ui.common.cardIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Main and voice processes. The classic look, the only one the assistant panel has since 1.0: Robot 0.6.0's panel and
// chat bubbles (the round robot orb, chat bubbles, typing dots and caret, the pill text box, the round mic, the attach row
// and the tonal cards), also History's turns. A web answer, a reply and a Termux command are drawn by ui/common's cards
// in the same tonal colours. Like every ui/ file it never touches the assistant's classes: the panel
// (assistant/PanelUi.kt) passes plain values and what each tap does. The test tags (classic-orb, classic-bubble) let the
// tests find the orb and the bubbles; they change nothing on screen. 1.0's accessibility fixes from the standard panel
// are carried over: the speaker is a toggle, the status line a polite live region under the header's buttons, so it is never cut, the listening mic
// says so, an error reply says so in words, your words are a "You: …" heading for TalkBack, "Remove photo" or "Remove
// screen" says which, the screen kept with a question opens at a 48 dp target, and a card's state line is in the card's
// own text colour (4.5:1 or more, ui/common AccessibilityTest).

// ------------------------------------------------------------------ the sheet's top

/** The old handle: 36 x 4 dp, 40 % onSurfaceVariant. */
@Composable
fun ClassicDragHandle() {
    Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
    }
}

/** What the orb shows: the panel's phase as 0.6.0's StatusOrb grouped it. */
enum class OrbMood {
    /** Idle: still, primary. */
    IDLE,
    /** Listening or writing it down: primary, a quick pulse. */
    HEARING,
    /** Thinking or answering: tertiary, a slower glow. */
    WORKING,
    /** Speaking, or a card waiting: secondary, a quick pulse. */
    TALKING,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClassicHeader(
    mood: OrbMood,
    status: String,
    showKeep: Boolean,
    speak: Boolean,
    onKeep: () -> Unit,
    onToggleSpeak: () -> Unit,
    onNew: () -> Unit,
    onClose: () -> Unit,
    /** 0.7.0: Robot's Settings (the panel asks to unlock first on the lock screen). */
    onSettings: () -> Unit = {},
    /** 1.0: the robot inside the orb, by what Robot is doing. */
    face: RobotFace = RobotFace.IDLE,
    /** 1.2.1: conversation mode, what saying "transcribe this conversation" does. */
    onConversation: () -> Unit = {},
    /** Not while a turn runs or something waits to go with your next question (it would go with this instead). */
    conversationEnabled: Boolean = true,
    /** RP3: the bug button, the card for the newest turn; null (no turn yet, or one running): no button. */
    onReport: (() -> Unit)? = null,
) {
    // 1.0: the status line runs under the name and the buttons, so its words are read whole ("On this phone, private",
    // "Waiting for you: tap the card, or answer yes or no"); before, it shared the row with four buttons and was cut.
    Row(Modifier.fillMaxWidth().testTag("classic-header").padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusOrb(mood, face)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // 1.2.1: five buttons (RP3: Settings went into a menu with the bug report); where they don't fit beside "Robot" (a narrow phone, large text) they take the line under it.
            FlowRow(Modifier.fillMaxWidth()) {
                Text("Robot", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).align(Alignment.CenterVertically))
                // A row of its own that wraps too: at Android's narrowest width five don't fit even alone.
                FlowRow(Modifier.align(Alignment.CenterVertically), horizontalArrangement = Arrangement.End) {
                // A toggle, so TalkBack says "Speak replies, checked" or "not checked"; drawn as before (no colour when on).
                IconToggleButton(checked = speak, onCheckedChange = { onToggleSpeak() }, modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = LocalContentColor.current)) {
                    Icon(if (speak) RIcons.VolumeUp else RIcons.VolumeOff, stringResource(R.string.panel_speak_replies))
                }
                IconButton(onClick = onConversation, enabled = conversationEnabled, modifier = Modifier.size(48.dp)) { Icon(RIcons.Conversation, stringResource(R.string.panel_conversation_mode)) }
                IconButton(onClick = onNew, modifier = Modifier.size(48.dp)) { Icon(RIcons.Add, stringResource(R.string.panel_new_conversation)) }
                // RP3: a sixth 48 dp button left "Robot" 39 dp of a 411 dp phone's row, so it took a line of its own and the
                // panel grew 28 dp. Settings and the bug report share a menu instead: the panel keeps its height.
                Box {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) { Icon(RIcons.MoreVert, stringResource(R.string.conv_more_options)) }
                    app.heyrobot.ui.common.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.panel_settings)) }, leadingIcon = { Icon(RIcons.Settings, null) },
                            onClick = { menu = false; onSettings() })
                        // No turn yet, or one running: there's no answer to report, so the line is there but dimmed.
                        androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.report_bug_button)) }, leadingIcon = { Icon(RIcons.BugReport, null) },
                            enabled = onReport != null, onClick = { menu = false; onReport?.invoke() })
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) { Icon(RIcons.Close, stringResource(R.string.panel_close)) }
                }
            }
            // A polite live region, so TalkBack says each new state once. Drawn 6 dp higher, close under "Robot" (the
            // buttons' 48 dp row leaves room), with the header's 6 dp below it. 1.0.2: it wraps whole (the lock screen's list of
            // actions was cut), and Keep sits beside it rather than beside "Robot" (which read "Rob…").
            Row(verticalAlignment = Alignment.Top) {
                Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).offset(y = (-6).dp).padding(end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
                if (showKeep) {
                    TextButton(onClick = onKeep, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(RIcons.Bookmark, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.panel_keep))
                    }
                }
            }
        }
    }
}

/**
 * The assistant's state at a glance: a pulsing ring while listening or speaking, a slower glow while thinking. 1.0: the
 * robot inside changes too ([face]), in the orb's own content colour so it keeps its contrast on every mood.
 */
@Composable
private fun StatusOrb(mood: OrbMood, face: RobotFace) {
    val t = rememberInfiniteTransition(label = "orb")
    val pulse by t.animateFloat(1f, 1.18f, infiniteRepeatable(tween(if (mood == OrbMood.WORKING) 900 else 600), RepeatMode.Reverse), label = "pulse")
    val active = mood != OrbMood.IDLE
    val ring by animateFloatAsState(if (active) pulse else 1f, label = "ring")
    val c = when (mood) {
        OrbMood.HEARING -> MaterialTheme.colorScheme.primary
        OrbMood.WORKING -> MaterialTheme.colorScheme.tertiary
        OrbMood.TALKING -> MaterialTheme.colorScheme.secondary
        OrbMood.IDLE -> MaterialTheme.colorScheme.primary
    }
    Box(Modifier.size(44.dp).testTag("classic-orb"), contentAlignment = Alignment.Center) {
        if (active) Box(Modifier.size(44.dp).scale(ring).clip(CircleShape).background(c.copy(alpha = 0.22f)))
        Box(Modifier.size(36.dp).clip(CircleShape).background(c), contentAlignment = Alignment.Center) {
            RobotFaceIcon(face, tint = MaterialTheme.colorScheme.contentColorFor(c), modifier = Modifier.size(26.dp))
        }
    }
}

// ------------------------------------------------------------------ above the conversation

/** A helper's conversation is on: every question goes to [name] until "Back to Robot". */
@Composable
fun ClassicHelperModeChip(name: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        AssistChip(
            onClick = onBack,
            label = { Text(stringResource(R.string.panel_talking_with_back, name)) },
            leadingIcon = { Icon(RIcons.Cloud, null, Modifier.size(AssistChipDefaults.IconSize), tint = MaterialTheme.colorScheme.tertiary) },
            colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer, labelColor = MaterialTheme.colorScheme.onTertiaryContainer),
            modifier = Modifier.heightIn(min = 48.dp),
        )
    }
}

/** A notice, with its one button when it has one ([action]: "Open Robot", "Open settings", "Open Model"). */
@Composable
fun ClassicNoticeBar(text: String, action: String?, onAction: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(RIcons.Info, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
            if (action != null) TextButton(onClick = onAction) { Text(action) }
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) { Icon(RIcons.Close, stringResource(R.string.panel_dismiss), Modifier.size(18.dp)) }
        }
    }
}

/** The model is missing or failed ([problem]); [openRobot]: "Open Robot" to download it. */
@Composable
fun ClassicBrainBanner(problem: String?, openRobot: Boolean, onOpenRobot: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(RIcons.Warning, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(problem ?: stringResource(R.string.panel_model_not_ready), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (openRobot) TextButton(onClick = onOpenRobot) { Text(stringResource(R.string.panel_open_robot)) }
        }
    }
}

// ------------------------------------------------------------------ the empty panel

@Composable
fun ClassicEmptyState(locked: Boolean, lockedTools: Set<ToolName>, screenAvailable: Boolean, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        Text(if (locked) LockScreen.headline(lockedTools, LocalLangs.current) else stringResource(R.string.panel_ask_me_anything), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(if (screenAvailable) R.string.panel_can_see_screen else R.string.panel_type_photo_or_say),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Three tips that show what Robot can do (core Tips: only what is on and can work now, a new three each open). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClassicSuggestions(tips: List<Tip>, onPick: (Tip) -> Unit) {
    if (tips.isEmpty()) return
    // fix-chip-wrap-143: each tip as wide as its words, wrapping to a new line, never squeezed into a third of the row.
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (t in tips) SuggestionChip(onClick = { onPick(t) }, label = { Text(t.phrase.str()) }, modifier = Modifier.heightIn(min = 48.dp))
    }
}

@Composable
fun ClassicListeningRow(partial: String, transcribing: Boolean, card: Boolean = false, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val t = rememberInfiniteTransition(label = "listen")
        val s by t.animateFloat(0.85f, 1.15f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "mic")
        Box(Modifier.size(36.dp).scale(s).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(RIcons.Mic, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.width(12.dp))
        Text(partial.ifEmpty { (if (transcribing) PanelStrings.writingItDown() else if (card) PanelStrings.listeningYesOrNo() else PanelStrings.listening()).str() },
            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (!transcribing) TextButton(onClick = onDone) { Text(stringResource(R.string.panel_done)) }
    }
}

// ------------------------------------------------------------------ under the conversation

/**
 * The picture or screen that goes with the next question ([draft], with [thumb]), or "Read Claude's answer" over the
 * Claude app ([readClaude]).
 */
@Composable
fun ClassicContextRow(draft: Attachment?, thumb: Bitmap?, readClaude: Boolean, onRemove: () -> Unit, onReadClaude: () -> Unit, name: String? = null) {
    if (draft != null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                if (thumb != null) {
                    Image(thumb.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)))
                } else {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                        Icon(if (draft == Attachment.FILE) RIcons.Folder else RIcons.Phone, null)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (draft == Attachment.FILE) name ?: stringResource(R.string.panel_file) else stringResource(if (draft == Attachment.SCREEN) R.string.panel_your_screen else R.string.panel_photo),
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.panel_goes_with_next), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                Icon(RIcons.Close, stringResource(when (draft) { Attachment.SCREEN -> R.string.panel_remove_screen; Attachment.FILE -> R.string.panel_remove_file; else -> R.string.panel_remove_photo }))
            }
        }
    } else if (readClaude) {
        // Over the Claude app (your corner swipe): its last answer, read aloud in Claude's voice.
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
            AssistChip(
                onClick = onReadClaude,
                label = { Text(stringResource(R.string.panel_read_claude_answer)) },
                leadingIcon = { Icon(RIcons.Cloud, null, Modifier.size(AssistChipDefaults.IconSize)) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

@Composable
fun ClassicAttachRow(locked: Boolean, onDone: () -> Unit, onCamera: () -> Unit, onPhotos: () -> Unit, onFile: (() -> Unit)? = null, onRead: (() -> Unit)? = null) {
    val choices = buildList {
        add(AttachChoice(RIcons.Camera, stringResource(R.string.panel_camera)) { onDone(); onCamera() })
        add(AttachChoice(RIcons.Image, stringResource(R.string.panel_photos)) { onDone(); onPhotos() })
        if (onFile != null) add(AttachChoice(RIcons.Folder, stringResource(R.string.panel_file)) { onDone(); onFile() })
        // 1.3 point and read: the camera, its photo read aloud.
        if (onRead != null) add(AttachChoice(RIcons.RecordVoiceOver, stringResource(R.string.panel_read_aloud)) { onDone(); onRead() })
    }
    // 1.2.1: each icon and its word stay on one line ("Camera" broke over two beside "Photos"): side by side when the longest
    // word fits its button, otherwise one under the other (French, large text).
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        val widest = with(LocalDensity.current) { choices.maxOf { measurer.measure(it.label, style, maxLines = 1, softWrap = false).size.width }.toDp() }
        if (widest + ChoiceChrome <= (maxWidth - ChoiceGap * (choices.size - 1)) / choices.size) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                for (c in choices) BigChoice(c.icon, c.label, Modifier.weight(1f), c.onClick)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                for (c in choices) BigChoice(c.icon, c.label, Modifier.fillMaxWidth(), c.onClick)
            }
        }
    }
    if (locked) Text(stringResource(R.string.panel_unlock_for_your_photos), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
}

@Composable
private fun BigChoice(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = ChoicePadding, vertical = 8.dp)) {
        Icon(icon, null)
        Spacer(Modifier.width(ChoiceIconGap))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private class AttachChoice(val icon: ImageVector, val label: String, val onClick: () -> Unit)

private val ChoiceGap = 10.dp
private val ChoicePadding = 12.dp
private val ChoiceIconGap = 8.dp
/** A choice's button without its word: the padding on both sides, the 24 dp icon and the gap after it. */
private val ChoiceChrome = ChoicePadding * 2 + 24.dp + ChoiceIconGap

/** What the old input row needs to know about the panel. */
data class ClassicInputState(
    /** A turn is under way (a waiting card included). */
    val busy: Boolean,
    /** A card waits for its answer. */
    val confirming: Boolean,
    /** Robot reads its reply aloud. */
    val speaking: Boolean,
    /** Listening for a question, or writing it down. */
    val listening: Boolean,
    /** Listening for the waiting card's yes or no. */
    val cardListening: Boolean,
    val hasDraft: Boolean,
    val screenChip: ScreenChip,
    val micHint: String?,
)

/** What the old input row's buttons do. */
class ClassicInputActions(
    val attach: () -> Unit,
    val attachScreen: () -> Unit,
    val stop: () -> Unit,
    val stopSpeaking: () -> Unit,
    val micPressed: () -> Unit,
    val micReleased: () -> Unit,
    val micHeld: () -> Unit = {},
)

@Composable
fun ClassicInputRow(st: ClassicInputState, input: String, onInput: (String) -> Unit, onSend: () -> Unit, focus: FocusRequester, actions: ClassicInputActions) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // No camera while a turn runs: the panel would hide with the answer still going.
        IconButton(onClick = actions.attach, enabled = !st.busy, modifier = Modifier.size(52.dp)) { Icon(RIcons.Camera, stringResource(R.string.panel_add_photo_or_file)) }
        if (st.screenChip != ScreenChip.HIDDEN) ScreenButton(st, actions.attachScreen)
        TextField(
            value = input,
            onValueChange = onInput,
            placeholder = { Text(stringResource(if (st.confirming) R.string.panel_yes_or_no else if (st.hasDraft) R.string.panel_ask_about_it else R.string.panel_ask_robot)) },
            shape = RoundedCornerShape(26.dp),
            maxLines = 5,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
            // While a turn runs the keyboard's Send does nothing (the text stays for later), except to answer a waiting card.
            keyboardActions = KeyboardActions(onSend = { if (!st.busy || st.confirming) onSend() }),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier.weight(1f).heightIn(min = 52.dp).focusRequester(focus),
        )
        Spacer(Modifier.width(8.dp))
        val canSend = input.isNotBlank() || st.hasDraft
        when {
            // A card waits: the mic (or Send, for a typed "yes" or "no") answers it; Stop still declines it and ends the answer.
            st.confirming -> {
                IconButton(onClick = actions.stop, modifier = Modifier.size(48.dp)) { Icon(RIcons.Stop, stringResource(R.string.panel_stop)) }
                if (canSend) FilledIconButton(onClick = onSend, modifier = Modifier.size(56.dp)) { Icon(RIcons.Send, stringResource(R.string.panel_send)) }
                else MicButton(listening = st.cardListening, hint = st.micHint, actions = actions)
            }
            st.busy -> FilledIconButton(onClick = actions.stop, modifier = Modifier.size(56.dp)) { Icon(RIcons.Stop, stringResource(R.string.panel_stop)) }
            st.speaking && !canSend -> FilledTonalIconButton(onClick = actions.stopSpeaking, modifier = Modifier.size(56.dp)) {
                Icon(RIcons.Stop, stringResource(R.string.panel_stop_speaking))
            }
            canSend -> FilledIconButton(onClick = onSend, modifier = Modifier.size(56.dp)) { Icon(RIcons.Send, stringResource(R.string.panel_send)) }
            else -> MicButton(listening = st.listening, hint = st.micHint, actions = actions)
        }
    }
}

/**
 * "Ask about this screen", next to the camera: on every corner-swipe and wake-word panel. With the screen here, a tap
 * attaches it; without it, the button is dimmed with a dot, and a tap says why (core ScreenAccess), as the chip did.
 */
@Composable
private fun ScreenButton(st: ClassicInputState, onClick: () -> Unit) {
    val ready = st.screenChip == ScreenChip.READY
    val state = ScreenAccess.iconText(st.screenChip)?.str()
    val label = listOfNotNull(TurnStrings.askAboutScreen().str(), state).joinToString(". ")
    IconButton(
        onClick = onClick, enabled = !st.busy && !st.hasDraft,
        modifier = Modifier.size(52.dp).semantics { contentDescription = label },
    ) {
        BadgedBox(badge = { if (!ready) Badge(containerColor = MaterialTheme.colorScheme.tertiary) }) {
            // 1.0: the theme's outline colour (3:1 or more against the panel) instead of a faded one, with the dot.
            Icon(RIcons.ScreenShare, null, tint = if (ready) LocalContentColor.current else MaterialTheme.colorScheme.outline)
        }
    }
}

/** A press longer than this is a hold (push-to-talk), not a tap. */
private const val HOLD_MS = 450L

/**
 * Tap to talk (ends on silence), or hold and release (push-to-talk: while held, silence doesn't end it). While voice input can't work ([hint], e.g.
 * "Download voice models"), the tooltip says why when the panel opens and on every press; the press still shows
 * the notice and the keyboard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MicButton(listening: Boolean, hint: String?, actions: ClassicInputActions) {
    val tip = rememberTooltipState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(hint) { if (hint != null) tip.show() }
    val talkTo = if (hint != null) stringResource(R.string.panel_talk_to_robot_why, hint) else stringResource(R.string.panel_talk_to_robot)
    val talk = stringResource(R.string.panel_talk)
    val listeningState = stringResource(R.string.panel_listening_state)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(hint.orEmpty()) } },
        state = tip,
        focusable = false,
        enableUserInput = false,
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape)
                .background(if (listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer)
                .semantics {
                    contentDescription = talkTo
                    if (listening) stateDescription = listeningState
                    role = Role.Button
                    onClick(label = talk) { actions.micPressed(); true }
                }
                .pointerInput(hint) {
                    detectTapGestures(onPress = {
                        if (hint != null) scope.launch { tip.show() }
                        actions.micPressed()
                        // Held past a tap: push-to-talk. Letting go ends the question, and so does sliding off the
                        // button (a cancelled press), or it would wait for the 30 s cap.
                        var held = false
                        val hold = scope.launch { delay(HOLD_MS); held = true; actions.micHeld() }
                        try {
                            tryAwaitRelease()
                        } finally {
                            hold.cancel()
                            if (held) actions.micReleased()
                        }
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(RIcons.Mic, null, tint = if (listening) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

// ------------------------------------------------------------------ the conversation: bubbles

/** One turn as 0.6.0's bubbles (ui/common TurnView), in the panel and in History. */
@Composable
fun ClassicBubbleTurn(t: TurnUi, actions: TurnActions, modifier: Modifier = Modifier) {
    if (t.user) UserBubble(t.text, t.attachment, t.thumb, modifier, screenText = t.screenText, fileName = t.fileName, shared = t.shared,
        onSaveFile = actions.saveFile?.takeIf { t.attachment == Attachment.FILE && t.canSaveFile }?.let { f -> val l = LocalLangs.current; { f(l) } })
    else {
    // RP3: press and hold a reply (in the panel or History) for "Report a problem with this answer"; not while it's written.
    var menu by remember { mutableStateOf(false) }
    val reportLabel = stringResource(R.string.report_this_answer)
    val report = actions.report?.takeIf { !t.streaming }
    // A long press only, and TalkBack's own action with its words: no tap to do nothing.
    Column(if (report != null) modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { menu = true }) }
        .semantics { onLongClick(reportLabel) { menu = true; true } } else modifier) {
        if (report != null) app.heyrobot.ui.common.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            androidx.compose.material3.DropdownMenuItem(text = { Text(reportLabel) }, onClick = { menu = false; report(t.id) })
        }
        AssistantBubble(
            text = t.text, streaming = t.streaming, stopped = t.stopped, error = t.error, actions = t.cards, announce = t.announce,
            onConfirm = actions.confirm, cardActions = actions.card,
            fromHelper = t.helper, readBack = t.readBack, footer = t.footer, by = t.by, home = t.home,
        )
        t.web?.let { app.heyrobot.ui.common.WebAnswerCard(it, onOpen = { url -> actions.openSource(t.id, url) }, modifier = Modifier.padding(top = 6.dp)) }
        t.wiki?.let { app.heyrobot.ui.common.WikiAnswerCard(it, onOpen = { url -> actions.openSource(t.id, url) }, modifier = Modifier.padding(top = 6.dp)) }
        t.list?.let { v -> app.heyrobot.ui.common.ListCard(v, actions.list?.let { f -> { op: app.heyrobot.ui.common.ListCardOp -> f(t.id, op) } }, Modifier.padding(top = 8.dp)) }
        t.offer?.let { ClassicOfferCard(it, onDismiss = { actions.dismissOffer(t.id) }, onAccept = { actions.acceptOffer(t.id) }) }
        // 0.7: the reply card, in the same tonal colours.
        t.reply?.let { r -> app.heyrobot.ui.common.ReplyCard(r, actions.reply?.let { f -> { op: app.heyrobot.ui.common.ReplyOp -> f(t.id, op) } },
            Modifier.padding(top = 8.dp)) }
    }
    }
}

@Composable
fun UserBubble(text: String, attachment: Attachment, thumb: Bitmap?, modifier: Modifier = Modifier, screenText: String? = null, fileName: String? = null,
    onSaveFile: (() -> Unit)? = null, shared: Boolean = false) {
    val youSaid = stringResource(R.string.card_you, text)
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        if (thumb != null) {
            Image(
                bitmap = thumb.asImageBitmap(), contentDescription = stringResource(if (attachment == Attachment.SCREEN) R.string.panel_screen else R.string.panel_photo),
                contentScale = ContentScale.Crop,
                modifier = Modifier.padding(bottom = 4.dp).size(132.dp).clip(RoundedCornerShape(18.dp)),
            )
        }
        if (attachment == Attachment.FILE || (thumb == null && attachment != Attachment.NONE)) AttachmentTag(attachment, fileName, shared)
        // chat-files: "file this" for the file attached here.
        if (onSaveFile != null) TextButton(onClick = onSaveFile, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.panel_save_to_files)) }
        // "Keep screenshots and photos in history": the screen's text kept with the question, a few lines until tapped.
        if (!screenText.isNullOrBlank()) {
            var open by remember { mutableStateOf(false) }
            val toggle = stringResource(if (open) R.string.panel_show_less else R.string.panel_show_all)
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.padding(bottom = 4.dp).widthIn(max = 320.dp).heightIn(min = 48.dp)
                    .clickable(onClickLabel = toggle) { open = !open },
            ) {
                Text(screenText, style = MaterialTheme.typography.bodySmall, maxLines = if (open) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
        if (text.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
                modifier = Modifier.widthIn(max = 320.dp).testTag("classic-bubble"),
            ) {
                // One TalkBack heading per exchange, "You: …", so a swipe by headings goes from question to question.
                Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                    .semantics { contentDescription = youSaid; heading() })
            }
        }
    }
}

@Composable
private fun AttachmentTag(a: Attachment, fileName: String? = null, shared: Boolean = false) {
    Row(
        Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (shared) RIcons.Share else when (a) { Attachment.SCREEN -> RIcons.Phone; Attachment.FILE -> RIcons.Folder; else -> RIcons.Image }, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.width(6.dp))
        // E7: what another app shared rides SCREEN or PHOTO, and is tagged as what it is.
        Text(if (a == Attachment.FILE) fileName ?: stringResource(R.string.panel_file) else stringResource(if (shared) R.string.everyday_ask_tag else if (a == Attachment.SCREEN) R.string.panel_screen else R.string.panel_photo),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A reply. [fromHelper]: a helper wrote it: a small label with its name ([by], "Helper" when it isn't known; "Claude,
 * from the Claude app" when [readBack]; a house for a server on your network, [home]) and the dynamic colour's tertiary
 * tone, so a helper's turn is never mistaken for Robot's. [footer]: "Jarvis searched the web · nasa.gov" and the cost
 * line, under the bubble.
 */
@Composable
fun AssistantBubble(
    text: String,
    streaming: Boolean,
    stopped: Boolean,
    error: Boolean,
    actions: List<ActionView>,
    modifier: Modifier = Modifier,
    onConfirm: ((String, Boolean) -> Unit)? = null,
    cardActions: CardActions? = null,
    fromHelper: Boolean = false,
    readBack: Boolean = false,
    footer: List<String> = emptyList(),
    by: String? = null,
    home: Boolean = false,
    announce: Boolean = false,
) {
    val errorState = stringResource(R.string.card_error)
    // fix-timers-1.2.1: a card's own line isn't said again under it; and while a card waits for you nothing is being
    // written, so the reply has no caret and TalkBack reads it out (it waited for the card's answer before).
    val shown = bubbleText(text, actions)
    val live = streaming && actions.none { it.status == ActionStatus.PENDING }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
        if (fromHelper && !error) {
            Row(Modifier.padding(start = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (home) RIcons.Home else RIcons.Cloud, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.width(5.dp))
                Text(if (readBack) stringResource(R.string.panel_claude_from_app) else by ?: PanelStrings.helperLabel().str(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        for (a in actions) {
            ClassicActionCard(a, onConfirm, cardActions)
            Spacer(Modifier.size(6.dp))
        }
        if (shown.isNotBlank() || (live && actions.isEmpty())) {
            Surface(
                color = when {
                    error -> MaterialTheme.colorScheme.errorContainer
                    fromHelper -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = when {
                    error -> MaterialTheme.colorScheme.onErrorContainer
                    fromHelper -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                },
                shape = RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp),
                modifier = Modifier.widthIn(max = 340.dp).testTag("classic-bubble"),
            ) {
                // An error says so in words too, not only by its colour.
                Box(Modifier.padding(horizontal = 16.dp, vertical = 11.dp).answerSemantics(live, announce && shown.isNotBlank())
                    .then(if (error) Modifier.semantics(mergeDescendants = true) { stateDescription = errorState } else Modifier)) {
                    if (shown.isBlank()) TypingDots() else MarkdownText(shown, live)
                }
            }
        }
        if (stopped) {
            Text(stringResource(R.string.panel_stopped), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 4.dp))
        }
        for (line in footer) {
            Text(line, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 4.dp))
        }
    }
}

/**
 * One action: what it does (light Markdown: the person or title in bold), its state, and right under it the buttons
 * while it waits: "Do it" (or its own words, "Open in Cheogram for Mom") or the people and numbers to pick from. The
 * full text it carries comes last, at most about 8 lines tall and scrolling inside the card, so a long message never
 * pushes who it goes to and the buttons apart. The panel passes [onConfirm] and [more]; the history shows no buttons.
 */
@Composable
fun ClassicActionCard(a: ActionView, onConfirm: ((String, Boolean) -> Unit)?, more: CardActions? = null) {
    // 0.9: a Termux command's card, in this look's colours (ui/common TermuxCard).
    a.termux?.let { return TermuxCard(a, it, onConfirm, more?.termux) }
    val bad = a.status in setOf(ActionStatus.FAILED, ActionStatus.INVALID, ActionStatus.NEEDS_UNLOCK, ActionStatus.DISABLED, ActionStatus.SKIPPED,
        ActionStatus.NEEDS_PERMISSION, ActionStatus.NOT_FOUND, ActionStatus.NO_APP)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (a.icon != null) {
                    Image(a.icon.asImageBitmap(), null, Modifier.size(40.dp))
                } else {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(cardIcon(a), null, Modifier.size(22.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(spans(Markdown.inline(a.summary), Color.Unspecified, caret = false), style = MaterialTheme.typography.titleSmall)
                    // 1.1: the card's state in the menus' language, its line as the turn said it (ui/common, WP1's).
                    val line = cardStatusLine(a)
                    Text(line, style = MaterialTheme.typography.bodyMedium,
                        color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer)
                }
                if (a.status.succeeded) Icon(RIcons.Check, a.status.text.str(), Modifier.size(22.dp))
                if (a.status == ActionStatus.NEEDS_UNLOCK) Icon(RIcons.Lock, stringResource(R.string.card_locked), Modifier.size(22.dp))
            }
            a.picture?.let {
                Image(it.asImageBitmap(), stringResource(R.string.card_picture_sent), Modifier.padding(top = 10.dp).heightIn(max = 160.dp).clip(RoundedCornerShape(12.dp)))
            }
            if (a.status == ActionStatus.PENDING && onConfirm != null) {
                if (a.choices.isNotEmpty() && more != null) {
                    var keep by remember(a.id) { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        a.remember?.let { words ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = keep, role = Role.Checkbox) { keep = it },
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = keep, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Text(words, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        a.choices.forEachIndexed { i, label ->
                            FilledTonalButton(onClick = { more.choose(a.id, i, keep) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label) }
                        }
                        if (a.more > 0) {
                            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.card_and_more, a.more, a.more), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        OutlinedButton(onClick = { onConfirm(a.id, false) }, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) {
                            Text(a.cancel ?: stringResource(R.string.card_cancel))
                        }
                    }
                } else {
                    // 1.1: a skill's save card: a tap on a chip changes it (a value asked each time, the level, the name).
                    if (a.chips.isNotEmpty() && more != null) {
                        Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            a.chips.forEachIndexed { i, label ->
                                OutlinedButton(onClick = { more.choose(a.id, app.heyrobot.core.Card.CHIP + i, false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Text(spans(Markdown.inline(label), Color.Unspecified, caret = false), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { onConfirm(a.id, false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(a.cancel ?: stringResource(R.string.card_cancel)) }
                        Button(onClick = { onConfirm(a.id, true) }, modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp)) { Text(a.confirm ?: a.doIt ?: stringResource(R.string.card_do_it)) }
                    }
                }
            }
            val allowContacts = a.allowContacts && a.status == ActionStatus.PENDING
            if (more != null && (a.undo || a.status == ActionStatus.NEEDS_PERMISSION || a.openApp != null || allowContacts)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    if (a.undo) TextButton(onClick = { more.undo(a.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.card_undo)) }
                    a.openApp?.let { label -> FilledTonalButton(onClick = { more.openApp(a.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(label) } }
                    if (a.status == ActionStatus.NEEDS_PERMISSION) FilledTonalButton(onClick = more.allow, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.card_allow)) }
                    if (allowContacts) TextButton(onClick = more.allow, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.card_allow_contacts)) }
                }
            }
            if (!a.body.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f), shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                ) {
                    Text(a.body, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.heightIn(max = BODY_MAX).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }
    }
}

/** About 8 lines of body text on a card; more scrolls inside it. */
private val BODY_MAX = 176.dp

/**
 * "Want me to check with Jarvis?" under a reply (any helper, by its name; "Want Jarvis's take as well?" under Robot's own
 * answer, after the local model first handed the question over), with what Send would send (and the start of the
 * screen's text); or, for a helper's app, "Open the ChatGPT app with: «…»". Nothing happens until the tap (or a yes, when nothing
 * personal goes).
 */
@Composable
fun ClassicOfferCard(o: OfferView, onDismiss: () -> Unit, onAccept: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.padding(top = 6.dp).widthIn(max = 340.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            o.note?.let { Text(it, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(RIcons.Cloud, null, Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (o.keep != null) o.keep else if (!o.api) stringResource(R.string.panel_open_app_with, o.app, o.text.take(120) + if (o.text.length > 120) "…" else "")
                    else if (o.asWell) stringResource(R.string.panel_want_take_as_well, o.name) else stringResource(R.string.panel_want_check_with, o.name),
                    style = MaterialTheme.typography.titleSmall)
            }
            if (o.sends.isNotEmpty()) {
                Text(stringResource(R.string.panel_sends, o.sends.joinToString(", ").lowercase().replaceFirstChar { it.uppercase() }), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp))
            }
            o.preview?.let {
                Text("“" + it.take(300).trim() + (if (it.length > 300) "…" else "") + "”", style = MaterialTheme.typography.bodySmall, maxLines = 6,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.panel_no_thanks)) }
                FilledTonalButton(onClick = onAccept, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(if (o.keep != null) R.string.panel_remember else if (o.api) R.string.panel_send else R.string.panel_open_app))
                }
            }
        }
    }
}

@Composable
fun TypingDots(color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val t = rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        for (i in 0 until 3) {
            val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(600, delayMillis = i * 180), RepeatMode.Reverse), label = "dot$i")
            Box(Modifier.size(8.dp).alpha(a).clip(CircleShape).background(color))
        }
    }
}
