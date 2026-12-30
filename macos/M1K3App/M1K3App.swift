//
//  M1K3App.swift
//  M1K3App
//
//  Entry point. The composition root (AppEnvironment) opens the on-disk store, so
//  construction can fail — the AppDelegate builds it once at launch and the Scene
//  shows a clear failure surface rather than crashing if the container isn't writable.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.8, Prior: Unknown
//  Review: Kev + claude-opus-4-8, 2026-06-17, Confidence 0.85 — moved AppEnvironment
//  ownership from the main-window `.task` to AppDelegate.applicationDidFinishLaunching
//  (built + registered + warmed at launch, window-independent), so a background App
//  Intent launch can reach the warm model with no window. AppDelegate is now
//  @MainActor + ObservableObject and publishes `environment`/`startupError`; the
//  Scene reads `appDelegate.environment`. Self-test path unchanged (guarded).
//  Review: Kev + claude-fable-5.1, 2026-09-07 — the screengrab harness pins the window to 1440×900 pt (content 848 +
//  the 52 pt toolbar strip) so the Mac plates land at the frame system's native 2880×1800. Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-15 — Help ▸ Rate M1K3 on the App Store… (the manual door beside the earned rating prompt).
//  Review: Kev + claude-fable-5.1, 2026-10-09 — injects `photoMemory` (caption memory) into the main window.
//  TDD_SKIP: scene wiring.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — SidebarCommands() (View > Show/Hide Sidebar, the system toggle's menu twin) and ReviewPanelCommands registered with the chat chrome 1.1 toolbar reorder. Confidence 0.75.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — the Phosphor Fox (white lattice) is the house default via CompanionDefaults.registeredDefaults / houseCompanion (Kev, TestFlight 499). Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-11 (pre-push review fold) — one-time Mac skin preservation (`skinToPreserve`) just before register(defaults:). Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-10-11 (pre-push review fold) — launch kicks `refreshDownloads()` once after the environment is built, so the semantic-memory offer's first disk scan has usually landed before a picker or card renders (O4). Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-10-29 — #750: the delegate owns the SessionGuard, marked on the UI launch path
//  before the environment builds and cleared on a clean quit; a standing mark reaches the environment once.
//  Confidence unchanged.
//  Review: Kev + claude-opus-5.5, 2026-11-05 — Debug-only HUD demo launch (`-hudDemo`): shows the HUD and skips the brain warm-up (NotchHUDDemo.swift). Confidence 0.7.
//  Review: Kev + claude-opus-5-5, 2026-11-23 — Open With on the Mac (#893 C): `application(_:open:)` hands Finder's
//  Open With, a Dock-icon drop and `open -a M1K3 file` to the delegate's SharedFileInbox (above the onboarding gate,
//  so a cold launch or first run holds the file), ContentView stages it, and the menu-bar label summons a closed
//  window (SharedFileSummons). Never sent. Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-11-25 — a screengrab capture run pins NSApp.appearance dark
//  (`ScreengrabHarness.pinsDarkAppearance`): a midday run on Auto shot a light plate. Inert outside the harness.
//  Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-25 — the harness window pin is the first-launch 1280×800
//  (`ScreengrabHarness.macWindowWidth`), was 1440×900: the frames show the window whole on the laptop now.
//  Confidence 0.85.

import AppKit
import M1K3Avatar
import M1K3Diagnostics
import M1K3Inference
import M1K3Launch
import M1K3MLX
import M1K3Screengrab
import os
import SwiftUI

@main
struct M1K3App: App {
    /// Stable id so the menu-bar item can re-open the main window after it's closed.
    static let mainWindowID = "main"

    /// When true, the first-run gate shows BrainPickerView (Settings → "Change
    /// brain…" / the toolbar switcher's download route) instead of HelloView:
    /// a brain re-pick, finishing on wake, never replaying the hello. Kept here
    /// (not on AppEnvironment) so the Scene and Settings share it without
    /// reaching into the store; reset to false when the picker completes.
    static let onboardingStartAtBrainKey = "onboarding.startAtBrain"

