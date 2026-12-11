package app.m1k3.ai.assistant.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.avatar.AvatarState
import app.m1k3.ai.domain.avatar.FacePace
import app.m1k3.ai.assistant.avatar.LifeBackdrop
import app.m1k3.ai.assistant.avatar.LifeSeed
import app.m1k3.ai.assistant.avatar.PhosphorFoxHero
import app.m1k3.ai.assistant.avatar.PixelFaceAvatar
import app.m1k3.ai.assistant.avatar.animationsOff
import app.m1k3.ai.assistant.avatar.powerSaving
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.LocalTouchFeedback
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.avatar.LifeMood
import app.m1k3.ai.domain.avatar.PixelFace
import app.m1k3.ai.domain.avatar.SeasonalLook
import app.m1k3.ai.domain.home.AppEntry
import app.m1k3.ai.domain.home.BriefLine
import app.m1k3.ai.domain.home.HomeBrief
import app.m1k3.ai.domain.home.DayHeartbeat
import app.m1k3.ai.domain.home.DrawerSettle
import app.m1k3.ai.domain.home.HomeBackdrop
import app.m1k3.ai.domain.recorder.RecorderCopy
import app.m1k3.ai.domain.sound.Touch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * M1K3 Home as it is drawn: a backdrop (Life, the phone's wallpaper, or black), the face Kev
 * picked, the clock, the day's heartbeat, who is waiting, the usual and pinned apps, one field.
 * The app list follows the finger up from anywhere; panels rise over a home that steps back.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: HomeScreen.kt (Kev + claude-opus-5.5, 2026-12-06): the first draft's one-field layout.
 * Context: Kev, 2026-12-06: "Conways Game background, more seemless elagant animations of
 * screens, more balanced UI (it's very minimal right now...) - we need 3D avatars too - so the
 * user's pick is reflected, earcons, live wallpaper support". The layout is centred now, with the
 * middle of the screen given to the day. Nothing here may koinInject (the home has no Koin).
 * Confidence: 0.6 (seen on an emulator; the feel, the fox's cost and the sizes are Pixel checks).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the row of pins holds five (starter apps), and the
 * app list stays composed while it is "open", so a pull to the very bottom still ends in closed
 * (the pre-push review's first finding). Confidence 0.6, unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (third pass) — with the keyboard up the home folds
 * whether or not anything is typed (Kev: the field stayed behind the keys; reproduced on the
 * emulator with its soft keyboard switched on, which it never was before). The backdrop blurs
 * behind the app list and panels (HomeBlur). Confidence 0.6: the fold is seen on the emulator.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (fourth pass) — Kev: "sometimes the avatar stops /
 * hangs on the Launcher ... we also need a settings button for M1K3 on the dash". The face takes a
 * pace ([FacePace]) in place of awake-or-frozen, and the dash's row ends in two round buttons,
 * Look and Settings; the row is always there now, and only its last chip shortens. Confidence
 * 0.65: seen on the emulator with the pixel face; the fox at rest is a Pixel check.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the app list is handed its suggestions and the use weights for its search.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review: the pixel face holds still at
 * rest (it has no gentle pace, and drew every frame while the home was in front); the app list's
 * drag no longer recomposes the home (the blur is read in the layer); the place chip is the one
 * that gives way. Confidence 0.6: read and built, not measured on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (polish pass) — the row of count chips is the brief
 * (a line each for people, mail, the rest and the day's places, with "Brief me"); an icon gives
 * under the finger, drawn inside its touch area; an icon that loads late fades in over its letter;
 * the Today card and the brief arrive and leave as themselves. Confidence 0.65: seen on the
 * emulator, 0 frames at rest; the Pixel has not judged the feel.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — the dash gains a record button, which opens M1K3's recorder waiting
 * (Kev: "a button to start it from the launcher, or main chat ui"). Confidence 0.7.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — hands the app list its layout (the grid, HomeDrawer).
 */

private val FieldShape = RoundedCornerShape(22.dp)
private val CardShape = RoundedCornerShape(20.dp)

/** A panel's travel between closed (0) and open (1): follows a finger at once, settles with a spring. */
internal class SlideMotion(
    private val scope: CoroutineScope,
) {
    var progress by mutableFloatStateOf(0f)
        private set
    private var settling: Job? = null

    /** The finger moved [dyPx] (down is positive) over a panel that travels [travelPx]. */
    fun dragBy(
        dyPx: Float,
        travelPx: Float,
    ) {
        settling?.cancel()
        progress = (progress - dyPx / travelPx).coerceIn(0f, 1f)
    }

    fun settle(open: Boolean) {
        val target = if (open) 1f else 0f
        settling?.cancel()
        if (progress == target) return
        settling =
            scope.launch {
                animate(progress, target, animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f)) { value, _ ->
                    progress = value.coerceIn(0f, 1f)
                }
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeContent(
    ui: HomeUi,
    on: HomeCallbacks,
    modifier: Modifier = Modifier,
) {
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }
    val scope = rememberCoroutineScope()
    val drawer = remember(scope) { SlideMotion(scope) }
    LaunchedEffect(ui.drawerOpen) { drawer.settle(ui.drawerOpen) }
    // Shown while open as well as while moving: pulled to the bottom in one drag, the list must
    // stay to hear the finger lift, or "open" is never unset (pre-push review, 2026-12-06).
    val drawerOpen by rememberUpdatedState(ui.drawerOpen)
    val drawerShown by remember { derivedStateOf { drawerOpen || drawer.progress > 0f } }
    val sheetAmount by animateFloatAsState(
        if (ui.sheet != null) 1f else 0f,
        spring(dampingRatio = 0.9f, stiffness = 300f),
        label = "sheet",
    )
    // Each return to the home, its parts settle in one after another.
    val arrival = remember { Animatable(1f) }
    LaunchedEffect(ui.arrival) {
        if (ui.arrival > 0) {
            arrival.snapTo(0f)
            arrival.animateTo(1f, tween(ARRIVE_MS, easing = LinearOutSlowInEasing))
        }
    }
    var seed by remember { mutableStateOf<LifeSeed?>(null) }
    var faceBounds by remember { mutableStateOf<Rect?>(null) }
    val focus = LocalFocusManager.current
    val typing = ui.query.isNotBlank()
    // The keyboard takes over a third of the screen, and the field sits at the bottom: with the
    // keyboard up the home folds to its clock, apps and field, typed into yet or not, so the
    // field always rides above the keys (Kev on the Pixel, 2026-12-06: the field stayed behind them).
    val compact = typing || WindowInsets.isImeVisible

    BoxWithConstraints(modifier.fillMaxSize()) {
        val travelPx = constraints.maxHeight * DRAWER_TRAVEL
        val sheetMax = maxHeight * SHEET_MAX_HEIGHT

        // What is behind softens as the app list or a panel comes over it: the phone's wallpaper
        // through the window (it is another window's pixels), Life and black in this one.
        val glass = behindBlur(ui.backdrop == HomeBackdrop.WALLPAPER) { maxOf(drawer.progress, sheetAmount * SHEET_BLUR) }
        // Read through derived state and in the layer, so a drag of the app list redraws what is
        // behind without recomposing the whole home on every frame (pre-push review, 2026-12-06).
        val lifeSeen by remember { derivedStateOf { drawer.progress < 1f } }
        HomeBackdropLayer(
            ui.backdrop,
            ui.lifeAwake && lifeSeen,
            seed,
            faceBounds.takeIf { ui.face.showsFace && !compact },
            Modifier.then(
                if (ui.backdrop == HomeBackdrop.LIFE && glass) {
                    Modifier.graphicsLayer {
                        val radius = (maxOf(drawer.progress, sheetAmount * SHEET_BLUR) * LIFE_BLUR_DP).dp.toPx()
                        renderEffect = if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Clamp) else null
                        clip = radius > 0.5f
                    }
                } else {
                    Modifier
                },
            ),
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // The home steps back as the app list or a panel comes over it.
                        val back = maxOf(drawer.progress, sheetAmount)
                        alpha = 1f - drawer.progress
                        scaleX = 1f - STEP_BACK * back
                        scaleY = scaleX
                        translationY = -drawer.progress * 40.dp.toPx()
                    }.pointerInput(Unit) {
                        detectTapGestures { at ->
                            focus.clearFocus()
                            seed = LifeSeed((seed?.tick ?: 0) + 1, at.x / size.width, at.y / size.height)
                            on.onBackdropTouched(at.x, at.y)
                        }
                    }.draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { dy -> drawer.dragBy(dy, travelPx) },
                        onDragStopped = { velocity ->
                            val open = DrawerSettle.opens(drawer.progress, velocity)
                            drawer.settle(open)
                            on.onDrawer(open)
                        },
                    ).systemBarsPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp)
                    .then(if (sheetAmount > 0.01f) Modifier.blur((sheetAmount * 10f).dp) else Modifier),
        ) {
            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
            AnimatedVisibility(
                visible = !compact && ui.face.showsFace,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                HomeFace(ui, on, Modifier.arrive(0, arrival).onGloballyPositioned { faceBounds = it.boundsInRoot() })
            }
            AnimatedContent(
                targetState = ui.time,
                transitionSpec = { fadeIn(tween(500)) togetherWith fadeOut(tween(500)) },
                label = "clock",
                modifier = Modifier.arrive(1, arrival),
            ) { time ->
                Text(
                    time,
                    style = pixelStyle(if (compact) 30.sp else 54.sp, color = HomeColors.Accent),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.semantics { contentDescription = "Time $time" },
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (ui.place == null) ui.date else "${ui.date} · ${ui.place}",
                style = TextStyle(color = HomeColors.TextSecondary, fontSize = 15.sp),
                modifier = Modifier.arrive(1, arrival).clickableFelt(onClickLabel = "Show today") { on.onSheet(HomeSheetKind.DAY) },
            )
            AnimatedVisibility(visible = !compact && ui.pulse.isNotEmpty()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier =
                        Modifier
                            .padding(top = 14.dp)
                            .arrive(2, arrival)
                            .clickableFelt(onClickLabel = "Show today") { on.onSheet(HomeSheetKind.DAY) },
                ) {
                    ui.pulse.take(2).forEach { line ->
                        Text(
                            line,
                            style = TextStyle(color = HomeColors.Ink, fontSize = 17.sp, lineHeight = 24.sp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))

            AnimatedVisibility(
                // Always there when the home is unfolded: the dash's own two buttons need no sense.
                visible = !compact,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(Modifier.arrive(3, arrival)) {
                    // The first reading lands a moment after the home does: the card grows in, it does not pop.
                    // Each keeps what it last drew, so it leaves as itself and not as an empty box.
                    var lastDay by remember { mutableStateOf(ui.day) }
                    ui.day?.let { lastDay = it }
                    AnimatedVisibility(ui.day != null, enter = fadeIn(tween(260)) + expandVertically(tween(260)), exit = fadeOut() + shrinkVertically()) {
                        lastDay?.let { DayCardView(it, on) }
                    }
                    var lastBrief by remember { mutableStateOf(ui.brief) }
                    if (ui.brief.isNotEmpty()) lastBrief = ui.brief
                    AnimatedVisibility(ui.brief.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                        Column {
                            Spacer(Modifier.height(10.dp))
                            Brief(lastBrief, on)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    AroundRow(ui.around, on)
                }
            }
            Spacer(Modifier.weight(0.45f))

            AnimatedContent(
                targetState = typing,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "appsOrRows",
                modifier = Modifier.arrive(4, arrival),
            ) { isTyping ->
                if (isTyping) {
                    SuggestionRows(ui.rows, on, onLongPress = { menuFor = it })
                } else {
                    Column {
                        if (ui.usual.isNotEmpty()) {
                            UsualRow(ui.usualLabel, ui.usual, on, onLongPress = { menuFor = it })
                            Spacer(Modifier.height(16.dp))
                        }
                        PinnedRow(ui.pins, on, onLongPress = { menuFor = it })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Field(ui.query, on, Modifier.arrive(5, arrival))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier
                        .arrive(5, arrival)
                        .padding(top = 10.dp, bottom = 8.dp)
                        .clickableFelt(onClickLabel = "Show all apps") { on.onDrawer(true) },
            ) {
                Box(Modifier.size(width = 36.dp, height = 4.dp).background(HomeColors.Ink.copy(alpha = 0.25f), CircleShape))
                Spacer(Modifier.height(6.dp))
                Text("all apps", style = TextStyle(color = HomeColors.TextMuted, fontSize = 12.sp))
            }
        }

        if (drawerShown) {
            Drawer(
                all = ui.all,
                suggested = ui.suggested,
                weight = ui.weight,
                layout = ui.appListLayout,
                on = on,
                onLongPress = { menuFor = it },
                motion = drawer,
                travelPx = travelPx,
                glass = glass,
                modifier =
                    Modifier.graphicsLayer {
                        alpha = drawer.progress
                        translationY = (1f - drawer.progress) * travelPx
                    },
            )
        }

        SheetHost(ui.sheet, on, sheetMax)

        AppMenu(menuFor, ui, on, onDismiss = { menuFor = null })
    }
}

/** A part of the home settling in: [order] 0 arrives first. */
private fun Modifier.arrive(
    order: Int,
    arrival: Animatable<Float, *>,
): Modifier =
    graphicsLayer {
        val t = ((arrival.value - order * ARRIVE_STAGGER) / ARRIVE_SPAN).coerceIn(0f, 1f)
        alpha = t
        translationY = (1f - t) * 14.dp.toPx()
    }

/** What is behind everything. With the wallpaper showing, a soft shade keeps the words readable. */
@Composable
private fun HomeBackdropLayer(
    backdrop: HomeBackdrop,
    awake: Boolean,
    seed: LifeSeed?,
    keepClearOf: Rect?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val still = remember(context, awake) { animationsOff(context) || powerSaving(context) }
    when (backdrop) {
        HomeBackdrop.LIFE -> {
            Box(modifier.fillMaxSize().background(HomeColors.Black)) {
                LifeBackdrop(mood = LifeMood.REST, animate = awake && !still, dim = LIFE_GLOW, keepClearOf = keepClearOf, seed = seed)
            }
        }

        HomeBackdrop.WALLPAPER -> {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to HomeColors.Black.copy(alpha = 0.50f),
                        0.45f to HomeColors.Black.copy(alpha = 0.22f),
                        1f to HomeColors.Black.copy(alpha = 0.62f),
                    ),
                ),
            )
        }

        HomeBackdrop.PLAIN -> {
            Box(Modifier.fillMaxSize().background(HomeColors.Black))
        }
    }
}

/** The face Kev picked in M1K3's Settings. A tap wakes it; a long press opens M1K3. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeFace(
    ui: HomeUi,
    on: HomeCallbacks,
    modifier: Modifier = Modifier,
) {
    val touch = LocalTouchFeedback.current
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier.combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "Wake M1K3",
                onLongClickLabel = "Open M1K3",
                onLongClick = {
                    touch(Touch.TAP)
                    on.onOpenM1K3()
                },
                onClick = { on.onFaceTouched() },
            ),
    ) {
        if (ui.face.wants3D && ui.inFront) {
            // The home loads no brain, so there is none to wait for; the memory bar still decides.
            PhosphorFoxHero(
                state = AvatarState(),
                brainReady = true,
                animate = ui.facePace != FacePace.STILL,
                // The pixel face has one pace, the display's: at rest it holds still, or it would
                // draw every frame for as long as the home is in front (pre-push review, 2026-12-06).
                fallbackAnimates = ui.facePace == FacePace.LIVELY,
                resting = ui.facePace == FacePace.RESTING,
                // Over the phone's wallpaper the fox stands in the picture: no tube, no dark box.
                crt = !HomeColors.palette.fromPhone,
                modifier = Modifier.fillMaxWidth().height(FOX_HEIGHT.dp).clip(RoundedCornerShape(18.dp)),
            )
        } else {
            Box(Modifier.padding(vertical = 8.dp).size(PIXEL_FACE.dp)) {
                PixelFaceAvatar(state = AvatarState(), animate = ui.facePace == FacePace.LIVELY, modifier = Modifier.fillMaxSize())
                ui.look?.let { SeasonalHat(it, Modifier.fillMaxSize()) }
            }
        }
    }
}

/** The day's heartbeat: a block per quarter hour of screen time, a column an hour, on a line of dots. */
@Composable
internal fun HeartbeatStrip(
    levels: List<Int>,
    nowHour: Int,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.fillMaxWidth().height(46.dp).clearAndSetSemantics { }) {
        val column = size.width / DayHeartbeat.HOURS
        val row = size.height / (DayHeartbeat.LEVELS + 1)
        val side = minOf(column, row) * 0.74f
        val corner = CornerRadius(side * 0.28f)
        for (hour in 0 until DayHeartbeat.HOURS) {
            val x = hour * column + (column - side) / 2f
            val now = hour == nowHour
            // The line the day sits on: a dot an hour, the present one lit.
            val dot = side * 0.34f
            drawRoundRect(
                color =
                    HomeColors.Ink.copy(
                        alpha =
                            if (now) {
                                0.9f
                            } else if (hour < nowHour) {
                                0.22f
                            } else {
                                0.10f
                            },
                    ),
                topLeft = Offset(hour * column + (column - dot) / 2f, size.height - row / 2f - dot / 2f),
                size = Size(dot, dot),
                cornerRadius = CornerRadius(dot * 0.3f),
            )
            for (level in 0 until levels.getOrElse(hour) { 0 }) {
                drawRoundRect(
                    color = HomeColors.Accent.copy(alpha = if (now) 1f else 0.6f),
                    topLeft = Offset(x, size.height - row * (level + 2) + (row - side) / 2f),
                    size = Size(side, side),
                    cornerRadius = corner,
                )
            }
        }
    }
}

@Composable
private fun DayCardView(
    card: DayCard,
    on: HomeCallbacks,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(HomeColors.Card)
            .clickableFelt(onClickLabel = if (card.invite) "Choose what M1K3 Home senses" else "Show today") {
                on.onSheet(if (card.invite) HomeSheetKind.SENSES else HomeSheetKind.DAY)
            }.padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Today", style = pixelStyle(12.sp, color = HomeColors.TextSecondary), modifier = Modifier.weight(1f))
            if (card.headline.isNotEmpty()) Text(card.headline, style = pixelStyle(12.sp, color = HomeColors.Accent))
        }
        Spacer(Modifier.height(8.dp))
        HeartbeatStrip(card.levels, card.nowHour)
        Spacer(Modifier.height(6.dp))
        Text(card.footer, style = TextStyle(color = HomeColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp))
    }
}

/**
 * The brief: who is waiting, the mail, the rest, and where the day has been, a line each
 * (HomeBrief). The line about people is lit. A touch on the lines opens the day; "Brief me"
 * asks M1K3 to say what the phone shows in its own words (an ask, so it wakes the brain). The ask
 * carries the usual facts (TurnFacts), which leave the day's places out on purpose (ADR 0009): the
 * answer cannot speak of the places line.
 */
@Composable
private fun Brief(
    lines: List<BriefLine>,
    on: HomeCallbacks,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(HomeColors.Card)
            .clickableFelt(onClickLabel = "Show what is waiting") { on.onSheet(HomeSheetKind.DAY) }
            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            lines.forEach { line ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (line.lit) HomeColors.Accent else HomeColors.TextMuted))
                    Text(
                        line.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = if (line.lit) HomeColors.Ink else HomeColors.TextSecondary, fontSize = 13.sp),
                    )
                }
            }
        }
        Text(
            BRIEF_ME,
            maxLines = 1,
            style = TextStyle(color = HomeColors.Ink, fontSize = 13.sp),
            modifier =
                Modifier
                    .clip(CircleShape)
                    .background(HomeColors.Chip)
                    .clickableFelt(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Ask M1K3 for a brief") { on.onAsk(HomeBrief.ASK) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
}

private const val BRIEF_ME = "Brief me"

/**
 * The dash's buttons: the ones that look around (where the phone is, what Bluetooth hears, what
 * is on the network), then M1K3's own two at the end, Look and Settings (Kev, 2026-12-06).
 */
@Composable
private fun AroundRow(
    chips: List<AroundChip>,
    on: HomeCallbacks,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // The chips share what the two buttons leave, and shorten their words before they crowd them.
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The place's name is the one label of any length, so its chip is the one that gives
            // way; with no place chip, the last one does.
            val gives = chips.indexOfFirst { it.kind == HomeSheetKind.HERE }.takeIf { it >= 0 } ?: chips.lastIndex
            chips.forEachIndexed { index, chip ->
                val (icon, says) =
                    when (chip.kind) {
                        HomeSheetKind.NEARBY -> Icons.Outlined.Bluetooth to "Show what is nearby"
                        HomeSheetKind.NETWORK -> Icons.Outlined.Wifi to "Show the network"
                        else -> Icons.Outlined.Place to "Show where this is"
                    }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .then(if (index == gives) Modifier.weight(1f, fill = false) else Modifier)
                            .clip(CircleShape)
                            .background(HomeColors.Chip)
                            .clickableFelt(onClickLabel = says) { on.onSheet(chip.kind) }
                            .padding(start = 10.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
                ) {
                    Icon(icon, contentDescription = null, tint = HomeColors.TextSecondary, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(chip.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = HomeColors.Ink, fontSize = 13.sp))
                }
            }
        }
        DashButton(Icons.Outlined.RadioButtonChecked, RecorderCopy.OPEN_SAYS) { on.onRecord() }
        DashButton(Icons.Outlined.Visibility, "Show M1K3 something") { on.onLook() }
        DashButton(Icons.Outlined.Settings, "M1K3's settings") { on.onOpenSettings() }
    }
}

