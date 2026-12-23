import AVFoundation
import BanjenCore

/// Reads the microphone while started and reports each buffer's pitch (-1 = no clear note) and level.
/// Mirrors Android's MicCapture.
@MainActor
final class PitchCaptureEngine {
    private let engine = AVAudioEngine()
    private let bufferSize: AVAudioFrameCount = 4096
    private let onReading: @MainActor (_ hz: Double, _ level: Double) -> Void
    private var configurationObserver: NSObjectProtocol?
    private var wanted = false

    init(onReading: @escaping @MainActor (_ hz: Double, _ level: Double) -> Void) {
        self.onReading = onReading
    }

    /// Call only once the microphone permission is granted and the audio session allows recording.
    func start() {
        wanted = true
        if configurationObserver == nil {
            // Plugging headphones in or out stops the engine and can change the input's sample rate.
            configurationObserver = NotificationCenter.default.addObserver(
                forName: .AVAudioEngineConfigurationChange, object: engine, queue: .main
            ) { [weak self] _ in
                Task { @MainActor in self?.restart() }
            }
        }
        guard !engine.isRunning else { return }
        listen()
    }

    func stop() {
        wanted = false
        if let configurationObserver {
            NotificationCenter.default.removeObserver(configurationObserver)
            self.configurationObserver = nil
        }
        engine.stop()
        engine.inputNode.removeTap(onBus: 0)
    }

    private func restart() {
        guard wanted else { return }
        engine.stop()
        listen()
    }

    private func listen() {
        let input = engine.inputNode
        input.removeTap(onBus: 0)
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else { return }
        installTap(on: input, format: format)
        do {
            try engine.start()
        } catch {
            input.removeTap(onBus: 0)
        }
    }

    // The tap runs on an audio thread, so its closure must not inherit this class's main actor.
    private nonisolated func installTap(on input: AVAudioInputNode, format: AVAudioFormat) {
        let detector = PitchDetector(sampleRate: Int(format.sampleRate))
        let onReading = onReading
        input.installTap(onBus: 0, bufferSize: bufferSize, format: format) { buffer, _ in
            guard let samples = buffer.floatChannelData?[0], buffer.frameLength > 0 else { return }
            // Later samples add latency, not accuracy.
            let mono = Array(UnsafeBufferPointer(start: samples, count: min(4096, Int(buffer.frameLength))))
            let hz = detector.detectPitch(mono)
            let level = (mono.reduce(0.0) { $0 + Double($1 * $1) } / Double(mono.count)).squareRoot()
            Task { @MainActor in onReading(hz, level) }
        }
    }
}
