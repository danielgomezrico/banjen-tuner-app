import Foundation
import Testing
@testable import BanjenCore

/// From raw samples to the verdict, through the tracker as the app uses it: decaying, harmonic-rich plucks in a
/// slightly noisy room. Mirrors PluckedStringTest.kt.
@Suite("Plucked string")
struct PluckedStringTests {
    private static let sampleRate = 44100
    private static let strings = FIVE_STRING_BANJO.tunings[0].notes.map { Double($0.frequency) }

    /// The room before the first pluck: a string is only judged when it was heard to begin.
    private static let roomSeconds = 0.3

    private func pluck(_ hz: Double, seconds: Double, level: Double = 0.15) -> [Double] {
        (0 ..< Int(seconds * Double(Self.sampleRate))).map { n in
            let t = Double(n) / Double(Self.sampleRate)
            var tone = 0.0
            for k in 1 ... 6 {
                let k = Double(k)
                tone += sin(2 * .pi * hz * k * t + k) * exp(-t * (1.2 + 0.6 * k)) / k
            }
            return level * tone
        }
    }

    /// What the check showed of `sounds`, one after the other, each in the hiss of the room.
    private func listen(_ targets: [Double], string: Int, _ sounds: [Double]...) -> (check: MicCheck, phases: Set<MicCheckPhase>) {
        listen(targets, string: string, sounds)
    }

    private func listen(_ targets: [Double], string: Int, _ sounds: [[Double]]) -> (check: MicCheck, phases: Set<MicCheckPhase>) {
        var noise = SeededRandom(seed: 7)
        let room = [Double](repeating: 0, count: Int(Self.roomSeconds * Double(Self.sampleRate)) + 4096)
        let samples = ([room] + sounds).joined().map { Float($0 + 0.002 * (noise.nextDouble() * 2 - 1)) }
        let tracker = MicTracker(sampleRate: Self.sampleRate)
        var check = MicCheck()
        check.retarget(targets: targets, selected: string, now: 0)
        check.turnOn(now: 0)
        tracker.highestHz = check.highestHz
        var phases: Set<MicCheckPhase> = []
        let tick = Self.sampleRate / 60
        for start in stride(from: 0, through: samples.count - tick, by: tick) {
            let now = Double(start + tick) * 1000 / Double(Self.sampleRate)
            samples[start ..< start + tick].withUnsafeBufferPointer { tracker.push($0, at: now) }
            tracker.analyze()
            for reading in tracker.take() { check.hear(reading.sound, at: reading.at, now: now) }
            check.tick(now: now)
            phases.insert(check.phase)
        }
        return (check, phases)
    }

    private func off(_ hz: Double, by cents: Double) -> Double { hz * pow(2, cents / 1200) }

    /// Everything the check says about a string `cents` from its note, plucked `plucks` times.
    private func answers(_ targetHz: Double, cents: Double, plucks: Int = 1) -> Set<MicCheckPhase> {
        let sound = pluck(off(targetHz, by: cents), seconds: 1.2)
        return listen([targetHz], string: 0, Array(repeating: sound, count: plucks)).phases.intersection(StagedMic.answers)
    }

    private func expectNoAnswer(_ shown: (check: MicCheck, phases: Set<MicCheckPhase>), _ what: String) {
        #expect(shown.phases.isDisjoint(with: StagedMic.answers), "\(what)")
        #expect(shown.check.done.isEmpty, "\(what)")
    }

    @Test(arguments: strings)
    func onePluckInTuneIsConfirmedOnEveryString(hz: Double) {
        #expect(answers(hz, cents: 3) == [.hold, .inTune])
    }

    @Test(arguments: strings)
    func aFlatOrSharpStringIsNeverConfirmed(hz: Double) {
        #expect(answers(hz, cents: -17, plucks: 3) == [.closeFlat])
        #expect(answers(hz, cents: 40, plucks: 3) == [.sharp])
    }

    @Test(arguments: strings.indices)
    func anyOtherStringOfTheTuningIsFarFromTheTappedOne(tapped: Int) {
        for plucked in Self.strings.indices where plucked != tapped {
            // Each a little out of tune, on the side of the tapped one.
            let towards = Self.strings[plucked] > Self.strings[tapped] ? -35.0 : 35
            let shown = listen(Self.strings, string: tapped, pluck(off(Self.strings[plucked], by: towards), seconds: 0.8))
            expectNoAnswer(shown, "\(plucked) for \(tapped)")
            #expect(shown.check.phase == .far, "\(plucked) for \(tapped)")
        }
    }

    @Test(arguments: strings.indices)
    func thePluckedStringIsFoundWhenNoneIsTapped(string: Int) {
        let check = listen(Self.strings, string: -1, pluck(off(Self.strings[string], by: -20), seconds: 0.8)).check
        #expect(check.active == string)
        #expect(check.phase == .closeFlat)
    }

    @Test func twoStringsAFifthApartAreNotTheStringAnOctaveBelowThem() {
        let shared = 146.83
        let low = pluck(off(2 * shared, by: 6), seconds: 1.2)
        let high = pluck(off(3 * shared, by: -4), seconds: 1.2)
        expectNoAnswer(listen([shared, 3 * shared], string: 0, zip(low, high).map(+)), "with the low string tapped")
    }

    @Test(arguments: [(1318.51, 659.26), (1318.51, 439.5), (1174.7, 293.66), (1760, 440)])
    func aToneAboveTheRangeIsNoStringWhereverItsHalfOrThirdLies(hz: Double, target: Double) {
        let tone = (0 ..< Self.sampleRate).map { n in
            let t = Double(n) / Double(Self.sampleRate)
            return 0.15 * exp(-2 * t) * sin(2 * .pi * hz * t)
        }
        expectNoAnswer(listen([target], string: 0, tone), "\(hz) Hz for \(target) Hz")
    }

    @Test(arguments: [1148, 1561, 1825, 3071])
    func aHighStringWithAnOverwhelmingOctaveIsNotTheStringAnOctaveBelow(seed: Int) throws {
        try property(only: seed) { random in
            var pluck = Pluck.random(&random)
            pluck.sampleRate = Self.sampleRate
            expectNoAnswer(listen([pluck.hz / 2], string: 0, pluck.samples(Self.sampleRate).map(Double.init)), "\(pluck.hz) Hz")
        }
    }

    @Test(arguments: [(100.0, 98.0), (120, 123.5), (150, 146.83), (200, 196), (300, 293.66)])
    func humOfTheMainsNearAStringIsNeverAString(hz: Double, target: Double) {
        let hum = (0 ..< 2 * Self.sampleRate).map { n in
            let turn = 2 * Double.pi * hz * Double(n) / Double(Self.sampleRate)
            return 0.03 * (sin(turn) + 0.5 * sin(2 * turn))
        }
        expectNoAnswer(listen([target], string: 0, hum), "\(hz) Hz hum, \(1200 * log2(hz / target)) cents away")
    }
}
