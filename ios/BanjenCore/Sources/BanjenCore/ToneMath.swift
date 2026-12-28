import Foundation

public let TONE_SAMPLE_RATE: Int = 44100
public let AMPLITUDE_SCALE: Float = 0.7

/// A phone speaker hardly plays a pure tone this low; its overtones let the ear hear the pitch anyway.
private let lowToneHz: Float = 115
private let pureTone = [1.0]
private let lowTone = [0.3, 0.3, 0.2, 0.2]

public func generateToneSamples(frequency: Float, sampleRate: Int, numSamples: Int) -> [Int16] {
    var samples = [Int16](repeating: 0, count: numSamples)
    let twoPiF = 2.0 * Double.pi * Double(frequency)
    let overtones = frequency < lowToneHz ? lowTone : pureTone
    for i in 0 ..< numSamples {
        let t = Double(i) / Double(sampleRate)
        var value = 0.0
        for (index, strength) in overtones.enumerated() { value += strength * sin(twoPiF * Double(index + 1) * t) }
        samples[i] = Int16(Int(value * Double(Int16.max) * Double(AMPLITUDE_SCALE)))
    }
    return samples
}

public func calculateLoopSampleCount(frequency: Float, sampleRate: Int) -> Int {
    if frequency <= 0 { return sampleRate }
    let samplesPerCycle = Float(sampleRate) / frequency
    let cycles = Int((Float(sampleRate) / samplesPerCycle).rounded())
    let nominal = Int((Float(cycles) * samplesPerCycle).rounded())
    let halfPeriod = max(1, Int(samplesPerCycle / 2))
    let twoPiFOverFs = 2.0 * Double.pi * Double(frequency) / Double(sampleRate)
    // Minimize 1-cos instead of |sin|: cos=1 only at complete cycles, while |sin|=0
    // at both complete AND half cycles. A half-cycle boundary reverses waveform phase
    // on every loop restart, causing an audible thump.
    let range = (nominal - halfPeriod) ... (nominal + halfPeriod)
    let best = range.min { a, b in
        let va = a <= 0 ? Double.greatestFiniteMagnitude : (1.0 - cos(twoPiFOverFs * Double(a)))
        let vb = b <= 0 ? Double.greatestFiniteMagnitude : (1.0 - cos(twoPiFOverFs * Double(b)))
        return va < vb
    }
    return best ?? nominal
}
