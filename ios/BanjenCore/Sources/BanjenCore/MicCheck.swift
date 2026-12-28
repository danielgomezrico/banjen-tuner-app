import Foundation

public enum MicCheckPhase: Sendable, Equatable {
    case off, denied
    /// Permission is given, but no sound arrives: another app or a call has the microphone, or it failed.
    case unavailable
    case idle
    /// Speaker only: Banjen's tone is sounding, so the microphone is ignored.
    case tone
    case waiting, noisy
    case flat, closeFlat, hold, closeSharp, sharp
    case inTune
}

/// Decides what the microphone check shows. All times are milliseconds from one monotonic clock.
/// Mirrors MicCheck.kt.
public struct MicCheck: MatchPose, Sendable {
    public static let holdMs = 500.0
    public static let toneMs = 2500.0
    public static let listenMs = 5000.0
    static let inTuneCents = 10.0
    static let closeCents = 25.0
    static let exitCents = 14.0
    static let exitMs = 400.0
    /// The room's echo after the tone, plus the length of one reading.
    public static let echoMs = 100.0
    /// Advice older than this is gone: the player is still turning the peg.
    public static let silenceMs = 250.0
    /// A reading that took longer than this to get here says nothing about the string now.
    public static let staleMs = 150.0
    static let medianMs = 120.0
    /// One reading alone may be a knock or the pick.
    static let minReadings = 2
    static let smoothingMs = 45.0
    /// Without any reading for this long, the microphone is not working.
    public static let deafMs = 1000.0
    /// The first reading takes longer: a microphone can need over a second to start.
    public static let startMs = 2500.0
    /// At least this far off and near the pitch of another string, it probably is that other string.
    static let wrongStringCents = 120.0
    static let samePitchCents = 75.0
    /// A plucked string fades; a sound that keeps its pitch and level for this long is a hum.
    static let humMs = 1500.0
    static let humSwing = 1.25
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
    /// With no string selected, this many alike readings in a row are a string; speech and knocks rarely are.
    static let steadyReadings = 4
    static let steadyCents = 35.0
    /// Turning a peg never moves the pitch this far between two readings; another string does.
    static let leapCents = 80.0
    /// Farther than this from the nearest string, it may be another string that is badly out of tune.
    static let sureCents = 100.0
    /// How long a string that was only heard, not selected, stays on screen.
    public static let followMs = 3000.0
    /// Farthest offset drawn; the line stops at the edge of its column.
    public static let maxDrawnCents = 60.0

    public private(set) var enabled = false
    public private(set) var denied = false
    public private(set) var selected = -1
    /// The string the readings are compared with: the selected one, or else the one being plucked; -1 when none.
    public var active: Int { selected >= 0 ? selected : followed }
    /// Whether `active` is certainly the string being plucked, so it is safe to say which way to turn its peg.
    public var sure: Bool { selected >= 0 || abs(cents) <= Self.sureCents }
    public private(set) var phase = MicCheckPhase.off
    public private(set) var done: Set<Int> = []
    public private(set) var confirmed = false
    /// Smoothed distance from the target; negative is flat.
    public private(set) var cents = 0.0
    /// Last clear pitch, 0 when nothing is heard.
    public private(set) var hz = 0.0
    public private(set) var targetHz = 0.0
    public private(set) var headphones = true
    public private(set) var targets: [Double] = []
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

    public var allDone: Bool { !targets.isEmpty && done.count == targets.count }

    private struct Heard {
        let cents: Double
        let at: Double
    }

    /// The current pitch, from 1 Hz, for as long as it sounds at the same level.
    private var steady: Heard?
    private var steadyLow = 0.0
    private var steadyHigh = 0.0
    private var followed = -1
    private var followedAt = 0.0
    /// Readings that don't belong to `followed`; their cents are from 1 Hz.
    private var strangers: [Heard] = []
    private var toneSounding = false
    private var quietUntil = 0.0
    private var recent: [Heard] = []
    private var raw = 0.0
    private var hasCents = false
    private var lastHeard = -Double.infinity
    private var lastReading = 0.0
    private var started = false
    private var deaf = false
    private var loudSince: Double?
    private var holdSince: Double?
    private var offSince: Double?
    private var confirmedAt = 0.0
    private var cycleStart = 0.0
    private var lastTick: Double?

