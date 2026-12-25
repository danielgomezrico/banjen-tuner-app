import SwiftUI
import AVFoundation
import BanjenCore
import UIKit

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
    private(set) var micAccess: MicAccess
    /// The line about the check being off is on screen.
    private(set) var micJustTurnedOff = false
    /// What a screen reader says about the check, and the string it is about.
    private(set) var micSaid = MicMessage.nothing
    private(set) var micSaidString = -1
    private(set) var sessionWait = MicSessionWait()

    // MARK: - Computed
    var currentInstrument: Instrument { ALL_INSTRUMENTS[instrumentIndex] }
    var currentTuning: Tuning { currentInstrument.tunings[tuningIndex] }
    var micMessage: MicMessage { MicMessage(tuner.state, heardNothing: sessionWait.heardNothing) }

    /// What VoiceOver finds above the strip: what was said last, or else what the screen says now.
    var micAdviceText: String {
        micSaid == .nothing ? micSaidText(micMessage, note: noteName(tuner.state.active)) : micSaidText(micSaid, note: noteName(micSaidString))
    }

    private func noteName(_ index: Int) -> String? { currentTuning.notes[safe: index]?.name }

    // MARK: - Dependencies
    let tuner = TunerController()
    private var routeTask: Task<Void, Never>?
    private var interruptionTask: Task<Void, Never>?
    private var engineTask: Task<Void, Never>?
    private var resetTask: Task<Void, Never>?
    private var micOffTask: Task<Void, Never>?
    private var sessionTask: Task<Void, Never>?
    private let prefs: UserDefaults
    @ObservationIgnored private var micSpeech = MicSpeech()
    @ObservationIgnored private var screenAwake = MicScreenAwake()
    /// The player asked for the session's next string.
    private var sessionSkips = false
    private var asksForMicAfterSettings = false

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

        self.micAccess = MicAccess(
            choice: prefs.bool(forKey: Self.micCheckKey) ? .on : prefs.bool(forKey: Self.micWantedKey) ? .wanted : .off
        )

        tuner.retarget(targetsHz: targetsHz, selected: -1)
        tuner.onTick = { [weak self] now in self?.followMic(now: now) }
        onMicEvent(.opened(AudioRoute.micPermission))
        routeTask = Task { [weak self] in
            for await _ in NotificationCenter.default.notifications(named: AVAudioSession.routeChangeNotification).map({ _ in () }) {
                self?.tuner.routeChanged()
            }
        }
        interruptionTask = Task { [weak self] in
            let types = NotificationCenter.default.notifications(named: AVAudioSession.interruptionNotification)
                .compactMap { $0.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt }
            for await type in types {
                if type == AVAudioSession.InterruptionType.began.rawValue {
                    self?.tuner.wasInterrupted()
                } else {
                    self?.tuner.soundMayBeBack()
                }
            }
        }
        engineTask = Task { [weak self] in
            for await _ in NotificationCenter.default.notifications(named: .AVAudioEngineConfigurationChange).map({ _ in () }) {
                self?.tuner.soundMayBeBack()
            }
        }
        resetTask = Task { [weak self] in
            for await _ in NotificationCenter.default.notifications(named: AVAudioSession.mediaServicesWereResetNotification)
                .map({ _ in () }) {
                self?.tuner.audioWasReset()
            }
        }
    }

    private func effectiveHz(_ index: Int) -> Float {
        guard let note = currentTuning.notes[safe: index] else { return 0 }
        return note.frequency * calculatePitchRatio(referencePitch)
    }

    private var targetsHz: [Float] { currentTuning.notes.indices.map(effectiveHz) }

    // MARK: - Microphone check

    private static let micCheckKey = "mic_check"
    private static let micWantedKey = "mic_check_wanted"
    private static let micOffNoticeMs = 6000

    /// Everything on the way to the microphone and back goes through here, so `micStep` decides all of it.
    func onMicEvent(_ event: MicEvent) {
        let step = micStep(micAccess, event)
        if step.access.choice != micAccess.choice {
            prefs.set(step.access.choice == .on, forKey: Self.micCheckKey)
            prefs.set(step.access.choice == .wanted, forKey: Self.micWantedKey)
        }
        micAccess = step.access
        for effect in step.effects { perform(effect) }
    }

    private func perform(_ effect: MicEffect) {
        switch effect {
        case .ask:
            Task { onMicEvent(.answered(granted: await AudioRoute.askForMic())) }
        case .openSettings:
            guard let page = URL(string: UIApplication.openSettingsURLString) else { return }
            UIApplication.shared.open(page)
        case .listen:
            micOffTask?.cancel()
            micJustTurnedOff = false
            screenAwake.used(now: tuner.now)
            tuner.turnOnMic()
        case .stop:
            tuner.turnOffMic()
            micSpeech = MicSpeech()
            micSaid = .nothing
            keepScreenOn(false)
        case .sayOff:
            sayMicOff()
        }
    }

    func askForMicCheck() { onMicEvent(.tapped(AudioRoute.micPermission)) }

    /// Asked for in the settings sheet: the next sheet can only come once that one is gone.
    func askForMicCheckAfterSettings() { asksForMicAfterSettings = true }

    func settingsClosed() {
        guard asksForMicAfterSettings else { return }
        asksForMicAfterSettings = false
        askForMicCheck()
    }

    private func sayMicOff() {
        micJustTurnedOff = true
        sayAloud(String(localized: "mic_is_off"))
        micOffTask?.cancel()
        micOffTask = Task {
            do { try await Task.sleep(for: .milliseconds(Self.micOffNoticeMs)) } catch { return }
            micJustTurnedOff = false
        }
    }

    /// What goes along with the check on every frame: what is said aloud, and whether the screen may go dark.
    private func followMic(now: Double) {
        let mic = tuner.state
        micSpeech.update(micMessage, string: mic.active, now: now)
        if micSpeech.said != micSaid {
            micSaidString = mic.active
            micSaid = micSpeech.said
            if micSaid != .nothing { sayAloud(micSaidText(micSaid, note: noteName(micSaidString))) }
        }
        if mic.hz > 0 { screenAwake.used(now: now) }
        keepScreenOn(screenAwake.isOn(listening: mic.listening, now: now))
    }

    /// The player's hands are on the banjo, so the phone would go dark in the middle of a string.
    private func keepScreenOn(_ on: Bool) {
        if UIApplication.shared.isIdleTimerDisabled != on { UIApplication.shared.isIdleTimerDisabled = on }
    }

    /// A finger on the screen.
    func touched() { screenAwake.used(now: tuner.now) }

    // MARK: - String selection

    func selectString(_ index: Int) {
        guard !sessionModeActive else { return }
        touched()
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
        // The session goes over the strings of the old tuning.
        if sessionModeActive { exitSessionMode() }
        isVolumeLow = false
        instrumentIndex = index
        tuningIndex = 0
        tuner.retarget(targetsHz: targetsHz, selected: -1)
        prefs.set(index, forKey: KEY_INSTRUMENT_INDEX)
        prefs.set(0, forKey: KEY_TUNING_INDEX)
    }

    func selectTuning(_ index: Int) {
        if sessionModeActive { exitSessionMode() }
        isVolumeLow = false
        tuningIndex = index
        tuner.retarget(targetsHz: targetsHz, selected: -1)
        prefs.set(index, forKey: KEY_TUNING_INDEX)
    }

    // MARK: - Reference pitch

    func setReferencePitch(_ pitch: Int) {
        referencePitch = clampPitch(pitch)
        prefs.set(referencePitch, forKey: KEY_REFERENCE_PITCH)
        tuner.retarget(targetsHz: targetsHz, selected: selectedStringIndex)
    }

    // MARK: - Session mode

    private static let sessionStepMs = 100

    /// Goes through every string. With the microphone check on, a string is left only once it is in tune, or
    /// when the player asks for the next one.
    func startSessionMode() {
        guard !sessionModeActive else { return }
        touched()
        sessionModeActive = true
        sessionSkips = false
        sessionTask = Task { [weak self] in
            for index in self?.currentTuning.notes.indices ?? 0 ..< 0 {
                guard let self else { return }
                self.tuner.select(index, hz: self.effectiveHz(index))
                self.sessionWait = MicSessionWait()
                while !self.sessionWait.over && !self.sessionSkips {
                    try? await Task.sleep(for: .milliseconds(Self.sessionStepMs))
                    if Task.isCancelled { return }
                    let mic = self.tuner.state
                    self.sessionWait = self.sessionWait.after(
                        ms: Self.sessionStepMs, hearing: mic.hearing, inTune: mic.phase == .inTune, note: mic.hz > 0
                    )
                }
                self.sessionSkips = false
            }
            guard let self else { return }
            self.sessionWait = MicSessionWait()
            // Leave the last "in tune" on screen instead of clearing it. Anything else ends with the tone.
            if self.tuner.state.phase == .inTune { self.sessionModeActive = false } else { self.exitSessionMode() }
        }
    }

    var sessionOffersNext: Bool { sessionModeActive && sessionWait.offersNext }
    var sessionIsOnLastString: Bool { selectedStringIndex == currentTuning.notes.count - 1 }

    func nextSessionString() {
        touched()
        sessionSkips = true
    }

    func exitSessionMode() {
        touched()
        sessionModeActive = false
        sessionWait = MicSessionWait()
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
        keepScreenOn(false)
    }

    func onForeground() {
        touched()
        // The permission may have been given or taken away in the phone's settings meanwhile.
        onMicEvent(.returned(AudioRoute.micPermission, listening: tuner.state.listening))
        tuner.resume()
    }

    func release() {
        routeTask?.cancel()
        interruptionTask?.cancel()
        engineTask?.cancel()
        resetTask?.cancel()
        keepScreenOn(false)
        tuner.release()
    }
}

// MARK: - Safe subscript helper

extension Array {
    subscript(safe index: Int) -> Element? {
        indices.contains(index) ? self[index] : nil
    }
}
