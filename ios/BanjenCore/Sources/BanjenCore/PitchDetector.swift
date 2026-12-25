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
    /// Every pitch the frame can be read as, highest first; empty when the source knows only `hz`.
    public let pitches: [Pitch]

    public init(hz: Double, level: Double, pitches: [Pitch] = []) {
        self.hz = hz
        self.level = level
        self.pitches = pitches
    }
}

/// One way to read a frame. `depth` is the share of the frame that does not repeat at this pitch; 0 is a pure note.
/// `own` is the share that only this pitch explains: its overtones that are overtones of no higher note that a
/// string of the instrument can sound. Higher notes that only together repeat at this pitch leave it at 0, and so
/// does one higher note; noise alone leaves a quarter to a third of `depth` there.
/// `sharpness` is how narrow the dip at the period is, 1 for a pure tone and more the richer the note; `soft`
/// is the share of the frame that does not repeat at the fitted period. Together they say how far off `hz` can be.
public struct Pitch: Sendable, Equatable {
    public let hz: Double
    public let depth: Double
    public let own: Double
    public let sharpness: Double
    public let soft: Double

    public init(hz: Double, depth: Double, own: Double = 1, sharpness: Double = 1, soft: Double = 0) {
        self.hz = hz
        self.depth = depth
        self.own = own
        self.sharpness = sharpness
        self.soft = soft
    }
}