    public init() {}

    public mutating func turnOn(now: Double) {
        enabled = true
        denied = false
        started = false
        deaf = false
        lastReading = now
        restart(now: now)
    }

    public mutating func turnOff() {
        enabled = false
        denied = false
        done = []
        forgetPitch()
        unfollow()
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
        unfollow()
    }

    public mutating func select(_ index: Int, targetHz: Double, now: Double) {
        selected = index
        self.targetHz = targetHz
        restart(now: now)
    }

    /// A new reference pitch or tuning moves every target, so earlier results no longer hold.
    public mutating func retarget(targets: [Double], selected: Int, now: Double) {
        self.targets = targets
        done = []
        select(selected, targetHz: targets.indices.contains(selected) ? targets[selected] : 0, now: now)
    }

    public mutating func setHeadphones(_ on: Bool, now: Double) {
        guard on != headphones else { return }
        headphones = on
        restart(now: now)
    }

    /// Whether Banjen's tone can really be heard now, its fade-out included; it ends later than `wantsTone`.
    public mutating func setToneSounding(_ on: Bool, now: Double) {
        if toneSounding && !on { quietUntil = now + Self.echoMs }
        toneSounding = on
    }

    /// One microphone reading, recorded `at` and processed `now`.
    public mutating func hear(_ sound: Sound, at: Double, now: Double) {
        guard enabled, !denied, at >= lastReading else { return }
        lastReading = at
        started = true
        if deaf && now - lastReading < Self.deafMs {
            deaf = false
            // The tone was sounding all along; on speaker, it is the microphone's turn.
            cycleStart = now - Self.toneMs
        }
        guard now - at <= Self.staleMs, !isMuted(now: at), !isMuted(now: now) else { return }
        if confirmed && at - confirmedAt < Self.hapticMs { return }
        if isHum(sound, at: at) {
            if selected < 0 && followed >= 0 { restart(now: now) } else if !confirmed { forgetPitch() }
            return
        }
        if selected < 0 && !follow(sound, at: at, now: now) { return }
        guard targetHz > 0 else { return }
        let distance = sound.hz > 0 ? 1200 * log2(sound.hz / targetHz) : .infinity
        if sound.level < Self.quietLevel || abs(distance) > Self.farthestCents {
            loudSince = sound.level > Self.noiseLevel ? (loudSince ?? at) : nil
            return
        }
        if confirmed && abs(distance) > Self.otherStringCents {
            forgetPitch()
            return
        }
        loudSince = nil
        lastHeard = at
        followedAt = at
        recent = recent.filter { at - $0.at < Self.medianMs } + [Heard(cents: distance, at: at)]
        guard hasCents || recent.count >= Self.minReadings else { return }
        // Never keep saying "tighten" to a string that just went sharp.
        let turnedSharp = distance > 0 && hasCents && (cents < -Self.inTuneCents || median() < -Self.inTuneCents)
        if turnedSharp { recent = recent.filter { $0.cents > 0 } }
        raw = median()
        // Gliding over from another string's pitch would give advice for the pitches between.
        if !hasCents || turnedSharp || abs(raw - cents) > Self.wrongStringCents { cents = raw; hasCents = true }
        hz = sound.hz
    }

    private mutating func isHum(_ sound: Sound, at: Double) -> Bool {
        if sound.hz <= 0 || sound.level < Self.quietLevel { return false }
        let pitch = 1200 * log2(sound.hz)
        let low = min(steadyLow, sound.level)
        let high = max(steadyHigh, sound.level)
        guard let since = steady, abs(pitch - since.cents) < Self.steadyCents, high <= low * Self.humSwing else {
            steady = Heard(cents: pitch, at: at)
            steadyLow = sound.level
            steadyHigh = sound.level
            return false
        }
        steadyLow = low
        steadyHigh = high
        return at - since.at >= Self.humMs
    }

