import Testing
@testable import BanjenCore

@Suite("MicTracker")
struct MicTrackerTests {
    private func push(_ samples: [Float], to tracker: MicTracker, at: Double) {
        samples.withUnsafeBufferPointer { tracker.push($0, at: at) }
    }

    /// Pushes `samples` in chunks of `chunk`, each stamped with the time of its last sample, and analyzes after each.
    private func readings(
        _ samples: [Float], rate: Int, chunk: () -> Int, stamp: (Double) -> Double = { $0 }
    ) -> [MicReading] {
        let tracker = MicTracker(sampleRate: rate)
        var position = 0
        var heard: [MicReading] = []
        while position < samples.count {
            let end = min(samples.count, position + chunk())
            push(Array(samples[position ..< end]), to: tracker, at: stamp(Double(end) * 1000 / Double(rate)))
            position = end
            tracker.analyze()
            heard += tracker.take()
        }
        return heard
    }

    private func pluck(_ hz: Double, rate: Int = 44100, decay: Double = 0) -> Pluck {
        var pluck = Pluck(hz: hz)
        pluck.sampleRate = rate
        pluck.decayPerSecond = decay
        return pluck
    }

    @Test func hearsTheSameWhateverTheChunkSize() throws {
        try property(runs: 20) { random in
            let rate = [16000, 44100, 48000, 96000].randomElement(using: &random)!
            let pluck = pluck(Double.random(in: 100 ... 900, using: &random), rate: rate)
            let samples = pluck.samples(rate / 4)
            let detector = PitchDetector(sampleRate: rate)
            let hop = MicTracker(sampleRate: rate).hop
            let heard = readings(samples, rate: rate) { Int.random(in: 1 ... rate / 10, using: &random) }
            try require(heard.count == (samples.count - detector.frameSize) / hop + 1, "\(heard.count) readings")
            for (index, reading) in heard.enumerated() {
                let end = detector.frameSize + index * hop
                let expected = detector.listen(Array(samples[..<end]))
                try require(reading.sound == expected, "\(reading.sound) is not \(expected)")
                try require(abs(reading.at - Double(end) * 1000 / Double(rate)) < 1e-6, "\(reading.at) for sample \(end)")
                try require(abs(reading.sound.hz - pluck.hz) < 1, "\(reading.sound.hz) for \(pluck.hz)")
            }
        }
    }

    @Test(arguments: [8000, 11025, 16000, 22050, 32000, 44100, 48000, 88200, 96000, 192_000])
    func givesAtLeastFortyReadingsASecondAtAnyRate(rate: Int) {
        #expect(Double(rate) / Double(MicTracker(sampleRate: rate).hop) >= 40)
    }

    @Test func keepsEveryReadingInOrderUntilItIsTaken() {
        let tracker = MicTracker(sampleRate: 44100)
        #expect(tracker.take().isEmpty)
        let samples = pluck(196).samples(44100)
        for start in stride(from: 0, to: samples.count, by: 4096) {
            let end = min(samples.count, start + 4096)
            push(Array(samples[start ..< end]), to: tracker, at: Double(end) / 44.1)
            tracker.analyze()
        }
        let taken = tracker.take()
        #expect(taken.count == (44100 - PitchDetector().frameSize) / tracker.hop + 1)
        #expect(zip(taken, taken.dropFirst()).allSatisfy { abs($1.at - $0.at - Double(tracker.hop) / 44.1) < 1e-6 })
        #expect(tracker.take().isEmpty)
    }

    @Test func aScreenThatNeverTakesGetsTheNewestReadings() {
        let tracker = MicTracker(sampleRate: 16000)
        let samples = pluck(196, rate: 16000).samples(16000 * 2)
        for start in stride(from: 0, to: samples.count, by: 1600) {
            push(Array(samples[start ..< start + 1600]), to: tracker, at: Double(start + 1600) / 16)
            tracker.analyze()
        }
        let taken = tracker.take()
        #expect(taken.count == MicTracker.maxWaiting)
        #expect(taken.last!.at > 2000 - 1000 / 40)
    }

    @Test func waitsForEnoughNewSound() {
        let tracker = MicTracker(sampleRate: 44100)
        let frame = PitchDetector().frameSize
        push([Float](repeating: 0.1, count: frame - 1), to: tracker, at: 1)
        tracker.analyze()
        #expect(tracker.take().isEmpty)
        push([], to: tracker, at: 1)
        push([0.1], to: tracker, at: 2)
        tracker.analyze()
        tracker.analyze()
        #expect(tracker.take().map(\.at) == [2])
        push(pluck(196).samples(tracker.hop - 1), to: tracker, at: 3)
        tracker.analyze()
        #expect(tracker.take().isEmpty)
    }

