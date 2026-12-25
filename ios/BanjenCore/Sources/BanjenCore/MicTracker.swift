import os

/// One reading of the microphone; `at` is when its last sample was recorded, in the clock given to `push`. It is
/// counted from the samples, so readings are evenly spaced however unevenly the phone delivers them.
public struct MicReading: Sendable, Equatable {
    public let sound: Sound
    public let at: Double

    public init(sound: Sound, at: Double) {
        self.sound = sound
        self.at = at
    }
}

/// Waits before opening the microphone again: at first quickly, then without draining the battery.
public func micRetryDelayMs(failures: Int) -> Int { min(2000, 100 << min(5, max(0, failures - 1))) }

/// Turns the microphone's samples into readings. The audio thread pushes, one other thread analyzes, the
/// screen takes. Keeps every reading until it is taken: the check counts how a sound begins and fades from
/// reading to reading. Mirrors MicCapture.kt.
public final class MicTracker: @unchecked Sendable {
    /// New samples per reading at 44.1 kHz, about 23 ms. At another rate it is as many as last that long.
    private static let hopAt44100 = 1024

    /// Readings kept for a screen that does not take them, about 1.5 s; the oldest go first.
    public static let maxWaiting = 64

    /// Further behind the newest sound than this, the listening skips ahead instead of working through it.
    static let lateMs = 250.0

    private struct Ring {
        var samples: [Float]
        /// All samples pushed so far.
        var pushed = 0
        var at = 0.0
    }

    /// New samples per reading.
    let hop: Int
    private let msPerSample: Double
    /// Samples that waited longer than this are skipped.
    private let lateSamples: Int

    private let ring: OSAllocatedUnfairLock<Ring>
    private let waiting = OSAllocatedUnfairLock<[MicReading]>(initialState: [])
    private let highest = OSAllocatedUnfairLock(initialState: Double.greatestFiniteMagnitude)

    // Touched only by `analyze`.
    private let detector: PitchDetector
    private var frame: [Float]
    /// How many samples had been pushed when the last reading ended, and when that was.
    private var read = 0
    private var readAt = 0.0

    public init(sampleRate: Int) {
        detector = PitchDetector(sampleRate: sampleRate)
        hop = max(1, sampleRate * Self.hopAt44100 / 44100)
        msPerSample = 1000 / Double(sampleRate)
        lateSamples = Int(Self.lateMs / msPerSample)
        frame = [Float](repeating: 0, count: detector.frameSize)
        // Room for the frame of the oldest reading that is not late yet, and for as much again on top of it.
        let size = detector.frameSize + 2 * lateSamples
        ring = OSAllocatedUnfairLock(initialState: Ring(samples: [Float](repeating: 0, count: size)))
    }

    /// The highest note a string of the tuning in use can sound: see `PitchDetector.highestHz`.
    public var highestHz: Double {
        get { highest.withLock { $0 } }
        set { highest.withLock { $0 = newValue } }
    }

    /// Runs on the audio thread: no allocation, and the lock is only ever held to copy samples.
    /// `at` is when the last of `samples` was recorded, in milliseconds.
    public func push(_ samples: UnsafeBufferPointer<Float>, at: Double) {
        ring.withLockUnchecked { ring in
            let size = ring.samples.count
            var next = (ring.pushed + max(0, samples.count - size)) % size
            for sample in samples.suffix(size) {
                ring.samples[next] = sample
                next = next + 1 == size ? 0 : next + 1
            }
            ring.pushed += samples.count
            ring.at = at
        }
    }

    /// When the newest sample was recorded, 0 before the first.
    public var newestAt: Double { ring.withLockUnchecked { $0.at } }

    /// Reads all sound that is new, one reading for every `hop` samples. Always call it from the same queue.
    public func analyze() {
        while let at = nextFrame() {
            detector.highestHz = highestHz
            let reading = MicReading(sound: detector.listen(frame), at: at)
            waiting.withLock { waiting in
                waiting.append(reading)
                if waiting.count > Self.maxWaiting { waiting.removeFirst(waiting.count - Self.maxWaiting) }
            }
        }
    }

    /// Copies the samples of the next reading into `frame`, if they are all there. Returns when they ended.
    private func nextFrame() -> Double? {
        let first = read == 0
        var end = first ? frame.count : read + hop
        let recorded: Double? = ring.withLockUnchecked { ring in
            guard ring.pushed >= end else { return nil }
            // After a hiccup, catch up with the sound of now instead of working through the backlog.
            if ring.pushed - end > lateSamples { end = ring.pushed }
            let size = ring.samples.count
            let start = (end - frame.count) % size
            let tail = min(frame.count, size - start)
            for i in 0 ..< tail { frame[i] = ring.samples[start + i] }
            for i in tail ..< frame.count { frame[i] = ring.samples[i - tail] }
            return ring.at - Double(ring.pushed - end) * msPerSample
        }
        guard let recorded else { return nil }
        // The time of a reading is counted from its samples, not taken from when they were handed over.
        var at = first ? recorded : readAt + Double(end - read) * msPerSample
        // Nothing waited: the microphone itself stood still, and its samples are from now.
        if recorded - at > Self.lateMs { at = recorded }
        // The two clocks drift apart slowly; no sample is from the future.
        at = min(at, recorded)
        read = end
        readAt = at
        return at
    }

    /// The readings since the last call, oldest first.
    public func take() -> [MicReading] {
        waiting.withLock { waiting in
            defer { waiting = [] }
            return waiting
        }
    }
}
