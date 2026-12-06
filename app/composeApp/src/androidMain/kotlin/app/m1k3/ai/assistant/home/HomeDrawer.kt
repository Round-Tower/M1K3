package app.m1k3.ai.assistant.home

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.home.AppEntry
import app.m1k3.ai.domain.home.AppMatcher
import app.m1k3.ai.domain.home.AppSections
import app.m1k3.ai.domain.home.AppSuggestions
import app.m1k3.ai.domain.home.DrawerSettle
import kotlinx.coroutines.launch

/*
 * Every app, A to Z, on a panel that follows the finger: pulled up from the home, pulled back
 * down from the top of the list. A rail of letters on the right jumps to a section.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: HomeScreen.kt's Drawer (Kev + claude-opus-5.5, 2026-12-06), which cut in and out.
 * Context: Kev, 2026-12-06: "more seemless elagant animations of screens". Where it settles
 * when the finger lifts is DrawerSettle (unit-tested). Confidence: 0.6 (drag feel is a Pixel check).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the list is glass over a blurred backdrop where the
 * phone can blur (Kev: "Blurs more - maybe for the apps list but minimal"), near solid where not.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — Kev: "the menu also needs a text search, or easy
 * jumping to a letter - perhaps a suggestions too - depending on usage / recently open". A search
 * field (AppMatcher, as the home's field; Go opens the first match), a row of suggestions on top
 * (AppSuggestions), and the letter rail made plain: wider, brighter, a tick per letter and the
 * letter shown large beside the finger. The rail was there already and went unseen at 10 sp.
 * The keyboard is not raised when the list opens: it would cover half the list (my call).
 * Confidence: 0.6 (seen on an emulator; how the rail feels under a thumb is a Pixel check).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — Kev, an hour on: "Search should be at the bottom
 * too pal, overlaying the list for easy clicking". The field moved from under the title to a bar
 * over the foot of the list; it rides above the keyboard, and the rail stops short of it.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review: the rail's big letter is
 * cleared in a finally, so a list that changes under the finger cannot leave it up.
 */
