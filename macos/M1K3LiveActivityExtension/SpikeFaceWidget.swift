//
//  SpikeFaceWidget.swift
//  M1K3LiveActivityExtension
//
//  SPIKE (branch spike/widget-face, never lands as is): can M1K3's pixel face feel alive in a Home Screen
//  widget? Three widgets, one question each:
//    - Morph: does a face change between timeline entries animate, and how close together may entries be?
//    - Blink: can ONE entry change play a multi-step animation (eyes shut, then open)?
//    - Poke: does a tap on a widget button change the face, and how fast?
//  Every widget prints the entry's number and planned time beside a live system clock, so a screen
//  recording shows when each entry really appeared.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.3 (a spike; nothing here is measured yet),
//  Prior: TurnFaceMark (TurnBrand.swift) for the drawing.
//

import AppIntents
import M1K3LiveActivity
import SwiftUI
import WidgetKit

#if !SPIKE_APP
    /// What the widget extension can say about itself (the app has its own SpikeEnv).
    enum SpikeEnv {
        static func describe() async -> String {
            "in the widget extension (no app state, no BGTaskScheduler)"
        }
    }
#endif

// MARK: - Entry and timeline

struct SpikeFaceEntry: TimelineEntry {
    let date: Date
    let tick: Int
    let phase: TurnActivityPhase
    /// Seconds since the entry before it (0 for the first).
    let gap: Int
    let pokes: Int
    /// What Mini said when asked from inside the widget extension (the poke), or why it could not.
    var note: String = ""
}

enum SpikePlan {
    /// Gaps between entries, in seconds: slow ones first, then closer and closer, then slow again.
    static let gaps = [0, 10, 10, 5, 5, 5, 2, 2, 2, 2, 1, 1, 1, 1, 15, 30, 60]
    static let faces: [TurnActivityPhase] = [.ready, .thinking, .ready, .listening, .ready, .speaking, .ready, .paused]

    static func entries(from start: Date, pokes: Int) -> [SpikeFaceEntry] {
        var date = start
        return gaps.enumerated().map { index, gap in
            date = date.addingTimeInterval(TimeInterval(gap))
            return SpikeFaceEntry(date: date, tick: index, phase: faces[index % faces.count], gap: gap, pokes: pokes)
        }
    }
}

enum SpikeStore {
    static let pokesKey = "spike.pokes"
    static let pokedAtKey = "spike.pokedAt"
    static var pokes: Int {
        UserDefaults.standard.integer(forKey: pokesKey)
    }
}

struct SpikeFaceProvider: TimelineProvider {
    func placeholder(in _: Context) -> SpikeFaceEntry {
        SpikeFaceEntry(date: .now, tick: 0, phase: .ready, gap: 0, pokes: 0)
    }

    func getSnapshot(in context: Context, completion: @escaping (SpikeFaceEntry) -> Void) {
        completion(placeholder(in: context))
    }

    func getTimeline(in _: Context, completion: @escaping (Timeline<SpikeFaceEntry>) -> Void) {
        let entries = SpikePlan.entries(from: .now.addingTimeInterval(2), pokes: SpikeStore.pokes)
        // Ask again 20 s after the last entry: the recording shows whether (and when) the system agrees.
        completion(Timeline(entries: entries, policy: .after(entries[entries.count - 1].date.addingTimeInterval(20))))
    }
}

/// After a poke: the talking face at once, the resting face three seconds later, then nothing until the next poke.
struct SpikePokeProvider: TimelineProvider {
    func placeholder(in _: Context) -> SpikeFaceEntry {
        SpikeFaceEntry(date: .now, tick: 0, phase: .ready, gap: 0, pokes: 0)
    }

    func getSnapshot(in context: Context, completion: @escaping (SpikeFaceEntry) -> Void) {
        completion(placeholder(in: context))
    }

    func getTimeline(in _: Context, completion: @escaping (Timeline<SpikeFaceEntry>) -> Void) {
        let pokes = SpikeStore.pokes
        let pokedAt = UserDefaults.standard.double(forKey: SpikeStore.pokedAtKey)
        let fresh = pokedAt > 0 && Date.now.timeIntervalSince1970 - pokedAt < 3
        let note = UserDefaults.standard.string(forKey: "spike.mini") ?? ""
        var entries = [
            SpikeFaceEntry(date: .now, tick: pokes * 2, phase: fresh ? .speaking : .ready, gap: 0, pokes: pokes, note: note),
        ]
        if fresh {
            entries.append(SpikeFaceEntry(
                date: .now.addingTimeInterval(3), tick: pokes * 2 + 1, phase: .ready, gap: 3, pokes: pokes, note: note
            ))
        }
        completion(Timeline(entries: entries, policy: .never))
    }
}

