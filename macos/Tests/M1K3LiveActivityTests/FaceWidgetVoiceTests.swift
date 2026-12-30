import Foundation
import M1K3LiveActivity
import Testing

/// What the face says when tapped: the house lines, their turn, their cover in the extension's string
/// catalog, and the little it remembers between taps.
struct FaceWidgetVoiceTests {
    private let calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Europe/Dublin") ?? .gmt
        return calendar
    }()

    private func at(_ hour: Int) -> Date {
        calendar.date(from: DateComponents(year: 2026, month: 12, day: 28, hour: hour)) ?? .distantPast
    }

    @Test("the day has four parts, and night is the hours the face sleeps")
    func dayParts() {
        #expect(FaceWidgetDayPart.at(at(7), calendar: calendar) == .morning)
        #expect(FaceWidgetDayPart.at(at(11), calendar: calendar) == .morning)
        #expect(FaceWidgetDayPart.at(at(12), calendar: calendar) == .afternoon)
        #expect(FaceWidgetDayPart.at(at(17), calendar: calendar) == .afternoon)
        #expect(FaceWidgetDayPart.at(at(18), calendar: calendar) == .evening)
        #expect(FaceWidgetDayPart.at(at(22), calendar: calendar) == .evening)
        #expect(FaceWidgetDayPart.at(at(23), calendar: calendar) == .night)
        #expect(FaceWidgetDayPart.at(at(6), calendar: calendar) == .night)
        for hour in 0 ..< 24 {
            let isNight = FaceWidgetDayPart.at(at(hour), calendar: calendar) == .night
            #expect(isNight == FaceWidgetSchedule.isNight(at(hour), calendar: calendar))
        }
    }

    @Test("every part of the day has four house lines", arguments: FaceWidgetDayPart.allCases)
    func fourLinesEach(part: FaceWidgetDayPart) {
        #expect(FaceWidgetLine.allCases.count(where: { $0.dayPart == part }) == 4)
    }

    @Test("house lines are said in turn, so four taps running give four lines", arguments: FaceWidgetDayPart.allCases)
    func linesRotate(part: FaceWidgetDayPart) {
        let picked = (0 ..< 4).map { FaceWidgetLine.pick(dayPart: part, taps: $0) }
        #expect(Set(picked).count == 4)
        #expect(picked.allSatisfy { $0.dayPart == part })
        #expect(FaceWidgetLine.pick(dayPart: part, taps: 4) == picked[0])
        #expect(FaceWidgetLine.pick(dayPart: part, taps: -1).dayPart == part)
    }

    @Test("no two lines are the same words")
    func linesAreDistinct() {
        #expect(Set(FaceWidgetLine.allCases.map(\.english)).count == FaceWidgetLine.allCases.count)
    }

    @Test("the look is not the voice: no line says villain or scheme")
    func noVillainInTheLines() {
        let all = FaceWidgetLine.allCases.map(\.english).joined(separator: " ").lowercased()
        for word in ["villain", "scheme", "evil", "listening", "watching"] {
            #expect(!all.contains(word))
        }
    }

    /// The extension's catalog, read from the checkout: key → locale → translated value.
    private func catalog() throws -> [String: [String: String]] {
        struct Catalog: Decodable {
            struct Entry: Decodable {
                struct Localization: Decodable {
                    struct Unit: Decodable { let state: String; let value: String }
                    let stringUnit: Unit?
                }

                let localizations: [String: Localization]?
            }

            let strings: [String: Entry]
        }
        let url = FaceFrameSource.macosRoot.appendingPathComponent("M1K3LiveActivityExtension/Localizable.xcstrings")
        let decoded = try JSONDecoder().decode(Catalog.self, from: Data(contentsOf: url))
        return decoded.strings.mapValues { entry in
            (entry.localizations ?? [:]).compactMapValues { $0.stringUnit?.state == "translated" ? $0.stringUnit?.value : nil }
        }
    }

    /// Translations of this catalog held for a native reader (`docs/l10n/pending-review.json`): key → locale → draft.
    /// A held line shows in English until it is approved.
    private func held() throws -> [String: [String: String]] {
        struct Row: Decodable { let catalog: String; let key: String; let locale: String; let value: String? }
        let url = FaceFrameSource.macosRoot.appendingPathComponent("docs/l10n/pending-review.json")
        let rows = try JSONDecoder().decode([Row].self, from: Data(contentsOf: url))
        return rows.filter { $0.catalog == "M1K3LiveActivityExtension/Localizable.xcstrings" }
            .reduce(into: [:]) { held, row in held[row.key, default: [:]][row.locale] = row.value }
    }

    @Test("every line is translated or held for a reader in all four languages, and wraps into two lines under the face in each", arguments: FaceWidgetLine.allCases)
    func catalogCoversEveryLine(line: FaceWidgetLine) throws {
        #expect(FaceWidgetLine.fits(line.english), "\(FaceWidgetLine.wrapped(line.english))")
        let translations = try #require(try catalog()[line.english], "\(line.english) is not in the catalog")
        let waiting = try held()[line.english] ?? [:]
        for locale in ["de", "es", "fr", "pt-BR"] {
            let value = try #require(translations[locale] ?? waiting[locale], "\(line.english) has no \(locale)")
            #expect(!value.isEmpty)
            #expect(FaceWidgetLine.fits(value), "\(locale): \(FaceWidgetLine.wrapped(value))")
        }
    }

    @Test("a line wraps at spaces into lines of 22 at most, and fits when that is two lines or fewer")
    func wrapping() {
        #expect(FaceWidgetLine.wrapped("Morning. What are we making?") == ["Morning. What are we", "making?"])
        #expect(FaceWidgetLine.fits("Morning. What are we making?"))
        #expect(FaceWidgetLine.wrapped("Five more minutes.") == ["Five more minutes."])
        // Three lines: too long for the room under the face.
        #expect(!FaceWidgetLine.fits("Geh schlafen. Ich passe auf den Bildschirm auf."))
        // One word wider than a line cannot wrap at all.
        #expect(!FaceWidgetLine.fits("Donaudampfschifffahrtsgesellschaft"))
        // French's narrow no-break space keeps the question mark on its word.
        #expect(FaceWidgetLine.wrapped("Alors, tu as quelque chose pour moi\u{202F}?").last == "chose pour moi\u{202F}?")
        #expect(FaceWidgetLine.wrapped("").isEmpty)
    }

    @Test("the hint shown before the first tap fits too, in every language")
    func hintFits() throws {
        let hint = "Tap my face."
        #expect(FaceWidgetLine.fits(hint))
        for (locale, value) in try #require(try catalog()[hint]) {
            #expect(FaceWidgetLine.fits(value), "\(locale): \(value)")
        }
    }

    @Test("what it remembers survives a round trip")
    func memoryRoundTrips() throws {
        let memory = FaceWidgetMemory(line: "evening2", spokeAt: Date(timeIntervalSince1970: 1_800_000_000), taps: 4)
        #expect(try FaceWidgetMemory.decode(#require(memory.encoded())) == memory)
        #expect(memory.lastLine == .evening2)
    }

    @Test("nothing saved, an empty record and junk all read as a face that has never spoken")
    func memoryDecodesAnything() {
        #expect(FaceWidgetMemory.decode(nil) == FaceWidgetMemory())
        #expect(FaceWidgetMemory.decode(Data("{}".utf8)) == FaceWidgetMemory())
        #expect(FaceWidgetMemory.decode(Data("not json".utf8)) == FaceWidgetMemory())
        #expect(FaceWidgetMemory().tapCount == 0)
        #expect(FaceWidgetMemory().lastLine == nil)
        // A line a later build named, read by this one: no line, and the taps still count.
        #expect(FaceWidgetMemory(line: "midnight9", taps: 2).lastLine == nil)
    }

    @Test("a tap records the next line for that part of the day, the moment, and one more tap")
    func memoryTaps() {
        let morning = at(9)
        let first = FaceWidgetMemory().tapped(at: morning, calendar: calendar)
        #expect(first == FaceWidgetMemory(line: "morning1", spokeAt: morning, taps: 1))
        let second = first.tapped(at: morning.addingTimeInterval(5), calendar: calendar)
        #expect(second.lastLine == .morning2)
        #expect(second.tapCount == 2)
        // The part of the day is the tap's, not the last one's.
        #expect(second.tapped(at: at(23), calendar: calendar).lastLine?.dayPart == .night)
    }
}
