// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.car

import androidx.compose.ui.platform.LocalContext
import app.heyrobot.sys.AppLanguage
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import app.heyrobot.ui.common.liveState
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import app.heyrobot.R
import app.heyrobot.core.car.CarAction
import app.heyrobot.core.car.CarBeside
import app.heyrobot.core.car.CarMusicChoice
import app.heyrobot.core.car.CarFourth
import app.heyrobot.core.car.CarInfo
import app.heyrobot.core.car.CarLarge
import app.heyrobot.core.car.CarLayout
import app.heyrobot.core.car.CarMessageLine
import app.heyrobot.core.car.CarMessagesNow
import app.heyrobot.core.car.CarText
import app.heyrobot.core.i18n.HandsFreeStrings
import app.heyrobot.ui.common.RIcons
import app.heyrobot.ui.theme.RobotTokens
import androidx.compose.ui.graphics.ColorFilter

// The car screen (docs/plans/car-layout-design.md, docs/pm/handoff-car-mode-drive-fixes.md). The large panel (your map, the
// media player or messages), the information panel, and one row of buttons that are always there, each just its icon and
// spoken name: Talk (wider, the one filled tile, the one you reach for without looking), the one you choose, Apps and Settings.
// In split screen the other app is the large half. No top strip: what Robot has to say shows in the information panel for a
// few seconds. No scrolling but in the Apps and music lists: a panel shows what fits, and a long text stops at a whole word.
// Used by CarModeActivity in :voice; the drawing is here so the tests can take its picture.

/**
 * The music tile: [app] the name (null: none chosen yet), its [song] and [artist], whether something [playing]; [art] the
 * song's picture, the whole card's background, or else [icon] the app's, small. Held in memory only while shown
 * (CarArtHold), never logged, saved or sent.
 */
data class CarMusicUi(val app: String? = null, val song: String? = null, val playing: Boolean = false, val artist: String? = null, val art: Bitmap? = null, val icon: Bitmap? = null)

/**
 * A question in the information panel: [text], Yes when [canYes] (a list of choices is answered aloud) and Cancel; not
 * [whole] in two lines, it scrolls; [picture] the one it sends; [tapOnly]: only a tap answers it, its Yes says Approve.
 */
data class CarAskUi(val text: String, val canYes: Boolean = true, val yes: String? = null, val no: String? = null, val whole: Boolean = true,
    val tapOnly: Boolean = false, val picture: Bitmap? = null)

/** What Robot is doing in a turn, as Talk shows it (polish-car-2 C-2.1). */
enum class CarTurnState { LISTENING, WORKING, SPEAKING, PROBLEM }

/**
 * Robot at work with no panel: [listening], and the live words or the reply in [words]; [ask] when a card waits. [state]
 * is what Talk shows; null when Robot is doing nothing now (idle, a card waiting, or a reply kept after its turn).
 */
data class CarTurnUi(val listening: Boolean = false, val words: String? = null, val ask: CarAskUi? = null,
    val state: CarTurnState? = if (listening) CarTurnState.LISTENING else null)

/** An app in a list on the car screen. */
data class CarAppRow(val pkg: String, val label: String, val icon: Bitmap? = null)

/** What takes the place of the panels until you pick or close it: never a dialog over the map. */
sealed class CarSheet {
    data class Apps(val apps: List<CarAppRow>) : CarSheet()
    data class MusicOrPodcasts(val music: CarAppRow, val podcast: CarAppRow) : CarSheet()
    data class ChooseMusic(val apps: List<CarAppRow>) : CarSheet()
}

/** What the car screen shows. [title]: "Car mode", or "Car mode · unlocked features" in the trusted session, with the key on Talk. */
data class CarScreenState(
    val title: String = HandsFreeStrings.carMode().en(),
    val trusted: Boolean = false,
    /** What Robot has to say for a few seconds ("That app is closed"), in the information panel. Empty: nothing. */
    val said: String = "",
    val music: CarMusicUi = CarMusicUi(),
    /** "Back to map" in place of "Maps": Robot opened a route this drive. */
    val directions: Boolean = false,
    val layout: CarLayout = CarLayout(),
    /** The window is in split screen: the other app is the large half. */
    val beside: Boolean = false,
    /** Shown only; a panel asks for them only when it shows them. */
    val messages: CarMessagesNow = CarMessagesNow(),
    /** A line of directions when Robot can read one (CarDirectionText); null: the panel's plain fallback. */
    val directionText: String? = null,
    /** False: Robot's notification access doesn't allow Real-time, so the plain line says how to turn it on. */
    val directionsRealtime: Boolean = true,
    /** Robot at work with no panel. */
    val turn: CarTurnUi? = null,
    val sheet: CarSheet? = null,
    /** Where the way back to your map shows, while another app is beside this screen. */
    val back: CarBeside.Back = CarBeside.Back.NONE,
    /** The fourth button's app's own icon, when it's set to an app. */
    val fourthIcon: Bitmap? = null,
    /** The bottom screen may not show its widget now: the phone is locked, or Phone lock closes the widget's app. */
    val widgetOff: Boolean = false,
    /** car-directions-3: the phone is locked now (the keyguard), for Directions: over it only a PUBLIC turn shows. */
    val locked: Boolean = false,
    /** The bottom screen's swap has put the media player in the widget's place. */
    val swapped: Boolean = false,
    /** The Maps button's swap (CarBeside.swap): your music app, while your map is beside this screen; null: Maps. */
    val swap: CarMusicChoice? = null,
    /** The icon of the app [swap] opens. */
    val swapIcon: Bitmap? = null,
    /** car-directions-2: your maps app's next turn, while it navigates; null: Directions shows its other choice. */
    val nextTurn: CarNextTurn? = null,
    /** Phone lock closes your maps app now. */
    val mapsCloses: Boolean = false,
    /** Which of your places are saved, for Directions' row. */
    val places: CarPlaces = CarPlaces(),
)

/** The next turn as your maps app wrote it: [distance] ("190 m"), [street] (may be empty), [arrow] its own picture. */
data class CarNextTurn(val distance: String, val street: String, val public: Boolean, val arrow: Bitmap? = null) {
    override fun toString(): String = "CarNextTurn(…)" // l10n: not text (toString, for the logs)
}

/** Home and Work saved (Settings › Car mode). */
data class CarPlaces(val home: Boolean = false, val work: Boolean = false)

