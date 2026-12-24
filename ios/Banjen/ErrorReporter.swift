import FirebaseCore
import FirebaseCrashlytics
import os

/// Where handled failures go, so none is silent. Only logs while Firebase isn't configured.
enum ErrorReporter {
    private static let logger = Logger(subsystem: "com.banjen.ios", category: "errors")

    static func report(_ error: Error, during: String) {
        logger.error("\(during, privacy: .public): \(String(describing: error), privacy: .public)")
        guard FirebaseApp.app() != nil else { return }
        Crashlytics.crashlytics().log(during)
        Crashlytics.crashlytics().record(error: error)
    }

    /// Runs `work`; a failure is reported and the app goes on.
    static func attempt(_ during: String, _ work: () throws -> Void) {
        do { try work() } catch { report(error, during: during) }
    }
}
