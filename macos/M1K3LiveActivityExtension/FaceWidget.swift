//
//  FaceWidget.swift
//  M1K3LiveActivityExtension
//
//  M1K3's face on the Home Screen (small and medium). It is alive without the app running: the eyes
//  change every second, the mouth every ten, a mark above the head every minute, and at night it sleeps.
//  Tap the face and it says a house line under itself, with no app launch; tap anywhere else and M1K3
//  opens on the chat (`m1k3://chat`, nothing in the URL).
//
//  How it moves: a widget is a picture WidgetKit archives, and the one thing in it that changes each
//  second is a timer `Text`. Each moving row is a timer set in a font whose digits are whole drawn rows
//  of the face (`tools/widget/make_face_fonts.py`), seen one digit at a time through a clipped window.
//  The plan of which row shows what is `FaceWidgetLook` (M1K3LiveActivity, tested); this file only lays
//  it out. Nothing here is private API.
//
//  What it knows: the time, and its own last line and tap count (this extension's UserDefaults). It has
//  no App Group, so nothing of the person's chats can reach it.
//
//  The face is still (same fonts, fixed digits) under Reduce Motion, in Always-On and StandBy's dimmed
//  state, and as the placeholder. If a face font failed to load the timers would print as plain numbers,
//  so the widget then draws the Live Activity's pixel face instead.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.65 (the moving rows are the scratch build Kev watched
//  tick on an iPhone 17 Pro, iOS 27.2, the same day; this layout, the talk timer that stops itself, the
//  night face, the still looks, tinted mode and VoiceOver are owed on a phone: docs/QA_FACE_WIDGET.md),
//  Prior: none (new file).
//  Context: Kev, 2026-12-28: "widget there, and ASCII is animating!!!!!!", then "Let's build the real thing".

import AppIntents
import M1K3LiveActivity
import os
import SwiftUI
import UIKit
import WidgetKit

// MARK: - What it remembers

enum FaceWidgetStore {
    private static let key = "faceWidget.memory"

    static func load() -> FaceWidgetMemory {
        .decode(UserDefaults.standard.data(forKey: key))
    }

    static func save(_ memory: FaceWidgetMemory) {
        UserDefaults.standard.set(memory.encoded(), forKey: key)
    }
}

// MARK: - The tap

/// Runs in this extension (a plain AppIntent the app does not also declare), so the app never launches.
/// WidgetKit reloads the timeline when `perform` returns.
struct FaceWidgetTapIntent: AppIntent {
    static let title: LocalizedStringResource = "Tap M1K3's face"
    /// A widget's button, not something to find in Shortcuts or Spotlight.
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        FaceWidgetStore.save(FaceWidgetStore.load().tapped(at: Date(), calendar: .current))
        return .result()
    }
}

// MARK: - The timeline

struct FaceWidgetEntry: TimelineEntry {
    let date: Date
    let mood: FaceWidgetMood
    /// The line under the face, while it is still fresh.
    let line: FaceWidgetLine?
    /// When it last spoke: the start of the talk timer.
    let spokeAt: Date?
    /// The top of the hour the moving rows count from.
    let anchor: Date

    static func resting(at date: Date) -> FaceWidgetEntry {
        FaceWidgetEntry(
            date: date, mood: .idle, line: nil, spokeAt: nil,
            anchor: FaceWidgetSchedule.timerAnchor(for: date, calendar: .current)
        )
    }
}

struct FaceWidgetProvider: TimelineProvider {
    func placeholder(in _: Context) -> FaceWidgetEntry {
        .resting(at: Date())
    }

    func getSnapshot(in context: Context, completion: @escaping (FaceWidgetEntry) -> Void) {
        // The gallery shows the face awake whatever the hour: asleep would undersell it.
        completion(context.isPreview ? .resting(at: Date()) : entries(from: Date())[0])
    }

    func getTimeline(in _: Context, completion: @escaping (Timeline<FaceWidgetEntry>) -> Void) {
        completion(Timeline(entries: entries(from: Date()), policy: .atEnd))
    }

    /// Never empty: `steps` always starts with `now`.
    private func entries(from now: Date) -> [FaceWidgetEntry] {
        let memory = FaceWidgetStore.load()
        let calendar = Calendar.current
        return FaceWidgetSchedule.steps(from: now, spokeAt: memory.spokeAt, calendar: calendar).map { step in
            FaceWidgetEntry(
                date: step.date, mood: step.mood, line: step.showsLine ? memory.lastLine : nil,
                spokeAt: memory.spokeAt, anchor: FaceWidgetSchedule.timerAnchor(for: step.date, calendar: calendar)
            )
        }
    }
}

