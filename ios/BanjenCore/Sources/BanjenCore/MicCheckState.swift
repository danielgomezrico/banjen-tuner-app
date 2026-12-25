/// What the screen shows about the microphone check. Changes only when something visible changes.
public struct MicCheckState: Sendable, Equatable {
    public var phase = MicCheckPhase.off
    public var selected = -1
    public var active = -1
    public var sure = true
    /// Why there is no verdict, when there is none: say so, instead of waiting in silence.
    public var hint = MicHint.none
    /// The input level in five steps, and whether the microphone waits for Banjen's own tone to end.
    public var bars = 0
    public var paused = false
    public var done: Set<Int> = []
    public var allDone = false
    public var headphones = true
    public var hz = 0.0
    public var targetHz = 0.0

    public init() {}

    /// `hz` may be older than the check's own, so that the screen is not redrawn for every reading.
    public init(_ check: MicCheck, hz: Double) {
        phase = check.phase
        selected = check.selected
        active = check.active
        sure = check.sure
        hint = check.hint
        bars = check.bars
        paused = check.paused
        done = check.done
        allDone = check.allDone
        headphones = check.headphones
        self.hz = hz
        targetHz = check.targetHz
    }

    public var enabled: Bool { phase != .off }
    public var denied: Bool { phase == .denied }
    public var listening: Bool { enabled && !denied }
    /// Whether a verdict can still come.
    public var hearing: Bool { listening && phase != .unavailable }
}
