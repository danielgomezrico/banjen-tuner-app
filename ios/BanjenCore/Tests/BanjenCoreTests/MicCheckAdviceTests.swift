import Foundation
import Testing
@testable import BanjenCore

/// What has to be true before the check says anything about a tapped string. Mirrors MicCheckAdviceTest.kt.
@Suite("MicCheck advice")
struct MicCheckAdviceTests {
    private let mic = StagedMic()
    private let g3 = StagedMic.g3
    private let loud = StagedMic.loud

    private func hz(_ cents: Double) -> Double { StagedMic.g3 * pow(2, cents / 1200) }

    /// A string `cents` off, `t` milliseconds after its pluck, that fades to a third in `ms`.
    private func fading(_ cents: Double, _ t: Double, over ms: Double = 500) -> Sound {
        StagedMic.string(hz(cents), StagedMic.loud * exp(-t / ms))
    }

    @Test(arguments: [-1500.0, -700, -300, -110, 110, 300, 700, 1500])
    func aNoteMoreThan100CentsAwayIsFarOnEitherSideAndGetsNoWord(cents: Double) {
        mic.pluck(1000, cents: cents)
        #expect(mic.check.phase == .far)
        #expect(!mic.answered, "\(mic.phases)")
        #expect(mic.check.done.isEmpty)
        #expect(!mic.check.sure)
    }

    @Test func anotherStringOfTheTuningNeverGetsAWordOrAMarkHoweverFarItIsOff() throws {
        var far = 0
        try property(runs: 600) { random in
            let targets = random.pick(ALL_INSTRUMENTS.flatMap(\.tunings)).notes.map { Double($0.frequency) }
            let tapped = random.nextInt(targets.count)
            let plucked = random.nextInt(targets.count)
            let hz = targets[plucked] * pow(2, random.between(-300, 300) / 1200)
            let cents = 1200 * log2(hz / targets[tapped])
            if abs(cents) < 103 { return }
            let mic = StagedMic(targets: targets, string: tapped)
            let level = random.between(0.01, 0.3)
            mic.pluck(hz: hz, 1000, level: level, fadePerSecond: random.between(1, 4))
            try require(!mic.answered, "\(cents) cents: \(mic.phases)")
            try require(mic.check.done.isEmpty, "marked")
            if mic.phases.contains(.far) { far += 1 }
        }
        #expect(far > 300, "only \(far) were said to be far")
    }

    @Test func oneTwoOrThreeReadingsOfAPluckAreNoAdvice() {
        mic.pluck(4 * StagedMic.readingMs, cents: -40, fadePerSecond: 6)
        mic.room(500)
        #expect(!mic.answered, "\(mic.phases)")
    }

    @Test func oneContraryReadingNeverFlipsTheDirection() {
        for cents in [-40.0, 40] {
            mic.pluck(300, cents: cents)
            #expect(StagedMic.words.contains(mic.check.phase))
            mic.forget()
            mic.check.hear(StagedMic.string(hz(-cents), mic.level), at: mic.now, now: mic.now)
            mic.ring(300)
            let opposite: Set<MicCheckPhase> = cents < 0 ? [.sharp, .closeSharp] : [.flat, .closeFlat]
            #expect(mic.phases.isDisjoint(with: opposite), "\(cents) cents: \(mic.phases)")
            #expect(StagedMic.words.contains(mic.check.phase))
            mic.room(300)
        }
    }

    @Test func tightenTurnsIntoLoosenOnlyAfterThreeReadingsOver60Ms() {
        mic.pluck(400, cents: -40)
        mic.forget()
        let before = mic.level
        mic.play(2.5 * StagedMic.readingMs) { _ in StagedMic.string(hz(40), before * 0.95) }
        #expect(!mic.phases.contains(.sharp), "\(mic.phases)")
        mic.play(200) { t in StagedMic.string(hz(40), before * 0.9 * exp(-t / 500)) }
        #expect(mic.check.phase == .sharp)
    }

    @Test func aStringTurnedPastItsNoteNeverKeepsTighten() {
        mic.pluck(400, cents: -40)
        #expect(mic.check.phase == .flat)
        mic.check.hear(StagedMic.string(hz(20), mic.level * 0.98), at: mic.now, now: mic.now)
        mic.check.tick(now: mic.now)
        #expect(mic.check.phase != .flat && mic.check.phase != .closeFlat, "\(mic.check.phase)")
    }

    @Test func oneWildReadingIsIgnored() {
        mic.pluck(400)
        mic.check.hear(StagedMic.string(2 * g3, mic.level), at: mic.now, now: mic.now)
        mic.ring(48)
        #expect(mic.check.phase == .hold)
    }

