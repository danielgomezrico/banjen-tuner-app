/// Decides when a microphone that failed is opened again, and which failure is worth a report: opening it over and
/// over drains the battery and tells nobody. All times are milliseconds.
public struct MicWatch: Sendable {
    /// After this long of steady sound an earlier failure is over.
    static let steadyMs = 1000.0

    public struct Retry: Sendable, Equatable {
        public let afterMs: Int
        /// Only the first failure in a row is news.
        public let isNews: Bool
    }

    private var failures = 0
    private var reported = false
    private var steadyFrom: Double?
    private var isSteady = false

    public init() {}

    /// The microphone is open. `delivers`: it has sent sound, and has not stopped to.
    public mutating func runs(delivers: Bool, now: Double) {
        guard delivers else {
            steadyFrom = nil
            return
        }
        let from = steadyFrom ?? now
        steadyFrom = from
        guard now - from >= Self.steadyMs else { return }
        isSteady = true
        failures = 0
        reported = false
    }

    /// The microphone could not be opened, or it was open and stopped.
    public mutating func failed() -> Retry {
        // New headphones or a call end a microphone that worked. That is no fault, unless it does not come back.
        let isNews = !isSteady && !reported
        if isNews { reported = true }
        failures += 1
        isSteady = false
        steadyFrom = nil
        return Retry(afterMs: micRetryDelayMs(failures: failures), isNews: isNews)
    }
}

/// A buffer never counts as older than this when it arrives.
private let oldestMs = 50.0

/// When a buffer counts as recorded. The moment it was recorded keeps Banjen's own tone apart from the string, but
/// a route that hands sound over late must not make every reading too old to count.
public func micRecordedAt(captured: Double, arrived: Double) -> Double {
    min(arrived, max(captured, arrived - oldestMs))
}
