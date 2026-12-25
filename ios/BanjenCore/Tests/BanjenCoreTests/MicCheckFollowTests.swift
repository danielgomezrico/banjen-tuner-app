import Foundation
import Testing
@testable import BanjenCore

/// With no string tapped, the check follows the string that is plucked. Mirrors MicCheckFollowTest.kt.
@Suite("MicCheck following")
struct MicCheckFollowTests {
    private let mic = StagedMic(string: -1)
    private let g3 = StagedMic.g3
    private let loud = StagedMic.loud

    private func expectNoString() {
        #expect(mic.check.active == -1)
        #expect(mic.phases == [.idle])
    }

    @Test(arguments: [true, false])
    func thePluckedStringGetsAdviceAndNoTone(headphones: Bool) {
        let mic = StagedMic(string: -1, headphones: headphones)
        #expect(mic.check.phase == .idle)
        for (cents, phase) in [(-40.0, MicCheckPhase.flat), (0, .hold), (40, .sharp)] {
            var toned = false
            mic.onTick = { [unowned mic] in toned = toned || mic.check.wantsTone }
            mic.pluck(400, cents: cents)
            #expect(mic.check.phase == phase, "\(cents) cents")
            #expect(mic.check.active == 1)
            #expect(mic.check.selected == -1)
            mic.room(300)
            #expect(!toned)
        }
    }

    @Test
    func aStringTurnedWellPastItsNoteIsAdvisedAtTheNextPluck() {
        mic.pluck(500, cents: -45)
        #expect(mic.check.phase == .flat)
        mic.room(300)
        mic.pluck(1000, cents: 45)
        #expect(mic.check.phase == .sharp)
    }

    @Test(arguments: [0.5, 0.7, 1, 1.5, 3])
    func aStringThatFadesSlowlyGetsItsAdviceWhateverTheTimeIs(fade: Double) {
        mic.room(5000)
        for pluck in 0 ..< 2 {
            mic.forget()
            mic.pluck(1500, cents: -40, fadePerSecond: fade)
            #expect(mic.phases.contains(.flat), "\(fade) a second, pluck \(pluck)")
            mic.room(4000)
        }
    }

    @Test(arguments: Array(stride(from: 2000.0, through: 3600, by: 40)))
    func aStringPluckedAgainAsItLeavesTheScreenGetsItsAdvice(pause: Double) {
        mic.pluck(500, cents: -40)
        mic.room(pause)
        mic.forget()
        mic.pluck(1000, cents: -40)
        #expect(mic.phases.contains(.flat), "after \(pause) ms")
    }

    @Test func everyStringCanBeTunedInTurn() {
        for string in 0 ... 3 {
            #expect(mic.pluck(1200, string: string) == 1)
            #expect(mic.check.active == string)
            mic.room(300)
        }
        #expect(mic.check.allDone)
    }

    @Test func aStringPluckedWhileTheLastOneRingsTakesOverWithNoWordForTheLastOne() {
        mic.pluck(600, string: 1, fadePerSecond: 4)
        #expect(mic.check.active == 1)
        mic.onTick = { [unowned mic] in
            if mic.check.active == 1 { #expect(!StagedMic.words.contains(mic.check.phase), "\(mic.check.phase)") }
        }
        mic.pluck(600, cents: -20, string: 2)
        #expect(mic.check.active == 2)
        #expect(mic.check.phase == .closeFlat)
    }

    @Test(arguments: [(-70.0, false), (-40, true), (40, true), (70, false)])
    func turnWordsAreForANoteWithin50CentsOfItsString(cents: Double, sure: Bool) {
        mic.pluck(400, cents: cents)
        #expect(mic.check.active == 1)
        #expect(mic.check.phase == (cents < 0 ? .flat : .sharp))
        #expect(mic.check.sure == sure)
    }

    @Test func aClearNoteOfNoStringIsNotJudged() {
        mic.pluck(1000, cents: 200)
        expectNoString()
        #expect(mic.check.hint == .tapString)
    }

    @Test func theStringOfANoteIsTheNearestOneOrNone() throws {
        try property(runs: 500) { random in
            let targets = random.pick(ALL_INSTRUMENTS.flatMap(\.tunings)).notes.map { Double($0.frequency) }
            let hz = random.between(100, 700)
            let mic = StagedMic(targets: targets, string: -1)
            let distances = targets.map { abs(1200 * log2(hz / $0)) }
            let nearest = distances.min()!
            var wrong: String?
            mic.onTick = { [unowned mic] in
                let check = mic.check
                if check.active >= 0 && distances[check.active] > nearest + 1e-9 { wrong = "string \(check.active)" }
                if StagedMic.words.contains(check.phase) && check.sure && nearest >= 51 { wrong = "a word" }
                if StagedMic.answers.contains(check.phase) && nearest >= 101 { wrong = "an answer" }
            }
            mic.pluck(hz: hz, 1000)
            try require(wrong == nil, "\(wrong!) \(nearest) cents away")
            try require((nearest <= 100) == (mic.check.active >= 0), "active \(mic.check.active), \(nearest) cents away")
            try require(mic.check.done.count == (nearest <= 10 ? 1 : 0), "done \(mic.check.done), \(nearest) cents away")
        }
    }

    @Test func turningThePegPastTheMiddleKeepsTheStringWithoutAWordOnceItIsFar() {
        mic.pluck(300, fadePerSecond: 1)
        mic.ring(1800, by: 260)
        #expect(mic.check.active == 1)
        #expect(!StagedMic.answers.contains(mic.check.phase))
        #expect(!mic.check.sure)
        #expect(mic.check.hint == .tapString)
    }

    @Test func aHeardStringLeavesTheScreenAfterAWhileButStaysDone() {
        mic.pluck(800)
        #expect(mic.check.phase == .inTune)
        mic.room(MicCheck.followMs - 400)
        #expect(mic.check.active == 1)
        mic.room(500)
        #expect(mic.check.phase == .idle)
        #expect(mic.check.active == -1)
        #expect(mic.check.done == [1])
    }

    @Test func slidingSoundsLikeSpeechPickNoString() {
        for _ in 0 ..< 5 {
            var step = 0
            mic.play(400) { t in
                step += 1
                return StagedMic.string(g3 * pow(2, (step % 2 == 1 ? -60 : 60) / 1200), loud * exp(-t / 500))
            }
            mic.room(300)
        }
        expectNoString()
    }

    @Test func aShortSoundPicksNoString() {
        mic.pluck(3 * StagedMic.readingMs, fadePerSecond: 6)
        mic.room(500)
        expectNoString()
    }

    @Test func aReadingOpenToDoubtPicksNoString() {
        mic.play(1000) { t in Sound(hz: g3, level: loud * exp(-t / 500), pitches: [StagedMic.clear(g3, depth: 0.08)]) }
        expectNoString()
    }

    @Test func theLastRingOfAnEarlierStringDoesNotTakeTheScreenBack() {
        mic.pluck(300, string: 1)
        mic.pluck(300, string: 2)
        #expect(mic.check.active == 2)
        let faded = mic.level
        // The plucked string is gone; the earlier one was never plucked again.
        mic.play(400) { t in StagedMic.string(g3, faded * 0.9 * exp(-t / 500)) }
        #expect(mic.check.active == 2)
    }

    @Test func aToneThatDoesNotFadePicksAStringButIsNeverInTune() {
        #expect(mic.play(3000) { _ in StagedMic.string(g3, 0.05) } == 0)
        #expect(!mic.answered, "\(mic.phases)")
        #expect(mic.check.done.isEmpty)
    }
}
