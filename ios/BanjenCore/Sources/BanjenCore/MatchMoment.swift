import Foundation

/// The animation that plays when a string is confirmed in tune, as pure functions of time.
/// `ms` = milliseconds since the confirmation. Mirrors MatchMoment.kt.
public enum MatchMoment {
    public static let restMs = 1800.0
    public static let stringWidth = 26.0

    private static let zipMs = 240.0
    private static let beatMaxHz = 4.0
    private static let leaveMs = 60.0
    private static let perStringMs = 130.0
    private static let echoCount = 3
    private static let echoGapMs = 110.0

    public struct Echo: Equatable, Sendable {
        /// Distance travelled, in strings.
        public let distance: Double
        public let alpha: Double
    }

    /// Two close pitches beat |f1 - f2| times a second: the pulse the ear hears slow down and stop.
    /// Capped so the drawing never pulses fast.
    public static func beatHz(targetHz: Double, cents: Double) -> Double {
        min(beatMaxHz, abs(targetHz * (pow(2, cents / 1200) - 1)))
    }

    /// Width of the joined string. `y`: 0 at the label, 1 at the string's far end.
    public static func width(ms: Double, y: Double) -> Double {
        let passed = ms - zipMs * (1 - (1 - clamp01(y)).squareRoot())
        return stringWidth * max(0, spring(passed, period: 420, decay: 130))
    }

    /// Sideways swing of a string `distance` strings away from the matched one (0).
    public static func swing(ms: Double, distance: Int, allDone: Bool) -> Double {
        let t = ms - arrival(distance)
        if t <= 0 || ms >= restMs { return 0 }
        let size = distance == 0 ? 13.0 : allDone ? 12.0 : max(3, 11 - 2 * Double(distance))
        return size * min(1, t / 50) * exp(-t / 380) * sin(2 * .pi * t / 260) * clamp01((restMs - ms) / 300)
    }

    /// How far a dimmed neighbour lights up, 0...1. When every string is done they stay lit.
    public static func wake(ms: Double, distance: Int, allDone: Bool) -> Double {
        let t = ms - arrival(distance)
        if t <= 0 { return 0 }
        return clamp01(t / 120) * (allDone ? 1 : 1 - easeOut((t - 350) / 900))
    }

    /// Rings that leave the string and reach each neighbour just as it starts to swing.
    public static func echoes(ms: Double) -> [Echo] {
        (0 ..< echoCount).map { k in
            let x = (ms - leaveMs - Double(k) * echoGapMs) / perStringMs
            let alpha = x <= 0 ? 0 : clamp01(x * 3) * clamp01(1 - x / 3.6) * (0.75 - 0.2 * Double(k))
            return Echo(distance: x, alpha: alpha)
        }
    }

    public static func glowReach(ms: Double) -> Double { easeOut(ms / 650) }
    public static func glowAlpha(ms: Double) -> Double {
        0.55 * easeOut(ms / 260) - 0.33 * easeOut((ms - 500) / 1100)
    }

    public static func wordScale(ms: Double) -> Double { 0.55 + 0.45 * spring(ms - 110, period: 460, decay: 120) }
    public static func wordAlpha(ms: Double) -> Double { clamp01((ms - 110) / 90) }
    public static func check(ms: Double) -> Double { easeOut((ms - 420) / 260) }

    private static func arrival(_ distance: Int) -> Double { leaveMs + perStringMs * Double(distance) }
    private static func clamp01(_ v: Double) -> Double { min(1, max(0, v)) }
    private static func easeOut(_ p: Double) -> Double { 1 - pow(1 - clamp01(p), 3) }

    /// 0 to 1 with one visible overshoot.
    private static func spring(_ ms: Double, period: Double, decay: Double) -> Double {
        ms <= 0 ? 0 : 1 - exp(-ms / decay) * cos(2 * .pi * ms / period)
    }
}
