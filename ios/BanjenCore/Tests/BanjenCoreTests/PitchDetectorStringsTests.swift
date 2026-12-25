import Foundation
import Testing
@testable import BanjenCore

/// What the detector says about one string, about two at once, and about tones that no string makes.
/// Mirrors PitchDetectorStringsTest.kt.
@Suite("PitchDetector and strings")
struct PitchDetectorStringsTests {
    private let detector = PitchDetector(sampleRate: 44100)

    /// Every open string of every tuning.
    private static let strings = Set(ALL_INSTRUMENTS.flatMap(\.tunings).flatMap(\.notes).map { Double($0.frequency) }).sorted()

    /// The part of the sound that is only one note's own is at least this for a string: `MicCheck` asks for it.
    private static let ownOfString = 0.006

    /// Seeds of `Pluck.random` with a note over 500 Hz whose octave, or the fifth over it, is much louder than itself.
    private static let readLow = [1148, 1561, 1825, 3071, 3512]

    private func cents(_ a: Double, _ b: Double) -> Double { 1200 * log2(a / b) }

    private func off(_ hz: Double, by cents: Double) -> Double { hz * pow(2, cents / 1200) }

    private func near(_ hz: Double, in sound: Sound) -> Pitch? {
        sound.pitches.filter { abs(cents($0.hz, hz)) < 30 }.min { $0.depth < $1.depth }
    }

    private func passesForAString(_ pitch: Pitch) -> Bool { pitch.own >= max(Self.ownOfString, pitch.depth) }

    private func string(_ hz: Double, _ random: inout SeededRandom, level: Double = 0.1) -> [Float] {
        let harmonics = [random.between(0.3, 1), random.between(0.3, 1), random.between(0.2, 0.7), 0.25, 0.15, 0.1]
        let phases = (0 ..< 6).map { _ in random.between(0, 2 * .pi) }
        let noise = random.between(0, 0.05)
        let stiffness = random.between(0, 2e-5)
        let pluck = Pluck(hz: hz, harmonics: harmonics, phases: phases, level: level, noise: noise, stiffness: stiffness)
        let from = random.nextInt(4000)
        return pluck.samples(4096, from: from, seed: Int(random.nextInt()))
    }

    private func tone(_ hz: Double) -> [Float] { (0 ..< 4096).map { Float(0.1 * sin(2 * .pi * hz * Double($0) / 44100)) } }

    @Test func everyOpenStringIsReadWithinTwoCentsAndHasOvertonesOfItsOwn() throws {
        try property(runs: 10) { random in
            for hz in Self.strings {
                let sound = detector.listen(string(hz, &random))
                try require(abs(cents(sound.hz, hz)) <= 2, "\(hz) Hz read as \(sound.hz)")
                guard let pitch = near(hz, in: sound) else { throw PropertyFailure(description: "\(hz) Hz missing") }
                try require(pitch.own > 5 * Self.ownOfString, "\(hz) Hz: own \(pitch.own)")
                try require(pitch.own > pitch.depth, "\(hz) Hz: \(pitch)")
            }
        }
    }

    /// Two strings whose pitches are as small whole numbers repeat together at a pitch that neither has.
    @Test func noThirdStringIsReadFromTwo() throws {
        var together = 0
        try property(runs: 60) { random in
            for (low, high) in [(2.0, 3.0), (3, 4), (2, 5), (3, 5), (4, 5)] {
                let shared = random.between(max(90, 196 / low), min(200, 660 / high))
                let first = string(off(low * shared, by: random.between(-25, 25)), &random)
                let highHz = off(high * shared, by: random.between(-25, 25))
                let level = random.between(0.05, 0.2)
                let second = string(highHz, &random, level: level)
                let sound = detector.listen(zip(first, second).map(+))
                guard let pitch = near(shared, in: sound) else { continue }
                together += 1
                try require(!passesForAString(pitch), "\(low):\(high) over \(shared) Hz read as a string: \(pitch)")
            }
        }
        #expect(together > 30, "only \(together) of the pairs repeated together at all")
    }