    /// Sets the activation policy (Dock icon vs accessory) before the first
    /// window appears, so a menu-bar-only launch never flashes a Dock icon.
    /// Owns + publishes the AppEnvironment (built at launch, window-independent) so
    /// App Intents can reach it; the Scene tracks `appDelegate.environment`.
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    /// Launch-at-login is app-level (not on AppEnvironment) so it works even if
    /// the store fails to open — the toggle and menu must function regardless.
    @State private var launchAtLogin = LaunchAtLogin(item: SMAppServiceLoginItem())
    /// First-run gate: show "choose your brain" until a brain has been picked.
    @AppStorage(AppEnvironment.hasChosenBrainKey) private var hasChosenBrain = false
    /// Brain-only re-pick flag: when set by Settings → "Change brain…", the
    /// gate shows BrainPickerView, which finishes on wake.
    @AppStorage(Self.onboardingStartAtBrainKey) private var onboardingStartAtBrain = false
    /// Whether to live in the menu bar only (no Dock icon, no window forced
    /// open at launch). The menu-bar mark is always the pixel M (see
    /// `MenuBarLabel` below) — the glyph picker was cut from Settings
    /// 2026-07-13 (Kev-approved).
    @AppStorage(StartupPreferences.menuBarOnlyKey) private var menuBarOnly = false

    init() {
        BundledFonts.register()
    }

