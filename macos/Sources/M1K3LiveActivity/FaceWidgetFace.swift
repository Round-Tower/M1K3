//
//  FaceWidgetFace.swift
//  M1K3LiveActivity
//
//  M1K3's face on the Home Screen: which row is drawn from which font, and what makes it move.
//
//  A widget is a picture WidgetKit archives; the one thing in it that changes every second is a timer
//  `Text`. So the face is three timer rows, each set in a font whose digit glyphs are whole drawn rows
//  (`tools/widget/make_face_fonts.py`, from `tools/widget/face_frames.json`), and each showing ONE digit of
//  the timer through a clipped window: the seconds' last digit moves the eyes, the tens of seconds the
//  mouth, the minutes' last digit the mark above the head. Public API only, about one frame a second.
//
//  This file is the plan, not the drawing: the extension's views read a `FaceWidgetLook` and lay it out.
//  A still look (Reduce Motion, Always-On, the placeholder) shows fixed digits in the same fonts, so the
//  face is the same face with nothing moving.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.75 (the trick ticked once a second on an iPhone 17 Pro,
//  iOS 27.2, in a scratch build the same day; the moods, the bounded talk timer and the still looks are
//  new here and owed on a phone), Prior: none (new file).
//  Context: Kev, 2026-12-28, on a face that differs from the pixel face elsewhere: "happy for it to be
//  different and unique".

import Foundation

/// What the face is doing. One per timeline entry (`FaceWidgetSchedule`).
public enum FaceWidgetMood: String, Sendable, CaseIterable {
    case idle
    /// A tap was just answered: the mouth moves for `FaceWidgetSchedule.talkSeconds`.
    case talking
    /// Night hours: eyes shut, Zs above.
    case asleep
}

/// The fonts the face is set in. The raw value is the family AND PostScript name (FaceWidgetFontTests).
public enum FaceWidgetFont: String, Sendable, CaseIterable {
    case eyes = "M1K3FaceEyes"
    case mouth = "M1K3FaceMouth"
    case accent = "M1K3FaceAccent"
    case talk = "M1K3FaceTalk"
    case sleep = "M1K3FaceSleep"

    public var family: String {
        rawValue
    }

    public var fileName: String {
        rawValue + ".ttf"
    }
}

/// The frames the code names by digit. FaceWidgetFaceTests holds each to what the font draws there.
public enum FaceWidgetFrame {
    public static let eyesOpen = 0
    public static let eyesShut = 2
    public static let mouthSmile = 0
    public static let mouthFlat = 1
    public static let accentNone = 0
    /// Where a finished burst of talk stops (its timer ends on a zero): the smile.
    public static let talkRest = 0
    public static let talkOpen = 3
    public static let sleepZs = 2
}

/// The pixel grid the fonts are drawn on: a cell is 7 pixels by 8, a line is 8 pixels (the font size),
/// a row is 7 cells.
public enum FaceWidgetGrid {
    public static let cellWidth = 7
    public static let cellHeight = 8
    public static let rowCells = 7

    public static func cellWidth(fontSize: Double) -> Double {
        fontSize * Double(cellWidth) / Double(cellHeight)
    }

    public static func rowWidth(fontSize: Double) -> Double {
        cellWidth(fontSize: fontSize) * Double(rowCells)
    }

    /// The whole face: a row with one cell of box either side.
    public static func faceWidth(fontSize: Double) -> Double {
        cellWidth(fontSize: fontSize) * Double(rowCells + 2)
    }

    /// The most digits a timer shows ("15:59:59" is six), with room to spare: the timer is laid out this
    /// many rows wide so it is never truncated.
    public static let timerRows = 8

    public static func timerWidth(fontSize: Double) -> Double {
        rowWidth(fontSize: fontSize) * Double(timerRows)
    }

    /// How far right to slide a right-aligned timer so its digit `place` (0 the last) fills a window one
    /// row wide whose trailing edge is the timer's own.
    public static func windowOffset(place: Int, fontSize: Double) -> Double {
        Double(place) * rowWidth(fontSize: fontSize)
    }
}

/// One row of the face: its font, and what picks the frame.
public struct FaceWidgetRow: Equatable, Sendable {
    public enum Drive: Equatable, Sendable {
        /// A fixed frame, drawn as that digit.
        case still(frame: Int)
        /// One digit of the wall-clock timer, counted from the right: 0 the seconds' last digit, 1 the tens
        /// of seconds, 2 the minutes' last digit.
        case ticking(place: Int)
        /// The seconds' last digit of a timer that runs for `talkSeconds` from the tap and then stops by
        /// itself, on a zero. It must not depend on a later timeline entry arriving on time to stop.
        case talking
    }

    public let font: FaceWidgetFont
    public let drive: Drive

    public init(font: FaceWidgetFont, drive: Drive) {
        self.font = font
        self.drive = drive
    }

    public var moves: Bool {
        if case .still = drive { false } else { true }
    }
}

/// The three rows for a mood.
public struct FaceWidgetLook: Equatable, Sendable {
    public let accent: FaceWidgetRow
    public let eyes: FaceWidgetRow
    public let mouth: FaceWidgetRow

    /// - Parameter still: nothing may move (Reduce Motion, Always-On, the placeholder).
    public init(mood: FaceWidgetMood, still: Bool) {
        let noMark = FaceWidgetRow(font: .accent, drive: .still(frame: FaceWidgetFrame.accentNone))
        let openEyes = FaceWidgetRow(font: .eyes, drive: still ? .still(frame: FaceWidgetFrame.eyesOpen) : .ticking(place: 0))
        switch mood {
        case .idle:
            accent = still ? noMark : FaceWidgetRow(font: .accent, drive: .ticking(place: 2))
            eyes = openEyes
            mouth = FaceWidgetRow(font: .mouth, drive: still ? .still(frame: FaceWidgetFrame.mouthSmile) : .ticking(place: 1))
        case .talking:
            accent = noMark
            eyes = openEyes
            mouth = FaceWidgetRow(font: .talk, drive: still ? .still(frame: FaceWidgetFrame.talkOpen) : .talking)
        case .asleep:
            accent = FaceWidgetRow(font: .sleep, drive: still ? .still(frame: FaceWidgetFrame.sleepZs) : .ticking(place: 0))
            eyes = FaceWidgetRow(font: .eyes, drive: .still(frame: FaceWidgetFrame.eyesShut))
            mouth = FaceWidgetRow(font: .mouth, drive: .still(frame: FaceWidgetFrame.mouthFlat))
        }
    }

    public var moves: Bool {
        accent.moves || eyes.moves || mouth.moves
    }
}
