import os

/// One reading of the microphone; `at` is when its last sample was recorded, in the clock given to `push`.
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
/// screen takes. Only the newest sound and the newest reading are kept, so nobody ever falls behind.
public final class MicTracker: @unchecked Sendable {
    /// New samples per reading, about 23 ms.
    public static let hop = 1024

    private struct Ring {
        var samples: [Float]
        var next = 0
        var fresh = 0
        var filled = 0
        var at = 0.0
    }

    private let ring: OSAllocatedUnfairLock<Ring>
    private let latest = OSAllocatedUnfairLock<MicReading?>(initialState: nil)
    // Touched only by `analyze`.
    private let detector: PitchDetector
    private var frame: [Float]

    public init(sampleRate: Int) {
        detector = PitchDetector(sampleRate: sampleRate)
        frame = [Float](repeating: 0, count: detector.frameSize)
        ring = OSAllocatedUnfairLock(initialState: Ring(samples: [Float](repeating: 0, count: detector.frameSize)))
    }

    /// Runs on the audio thread: no allocation, and the lock is only ever held to copy one frame.
    public func push(_ samples: UnsafeBufferPointer<Float>, at: Double) {
        ring.withLockUnchecked { ring in
            let size = ring.samples.count
            for sample in samples.suffix(size) {
                ring.samples[ring.next] = sample
                ring.next = ring.next + 1 == size ? 0 : ring.next + 1
            }
            ring.fresh = min(size, ring.fresh + samples.count)
            ring.filled = min(size, ring.filled + samples.count)
            ring.at = at
        }
    }

    /// When the newest sample was recorded, 0 before the first.
    public var newestAt: Double { ring.withLockUnchecked { $0.at } }

    /// Reads the newest frame, if enough of it is new. Always call it from the same queue.
    public func analyze() {
        let at: Double? = ring.withLockUnchecked { ring in
            let size = ring.samples.count
            guard ring.filled == size, ring.fresh >= Self.hop else { return nil }
            let tail = size - ring.next
            for i in 0 ..< tail { frame[i] = ring.samples[ring.next + i] }
            for i in 0 ..< ring.next { frame[tail + i] = ring.samples[i] }
            ring.fresh = 0
            return ring.at
        }
        guard let at else { return }
        let reading = MicReading(sound: detector.listen(frame), at: at)
        latest.withLock { $0 = reading }
    }

    /// The newest reading since the last call, if any.
    public func take() -> MicReading? {
        latest.withLock { reading in
            defer { reading = nil }
            return reading
        }
    }
}
