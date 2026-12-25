import AVFoundation
import BanjenCore

/// The app's audio session: what it may do, and whether sound goes to the ears or into the room.
enum AudioRoute {
    // Bluetooth can be headphones or a speaker, and iOS doesn't tell them apart. It is taken as a speaker,
    // because there the microphone would hear Banjen's own tone.
    private static let headphonePorts: Set<AVAudioSession.Port> = [
        .headphones, .bluetoothHFP, .usbAudio,
    ]

    static var headphonesConnected: Bool {
        AVAudioSession.sharedInstance().currentRoute.outputs.contains { headphonePorts.contains($0.portType) }
    }

    static var micPermission: MicPermission {
        switch AVAudioApplication.shared.recordPermission {
        case .granted: .granted
        case .denied: .denied
        default: .undetermined
        }
    }

    static func askForMic() async -> Bool { await AVAudioApplication.requestRecordPermission() }

    /// `.playback` keeps the tone audible when the silent switch is on; recording needs `.playAndRecord`.
    static func setRecording(_ recording: Bool) throws {
        let session = AVAudioSession.sharedInstance()
        if recording {
            try session.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .allowBluetoothA2DP])
            // The microphone works without either of these, so a phone that refuses them still gets it.
            try? session.setAllowHapticsAndSystemSoundsDuringRecording(true)
            // Short buffers bring the string's sound to the screen sooner.
            try? session.setPreferredIOBufferDuration(0.01)
        } else {
            try session.setCategory(.playback, mode: .default)
        }
        try session.setActive(true)
    }
}
