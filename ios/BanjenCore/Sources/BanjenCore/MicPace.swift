/// How long a session has been on one string. Without the microphone it moves on by time; while the microphone
/// can hear, a string is left once it is in tune, or when the player asks for the next one. Mirrors MicPace.kt.
public struct MicSessionWait: Sendable, Equatable {
    /// How far into a string's time the session waits until it is in tune.
    static let inTuneFromMs = 2500

    /// After this long without "in tune" the session offers the way on.
    static let offerNextMs = 20000

    private var waitedMs = 0
    private var untunedMs = 0

    /// A note of the string was heard since the session came to it.
    private var heard = false

    public init() {}

    public var over: Bool { waitedMs >= SECONDS_PER_STRING * 1000 }
    public var offersNext: Bool { untunedMs >= Self.offerNextMs }

    /// Only then may the screen say that nothing was heard.
    public var heardNothing: Bool { offersNext && !heard }

    public func after(ms: Int, hearing: Bool, inTune: Bool, note: Bool = false) -> MicSessionWait {
        var next = MicSessionWait()
        next.heard = heard || note || inTune
        if hearing && !inTune {
            next.waitedMs = Self.inTuneFromMs
            next.untunedMs = untunedMs + ms
        } else {
            next.waitedMs = waitedMs + ms
        }
        return next
    }
}

/// Keeps the screen on while the player tunes with both hands on the banjo, but not for a phone that was left
/// listening in an empty room. All times are milliseconds.
public struct MicScreenAwake: Sendable {
    public static let limitMs = 180_000.0

    private var active = -Double.infinity

    public init() {}

    /// A finger on the screen, or a string that is heard.
    public mutating func used(now: Double) { active = now }

    public func isOn(listening: Bool, now: Double) -> Bool { listening && now - active < Self.limitMs }
}

/// The size of the microphone's texts at the player's text size, where 1 is the usual one. The strip is as high
/// in every phase, so it never grows or shrinks between two plucks; its second line is the first to go.
public struct MicTextScale: Sendable, Equatable {
    /// Beyond this the strip would take room from the words above it.
    public static let largest = 2.0

    static let glyph = 24.0
    static let status = 16.0
    static let note = 14.0
    static let edge = 8.0
    static let noteEdge = 2.0
    static let gap = 2.0
    static let least = 88.0

    /// The system font's own line, a little more than its size.
    static let line = 1.22

    public let factor: Double

    public init(_ factor: Double = 1) { self.factor = min(max(factor, 0.8), Self.largest) }

    public func callAsFunction(_ size: Double) -> Double { size * factor }

    private var needed: Double { Self.glyph + Self.gap + self(Self.status) * Self.line + 2 * Self.edge }

    public var stripHeight: Double { max(Self.least, needed) }

    /// A note takes two lines in most languages.
    public var showsNote: Bool {
        needed - 2 * (Self.edge - Self.noteEdge) + Self.gap + 2 * self(Self.note) * Self.line <= stripHeight
    }
}