/** A round button on the dash, the chips' height. */
@Composable
private fun DashButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    says: String,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(HomeColors.Chip)
                .clickableFelt(onClickLabel = says, onClick = onClick)
                .semantics { contentDescription = says },
    ) {
        Icon(icon, contentDescription = null, tint = HomeColors.TextSecondary, modifier = Modifier.size(16.dp))
    }
}

/** Where a tile is on screen, kept without a state write (a scrolled row would recompose each frame). */
private class BoundsRef {
    var rect: Rect? = null
}

/** A tap opens the app from where its icon is; a long press shows its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.opensApp(
    tile: HomeTile,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
): Modifier {
    val touch = LocalTouchFeedback.current
    val bounds = remember { BoundsRef() }
    // The icon gives under the finger and springs back: the touch is answered before the app opens.
    // Nothing runs while no finger is down.
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(
        if (pressed) PRESS_SCALE else 1f,
        spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "press",
    )
    // The scale is drawn INSIDE the clickable: outside it the touch area itself would shrink under
    // the finger, and a touch near a row's edge would slide off it and be dropped (pre-push review).
    return this
        .onGloballyPositioned { bounds.rect = it.boundsInWindow() }
        .combinedClickable(
            interactionSource = source,
            indication = androidx.compose.foundation.LocalIndication.current,
            onClickLabel = "Open ${tile.entry.label}",
            onLongClick = { onLongPress(tile.entry) },
            onClick = {
                touch(Touch.TAP)
                on.onOpen(tile.entry, bounds.rect)
            },
        ).graphicsLayer {
            scaleX = press
            scaleY = press
        }
}

@Composable
private fun UsualRow(
    label: String,
    usual: List<HomeTile>,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = TextStyle(color = HomeColors.TextMuted, fontSize = 13.sp), modifier = Modifier.weight(1f))
        usual.forEach { tile ->
            Box(
                Modifier
                    .padding(start = 14.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .opensApp(tile, on, onLongPress)
                    .padding(4.dp),
            ) {
                AppIcon(tile, 30)
            }
        }
    }
}

@Composable
private fun PinnedRow(
    pins: List<HomeTile>,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
) {
    if (pins.isEmpty()) {
        Text(
            "Swipe up for your apps. Long-press one to pin it here.",
            style = TextStyle(color = HomeColors.TextMuted, fontSize = 13.sp),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        pins.forEach { tile ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    // Five share the width; fewer keep their own size, so one pin is not a wide button.
                    (if (pins.size > 4) Modifier.weight(1f) else Modifier.width(72.dp))
                        .clip(RoundedCornerShape(14.dp))
                        .opensApp(tile, on, onLongPress)
                        .padding(vertical = 4.dp),
            ) {
                AppIcon(tile, 46)
                Spacer(Modifier.height(6.dp))
                Text(
                    tile.entry.label,
                    style = TextStyle(color = HomeColors.TextSecondary, fontSize = 12.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SuggestionRows(
    rows: List<HomeRow>,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        rows.forEachIndexed { index, row ->
            // The first row is what Enter does: it alone is lit.
            val lead = index == 0
            val rowModifier =
                Modifier
                    .fillMaxWidth()
                    .background(if (lead) HomeColors.Ink.copy(alpha = 0.08f) else Color.Transparent, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            when (row) {
                is HomeRow.App -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).opensApp(row.tile, on, onLongPress).then(rowModifier),
                    ) {
                        AppIcon(row.tile, 28)
                        Spacer(Modifier.width(14.dp))
                        Text(row.tile.entry.label, style = TextStyle(color = HomeColors.Ink, fontSize = 17.sp))
                    }
                }

                is HomeRow.Ask -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickableFelt(onClickLabel = "Ask M1K3", touch = Touch.SEND) { on.onAsk(row.text) }
                                .then(rowModifier),
                    ) {
                        Text("M1K3", style = pixelStyle(13.sp, color = HomeColors.TextSecondary))
                        Spacer(Modifier.width(14.dp))
                        Text(
                            "Ask “${row.text}”",
                            style = TextStyle(color = HomeColors.Ink, fontSize = 17.sp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Field(
    query: String,
    on: HomeCallbacks,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .background(HomeColors.Field, FieldShape)
                .padding(start = 18.dp, end = 4.dp),
    ) {
        Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
            if (query.isEmpty()) {
                Text("Find an app or ask…", style = TextStyle(color = HomeColors.TextMuted, fontSize = 17.sp))
            }
            BasicTextField(
                value = query,
                onValueChange = on::onQuery,
                singleLine = true,
                textStyle = TextStyle(color = HomeColors.Ink, fontSize = 17.sp),
                cursorBrush = SolidColor(HomeColors.Ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { on.onSubmit() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Find an app or ask M1K3" },
            )
        }
        IconButton(onClick = feel(Touch.QUIET) { on.onTalk() }) {
            Icon(Icons.Filled.Mic, contentDescription = "Talk to M1K3", tint = HomeColors.TextSecondary)
        }
    }
}

@Composable
private fun AppMenu(
    entry: AppEntry?,
    ui: HomeUi,
    on: HomeCallbacks,
    onDismiss: () -> Unit,
) {
    if (entry == null) return
    val pinned = ui.pins.any { it.entry.key == entry.key }
    val full = ui.pins.size >= HomePrefs.MAX_PINS
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            Text(entry.label, style = pixelStyle(14.sp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (pinned || !full) {
                DropdownMenuItem(
                    text = { Text(if (pinned) "Unpin" else "Pin to home") },
                    onClick =
                        feel(Touch.QUIET) {
                            on.onTogglePin(entry)
                            onDismiss()
                        },
                )
            }
            DropdownMenuItem(
                text = { Text("App info") },
                onClick =
                    feel {
                        on.onAppInfo(entry)
                        onDismiss()
                    },
            )
            DropdownMenuItem(
                text = { Text("Uninstall") },
                onClick =
                    feel {
                        on.onUninstall(entry)
                        onDismiss()
                    },
            )
        }
    }
}

/** The look's hat on the face's own grid: its bottom row sits just above the eyes (row 3). */
@Composable
private fun SeasonalHat(
    look: SeasonalLook,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val cell = minOf(size.width / PixelFace.COLS, size.height / PixelFace.ROWS)
        val originX = (size.width - cell * PixelFace.COLS) / 2f
        val originY = (size.height - cell * PixelFace.ROWS) / 2f
        val block = PixelFace.block(cell)
        val firstRow = PixelFace.leftEye.row - SeasonalLook.HAT_ROWS
        for (c in look.hat) {
            val cx = originX + c.col * cell + cell / 2f
            val cy = originY + (firstRow + c.row) * cell + cell / 2f
            drawRoundRect(
                color = if (c.trim) HomeColors.Ink else ChristmasRed,
                topLeft = Offset(cx - block.side / 2f, cy - block.side / 2f),
                size = Size(block.side, block.side),
                cornerRadius = CornerRadius(block.corner, block.corner),
            )
        }
    }
}