class CarScreenActions(
    val talk: () -> Unit = {},
    val settings: () -> Unit = {},
    /** Settings › Messages, from the panel that says messages are off. */
    val messageSettings: () -> Unit = {},
    val fourth: () -> Unit = {},
    val maps: () -> Unit = {},
    val playPause: () -> Unit = {},
    val next: () -> Unit = {},
    val previous: () -> Unit = {},
    val openMusic: () -> Unit = {},
    /** A hold on the music tile: the list of music apps, also once one is yours. */
    val chooseMusic: () -> Unit = {},
    val apps: () -> Unit = {},
    val yes: () -> Unit = {},
    val cancel: () -> Unit = {},
    val closeSheet: () -> Unit = {},
    /** A row of the sheet showing: the app it names. */
    val pick: (CarSheet, CarAppRow) -> Unit = { _, _ -> },
    /** Settings › Car mode, from the Apps list with none kept. */
    val addApps: () -> Unit = {},
    /** The bottom screen's swap: the widget or the media player. */
    val swapBottom: () -> Unit = {},
    /** car-directions-2, Directions' places: the route home or to work, and your maps app's search for gas, beside Robot. */
    val home: () -> Unit = {},
    val work: () -> Unit = {},
    val gas: () -> Unit = {},
    /** The widget's own view, filling [Modifier]; hidden, not dropped, while [Boolean] is false (a turn takes the slot). */
    val widget: @Composable (Modifier, Boolean) -> Unit = { _, _ -> },
)

/** The page's edge, the gap between areas and a panel's own padding; the corner is Settings' group corner. */
private val Edge = RobotTokens.pagePadding
private val Gap = 12.dp
private val Inner = 16.dp
private val Corner = RoundedCornerShape(RobotTokens.groupCorner)

/** The smallest button in the car: taller than Android's minimum, as car mode's have always been. */
private val Target = 72.dp

/** A panel with less room than this inside its padding puts things side by side. */
private val PanelStacks = 136.dp

/** An icon in the row: well over Android's own, read at a glance. */
private val TileIcon = 40.dp

/** Talk's mark: the ring round its icon while Robot listens or works. */
private val TalkRing = 56.dp

/** How long Talk takes to change its mark: under 200 ms, so it reads as a change, not a show (C-2.1). */
private const val TalkMotionMs = 150

/** The tick or the cross on Yes and Cancel. */
private val AnswerIcon = 32.dp

/** Yes and Cancel beside the question, when the panel is short: one width for both (C-2.2). */
private val AnswerShort = 104.dp

/** Talk's share of the row, the others' being one. */
private const val TalkWeight = 1.6f

/** The app's icon in the small panel, and the least room left for its words under the big one. */
private val ArtSmall = 64.dp
private val ArtWords = 88.dp

/** Over a song's picture: dark enough that white words have 4.5:1 over a white picture, whatever the phone's theme. */
internal val ArtScrim = Color.Black.copy(alpha = 0.6f)
internal val ArtSoft = Color.White.copy(alpha = 0.9f)

/** The song's name in a short panel gets this small, on the screen, at any font size, before any of it is cut. */
private val SongFloor = 14.dp

/** The padding of a media panel at the split's smallest stops, where every dp goes to the song's name. */
private val InnerTight = 8.dp

/** Below this the large panel's media buttons give up some height, so the title has room in landscape. */
private val MediaRoomy = 280.dp

private val HeadSize = 28.sp
private val BodySize = 20.sp
private val SmallSize = 18.sp
private val BodyLine = 26.sp
private val SmallLine = 24.sp

@Composable
fun CarModeScreen(s: CarScreenState, a: CarScreenActions, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().padding(Edge)
        .semantics { paneTitle = s.title }) {
        val wide = maxWidth > maxHeight
        val large = s.layout.largeNow(s.beside)
        // A card's Yes and Cancel and a refusal's words come first; the list comes back after them.
        val sheet = s.sheet?.takeIf { s.turn?.ask == null && s.said.isEmpty() }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Gap)) {
            when {
                sheet != null -> {
                    SheetPanel(sheet, a, Modifier.weight(1f).fillMaxWidth())
                    FixedRow(s, a)
                }
                large == null -> {
                    InfoPanel(s, a, Modifier.weight(1f).fillMaxWidth())
                    FixedRow(s, a)
                }
                wide -> Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                    LargePanel(large, s, a, Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Gap)) {
                        InfoPanel(s, a, Modifier.weight(1f).fillMaxWidth())
                        FixedRow(s, a)
                    }
                }
                else -> {
                    LargePanel(large, s, a, Modifier.weight(3f).fillMaxWidth())
                    InfoPanel(s, a, Modifier.weight(1f).fillMaxWidth())
                    FixedRow(s, a)
                }
            }
        }
    }
}

