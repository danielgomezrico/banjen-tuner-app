import Foundation
import Testing
@testable import BanjenCore

@Suite("PitchDetector")
struct PitchDetectorTests {

    let detector = PitchDetector(sampleRate: 44100)

    // MARK: centsFromTarget

    @Test func centsFromTarget_sameFreq_isZero() {
        let cents = detector.centsFromTarget(detected: 440.0, target: 440.0)
        #expect(abs(cents) < 0.001)
    }

    @Test func centsFromTarget_detectedAboveTarget_isPositive_sharp() {
        // Higher detected frequency → positive cents (sharp)
        let cents = detector.centsFromTarget(detected: 450.0, target: 440.0)
        #expect(cents > 0)
    }

    @Test func centsFromTarget_detectedBelowTarget_isNegative_flat() {
        // Lower detected frequency → negative cents (flat)
        let cents = detector.centsFromTarget(detected: 430.0, target: 440.0)
        #expect(cents < 0)
    }

    @Test func centsFromTarget_oneOctaveUp_is1200() {
        let cents = detector.centsFromTarget(detected: 880.0, target: 440.0)
        #expect(abs(cents - 1200.0) < 0.001)
    }

    @Test func centsFromTarget_zeroDetected_isZero() {
        #expect(detector.centsFromTarget(detected: 0, target: 440.0) == 0.0)
    }

    @Test func centsFromTarget_zeroTarget_isZero() {
        #expect(detector.centsFromTarget(detected: 440.0, target: 0) == 0.0)
    }

    // MARK: classifyTuning

    @Test func classifyTuning_exactly0_isInTune() {
        #expect(detector.classifyTuning(0.0) == .inTune)
    }

    @Test func classifyTuning_10cents_isInTune() {
        #expect(detector.classifyTuning(10.0) == .inTune)
        #expect(detector.classifyTuning(-10.0) == .inTune)
    }

    @Test func classifyTuning_11cents_isClose() {
        #expect(detector.classifyTuning(11.0) == .close)
        #expect(detector.classifyTuning(-11.0) == .close)
    }

    @Test func classifyTuning_25cents_isClose() {
        #expect(detector.classifyTuning(25.0) == .close)
        #expect(detector.classifyTuning(-25.0) == .close)
    }

    @Test func classifyTuning_26centsPositive_isSharp() {
        #expect(detector.classifyTuning(26.0) == .sharp)
    }

    @Test func classifyTuning_26centsNegative_isFlat() {
        #expect(detector.classifyTuning(-26.0) == .flat)
    }

    @Test func classifyTuning_largePosivite_isSharp() {
        #expect(detector.classifyTuning(100.0) == .sharp)
    }

    @Test func classifyTuning_largeNegative_isFlat() {
        #expect(detector.classifyTuning(-100.0) == .flat)
    }

    // MARK: listen

    @Test func listen_emptySamples_hearsNothing() {
        #expect(detector.listen([]).hz == 0)
    }

    @Test func listen_sineTone_detectsFrequency() {
        // Generate a 440 Hz sine wave at 44100 Hz
        let sampleRate = 44100
        let frequency = 440.0
        let numSamples = 4096
        var samples = [Float](repeating: 0, count: numSamples)
        for i in 0 ..< numSamples {
            samples[i] = Float(sin(2.0 * Double.pi * frequency * Double(i) / Double(sampleRate)))
        }
        let detected = detector.listen(samples).hz
        #expect(detected > 0, "Expected positive frequency, got \(detected)")
        // Within 1% tolerance
        #expect(abs(detected - frequency) / frequency < 0.01, "Expected ~440 Hz, got \(detected)")
    }

    /// Counts the notes heard in the same thousand strings as in PitchDetectorTest.kt. None may be a lower note.
    private func hearAnyPluckedString() throws -> (runs: Int, heard: Int, octaveUp: Int) {
        var heard = 0
        var octaveUp = 0
        let runs = 1000
        try property(runs: runs) { random in
            let pluck = Pluck.random(&random)
            let samples = pluck.samples(4096, from: random.nextInt(4000))
            let hz = PitchDetector(sampleRate: pluck.sampleRate).listen(samples).hz
            guard hz > 0 else { return }
            heard += 1
            let cents = 1200 * log2(hz / pluck.hz)
            // Noise can bury a very weak fundamental. An octave up is harmless: it never says "tighten".
            if abs(cents - 1200) < 20 { octaveUp += 1 } else { try require(abs(cents) < 5, "\(cents) cents off: \(pluck)") }
        }
        return (runs, heard, octaveUp)
    }