    var body: some Scene {
        // A single-instance `Window`, NOT `WindowGroup`: M1K3 is one companion
        // window, and `openWindow(id:)` from the menu must SUMMON the existing
        // window — `WindowGroup` would spawn a fresh one on every click.
        Window("M1K3", id: Self.mainWindowID) {
            Group {
                if SelfTest.isRequested {
                    ProgressView("Running self-test…")
                        .frame(minWidth: 360, minHeight: 200)
                        .task {
                            await SelfTest.run()
                            exit(0)
                        }
                } else if let env = appDelegate.environment {
                    // Three-way first-run gate (SelfTest branch above MUST stay
                    // first — headless runs land on fresh containers where these
                    // keys are unset). Order below matters too: a pending
                    // brain-repick deep link (`onboardingStartAtBrain`) outranks
                    // the HelloView fallback, so a user who deep-linked then
                    // relaunched lands back in the picker, not the hello.
                    // These closures are the ONLY writers of `hasChosenBrain =
                    // true` — selectBrain deliberately doesn't touch it (a write
                    // mid-download would swap the view out from under its own
                    // progress UI).
                    if hasChosenBrain {
                        ContentView()
                            .environment(env)
                            // Files opened in M1K3 (Open With, the Dock icon), held until the chat stages them.
                            .environment(appDelegate.sharedFiles)
                            .environment(\.photoMemory, env.photoMemory)
                            // Settings ▸ General's launch-at-login row lives in this window now.
                            .environment(launchAtLogin)
                    } else if onboardingStartAtBrain {
                        BrainPickerView {
                            hasChosenBrain = true
                            onboardingStartAtBrain = false
                        }
                        .environment(env)
                    } else {
                        HelloView {
                            hasChosenBrain = true
                        }
                        .environment(env)
                    }
                } else if let startupError = appDelegate.startupError {
                    StartupFailureView(message: startupError)
                } else {
                    ProgressView("M1K3…")
                        .controlSize(.large)
                        .frame(minWidth: 560, minHeight: 480)
                }
            }
            // Screengrab harness: pin the WINDOW to the first-launch 1280×800 pt
            // (2560×1600 px on Retina, a Mac store size). The hidden title bar's
            // toolbar strip adds 52 pt above this content frame, and
            // `.windowResizability(.contentSize)` below makes the window follow.
            .frame(
                width: ScreengrabHarness.current.isActive ? CGFloat(ScreengrabHarness.current.macWindow.width) : nil,
                height: ScreengrabHarness.current.isActive ? CGFloat(ScreengrabHarness.current.macWindow.contentHeight) : nil
            )
            // No forced colour scheme: M1K3 follows the system appearance. The
            // surface is pure adaptive Liquid Glass (GlassBackground) that refracts
            // the desktop and reads correctly in both light and dark — so the old
            // painted-dark / white-sheet mismatch can't happen in either mode.
            // Signed: Kev + claude-opus-4-8, 2026-06-08, Confidence 0.75, Prior: Unknown
            // (AppEnvironment is built at launch by AppDelegate — window-independent,
            // so a background App Intent launch can reach it.)
            // Occlusion-derived visibility for every avatar surface in this window
            // (2026-09-12 thermal audit): a minimised / covered / closed window
            // mounts no RealityView. One probe per window root — see WindowVisibility.
            // The notch HUD stays down while this window is on screen (one fox at
            // a time, NotchHUDDemand) — reported from inside the tracked subtree.
            .onWindowVisibilityChange { appDelegate.reportMainWindow(onScreen: $0) }
            .trackWindowVisibility()
        }
        .windowResizability(.contentSize)
        // Hidden title bar: drop the "M1K3" window title so the glass runs
        // uninterrupted to the top. Traffic lights + toolbar actions remain; the
        // app's identity is the conversation, not a chrome label.
        .windowStyle(.hiddenTitleBar)
        // Menu-bar-only: don't auto-present the window at launch (incl. login) —
        // M1K3 starts quietly in the bar and the menu's "Open M1K3" summons it.
        // Routed through StartupVisibility so the decision lives in one tested place.
        .defaultLaunchBehavior(
            StartupVisibility(menuBarOnly: menuBarOnly).suppressesLaunchWindow ? .suppressed : .automatic
        )
        .commands {
            // M1K3 ▸ Settings… (⌘,) opens the Settings screen in the main window.
            SettingsCommands(env: appDelegate.environment)
            ConstellationCommands()
            AgentLogCommands()
            // View ▸ Show/Hide Sidebar (⌃⌘S): the system toggle's menu twin, now that the
            // sidebar column no longer removes its own button. View ▸ Show/Hide Review Panel
            // (⌥⌘R) keeps the rightmost toolbar toggle reachable when it overflows.
            SidebarCommands()
            ReviewPanelCommands(env: appDelegate.environment)
            // File ▸ Export Memories… — ADR 0003's one menu item.
            MemoryExportCommands(env: appDelegate.environment)
            // Help ▸ Rate M1K3… — the manual door beside the earned prompt
            // (ReviewPromptPolicy). Ratings are how a small app gets found.
            // User-initiated, so it bypasses the ledger on purpose: no
            // earned-moment gate, no once-per-version mark.
            CommandGroup(after: .help) {
                Button("Rate M1K3 on the App Store…") {
                    NSWorkspace.shared.open(ReviewPromptPolicy.writeReviewURL(storefront: .macAppStore))
                }
            }
        }

        // The 3D memory constellation — memories as motes, edges as threads, the
        // field accreting as the store grows. A single-instance Window summoned
        // from the Window menu; rebuilds its snapshot from the live store each open.
        Window("Memory Constellation", id: Self.constellationWindowID) {
            ConstellationWindowContent(env: appDelegate.environment)
                .trackWindowVisibility()
        }
        .windowResizability(.contentSize)
        // A 3D field deserves room: 16:10 at 1280×800 on first open (the content's
        // 640×480 minimum was the old default and read as a peephole). A saved
        // window frame still wins after that (2026-09-15).
        .defaultSize(width: 1280, height: 800)

        // The Agent Interaction Log — a scrollable review of every MCP tool
        // call captured while the opt-in Settings toggle is on (off by
        // default). Single-instance Window, summoned from the Window menu.
        Window("Agent Log", id: Self.agentLogWindowID) {
            AgentLogWindowContent(env: appDelegate.environment)
        }
        .windowResizability(.contentSize)

        // The Heartbeat became a sidebar DESTINATION on 2026-08-19
        // (HeartbeatScreen in ContentView's detail switch) — its summoned
        // Window retired with the promotion; other scenes reach it via
        // env.pendingSidebarRequest.

        // No `Settings` scene since 2026-09-23: Settings is a screen in the main
        // window (SidebarSelection.settings). ⌘, is SettingsCommands below.
        // Signed: Kev + claude-opus-4-8, 2026-06-08, Confidence 0.8, Prior: Unknown
        // Review: Kev + claude-opus-5-5, 2026-09-23 — the Settings scene retired for the
        // in-window screen (Kev's reference: a sidebar destination, not a modal window).
        // Confidence 0.8.

        // The always-resident status-bar item. Its presence alone keeps M1K3
        // running after the window is closed — the menu-bar companion. A rich glass
        // popover (ask without opening the window) behind a state-reflective pixel
        // glyph (calm idle, pulsing while thinking, red while recording, glow while
        // speaking).
        // Signed: Kev + claude-opus-4-8, 2026-06-16, Confidence 0.7, Prior: Unknown
        // Review: Kev + claude-fable-5.1, 2026-09-12 — every scene root tracks
        // window visibility (`.trackWindowVisibility()`) so avatar surfaces can
        // unmount their RealityView when the window is off screen. Confidence now 0.8.
        MenuBarExtra {
            // The popover's NSWindow outlives a close (kept ordered-out by
            // SwiftUI); tracking lets its full-bleed pet unmount meanwhile —
            // measured as a second hidden RealityKit render loop (~+12% CPU).
            MenuBarPopover(env: appDelegate.environment)
                .trackWindowVisibility()
        } label: {
            MenuBarLabel(env: appDelegate.environment, glyphStyle: .pixelM)
                // Always mounted, so a file opened while the main window is closed can summon it.
                .modifier(SharedFileSummons(inbox: appDelegate.sharedFiles))
        }
        .menuBarExtraStyle(.window)
    }
}