/** A panel: the same corner, colour and padding wherever it sits. */
@Composable
private fun Panel(modifier: Modifier, art: Bitmap? = null, inner: Dp = Inner, content: @Composable () -> Unit) {
    Box(modifier.clip(Corner).background(MaterialTheme.colorScheme.surfaceContainer)) {
        if (art != null) {
            Image(art.asImageBitmap(), stringResource(R.string.car_art), Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Box(Modifier.matchParentSize().background(ArtScrim))
        }
        Box(Modifier.fillMaxSize().padding(inner)) { content() }
    }
}

@Composable
private fun LargePanel(large: CarLarge, s: CarScreenState, a: CarScreenActions, modifier: Modifier) {
    when (large) {
        CarLarge.MAP -> MapPanel(s, a, modifier)
        CarLarge.MEDIA -> Panel(modifier, s.music.art) { MediaBig(s.music, a) }
        CarLarge.MESSAGES -> Panel(modifier) { MessagesList(s.messages, a) }
    }
}

@Composable
private fun InfoPanel(s: CarScreenState, a: CarScreenActions, modifier: Modifier) {
    val lockedNow = if (s.layout.infoNow(s.beside) == CarInfo.DIRECTIONS) s.locked else s.widgetOff
    val info = s.layout.slotNow(s.beside, lockedNow, phoneLockCloses = false, swapped = s.swapped,
        navigating = s.nextTurn != null, turnPublic = s.nextTurn?.public == true, mapsCloses = s.mapsCloses)
    val swaps = s.layout.swapsBottom(s.beside, s.widgetOff, phoneLockCloses = false, mapsCloses = s.mapsCloses)
    val directionsSet = s.layout.infoNow(s.beside) == CarInfo.DIRECTIONS
    // C-2.3: with the media player in the slot, a turn's words (or a refusal) take the song's place and the buttons stay; a card takes it all.
    val mediaSlot = info == CarInfo.MEDIA && s.turn?.ask == null
    val media = mediaSlot && s.turn == null && s.said.isEmpty()
    BoxWithConstraints(modifier) {
    // A short panel gives its padding to the words: the media player in split screen, and Directions (turn, places or the swap's player).
    Panel(Modifier.fillMaxSize(), s.music.art.takeIf { media }, if ((mediaSlot && s.beside || directionsSet) && maxHeight < PanelStacks + Inner * 2) InnerTight else Inner) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                val turn = s.turn
                // Your words, Robot's reply and a question's Yes and Cancel take the slot; the widget waits under them.
                if (info == CarInfo.WIDGET) a.widget(Modifier.fillMaxSize(), turn == null && s.said.isEmpty())
                when {
                    // Directions' swap: the corner tile takes width, so the song is fitted as in split screen.
                    mediaSlot -> MediaSmall(s.music, a, s.beside || swaps && directionsSet, turn, s.said)
                    turn != null -> TurnLines(turn, a)
                    s.said.isNotEmpty() -> SaidLine(s.said)
                    info == CarInfo.DIRECTIONS -> DirectionsInfo(s, a)
                    info == CarInfo.WIDGET -> {}
                    else -> LatestMessage(s.messages, a)
                }
            }
            // The way back to your map joins this panel when the fourth button isn't the one that can become it.
            if (s.back == CarBeside.Back.INFO && (info != CarInfo.DIRECTIONS || s.turn != null || s.said.isNotEmpty())) Tile(mapLabel(s), RIcons.Maps, a.maps, Modifier.width(Target))
            // The bottom screen's swap names what it brings back: the media player, or the widget's app.
            if (swaps && directionsSet) {
                val toDirections = info == CarInfo.MEDIA
                Tile(stringResource(if (toDirections) R.string.car_panel_directions else R.string.car_panel_media), if (toDirections) RIcons.Maps else RIcons.Play, a.swapBottom, Modifier.width(Target))
            } else if (swaps) {
                val toWidget = info != CarInfo.WIDGET
                Tile(if (toWidget) s.layout.widget?.app?.label.orEmpty() else stringResource(R.string.car_panel_media), if (toWidget) RIcons.Apps else RIcons.Play, a.swapBottom, Modifier.width(Target))
            }
        }
    }
    }
}

/** Your words as Robot hears them, or its reply: two lines, while it speaks and a few seconds after; the whole answer is in History. */
@Composable
private fun TurnLines(t: CarTurnUi, a: CarScreenActions) {
    val c = MaterialTheme.colorScheme
    val ask = t.ask
    if (ask == null) {
        // Round c: with no words yet, the line says what Talk says.
        val words = t.words ?: stringResource(when (t.state) { CarTurnState.WORKING -> R.string.car_working; CarTurnState.SPEAKING -> R.string.car_speaking; else -> R.string.car_listening })
        // C-2.1: your words, as Robot hears them and while it works, are softer than its reply.
        val yours = t.state == CarTurnState.LISTENING || t.state == CarTurnState.WORKING
        return WholeWords(words, if (yours) c.onSurfaceVariant else c.onSurface, BodySize, BodyLine, 2, Modifier.fillMaxWidth(), FontWeight.Medium)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val yes = ask.yes ?: stringResource(if (ask.tapOnly) R.string.car_approve else R.string.car_yes)
        val no = ask.no ?: stringResource(R.string.car_cancel)
        val stacks = maxHeight >= PanelStacks
        val each = if (!stacks) AnswerShort else if (ask.canYes) (maxWidth - Gap) / 2 else maxWidth
        // C-2.2: the words with their mark when both fit whole, else the tick and the cross alone (their names kept for TalkBack).
        val words = answerFits(listOfNotNull(yes.takeIf { ask.canYes }, no), each)
        // T-5: the row grows with the text size; both buttons keep one height.
        if (stacks) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AskWords(ask, Modifier.weight(1f).fillMaxWidth())
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                if (ask.canYes) AnswerButton(yes, true, words, a.yes, Modifier.weight(1f).fillMaxHeight())
                AnswerButton(no, false, words, a.cancel, Modifier.weight(1f).fillMaxHeight())
            }
        } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
            AskWords(ask, Modifier.weight(1f).fillMaxHeight())
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                if (ask.canYes) AnswerButton(yes, true, words, a.yes, Modifier.width(AnswerShort).fillMaxHeight())
                AnswerButton(no, false, words, a.cancel, Modifier.width(AnswerShort).fillMaxHeight())
            }
        }
    }
}

/** Whether every one of [words] shows whole, on at most two lines, beside its mark in a button [width] wide. */
@Composable
private fun answerFits(words: List<String>, width: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    // Material's Button sets labelLarge under its words: measured in the same style.
    val style = MaterialTheme.typography.labelLarge.merge(TextStyle(fontSize = BodySize, lineHeight = BodyLine, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center))
    val room = with(LocalDensity.current) { (width - Gap * 3 - AnswerIcon).roundToPx() }
    return room > 0 && words.all { whole(measurer.measure(it, style, TextOverflow.Clip, maxLines = 2, constraints = Constraints(maxWidth = room)), it) }
}

/** No line cut off and no word split between two lines. */
private fun whole(l: TextLayoutResult, text: String): Boolean = !l.didOverflowHeight && !l.didOverflowWidth &&
    (0 until l.lineCount - 1).none { val e = l.getLineEnd(it); e in 1 until text.length && text[e - 1].isLetterOrDigit() && text[e].isLetterOrDigit() }

