import Foundation

public enum MicCheckPhase: Sendable, Equatable {
    case off, denied, idle
    /// Speaker only: Banjen's tone is sounding, so the microphone is ignored.
    case tone
    case waiting, noisy
    case flat, closeFlat, hold, closeSharp, sharp
    case inTune
}

/// Decides what the microphone check shows. All times are milliseconds from one monotonic clock.
/// Mirrors MicCheck.kt.
public struct MicCheck: Sendable {
    public static let holdMs = 500.0
    public static let toneMs = 2500.0
    public static let listenMs = 5000.0
    static let inTuneCents = 10.0
    static let closeCents = 25.0
    static let exitCents = 14.0
    static let exitMs = 400.0
    /// The tone's fade-out plus the room's echo.
    static let toneTailMs = 300.0
    static let silenceMs = 600.0
    static let noisyMs = 1500.0
    static let noiseLevel = 0.02
    /// Quieter than any plucked string; the detector finds "pitches" in a silent microphone's hum.
    static let quietLevel = 0.003
    /// Half an octave: farther than this is an overtone or another sound, not the string being tuned.
    static let farthestCents = 600.0
    /// The phone's own haptic is audible to the microphone.
    static let hapticMs = 400.0
    /// Farther than this from a string that is already in tune, the player has moved to another string.
    static let otherStringCents = 200.0
    /// Farthest offset drawn; the line stops at the edge of its column.
    public static let maxDrawnCents = 60.0

    public private(set) var enabled = false
    public private(set) var denied = false
    public private(set) var selected = -1
    public private(set) var phase = MicCheckPhase.off
    public private(set) var done: Set<Int> = []
    public private(set) var confirmed = false
    /// Smoothed distance from the target; negative is flat.
    public private(set) var cents = 0.0
    /// Last clear pitch, 0 when nothing is heard.
    public private(set) var hz = 0.0
    public private(set) var targetHz = 0.0
    public private(set) var headphones = true
    public private(set) var stringCount: Int
    /// Whether Banjen's reference tone should be sounding now.
    public private(set) var wantsTone = false

    /// Milliseconds since the confirmation, -1 when not in tune.
    public private(set) var moment = -1.0
    /// 0...1, how visible the player's line is.
    public private(set) var yours = 0.0
    /// 0...1, how far the two lines have gone still and drawn together.
    public private(set) var gather = 0.0
    /// Beats counted so far; its fraction is the pulse's phase.
    public private(set) var beat = 0.0

    public var allDone: Bool { stringCount > 0 && done.count == stringCount }

    private var recent: [Double] = []
    private var raw = 0.0
    private var hasCents = false
    private var lastHeard = -Double.infinity
    private var loudSince: Double?
    private var holdSince: Double?
    private var offSince: Double?
    private var confirmedAt = 0.0
    private var cycleStart = 0.0
    private var lastTick: Double?

    public init(stringCount: Int) { self.stringCount = stringCount }

    public mutating func turnOn(now: Double) {
        enabled = true
        denied = false
        restart(now: now)
    }

    public mutating func turnOff() {
        enabled = false
        denied = false
        done = []
        forgetPitch()
        confirmed = false
        phase = .off
        moment = -1
        yours = 0
        gather = 0
        wantsTone = false
        lastTick = nil
    }

    public mutating func deny() {
        denied = true
        done = []
        confirmed = false
        forgetPitch()
    }

    public mutating func select(_ index: Int, targetHz: Double, now: Double) {
        selected = index
        self.targetHz = targetHz
        restart(now: now)
    }

    /// A new reference pitch or tuning moves every target, so earlier results no longer hold.
    public mutating func retarget(stringCount: Int, selected: Int, targetHz: Double, now: Double) {
        self.stringCount = stringCount
        done = []
        select(selected, targetHz: targetHz, now: now)
    }

    public mutating func setHeadphones(_ on: Bool, now: Double) {
        guard on != headphones else { return }
        headphones = on
        restart(now: now)
    }

