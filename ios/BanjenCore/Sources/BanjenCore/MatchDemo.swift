/// What the match drawing needs to know, whether it comes from the microphone or from `MatchDemo`.
public protocol MatchPose {
    var cents: Double { get }
    var moment: Double { get }
    var yours: Double { get }
    var gather: Double { get }
    var beat: Double { get }
    var wantsTone: Bool { get }
    var allDone: Bool { get }
}

/// A string being tuned, on a loop, as pure functions of time: too low, past it, back, joined.
/// Mirrors MatchDemo.kt.
public enum MatchDemo {
    public enum Cue: Sendable { case low, high, right, inTune }

    public struct Pose: MatchPose, Sendable {
        public var cents = 0.0
        public var moment = -1.0
        public var yours = 0.0
        public var gather = 0.0
        public var beat = 0.0
        public var wantsTone = false
        public let allDone = false
    }

    public static let loopMs = 7800.0

    /// Banjen's string sounding with nobody else's beside it.
    public static let alone = Pose(wantsTone: true)
    /// The two strings apart, for people who turned animations off.
    public static let still = Pose(cents: flatCents, yours: 1)

    private static let flatCents = -42.0
    private static let sharpCents = 26.0
    private static let targetHz = 196.0
    private static let riseAt = 1000.0
    private static let risenAt = 2600.0
    private static let returnAt = 3300.0
    private static let returnedAt = 4500.0
    private static let joinedAt = 4900.0
    private static let fadeMs = 350.0
    private static let beatStepMs = 10.0

    private static let beats: [Double] = stride(from: 0, through: returnedAt, by: beatStepMs).reduce(into: [0]) { sums, ms in
        sums.append(sums[sums.count - 1] + MatchMoment.beatHz(targetHz: targetHz, cents: cents(ms)) * beatStepMs / 1000)
    }

    public static func pose(ms: Double) -> Pose {
        Pose(
            cents: cents(ms),
            moment: ms < joinedAt ? -1 : ms - joinedAt,
            yours: clamp01((ms - fadeMs) / 400),
            gather: smooth((ms - returnedAt) / (joinedAt - returnedAt)),
            beat: beats[min(beats.count - 1, max(0, Int(ms / beatStepMs)))],
            wantsTone: true
        )
    }

    public static func cue(ms: Double) -> Cue {
        if ms >= joinedAt { return .inTune }
        if ms < risenAt, cents(ms) < 0 { return .low }
        return ms < returnAt || abs(cents(ms)) > 8 ? .high : .right
    }

    /// Hides the jump from the joined string back to two.
    public static func alpha(ms: Double) -> Double { clamp01(min(ms, loopMs - ms) / fadeMs) }

    private static func cents(_ ms: Double) -> Double {
        flatCents + (sharpCents - flatCents) * smooth((ms - riseAt) / (risenAt - riseAt))
            - sharpCents * smooth((ms - returnAt) / (returnedAt - returnAt))
    }

    private static func clamp01(_ v: Double) -> Double { min(1, max(0, v)) }

    private static func smooth(_ p: Double) -> Double {
        let p = clamp01(p)
        return p * p * (3 - 2 * p)
    }
}