/** Yes (or Approve, or the card's own word) with a tick on the tonal fill; Cancel with a cross on the neutral one (C-2.2). */
@Composable
private fun AnswerButton(text: String, yes: Boolean, label: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Button(onClick = onClick, modifier = modifier.heightIn(min = Target).semantics { contentDescription = text }, shape = Corner,
        contentPadding = PaddingValues(horizontal = Gap, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (yes) c.secondaryContainer else c.surfaceContainerHighest,
            contentColor = if (yes) c.onSecondaryContainer else c.onSurface)) {
        Icon(if (yes) RIcons.Tick else RIcons.Close, null, modifier = Modifier.size(AnswerIcon))
        if (label) {
            Spacer(Modifier.width(Gap))
            Text(text, fontSize = BodySize, lineHeight = BodyLine, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What Robot said about a tap it refused, in the slot for a few seconds. */
@Composable
private fun SaidLine(said: String) = WholeWords(said, MaterialTheme.colorScheme.onSurface, BodySize, BodyLine, 2, weight = FontWeight.Medium)

/** A card's words: two lines as before, or the whole card, its picture first, scrolled in the pane (fix-car-long-card). */
@Composable
private fun AskWords(ask: CarAskUi, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    // T-2: one node, a polite live region, so TalkBack says the question as it comes without moving there; Yes and Cancel follow.
    val said = modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
    if (ask.whole && ask.picture == null) return WholeWords(ask.text, c.onSurface, BodySize, BodyLine, 2, said, FontWeight.Medium)
    Column(said.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ask.picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 160.dp), contentScale = ContentScale.Fit) }
        Text(ask.text, color = c.onSurface, fontSize = BodySize, lineHeight = BodyLine, fontWeight = FontWeight.Medium)
    }
}

/** A list or a question where the panels were; the row stays under it, and the map beside it stays clear. */
@Composable
private fun SheetPanel(sheet: CarSheet, a: CarScreenActions, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val title = stringResource(when (sheet) {
        is CarSheet.Apps -> R.string.car_apps
        is CarSheet.MusicOrPodcasts -> R.string.car_music_or_podcasts
        is CarSheet.ChooseMusic -> R.string.car_music_choose
    })
    Panel(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Gap)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = c.onSurface, fontSize = HeadSize, lineHeight = 34.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Tile(stringResource(R.string.car_close), RIcons.Close, a.closeSheet, Modifier.width(Target))
            }
            when (sheet) {
                is CarSheet.Apps -> if (sheet.apps.isEmpty()) {
                    Text(stringResource(R.string.car_apps_none), color = c.onSurface, fontSize = BodySize, lineHeight = BodyLine, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    PanelButton(stringResource(R.string.car_apps_add), a.addApps, Modifier.fillMaxWidth().height(Target), RIcons.Add)
                } else AppRows(sheet, sheet.apps, a)
                is CarSheet.ChooseMusic -> if (sheet.apps.isEmpty()) {
                    Text(stringResource(R.string.everyday_music_app_none_found), color = c.onSurface, fontSize = BodySize, lineHeight = BodyLine, maxLines = 3, overflow = TextOverflow.Ellipsis)
                } else AppRows(sheet, sheet.apps, a)
                is CarSheet.MusicOrPodcasts -> BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap)) { TwoApps(sheet, a, Modifier.weight(1f).fillMaxHeight()) }
                    else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Gap)) { TwoApps(sheet, a, Modifier.weight(1f).fillMaxWidth()) }
                }
            }
        }
    }
}

@Composable
private fun TwoApps(sheet: CarSheet.MusicOrPodcasts, a: CarScreenActions, each: Modifier) {
    AppButton(sheet.music, { a.pick(sheet, sheet.music) }, each)
    AppButton(sheet.podcast, { a.pick(sheet, sheet.podcast) }, each)
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AppRows(sheet: CarSheet, apps: List<CarAppRow>, a: CarScreenActions) {
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (app in apps) AppButton(app, { a.pick(sheet, app) }, Modifier.fillMaxWidth().height(Target))
    }
}

