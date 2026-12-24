import BanjenCore
import QuartzCore
import UIKit

/// What the screen shows about the microphone check. Changes only when something visible changes.
struct MicCheckState: Equatable {
    var phase = MicCheckPhase.off
    var selected = -1
    var active = -1
    var sure = true
    var done: Set<Int> = []
    var allDone = false
    var headphones = true
    var hz = 0.0
    var targetHz = 0.0

    var enabled: Bool { phase != .off }
    var denied: Bool { phase == .denied }
    var listening: Bool { enabled && !denied }
    /// Whether a verdict can still come.
    var hearing: Bool { listening && phase != .unavailable }
}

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

    private var now: Double { CACurrentMediaTime() * 1000 }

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
        select(selected, hz: targetsHz[safe: selected] ?? 0)
    }

    /// Call only once the microphone permission is granted.
    func turnOnMic() {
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

    func denyMic() {
        capture.stop()
        ErrorReporter.attempt("audio session") { try AudioRoute.setRecording(false) }
        soundingHz = 0
        check.turnOn(now: now)
        check.deny()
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

    func routeChanged() {
        check.setHeadphones(AudioRoute.headphonesConnected, now: now)
        refresh()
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

    /// The permission may have been given or taken away in the phone's settings meanwhile.
    func resume() {
        let wasPaused = paused
        paused = false
        guard check.enabled, wasPaused || check.denied == AudioRoute.micGranted else { return }
        if AudioRoute.micGranted { turnOnMic() } else { denyMic() }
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
        if let reading = capture.take() { check.hear(reading.sound, at: reading.at, now: now) }
        if check.tick(now: now, reducedMotion: UIAccessibility.isReduceMotionEnabled) {
            haptic.notificationOccurred(.success)
        }
        syncTone()
        publish()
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
        if check.phase == .unavailable && state.phase != .unavailable {
            ErrorReporter.report(MicError.noSound, during: "microphone")
        }
        // A number for a string that went quiet disappears at once.
        let refreshHz = check.hz <= 0 || now - hzShownAt >= Self.hzRefreshMs
        if refreshHz { hzShownAt = now }
        let next = MicCheckState(
            phase: check.phase,
            selected: check.selected,
            active: check.active,
            sure: check.sure,
            done: check.done,
            allDone: check.allDone,
            headphones: check.headphones,
            hz: refreshHz ? check.hz : state.hz,
            targetHz: check.targetHz
        )
        if next != state { state = next }
    }
}