struct SpikePokeIntent: AppIntent {
    static let title: LocalizedStringResource = "Poke the spike face"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        UserDefaults.standard.set(SpikeStore.pokes + 1, forKey: SpikeStore.pokesKey)
        UserDefaults.standard.set(Date.now.timeIntervalSince1970, forKey: SpikeStore.pokedAtKey)
        // Can the widget extension itself ask Apple's model? No app, no GPU of ours, no shared storage.
        UserDefaults.standard.set(await SpikeMini.say(), forKey: "spike.mini")
        UserDefaults.standard.set(Date.now.timeIntervalSince1970, forKey: SpikeStore.pokedAtKey)
        return .result()
    }
}

// MARK: - The face, cell by cell (so cells can animate; TurnFaceMark's Canvas cannot)

struct SpikeFaceCells: View {
    let phase: TurnActivityPhase
    /// Vertical scale of the eye row, for the blink.
    var eyeScaleY: CGFloat = 1

    var body: some View {
        GeometryReader { proxy in
            let cols = CGFloat(TurnFace.cols)
            let rows = CGFloat(TurnFace.rows)
            let unit = min(proxy.size.width / cols, proxy.size.height / rows)
            let originX = (proxy.size.width - unit * cols) / 2
            let originY = (proxy.size.height - unit * rows) / 2
            let lit = TurnFace.cells(for: phase)
            ZStack(alignment: .topLeading) {
                ForEach(0 ..< TurnFace.rows, id: \.self) { row in
                    ForEach(0 ..< TurnFace.cols, id: \.self) { col in
                        let isLit = lit.contains(TurnFace.Cell(col: col, row: row))
                        let isEyeRow = row >= TurnFace.leftEye.row - 1 && row <= TurnFace.leftEye.row + 1
                        Rectangle()
                            .fill(TurnBrand.phosphor)
                            .frame(width: unit, height: unit)
                            .scaleEffect(x: 1, y: isEyeRow ? eyeScaleY : 1)
                            .opacity(isLit ? 1 : 0)
                            .offset(x: originX + CGFloat(col) * unit, y: originY + CGFloat(row) * unit)
                    }
                }
            }
        }
        .aspectRatio(CGFloat(TurnFace.cols) / CGFloat(TurnFace.rows), contentMode: .fit)
    }
}

/// The evidence strip: which entry this is, when it was planned, and a clock the system keeps live.
struct SpikeStamp: View {
    let entry: SpikeFaceEntry
    let name: String

    var body: some View {
        VStack(spacing: 1) {
            Text("\(name) #\(entry.tick) +\(entry.gap)s")
            Text(entry.date, format: .dateTime.hour().minute().second())
            Text(entry.date, style: .timer)
        }
        .font(.system(size: 10, weight: .medium, design: .monospaced))
        .foregroundStyle(TurnBrand.detail)
        .multilineTextAlignment(.center)
    }
}

// MARK: - ASCII faces that tick: timer text in fonts whose digits are rows of a face (public API only)

/// The one thing iOS redraws every second in a widget is timer text. Each `M1K3Spike*` font (made by
/// scratch/widget-face/make_face_fonts.py from Silkscreen) draws the digits 0-9 as a row of ASCII art seven cells
/// wide and the colon as nothing. A row here shows ONE digit of the timer through a window: the last digit of the
/// seconds (a new frame every second), the tens of seconds (every ten), or the minutes (every minute).
enum SpikeAscii {
    static let size: CGFloat = 16
    /// One character cell: 875 of the font's 1000 units.
    static let cell: CGFloat = size * 0.875
    static let cols = 7
    static var rowWidth: CGFloat {
        cell * CGFloat(cols)
    }

    static func mono(_ text: String) -> some View {
        Text(verbatim: text)
            .font(.custom("M1K3SpikeMono", fixedSize: size))
            .foregroundStyle(TurnBrand.phosphor)
            .lineLimit(1)
            .fixedSize()
    }
}

struct SpikeTimerRow: View {
    let start: Date
    let font: String
    /// 0 = the seconds' last digit, 1 = the tens of seconds, 2 = the minutes' last digit.
    let digitFromRight: Int

    var body: some View {
        // Seven hidden cells give the row its size; the timer hangs off its trailing edge and is clipped to it.
        SpikeAscii.mono(String(repeating: "-", count: SpikeAscii.cols))
            .hidden()
            .overlay(alignment: .trailing) {
                Text(start, style: .timer)
                    .font(.custom(font, fixedSize: SpikeAscii.size))
                    .foregroundStyle(TurnBrand.phosphor)
                    .lineLimit(1)
                    .multilineTextAlignment(.trailing)
                    .frame(width: 1400, alignment: .trailing)
                    .offset(x: CGFloat(digitFromRight) * SpikeAscii.rowWidth)
            }
            .clipped()
    }
}

struct SpikeAsciiProvider: TimelineProvider {
    func placeholder(in _: Context) -> SpikeFaceEntry {
        SpikeFaceEntry(date: .now, tick: 0, phase: .ready, gap: 0, pokes: 0)
    }

    func getSnapshot(in context: Context, completion: @escaping (SpikeFaceEntry) -> Void) {
        completion(placeholder(in: context))
    }