/** An app's own icon and its name. */
@Composable
private fun AppButton(app: CarAppRow, onClick: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Button(onClick = onClick, modifier = modifier.heightIn(min = Target).semantics { contentDescription = app.label }, shape = Corner, contentPadding = PaddingValues(horizontal = Inner),
        colors = ButtonDefaults.buttonColors(containerColor = c.surfaceContainerHighest, contentColor = c.onSurface)) {
        if (app.icon != null) {
            Image(app.icon.asImageBitmap(), null, Modifier.size(TileIcon))
            Spacer(Modifier.width(Gap))
        }
        Text(app.label, fontSize = BodySize, lineHeight = BodyLine, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    }
}

/** Split screen isn't on: the whole panel is one target that opens your map beside this screen, filled as the other tiles are. */
@Composable
private fun MapPanel(s: CarScreenState, a: CarScreenActions, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val text = stringResource(if (s.directions) R.string.car_directions else R.string.car_map_open)
    Button(onClick = a.maps, modifier = modifier.semantics { contentDescription = text }, shape = Corner, contentPadding = PaddingValues(Inner),
        colors = ButtonDefaults.buttonColors(containerColor = c.surfaceContainerHigh, contentColor = c.onSurface)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Gap)) {
            Icon(RIcons.Maps, null, tint = c.primary, modifier = Modifier.size(64.dp))
            Text(text, fontSize = HeadSize, lineHeight = 34.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.car_map_hint), color = c.onSurfaceVariant, fontSize = SmallSize, lineHeight = SmallLine, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** [text] on at most [lines] lines, as many as its space holds, stopping at a whole word: Android's own ellipsis stops mid-word. */
@Composable
private fun WholeWords(text: String, color: Color, size: TextUnit, line: TextUnit, lines: Int, modifier: Modifier = Modifier, weight: FontWeight? = null) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(TextStyle(fontSize = size, lineHeight = line, fontWeight = weight))
    BoxWithConstraints(modifier) {
        val (shown, fit) = remember(text, style, constraints.maxWidth, constraints.maxHeight, lines) { cutToFit(measurer, text, style, constraints, lines) }
        Text(shown, color = color, style = style, maxLines = fit, overflow = TextOverflow.Ellipsis)
    }
}

/** What to draw and on how many lines: as many as the height really holds (at least one), measured, since sizes round. */
private fun cutToFit(measurer: TextMeasurer, text: String, style: TextStyle, space: Constraints, lines: Int): Pair<String, Int> {
    fun measure(t: String, n: Int) = measurer.measure(t, style, TextOverflow.Clip, maxLines = n, constraints = Constraints(maxWidth = space.maxWidth))
    val fit = (lines downTo 2).firstOrNull { measure(text, it).multiParagraph.height <= space.maxHeight } ?: 1
    val whole = measure(text, fit)
    if (!whole.hasVisualOverflow) return text to fit
    var end = whole.getLineEnd(whole.lineCount - 1, visibleEnd = true)
    repeat(4) {
        val cut = CarText.cutAtWord(text, end)
        if (!measure(cut, fit).hasVisualOverflow) return cut to fit
        end = cut.length - 2
    }
    return text to fit
}

/**
 * The song is what you came for, so it's the big line, then the artist on its own line, then the app's name above them; what
 * the height doesn't hold goes, in the other order. The name opens the app when there is one.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NowPlaying(m: CarMusicUi, a: CarScreenActions, modifier: Modifier, songSize: TextUnit, songLines: Int, fit: Boolean = false) {
    val c = MaterialTheme.colorScheme
    val ink = if (m.art != null) Color.White else c.onSurface
    val soft = if (m.art != null) ArtSoft else c.onSurfaceVariant
    val open = m.app?.let { stringResource(R.string.car_music_open, it) } ?: stringResource(R.string.car_music_choose)
    // A hold opens the list of music apps, also once one is yours (fix-car-media-pick).
    val tap = Modifier.combinedClickable(onClickLabel = open, onClick = a.openMusic, onLongClickLabel = stringResource(R.string.car_music_choose), onLongClick = a.chooseMusic)
    val songLine = songSize * 1.25f
    BoxWithConstraints(modifier.heightIn(min = RobotTokens.minTouch).then(tap).semantics(mergeDescendants = true) {},
        contentAlignment = Alignment.CenterStart) {
        val (small, big) = with(LocalDensity.current) { SmallLine.toDp() to songLine.toDp() }
        when {
            fit -> FittedSong(m, ink, soft, songSize, constraints)
            m.app == null -> Text(stringResource(R.string.car_music_choose), color = ink, fontSize = songSize, lineHeight = songLine, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            m.song == null -> Text(m.app, color = ink, fontSize = songSize, lineHeight = songLine, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            else -> {
                val artist = m.artist?.takeIf { maxHeight >= big + small }
                val app = m.app.takeIf { maxHeight >= big + small * (if (artist != null) 2 else 1) }
                Column(Modifier.fillMaxWidth()) {
                    if (app != null) Text(app, color = soft, fontSize = SmallSize, lineHeight = SmallLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    WholeWords(m.song, ink, songSize, songLine, songLines, Modifier.weight(1f, fill = false), FontWeight.Medium)
                    if (artist != null) Text(artist, color = soft, fontSize = SmallSize, lineHeight = SmallLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * The short panels, where the height is what's short: the whole name, on as many lines as the panel holds, at the largest
 * size that does it, with the artist and the app's name only where they leave it readable. A name too long even at
 * [SongFloor] stops at a word, as everywhere else.
 */
@Composable
private fun FittedSong(m: CarMusicUi, ink: Color, soft: Color, start: TextUnit, space: Constraints) {
    val name = m.song ?: m.app ?: stringResource(R.string.car_music_choose)
    val artist = m.artist.takeIf { m.song != null }
    val app = m.app.takeIf { m.song != null }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(TextStyle(fontWeight = FontWeight.Medium))
    val (extras, size) = remember(name, artist, app, style, space.maxWidth, space.maxHeight, density) {
        with(density) {
            val sizes = (generateSequence(start.toPx()) { it * 0.9f }.takeWhile { it > SongFloor.toPx() } + SongFloor.toPx()).map { it.toSp() }.toList()
            val line = SmallLine.toPx()
            fun fits(s: TextUnit, lines: Int) = measurer.measure(name, style.copy(fontSize = s, lineHeight = s * 1.25f), TextOverflow.Clip,
                constraints = Constraints(maxWidth = space.maxWidth)).multiParagraph.height <= space.maxHeight - lines * line
            when {
                artist != null && app != null && fits(sizes.first(), 2) -> 2 to sizes.first()
                artist != null || app != null -> sizes.firstOrNull { it >= SmallSize && fits(it, 1) }?.let { 1 to it }
                else -> null
            } ?: (0 to (sizes.firstOrNull { fits(it, 0) } ?: sizes.last()))
        }
    }
    Column(Modifier.fillMaxWidth()) {
        if (app != null && (extras == 2 || (extras == 1 && artist == null))) Text(app, color = soft, fontSize = SmallSize, lineHeight = SmallLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
        WholeWords(name, ink, size, size * 1.25f, 10, Modifier.weight(1f, fill = false), FontWeight.Medium)
        if (artist != null && extras >= 1) Text(artist, color = soft, fontSize = SmallSize, lineHeight = SmallLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The app's icon when the song has no picture of its own (the picture is the card's background, [Panel]). */
@Composable
private fun Picture(m: CarMusicUi, modifier: Modifier) {
    val icon = m.icon?.takeIf { m.art == null } ?: return
    Image(icon.asImageBitmap(), null, modifier.clip(Corner), contentScale = ContentScale.Fit)
}

@Composable
private fun MediaBig(m: CarMusicUi, a: CarScreenActions) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val roomy = maxHeight >= MediaRoomy
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Gap)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val w = maxWidth
                val h = maxHeight
                val tall = h > w * 1.2f
                when {
                    m.art != null || m.icon == null -> NowPlaying(m, a, Modifier.fillMaxSize(), HeadSize, 4)
                    tall -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Gap)) {
                        Picture(m, Modifier.size(min(w, h - ArtWords - Gap).coerceAtLeast(ArtSmall)))
                        NowPlaying(m, a, Modifier.weight(1f).fillMaxWidth(), HeadSize, 3)
                    }
                    else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
                        Picture(m, Modifier.size(min(h, w * 0.45f)))
                        NowPlaying(m, a, Modifier.weight(1f).fillMaxHeight(), HeadSize, 4)
                    }
                }
            }
            Controls(m, a, Modifier.fillMaxWidth(), if (roomy) 112.dp else 88.dp, if (roomy) 56.dp else 48.dp)
        }
    }
}

/** The app's icon small, beside the song, when the song has no picture. */
@Composable
private fun SongBeside(m: CarMusicUi, a: CarScreenActions, modifier: Modifier, lines: Int, fit: Boolean) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
        Picture(m, Modifier.size(ArtSmall))
        NowPlaying(m, a, Modifier.weight(1f), BodySize, lines, fit)
    }
}

@Composable
private fun MediaSmall(m: CarMusicUi, a: CarScreenActions, inSplit: Boolean, turn: CarTurnUi? = null, said: String = "") {
    val busy = turn != null || said.isNotEmpty()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxHeight >= PanelStacks) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) TurnOrSaid(turn, said, a, Modifier.weight(1f).fillMaxWidth())
                else SongBeside(m, a, Modifier.weight(1f).fillMaxWidth(), 1, inSplit)
                Controls(m, a, Modifier.fillMaxWidth(), Target, 40.dp)
            }
        } else {
            // The smallest split: the name has only this much width, so even the app's icon gives it up.
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
                if (busy) TurnOrSaid(turn, said, a, Modifier.weight(1f).fillMaxHeight())
                else NowPlaying(m, a, Modifier.weight(1f), BodySize, 2, inSplit)
                Controls(m, a, Modifier.weight(1.4f), Target, 36.dp)
            }
        }
    }
}

