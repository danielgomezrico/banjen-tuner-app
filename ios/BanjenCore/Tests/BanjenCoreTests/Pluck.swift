import Foundation
@testable import BanjenCore

/// A synthetic plucked string as a phone's microphone would record it. Mirrors Pluck.kt.
struct Pluck {
    var hz: Double
    /// Strength of each harmonic, the fundamental first.
    var harmonics: [Double] = [0.5, 1, 0.5]
    var phases: [Double] = [0, 1, 2]
    var level = 0.1
    var noise = 0.0
    var hum = 0.0
    var decayPerSecond = 2.0
    /// How much a stiff steel string stretches its overtones.
    var stiffness = 0.0
    var clipAt = 1.0
    var sampleRate = 44100

    func samples(_ count: Int, from: Int = 0, seed: Int = 1) -> [Float] {
        var random = SeededRandom(seed: seed)
        let scale = level / (harmonics.reduce(0) { $0 + $1 * $1 } / 2).squareRoot()
        let partials = harmonics.indices.map { hz * Double($0 + 1) * (1 + stiffness * Double(($0 + 1) * ($0 + 1))).squareRoot() }
        return (0 ..< count).map { i in
            let t = Double(from + i) / Double(sampleRate)
            var tone = 0.0
            for k in harmonics.indices where partials[k] < Double(sampleRate / 2) {
                tone += harmonics[k] * sin(2 * .pi * partials[k] * t + phases[k]) * exp(-t * decayPerSecond * (1 + 0.3 * Double(k)))
            }
            let sample = scale * tone + noise * level * random.between(-1, 1) + hum * level * sin(2 * .pi * 50 * t)
            return Float(max(-clipAt, min(clipAt, sample)))
        }
    }

    /// The same string as `Pluck.random` of Pluck.kt makes of the same seed.
    static func random(_ random: inout SeededRandom) -> Pluck {
        let hz = random.between(90, 930)
        // A banjo's head and a phone's microphone both starve the fundamental, so the octave often dominates.
        let harmonics = (0 ..< 8).map { index in
            switch index {
            case 0: random.between(0.03, 1)
            case 1: random.between(0, 3)
            case 2: random.between(0.2, 1)
            default: random.between(0, 1) / Double(index)
            }
        }
        // The order in which the values are drawn is part of the case.
        let phases = (0 ..< 8).map { _ in random.between(0, 2 * .pi) }
        let level = random.between(0.005, 0.3)
        let noise = random.between(0, 0.6)
        let hum = random.between(0, 1)
        let decayPerSecond = random.between(1, 6)
        let stiffness = random.between(0, 3e-5)
        let clipAt = random.nextInt(5) == 0 ? 0.2 : 1
        return Pluck(
            hz: hz, harmonics: harmonics, phases: phases, level: level, noise: noise, hum: hum,
            decayPerSecond: decayPerSecond, stiffness: stiffness, clipAt: clipAt, sampleRate: random.nextBool() ? 44100 : 48000
        )
    }
}
