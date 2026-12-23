import SwiftUI
import AVFoundation
import BanjenCore

@Observable
@MainActor
final class EarViewModel {
    // MARK: - Persisted state
    private(set) var instrumentIndex: Int
    private(set) var tuningIndex: Int
    private(set) var referencePitch: Int

    // MARK: - Runtime state
    var selectedStringIndex: Int { tuner.state.selected }
    var sessionModeActive: Bool = false
    var isVolumeLow: Bool = false
    var showMicIntro = false
    var showMicBlocked = false
    private(set) var micJustTurnedOff = false

    // MARK: - Computed
    var currentInstrument: Instrument { ALL_INSTRUMENTS[instrumentIndex] }
    var currentTuning: Tuning { currentInstrument.tunings[tuningIndex] }

    // MARK: - Dependencies
    let tuner = TunerController()
    private var routeTask: Task<Void, Never>?
    private var sessionTask: Task<Void, Never>?
    private let prefs: UserDefaults

    init() {
        let prefs = UserDefaults(suiteName: PREFS_NAME) ?? .standard
        self.prefs = prefs

        let savedInstrument = prefs.object(forKey: KEY_INSTRUMENT_INDEX) != nil
            ? prefs.integer(forKey: KEY_INSTRUMENT_INDEX) : 0
        let clampedInstrument = max(0, min(savedInstrument, ALL_INSTRUMENTS.count - 1))
        self.instrumentIndex = clampedInstrument

        let savedTuning = prefs.object(forKey: KEY_TUNING_INDEX) != nil
            ? prefs.integer(forKey: KEY_TUNING_INDEX) : 0
        let clampedTuning = max(0, min(savedTuning, ALL_INSTRUMENTS[clampedInstrument].tunings.count - 1))
        self.tuningIndex = clampedTuning

        let savedPitch = prefs.object(forKey: KEY_REFERENCE_PITCH) != nil
            ? prefs.integer(forKey: KEY_REFERENCE_PITCH) : DEFAULT_PITCH
        self.referencePitch = clampPitch(savedPitch)

        tuner.retarget(stringCount: currentTuning.notes.count, selected: -1, hz: 0)
        if prefs.bool(forKey: Self.micCheckKey) && AudioRoute.micGranted { tuner.turnOnMic() }
        routeTask = Task { [weak self] in
            for await _ in NotificationCenter.default.notifications(named: AVAudioSession.routeChangeNotification).map({ _ in () }) {
                self?.tuner.routeChanged()
            }
        }
    }

    private func effectiveHz(_ index: Int) -> Float {
        guard let note = currentTuning.notes[safe: index] else { return 0 }
        return note.frequency * calculatePitchRatio(referencePitch)
    }

    // MARK: - Microphone check

    private static let micCheckKey = "mic_check"

    func askForMicCheck() {
        if AudioRoute.micGranted { turnOnMicCheck() } else { showMicIntro = true }
    }

    /// The app has explained itself; now the system asks.
    func requestMic() {
        showMicIntro = false
        Task {
            if await AudioRoute.askForMic() {
                turnOnMicCheck()
            } else {
                tuner.denyMic()
                showMicBlocked = true
            }
        }
    }

    private func turnOnMicCheck() {
        prefs.set(true, forKey: Self.micCheckKey)
        tuner.turnOnMic()
    }

    func turnOffMicCheck() {
        prefs.set(false, forKey: Self.micCheckKey)
        tuner.turnOffMic()
        micJustTurnedOff = true
        Task {
            try? await Task.sleep(for: .milliseconds(2500))
            micJustTurnedOff = false
        }
    }

    // MARK: - String selection

    func selectString(_ index: Int) {
        guard !sessionModeActive else { return }
        if index == -1 {
            tuner.deselect()
            isVolumeLow = false
        } else {
            guard currentTuning.notes.indices.contains(index) else { return }
            tuner.select(index, hz: effectiveHz(index))
            updateVolumeLow()
        }
    }

    // MARK: - Instrument / Tuning

    func selectInstrument(_ index: Int) {
        isVolumeLow = false
        instrumentIndex = index
        tuningIndex = 0
        tuner.retarget(stringCount: currentTuning.notes.count, selected: -1, hz: 0)
        prefs.set(index, forKey: KEY_INSTRUMENT_INDEX)
        prefs.set(0, forKey: KEY_TUNING_INDEX)
    }

    func selectTuning(_ index: Int) {
        isVolumeLow = false
        tuningIndex = index
        tuner.retarget(stringCount: currentTuning.notes.count, selected: -1, hz: 0)
        prefs.set(index, forKey: KEY_TUNING_INDEX)
    }

    // MARK: - Reference pitch

    func setReferencePitch(_ pitch: Int) {
        referencePitch = clampPitch(pitch)
        prefs.set(referencePitch, forKey: KEY_REFERENCE_PITCH)
        tuner.retarget(
            stringCount: currentTuning.notes.count,
            selected: selectedStringIndex,
            hz: effectiveHz(selectedStringIndex)
        )
    }

    // MARK: - Session mode

    private static let sessionStepMs = 100
    /// How far into a string's time the session waits until it is in tune.
    private static let sessionInTuneFromMs = 2500

    /// Goes through every string. With the microphone check on, a string is left only once it is in tune.
    func startSessionMode() {
        guard !sessionModeActive else { return }
        sessionModeActive = true
        sessionTask = Task { [weak self] in
            for index in self?.currentTuning.notes.indices ?? 0 ..< 0 {
                guard let self else { return }
                self.tuner.select(index, hz: self.effectiveHz(index))
                var waited = 0
                while waited < SECONDS_PER_STRING * 1000 {
                    try? await Task.sleep(for: .milliseconds(Self.sessionStepMs))
                    if Task.isCancelled { return }
                    let mic = self.tuner.state
                    let holding = mic.listening && mic.phase != .inTune
                    waited = holding ? Self.sessionInTuneFromMs : waited + Self.sessionStepMs
                }
            }
            guard let self else { return }
            // Leave the last "in tune" on screen instead of clearing it.
            if self.tuner.state.listening { self.sessionModeActive = false } else { self.exitSessionMode() }
        }
    }

    func exitSessionMode() {
        sessionModeActive = false
        sessionTask?.cancel()
        sessionTask = nil
        tuner.deselect()
    }

    // MARK: - Autoplay (deep link / widget)

    func onAutoplay(stringIndex: Int) {
        guard currentTuning.notes.indices.contains(stringIndex) else { return }
        selectString(stringIndex)
    }

    // MARK: - Share

    func shareText() -> String {
        "Banjen Tuning: \(encodeTuning(currentTuning))"
    }

    // MARK: - Volume

    private func updateVolumeLow() {
        let volume = AVAudioSession.sharedInstance().outputVolume
        isVolumeLow = volume < 0.1
    }

    // MARK: - Lifecycle

    func onBackground() {
        if sessionModeActive { exitSessionMode() }
        tuner.pause()
    }

    func onForeground() { tuner.resume() }

    func release() {
        routeTask?.cancel()
        tuner.release()
    }
}

// MARK: - Safe subscript helper

extension Array {
    subscript(safe index: Int) -> Element? {
        indices.contains(index) ? self[index] : nil
    }
}