    @Test(arguments: [-40.0, 0, 40, 300])
    func aToneThatDoesNotFadeNeverGetsAnAnswer(cents: Double) {
        // The tone of the app is off: this is a hum, a whistle or another tuner.
        let mic = StagedMic(headphones: false)
        mic.room(MicCheck.toneMs + 100)
        mic.forget()
        mic.play(MicCheck.listenMs - 300) { _ in StagedMic.string(hz(cents), 0.05) }
        #expect(!mic.answered && !mic.phases.contains(.far), "\(mic.phases)")
        #expect(mic.check.done.isEmpty)
    }

    @Test func aToneThatSwellsGetsNoAnswer() {
        mic.play(2000) { t in StagedMic.string(hz(-40), 0.002 + 0.00003 * t) }
        #expect(!mic.answered, "\(mic.phases)")
    }

    @Test func adviceEndsWhenTheStringStopsFading() {
        mic.pluck(400, cents: -40)
        #expect(mic.check.phase == .flat)
        let rest = mic.level
        mic.play(900) { _ in StagedMic.string(hz(-40), rest) }
        #expect(mic.check.phase == .waiting)
    }

    @Test func aKnockWithAPitchIsNotAString() {
        for _ in 0 ..< 5 {
            mic.play(150) { fading(-40, $0, over: 30) }
            mic.room(500)
        }
        #expect(!mic.answered, "\(mic.phases)")
    }

    @Test func aVoiceThatSlidesGetsNoAnswer() {
        for _ in 0 ..< 4 {
            mic.play(500) { fading(-60 + 0.6 * $0, $0) }
            mic.room(300)
        }
        #expect(!mic.answered, "\(mic.phases)")
    }

    @Test func aPluckThatStartsSharpAndSettlesInTuneNeverSaysLoosen() {
        #expect(mic.play(1400) { fading(25 * exp(-$0 / 100), $0) } == 1)
        #expect(mic.phases.isDisjoint(with: StagedMic.words), "\(mic.phases)")
    }

    @Test func aHoldThatIsTooShortForOnePluckAddsUpOverTheNext() {
        for _ in 0 ..< 4 where mic.check.done.isEmpty {
            mic.pluck(400)
            mic.room(1000)
        }
        #expect(mic.check.done == [1])
        #expect(mic.check.phase == .inTune)
    }

    @Test func oneShortPluckAloneIsNotEnough() {
        #expect(mic.pluck(400) == 0)
        #expect(mic.room(1000) == 0)
        #expect(mic.check.done.isEmpty)
    }

    @Test func aHoldIsForgottenAfterThreeSecondsOfSilence() {
        for _ in 0 ..< 5 {
            mic.pluck(400)
            mic.room(MicCheck.keepHoldMs + 300)
        }
        #expect(mic.check.done.isEmpty)
    }

    @Test func aHoldIsLostWhenTheStringIsHeardOffItsNote() {
        for _ in 0 ..< 5 {
            mic.pluck(400)
            mic.room(300)
            mic.pluck(400, cents: -20)
            mic.room(300)
        }
        #expect(mic.check.done.isEmpty)
        #expect(!mic.phases.contains(.inTune))
    }

    @Test(arguments: [-20.0, -14, 14, 20])
    func aStringThatRestsOutsideTheNoteIsNeverConfirmedHoweverOftenItIsPlucked(rest: Double) {
        for _ in 0 ..< 8 {
            mic.play(900) { fading(rest + 25 * exp(-$0 / 80), $0, over: 400) }
            mic.room(400)
        }
        #expect(!mic.phases.contains(.inTune))
        #expect(mic.check.done.isEmpty)
    }

    @Test func readingsThatDoNotComeDoNotCountAsTimeInTune() {
        mic.pluck(350)
        #expect(mic.check.phase == .hold)
        #expect(mic.nothing(900) == 0)
        mic.check.hear(StagedMic.string(g3, mic.level), at: mic.now, now: mic.now)
        let confirmed = mic.check.tick(now: mic.now + 1000)
        #expect(!confirmed)
        #expect(mic.check.done.isEmpty)
    }

    @Test func afterATapAdviceNeedsANewPluck() {
        mic.pluck(400, cents: -40)
        #expect(mic.check.phase == .flat)
        mic.tap(1)
        mic.forget()
        mic.ring(1500)
        #expect(!mic.answered, "\(mic.phases)")
        mic.pluck(400, cents: -40)
        #expect(mic.check.phase == .flat)
    }

