/// Everything the big words can say while the check is on: one reason or verdict, and one thing to do.
/// The strip only tells the state of the microphone, so nothing is said twice in different words.
/// `main` and `sub` are keys of the string catalogue. Mirrors MicMessage.kt.
public enum MicMessage: Sendable, Equatable, CaseIterable {
    case nothing
    /// No string is heard or tapped yet.
    case pluckAny
    case pluck
    case tone
    /// The session has waited for this string for a while and no note was heard.
    case notHeard
    case pluckAgain
    case restOthers
    case comeCloser
    case tapString
    case tooSlow
    case noisy
    case noSound
    case silenced
    case far
    case farLow
    case farHigh
    // Turn words only for a string that is certain; asking to tap one only when none is tapped.
    case low
    case lowALittle
    case lowOnly
    case lowUnsure
    case right
    case highALittle
    case high
    case highOnly
    case highUnsure
    case inTune
    case allInTune

    /// How heavy the words stand against the strings.
    public enum Size: Sendable { case soft, normal, confirm }

    /// When a screen reader says it: the turns of the tone and the waiting would talk without end.
    public enum Aloud: Sendable { case never, problem, verdict, atOnce }

    public var main: String? { look.main }
    public var sub: String? { look.sub }
    public var size: Size { look.size }
    public var aloud: Aloud { look.aloud }

    private struct Look {
        let main: String?
        let sub: String?
        let size: Size
        let aloud: Aloud

        init(_ main: String?, _ sub: String?, _ size: Size, _ aloud: Aloud) {
            self.main = main
            self.sub = sub
            self.size = size
            self.aloud = aloud
        }
    }

    private var look: Look {
        switch self {
        case .nothing: Look(nil, nil, .soft, .never)
        case .pluckAny: Look("mic_word_pluck_any", "mic_word_pluck_any_sub", .soft, .never)
        case .pluck: Look("mic_word_play", nil, .soft, .never)
        case .tone: Look("mic_word_tone", "mic_word_tone_sub", .soft, .never)
        case .notHeard: Look("mic_word_not_heard", "mic_word_not_heard_sub", .soft, .problem)
        case .pluckAgain: Look("mic_word_again", "mic_word_again_sub", .soft, .problem)
        case .restOthers: Look("mic_word_others", "mic_word_others_sub", .soft, .problem)
        case .comeCloser: Look("mic_word_quiet", "mic_word_quiet_sub", .soft, .problem)
        case .tapString: Look("mic_word_which", "mic_word_which_sub", .soft, .problem)
        case .tooSlow: Look("mic_word_slow", "mic_word_slow_sub", .soft, .problem)
        case .noisy: Look("mic_word_noisy", "mic_word_noisy_sub", .soft, .problem)
        case .noSound: Look("mic_word_no_sound", "mic_word_no_sound_sub", .soft, .problem)
        case .silenced: Look("mic_word_silenced", "mic_word_silenced_sub", .soft, .problem)
        case .far: Look("mic_word_far", "mic_word_far_sub", .soft, .verdict)
        case .farLow: Look("mic_word_far_low", "mic_word_far_sub", .soft, .verdict)
        case .farHigh: Look("mic_word_far_high", "mic_word_far_sub", .soft, .verdict)
        case .low: Look("mic_word_low", "mic_word_tighten", .normal, .verdict)
        case .lowALittle: Look("mic_word_low", "mic_word_tighten_little", .normal, .verdict)
        case .lowOnly: Look("mic_word_low", nil, .normal, .verdict)
        case .lowUnsure: Look("mic_word_low", "mic_word_unsure", .normal, .verdict)
        case .right: Look("mic_word_right", "mic_word_hold", .normal, .verdict)
        case .highALittle: Look("mic_word_high", "mic_word_loosen_little", .normal, .verdict)
        case .high: Look("mic_word_high", "mic_word_loosen", .normal, .verdict)
        case .highOnly: Look("mic_word_high", nil, .normal, .verdict)
        case .highUnsure: Look("mic_word_high", "mic_word_unsure", .normal, .verdict)
        case .inTune: Look("mic_word_in_tune", nil, .confirm, .atOnce)
        case .allInTune: Look("mic_word_all_in_tune", nil, .confirm, .atOnce)
        }
    }

