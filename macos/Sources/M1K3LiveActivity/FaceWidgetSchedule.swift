//
//  FaceWidgetSchedule.swift
//  M1K3LiveActivity
//
//  When the Home Screen face is idle, talking or asleep, and the few moments WidgetKit is asked to redraw
//  it. The frames move on a timer by themselves, so a day needs only a handful of entries: now, the end of
//  a burst of talk, the line going away, bedtime and morning. WidgetKit does not promise an entry lands on
//  its second, which is why the talk timer stops itself (`FaceWidgetRow.Drive.talking`).
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.8 (pure and pinned; the hours and the twenty minutes are
//  by feel), Prior: none (new file).

import Foundation

public enum FaceWidgetSchedule {
    /// How long the mouth moves after a tap.
    public static let talkSeconds: TimeInterval = 10
    /// How long the line stays under the face.
    public static let lineLifetime: TimeInterval = 20 * 60
    /// Asleep from this hour...
    public static let bedtimeHour = 23
    /// ...until this one.
    public static let wakeHour = 7

    public struct Step: Equatable, Sendable {
        public let date: Date
        public let mood: FaceWidgetMood
        public let showsLine: Bool

        public init(date: Date, mood: FaceWidgetMood, showsLine: Bool) {
            self.date = date
            self.mood = mood
            self.showsLine = showsLine
        }
    }

    public static func isNight(_ date: Date, calendar: Calendar) -> Bool {
        let hour = calendar.component(.hour, from: date)
        return hour >= bedtimeHour || hour < wakeHour
    }

    /// The last answer's time, unless it is in the future (the clock was set back): then it never happened.
    private static func past(_ spokeAt: Date?, at date: Date) -> Date? {
        guard let spokeAt, spokeAt <= date else { return nil }
        return spokeAt
    }

    public static func mood(at date: Date, spokeAt: Date?, calendar: Calendar) -> FaceWidgetMood {
        if let spoke = past(spokeAt, at: date), date < spoke.addingTimeInterval(talkSeconds) { return .talking }
        return isNight(date, calendar: calendar) ? .asleep : .idle
    }

    public static func showsLine(at date: Date, spokeAt: Date?) -> Bool {
        guard let spoke = past(spokeAt, at: date) else { return false }
        return date < spoke.addingTimeInterval(lineLifetime)
    }

    /// The talk timer's span. It starts a second before the tap, so the first frame drawn is already an
    /// open mouth (a zero is the resting smile), and it stops on the next zero, `talkSeconds` after it began.
    public static func talkTimer(spokeAt: Date) -> ClosedRange<Date> {
        let start = spokeAt.addingTimeInterval(-1)
        return start ... start.addingTimeInterval(talkSeconds)
    }

    /// The top of the hour: the frames then follow the wall clock's own seconds and minutes, and every
    /// face on the screen keeps time with the others.
    public static func timerAnchor(for date: Date, calendar: Calendar) -> Date {
        calendar.dateInterval(of: .hour, for: date)?.start ?? date
    }

    /// The redraws from `now` through the next bedtime and the next morning, in order, each one a change.
    public static func steps(from now: Date, spokeAt: Date?, calendar: Calendar) -> [Step] {
        let spoke = past(spokeAt, at: now)
        var moments = [now]
        if let spoke {
            moments.append(spoke.addingTimeInterval(talkSeconds))
            moments.append(spoke.addingTimeInterval(lineLifetime))
        }
        for hour in [bedtimeHour, wakeHour] {
            let turn = DateComponents(hour: hour, minute: 0, second: 0)
            if let next = calendar.nextDate(after: now, matching: turn, matchingPolicy: .nextTime) {
                moments.append(next)
            }
        }
        var steps: [Step] = []
        for date in moments.filter({ $0 >= now }).sorted() {
            let step = Step(
                date: date,
                mood: mood(at: date, spokeAt: spoke, calendar: calendar),
                showsLine: showsLine(at: date, spokeAt: spoke)
            )
            if let last = steps.last, last.mood == step.mood, last.showsLine == step.showsLine { continue }
            steps.append(step)
        }
        return steps
    }
}
