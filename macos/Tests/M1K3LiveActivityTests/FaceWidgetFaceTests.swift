import Foundation
import M1K3LiveActivity
import Testing

/// The source every face font is drawn from (`tools/widget/face_frames.json`), read from the checkout.
struct FaceFrameSource: Decodable {
    let pixel: Int
    let cellWidth: Int
    let cellHeight: Int
    let rowCells: Int
    let glyphs: [String: [String]]
    let fonts: [String: [String]]

    static let macosRoot = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

    static func load() throws -> FaceFrameSource {
        let url = macosRoot.appendingPathComponent("tools/widget/face_frames.json")
        return try JSONDecoder().decode(FaceFrameSource.self, from: Data(contentsOf: url))
    }

    func frame(_ font: FaceWidgetFont, _ digit: Int) throws -> String {
        try #require(fonts[font.family])[digit]
    }
}

/// Which row of the face is drawn from which font, and what drives it. The Swift side names a handful of
/// frames by digit; these pins hold those names to what the fonts actually draw there.
struct FaceWidgetFaceTests {
    @Test("the grid the views lay out on is the grid the fonts are drawn on")
    func gridMatchesTheSource() throws {
        let source = try FaceFrameSource.load()
        #expect(FaceWidgetGrid.cellWidth == source.cellWidth)
        #expect(FaceWidgetGrid.cellHeight == source.cellHeight)
        #expect(FaceWidgetGrid.rowCells == source.rowCells)
        #expect(FaceWidgetGrid.rowWidth(fontSize: 16) == 98)
        #expect(FaceWidgetGrid.cellWidth(fontSize: 16) == 14)
    }

    @Test("the face is a row with a cell of box either side: 126 points at size 16, the narrowest it must fit")
    func faceWidth() {
        #expect(FaceWidgetGrid.faceWidth(fontSize: 16) == 126)
        #expect(FaceWidgetGrid.faceWidth(fontSize: 12) == 94.5)
    }

    /// The timer is right-aligned in a wide frame whose trailing edge is the window's. Digit `place` from
    /// the right then spans from `-(place + 1)` rows to `-place` rows, and the offset must bring exactly
    /// that span onto the window, which is the last row's width.
    @Test("sliding the timer puts the wanted digit, and only it, in the window", arguments: [0, 1, 2])
    func windowShowsTheWantedDigit(place: Int) {
        let row = FaceWidgetGrid.rowWidth(fontSize: 16)
        let offset = FaceWidgetGrid.windowOffset(place: place, fontSize: 16)
        let digitLeading = -Double(place + 1) * row + offset
        let digitTrailing = -Double(place) * row + offset
        #expect(digitLeading == -row)
        #expect(digitTrailing == 0)
    }

    @Test("the timer's frame holds the longest timer there is: hours, minutes and seconds, two digits each")
    func timerFrameHoldsSixDigits() {
        #expect(FaceWidgetGrid.timerRows >= 6)
        #expect(FaceWidgetGrid.timerWidth(fontSize: 16) == Double(FaceWidgetGrid.timerRows) * 98)
    }

    @Test("every face font is listed in the extension's UIAppFonts", arguments: FaceWidgetFont.allCases)
    func projectListsTheFont(font: FaceWidgetFont) throws {
        let project = try String(contentsOf: FaceFrameSource.macosRoot.appendingPathComponent("project.yml"), encoding: .utf8)
        let fonts = try #require(project.range(of: #"UIAppFonts:\n(\s+- \S+\.ttf\n)+"#, options: .regularExpression))
        #expect(project[fonts].contains("- \(font.fileName)\n"), "\(font.fileName) is not under UIAppFonts in project.yml")
    }

    @Test("every font the code names is drawn, and nothing is drawn that the code does not name")
    func fontsMatchTheSource() throws {
        let source = try FaceFrameSource.load()
        #expect(Set(source.fonts.keys) == Set(FaceWidgetFont.allCases.map(\.family)))
    }

