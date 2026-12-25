import Foundation
import Testing
@testable import BanjenCore

/// How the check shares the room with Banjen's own tone, and what it shows of the microphone's level.
/// Mirrors MicCheckToneTest.kt.
@Suite("MicCheck and the tone")
struct MicCheckToneTests {
    private let mic = StagedMic()

    /// On the phone's speaker, from the moment the string is tapped.
    private let speaker = StagedMic(headphones: false)
    private let g3 = StagedMic.g3
    private let loud = StagedMic.loud

    private func waitForListeningTurn() { speaker.room(MicCheck.toneMs + 100) }

    /// Whether `condition` holds at every tick of `run`.
    private func always(_ mic: StagedMic, _ condition: @escaping (MicCheck) -> Bool, _ run: () -> Void) -> Bool {
        var held = true
        mic.onTick = { [unowned mic] in held = held && condition(mic.check) }
        run()
        mic.onTick = {}
        return held
    }

    @Test func speakerToneNeverReachesTheResult() {
        speaker.pluck(MicCheck.toneMs - 300)
        #expect(speaker.phases == [.tone])
        #expect(speaker.check.wantsTone)
        #expect(speaker.check.hz == 0)
        #expect(speaker.check.done.isEmpty)
        speaker.room(500)
        #expect(!speaker.check.wantsTone)
        #expect(speaker.check.phase == .waiting)
        #expect(speaker.pluck(1000) == 1)
    }

    @Test func theMicrophoneIsPausedWhileTheSpeakerToneHasItsTurnAndOnlyThen() {
        #expect(speaker.check.paused)
        waitForListeningTurn()
        #expect(!speaker.check.paused)
        #expect(speaker.check.phase == .waiting)
        speaker.room(MicCheck.listenMs)
        #expect(speaker.check.paused)
        #expect(speaker.check.phase == .tone)
    }