// MARK: - The fonts

enum FaceWidgetFonts {
    /// Register the face fonts for this process (UIAppFonts lists them too) and say so if one did not take.
    /// True only when every font answers to its name: anything less and the timers would print as numbers.
    static let loaded: Bool = {
        var missing: [String] = []
        for font in FaceWidgetFont.allCases {
            if let url = Bundle.main.url(forResource: font.rawValue, withExtension: "ttf") {
                CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
            }
            if UIFont(name: font.family, size: 16) == nil { missing.append(font.family) }
        }
        if !missing.isEmpty {
            Logger(subsystem: "app.m1k3", category: "facewidget")
                .notice("Face fonts did not load: \(missing.joined(separator: ", "), privacy: .public); the widget draws the pixel face")
        }
        return missing.isEmpty
    }()
}

// MARK: - The face

/// One row of the face, seven cells wide and one line tall.
private struct FaceRowView: View {
    let row: FaceWidgetRow
    let entry: FaceWidgetEntry
    let size: CGFloat

    private var rowWidth: CGFloat {
        FaceWidgetGrid.rowWidth(fontSize: size)
    }

    private var font: Font {
        .custom(row.font.family, fixedSize: size)
    }

    var body: some View {
        switch row.drive {
        case let .still(frame):
            still(frame)
        case let .ticking(place):
            window(onto: Text(entry.anchor, style: .timer), place: place)
        case .talking:
            if let spokeAt = entry.spokeAt {
                // Stops by itself on a zero, the smile: no later timeline entry has to arrive on time.
                let burst = FaceWidgetSchedule.talkTimer(spokeAt: spokeAt)
                window(onto: Text(timerInterval: burst, countsDown: false), place: 0)
            } else {
                still(FaceWidgetFrame.talkRest)
            }
        }
    }

    private func still(_ frame: Int) -> some View {
        Text(verbatim: String(frame))
            .font(font)
            .lineLimit(1)
            .fixedSize()
            .frame(width: rowWidth, height: size)
    }

    /// The timer is laid out wide and right-aligned, slid so the wanted digit sits in a window one row
    /// wide, and clipped to it. Counting from the right keeps the window on the same digit when the
    /// timer grows an hours field.
    private func window(onto timer: Text, place: Int) -> some View {
        Color.clear
            .frame(width: rowWidth, height: size)
            .overlay(alignment: .trailing) {
                timer
                    .font(font)
                    .lineLimit(1)
                    .multilineTextAlignment(.trailing)
                    .frame(width: FaceWidgetGrid.timerWidth(fontSize: size), alignment: .trailing)
                    .offset(x: FaceWidgetGrid.windowOffset(place: place, fontSize: size))
                    // Clipping hides the rest of the timer but does not stop it taking touches.
                    .allowsHitTesting(false)
            }
            .clipped()
    }
}

/// The whole face: a mark above, and eyes and mouth in a box.
private struct FaceView: View {
    let entry: FaceWidgetEntry
    let size: CGFloat
    let still: Bool

    private func drawn(_ text: String) -> some View {
        Text(verbatim: text)
            .font(.custom(FaceWidgetFont.eyes.family, fixedSize: size))
            .lineLimit(1)
            .fixedSize()
            .frame(height: size)
    }

    var body: some View {
        let look = FaceWidgetLook(mood: entry.mood, still: still)
        let edge = "+" + String(repeating: "-", count: FaceWidgetGrid.rowCells) + "+"
        VStack(spacing: 0) {
            FaceRowView(row: look.accent, entry: entry, size: size)
            drawn(edge)
            HStack(spacing: 0) {
                drawn("|")
                FaceRowView(row: look.eyes, entry: entry, size: size)
                drawn("|")
            }
            HStack(spacing: 0) {
                drawn("|")
                FaceRowView(row: look.mouth, entry: entry, size: size)
                drawn("|")
            }
            drawn(edge)
        }
        .foregroundStyle(TurnBrand.phosphor)
        // The digits must be 0-9 read left to right whatever the phone's language: the fonts also map
        // other scripts' digits, and this keeps the layout from mirroring.
        .environment(\.locale, Locale(identifier: "en_US_POSIX"))
        .environment(\.layoutDirection, .leftToRight)
    }
}

