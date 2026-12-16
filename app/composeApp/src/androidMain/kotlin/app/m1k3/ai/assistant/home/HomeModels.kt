package app.m1k3.ai.assistant.home

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.avatar.FacePace
import app.m1k3.ai.domain.avatar.SeasonalLook
import app.m1k3.ai.domain.home.AppEntry
import app.m1k3.ai.domain.home.AppListLayout
import app.m1k3.ai.domain.home.BriefLine
import app.m1k3.ai.domain.home.HomeBackdrop
import app.m1k3.ai.domain.home.PlaceHint
import app.m1k3.ai.domain.home.Sense
import app.m1k3.ai.domain.home.SenseState

/*
 * What M1K3 Home draws and what it reports back. Built by HomeScreen from the real sources;
 * previews build it by hand.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: HomeScreen.kt (Kev + claude-opus-5.5, 2026-12-06), where these types began.
 * Context: the launcher's second pass (Kev: "a great first draft ... now to take it to the next
 * level"): a backdrop, the picked face, the day's heartbeat, sorted notifications, usual apps.
 * Confidence: 0.7.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (third pass) — the look-around buttons and their
 * panel (Kev: "buttons for Location based context / intellegence, BLE intellegence, local network
 * intellegence"). Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (fourth pass) — `faceAwake` became `facePace`, and
 * two callbacks for the dash's new buttons (Look, Settings). Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — `suggested` and `weight` for the app list's
 * search and suggestions (Kev: "the menu also needs a text search ... perhaps a suggestions too").
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (polish pass) — `brief` takes the place of `chips`
 * (HomeBrief's lines). Confidence 0.8.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the Here panel carries a `placeHint`, and three
 * callbacks answer it: allow precise readings, pin the place here, name this spot as a new place
 * (Kev: "Yes on using precise location"), plus "Keep approximate" and whether the reading can
 * place a new spot (the pre-push review). Confidence 0.75.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — `onRecord`, the dash's record button: it opens M1K3's recorder waiting
 * (Kev: "a button to start it from the launcher, or main chat ui"). Confidence 0.7.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — the app list's layout rides in HomeUi (appListLayout) and
 * the header's switch calls onAppListLayout (Kev: "a grid view on the apps menu would be great").
 */

/** Everything [HomeContent] draws. */
data class HomeUi(
    val time: String,
    val date: String,
    /** The name Kev gave where the phone is, if any. */
    val place: String? = null,
    val pulse: List<String> = emptyList(),
    val query: String = "",
    val rows: List<HomeRow> = emptyList(),
    val pins: List<HomeTile> = emptyList(),
    /** Apps usually opened here and now, and the words that say so. */
    val usual: List<HomeTile> = emptyList(),
    val usualLabel: String = "",
    val all: List<HomeTile> = emptyList(),
    /** Offered at the top of the app list: opened lately, then used most (AppSuggestions). */
    val suggested: List<HomeTile> = emptyList(),
    /** How much each app is used, for ordering what a search of the app list finds. */
    val weight: (AppEntry) -> Long = { 0L },
    val drawerOpen: Boolean = false,
    /** The app list as a grid of icons or one app to a row (Kev, 2026-12-11). */
    val appListLayout: AppListLayout = AppListLayout.GRID,
    /** How much the face moves: lively for a moment after arriving or a touch, then resting; still when unseen. */
    val facePace: FacePace = FacePace.STILL,
    /** The backdrop moves (longer than the face: it costs far less). */
    val lifeAwake: Boolean = false,
    /** The home is on screen: a 3D face is only built while it is. */
    val inFront: Boolean = true,
    val sheet: HomeSheet? = null,
    /** The face's seasonal look today (the Mac's dates), or null. */
    val look: SeasonalLook? = null,
    val face: FaceChoice = FaceChoice.PIXEL_FACE,
    val backdrop: HomeBackdrop = HomeBackdrop.LIFE,
    val day: DayCard? = null,
    /** What is waiting and where the day has been, in a few lines (HomeBrief). */
    val brief: List<BriefLine> = emptyList(),
    /** The buttons that look around: here, nearby, the network. */
    val around: List<AroundChip> = emptyList(),
    /** Ticks each time the home comes back, so it can settle in. */
    val arrival: Int = 0,
)

/** The day's heartbeat as the home draws it. */
data class DayCard(
    /** Blocks per hour, 0 to 4, for 24 hours. */
    val levels: List<Int>,
    val nowHour: Int,
    /** The day's screen time, short ("2h 10m"), or empty. */
    val headline: String,
    val footer: String,
    /** The usage sense is off: the card invites it instead of drawing a day. */
    val invite: Boolean = false,
)

/** A button that opens one of the look-around panels; [label] is its last answer, or its name. */
data class AroundChip(
    val kind: HomeSheetKind,
    val label: String,
)

/** A pinned place's street on its sheet: the street it has, or the offer to look one up and how that is going. */
data class StreetRow(
    val address: String? = null,
    val looking: Boolean = false,
    val failed: Boolean = false,
)