    /// `heardNothing`: the session has waited for this string for a while without a note.
    public init(_ state: MicCheckState, heardNothing: Bool = false) {
        self = switch state.phase {
        case .off, .denied: .nothing
        case .unavailable: state.hint == .silenced ? .silenced : .noSound
        case .tone: .tone
        case .idle: Self.reason(state.hint) ?? .pluckAny
        case .waiting: Self.reason(state.hint) ?? (heardNothing ? .notHeard : .pluck)
        case .noisy: Self.reason(state.hint) ?? .noisy
        case .far: state.hz <= 0 ? .far : state.hz < state.targetHz ? .farLow : .farHigh
        case .flat: Self.turn(state, certain: .low, tapped: .lowOnly, untapped: .lowUnsure)
        case .closeFlat: Self.turn(state, certain: .lowALittle, tapped: .lowOnly, untapped: .lowUnsure)
        case .hold: .right
        case .closeSharp: Self.turn(state, certain: .highALittle, tapped: .highOnly, untapped: .highUnsure)
        case .sharp: Self.turn(state, certain: .high, tapped: .highOnly, untapped: .highUnsure)
        case .inTune: state.allDone ? .allInTune : .inTune
        }
    }

    private static func turn(
        _ state: MicCheckState, certain: MicMessage, tapped: MicMessage, untapped: MicMessage
    ) -> MicMessage {
        state.sure ? certain : state.selected >= 0 ? tapped : untapped
    }

    private static func reason(_ hint: MicHint) -> MicMessage? {
        switch hint {
        case .none: nil
        case .pluckAgain: .pluckAgain
        case .restOthers: .restOthers
        case .comeCloser: .comeCloser
        case .tapString: .tapString
        case .noSound: .noSound
        case .silenced: .silenced
        case .tooSlow: .tooSlow
        }
    }
}

/// The strip's own words: what the microphone is doing, never what the string sounds like.
public enum MicStripStatus: Sendable, Equatable, CaseIterable {
    case listening, paused, noSound

    public init(_ state: MicCheckState) {
        if state.phase == .unavailable || state.hint == .silenced {
            self = .noSound
        } else {
            self = state.paused ? .paused : .listening
        }
    }

    public var text: String {
        switch self {
        case .listening: "mic_status_listening"
        case .paused: "mic_status_paused"
        case .noSound: "mic_status_no_sound"
        }
    }

    /// The quieter line under the strip's status, nil when there is nothing to add.
    public static func note(_ state: MicCheckState) -> String? {
        if MicStripStatus(state) == .noSound { return "mic_note_tones_work" }
        return state.headphones ? nil : "mic_tip_headphones"
    }
}

/// Picks what a screen reader says: one verdict for each pluck, once it has settled, another when it turns out to be
/// the other way round, and "in tune" at once. The words on screen change far more often than anyone could listen to.
/// All times are milliseconds.
public struct MicSpeech: Sendable {
    public static let settledMs = 600.0

    /// Words that were gone for this long belong to the next pluck; a shorter gap is a moment of doubt.
    public static let newPluckMs = 400.0

    /// What was said last. It stays, so a finger on the words finds it, until something new is to be said.
    public private(set) var said = MicMessage.nothing
    private var latest = MicMessage.nothing
    private var since = 0.0
    private var quietSince: Double?
    private var string = -1

    /// The words of the last pluck are over, so even the same words are news again.
    private var fresh = true

    public init() {}

    /// `string` is the one that `message` is about, -1 for none.
    public mutating func update(_ message: MicMessage, string: Int, now: Double) {
        if string != self.string {
            // What was said is not about this string.
            self.string = string
            said = .nothing
            latest = .nothing
            fresh = true
        }
        if message.aloud == .never {
            let quiet = quietSince ?? now
            quietSince = quiet
            if now - quiet >= Self.newPluckMs { fresh = true }
            latest = message
            if message == .nothing { said = message }
            return
        }
        quietSince = nil
        if message != latest {
            latest = message
            since = now
            if fresh {
                fresh = false
                // Emptied for this one update, because only a change is announced.
                said = .nothing
                return
            }
        }
        let settled = now - since >= Self.settledMs
        let due = switch message.aloud {
        case .atOnce: true
        case .verdict: settled && Self.side(message) != Self.side(said)
        default: settled
        }
        if due { said = message }
    }

    /// Which way a verdict points: "too low" and "too low, a little" are the same news, "too high" is not.
    private static func side(_ message: MicMessage) -> MicMessage {
        switch message {
        case .low, .lowALittle, .lowOnly, .lowUnsure: .low
        case .high, .highALittle, .highOnly, .highUnsure: .high
        default: message
        }
    }
}