    /// One microphone reading. `hz` <= 0 means no clear note; `level` is the RMS, 0...1.
    public mutating func hear(hz detected: Double, level: Double, now: Double) {
        guard enabled, !denied, selected >= 0, targetHz > 0, !isMuted(now: now) else { return }
        if confirmed && now - confirmedAt < Self.hapticMs { return }
        let distance = detected > 0 ? 1200 * log2(detected / targetHz) : .infinity
        if level < Self.quietLevel || abs(distance) > Self.farthestCents {
            loudSince = level > Self.noiseLevel ? (loudSince ?? now) : nil
            return
        }
        if confirmed && abs(distance) > Self.otherStringCents { return }
        loudSince = nil
        if now - lastHeard > Self.silenceMs { recent = [] }
        lastHeard = now
        recent = recent.suffix(2) + [distance]
        raw = recent.sorted()[recent.count / 2]
        if !hasCents { cents = raw; hasCents = true }
        hz = detected
    }

    /// Advances to `now`. Returns true on the one tick that confirms a string.
    @discardableResult
    public mutating func tick(now: Double, reducedMotion: Bool = false) -> Bool {
        guard enabled else { return false }
        let dt = min(64, max(0, now - (lastTick ?? now)))
        lastTick = now

        let sounding = hasCents && now - lastHeard < Self.silenceMs
        if sounding {
            cents += (raw - cents) * (1 - exp(-dt / 90))
        } else if hasCents {
            forgetPitch()
        }

        var justConfirmed = false
        if denied || selected < 0 {
            holdSince = nil
        } else if confirmed {
            if sounding && abs(cents) > Self.exitCents {
                offSince = offSince ?? now
                if now - offSince! >= Self.exitMs {
                    confirmed = false
                    done.remove(selected)
                    offSince = nil
                }
            } else {
                offSince = nil
            }
        } else if sounding {
            if abs(cents) <= Self.inTuneCents {
                holdSince = holdSince ?? now
                if now - holdSince! >= Self.holdMs {
                    confirmed = true
                    confirmedAt = now
                    holdSince = nil
                    done.insert(selected)
                    justConfirmed = true
                }
            } else {
                holdSince = nil
                done.remove(selected)
            }
        } else {
            holdSince = nil
        }

        // On speaker, never talk over a string that is nearly there or just confirmed.
        if confirmed || (sounding && abs(cents) <= Self.closeCents) {
            cycleStart = now - Self.toneMs - Self.toneTailMs
        }
        wantsTone = selected >= 0 && (denied || headphones || cyclePosition(now) < Self.toneMs)
        phase = currentPhase(now: now, sounding: sounding)
        advanceVisuals(now: now, dt: dt, sounding: sounding, reducedMotion: reducedMotion)
        return justConfirmed
    }

    private func currentPhase(now: Double, sounding: Bool) -> MicCheckPhase {
        if denied { return .denied }
        if selected < 0 { return .idle }
        if confirmed { return .inTune }
        if isMuted(now: now) { return .tone }
        guard sounding else {
            if let loudSince, now - loudSince >= Self.noisyMs { return .noisy }
            return .waiting
        }
        let distance = abs(cents)
        if distance <= Self.inTuneCents { return .hold }
        if distance <= Self.closeCents { return cents < 0 ? .closeFlat : .closeSharp }
        return cents < 0 ? .flat : .sharp
    }

    private mutating func advanceVisuals(now: Double, dt: Double, sounding: Bool, reducedMotion: Bool) {
        func ease(_ from: Double, _ to: Double, _ ms: Double) -> Double {
            reducedMotion ? to : from + (to - from) * (1 - exp(-dt / ms))
        }
        moment = !confirmed ? -1 : reducedMotion ? MatchMoment.restMs : now - confirmedAt
        yours = ease(yours, sounding ? 1 : 0, 110)
        gather = ease(gather, phase == .hold ? 1 : 0, phase == .hold ? 150 : 110)
        if sounding { beat += MatchMoment.beatHz(targetHz: targetHz, cents: cents) * dt / 1000 }
    }

    private func cyclePosition(_ now: Double) -> Double {
        (now - cycleStart).truncatingRemainder(dividingBy: Self.toneMs + Self.listenMs)
    }

    private func isMuted(now: Double) -> Bool {
        !headphones && !confirmed && cyclePosition(now) < Self.toneMs + Self.toneTailMs
    }

    private mutating func restart(now: Double) {
        cycleStart = now
        confirmed = false
        holdSince = nil
        offSince = nil
        loudSince = nil
        yours = 0
        gather = 0
        moment = -1
        forgetPitch()
    }

    private mutating func forgetPitch() {
        recent = []
        hasCents = false
        lastHeard = -.infinity
        hz = 0
    }
}