/** The Mac's Christmas red (PhosphorTreatment.christmasCalm: 1.0, 0.361, 0.40). */
private val ChristmasRed = Color(red = 1.0f, green = 0.361f, blue = 0.40f)

@Composable
internal fun AppIcon(
    tile: HomeTile,
    sizeDp: Int,
) {
    Box {
        val icon = tile.icon
        // An icon that arrives after its tile fades in over the letter; one already there is just drawn
        // (the animation starts at its target, so a loaded list costs nothing).
        val shownState = animateFloatAsState(if (icon != null) 1f else 0f, tween(ICON_FADE_MS), label = "icon")
        // Only the two ends of the fade recompose the tile; the frames between are drawn in the layers.
        val letter by remember { derivedStateOf { shownState.value < 1f } }
        if (letter) {
            // No icon yet (or none at all): the label's first letter, in the pixel face's ink.
            Box(
                Modifier
                    .size(sizeDp.dp)
                    .graphicsLayer { alpha = 1f - shownState.value }
                    .background(HomeColors.Ink.copy(alpha = 0.10f), RoundedCornerShape(sizeDp.dp / 4)),
                contentAlignment = Alignment.Center,
            ) {
                Text(tile.entry.label.take(1), style = pixelStyle((sizeDp / 2).sp, color = HomeColors.Ink))
            }
        }
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(sizeDp.dp).graphicsLayer { alpha = shownState.value })
        }
        // Something is waiting from this app (the notifications sense, when on).
        if (tile.waiting > 0) {
            Box(Modifier.align(Alignment.TopEnd).size((sizeDp / 5).coerceAtLeast(6).dp).background(HomeColors.Accent, CircleShape))
        }
    }
}

/** How far the app list travels, as a share of the screen's height. */
private const val DRAWER_TRAVEL = 0.55f

/** A panel is at most this much of the screen. */
private const val SHEET_MAX_HEIGHT = 0.88f

/** How much smaller the home gets behind the app list or a panel. */
private const val STEP_BACK = 0.05f

/** The Life field's brightness on the home, against its own at rest: nothing is written over most of it. */
private const val LIFE_GLOW = 1.6f

private const val PIXEL_FACE = 104
private const val FOX_HEIGHT = 176

private const val ARRIVE_MS = 620

/** How far an app's icon gives under a finger. */
private const val PRESS_SCALE = 0.94f
private const val ICON_FADE_MS = 220
private const val ARRIVE_STAGGER = 0.09f
private const val ARRIVE_SPAN = 0.5f