/// YIN pitch detection. Reuses its buffers, so use one instance per thread. Mirrors PitchDetector.kt.
///
/// The sums are plain loops and not vDSP: vDSP adds the same numbers in another order, which rounds them
/// differently, and the two platforms are to hear exactly the same.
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

    /// Up to here a pitch is still offered, for a listener that knows which note to expect.
    private static let roughAperiodicity = 0.3

    /// A longer period must repeat better than a shorter one by more than this to be believed over it.
    private static let asGood = 1.15
    private static let silence = 1e-5

    /// A stiff string's overtones are sharp, and how well a period repeats depends on the high ones most.
    /// The pitch is therefore measured on the low overtones only: under this, twice over.
    private static let mellowHz = 1000.0

    /// A tone above the range repeats after every multiple of its period, and would be read at one of
    /// those: octaves, a fifth or a seventh too low. A string does not repeat after a part of its period:
    /// its lowest overtones need all of it. Less than this share of the frame that repeats after the
    /// period but not after the part, and the period is no string's.
    private static let partShare = 0.15

    /// The same for a half, a quarter or an eighth of the period. A string whose octave is louder than
    /// itself still has this much in its odd overtones; a tone an octave up has nothing there.
    private static let oddShare = 0.02

    /// Only a part that shows a dip of its own, this deep, is looked at closely.
    private static let partDepth = 0.5

    /// Two periods closer than this are one, read twice.
    private static let samePeriod = 0.03

    /// The shortest part of a period that is looked at, in samples; and every which sample is.
    private static let shortestPart = 8
    private static let partStep = 3

    /// The same for a first look, which only settles what is far from any tone: this much is left of it. Each
    /// step is one sample longer than the last, so that no tone looks alike at all of them.
    private static let glanceStep = 32
    private static let nearlyAll = 0.8

    /// A note two, three, five or seven times higher shares every second, third, fifth or seventh overtone.
    private static let shared = [2, 3, 5, 7]

    /// The highest note that another string of the instrument can sound. A note above it is no string, so it
    /// cannot be what a lower note's overtones really are: see `Pitch.own`.
    public var highestHz = PitchDetector.maxHz

    private let sampleRate: Int
    private let minLag: Int
    private let maxLag: Int
    private let window: Int

    /// Older samples that only let the filter settle.
    private let settle: Int
    private let compared: Int

    /// Samples needed for one reading.
    public let frameSize: Int

    private let filtered: UnsafeMutablePointer<Float>
    private let difference: UnsafeMutablePointer<Float>
    private let normalized: UnsafeMutablePointer<Float>
    private let highPass: Float
    private let mellow: UnsafeMutablePointer<Float>
    private let unshared: [UnsafeMutablePointer<Float>]

    /// The periods of this frame that were found to be several of a tone above the range.
    private var tooShort: [Double] = []

    /// For one period: the numbers of parts that it cannot be made of; and the last lag each number was counted for.
    private var ruledOut: [Bool]
    private var counted: [Int]

    /// How far each part begins after the first, in samples: whole ones and the rest.
    private var shifts: [Int]
    private var nexts: [Double]

    /// How many samples were looked at to find the tones above the range, in all. A reading has little time.
    private(set) var work = 0
    private var frameEnergy = 0.0
    private var sharpness = 0.0
    private var soft = 0.0
    private let mellowing: Float

    public init(sampleRate: Int = 44100) {
        let rate = Double(sampleRate)
        self.sampleRate = sampleRate
        minLag = Int(rate / Self.maxHz)
        maxLag = Int(rate / Self.minHz)
        window = Int(rate * Self.windowSeconds)
        settle = sampleRate / 80
        compared = window + maxLag + 2
        frameSize = settle + compared + 2
        highPass = Float(exp(-2 * Double.pi * Self.highPassHz / rate))
        mellowing = Float(1 - exp(-2 * Double.pi * Self.mellowHz / rate))
        filtered = Self.buffer(frameSize)
        difference = Self.buffer(maxLag + 2)
        normalized = Self.buffer(maxLag + 2)
        mellow = Self.buffer(frameSize)
        unshared = [Self.buffer(frameSize), Self.buffer(frameSize)]
        let mostParts = maxLag / Self.shortestPart + 2
        ruledOut = Array(repeating: false, count: mostParts)
        counted = Array(repeating: 0, count: mostParts)
        shifts = Array(repeating: 0, count: mostParts)
        nexts = Array(repeating: 0, count: mostParts)
    }

    deinit {
        for buffer in [filtered, difference, normalized, mellow] + unshared { buffer.deallocate() }
    }

    private static func buffer(_ count: Int) -> UnsafeMutablePointer<Float> {
        let buffer = UnsafeMutablePointer<Float>.allocate(capacity: count)
        buffer.initialize(repeating: 0, count: count)
        return buffer
    }

    /// Reads the newest `frameSize` samples.
    public func listen(_ samples: [Float]) -> Sound {
        guard samples.count >= frameSize else { return Sound(hz: 0, level: 0) }
        samples.withUnsafeBufferPointer { filter($0.baseAddress! + (samples.count - frameSize)) }
        frameEnergy = 0
        for i in 0 ..< compared { frameEnergy += Double(filtered[i] * filtered[i]) }
        let level = (frameEnergy / Double(compared)).squareRoot()
        guard level.isFinite else { return Sound(hz: 0, level: 0) }
        guard level >= Self.silence else { return Sound(hz: 0, level: level) }
        compare()
        // The only memory a reading asks for: the list that it hands over.
        var pitches: [Pitch] = []
        tooShort.removeAll(keepingCapacity: true)
        for parts in counted.indices { counted[parts] = 0 }
        for lag in minLag ... maxLag
            where isDip(lag) && depth(lag) <= Self.roughAperiodicity && !isAboveRange(lag) {
            let period = refine(lag)
            pitches.append(Pitch(
                hz: Double(sampleRate) / period, depth: depth(lag), own: own(period), sharpness: sharpness, soft: soft
            ))
        }
        return Sound(hz: clearest(pitches), level: level, pitches: pitches)
    }

    /// The highest pitch that repeats about as well as the best one. A fixed threshold would stop at half the
    /// period when the octave is louder than the fundamental; taking the best alone would land on a multiple
    /// of it, or on a pitch below two strings that ring together.
    private func clearest(_ pitches: [Pitch]) -> Double {
        guard let best = pitches.lazy.map(\.depth).min(), best <= Self.maxAperiodicity else { return 0 }
        return pitches.first { $0.depth <= best * Self.asGood + 0.005 }!.hz
    }

    private func filter(_ samples: UnsafePointer<Float>) {
        for i in 0 ..< frameSize { filtered[i] = samples[i] }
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
        // The same with its high overtones turned down. It settles on the older samples too: a filter that
        // starts inside the compared part bends the period.
        var first = filtered[0]
        var second = filtered[0]
        for i in 0 ..< frameSize {
            first += mellowing * (filtered[i] - first)
            second += mellowing * (first - second)
            mellow[i] = second
        }
        for i in 0 ..< compared { mellow[i] = mellow[settle + i + 1] }
        // Hiss above every useful overtone.
        for i in 0 ..< compared {
            filtered[i] = (filtered[settle + i] + 2 * filtered[settle + i + 1] + filtered[settle + i + 2]) / 4
        }
    }

    private func compare() {
        var runningSum: Float = 0
        normalized[0] = 1
        for lag in 1 ... maxLag + 1 {
            let later = filtered + lag
            var sum: Float = 0
            for i in 0 ..< window {
                let diff = filtered[i] - later[i]
                sum += diff * diff
            }
            difference[lag] = sum
            runningSum += sum
            normalized[lag] = runningSum > 0 ? sum * Float(lag) / runningSum : 1
        }
    }

    /// How little the mellowed frame repeats after `lag` samples.
    private func mellowDifference(_ lag: Int) -> Double {
        let later = mellow + lag
        var sum = 0.0
        for i in 0 ..< window {
            let diff = mellow[i] - later[i]
            sum += Double(diff * diff)
        }
        return sum
    }

    /// The period near `lag`, to a fraction of a sample: a parabola through many points around the dip, so
    /// noise in one of them hardly moves the result.
    private func refine(_ lag: Int) -> Double {
        let reach = max(1, min(lag / 20, sampleRate / 6000, maxLag + 1 - lag))
        var sum2 = 0.0
        var sum4 = 0.0
        var sumY = 0.0
        var sumXY = 0.0
        var sumX2Y = 0.0
        for step in -reach ... reach {
            let x = Double(step)
            let x2 = x * x
            let y = mellowDifference(lag + step)
            sum2 += x2
            sum4 += x2 * x2
            sumY += y
            sumXY += x * y
            sumX2Y += x2 * y
        }
        let count = Double(2 * reach + 1)
        let curve = (count * sumX2Y - sum2 * sumY) / (count * sum4 - sum2 * sum2)
        var energy = 0.0
        for i in 0 ..< window { energy += Double(mellow[i] * mellow[i] + mellow[i + lag] * mellow[i + lag]) }
        sharpness = 0
        soft = 1
        if curve <= 0 || energy <= 0 { return Double(lag) }
        let slope = sumXY / sum2
        let lowest = (sumY - curve * sum2) / count - slope * slope / (4 * curve)
        sharpness = curve * Double(lag) * Double(lag) / (2 * Double.pi * Double.pi * energy)
        soft = (lowest / energy).atLeast(0)
        return Double(lag) + (-slope / (2 * curve)).within(-Double(reach), Double(reach))
    }

    /// The share of the frame in the overtones of `period` that no higher string has too. A note a whole number
    /// of times higher repeats after that part of the period: the frame without its mean over those parts keeps
    /// none of it. One step for each such part that is still the period of a note up to `highestHz`.
    private func own(_ period: Double) -> Double {
        var source = filtered
        var length = compared
        var step = 0
        for parts in Self.shared {
            let times = Double(parts)
            if period / times < Double(minLag) || Double(parts * sampleRate) > highestHz * period { break }
            let target = unshared[step % 2]
            step += 1
            let count = length - (period * (times - 1) / times).wholePart - 2
            let weight = 1 / Float(parts)
            for i in 0 ..< count { target[i] = source[i] * (1 - weight) }
            for part in 1 ..< parts {
                let shift = Double(part) * period / times
                let whole = shift.wholePart
                let next = Float(shift - Double(whole)) * weight
                let here = weight - next
                let later = source + whole
                for i in 0 ..< count { target[i] -= later[i] * here + later[i + 1] * next }
            }
            source = target
            length = count
        }
        var total = 0.0
        var kept = 0.0
        for i in 0 ..< length {
            kept += Double(source[i] * source[i])
            total += Double(filtered[i] * filtered[i])
        }
        return total > 0 ? kept / total : 0
    }

    /// Whether the sound repeats after a part of `lag` that is too short to be read: then `lag` is several
    /// periods of a tone above the range. What does not repeat after `lag` either, noise, is left out of the
    /// count: it says nothing about which of the two it is.
    private func isAboveRange(_ lag: Int) -> Bool {
        let whole = Double(lag) + offset(lag)
        let noise = Double(difference[lag]) / (2 * frameEnergy * Double(window) / Double(compared))

        func isMadeOf(_ parts: Int) -> Bool {
            let octaves = parts & (parts - 1) == 0
            let share = (octaves ? Self.oddShare : Self.partShare) + noise * Double(parts - 1) / Double(parts)
            return !leavesNearlyAll(whole, parts: parts) && beside(whole, parts: parts, enough: share) <= share
        }
        // Several of a period that was turned down are no better than one.
        for period in tooShort {
            let parts = Int((whole / period).rounded())
            if parts > 1 && abs(whole / (Double(parts) * period) - 1) < Self.samePeriod && isMadeOf(parts) { return true }
        }
        let most = Int(whole / Double(Self.shortestPart))
        for parts in ruledOut.indices { ruledOut[parts] = false }
        for parts in stride(from: lag / minLag + 1, through: most, by: 1) {
            if ruledOut[parts] || dipNear(whole / Double(parts)) > Self.partDepth { continue }
            // What does not repeat after a half does not after a quarter either, nor after any part of a half.
            // Few parts are quick to count, many are not: without this, a high tone in the room takes a whole
            // reading's time for each of its many dips.
            for few in stride(from: 2, through: parts / 2, by: 1) where parts % few == 0 && counted[few] != lag {
                counted[few] = lag
                if leavesNearlyAll(whole, parts: few) {
                    for many in stride(from: few, through: most, by: few) { ruledOut[many] = true }
                    break
                }
            }
            if !ruledOut[parts] && isMadeOf(parts) {
                tooShort.append(whole)
                return true
            }
        }
        return false
    }

    /// How deep the dip next to `lag` is, between samples too.
    private func dipNear(_ lag: Double) -> Double {
        let middle = min(max(Int(lag.rounded()), 1), maxLag)
        let before = Double(normalized[middle - 1])
        let at = Double(normalized[middle])
        let after = Double(normalized[middle + 1])
        let curve = before - 2 * at + after
        let slope = before - after
        if curve <= 0 || abs(slope) > 2 * curve { return min(before, at, after) }
        return (at - slope * slope / (8 * curve)).atLeast(0)
    }

    /// The share of the frame that does not repeat after one of `parts` equal parts of `period`: what is left
    /// of each sample without the mean of the samples that lie whole parts after it. For a string that is
    /// nearly all of it: its lowest overtones cancel in that mean. It counts no further than it takes to know
    /// that it is more than `enough`.
    private func beside(_ period: Double, parts: Int, enough: Double) -> Double {
        let count = compared - (maxLag + 3)
        var total = 0.0
        for i in stride(from: 0, to: count, by: Self.partStep) { total += Double(filtered[i] * filtered[i]) }
        if total <= 0 { return 1 }
        split(period, parts: parts)
        var kept = 0.0
        for i in stride(from: 0, to: count, by: Self.partStep) {
            kept += rest(i, parts: parts)
            if kept > enough * total { break }
        }
        return kept / total
    }

    /// Whether a look at a few samples is enough to tell that `beside` is far more than any tone leaves.
    private func leavesNearlyAll(_ period: Double, parts: Int) -> Bool {
        let count = compared - (maxLag + 3)
        split(period, parts: parts)
        var total = 0.0
        var kept = 0.0
        var looks = 0
        var i = 0
        while i < count {
            total += Double(filtered[i] * filtered[i])
            kept += rest(i, parts: parts)
            i += Self.glanceStep + looks
            looks += 1
        }
        // A look that finds little of the sound says nothing.
        return kept >= Self.nearlyAll * total && total / Double(looks) >= frameEnergy / Double(compared) / 2
    }

    /// Where the `parts` of `period` begin.
    private func split(_ period: Double, parts: Int) {
        for part in 0 ..< parts {
            let shift = Double(part) * period / Double(parts)
            shifts[part] = Int(shift)
            nexts[part] = shift - Double(shifts[part])
        }
    }

    /// The energy of the sample at `i` without the mean of those that lie whole parts after it.
    private func rest(_ i: Int, parts: Int) -> Double {
        var mean = 0.0
        for part in 0 ..< parts {
            let index = i + shifts[part]
            mean += Double(filtered[index]) * (1 - nexts[part]) + Double(filtered[index + 1]) * nexts[part]
        }
        work += parts
        let rest = Double(filtered[i]) - mean / Double(parts)
        return rest * rest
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
        return curve > 0 ? ((before - after) / (2 * curve)).within(-1, 1) : 0
    }

    private func depth(_ lag: Int) -> Double {
        let slope = Double(normalized[lag - 1] - normalized[lag + 1])
        return (Double(normalized[lag]) - slope * offset(lag) / 4).atLeast(0)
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

/// Bounds that let a NaN through, as Kotlin's do: `max(0, .nan)` is 0 here, and garbage would pass for a clean note.
private extension Double {
    func atLeast(_ low: Double) -> Double { self < low ? low : self }
    func within(_ low: Double, _ high: Double) -> Double { self < low ? low : self > high ? high : self }

    /// Without its fraction; 0 for a NaN, which Swift cannot turn into an Int.
    var wholePart: Int { isNaN ? 0 : Int(self) }
}