/** The song's place in the media player while a turn's words or a refusal hold it (C-2.3). */
@Composable
private fun TurnOrSaid(turn: CarTurnUi?, said: String, a: CarScreenActions, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.CenterStart) { if (turn != null) TurnLines(turn, a) else SaidLine(said) }
}

@Composable
private fun Controls(m: CarMusicUi, a: CarScreenActions, modifier: Modifier, height: Dp, icon: Dp) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Control(R.string.car_music_previous, RIcons.SkipPrevious, a.previous, Modifier.weight(1f), height, icon)
        if (m.playing) Control(R.string.car_music_pause, RIcons.Pause, a.playPause, Modifier.weight(1f), height, icon)
        else Control(R.string.car_music_play, RIcons.Play, a.playPause, Modifier.weight(1f), height, icon)
        Control(R.string.car_music_next, RIcons.SkipNext, a.next, Modifier.weight(1f), height, icon)
    }
}

@Composable
private fun Control(res: Int, icon: ImageVector, onClick: () -> Unit, modifier: Modifier, height: Dp, iconSize: Dp) {
    val c = MaterialTheme.colorScheme
    val text = stringResource(res)
    Button(onClick = onClick, modifier = modifier.height(height).semantics { contentDescription = text }, shape = Corner,
        colors = ButtonDefaults.buttonColors(containerColor = c.surfaceContainerHighest, contentColor = c.onSurface), contentPadding = PaddingValues(4.dp)) {
        Icon(icon, null, modifier = Modifier.size(iconSize))
    }
}

/** A button inside a panel: the media buttons' fill, a name that may take two lines. */
@Composable
private fun PanelButton(text: String, onClick: () -> Unit, modifier: Modifier, icon: ImageVector? = null, tight: Boolean = false, label: Boolean = true) {
    val c = MaterialTheme.colorScheme
    // Tight (a narrow button in a row of several): no icon, little padding and the small size, so a word reads whole on two lines.
    Button(onClick = onClick, modifier = modifier.heightIn(min = Target).semantics { contentDescription = text }, shape = Corner, contentPadding = PaddingValues(horizontal = if (tight) 4.dp else Gap, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(containerColor = c.surfaceContainerHighest, contentColor = c.onSurface)) {
        if (icon != null && (!tight || !label)) {
            Icon(icon, null, modifier = Modifier.size(32.dp))
            if (label) Spacer(Modifier.width(Gap))
        }
        // No label (a narrow button in large text): the icon alone, its name kept for TalkBack, as the swap tile at that size.
        if (label) Text(text, fontSize = if (tight) SmallSize else BodySize, lineHeight = if (tight) SmallLine else BodyLine, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * car-directions-2: your next turn while your maps app navigates (its arrow, the distance large, the street in whole words,
 * and the Maps button), else your places: Home and Work when saved, Nearest gas, and Maps when neither is saved.
 */
@Composable
private fun DirectionsInfo(s: CarScreenState, a: CarScreenActions) {
    val t = s.nextTurn
    val line = s.directionText
    when {
        t != null && s.layout.turnNow(true, s.locked, t.public, s.mapsCloses) -> NextTurnView(t, s, a)
        // The Directions panel's line (DirectionsPanelTap), from the same notification as the turn: over the lock screen only
        // when that notice is public; with no turn known nothing says it is, so the line waits (c14c-E1).
        line != null && (!s.locked || t?.public == true) -> DirectionsLine(line, s, a)
        // Your places; with Real-time off, how to allow it beside them where there's room, never in their place (c14c-B2).
        !s.directionsRealtime -> PlacesWithHint(s, a)
        else -> PlacesRow(s, a)
    }
}

/** 1.4, the Directions panel: your maps app's line from its notification (people.DirectionsPanelTap). */
@Composable
private fun DirectionsLine(line: String, s: CarScreenState, a: CarScreenActions) {
    val c = MaterialTheme.colorScheme
    val button = stringResource(if (s.directions) R.string.car_directions else R.string.car_maps)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        when {
            maxHeight >= PanelStacks -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    WholeWords(line, c.onSurface, BodySize, BodyLine, 3, weight = FontWeight.Medium)
                }
                PanelButton(button, a.maps, Modifier.fillMaxWidth().height(Target), RIcons.Maps)
            }
            else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
                WholeWords(line, c.onSurface, BodySize, BodyLine, 3, Modifier.weight(1f), FontWeight.Medium)
                PanelButton(button, a.maps, Modifier.weight(1f).height(Target), RIcons.Maps)
            }
        }
    }
}

private val TurnSize = 40.sp
private val TurnLine = 46.sp
// A short slot (the half screen's): the distance smaller, so the street still has a line under it.
private val TurnSizeShort = 26.sp
private val TurnLineShort = 30.sp

@Composable
private fun NextTurnView(t: CarNextTurn, s: CarScreenState, a: CarScreenActions) {
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val h = maxHeight
    val tall = with(LocalDensity.current) { h >= TurnLine.toDp() + BodyLine.toDp() }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
        // The app's own arrow, tinted to the screen's text so it reads on light and dark alike.
        t.arrow?.let { Image(it.asImageBitmap(), stringResource(R.string.car_turn_arrow), Modifier.size(minOf(Target, h)), colorFilter = ColorFilter.tint(c.onSurface)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(t.distance, color = c.onSurface, fontSize = if (tall) TurnSize else TurnSizeShort, lineHeight = if (tall) TurnLine else TurnLineShort,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (t.street.isNotEmpty()) WholeWords(t.street, c.onSurface, if (tall) BodySize else SmallSize, if (tall) BodyLine else SmallLine, 2,
                Modifier.weight(1f, fill = false), FontWeight.Medium)
        }
        // Today's way back to your map, where it shows today: here only when the fourth button isn't the one that becomes it.
        if (s.back == CarBeside.Back.INFO) Tile(mapLabel(s), RIcons.Maps, a.maps, Modifier.width(Target))
    }
    }
}

