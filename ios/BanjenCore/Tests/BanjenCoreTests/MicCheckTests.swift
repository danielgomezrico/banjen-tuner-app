import Foundation
import Testing
@testable import BanjenCore

/// What the check says about a string that is tapped, from its pluck to "in tune" and after.
/// Mirrors MicCheckTest.kt.
@Suite("MicCheck")
struct MicCheckTests {
    private let mic = StagedMic()

    /// Ends what sounds and lets the room settle, so the next pluck is a new one.
    private func damp() { mic.room(300) }

    @Test func offIgnoresTheMicrophone() {
        mic.check.turnOff()
        mic.pluck(1000)
        #expect(mic.phases == [.off])
        #expect(mic.check.hz == 0)
        #expect(mic.check.bars == 0)
    }

    @Test func phasesFollowThePitch() {
        let expected: [(Double, MicCheckPhase)] = [
            (-90, .flat), (-40, .flat), (-18, .closeFlat), (0, .hold), (18, .closeSharp), (40, .sharp), (90, .sharp),
        ]
        for (cents, phase) in expected {
            mic.pluck(400, cents: cents)
            #expect(mic.check.phase == phase, "\(cents) cents")
            #expect(mic.check.sure)
            damp()
        }
    }

    @Test func adviceComesWithin300MsOfThePluck() {
        for cents in [-40.0, -18, 0] {
            mic.pluck(300, cents: cents)
            #expect(StagedMic.answers.contains(mic.check.phase), "\(cents) cents: \(mic.check.phase)")
            damp()
        }
    }

    @Test func confirmsOnceAfterHalfASecond() {
        #expect(mic.pluck(480, cents: 3) == 0)
        #expect(mic.check.phase == .hold)
        #expect(mic.ring(1000) == 1)
        #expect(mic.check.phase == .inTune)
        #expect(mic.check.done == [1])
    }

    @Test func passingThroughPitchDoesNotConfirm() {
        mic.pluck(400, cents: -40)
        #expect(mic.ring(600, by: 80) == 0)
        #expect(mic.ring(400) == 0)
        #expect(mic.check.phase == .sharp)
    }

    @Test func aPegThatStillMovesIsNotConfirmedHoweverSlowlyItPasses() {
        mic.pluck(300, cents: -9, fadePerSecond: 1)
        #expect(mic.ring(900, by: 18) == 0)
        #expect(mic.check.done.isEmpty)
    }

    @Test func confirmationSurvivesSilenceAndASmallDrift() {
        mic.pluck(1200)
        mic.room(3000)
        #expect(mic.check.phase == .inTune)
        mic.pluck(1000, cents: 12)
        #expect(mic.check.phase == .inTune)
        #expect(mic.check.done == [1])
    }

    @Test func aKnockDoesNotEndTheConfirmation() {
        mic.pluck(1200)
        mic.room(1000)
        mic.play(100) { _ in Sound(hz: 0, level: 0.2) }
        mic.room(1000)
        #expect(mic.check.phase == .inTune)
    }

    @Test func anotherStringEndsInTuneOnScreenAndKeepsTheMark() {
        mic.pluck(1200)
        mic.room(1500)
        mic.pluck(800, string: 2)
        #expect(mic.check.phase == .far)
        #expect(mic.check.done == [1])
    }

    @Test(.disabled("core: the next string, plucked early, ends the moment of in tune after 350 ms with a hint"))
    func theNextStringPluckedEarlyDoesNotCutTheMomentOfInTuneShort() {
        mic.pluck(1000)
        #expect(mic.check.phase == .inTune)
        mic.forget()
        mic.pluck(MatchMoment.restMs - 700, string: 2)
        #expect(mic.phases == [.inTune])
    }

    @Test func aPluckOffPitchTakesTheConfirmationBack() {
        mic.pluck(1200)
        mic.pluck(800, cents: -30)
        #expect(mic.check.phase == .flat)
        #expect(mic.check.done.isEmpty)
        #expect(mic.check.moment == -1)
    }

