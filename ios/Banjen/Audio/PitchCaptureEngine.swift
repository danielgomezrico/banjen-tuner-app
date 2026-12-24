import AVFoundation
import BanjenCore
import QuartzCore

enum MicError: Error {
    case noInput
    case noSound
}

/// Listens to the microphone while started, and never gives up: any failure is reported and retried.
/// Mirrors Android's MicCapture.
@MainActor
final class PitchCaptureEngine {
    /// How often the engine is checked. Calls, other apps and new headphones all stop it.
    private static let checkMs = 100
    /// After this long without a stop, an earlier failure is over.
    private static let steadyChecks = 10
    private static let analyzeMs = 10

    private let onOpen: @MainActor () -> Void
    private var session: Session?
    private var watch: Task<Void, Never>?

    /// `onOpen` runs each time the microphone starts, because that can silence a sounding tone.
    init(onOpen: @escaping @MainActor () -> Void) {
        self.onOpen = onOpen
    }

    /// The newest reading since the last call, if any.
    func take() -> MicReading? { session?.tracker.take() }

    /// Call only once the microphone permission is granted.
    func start() {
        guard watch == nil else { return }
        watch = Task { [weak self] in
            var failures = 0
            var steady = 0
            while !Task.isCancelled {
                guard let self else { return }
                var wait = Self.checkMs
                if let session = self.session, session.isAlive {
                    steady += 1
                    if steady == Self.steadyChecks { failures = 0 }
                } else {
                    steady = 0
                    self.close()
                    do {
                        try self.open()
                    } catch {
                        failures += 1
                        if failures == 1 { ErrorReporter.report(error, during: "microphone") }
                        wait = micRetryDelayMs(failures: failures)
                    }
                }
                do { try await Task.sleep(for: .milliseconds(wait)) } catch { return }
            }
        }
    }

    func stop() {
        watch?.cancel()
        watch = nil
        close()
    }

    private func open() throws {
        try AudioRoute.setRecording(true)
        session = try Session()
        onOpen()
    }

    private func close() {
        session?.close()
        session = nil
    }

    /// One run of the microphone. A new route can change the sample rate, so nothing is reused between runs.
    private final class Session {
        let engine = AVAudioEngine()
        let tracker: MicTracker
        private let timer: DispatchSourceTimer
        private let openedAt = CACurrentMediaTime() * 1000

        /// An engine can also run without ever delivering sound.
        var isAlive: Bool {
            let newest = tracker.newestAt
            let quietMs = CACurrentMediaTime() * 1000 - max(openedAt, newest)
            return engine.isRunning && quietMs < (newest > 0 ? MicCheck.deafMs : MicCheck.startMs)
        }

        init() throws {
            let input = engine.inputNode
            let format = input.outputFormat(forBus: 0)
            // Connecting with any other format raises an Objective-C exception, which Swift can't catch.
            guard format.sampleRate > 0, format.channelCount > 0, format.commonFormat == .pcmFormatFloat32,
                  !format.isInterleaved || format.channelCount == 1,
                  input.inputFormat(forBus: 0).sampleRate == format.sampleRate
            else { throw MicError.noInput }

            tracker = MicTracker(sampleRate: Int(format.sampleRate))
            timer = Self.analyze(tracker)
            let sink = Self.sink(tracker, sampleRate: format.sampleRate)
            engine.attach(sink)
            engine.connect(input, to: sink, format: format)
            timer.resume()
            do {
                try engine.start()
            } catch {
                timer.cancel()
                throw error
            }
        }

        func close() {
            engine.stop()
            timer.cancel()
        }

        private static func analyze(_ tracker: MicTracker) -> DispatchSourceTimer {
            let queue = DispatchQueue(label: "com.banjen.ios.pitch", qos: .userInteractive)
            let timer = DispatchSource.makeTimerSource(queue: queue)
            timer.schedule(deadline: .now(), repeating: .milliseconds(analyzeMs), leeway: .milliseconds(1))
            timer.setEventHandler { @Sendable in tracker.analyze() }
            return timer
        }

        // Runs on the audio thread, so it must not inherit the main actor.
        private nonisolated static func sink(_ tracker: MicTracker, sampleRate: Double) -> AVAudioSinkNode {
            AVAudioSinkNode { time, frameCount, buffers in
                let first = UnsafeMutableAudioBufferListPointer(UnsafeMutablePointer(mutating: buffers)).first
                guard let samples = first?.mData?.assumingMemoryBound(to: Float.self) else { return noErr }
                let recorded = time.pointee.mFlags.contains(.hostTimeValid)
                    ? AVAudioTime.seconds(forHostTime: time.pointee.mHostTime) + Double(frameCount) / sampleRate
                    : AVAudioTime.seconds(forHostTime: mach_absolute_time())
                tracker.push(UnsafeBufferPointer(start: samples, count: Int(frameCount)), at: recorded * 1000)
                return noErr
            }
        }
    }
}
