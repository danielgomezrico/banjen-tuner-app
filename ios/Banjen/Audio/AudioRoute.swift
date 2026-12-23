import AVFoundation

/// The app's audio session: what it may do, and whether sound goes to the ears or into the room.
enum AudioRoute {
    // A2DP can also be a speaker; iOS doesn't tell them apart.
    private static let headphonePorts: Set<AVAudioSession.Port> = [
        .headphones, .bluetoothA2DP, .bluetoothLE, .bluetoothHFP, .usbAudio,
    ]

    static var headphonesConnected: Bool {
        AVAudioSession.sharedInstance().currentRoute.outputs.contains { headphonePorts.contains($0.portType) }
    }

    static var micGranted: Bool { AVAudioApplication.shared.recordPermission == .granted }

    static func askForMic() async -> Bool { await AVAudioApplication.requestRecordPermission() }

    /// `.playback` keeps the tone audible when the silent switch is on; recording needs `.playAndRecord`.
    static func setRecording(_ recording: Bool) {
        let session = AVAudioSession.sharedInstance()
        if recording {
            try? session.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .allowBluetoothA2DP])
            try? session.setAllowHapticsAndSystemSoundsDuringRecording(true)
        } else {
            try? session.setCategory(.playback, mode: .default)
        }
        try? session.setActive(true)
    }
}