    @Test func aToneAboveTheRangeIsNeverReadLower() {
        for hz in stride(from: 1100.0, through: 2000, by: 7).map({ $0 }) + [1318.51] {
            let sound = detector.listen(tone(hz))
            #expect(sound.hz == 0, "\(hz) Hz")
            #expect(sound.pitches.isEmpty, "\(hz) Hz")
        }
    }

    @Test func aToneAboveTheRangeInANoisyRoomIsNoString() throws {
        try property(runs: 200) { random in
            let hz = random.between(1100, 2000)
            let noise = random.between(0, 0.03)
            let sound = detector.listen(tone(hz).map { $0 + Float(noise * random.between(-1, 1)) })
            try require(!sound.pitches.contains(where: passesForAString), "\(hz) Hz read as \(sound.pitches)")
        }
    }

    @Test func aStringWithALoudOctaveIsNotTakenForAToneAboveTheRange() {
        for hz in Self.strings {
            let pluck = Pluck(hz: hz, harmonics: [0.4, 1, 0.2], phases: [0, 1, 2])
            #expect(abs(cents(detector.listen(pluck.samples(4096)).hz, hz)) <= 2, "\(hz) Hz")
        }
    }

    @Test func onlyNotesThatAStringCanSoundTakeOvertonesAwayFromALowerOne() throws {
        // Two strings a fifth apart, 440 and 660 Hz, over the pitch they share.
        let low = PitchDetector(sampleRate: 44100)
        low.highestHz = 420
        let shared = 220.0
        let samples = (0 ..< 4096).map { i in
            let turn = 2 * Double.pi * shared * Double(i) / 44100
            return Float(0.1 * (sin(2 * turn) + sin(3 * turn)))
        }
        let withThem = try #require(near(shared, in: detector.listen(samples)))
        let withoutThem = try #require(near(shared, in: low.listen(samples)))
        #expect(withThem.own < Self.ownOfString)
        #expect(withoutThem.own > 0.3)
    }

    @Test func theHighestNoteFollowsTheTuning() {
        var check = MicCheck()
        #expect(check.highestHz == .greatestFiniteMagnitude)
        for highest in [293.66, 392] {
            check.retarget(targets: [146.83, highest], selected: -1, now: 0)
            #expect(abs(check.highestHz - highest * 2.0.squareRoot()) < 0.01)
        }
    }

    /// Below the note only pitches that the overtones or the level betray: the check takes them for no string.
    @Test func aPitchBelowAPluckedStringNeverPassesForAString() throws {
        func check(_ random: inout SeededRandom) throws {
            let pluck = Pluck.random(&random)
            let sound = PitchDetector(sampleRate: pluck.sampleRate).listen(pluck.samples(4096, from: random.nextInt(4000)))
            guard near(pluck.hz, in: sound) == nil else { return }
            let lower = sound.pitches.filter { cents($0.hz, pluck.hz) < -50 && $0.depth <= 0.1 }
            try require(!lower.contains(where: passesForAString), "\(pluck.hz) Hz read as \(lower)")
        }
        try property(runs: 1000, check)
        for seed in Self.readLow { try property(only: seed, check) }
    }

    @Test(.disabled("core: a string over 500 Hz with an octave ten times as loud is read an octave or a twelfth low"))
    func aHighStringWithAnOverwhelmingOctaveIsNotReadLower() throws {
        for seed in Self.readLow {
            try property(only: seed) { random in
                let pluck = Pluck.random(&random)
                let hz = PitchDetector(sampleRate: pluck.sampleRate).listen(pluck.samples(4096, from: random.nextInt(4000))).hz
                try require(hz == 0 || cents(hz, pluck.hz) > -5, "\(pluck.hz) Hz read as \(hz)")
            }
        }
    }
}
