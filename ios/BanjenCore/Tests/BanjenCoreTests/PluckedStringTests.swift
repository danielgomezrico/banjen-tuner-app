import Foundation
import Testing
@testable import BanjenCore

/// From raw samples to the verdict: a decaying, harmonic-rich pluck in a slightly noisy room, through the
/// tracker as the app uses it. Mirrors PluckedStringTest.kt.
@Suite("Plucked string")
struct PluckedStringTests {
    private static let sampleRate = 44100
    private static let strings = FIVE_STRING_BANJO.tunings[0].notes.map { Double($0.frequency) }

    private func verdict(targetHz: Double, cents: Double, plucks: Int = 1) -> MicCheck {
        let tracker = MicTracker(sampleRate: Self.sampleRate)
        var check = MicCheck()
        check.retarget(targets: [targetHz], selected: 0, now: 0)
        check.turnOn(now: 0)
        tracker.highestHz = check.highestHz
        let string = Pluck(
            hz: targetHz * pow(2, cents / 1200), harmonics: (1 ... 6).map { 1 / Double($0) }, phases: (1 ... 6).map(Double.init),
            noise: 0.02, decayPerSecond: 1.8
        )
        let quiet = [Float](repeating: 0, count: Self.sampleRate / 4)
        let samples = (0 ..< plucks).flatMap { quiet + string.samples(Self.sampleRate * 3 / 2, seed: $0 + 7) }
        let tick = Self.sampleRate / 60
        for start in stride(from: 0, to: samples.count - tick, by: tick) {
            let now = Double(start + tick) * 1000 / Double(Self.sampleRate)
            samples[start ..< start + tick].withUnsafeBufferPointer { tracker.push($0, at: now) }
            tracker.analyze()
            for reading in tracker.take() { check.hear(reading.sound, at: reading.at, now: now) }
            check.tick(now: now)
        }
        return check
    }

    @Test(arguments: strings)
    func onePluckInTuneIsConfirmedOnEveryString(hz: Double) {
        #expect(verdict(targetHz: hz, cents: 3).phase == .inTune)
    }

    @Test(arguments: strings)
    func aFlatOrSharpStringIsNeverConfirmed(hz: Double) {
        #expect(verdict(targetHz: hz, cents: -17, plucks: 2).phase == .closeFlat)
        #expect(verdict(targetHz: hz, cents: 40, plucks: 2).phase == .sharp)
    }
}