/// Owns the composition root. Two launch jobs:
///   1. Set the menu-bar-only activation policy BEFORE the first window shows, so
///      no Dock icon flashes on a quiet launch (read straight from UserDefaults —
///      the delegate runs before SwiftUI state is available).
///   2. Build + register + warm the `AppEnvironment` at launch — independent of any
///      window. M1K3 is menu-bar-resident (launch-at-login), and an App Intent's
///      perform() runs outside SwiftUI's @Environment, so the environment must
///      exist (and the brain be warming) even when no window is presented. That's
///      what makes a quiet, background Siri/Shortcuts ask answer without opening
///      the app. Published so the Scene tracks it (env nil → "Waking M1K3…").
@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate, ObservableObject {
    @Published private(set) var environment: AppEnvironment?
    @Published private(set) var startupError: String?
    /// Files opened in M1K3 (Finder's Open With, a drop on the Dock icon, `open -a M1K3 file`), held here, above
    /// the onboarding gate and outside the window, until ContentView stages them. Never sent (#893 C).
    let sharedFiles = SharedFileInbox()
    /// The main window's last occlusion report. The window mounts (and reports)
    /// before `environment` exists, and the probe only reports CHANGES — so the
    /// value is kept here and replayed into the environment once it is built,
    /// or a fresh launch would show the notch HUD over a visible window.
    private var mainWindowOnScreen = false

    func reportMainWindow(onScreen: Bool) {
        mainWindowOnScreen = onScreen
        environment?.mainWindowOnScreen = onScreen
    }

    /// Owns the notch HUD's poll/animate loops for the app's lifetime — the
    /// Settings toggle gates whether it can ever actually show (see
    /// NotchHUDController), so this starts unconditionally alongside the
    /// environment rather than needing its own enable/disable wiring.
    private var notchHUD: NotchHUDController?

    /// Did the last session close cleanly? (#750) Marked on the UI launch path below, cleared
    /// by a clean quit (a logout or restart quits cleanly too); a mark still standing at launch is a
    /// crash, a memory kill, a force-quit, or a power cut or panic.
    private let sessionGuard = SessionGuard(storage: UserDefaults.standard, inert: AppEnvironment.sessionGuardInert)

    func applicationWillFinishLaunching(_: Notification) {
        // Before any MLX use: the quit-during-generation guard (MLXExitGuard
        // header has the crash story). Normal errors stay fail-loud.
        MLXExitGuard.install()
        // The Phosphor Fox in its white lattice is the house default (Kev, TestFlight
        // 499, 2026-10-11; before that the Fox + phosphor skin, 2026-08-06). Registered
        // defaults, not writes: an explicit persisted choice (any face, any skin —
        // including pixel face's "") always wins; only the never-touched majority
        // resolve here. If the assets are ever absent the resolver's unknown-id
        // fallback still lands on the pixel face — never a blank surface.
        // One-time, BEFORE registering: the Mac used to register skin "phosphor", so a user who
        // picked a face but never touched Skin had the glow. Read the persistent domain only.
        let defaults = UserDefaults.standard
        let persisted = defaults.persistentDomain(forName: Bundle.main.bundleIdentifier ?? "app.m1k3")
        if let skin = CompanionDefaults.skinToPreserve(
            persisted: persisted, markerSpent: defaults.bool(forKey: CompanionDefaults.skinPreservedKey)
        ) {
            defaults.set(skin, forKey: CompanionDefaults.shadingStyleKey)
        }
        defaults.set(true, forKey: CompanionDefaults.skinPreservedKey)
        UserDefaults.standard.register(defaults: CompanionDefaults.registeredDefaults)
        let menuBarOnly = UserDefaults.standard.bool(forKey: StartupPreferences.menuBarOnlyKey)
        if StartupVisibility(menuBarOnly: menuBarOnly).hidesDockIcon {
            NSApp.setActivationPolicy(.accessory)
        }
    }

    private static let launchLog = Logger(subsystem: "app.m1k3", category: "launch")

    /// Launch Services hands opened files here: at a cold launch (before `applicationDidFinishLaunching`), and
    /// while running. Held, then staged by the chat; the delegate never stages or sends.
    func application(_: NSApplication, open urls: [URL]) {
        Self.launchLog.notice("open: \(urls.count, privacy: .public) URL(s) handed over")
        // Only a file brings M1K3 forward: a web link or an unregistered scheme is ignored, quietly.
        if sharedFiles.receive(urls) { NSApp.activate() }
    }

    /// First line of every session: which build emitted the lines that follow.
    /// Without it a `log stream` window or a user's Console capture has no anchor
    /// to the version/build under test. `GitCommitSHA` is logged when injected at
    /// build time (Info.plist key), omitted otherwise.
    private static func logLaunchStamp() {
        func info(_ key: String) -> String {
            Bundle.main.object(forInfoDictionaryKey: key) as? String ?? "?"
        }
        let version = info("CFBundleShortVersionString")
        let build = info("CFBundleVersion")
        let os = ProcessInfo.processInfo.operatingSystemVersionString
        let sha = Bundle.main.object(forInfoDictionaryKey: "GitCommitSHA") as? String ?? "—"
        launchLog.notice("launch: M1K3 \(version, privacy: .public) (\(build, privacy: .public)) sha=\(sha, privacy: .public) on \(os, privacy: .public)")
    }

    /// Terminate is always allowed — this only STAMPS that termination has
    /// begun, so an MLX eval interrupted by the coming exit() logs and parks
    /// instead of fatalError-ing over a clean quit (MLXExitGuard).
    func applicationShouldTerminate(_: NSApplication) -> NSApplication.TerminateReply {
        MLXExitGuard.markTerminating()
        // A clean quit: the next launch finds no mark (#750).
        sessionGuard.end()
        // Quitting mid-load is not a crash: keep the audition for next launch.
        AppEnvironment.auditionAppQuitting()
        return .terminateNow
    }

    /// `Application Support/M1K3` — the live data root every store sits under.
    private static var liveDataRoot: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("M1K3", isDirectory: true)
    }

    func applicationDidFinishLaunching(_: Notification) {
        Self.logLaunchStamp()
        // The self-test path drives its own composition; don't double-build here.
        guard !SelfTest.isRequested else { return }
        // Before anything heavy, so a crash while building the environment still leaves its mark.
        let uncleanSince = sessionGuard.begin()
        // Build off the launch beat (async) so first paint isn't blocked, but at
        // app scope, not window scope — a background intent launch has no window.
        Task { @MainActor in
            do {
                // A capture run's first launch empties the screengrab sibling root
                // before any store opens (no-op outside a capture run).
                try ScreengrabHarness.current.prepareRoot(live: Self.liveDataRoot)
                // A capture run is a dark set whatever the hour (the system's Auto flipped a midday plate light).
                if ScreengrabHarness.current.pinsDarkAppearance { NSApp.appearance = NSAppearance(named: .darkAqua) }
                let env = try AppEnvironment()
                env.mainWindowOnScreen = mainWindowOnScreen // replay the pre-launch report
                environment = env
                AppEnvironment.registerShared(env)
                if let uncleanSince {
                    env.noteUncleanExit(openedAt: uncleanSince, last: sessionGuard.previousNote)
                }
                sessionGuard.watch { env.sessionMoment }
                MLXBrainProvider.onEvaluatingChange { [sessionGuard] in
                    Task { @MainActor in sessionGuard.noteModelRunning(MLXBrainProvider.evaluating) }
                }
                // Read the disk facts once, off the main thread (refreshDownloads scans detached), so the
                // semantic-memory offer's `scanned` is usually true before a picker or card renders (O4).
                env.refreshDownloads()
                let hud = NotchHUDController(env: env)
                #if DEBUG
                    // HUD capture harness: show the demo HUD and stop. No brain warm-up (no MLX load); the
                    // script also passes -mcpServer.enabled NO so :4242 stays the live app's.
                    if let demo = HUDDemoConfig.fromLaunchArguments() {
                        hud.startDemo(demo)
                        notchHUD = hud
                        return
                    }
                #endif
                hud.start()
                notchHUD = hud
                // Warm the restored brain now so a resident-but-windowless M1K3 can
                // answer a quiet ask. Idempotent with ContentView's own warm-up.
                await env.warmUpSelectedBrainOnLaunch()
            } catch {
                startupError = error.localizedDescription
            }
        }
    }
}

private struct StartupFailureView: View {
    let message: String

    var body: some View {
        ContentUnavailableView {
            Label("M1K3 couldn’t start", systemImage: "exclamationmark.triangle")
        } description: {
            Text(message)
        }
        .frame(minWidth: 560, minHeight: 480)
    }
}