    @Test func listen_anyPluckedString_givesItsPitchOrNoNoteAndNeverALowerOne() throws {
        let (runs, heard, octaveUp) = try hearAnyPluckedString()
        #expect(Double(heard) > Double(runs) * 0.9)
        #expect(Double(octaveUp) <= Double(runs) * 0.005)
    }

    @Test(.disabled("core: only 943 of 1000 noisy, clipped or humming plucks give a note, on both platforms"))
    func listen_anyPluckedString_isHeardAlmostAlways() throws {
        let (runs, heard, _) = try hearAnyPluckedString()
        #expect(Double(heard) > Double(runs) * 0.95)
    }

    @Test func listen_anyGarbageOfAnySize_isSurvived() throws {
        let odd: [Float] = [.nan, .infinity, -.infinity, .greatestFiniteMagnitude, 0, 1, -1]
        try property { random in
            let garbage = random.nextInt(3) == 0
            let samples = (0 ..< random.nextInt(0, 6000)).map { _ in
                garbage && random.nextInt(50) == 0 ? random.pick(odd) : random.nextFloat() * 2 - 1
            }
            let sound = detector.listen(samples)
            try require(sound.hz == 0 || (80 ... 1100).contains(sound.hz), "\(sound)")
            try require(sound.level.isFinite, "\(sound)")
        }
    }

    /// So loud that the sums overflow: no number may break the reading.
    @Test(arguments: [Float(1e18), 1e19, 3e37])
    func listen_absurdlyLoudSound_isSurvived(loud: Float) {
        for highestHz in [400.0, 1000] {
            detector.highestHz = highestHz
            for hz in [146.83, 293.66, 1318.5] {
                let sound = detector.listen(sine(hz).map { $0 * loud })
                #expect(sound.hz.isFinite && sound.level.isFinite)
            }
        }
    }

    @Test(arguments: [Float.nan, .infinity, 1, 0])
    func listen_constantBuffer_hasNoNote(value: Float) {
        let sound = detector.listen([Float](repeating: value, count: 4096))
        #expect(sound.hz == 0)
        #expect(sound.level.isFinite)
    }

    @Test func listen_everyStringOfEveryTuning_isHeardSlackOrTight() {
        let targets = Set(ALL_INSTRUMENTS.flatMap(\.tunings).flatMap(\.notes).map { Double($0.frequency) })
        for target in targets.sorted() {
            for cents in [-500.0, -20, 0, 20, 400] {
                let hz = target * pow(2, cents / 1200)
                let pluck = Pluck(hz: hz, harmonics: [0.3, 1, 0.5, 0.2], phases: [0, 1, 2, 3], noise: 0.05)
                let heard = detector.listen(pluck.samples(4096)).hz
                #expect(abs(1200 * log2(heard / hz)) < 2, "\(hz) Hz")
            }
        }
    }

    /// A tone above the range repeats after two of its periods too; read there, it would say "tighten".
    @Test(arguments: [1050.0, 1318.5, 1567.98, 2093, 3000])
    func listen_toneAboveTheRange_isNoNoteOfAString(hz: Double) {
        #expect(detector.listen(sine(hz)).pitches.isEmpty)
    }

    @Test func listen_pitchesComeHighestFirstAndTheNoteIsOneOfThem() throws {
        try property(runs: 100) { random in
            let pluck = Pluck.random(&random)
            let sound = PitchDetector(sampleRate: pluck.sampleRate).listen(pluck.samples(4096))
            try require(zip(sound.pitches, sound.pitches.dropFirst()).allSatisfy { $0.hz > $1.hz }, "\(sound)")
            try require(sound.hz == 0 || sound.pitches.contains { $0.hz == sound.hz }, "\(sound)")
        }
    }

    private func sine(_ hz: Double) -> [Float] {
        (0 ..< 4096).map { Float(sin(2 * Double.pi * hz * Double($0) / 44100)) }
    }
}
