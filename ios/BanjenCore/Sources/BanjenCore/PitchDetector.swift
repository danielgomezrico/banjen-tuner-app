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

/// YIN pitch detection that remembers the string that was sounding, to hear the next one over it.
/// Use one instance per recording and thread. Mirrors PitchDetector.kt.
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

    /// Overtones weaker than this share of the note are leftovers of noise.
    private static let faint = 1e-4
    /// Overtones as strong as this share of an octave mean that it is not the string itself.
    private static let missed = 8e-4
    /// A string that sounds has at least this share.
    private static let clear = 0.005
    /// An overtone stands out this much from the sound `besideHz` away.
    private static let peak = 4.0
    private static let besideHz = 35.0
    private static let aboveFloor = 8.0

    /// Pairs of strings a fifth, fourth or third apart repeat together at a pitch that neither has.
    private static let sharedOvertones = [(2, 3), (3, 4), (4, 5), (5, 6)]
    private static let overtones = 8

    private static let sameCents = 35.0
    private static let steadyReadings = 3
    private static let pluckedAgain = 1.6
    private static let louderBy = 1.15
    /// While the attack of a pluck still fills the frame, rising levels say nothing about another pluck.
    private static let attackReadings = 5
    private static let maxLagMultiple = 5
    private static let forgetReadings = 40

    /// The string that sounds now and the one before it, which may still ring; 0 when there is none.
    private var ringing = 0.0
    private var before = 0.0
    /// The quietest `before` and the whole sound have been since; both louder again means that it was plucked again.
    private var beforeLevel = 0.0
    private var quietest = 0.0
    private var louder = false
    private var attack = 0
    private var residueLevel = 0.0
    /// A pitch that may become `ringing`, and how many readings in a row had it.
    private var next = 0.0
    private var readings = 0
    private var unclear = 0

    private let sampleRate: Double
    private let minLag: Int
    private let maxLag: Int
    private let window: Int
    /// Older samples that only let the filter settle.
    private let settle: Int
    private let compared: Int
    private let highPass: Float
    private var filtered: [Float]
    private var residue: [Float]
    private let hann: [Double]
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
        residue = [Float](repeating: 0, count: compared)
        let length = Double(compared)
        hann = (0 ..< compared).map { 0.5 - 0.5 * cos(2 * Double.pi * Double($0) / length) }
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
        if attack > 0 { attack -= 1 }
        louder = attack == 0 && level > quietest * Self.louderBy
        quietest = attack > 0 ? level : min(quietest, level)
        compare(filtered, window: window)
        return Sound(hz: name(findPeriod().map { sampleRate / lowest($0) } ?? 0), level: level)
    }

    /// What to answer when the whole frame repeats at `heard`, 0 for not at all.
    private func name(_ heard: Double) -> Double {
        if heard > 0 {
            unclear = 0
        } else {
            unclear += 1
            if unclear >= Self.forgetReadings { forget() }
        }
        let old = ringing
        // A fading neighbour can make both repeat together at a lower pitch, but a new string needs a new pluck.
        let overtone = louder ? 1 : (1 ... Self.maxLagMultiple).first { isSame(heard * Double($0), old) } ?? 1
        if isSame(heard * Double(overtone), old) { return stay(heard * Double(overtone)) }
        let other = old > 0 ? without(old) : 0
        if isSame(other, before) { return besideBefore(other, withoutBefore: without(before)) }
        let hidden = other > 0 && !isSame(other, old) && !isSame(other, heard)
        if !hidden && (heard <= 0 || isShared(heard)) { return 0 }
        // The string that rang pulls the pitch of the new one, so the one without it is better.
        let hz = other > 0 ? other : heard
        readings = isSame(hz, next) ? readings + 1 : 1
        next = hz
        if readings >= Self.steadyReadings { follow(hz) }
        return hz
    }

    /// The current string goes on, alone or with the one before it.
    private func stay(_ heard: Double) -> Double {
        next = 0
        ringing = heard
        if before <= 0 { return heard }
        let pure = without(before)
        if isSame(pure, heard) { ringing = pure }
        let other = without(ringing)
        if isSame(other, before) { return besideBefore(other, withoutBefore: pure) }
        before = 0
        return ringing
    }

    /// Both the current string and the one before it sound, the latter at `other`: tells which was plucked last.
    private func besideBefore(_ other: Double, withoutBefore: @autoclosure () -> Double) -> Double {
        let old = ringing
        if louder && residueLevel > beforeLevel * Self.pluckedAgain {
            follow(other)
            return other
        }
        beforeLevel = attack > 0 ? residueLevel : min(beforeLevel, residueLevel)
        let pure = withoutBefore()
        guard isSame(pure, old) else { return 0 }
        ringing = pure
        return pure
    }

    private func follow(_ hz: Double) {
        before = ringing
        attack = Self.attackReadings
        ringing = hz
        next = 0
    }

    private func forget() {
        ringing = 0
        before = 0
        next = 0
    }

    private func isSame(_ a: Double, _ b: Double) -> Bool {
        a > 0 && b > 0 && abs(1200 * log2(a / b)) < Self.sameCents
    }

    /// The pitch of what is left when everything that repeats at `hz` is taken out; 0 when that is no clear note.
    private func without(_ hz: Double) -> Double {
        let lag = sampleRate / hz
        let whole = Int(lag)
        let part = Float(lag - Double(whole))
        let count = compared - whole - 1
        var energy = 0.0
        for i in 0 ..< count {
            residue[i] = filtered[i] - (filtered[i + whole] * (1 - part) + filtered[i + whole + 1] * part)
            energy += Double(residue[i] * residue[i])
        }
        residueLevel = (energy / Double(count)).squareRoot()
        compare(residue, window: count - maxLag - 1)
        return findPeriod().map { sampleRate / $0 } ?? 0
    }

    /// The share of the signal's power near `hz`.
    private func power(_ hz: Double) -> Double {
        let turn = 2 * cos(2 * Double.pi * hz / sampleRate)
        var last = 0.0
        var older = 0.0
        for i in 0 ..< compared {
            let now = Double(filtered[i]) * hann[i] + turn * last - older
            older = last
            last = now
        }
        return last * last + older * older - turn * last * older
    }

    /// The power of an overtone at `hz`, 0 when it is only the slope of a stronger one beside it.
    private func overtone(_ hz: Double) -> Double {
        let at = power(hz)
        let stands = at > Self.peak * power(hz - Self.besideHz) && at > Self.peak * power(hz + Self.besideHz)
        return stands ? at : 0
    }

    /// Whether `hz` is only the pitch at which two higher strings repeat together.
    private func isShared(_ hz: Double) -> Bool {
        let powers = (1 ... Self.overtones).map { (index: $0, power: power(hz * Double($0))) }
        let all = powers.reduce(0) { $0 + $1.power }
        func share(_ belongs: (Int) -> Bool) -> Double {
            powers.reduce(0) { belongs($1.index) ? $0 + $1.power : $0 } / all
        }
        return Self.sharedOvertones.contains { a, b in
            share { $0 % a != 0 && $0 % b != 0 } < Self.faint
                && share { $0 % a == 0 && $0 % b != 0 } > Self.clear
                && share { $0 % b == 0 && $0 % a != 0 } > Self.clear
        }
    }

    /// A faint fundamental hides behind a loud octave: looks for the overtones that only the lower note has.
    private func lowest(_ lag: Double) -> Double {
        guard lag * 2 <= Double(maxLag) else { return lag }
        let low = sampleRate / lag / 2
        let third = overtone(low * 3)
        // The third overtone alone could be a string a fifth higher.
        let own = power(low) + power(low * 5)
        let octave = power(low * 2) + power(low * 4) + power(low * 6)
        let floor = power(low * 1.5) + power(low * 2.5) + power(low * 3.5)
        let present = own > Self.faint * octave && third > Self.faint * octave
        guard present, own + third > max(Self.missed * octave, Self.aboveFloor * floor) else { return lag }
        return refine(Int((lag * 2).rounded()))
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

    private func compare(_ signal: [Float], window: Int) {
        var runningSum: Float = 0
        normalized[0] = 1
        signal.withUnsafeBufferPointer { signal in
            for lag in 1 ... maxLag + 1 {
                var sum: Float = 0
                vDSP_distancesq(signal.baseAddress!, 1, signal.baseAddress! + lag, 1, &sum, vDSP_Length(window))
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
