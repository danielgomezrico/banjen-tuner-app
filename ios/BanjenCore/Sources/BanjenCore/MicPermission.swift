/// What iOS says about the microphone. It asks once in the app's life; after that only its Settings change the answer.
public enum MicPermission: Sendable, Equatable, CaseIterable { case undetermined, denied, granted }

/// What the player has chosen, kept between launches.
public enum MicChoice: Sendable, Equatable, CaseIterable {
    case off
    /// On the way to Settings to allow the microphone. iOS may end the app when the answer changes there, so this
    /// is remembered, but only for that one trip: a microphone must not open by itself weeks later.
    case wanted
    case on
}

/// The one sheet on the way to the microphone.
public enum MicSheet: Sendable, Equatable, CaseIterable {
    case none
    /// What the microphone is for, before the system asks.
    case explain
    /// How to allow it in Settings, once the system no longer asks.
    case help
}

/// Where the player is on the way to a listening microphone.
public struct MicAccess: Sendable, Equatable {
    public var choice: MicChoice
    public var sheet: MicSheet
    /// The system's question is on screen.
    public var asking: Bool

    public init(choice: MicChoice = .off, sheet: MicSheet = .none, asking: Bool = false) {
        self.choice = choice
        self.sheet = sheet
        self.asking = asking
    }
}

public enum MicEvent: Sendable, Equatable {
    case opened(MicPermission)
    /// The way in, or the switch in the app's settings.
    case tapped(MicPermission)
    /// "Continue" in the explanation.
    case continued
    case answered(granted: Bool)
    case openedSettings
    /// "Not now", or the sheet was swiped away.
    case dismissed
    /// The app is back in front, from wherever the player was.
    case returned(MicPermission, listening: Bool)
    case turnedOff
}

/// What the app has to do, in this order.
public enum MicEffect: Sendable, Equatable {
    case ask, openSettings, listen, stop
    /// The one calm line at the way in: the check is off and the tones still work.
    case sayOff
}

public struct MicStep: Sendable, Equatable {
    public var access: MicAccess
    public var effects: [MicEffect]

    public init(_ access: MicAccess, _ effects: [MicEffect] = []) {
        self.access = access
        self.effects = effects
    }
}

/// The whole way from a tap to a listening microphone, and every way out of it. A "no" ends in the calm off state,
/// never in a sheet: help with Settings comes only when the player taps again and the system stays silent.
public func micStep(_ access: MicAccess, _ event: MicEvent) -> MicStep {
    var next = access
    switch event {
    case .opened(let permission):
        return back(access, permission, listening: false, isOpening: true)

    case .tapped(.granted):
        return MicStep(MicAccess(choice: .on), [.listen])

    case .tapped(.undetermined):
        next.sheet = .explain
        return MicStep(next)

    case .tapped(.denied):
        next.sheet = .help
        return MicStep(next)

    case .continued:
        next.sheet = .none
        next.asking = true
        return MicStep(next, [.ask])

    case .answered(granted: true):
        return MicStep(MicAccess(choice: .on), [.listen])

    case .answered(granted: false):
        return MicStep(MicAccess(), [.sayOff])

    case .openedSettings:
        next.sheet = .none
        if next.choice == .off { next.choice = .wanted }
        return MicStep(next, [.openSettings])

    case .dismissed:
        // A sheet that a button closed already did what the button says.
        guard access.sheet != .none else { return MicStep(access) }
        next.sheet = .none
        if next.choice == .wanted { next.choice = .off }
        return MicStep(next)

    case .returned(let permission, let listening):
        // The system's own question also takes the app out of front; its answer comes on its own.
        if access.asking { return MicStep(access) }
        return back(access, permission, listening: listening, isOpening: false)

    case .turnedOff:
        return MicStep(MicAccess(), [.stop, .sayOff])
    }
}

private func back(_ access: MicAccess, _ permission: MicPermission, listening: Bool, isOpening: Bool) -> MicStep {
    if permission == .granted {
        if listening || access.choice == .off { return MicStep(access) }
        return MicStep(MicAccess(choice: .on), [.listen])
    }
    // Taken away meanwhile. The choice stays: the player did not change their mind.
    if listening { return MicStep(access, [.stop, .sayOff]) }
    if access.choice == .wanted {
        var quiet = access
        quiet.choice = .off
        return MicStep(quiet)
    }
    return MicStep(access, isOpening && access.choice == .on ? [.sayOff] : [])
}
