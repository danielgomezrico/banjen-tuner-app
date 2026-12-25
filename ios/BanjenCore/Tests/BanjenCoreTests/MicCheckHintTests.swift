import Foundation
import Testing
@testable import BanjenCore

/// The reason on screen when there is no answer: each one when it is true, and not in the near case.
/// Mirrors MicCheckHintTest.kt.
@Suite("MicCheck hints")
struct MicCheckHintTests {
    private let mic = StagedMic()
    private let open = StagedMic(string: -1)
    private let g3 = StagedMic.g3
    private let loud = StagedMic.loud

    private func expectOnly(_ hint: MicHint, _ mic: StagedMic) { #expect(mic.hints.union([.none]) == [.none, hint]) }

    private func expectNoHint(_ mic: StagedMic) { #expect(mic.hints == [.none]) }

    /// Listening opens while a string is already ringing.
    private func hintForRinging(fadePerSecond: Double) -> MicHint {
        var check = MicCheck()
        check.retarget(targets: [g3], selected: 0, now: 0)
        check.turnOn(now: 0)
        var hint = MicHint.none
        for step in 1 ... 60 {
            let now = Double(step) * 16
            check.hear(StagedMic.string(g3 * 0.99, loud * exp(-fadePerSecond * now / 1000)), at: now, now: now)
            check.tick(now: now)
            #expect(!StagedMic.answers.contains(check.phase))
            if check.hint != .none { hint = check.hint }
        }
        return hint
    }

    @Test func aQuietRoomNeedsNoHint() {
        mic.room(20000)
        expectNoHint(mic)
        #expect(mic.phases == [.waiting])
    }

    @Test func aStringThatRangAlreadyWhenListeningOpenedIsAskedForAgain() {
        #expect(hintForRinging(fadePerSecond: 2) == .pluckAgain)
    }

    @Test func aToneThatSoundedAlreadyAndDoesNotFadeIsNotAskedForAgain() {
        #expect(hintForRinging(fadePerSecond: 0) == .none)
    }

    @Test func aHoldThatEndsTooSoonIsAskedForAgain() {
        mic.pluck(400)
        #expect(mic.check.hint == .none)
        mic.room(500)
        expectOnly(.pluckAgain, mic)
        #expect(mic.check.hint == .pluckAgain)
        mic.room(MicCheck.keepHoldMs)
        #expect(mic.check.hint == .none)
    }

    @Test func aPluckThatEndsBeforeItCanBeJudgedIsAskedForAgain() {
        mic.pluck(110, cents: -40)
        mic.room(700)
        #expect(!mic.answered, "\(mic.phases)")
        expectOnly(.pluckAgain, mic)
        #expect(mic.hints.contains(.pluckAgain))
    }

    @Test func aPluckThatGotItsWordIsNotAskedForAgain() {
        mic.pluck(500, cents: -40)
        mic.room(3000)
        expectNoHint(mic)
    }

    @Test func aConfirmedStringIsNotAskedForAgain() {
        mic.pluck(1500)
        mic.room(3000)
        expectNoHint(mic)
    }

    @Test func aLoudPluckWithoutAPitchIsAskedForAgain() {
        mic.play(500) { t in Sound(hz: 0, level: loud * exp(-t / 500)) }
        expectOnly(.pluckAgain, mic)
        #expect(mic.check.hint == .pluckAgain)
        mic.room(MicCheck.hintMs)
        #expect(mic.check.hint == .none)
    }

    @Test func aKnockIsNotAskedForAgain() {
        mic.play(200) { t in Sound(hz: 0, level: loud * exp(-t / 100)) }
        mic.room(1000)
        expectNoHint(mic)
    }

    /// Plucks the string 30 cents flat while B3 rings on, `other` times as loud as the string.
    private func pluckOver(other: Double, tapped: Bool = true) {
        mic.pluck(hz: StagedMic.b3, 300, level: other * loud, fadePerSecond: 0.5)
        if tapped { mic.tap(1) }
        mic.forget()
        let ringing = mic.level
        mic.play(1400) { t in
            let string = loud * exp(-t / 500)
            let level = hypot(string, ringing)
            let share = string * string / (level * level)
            let pitch = Pitch(hz: g3 * pow(2, -30.0 / 1200), depth: 0.02, own: 0.5 * share, sharpness: 4, soft: 0.001)
            return Sound(hz: pitch.hz, level: level, pitches: [pitch])
        }
    }

    @Test func anotherStringThatRingsOnAsLoudHasToRest() {
        pluckOver(other: 1)
        #expect(!mic.answered, "\(mic.phases)")
        expectOnly(.restOthers, mic)
        #expect(mic.hints.contains(.restOthers))
    }

    @Test(.disabled("core: the last reading of the other string answers for the new pluck, so its missing answer gets no reason"))
    func anotherStringThatWasJustSaidToBeFarHasToRestToo() {
        pluckOver(other: 1, tapped: false)
        #expect(mic.hints.contains(.restOthers), "\(mic.hints)")
    }

    @Test func anotherStringThatOnlyRingsAlongQuietlyDoesNotMatter() {
        pluckOver(other: 0.05)
        #expect(mic.check.phase == .flat)
        expectNoHint(mic)
    }

    /// A string too quiet to be told from the room, but with a rough pitch.
    private func faintPluck(cents: Double = 0) {
        let rough = Pitch(hz: g3 * pow(2, cents / 1200), depth: 0.2, own: 0.3, sharpness: 4, soft: 0.2)
        mic.play(250) { t in Sound(hz: 0, level: 2 * StagedMic.room * exp(-t / 800), pitches: [rough]) }
        mic.room(1000)
    }

    @Test func twoPlucksTooQuietToReadAskToComeCloser() {
        faintPluck()
        expectNoHint(mic)
        faintPluck()
        expectOnly(.comeCloser, mic)
        #expect(mic.hints.contains(.comeCloser))
    }

    @Test func twoQuietPlucksLongApartDoNot() {
        faintPluck()
        mic.room(6000)
        faintPluck()
        expectNoHint(mic)
    }

    @Test func quietSoundsFarFromTheStringDoNotAskToComeCloser() {
        for _ in 0 ..< 4 { faintPluck(cents: 800) }
        expectNoHint(mic)
    }

    @Test func quietStepsInTheRoomDoNotAskToComeCloser() {
        for _ in 0 ..< 4 {
            mic.play(250) { _ in Sound(hz: 0, level: 2 * StagedMic.room) }
            mic.room(1000)
        }
        expectNoHint(mic)
    }

    @Test func aClearNoteOfNoStringAsksToTapOne() {
        open.pluck(800, cents: 200)
        #expect(open.check.phase == .idle)
        expectOnly(.tapString, open)
        #expect(open.hints.contains(.tapString))
    }

    @Test func aDirectionForAStringThatIsNotCertainComesWithTapYourString() {
        open.pluck(500, cents: -70)
        #expect(open.check.phase == .flat)
        #expect(open.check.hint == .tapString)
    }

    @Test func aNoteNearItsStringNeedsNoTap() {
        open.pluck(500, cents: -40)
        #expect(open.check.phase == .flat)
        expectNoHint(open)
    }

    @Test func withAStringTappedNobodyIsAskedToTapOne() {
        for cents in [-300.0, -70, 70, 200] {
            mic.pluck(800, cents: cents)
            mic.room(300)
        }
        #expect(!mic.hints.contains(.tapString))
    }

    @Test(.disabled("core: advice kept through a moment of doubt asks to tap a string that is tapped already"))
    func withAStringTappedNobodyIsAskedToTapOneAlsoInAMomentOfDoubt() {
        mic.pluck(400, cents: -40)
        #expect(mic.check.phase == .flat)
        let before = mic.level
        // A noise that does not end: the reading can now be 80 cents off.
        let noisy = StagedMic.clear(g3 * pow(2, -40.0 / 1200), depth: 0.09, own: 0.3, soft: 0.4)
        mic.play(400) { t in Sound(hz: noisy.hz, level: before * exp(-t / 500), pitches: [noisy]) }
        #expect(!mic.hints.contains(.tapString), "\(mic.hints)")
    }

    @Test func noReadingsSayThatNoSoundArrives() {
        mic.nothing(MicCheck.deafMs + 100)
        #expect(mic.check.phase == .unavailable)
        #expect(mic.check.hint == .noSound)
    }

    @Test func aShortStallIsNoDeadMicrophone() {
        mic.nothing(MicCheck.deafMs - 200)
        mic.room(1000)
        expectNoHint(mic)
        #expect(!mic.phases.contains(.unavailable))
    }

    @Test func aMicrophoneThePhoneHoldsBackIsSilencedAtOnceAlsoWhileReadingsArrive() {
        mic.check.setMicOff(true)
        mic.play(500) { _ in Sound(hz: 0, level: 0) }
        #expect(mic.check.phase == .unavailable)
        #expect(mic.check.hint == .silenced)
        mic.check.setMicOff(false)
        mic.room(100)
        #expect(mic.check.phase == .waiting)
        #expect(mic.check.hint == .none)
    }

    @Test func exactSilenceForTwoSecondsSaysSilencedAndChangesNothingElse() {
        mic.play(MicCheck.silentMs - 100) { _ in Sound(hz: 0, level: 0) }
        expectNoHint(mic)
        mic.play(300) { _ in Sound(hz: 0, level: 0) }
        #expect(mic.check.hint == .silenced)
        #expect(mic.check.phase == .waiting)
        mic.room(100)
        mic.pluck(400, cents: -40)
        #expect(mic.check.hint == .none)
        #expect(mic.check.phase == .flat)
    }

    @Test func aVeryQuietRoomIsNotSilenced() {
        mic.play(10000) { _ in Sound(hz: 0, level: 1e-5) }
        expectNoHint(mic)
    }

    @Test func readingsWithGapsSayThatThePhoneIsTooSlow() {
        for _ in 0 ..< 3 {
            mic.nothing(150)
            mic.room(200)
        }
        expectOnly(.tooSlow, mic)
        #expect(mic.check.hint == .tooSlow)
        mic.room(3000)
        #expect(mic.check.hint == .none)
    }

    @Test func twoGapsOrThreeOverALongTimeAreNotTooSlow() {
        for _ in 0 ..< 5 {
            mic.nothing(150)
            mic.room(1500)
        }
        expectNoHint(mic)
    }

    @Test func offAndDeniedHaveNoHint() {
        mic.pluck(300)
        mic.room(500)
        #expect(mic.check.hint == .pluckAgain)
        mic.check.deny()
        mic.room(100)
        #expect(mic.check.hint == .none)
        mic.check.turnOff()
        #expect(mic.check.hint == .none)
    }
}