    @Test func afterANewTuningAdviceNeedsANewPluck() {
        mic.pluck(300)
        mic.check.retarget(targets: [StagedMic.d3, hz(-20), StagedMic.b3, StagedMic.d4], selected: 1, now: mic.now)
        mic.forget()
        mic.ring(1500)
        #expect(!mic.answered, "\(mic.phases)")
        mic.pluck(hz: g3, 400)
        #expect(mic.check.phase == .closeSharp)
    }

    @Test func afterTheHeadphonesChangeAdviceNeedsANewPluck() {
        let mic = StagedMic(headphones: false)
        mic.room(MicCheck.toneMs + 100)
        mic.pluck(300, cents: -40)
        #expect(mic.check.phase == .flat)
        mic.check.setHeadphones(true, now: mic.now)
        mic.forget()
        mic.ring(1000)
        #expect(!mic.answered, "\(mic.phases)")
    }

    @Test func aStringThatRingsOnIsNotJudgedWhenAnotherOneIsPlucked() {
        mic.pluck(300, cents: -40)
        mic.tap(1)
        mic.forget()
        let ringing = mic.level
        mic.play(1000) { t in
            let string = loud * exp(-t / 500)
            let quiet = ringing * exp(-t / 500)
            // The low string still explains its share of the frame, no more than before.
            let own = 0.5 * quiet * quiet / (string * string)
            return Sound(
                hz: hz(-40), level: string,
                pitches: [StagedMic.clear(StagedMic.d4), StagedMic.clear(hz(-40), own: own)]
            )
        }
        #expect(!mic.answered, "\(mic.phases)")
    }

    @Test func aPitchThatNothingSoundsAloneIsNoString() {
        // Two strings a fifth apart repeat together an octave below the lower one.
        mic.play(1000) { t in
            Sound(hz: g3, level: loud * exp(-t / 500), pitches: [StagedMic.clear(g3, own: 0.001)])
        }
        #expect(!mic.answered, "\(mic.phases)")
    }

    @Test func theHighStringIsNotReadAsTheLowOneAnOctaveBelow() {
        let mic = StagedMic(string: 0)
        let d4 = StagedMic.d4
        // A period of the high D is half of one of the low D: every multiple repeats too.
        mic.play(1000) { t in
            Sound(
                hz: d4, level: loud * exp(-t / 500), pitches: [StagedMic.clear(d4), StagedMic.clear(d4 / 2, own: 0.0001)]
            )
        }
        #expect(!mic.answered, "\(mic.phases)")
        #expect(mic.check.phase == .far)
    }

    @Test func anUnclearReadingIsNoAdvice() {
        let rough = Pitch(hz: hz(-40), depth: 0.2, own: 0.5, sharpness: 4, soft: 0.1)
        mic.play(1000) { t in Sound(hz: rough.hz, level: loud * exp(-t / 500), pitches: [rough]) }
        #expect(!mic.answered, "\(mic.phases)")
    }

    @Test func wordsNeedMoreDistanceFromTheNoteThanTheReadingCanBeOff() {
        func play(_ cents: Double) -> StagedMic {
            let mic = StagedMic()
            // 800 cents times the share that is not the note, over how sharply the overtones pin it: 20 cents.
            let doubtful = StagedMic.clear(hz(cents), sharpness: 4, soft: 0.115)
            mic.play(600) { t in Sound(hz: doubtful.hz, level: loud * exp(-t / 500), pitches: [doubtful]) }
            return mic
        }
        for cents in [-22.0, 0, 22] { #expect(!play(cents).answered, "\(cents) cents") }
        #expect(play(-60).phases.contains(.flat))
        #expect(play(60).phases.contains(.sharp))
    }

    @Test(.disabled("core: the remembered room level grows while a player keeps plucking, until the plucks are not loud over it"))
    func aPlayerWhoPlucksAgainAndAgainGetsAnAnswerForEveryPluck() {
        for pluck in 1 ... 20 {
            mic.forget()
            mic.pluck(1500, cents: -40, fadePerSecond: 1)
            #expect(mic.phases.contains(.flat), "pluck \(pluck): \(mic.phases)")
        }
    }

    @Test func aSlightlyLateReadingStillCounts() {
        for step in 0 ..< 60 {
            let now = mic.now + 16 * Double(step + 1)
            let sound = step < 8
                ? Sound(hz: 0, level: StagedMic.room) : StagedMic.string(hz(40), loud * pow(0.97, Double(step)))
            mic.check.hear(sound, at: now - 100, now: now)
            mic.check.tick(now: now)
        }
        #expect(mic.check.phase == .sharp)
    }
}