    /// With no string selected, finds the one being plucked. Returns whether this reading belongs to it.
    private mutating func follow(_ sound: Sound, at: Double, now: Double) -> Bool {
        if sound.hz <= 0 || sound.level < Self.quietLevel { return followed >= 0 }
        if let last = recent.last, at - last.at < Self.silenceMs,
           abs(1200 * log2(sound.hz / targetHz) - last.cents) < Self.leapCents {
            strangers = []
            return true
        }
        let pitch = 1200 * log2(sound.hz)
        let alike = strangers.last.map { at - $0.at < Self.silenceMs && abs(pitch - $0.cents) < Self.steadyCents } ?? false
        strangers = (alike ? strangers : []) + [Heard(cents: pitch, at: at)]
        if strangers.count < Self.steadyReadings { return false }

        let distances = targets.map { abs(pitch - 1200 * log2($0)) }
        guard let nearest = distances.indices.min(by: { distances[$0] < distances[$1] }),
              distances[nearest] <= Self.farthestCents
        else { return false }
        if nearest == followed {
            strangers = []
            forgetPitch()
        } else {
            restart(now: now)
            followed = nearest
            targetHz = targets[nearest]
        }
        return true
    }

    private mutating func unfollow() {
        followed = -1
        strangers = []
        if selected < 0 { targetHz = 0 }
    }

    private func median() -> Double { recent.map(\.cents).sorted()[recent.count / 2] }

    /// Advances to `now`. Returns true on the one tick that confirms a string.
    @discardableResult
    public mutating func tick(now: Double, reducedMotion: Bool = false) -> Bool {
        guard enabled else { return false }
        let dt = min(64, max(0, now - (lastTick ?? now)))
        lastTick = now

        let sounding = hasCents && now - lastHeard < Self.silenceMs
        if sounding {
            cents += (raw - cents) * (1 - exp(-dt / Self.smoothingMs))
        } else if hasCents {
            forgetPitch()
        }

        if followed >= 0 && now - followedAt >= Self.followMs { restart(now: now) }

        var justConfirmed = false
        if denied || active < 0 {
            holdSince = nil
        } else if confirmed {
            if sounding && abs(cents) > Self.exitCents {
                offSince = offSince ?? now
                if now - offSince! >= Self.exitMs {
                    confirmed = false
                    done.remove(active)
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
                    done.insert(active)
                    justConfirmed = true
                }
            } else {
                holdSince = nil
                if sure { done.remove(active) }
            }
        } else {
            holdSince = nil
        }

        if now - lastReading >= (started ? Self.deafMs : Self.startMs) { deaf = true }

        // On speaker, never talk over a string that is sounding: its player is turning the peg right now.
        if confirmed || sounding {
            cycleStart = now - Self.toneMs - Self.echoMs
        }
        wantsTone = selected >= 0 && (denied || deaf || headphones || cyclePosition(now) < Self.toneMs)
        phase = currentPhase(now: now, sounding: sounding)
        advanceVisuals(now: now, dt: dt, sounding: sounding, reducedMotion: reducedMotion)
        return justConfirmed
    }

    private func currentPhase(now: Double, sounding: Bool) -> MicCheckPhase {
        if denied { return .denied }
        if confirmed { return .inTune }
        if deaf { return .unavailable }
        if active < 0 { return .idle }
        if isMuted(now: now) { return .tone }
        guard sounding else {
            if let loudSince, now - loudSince >= Self.noisyMs { return .noisy }
            return .waiting
        }
        if isOtherString { return .noisy }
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
        yours = ease(yours, sounding && phase != .noisy ? 1 : 0, 110)
        gather = ease(gather, phase == .hold ? 1 : 0, phase == .hold ? 150 : 110)
        if sounding { beat += MatchMoment.beatHz(targetHz: targetHz, cents: cents) * dt / 1000 }
    }

    /// Plucking a neighbour must not tell the player to turn the selected string's peg, maybe until it snaps.
    private var isOtherString: Bool {
        abs(cents) > Self.wrongStringCents && targets.indices.contains {
            $0 != active && abs(1200 * log2(targetHz / targets[$0]) + cents) < Self.samePitchCents
        }
    }

    private func cyclePosition(_ now: Double) -> Double {
        (now - cycleStart).truncatingRemainder(dividingBy: Self.toneMs + Self.listenMs)
    }

    /// On speaker the microphone would hear Banjen's own tone, so the two take turns.
    private func isMuted(now: Double) -> Bool {
        !headphones && (wantsTone || toneSounding || now < quietUntil)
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
        unfollow()
    }

    private mutating func forgetPitch() {
        recent = []
        hasCents = false
        lastHeard = -.infinity
        hz = 0
    }
}