    @Test func headphonesKeepTheToneOnAndTheMicrophoneNeverPauses() {
        #expect(always(mic, { $0.wantsTone && !$0.paused }) {
            mic.room(9000)
            mic.pluck(1500)
        })
        #expect(mic.check.phase == .inTune)
    }

    @Test func speakerToneNeverStartsWhileAStringSounds() {
        waitForListeningTurn()
        #expect(always(speaker, { !$0.wantsTone }) {
            for cents in [20.0, -80, 90] { for _ in 0 ..< 4 { speaker.pluck(1500, cents: cents) } }
        })
        speaker.room(MicCheck.listenMs + 700)
        #expect(speaker.check.wantsTone)
    }

    @Test func onSpeakerANewStringStartsWithItsTone() {
        waitForListeningTurn()
        speaker.pluck(1200)
        speaker.tap(2)
        speaker.room(100)
        #expect(speaker.check.wantsTone)
        #expect(speaker.check.phase == .tone)
    }

    @Test func onSpeakerNothingIsHeardUntilTheToneHasReallyEnded() {
        speaker.toneSounds = true
        waitForListeningTurn()
        #expect(!speaker.check.wantsTone)
        #expect(speaker.pluck(1500) == 0)
        #expect(speaker.check.phase == .tone)
        #expect(speaker.check.hz == 0)
        speaker.toneSounds = false
        speaker.room(300)
        #expect(speaker.pluck(1000) == 1)
    }

    @Test func theEchoOfTheToneIsStillNotListenedTo() {
        speaker.toneSounds = true
        waitForListeningTurn()
        speaker.toneSounds = false
        speaker.room(MicCheck.echoMs - 16)
        #expect(speaker.check.paused)
        speaker.room(48)
        #expect(!speaker.check.paused)
    }

    @Test func theFadingToneOfAStringJustStoppedIsNotAString() {
        speaker.room(500)
        speaker.tap(-1)
        speaker.toneSounds = true
        speaker.play(800) { _ in StagedMic.string(g3, loud) }
        speaker.toneSounds = false
        speaker.play(400) { t in StagedMic.string(g3, loud * exp(-t / 100)) }
        #expect(speaker.phases.subtracting([.tone]) == [.idle])
        speaker.room(200)
        speaker.pluck(400)
        #expect(speaker.check.phase == .hold)
    }

    @Test func aStringThatRingsOnAfterTheToneStopsIsAskedForAgainWithinASecond() {
        speaker.room(1700)
        speaker.pluck(MicCheck.toneMs - speaker.now + 100, fadePerSecond: 1.5)
        speaker.forget()
        speaker.ring(1000)
        #expect(speaker.hints.contains(.pluckAgain), "\(speaker.hints)")
        #expect(!speaker.answered, "\(speaker.phases)")
    }

    @Test func unpluggingHeadphonesStopsListeningWhileTheToneSounds() {
        mic.pluck(400, cents: -40)
        #expect(mic.check.phase == .flat)
        mic.check.setHeadphones(false, now: mic.now)
        mic.ring(500)
        #expect(mic.check.phase == .tone)
        #expect(mic.check.paused)
    }

    @Test func deniedKeepsTheTone() {
        speaker.check.deny()
        #expect(always(speaker, \.wantsTone) { speaker.pluck(9000) })
    }

    @Test func aMicrophoneThatDoesNotWorkKeepsTheToneOnAndThenTakesItsTurnWithoutHearingIt() {
        speaker.nothing(6000)
        #expect(speaker.check.phase == .unavailable)
        #expect(speaker.check.wantsTone)
        speaker.toneSounds = true
        #expect(speaker.play(250) { _ in StagedMic.string(g3, loud) } == 0)
        #expect(speaker.check.phase == .tone)
        #expect(!speaker.check.wantsTone)
        speaker.toneSounds = false
        speaker.room(300)
        #expect(speaker.pluck(1000) == 1)
    }

    @Test(arguments: [0.002, 0.02, 0.2])
    func theToneLeakingFromHeadphonesNeverEarnsInTuneAndThenTakesTurns(leak: Double) {
        mic.play(1000) { _ in
            mic.check.wantsTone ? StagedMic.string(g3, leak) : Sound(hz: 0, level: StagedMic.room)
        }
        #expect(!mic.check.wantsTone)
        #expect(!mic.check.paused)
        mic.room(MicCheck.listenMs)
        mic.play(MicCheck.toneMs - 1000) { _ in StagedMic.string(g3, leak) }
        #expect(mic.check.paused)
        #expect(mic.check.phase == .tone)
        #expect(!mic.answered, "\(mic.phases)")
    }

    @Test func aFlatStringUnderALeakingToneIsNeverInTune() {
        mic.play(200) { _ in StagedMic.string(g3, 0.01) }
        // The leak pulls the reading most of the way to the tone once the string has faded under it.
        mic.play(2500) { t in
            let string = loud * exp(-3 * t / 1000)
            let share = 0.01 / (0.01 + string)
            return mic.check.wantsTone
                ? StagedMic.string(g3 - 3 * (1 - share), hypot(string, 0.01)) : StagedMic.string(g3 - 3, string)
        }
        #expect(!mic.phases.contains(.inTune))
        #expect(mic.check.done.isEmpty)
    }

    @Test func aStringPluckedAtTheVeryPitchOfTheToneIsNoLeak() {
        mic.pluck(1500)
        #expect(mic.check.phase == .inTune)
        #expect(!mic.check.paused)
    }

    @Test func newHeadphonesAreTrustedAgain() {
        mic.play(1000) { _ in StagedMic.string(g3, 0.02) }
        #expect(!mic.check.wantsTone)
        mic.check.setHeadphones(false, now: mic.now)
        mic.check.setHeadphones(true, now: mic.now)
        #expect(always(mic, \.wantsTone) { mic.room(9000) })
    }

    @Test func barsAreEmptyInAQuietRoomAndRiseWithin100MsOfAPluck() {
        #expect(always(mic, { $0.bars == 0 }) { mic.room(2000) })
        mic.pluck(100)
        #expect(mic.check.bars >= 3)
    }

    @Test func barsShowAnySoundAlsoOneThatIsNoNote() {
        mic.play(200) { _ in Sound(hz: 0, level: 0.02) }
        #expect(mic.check.bars > 0)
    }

    @Test func louderShowsMoreBarsAndNeverMoreThanFive() {
        let bars = [0.003, 0.01, 0.03, 1].map { level in
            let mic = StagedMic()
            mic.play(200) { _ in Sound(hz: 0, level: level) }
            return mic.check.bars
        }
        #expect(zip(bars, bars.dropFirst()).allSatisfy { $0 < $1 }, "\(bars)")
        #expect(bars.last == 5)
    }

    @Test func barsGoDownWhenTheSoundEndsOrTheMicrophoneDoes() {
        mic.pluck(200)
        #expect(mic.check.bars > 0)
        mic.room(1500)
        #expect(mic.check.bars == 0)
        mic.pluck(200)
        mic.nothing(1000)
        #expect(mic.check.bars == 0)
    }

    @Test func barsAreEmptyWhileTheSpeakerToneHasItsTurn() {
        #expect(always(speaker, { $0.bars == 0 }) {
            speaker.play(MicCheck.toneMs - 200) { _ in StagedMic.string(g3, 0.2) }
        })
    }

    @Test func barsStayWithinZeroAndFiveForAnySound() throws {
        try property { random in
            let any = StagedMic(headphones: random.nextBool())
            let within = always(any, { (0 ... 5).contains($0.bars) }) {
                for _ in 0 ..< 10 {
                    any.play(random.between(20, 300)) { _ in Sound(hz: 0, level: random.nextDouble() * random.nextDouble()) }
                }
            }
            try require(within, "\(any.check.bars) bars")
        }
    }
}