@Composable
internal fun Drawer(
    all: List<HomeTile>,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
    motion: SlideMotion,
    travelPx: Float,
    glass: Boolean = false,
    modifier: Modifier = Modifier,
    suggested: List<HomeTile> = emptyList(),
    weight: (AppEntry) -> Long = { 0L },
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val byKey = remember(all) { all.associateBy { it.entry.key } }
    val sections = remember(all) { AppSections.group(all.map { it.entry }) }
    // Gone with the panel: the list leaves the screen when it closes, and the search with it.
    var query by remember { mutableStateOf("") }
    val searching = query.isNotBlank()
    val found =
        remember(query, all) {
            if (query.isBlank()) emptyList() else AppMatcher.match(query, all.map { it.entry }, weight).mapNotNull { byKey[it.key] }
        }
    // Where each letter's header sits in the list, for the rail (the suggestions sit ahead of them).
    val lead = if (suggested.isEmpty()) 0 else 1
    val headerIndex =
        remember(sections, lead) {
            var at = lead
            sections.associate { (letter, entries) -> (letter to at).also { at += 1 + entries.size } }
        }
    // The letter under the finger on the rail, shown large while it is held.
    var railLetter by remember { mutableStateOf<Char?>(null) }
    // A panel on its way down takes the keyboard with it.
    val lowered by remember(motion) { derivedStateOf { motion.progress < 0.98f } }
    LaunchedEffect(lowered) { if (lowered) focus.clearFocus() }

    fun release(velocity: Float) {
        val open = DrawerSettle.opens(motion.progress, velocity)
        motion.settle(open)
        on.onDrawer(open)
    }
    // The list scrolls only once the panel is fully up; pulling down at its top lowers the panel.
    val pull =
        remember(motion, travelPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || motion.progress >= 1f) return Offset.Zero
                    motion.dragBy(available.y, travelPx)
                    return Offset(0f, available.y)
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                    motion.dragBy(available.y, travelPx)
                    return Offset(0f, available.y)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (motion.progress >= 1f) return Velocity.Zero
                    release(available.y)
                    return available
                }
            }
        }

    Column(
        modifier
            .fillMaxSize()
            // Over a blurred backdrop the list is glass; with no blur to lean on it stays near solid.
            .background(HomeColors.Black.copy(alpha = if (glass) GLASS_SHADE else SOLID_SHADE))
            // Nothing under the list may be touched through it.
            .pointerInput(Unit) { detectTapGestures { } }
            .systemBarsPadding()
            .padding(start = 24.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .pointerInput(motion, travelPx) {
                        var last = 0f
                        detectVerticalDragGestures(
                            onVerticalDrag = { _, dy ->
                                last = dy
                                motion.dragBy(dy, travelPx)
                            },
                            // No velocity tracker here: the last movement's direction stands in for a flick.
                            onDragEnd = { release(last * 120f) },
                        )
                    }.padding(top = 16.dp, bottom = 12.dp, end = 24.dp),
        ) {
            Text("Apps", style = pixelStyle(20.sp, color = HomeColors.Ink), modifier = Modifier.weight(1f))
            Text(
                "Close",
                style = TextStyle(color = HomeColors.TextSecondary, fontSize = 15.sp),
                modifier = Modifier.clickableFelt(onClickLabel = "Close the app list") { on.onDrawer(false) }.padding(8.dp),
            )
        }
        Box(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                // Room at the foot so the last rows clear the search bar.
                contentPadding = PaddingValues(bottom = SEARCH_ROOM),
                modifier = Modifier.weight(1f).fillMaxHeight().nestedScroll(pull),
            ) {
                if (searching) {
                    if (found.isEmpty()) {
                        item(key = "nothing-found") {
                            Text(
                                "No app matches \u201C${query.trim()}\u201D.",
                                style = TextStyle(color = HomeColors.TextMuted, fontSize = 15.sp),
                                modifier = Modifier.padding(top = 18.dp, end = 24.dp),
                            )
                        }
                    }
                    items(found, key = { it.entry.key }) { tile -> AppRow(tile, on, onLongPress) }
                    return@LazyColumn
                }
                if (suggested.isNotEmpty()) {
                    item(key = "suggested") { SuggestedRow(suggested, on, onLongPress) }
                }
                sections.forEach { (letter, entries) ->
                    item(key = "letter-$letter") {
                        Text(
                            letter.toString(),
                            style = pixelStyle(13.sp, color = HomeColors.TextMuted),
                            modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                        )
                    }
                    entries.mapNotNull { byKey[it.key] }.forEach { tile ->
                        item(key = tile.entry.key) { AppRow(tile, on, onLongPress) }
                    }
                }
                item(key = "links") {
                    Column(Modifier.padding(top = 24.dp, bottom = 28.dp)) {
                        DrawerLink("Look", "Choose the backdrop") { on.onSheet(HomeSheetKind.LOOK) }
                        DrawerLink("Senses", "Choose what M1K3 Home senses") { on.onSheet(HomeSheetKind.SENSES) }
                        DrawerLink("Change home app", "Change home app") { on.onChangeHome() }
                    }
                }
            }
            // The rail: a letter under the finger jumps the list to its section. Hidden while searching.
            if (!searching) {
                Box(
                    Modifier
                        .padding(bottom = SEARCH_ROOM)
                        .width(34.dp)
                        .fillMaxHeight()
                        .clearAndSetSemantics { }
                        .pointerInput(sections, headerIndex) {
                            fun over(y: Float) {
                                val at = AppSections.railIndex(y / size.height, sections.size) ?: return
                                val letter = sections[at].first
                                if (letter == railLetter) return
                                railLetter = letter
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                headerIndex[letter]?.let { index -> scope.launch { listState.scrollToItem(index) } }
                            }
                            awaitEachGesture {
                                // The big letter goes whatever ends the hold, a list that changed
                                // under the finger included (pre-push review, 2026-12-06).
                                try {
                                    val down = awaitFirstDown()
                                    down.consume()
                                    over(down.position.y)
                                    do {
                                        val event = awaitPointerEvent()
                                        event.changes.forEach {
                                            if (it.pressed) {
                                                over(it.position.y)
                                                it.consume()
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                } finally {
                                    railLetter = null
                                }
                            }
                        },
                ) {
                    Column(Modifier.fillMaxSize()) {
                        sections.forEach { (letter, _) ->
                            val held = letter == railLetter
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(
                                    letter.toString(),
                                    style =
                                        TextStyle(
                                            color = if (held) HomeColors.Ink else HomeColors.TextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = if (held) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                )
                            }
                        }
                    }
                }
            }
        }
        // The search sits at the foot of the list, under the thumb, and rides above the keyboard.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(end = 24.dp, bottom = 12.dp)
                    .fillMaxWidth()
                    // Near solid under the field's own tint: the list scrolls behind it.
                    .background(HomeColors.Black.copy(alpha = SEARCH_SHADE), SearchShape)
                    .background(HomeColors.Field, SearchShape)
                    // A tap on the bar's edge is not a tap on the app behind it.
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 16.dp),
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = HomeColors.TextMuted, modifier = Modifier.size(18.dp))
            Box(Modifier.weight(1f).padding(start = 10.dp, top = 16.dp, bottom = 16.dp)) {
                if (query.isEmpty()) Text("Search apps", style = TextStyle(color = HomeColors.TextMuted, fontSize = 16.sp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = HomeColors.Ink, fontSize = 16.sp),
                    cursorBrush = SolidColor(HomeColors.Ink),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { found.firstOrNull()?.let { on.onOpen(it.entry) } }),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search apps" },
                )
            }
            if (query.isNotEmpty()) {
                Text(
                    "Clear",
                    style = TextStyle(color = HomeColors.TextSecondary, fontSize = 14.sp),
                    modifier = Modifier.clickableFelt(onClickLabel = "Clear the search") { query = "" }.padding(8.dp),
                )
            }
        }
        railLetter?.let { letter ->
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 52.dp)
                    .size(76.dp)
                    .background(HomeColors.Card, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(letter.toString(), style = pixelStyle(36.sp, color = HomeColors.Ink))
            }
        }
        }
    }
}

