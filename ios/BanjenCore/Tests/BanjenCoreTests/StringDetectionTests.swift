import Foundation
import Testing
@testable import BanjenCore

/// From raw samples to the named string, in the scenes where the wrong one could be named.
/// Mirrors StringDetectionTest.kt.
@Suite("String detection")
struct StringDetectionTests {
    private static let hop = 1024
    private static let hopMs = Double(hop) * 1000 / 44100
    private static let second = 44100
    private static let advice: [MicCheckPhase] = [.flat, .closeFlat, .hold, .closeSharp, .sharp, .inTune]
    private static let tunings = ALL_INSTRUMENTS.flatMap(\.tunings)

    private let openG = FIVE_STRING_BANJO.tunings[0]

    private func hz(_ tuning: Tuning) -> [Double] { tuning.notes.map { Double($0.frequency) } }

    private func string(_ hz: Double, seed: Int = 1) -> Pluck {
        var random = SeededRandom(seed: seed)
        return Pluck(
            hz: hz, harmonics: [0.6, 1, 0.6, 0.35, 0.25, 0.15],
            phases: (0 ..< 6).map { _ in Double.random(in: 0 ... 6.28, using: &random) },
            noise: 0.02, decayPerSecond: 2
        )
    }

    private func add(_ samples: [Float], to scene: inout [Float], at start: Int) {
        for i in samples.indices { scene[start + i] += samples[i] }
    }

    private func readings(_ samples: [Float]) -> [(at: Double, sound: Sound)] {
        let detector = PitchDetector()
        return stride(from: 0, through: samples.count - detector.frameSize, by: Self.hop).map { start in
            let end = start + detector.frameSize
            return (Double(end) * 1000 / 44100, detector.listen(Array(samples[start ..< end])))
        }
    }

    /// Milliseconds of advice given for each string from `after` ms on, with no string selected.
    private func advised(_ tuning: Tuning, _ samples: [Float], after: Double = 0) -> [String: Double] {
        var check = MicCheck()
        check.retarget(targets: hz(tuning), selected: -1, now: 0)
        check.turnOn(now: 0)
        var shown: [String: Double] = [:]
        for (at, sound) in readings(samples) {
            check.hear(sound, at: at, now: at)
            for now in stride(from: at, to: at + Self.hopMs, by: 8) {
                check.tick(now: now)
                if now >= after && Self.advice.contains(check.phase) { shown[tuning.notes[check.active].name, default: 0] += 8 }
            }
        }
        return shown
    }

    /// The pitch heard in every reading from `after` ms on, in cents from `hz`.
    private func heard(_ samples: [Float], hz: Double, after: Double) -> [Double] {
        readings(samples).filter { $0.at >= after && $0.sound.hz > 0 }.map { 1200 * log2($0.sound.hz / hz) }
    }

    private func pairs(_ tuning: Tuning) -> [(Int, Int)] {
        tuning.notes.indices.flatMap { a in tuning.notes.indices.filter { $0 != a }.map { (a, $0) } }
    }

    @Test(arguments: tunings.indices) func twoStringsStruckTogether_neverNameAThird(index: Int) {
        let tuning = Self.tunings[index]
        for (a, b) in pairs(tuning) where a < b {
            var scene = string(hz(tuning)[a]).samples(Self.second / 2)
            add(string(hz(tuning)[b], seed: 2).samples(Self.second / 2), to: &scene, at: 0)
            let struck: Set = [tuning.notes[a].name, tuning.notes[b].name]
            let named = Set(advised(tuning, scene).keys)
            #expect(named.isSubset(of: struck), "\(tuning.name): \(struck) named \(named)")
        }
    }

    @Test(arguments: 0 ..< 5) func aStringPluckedWhileAnotherRings_isNamed(rang: Int) {
        let hz = hz(openG)
        // An octave above a ringing string adds nothing but overtones that string has too.
        for (a, b) in pairs(openG) where a == rang && abs(hz[b] / hz[a] - 2) > 0.02 {
            var before = string(hz[a])
            before.decayPerSecond = 1
            before.level = 0.12
            var scene = before.samples(2 * Self.second)
            add(string(hz[b], seed: 2).samples(Self.second), to: &scene, at: Self.second)
            let shown = advised(openG, scene, after: 1100)
            #expect(shown[openG.notes[b].name, default: 0] > 200, "\(openG.notes[a].name) rings, \(openG.notes[b].name): \(shown)")
        }
    }

    @Test func aStringThatStillRings_doesNotPullThePitchOfTheNextOne() {
        let c3 = Double(noteFrequency(48))
        var before = string(Double(noteFrequency(59)))
        before.decayPerSecond = 0.8
        var scene = before.samples(5 * Self.second / 2)
        var next = string(c3, seed: 2)
        next.harmonics = [0.4, 0.44, 0.24, 0.2, 0.01, 0.2]
        add(next.samples(3 * Self.second / 2), to: &scene, at: Self.second)
        let cents = heard(scene, hz: c3, after: 1200)
        #expect(cents.count > 30)
        #expect(cents.allSatisfy { abs($0) < 8 }, "\(cents)")
    }

