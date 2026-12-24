import Foundation

/// A synthetic plucked string as a phone's microphone would record it. Mirrors Pluck.kt.
struct Pluck {
    var hz: Double
    /// Strength of each harmonic, the fundamental first.
    var harmonics: [Double] = [0.5, 1, 0.5]
    var phases: [Double] = [0, 1, 2]
    var level = 0.1
    var noise = 0.0
    var hum = 0.0
    var decayPerSecond = 0.0
    /// How much a stiff steel string stretches its overtones.
    var stiffness = 0.0
    var clipAt = 1.0
    var sampleRate = 44100

    func samples(_ count: Int, from: Int = 0) -> [Float] {
        var random = SeededRandom(seed: 1)
        let scale = level / (harmonics.reduce(0) { $0 + $1 * $1 } / 2).squareRoot()
        let partials = harmonics.indices.map { hz * Double($0 + 1) * (1 + stiffness * pow(Double($0 + 1), 2)).squareRoot() }
        return (0 ..< count).map { i in
            let t = Double(from + i) / Double(sampleRate)
            var tone = 0.0
            for k in harmonics.indices where partials[k] < Double(sampleRate) / 2 {
                tone += harmonics[k] * sin(2 * .pi * partials[k] * t + phases[k]) * exp(-t * decayPerSecond * (1 + 0.3 * Double(k)))
            }
            let sample = scale * tone + noise * level * Double.random(in: -1 ... 1, using: &random)
                + hum * level * sin(2 * .pi * 50 * t)
            return Float(max(-clipAt, min(clipAt, sample)))
        }
    }

    static func random(using random: inout SeededRandom) -> Pluck {
        func between(_ from: Double, _ to: Double) -> Double { Double.random(in: from ... to, using: &random) }
        return Pluck(
            hz: between(90, 930),
            // A banjo's head and a phone's microphone both starve the fundamental, so the octave often dominates.
            harmonics: [between(0.03, 1), between(0, 3), between(0.2, 1)] + (3 ..< 8).map { between(0, 1) / Double($0) },
            phases: (0 ..< 8).map { _ in between(0, 2 * .pi) },
            level: between(0.005, 0.3),
            noise: between(0, 0.6),
            hum: between(0, 1),
            decayPerSecond: between(1, 6),
            stiffness: between(0, 3e-5),
            clipAt: between(0, 1) < 0.2 ? 0.2 : 1,
            sampleRate: between(0, 1) < 0.5 ? 44100 : 48000
        )
    }
}