    @Test("the frames the code names by digit are what the fonts draw there")
    func namedFramesAreTheDrawnOnes() throws {
        let source = try FaceFrameSource.load()
        #expect(try source.frame(.eyes, FaceWidgetFrame.eyesOpen) == " o   o ")
        #expect(try source.frame(.eyes, FaceWidgetFrame.eyesShut) == " -   - ")
        #expect(try source.frame(.mouth, FaceWidgetFrame.mouthSmile) == " \\___/ ")
        #expect(try source.frame(.mouth, FaceWidgetFrame.mouthFlat) == "  ___  ")
        #expect(try source.frame(.accent, FaceWidgetFrame.accentNone) == "       ")
        #expect(try source.frame(.talk, FaceWidgetFrame.talkRest) == " \\___/ ")
        #expect(try source.frame(.talk, FaceWidgetFrame.talkOpen) == "   O   ")
        #expect(try source.frame(.sleep, FaceWidgetFrame.sleepZs) == "    zZ ")
    }

    @Test("a finished burst of talk rests on the smile: its timer stops on a zero")
    func talkRestsOnTheSmile() throws {
        let source = try FaceFrameSource.load()
        #expect(try source.frame(.talk, 0) == source.frame(.mouth, FaceWidgetFrame.mouthSmile))
    }

    @Test("the mouth only has six tens of seconds, and the spare digits draw the smile, not nothing")
    func spareMouthDigitsSmile() throws {
        let source = try FaceFrameSource.load()
        for digit in 6 ... 9 {
            #expect(try source.frame(.mouth, digit) == " \\___/ ")
        }
    }

    @Test("idle: the eyes change each second, the mouth each ten, the mark above each minute")
    func idleTicks() {
        let look = FaceWidgetLook(mood: .idle, still: false)
        #expect(look.eyes == FaceWidgetRow(font: .eyes, drive: .ticking(place: 0)))
        #expect(look.mouth == FaceWidgetRow(font: .mouth, drive: .ticking(place: 1)))
        #expect(look.accent == FaceWidgetRow(font: .accent, drive: .ticking(place: 2)))
    }

    @Test("talking: the mouth runs the talk frames on a timer that ends, the eyes carry on")
    func talkingMovesTheMouth() {
        let look = FaceWidgetLook(mood: .talking, still: false)
        #expect(look.mouth == FaceWidgetRow(font: .talk, drive: .talking))
        #expect(look.eyes == FaceWidgetRow(font: .eyes, drive: .ticking(place: 0)))
        #expect(look.accent == FaceWidgetRow(font: .accent, drive: .still(frame: FaceWidgetFrame.accentNone)))
    }

    @Test("asleep: eyes shut and mouth flat stay put, only the Zs move")
    func asleepOnlyTheZsMove() {
        let look = FaceWidgetLook(mood: .asleep, still: false)
        #expect(look.eyes == FaceWidgetRow(font: .eyes, drive: .still(frame: FaceWidgetFrame.eyesShut)))
        #expect(look.mouth == FaceWidgetRow(font: .mouth, drive: .still(frame: FaceWidgetFrame.mouthFlat)))
        #expect(look.accent == FaceWidgetRow(font: .sleep, drive: .ticking(place: 0)))
    }

    @Test("a still face moves nothing, in any mood (Reduce Motion, Always-On, the placeholder)", arguments: FaceWidgetMood.allCases)
    func stillFacesDoNotMove(mood: FaceWidgetMood) {
        let look = FaceWidgetLook(mood: mood, still: true)
        #expect(!look.moves)
        #expect(FaceWidgetLook(mood: mood, still: false).moves)
    }

    @Test("still faces keep the mood readable: asleep shows its Zs, talking an open mouth")
    func stillFacesKeepTheMood() {
        #expect(FaceWidgetLook(mood: .asleep, still: true).accent
            == FaceWidgetRow(font: .sleep, drive: .still(frame: FaceWidgetFrame.sleepZs)))
        #expect(FaceWidgetLook(mood: .talking, still: true).mouth
            == FaceWidgetRow(font: .talk, drive: .still(frame: FaceWidgetFrame.talkOpen)))
        #expect(FaceWidgetLook(mood: .idle, still: true).eyes
            == FaceWidgetRow(font: .eyes, drive: .still(frame: FaceWidgetFrame.eyesOpen)))
    }
}
