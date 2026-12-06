package app.m1k3.ai.assistant.home

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.home.AppEntry
import app.m1k3.ai.domain.home.AppSections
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
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val byKey = remember(all) { all.associateBy { it.entry.key } }
    val sections = remember(all) { AppSections.group(all.map { it.entry }) }
    // Where each letter's header sits in the list, for the rail.
    val headerIndex =
        remember(sections) {
            var at = 0
            sections.associate { (letter, entries) -> (letter to at).also { at += 1 + entries.size } }
        }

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
        Row(Modifier.fillMaxSize()) {
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxHeight().nestedScroll(pull)) {
                sections.forEach { (letter, entries) ->
                    item(key = "letter-$letter") {
                        Text(
                            letter.toString(),
                            style = pixelStyle(13.sp, color = HomeColors.TextMuted),
                            modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                        )
                    }
                    entries.mapNotNull { byKey[it.key] }.forEach { tile ->
                        item(key = tile.entry.key) {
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
                                if (tile.pinned) Text("pinned", style = TextStyle(color = HomeColors.TextMuted, fontSize = 12.sp))
                            }
                        }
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
            // The rail: a letter under the finger jumps the list to its section.
            Box(
                Modifier
                    .width(28.dp)
                    .fillMaxHeight()
                    .clearAndSetSemantics { }
                    .pointerInput(sections) {
                        fun jump(y: Float) {
                            if (sections.isEmpty()) return
                            val at = (y / size.height * sections.size).toInt().coerceIn(0, sections.size - 1)
                            headerIndex[sections[at].first]?.let { index -> scope.launch { listState.scrollToItem(index) } }
                        }
                        detectTapGestures(onPress = { jump(it.y) })
                    }.pointerInput(sections) {
                        detectVerticalDragGestures { change, _ ->
                            if (sections.isEmpty()) return@detectVerticalDragGestures
                            val at = (change.position.y / size.height * sections.size).toInt().coerceIn(0, sections.size - 1)
                            headerIndex[sections[at].first]?.let { index -> scope.launch { listState.scrollToItem(index) } }
                        }
                    },
            ) {
                Column(Modifier.fillMaxSize().padding(vertical = 8.dp)) {
                    sections.forEach { (letter, _) ->
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(letter.toString(), style = TextStyle(color = HomeColors.TextMuted, fontSize = 10.sp))
                        }
                    }
                }
            }
        }
    }
}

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
