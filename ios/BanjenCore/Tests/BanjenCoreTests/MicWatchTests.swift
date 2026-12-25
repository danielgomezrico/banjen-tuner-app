import Testing
@testable import BanjenCore

@Suite("MicWatch")
struct MicWatchTests {
    /// Runs for `ms` with sound, checked every 100 ms as the app does.
    private func run(_ watch: inout MicWatch, _ ms: Int, from: Double = 0) {
        for step in 0 ... ms / 100 { watch.runs(delivers: true, now: from + Double(step) * 100) }
    }

    @Test func aMicrophoneThatOpensAndDiesIsOpenedMoreAndMoreSlowlyAndReportedOnce() {
        var watch = MicWatch()
        let retries = (0 ..< 8).map { round in
            run(&watch, 300, from: Double(round) * 5000)
            return watch.failed()
        }
        #expect(retries.map(\.afterMs) == [100, 200, 400, 800, 1600, 2000, 2000, 2000])
        #expect(retries.map(\.isNews) == [true] + Array(repeating: false, count: 7))
    }

    @Test func aMicrophoneThatNeverDeliversIsNotSteadyHoweverLongItRuns() {
        var watch = MicWatch()
        for step in 0 ..< 100 { watch.runs(delivers: false, now: Double(step) * 100) }
        #expect(watch.failed() == .init(afterMs: 100, isNews: true))
        for step in 0 ..< 100 { watch.runs(delivers: false, now: 20000 + Double(step) * 100) }
        #expect(watch.failed() == .init(afterMs: 200, isNews: false))
    }

    @Test func newHeadphonesAreNoFaultAndTheMicrophoneIsBackAtOnce() {
        var watch = MicWatch()
        run(&watch, 1000)
        #expect(watch.failed() == .init(afterMs: 100, isNews: false))
        run(&watch, 1000, from: 5000)
        #expect(watch.failed() == .init(afterMs: 100, isNews: false))
        // It worked and does not come back: now it is one.
        #expect(watch.failed() == .init(afterMs: 200, isNews: true))
        #expect(watch.failed() == .init(afterMs: 400, isNews: false))
    }

    @Test func aBufferCountsAsRecordedWhenItWasUnlessTheRouteIsSlow() {
        #expect(micRecordedAt(captured: 990, arrived: 1000) == 990)
        #expect(micRecordedAt(captured: 100, arrived: 1000) == 950)
        #expect(micRecordedAt(captured: 1010, arrived: 1000) == 1000)
    }

    /// Readings that count as too old bring neither advice nor a reason: the screen would wait for ever.
    @Test(arguments: [0.0, 60, 140, 400, 900])
    func aRouteThatHandsSoundOverLateStillGivesAdvice(late: Double) {
        let rate = 48000
        var check = MicCheck()
        check.retarget(targets: [146.83, 196, 246.94, 293.66], selected: 1, now: 0)
        check.turnOn(now: 0)
        let tracker = MicTracker(sampleRate: rate)
        tracker.highestHz = check.highestHz
        var pluck = Pluck(hz: 191.5)
        pluck.sampleRate = rate
        let samples = [Float](repeating: 0.00005, count: rate / 2) + pluck.samples(rate)
        var phases: Set<MicCheckPhase> = []
        for start in stride(from: 0, to: samples.count - 512, by: 512) {
            let captured = Double(start + 512) / 48
            let now = captured + late
            Array(samples[start ..< start + 512]).withUnsafeBufferPointer {
                tracker.push($0, at: micRecordedAt(captured: captured, arrived: now))
            }
            tracker.analyze()
            for reading in tracker.take() { check.hear(reading.sound, at: reading.at, now: now) }
            check.tick(now: now)
            phases.insert(check.phase)
        }
        #expect(phases == [.waiting, .flat])
    }
}
