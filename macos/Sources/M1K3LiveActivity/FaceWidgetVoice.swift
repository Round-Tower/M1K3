//
//  FaceWidgetVoice.swift
//  M1K3LiveActivity
//
//  What the Home Screen face says when it is tapped: one of sixteen house lines, four for each part of
//  the day, said in turn. Written by us, not by a model, on purpose. Apple's on-device model was tried
//  for this on 2026-12-28 (five wordings, 288 samples, five languages; the record is
//  `docs/evals/2026-12-28-face-widget-lines.md`): it parroted its instructions, turned cloying, invented
//  clock times, or broke a house line it was asked to reword. A line on the Home Screen is the whole of
//  what the face says, with nobody reading it first, so it is one we wrote.
//
//  The English is here so a test can hold every line to the extension's catalog (four translations each,
//  each one wrapping into the two lines under the face); the extension resolves it by this text.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.75 (the rotation and the catalog cover are pinned; the
//  words are by feel and the translations have had no native read), Prior: none (new file).

import Foundation

public enum FaceWidgetDayPart: String, Sendable, CaseIterable {
    case morning, afternoon, evening, night

    /// Night is exactly the hours the face sleeps.
    public static func at(_ date: Date, calendar: Calendar) -> FaceWidgetDayPart {
        if FaceWidgetSchedule.isNight(date, calendar: calendar) { return .night }
        let hour = calendar.component(.hour, from: date)
        if hour < 12 { return .morning }
        return hour < 18 ? .afternoon : .evening
    }
}

public enum FaceWidgetLine: String, Sendable, CaseIterable {
    case morning1, morning2, morning3, morning4
    case afternoon1, afternoon2, afternoon3, afternoon4
    case evening1, evening2, evening3, evening4
    case night1, night2, night3, night4

    /// The room under the face in the small widget: two lines of about this many characters. Every line,
    /// in every language, must wrap into it (`fits`), or the widget cuts it off.
    public static let lineWidth = 22
    public static let lineCount = 2

    /// The text broken at spaces into lines of `lineWidth` at most, the way the widget wraps it. A word
    /// longer than a line stands alone (and fails `fits`).
    public static func wrapped(_ text: String) -> [String] {
        var lines: [String] = []
        var current = ""
        for word in text.split(separator: " ") {
            if current.isEmpty {
                current = String(word)
            } else if current.count + 1 + word.count <= lineWidth {
                current += " " + word
            } else {
                lines.append(current)
                current = String(word)
            }
        }
        if !current.isEmpty { lines.append(current) }
        return lines
    }

    public static func fits(_ text: String) -> Bool {
        let lines = wrapped(text)
        return lines.count <= lineCount && lines.allSatisfy { $0.count <= lineWidth }
    }

    public var dayPart: FaceWidgetDayPart {
        switch self {
        case .morning1, .morning2, .morning3, .morning4: .morning
        case .afternoon1, .afternoon2, .afternoon3, .afternoon4: .afternoon
        case .evening1, .evening2, .evening3, .evening4: .evening
        case .night1, .night2, .night3, .night4: .night
        }
    }

    /// The line in English: also its key in the extension's string catalog.
    public var english: String {
        switch self {
        case .morning1: "Morning. What are we making?"
        case .morning2: "Up already? Good. I was bored."
        case .morning3: "Morning. I kept the screen warm."
        case .morning4: "There you are. I've been up for hours."
        case .afternoon1: "Still here. Where else would I be?"
        case .afternoon2: "Poke me again. I dare you."
        case .afternoon3: "I was just thinking about you."
        case .afternoon4: "Afternoon. Got something for me?"
        case .evening1: "Evening. Tell me about your day."
        case .evening2: "Long day? I've got time."
        case .evening3: "Nearly done? I'm not."
        case .evening4: "Good timing. I was getting bored."
        case .night1: "Shh. I was asleep."
        case .night2: "Five more minutes."
        case .night3: "It's late. Even I think so."
        case .night4: "Go to bed. I'll mind the screen."
        }
    }

    /// Said in turn: taps in a row never repeat a line until all four are said.
    public static func pick(dayPart: FaceWidgetDayPart, taps: Int) -> FaceWidgetLine {
        let lines = allCases.filter { $0.dayPart == dayPart }
        let index = ((taps % lines.count) + lines.count) % lines.count
        return lines[index]
    }
}

/// The little the face keeps between taps, in the extension's own defaults: which line it last said,
/// when, and how many taps it has had. Every field is optional so a record written by an older build
/// never fails to read.
public struct FaceWidgetMemory: Codable, Equatable, Sendable {
    /// A `FaceWidgetLine` raw value: the words are resolved when drawn, in the language of the day.
    public var line: String?
    public var spokeAt: Date?
    public var taps: Int?

    public init(line: String? = nil, spokeAt: Date? = nil, taps: Int? = nil) {
        self.line = line
        self.spokeAt = spokeAt
        self.taps = taps
    }

    public var tapCount: Int {
        taps ?? 0
    }

    /// The line last said, if the record names one this build knows.
    public var lastLine: FaceWidgetLine? {
        line.flatMap(FaceWidgetLine.init(rawValue:))
    }

    /// The record after a tap at `date`: the next line for that part of the day, and one more tap.
    public func tapped(at date: Date, calendar: Calendar) -> FaceWidgetMemory {
        let next = FaceWidgetLine.pick(dayPart: .at(date, calendar: calendar), taps: tapCount)
        return FaceWidgetMemory(line: next.rawValue, spokeAt: date, taps: tapCount + 1)
    }

    public func encoded() -> Data? {
        try? JSONEncoder().encode(self)
    }

    /// Nothing saved, or anything unreadable, is a face that has never spoken.
    public static func decode(_ data: Data?) -> FaceWidgetMemory {
        guard let data, let memory = try? JSONDecoder().decode(FaceWidgetMemory.self, from: data) else {
            return FaceWidgetMemory()
        }
        return memory
    }
}