@Composable
private fun PlacesRow(s: CarScreenState, a: CarScreenActions) {
    val n = if (s.places.home || s.places.work) 1 + (if (s.places.home) 1 else 0) + (if (s.places.work) 1 else 0) else 2
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // Narrow buttons (a phone's width, or three beside the swap): tight, so "Domicile" and "Back to map" read in full.
    val per = (maxWidth - Gap * (n - 1)) / n
    val tight = per < PlaceWide
    // Too narrow for "Back to map" in large text: the Map button keeps its icon alone.
    val mapLabelFits = per >= PlaceWide * 0.75f * LocalDensity.current.fontScale
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
        val b = Modifier.weight(1f).fillMaxHeight()
        if (s.places.home) PanelButton(stringResource(R.string.car_home), a.home, b, tight = tight)
        if (s.places.work) PanelButton(stringResource(R.string.car_work), a.work, b, tight = tight)
        PanelButton(stringResource(R.string.car_gas_nearest), a.gas, b, tight = tight)
        if (!s.places.home && !s.places.work) PanelButton(mapLabel(s), a.maps, b, RIcons.Maps, tight, mapLabelFits)
    }
    }
}

/**
 * Real-time off: how to allow it above your places in a slot that stacks (PanelStacks, as the panel's line); a shorter one
 * keeps the places alone (c14c-B2). The sentence shows whole: the body size, else the small one, else its short form, as
 * measured in the room the places row leaves; where none fits, the places alone.
 */
@Composable
private fun PlacesWithHint(s: CarScreenState, a: CarScreenActions) {
    val c = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current
    val styles = listOf(TextStyle(fontSize = BodySize, lineHeight = BodyLine), TextStyle(fontSize = SmallSize, lineHeight = SmallLine)).map(base::merge)
    val hints = listOf(stringResource(R.string.car_directions_realtime), stringResource(R.string.car_directions_realtime_short))
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = constraints.maxHeight - with(LocalDensity.current) { HintGap.roundToPx() + Target.roundToPx() }
        val hint = remember(hints, styles, constraints.maxWidth, room) {
            hints.flatMap { t -> styles.map { t to it } }.firstOrNull { (t, st) ->
                measurer.measure(t, st, constraints = Constraints(maxWidth = constraints.maxWidth)).size.height <= room
            }
        }
        if (maxHeight < PanelStacks || hint == null) PlacesRow(s, a)
        else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(HintGap)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                Text(hint.first, color = c.onSurface, style = hint.second)
            }
            Box(Modifier.fillMaxWidth().height(Target)) { PlacesRow(s, a) }
        }
    }
}

private val HintGap = 8.dp

// Below this a place button drops its icon and padding (PanelButton's tight).
private val PlaceWide = 160.dp

/** No message: a line that says why. */
@Composable
private fun messagesLine(n: CarMessagesNow): String = stringResource(when (n.state) {
    CarMessagesNow.State.OFF -> R.string.car_messages_off
    CarMessagesNow.State.LOCKED -> R.string.car_messages_locked
    else -> R.string.car_messages_none
})

@Composable
private fun OpenMessageSettings(a: CarScreenActions, modifier: Modifier) {
    PanelButton(stringResource(R.string.car_messages_open), a.messageSettings, modifier)
}

@Composable
private fun MessageLine(l: CarMessageLine, locked: Boolean, lines: Int) {
    val c = MaterialTheme.colorScheme
    // T-4: one stop for TalkBack, who and the whole text, though the screen shows it cut; each part says itself in full.
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(l.who, Modifier.semantics { contentDescription = l.who }, color = c.onSurface, fontSize = BodySize, lineHeight = BodyLine, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val text = l.text
        val scam = l.scam?.render(AppLanguage.langs(LocalContext.current)) // the same scam line as every other reading
        if (text != null && scam != null) Text(scam, Modifier.semantics { contentDescription = scam }, color = c.error, fontSize = SmallSize, lineHeight = BodyLine, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (text != null) WholeWords(text, c.onSurface, BodySize, BodyLine, lines, Modifier.semantics { contentDescription = text })
        else {
            val none = stringResource(if (locked) R.string.car_message_locked else R.string.car_message_no_text)
            Text(none, Modifier.semantics { contentDescription = none }, color = c.onSurfaceVariant, fontSize = SmallSize, lineHeight = BodyLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The information panel's latest message. It shows a message: there is no way to send from here. */
@Composable
private fun LatestMessage(n: CarMessagesNow, a: CarScreenActions) {
    val l = n.lines.firstOrNull()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val off = n.state == CarMessagesNow.State.OFF
        val room = with(LocalDensity.current) { ((maxHeight - BodyLine.toDp()) / BodyLine.toDp()).toInt() }
        when {
            l != null -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) { MessageLine(l, n.locked, room.coerceIn(1, 3)) }
            off && maxHeight >= PanelStacks -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) { NoticeLine(messagesLine(n)) }
                OpenMessageSettings(a, Modifier.fillMaxWidth().height(Target))
            }
            off -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { NoticeLine(messagesLine(n)) }
                OpenMessageSettings(a, Modifier.weight(1.3f).height(Target))
            }
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { NoticeLine(messagesLine(n)) }
        }
    }
}

@Composable
private fun NoticeLine(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = BodySize, lineHeight = BodyLine, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

/** The large panel with no message: what's going on in large type, as the map panel has it, and the way to fix it when there's one. */
@Composable
private fun MessagesNotice(n: CarMessagesNow, a: CarScreenActions) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Gap, Alignment.CenterVertically)) {
        Icon(if (n.state == CarMessagesNow.State.LOCKED) RIcons.Lock else RIcons.Message, null, tint = c.onSurfaceVariant, modifier = Modifier.size(64.dp))
        Text(messagesLine(n), color = c.onSurface, fontSize = HeadSize, lineHeight = 34.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (n.state == CarMessagesNow.State.OFF) OpenMessageSettings(a, Modifier.fillMaxWidth().height(Target))
    }
}