    @Test(.disabled("core: after in tune the string that still rings is not read again, so turning its peg goes unnoticed until the next pluck"))
    func aRingingStringThatIsTurnedOffPitchTakesTheConfirmationBack() {
        mic.pluck(1200, fadePerSecond: 1)
        mic.ring(300, by: -30)
        mic.ring(800)
        #expect(mic.check.phase == .flat)
        #expect(mic.check.done.isEmpty)
        #expect(mic.check.moment == -1)
    }

    @Test func inTuneEndsWithin800MsOfAPluckThatRestsOutsideTheTolerance() {
        for (cents, phase) in [(-16.0, MicCheckPhase.closeFlat), (16, .closeSharp)] {
            mic.pluck(1200)
            mic.room(1000)
            #expect(mic.check.phase == .inTune)
            mic.pluck(800, cents: cents)
            #expect(mic.check.phase == phase, "\(cents) cents")
            #expect(mic.check.done.isEmpty)
            damp()
        }
    }

    @Test func loudWithoutANoteIsNoisy() {
        mic.play(1000) { _ in Sound(hz: 0, level: 0.2) }
        #expect(mic.check.phase == .waiting)
        mic.play(1000) { _ in Sound(hz: 0, level: 0.2) }
        #expect(mic.check.phase == .noisy)
        damp()
        mic.pluck(400, cents: -40)
        #expect(mic.check.phase == .flat)
    }

    @Test func humInASilentRoomIsNotAString() {
        #expect(mic.play(2000) { _ in StagedMic.string(StagedMic.g3 * 0.98, 0.0005) } == 0)
        #expect(mic.phases == [.waiting])
    }

    @Test func anOvertoneOrAFarSoundIsNotTheString() {
        for cents in [1200.0, -900] {
            mic.pluck(1000, cents: cents)
            #expect(mic.check.phase == .far, "\(cents) cents")
            damp()
        }
    }

    @Test func retargetClearsResults() {
        mic.pluck(1200)
        mic.check.retarget(targets: [StagedMic.d3, StagedMic.g3, 392], selected: 1, now: mic.now)
        mic.room(100)
        #expect(mic.check.done.isEmpty)
        #expect(mic.check.phase == .waiting)
    }

    @Test func allDoneNeedsEveryString() {
        for string in 0 ... 3 {
            #expect(!mic.check.allDone)
            mic.tap(string)
            damp()
            mic.pluck(1200, string: string)
        }
        #expect(mic.check.allDone)
    }

    @Test func reducedMotionGoesStraightToRest() {
        mic.pluck(300)
        for _ in 0 ..< 80 {
            mic.ring(16)
            mic.check.tick(now: mic.now, reducedMotion: true)
        }
        #expect(mic.check.moment == MatchMoment.restMs)
    }

    @Test func adviceDisappearsSoonAfterTheSoundDoes() {
        mic.pluck(400, cents: -40)
        #expect(mic.check.phase == .flat)
        mic.room(MicCheck.silenceMs + 48)
        #expect(mic.check.phase == .waiting)
        #expect(mic.check.hz == 0)
    }

    @Test func aReadingThatArrivesLateIsNotAdvice() {
        let late = MicCheck.silenceMs + 1
        for step in 0 ..< 60 {
            let at = mic.now + 16 * Double(step + 1)
            let sound = StagedMic.string(StagedMic.g3 * pow(2, -40.0 / 1200), 0.1 * pow(0.96, Double(step)))
            mic.check.hear(sound, at: at - late, now: at)
            mic.check.tick(now: at)
            #expect(mic.check.phase == .waiting)
        }
    }

    @Test func deniedSaysSoWhateverSounds() {
        mic.check.deny()
        mic.pluck(1000)
        #expect(mic.phases == [.denied])
        #expect(mic.hints == [.none])
        #expect(mic.check.done.isEmpty)
    }

