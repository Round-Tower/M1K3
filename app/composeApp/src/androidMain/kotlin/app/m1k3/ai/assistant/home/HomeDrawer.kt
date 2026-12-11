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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.home.AppEntry
import app.m1k3.ai.domain.home.AppListLayout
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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — Kev: "a grid view on the apps menu would be great".
 * The apps can be a grid of icons, four to a row, and that is the first look; a switch in the
 * header turns it into the list and back, and the pick is kept (HomePrefs). Both are one lazy
 * grid (one column for the list), so the rail, the pull-down and the search work unchanged. The
 * grid flows A to Z with no letter headers (on the emulator, a letter with one app left a row of
 * one icon and three gaps), so the rail lands on a letter's first app (AppListLayoutTest).
 * Search results take the same layout. In the grid a letter's jump brings the row holding its
 * first app to the top, so that row can start with the letter before (the big letter says where
 * you are). The pre-push review: the header's words are buttons of at least 48 dp, a pinned app
 * keeps a mark and says so to TalkBack, and a cell's name may take two lines. Confidence: 0.65 (how the grid reads under a thumb and
 * whether four columns suit every phone width is a Pixel check).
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
    layout: AppListLayout = AppListLayout.GRID,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyGridState()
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
    // What sits ahead of the apps, for the rail: the suggestions, and in the grid the "All apps" label.
    val lead = layout.lead(hasSuggestions = suggested.isNotEmpty())
    val grid = layout == AppListLayout.GRID
    val headerIndex = remember(sections, lead, layout) { AppSections.headerIndex(sections, lead, layout.headers) }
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
            // Names what a tap turns the apps into.
            HeaderButton(layout.switchLabel, layout.switchSays) { on.onAppListLayout(layout.other) }
            HeaderButton("Close", "Close the app list") { on.onDrawer(false) }
        }
        Box(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (grid) GRID_COLUMNS else 1),
                state = listState,
                // Room at the foot so the last rows clear the search bar.
                contentPadding = PaddingValues(bottom = SEARCH_ROOM),
                modifier = Modifier.weight(1f).fillMaxHeight().nestedScroll(pull),
            ) {
                fun LazyGridScope.apps(tiles: List<HomeTile>) =
                    items(tiles, key = { it.entry.key }, contentType = { CELL }) { tile ->
                        if (grid) AppCell(tile, on, onLongPress) else AppRow(tile, on, onLongPress)
                    }
                if (searching) {
                    if (found.isEmpty()) {
                        item(key = "nothing-found", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                "No app matches \u201C${query.trim()}\u201D.",
                                style = TextStyle(color = HomeColors.TextMuted, fontSize = 15.sp),
                                modifier = Modifier.padding(top = 18.dp, end = 24.dp),
                            )
                        }
                    }
                    apps(found)
                    return@LazyVerticalGrid
                }
                if (suggested.isNotEmpty()) {
                    item(key = "suggested", span = { GridItemSpan(maxLineSpan) }) { SuggestedRow(suggested, on, onLongPress) }
                }
                // With no letter headers the grid would run straight on from the suggestions.
                if (layout.allAppsLabel(hasSuggestions = suggested.isNotEmpty())) {
                    item(key = "all-apps", span = { GridItemSpan(maxLineSpan) }, contentType = HEADING) {
                        Text(
                            "All apps",
                            style = pixelStyle(13.sp, color = HomeColors.TextMuted),
                            modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                        )
                    }
                }
                sections.forEach { (letter, entries) ->
                    if (layout.headers) item(key = "letter-$letter", span = { GridItemSpan(maxLineSpan) }, contentType = HEADING) {
                        Text(
                            letter.toString(),
                            style = pixelStyle(13.sp, color = HomeColors.TextMuted),
                            modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                        )
                    }
                    apps(entries.mapNotNull { byKey[it.key] })
                }
                item(key = "links", span = { GridItemSpan(maxLineSpan) }) {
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

/** One app in the grid: its icon over its name; a tap opens it, a long press offers more. */
@Composable
private fun AppCell(
    tile: HomeTile,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .opensApp(tile, on, onLongPress)
                // The list says "pinned" in words; the grid has no room, so a mark under the name and these.
                .semantics { if (tile.pinned) stateDescription = "Pinned" }
                .padding(top = 10.dp, bottom = 8.dp, start = 2.dp, end = 2.dp),
    ) {
        AppIcon(tile, 48)
        // Two lines, so a long name or a large font size still reads.
        Text(
            tile.entry.label,
            style = TextStyle(color = HomeColors.Ink, fontSize = 12.sp, textAlign = TextAlign.Center),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        if (tile.pinned) {
            Box(Modifier.padding(top = 4.dp).size(width = 12.dp, height = 3.dp).background(HomeColors.TextMuted, RoundedCornerShape(2.dp)))
        }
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

/** What a grid item is, so the grid reuses like with like. */
private const val CELL = "app"
private const val HEADING = "heading"

/** A word in the list's header that does something: a button to TalkBack, and big enough for a thumb. */
@Composable
private fun HeaderButton(
    label: String,
    says: String,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clickableFelt(onClickLabel = says, role = Role.Button, onClick = onClick)
                .padding(horizontal = 8.dp),
    ) {
        Text(label, style = TextStyle(color = HomeColors.TextSecondary, fontSize = 15.sp))
    }
}

/** Four across: the suggestions' width, so the grid lines up under them. */
private const val GRID_COLUMNS = AppSuggestions.LIMIT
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
