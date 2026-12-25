import BanjenCore
import QuartzCore
import UIKit

/// Owns the selected string: its reference tone and, when turned on, the microphone check.
/// Mirrors Android's TunerController.
@Observable
@MainActor
final class TunerController {
    private static let hzRefreshMs = 100.0

    private(set) var state = MicCheckState()

    /// Read by the canvas, which redraws on its own clock.
    @ObservationIgnored private(set) var check = MicCheck()

    @ObservationIgnored private let tone = ToneGenerator()
    @ObservationIgnored private lazy var capture = PitchCaptureEngine { [weak self] in
        // Starting to record stops a tone that was already sounding.
        self?.soundingHz = 0
    }
    @ObservationIgnored private let haptic = UINotificationFeedbackGenerator()
    @ObservationIgnored private var link: CADisplayLink?
    @ObservationIgnored private var targetHz: Float = 0
    @ObservationIgnored private var soundingHz: Float = 0
    @ObservationIgnored private var hzShownAt = 0.0
    @ObservationIgnored private var paused = false

    /// Runs after every frame while the check is on, with the time in milliseconds.
    @ObservationIgnored var onTick: (Double) -> Void = { _ in }

    /// The one clock of the check, in milliseconds.
    var now: Double { CACurrentMediaTime() * 1000 }

    func select(_ index: Int, hz: Float) {
        targetHz = hz
        check.select(index, targetHz: Double(hz), now: now)
        soundingHz = 0
        if index < 0 { tone.stop() }
        refresh()
    }

    func deselect() { select(-1, hz: 0) }

    /// The tuning or the reference pitch changed.
    func retarget(targetsHz: [Float], selected: Int) {
        check.retarget(targets: targetsHz.map(Double.init), selected: selected, now: now)
        capture.highestHz = check.highestHz
        select(selected, hz: targetsHz[safe: selected] ?? 0)
    }

    /// Call only once the microphone permission is granted.
    func turnOnMic() {
        paused = false
        // What the phone said before is over; the next frame brings its word of now.
        check.setMicOff(false)
        ErrorReporter.attempt("audio session") { try AudioRoute.setRecording(true) }
        check.setHeadphones(AudioRoute.headphonesConnected, now: now)
        check.turnOn(now: now)
        // Changing the session's category stops a tone that was already sounding.
        soundingHz = 0
        capture.start()
        haptic.prepare()
        startTicking()
        refresh()
    }

    func turnOffMic() {
        capture.stop()
        ErrorReporter.attempt("audio session") { try AudioRoute.setRecording(false) }
        soundingHz = 0
        check.turnOff()
        stopTicking()
        refresh()
    }

    /// A call or another app took the sound away.
    func wasInterrupted() { capture.wasInterrupted() }

    func routeChanged() {
        check.setHeadphones(AudioRoute.headphonesConnected, now: now)
        refresh()
    }

    /// The phone stops the tone for a call, and when headphones or a speaker come or go. A string that shows as
    /// playing gets its tone back.
    func soundMayBeBack() {
        guard !paused, !tone.isRunning else { return }
        soundingHz = 0
        refresh()
    }

    /// The phone's audio started over: nothing that was made before works any more.
    func audioWasReset() {
        ErrorReporter.attempt("audio session") { try AudioRoute.setRecording(check.enabled) }
        tone.rebuild()
        soundingHz = 0
        if !paused { refresh() }
    }

    /// The app left the screen: release the microphone and stop the tone, but remember the choice.
    func pause() {
        paused = true
        capture.stop()
        stopTicking()
        check.select(-1, targetHz: 0, now: now)
        soundingHz = 0
        tone.stop()
        publish()
    }

    /// The app is back. Call only once a permission that was taken away meanwhile has turned the check off.
    func resume() {
        let wasPaused = paused
        paused = false
        if wasPaused && check.enabled { turnOnMic() } else { soundMayBeBack() }
    }

    func release() {
        capture.stop()
        stopTicking()
        tone.release()
    }

    private func startTicking() {
        guard link == nil else { return }
        let link = CADisplayLink(target: self, selector: #selector(onFrame))
        link.add(to: .main, forMode: .common)
        self.link = link
    }

    private func stopTicking() {
        link?.invalidate()
        link = nil
    }

    @objc private func onFrame() {
        followTone()
        check.setMicOff(capture.isTaken)
        let time = now
        for reading in capture.take() { check.hear(reading.sound, at: reading.at, now: time) }
        if check.tick(now: now, reducedMotion: UIAccessibility.isReduceMotionEnabled) {
            haptic.notificationOccurred(.success)
        }
        syncTone()
        publish()
        onTick(now)
    }

    private func followTone() { check.setToneSounding(soundingHz > 0 || tone.isAudible, now: now) }

    private func refresh() {
        followTone()
        check.tick(now: now)
        syncTone()
        publish()
    }

    private func syncTone() {
        let wanted = check.enabled ? check.wantsTone : check.selected >= 0
        let hz = wanted ? targetHz : 0
        guard hz != soundingHz else { return }
        soundingHz = hz
        if hz > 0 { tone.play(hz) } else { tone.stop() }
    }

    private func publish() {
        // A call that has the microphone is no fault.
        if check.phase == .unavailable && state.phase != .unavailable && !capture.isTaken {
            ErrorReporter.report(MicError.noSound, during: "microphone")
        }
        // A number for a string that went quiet disappears at once.
        // And a new note, or other words, bring theirs at once.
        let refreshHz =
            check.hz <= 0 || state.hz <= 0 || check.phase != state.phase || now - hzShownAt >= Self.hzRefreshMs
        if refreshHz { hzShownAt = now }
        let next = MicCheckState(check, hz: refreshHz ? check.hz : state.hz)
        if next != state { state = next }
    }
}