    @Test func noReadingsAtAllMeansTheMicrophoneIsNotWorking() {
        var fresh = MicCheck()
        fresh.retarget(targets: [StagedMic.g3], selected: 0, now: 0)
        fresh.turnOn(now: 0)
        fresh.tick(now: MicCheck.startMs - 1)
        #expect(fresh.phase == .waiting)
        fresh.tick(now: MicCheck.startMs)
        #expect(fresh.phase == .unavailable)
    }

    @Test func aMicrophoneThatStopsIsNoticedWithinASecond() {
        mic.nothing(MicCheck.deafMs - 100)
        #expect(mic.check.phase == .waiting)
        mic.nothing(200)
        #expect(mic.check.phase == .unavailable)
    }

    @Test func aDeadMicrophoneEndsInTuneOnScreenWhileTheMarkStays() {
        mic.pluck(1200)
        #expect(mic.check.phase == .inTune)
        mic.nothing(MicCheck.deafMs + 100)
        #expect(mic.check.phase == .unavailable)
        #expect(mic.check.done == [1])
        mic.room(500)
        #expect(mic.check.phase == .waiting)
    }

    @Test func aPluckThatCannotBeReadEndsAnEarlierInTune() {
        mic.pluck(1200)
        mic.room(1000)
        mic.play(500) { t in Sound(hz: 0, level: 0.1 - 0.0001 * t) }
        #expect(mic.check.phase == .waiting)
        #expect(mic.check.hint == .pluckAgain)
        #expect(mic.check.done == [1])
    }

    /// Any order of plucks, silences, stalls, late readings and taps, with the peg turning all the time.
    @Test func tightenAlwaysRestsOnAFreshFlatReading() throws {
        var tighten = 0
        try property(runs: 400) { random in
            let targets = [146.83, 196, 246.94, 293.66]
            var check = MicCheck()
            var now = 0.0
            check.retarget(targets: targets, selected: -1, now: now)
            check.setHeadphones(random.nextInt(4) != 0, now: now)
            check.turnOn(now: now)
            var string = 1
            check.select(string, targetHz: targets[string], now: now)
            var lastFlat = -Double.infinity
            var at = 0.0
            for sounds in 0 ..< 40 {
                let cents = random.nextBool() ? random.between(-110, 110) : random.between(-700, 700)
                let drift = random.between(-6, 6)
                let delay = random.nextInt(6) == 0 ? random.between(0, 400) : random.between(0, 60)
                let loud = random.between(0.01, 0.3)
                let fade = random.between(0.9, 0.99)
                if random.nextInt(6) == 0 {
                    string = random.nextInt(targets.count)
                    check.select(string, targetHz: targets[string], now: now)
                    lastFlat = -Double.infinity
                }
                if random.nextInt(10) == 0 { now += random.between(0, 1500) }
                for step in 0 ..< random.nextInt(4, 40) {
                    now += random.between(8, 30)
                    at = max(at + 0.01, now - delay)
                    if sounds % 2 == 0 {
                        check.hear(Sound(hz: 0, level: StagedMic.room), at: at, now: now)
                    } else {
                        let heard = cents + drift * Double(step)
                        let hz = targets[string] * pow(2, heard / 1200)
                        check.hear(StagedMic.string(hz, loud * pow(fade, Double(step))), at: at, now: now)
                        if now - at <= MicCheck.silenceMs && heard < 0 { lastFlat = at }
                    }
                    check.tick(now: now)
                    if check.phase == .flat || check.phase == .closeFlat {
                        tighten += 1
                        try require(now - lastFlat < MicCheck.silenceMs, "stale: \(now - lastFlat) ms")
                        try require(check.hz <= targets[string], "tighten on a sharp string, \(check.hz) Hz")
                    }
                    if StagedMic.words.contains(check.phase) {
                        try require(abs(check.cents) <= 100, "words \(check.cents) cents away")
                    }
                    try require(check.cents.isFinite && check.hz.isFinite, "not a number")
                }
            }
        }
        #expect(tighten > 1000, "only \(tighten) ticks said tighten: the sounds are no strings")
    }
}