/// The face as the tap target, or the Live Activity's pixel face if the fonts did not load.
private struct FaceButton: View {
    let entry: FaceWidgetEntry
    let size: CGFloat

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.isLuminanceReduced) private var isLuminanceReduced
    @Environment(\.redactionReasons) private var redactionReasons

    private var still: Bool {
        reduceMotion || isLuminanceReduced || redactionReasons.contains(.placeholder)
    }

    var body: some View {
        Button(intent: FaceWidgetTapIntent()) {
            Group {
                if FaceWidgetFonts.loaded {
                    FaceView(entry: entry, size: size, still: still)
                } else {
                    TurnFaceMark(copy: TurnActivityCopy(phase: .ready))
                        .frame(width: FaceWidgetGrid.faceWidth(fontSize: size), height: size * 5)
                }
            }
            // The whole box is the target, its empty cells included; and VoiceOver reads the button's
            // name below, never the running timers inside.
            .contentShape(.rect)
            .accessibilityHidden(true)
        }
        .buttonStyle(.plain)
        .unredacted()
        .widgetAccentable()
        .accessibilityLabel(entry.mood == .asleep ? String(localized: "M1K3's face, asleep") : String(localized: "M1K3's face"))
    }
}

// MARK: - The widget

private struct FaceWidgetLineText: View {
    let entry: FaceWidgetEntry

    var body: some View {
        if let line = entry.line {
            Text(String(localized: String.LocalizationValue(line.english)))
                .foregroundStyle(TurnBrand.mark)
        } else {
            Text("Tap my face.")
                .foregroundStyle(TurnBrand.detail)
        }
    }
}

struct FaceWidgetView: View {
    let entry: FaceWidgetEntry

    @Environment(\.widgetFamily) private var family

    /// The widget sets its own margin (`contentMarginsDisabled` below): the system's 16 points would leave
    /// a 375-point-wide iPhone's small widget three points too narrow for the face at size 16.
    private static let margin: CGFloat = 10

    var body: some View {
        Group {
            switch family {
            case .systemMedium: medium
            default: small
            }
        }
        .padding(Self.margin)
        .widgetURL(TurnActivityLink.url)
    }

    /// The face over its line. The size is chosen by the FACE's width alone: the line below must never
    /// decide it, or the face would shrink each time it spoke. Size 12 is for an iPad's narrowest small
    /// widgets (iPads draw two device pixels a point, so a font pixel is still whole there).
    private var small: some View {
        VStack(spacing: 6) {
            ViewThatFits(in: .horizontal) {
                FaceButton(entry: entry, size: 16)
                FaceButton(entry: entry, size: 12)
            }
            // Two lines of about 22 characters: every line is held to that (`FaceWidgetLine.fits`).
            FaceWidgetLineText(entry: entry)
                .font(.system(.caption).weight(.medium))
                .multilineTextAlignment(.center)
                .lineLimit(FaceWidgetLine.lineCount)
                .minimumScaleFactor(0.8)
                // A fixed tile cannot grow with the text; past the default size the line would be cut.
                .dynamicTypeSize(...DynamicTypeSize.large)
                .frame(maxWidth: .infinity, minHeight: 30, alignment: .top)
        }
    }

    /// The face beside its name and line.
    private var medium: some View {
        HStack(spacing: 16) {
            FaceButton(entry: entry, size: 16)
            VStack(alignment: .leading, spacing: 6) {
                Text(verbatim: "M1K3")
                    .font(TurnBrand.pixel(15))
                    .foregroundStyle(TurnBrand.phosphor)
                    .widgetAccentable()
                    .accessibilityHidden(true) // the face carries the name
                FaceWidgetLineText(entry: entry)
                    .font(.system(.footnote).weight(.medium))
                    .multilineTextAlignment(.leading)
                    .lineLimit(3)
                    .minimumScaleFactor(0.8)
                    .dynamicTypeSize(...DynamicTypeSize.xxLarge)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

struct FaceWidget: Widget {
    static let kind = "app.m1k3.face"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: FaceWidgetProvider()) { entry in
            FaceWidgetView(entry: entry)
                .containerBackground(TurnBrand.ink, for: .widget)
        }
        .configurationDisplayName(Text(verbatim: "M1K3"))
        .description("M1K3's face on your Home Screen. Tap it and it talks back.")
        .supportedFamilies([.systemSmall, .systemMedium])
        .contentMarginsDisabled()
    }
}