    @Test(arguments: [(62, 55), (67, 60), (69, 62)])
    func aNeighbourThatFadesAway_doesNotTurnTheStringIntoALowerOne(rang: Int, plucked: Int) {
        let hz = Double(noteFrequency(plucked))
        var before = string(Double(noteFrequency(rang)))
        before.level = 0.012
        before.decayPerSecond = 1
        var scene = before.samples(5 * Self.second / 2)
        var next = string(hz, seed: 2)
        next.harmonics = [0.4, 0.44, 0.24, 0.2, 0.01, 0.2]
        add(next.samples(3 * Self.second / 2), to: &scene, at: Self.second)
        let cents = heard(scene, hz: hz, after: 1200)
        #expect(cents.count > 30)
        #expect(cents.allSatisfy { abs($0) < 8 }, "\(cents)")
    }

    @Test(arguments: [(2, 3), (3, 4), (3, 2), (1, 3), (2, 1)])
    func goingBackToAStringThatStillRings_isNoticed(first: Int, second: Int) {
        let hz = hz(openG)
        for seed in stride(from: 10, through: 60, by: 10) {
            var before = string(hz[first], seed: seed + 1)
            before.decayPerSecond = 1
            var scene = before.samples(5 * Self.second / 2)
            add(string(hz[second], seed: seed + 2).samples(9 * Self.second / 10), to: &scene, at: Self.second)
            add(string(hz[first], seed: seed + 3).samples(9 * Self.second / 10), to: &scene, at: Self.second * 8 / 5)
            let shown = advised(openG, scene, after: 1750)
            #expect(shown[openG.notes[first].name, default: 0] > 300, "seed \(seed): \(shown)")
        }
    }

    @Test func movingOnFromAnotherString_givesNoAdviceForThePitchesBetween() {
        let hz = hz(openG)
        for (rang, tapped) in pairs(openG) {
            var check = MicCheck()
            check.retarget(targets: hz, selected: tapped, now: 0)
            check.turnOn(now: 0)
            for step in 1 ... 40 {
                let now = Double(step) * 23
                check.hear(Sound(hz: hz[step < 20 ? rang : tapped], level: 0.1 - Double(step) * 0.001), at: now, now: now)
                check.tick(now: now)
                #expect(check.phase != .flat && check.phase != .sharp, "\(rang) then \(tapped): \(check.cents)")
            }
        }
    }

    @Test func anOutOfTuneNeighbour_isNeverTakenForTheTappedString() {
        for tuning in Self.tunings {
            for (tapped, plucked) in pairs(tuning) {
                for cents in [-60.0, 0, 60] {
                    var check = MicCheck()
                    check.retarget(targets: hz(tuning), selected: tapped, now: 0)
                    check.turnOn(now: 0)
                    for step in 1 ... 30 {
                        let now = Double(step) * 23
                        check.hear(Sound(hz: hz(tuning)[plucked] * pow(2, cents / 1200), level: 0.1), at: now, now: now)
                        check.tick(now: now)
                        #expect(!Self.advice.contains(check.phase), "\(tuning.name): \(tapped) tapped, \(plucked) at \(cents)")
                    }
                }
            }
        }
    }

    @Test(arguments: [146.83, 196.0, 130.81]) func aFaintFundamental_isNotTheStringAnOctaveUp(hz: Double) {
        for seed in 1 ... 20 {
            var pluck = string(hz, seed: seed)
            pluck.harmonics = [0.03, 3, 0.15, 0.5, 0.05, 0.3]
            pluck.noise = 0.05
            let heard = PitchDetector().listen(pluck.samples(4096)).hz
            #expect(abs(1200 * log2(heard / hz)) < 5, "\(hz) Hz, seed \(seed): \(heard)")
        }
    }

    @Test(arguments: [120.0, 150, 200, 240, 300]) func aSteadyHum_isNotAString(hz: Double) {
        let hum = Pluck(hz: hz, harmonics: [1, 0.4, 0.2], level: 0.01, noise: 0.05)
        #expect(advised(openG, hum.samples(4 * Self.second), after: 2000).isEmpty)
    }

    @Test func aStringPluckedOverAHum_isStillNamed() {
        var scene = Pluck(hz: 200, harmonics: [1, 0.4], phases: [0, 1], level: 0.005).samples(4 * Self.second)
        add(string(hz(openG)[4]).samples(Self.second), to: &scene, at: 3 * Self.second)
        #expect(advised(openG, scene, after: 3000)["D4", default: 0] > 300)
    }

    @Test func eachStringOfARealTenorBanjo_isNamed() {
        let tuning = FOUR_STRING_BANJO.tunings[1]
        for (index, hz) in [98.0, 146.83, 220, 329.63].enumerated() {
            for fundamental in [0.6, 0.1] {
                var pluck = string(hz)
                pluck.harmonics[0] = fundamental
                let shown = advised(tuning, pluck.samples(3 * Self.second / 2))
                #expect(Array(shown.keys) == [tuning.notes[index].name], "\(hz) Hz")
                #expect(shown.values.allSatisfy { $0 > 700 }, "\(shown)")
            }
        }
    }
}
