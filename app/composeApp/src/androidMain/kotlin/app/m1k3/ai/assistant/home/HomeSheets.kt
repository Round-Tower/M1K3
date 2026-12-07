package app.m1k3.ai.assistant.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feelChange
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.home.Durations
import app.m1k3.ai.domain.home.HomeBackdrop
import app.m1k3.ai.domain.home.PlaceAddress
import app.m1k3.ai.domain.home.PlaceHint
import app.m1k3.ai.domain.home.SenseState
import app.m1k3.ai.domain.sound.Touch

/*
 * The panels over the home: Today (the heartbeat, the day's numbers, what is waiting, where
 * the phone is, the phone's state), Senses (the switches) and Look (the backdrop). Each rises
 * from the bottom over a dimmed, stepped-back home, and goes with a tap outside, a pull down
 * on its handle, or Back.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: HomeScreen.kt's Sheet (Kev + claude-opus-5.5, 2026-12-06): two full-screen panels.
 * Context: the launcher's second pass (Kev, 2026-12-06). Confidence: 0.6 (seen on an emulator).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (third pass) — one more panel, for the look-around
 * buttons: switched off it explains its sense, switched on it says what was counted.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the Look panel offers M1K3 Life as the phone's
 * wallpaper (LifeWallpaperService), for the lock screen.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the Here panel shows the place hint (Places.hint):
 * "Allow precise location" under an approximate reading, and for a place named from a rough
 * reading, "Pin it here" or "Somewhere else", which names this spot as a place of its own.
 * From the pre-push review: "Keep approximate" ends the offer, the panel says how sure the
 * reading is, and "Somewhere else" saves nothing on a reading too vague to place the spot.
 */

private val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@Composable
internal fun BoxScope.SheetHost(
    sheet: HomeSheet?,
    on: HomeCallbacks,
    maxHeight: Dp,
) {
    // The panel keeps its last content while it slides away.
    var last by remember { mutableStateOf(sheet) }
    if (sheet != null && sheet != last) last = sheet
    val shown = sheet ?: last

    AnimatedVisibility(visible = sheet != null, enter = fadeIn(tween(220)), exit = fadeOut(tween(260))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(HomeColors.Black.copy(alpha = 0.5f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close") {
                    on.onSheet(null)
                },
        )
    }
    AnimatedVisibility(
        visible = sheet != null,
        enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 380f)) { it },
        exit = slideOutVertically(tween(240)) { it },
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        if (shown != null) SheetCard(shown, on, maxHeight)
    }
}

@Composable
private fun SheetCard(
    sheet: HomeSheet,
    on: HomeCallbacks,
    maxHeight: Dp,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .clip(SheetShape)
            .background(HomeColors.Sheet)
            .pointerInput(Unit) { detectTapGestures { } }
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // The handle: pull it down to close.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        var pulled = 0f
                        detectVerticalDragGestures(
                            onDragStart = { pulled = 0f },
                            onVerticalDrag = { _, dy -> pulled += dy },
                            onDragEnd = { if (pulled > 60f) on.onSheet(null) },
                        )
                    }.padding(top = 10.dp),
        ) {
            Box(Modifier.size(width = 36.dp, height = 4.dp).background(HomeColors.Ink.copy(alpha = 0.25f), CircleShape))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 8.dp)) {
                Text(
                    when (sheet) {
                        is HomeSheet.Day -> "Today"
                        is HomeSheet.Senses -> "Senses"
                        is HomeSheet.Look -> "Look"
                        is HomeSheet.Around ->
                            when (sheet.kind) {
                                HomeSheetKind.NEARBY -> "Nearby"
                                HomeSheetKind.NETWORK -> "Network"
                                else -> "Here"
                            }
                    },
                    style = pixelStyle(20.sp, color = HomeColors.Ink),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Close",
                    style = TextStyle(color = HomeColors.TextSecondary, fontSize = 15.sp),
                    modifier = Modifier.clickableFelt(onClickLabel = "Close") { on.onSheet(null) }.padding(8.dp),
                )
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp)) {
            when (sheet) {
                is HomeSheet.Day -> DaySheet(sheet, on)
                is HomeSheet.Senses -> SensesSheet(sheet, on)
                is HomeSheet.Look -> LookSheet(sheet, on)
                is HomeSheet.Around -> AroundSheet(sheet, on)
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = pixelStyle(13.sp, color = HomeColors.TextSecondary), modifier = Modifier.padding(top = 26.dp, bottom = 8.dp))
}