/** One app in the list: its icon and name; a tap opens it, a long press offers more. */
@Composable
private fun AppRow(
    tile: HomeTile,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .opensApp(tile, on, onLongPress)
                .padding(vertical = 10.dp),
    ) {
        AppIcon(tile, 32)
        Spacer(Modifier.width(16.dp))
        Text(tile.entry.label, style = TextStyle(color = HomeColors.Ink, fontSize = 17.sp), modifier = Modifier.weight(1f))
        if (tile.pinned) Text("pinned", style = TextStyle(color = HomeColors.TextMuted, fontSize = 12.sp), modifier = Modifier.padding(end = 12.dp))
    }
}

/** Opened lately, then used most: up to four apps across the top of the list. */
@Composable
private fun SuggestedRow(
    suggested: List<HomeTile>,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
) {
    Column(Modifier.padding(top = 6.dp, bottom = 4.dp)) {
        Text("Suggested", style = pixelStyle(13.sp, color = HomeColors.TextMuted))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            suggested.forEach { tile ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier =
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .opensApp(tile, on, onLongPress)
                            .padding(vertical = 8.dp, horizontal = 2.dp),
                ) {
                    AppIcon(tile, 44)
                    Text(
                        tile.entry.label,
                        style = TextStyle(color = HomeColors.TextSecondary, fontSize = 12.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            repeat(AppSuggestions.LIMIT - suggested.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private val SearchShape = RoundedCornerShape(18.dp)
private const val SEARCH_SHADE = 0.82f

/** The height the search bar takes at the foot of the list, with its margins. */
private val SEARCH_ROOM = 84.dp

@Composable
private fun DrawerLink(
    label: String,
    says: String,
    onClick: () -> Unit,
) {
    Text(
        label,
        style = TextStyle(color = HomeColors.TextSecondary, fontSize = 15.sp),
        modifier = Modifier.clickableFelt(onClickLabel = says, onClick = onClick).padding(vertical = 10.dp),
    )
}
