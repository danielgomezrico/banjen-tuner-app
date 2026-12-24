import Testing
@testable import BanjenCore

@Suite("MicTracker")
struct MicTrackerTests {
    private func push(_ samples: [Float], to tracker: MicTracker, at: Double) {
        samples.withUnsafeBufferPointer { tracker.push($0, at: at) }
    }

    @Test func hearsTheStringWhateverTheChunkSize() throws {
        try property(runs: 60) { random in
            let tracker = MicTracker(sampleRate: 48000)
            var pluck = Pluck(hz: Double.random(in: 100 ... 900, using: &random))
            pluck.sampleRate = 48000
            let samples = pluck.samples(9000)
            var position = 0
            var last: MicReading?
            while position < samples.count {
                let end = min(samples.count, position + Int.random(in: 1 ... 5000, using: &random))
                push(Array(samples[position ..< end]), to: tracker, at: Double(end))
                position = end
                tracker.analyze()
                last = tracker.take() ?? last
            }
            guard let last else { throw PropertyFailure(description: "nothing heard") }
            try require(abs(last.sound.hz - pluck.hz) < 1, "\(last.sound.hz) for \(pluck.hz)")
        }
    }

    @Test func givesEachReadingOnceAndOnlyTheNewest() {
        let tracker = MicTracker(sampleRate: 44100)
        #expect(tracker.take() == nil)
        push(Pluck(hz: 196).samples(4096), to: tracker, at: 1)
        tracker.analyze()
        push(Pluck(hz: 247).samples(4096), to: tracker, at: 2)
        tracker.analyze()
        tracker.analyze()
        #expect(tracker.take()?.at == 2)
        #expect(tracker.take() == nil)
    }

    @Test func waitsForEnoughNewSound() {
        let tracker = MicTracker(sampleRate: 44100)
        push([Float](repeating: 0.1, count: 1000), to: tracker, at: 1)
        tracker.analyze()
        #expect(tracker.take() == nil)
        push([], to: tracker, at: 1)
        push(Pluck(hz: 196).samples(4096), to: tracker, at: 2)
        tracker.analyze()
        #expect(tracker.take() != nil)
        push(Pluck(hz: 196).samples(MicTracker.hop - 1), to: tracker, at: 3)
        tracker.analyze()
        #expect(tracker.take() == nil)
    }

    @Test func retriesQuicklyThenCalmsDown() {
        #expect((1 ... 7).map(micRetryDelayMs) == [100, 200, 400, 800, 1600, 2000, 2000])
        #expect(micRetryDelayMs(failures: .max) == 2000)
    }
}