    /// Two seconds of sound waited: what the string did then is no advice for now.
    @Test func skipsABacklogInsteadOfWorkingThroughIt() throws {
        let tracker = MicTracker(sampleRate: 44100)
        let samples = pluck(196).samples(44100) + pluck(247).samples(44100)
        for start in stride(from: 0, to: samples.count, by: 1050) {
            push(Array(samples[start ..< start + 1050]), to: tracker, at: Double(start + 1050) / 44.1)
        }
        tracker.analyze()
        let taken = tracker.take()
        #expect(taken.count == 1)
        #expect(abs(try #require(taken.first).at - 2000) < 1e-6)
        #expect(abs(try #require(taken.first).sound.hz - 247) < 0.5)
    }

    @Test func aShortHiccupLosesNothing() {
        var pushes = 0
        // Every eighth chunk brings 200 ms at once.
        let heard = readings(pluck(196).samples(44100), rate: 44100) {
            pushes += 1
            return pushes % 8 == 0 ? 8820 : 512
        }
        #expect(heard.count == (44100 - PitchDetector().frameSize) / 1024 + 1)
    }

    @Test func aMicrophoneThatStoodStillGoesOnWithTheTimeOfNow() {
        let heard = readings(pluck(196).samples(44100), rate: 44100, chunk: { 1024 }) { $0 < 500 ? $0 : $0 + 1000 }
        #expect(heard.contains { $0.at < 500 })
        #expect(heard.allSatisfy { $0.at < 500 || $0.at > 1500 - 1024 / 44.1 })
        #expect(zip(heard, heard.dropFirst()).allSatisfy { $1.at - $0.at >= 1024 / 44.1 - 1e-6 })
    }

    @Test func noReadingIsFromTheFutureAndUnevenStampsGiveEvenTimes() throws {
        try property(runs: 20) { random in
            var newest = 0.0
            let heard = readings(pluck(196).samples(22050), rate: 44100, chunk: { 1024 }) {
                newest = $0 + Double.random(in: 0 ... 40, using: &random)
                return newest
            }
            for (a, b) in zip(heard, heard.dropFirst()) {
                try require(b.at > a.at - 40 && b.at - a.at <= 1024 / 44.1 + 1e-6, "\(a.at) then \(b.at)")
            }
            try require(heard.last!.at <= newest, "\(heard.last!.at) is later than \(newest)")
        }
    }

    /// Big buffers hand over many readings at once; the string must still get its answer.
    @Test(arguments: [(48000, 8192), (48000, 480), (16000, 2048), (44100, 4096)])
    func thePluckedStringGetsAdviceWithAnyBufferSize(rate: Int, chunk: Int) {
        var check = MicCheck()
        check.retarget(targets: [146.83, 196, 246.94, 293.66], selected: 1, now: 0)
        check.turnOn(now: 0)
        let tracker = MicTracker(sampleRate: rate)
        tracker.highestHz = check.highestHz
        let samples = [Float](repeating: 0.00005, count: rate / 2) + pluck(191.5, rate: rate, decay: 3).samples(rate)
        var phases: Set<MicCheckPhase> = []
        for start in stride(from: 0, to: samples.count - chunk, by: chunk) {
            let end = Double(start + chunk) * 1000 / Double(rate)
            push(Array(samples[start ..< start + chunk]), to: tracker, at: end)
            tracker.analyze()
            for reading in tracker.take() { check.hear(reading.sound, at: reading.at, now: end) }
            check.tick(now: end)
            phases.insert(check.phase)
        }
        #expect(phases == [.waiting, .flat])
    }

    /// The octave can be what a low note really is, but only where a string can sound it.
    @Test func theDetectorKnowsTheHighestStringOfTheTuning() throws {
        func own(highestHz: Double) throws -> Double {
            let tracker = MicTracker(sampleRate: 44100)
            tracker.highestHz = highestHz
            push(Pluck(hz: 293.66, harmonics: [0.1, 1], phases: [0, 1]).samples(4096), to: tracker, at: 1)
            tracker.analyze()
            return try #require(tracker.take().last?.sound.pitches.first { abs($0.hz - 293.66) < 1 }).own
        }
        #expect(try own(highestHz: 400) > 0.9)
        #expect(try own(highestHz: 600) < 0.1)
    }

    @Test func retriesQuicklyThenCalmsDown() {
        #expect((1 ... 7).map(micRetryDelayMs) == [100, 200, 400, 800, 1600, 2000, 2000])
        #expect(micRetryDelayMs(failures: .max) == 2000)
    }
}