/** A panel over the home. */
sealed interface HomeSheet {
    /** Here, Nearby or Network: one sense, what it last found, and a way to look again. */
    data class Around(
        val kind: HomeSheetKind,
        val sense: Sense,
        val state: SenseState,
        /** What this sense does, in a sentence or two. */
        val about: String,
        val headline: String?,
        val lines: List<String> = emptyList(),
        val looking: Boolean = false,
        /** The panel offers "Look again" (not Here: a place reads itself). */
        val canLook: Boolean = false,
        val here: PlaceRow? = null,
        /** Here only: what to offer when the reading and the place differ in kind (Places.hint). */
        val placeHint: PlaceHint? = null,
        /** Here only: whether this reading is sure enough to place a new spot (Places.canPlaceNewSpot). */
        val canPlaceNewSpot: Boolean = false,
        /** Here only: the place's street, or the offer to look it up (PlaceAddress); null when neither applies. */
        val street: StreetRow? = null,
    ) : HomeSheet

    data class Day(
        val card: DayCard?,
        val stats: List<Pair<String, String>>,
        /** The day's most used apps and their minutes. */
        val topApps: List<Pair<String, Int>>,
        /** What is waiting, by kind: a title, a count, the apps. */
        val waiting: List<Triple<String, Int, String>>,
        val here: PlaceRow?,
        val vitals: List<Pair<String, String>>,
        val knows: List<String>,
    ) : HomeSheet

    data class Senses(
        val rows: List<SenseRow>,
    ) : HomeSheet

    data class Look(
        val backdrop: HomeBackdrop,
        val face: FaceChoice,
        val sounds: Boolean,
    ) : HomeSheet
}

/**
 * Where the phone is, for the Today panel. [name] is null until Kev names the place.
 */
data class PlaceRow(
    val name: String?,
)

/** One sense in the Senses panel. */
data class SenseRow(
    val sense: Sense,
    val title: String,
    val detail: String,
    val state: SenseState,
)

/** An app as the home draws it. */
data class HomeTile(
    val entry: AppEntry,
    val pinned: Boolean = false,
    val icon: ImageBitmap? = null,
    /** Notifications waiting from this app (0 while that sense is off). */
    val waiting: Int = 0,
)

/** A row under the field: an app to open, or the ask. The first row is what Enter does. */
sealed interface HomeRow {
    data class App(
        val tile: HomeTile,
    ) : HomeRow

    data class Ask(
        val text: String,
    ) : HomeRow
}

/** Which panel to open (the home fills it in). */
enum class HomeSheetKind { DAY, SENSES, LOOK, HERE, NEARBY, NETWORK }

/** What the person did on the home screen. */
interface HomeCallbacks {
    fun onQuery(text: String) {}

    fun onSubmit() {}

    /** Open [entry]; [from] is where its icon is on screen, for the opening animation. */
    fun onOpen(
        entry: AppEntry,
        from: Rect? = null,
    ) {}

    fun onAsk(text: String) {}

    fun onTalk() {}

    fun onOpenM1K3() {}

    /** M1K3's Settings, from the dash's gear. */
    fun onOpenSettings() {}

    /** M1K3's Look panel (a photo, a picture or a listen), from the dash's eye. */
    fun onLook() {}

    /** M1K3's recorder, waiting, from the dash's record button. */
    fun onRecord() {}

    fun onTogglePin(entry: AppEntry) {}

    fun onAppInfo(entry: AppEntry) {}

    fun onUninstall(entry: AppEntry) {}

    fun onChangeHome() {}

    fun onDrawer(open: Boolean) {}

    /** The app list's header switch: grid or list, kept for next time. */
    fun onAppListLayout(layout: AppListLayout) {}

    fun onFaceTouched() {}

    /** A touch on the empty home, in window pixels. */
    fun onBackdropTouched(
        x: Float,
        y: Float,
    ) {}

    fun onSheet(sheet: HomeSheetKind?) {}

    fun onSense(
        sense: Sense,
        on: Boolean,
    ) {}

    fun onGrant(sense: Sense) {}

    fun onBackdrop(choice: HomeBackdrop) {}

    fun onChooseWallpaper() {}

    /** Offer M1K3 Life to the system as the phone's wallpaper (home, lock screen or both: its choice screen asks). */
    fun onLifeWallpaper() {}

    /** Name where the phone is now; blank forgets the name. */
    fun onNamePlace(name: String) {}

    /** Ask the phone for precise readings (the person may still answer "Approximate"). */
    fun onAllowPrecise() {}

    /** "I am at this place now": move the place the reading resolved to onto this precise reading. */
    fun onPinHere() {}

    /** "This is somewhere else": name the spot the phone is at as a place of its own. */
    fun onNameNewPlace(name: String) {}

    /** "Keep approximate": the offer of precise readings is not made again. */
    fun onKeepApproximate() {}

    /** "Look up the street": the one action that sends this place's position off the phone (PlaceAddress.COST). */
    fun onLookUpStreet() {}

    /** "Forget the street": the place keeps its name and its pin. */
    fun onForgetStreet() {}

    /** Look around again, from the Nearby or Network panel. */
    fun onLookAgain(kind: HomeSheetKind) {}
}
