import Testing
import Darwin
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

    @Test func listen_anyPluckedString_givesItsPitchOrNoNoteAndNeverALowerOne() throws {
        var heard = 0
        var octaveUp = 0
        let runs = 400
        try property(runs: runs) { random in
            let pluck = Pluck.random(using: &random)
            let samples = pluck.samples(4096, from: Int.random(in: 0 ..< 4000, using: &random))
            let hz = PitchDetector(sampleRate: pluck.sampleRate).listen(samples).hz
            guard hz > 0 else { return }
            heard += 1
            let cents = 1200 * log2(hz / pluck.hz)
            // Noise can bury a very weak fundamental. An octave up is harmless: it never says "tighten".
            if abs(cents - 1200) < 20 { octaveUp += 1 } else { try require(abs(cents) < 5, "\(cents) cents off: \(pluck)") }
        }
        #expect(Double(heard) > Double(runs) * 0.95)
        #expect(octaveUp <= runs / 200)
    }

    @Test func listen_anyGarbageOfAnySize_isSurvived() throws {
        let odd: [Float] = [.nan, .infinity, -.infinity, .greatestFiniteMagnitude, 0, 1, -1]
        try property(runs: 200) { random in
            let garbage = Int.random(in: 0 ..< 3, using: &random) == 0
            let samples = (0 ..< Int.random(in: 0 ..< 6000, using: &random)).map { _ in
                garbage && Int.random(in: 0 ..< 50, using: &random) == 0
                    ? odd.randomElement(using: &random)! : Float.random(in: -1 ... 1, using: &random)
            }
            let sound = detector.listen(samples)
            try require(sound.hz == 0 || (80 ... 1100).contains(sound.hz), "\(sound)")
            try require(sound.level.isFinite, "\(sound)")
        }
    }
}
