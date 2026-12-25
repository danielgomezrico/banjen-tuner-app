import Testing
@testable import BanjenCore

/// One test for each row of the way to the microphone.
@Suite("Microphone permission")
struct MicPermissionTests {
    @Test(arguments: MicPermission.allCases)
    func openedWithoutTheChoiceDoesNothing(permission: MicPermission) {
        #expect(micStep(MicAccess(), .opened(permission)) == MicStep(MicAccess()))
    }

    @Test func openedWithTheChoiceAndThePermissionListens() {
        let on = MicAccess(choice: .on)
        #expect(micStep(on, .opened(.granted)) == MicStep(on, [.listen]))
    }

    @Test(arguments: [MicPermission.undetermined, .denied])
    func openedWithTheChoiceButNoPermissionSaysOneLineAndAsksNothing(permission: MicPermission) {
        let on = MicAccess(choice: .on)
        #expect(micStep(on, .opened(permission)) == MicStep(on, [.sayOff]))
    }

    @Test(arguments: MicChoice.allCases)
    func aTapWithThePermissionListensAndSaves(choice: MicChoice) {
        #expect(micStep(MicAccess(choice: choice), .tapped(.granted)) == MicStep(MicAccess(choice: .on), [.listen]))
    }

    @Test func aTapBeforeTheSystemHasAskedExplains() {
        #expect(micStep(MicAccess(), .tapped(.undetermined)) == MicStep(MicAccess(sheet: .explain)))
    }

    @Test func aTapAfterANoShowsTheWayToTheSettingsAndNeverPromisesAQuestion() {
        #expect(micStep(MicAccess(), .tapped(.denied)) == MicStep(MicAccess(sheet: .help)))
        for choice in MicChoice.allCases {
            #expect(!micStep(MicAccess(choice: choice), .tapped(.denied)).effects.contains(.ask))
        }
    }

    @Test func continueClosesTheExplanationAndAsks() {
        #expect(micStep(MicAccess(sheet: .explain), .continued) == MicStep(MicAccess(asking: true), [.ask]))
    }

    @Test func yesListensAndSaves() {
        let step = micStep(MicAccess(asking: true), .answered(granted: true))
        #expect(step == MicStep(MicAccess(choice: .on), [.listen]))
    }

    @Test(arguments: MicChoice.allCases)
    func aNoEndsCalmlyWithNoSheetAndForgetsTheChoice(choice: MicChoice) {
        let step = micStep(MicAccess(choice: choice, asking: true), .answered(granted: false))
        #expect(step == MicStep(MicAccess(), [.sayOff]))
    }

    @Test func openingTheSettingsRemembersTheWish() {
        let step = micStep(MicAccess(sheet: .help), .openedSettings)
        #expect(step == MicStep(MicAccess(choice: .wanted), [.openSettings]))
        #expect(micStep(MicAccess(choice: .on, sheet: .help), .openedSettings).access.choice == .on)
    }

    @Test func notNowForgetsTheWishButNotTheChoice() {
        for sheet in [MicSheet.explain, .help] {
            #expect(micStep(MicAccess(choice: .off, sheet: sheet), .dismissed) == MicStep(MicAccess()))
            #expect(micStep(MicAccess(choice: .wanted, sheet: sheet), .dismissed) == MicStep(MicAccess()))
            #expect(micStep(MicAccess(choice: .on, sheet: sheet), .dismissed) == MicStep(MicAccess(choice: .on)))
        }
    }

    /// The system tells that a sheet is gone also when one of its buttons closed it.
    @Test func aSheetThatAButtonClosedIsNotDismissedAgain() {
        let left = micStep(MicAccess(sheet: .help), .openedSettings).access
        #expect(micStep(left, .dismissed) == MicStep(left))
        let asking = micStep(MicAccess(sheet: .explain), .continued).access
        #expect(micStep(asking, .dismissed) == MicStep(asking))
    }

