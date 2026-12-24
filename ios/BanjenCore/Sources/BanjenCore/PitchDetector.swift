import Accelerate
import Foundation

public enum TuningStatus: Sendable, Equatable {
    case inTune
    case close
    case sharp
    case flat
    case noSignal
}

public struct PitchResult: Sendable, Equatable {
    public let detectedHz: Double
    public let targetHz: Double
    public let centDeviation: Double
    public let status: TuningStatus

    public init(detectedHz: Double, targetHz: Double, centDeviation: Double, status: TuningStatus) {
        self.detectedHz = detectedHz
        self.targetHz = targetHz
        self.centDeviation = centDeviation
        self.status = status
    }
}

/// What the microphone heard in one frame. `hz` is 0 when there is no clear note; `level` is the RMS, 0...1.
public struct Sound: Sendable, Equatable {
    public let hz: Double
    public let level: Double

    public init(hz: Double, level: Double) {
        self.hz = hz
        self.level = level
    }
}

/// YIN pitch detection. Reuses its buffers, so use one instance per thread. Mirrors PitchDetector.kt.
public final class PitchDetector {
    /// Half an octave below the lowest string at the lowest reference pitch, C3.
    private static let minHz = 88.0
    private static let maxHz = 1000.0
    private static let windowSeconds = 2048 / 44100.0
    /// Rumble and mains hum below the lowest string would pull the pitch.
    private static let highPassHz = 90.0
    private static let highPassStages = 3
    /// Share of a frame that doesn't repeat from one period to the next; above this it isn't a clear note.
    private static let maxAperiodicity = 0.15
    private static let silence = 1e-5

    private let sampleRate: Double
    private let minLag: Int
    private let maxLag: Int
    private let window: Int
    /// Older samples that only let the filter settle.
    private let settle: Int
    private let compared: Int
    private let highPass: Float
    private var filtered: [Float]
    private var difference: [Float]
    private var normalized: [Float]

    /// Samples needed for one reading.
    public let frameSize: Int

    public init(sampleRate: Int = 44100) {
        let rate = Double(sampleRate)
        self.sampleRate = rate
        minLag = Int(rate / Self.maxHz)
        maxLag = Int(rate / Self.minHz)
        window = Int(rate * Self.windowSeconds)
        settle = sampleRate / 80
        compared = window + maxLag + 2
        frameSize = settle + compared + 2
        highPass = Float(exp(-2 * Double.pi * Self.highPassHz / rate))
        filtered = [Float](repeating: 0, count: frameSize)
        difference = [Float](repeating: 0, count: maxLag + 2)
        normalized = [Float](repeating: 0, count: maxLag + 2)
    }

    /// Reads the newest `frameSize` samples.
    public func listen(_ samples: [Float]) -> Sound {
        guard samples.count >= frameSize else { return Sound(hz: 0, level: 0) }
        filter(samples)
        var energy = 0.0
        for i in 0 ..< compared { energy += Double(filtered[i] * filtered[i]) }
        let level = (energy / Double(compared)).squareRoot()
        guard level.isFinite else { return Sound(hz: 0, level: 0) }
        guard level >= Self.silence else { return Sound(hz: 0, level: level) }
        compare()
        guard let lag = findPeriod() else { return Sound(hz: 0, level: level) }
        return Sound(hz: sampleRate / lag, level: level)
    }

    private func filter(_ samples: [Float]) {
        let from = samples.count - frameSize
        for i in 0 ..< frameSize { filtered[i] = samples[from + i] }
        for _ in 0 ..< Self.highPassStages {
            var previous = filtered[0]
            var out: Float = 0
            for i in 0 ..< frameSize {
                let sample = filtered[i]
                out = highPass * (out + sample - previous)
                previous = sample
                filtered[i] = out
            }
        }
        // Hiss above every useful overtone.
        for i in 0 ..< compared {
            filtered[i] = (filtered[settle + i] + 2 * filtered[settle + i + 1] + filtered[settle + i + 2]) / 4
        }
    }

    private func compare() {
        var runningSum: Float = 0
        normalized[0] = 1
        filtered.withUnsafeBufferPointer { filtered in
            for lag in 1 ... maxLag + 1 {
                var sum: Float = 0
                vDSP_distancesq(filtered.baseAddress!, 1, filtered.baseAddress! + lag, 1, &sum, vDSP_Length(window))
                difference[lag] = sum
                runningSum += sum
                normalized[lag] = runningSum > 0 ? sum * Float(lag) / runningSum : 1
            }
        }
    }

    /// The shortest lag that repeats as well as the best one. A fixed threshold would stop at half the period
    /// when the octave is louder than the fundamental; taking the best alone would land on a multiple of it.
    private func findPeriod() -> Double? {
        var best = Double.infinity
        for lag in minLag ... maxLag where isDip(lag) { best = min(best, depth(lag)) }
        guard best <= Self.maxAperiodicity else { return nil }
        let enough = best * 1.15 + 0.005
        for lag in minLag ... maxLag where isDip(lag) && depth(lag) <= enough { return refine(lag) }
        return nil
    }

    /// Fits a parabola through many points around the dip, so noise in one of them hardly moves the result.
    private func refine(_ lag: Int) -> Double {
        let reach = max(1, min(lag / 20, maxLag + 1 - lag))
        var sum2 = 0.0, sum4 = 0.0, sumY = 0.0, sumXY = 0.0, sumX2Y = 0.0
        for step in -reach ... reach {
            let x = Double(step)
            let y = Double(difference[lag + step])
            sum2 += x * x
            sum4 += x * x * x * x
            sumY += y
            sumXY += x * y
            sumX2Y += x * x * y
        }
        let count = Double(2 * reach + 1)
        let curve = (count * sumX2Y - sum2 * sumY) / (count * sum4 - sum2 * sum2)
        guard curve > 0 else { return Double(lag) }
        return Double(lag) + max(-Double(reach), min(Double(reach), -sumXY / sum2 / (2 * curve)))
    }

    private func isDip(_ lag: Int) -> Bool {
        normalized[lag] < normalized[lag - 1] && normalized[lag] <= normalized[lag + 1]
    }

    /// Where the true minimum lies between samples, from a parabola through the dip.
    private func offset(_ lag: Int) -> Double {
        let before = Double(difference[lag - 1])
        let at = Double(difference[lag])
        let after = Double(difference[lag + 1])
        let curve = before - 2 * at + after
        return curve > 0 ? max(-1, min(1, (before - after) / (2 * curve))) : 0
    }

    private func depth(_ lag: Int) -> Double {
        let slope = Double(normalized[lag - 1] - normalized[lag + 1])
        return max(0, Double(normalized[lag]) - slope * offset(lag) / 4)
    }

    /// Calculates the deviation in cents between detected and target frequencies.
    /// Negative = flat, positive = sharp.
    public func centsFromTarget(detected: Double, target: Double) -> Double {
        if detected <= 0 || target <= 0 { return 0.0 }
        return 1200.0 * (log(detected / target) / log(2.0))
    }

    /// Classifies tuning status based on cent deviation.
    public func classifyTuning(_ cents: Double) -> TuningStatus {
        let absCents = abs(cents)
        if absCents <= 10.0 { return .inTune }
        if absCents <= 25.0 { return .close }
        if cents > 0 { return .sharp }
        return .flat
    }
}