@Composable
private fun Fact(
    name: String,
    value: String,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Text(name, style = TextStyle(color = HomeColors.TextSecondary, fontSize = 16.sp), modifier = Modifier.weight(1f))
        Text(value, style = TextStyle(color = HomeColors.Ink, fontSize = 16.sp))
    }
}

@Composable
private fun Link(
    label: String,
    says: String,
    onClick: () -> Unit,
) {
    Text(
        label,
        style = TextStyle(color = HomeColors.TextSecondary, fontSize = 15.sp),
        modifier = Modifier.clickableFelt(onClickLabel = says, onClick = onClick).padding(vertical = 8.dp),
    )
}

@Composable
private fun DaySheet(
    sheet: HomeSheet.Day,
    on: HomeCallbacks,
) {
    val card = sheet.card
    if (card != null && !card.invite) {
        HeartbeatStrip(card.levels, card.nowHour, Modifier.height(64.dp))
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            listOf("00", "06", "12", "18").forEach { hour ->
                Text(hour, style = TextStyle(color = HomeColors.TextMuted, fontSize = 11.sp), modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(card.footer, style = TextStyle(color = HomeColors.Ink, fontSize = 16.sp, lineHeight = 22.sp))
        Spacer(Modifier.height(6.dp))
    } else {
        Text(
            "Switch on Screen time in Senses and the day draws itself here: an hour a column, a block a quarter hour.",
            style = TextStyle(color = HomeColors.TextSecondary, fontSize = 15.sp, lineHeight = 21.sp),
        )
    }
    sheet.stats.forEach { (name, value) -> Fact(name, value) }

    if (sheet.topApps.isNotEmpty()) {
        Section("Most used")
        val most = sheet.topApps.maxOf { it.second }.coerceAtLeast(1)
        sheet.topApps.forEach { (app, minutes) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(app, style = TextStyle(color = HomeColors.Ink, fontSize = 16.sp), maxLines = 1, modifier = Modifier.weight(0.9f))
                Box(Modifier.weight(1f).height(6.dp)) {
                    Box(
                        Modifier
                            .fillMaxWidth(minutes / most.toFloat())
                            .height(6.dp)
                            .background(HomeColors.Ink.copy(alpha = 0.6f), CircleShape),
                    )
                }
                Text(
                    Durations.short(minutes),
                    style = TextStyle(color = HomeColors.TextSecondary, fontSize = 14.sp),
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
    }

    if (sheet.waiting.isNotEmpty()) {
        Section("Waiting")
        sheet.waiting.forEach { (kind, count, apps) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                Text("$count $kind", style = TextStyle(color = HomeColors.Ink, fontSize = 16.sp), modifier = Modifier.weight(0.7f))
                Text(apps, style = TextStyle(color = HomeColors.TextSecondary, fontSize = 14.sp), maxLines = 2, modifier = Modifier.weight(1f))
            }
        }
    }

    sheet.here?.let { here ->
        Section("Here")
        Text(
            if (here.name == null) "M1K3 has no name for this place. Name it, and the home learns what you open here from then on." else "This is ${here.name}.",
            style = TextStyle(color = HomeColors.Ink, fontSize = 16.sp, lineHeight = 22.sp),
        )
        Spacer(Modifier.height(10.dp))
        PlaceName(here.name.orEmpty(), on)
    }

    Section("This phone")
    sheet.vitals.forEach { (name, value) -> Fact(name, value) }

    Section("What M1K3 knows")
    sheet.knows.forEach { line ->
        Text(line, style = TextStyle(color = HomeColors.Ink, fontSize = 16.sp, lineHeight = 23.sp), modifier = Modifier.padding(vertical = 4.dp))
    }
    Spacer(Modifier.height(18.dp))
    Link("Senses…", "Choose what M1K3 Home senses") { on.onSheet(HomeSheetKind.SENSES) }
    Link("Look…", "Choose the backdrop") { on.onSheet(HomeSheetKind.LOOK) }
}

/** Here, Nearby or Network: switched off it explains itself; switched on it says what it found. */
@Composable
private fun AroundSheet(
    sheet: HomeSheet.Around,
    on: HomeCallbacks,
) {
    val body = TextStyle(color = HomeColors.Ink, fontSize = 16.sp, lineHeight = 23.sp)
    when (sheet.state) {
        SenseState.OFF -> {
            Text(sheet.about, style = body)
            Spacer(Modifier.height(16.dp))
            AroundAction("Switch on", "Switch this sense on") { on.onSense(sheet.sense, true) }
        }

        SenseState.NEEDS_GRANT -> {
            Text(sheet.about, style = body)
            Spacer(Modifier.height(16.dp))
            AroundAction("Give your OK", "Grant this sense") { on.onGrant(sheet.sense) }
        }

        SenseState.ON -> {
            // "Somewhere else" swaps the field for one that names this spot as a place of its own.
            var elsewhere by remember(sheet.here?.name) { mutableStateOf(false) }
            Text(
                when {
                    sheet.looking -> "Looking…"
                    elsewhere -> PlaceHint.NEW_PLACE_HEADLINE
                    else -> sheet.headline.orEmpty()
                },
                style = TextStyle(color = HomeColors.Ink, fontSize = 20.sp, lineHeight = 27.sp),
            )
            if (!sheet.looking) {
                sheet.lines.forEach { line -> Text(line, style = body, modifier = Modifier.padding(top = 8.dp)) }
            }
            sheet.here?.let { here ->
                Spacer(Modifier.height(14.dp))
                when {
                    !elsewhere -> PlaceName(here.name.orEmpty(), on)

                    sheet.canPlaceNewSpot -> PlaceName("", on, saves = on::onNameNewPlace)

                    // The reading went vague since "Somewhere else" was touched: it can no longer
                    // tell this spot from the place up the road, so nothing is saved on it.
                    else -> Text("The reading is not sure enough to place this spot just now. Give it a moment.", style = body)
                }
            }
            when (val hint = sheet.placeHint) {
                null -> {}

                PlaceHint.AllowPrecise -> {
                    Text(hint.text, style = body, modifier = Modifier.padding(top = 14.dp))
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        AroundAction(PlaceHint.AllowPrecise.LABEL, PlaceHint.AllowPrecise.LABEL) { on.onAllowPrecise() }
                        Link(PlaceHint.AllowPrecise.DECLINE, "Keep approximate location and do not ask again") { on.onKeepApproximate() }
                    }
                }

                is PlaceHint.RoughPlace -> {
                    if (!elsewhere) {
                        Text(hint.text, style = body, modifier = Modifier.padding(top = 14.dp))
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AroundAction(hint.pinLabel, hint.pinLabel) { on.onPinHere() }
                            AroundAction(hint.elsewhereLabel, "This is not ${hint.name}: name this place") { elsewhere = true }
                        }
                    }
                }
            }
            sheet.street?.let { street ->
                val small = TextStyle(color = HomeColors.TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(14.dp))
                when {
                    street.address != null -> {
                        Text(PlaceAddress.shown(street.address), style = body)
                        Link(PlaceAddress.FORGET, "Forget this place's street") { on.onForgetStreet() }
                    }

                    street.looking -> {
                        Text(PlaceAddress.LOOKING, style = body)
                    }

                    else -> {
                        // What leaves the phone, and to whom, is said before the button that does it.
                        Text(PlaceAddress.COST, style = small)
                        Spacer(Modifier.height(10.dp))
                        AroundAction(PlaceAddress.ASK, "Look up the street this place is on") { on.onLookUpStreet() }
                        if (street.failed) Text(PlaceAddress.FAILED, style = small, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            if (sheet.canLook && !sheet.looking) {
                Spacer(Modifier.height(16.dp))
                AroundAction("Look again", "Look around again") { on.onLookAgain(sheet.kind) }
            }
            Spacer(Modifier.height(18.dp))
            Text(sheet.about, style = TextStyle(color = HomeColors.TextMuted, fontSize = 13.sp, lineHeight = 18.sp))
        }
    }
    Spacer(Modifier.height(10.dp))
    Link("Senses…", "Choose what M1K3 Home senses") { on.onSheet(HomeSheetKind.SENSES) }
}

@Composable
private fun AroundAction(
    label: String,
    says: String,
    onClick: () -> Unit,
) {
    Text(
        label,
        style = TextStyle(color = HomeColors.OnChipLit, fontSize = 15.sp),
        modifier =
            Modifier
                .clip(CircleShape)
                .background(HomeColors.ChipLit)
                .clickableFelt(onClickLabel = says, onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

/** A name for where the phone is. Saved on Done or the Save word; saved blank, the name is forgotten. */
@Composable
private fun PlaceName(
    current: String,
    on: HomeCallbacks,
    /** What Done and Save do with the name: rename where the phone is, unless told otherwise. */
    saves: (String) -> Unit = on::onNamePlace,
) {
    var name by remember(current) { mutableStateOf(current) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f)
                .background(HomeColors.Ink.copy(alpha = 0.09f), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            if (name.isEmpty()) Text("Home, work, the café…", style = TextStyle(color = HomeColors.TextMuted, fontSize = 16.sp))
            BasicTextField(
                value = name,
                onValueChange = { name = it.take(HomePrefs.MAX_PLACE_NAME) },
                singleLine = true,
                textStyle = TextStyle(color = HomeColors.Ink, fontSize = 16.sp),
                cursorBrush = SolidColor(HomeColors.Ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { saves(name) }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "A name for this place" },
            )
        }
        Text(
            if (name.isBlank() && current.isNotEmpty()) "Forget" else "Save",
            style = TextStyle(color = HomeColors.Ink, fontSize = 15.sp),
            modifier = Modifier.clickableFelt(onClickLabel = "Save the place's name") { saves(name) }.padding(12.dp),
        )
    }
}

@Composable
private fun SensesSheet(
    sheet: HomeSheet.Senses,
    on: HomeCallbacks,
) {
    Text(
        "Each is off until you switch it on. M1K3 shows a summary here and gives it to an answer only when " +
            "you ask from home. Nothing is saved to memory, and nothing is sent anywhere unless you ask for a pinned place's street.",
        style = TextStyle(color = HomeColors.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp),
    )
    Spacer(Modifier.height(10.dp))
    sheet.rows.forEach { row ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(row.title, style = TextStyle(color = HomeColors.Ink, fontSize = 17.sp))
                Text(row.detail, style = TextStyle(color = HomeColors.TextMuted, fontSize = 13.sp, lineHeight = 18.sp))
                if (row.state == SenseState.NEEDS_GRANT) {
                    Text(
                        "Needs your OK",
                        style = TextStyle(color = HomeColors.Ink, fontSize = 13.sp),
                        modifier = Modifier.padding(top = 4.dp).clickableFelt(onClickLabel = "Grant ${row.title}") { on.onGrant(row.sense) },
                    )
                }
            }
            Switch(
                checked = row.state != SenseState.OFF,
                onCheckedChange = feelChange { checked: Boolean -> on.onSense(row.sense, checked) },
                modifier = Modifier.semantics { contentDescription = row.title },
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        "Switching one off stops M1K3 reading it. The system's own permission stays until you remove it in Settings.",
        style = TextStyle(color = HomeColors.TextMuted, fontSize = 12.sp, lineHeight = 17.sp),
    )
}

@Composable
private fun LookSheet(
    sheet: HomeSheet.Look,
    on: HomeCallbacks,
) {
    Section("Behind everything")
    HomeBackdrop.entries.forEach { choice ->
        val picked = choice == sheet.backdrop
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (picked) HomeColors.Ink.copy(alpha = 0.08f) else Color.Transparent)
                    .clickableFelt(onClickLabel = "Use ${choice.title}", touch = Touch.PICK) { on.onBackdrop(choice) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Box(
                Modifier
                    .size(12.dp)
                    .background(if (picked) HomeColors.Ink else HomeColors.Ink.copy(alpha = 0.18f), RoundedCornerShape(3.dp)),
            )
            Column(Modifier.padding(start = 14.dp)) {
                Text(choice.title, style = TextStyle(color = HomeColors.Ink, fontSize = 17.sp))
                Text(choice.detail, style = TextStyle(color = HomeColors.TextMuted, fontSize = 13.sp, lineHeight = 18.sp))
            }
        }
    }
    if (sheet.backdrop == HomeBackdrop.WALLPAPER) {
        Link("Choose a wallpaper…", "Choose the phone's wallpaper") { on.onChooseWallpaper() }
    }

    Section("The lock screen")
    Text(
        "M1K3 Life can be the phone's wallpaper: Life from M1K3's face, on the lock screen, the home or both. " +
            "It shows nothing of yours, and holds still in battery saver.",
        style = TextStyle(color = HomeColors.Ink, fontSize = 16.sp, lineHeight = 22.sp),
    )
    Link("Set M1K3 Life as wallpaper…", "Set M1K3 Life as the phone's wallpaper") { on.onLifeWallpaper() }

    Section("The face")
    Text(
        "${sheet.face.displayName}. Change it in M1K3, under Settings.",
        style = TextStyle(color = HomeColors.Ink, fontSize = 16.sp, lineHeight = 22.sp),
    )
    Section("Sounds")
    Text(
        if (sheet.sounds) "On, as in M1K3's Settings." else "Off, as in M1K3's Settings.",
        style = TextStyle(color = HomeColors.Ink, fontSize = 16.sp, lineHeight = 22.sp),
    )
    Spacer(Modifier.height(10.dp))
    Link("Open M1K3", "Open M1K3") { on.onOpenM1K3() }
}
