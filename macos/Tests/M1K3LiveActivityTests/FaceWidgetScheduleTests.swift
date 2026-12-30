import Foundation
import M1K3LiveActivity
import Testing

/// When the face is idle, talking or asleep, and the handful of moments WidgetKit is asked to redraw it.
struct FaceWidgetScheduleTests {
    private let calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Europe/Dublin") ?? .gmt
        return calendar
    }()

    private func at(_ hour: Int, _ minute: Int = 0, _ second: Int = 0, day: Int = 28) -> Date {
        let parts = DateComponents(year: 2026, month: 12, day: day, hour: hour, minute: minute, second: second)
        return calendar.date(from: parts) ?? .distantPast
    }

    @Test("asleep from eleven at night until seven in the morning")
    func nightHours() {
        #expect(!FaceWidgetSchedule.isNight(at(22, 59, 59), calendar: calendar))
        #expect(FaceWidgetSchedule.isNight(at(23), calendar: calendar))
        #expect(FaceWidgetSchedule.isNight(at(3), calendar: calendar))
        #expect(FaceWidgetSchedule.isNight(at(6, 59, 59), calendar: calendar))
        #expect(!FaceWidgetSchedule.isNight(at(7), calendar: calendar))
    }

    @Test("a tap makes it talk for ten seconds, then it goes back to what the hour says")
    func talkingWindow() {
        let tap = at(14, 3, 20)
        #expect(FaceWidgetSchedule.mood(at: tap, spokeAt: tap, calendar: calendar) == .talking)
        #expect(FaceWidgetSchedule.mood(at: tap.addingTimeInterval(9.9), spokeAt: tap, calendar: calendar) == .talking)
        #expect(FaceWidgetSchedule.mood(at: tap.addingTimeInterval(10), spokeAt: tap, calendar: calendar) == .idle)
        #expect(FaceWidgetSchedule.mood(at: at(14), spokeAt: nil, calendar: calendar) == .idle)
    }

    @Test("a tap at night wakes it to answer, and it nods off again after")
    func tapAtNight() {
        let tap = at(2, 15)
        #expect(FaceWidgetSchedule.mood(at: tap, spokeAt: nil, calendar: calendar) == .asleep)
        #expect(FaceWidgetSchedule.mood(at: tap.addingTimeInterval(1), spokeAt: tap, calendar: calendar) == .talking)
        #expect(FaceWidgetSchedule.mood(at: tap.addingTimeInterval(11), spokeAt: tap, calendar: calendar) == .asleep)
    }

    @Test("a tap time from the future (the clock was set back) is ignored, not talked through for hours")
    func futureTapIsIgnored() {
        let now = at(14)
        let future = now.addingTimeInterval(3600)
        #expect(FaceWidgetSchedule.mood(at: now, spokeAt: future, calendar: calendar) == .idle)
        #expect(!FaceWidgetSchedule.showsLine(at: now, spokeAt: future))
    }

    @Test("the line stays for twenty minutes, then the face is on its own again")
    func lineLifetime() {
        let tap = at(9, 30)
        #expect(FaceWidgetSchedule.showsLine(at: tap, spokeAt: tap))
        #expect(FaceWidgetSchedule.showsLine(at: tap.addingTimeInterval(19 * 60 + 59), spokeAt: tap))
        #expect(!FaceWidgetSchedule.showsLine(at: tap.addingTimeInterval(20 * 60), spokeAt: tap))
        #expect(!FaceWidgetSchedule.showsLine(at: tap, spokeAt: nil))
    }

    @Test("an untouched afternoon is three redraws: now, bedtime, and the morning after")
    func quietAfternoon() {
        let now = at(14, 3, 20)
        let steps = FaceWidgetSchedule.steps(from: now, spokeAt: nil, calendar: calendar)
        #expect(steps == [
            .init(date: now, mood: .idle, showsLine: false),
            .init(date: at(23), mood: .asleep, showsLine: false),
            .init(date: at(7, day: 29), mood: .idle, showsLine: false),
        ])
    }

    @Test("just after a tap: talking, then idle with the line, then the line goes, then bedtime")
    func afterATap() {
        let tap = at(14, 3, 20)
        let now = tap.addingTimeInterval(0.4)
        let steps = FaceWidgetSchedule.steps(from: now, spokeAt: tap, calendar: calendar)
        #expect(steps == [
            .init(date: now, mood: .talking, showsLine: true),
            .init(date: tap.addingTimeInterval(10), mood: .idle, showsLine: true),
            .init(date: tap.addingTimeInterval(20 * 60), mood: .idle, showsLine: false),
            .init(date: at(23), mood: .asleep, showsLine: false),
            .init(date: at(7, day: 29), mood: .idle, showsLine: false),
        ])
    }

    @Test("a tap time from the future adds no redraws and no line")
    func futureTapAddsNoSteps() {
        let now = at(14, 3, 20)
        let untouched = FaceWidgetSchedule.steps(from: now, spokeAt: nil, calendar: calendar)
        #expect(FaceWidgetSchedule.steps(from: now, spokeAt: now.addingTimeInterval(3600), calendar: calendar) == untouched)
    }

    @Test("the talk timer starts a second before the tap and runs for the ten seconds: open mouth first, a zero last")
    func talkTimer() {
        let tap = at(14, 3, 20)
        let timer = FaceWidgetSchedule.talkTimer(spokeAt: tap)
        #expect(timer.lowerBound == tap.addingTimeInterval(-1))
        #expect(timer.upperBound.timeIntervalSince(timer.lowerBound) == FaceWidgetSchedule.talkSeconds)
        // At the tap the timer reads 0:01, at its end 0:10: the seconds' last digit goes 1, 2 ... 9, 0.
        #expect(Int(tap.timeIntervalSince(timer.lowerBound)) % 10 == 1)
        #expect(Int(timer.upperBound.timeIntervalSince(timer.lowerBound)) % 10 == 0)
    }

    @Test("steps are in order, start now, and never repeat the same face twice running")
    func stepsAreOrderedAndDistinct() {
        for hour in [0, 6, 7, 12, 22, 23] {
            let now = at(hour, 59, 55)
            let steps = FaceWidgetSchedule.steps(from: now, spokeAt: now.addingTimeInterval(-3), calendar: calendar)
            #expect(steps.first?.date == now)
            #expect(steps.count >= 2)
            for (earlier, later) in zip(steps, steps.dropFirst()) {
                #expect(earlier.date < later.date)
                #expect(earlier.mood != later.mood || earlier.showsLine != later.showsLine)
            }
        }
    }

    @Test("the clock the frames run on starts at the top of the hour, so the seconds digit is the wall clock's")
    func timerAnchor() {
        #expect(FaceWidgetSchedule.timerAnchor(for: at(14, 3, 27), calendar: calendar) == at(14))
        #expect(FaceWidgetSchedule.timerAnchor(for: at(14), calendar: calendar) == at(14))
    }
}