    func getTimeline(in _: Context, completion: @escaping (Timeline<SpikeFaceEntry>) -> Void) {
        // One entry, never replaced: everything that moves is the system's own timer. It starts 50 s in the past
        // so a recording sees the minute row change after ten seconds.
        let entry = SpikeFaceEntry(date: .now.addingTimeInterval(-50), tick: 0, phase: .ready, gap: 0, pokes: 0)
        completion(Timeline(entries: [entry], policy: .never))
    }
}

/// The boxed face (kind kept from the first try, so the widget already on the Home Screen picks it up).
struct SpikeMorphWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "app.m1k3.spike.morph", provider: SpikeAsciiProvider()) { entry in
            VStack(spacing: 0) {
                SpikeTimerRow(start: entry.date, font: "M1K3SpikeAccent", digitFromRight: 2)
                SpikeAscii.mono("+-------+")
                HStack(spacing: 0) {
                    SpikeAscii.mono("|")
                    SpikeTimerRow(start: entry.date, font: "M1K3SpikeEyes", digitFromRight: 0)
                    SpikeAscii.mono("|")
                }
                HStack(spacing: 0) {
                    SpikeAscii.mono("|")
                    SpikeTimerRow(start: entry.date, font: "M1K3SpikeMouth", digitFromRight: 1)
                    SpikeAscii.mono("|")
                }
                SpikeAscii.mono("+-------+")
            }
            .overlay(alignment: .bottomTrailing) {
                // Control: a plain system timer. If this ticks and the face does not, the face's layout is at fault.
                Text(entry.date, style: .timer)
                    .font(.system(size: 8, design: .monospaced))
                    .foregroundStyle(TurnBrand.detail)
                    .multilineTextAlignment(.trailing)
                    .frame(width: 60, alignment: .trailing)
                    .offset(x: 6, y: 8)
            }
            .containerBackground(TurnBrand.ink, for: .widget)
        }
        .configurationDisplayName("Spike: ASCII face")
        .description("A text face that ticks with the system timer.")
        .supportedFamilies([.systemSmall])
    }
}

/// The fox (kind kept from the first try).
struct SpikeBlinkWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "app.m1k3.spike.blink", provider: SpikeAsciiProvider()) { entry in
            VStack(spacing: 0) {
                SpikeTimerRow(start: entry.date, font: "M1K3SpikeAccent", digitFromRight: 2)
                SpikeAscii.mono(" /\\   /\\ ")
                HStack(spacing: 0) {
                    SpikeAscii.mono("(")
                    SpikeTimerRow(start: entry.date, font: "M1K3SpikeEyes", digitFromRight: 0)
                    SpikeAscii.mono(")")
                }
                HStack(spacing: 0) {
                    SpikeAscii.mono("(")
                    SpikeTimerRow(start: entry.date, font: "M1K3SpikeMouth", digitFromRight: 1)
                    SpikeAscii.mono(")")
                }
                SpikeAscii.mono(" \\_____/ ")
            }
            .overlay(alignment: .bottomTrailing) {
                // Control: a plain system timer. If this ticks and the face does not, the face's layout is at fault.
                Text(entry.date, style: .timer)
                    .font(.system(size: 8, design: .monospaced))
                    .foregroundStyle(TurnBrand.detail)
                    .multilineTextAlignment(.trailing)
                    .frame(width: 60, alignment: .trailing)
                    .offset(x: 6, y: 8)
            }
            .containerBackground(TurnBrand.ink, for: .widget)
        }
        .configurationDisplayName("Spike: ASCII fox")
        .description("A text fox that ticks with the system timer.")
        .supportedFamilies([.systemSmall])
    }
}

// MARK: - 3. Poke: a button in the widget

struct SpikePokeWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "app.m1k3.spike.poke", provider: SpikePokeProvider()) { entry in
            VStack(spacing: 4) {
                Button(intent: SpikePokeIntent()) {
                    SpikeFaceCells(phase: entry.phase)
                        .animation(.spring(duration: 0.4), value: entry.tick)
                }
                .buttonStyle(.plain)
                Text(entry.note.isEmpty ? "pokes \(entry.pokes) #\(entry.tick)" : "\(entry.pokes): \(entry.note)")
                    .font(.system(size: 9, weight: .medium, design: .monospaced))
                    .foregroundStyle(TurnBrand.detail)
                    .lineLimit(3)
                    .minimumScaleFactor(0.7)
                    .multilineTextAlignment(.center)
                if #available(iOS 27.0, *) {
                    // The zero-setup door: a Live Activity intent, performed in the APP's process.
                    Button(intent: SpikeWidgetGPUIntent()) {
                        Text("gpu test")
                            .font(.system(size: 10, weight: .bold, design: .monospaced))
                            .foregroundStyle(TurnBrand.ink)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(TurnBrand.phosphor, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .containerBackground(TurnBrand.ink, for: .widget)
        }
        .configurationDisplayName("Spike: poke")
        .description("Tap the face.")
        .supportedFamilies([.systemSmall])
    }
}
