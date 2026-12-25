import Foundation
@testable import BanjenCore

/// A `MicCheck` on a stage: time runs at 60 fps, and a reading arrives as often as from a real microphone.
/// The readings are what `PitchDetector` makes of a string: the first one after the pluck is only half filled
/// by it, then the pitch is clear while the level fades. Mirrors StagedMic in Pluck.kt.
final class StagedMic {
    static let d3 = 146.83
    static let g3 = 196.0
    static let b3 = 246.94
    static let d4 = 293.66
    static let tickMs = 16.0
    static let readingMs = 1024 * 1000.0 / 44100

    /// The level of a quiet room, and of a string plucked in it.
    static let room = 0.001
    static let loud = 0.1

    /// The phases that tell the player to turn a peg.
    static let words: Set<MicCheckPhase> = [.flat, .closeFlat, .closeSharp, .sharp]
    static let answers = words.union([.hold, .inTune])

    static func string(_ hz: Double, _ level: Double) -> Sound { Sound(hz: hz, level: level, pitches: [clear(hz)]) }

    /// One string alone as the detector reports it.
    static func clear(
        _ hz: Double, depth: Double = 0.004, own: Double = 0.5, sharpness: Double = 4, soft: Double = 0.0005
    ) -> Pitch {
        Pitch(hz: hz, depth: depth, own: own, sharpness: sharpness, soft: soft)
    }

    let targets: [Double]
    var check = MicCheck()
    private(set) var now = 0.0

    /// Everything the screen has shown since `forget`.
    private(set) var phases: Set<MicCheckPhase> = []
    private(set) var hints: Set<MicHint> = []

    /// A tone that sounds although the check no longer wants it: it fades out, or another app plays it.
    var toneSounds = false
    var onTick: () -> Void = {}

    /// The string that rings: how loud it is now, how fast it fades and where it is.
    private(set) var level = 0.0
    private var fade = 0.0
    private var hz = 0.0
    private var nextReading = StagedMic.readingMs

    init(targets: [Double] = [d3, g3, b3, d4], string: Int = 1, headphones: Bool = true) {
        self.targets = targets
        check.retarget(targets: targets, selected: -1, now: now)
        check.setHeadphones(headphones, now: now)
        check.turnOn(now: now)
        tap(string)
        room(150)
        forget()
    }

    /// Whether the screen said anything about the string.
    var answered: Bool { !phases.isDisjoint(with: Self.answers) }

    /// Selects a string; -1 selects none.
    func tap(_ string: Int) { check.select(string, targetHz: string >= 0 ? targets[string] : 0, now: now) }

    func forget() {
        phases = []
        hints = []
    }

    /// Runs for `ms`; `sound` is what the microphone hears so long after the start. Returns the confirmations.
    @discardableResult
    func play(_ ms: Double, _ sound: (Double) -> Sound?) -> Int {
        let start = now
        var confirmations = 0
        while now < start + ms {
            now += Self.tickMs
            check.setToneSounding(check.wantsTone || toneSounds, now: now)
            while nextReading <= now {
                if let sound = sound(max(0, nextReading - start)) { check.hear(sound, at: nextReading, now: now) }
                nextReading += Self.readingMs
            }
            if check.tick(now: now) { confirmations += 1 }
            phases.insert(check.phase)
            hints.insert(check.hint)
            onTick()
        }
        return confirmations
    }

    @discardableResult
    func room(_ ms: Double) -> Int { play(ms) { _ in Sound(hz: 0, level: Self.room) } }

    /// Time passes, but the microphone delivers nothing.
    @discardableResult
    func nothing(_ ms: Double) -> Int { play(ms) { _ in nil } }

    /// Plucks a string `cents` from its note and lets it ring for `ms`.
    @discardableResult
    func pluck(
        _ ms: Double, cents: Double = 0, string: Int = 1, level: Double = loud, fadePerSecond: Double = 2
    ) -> Int {
        pluck(hz: targets[string] * pow(2, cents / 1200), ms, level: level, fadePerSecond: fadePerSecond)
    }

    @discardableResult
    func pluck(hz: Double, _ ms: Double, level: Double = loud, fadePerSecond: Double = 2) -> Int {
        self.hz = hz
        fade = fadePerSecond
        self.level = level
        var first = true
        return play(ms) { t in
            self.level = level * exp(-t * fade / 1000)
            defer { first = false }
            return first ? Sound(hz: 0, level: level / 2) : Self.string(hz, self.level)
        }
    }

    /// The plucked string rings on for `ms` while its peg is turned by `by` cents.
    @discardableResult
    func ring(_ ms: Double, by: Double = 0) -> Int {
        let from = hz
        let loud = level
        return play(ms) { t in
            hz = from * pow(2, by * min(1, t / ms) / 1200)
            level = loud * exp(-t * fade / 1000)
            return Self.string(hz, level)
        }
    }
}