/** The large panel's newest conversations, as many as fit. To reply you tap Talk, and the usual read-back and yes applies. */
@Composable
private fun MessagesList(n: CarMessagesNow, a: CarScreenActions) {
    val c = MaterialTheme.colorScheme
    if (n.lines.isEmpty()) return MessagesNotice(n, a)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val line = with(LocalDensity.current) { BodyLine.toDp() }
        val hint = with(LocalDensity.current) { SmallLine.toDp() } * 2 + Gap
        fun height(threads: Int, lines: Int) = line * ((1 + lines) * threads) + (Gap * 2 + 1.dp) * (threads - 1)
        val lines = if (height(n.lines.size, 2) <= maxHeight) 2 else 1
        val shown = (n.lines.size downTo 1).firstOrNull { height(it, lines) <= maxHeight } ?: 1
        val hinted = !n.locked && height(shown, lines) + hint <= maxHeight
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Gap)) {
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gap)) {
                n.lines.take(shown).forEachIndexed { i, l ->
                    if (i > 0) HorizontalDivider(color = c.outlineVariant)
                    Column(Modifier.fillMaxWidth()) { MessageLine(l, n.locked, lines) }
                }
            }
            if (hinted) Text(stringResource(R.string.car_messages_reply_hint), color = c.onSurfaceVariant, fontSize = SmallSize, lineHeight = SmallLine, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Always there, always this height: Talk first and wider, the one you chose, Apps and Settings. Icons only; each says its name to a screen reader. */
@Composable
private fun FixedRow(s: CarScreenState, a: CarScreenActions) {
    val swap = s.swap
    val (fourthText, fourthIcon) = when {
        s.back == CarBeside.Back.FOURTH -> mapLabel(s) to RIcons.Maps
        swap is CarMusicChoice.Open -> swap.app.label to swapPlaceholder
        swap is CarMusicChoice.Ask -> stringResource(R.string.car_fourth_music_short) to RIcons.Play
        else -> fourthLook(s.layout.fourth, s.directions)
    }
    val picture = if (swap != null) s.swapIcon.takeIf { swap is CarMusicChoice.Open } else s.fourthIcon.takeIf { s.back != CarBeside.Back.FOURTH && s.layout.fourth is CarFourth.App }
    Row(Modifier.fillMaxWidth().height(Target), horizontalArrangement = Arrangement.spacedBy(Gap)) {
        TalkTile(s.turn, s.trusted, a.talk, Modifier.weight(TalkWeight))
        Tile(fourthText, fourthIcon, a.fourth, Modifier.weight(1f), picture = picture)
        Tile(stringResource(R.string.car_apps), RIcons.Apps, a.apps, Modifier.weight(1f))
        Tile(stringResource(R.string.car_settings), RIcons.Settings, a.settings, Modifier.weight(1f))
    }
}

/** The way back to your map: "Back to map" when Robot opened the route. */
@Composable
private fun mapLabel(s: CarScreenState): String = stringResource(if (s.directions) R.string.car_directions else R.string.car_map)

@Composable
private fun fourthLook(f: CarFourth, directions: Boolean): Pair<String, ImageVector> = when (f) {
    is CarFourth.App -> f.app.label to RIcons.Apps
    // Never shown: a switch always has its swap (CarBeside.swap), which the button shows instead; the sealed `when` needs it.
    is CarFourth.Switch -> f.first.label to swapPlaceholder
    is CarFourth.Action -> when (f.action) {
        CarAction.MUSIC_APP -> stringResource(R.string.car_fourth_music_short) to RIcons.Play
        CarAction.MAPS -> stringResource(if (directions) R.string.car_directions else R.string.car_maps) to RIcons.Maps
        CarAction.NAVIGATE_HOME -> stringResource(R.string.car_navigate_home) to RIcons.Navigate
    }
}

/** Before your music app's icon loads, the Maps button's swap shows the apps icon, as the button set to an app does: Play would read as "play". */
internal val swapPlaceholder: ImageVector get() = RIcons.Apps

/**
 * polish-car-2 C-2.1 and T-1: Talk says what Robot is doing at a glance. A ring round the mic while it listens, an open
 * ring while it works, Stop while it speaks (a tap stops it), a mark after a problem. TalkBack hears "Talk" in every
 * state, the state after it, and "Stop" as the tap's action while Robot speaks. In dark, the container pair: a bright
 * primary block would be the brightest thing on a night screen (C-1.3).
 */
@Composable
private fun TalkTile(turn: CarTurnUi?, trusted: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < 0.5f
    val fill = if (dark) c.primaryContainer else c.primary
    val ink = if (dark) c.onPrimaryContainer else c.onPrimary
    val state = turn?.state
    val name = stringResource(R.string.car_talk)
    val stop = stringResource(R.string.panel_stop)
    // Round c: while a turn runs (a card included) a tap ends it (CarModeActivity's talk), so TalkBack offers Stop.
    val ends = turn?.ask != null || (state != null && state != CarTurnState.PROBLEM)
    val said = when (state) {
        CarTurnState.LISTENING -> stringResource(R.string.car_listening)
        CarTurnState.WORKING -> stringResource(R.string.car_working)
        CarTurnState.SPEAKING -> stringResource(R.string.car_speaking)
        CarTurnState.PROBLEM, null -> null
    }
    // Android's remove-animations setting: the mark changes at once.
    val ctx = LocalContext.current
    val motion = remember(ctx) { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
    // While a card waits, its question is the one live node (T-2).
    Box(modifier.height(Target).clip(Corner).background(fill)
        .clickable(onClickLabel = stop.takeIf { ends }, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = name }.liveState(said, live = turn?.ask == null),
        contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            Crossfade(state, animationSpec = if (motion) tween(TalkMotionMs) else snap(), label = "talk") { TalkMark(it, ink) }
            if (trusted) Icon(RIcons.Key, stringResource(R.string.car_unlocked_on), tint = ink, modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 4.dp).size(20.dp))
        }
    }
}

/** Talk's mark for [state], still: each reads in a single frame, with or without motion. */
@Composable
private fun TalkMark(state: CarTurnState?, ink: Color) {
    Box(Modifier.size(TalkRing), contentAlignment = Alignment.Center) {
        Icon(if (state == CarTurnState.SPEAKING) RIcons.Stop else RIcons.Mic, null, modifier = Modifier.size(TileIcon))
        when (state) {
            CarTurnState.LISTENING -> Box(Modifier.fillMaxSize().border(3.dp, ink, CircleShape))
            CarTurnState.WORKING -> Canvas(Modifier.fillMaxSize()) {
                val w = 3.dp.toPx()
                drawArc(ink, -90f, 270f, useCenter = false, topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
            }
            CarTurnState.PROBLEM -> Icon(RIcons.Error, null, modifier = Modifier.align(Alignment.BottomEnd).size(20.dp))
            CarTurnState.SPEAKING, null -> {}
        }
    }
}

/** A button that's only an icon, or an app's own [picture]; [text] is what a screen reader says. */
@Composable
private fun Tile(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier, accent: Boolean = false, picture: Bitmap? = null, more: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    val fill: Color = if (accent) c.primary else c.surfaceContainerHigh
    val ink: Color = if (accent) c.onPrimary else c.onSurface
    Button(onClick = onClick, modifier = modifier.height(Target).semantics { contentDescription = text }, shape = Corner,
        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink), contentPadding = PaddingValues(horizontal = 4.dp)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (picture != null) Image(picture.asImageBitmap(), null, Modifier.size(TileIcon))
            else Icon(icon, null, modifier = Modifier.size(TileIcon))
            more()
        }
    }
}