    @Test func backFromTheSettingsWithThePermissionListensAndSavesAlsoAfterTheAppWasEnded() {
        let wanted = MicAccess(choice: .wanted)
        let on = MicStep(MicAccess(choice: .on), [.listen])
        #expect(micStep(wanted, .returned(.granted, listening: false)) == on)
        #expect(micStep(wanted, .opened(.granted)) == on)
    }

    @Test func theWishIsUsedOnceAndEndsQuietly() {
        let wanted = MicAccess(choice: .wanted)
        for step in [micStep(wanted, .returned(.denied, listening: false)), micStep(wanted, .opened(.denied))] {
            #expect(step == MicStep(MicAccess()))
            // The microphone never opens by itself for a permission that is given much later.
            #expect(micStep(step.access, .opened(.granted)) == MicStep(MicAccess()))
            #expect(micStep(step.access, .tapped(.denied)).access.sheet == .help)
        }
    }

    @Test func aPermissionTakenAwayWhileListeningStopsAndKeepsTheChoice() {
        let on = MicAccess(choice: .on)
        #expect(micStep(on, .returned(.denied, listening: true)) == MicStep(on, [.stop, .sayOff]))
    }

    @Test func aPermissionGivenBackToASavedChoiceListens() {
        let on = MicAccess(choice: .on)
        #expect(micStep(on, .returned(.granted, listening: false)) == MicStep(on, [.listen]))
    }

    @Test func anOrdinaryReturnChangesNothing() {
        let on = MicAccess(choice: .on)
        #expect(micStep(on, .returned(.granted, listening: true)) == MicStep(on))
        #expect(micStep(on, .returned(.denied, listening: false)) == MicStep(on))
        for permission in MicPermission.allCases {
            #expect(micStep(MicAccess(), .returned(permission, listening: false)) == MicStep(MicAccess()))
        }
    }

    @Test(arguments: MicPermission.allCases)
    func theSystemsOwnQuestionIsNoReturn(permission: MicPermission) {
        let asking = MicAccess(choice: .on, asking: true)
        #expect(micStep(asking, .returned(permission, listening: false)) == MicStep(asking))
    }

    @Test(arguments: MicChoice.allCases)
    func turningOffForgetsEverythingAndSaysSo(choice: MicChoice) {
        #expect(micStep(MicAccess(choice: choice), .turnedOff) == MicStep(MicAccess(), [.stop, .sayOff]))
    }

    /// Whatever happens in whatever order, the microphone is only opened with the permission, and only the
    /// player's own tap brings a sheet or the system's question.
    @Test func noOrderOfEventsOpensTheMicrophoneUnasked() throws {
        try property(runs: 300) { random in
            var access = MicAccess()
            var permission = MicPermission.undetermined
            for _ in 0 ..< 40 {
                let event: MicEvent
                switch Int.random(in: 0 ..< 8, using: &random) {
                case 0: event = .opened(permission)
                case 1: event = .tapped(permission)
                case 2 where access.sheet == .explain: event = .continued
                case 3 where access.asking:
                    permission = Bool.random(using: &random) ? .granted : .denied
                    event = .answered(granted: permission == .granted)
                case 4 where access.sheet == .help: event = .openedSettings
                case 5: event = .dismissed
                case 6:
                    if permission != .undetermined { permission = Bool.random(using: &random) ? .granted : .denied }
                    event = .returned(permission, listening: Bool.random(using: &random))
                default: event = .turnedOff
                }
                let step = micStep(access, event)
                if step.effects.contains(.listen) {
                    try require(permission == .granted, "\(event) listens without the permission")
                    try require(step.access.choice == .on, "\(event) listens and does not save it")
                    if case .opened = event { try require(access.choice != .off, "\(event) listens unasked") }
                    if case .returned = event { try require(access.choice != .off, "\(event) listens unasked") }
                }
                if step.effects.contains(.ask) { try require(permission == .undetermined, "asks in vain") }
                if step.access.sheet != .none && step.access.sheet != access.sheet {
                    guard case .tapped = event else { throw Failure("\(event) shows a sheet") }
                }
                access = step.access
            }
        }
    }

    private struct Failure: Error {
        let text: String
        init(_ text: String) { self.text = text }
    }
}
