import BanjenCore
import QuartzCore
import UIKit

/// What the screen shows about the microphone check. Changes only when something visible changes.
struct MicCheckState: Equatable {
    var phase = MicCheckPhase.off
    var selected = -1
    var done: Set<Int> = []
    var allDone = false
    var headphones = true
    var hz = 0.0
    var targetHz = 0.0

    var enabled: Bool { phase != .off }
    var denied: Bool { phase == .denied }
    var listening: Bool { enabled && !denied }
}

/// Owns the selected string: its reference tone and, when turned on, the microphone check.
/// Mirrors Android's TunerController.
@Observable
@MainActor
final class TunerController {
    private static let hzRefreshMs = 250.0

    private(set) var state = MicCheckState()

    /// Read by the canvas, which redraws on its own clock.
    @ObservationIgnored private(set) var check = MicCheck(stringCount: 0)

    @ObservationIgnored private let tone = ToneGenerator()
    @ObservationIgnored private lazy var capture = PitchCaptureEngine { [weak self] hz, level in
        guard let self else { return }
        self.check.hear(hz: hz, level: level, now: self.now)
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
    func retarget(stringCount: Int, selected: Int, hz: Float) {
        check.retarget(stringCount: stringCount, selected: selected, targetHz: Double(hz), now: now)
        select(selected, hz: hz)
    }

    /// Call only once the microphone permission is granted.
    func turnOnMic() {
        AudioRoute.setRecording(true)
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
        AudioRoute.setRecording(false)
        soundingHz = 0
        check.turnOn(now: now)
        check.deny()
        startTicking()
        refresh()
    }

    func turnOffMic() {
        capture.stop()
        AudioRoute.setRecording(false)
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
        if check.tick(now: now, reducedMotion: UIAccessibility.isReduceMotionEnabled) {
            haptic.notificationOccurred(.success)
        }
        syncTone()
        publish()
    }

    private func refresh() {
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
        let refreshHz = now - hzShownAt >= Self.hzRefreshMs
        if refreshHz { hzShownAt = now }
        let next = MicCheckState(
            phase: check.phase,
            selected: check.selected,
            done: check.done,
            allDone: check.allDone,
            headphones: check.headphones,
            hz: refreshHz ? check.hz : state.hz,
            targetHz: check.targetHz
        )
        if next != state { state = next }
    }
}
