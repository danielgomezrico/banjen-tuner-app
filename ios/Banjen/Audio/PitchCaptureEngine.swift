import AVFoundation
import BanjenCore
import QuartzCore

enum MicError: Error {
    case noInput
    case noSound
    /// The microphone was open and then ended, or never sent anything.
    case stopped
}

/// Listens to the microphone while started, and never gives up: a failure is reported once and retried, at first
/// quickly and then more slowly.
/// Mirrors Android's MicCapture.
@MainActor
final class PitchCaptureEngine {
    /// How often the engine is checked. Calls, other apps and new headphones all stop it.
    private static let checkMs = 100
    private static let analyzeMs = 10

    private let onOpen: @MainActor () -> Void
    private var session: Session?
    private var listening: Task<Void, Never>?

    /// Whether something else on the phone has the microphone, as a call does.
    private(set) var isTaken = false

    /// The highest note a string of the tuning in use can sound: see `PitchDetector.highestHz`.
    var highestHz = Double.greatestFiniteMagnitude {
        didSet { session?.tracker.highestHz = highestHz }
    }

    /// `onOpen` runs each time the microphone starts, because that can silence a sounding tone.
    init(onOpen: @escaping @MainActor () -> Void) {
        self.onOpen = onOpen
    }

    /// The readings since the last call, oldest first.
    func take() -> [MicReading] { session?.tracker.take() ?? [] }

    /// Call only once the microphone permission is granted.
    func start() {
        guard listening == nil else { return }
        listening = Task { [weak self] in
            var watch = MicWatch()
            while !Task.isCancelled {
                guard let self else { return }
                let wait = self.check(&watch)
                do { try await Task.sleep(for: .milliseconds(wait)) } catch { return }
            }
        }
    }

    func stop() {
        listening?.cancel()
        listening = nil
        isTaken = false
        close()
    }

    /// A call or another app has taken the microphone. The phone doesn't always tell when it is over, so the
    /// microphone is simply opened again as soon as the phone allows it.
    func wasInterrupted() {
        guard listening != nil else { return }
        isTaken = true
        close()
    }

    /// Opens the microphone unless it is open and works. Returns after how many milliseconds to look again.
    private func check(_ watch: inout MicWatch) -> Int {
        guard let session else {
            do {
                try open()
                isTaken = false
                return Self.checkMs
            } catch {
                // The one reason that the phone gives in words: a call is going on.
                if (error as NSError).code == AVAudioSession.ErrorCode.insufficientPriority.rawValue { isTaken = true }
                return retry(&watch, after: error)
            }
        }
        if session.isAlive {
            watch.runs(delivers: session.delivers, now: CACurrentMediaTime() * 1000)
            return Self.checkMs
        }
        close()
        return retry(&watch, after: MicError.stopped)
    }

    private func retry(_ watch: inout MicWatch, after error: Error) -> Int {
        let retry = watch.failed()
        if retry.isNews { ErrorReporter.report(error, during: "microphone") }
        return retry.afterMs
    }

    private func open() throws {
        try AudioRoute.setRecording(true)
        let session = try Session()
        session.tracker.highestHz = highestHz
        self.session = session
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

        var delivers: Bool { tracker.newestAt > 0 }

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
                let arrived = AVAudioTime.seconds(forHostTime: mach_absolute_time())
                let captured = time.pointee.mFlags.contains(.hostTimeValid)
                    ? AVAudioTime.seconds(forHostTime: time.pointee.mHostTime) + Double(frameCount) / sampleRate
                    : arrived
                tracker.push(
                    UnsafeBufferPointer(start: samples, count: Int(frameCount)),
                    at: micRecordedAt(captured: captured * 1000, arrived: arrived * 1000)
                )
                return noErr
            }
        }
    }
}
